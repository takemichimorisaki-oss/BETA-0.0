package com.example.voice.supertonic

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

sealed class SupertonicDownloadState {
    data object NotDownloaded : SupertonicDownloadState()
    data class Downloading(
        val progressFraction: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val currentFileLabel: String,
        val fileIndex: Int,
        val totalFiles: Int
    ) : SupertonicDownloadState()

    data object Ready : SupertonicDownloadState()
    data class Error(val message: String) : SupertonicDownloadState()
}

data class SupertonicAssetsReport(
    val totalRequired: Int,
    val validCount: Int,
    val missingOrInvalid: List<String>,
    val diskUsageMb: Int
) {
    val isComplete: Boolean get() = missingOrInvalid.isEmpty() && validCount == totalRequired
    val summaryLine: String
        get() = if (isComplete) {
            "Modelos completos: $validCount/$totalRequired archivos ($diskUsageMb MB)."
        } else {
            "Modelos incompletos: $validCount/$totalRequired válidos ($diskUsageMb MB). Faltan o están dañados: ${missingOrInvalid.joinToString(", ")}."
        }
}

/**
 * Descarga y verifica estrictamente los archivos oficiales de Supertonic 3 en filesDir/supertonic3/.
 * Valida Content-Length, integridad JSON (evita HTML o punteros LFS) y usa .tmp -> rename.
 */
class SupertonicModelManager(context: Context) {

    private val rootDir: File = File(context.applicationContext.filesDir, SupertonicConfig.MODELS_DIR_NAME)

    private val _state = MutableStateFlow(computeInitialState())
    val state: StateFlow<SupertonicDownloadState> = _state.asStateFlow()

    fun modelFile(relativePath: String): File = File(rootDir, relativePath)

    fun modelsRootDir(): File = rootDir

    private fun computeInitialState(): SupertonicDownloadState {
        return if (areAllAssetsValid()) {
            SupertonicDownloadState.Ready
        } else {
            SupertonicDownloadState.NotDownloaded
        }
    }

    fun inspectAssets(): SupertonicAssetsReport {
        val missingOrInvalid = mutableListOf<String>()
        var validCount = 0
        for (asset in SupertonicConfig.REQUIRED_ASSETS) {
            val file = modelFile(asset.relativePath)
            val problem = validateAssetFile(file, asset)
            if (problem == null) {
                validCount++
            } else {
                missingOrInvalid.add("${asset.relativePath} ($problem)")
            }
        }
        return SupertonicAssetsReport(
            totalRequired = SupertonicConfig.REQUIRED_ASSETS.size,
            validCount = validCount,
            missingOrInvalid = missingOrInvalid,
            diskUsageMb = diskUsageMb()
        )
    }

    fun areAllAssetsValid(): Boolean {
        return SupertonicConfig.REQUIRED_ASSETS.all { asset ->
            validateAssetFile(modelFile(asset.relativePath), asset) == null
        }
    }

    /**
     * Retorna null si el archivo es válido, o una descripción corta del problema.
     */
    private fun validateAssetFile(file: File, asset: SupertonicConfig.ModelAsset): String? {
        if (!file.exists()) return "no existe"
        val size = file.length()
        val minBytes = minValidBytesFor(asset)
        if (size < minBytes) return "incompleto: ${size / 1024} KB"

        if (asset.relativePath.endsWith(".json")) {
            return runCatching {
                val text = file.readText(Charsets.UTF_8).trim()
                if (text.startsWith("version https://git-lfs", ignoreCase = true)) {
                    return@runCatching "puntero LFS en vez del archivo real"
                }
                if (text.startsWith("<")) {
                    return@runCatching "respuesta HTML en vez de JSON"
                }
                when {
                    asset.relativePath.endsWith("tts.json") -> {
                        val obj = JSONObject(text)
                        if (!obj.has("ae") || !obj.has("ttl")) "JSON tts.json incompleto" else null
                    }
                    asset.relativePath.endsWith("unicode_indexer.json") -> {
                        val arr = JSONArray(text)
                        if (arr.length() < 100) "índice Unicode demasiado corto (${arr.length()})" else null
                    }
                    asset.relativePath.startsWith("voice_styles/") -> {
                        val obj = JSONObject(text)
                        if (!obj.has("style_ttl") || !obj.has("style_dp")) "estilo de voz inválido" else null
                    }
                    else -> null
                }
            }.getOrElse { e ->
                "JSON corrupto: ${e.message ?: "error de lectura"}"
            }
        }
        return null
    }

    private fun minValidBytesFor(asset: SupertonicConfig.ModelAsset): Long {
        return when {
            asset.relativePath.endsWith(".onnx") -> (asset.approxBytes * 0.80).toLong().coerceAtLeast(100_000L)
            asset.relativePath.endsWith("tts.json") -> 200L
            else -> 10_000L
        }
    }

    fun refreshState() {
        if (_state.value !is SupertonicDownloadState.Downloading) {
            _state.value = if (areAllAssetsValid()) {
                SupertonicDownloadState.Ready
            } else {
                SupertonicDownloadState.NotDownloaded
            }
        }
    }

    suspend fun downloadAllAssets(): Result<Unit> = withContext(Dispatchers.IO) {
        val preReport = inspectAssets()
        if (preReport.isComplete) {
            _state.value = SupertonicDownloadState.Ready
            return@withContext Result.success(Unit)
        }

        val assets = SupertonicConfig.REQUIRED_ASSETS
        val totalApprox = SupertonicConfig.TOTAL_APPROX_BYTES.coerceAtLeast(1L)
        var completedBytes = 0L

        try {
            rootDir.mkdirs()

            assets.forEachIndexed { idx, asset ->
                coroutineContext.ensureActive()
                val targetFile = modelFile(asset.relativePath)
                targetFile.parentFile?.mkdirs()

                if (validateAssetFile(targetFile, asset) == null) {
                    completedBytes += targetFile.length()
                    _state.value = SupertonicDownloadState.Downloading(
                        progressFraction = (completedBytes.toFloat() / totalApprox.toFloat()).coerceIn(0f, 0.99f),
                        downloadedBytes = completedBytes,
                        totalBytes = totalApprox,
                        currentFileLabel = asset.label,
                        fileIndex = idx + 1,
                        totalFiles = assets.size
                    )
                    return@forEachIndexed
                }

                // Si existe pero está corrupto o incompleto, lo borramos antes de reintentar
                if (targetFile.exists()) targetFile.delete()

                val tmpFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
                if (tmpFile.exists()) tmpFile.delete()

                _state.value = SupertonicDownloadState.Downloading(
                    progressFraction = (completedBytes.toFloat() / totalApprox.toFloat()).coerceIn(0f, 0.99f),
                    downloadedBytes = completedBytes,
                    totalBytes = totalApprox,
                    currentFileLabel = asset.label,
                    fileIndex = idx + 1,
                    totalFiles = assets.size
                )

                val (fileBytes, expectedLength) = downloadSingleFileWithRedirects(
                    urlString = asset.downloadUrl,
                    destinationTmp = tmpFile,
                    onProgress = { deltaRead ->
                        completedBytes += deltaRead
                        _state.value = SupertonicDownloadState.Downloading(
                            progressFraction = (completedBytes.toFloat() / totalApprox.toFloat()).coerceIn(0f, 0.99f),
                            downloadedBytes = completedBytes,
                            totalBytes = totalApprox,
                            currentFileLabel = asset.label,
                            fileIndex = idx + 1,
                            totalFiles = assets.size
                        )
                    }
                )

                if (expectedLength > 0L && fileBytes != expectedLength) {
                    tmpFile.delete()
                    throw IllegalStateException(
                        "Descarga cortada en ${asset.label}: recibidos $fileBytes de $expectedLength bytes."
                    )
                }

                val tmpProblem = validateAssetFile(tmpFile, asset)
                if (tmpProblem != null) {
                    tmpFile.delete()
                    throw IllegalStateException("Archivo inválido (${asset.label}): $tmpProblem")
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                }
            }

            val finalReport = inspectAssets()
            if (!finalReport.isComplete) {
                throw IllegalStateException(finalReport.summaryLine)
            }
            _state.value = SupertonicDownloadState.Ready
            Result.success(Unit)
        } catch (ce: CancellationException) {
            cleanupTempFiles(rootDir)
            _state.value = if (areAllAssetsValid()) {
                SupertonicDownloadState.Ready
            } else {
                SupertonicDownloadState.Error("Descarga cancelada. Puedes reintentar cuando tengas conexión.")
            }
            throw ce
        } catch (e: Exception) {
            cleanupTempFiles(rootDir)
            val msg = e.message?.takeIf { it.isNotBlank() }
                ?: "No se pudieron descargar los modelos de Supertonic 3. Verifica tu conexión."
            _state.value = SupertonicDownloadState.Error(msg)
            Result.failure(e)
        }
    }

    private suspend fun downloadSingleFileWithRedirects(
        urlString: String,
        destinationTmp: File,
        onProgress: (Long) -> Unit
    ): Pair<Long, Long> {
        var currentUrl = urlString
        var redirects = 0
        while (redirects < 8) {
            coroutineContext.ensureActive()
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 60_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "SenseiPingui-Android-Supertonic3")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                        ?: throw IllegalStateException("Redirección sin destino (HTTP $code) en $currentUrl")
                    currentUrl = if (location.startsWith("http")) location else URL(URL(currentUrl), location).toString()
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    throw IllegalStateException("Error HTTP $code al descargar $currentUrl")
                }

                val expectedLen = conn.contentLengthLong
                var totalWritten = 0L
                val buffer = ByteArray(32 * 1024)
                var lastReportMs = 0L
                var pendingBytes = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(destinationTmp).use { output ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            totalWritten += read
                            pendingBytes += read
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 120L) {
                                onProgress(pendingBytes)
                                pendingBytes = 0L
                                lastReportMs = now
                            }
                        }
                        if (pendingBytes > 0L) onProgress(pendingBytes)
                        output.flush()
                    }
                }
                return totalWritten to expectedLen
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException("Demasiadas redirecciones al descargar el modelo.")
    }

    private fun cleanupTempFiles(dir: File) {
        if (!dir.exists()) return
        dir.walkBottomUp().forEach { f ->
            if (f.isFile && f.name.endsWith(".tmp")) {
                f.delete()
            }
        }
    }

    fun deleteModels() {
        if (rootDir.exists()) {
            rootDir.deleteRecursively()
        }
        _state.value = SupertonicDownloadState.NotDownloaded
    }

    fun diskUsageMb(): Int {
        if (!rootDir.exists()) return 0
        val bytes = rootDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return (bytes / (1024L * 1024L)).toInt()
    }
}
