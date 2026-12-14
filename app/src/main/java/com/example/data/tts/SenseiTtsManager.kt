package com.example.data.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.data.util.AppDiagnosticLogger
import com.example.model.TtsGender
import com.example.model.TtsVoiceProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

private const val TAG = "SenseiTtsManager"

private data class ResolvedVoiceSelection(
    val voice: Voice?,
    val usedFallback: Boolean,
    val description: String
)

class SenseiTtsManager(context: Context) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private var triedDefaultFallback = false
    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _activeMessageId = MutableStateFlow<String?>(null)
    val activeMessageId: StateFlow<String?> = _activeMessageId.asStateFlow()

    private val _ttsError = MutableStateFlow<String?>(null)
    val ttsError: StateFlow<String?> = _ttsError.asStateFlow()

    private val _activeVoiceLabel = MutableStateFlow("Inicializando voz española...")
    val activeVoiceLabel: StateFlow<String> = _activeVoiceLabel.asStateFlow()

    private var rankedSpanishVoices: List<Voice> = emptyList()
    private var resolvedAssignments: Map<TtsVoiceProfile, ResolvedVoiceSelection> = emptyMap()

    init {
        runCatching {
            // Prefer Google Speech Services engine for highest-quality Spanish neural voices
            tts = TextToSpeech(appContext, this, "com.google.android.tts")
        }.recoverCatching {
            triedDefaultFallback = true
            tts = TextToSpeech(appContext, this)
        }.onFailure {
            AppDiagnosticLogger.error(TAG, "No se pudo inicializar TextToSpeech", it)
            _ttsError.value = "El motor de voz del dispositivo no está disponible."
        }
    }

    override fun onInit(status: Int) {
        val engine = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            if (!triedDefaultFallback) {
                triedDefaultFallback = true
                AppDiagnosticLogger.warn(TAG, "Motor Google TTS devolvió status=$status; cambiando al motor predeterminado del sistema.")
                runCatching { engine.shutdown() }
                runCatching {
                    tts = TextToSpeech(appContext, this)
                }.onFailure {
                    _isReady.value = false
                    _ttsError.value = "No se pudo activar el motor de voz en este dispositivo."
                }
                return
            }
            AppDiagnosticLogger.error(TAG, "Motor TTS falló al inicializar (status=$status).")
            _isReady.value = false
            _ttsError.value = "No se pudo activar el motor de voz en este dispositivo."
            return
        }

        val spanishLocales = listOf(
            Locale("es", "MX"),
            Locale("es", "ES"),
            Locale("es", "US"),
            Locale("es")
        )
        val chosenLocale = spanishLocales.firstOrNull {
            engine.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE
        } ?: Locale.getDefault()

        val langResult = engine.setLanguage(chosenLocale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            _ttsError.value = "Idioma español de voz no instalado; se usará la voz predeterminada."
            AppDiagnosticLogger.warn(TAG, "Idioma español no disponible (result=$langResult).")
        }

        discoverAndAssignCharacterVoices(engine)

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _activeMessageId.value = utteranceId
            }

            override fun onDone(utteranceId: String?) {
                if (_activeMessageId.value == utteranceId) {
                    _activeMessageId.value = null
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (_activeMessageId.value == utteranceId) {
                    _activeMessageId.value = null
                }
            }
        })
        _isReady.value = true
    }

    private fun discoverAndAssignCharacterVoices(engine: TextToSpeech) {
        val allVoices = runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())
        val spanishCandidates = allVoices.filter { voice ->
            val isSpanish = voice.locale?.language.equals("es", ignoreCase = true)
            val notMissing = !voice.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
            isSpanish && notMissing
        }.sortedWith(
            compareByDescending<Voice> { it.quality }
                .thenByDescending { voiceScore(it) }
        )

        rankedSpanishVoices = spanishCandidates
        val malePool = spanishCandidates.filter { classifyVoiceGender(it) == TtsGender.MALE }
        val femalePool = spanishCandidates.filter { classifyVoiceGender(it) == TtsGender.FEMALE }

        // Assign Sofi (Female), Toshi (Male 1), Marco (Male 2) with explicit fallback if device lacks distinct voices
        val usedVoiceNames = mutableSetOf<String>()

        // 1. Sofi -> Female voice
        val sofiNative = femalePool.firstOrNull()
        val sofiSelected = sofiNative
            ?: spanishCandidates.lastOrNull()
        sofiSelected?.name?.let { usedVoiceNames.add(it) }
        val sofiRes = buildSelection(
            profile = TtsVoiceProfile.ANALYTIC_REVIEWER,
            voice = sofiSelected,
            usedFallback = sofiNative == null
        )

        // 2. Toshi -> Male voice 1 (distinct from Sofi)
        val toshiNative = malePool.firstOrNull { it.name !in usedVoiceNames }
            ?: malePool.firstOrNull()
        val toshiSelected = toshiNative
            ?: spanishCandidates.firstOrNull { it.name !in usedVoiceNames }
            ?: spanishCandidates.firstOrNull()
        toshiSelected?.name?.let { usedVoiceNames.add(it) }
        val toshiRes = buildSelection(
            profile = TtsVoiceProfile.STRICT_TUTOR,
            voice = toshiSelected,
            usedFallback = toshiNative == null
        )

        // 3. Marco -> Male voice 2 (distinct from both Toshi and Sofi whenever possible)
        val marcoNativeDistinct = malePool.firstOrNull { it.name !in usedVoiceNames }
        val marcoFallbackPool = spanishCandidates.firstOrNull { it.name !in usedVoiceNames }
            ?: malePool.getOrNull(1)
            ?: spanishCandidates.getOrNull(1)
            ?: toshiSelected
        val marcoSelected = marcoNativeDistinct ?: marcoFallbackPool
        val marcoFallbackUsed = marcoNativeDistinct == null || marcoSelected?.name == toshiSelected?.name
        val marcoRes = buildSelection(
            profile = TtsVoiceProfile.RAPID_COACH,
            voice = marcoSelected,
            usedFallback = marcoFallbackUsed
        )

        resolvedAssignments = mapOf(
            TtsVoiceProfile.STRICT_TUTOR to toshiRes,
            TtsVoiceProfile.ANALYTIC_REVIEWER to sofiRes,
            TtsVoiceProfile.RAPID_COACH to marcoRes
        )

        _activeVoiceLabel.value = toshiRes.description
        AppDiagnosticLogger.info(
            TAG,
            "Voces españolas disponibles=${spanishCandidates.size} (masc=${malePool.size}, fem=${femalePool.size}). " +
                "Toshi=[${toshiRes.description}], Sofi=[${sofiRes.description}], Marco=[${marcoRes.description}]"
        )
    }

    private fun buildSelection(
        profile: TtsVoiceProfile,
        voice: Voice?,
        usedFallback: Boolean
    ): ResolvedVoiceSelection {
        if (voice == null) {
            return ResolvedVoiceSelection(
                voice = null,
                usedFallback = true,
                description = "${profile.characterName} (${profile.gender.label}): Fallback pitch/cadencia sobre voz por defecto"
            )
        }
        val qualityLabel = when {
            voice.quality >= Voice.QUALITY_VERY_HIGH -> "Neural"
            voice.quality >= Voice.QUALITY_HIGH -> "Alta"
            else -> "Estándar"
        }
        val localeCode = voice.locale?.toLanguageTag() ?: "es"
        val modeNote = if (usedFallback) "Fallback tono/ritmo" else "${profile.gender.label} nativa"
        return ResolvedVoiceSelection(
            voice = voice,
            usedFallback = usedFallback,
            description = "${profile.characterName} • $modeNote ($localeCode, $qualityLabel)"
        )
    }

    private fun classifyVoiceGender(voice: Voice): TtsGender? {
        val n = voice.name.lowercase()
        // Explicit gender markers + known Google TTS Spanish voice identifiers
        val maleMarkers = listOf(
            "male", "hombre", "masc", "-eed-", "-eef-", "-esd-", "-esf-", "-sfe-",
            "-m0", "wavenet-b", "wavenet-d", "neural2-b", "neural2-d", "standard-b", "standard-d"
        )
        val femaleMarkers = listOf(
            "female", "mujer", "fem", "-eea-", "-eec-", "-sfb-", "-msg-", "-esb-",
            "-f0", "wavenet-a", "wavenet-c", "neural2-a", "neural2-c", "standard-a", "standard-c"
        )
        if (maleMarkers.any { it in n }) return TtsGender.MALE
        if (femaleMarkers.any { it in n }) return TtsGender.FEMALE
        return null
    }

    private fun voiceScore(voice: Voice): Int {
        var score = 0
        val nameLower = voice.name.lowercase()
        if ("network" in nameLower || "neural" in nameLower || "wavenet" in nameLower || "studio" in nameLower) {
            score += 40
        }
        if ("local" in nameLower && voice.quality >= Voice.QUALITY_HIGH) {
            score += 20
        }
        when (voice.locale?.country?.uppercase()) {
            "MX", "ES", "US" -> score += 15
            else -> score += 5
        }
        return score
    }

    fun updateActiveVoiceLabelForProfile(profile: TtsVoiceProfile) {
        resolvedAssignments[profile]?.let { sel ->
            _activeVoiceLabel.value = sel.description
        }
    }

    private fun formatForNaturalSpanishSpeech(rawText: String): String {
        return rawText
            .replace(Regex("[*_#`]"), " ")
            .replace(Regex("(?m)^\\s*[-•]+\\s*"), "")
            .replace("(a)", "Primero: ")
            .replace("(b)", "Segundo: ")
            .replace("(c)", "Tercero: ")
            .replace("•", ". ")
            .replace("\n", ". ")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }

    fun speak(
        messageId: String,
        text: String,
        voiceProfile: TtsVoiceProfile,
        userRate: Float
    ) {
        val engine = tts
        if (engine == null || !_isReady.value) {
            _ttsError.value = "Motor de voz aún inicializando o no disponible en este dispositivo."
            return
        }
        if (_activeMessageId.value == messageId) {
            stop()
            return
        }
        val naturalText = formatForNaturalSpanishSpeech(text)
        if (naturalText.isBlank()) return

        val selection = resolvedAssignments[voiceProfile]
        selection?.voice?.let { selectedVoice ->
            runCatching { engine.voice = selectedVoice }
        }
        if (selection != null) {
            _activeVoiceLabel.value = selection.description
        }

        // Apply profile pitch/cadence differentiation; widen slight pitch offset when falling back onto a shared voice
        val fallbackPitchOffset = if (selection?.usedFallback == true) {
            when (voiceProfile) {
                TtsVoiceProfile.STRICT_TUTOR -> -0.05f
                TtsVoiceProfile.ANALYTIC_REVIEWER -> +0.05f
                TtsVoiceProfile.RAPID_COACH -> +0.01f
            }
        } else 0f

        val finalPitch = (voiceProfile.pitch + fallbackPitchOffset).coerceIn(0.80f, 1.15f)
        val finalRate = (userRate * voiceProfile.rateMultiplier).coerceIn(0.75f, 1.38f)
        engine.setPitch(finalPitch)
        engine.setSpeechRate(finalRate)

        // Low-latency chunked streaming: split into short natural sentences so audio begins immediately
        val sentences = splitIntoLowLatencyChunks(naturalText)
        _activeMessageId.value = messageId
        val params = Bundle()
        sentences.forEachIndexed { index, chunk ->
            val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val chunkUtteranceId = if (index == sentences.lastIndex) messageId else "${messageId}_part_$index"
            engine.speak(chunk, queueMode, params, chunkUtteranceId)
        }
    }

    private fun splitIntoLowLatencyChunks(text: String): List<String> {
        val rawParts = text.split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (rawParts.isEmpty()) return listOf(text)
        // Keep first chunk short so TTS begins speaking with minimal latency
        val result = mutableListOf<String>()
        var current = StringBuilder()
        for (part in rawParts) {
            if (result.isEmpty() && current.isEmpty()) {
                result.add(part)
            } else if (current.length + part.length < 180) {
                if (current.isNotEmpty()) current.append(' ')
                current.append(part)
            } else {
                if (current.isNotEmpty()) result.add(current.toString())
                current = StringBuilder(part)
            }
        }
        if (current.isNotEmpty()) result.add(current.toString())
        return result.ifEmpty { listOf(text) }
    }

    fun stop() {
        runCatching { tts?.stop() }
        _activeMessageId.value = null
    }

    fun release() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        _activeMessageId.value = null
    }
}
