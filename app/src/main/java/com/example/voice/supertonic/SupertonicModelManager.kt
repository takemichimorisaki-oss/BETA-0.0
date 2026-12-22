package com.example.voice.supertonic

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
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

/**
 * Descarga y verifica los archivos oficiales de Supertonic 3 en filesDir/supertonic3/
 * usando descargas atómicas (.tmp -> rename) para no dejar archivos corruptos si se corta la red.
 */
class SupertonicModelManager(context: Context) {

    private val rootDir: File = File(context.applicationContext.filesDir, SupertonicConfig.MODELS_DIR_NAME)

    private val _state = MutableStateFlow(
        if (areAllAssetsValid()) SupertonicDownloadState.Ready else SupertonicDownloadState.NotDownloaded
    )
    val state: StateFlow<SupertonicDownloadState> = _state.asStateFlow()

    @Volatile
    private var activeJob: Job? = null

    fun modelFile(relativePath: String): File = File(rootDir, relativePath)

    fun modelsRootDir(): File = rootDir

    fun areAllAssetsValid(): Boolean {
        return SupertonicConfig.REQUIRED_ASSETS.all { asset ->
            val file = modelFile(asset.relativePath)
            file.exists() && file.length() > minValidBytesFor(asset)
        }
    }

    private fun minValidBytesFor(asset: SupertonicConfig.ModelAsset): Long {
        return when {
            asset.relativePath.endsWith(".onnx") -> (asset.approxBytes * 0.5).toLong().coerceAtLeast(100_000L)
            asset.relativePath.endsWith("tts.json") -> 100L
            else -> 1_000L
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
        if (areAllAssetsValid()) {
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

                if (targetFile.exists() && targetFile.length() > minValidBytesFor(asset)) {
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

                val fileBytes = downloadSingleFileWithRedirects(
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

                if (fileBytes <= minValidBytesFor(asset)) {
                    tmpFile.delete()
                    throw IllegalStateException("Archivo incompleto: ${asset.label}")
                }
                if (targetFile.exists()) targetFile.delete()
                if (!tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                }
            }

            if (!areAllAssetsValid()) {
                throw IllegalStateException("La verificación de los modelos de Supertonic 3 falló. Reintenta la descarga.")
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
    ): Long {
        var currentUrl = urlString
        var redirects = 0
        while (redirects < 6) {
            coroutineContext.ensureActive()
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 20_000
                readTimeout = 45_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "SenseiPingui-Android-Supertonic3")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                        ?: throw IllegalStateException("Redirección sin destino (HTTP $code)")
                    currentUrl = if (location.startsWith("http")) location else URL(URL(currentUrl), location).toString()
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    throw IllegalStateException("Error HTTP $code al descargar desde Hugging Face")
                }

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
                return totalWritten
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
        activeJob?.cancel()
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
