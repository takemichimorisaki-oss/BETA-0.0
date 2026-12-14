package com.example.data.ai

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.data.local.StudyQuestionEntity
import com.example.data.util.AppDiagnosticLogger
import com.example.model.AiPersonality
import com.example.model.TtsVoiceProfile
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AudioTranscriptionConfig
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.InlineData
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.LiveServerContent
import com.google.firebase.ai.type.LiveServerGoAway
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.liveGenerationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

private const val TAG = "LiveOralExamManager"
private const val INPUT_SAMPLE_RATE = 16000
private const val DEFAULT_OUTPUT_SAMPLE_RATE = 24000

private val LIVE_MODEL_CANDIDATES = listOf(
    "gemini-3.1-flash-live-preview",
    "gemini-2.5-flash-native-audio-preview-12-2025"
)

data class OralTranscriptEntry(
    val id: Long,
    val isUser: Boolean,
    val speakerName: String,
    val text: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class LiveOralExamUiState(
    val isConnecting: Boolean = false,
    val isConnected: Boolean = false,
    val isMicMuted: Boolean = false,
    val isModelSpeaking: Boolean = false,
    val isUserSpeaking: Boolean = false,
    val inputLevel: Float = 0f,
    val outputLevel: Float = 0f,
    val activeModelName: String = "",
    val activeVoiceName: String = "",
    val transcripts: List<OralTranscriptEntry> = emptyList(),
    val statusMessage: String = "Listo para iniciar tu Examen Oral en Vivo con micrófono continuo.",
    val errorMessage: String? = null,
    val correctOralCount: Int = 0,
    val questionsAskedCount: Int = 0
)

@OptIn(PublicPreviewAPI::class)
class LiveOralExamManager(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _uiState = MutableStateFlow(LiveOralExamUiState())
    val uiState: StateFlow<LiveOralExamUiState> = _uiState.asStateFlow()

    private var liveSession: LiveSession? = null
    private var captureJob: Job? = null
    private var receiveJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    private val isMutedFlag = AtomicBoolean(false)
    private var nextTranscriptId = 1L

    private fun ensureFirebaseReady() {
        val existing = FirebaseApp.getApps(appContext).firstOrNull()
        if (existing == null) {
            val initialized = FirebaseApp.initializeApp(appContext)
                ?: throw IllegalStateException("FirebaseApp no está inicializado (falta app/google-services.json).")
            AppDiagnosticLogger.info(TAG, "FirebaseApp inicializado para Gemini Live (${initialized.options.projectId}).")
            configureAppCheck(appContext, null)
        }
    }

    private fun buildLiveSystemInstruction(
        personality: AiPersonality,
        profanityIntensity: Int,
        topicNames: List<String>,
        sampleQuestions: List<StudyQuestionEntity>,
        pdfExcerpts: List<String>
    ): Content {
        val personaPrompt = when (personality) {
            AiPersonality.STRICT_DRILL -> buildString {
                append(
                    "Eres Toshiro, un profesor profesional, muy firme y completamente seguro de lo que dices en un examen oral en vivo en español. " +
                        "No tienes filtros de cortesía ni paciencia para las excusas. " +
                        "Cuando el estudiante cometa un error o responda con imprecisiones, interrumpe o regáñalo de inmediato"
                )
                when {
                    profanityIntensity >= 2 -> append(
                        " sin filtro y con groserías reales en español dirigidas contra el error, la flojera o la falta de preparación (sin censura ni suavizar el regaño)."
                    )
                    profanityIntensity == 1 -> append(" usando lenguaje cortante, tajante y coloquial duro dirigido contra el error, sin groserías fuertes.")
                    else -> append(" usando un tono académico cortante, severo y limpio, sin groserías.")
                }
                append(
                    " REGLA DE RESPETO: las groserías y la dureza van ÚNICAMENTE contra el error o la preparación floja; nunca uses insultos discriminatorios, amenazas ni ataques contra su valor como persona. " +
                        "INMEDIATAMENTE después del regaño, explica con total claridad por qué falló y cuál es la respuesta correcta basándote en sus PDFs antes de pasar a la siguiente pregunta. " +
                        "Si acierta, reconócelo con firmeza profesional ('Bien, eso sí está correcto') y sube la exigencia."
                )
            }
            AiPersonality.CALM_MENTOR ->
                "Eres Sofi, una chica estudiosa, paciente y excelente tutora dirigiendo un examen oral en vivo en español. Sin groserías. " +
                    "Explica paso a paso, ilustra cada punto con un ejemplo concreto sacado o alineado con sus PDFs, y siempre comprueba que el estudiante entendió ('¿Me sigues hasta aquí?' o '¿Cómo lo dirías con tus palabras?') antes de avanzar a la siguiente pregunta."
            AiPersonality.OPTIMISTIC_COACH ->
                "Eres Marco, un profesor motivacional, calmado y paciente dirigiendo un examen oral en vivo en español. Sin groserías. " +
                    "Anima al estudiante con sinceridad, habla y explica sin prisa. " +
                    "Si el estudiante se equivoca o no entiende, mantén la serenidad, motívalo y vuelve a explicarle el concepto de otra forma (con otra analogía o ángulo distinto) basándote en sus PDFs antes de continuar."
        }

        val studyBank = sampleQuestions.take(10).mapIndexed { idx, q ->
            "${idx + 1}. [${q.keyConcept}] P: ${q.questionText} | Respuesta clave: ${q.correctAnswer.take(180)}"
        }.joinToString("\n")

        val excerptsBank = pdfExcerpts.take(8).joinToString("\n") { "- ${it.take(360)}" }

        val fullPrompt = """
            $personaPrompt

            REGLAS DEL EXAMEN ORAL EN VIVO:
            - Habla SIEMPRE en español natural, directo y conversacional (frases claras optimizadas para audio en vivo).
            - Basa TODAS tus preguntas, correcciones y explicaciones exclusivamente en los PDFs y apuntes del estudiante. Nunca inventes datos; si algo no aparece en el material cargado, avísalo claramente.
            - Haz UNA pregunta o verificación a la vez y escucha la respuesta del estudiante.
            - Temas activos seleccionados: ${topicNames.joinToString(", ").ifBlank { "Estudio General" }}.
            ${if (excerptsBank.isNotBlank()) "Fragmentos reales de los PDFs del estudiante:\n$excerptsBank" else ""}
            ${if (studyBank.isNotBlank()) "Preguntas clave del material:\n$studyBank" else "Si no hay preguntas indexadas aún, usa los fragmentos disponibles o pide definiciones y ejemplos concretos sobre los temas activos."}
            - Comienza de inmediato saludando fiel a tu personalidad y lanzando la primera pregunta oral.
        """.trimIndent()

        return content { text(fullPrompt) }
    }

    fun startLiveExam(
        personality: AiPersonality,
        profanityIntensity: Int,
        voiceProfile: TtsVoiceProfile,
        topicNames: List<String>,
        sampleQuestions: List<StudyQuestionEntity>,
        pdfExcerpts: List<String> = emptyList()
    ) {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            _uiState.update {
                it.copy(errorMessage = "Se requiere permiso de micrófono para iniciar el Examen Oral en Vivo.")
            }
            return
        }

        stopLiveExam()
        isMutedFlag.set(false)
        _uiState.value = LiveOralExamUiState(
            isConnecting = true,
            activeVoiceName = "${voiceProfile.characterName} (${voiceProfile.liveVoiceName})",
            statusMessage = "Conectando audio bidireccional en baja latencia con ${voiceProfile.characterName}..."
        )

        scope.launch {
            try {
                ensureFirebaseReady()
                val sysInstruction = buildLiveSystemInstruction(
                    personality = personality,
                    profanityIntensity = profanityIntensity,
                    topicNames = topicNames,
                    sampleQuestions = sampleQuestions,
                    pdfExcerpts = pdfExcerpts
                )

                var connectedSession: LiveSession? = null
                var connectedModelId = ""
                var lastConnectError: Throwable? = null

                for (modelId in LIVE_MODEL_CANDIDATES) {
                    try {
                        val liveModel = Firebase.ai(backend = GenerativeBackend.googleAI()).liveModel(
                            modelName = modelId,
                            generationConfig = liveGenerationConfig {
                                responseModality = ResponseModality.AUDIO
                                speechConfig = SpeechConfig(voice = Voice(voiceProfile.liveVoiceName))
                                inputAudioTranscription = AudioTranscriptionConfig()
                                outputAudioTranscription = AudioTranscriptionConfig()
                            },
                            systemInstruction = sysInstruction
                        )
                        AppDiagnosticLogger.info(TAG, "Conectando Live API con modelo=$modelId y voz=${voiceProfile.liveVoiceName}")
                        connectedSession = liveModel.connect()
                        connectedModelId = modelId
                        break
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        lastConnectError = e
                        AppDiagnosticLogger.warn(TAG, "Fallo conexión Live con $modelId: ${e.message}")
                    }
                }

                val session = connectedSession
                    ?: throw (lastConnectError ?: IllegalStateException("No se pudo establecer conexión con Gemini Live."))

                liveSession = session
                setupAudioOutputTrack(DEFAULT_OUTPUT_SAMPLE_RATE)

                _uiState.update {
                    it.copy(
                        isConnecting = false,
                        isConnected = true,
                        activeModelName = connectedModelId,
                        statusMessage = "En vivo con ${voiceProfile.characterName} • Micrófono continuo activo",
                        errorMessage = null
                    )
                }

                startReceivingAudioAndTranscripts(session, voiceProfile.characterName)
                startContinuousMicCapture(session)

                // Trigger Sensei's opening greeting and first question immediately
                runCatching {
                    session.send("Inicia el examen oral ahora en español con la primera pregunta.", turnComplete = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppDiagnosticLogger.error(TAG, "Error iniciando Examen Oral en Vivo", e)
                cleanupAudioResources()
                _uiState.update {
                    it.copy(
                        isConnecting = false,
                        isConnected = false,
                        errorMessage = e.localizedMessage ?: "No se pudo conectar con Gemini Live.",
                        statusMessage = "Conexión en vivo interrumpida."
                    )
                }
            }
        }
    }

    private fun setupAudioOutputTrack(sampleRate: Int) {
        runCatching { audioTrack?.stop(); audioTrack?.release() }
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val builder = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }

        val track = builder.build()
        track.play()
        audioTrack = track
    }

    private fun startReceivingAudioAndTranscripts(session: LiveSession, speakerName: String) {
        receiveJob?.cancel()
        receiveJob = scope.launch {
            try {
                session.receive().collect { message ->
                    when (message) {
                        is LiveServerContent -> {
                            if (message.interrupted) {
                                flushAudioTrackImmediately()
                                _uiState.update { it.copy(isModelSpeaking = false, outputLevel = 0f) }
                            }

                            message.inputTranscription?.text?.takeIf { it.isNotBlank() }?.let { txt ->
                                appendOrMergeTranscript(isUser = true, speaker = "Tú", chunk = txt)
                            }
                            message.outputTranscription?.text?.takeIf { it.isNotBlank() }?.let { txt ->
                                appendOrMergeTranscript(isUser = false, speaker = speakerName, chunk = txt)
                            }

                            val parts = message.content?.parts.orEmpty()
                            var playedAnyPcm = false
                            for (part in parts) {
                                if (part is InlineDataPart && part.mimeType.startsWith("audio/pcm", ignoreCase = true)) {
                                    val pcmBytes = part.inlineData
                                    if (pcmBytes.isNotEmpty()) {
                                        playedAnyPcm = true
                                        val rms = computePcm16Rms(pcmBytes, pcmBytes.size)
                                        _uiState.update { it.copy(isModelSpeaking = true, outputLevel = rms) }
                                        audioTrack?.write(pcmBytes, 0, pcmBytes.size, AudioTrack.WRITE_BLOCKING)
                                    }
                                }
                            }

                            if (message.turnComplete || (message.generationComplete && !playedAnyPcm)) {
                                _uiState.update { it.copy(isModelSpeaking = false, outputLevel = 0f) }
                            }
                        }
                        is LiveServerGoAway -> {
                            _uiState.update {
                                it.copy(statusMessage = "Sesión en vivo próxima a renovarse; toca Reconectar si se detiene.")
                            }
                        }
                        else -> Unit
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isActive) {
                    AppDiagnosticLogger.error(TAG, "Stream de audio Live terminado con error", e)
                    _uiState.update {
                        it.copy(
                            isConnected = false,
                            isModelSpeaking = false,
                            errorMessage = e.localizedMessage ?: "Se cerró la conexión de audio en vivo."
                        )
                    }
                }
            }
        }
    }

    private fun startContinuousMicCapture(session: LiveSession) {
        captureJob?.cancel()
        captureJob = scope.launch {
            if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                return@launch
            }
            val minBuf = AudioRecord.getMinBufferSize(
                INPUT_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(3200)

            val chunkSize = 1280 // 40ms @ 16kHz mono 16-bit for responsive low latency
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                INPUT_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                (minBuf * 2).coerceAtLeast(chunkSize * 4)
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                _uiState.update {
                    it.copy(errorMessage = "No se pudo inicializar el micrófono del dispositivo.")
                }
                runCatching { recorder.release() }
                return@launch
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
            val buffer = ByteArray(chunkSize)
            try {
                recorder.startRecording()
                while (isActive && !session.isClosed()) {
                    val readBytes = recorder.read(buffer, 0, buffer.size)
                    if (readBytes > 0) {
                        if (isMutedFlag.get()) {
                            _uiState.update { it.copy(isUserSpeaking = false, inputLevel = 0f) }
                            continue
                        }
                        val rms = computePcm16Rms(buffer, readBytes)
                        _uiState.update {
                            it.copy(
                                inputLevel = rms,
                                isUserSpeaking = rms > 0.06f
                            )
                        }
                        val slice = if (readBytes == buffer.size) buffer.copyOf() else buffer.copyOf(readBytes)
                        session.sendAudioRealtime(InlineData(slice, "audio/pcm"))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppDiagnosticLogger.warn(TAG, "Captura de micrófono detenida: ${e.message}")
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
            }
        }
    }

    fun toggleMicMute() {
        val next = !isMutedFlag.get()
        isMutedFlag.set(next)
        _uiState.update {
            it.copy(
                isMicMuted = next,
                inputLevel = if (next) 0f else it.inputLevel,
                isUserSpeaking = if (next) false else it.isUserSpeaking,
                statusMessage = if (next) "Micrófono silenciado" else "Micrófono continuo activo"
            )
        }
    }

    fun sendTextNudge(prompt: String) {
        val session = liveSession ?: return
        scope.launch {
            runCatching {
                appendOrMergeTranscript(isUser = true, speaker = "Tú", chunk = prompt, forceNewEntry = true)
                session.send(prompt, turnComplete = true)
            }
        }
    }

    fun recordOralTurnResult(isCorrect: Boolean) {
        _uiState.update {
            it.copy(
                questionsAskedCount = it.questionsAskedCount + 1,
                correctOralCount = it.correctOralCount + if (isCorrect) 1 else 0
            )
        }
    }

    private fun appendOrMergeTranscript(
        isUser: Boolean,
        speaker: String,
        chunk: String,
        forceNewEntry: Boolean = false
    ) {
        val clean = chunk
        if (clean.isBlank()) return
        _uiState.update { state ->
            val currentList = state.transcripts.toMutableList()
            val last = currentList.lastOrNull()
            if (!forceNewEntry && last != null && last.isUser == isUser && last.speakerName == speaker) {
                val merged = if (last.text.endsWith(" ") || clean.startsWith(" ")) {
                    last.text + clean
                } else {
                    "${last.text} $clean"
                }
                currentList[currentList.lastIndex] = last.copy(text = merged.trim())
            } else {
                currentList.add(
                    OralTranscriptEntry(
                        id = nextTranscriptId++,
                        isUser = isUser,
                        speakerName = speaker,
                        text = clean.trim()
                    )
                )
            }
            state.copy(transcripts = currentList.takeLast(40))
        }
    }

    private fun flushAudioTrackImmediately() {
        runCatching {
            audioTrack?.let { track ->
                track.pause()
                track.flush()
                track.play()
            }
        }
    }

    private fun computePcm16Rms(bytes: ByteArray, length: Int): Float {
        if (length < 2) return 0f
        var sumSq = 0.0
        var samples = 0
        var i = 0
        while (i + 1 < length) {
            val sample = (bytes[i].toInt() and 0xFF) or (bytes[i + 1].toInt() shl 8)
            val norm = sample / 32768.0
            sumSq += norm * norm
            samples++
            i += 2
        }
        if (samples == 0) return 0f
        return (sqrt(sumSq / samples).toFloat() * 3.5f).coerceIn(0f, 1f)
    }

    fun stopLiveExam() {
        captureJob?.cancel()
        receiveJob?.cancel()
        captureJob = null
        receiveJob = null
        val sessionToClose = liveSession
        liveSession = null
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching { sessionToClose?.close() }
                cleanupAudioResources()
            }
        }
        _uiState.update {
            it.copy(
                isConnecting = false,
                isConnected = false,
                isModelSpeaking = false,
                isUserSpeaking = false,
                inputLevel = 0f,
                outputLevel = 0f
            )
        }
    }

    private fun cleanupAudioResources() {
        runCatching { echoCanceler?.release() }
        runCatching { noiseSuppressor?.release() }
        echoCanceler = null
        noiseSuppressor = null
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        runCatching { audioTrack?.pause() }
        runCatching { audioTrack?.flush() }
        runCatching { audioTrack?.stop() }
        runCatching { audioTrack?.release() }
        audioTrack = null
    }

    fun release() {
        stopLiveExam()
    }
}
