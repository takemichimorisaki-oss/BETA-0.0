package com.example.voice.gemini

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.data.util.AppDiagnosticLogger
import com.example.model.AiPersonality
import com.example.model.TtsVoiceProfile
import com.example.data.ai.configureAppCheck
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.generationConfig
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

data class GeminiVoiceSpec(
    val personality: AiPersonality,
    val voiceName: String,
    val genderLabel: String,
    val androidPitch: Float,
    val androidRate: Float
)

data class GeminiTtsUiState(
    val autoReadEnabled: Boolean = true,
    val isGenerating: Boolean = false,
    val isPlaying: Boolean = false,
    val usingAndroidFallback: Boolean = false,
    val playingFromCache: Boolean = false,
    val activeEventKey: String = "",
    val completedEventKey: String = "",
    val failedEventKey: String = "",
    val activeVoiceName: String = "",
    val statusText: String = "Listo",
    val noticeMessage: String? = null,
    val cachedClipsCount: Int = 0,
    val modelId: String = GeminiTtsService.MODEL_ID
)

/**
 * Servicio único y reutilizable de voz con Gemini TTS vía Firebase AI Logic (sin API key),
 * con caché persistente en disco para no gastar cuota al repetir audios ni presentaciones,
 * y respaldo automático con Android TextToSpeech cuando no hay internet o cuota.
 */
@OptIn(PublicPreviewAPI::class)
class GeminiTtsService private constructor(context: Context) {

    companion object {
        private const val TAG = "GeminiTtsService"

        // Modelo oficial de Gemini TTS vigente sin facturación requerida (plan gratuito).
        const val MODEL_ID = "gemini-3.1-flash-tts-preview"

        private const val PREFS_NAME = "gemini_tts_service_prefs"
        private const val KEY_AUTO_READ = "auto_read_enabled"
        private const val CACHE_DIR_NAME = "gemini_tts_cache"
        private const val MAX_NON_INTRO_FILES = 80
        private const val MAX_CACHE_BYTES = 48L * 1024L * 1024L
        private const val DEFAULT_PCM_SAMPLE_RATE = 24_000
        private const val REQUEST_TIMEOUT_MS = 30_000L
        private const val MAX_CHUNK_CHARS = 1_800
        private const val MAX_TEXT_CHARS = 12_000

        private val QUOTA_OR_TRANSIENT_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val QUOTA_PHRASES = listOf(
            "quota",
            "resource_exhausted",
            "resource exhausted",
            "rate limit",
            "too many requests"
        )

        /** 6 voces distintas de Gemini, reutilizando la asignación oficial del proyecto. */
        val VOICE_SPECS: Map<AiPersonality, GeminiVoiceSpec> = mapOf(
            AiPersonality.STRICT_DRILL to GeminiVoiceSpec(
                personality = AiPersonality.STRICT_DRILL,
                voiceName = TtsVoiceProfile.STRICT_TUTOR.liveVoiceName, // Orus
                genderLabel = "Masculina",
                androidPitch = 0.88f,
                androidRate = 1.02f
            ),
            AiPersonality.CALM_MENTOR to GeminiVoiceSpec(
                personality = AiPersonality.CALM_MENTOR,
                voiceName = TtsVoiceProfile.ANALYTIC_REVIEWER.liveVoiceName, // Sulafat
                genderLabel = "Femenina",
                androidPitch = 1.12f,
                androidRate = 0.96f
            ),
            AiPersonality.OPTIMISTIC_COACH to GeminiVoiceSpec(
                personality = AiPersonality.OPTIMISTIC_COACH,
                voiceName = TtsVoiceProfile.RAPID_COACH.liveVoiceName, // Puck
                genderLabel = "Masculina",
                androidPitch = 0.98f,
                androidRate = 1.05f
            ),
            AiPersonality.CLINICAL_CASES to GeminiVoiceSpec(
                personality = AiPersonality.CLINICAL_CASES,
                voiceName = TtsVoiceProfile.CLINICAL_VOICE.liveVoiceName, // Aoede
                genderLabel = "Femenina",
                androidPitch = 1.05f,
                androidRate = 1.0f
            ),
            AiPersonality.COMPETITIVE_COACH to GeminiVoiceSpec(
                personality = AiPersonality.COMPETITIVE_COACH,
                voiceName = TtsVoiceProfile.COMPETITIVE_VOICE.liveVoiceName, // Kore
                genderLabel = "Femenina",
                androidPitch = 1.16f,
                androidRate = 1.08f
            ),
            AiPersonality.KIND_PSYCHOLOGIST to GeminiVoiceSpec(
                personality = AiPersonality.KIND_PSYCHOLOGIST,
                voiceName = TtsVoiceProfile.PSYCHOLOGIST_VOICE.liveVoiceName, // Charon
                genderLabel = "Masculina",
                androidPitch = 0.92f,
                androidRate = 0.93f
            )
        )

        @Volatile
        private var instance: GeminiTtsService? = null

        fun getInstance(context: Context): GeminiTtsService {
            return instance ?: synchronized(this) {
                instance ?: GeminiTtsService(context.applicationContext).also { instance = it }
            }
        }
    }

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val cacheDir = File(appContext.filesDir, CACHE_DIR_NAME).apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val modelCache = ConcurrentHashMap<String, GenerativeModel>()
    private val activeRunId = AtomicLong(0L)
    @Volatile
    private var currentRunId: Long = 0L

    private var speakJob: Job? = null
    @Volatile
    private var activeOwnerId: String? = null
    @Volatile
    private var activeTrack: AudioTrack? = null
    @Volatile
    private var activePlayer: MediaPlayer? = null

    private var androidTts: TextToSpeech? = null
    private var androidTtsReady: CompletableDeferred<Boolean>? = null
    private val androidTtsLock = Any()

    private val _uiState = MutableStateFlow(
        GeminiTtsUiState(
            autoReadEnabled = prefs.getBoolean(KEY_AUTO_READ, true),
            cachedClipsCount = countCachedFiles()
        )
    )
    val uiState: StateFlow<GeminiTtsUiState> = _uiState.asStateFlow()

    fun voiceSpecFor(personality: AiPersonality): GeminiVoiceSpec =
        VOICE_SPECS[personality] ?: VOICE_SPECS.getValue(AiPersonality.STRICT_DRILL)

    fun setAutoReadEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_READ, enabled).apply()
        _uiState.update {
            it.copy(
                autoReadEnabled = enabled,
                statusText = if (enabled) "Lectura automática activa" else "Lectura automática apagada"
            )
        }
        if (!enabled) {
            stop()
        }
    }

    fun hasCachedAudio(text: String, personality: AiPersonality, isGreeting: Boolean = false): Boolean {
        val cleaned = cleanTextForSpeech(text)
        if (cleaned.isEmpty()) return false
        val file = resolveCacheFile(cleaned, voiceSpecFor(personality), isGreeting)
        return file.exists() && file.length() > 44L
    }

    fun clearNotice() {
        _uiState.update { it.copy(noticeMessage = null) }
    }

    fun speak(
        text: String,
        personality: AiPersonality,
        eventKey: String = "",
        isGreeting: Boolean = false,
        ignoreAutoReadFlag: Boolean = true,
        ownerId: String = ""
    ) {
        val cleaned = cleanTextForSpeech(text)
        if (cleaned.isEmpty()) return

        val spec = voiceSpecFor(personality)
        val cur = _uiState.value
        if (!ignoreAutoReadFlag && !cur.autoReadEnabled) {
            _uiState.update {
                it.copy(
                    activeVoiceName = spec.voiceName,
                    statusText = "Lectura automática apagada"
                )
            }
            return
        }

        val previousJob = speakJob
        stopHardwarePlayback()
        val runId = activeRunId.incrementAndGet()
        currentRunId = runId
        activeOwnerId = ownerId.ifEmpty { null }

        speakJob = scope.launch {
            previousJob?.cancelAndJoin()
            if (currentRunId != runId) return@launch

            val cacheFile = resolveCacheFile(cleaned, spec, isGreeting)
            val isCached = cacheFile.exists() && cacheFile.length() > 44L

            _uiState.update {
                it.copy(
                    isGenerating = !isCached,
                    isPlaying = isCached,
                    usingAndroidFallback = false,
                    playingFromCache = isCached,
                    activeEventKey = eventKey,
                    completedEventKey = if (it.completedEventKey == eventKey) "" else it.completedEventKey,
                    failedEventKey = "",
                    activeVoiceName = spec.voiceName,
                    noticeMessage = null,
                    statusText = if (isCached) {
                        "Reproduciendo guardado (${spec.voiceName} • sin cuota)"
                    } else {
                        "Generando voz Gemini (${spec.voiceName})..."
                    }
                )
            }

            try {
                if (isCached) {
                    touchCacheFile(cacheFile)
                    playAudioFile(cacheFile, runId)
                    markCompleted(runId, eventKey, "Guardado listo (${spec.voiceName} • sin cuota)")
                    return@launch
                }

                if (!isNetworkAvailable()) {
                    val notice = "Sin internet: usando voz de Android (${personality.characterName})."
                    Log.w(TAG, notice)
                    speakWithAndroidTtsFallback(cleaned, spec, runId, eventKey, notice)
                    return@launch
                }

                val audioResult = try {
                    withTimeout(REQUEST_TIMEOUT_MS) {
                        synthesizeWithGemini(cleaned, spec)
                    }
                } catch (ce: CancellationException) {
                    if (ce is TimeoutCancellationException) {
                        coroutineContext.ensureActive()
                        val notice = "Gemini TTS tardó demasiado: usando voz de Android."
                        Log.w(TAG, notice, ce)
                        speakWithAndroidTtsFallback(cleaned, spec, runId, eventKey, notice)
                        return@launch
                    }
                    throw ce
                } catch (t: Throwable) {
                    val notice = classifyFallbackReason(t)
                    Log.e(TAG, "Gemini TTS falló (${spec.voiceName}): ${t.message}", t)
                    AppDiagnosticLogger.warn(TAG, "Gemini TTS respaldo Android (${spec.voiceName}): ${t.message}")
                    speakWithAndroidTtsFallback(cleaned, spec, runId, eventKey, notice)
                    return@launch
                }

                if (currentRunId != runId) return@launch

                val savedFile = withContext(Dispatchers.IO) {
                    persistAudioToCache(cacheFile, audioResult.bytes, audioResult.mimeType)
                }
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        isPlaying = true,
                        playingFromCache = false,
                        usingAndroidFallback = false,
                        cachedClipsCount = countCachedFiles(),
                        statusText = "Reproduciendo Gemini (${spec.voiceName})"
                    )
                }

                playAudioFile(savedFile, runId)
                markCompleted(runId, eventKey, "Listo • guardado (${spec.voiceName})")
            } catch (_: CancellationException) {
                // Cancelación normal por usuario o cambio de mensaje/pantalla
            } catch (t: Throwable) {
                Log.e(TAG, "Error reproduciendo audio Gemini TTS", t)
                if (currentRunId == runId) {
                    val notice = "No se pudo reproducir el audio (${t.message ?: t.javaClass.simpleName}). Intentando voz de Android."
                    runCatching {
                        speakWithAndroidTtsFallback(cleaned, spec, runId, eventKey, notice)
                    }.onFailure { fallbackErr ->
                        _uiState.update {
                            it.copy(
                                isGenerating = false,
                                isPlaying = false,
                                activeEventKey = "",
                                failedEventKey = eventKey,
                                statusText = "Error de voz",
                                noticeMessage = fallbackErr.message ?: notice
                            )
                        }
                    }
                }
            } finally {
                if (currentRunId == runId) {
                    _uiState.update {
                        it.copy(
                            isGenerating = false,
                            isPlaying = false
                        )
                    }
                }
            }
        }
    }

    fun stop() {
        currentRunId = activeRunId.incrementAndGet()
        activeOwnerId = null
        speakJob?.cancel()
        speakJob = null
        stopHardwarePlayback()
        _uiState.update {
            it.copy(
                isGenerating = false,
                isPlaying = false,
                activeEventKey = "",
                statusText = if (it.usingAndroidFallback) "Detenido (Android TTS)" else "Detenido"
            )
        }
    }

    fun stopIfOwner(ownerId: String) {
        if (ownerId.isEmpty() || activeOwnerId == ownerId) {
            stop()
        }
    }

    fun release() {
        stop()
        synchronized(androidTtsLock) {
            runCatching { androidTts?.stop() }
            runCatching { androidTts?.shutdown() }
            androidTts = null
            androidTtsReady = null
        }
        modelCache.clear()
    }

    private fun stopHardwarePlayback() {
        activeTrack?.let { track ->
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
        }
        activePlayer?.let { player ->
            runCatching { if (player.isPlaying) player.stop() }
        }
        synchronized(androidTtsLock) {
            runCatching { androidTts?.stop() }
        }
    }

    private fun markCompleted(runId: Long, eventKey: String, status: String) {
        if (currentRunId != runId) return
        _uiState.update {
            it.copy(
                isGenerating = false,
                isPlaying = false,
                completedEventKey = if (eventKey.isNotEmpty()) eventKey else it.completedEventKey,
                statusText = status
            )
        }
    }

    private fun ensureFirebaseReady() {
        val existing = FirebaseApp.getApps(appContext).firstOrNull()
        if (existing == null) {
            val initialized = FirebaseApp.initializeApp(appContext)
                ?: throw IllegalStateException("Firebase no está inicializado (falta google-services.json).")
            AppDiagnosticLogger.info(TAG, "FirebaseApp inicializado para Gemini TTS (${initialized.options.projectId}).")
            configureAppCheck(appContext, null)
        }
    }

    private fun getOrCreateModel(voiceName: String): GenerativeModel {
        return modelCache.getOrPut(voiceName) {
            Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                modelName = MODEL_ID,
                generationConfig = generationConfig {
                    responseModalities = listOf(ResponseModality.AUDIO)
                    speechConfig = SpeechConfig(voice = Voice(voiceName))
                }
            )
        }
    }

    private data class RawGeminiAudio(val bytes: ByteArray, val mimeType: String)

    private suspend fun synthesizeWithGemini(text: String, spec: GeminiVoiceSpec): RawGeminiAudio =
        withContext(Dispatchers.IO) {
            ensureFirebaseReady()
            val model = getOrCreateModel(spec.voiceName)
            val chunks = splitIntoTtsChunks(text, MAX_CHUNK_CHARS)
            if (chunks.isEmpty()) {
                throw IllegalStateException("No hay texto para sintetizar.")
            }

            if (chunks.size == 1) {
                return@withContext synthesizeSingleChunk(model, chunks.first())
            }

            // Textos largos (ej. explicaciones completas de Dar la clase): sintetiza en orden y une PCM/WAV
            val mergedPcm = ByteArrayOutputStream()
            var detectedRate = DEFAULT_PCM_SAMPLE_RATE
            for ((idx, chunk) in chunks.withIndex()) {
                coroutineContext.ensureActive()
                _uiState.update {
                    it.copy(statusText = "Generando voz Gemini (${spec.voiceName} • parte ${idx + 1}/${chunks.size})...")
                }
                val partAudio = synthesizeSingleChunk(model, chunk)
                val lowerMime = partAudio.mimeType.lowercase(Locale.ROOT)
                val isRiff = partAudio.bytes.size >= 44 &&
                    partAudio.bytes[0] == 'R'.code.toByte() &&
                    partAudio.bytes[1] == 'I'.code.toByte() &&
                    partAudio.bytes[2] == 'F'.code.toByte() &&
                    partAudio.bytes[3] == 'F'.code.toByte()
                if (isRiff) {
                    if (idx == 0) {
                        detectedRate = ByteBuffer.wrap(partAudio.bytes, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int
                            .takeIf { it in 8_000..48_000 } ?: DEFAULT_PCM_SAMPLE_RATE
                    }
                    val offset = findWavDataOffset(partAudio.bytes)
                    if (offset < partAudio.bytes.size) {
                        mergedPcm.write(partAudio.bytes, offset, partAudio.bytes.size - offset)
                    }
                } else {
                    if (idx == 0) {
                        detectedRate = extractSampleRate(lowerMime)
                    }
                    mergedPcm.write(partAudio.bytes)
                }
            }
            RawGeminiAudio(mergedPcm.toByteArray(), "audio/L16;codec=pcm;rate=$detectedRate")
        }

    private suspend fun synthesizeSingleChunk(model: GenerativeModel, text: String): RawGeminiAudio {
        val prompt = "Lee en voz alta exactamente este texto en español, con entonación natural:\n\n$text"
        val response = model.generateContent(prompt)

        val audioParts = response.inlineDataParts.filter { part ->
            part.mimeType.startsWith("audio/", ignoreCase = true) || part.inlineData.isNotEmpty()
        }
        if (audioParts.isEmpty()) {
            throw IllegalStateException("Gemini TTS no devolvió datos de audio.")
        }
        val firstMime = audioParts.first().mimeType.ifBlank { "audio/L16;codec=pcm;rate=$DEFAULT_PCM_SAMPLE_RATE" }
        if (audioParts.size == 1) {
            return RawGeminiAudio(audioParts.first().inlineData, firstMime)
        }
        val out = ByteArrayOutputStream()
        for (part in audioParts) {
            out.write(part.inlineData)
        }
        return RawGeminiAudio(out.toByteArray(), firstMime)
    }

    private fun splitIntoTtsChunks(text: String, maxChars: Int): List<String> {
        if (text.length <= maxChars) return listOf(text)
        val sentences = text.split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val result = mutableListOf<String>()
        val current = StringBuilder()
        for (s in sentences) {
            if (s.length > maxChars) {
                if (current.isNotEmpty()) {
                    result.add(current.toString().trim())
                    current.setLength(0)
                }
                var start = 0
                while (start < s.length) {
                    val end = minOf(start + maxChars, s.length)
                    val cut = if (end < s.length) {
                        val lastSpace = s.lastIndexOf(' ', end)
                        if (lastSpace > start + maxChars / 2) lastSpace else end
                    } else {
                        end
                    }
                    result.add(s.substring(start, cut).trim())
                    start = cut
                }
            } else {
                if (current.isNotEmpty() && current.length + 1 + s.length > maxChars) {
                    result.add(current.toString().trim())
                    current.setLength(0)
                }
                if (current.isNotEmpty()) current.append(' ')
                current.append(s)
            }
        }
        if (current.isNotEmpty()) result.add(current.toString().trim())
        return result.filter { it.isNotEmpty() }
    }

    private fun persistAudioToCache(targetFile: File, rawBytes: ByteArray, mimeType: String): File {
        if (rawBytes.isEmpty()) {
            throw IllegalStateException("El audio recibido de Gemini TTS está vacío.")
        }
        val lowerMime = mimeType.lowercase(Locale.ROOT)
        val hasRiffHeader = rawBytes.size >= 12 &&
            rawBytes[0] == 'R'.code.toByte() &&
            rawBytes[1] == 'I'.code.toByte() &&
            rawBytes[2] == 'F'.code.toByte() &&
            rawBytes[3] == 'F'.code.toByte()

        val bytesToWrite = when {
            hasRiffHeader -> rawBytes
            lowerMime.contains("pcm") || lowerMime.contains("l16") -> {
                val sampleRate = extractSampleRate(lowerMime)
                wrapPcm16MonoAsWav(rawBytes, sampleRate)
            }
            else -> rawBytes
        }

        val finalTarget = when {
            hasRiffHeader || lowerMime.contains("wav") || lowerMime.contains("pcm") || lowerMime.contains("l16") -> targetFile
            lowerMime.contains("mpeg") || lowerMime.contains("mp3") -> File(targetFile.parentFile, targetFile.nameWithoutExtension + ".mp3")
            lowerMime.contains("ogg") -> File(targetFile.parentFile, targetFile.nameWithoutExtension + ".ogg")
            else -> targetFile
        }

        val tmpFile = File(finalTarget.parentFile, "${finalTarget.name}.tmp")
        tmpFile.writeBytes(bytesToWrite)
        if (finalTarget.exists()) finalTarget.delete()
        if (!tmpFile.renameTo(finalTarget)) {
            tmpFile.copyTo(finalTarget, overwrite = true)
            tmpFile.delete()
        }
        trimCacheIfNeeded()
        return finalTarget
    }

    private fun extractSampleRate(lowerMime: String): Int {
        val match = Regex("rate=(\\d+)").find(lowerMime)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(8_000, 48_000)
            ?: DEFAULT_PCM_SAMPLE_RATE
    }

    private fun wrapPcm16MonoAsWav(pcm: ByteArray, sampleRate: Int): ByteArray {
        val byteRate = sampleRate * 2 // mono 16-bit
        val totalDataLen = pcm.size + 36
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(1) // Mono
            putInt(sampleRate)
            putInt(byteRate)
            putShort(2) // Block align
            putShort(16) // Bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcm.size)
        }.array()
        return header + pcm
    }

    private suspend fun playAudioFile(file: File, runId: Long) = withContext(Dispatchers.IO) {
        val bytes = file.readBytes()
        if (bytes.isEmpty()) throw IllegalStateException("El archivo de audio guardado está vacío.")
        val isWav = bytes.size >= 44 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'A'.code.toByte() &&
            bytes[10] == 'V'.code.toByte() &&
            bytes[11] == 'E'.code.toByte()

        if (isWav) {
            playWavViaAudioTrack(bytes, runId)
        } else {
            playViaMediaPlayer(file, runId)
        }
    }

    private suspend fun playWavViaAudioTrack(wavBytes: ByteArray, runId: Long) {
        val sampleRate = ByteBuffer.wrap(wavBytes, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int
            .takeIf { it in 8_000..48_000 } ?: DEFAULT_PCM_SAMPLE_RATE
        val pcmOffset = findWavDataOffset(wavBytes)
        val pcmLength = (wavBytes.size - pcmOffset).coerceAtLeast(0)
        if (pcmLength <= 0) throw IllegalStateException("El WAV no contiene muestras de audio.")

        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val focusReq = requestTransientAudioFocus(audioAttrs)
        val track = AudioTrack.Builder()
            .setAudioAttributes(audioAttrs)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf * 2, sampleRate))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            abandonFocus(focusReq)
            throw IllegalStateException("No se pudo inicializar AudioTrack ($sampleRate Hz).")
        }

        try {
            if (currentRunId != runId) return
            activeTrack = track
            track.play()

            var offset = pcmOffset
            val end = pcmOffset + pcmLength
            val chunkSize = 4096
            while (offset < end && currentRunId == runId) {
                coroutineContext.ensureActive()
                val toWrite = minOf(chunkSize, end - offset)
                val written = track.write(wavBytes, offset, toWrite)
                if (written < 0) break
                if (written == 0) {
                    delay(10L)
                    continue
                }
                offset += written
            }

            if (currentRunId == runId) {
                val expectedFrames = pcmLength / 2L
                val maxWaitMs = ((expectedFrames * 1000L / sampleRate) + 1_500L).coerceAtMost(180_000L)
                val deadline = System.currentTimeMillis() + maxWaitMs
                while (currentRunId == runId && System.currentTimeMillis() < deadline) {
                    coroutineContext.ensureActive()
                    val head = runCatching { track.playbackHeadPosition.toLong() and 0xFFFFFFFFL }
                        .getOrDefault(expectedFrames)
                    if (head >= expectedFrames - 128L) break
                    delay(25L)
                }
            }
        } finally {
            if (activeTrack === track) activeTrack = null
            runCatching { track.stop() }
            runCatching { track.release() }
            abandonFocus(focusReq)
        }
    }

    private fun findWavDataOffset(wav: ByteArray): Int {
        var idx = 12
        while (idx + 8 <= wav.size) {
            val isData = wav[idx] == 'd'.code.toByte() &&
                wav[idx + 1] == 'a'.code.toByte() &&
                wav[idx + 2] == 't'.code.toByte() &&
                wav[idx + 3] == 'a'.code.toByte()
            val chunkSize = ByteBuffer.wrap(wav, idx + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (isData) return idx + 8
            if (chunkSize < 0) break
            idx += 8 + chunkSize
        }
        return 44.coerceAtMost(wav.size)
    }

    private suspend fun playViaMediaPlayer(file: File, runId: Long) {
        val done = CompletableDeferred<Unit>()
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val focusReq = requestTransientAudioFocus(audioAttrs)
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(audioAttrs)
            player.setDataSource(file.absolutePath)
            player.setOnCompletionListener { done.complete(Unit) }
            player.setOnErrorListener { _, what, extra ->
                done.completeExceptionally(IllegalStateException("MediaPlayer error ($what/$extra)"))
                true
            }
            player.prepare()
            if (currentRunId != runId) return
            activePlayer = player
            player.start()
            done.await()
        } finally {
            if (activePlayer === player) activePlayer = null
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.release() }
            abandonFocus(focusReq)
        }
    }

    private suspend fun speakWithAndroidTtsFallback(
        text: String,
        spec: GeminiVoiceSpec,
        runId: Long,
        eventKey: String,
        notice: String
    ) {
        if (currentRunId != runId) return
        _uiState.update {
            it.copy(
                isGenerating = false,
                isPlaying = true,
                usingAndroidFallback = true,
                playingFromCache = false,
                noticeMessage = notice,
                statusText = "Reproduciendo con voz de Android (respaldo)"
            )
        }

        val ready = ensureAndroidTtsReady()
        if (!ready) {
            throw IllegalStateException("$notice Tampoco se pudo inicializar Android TextToSpeech.")
        }
        val tts = synchronized(androidTtsLock) { androidTts }
            ?: throw IllegalStateException("$notice Android TextToSpeech no disponible.")

        val done = CompletableDeferred<Unit>()
        val utteranceId = "gemini_fb_${runId}_${System.currentTimeMillis()}"
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) {
                if (id == utteranceId) done.complete(Unit)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) {
                if (id == utteranceId) done.completeExceptionally(IllegalStateException("Android TTS falló al leer."))
            }

            override fun onError(id: String?, errorCode: Int) {
                if (id == utteranceId) done.completeExceptionally(IllegalStateException("Android TTS error=$errorCode."))
            }
        })

        tts.setPitch(spec.androidPitch)
        tts.setSpeechRate(spec.androidRate)
        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
        }
        val speakRes = tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (speakRes != TextToSpeech.SUCCESS) {
            throw IllegalStateException("$notice Android TTS devolvió código=$speakRes.")
        }

        try {
            withTimeoutOrNull(180_000L) {
                done.await()
            }
            markCompleted(runId, eventKey, "Leído con voz de Android (respaldo)")
        } catch (ce: CancellationException) {
            runCatching { tts.stop() }
            throw ce
        }
    }

    private suspend fun ensureAndroidTtsReady(): Boolean {
        val deferred = synchronized(androidTtsLock) {
            androidTtsReady ?: CompletableDeferred<Boolean>().also { created ->
                androidTtsReady = created
                androidTts = TextToSpeech(appContext) { status ->
                    val ok = status == TextToSpeech.SUCCESS
                    if (ok) {
                        val engine = androidTts
                        val spanishLocale = listOf(
                            Locale("es", "SV"),
                            Locale("es", "MX"),
                            Locale("es", "US"),
                            Locale("es", "ES"),
                            Locale("es")
                        ).firstOrNull { loc ->
                            val r = engine?.isLanguageAvailable(loc) ?: TextToSpeech.LANG_NOT_SUPPORTED
                            r >= TextToSpeech.LANG_AVAILABLE
                        } ?: Locale("es")
                        runCatching { engine?.language = spanishLocale }
                    }
                    created.complete(ok)
                }
            }
        }
        return withTimeoutOrNull(5_000L) { deferred.await() } ?: false
    }

    private fun classifyFallbackReason(t: Throwable): String {
        val rawMsg = t.message.orEmpty().lowercase(Locale.ROOT)
        return when {
            t is UnknownHostException || t is ConnectException || t is SocketTimeoutException ||
                "unable to resolve host" in rawMsg || "network" in rawMsg || "failed to connect" in rawMsg ->
                "Sin conexión a internet: usando voz de Android."
            t is QuotaExceededException || t is RequestTimeoutException ||
                (t is ServerException && (QUOTA_OR_TRANSIENT_REGEX.containsMatchIn(rawMsg) || QUOTA_PHRASES.any { it in rawMsg })) ||
                QUOTA_PHRASES.any { it in rawMsg } ->
                "Sin cuota o límite temporal en Gemini TTS: usando voz de Android."
            else -> {
                val short = t.message?.take(80)?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
                "Gemini TTS no disponible ($short): usando voz de Android."
            }
        }
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
    }

    private fun requestTransientAudioFocus(attrs: AudioAttributes): AudioFocusRequest? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener { }
                    .build()
                    .also { audioManager.requestAudioFocus(it) }
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                null
            }
        }.getOrNull()
    }

    private fun abandonFocus(focusReq: AudioFocusRequest?) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusReq != null) {
                audioManager.abandonAudioFocusRequest(focusReq)
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(null)
            }
        }
    }

    private fun resolveCacheFile(cleanedText: String, spec: GeminiVoiceSpec, isGreeting: Boolean): File {
        val hash = sha256Hex("$MODEL_ID|${spec.voiceName}|$cleanedText")
        val prefix = if (isGreeting) "intro_${spec.personality.id.lowercase(Locale.ROOT)}_" else "msg_"
        return File(cacheDir, "$prefix${hash.take(24)}.wav")
    }

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (b in digest) {
                append(String.format(Locale.US, "%02x", b))
            }
        }
    }

    private fun touchCacheFile(file: File) {
        runCatching { file.setLastModified(System.currentTimeMillis()) }
    }

    private fun countCachedFiles(): Int {
        if (!cacheDir.exists()) return 0
        return cacheDir.listFiles()?.count { it.isFile && !it.name.endsWith(".tmp") && it.length() > 44L } ?: 0
    }

    private fun trimCacheIfNeeded() {
        val files = cacheDir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".tmp") }
            ?.sortedBy { it.lastModified() }
            ?: return

        // Conserva siempre las presentaciones de los tutores para no gastar cuota al entrar.
        val regularFiles = files.filterNot { it.name.startsWith("intro_") }.toMutableList()
        var totalBytes = files.sumOf { it.length() }

        while (regularFiles.isNotEmpty() && (regularFiles.size > MAX_NON_INTRO_FILES || totalBytes > MAX_CACHE_BYTES)) {
            val oldest = regularFiles.removeAt(0)
            totalBytes -= oldest.length()
            oldest.delete()
        }
    }

    private fun cleanTextForSpeech(raw: String): String {
        return raw
            .replace(Regex("```[\\s\\S]*?```"), " ")
            .replace(Regex("`([^`]*)`"), "$1")
            .replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
            .replace(Regex("\\*([^*]+)\\*"), "$1")
            .replace(Regex("^#{1,6}\\s*", RegexOption.MULTILINE), "")
            .replace(Regex("[✅⚠️❌🎯💡📘📄🔍📝🐟]+"), " ")
            .replace(Regex("[\\uD83C-\\uDBFF\\uDC00-\\uDFFF]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_TEXT_CHARS)
    }
}

/** Detiene automáticamente el audio de Gemini TTS / Android TTS al salir de la pantalla. */
@Composable
fun StopGeminiTtsOnDispose(ownerId: String = "") {
    val context = LocalContext.current
    DisposableEffect(ownerId) {
        val service = GeminiTtsService.getInstance(context)
        onDispose {
            if (ownerId.isEmpty()) service.stop() else service.stopIfOwner(ownerId)
        }
    }
}
