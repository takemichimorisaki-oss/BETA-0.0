package com.example.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.provider.OpenableColumns
import android.util.Log
import com.example.data.ai.SenseiAiService
import com.example.data.util.AppDiagnosticLogger
import com.example.data.local.PdfChunkEntity
import com.example.data.local.PdfDocumentEntity
import com.example.data.local.PdfTopicCrossRef
import com.example.data.local.SenseiDao
import com.example.data.local.StudyQuestionEntity
import com.example.model.PdfBatchProgress
import com.example.model.PdfStatus
import com.example.model.StorageStats
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

private const val TAG = "PdfVaultManager"
private const val PAGES_PER_BATCH = 5
private const val MAX_PDF_LIMIT = 100
private const val LOW_SPACE_THRESHOLD_BYTES = 250L * 1024L * 1024L
private const val INTER_BATCH_PACING_MS = 500L

enum class PdfBatchOutcome {
    COMPLETED,
    LOCAL_ONLY,
    PAUSED,
    ERROR
}

data class PdfBatchRunResult(
    val outcome: PdfBatchOutcome,
    val completedBatches: Int,
    val totalBatches: Int,
    val message: String
)

class PdfVaultManager(
    private val context: Context,
    private val dao: SenseiDao,
    private val aiService: SenseiAiService
) {
    private val vaultDir: File by lazy {
        File(context.filesDir, "sensei_pdfs").apply { if (!exists()) mkdirs() }
    }

    @Volatile
    private var pdfBoxReady = false

    private val _activeProgress = MutableStateFlow<Map<Long, PdfBatchProgress>>(emptyMap())
    val activeProgress: StateFlow<Map<Long, PdfBatchProgress>> = _activeProgress.asStateFlow()

    fun ensurePdfBoxInitialized() {
        if (!pdfBoxReady) {
            runCatching {
                PDFBoxResourceLoader.init(context.applicationContext)
                pdfBoxReady = true
            }.onFailure {
                Log.e(TAG, "PDFBox init warning", it)
            }
        }
    }

    suspend fun getStorageStats(): StorageStats = withContext(Dispatchers.IO) {
        val count = dao.getPdfCount()
        val used = dao.getTotalPdfBytes()
        val stat = StatFs(vaultDir.absolutePath)
        val avail = stat.availableBytes
        StorageStats(
            pdfCount = count,
            maxPdfLimit = MAX_PDF_LIMIT,
            totalBytesUsed = used,
            availableDeviceBytes = avail,
            isLowSpaceWarning = avail < LOW_SPACE_THRESHOLD_BYTES
        )
    }

    fun peekDisplayName(uri: Uri): String =
        queryDisplayName(uri)?.trim().orEmpty().ifBlank { "Documento.pdf" }

    suspend fun importPdfFromUri(
        uri: Uri,
        topicIds: List<Long>,
        customStartPage: Int? = null,
        customEndPage: Int? = null,
        replacePdfId: Long? = null
    ): Result<PdfDocumentEntity> = withContext(Dispatchers.IO) {
        try {
            val currentCount = dao.getPdfCount()
            if (replacePdfId == null && currentCount >= MAX_PDF_LIMIT) {
                return@withContext Result.failure(
                    IllegalStateException("Has alcanzado el límite máximo de $MAX_PDF_LIMIT documentos PDF. Elimina o sustituye uno existente para agregar otro.")
                )
            }

            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }

            ensurePdfBoxInitialized()
            val displayName = queryDisplayName(uri) ?: "Documento_${System.currentTimeMillis()}.pdf"
            val targetFile = File(vaultDir, "${UUID.randomUUID()}.pdf")

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(8192)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            } ?: return@withContext Result.failure(
                IllegalStateException("No se pudo leer el archivo seleccionado. Verifica que siga disponible.")
            )

            val fileSize = targetFile.length()
            if (fileSize <= 0L) {
                targetFile.delete()
                return@withContext Result.failure(IllegalStateException("El archivo PDF está vacío o dañado."))
            }

            val totalPages = detectPageCount(targetFile).coerceAtLeast(1)
            val startP = (customStartPage ?: 1).coerceIn(1, totalPages)
            val endP = (customEndPage ?: totalPages).coerceIn(startP, totalPages)
            val pagesInScope = (endP - startP + 1).coerceAtLeast(1)
            val totalBatches = ((pagesInScope + PAGES_PER_BATCH - 1) / PAGES_PER_BATCH).coerceAtLeast(1)

            if (replacePdfId != null) {
                dao.getPdfById(replacePdfId)?.let { old ->
                    runCatching { File(old.localFilePath).delete() }
                    dao.deletePdf(replacePdfId)
                }
            }

            val cleanTitle = displayName.removeSuffix(".pdf").removeSuffix(".PDF")
            val entity = PdfDocumentEntity(
                title = cleanTitle,
                originalFileName = displayName,
                localFilePath = targetFile.absolutePath,
                fileSizeBytes = fileSize,
                pageCount = totalPages,
                rangeStartPage = startP,
                rangeEndPage = endP,
                processedPages = 0,
                totalBatches = totalBatches,
                completedBatches = 0,
                failedBatchIndex = null,
                status = PdfStatus.PROCESSING.id,
                statusMessage = "Copia privada guardada (${formatSize(fileSize)}). Listo para procesar $totalBatches lotes."
            )
            val newId = dao.insertPdf(entity)
            topicIds.distinct().forEach { tid ->
                dao.insertPdfTopicCrossRef(PdfTopicCrossRef(pdfId = newId, topicId = tid))
            }

            val saved = entity.copy(id = newId)
            Result.success(saved)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error importing PDF", e)
            Result.failure(IllegalStateException("No se pudo importar el PDF: ${e.localizedMessage ?: "error de lectura"}"))
        }
    }

    suspend fun updatePdfTopics(pdfId: Long, topicIds: List<Long>) = withContext(Dispatchers.IO) {
        dao.clearTopicsForPdf(pdfId)
        topicIds.distinct().forEach { tid ->
            dao.insertPdfTopicCrossRef(PdfTopicCrossRef(pdfId = pdfId, topicId = tid))
        }
    }

    suspend fun deletePdf(pdf: PdfDocumentEntity) = withContext(Dispatchers.IO) {
        runCatching { File(pdf.localFilePath).delete() }
        dao.deletePdf(pdf.id)
    }

    suspend fun firstPendingAiBatchIndex(pdf: PdfDocumentEntity): Int = withContext(Dispatchers.IO) {
        pdf.failedBatchIndex?.let { return@withContext it.coerceIn(0, (pdf.totalBatches - 1).coerceAtLeast(0)) }
        val chunks = dao.getChunksForPdfOnce(pdf.id).associateBy { it.batchIndex }
        for (idx in 0 until pdf.totalBatches.coerceAtLeast(1)) {
            if (chunks[idx]?.isAiIndexed != true) return@withContext idx
        }
        return@withContext 0
    }

    suspend fun processPdfBatches(
        pdfId: Long,
        startFromBatch: Int = 0,
        useAiIndexing: Boolean,
        isOnline: Boolean,
        onProgress: (PdfBatchProgress) -> Unit = {}
    ): PdfBatchRunResult = withContext(Dispatchers.IO) {
        val pdf = dao.getPdfById(pdfId)
            ?: return@withContext PdfBatchRunResult(PdfBatchOutcome.ERROR, 0, 1, "El PDF ya no existe en la bóveda.")
        val file = File(pdf.localFilePath)
        if (!file.exists()) {
            val missingMsg = "No se encontró la copia interna del PDF. Sustituye el archivo."
            dao.updatePdf(
                pdf.copy(
                    status = PdfStatus.ERROR.id,
                    statusMessage = missingMsg
                )
            )
            return@withContext PdfBatchRunResult(PdfBatchOutcome.ERROR, pdf.completedBatches, pdf.totalBatches, missingMsg)
        }

        ensurePdfBoxInitialized()
        val topicIds = dao.getTopicIdsForPdf(pdfId)
        val allTopics = dao.getAllTopicsOnce().associateBy { it.id }
        val topicNames = topicIds.mapNotNull { allTopics[it]?.name }
        val primaryTopicId = topicIds.firstOrNull() ?: 1L

        val startP = pdf.rangeStartPage.coerceIn(1, pdf.pageCount)
        val endP = pdf.rangeEndPage.coerceIn(startP, pdf.pageCount)
        val totalPagesInRange = (endP - startP + 1).coerceAtLeast(1)
        val totalBatches = ((totalPagesInRange + PAGES_PER_BATCH - 1) / PAGES_PER_BATCH).coerceAtLeast(1)

        val clampedStart = startFromBatch.coerceIn(0, (totalBatches - 1).coerceAtLeast(0))
        var completedBatches = clampedStart
        var sparseDetected = pdf.isSparseOrScanned

        dao.updatePdf(
            pdf.copy(
                totalBatches = totalBatches,
                status = PdfStatus.PROCESSING.id,
                failedBatchIndex = null,
                statusMessage = "Procesando lotes por fragmentos..."
            )
        )

        var pdDoc: PDDocument? = null
        try {
            pdDoc = runCatching {
                PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())
            }.getOrNull()

            for (batchIdx in clampedStart until totalBatches) {
                currentCoroutineContext().ensureActive()
                if (batchIdx > clampedStart && (batchIdx - clampedStart) % 4 == 0) {
                    runCatching { pdDoc?.close() }
                    pdDoc = runCatching {
                        PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())
                    }.getOrNull()
                }
                val batchStartPage = startP + (batchIdx * PAGES_PER_BATCH)
                val batchEndPage = (batchStartPage + PAGES_PER_BATCH - 1).coerceAtMost(endP)

                val extractProgress = PdfBatchProgress(
                    pdfId = pdfId,
                    currentBatch = batchIdx + 1,
                    totalBatches = totalBatches,
                    message = "Extrayendo lote ${batchIdx + 1}/$totalBatches (págs. $batchStartPage–$batchEndPage)..."
                )
                updateProgress(pdfId, extractProgress)
                onProgress(extractProgress)

                val rawExtracted = if (pdDoc != null) {
                    runCatching {
                        val stripper = PDFTextStripper().apply {
                            this.startPage = batchStartPage
                            this.endPage = batchEndPage
                            this.sortByPosition = true
                        }
                        stripper.getText(pdDoc)
                    }.getOrDefault("")
                } else ""
                val extractedText = sanitizePdfText(rawExtracted)

                val isSparseBatch = extractedText.length < 40
                if (isSparseBatch) sparseDetected = true

                // Always save local raw chunk immediately so progress is never lost
                dao.deleteChunksForBatch(pdfId, batchIdx)
                val rawChunkId = dao.insertChunk(
                    PdfChunkEntity(
                        pdfId = pdfId,
                        batchIndex = batchIdx,
                        startPage = batchStartPage,
                        endPage = batchEndPage,
                        chapterTitle = "Páginas $batchStartPage–$batchEndPage",
                        contentText = extractedText.ifBlank {
                            "[Páginas $batchStartPage–$batchEndPage con contenido visual o escaneado. Puedes consultarlas en el lector PDF offline.]"
                        },
                        aiSummary = "",
                        isAiIndexed = false
                    )
                )

                if (!useAiIndexing || !isOnline) {
                    val localQuestions = aiService.buildLocalQuestionsFromChunk(
                        topicId = primaryTopicId,
                        pdfId = pdfId,
                        chunkId = rawChunkId,
                        pdfTitle = pdf.title,
                        startPage = batchStartPage,
                        endPage = batchEndPage,
                        rawText = extractedText
                    )
                    dao.insertQuestions(localQuestions)
                    completedBatches = batchIdx + 1
                    val localMsg = if (!isOnline && useAiIndexing) {
                        "Sin conexión en lote $completedBatches/$totalBatches: guardado localmente (reintenta con red para IA)."
                    } else {
                        "Lote $completedBatches/$totalBatches guardado localmente."
                    }
                    dao.updatePdf(
                        (dao.getPdfById(pdfId) ?: pdf).copy(
                            completedBatches = completedBatches,
                            processedPages = (batchEndPage - startP + 1),
                            isSparseOrScanned = sparseDetected,
                            status = PdfStatus.LOCAL_TEXT_ONLY.id,
                            statusMessage = localMsg,
                            lastUpdatedAt = System.currentTimeMillis()
                        )
                    )
                    continue
                }

                val aiStartProgress = PdfBatchProgress(
                    pdfId = pdfId,
                    currentBatch = batchIdx + 1,
                    totalBatches = totalBatches,
                    message = "Analizando lote ${batchIdx + 1}/$totalBatches con Sensei IA..."
                )
                updateProgress(pdfId, aiStartProgress)
                onProgress(aiStartProgress)

                val sampleBitmaps = if (isSparseBatch) {
                    renderPagesForAi(file, batchStartPage, batchEndPage)
                } else emptyList()

                val aiResult = try {
                    aiService.indexPdfBatchWithRetry(
                        pdfTitle = pdf.title,
                        batchIndex = batchIdx,
                        totalBatches = totalBatches,
                        startPage = batchStartPage,
                        endPage = batchEndPage,
                        extractedText = extractedText,
                        samplePageBitmaps = sampleBitmaps,
                        topicNames = topicNames,
                        onRetryStatus = { attempt, maxAttempts, delayMs ->
                            val retryProgress = PdfBatchProgress(
                                pdfId = pdfId,
                                currentBatch = batchIdx + 1,
                                totalBatches = totalBatches,
                                message = "Límite o red en lote ${batchIdx + 1}/$totalBatches. Reintento $attempt/$maxAttempts en ${delayMs / 1000}s...",
                                isRetrying = true,
                                retryAttempt = attempt
                            )
                            updateProgress(pdfId, retryProgress)
                            onProgress(retryProgress)
                        }
                    )
                } finally {
                    sampleBitmaps.forEach { bmp ->
                        if (!bmp.isRecycled) bmp.recycle()
                    }
                }

                if (aiResult.isSuccess) {
                    val batchData = aiResult.getOrThrow()
                    dao.insertChunk(
                        PdfChunkEntity(
                            id = rawChunkId,
                            pdfId = pdfId,
                            batchIndex = batchIdx,
                            startPage = batchStartPage,
                            endPage = batchEndPage,
                            chapterTitle = batchData.chapterTitle,
                            contentText = extractedText.ifBlank { batchData.summary },
                            aiSummary = batchData.summary,
                            isAiIndexed = true
                        )
                    )
                    val targetTopics = topicIds.ifEmpty { listOf(primaryTopicId) }
                    val questionsToInsert = if (batchData.generatedQuestions.isNotEmpty()) {
                        batchData.generatedQuestions.mapIndexed { idx, draft ->
                            val assignedTopic = targetTopics[idx % targetTopics.size]
                            StudyQuestionEntity(
                                topicId = assignedTopic,
                                pdfId = pdfId,
                                chunkId = rawChunkId,
                                questionText = draft.questionText,
                                questionType = draft.questionType,
                                optionsJson = org.json.JSONArray(draft.options).toString(),
                                correctAnswer = draft.correctAnswer,
                                keyConcept = draft.keyConcept,
                                sourceHint = draft.sourceHint
                            )
                        }
                    } else {
                        aiService.buildLocalQuestionsFromChunk(
                            topicId = primaryTopicId,
                            pdfId = pdfId,
                            chunkId = rawChunkId,
                            pdfTitle = pdf.title,
                            startPage = batchStartPage,
                            endPage = batchEndPage,
                            rawText = extractedText
                        )
                    }
                    dao.insertQuestions(questionsToInsert)

                    completedBatches = batchIdx + 1
                    val doneAll = completedBatches >= totalBatches
                    val statusMsg = if (doneAll) {
                        "Indexado completo ($totalBatches/$totalBatches lotes) listo para estudiar."
                    } else {
                        "Lote $completedBatches/$totalBatches completado."
                    }
                    dao.updatePdf(
                        (dao.getPdfById(pdfId) ?: pdf).copy(
                            completedBatches = completedBatches,
                            processedPages = (batchEndPage - startP + 1),
                            isSparseOrScanned = sparseDetected,
                            failedBatchIndex = null,
                            status = if (doneAll) PdfStatus.INDEXED.id else PdfStatus.PROCESSING.id,
                            statusMessage = statusMsg,
                            lastUpdatedAt = System.currentTimeMillis()
                        )
                    )
                    if (!doneAll) {
                        delay(INTER_BATCH_PACING_MS)
                    }
                } else {
                    val error = aiResult.exceptionOrNull() ?: IllegalStateException("Error temporal")
                    AppDiagnosticLogger.error(TAG, "Lote ${batchIdx + 1}/$totalBatches de '${pdf.title}' pausado", error)
                    val friendlyMsg = aiService.toFriendlySpanishError(error)
                    val fallbackQs = aiService.buildLocalQuestionsFromChunk(
                        topicId = primaryTopicId,
                        pdfId = pdfId,
                        chunkId = rawChunkId,
                        pdfTitle = pdf.title,
                        startPage = batchStartPage,
                        endPage = batchEndPage,
                        rawText = extractedText
                    )
                    dao.insertQuestions(fallbackQs)

                    val pausedMsg = "Pausado en lote ${batchIdx + 1}/$totalBatches: $friendlyMsg"
                    dao.updatePdf(
                        (dao.getPdfById(pdfId) ?: pdf).copy(
                            completedBatches = completedBatches,
                            processedPages = (batchStartPage - startP).coerceAtLeast(0),
                            isSparseOrScanned = sparseDetected,
                            failedBatchIndex = batchIdx,
                            status = PdfStatus.PAUSED_RETRY.id,
                            statusMessage = pausedMsg,
                            lastUpdatedAt = System.currentTimeMillis()
                        )
                    )
                    clearProgress(pdfId)
                    return@withContext PdfBatchRunResult(PdfBatchOutcome.PAUSED, completedBatches, totalBatches, pausedMsg)
                }
            }

            clearProgress(pdfId)
            val latest = dao.getPdfById(pdfId)
            if (!useAiIndexing || !isOnline) {
                PdfBatchRunResult(
                    PdfBatchOutcome.LOCAL_ONLY,
                    completedBatches,
                    totalBatches,
                    latest?.statusMessage ?: "Guardado localmente ($completedBatches/$totalBatches lotes)."
                )
            } else {
                PdfBatchRunResult(
                    PdfBatchOutcome.COMPLETED,
                    completedBatches,
                    totalBatches,
                    latest?.statusMessage ?: "Indexado completo ($totalBatches/$totalBatches lotes)."
                )
            }
        } catch (e: CancellationException) {
            clearProgress(pdfId)
            throw e
        } catch (e: Exception) {
            AppDiagnosticLogger.error(TAG, "Error general procesando lotes de '${pdf.title}'", e)
            clearProgress(pdfId)
            val errMsg = "Error (${AppDiagnosticLogger.describeThrowable(e).take(140)}). Se guardó el avance ($completedBatches/$totalBatches lotes)."
            dao.updatePdf(
                (dao.getPdfById(pdfId) ?: pdf).copy(
                    status = PdfStatus.PAUSED_RETRY.id,
                    failedBatchIndex = completedBatches.coerceIn(0, (totalBatches - 1).coerceAtLeast(0)),
                    statusMessage = errMsg
                )
            )
            PdfBatchRunResult(PdfBatchOutcome.ERROR, completedBatches, totalBatches, errMsg)
        } finally {
            runCatching { pdDoc?.close() }
        }
    }

    private fun sanitizePdfText(raw: String): String =
        raw.filter { ch ->
            ch == '\n' || ch == '\r' || ch == '\t' || (ch.code >= 0x20 && !Character.isSurrogate(ch))
        }.trim()

    suspend fun renderPdfPage(localFilePath: String, pageIndex: Int): Bitmap? = withContext(Dispatchers.IO) {
        val file = File(localFilePath)
        if (!file.exists()) return@withContext null
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var page: PdfRenderer.Page? = null
        try {
            pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            if (pageIndex < 0 || pageIndex >= renderer.pageCount) return@withContext null
            page = renderer.openPage(pageIndex)
            val targetWidth = 1080.coerceAtMost(page.width * 2).coerceAtLeast(640)
            val scale = targetWidth.toFloat() / page.width.toFloat().coerceAtLeast(1f)
            val targetHeight = (page.height * scale).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap
        } catch (e: Exception) {
            Log.e(TAG, "PdfRenderer failed for page $pageIndex", e)
            null
        } finally {
            runCatching { page?.close() }
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
    }

    private fun renderPagesForAi(file: File, startPage1Based: Int, endPage1Based: Int): List<Bitmap> {
        val result = mutableListOf<Bitmap>()
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val indices = ((startPage1Based - 1)..(endPage1Based - 1))
                .filter { it in 0 until renderer.pageCount }
                .take(2)
            for (idx in indices) {
                val page = renderer.openPage(idx)
                val targetW = 768
                val scale = targetW.toFloat() / page.width.toFloat().coerceAtLeast(1f)
                val targetH = (page.height * scale).toInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                page.close()
                result.add(bmp)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not render pages for AI", e)
        } finally {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
        return result
    }

    private fun detectPageCount(file: File): Int {
        runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    return renderer.pageCount
                }
            }
        }
        return runCatching {
            PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly()).use { it.numberOfPages }
        }.getOrDefault(1)
    }

    private fun queryDisplayName(uri: Uri): String? {
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun updateProgress(pdfId: Long, progress: PdfBatchProgress) {
        _activeProgress.value = _activeProgress.value + (pdfId to progress)
    }

    private fun clearProgress(pdfId: Long) {
        _activeProgress.value = _activeProgress.value - pdfId
    }

    companion object {
        fun formatSize(bytes: Long): String {
            if (bytes < 1024) return "$bytes B"
            val kb = bytes / 1024.0
            if (kb < 1024) return String.format("%.1f KB", kb)
            val mb = kb / 1024.0
            if (mb < 1024) return String.format("%.1f MB", mb)
            return String.format("%.2f GB", mb / 1024.0)
        }
    }
}
