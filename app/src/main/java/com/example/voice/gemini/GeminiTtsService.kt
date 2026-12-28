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
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.SpeechMetadata
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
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
import kotlinx.coroutines.coroutineScope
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext

data class GeminiAvailableVoice(
    val name: String,
    val descriptorEs: String
)

data class GeminiVoiceSpec(
    val personality: AiPersonality,
    val voiceName: String,
    val genderLabel: String,
    val androidPitch: Float,
    val androidRate: Float,
    val stylePrompt: String = ""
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
    val modelId: String = GeminiTtsService.MODEL_ID,
    val voiceConfigVersion: Int = 0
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

        // Modelo de Gemini TTS de baja latencia con soporte de streaming PCM en tiempo real.
        const val MODEL_ID = "gemini-3.8-flash-lite-tts"

        private const val PREFS_NAME = "gemini_tts_service_prefs"
        private const val KEY_AUTO_READ = "auto_read_enabled"
        private const val KEY_CACHE_SCHEMA_VERSION = "cache_schema_version"
        private const val CACHE_SCHEMA_VERSION = "v2_verbatim"
        private const val CACHE_DIR_NAME = "gemini_tts_cache"
        private const val MAX_NON_INTRO_FILES = 80
        private const val MAX_CACHE_BYTES = 48L * 1024L * 1024L
        private const val DEFAULT_PCM_SAMPLE_RATE = 24_000
        private const val FIRST_CHUNK_TIMEOUT_MS = 20_000L
        private const val CHUNK_STALL_TIMEOUT_MS = 25_000L
        private const val STREAM_PREBUFFER_BYTES = 9_600 // ~200 ms a 24 kHz mono 16-bit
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

        /** 30 voces oficiales disponibles en Gemini TTS (`gemini-3.8-flash-lite-tts`). */
        val AVAILABLE_VOICES: List<GeminiAvailableVoice> = listOf(
            GeminiAvailableVoice("Zephyr", "Brillante"),
            GeminiAvailableVoice("Puck", "Animada"),
            GeminiAvailableVoice("Charon", "Informativa"),
            GeminiAvailableVoice("Kore", "Firme"),
            GeminiAvailableVoice("Fenrir", "Emocionada"),
            GeminiAvailableVoice("Leda", "Juvenil"),
            GeminiAvailableVoice("Orus", "Firme"),
            GeminiAvailableVoice("Aoede", "Ligera"),
            GeminiAvailableVoice("Callirrhoe", "Relajada"),
            GeminiAvailableVoice("Autonoe", "Brillante"),
            GeminiAvailableVoice("Enceladus", "Aireada"),
            GeminiAvailableVoice("Iapetus", "Clara"),
            GeminiAvailableVoice("Umbriel", "Relajada"),
            GeminiAvailableVoice("Algieba", "Suave"),
            GeminiAvailableVoice("Despina", "Suave"),
            GeminiAvailableVoice("Erinome", "Clara"),
            GeminiAvailableVoice("Algenib", "Grave"),
            GeminiAvailableVoice("Rasalgethi", "Informativa"),
            GeminiAvailableVoice("Laomedeia", "Animada"),
            GeminiAvailableVoice("Achernar", "Suave"),
            GeminiAvailableVoice("Alnilam", "Firme"),
            GeminiAvailableVoice("Schedar", "Pareja"),
            GeminiAvailableVoice("Gacrux", "Madura"),
            GeminiAvailableVoice("Pulcherrima", "Directa"),
            GeminiAvailableVoice("Achird", "Amigable"),
            GeminiAvailableVoice("Zubenelgenubi", "Casual"),
            GeminiAvailableVoice("Vindemiatrix", "Gentil"),
            GeminiAvailableVoice("Sadachbia", "Vivaz"),
            GeminiAvailableVoice("Sadaltager", "Conocedora"),
            GeminiAvailableVoice("Sulafat", "Cálida")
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

        /**
         * Saludo estable de cada tutor para guardar su audio una sola vez en el teléfono
         * y reutilizarlo sin gastar cuota aunque cambien los PDFs o temas activos.
         */
        fun defaultGreetingText(personality: AiPersonality, profanityIntensity: Int = 1): String {
            return when (personality) {
                AiPersonality.STRICT_DRILL -> when (profanityIntensity.coerceIn(1, 3)) {
                    3 -> "Soy Dr. Toshiro Nakamura. Vamos directo al punto: aquí no solapo excusas ni respuestas mediocres; si fallas te lo diré sin filtro y con sarcasmo antes de explicártelo con precisión. A ver, demuestra qué sabes."
                    2 -> "Soy Dr. Toshiro Nakamura. Aquí no venimos a pasear: espero respuestas precisas y fundamentadas; si fallas, seré duro y directo antes de corregirte paso a paso. ¿Qué quieres atacar primero?"
                    else -> "Soy Dr. Toshiro Nakamura. Vamos con buena actitud, pero con estándar alto: sin rodeos, dime qué duda tienes o ponte a prueba y yo me aseguro de que lo domines."
                }
                AiPersonality.CALM_MENTOR ->
                    "¡Hola! Qué gusto estudiar contigo, soy la Dra. Sofía Méndez. Vamos paso a paso y sin prisas: dime qué parte quieres revisar y nos aseguramos juntos de que todo quede clarísimo."
                AiPersonality.OPTIMISTIC_COACH ->
                    "¡Qué tal! Soy el Dr. Marco Rivas. Dime qué te cuesta fijar y lo volvemos inolvidable con trucos de memoria y comparaciones sencillas."
                AiPersonality.CLINICAL_CASES ->
                    "Hola, soy la Dra. Valeria Castellanos. Pasemos visita: elige un tema y lo aterrizamos con un caso clínico inventado fiel a tu material."
                AiPersonality.COMPETITIVE_COACH ->
                    "¡En sus marcas! Soy la Dra. Camila Herrera. Vamos a buscar precisión en cada detalle y a superar tu marca personal. ¿Por qué tema arrancamos?"
                AiPersonality.KIND_PSYCHOLOGIST ->
                    "Hola, me alegra acompañarte hoy. Soy Psicólogo Diego. Vamos a estudiar con calma, ejemplos claros y pausas cuando lo necesites."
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

    init {
        invalidateLegacyPromptCacheIfNeeded()
    }

    private val _uiState = MutableStateFlow(
        GeminiTtsUiState(
            autoReadEnabled = prefs.getBoolean(KEY_AUTO_READ, true),
            cachedClipsCount = countCachedFiles()
        )
    )
    val uiState: StateFlow<GeminiTtsUiState> = _uiState.asStateFlow()

    /**
     * Borra todos los audios guardados (incluidos los saludos) que se generaron con
     * la instrucción anterior en texto plano, sin generar ningún audio nuevo.
     */
    private fun invalidateLegacyPromptCacheIfNeeded() {
        val currentVersion = prefs.getString(KEY_CACHE_SCHEMA_VERSION, null)
        if (currentVersion == CACHE_SCHEMA_VERSION) return
        cacheDir.listFiles()?.forEach { file ->
            if (file.isFile) {
                runCatching { file.delete() }
            }
        }
        prefs.edit().putString(KEY_CACHE_SCHEMA_VERSION, CACHE_SCHEMA_VERSION).apply()
    }

    private fun voiceOverrideKey(personality: AiPersonality): String = "voice_override_${personality.id}"
    private fun styleOverrideKey(personality: AiPersonality): String = "style_override_${personality.id}"
    private fun greetingOverrideKey(personality: AiPersonality): String = "greeting_override_${personality.id}"

    fun voiceSpecFor(personality: AiPersonality): GeminiVoiceSpec {
        val base = VOICE_SPECS[personality] ?: VOICE_SPECS.getValue(AiPersonality.STRICT_DRILL)
        val savedVoice = prefs.getString(voiceOverrideKey(personality), null)
            ?.trim()
            ?.takeIf { candidate -> AVAILABLE_VOICES.any { it.name == candidate } }
        val savedStyle = prefs.getString(styleOverrideKey(personality), "")?.trim().orEmpty()
        return base.copy(
            voiceName = savedVoice ?: base.voiceName,
            stylePrompt = savedStyle
        )
    }

    fun greetingTextFor(personality: AiPersonality, profanityIntensity: Int = 1): String {
        val custom = prefs.getString(greetingOverrideKey(personality), null)?.trim()
        return if (!custom.isNullOrEmpty()) custom else defaultGreetingText(personality, profanityIntensity)
    }

    fun hasCustomVoiceSettings(personality: AiPersonality): Boolean {
        return !prefs.getString(voiceOverrideKey(personality), null).isNullOrBlank() ||
            !prefs.getString(styleOverrideKey(personality), null).isNullOrBlank() ||
            !prefs.getString(greetingOverrideKey(personality), null).isNullOrBlank()
    }

    /**
     * Guarda la voz, estilo y texto de saludo del tutor en el teléfono.
     * Solo borra el audio de saludo previo si cambió la voz, el estilo o el texto,
     * evitando pedirlo de nuevo a Gemini cuando no hubo cambios.
     */
    fun saveVoiceSettings(
        personality: AiPersonality,
        voiceName: String,
        stylePrompt: String,
        greetingText: String,
        profanityIntensity: Int = 1
    ): Boolean {
        val prevSpec = voiceSpecFor(personality)
        val prevGreeting = greetingTextFor(personality, profanityIntensity).trim()

        val defaultVoice = (VOICE_SPECS[personality] ?: VOICE_SPECS.getValue(AiPersonality.STRICT_DRILL)).voiceName
        val validVoice = voiceName.trim()
            .takeIf { candidate -> AVAILABLE_VOICES.any { it.name == candidate } }
            ?: prevSpec.voiceName
        val cleanStyle = stylePrompt.trim()
        val defaultGreeting = defaultGreetingText(personality, profanityIntensity).trim()
        val trimmedGreeting = greetingText.trim()
        val effectiveGreeting = if (trimmedGreeting.isEmpty()) defaultGreeting else trimmedGreeting

        val changed = prevSpec.voiceName != validVoice ||
            prevSpec.stylePrompt.trim() != cleanStyle ||
            prevGreeting != effectiveGreeting

        val editor = prefs.edit()
        if (validVoice == defaultVoice) {
            editor.remove(voiceOverrideKey(personality))
        } else {
            editor.putString(voiceOverrideKey(personality), validVoice)
        }
        if (cleanStyle.isEmpty()) {
            editor.remove(styleOverrideKey(personality))
        } else {
            editor.putString(styleOverrideKey(personality), cleanStyle)
        }
        if (effectiveGreeting == defaultGreeting) {
            editor.remove(greetingOverrideKey(personality))
        } else {
            editor.putString(greetingOverrideKey(personality), effectiveGreeting)
        }
        editor.apply()

        if (changed) {
            deleteGreetingCacheFor(personality)
        }

        _uiState.update {
            it.copy(
                voiceConfigVersion = it.voiceConfigVersion + 1,
                cachedClipsCount = countCachedFiles(),
                statusText = if (changed) {
                    "Voz guardada para ${personality.characterName} ($validVoice)"
                } else {
                    "Sin cambios: audio guardado conservado (${personality.characterName})"
                }
            )
        }
        return changed
    }

    fun resetVoiceSettings(personality: AiPersonality) {
        val hadCustom = hasCustomVoiceSettings(personality)
        prefs.edit()
            .remove(voiceOverrideKey(personality))
            .remove(styleOverrideKey(personality))
            .remove(greetingOverrideKey(personality))
            .apply()
        if (hadCustom) {
            deleteGreetingCacheFor(personality)
        }
        val defaultSpec = VOICE_SPECS[personality] ?: VOICE_SPECS.getValue(AiPersonality.STRICT_DRILL)
        _uiState.update {
            it.copy(
                voiceConfigVersion = it.voiceConfigVersion + 1,
                cachedClipsCount = countCachedFiles(),
                statusText = "Voz restablecida para ${personality.characterName} (${defaultSpec.voiceName})"
            )
        }
    }

    private fun deleteGreetingCacheFor(personality: AiPersonality) {
        val prefix = "intro_${personality.id.lowercase(Locale.ROOT)}_"
        cacheDir.listFiles()
            ?.filter { it.isFile && it.name.startsWith(prefix) }
            ?.forEach { runCatching { it.delete() } }
    }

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

    fun hasCachedAudioWithOverride(
        text: String,
        personality: AiPersonality,
        voiceName: String,
        stylePrompt: String,
        isGreeting: Boolean = false
    ): Boolean {
        val cleaned = cleanTextForSpeech(text)
        if (cleaned.isEmpty()) return false
        val base = voiceSpecFor(personality)
        val validVoice = voiceName.trim()
            .takeIf { candidate -> AVAILABLE_VOICES.any { it.name == candidate } }
            ?: base.voiceName
        val draftSpec = base.copy(voiceName = validVoice, stylePrompt = stylePrompt.trim())
        val file = resolveCacheFile(cleaned, draftSpec, isGreeting)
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
        speakInternal(
            text = text,
            spec = voiceSpecFor(personality),
            eventKey = eventKey,
            isGreeting = isGreeting,
            ignoreAutoReadFlag = ignoreAutoReadFlag,
            ownerId = ownerId
        )
    }

    /** Permite probar una voz, estilo y texto antes de guardarlos usando el mismo servicio y streaming. */
    fun speakWithOverride(
        text: String,
        personality: AiPersonality,
        voiceName: String,
        stylePrompt: String,
        eventKey: String = "",
        isGreeting: Boolean = false,
        ownerId: String = ""
    ) {
        val base = voiceSpecFor(personality)
        val validVoice = voiceName.trim()
            .takeIf { candidate -> AVAILABLE_VOICES.any { it.name == candidate } }
            ?: base.voiceName
        speakInternal(
            text = text,
            spec = base.copy(voiceName = validVoice, stylePrompt = stylePrompt.trim()),
            eventKey = eventKey,
            isGreeting = isGreeting,
            ignoreAutoReadFlag = true,
            ownerId = ownerId
        )
    }

    private fun speakInternal(
        text: String,
        spec: GeminiVoiceSpec,
        eventKey: String,
        isGreeting: Boolean,
        ignoreAutoReadFlag: Boolean,
        ownerId: String
    ) {
        val cleaned = cleanTextForSpeech(text)
        if (cleaned.isEmpty()) return

        val personality = spec.personality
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

                val streamOutcome = try {
                    streamAndPlayWithGemini(
                        text = cleaned,
                        spec = spec,
                        cacheFile = cacheFile,
                        runId = runId
                    )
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
                    if (currentRunId != runId) return@launch
                    val notice = classifyFallbackReason(t)
                    Log.e(TAG, "Gemini TTS streaming falló (${spec.voiceName}): ${t.message}", t)
                    AppDiagnosticLogger.warn(TAG, "Gemini TTS respaldo Android (${spec.voiceName}): ${t.message}")
                    speakWithAndroidTtsFallback(cleaned, spec, runId, eventKey, notice)
                    return@launch
                }

                if (currentRunId != runId) return@launch

                if (streamOutcome.savedFile != null) {
                    _uiState.update {
                        it.copy(
                            isGenerating = false,
                            isPlaying = false,
                            playingFromCache = false,
                            usingAndroidFallback = false,
                            cachedClipsCount = countCachedFiles(),
                            completedEventKey = if (eventKey.isNotEmpty()) eventKey else it.completedEventKey,
                            statusText = "Listo • guardado (${spec.voiceName})"
                        )
                    }
                } else if (streamOutcome.playedAudio) {
                    markCompleted(runId, eventKey, "Listo (${spec.voiceName})")
                }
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

    private data class StreamPlayOutcome(
        val playedAudio: Boolean,
        val savedFile: File?
    )

    private class StreamStallException(message: String) : Exception(message)

    /**
     * Genera audio con `gemini-3.8-flash-lite-tts` en streaming (`generateContentStream`)
     * y empieza a reproducir por `AudioTrack` apenas llega el primer bloque de PCM,
     * guardando al final el WAV completo en caché local sin gastar cuota en repeticiones.
     */
    private suspend fun streamAndPlayWithGemini(
        text: String,
        spec: GeminiVoiceSpec,
        cacheFile: File,
        runId: Long
    ): StreamPlayOutcome = withContext(Dispatchers.IO) {
        ensureFirebaseReady()
        val model = getOrCreateModel(spec.voiceName)
        val chunks = splitIntoTtsChunks(text, MAX_CHUNK_CHARS)
        if (chunks.isEmpty()) {
            throw IllegalStateException("No hay texto para sintetizar.")
        }

        val pcmAccumulator = ByteArrayOutputStream()
        val nonPcmAccumulator = ByteArrayOutputStream()
        val prebuffer = ByteArrayOutputStream()
        var pendingByte: Byte? = null
        var detectedRate = DEFAULT_PCM_SAMPLE_RATE
        var detectedMime = "audio/L16;codec=pcm;rate=$DEFAULT_PCM_SAMPLE_RATE"
        var nonPcmMode = false
        var formatDetected = false
        var track: AudioTrack? = null
        var focusReq: AudioFocusRequest? = null
        var totalPcmWritten = 0L
        var trackStarted = false
        var receivedAnyAudio = false

        fun ensureTrackInitialized(sampleRate: Int): AudioTrack {
            track?.let { return it }
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)
            val bufferBytes = maxOf(minBuf * 4, sampleRate * 2) // ~1 s de margen para evitar cortes
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            focusReq = requestTransientAudioFocus(audioAttrs)
            val created = AudioTrack.Builder()
                .setAudioAttributes(audioAttrs)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            if (created.state != AudioTrack.STATE_INITIALIZED) {
                created.release()
                abandonFocus(focusReq)
                focusReq = null
                throw IllegalStateException("No se pudo inicializar AudioTrack ($sampleRate Hz).")
            }
            activeTrack = created
            track = created
            return created
        }

        fun writeAlignedPcmToTrack(rawChunk: ByteArray, startOffset: Int, endOffset: Int) {
            if (startOffset >= endOffset || currentRunId != runId) return
            val rawLen = endOffset - startOffset
            val combinedLen = rawLen + if (pendingByte != null) 1 else 0
            val buf = ByteArray(combinedLen)
            var writePos = 0
            pendingByte?.let {
                buf[0] = it
                writePos = 1
                pendingByte = null
            }
            System.arraycopy(rawChunk, startOffset, buf, writePos, rawLen)

            val alignedLen = if (buf.size % 2 != 0) {
                pendingByte = buf[buf.lastIndex]
                buf.size - 1
            } else {
                buf.size
            }
            if (alignedLen <= 0) return

            pcmAccumulator.write(buf, 0, alignedLen)

            val t = ensureTrackInitialized(detectedRate)
            if (!trackStarted) {
                prebuffer.write(buf, 0, alignedLen)
                if (prebuffer.size() >= STREAM_PREBUFFER_BYTES) {
                    if (currentRunId != runId) return
                    val initialBytes = prebuffer.toByteArray()
                    prebuffer.reset()
                    t.play()
                    trackStarted = true
                    _uiState.update {
                        it.copy(
                            isGenerating = false,
                            isPlaying = true,
                            playingFromCache = false,
                            usingAndroidFallback = false,
                            statusText = "Reproduciendo Gemini en streaming (${spec.voiceName})"
                        )
                    }
                    var off = 0
                    while (off < initialBytes.size && currentRunId == runId) {
                        val w = t.write(initialBytes, off, minOf(4096, initialBytes.size - off))
                        if (w < 0) break
                        if (w == 0) {
                            Thread.sleep(8L)
                            continue
                        }
                        off += w
                        totalPcmWritten += w
                    }
                }
                return
            }

            var off = 0
            while (off < alignedLen && currentRunId == runId) {
                val w = t.write(buf, off, minOf(4096, alignedLen - off))
                if (w < 0) break
                if (w == 0) {
                    Thread.sleep(8L)
                    continue
                }
                off += w
                totalPcmWritten += w
            }
        }

        try {
            for (chunkText in chunks) {
                coroutineContext.ensureActive()
                if (currentRunId != runId) break
                val speechContent = buildSpeechContent(chunkText, spec.stylePrompt)
                val chunkStartAt = System.currentTimeMillis()
                val lastAudioAt = AtomicLong(chunkStartAt)
                val chunkReceivedAudio = AtomicBoolean(false)
                val stalledReason = AtomicReference<String?>(null)

                coroutineScope {
                    val collectJob = launch {
                        model.generateContentStream(speechContent).collect { response ->
                            coroutineContext.ensureActive()
                            if (currentRunId != runId) return@collect

                            val audioParts = response.inlineDataParts.filter { part ->
                                part.inlineData.isNotEmpty() &&
                                    (part.mimeType.isBlank() || part.mimeType.startsWith("audio/", ignoreCase = true))
                            }
                            for (part in audioParts) {
                                val bytes = part.inlineData
                                if (bytes.isEmpty()) continue
                                receivedAnyAudio = true
                                chunkReceivedAudio.set(true)
                                lastAudioAt.set(System.currentTimeMillis())

                                val lowerMime = part.mimeType.lowercase(Locale.ROOT)
                                val isRiff = bytes.size >= 44 &&
                                    bytes[0] == 'R'.code.toByte() &&
                                    bytes[1] == 'I'.code.toByte() &&
                                    bytes[2] == 'F'.code.toByte() &&
                                    bytes[3] == 'F'.code.toByte()

                                if (!formatDetected) {
                                    formatDetected = true
                                    val isCompressed = lowerMime.contains("mpeg") ||
                                        lowerMime.contains("mp3") ||
                                        lowerMime.contains("ogg") ||
                                        lowerMime.contains("aac") ||
                                        lowerMime.contains("opus")
                                    if (isCompressed) {
                                        nonPcmMode = true
                                        detectedMime = part.mimeType
                                    } else {
                                        nonPcmMode = false
                                        detectedRate = if (isRiff) {
                                            ByteBuffer.wrap(bytes, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int
                                                .takeIf { it in 8_000..48_000 } ?: DEFAULT_PCM_SAMPLE_RATE
                                        } else {
                                            extractSampleRate(lowerMime)
                                        }
                                        detectedMime = "audio/L16;codec=pcm;rate=$detectedRate"
                                    }
                                }

                                if (nonPcmMode) {
                                    nonPcmAccumulator.write(bytes)
                                } else {
                                    val dataStart = if (isRiff) findWavDataOffset(bytes) else 0
                                    writeAlignedPcmToTrack(bytes, dataStart, bytes.size)
                                }
                            }
                        }
                    }

                    val watchdogJob = launch {
                        while (collectJob.isActive && currentRunId == runId) {
                            delay(500L)
                            val elapsed = System.currentTimeMillis() - lastAudioAt.get()
                            val limit = if (!chunkReceivedAudio.get()) FIRST_CHUNK_TIMEOUT_MS else CHUNK_STALL_TIMEOUT_MS
                            if (elapsed >= limit) {
                                val reason = if (!chunkReceivedAudio.get()) {
                                    "Gemini TTS tardó demasiado en iniciar el audio."
                                } else {
                                    "La conexión de audio se detuvo durante la lectura."
                                }
                                stalledReason.set(reason)
                                collectJob.cancel(CancellationException(reason))
                                break
                            }
                        }
                    }

                    try {
                        collectJob.join()
                    } finally {
                        watchdogJob.cancel()
                    }
                    stalledReason.get()?.let { throw StreamStallException(it) }
                }
            }

            if (currentRunId != runId) {
                return@withContext StreamPlayOutcome(playedAudio = trackStarted, savedFile = null)
            }
            if (!receivedAnyAudio) {
                throw IllegalStateException("Gemini TTS no devolvió datos de audio.")
            }

            if (nonPcmMode) {
                val saved = persistAudioToCache(cacheFile, nonPcmAccumulator.toByteArray(), detectedMime)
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
                playAudioFile(saved, runId)
                return@withContext StreamPlayOutcome(playedAudio = true, savedFile = saved)
            }

            // Si el audio fue muy corto y no alcanzó el prebuffer, reproducirlo ahora sin perder ni una muestra.
            val t = track
            if (t != null && !trackStarted && prebuffer.size() > 0 && currentRunId == runId) {
                val remainingBytes = prebuffer.toByteArray()
                prebuffer.reset()
                t.play()
                trackStarted = true
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        isPlaying = true,
                        playingFromCache = false,
                        usingAndroidFallback = false,
                        statusText = "Reproduciendo Gemini (${spec.voiceName})"
                    )
                }
                var off = 0
                while (off < remainingBytes.size && currentRunId == runId) {
                    val w = t.write(remainingBytes, off, minOf(4096, remainingBytes.size - off))
                    if (w < 0) break
                    if (w == 0) {
                        Thread.sleep(8L)
                        continue
                    }
                    off += w
                    totalPcmWritten += w
                }
            }

            // Persistimos el WAV completo mientras AudioTrack termina de drenar el último buffer.
            val savedFile = if (pcmAccumulator.size() > 0 && currentRunId == runId) {
                runCatching {
                    persistAudioToCache(cacheFile, pcmAccumulator.toByteArray(), detectedMime)
                }.onFailure { err ->
                    Log.w(TAG, "No se pudo guardar audio Gemini en caché: ${err.message}")
                }.getOrNull()
            } else {
                null
            }

            if (t != null && trackStarted && currentRunId == runId) {
                val expectedFrames = totalPcmWritten / 2L
                val maxWaitMs = ((expectedFrames * 1000L / detectedRate) + 1_500L).coerceAtMost(180_000L)
                val deadline = System.currentTimeMillis() + maxWaitMs
                while (currentRunId == runId && System.currentTimeMillis() < deadline) {
                    coroutineContext.ensureActive()
                    val head = runCatching { t.playbackHeadPosition.toLong() and 0xFFFFFFFFL }
                        .getOrDefault(expectedFrames)
                    if (head >= expectedFrames - 128L) break
                    delay(25L)
                }
            }

            StreamPlayOutcome(playedAudio = trackStarted, savedFile = savedFile)
        } catch (t: Throwable) {
            // Si ya empezó a sonar en streaming y falló a mitad, no duplicamos con Android TTS encima.
            if (trackStarted && t !is CancellationException && currentRunId == runId) {
                Log.w(TAG, "Corte durante streaming Gemini TTS: ${t.message}", t)
                _uiState.update {
                    it.copy(
                        noticeMessage = "Audio interrumpido: ${t.message ?: "conexión inestable"}",
                        statusText = "Audio interrumpido"
                    )
                }
                return@withContext StreamPlayOutcome(playedAudio = true, savedFile = null)
            }
            throw t
        } finally {
            track?.let { active ->
                if (activeTrack === active) activeTrack = null
                runCatching { active.stop() }
                runCatching { active.release() }
            }
            focusReq?.let { abandonFocus(it) }
        }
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

    private fun buildSpeechContent(chunkText: String, stylePrompt: String): Content {
        val cleanStyle = stylePrompt.trim()
        return content("user") {
            if (cleanStyle.isEmpty()) {
                text(chunkText)
            } else {
                text(chunkText, SpeechMetadata(style = cleanStyle))
            }
        }
    }

    private fun resolveCacheFile(cleanedText: String, spec: GeminiVoiceSpec, isGreeting: Boolean): File {
        val cleanStyle = spec.stylePrompt.trim()
        val keyMaterial = if (cleanStyle.isEmpty()) {
            "$CACHE_SCHEMA_VERSION|$MODEL_ID|${spec.voiceName}|$cleanedText"
        } else {
            "$CACHE_SCHEMA_VERSION|$MODEL_ID|${spec.voiceName}|$cleanStyle|$cleanedText"
        }
        val hash = sha256Hex(keyMaterial)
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
