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
import android.os.Process
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.Locale
import java.util.Random
import java.util.concurrent.Executors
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
    val currentChunk: Int = 0,
    val totalChunks: Int = 0,
    val failedChunksCount: Int = 0,
    val lastDetail: String = ""
) {
    fun toCompactString(): String {
        if (sampleRateHz == 0 && lastDetail.isBlank()) return ""
        return buildString {
            if (styleId.isNotBlank()) append("Voz $styleId")
            if (totalChunks > 0) append(" • Frase $currentChunk/$totalChunks")
            if (sampleRateHz > 0) append(" • ${sampleRateHz} Hz")
            if (peakAmplitude > 0f) {
                append(" • pico ${String.format(Locale.US, "%.3f", peakAmplitude)}")
            }
            if (mediaVolume >= 0 && mediaMaxVolume > 0) {
                append(" • vol $mediaVolume/$mediaMaxVolume")
            }
            if (failedChunksCount > 0) append(" • $failedChunksCount frase(s) con error")
            if (lastDetail.isNotBlank()) append(" • $lastDetail")
        }.trim(' ', '•')
    }
}

/**
 * Motor local de síntesis con Supertonic 3 + ONNX Runtime (com.microsoft.onnxruntime).
 * Estabilidad y rendimiento:
 * - Un solo hilo de fondo dedicado para ONNX (evita competencia de CPU y bloqueos de UI).
 * - Modelo cargado una sola vez y reutilizado en toda la app.
 * - Frases cortas con cola de 3 frases preparadas por adelantado.
 * - Sin caché PCM gigante: cada audio se convierte por bloques y se libera al terminar de sonar.
 * - Arena allocator de CPU desactivada para evitar crecimiento de RAM nativa y cierres por OOM.
 * - Reintento automático por frase si una falla, sin cerrar la app ni cortar el resto de la clase.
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

    private class SynthesizedChunk(
        val index: Int,
        val total: Int,
        var pcm: FloatArray?,
        val predictedSec: Float,
        val peak: Float,
        val rms: Float,
        val nanCount: Int
    )

    private val lock = Any()
    private val onnxExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread({
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
            runnable.run()
        }, "supertonic-onnx-worker").apply { isDaemon = true }
    }
    private val onnxDispatcher = onnxExecutor.asCoroutineDispatcher()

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
    suspend fun preload(initialVoice: SupertonicConfig.VoiceStyleSpec? = null) = withContext(onnxDispatcher) {
        synchronized(lock) {
            if (!modelManager.areAllAssetsValid()) return@withContext
            SupertonicCrashReporter.updateStage("preload ONNX")
            ensureLoadedLocked()
            if (initialVoice != null) {
                runCatching { loadVoiceStyleLocked(initialVoice) }
            }
            SupertonicCrashReporter.updateStage("idle (modelo precargado)")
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

        val optimalThreads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
        metadata = parseTtsMetadata(modelManager.modelFile("onnx/tts.json"))
        textProcessor = SupertonicTextProcessor(modelManager.modelFile("onnx/unicode_indexer.json"))

        try {
            OrtSession.SessionOptions().use { opts ->
                opts.setIntraOpNumThreads(optimalThreads)
                opts.setInterOpNumThreads(1)
                opts.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
                opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
                // Evita que el arena allocator nativo de ONNX retenga RAM indefinidamente y cierre la app.
                opts.setCPUArenaAllocator(false)
                opts.setMemoryPatternOptimization(false)

                durationSession = ortEnv.createSession(modelManager.modelFile("onnx/duration_predictor.onnx").absolutePath, opts)
                textEncoderSession = ortEnv.createSession(modelManager.modelFile("onnx/text_encoder.onnx").absolutePath, opts)
                vectorEstimatorSession = ortEnv.createSession(modelManager.modelFile("onnx/vector_estimator.onnx").absolutePath, opts)
                vocoderSession = ortEnv.createSession(modelManager.modelFile("onnx/vocoder.onnx").absolutePath, opts)
            }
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
     * - Productor (hilo único de fondo ONNX): prepara hasta 3 frases cortas por adelantado y reintenta si una falla.
     * - Consumidor (IO): reproduce cada frase en un único AudioTrack continuo y libera su memoria al instante.
     */
    suspend fun synthesizeAndPlay(
        text: String,
        styleSpec: SupertonicConfig.VoiceStyleSpec,
        speed: Float = SupertonicConfig.DEFAULT_SPEED,
        totalSteps: Int = SupertonicConfig.DEFAULT_TOTAL_STEPS,
        runId: Long = nextRunId(),
        onDiagnostics: (SupertonicDiagnostics) -> Unit = {},
        onChunkError: (String) -> Unit = {},
        onSynthesisFinished: () -> Unit = {}
    ): SupertonicDiagnostics = withContext(onnxDispatcher) {
        if (isRunCancelled(runId)) throw CancellationException("Lectura cancelada")

        val (mediaVol, mediaMaxVol) = readMediaVolume()
        if (mediaVol == 0) {
            throw IllegalStateException(
                "El volumen multimedia del teléfono está en 0 (0/$mediaMaxVol). Súbelo para escuchar a Supertonic."
            )
        }

        val (chunks, meta, sampleRate) = synchronized(lock) {
            SupertonicCrashReporter.updateStage("cargando modelo (${styleSpec.styleId})")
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
        val silenceSamples = (sampleRate * SupertonicConfig.SILENCE_BETWEEN_CHUNKS_SEC).toInt().coerceAtLeast(0)
        val silencePcm = ShortArray(silenceSamples)

        var lastDiag = SupertonicDiagnostics(
            sampleRateHz = sampleRate,
            styleId = styleSpec.styleId,
            mediaVolume = mediaVol,
            mediaMaxVolume = mediaMaxVol,
            totalChunks = chunks.size
        )

        val channel = Channel<SynthesizedChunk>(capacity = SupertonicConfig.PREFETCH_CHUNKS_AHEAD)
        var failedChunksCount = 0
        var lastChunkFailureMessage: String? = null
        var succeededChunksCount = 0

        coroutineScope {
            val producer = launch(onnxDispatcher) {
                try {
                    for ((chunkIdx, chunk) in chunks.withIndex()) {
                        ensureActive()
                        if (isRunCancelled(runId)) break

                        var chunkResult: SynthesizedChunk? = null
                        var lastErr: Throwable? = null

                        for (attempt in 0..SupertonicConfig.CHUNK_MAX_RETRIES) {
                            ensureActive()
                            if (isRunCancelled(runId)) break
                            try {
                                SupertonicCrashReporter.updateStage(
                                    "sintetizando frase ${chunkIdx + 1}/${chunks.size} (${styleSpec.styleId}, intento ${attempt + 1})"
                                )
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
                                val wavFloats = generated.first
                                val predictedSec = generated.second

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
                                    throw IllegalStateException("ONNX devolvió 0 muestras en frase ${chunkIdx + 1}.")
                                }
                                if (nanCount == wavFloats.size) {
                                    throw IllegalStateException("ONNX generó audio inválido (NaN) en frase ${chunkIdx + 1}.")
                                }
                                if (peak < 0.0005f || rms < 0.00005f) {
                                    throw IllegalStateException(
                                        "ONNX generó silencio en frase ${chunkIdx + 1} (pico=${String.format(Locale.US, "%.5f", peak)})."
                                    )
                                }

                                chunkResult = SynthesizedChunk(
                                    index = chunkIdx + 1,
                                    total = chunks.size,
                                    pcm = wavFloats,
                                    predictedSec = predictedSec,
                                    peak = peak,
                                    rms = rms,
                                    nanCount = nanCount
                                )
                                break
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (t: Throwable) {
                                lastErr = t
                                if (t is OutOfMemoryError) {
                                    System.gc()
                                }
                                SupertonicCrashReporter.recordNonFatal(
                                    appContext,
                                    "frase ${chunkIdx + 1}/${chunks.size} intento ${attempt + 1}",
                                    t
                                )
                                if (attempt < SupertonicConfig.CHUNK_MAX_RETRIES && !isRunCancelled(runId)) {
                                    delay(90L)
                                }
                            }
                        }

                        if (isRunCancelled(runId)) break

                        if (chunkResult != null) {
                            succeededChunksCount++
                            channel.send(chunkResult)
                        } else {
                            failedChunksCount++
                            val detail = lastErr?.message?.takeIf { it.isNotBlank() }
                                ?: lastErr?.javaClass?.simpleName
                                ?: "error desconocido"
                            val warning = "Error en frase ${chunkIdx + 1}/${chunks.size} tras ${SupertonicConfig.CHUNK_MAX_RETRIES + 1} intentos: $detail"
                            lastChunkFailureMessage = warning
                            onChunkError(warning)
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } finally {
                    channel.close()
                }
            }

            // Consumidor: reproduce en AudioTrack y libera cada FloatArray apenas termina de escribirse
            withContext(Dispatchers.IO) {
                var track: AudioTrack? = null
                var focusReq: AudioFocusRequest? = null
                var startedPlayingCallback = false
                var totalFramesWritten = 0L

                try {
                    for (item in channel) {
                        coroutineContext.ensureActive()
                        if (isRunCancelled(runId)) {
                            item.pcm = null
                            break
                        }

                        val samples = item.pcm ?: continue
                        lastDiag = lastDiag.copy(
                            predictedDurationSec = item.predictedSec,
                            generatedSamples = samples.size,
                            peakAmplitude = item.peak,
                            rmsAmplitude = item.rms,
                            currentChunk = item.index,
                            totalChunks = item.total,
                            failedChunksCount = failedChunksCount,
                            lastDetail = "Frase ${item.index}/${item.total}"
                        )
                        onDiagnostics(lastDiag)

                        if (track == null) {
                            val opened = openAudioTrack(sampleRate)
                            track = opened.first
                            focusReq = opened.second
                            if (isRunCancelled(runId)) {
                                item.pcm = null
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

                        SupertonicCrashReporter.updateStage("reproduciendo frase ${item.index}/${item.total} (${styleSpec.styleId})")
                        // Convierte y escribe en bloques de 4096 muestras para no duplicar todo el audio en RAM
                        val writtenFrames = streamFloatChunkToTrack(track, samples, runId)
                        totalFramesWritten += writtenFrames
                        // Libera inmediatamente el audio recién reproducido
                        item.pcm = null

                        if (item.index < item.total && silencePcm.isNotEmpty() && !isRunCancelled(runId)) {
                            writeAllFrames(track, silencePcm, runId)
                            totalFramesWritten += silencePcm.size
                        }
                    }

                    if (!isRunCancelled(runId) && succeededChunksCount == 0 && lastChunkFailureMessage != null) {
                        throw IllegalStateException(lastChunkFailureMessage)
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
                        lastDiag = lastDiag.copy(
                            audioTrackState = "OK (${sampleRate} Hz)",
                            failedChunksCount = failedChunksCount,
                            lastDetail = if (failedChunksCount > 0) {
                                "Terminado con $failedChunksCount frase(s) con error"
                            } else {
                                "AudioTrack: OK (${sampleRate} Hz)"
                            }
                        )
                        onDiagnostics(lastDiag)
                    }
                    if (isRunCancelled(runId)) {
                        throw CancellationException("Lectura detenida")
                    }
                } finally {
                    producer.cancel()
                    // Drena cualquier chunk pendiente para liberar sus referencias inmediatamente
                    while (true) {
                        val leftover = channel.tryReceive().getOrNull() ?: break
                        leftover.pcm = null
                    }
                    if (track != null) {
                        if (activeTrack === track) activeTrack = null
                        runCatching { track.stop() }
                        runCatching { track.release() }
                    }
                    abandonFocus(focusReq)
                    SupertonicCrashReporter.updateStage("idle")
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

    /** Convierte y escribe FloatArray -> PCM16 por bloques pequeños para evitar picos de memoria. */
    private suspend fun streamFloatChunkToTrack(track: AudioTrack, samples: FloatArray, runId: Long): Long {
        var peak = 0f
        for (s in samples) {
            if (s.isFinite()) {
                val a = abs(s)
                if (a > peak) peak = a
            }
        }
        val gain = if (peak in 0.001f..0.35f) (0.75f / peak).coerceAtMost(6.0f) else 1.0f
        val sliceSize = 4096
        val sliceBuf = ShortArray(sliceSize)
        var pos = 0
        var totalWritten = 0L

        while (pos < samples.size && !isRunCancelled(runId)) {
            coroutineContext.ensureActive()
            val count = minOf(sliceSize, samples.size - pos)
            for (i in 0 until count) {
                val raw = samples[pos + i]
                val clamped = if (raw.isFinite()) (raw * gain).coerceIn(-1.0f, 1.0f) else 0f
                sliceBuf[i] = (clamped * 32767.0f).toInt().toShort()
            }
            var offset = 0
            while (offset < count && !isRunCancelled(runId)) {
                coroutineContext.ensureActive()
                val written = track.write(sliceBuf, offset, count - offset)
                if (written < 0) {
                    throw IllegalStateException("AudioTrack.write falló (código=$written, ${audioTrackErrorLabel(written)}).")
                }
                if (written == 0) {
                    Thread.sleep(10L)
                    continue
                }
                offset += written
            }
            pos += count
            totalWritten += offset
        }
        return totalWritten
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
    }

    fun release() {
        stopPlayback()
        synchronized(lock) {
            releaseSessionsLocked()
        }
    }
}
