package com.example.voice.supertonic

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.model.AiPersonality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.FloatBuffer
import java.util.Random
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Motor local de síntesis con Supertonic 3 + ONNX Runtime (com.microsoft.onnxruntime).
 * Sigue el flujo oficial de github.com/supertone-inc/supertonic (java/Helper.java y ExampleONNX.java):
 *   1) duration_predictor.onnx (text_ids, style_dp, text_mask -> duration)
 *   2) text_encoder.onnx (text_ids, style_ttl, text_mask -> text_emb)
 *   3) vector_estimator.onnx x total_step (noisy_latent, text_emb, style_ttl, latent_mask, text_mask, current_step, total_step -> denoised_latent)
 *   4) vocoder.onnx (latent -> wav)
 *
 * NO utiliza Android TextToSpeech como reemplazo.
 */
class SupertonicTtsEngine(private val modelManager: SupertonicModelManager) {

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

    private val lock = Any()
    private var env: OrtEnvironment? = null
    private var durationSession: OrtSession? = null
    private var textEncoderSession: OrtSession? = null
    private var vectorEstimatorSession: OrtSession? = null
    private var vocoderSession: OrtSession? = null
    private var metadata: TtsMetadata? = null
    private var textProcessor: SupertonicTextProcessor? = null
    private val voiceStyleCache = mutableMapOf<String, VoiceStyleTensors>()
    private val rng = Random()

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var stopRequested = false

    private fun ensureLoadedLocked() {
        if (durationSession != null && textEncoderSession != null &&
            vectorEstimatorSession != null && vocoderSession != null &&
            metadata != null && textProcessor != null
        ) {
            return
        }

        if (!modelManager.areAllAssetsValid()) {
            throw IllegalStateException("Los modelos de Supertonic 3 aún no están descargados.")
        }

        val ortEnv = env ?: OrtEnvironment.getEnvironment().also { env = it }
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }

        metadata = parseTtsMetadata(modelManager.modelFile("onnx/tts.json"))
        textProcessor = SupertonicTextProcessor(modelManager.modelFile("onnx/unicode_indexer.json"))

        durationSession = ortEnv.createSession(modelManager.modelFile("onnx/duration_predictor.onnx").absolutePath, opts)
        textEncoderSession = ortEnv.createSession(modelManager.modelFile("onnx/text_encoder.onnx").absolutePath, opts)
        vectorEstimatorSession = ortEnv.createSession(modelManager.modelFile("onnx/vector_estimator.onnx").absolutePath, opts)
        vocoderSession = ortEnv.createSession(modelManager.modelFile("onnx/vocoder.onnx").absolutePath, opts)
    }

    private fun parseTtsMetadata(ttsJsonFile: File): TtsMetadata {
        val root = JSONObject(ttsJsonFile.readText(Charsets.UTF_8))
        val ae = root.optJSONObject("ae") ?: JSONObject()
        val ttl = root.optJSONObject("ttl") ?: JSONObject()
        return TtsMetadata(
            sampleRate = ae.optInt("sample_rate", 44_100),
            baseChunkSize = ae.optInt("base_chunk_size", 512),
            chunkCompressFactor = ttl.optInt("chunk_compress_factor", 6),
            latentDim = ttl.optInt("latent_dim", 24)
        )
    }

    private fun loadVoiceStyleLocked(spec: SupertonicConfig.VoiceStyleSpec): VoiceStyleTensors {
        voiceStyleCache[spec.styleId]?.let { return it }
        val file = modelManager.modelFile(spec.relativePath)
        val root = JSONObject(file.readText(Charsets.UTF_8))
        val ttlObj = root.getJSONObject("style_ttl")
        val dpObj = root.getJSONObject("style_dp")

        val (ttlData, ttlDims) = parseTensorObject(ttlObj)
        val (dpData, dpDims) = parseTensorObject(dpObj)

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
        return out to dims
    }

    fun stopPlayback() {
        stopRequested = true
        val track = activeTrack
        activeTrack = null
        if (track != null) {
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    suspend fun synthesizeAndPlay(
        text: String,
        personality: AiPersonality,
        speed: Float = SupertonicConfig.DEFAULT_SPEED,
        totalSteps: Int = SupertonicConfig.DEFAULT_TOTAL_STEPS,
        onSynthesisFinished: () -> Unit = {}
    ) = withContext(Dispatchers.Default) {
        stopRequested = false
        val styleSpec = SupertonicConfig.voiceForTutor(personality)

        val (chunks, meta, sampleRate) = synchronized(lock) {
            ensureLoadedLocked()
            val proc = textProcessor!!
            val m = metadata!!
            Triple(proc.chunkText(text), m, m.sampleRate)
        }

        if (chunks.isEmpty()) return@withContext

        val silenceSamples = (sampleRate * SupertonicConfig.SILENCE_BETWEEN_CHUNKS_SEC).toInt().coerceAtLeast(0)
        var startedPlayingCallback = false

        for ((chunkIdx, chunk) in chunks.withIndex()) {
            coroutineContext.ensureActive()
            if (stopRequested) break

            val wavFloats = synchronized(lock) {
                synthesizeSingleChunkLocked(
                    chunk = chunk,
                    styleSpec = styleSpec,
                    meta = meta,
                    speed = speed.coerceIn(0.75f, 1.4f),
                    totalSteps = totalSteps.coerceIn(2, 12)
                )
            }

            if (!startedPlayingCallback) {
                startedPlayingCallback = true
                onSynthesisFinished()
            }

            coroutineContext.ensureActive()
            if (stopRequested) break

            playFloatPcm(wavFloats, sampleRate)

            if (chunkIdx < chunks.lastIndex && silenceSamples > 0 && !stopRequested) {
                playFloatPcm(FloatArray(silenceSamples), sampleRate)
            }
        }
    }

    private fun synthesizeSingleChunkLocked(
        chunk: String,
        styleSpec: SupertonicConfig.VoiceStyleSpec,
        meta: TtsMetadata,
        speed: Float,
        totalSteps: Int
    ): FloatArray {
        val ortEnv = env!!
        val proc = textProcessor!!
        val dpSession = durationSession!!
        val teSession = textEncoderSession!!
        val veSession = vectorEstimatorSession!!
        val vocSession = vocoderSession!!
        val style = loadVoiceStyleLocked(styleSpec)

        val (textIds, textMask) = proc.encodeChunk(chunk, SupertonicConfig.DEFAULT_LANG)
        val textLen = textIds.size.toLong()

        OnnxTensor.createTensor(ortEnv, arrayOf(textIds)).use { textIdsTensor ->
            OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(textMask), longArrayOf(1L, 1L, textLen)).use { textMaskTensor ->
                OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(style.dpData), style.dpDims).use { styleDpTensor ->
                    OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(style.ttlData), style.ttlDims).use { styleTtlTensor ->

                        // 1. Predictor de duración
                        val predictedSec = dpSession.run(
                            mapOf(
                                "text_ids" to textIdsTensor,
                                "style_dp" to styleDpTensor,
                                "text_mask" to textMaskTensor
                            )
                        ).use { res ->
                            val buf = (res[0] as OnnxTensor).floatBuffer
                            buf.get(0).coerceAtLeast(0.25f)
                        }

                        val scaledSec = (predictedSec / speed).coerceIn(0.25f, 35.0f)
                        val wavLen = max(1, (scaledSec * meta.sampleRate).toInt())
                        val latentLen = max(1, ceil(wavLen.toFloat() / meta.chunkSize.toFloat()).toInt())
                        val latentChannels = meta.totalLatentChannels

                        // 2. Codificador de texto
                        val textEmbArr: FloatArray
                        val textEmbDims: LongArray
                        teSession.run(
                            mapOf(
                                "text_ids" to textIdsTensor,
                                "style_ttl" to styleTtlTensor,
                                "text_mask" to textMaskTensor
                            )
                        ).use { res ->
                            val teOut = res[0] as OnnxTensor
                            textEmbDims = teOut.info.shape
                            val fb = teOut.floatBuffer
                            textEmbArr = FloatArray(fb.remaining())
                            fb.get(textEmbArr)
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
                                        if (stopRequested) throw CancellationException("Lectura detenida")
                                        OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(currentLatent), latentShape).use { noisyTensor ->
                                            OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(floatArrayOf(step.toFloat())), longArrayOf(1L)).use { curStepTensor ->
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
                                                    val outFb = (res[0] as OnnxTensor).floatBuffer
                                                    val nextLatent = FloatArray(outFb.remaining())
                                                    outFb.get(nextLatent)
                                                    currentLatent = nextLatent
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 4. Vocoder (latent -> wav)
                        OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(currentLatent), latentShape).use { finalLatentTensor ->
                            vocSession.run(mapOf("latent" to finalLatentTensor)).use { res ->
                                val wavFb = (res[0] as OnnxTensor).floatBuffer
                                val rawSamples = FloatArray(wavFb.remaining())
                                wavFb.get(rawSamples)
                                val trimmedLen = wavLen.coerceAtMost(rawSamples.size)
                                return if (trimmedLen == rawSamples.size) rawSamples else rawSamples.copyOf(trimmedLen)
                            }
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

    private suspend fun playFloatPcm(samples: FloatArray, sampleRate: Int) = withContext(Dispatchers.IO) {
        if (samples.isEmpty() || stopRequested) return@withContext

        val pcm16 = ShortArray(samples.size) { i ->
            val clamped = samples[i].coerceIn(-1.0f, 1.0f)
            (clamped * 32767.0f).toInt().toShort()
        }

        val minBufBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(8192)

        val track = AudioTrack.Builder()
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
            .setBufferSizeInBytes(minBufBytes * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        activeTrack = track
        try {
            track.play()
            var offset = 0
            val chunk = 2048
            while (offset < pcm16.size && !stopRequested) {
                coroutineContext.ensureActive()
                val toWrite = minOf(chunk, pcm16.size - offset)
                val written = track.write(pcm16, offset, toWrite)
                if (written <= 0) break
                offset += written
            }
            if (!stopRequested) {
                // Breve espera para no cortar las últimas muestras reproducidas
                val drainMs = ((minBufBytes / 2).toLong() * 1000L / sampleRate).coerceIn(40L, 180L)
                Thread.sleep(drainMs)
            }
        } finally {
            if (activeTrack === track) activeTrack = null
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    fun release() {
        stopPlayback()
        synchronized(lock) {
            runCatching { durationSession?.close() }
            runCatching { textEncoderSession?.close() }
            runCatching { vectorEstimatorSession?.close() }
            runCatching { vocoderSession?.close() }
            durationSession = null
            textEncoderSession = null
            vectorEstimatorSession = null
            vocoderSession = null
            voiceStyleCache.clear()
        }
    }
}
