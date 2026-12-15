package com.example.ui.guidedclass

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import com.example.data.util.AppDiagnosticLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

private const val TAG = "GuidedClassVoiceInput"
private const val SAMPLE_RATE_HZ = 16_000
private const val MAX_FALLBACK_RECORDING_MS = 20_000L

data class GuidedClassVoiceState(
    val isListening: Boolean = false,
    val isTranscribingAudio: Boolean = false,
    val usingAudioRecorderFallback: Boolean = false,
    val inputLevel: Float = 0f,
    val livePartialTranscript: String = "",
    val capturedTranscript: String = "",
    val voiceWarning: String? = null
)

class GuidedClassVoiceInput(
    context: Context,
    private val transcribeWavAudio: suspend (ByteArray) -> Result<String>
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(GuidedClassVoiceState())
    val state: StateFlow<GuidedClassVoiceState> = _state.asStateFlow()

    private var speechRecognizer: SpeechRecognizer? = null
    private var audioRecordJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private val stopRequestedFlag = AtomicBoolean(false)

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun startLiveListening(isOnline: Boolean) {
        if (!hasMicPermission()) {
            _state.update {
                it.copy(
                    isListening = false,
                    isTranscribingAudio = false,
                    voiceWarning = "No hay permiso de micrófono. Concédelo o responde escribiendo en el cuadro de texto."
                )
            }
            return
        }

        stopListeningInternal(clearTranscript = true)

        val recognizerAvailable = runCatching {
            SpeechRecognizer.isRecognitionAvailable(appContext)
        }.getOrDefault(false)

        if (recognizerAvailable) {
            startAndroidSpeechRecognizer(isOnline = isOnline)
        } else if (isOnline) {
            startAudioRecorderFallback()
        } else {
            _state.update {
                it.copy(
                    isListening = false,
                    voiceWarning = "El dictado por voz no está disponible sin conexión en este dispositivo. Escribe tu respuesta por texto."
                )
            }
        }
    }

    fun stopListeningAndFinalize() {
        if (_state.value.usingAudioRecorderFallback) {
            stopRequestedFlag.set(true)
            return
        }
        runCatching { speechRecognizer?.stopListening() }
        val partial = _state.value.livePartialTranscript.trim()
        _state.update {
            it.copy(
                isListening = false,
                inputLevel = 0f,
                capturedTranscript = it.capturedTranscript.ifBlank { partial }
            )
        }
    }

    fun clearTranscript() {
        _state.update {
            it.copy(
                livePartialTranscript = "",
                capturedTranscript = "",
                voiceWarning = null
            )
        }
    }

    fun updateCapturedTranscript(edited: String) {
        _state.update {
            it.copy(
                capturedTranscript = edited,
                voiceWarning = null
            )
        }
    }

    fun setVoiceWarning(warning: String?) {
        _state.update { it.copy(voiceWarning = warning) }
    }

    private fun startAndroidSpeechRecognizer(isOnline: Boolean) {
        scope.launch {
            try {
                destroySpeechRecognizer()
                val recognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
                speechRecognizer = recognizer
                _state.value = GuidedClassVoiceState(
                    isListening = true,
                    usingAudioRecorderFallback = false
                )

                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _state.update { it.copy(isListening = true, voiceWarning = null) }
                    }

                    override fun onBeginningOfSpeech() = Unit

                    override fun onRmsChanged(rmsdB: Float) {
                        val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                        _state.update { it.copy(inputLevel = normalized) }
                    }

                    override fun onBufferReceived(buffer: ByteArray?) = Unit

                    override fun onEndOfSpeech() {
                        _state.update { it.copy(isListening = false, inputLevel = 0f) }
                    }

                    override fun onError(error: Int) {
                        val shouldFallbackToAudio = isOnline && error in setOf(
                            SpeechRecognizer.ERROR_CLIENT,
                            SpeechRecognizer.ERROR_NETWORK,
                            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                            SpeechRecognizer.ERROR_SERVER,
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                        )
                        if (shouldFallbackToAudio && _state.value.livePartialTranscript.isBlank()) {
                            AppDiagnosticLogger.warn(TAG, "SpeechRecognizer falló (código=$error); usando captura AudioRecord + Gemini.")
                            destroySpeechRecognizer()
                            startAudioRecorderFallback()
                            return
                        }
                        val partial = _state.value.livePartialTranscript.trim()
                        if (partial.isNotEmpty() && error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                            _state.update {
                                it.copy(
                                    isListening = false,
                                    inputLevel = 0f,
                                    capturedTranscript = partial,
                                    voiceWarning = null
                                )
                            }
                            return
                        }
                        val friendlyError = when (error) {
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                                "Sin permiso de micrófono. Puedes escribir tu respuesta o pregunta por texto."
                            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                                "No se entendió voz clara. Toca 'Repetir' para hablar de nuevo o escribe por texto."
                            SpeechRecognizer.ERROR_AUDIO ->
                                "No se pudo leer el audio del micrófono. Responde por texto si persiste."
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                "Falló el dictado por red. Revisa tu conexión o escribe por texto."
                            else ->
                                "No se pudo usar el dictado por voz en este momento. Puedes escribir tu respuesta."
                        }
                        _state.update {
                            it.copy(
                                isListening = false,
                                inputLevel = 0f,
                                voiceWarning = friendlyError
                            )
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = matches?.firstOrNull()?.trim().orEmpty()
                            .ifBlank { _state.value.livePartialTranscript.trim() }
                        _state.update {
                            it.copy(
                                isListening = false,
                                inputLevel = 0f,
                                livePartialTranscript = text,
                                capturedTranscript = text,
                                voiceWarning = if (text.isBlank()) {
                                    "No se detectó texto en lo que dijiste. Toca 'Repetir' o escribe."
                                } else null
                            )
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                            .orEmpty()
                        if (partial.isNotBlank()) {
                            _state.update { it.copy(livePartialTranscript = partial) }
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-MX")
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, !isOnline)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }
                recognizer.startListening(intent)
            } catch (e: Exception) {
                AppDiagnosticLogger.error(TAG, "Error iniciando SpeechRecognizer", e)
                if (isOnline) {
                    startAudioRecorderFallback()
                } else {
                    _state.update {
                        it.copy(
                            isListening = false,
                            voiceWarning = "No se pudo iniciar el micrófono. Escribe tu respuesta por texto."
                        )
                    }
                }
            }
        }
    }

    private fun startAudioRecorderFallback() {
        audioRecordJob?.cancel()
        stopRequestedFlag.set(false)
        _state.value = GuidedClassVoiceState(
            isListening = true,
            usingAudioRecorderFallback = true,
            livePartialTranscript = "Grabando tu voz... toca Detener al terminar."
        )

        audioRecordJob = scope.launch {
            val wavResult = withContext(Dispatchers.IO) {
                recordPcmAsWav()
            }
            if (wavResult == null || wavResult.size <= 44) {
                _state.update {
                    it.copy(
                        isListening = false,
                        isTranscribingAudio = false,
                        usingAudioRecorderFallback = false,
                        inputLevel = 0f,
                        livePartialTranscript = "",
                        voiceWarning = "No se pudo capturar audio del micrófono. Responde escribiendo por texto."
                    )
                }
                return@launch
            }

            _state.update {
                it.copy(
                    isListening = false,
                    isTranscribingAudio = true,
                    usingAudioRecorderFallback = false,
                    inputLevel = 0f,
                    livePartialTranscript = "Transcribiendo tu respuesta..."
                )
            }

            val transcription = transcribeWavAudio(wavResult)
            if (transcription.isSuccess) {
                val text = transcription.getOrNull().orEmpty().trim()
                _state.update {
                    it.copy(
                        isTranscribingAudio = false,
                        livePartialTranscript = text,
                        capturedTranscript = text,
                        voiceWarning = if (text.isBlank()) {
                            "No se distinguió voz clara. Intenta repetir o responde por texto."
                        } else null
                    )
                }
            } else {
                val msg = transcription.exceptionOrNull()?.message
                    ?: "Falló la transcripción de voz."
                _state.update {
                    it.copy(
                        isTranscribingAudio = false,
                        livePartialTranscript = "",
                        voiceWarning = "$msg Puedes repetir o escribir tu respuesta por texto."
                    )
                }
            }
        }
    }

    private fun recordPcmAsWav(): ByteArray? {
        if (!hasMicPermission()) return null
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3200)
        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        }.getOrNull() ?: return null

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder.release() }
            return null
        }

        if (AcousticEchoCanceler.isAvailable()) {
            echoCanceler = runCatching {
                AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
            }.getOrNull()
        }
        if (NoiseSuppressor.isAvailable()) {
            noiseSuppressor = runCatching {
                NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true }
            }.getOrNull()
        }
        audioRecord = recorder

        val pcmOut = ByteArrayOutputStream()
        val buf = ByteArray(1280)
        val startMs = System.currentTimeMillis()
        var speechDetected = false
        var lastSpeechMs = startMs

        try {
            recorder.startRecording()
            while (!stopRequestedFlag.get() &&
                (System.currentTimeMillis() - startMs) < MAX_FALLBACK_RECORDING_MS
            ) {
                val read = recorder.read(buf, 0, buf.size)
                if (read > 0) {
                    pcmOut.write(buf, 0, read)
                    val rms = computeRms(buf, read)
                    _state.update { it.copy(inputLevel = rms) }
                    val now = System.currentTimeMillis()
                    if (rms > 0.08f) {
                        speechDetected = true
                        lastSpeechMs = now
                    } else if (speechDetected && (now - lastSpeechMs) >= 1_750L) {
                        break
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppDiagnosticLogger.warn(TAG, "Grabación fallback detenida: ${e.message}")
        } finally {
            cleanupAudioRecord()
        }

        val pcmBytes = pcmOut.toByteArray()
        if (pcmBytes.isEmpty()) return null
        return buildWavHeader(pcmBytes.size) + pcmBytes
    }

    private fun computeRms(bytes: ByteArray, length: Int): Float {
        if (length < 2) return 0f
        var sum = 0.0
        var count = 0
        var i = 0
        while (i + 1 < length) {
            val s = (bytes[i].toInt() and 0xFF) or (bytes[i + 1].toInt() shl 8)
            val norm = s / 32768.0
            sum += norm * norm
            count++
            i += 2
        }
        if (count == 0) return 0f
        return (sqrt(sum / count).toFloat() * 3.5f).coerceIn(0f, 1f)
    }

    private fun buildWavHeader(pcmLength: Int): ByteArray {
        val totalDataLen = pcmLength + 36
        val byteRate = SAMPLE_RATE_HZ * 2
        return ByteArray(44).apply {
            this[0] = 'R'.code.toByte()
            this[1] = 'I'.code.toByte()
            this[2] = 'F'.code.toByte()
            this[3] = 'F'.code.toByte()
            writeIntLe(this, 4, totalDataLen)
            this[8] = 'W'.code.toByte()
            this[9] = 'A'.code.toByte()
            this[10] = 'V'.code.toByte()
            this[11] = 'E'.code.toByte()
            this[12] = 'f'.code.toByte()
            this[13] = 'm'.code.toByte()
            this[14] = 't'.code.toByte()
            this[15] = ' '.code.toByte()
            writeIntLe(this, 16, 16)
            this[20] = 1
            this[21] = 0
            this[22] = 1
            this[23] = 0
            writeIntLe(this, 24, SAMPLE_RATE_HZ)
            writeIntLe(this, 28, byteRate)
            this[32] = 2
            this[33] = 0
            this[34] = 16
            this[35] = 0
            this[36] = 'd'.code.toByte()
            this[37] = 'a'.code.toByte()
            this[38] = 't'.code.toByte()
            this[39] = 'a'.code.toByte()
            writeIntLe(this, 40, pcmLength)
        }
    }

    private fun writeIntLe(dst: ByteArray, offset: Int, value: Int) {
        dst[offset] = (value and 0xFF).toByte()
        dst[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        dst[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        dst[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun stopListeningInternal(clearTranscript: Boolean) {
        stopRequestedFlag.set(true)
        audioRecordJob?.cancel()
        audioRecordJob = null
        cleanupAudioRecord()
        destroySpeechRecognizer()
        _state.update {
            if (clearTranscript) {
                GuidedClassVoiceState()
            } else {
                it.copy(
                    isListening = false,
                    isTranscribingAudio = false,
                    usingAudioRecorderFallback = false,
                    inputLevel = 0f
                )
            }
        }
    }

    private fun destroySpeechRecognizer() {
        val sr = speechRecognizer
        speechRecognizer = null
        if (sr != null) {
            runCatching { sr.cancel() }
            runCatching { sr.destroy() }
        }
    }

    private fun cleanupAudioRecord() {
        runCatching { echoCanceler?.release() }
        runCatching { noiseSuppressor?.release() }
        echoCanceler = null
        noiseSuppressor = null
        val rec = audioRecord
        audioRecord = null
        if (rec != null) {
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }
    }

    fun stopAll() {
        stopListeningInternal(clearTranscript = false)
    }

    fun release() {
        stopListeningInternal(clearTranscript = true)
        scope.cancel()
    }
}
