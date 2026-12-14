package com.example.data.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.data.ai.configureAppCheck
import com.example.data.util.AppDiagnosticLogger
import com.example.model.TtsGender
import com.example.model.TtsVoiceProfile
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.LiveServerContent
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.Voice as GeminiVoice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.liveGenerationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

private const val TAG = "SenseiTtsManager"
private const val GEMINI_AUDIO_SAMPLE_RATE = 24_000
private val GEMINI_AUDIO_MODEL_CANDIDATES = listOf(
    "gemini-3.1-flash-live-preview",
    "gemini-2.5-flash-native-audio-preview-12-2025"
)

private data class ResolvedVoiceSelection(
    val voice: Voice?,
    val usedFallback: Boolean,
    val description: String
)

@OptIn(PublicPreviewAPI::class)
class SenseiTtsManager(context: Context) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
    private var resolvedOfflineAssignments: Map<TtsVoiceProfile, ResolvedVoiceSelection> = emptyMap()

    private var geminiAudioJob: Job? = null
    private var activeLiveSession: LiveSession? = null
    private var activeAudioTrack: AudioTrack? = null

    init {
        runCatching {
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
                AppDiagnosticLogger.warn(TAG, "Motor Google TTS devolvió status=$status; cambiando al motor predeterminado.")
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
                if (geminiAudioJob?.isActive != true) {
                    val baseId = utteranceId?.substringBefore("_part_")?.substringBefore("_pause_")
                    _activeMessageId.value = baseId ?: utteranceId
                }
            }

            override fun onDone(utteranceId: String?) {
                if (geminiAudioJob?.isActive != true && _activeMessageId.value == utteranceId) {
                    _activeMessageId.value = null
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (geminiAudioJob?.isActive != true) {
                    val baseId = utteranceId?.substringBefore("_part_")?.substringBefore("_pause_")
                    if (_activeMessageId.value == utteranceId || _activeMessageId.value == baseId) {
                        _activeMessageId.value = null
                    }
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                if (geminiAudioJob?.isActive != true) {
                    val baseId = utteranceId?.substringBefore("_part_")?.substringBefore("_pause_")
                    if (_activeMessageId.value == utteranceId || _activeMessageId.value == baseId) {
                        _activeMessageId.value = null
                    }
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
        resolvedAssignments = assignVoicesFromPool(spanishCandidates, offlineOnly = false)
        val localInstalledCandidates = spanishCandidates.filter { !it.isNetworkConnectionRequired }
        resolvedOfflineAssignments = assignVoicesFromPool(
            localInstalledCandidates.ifEmpty { spanishCandidates },
            offlineOnly = true
        )

        _activeVoiceLabel.value = resolvedAssignments[TtsVoiceProfile.STRICT_TUTOR]?.description
            ?: "Voz española"
        AppDiagnosticLogger.info(
            TAG,
            "Voces españolas=${spanishCandidates.size}, locales instaladas=${localInstalledCandidates.size}."
        )
    }

    private fun assignVoicesFromPool(
        pool: List<Voice>,
        offlineOnly: Boolean
    ): Map<TtsVoiceProfile, ResolvedVoiceSelection> {
        val malePool = pool.filter { classifyVoiceGender(it) == TtsGender.MALE }
        val femalePool = pool.filter { classifyVoiceGender(it) == TtsGender.FEMALE }
        val usedVoiceNames = mutableSetOf<String>()

        val sofiNative = femalePool.firstOrNull()
        val sofiSelected = sofiNative ?: pool.lastOrNull()
        sofiSelected?.name?.let { usedVoiceNames.add(it) }
        val sofiRes = buildSelection(TtsVoiceProfile.ANALYTIC_REVIEWER, sofiSelected, sofiNative == null, offlineOnly)

        val toshiNative = malePool.firstOrNull { it.name !in usedVoiceNames } ?: malePool.firstOrNull()
        val toshiSelected = toshiNative ?: pool.firstOrNull { it.name !in usedVoiceNames } ?: pool.firstOrNull()
        toshiSelected?.name?.let { usedVoiceNames.add(it) }
        val toshiRes = buildSelection(TtsVoiceProfile.STRICT_TUTOR, toshiSelected, toshiNative == null, offlineOnly)

        val marcoNative = malePool.firstOrNull { it.name !in usedVoiceNames }
        val marcoSelected = marcoNative
            ?: pool.firstOrNull { it.name !in usedVoiceNames }
            ?: malePool.getOrNull(1)
            ?: pool.getOrNull(1)
            ?: toshiSelected
        val marcoRes = buildSelection(
            TtsVoiceProfile.RAPID_COACH,
            marcoSelected,
            marcoNative == null || marcoSelected?.name == toshiSelected?.name,
            offlineOnly
        )

        return mapOf(
            TtsVoiceProfile.STRICT_TUTOR to toshiRes,
            TtsVoiceProfile.ANALYTIC_REVIEWER to sofiRes,
            TtsVoiceProfile.RAPID_COACH to marcoRes
        )
    }

    private fun buildSelection(
        profile: TtsVoiceProfile,
        voice: Voice?,
        usedFallback: Boolean,
        offlineOnly: Boolean
    ): ResolvedVoiceSelection {
        if (voice == null) {
            return ResolvedVoiceSelection(
                voice = null,
                usedFallback = true,
                description = "${profile.characterName} (${profile.gender.label}): Voz española del sistema"
            )
        }
        val qualityLabel = when {
            voice.quality >= Voice.QUALITY_VERY_HIGH -> "Neural"
            voice.quality >= Voice.QUALITY_HIGH -> "Alta"
            else -> "Estándar"
        }
        val localeCode = voice.locale?.toLanguageTag() ?: "es"
        val scopeLabel = if (offlineOnly || !voice.isNetworkConnectionRequired) "Local" else "Red"
        val modeNote = if (usedFallback) "$scopeLabel tono/ritmo" else "${profile.gender.label} $scopeLabel"
        return ResolvedVoiceSelection(
            voice = voice,
            usedFallback = usedFallback,
            description = "${profile.characterName} • $modeNote ($localeCode, $qualityLabel)"
        )
    }

    private fun classifyVoiceGender(voice: Voice): TtsGender? {
        val n = voice.name.lowercase()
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
        if ("neural" in nameLower || "wavenet" in nameLower || "studio" in nameLower) score += 45
        if (!voice.isNetworkConnectionRequired && voice.quality >= Voice.QUALITY_HIGH) score += 30
        if ("local" in nameLower) score += 15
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
            .replace("(a)", "Primero, ")
            .replace("(b)", "Segundo, ")
            .replace("(c)", "Tercero, ")
            .replace(":", ", ")
            .replace(";", ", ")
            .replace("•", ". ")
            .replace(Regex("\\n{2,}"), "\n")
            .replace(Regex("[ \\t]{2,}"), " ")
            .trim()
    }

    fun speak(
        messageId: String,
        text: String,
        voiceProfile: TtsVoiceProfile,
        userRate: Float,
        isOnline: Boolean = false
    ) {
        if (_activeMessageId.value == messageId) {
            stop()
            return
        }
        stop()

        val naturalText = formatForNaturalSpanishSpeech(text)
        if (naturalText.isBlank()) return

        if (isOnline) {
            _activeMessageId.value = messageId
            _activeVoiceLabel.value = "${voiceProfile.characterName} • Audio nativo Gemini (${voiceProfile.liveVoiceName})"
            geminiAudioJob = scope.launch {
                val playedNative = tryPlayGeminiNativeAudio(messageId, naturalText, voiceProfile)
                if (!playedNative && isActive && _activeMessageId.value == messageId) {
                    speakWithLocalSpanishTts(messageId, naturalText, voiceProfile, userRate, isOffline = false)
                }
            }
        } else {
            speakWithLocalSpanishTts(messageId, naturalText, voiceProfile, userRate, isOffline = true)
        }
    }

    private suspend fun tryPlayGeminiNativeAudio(
        messageId: String,
        text: String,
        voiceProfile: TtsVoiceProfile
    ): Boolean {
        return try {
            val existing = FirebaseApp.getApps(appContext).firstOrNull()
            if (existing == null) {
                val initialized = FirebaseApp.initializeApp(appContext) ?: return false
                AppDiagnosticLogger.info(TAG, "FirebaseApp listo para audio nativo (${initialized.options.projectId}).")
                configureAppCheck(appContext, null)
            }

            val readerInstruction = content {
                text(
                    "Eres ${voiceProfile.characterName}, docente universitario de alto nivel hablando en español. " +
                        "Lee en voz alta de forma fluida, cálida o firme según tu carácter, con pausas naturales en comas y puntos, " +
                        "únicamente el texto enviado por el usuario. NO agregues comentarios propios, saludos extra ni omitas ideas."
                )
            }

            var session: LiveSession? = null
            for (modelId in GEMINI_AUDIO_MODEL_CANDIDATES) {
                val attempt = withTimeoutOrNull(4_500L) {
                    runCatching {
                        val model = Firebase.ai(backend = GenerativeBackend.googleAI()).liveModel(
                            modelName = modelId,
                            generationConfig = liveGenerationConfig {
                                responseModality = ResponseModality.AUDIO
                                speechConfig = SpeechConfig(voice = GeminiVoice(voiceProfile.liveVoiceName))
                            },
                            systemInstruction = readerInstruction
                        )
                        model.connect()
                    }.getOrNull()
                }
                if (attempt != null) {
                    session = attempt
                    break
                }
            }
            if (session == null) return false
            activeLiveSession = session

            val minBuf = AudioTrack.getMinBufferSize(
                GEMINI_AUDIO_SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val trackBuilder = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(GEMINI_AUDIO_SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                trackBuilder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            }
            val track = trackBuilder.build()
            track.play()
            activeAudioTrack = track

            session.send(
                "Lee literalmente en voz alta en español con entonación natural y pausas claras:\n${text.take(4500)}",
                turnComplete = true
            )

            var receivedAudio = false
            val completed = withTimeoutOrNull(35_000L) {
                session.receive().collect { message ->
                    if (_activeMessageId.value != messageId) return@collect
                    if (message is LiveServerContent) {
                        val parts = message.content?.parts.orEmpty()
                        for (part in parts) {
                            if (part is InlineDataPart && part.mimeType.startsWith("audio/pcm", ignoreCase = true)) {
                                val pcm = part.inlineData
                                if (pcm.isNotEmpty()) {
                                    receivedAudio = true
                                    track.write(pcm, 0, pcm.size, AudioTrack.WRITE_BLOCKING)
                                }
                            }
                        }
                        if (message.turnComplete || message.generationComplete) {
                            return@collect
                        }
                    }
                }
                true
            } ?: false

            if (receivedAudio) {
                delay(220L)
            }
            cleanupGeminiAudio()
            if (_activeMessageId.value == messageId && receivedAudio) {
                _activeMessageId.value = null
            }
            receivedAudio && completed
        } catch (e: CancellationException) {
            cleanupGeminiAudio()
            throw e
        } catch (e: Exception) {
            AppDiagnosticLogger.warn(TAG, "Audio nativo Gemini no disponible; usando voz española local: ${e.message}")
            cleanupGeminiAudio()
            false
        }
    }

    private fun cleanupGeminiAudio() {
        val sess = activeLiveSession
        activeLiveSession = null
        if (sess != null) {
            scope.launch { runCatching { sess.close() } }
        }
        val track = activeAudioTrack
        activeAudioTrack = null
        if (track != null) {
            runCatching {
                track.pause()
                track.flush()
                track.stop()
                track.release()
            }
        }
    }

    private fun speakWithLocalSpanishTts(
        messageId: String,
        naturalText: String,
        voiceProfile: TtsVoiceProfile,
        userRate: Float,
        isOffline: Boolean
    ) {
        val engine = tts
        if (engine == null || !_isReady.value) {
            _activeMessageId.value = null
            _ttsError.value = "Motor de voz aún inicializando o no disponible en este dispositivo."
            return
        }

        val selection = if (isOffline) resolvedOfflineAssignments[voiceProfile] else resolvedAssignments[voiceProfile]
        selection?.voice?.let { selectedVoice ->
            runCatching { engine.voice = selectedVoice }
        }
        if (selection != null) {
            _activeVoiceLabel.value = selection.description
        }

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

        val segments = splitIntoNaturalPausedSegments(naturalText)
        _activeMessageId.value = messageId
        val params = Bundle()
        segments.forEachIndexed { index, (chunk, pauseMs) ->
            val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val isVeryLast = index == segments.lastIndex && pauseMs <= 0L
            val chunkUtteranceId = if (isVeryLast) messageId else "${messageId}_part_$index"
            engine.speak(chunk, queueMode, params, chunkUtteranceId)
            if (pauseMs > 0L) {
                val pauseId = if (index == segments.lastIndex) messageId else "${messageId}_pause_$index"
                engine.playSilentUtterance(pauseMs, TextToSpeech.QUEUE_ADD, pauseId)
            }
        }
    }

    private fun splitIntoNaturalPausedSegments(text: String): List<Pair<String, Long>> {
        val paragraphs = text.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        val result = mutableListOf<Pair<String, Long>>()
        paragraphs.forEachIndexed { pIdx, para ->
            val sentences = para.split(Regex("(?<=[.!?])\\s+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            sentences.forEachIndexed { sIdx, sentence ->
                val isLastSentenceOfParagraph = sIdx == sentences.lastIndex
                val isLastOverall = pIdx == paragraphs.lastIndex && isLastSentenceOfParagraph
                val pause = when {
                    isLastOverall -> 0L
                    isLastSentenceOfParagraph -> 260L
                    else -> 130L
                }
                result.add(sentence to pause)
            }
        }
        return result.ifEmpty { listOf(text to 0L) }
    }

    fun stop() {
        geminiAudioJob?.cancel()
        geminiAudioJob = null
        cleanupGeminiAudio()
        runCatching { tts?.stop() }
        _activeMessageId.value = null
    }

    fun release() {
        stop()
        scope.cancel()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        _activeMessageId.value = null
    }
}
