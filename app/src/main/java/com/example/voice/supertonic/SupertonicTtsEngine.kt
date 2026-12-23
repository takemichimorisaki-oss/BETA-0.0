package com.example.voice.supertonic

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.LinkedHashMap
import java.util.Locale
import java.util.Random
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

data class SupertonicDiagnostics(
    val sampleRateHz: Int = 0,
    val styleId: String = "",
    val predictedDurationSec: Float = 0f,
    val generatedSamples: Int = 0,
    val peakAmplitude: Float = 0f,
    val rmsAmplitude: Float = 0f,
    val mediaVolume: Int = -1,
    val mediaMaxVolume: Int = -1,
    val audioTrackState: String = "",
    val fromCache: Boolean = false,
    val lastDetail: String = ""
) {
    fun toCompactString(): String {
        if (sampleRateHz == 0 && lastDetail.isBlank()) return ""
        return buildString {
            if (styleId.isNotBlank()) append("Voz $styleId")
            if (sampleRateHz > 0) append(" • ${sampleRateHz} Hz")
            if (generatedSamples > 0) append(" • ${generatedSamples} muestras")
            if (peakAmplitude > 0f) {
                append(" • pico ${String.format(Locale.US, "%.3f", peakAmplitude)}")
            }
            if (fromCache) append(" • caché")
            if (mediaVolume >= 0 && mediaMaxVolume > 0) {
                append(" • vol $mediaVolume/$mediaMaxVolume")
            }
            if (lastDetail.isNotBlank()) append(" • $lastDetail")
        }.trim(' ', '•')
    }
}

/**
 * Motor local de síntesis con Supertonic 3 + ONNX Runtime (com.microsoft.onnxruntime).
 * Optimizaciones:
 * - Precarga única en segundo plano al abrir la app (preload).
 * - División en oraciones con pipeline productor/consumidor: reproduce la 1.ª mientras genera la siguiente.
 * - Caché LRU en memoria de fragmentos PCM ya sintetizados.
 * - Pasos de inferencia reducidos (DEFAULT_TOTAL_STEPS = 3).
 *
 * NO utiliza Android TextToSpeech como reemplazo ni falla en silencio.
 */
class SupertonicTtsEngine(
    context: Context,
    private val modelManager: SupertonicModelManager
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private data class TtsMetadata(
        val sampleRate: Int,
        val baseChunkSize: Int,
        val chunkCompressFactor: Int,
        val latentDim: Int
    ) {
        val chunkSize: Int get() = baseChunkSize * chunkCompressFactor
        val totalLatentChannels: Int get() = latentDim * chunkCompressFactor
    }

    private data class VoiceStyleTensors(
        val ttlData: FloatArray,
        val ttlDims: LongArray,
        val dpData: FloatArray,
        val dpDims: LongArray
    )

    private data class SynthesizedChunk(
        val pcm: FloatArray,
        val predictedSec: Float,
        val peak: Float,
        val rms: Float,
        val nanCount: Int,
        val fromCache: Boolean
    )

    private val lock = Any()
    private val cacheLock = Any()
    private var env: OrtEnvironment? = null
    private var durationSession: OrtSession? = null
    private var textEncoderSession: OrtSession? = null
    private var vectorEstimatorSession: OrtSession? = null
    private var vocoderSession: OrtSession? = null
    private var metadata: TtsMetadata? = null
    private var textProcessor: SupertonicTextProcessor? = null
    private val voiceStyleCache = mutableMapOf<String, VoiceStyleTensors>()
    private val rng = Random()

    // Caché LRU en memoria (clave = styleId|speed|steps|texto)
    private val audioCache = LinkedHashMap<String, Pair<FloatArray, Float>>(48, 0.75f, true)
    private var cacheBytes = 0L

    @Volatile
    private var activeTrack: AudioTrack? = null

    private val activeRunId = AtomicLong(0L)

    fun nextRunId(): Long = activeRunId.incrementAndGet()

    fun isModelLoaded(): Boolean = synchronized(lock) {
        durationSession != null && textEncoderSession != null &&
            vectorEstimatorSession != null && vocoderSession != null &&
            metadata != null && textProcessor != null
    }

    fun readMediaVolume(): Pair<Int, Int> {
        val vol = runCatching { audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(-1)
        val maxVol = runCatching { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(-1)
        return vol to maxVol
    }

    /** Precarga una sola vez en segundo plano los 4 modelos ONNX y el estilo inicial. */
    suspend fun preload(initialVoice: SupertonicConfig.VoiceStyleSpec? = null) = withContext(Dispatchers.Default) {
        synchronized(lock) {
            if (!modelManager.areAllAssetsValid()) return@withContext
            ensureLoadedLocked()
            if (initialVoice != null) {
                runCatching { loadVoiceStyleLocked(initialVoice) }
            }
        }
    }

    private fun getCachedChunk(key: String): Pair<FloatArray, Float>? = synchronized(cacheLock) {
        audioCache[key]
    }

    private fun putCachedChunk(key: String, samples: FloatArray, predictedSec: Float) {
        val entryBytes = samples.size.toLong() * 4L
        if (entryBytes <= 0L || entryBytes > SupertonicConfig.MAX_CACHE_BYTES / 2) return
        synchronized(cacheLock) {
            val prev = audioCache.remove(key)
            if (prev != null) cacheBytes -= prev.first.size.toLong() * 4L
            audioCache[key] = samples to predictedSec
            cacheBytes += entryBytes
            val it = audioCache.entries.iterator()
            while (cacheBytes > SupertonicConfig.MAX_CACHE_BYTES && it.hasNext()) {
                val evicted = it.next()
                cacheBytes -= evicted.value.first.size.toLong() * 4L
                it.remove()
            }
        }
    }

    private fun ensureLoadedLocked() {
        if (durationSession != null && textEncoderSession != null &&
            vectorEstimatorSession != null && vocoderSession != null &&
            metadata != null && textProcessor != null
        ) {
            return
        }

        val report = modelManager.inspectAssets()
        if (!report.isComplete) {
            throw IllegalStateException("Falta descargar o hay archivos dañados. ${report.summaryLine}")
        }

        val ortEnv = try {
            env ?: OrtEnvironment.getEnvironment().also { env = it }
        } catch (t: Throwable) {
            throw IllegalStateException(
                "No se pudo cargar ONNX Runtime (${t.javaClass.simpleName}): ${t.message ?: "error nativo/JNI"}",
                t
            )
        }

        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }

        metadata = parseTtsMetadata(modelManager.modelFile("onnx/tts.json"))
        textProcessor = SupertonicTextProcessor(modelManager.modelFile("onnx/unicode_indexer.json"))

        try {
            durationSession = ortEnv.createSession(modelManager.modelFile("onnx/duration_predictor.onnx").absolutePath, opts)
            textEncoderSession = ortEnv.createSession(modelManager.modelFile("onnx/text_encoder.onnx").absolutePath, opts)
            vectorEstimatorSession = ortEnv.createSession(modelManager.modelFile("onnx/vector_estimator.onnx").absolutePath, opts)
            vocoderSession = ortEnv.createSession(modelManager.modelFile("onnx/vocoder.onnx").absolutePath, opts)
        } catch (t: Throwable) {
            releaseSessionsLocked()
            throw IllegalStateException(
                "Error al abrir los modelos ONNX (${t.javaClass.simpleName}): ${t.message ?: "modelo inválido o incompatible"}",
                t
            )
        }
    }

    private fun parseTtsMetadata(ttsJsonFile: File): TtsMetadata {
        val root = JSONObject(ttsJsonFile.readText(Charsets.UTF_8))
        val ae = root.optJSONObject("ae") ?: throw IllegalStateException("tts.json no contiene la sección 'ae'.")
        val ttl = root.optJSONObject("ttl") ?: throw IllegalStateException("tts.json no contiene la sección 'ttl'.")
        val sr = ae.optInt("sample_rate", 44_100)
        if (sr !in 8_000..96_000) {
            throw IllegalStateException("Frecuencia de muestreo inválida en tts.json: $sr Hz.")
        }
        return TtsMetadata(
            sampleRate = sr,
            baseChunkSize = ae.optInt("base_chunk_size", 512),
            chunkCompressFactor = ttl.optInt("chunk_compress_factor", 6),
            latentDim = ttl.optInt("latent_dim", 24)
        )
    }

    private fun loadVoiceStyleLocked(spec: SupertonicConfig.VoiceStyleSpec): VoiceStyleTensors {
        voiceStyleCache[spec.styleId]?.let { return it }
        val file = modelManager.modelFile(spec.relativePath)
        if (!file.exists()) {
            throw IllegalStateException("No existe el archivo de estilo ${spec.relativePath}.")
        }
        val root = JSONObject(file.readText(Charsets.UTF_8))
        val ttlObj = root.getJSONObject("style_ttl")
        val dpObj = root.getJSONObject("style_dp")

        val (ttlData, ttlDims) = parseTensorObject(ttlObj)
        val (dpData, dpDims) = parseTensorObject(dpObj)
        if (ttlData.isEmpty() || dpData.isEmpty()) {
            throw IllegalStateException("El estilo de voz ${spec.styleId} está vacío.")
        }

        return VoiceStyleTensors(ttlData, ttlDims, dpData, dpDims).also {
            voiceStyleCache[spec.styleId] = it
        }
    }

    private fun parseTensorObject(obj: JSONObject): Pair<FloatArray, LongArray> {
        val dimsArr = obj.getJSONArray("dims")
        val dims = LongArray(dimsArr.length()) { dimsArr.getLong(it) }
        val totalSize = dims.fold(1L) { acc, d -> acc * d }.toInt()
        val out = FloatArray(totalSize)
        var cursor = 0

        fun flatten(node: Any) {
            if (node is JSONArray) {
                for (i in 0 until node.length()) {
                    flatten(node.get(i))
                }
            } else if (node is Number) {
                if (cursor < out.size) {
                    out[cursor++] = node.toFloat()
                }
            }
        }
        flatten(obj.getJSONArray("data"))
        if (cursor != totalSize) {
            throw IllegalStateException("Dimensiones de voz incompatibles: leídos $cursor de $totalSize valores.")
        }
        return out to dims
    }

    fun stopPlayback() {
        activeRunId.incrementAndGet()
        val track = activeTrack
        activeTrack = null
        if (track != null) {
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    private fun isRunCancelled(runId: Long): Boolean = activeRunId.get() != runId

    /**
     * Pipeline en paralelo:
     * - Productor (Default): sintetiza la oración i+1 (o la obtiene de la caché en 0 ms).
     * - Consumidor (IO): reproduce la oración i en un único AudioTrack continuo.
     */
    suspend fun synthesizeAndPlay(
        text: String,
        styleSpec: SupertonicConfig.VoiceStyleSpec,
        speed: Float = SupertonicConfig.DEFAULT_SPEED,
        totalSteps: Int = SupertonicConfig.DEFAULT_TOTAL_STEPS,
        runId: Long = nextRunId(),
        onDiagnostics: (SupertonicDiagnostics) -> Unit = {},
        onSynthesisFinished: () -> Unit = {}
    ): SupertonicDiagnostics = withContext(Dispatchers.Default) {
        if (isRunCancelled(runId)) throw CancellationException("Lectura cancelada")

        val (mediaVol, mediaMaxVol) = readMediaVolume()
        if (mediaVol == 0) {
            throw IllegalStateException(
                "El volumen multimedia del teléfono está en 0 (0/$mediaMaxVol). Súbelo para escuchar a Supertonic."
            )
        }

        val (chunks, meta, sampleRate) = synchronized(lock) {
            ensureLoadedLocked()
            val proc = textProcessor!!
            val m = metadata!!
            Triple(proc.chunkText(text), m, m.sampleRate)
        }

        if (chunks.isEmpty()) {
            throw IllegalStateException("No hay texto válido para leer en voz alta.")
        }

        val clampedSpeed = speed.coerceIn(SupertonicConfig.MIN_SPEED, SupertonicConfig.MAX_SPEED)
        val clampedSteps = totalSteps.coerceIn(2, 12)
        val speedKey = String.format(Locale.US, "%.2f", clampedSpeed)
        val silenceSamples = (sampleRate * SupertonicConfig.SILENCE_BETWEEN_CHUNKS_SEC).toInt().coerceAtLeast(0)
        val silencePcm = ShortArray(silenceSamples)

        var lastDiag = SupertonicDiagnostics(
            sampleRateHz = sampleRate,
            styleId = styleSpec.styleId,
            mediaVolume = mediaVol,
            mediaMaxVolume = mediaMaxVol
        )

        val channel = Channel<SynthesizedChunk>(capacity = 2)
        var producerError: Throwable? = null

        coroutineScope {
            val producer = launch(Dispatchers.Default) {
                try {
                    for (chunk in chunks) {
                        ensureActive()
                        if (isRunCancelled(runId)) break

                        val cacheKey = "${styleSpec.styleId}|$speedKey|$clampedSteps|$chunk"
                        val cached = getCachedChunk(cacheKey)
                        val wavFloats: FloatArray
                        val predictedSec: Float
                        val fromCache: Boolean

                        if (cached != null) {
                            wavFloats = cached.first
                            predictedSec = cached.second
                            fromCache = true
                        } else {
                            val generated = synchronized(lock) {
                                synthesizeSingleChunkLocked(
                                    chunk = chunk,
                                    styleSpec = styleSpec,
                                    meta = meta,
                                    speed = clampedSpeed,
                                    totalSteps = clampedSteps,
                                    runId = runId
                                )
                            }
                            wavFloats = generated.first
                            predictedSec = generated.second
                            fromCache = false
                        }

                        var peak = 0f
                        var sumSq = 0.0
                        var nanCount = 0
                        for (s in wavFloats) {
                            if (!s.isFinite()) {
                                nanCount++
                                continue
                            }
                            val a = abs(s)
                            if (a > peak) peak = a
                            sumSq += (s * s).toDouble()
                        }
                        val rms = if (wavFloats.isNotEmpty()) sqrt(sumSq / wavFloats.size).toFloat() else 0f

                        if (wavFloats.isEmpty()) {
                            throw IllegalStateException("ONNX (vocoder) devolvió 0 muestras de audio para la voz ${styleSpec.styleId}.")
                        }
                        if (nanCount == wavFloats.size) {
                            throw IllegalStateException("ONNX generó audio inválido (todo NaN/Infinito) para la voz ${styleSpec.styleId}.")
                        }
                        if (peak < 0.0005f || rms < 0.00005f) {
                            throw IllegalStateException(
                                "ONNX generó silencio (pico=${String.format(Locale.US, "%.5f", peak)}, rms=${String.format(Locale.US, "%.5f", rms)}, muestras=${wavFloats.size}, ${sampleRate} Hz)."
                            )
                        }

                        if (!fromCache) {
                            putCachedChunk(cacheKey, wavFloats, predictedSec)
                        }

                        channel.send(
                            SynthesizedChunk(
                                pcm = wavFloats,
                                predictedSec = predictedSec,
                                peak = peak,
                                rms = rms,
                                nanCount = nanCount,
                                fromCache = fromCache
                            )
                        )
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    producerError = t
                } finally {
                    channel.close()
                }
            }

            // Consumidor: abre AudioTrack una sola vez y reproduce la 1.ª oración mientras se genera la siguiente
            withContext(Dispatchers.IO) {
                var track: AudioTrack? = null
                var focusReq: AudioFocusRequest? = null
                var startedPlayingCallback = false
                var totalFramesWritten = 0L

                try {
                    var idx = 0
                    for (item in channel) {
                        coroutineContext.ensureActive()
                        if (isRunCancelled(runId)) break

                        lastDiag = lastDiag.copy(
                            predictedDurationSec = item.predictedSec,
                            generatedSamples = item.pcm.size,
                            peakAmplitude = item.peak,
                            rmsAmplitude = item.rms,
                            fromCache = item.fromCache,
                            lastDetail = if (item.nanCount > 0) "${item.nanCount} muestras NaN" else "PCM generado"
                        )
                        onDiagnostics(lastDiag)

                        if (track == null) {
                            val opened = openAudioTrack(sampleRate)
                            track = opened.first
                            focusReq = opened.second
                            if (isRunCancelled(runId)) {
                                track.release()
                                track = null
                                abandonFocus(focusReq)
                                focusReq = null
                                break
                            }
                            activeTrack = track
                            track.play()
                        }

                        if (!startedPlayingCallback) {
                            startedPlayingCallback = true
                            onSynthesisFinished()
                        }

                        val pcm16 = convertToPcm16(item.pcm)
                        writeAllFrames(track, pcm16, runId)
                        totalFramesWritten += pcm16.size

                        if (idx < chunks.lastIndex && silencePcm.isNotEmpty() && !isRunCancelled(runId)) {
                            writeAllFrames(track, silencePcm, runId)
                            totalFramesWritten += silencePcm.size
                        }
                        idx++
                    }

                    val err = producerError
                    if (err != null && !isRunCancelled(runId)) {
                        throw err
                    }

                    if (track != null && !isRunCancelled(runId) && totalFramesWritten > 0L) {
                        val expected = totalFramesWritten
                        val remainingMs = ((expected * 1000L / sampleRate) + 1_500L).coerceAtMost(180_000L)
                        val deadlineMs = System.currentTimeMillis() + remainingMs
                        while (!isRunCancelled(runId) && System.currentTimeMillis() < deadlineMs) {
                            val head = runCatching {
                                track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                            }.getOrDefault(expected)
                            if (head >= expected - 128L) break
                            Thread.sleep(25L)
                        }
                        lastDiag = lastDiag.copy(audioTrackState = "OK (${sampleRate} Hz)", lastDetail = "AudioTrack: OK (${sampleRate} Hz)")
                        onDiagnostics(lastDiag)
                    }
                    if (isRunCancelled(runId)) {
                        throw CancellationException("Lectura detenida")
                    }
                } finally {
                    producer.cancel()
                    if (track != null) {
                        if (activeTrack === track) activeTrack = null
                        runCatching { track.stop() }
                        runCatching { track.release() }
                    }
                    abandonFocus(focusReq)
                }
            }
        }
        lastDiag
    }

    private fun openAudioTrack(sampleRate: Int): Pair<AudioTrack, AudioFocusRequest?> {
        val minBufBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufBytes <= 0) {
            throw IllegalStateException(
                "AudioTrack no soporta ${sampleRate} Hz mono PCM-16 en este teléfono (código=$minBufBytes)."
            )
        }
        val targetBufBytes = max(minBufBytes * 2, sampleRate)

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val focusReq: AudioFocusRequest? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(audioAttrs)
                .setOnAudioFocusChangeListener { }
                .build()
                .also { audioManager.requestAudioFocus(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            null
        }

        val track = AudioTrack.Builder()
            .setAudioAttributes(audioAttrs)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(targetBufBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            val badState = track.state
            track.release()
            abandonFocus(focusReq)
            throw IllegalStateException(
                "No se pudo inicializar AudioTrack (state=$badState, ${sampleRate} Hz, buffer=$targetBufBytes bytes)."
            )
        }
        return track to focusReq
    }

    private fun convertToPcm16(samples: FloatArray): ShortArray {
        val pcm16 = ShortArray(samples.size)
        var peak = 0f
        for (s in samples) {
            if (s.isFinite()) {
                val a = abs(s)
                if (a > peak) peak = a
            }
        }
        val gain = if (peak in 0.001f..0.35f) (0.75f / peak).coerceAtMost(6.0f) else 1.0f
        for (i in samples.indices) {
            val raw = samples[i]
            val clamped = if (raw.isFinite()) (raw * gain).coerceIn(-1.0f, 1.0f) else 0f
            pcm16[i] = (clamped * 32767.0f).toInt().toShort()
        }
        return pcm16
    }

    private suspend fun writeAllFrames(track: AudioTrack, pcm16: ShortArray, runId: Long) {
        var offset = 0
        val chunk = 2048
        while (offset < pcm16.size && !isRunCancelled(runId)) {
            coroutineContext.ensureActive()
            val toWrite = minOf(chunk, pcm16.size - offset)
            val written = track.write(pcm16, offset, toWrite)
            if (written < 0) {
                throw IllegalStateException("AudioTrack.write falló (código=$written, ${audioTrackErrorLabel(written)}).")
            }
            if (written == 0) {
                Thread.sleep(10L)
                continue
            }
            offset += written
        }
    }

    private fun synthesizeSingleChunkLocked(
        chunk: String,
        styleSpec: SupertonicConfig.VoiceStyleSpec,
        meta: TtsMetadata,
        speed: Float,
        totalSteps: Int,
        runId: Long
    ): Pair<FloatArray, Float> {
        val ortEnv = env!!
        val proc = textProcessor!!
        val dpSession = durationSession!!
        val teSession = textEncoderSession!!
        val veSession = vectorEstimatorSession!!
        val vocSession = vocoderSession!!
        val style = loadVoiceStyleLocked(styleSpec)

        val (textIds, textMask) = proc.encodeChunk(chunk, SupertonicConfig.DEFAULT_LANG)
        val textLen = textIds.size.toLong()
        if (textLen <= 0L) {
            throw IllegalStateException("El texto codificado quedó vacío (unicode_indexer.json).")
        }

        OnnxTensor.createTensor(ortEnv, LongBuffer.wrap(textIds), longArrayOf(1L, textLen)).use { textIdsTensor ->
            OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(textMask), longArrayOf(1L, 1L, textLen)).use { textMaskTensor ->
                OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(style.dpData), style.dpDims).use { styleDpTensor ->
                    OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(style.ttlData), style.ttlDims).use { styleTtlTensor ->

                        // 1. Predictor de duración
                        val predictedSec = try {
                            dpSession.run(
                                mapOf(
                                    "text_ids" to textIdsTensor,
                                    "style_dp" to styleDpTensor,
                                    "text_mask" to textMaskTensor
                                )
                            ).use { res ->
                                val outTensor = res[0] as OnnxTensor
                                val buf = outTensor.floatBuffer.duplicate().also { it.rewind() }
                                if (!buf.hasRemaining()) {
                                    throw IllegalStateException("duration_predictor devolvió tensor vacío.")
                                }
                                val raw = buf.get()
                                if (!raw.isFinite() || raw <= 0f) 0.5f else raw.coerceAtLeast(0.25f)
                            }
                        } catch (e: Exception) {
                            throw IllegalStateException(
                                "Error en duration_predictor (entradas=${dpSession.inputNames}): ${e.message ?: e.javaClass.simpleName}",
                                e
                            )
                        }

                        val scaledSec = (predictedSec / speed).coerceIn(0.25f, 35.0f)
                        val wavLen = max(1, (scaledSec * meta.sampleRate).toInt())
                        val latentLen = max(1, ceil(wavLen.toFloat() / meta.chunkSize.toFloat()).toInt())
                        val latentChannels = meta.totalLatentChannels

                        // 2. Codificador de texto
                        val textEmbArr: FloatArray
                        val textEmbDims: LongArray
                        try {
                            teSession.run(
                                mapOf(
                                    "text_ids" to textIdsTensor,
                                    "style_ttl" to styleTtlTensor,
                                    "text_mask" to textMaskTensor
                                )
                            ).use { res ->
                                val teOut = res[0] as OnnxTensor
                                textEmbDims = teOut.info.shape
                                val fb = teOut.floatBuffer.duplicate().also { it.rewind() }
                                textEmbArr = FloatArray(fb.remaining())
                                fb.get(textEmbArr)
                            }
                        } catch (e: Exception) {
                            throw IllegalStateException(
                                "Error en text_encoder (entradas=${teSession.inputNames}): ${e.message ?: e.javaClass.simpleName}",
                                e
                            )
                        }

                        if (textEmbArr.isEmpty()) {
                            throw IllegalStateException("text_encoder devolvió embeddings vacíos.")
                        }

                        val latentMaskData = FloatArray(latentLen) { 1.0f }
                        val latentShape = longArrayOf(1L, latentChannels.toLong(), latentLen.toLong())
                        val latentTotal = latentChannels * latentLen
                        var currentLatent = sampleNoisyLatent(latentTotal)

                        OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(textEmbArr), textEmbDims).use { textEmbTensor ->
                            OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(latentMaskData), longArrayOf(1L, 1L, latentLen.toLong())).use { latentMaskTensor ->
                                OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(floatArrayOf(totalSteps.toFloat())), longArrayOf(1L)).use { totalStepTensor ->
                                    // 3. Flujo iterativo en vector_estimator.onnx
                                    for (step in 0 until totalSteps) {
                                        if (isRunCancelled(runId)) throw CancellationException("Lectura detenida")
                                        OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(currentLatent), latentShape).use { noisyTensor ->
                                            OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(floatArrayOf(step.toFloat())), longArrayOf(1L)).use { curStepTensor ->
                                                try {
                                                    veSession.run(
                                                        mapOf(
                                                            "noisy_latent" to noisyTensor,
                                                            "text_emb" to textEmbTensor,
                                                            "style_ttl" to styleTtlTensor,
                                                            "latent_mask" to latentMaskTensor,
                                                            "text_mask" to textMaskTensor,
                                                            "current_step" to curStepTensor,
                                                            "total_step" to totalStepTensor
                                                        )
                                                    ).use { res ->
                                                        val outFb = (res[0] as OnnxTensor).floatBuffer.duplicate().also { it.rewind() }
                                                        val nextLatent = FloatArray(outFb.remaining())
                                                        outFb.get(nextLatent)
                                                        if (nextLatent.size != latentTotal) {
                                                            throw IllegalStateException(
                                                                "vector_estimator cambió tamaño inesperado: ${nextLatent.size} != $latentTotal"
                                                            )
                                                        }
                                                        currentLatent = nextLatent
                                                    }
                                                } catch (ce: CancellationException) {
                                                    throw ce
                                                } catch (e: Exception) {
                                                    throw IllegalStateException(
                                                        "Error en vector_estimator paso ${step + 1}/$totalSteps (entradas=${veSession.inputNames}): ${e.message ?: e.javaClass.simpleName}",
                                                        e
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 4. Vocoder (latent -> wav)
                        return try {
                            OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(currentLatent), latentShape).use { finalLatentTensor ->
                                vocSession.run(mapOf("latent" to finalLatentTensor)).use { res ->
                                    val wavFb = (res[0] as OnnxTensor).floatBuffer.duplicate().also { it.rewind() }
                                    val rawSamples = FloatArray(wavFb.remaining())
                                    wavFb.get(rawSamples)
                                    val trimmedLen = wavLen.coerceAtMost(rawSamples.size)
                                    val trimmed = if (trimmedLen == rawSamples.size) rawSamples else rawSamples.copyOf(trimmedLen)
                                    trimmed to scaledSec
                                }
                            }
                        } catch (e: Exception) {
                            throw IllegalStateException(
                                "Error en vocoder (entradas=${vocSession.inputNames}): ${e.message ?: e.javaClass.simpleName}",
                                e
                            )
                        }
                    }
                }
            }
        }
    }

    /** Muestreo Gaussiano Box-Muller equivalente a sampleNoisyLatent() en Helper.java */
    private fun sampleNoisyLatent(size: Int): FloatArray {
        val out = FloatArray(size)
        var i = 0
        while (i < size) {
            val u1 = max(1e-7, rng.nextDouble())
            val u2 = rng.nextDouble()
            val z0 = (sqrt(-2.0 * ln(u1)) * cos(2.0 * Math.PI * u2)).toFloat()
            out[i] = z0
            i++
        }
        return out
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

    private fun audioTrackErrorLabel(code: Int): String = when (code) {
        AudioTrack.ERROR_INVALID_OPERATION -> "ERROR_INVALID_OPERATION"
        AudioTrack.ERROR_BAD_VALUE -> "ERROR_BAD_VALUE"
        AudioTrack.ERROR_DEAD_OBJECT -> "ERROR_DEAD_OBJECT"
        AudioTrack.ERROR -> "ERROR"
        else -> "desconocido"
    }

    private fun releaseSessionsLocked() {
        runCatching { durationSession?.close() }
        runCatching { textEncoderSession?.close() }
        runCatching { vectorEstimatorSession?.close() }
        runCatching { vocoderSession?.close() }
        durationSession = null
        textEncoderSession = null
        vectorEstimatorSession = null
        vocoderSession = null
        voiceStyleCache.clear()
        synchronized(cacheLock) {
            audioCache.clear()
            cacheBytes = 0L
        }
    }

    fun release() {
        stopPlayback()
        synchronized(lock) {
            releaseSessionsLocked()
        }
    }
}
