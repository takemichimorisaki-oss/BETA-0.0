package com.example.data.tts

import android.content.Context
import com.example.data.util.AppDiagnosticLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "NeuralVoiceDownloader"
private const val READY_MARKER = ".ready"

sealed class VoiceDownloadState {
    data object NotDownloaded : VoiceDownloadState()
    data class Downloading(
        val progress: Float,
        val bytesRead: Long,
        val totalBytes: Long
    ) : VoiceDownloadState()
    data object Extracting : VoiceDownloadState()
    data class Downloaded(val sizeOnDiskBytes: Long) : VoiceDownloadState()
    data class Error(val message: String) : VoiceDownloadState()
}

data class ResolvedNeuralModelPaths(
    val archiveId: String,
    val modelPath: String,
    val tokensPath: String,
    val dataDirPath: String
)

class NeuralVoiceDownloader(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val voicesRootDir: File by lazy {
        File(appContext.filesDir, "neural_voices").apply { mkdirs() }
    }
    private val tmpDir: File by lazy {
        File(voicesRootDir, "_tmp").apply { mkdirs() }
    }

    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _states = MutableStateFlow<Map<String, VoiceDownloadState>>(emptyMap())
    val states: StateFlow<Map<String, VoiceDownloadState>> = _states.asStateFlow()

    init {
        refreshInstalledStates()
    }

    fun refreshInstalledStates() {
        val updated = mutableMapOf<String, VoiceDownloadState>()
        NeuralVoiceCatalog.voices.forEach { voice ->
            val current = _states.value[voice.id]
            if (current is VoiceDownloadState.Downloading || current is VoiceDownloadState.Extracting) {
                updated[voice.id] = current
            } else {
                val dir = archiveDir(voice.archiveId)
                val ready = File(dir, READY_MARKER).exists() && resolveModelPaths(voice) != null
                updated[voice.id] = if (ready) {
                    VoiceDownloadState.Downloaded(directorySizeBytes(dir))
                } else {
                    VoiceDownloadState.NotDownloaded
                }
            }
        }
        _states.value = updated
    }

    fun isVoiceDownloaded(voiceId: String): Boolean {
        val voice = NeuralVoiceCatalog.findById(voiceId) ?: return false
        val dir = archiveDir(voice.archiveId)
        return File(dir, READY_MARKER).exists() && resolveModelPaths(voice) != null
    }

    fun resolveModelPaths(voice: NeuralVoiceCatalogItem): ResolvedNeuralModelPaths? {
        val dir = archiveDir(voice.archiveId)
        if (!dir.exists() || !File(dir, READY_MARKER).exists()) return null

        val onnxFile = dir.walkTopDown()
            .firstOrNull { it.isFile && it.name.equals(voice.modelFileName, ignoreCase = true) }
            ?: dir.walkTopDown().firstOrNull { it.isFile && it.extension.equals("onnx", ignoreCase = true) }
            ?: return null

        val modelParent = onnxFile.parentFile ?: dir
        val tokensFile = File(modelParent, "tokens.txt").takeIf { it.isFile }
            ?: dir.walkTopDown().firstOrNull { it.isFile && it.name.equals("tokens.txt", ignoreCase = true) }
            ?: return null

        val dataDir = File(modelParent, "espeak-ng-data").takeIf { it.isDirectory }
            ?: dir.walkTopDown().firstOrNull { it.isDirectory && it.name.equals("espeak-ng-data", ignoreCase = true) }
            ?: return null

        return ResolvedNeuralModelPaths(
            archiveId = voice.archiveId,
            modelPath = onnxFile.absolutePath,
            tokensPath = tokensFile.absolutePath,
            dataDirPath = dataDir.absolutePath
        )
    }

    fun downloadVoice(voice: NeuralVoiceCatalogItem, onFinished: ((Result<Unit>) -> Unit)? = null) {
        val archiveKey = voice.archiveId
        if (activeJobs[archiveKey]?.isActive == true) return

        val siblingIds = NeuralVoiceCatalog.voicesSharingArchive(archiveKey).map { it.id }

        val job = scope.launch {
            val archiveFile = File(tmpDir, "$archiveKey.tar.bz2.part")
            val extractTempDir = File(tmpDir, "${archiveKey}_extract")
            val targetDir = archiveDir(archiveKey)
            var connection: HttpURLConnection? = null
            try {
                updateStatesForIds(
                    siblingIds,
                    VoiceDownloadState.Downloading(0f, 0L, voice.sizeBytes)
                )

                val url = URL(voice.downloadUrl)
                connection = (url.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    requestMethod = "GET"
                }
                connection.connect()

                val status = connection.responseCode
                if (status !in 200..299) {
                    throw IllegalStateException("El servidor devolvió HTTP $status al descargar ${voice.displayName}.")
                }

                val reportedTotal = connection.contentLengthLong.takeIf { it > 0L } ?: voice.sizeBytes
                if (archiveFile.exists()) archiveFile.delete()

                var bytesReadTotal = 0L
                var lastEmitTime = 0L
                BufferedInputStream(connection.inputStream, 32 * 1024).use { input ->
                    FileOutputStream(archiveFile).use { output ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val count = input.read(buffer)
                            if (count <= 0) break
                            output.write(buffer, 0, count)
                            bytesReadTotal += count
                            val now = System.currentTimeMillis()
                            if (now - lastEmitTime >= 100L || bytesReadTotal >= reportedTotal) {
                                lastEmitTime = now
                                val progress = (bytesReadTotal.toFloat() / reportedTotal.toFloat()).coerceIn(0f, 1f)
                                updateStatesForIds(
                                    siblingIds,
                                    VoiceDownloadState.Downloading(progress, bytesReadTotal, reportedTotal)
                                )
                            }
                        }
                        output.flush()
                    }
                }

                coroutineContext.ensureActive()
                updateStatesForIds(siblingIds, VoiceDownloadState.Extracting)

                if (extractTempDir.exists()) extractTempDir.deleteRecursively()
                extractTempDir.mkdirs()

                extractTarBz2Safely(archiveFile, extractTempDir) {
                    coroutineContext.ensureActive()
                }

                val hasOnnx = extractTempDir.walkTopDown().any { it.isFile && it.extension.equals("onnx", ignoreCase = true) }
                val hasTokens = extractTempDir.walkTopDown().any { it.isFile && it.name.equals("tokens.txt", ignoreCase = true) }
                val hasEspeak = extractTempDir.walkTopDown().any { it.isDirectory && it.name.equals("espeak-ng-data", ignoreCase = true) }
                if (!hasOnnx || !hasTokens || !hasEspeak) {
                    throw IllegalStateException("El archivo descargado no contiene un modelo Piper válido completo.")
                }

                File(extractTempDir, READY_MARKER).writeText(voice.archiveId)

                if (targetDir.exists()) targetDir.deleteRecursively()
                if (!extractTempDir.renameTo(targetDir)) {
                    extractTempDir.copyRecursively(targetDir, overwrite = true)
                    extractTempDir.deleteRecursively()
                }
                archiveFile.delete()

                val installedBytes = directorySizeBytes(targetDir)
                updateStatesForIds(siblingIds, VoiceDownloadState.Downloaded(installedBytes))
                AppDiagnosticLogger.info(
                    TAG,
                    "Voz neural instalada: ${voice.displayName} ($archiveKey, ${NeuralVoiceCatalog.formatSizeMb(installedBytes)})."
                )
                onFinished?.invoke(Result.success(Unit))
            } catch (e: CancellationException) {
                archiveFile.delete()
                if (extractTempDir.exists()) extractTempDir.deleteRecursively()
                val alreadyInstalled = File(targetDir, READY_MARKER).exists()
                updateStatesForIds(
                    siblingIds,
                    if (alreadyInstalled) VoiceDownloadState.Downloaded(directorySizeBytes(targetDir))
                    else VoiceDownloadState.NotDownloaded
                )
                throw e
            } catch (e: Exception) {
                archiveFile.delete()
                if (extractTempDir.exists()) extractTempDir.deleteRecursively()
                val msg = e.message?.takeIf { it.isNotBlank() } ?: "Error al descargar la voz neural."
                AppDiagnosticLogger.error(TAG, "Fallo descargando ${voice.id}: $msg", e)
                updateStatesForIds(siblingIds, VoiceDownloadState.Error(msg))
                onFinished?.invoke(Result.failure(e))
            } finally {
                runCatching { connection?.disconnect() }
                activeJobs.remove(archiveKey)
            }
        }
        activeJobs[archiveKey] = job
    }

    fun cancelDownload(voiceId: String) {
        val voice = NeuralVoiceCatalog.findById(voiceId) ?: return
        activeJobs[voice.archiveId]?.cancel()
    }

    suspend fun deleteVoiceArchive(voice: NeuralVoiceCatalogItem): List<String> = withContext(Dispatchers.IO) {
        val archiveKey = voice.archiveId
        activeJobs[archiveKey]?.cancel()
        val siblingIds = NeuralVoiceCatalog.voicesSharingArchive(archiveKey).map { it.id }
        val dir = archiveDir(archiveKey)
        if (dir.exists()) {
            dir.deleteRecursively()
        }
        File(tmpDir, "$archiveKey.tar.bz2.part").delete()
        File(tmpDir, "${archiveKey}_extract").deleteRecursively()
        updateStatesForIds(siblingIds, VoiceDownloadState.NotDownloaded)
        AppDiagnosticLogger.info(TAG, "Paquete de voz neural eliminado: $archiveKey")
        siblingIds
    }

    private fun extractTarBz2Safely(
        archiveFile: File,
        destDir: File,
        checkActive: () -> Unit
    ) {
        val canonicalDest = destDir.canonicalPath
        FileInputStream(archiveFile).use { fis ->
            BufferedInputStream(fis, 32 * 1024).use { bis ->
                BZip2CompressorInputStream(bis, true).use { bzIn ->
                    TarArchiveInputStream(bzIn).use { tarIn ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            checkActive()
                            val entry = tarIn.nextEntry ?: break
                            val targetFile = File(destDir, entry.name)
                            val canonicalTarget = targetFile.canonicalPath
                            if (canonicalTarget != canonicalDest && !canonicalTarget.startsWith(canonicalDest + File.separator)) {
                                throw SecurityException("Ruta no permitida dentro del archivo tar.bz2: ${entry.name}")
                            }
                            if (entry.isDirectory) {
                                targetFile.mkdirs()
                            } else {
                                targetFile.parentFile?.mkdirs()
                                FileOutputStream(targetFile).use { out ->
                                    while (true) {
                                        checkActive()
                                        val read = tarIn.read(buffer)
                                        if (read <= 0) break
                                        out.write(buffer, 0, read)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun archiveDir(archiveId: String): File = File(voicesRootDir, archiveId)

    private fun directorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun updateStatesForIds(ids: List<String>, newState: VoiceDownloadState) {
        _states.update { current ->
            val mutable = current.toMutableMap()
            ids.forEach { id -> mutable[id] = newState }
            mutable
        }
    }
}
