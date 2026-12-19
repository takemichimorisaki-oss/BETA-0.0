package com.example.data.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.data.local.TutorVoiceSettings
import com.example.data.util.AppDiagnosticLogger
import com.example.model.TtsGender
import com.example.model.TtsVoiceProfile
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

private const val TAG = "SenseiTtsManager"

private data class ResolvedSystemVoiceSelection(
    val voice: Voice?,
    val usedFallback: Boolean,
    val description: String
)

/**
 * Local-only TTS engine:
 * 1) Plays downloaded Piper neural Spanish voices via sherpa-onnx (0 quota, 100% offline).
 * 2) Falls back cleanly to Android TextToSpeech when no neural voice is assigned/downloaded
 *    or if synthesis fails.
 * 3) Enforces the hard gender wall (Toshiro/Marco = MALE, Sofi = FEMALE) before speaking.
 * 4) Strips markdown/symbols and splits into sentences with natural pauses.
 */
class SenseiTtsManager(
    context: Context,
    val downloader: NeuralVoiceDownloader = NeuralVoiceDownloader(context)
) : TextToSpeech.OnInitListener {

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

    private val _activeVoiceLabel = MutableStateFlow("Inicializando motor de voz local...")
    val activeVoiceLabel: StateFlow<String> = _activeVoiceLabel.asStateFlow()

    private var resolvedSystemVoices: Map<TtsVoiceProfile, ResolvedSystemVoiceSelection> = emptyMap()

    // sherpa-onnx cached model state
    private val neuralMutex = Mutex()
    private var loadedArchiveId: String? = null
    private var loadedNeuralTts: OfflineTts? = null

    private var neuralPlaybackJob: Job? = null
    @Volatile
    private var activeAudioTrack: AudioTrack? = null
    @Volatile
    private var activeSystemFinalUtteranceId: String? = null

    init {
        runCatching {
            tts = TextToSpeech(appContext, this, "com.google.android.tts")
        }.recoverCatching {
            triedDefaultFallback = true
            tts = TextToSpeech(appContext, this)
        }.onFailure {
            AppDiagnosticLogger.error(TAG, "No se pudo inicializar TextToSpeech del sistema", it)
            _ttsError.value = "El motor de voz del sistema no está disponible. Descarga una voz neural local."
        }
    }

    override fun onInit(status: Int) {
        val engine = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            if (!triedDefaultFallback) {
                triedDefaultFallback = true
                AppDiagnosticLogger.warn(TAG, "Google TTS devolvió status=$status; intentando motor predeterminado.")
                runCatching { engine.shutdown() }
                runCatching {
                    tts = TextToSpeech(appContext, this)
                }.onFailure {
                    _isReady.value = false
                    _ttsError.value = "El motor de voz del sistema no está disponible."
                }
                return
            }
            AppDiagnosticLogger.error(TAG, "Motor TTS del sistema falló al inicializar (status=$status).")
            _isReady.value = false
            _ttsError.value = "El motor de voz del sistema no está disponible."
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
            AppDiagnosticLogger.warn(TAG, "Idioma español no instalado en TTS del sistema (result=$langResult).")
        }

        discoverSystemSpanishVoices(engine)

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                if (neuralPlaybackJob?.isActive != true) {
                    val baseId = utteranceId?.substringBefore("_part_")?.substringBefore("_pause_")
                    _activeMessageId.value = baseId ?: utteranceId
                }
            }

            override fun onDone(utteranceId: String?) {
                if (neuralPlaybackJob?.isActive != true && utteranceId != null && utteranceId == activeSystemFinalUtteranceId) {
                    activeSystemFinalUtteranceId = null
                    _activeMessageId.value = null
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (neuralPlaybackJob?.isActive != true) {
                    val baseId = utteranceId?.substringBefore("_part_")?.substringBefore("_pause_")
                    if (_activeMessageId.value == utteranceId || _activeMessageId.value == baseId) {
                        activeSystemFinalUtteranceId = null
                        _activeMessageId.value = null
                    }
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                if (neuralPlaybackJob?.isActive != true) {
                    val baseId = utteranceId?.substringBefore("_part_")?.substringBefore("_pause_")
                    if (_activeMessageId.value == utteranceId || _activeMessageId.value == baseId) {
                        activeSystemFinalUtteranceId = null
                        _activeMessageId.value = null
                    }
                }
            }
        })
        _isReady.value = true
    }

    private fun discoverSystemSpanishVoices(engine: TextToSpeech) {
        val allVoices = runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())
        val spanishCandidates = allVoices.filter { voice ->
            val isSpanish = voice.locale?.language.equals("es", ignoreCase = true)
            val notMissing = !voice.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
            isSpanish && notMissing
        }.sortedWith(
            compareBy<Voice> { it.isNetworkConnectionRequired }
                .thenByDescending { it.quality }
                .thenByDescending { voiceScore(it) }
        )

        val malePool = spanishCandidates.filter { classifyVoiceGender(it) == TtsGender.MALE }
        val femalePool = spanishCandidates.filter { classifyVoiceGender(it) == TtsGender.FEMALE }
        val used = mutableSetOf<String>()

        val sofiNative = femalePool.firstOrNull()
        val sofiSel = sofiNative ?: spanishCandidates.lastOrNull()
        sofiSel?.name?.let { used.add(it) }

        val toshiNative = malePool.firstOrNull { it.name !in used } ?: malePool.firstOrNull()
        val toshiSel = toshiNative ?: spanishCandidates.firstOrNull { it.name !in used } ?: spanishCandidates.firstOrNull()
        toshiSel?.name?.let { used.add(it) }

        val marcoNative = malePool.firstOrNull { it.name !in used }
        val marcoSel = marcoNative
            ?: spanishCandidates.firstOrNull { it.name !in used }
            ?: malePool.getOrNull(1)
            ?: spanishCandidates.getOrNull(1)
            ?: toshiSel

        resolvedSystemVoices = mapOf(
            TtsVoiceProfile.STRICT_TUTOR to buildSystemSelection(TtsVoiceProfile.STRICT_TUTOR, toshiSel, toshiNative == null),
            TtsVoiceProfile.ANALYTIC_REVIEWER to buildSystemSelection(TtsVoiceProfile.ANALYTIC_REVIEWER, sofiSel, sofiNative == null),
            TtsVoiceProfile.RAPID_COACH to buildSystemSelection(TtsVoiceProfile.RAPID_COACH, marcoSel, marcoNative == null)
        )
        if (_activeVoiceLabel.value.startsWith("Inicializando")) {
            _activeVoiceLabel.value = resolvedSystemVoices[TtsVoiceProfile.STRICT_TUTOR]?.description
                ?: "Voz del sistema (Android TTS)"
        }
        AppDiagnosticLogger.info(TAG, "Voces Android TTS en español detectadas: ${spanishCandidates.size}.")
    }

    private fun buildSystemSelection(
        profile: TtsVoiceProfile,
        voice: Voice?,
        usedFallback: Boolean
    ): ResolvedSystemVoiceSelection {
        if (voice == null) {
            return ResolvedSystemVoiceSelection(
                voice = null,
                usedFallback = true,
                description = "${profile.characterName} • Voz del sistema (Android TTS)"
            )
        }
        val localeCode = voice.locale?.toLanguageTag() ?: "es"
        val note = if (usedFallback) "Android TTS tono/ritmo" else "Android TTS ${profile.gender.label.lowercase(Locale.ROOT)}"
        return ResolvedSystemVoiceSelection(
            voice = voice,
            usedFallback = usedFallback,
            description = "${profile.characterName} • $note ($localeCode)"
        )
    }

    private fun classifyVoiceGender(voice: Voice): TtsGender? {
        val n = voice.name.lowercase(Locale.ROOT)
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
        val nameLower = voice.name.lowercase(Locale.ROOT)
        if ("local" in nameLower) score += 20
        if ("neural" in nameLower || "wavenet" in nameLower) score += 15
        when (voice.locale?.country?.uppercase(Locale.ROOT)) {
            "MX", "ES", "AR", "US" -> score += 15
            else -> score += 5
        }
        return score
    }

    fun updateActiveVoiceLabelForProfile(
        profile: TtsVoiceProfile,
        voiceSettings: TutorVoiceSettings? = null
    ) {
        val neuralVoiceId = voiceSettings?.neuralVoiceId.orEmpty()
        val neuralVoice = NeuralVoiceCatalog.findById(neuralVoiceId)
        if (
            neuralVoice != null &&
            NeuralVoiceCatalog.isAllowedForTutor(profile, neuralVoice.id) &&
            downloader.isVoiceDownloaded(neuralVoice.id)
        ) {
            _activeVoiceLabel.value = "${profile.characterName} • ${neuralVoice.displayName} (${neuralVoice.country}, Neural local)"
            return
        }
        _activeVoiceLabel.value = resolvedSystemVoices[profile]?.description
            ?: "${profile.characterName} • Voz del sistema (Android TTS)"
    }

    fun evictLoadedArchive(archiveId: String) {
        scope.launch {
            neuralMutex.withLock {
                if (loadedArchiveId == archiveId) {
                    runCatching { loadedNeuralTts?.release() }
                    loadedNeuralTts = null
                    loadedArchiveId = null
                }
            }
        }
    }

    /**
     * Synthesizes and plays text locally with zero API quota:
     * - If the tutor has a downloaded, gender-matched Piper neural voice selected, uses sherpa-onnx.
     * - Otherwise falls back to Android TextToSpeech with the tutor's pitch and rate.
     */
    fun speak(
        messageId: String,
        text: String,
        voiceProfile: TtsVoiceProfile,
        userRate: Float,
        tutorVoiceSettings: TutorVoiceSettings? = null
    ) {
        if (_activeMessageId.value == messageId) {
            stop()
            return
        }
        stop()

        val segments = SpeechTextPreprocessor.prepareSegments(text)
        if (segments.isEmpty()) return

        val effectivePitch = (tutorVoiceSettings?.pitch ?: voiceProfile.pitch).coerceIn(0.70f, 1.30f)
        val effectiveRate = (tutorVoiceSettings?.speechRate ?: (userRate * voiceProfile.rateMultiplier))
            .coerceIn(0.70f, 1.60f)
        val requestedVoiceId = tutorVoiceSettings?.neuralVoiceId.orEmpty().trim()

        val validatedNeuralVoice = if (requestedVoiceId.isNotEmpty()) {
            val check = NeuralVoiceCatalog.validateAssignment(voiceProfile, requestedVoiceId)
            if (check.isFailure) {
                val msg = check.exceptionOrNull()?.message ?: "Pared de género: voz no permitida."
                AppDiagnosticLogger.warn(TAG, msg)
                _ttsError.value = msg
                null
            } else {
                check.getOrNull()?.takeIf { downloader.isVoiceDownloaded(it.id) }
            }
        } else {
            null
        }

        if (validatedNeuralVoice != null) {
            _ttsError.value = null
            _activeMessageId.value = messageId
            _activeVoiceLabel.value =
                "${voiceProfile.characterName} • ${validatedNeuralVoice.displayName} (${validatedNeuralVoice.country}, Neural local)"
            neuralPlaybackJob = scope.launch {
                val playedOk = tryPlayNeuralVoice(
                    messageId = messageId,
                    voice = validatedNeuralVoice,
                    segments = segments,
                    pitch = effectivePitch,
                    speed = effectiveRate
                )
                if (!playedOk && _activeMessageId.value == messageId) {
                    AppDiagnosticLogger.warn(
                        TAG,
                        "Fallo voz neural '${validatedNeuralVoice.id}'; usando Android TTS."
                    )
                    speakWithSystemTts(messageId, segments, voiceProfile, effectivePitch, effectiveRate)
                }
            }
        } else {
            speakWithSystemTts(messageId, segments, voiceProfile, effectivePitch, effectiveRate)
        }
    }

    private suspend fun getOrLoadNeuralEngine(voice: NeuralVoiceCatalogItem): OfflineTts? {
        val paths = downloader.resolveModelPaths(voice) ?: return null
        return neuralMutex.withLock {
            if (loadedArchiveId == paths.archiveId && loadedNeuralTts != null) {
                return@withLock loadedNeuralTts
            }
            runCatching { loadedNeuralTts?.release() }
            loadedNeuralTts = null
            loadedArchiveId = null

            val vitsConfig = OfflineTtsVitsModelConfig(
                model = paths.modelPath,
                lexicon = "",
                tokens = paths.tokensPath,
                dataDir = paths.dataDirPath,
                dictDir = "",
                noiseScale = 0.667f,
                noiseScaleW = 0.8f,
                lengthScale = 1.0f
            )
            val modelConfig = OfflineTtsModelConfig(
                vits = vitsConfig,
                numThreads = 2,
                debug = false,
                provider = "cpu"
            )
            val config = OfflineTtsConfig(
                model = modelConfig,
                ruleFsts = "",
                ruleFars = "",
                maxNumSentences = 1,
                silenceScale = 0.2f
            )
            val engine = OfflineTts(assetManager = null, config = config)
            loadedArchiveId = paths.archiveId
            loadedNeuralTts = engine
            AppDiagnosticLogger.info(TAG, "Modelo sherpa-onnx cargado: ${paths.archiveId} (${engine.sampleRate()} Hz, speakers=${engine.numSpeakers()}).")
            engine
        }
    }

    private suspend fun tryPlayNeuralVoice(
        messageId: String,
        voice: NeuralVoiceCatalogItem,
        segments: List<SpeechSegment>,
        pitch: Float,
        speed: Float
    ): Boolean {
        var track: AudioTrack? = null
        return try {
            val engine = getOrLoadNeuralEngine(voice) ?: return false
            val sampleRate = engine.sampleRate().takeIf { it > 0 } ?: voice.sampleRateHz
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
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
                .build()

            if (kotlin.math.abs(pitch - 1.0f) > 0.01f) {
                runCatching {
                    val params = PlaybackParams().apply {
                        setPitch(pitch.coerceIn(0.70f, 1.30f))
                        setSpeed(1.0f)
                    }
                    track.playbackParams = params
                }
            }

            activeAudioTrack = track
            track.play()

            val clampedSpeed = speed.coerceIn(0.70f, 1.60f)
            val safeSid = voice.speakerId.coerceIn(0, (engine.numSpeakers() - 1).coerceAtLeast(0))

            for (segment in segments) {
                kotlin.coroutines.coroutineContext.ensureActive()
                if (_activeMessageId.value != messageId) break

                val audio = neuralMutex.withLock {
                    if (loadedArchiveId != voice.archiveId || loadedNeuralTts == null) return@withLock null
                    loadedNeuralTts?.generate(segment.text, safeSid, clampedSpeed)
                } ?: return false

                val samples = audio.samples
                if (samples.isNotEmpty()) {
                    val pcm16 = floatToPcm16(samples)
                    writePcmInChunks(track, pcm16, messageId)
                }

                if (segment.pauseAfterMs > 0L && _activeMessageId.value == messageId) {
                    val silenceFrames = ((sampleRate * segment.pauseAfterMs) / 1000L).toInt().coerceAtLeast(0)
                    if (silenceFrames > 0) {
                        writePcmInChunks(track, ShortArray(silenceFrames), messageId)
                    }
                }
            }

            if (_activeMessageId.value == messageId) {
                _activeMessageId.value = null
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppDiagnosticLogger.error(TAG, "Error en síntesis neural local sherpa-onnx: ${e.message}", e)
            _ttsError.value = "Error al reproducir la voz neural local; se usó la voz del sistema."
            false
        } finally {
            if (activeAudioTrack === track) {
                activeAudioTrack = null
            }
            if (track != null) {
                runCatching {
                    track.pause()
                    track.flush()
                    track.stop()
                    track.release()
                }
            }
        }
    }

    private fun floatToPcm16(samples: FloatArray): ShortArray {
        val out = ShortArray(samples.size)
        for (i in samples.indices) {
            val s = samples[i].coerceIn(-1.0f, 1.0f)
            out[i] = (s * 32767.0f).toInt().toShort()
        }
        return out
    }

    private suspend fun writePcmInChunks(track: AudioTrack, pcm: ShortArray, messageId: String) {
        val chunkSize = 4096
        var offset = 0
        while (offset < pcm.size) {
            kotlin.coroutines.coroutineContext.ensureActive()
            if (_activeMessageId.value != messageId) return
            val count = minOf(chunkSize, pcm.size - offset)
            val written = track.write(pcm, offset, count, AudioTrack.WRITE_BLOCKING)
            if (written <= 0) break
            offset += written
        }
    }

    private fun speakWithSystemTts(
        messageId: String,
        segments: List<SpeechSegment>,
        voiceProfile: TtsVoiceProfile,
        pitch: Float,
        rate: Float
    ) {
        val engine = tts
        if (engine == null || !_isReady.value) {
            _activeMessageId.value = null
            _ttsError.value = "Motor de voz del sistema no disponible. Descarga una voz neural local."
            return
        }

        val selection = resolvedSystemVoices[voiceProfile]
        selection?.voice?.let { selectedVoice ->
            runCatching { engine.voice = selectedVoice }
        }
        _activeVoiceLabel.value = selection?.description
            ?: "${voiceProfile.characterName} • Voz del sistema (Android TTS)"

        val fallbackPitchOffset = if (selection?.usedFallback == true) {
            when (voiceProfile) {
                TtsVoiceProfile.STRICT_TUTOR -> -0.05f
                TtsVoiceProfile.ANALYTIC_REVIEWER -> +0.05f
                TtsVoiceProfile.RAPID_COACH -> +0.01f
            }
        } else 0f

        engine.setPitch((pitch + fallbackPitchOffset).coerceIn(0.70f, 1.30f))
        engine.setSpeechRate(rate.coerceIn(0.70f, 1.60f))

        _activeMessageId.value = messageId
        val params = Bundle()
        val lastIdx = segments.lastIndex
        segments.forEachIndexed { index, segment ->
            val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val isVeryLastChunk = index == lastIdx && segment.pauseAfterMs <= 0L
            val chunkUtteranceId = if (isVeryLastChunk) "${messageId}_end" else "${messageId}_part_$index"
            if (isVeryLastChunk) {
                activeSystemFinalUtteranceId = chunkUtteranceId
            }
            engine.speak(segment.text, queueMode, params, chunkUtteranceId)
            if (segment.pauseAfterMs > 0L) {
                val isLastPause = index == lastIdx
                val pauseId = if (isLastPause) "${messageId}_end" else "${messageId}_pause_$index"
                if (isLastPause) {
                    activeSystemFinalUtteranceId = pauseId
                }
                engine.playSilentUtterance(segment.pauseAfterMs, TextToSpeech.QUEUE_ADD, pauseId)
            }
        }
    }

    fun stop() {
        neuralPlaybackJob?.cancel()
        neuralPlaybackJob = null
        activeSystemFinalUtteranceId = null
        val track = activeAudioTrack
        activeAudioTrack = null
        if (track != null) {
            runCatching {
                track.pause()
                track.flush()
                track.stop()
            }
        }
        runCatching { tts?.stop() }
        _activeMessageId.value = null
    }

    fun release() {
        stop()
        scope.launch {
            neuralMutex.withLock {
                runCatching { loadedNeuralTts?.release() }
                loadedNeuralTts = null
                loadedArchiveId = null
            }
        }.invokeOnCompletion {
            scope.cancel()
        }
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        _activeMessageId.value = null
    }
}
