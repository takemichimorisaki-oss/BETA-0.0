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
import com.example.data.ai.BatchAiResult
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import com.example.data.ai.DailyQuotaExhaustedException
import com.example.data.ai.GeminiRateLimiterQueue
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

private const val TAG = "PdfVaultManager"
private const val PAGES_PER_BATCH = 5
private const val MAX_PDF_LIMIT = 100
private const val LOW_SPACE_THRESHOLD_BYTES = 250L * 1024L * 1024L
private const val PARALLEL_AI_BATCH_CONCURRENCY = GeminiRateLimiterQueue.MAX_CONCURRENCY

enum class PdfBatchOutcome {
    COMPLETED,
    PARTIAL_WITH_ERRORS,
    LOCAL_ONLY,
    PAUSED,
    DAILY_QUOTA_EXHAUSTED,
    ERROR
}

data class PdfBatchRunResult(
    val outcome: PdfBatchOutcome,
    val completedBatches: Int,
    val totalBatches: Int,
    val message: String,
    val failedBatchesCount: Int = 0,
    val dailyResetAtMs: Long = 0L,
    val dailyResetLabel: String = ""
)

class PdfVaultManager(
    private val context: Context,
    private val dao: SenseiDao,
    private val aiService: SenseiAiService,
    private val pageOcrStore: PdfPageOcrStore? = null
) {
    private val vaultDir: File by lazy {
        File(context.filesDir, "sensei_pdfs").apply { if (!exists()) mkdirs() }
    }
    private val hashCache: PdfIndexHashCache by lazy { PdfIndexHashCache(context.applicationContext) }
    private val renderMutex = Mutex()
    private val dbProgressMutex = Mutex()
    private val cancelledPdfIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()

    fun cancelPdfProcessing(pdfId: Long) {
        cancelledPdfIds.add(pdfId)
        clearProgress(pdfId)
    }

    fun isPdfCancelled(pdfId: Long): Boolean = pdfId in cancelledPdfIds

    fun clearCancelledFlag(pdfId: Long) {
        cancelledPdfIds.remove(pdfId)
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

    suspend fun deletePdf(pdf: PdfDocumentEntity): List<Long> = withContext(Dispatchers.IO) {
        pageOcrStore?.clearPdfRuntimeState(pdf.id)
        runCatching { File(pdf.localFilePath).delete() }
        dao.deletePdfAndOrphans(pdf.id)
    }

    suspend fun firstPendingAiBatchIndex(pdf: PdfDocumentEntity): Int = withContext(Dispatchers.IO) {
        val chunks = dao.getChunksForPdfOnce(pdf.id).associateBy { it.batchIndex }
        for (idx in 0 until pdf.totalBatches.coerceAtLeast(1)) {
            val ch = chunks[idx]
            if (ch == null || (!ch.isAiIndexed && ch.batchStatus != "FAILED")) return@withContext idx
        }
        pdf.failedBatchIndex?.let { return@withContext it.coerceIn(0, (pdf.totalBatches - 1).coerceAtLeast(0)) }
        return@withContext 0
    }

    private data class PreparedBatchWork(
        val batchIdx: Int,
        val startPage: Int,
        val endPage: Int,
        val rawChunkId: Long,
        val extractedText: String,
        val isSparse: Boolean,
        val contentHash: String
    )

    suspend fun processPdfBatches(
        pdfId: Long,
        startFromBatch: Int = 0,
        useAiIndexing: Boolean,
        isOnline: Boolean,
        includeFailedBatches: Boolean = false,
        onlyFailedBatches: Boolean = false,
        onProgress: suspend (PdfBatchProgress) -> Unit = {}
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
        if (onlyFailedBatches) {
            dao.resetFailedChunksForPdf(pdfId)
        }
        val topicIds = dao.getTopicIdsForPdf(pdfId)
        val allTopics = dao.getAllTopicsOnce().associateBy { it.id }
        val topicNames = topicIds.mapNotNull { allTopics[it]?.name }
        val primaryTopicId = topicIds.firstOrNull() ?: 1L

        val startP = pdf.rangeStartPage.coerceIn(1, pdf.pageCount)
        val endP = pdf.rangeEndPage.coerceIn(startP, pdf.pageCount)
        val totalPagesInRange = (endP - startP + 1).coerceAtLeast(1)
        val totalBatches = ((totalPagesInRange + PAGES_PER_BATCH - 1) / PAGES_PER_BATCH).coerceAtLeast(1)
        val fileSha256 = PdfIndexHashCache.computeFileSha256(file)

        val clampedStart = if (onlyFailedBatches) 0 else startFromBatch.coerceIn(0, (totalBatches - 1).coerceAtLeast(0))
        var sparseDetected = pdf.isSparseOrScanned

        dao.updatePdf(
            pdf.copy(
                totalBatches = totalBatches,
                status = PdfStatus.PROCESSING.id,
                failedBatchIndex = null,
                statusMessage = "Extrayendo texto para disponibilidad inmediata..."
            )
        )

        val existingChunksByBatch = dao.getChunksForPdfOnce(pdfId).associateBy { it.batchIndex }
        val existingQuestionsChunkIds = dao.getAllQuestionsOnce()
            .filter { it.pdfId == pdfId }
            .mapNotNull { it.chunkId }
            .toSet()

        val pendingAiBatches = mutableListOf<PreparedBatchWork>()
        var alreadyAiIndexedCount = 0
        var existingFailedCount = 0
        var pdDoc: PDDocument? = null
        try {
            pdDoc = runCatching {
                PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())
            }.getOrNull()

            // Phase 1: Fast local text extraction across all batches for immediate progressive study availability
            for (batchIdx in 0 until totalBatches) {
                currentCoroutineContext().ensureActive()
                val batchStartPage = startP + (batchIdx * PAGES_PER_BATCH)
                val batchEndPage = (batchStartPage + PAGES_PER_BATCH - 1).coerceAtMost(endP)
                val existing = existingChunksByBatch[batchIdx]

                if (existing != null && (existing.isAiIndexed || existing.batchStatus == "INDEXED")) {
                    alreadyAiIndexedCount++
                    continue
                }
                if (existing != null && existing.batchStatus == "FAILED" && !includeFailedBatches && !onlyFailedBatches) {
                    existingFailedCount++
                    continue
                }

                val existingBaseText = existing?.contentText
                    ?.let { PdfOcrContentMerger.stripPlaceholders(PdfOcrContentMerger.stripAllOcrBlocks(it)) }
                    .orEmpty()

                val baseExtractedText = if (existingBaseText.isNotBlank()) {
                    existingBaseText
                } else {
                    if (batchIdx > 0 && batchIdx % 8 == 0) {
                        runCatching { pdDoc?.close() }
                        pdDoc = runCatching {
                            PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())
                        }.getOrNull()
                    }
                    val extractProgress = PdfBatchProgress(
                        pdfId = pdfId,
                        currentBatch = batchIdx + 1,
                        totalBatches = totalBatches,
                        message = "Preparando disponibilidad local ${batchIdx + 1}/$totalBatches (págs. $batchStartPage–$batchEndPage)..."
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
                    sanitizePdfText(rawExtracted)
                }

                // Re-indexado o "Sustituir" con mismo archivo nunca borra ni duplica bloques [OCR Pág. N]
                val cachedOcrForBatch = pageOcrStore
                    ?.getCachedPagesForSha(fileSha256)
                    ?.filterKeys { it in batchStartPage..batchEndPage }
                    ?.mapValues { (_, rec) -> rec.toChunkBlock() }
                    .orEmpty()
                val placeholderText = "[Páginas $batchStartPage–$batchEndPage con contenido visual o escaneado. Puedes consultarlas en el lector PDF offline.]"
                val mergedContentText = PdfOcrContentMerger.mergeChunkContent(
                    existingContent = existing?.contentText.orEmpty(),
                    newBaseEmbeddedText = baseExtractedText,
                    updatedOcrBlocks = cachedOcrForBatch,
                    fallbackPlaceholder = placeholderText
                )
                val extractedText = PdfOcrContentMerger.stripPlaceholders(mergedContentText)

                val isSparseBatch = extractedText.length < 40
                if (isSparseBatch) sparseDetected = true

                val rawChunkId = if (existing != null) {
                    if (existing.contentText != mergedContentText) {
                        dao.insertChunk(existing.copy(contentText = mergedContentText))
                    }
                    existing.id
                } else {
                    dao.deleteChunksForBatch(pdfId, batchIdx)
                    dao.insertChunk(
                        PdfChunkEntity(
                            pdfId = pdfId,
                            batchIndex = batchIdx,
                            startPage = batchStartPage,
                            endPage = batchEndPage,
                            chapterTitle = "Páginas $batchStartPage–$batchEndPage",
                            contentText = mergedContentText,
                            aiSummary = "",
                            isAiIndexed = false
                        )
                    )
                }

                if (rawChunkId !in existingQuestionsChunkIds) {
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
                }

                if (batchIdx >= clampedStart) {
                    pendingAiBatches.add(
                        PreparedBatchWork(
                            batchIdx = batchIdx,
                            startPage = batchStartPage,
                            endPage = batchEndPage,
                            rawChunkId = rawChunkId,
                            extractedText = extractedText,
                            isSparse = isSparseBatch,
                            contentHash = PdfIndexHashCache.computeBatchContentHash(
                                fileSha256 = fileSha256,
                                extractedText = extractedText,
                                startPage = batchStartPage,
                                endPage = batchEndPage,
                                isSparseBatch = isSparseBatch
                            )
                        )
                    )
                }
            }
        } finally {
            runCatching { pdDoc?.close() }
        }

        // Baseline chunks & questions are now saved in Room — PDF is immediately usable!
        if (!useAiIndexing || !isOnline) {
            val localMsg = if (!isOnline && useAiIndexing) {
                "Disponible localmente ($totalBatches/$totalBatches lotes). Reintenta con red para IA."
            } else {
                "Guardado localmente ($totalBatches/$totalBatches lotes) listo para estudiar."
            }
            dao.updatePdf(
                (dao.getPdfById(pdfId) ?: pdf).copy(
                    completedBatches = totalBatches,
                    processedPages = totalPagesInRange,
                    isSparseOrScanned = sparseDetected,
                    status = PdfStatus.LOCAL_TEXT_ONLY.id,
                    statusMessage = localMsg,
                    lastUpdatedAt = System.currentTimeMillis()
                )
            )
            clearProgress(pdfId)
            return@withContext PdfBatchRunResult(PdfBatchOutcome.LOCAL_ONLY, totalBatches, totalBatches, localMsg)
        }

        val snapshotQuota = aiService.rateLimiterQueue.quotaSnapshot.value
        if (snapshotQuota.isDailyQuotaExhausted && snapshotQuota.dailyResetAtMs > System.currentTimeMillis()) {
            val pausedMsg = "Cuota diaria agotada • Reanuda automáticamente aprox. a las ${snapshotQuota.dailyResetLabel}."
            dao.updatePdf(
                (dao.getPdfById(pdfId) ?: pdf).copy(
                    completedBatches = alreadyAiIndexedCount,
                    processedPages = totalPagesInRange,
                    isSparseOrScanned = sparseDetected,
                    status = PdfStatus.PAUSED_RETRY.id,
                    statusMessage = pausedMsg,
                    lastUpdatedAt = System.currentTimeMillis()
                )
            )
            clearProgress(pdfId)
            return@withContext PdfBatchRunResult(
                outcome = PdfBatchOutcome.DAILY_QUOTA_EXHAUSTED,
                completedBatches = alreadyAiIndexedCount,
                totalBatches = totalBatches,
                message = pausedMsg,
                dailyResetAtMs = snapshotQuota.dailyResetAtMs,
                dailyResetLabel = snapshotQuota.dailyResetLabel
            )
        }

        if (pendingAiBatches.isEmpty()) {
            if (existingFailedCount > 0) {
                val partialMsg = "$alreadyAiIndexedCount/$totalBatches lotes indexados • $existingFailedCount lote(s) con error previos (pulsa Reintentar lotes fallidos)."
                dao.updatePdf(
                    (dao.getPdfById(pdfId) ?: pdf).copy(
                        completedBatches = alreadyAiIndexedCount,
                        processedPages = totalPagesInRange,
                        isSparseOrScanned = sparseDetected,
                        status = if (alreadyAiIndexedCount > 0) PdfStatus.PARTIAL.id else PdfStatus.ERROR.id,
                        statusMessage = partialMsg,
                        lastUpdatedAt = System.currentTimeMillis()
                    )
                )
                clearProgress(pdfId)
                return@withContext PdfBatchRunResult(
                    outcome = PdfBatchOutcome.PARTIAL_WITH_ERRORS,
                    completedBatches = alreadyAiIndexedCount,
                    totalBatches = totalBatches,
                    message = partialMsg,
                    failedBatchesCount = existingFailedCount
                )
            }
            val doneMsg = "Indexado completo ($totalBatches/$totalBatches lotes) listo para estudiar."
            dao.updatePdf(
                (dao.getPdfById(pdfId) ?: pdf).copy(
                    completedBatches = totalBatches,
                    processedPages = totalPagesInRange,
                    isSparseOrScanned = sparseDetected,
                    failedBatchIndex = null,
                    status = PdfStatus.INDEXED.id,
                    statusMessage = doneMsg,
                    lastUpdatedAt = System.currentTimeMillis()
                )
            )
            clearProgress(pdfId)
            return@withContext PdfBatchRunResult(PdfBatchOutcome.COMPLETED, totalBatches, totalBatches, doneMsg)
        }

        dao.updatePdf(
            (dao.getPdfById(pdfId) ?: pdf).copy(
                completedBatches = alreadyAiIndexedCount,
                processedPages = totalPagesInRange,
                isSparseOrScanned = sparseDetected,
                status = PdfStatus.PROCESSING.id,
                statusMessage = "Disponible para estudiar • Indexando ${pendingAiBatches.size} lotes bajo control de cuota...",
                lastUpdatedAt = System.currentTimeMillis()
            )
        )

        val initProgress = PdfBatchProgress(
            pdfId = pdfId,
            currentBatch = alreadyAiIndexedCount.coerceAtLeast(1),
            totalBatches = totalBatches,
            message = "Disponible para estudiar • En cola ${pendingAiBatches.size} lotes (Flash-Lite)..."
        )
        updateProgress(pdfId, initProgress)
        onProgress(initProgress)

        var aiCompletedCount = alreadyAiIndexedCount
        var cacheHitsCount = 0
        var skippedFailedCount = existingFailedCount
        var firstFailedBatch: Int? = null
        var firstFailureError: Throwable? = null
        var dailyQuotaError: DailyQuotaExhaustedException? = null
        val semaphore = Semaphore(PARALLEL_AI_BATCH_CONCURRENCY)

        try {
            coroutineScope {
                pendingAiBatches.map { item ->
                    async {
                        semaphore.withPermit {
                            currentCoroutineContext().ensureActive()
                            if (isPdfCancelled(pdfId)) {
                                throw CancellationException("PDF eliminado o cancelado")
                            }
                            if (dailyQuotaError != null) {
                                return@withPermit
                            }

                            val cachedResult = hashCache.getCachedBatch(item.contentHash)
                            val aiResult: Result<BatchAiResult> = if (cachedResult != null) {
                                Result.success(cachedResult)
                            } else {
                                val sampleBitmaps = if (item.isSparse) {
                                    renderMutex.withLock {
                                        renderPagesForAi(file, item.startPage, item.endPage)
                                    }
                                } else emptyList()

                                try {
                                    aiService.indexPdfBatchWithRetry(
                                        pdfTitle = pdf.title,
                                        batchIndex = item.batchIdx,
                                        totalBatches = totalBatches,
                                        startPage = item.startPage,
                                        endPage = item.endPage,
                                        extractedText = item.extractedText,
                                        samplePageBitmaps = sampleBitmaps,
                                        topicNames = topicNames,
                                        onRetryStatus = { attempt, _, waitMessage ->
                                            val retryProgress = PdfBatchProgress(
                                                pdfId = pdfId,
                                                currentBatch = (aiCompletedCount + 1).coerceAtMost(totalBatches),
                                                totalBatches = totalBatches,
                                                message = waitMessage,
                                                isRetrying = true,
                                                retryAttempt = attempt
                                            )
                                            updateProgress(pdfId, retryProgress)
                                            onProgress(retryProgress)
                                        }
                                    ).also { res ->
                                        if (res.isSuccess) {
                                            hashCache.putCachedBatch(item.contentHash, res.getOrThrow())
                                        }
                                    }
                                } finally {
                                    sampleBitmaps.forEach { bmp ->
                                        if (!bmp.isRecycled) bmp.recycle()
                                    }
                                }
                            }

                            if (aiResult.isSuccess) {
                                val batchData = aiResult.getOrThrow()
                                val targetTopics = topicIds.ifEmpty { listOf(primaryTopicId) }
                                val questionsToInsert = if (batchData.generatedQuestions.isNotEmpty()) {
                                    batchData.generatedQuestions.mapIndexed { idx, draft ->
                                        val assignedTopic = targetTopics[idx % targetTopics.size]
                                        StudyQuestionEntity(
                                            topicId = assignedTopic,
                                            pdfId = pdfId,
                                            chunkId = item.rawChunkId,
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
                                        chunkId = item.rawChunkId,
                                        pdfTitle = pdf.title,
                                        startPage = item.startPage,
                                        endPage = item.endPage,
                                        rawText = item.extractedText
                                    )
                                }

                                dbProgressMutex.withLock {
                                    val latestChunk = dao.getChunksForPdfOnce(pdfId).firstOrNull { it.id == item.rawChunkId }
                                    val safeContentText = PdfOcrContentMerger.mergeChunkContent(
                                        existingContent = latestChunk?.contentText.orEmpty(),
                                        newBaseEmbeddedText = item.extractedText.ifBlank { batchData.summary },
                                        fallbackPlaceholder = "[Páginas ${item.startPage}–${item.endPage} disponibles localmente.]"
                                    )
                                    dao.insertChunk(
                                        PdfChunkEntity(
                                            id = item.rawChunkId,
                                            pdfId = pdfId,
                                            batchIndex = item.batchIdx,
                                            startPage = item.startPage,
                                            endPage = item.endPage,
                                            chapterTitle = batchData.chapterTitle,
                                            contentText = safeContentText,
                                            aiSummary = batchData.summary,
                                            isAiIndexed = true,
                                            batchStatus = "INDEXED",
                                            failedAttempts = 0,
                                            lastErrorMessage = ""
                                        )
                                    )
                                    dao.deleteQuestionsForChunk(item.rawChunkId)
                                    dao.insertQuestions(questionsToInsert)

                                    aiCompletedCount++
                                    if (cachedResult != null) cacheHitsCount++
                                    val doneAll = (aiCompletedCount + skippedFailedCount) >= totalBatches && skippedFailedCount == 0
                                    val progressMsg = when {
                                        doneAll && cacheHitsCount > 0 ->
                                            "Indexado completo ($totalBatches/$totalBatches • $cacheHitsCount desde caché SHA-256)."
                                        doneAll ->
                                            "Indexado completo ($totalBatches/$totalBatches lotes) listo para estudiar."
                                        cachedResult != null ->
                                            "Disponible para estudiar • Lote $aiCompletedCount/$totalBatches (caché SHA-256)."
                                        else ->
                                            "Disponible para estudiar • Lote $aiCompletedCount/$totalBatches indexado."
                                    }
                                    val stepProgress = PdfBatchProgress(
                                        pdfId = pdfId,
                                        currentBatch = aiCompletedCount + skippedFailedCount,
                                        totalBatches = totalBatches,
                                        message = progressMsg
                                    )
                                    updateProgress(pdfId, stepProgress)
                                    onProgress(stepProgress)
                                    dao.updatePdf(
                                        (dao.getPdfById(pdfId) ?: pdf).copy(
                                            completedBatches = aiCompletedCount,
                                            processedPages = totalPagesInRange,
                                            isSparseOrScanned = sparseDetected,
                                            failedBatchIndex = firstFailedBatch,
                                            status = if (doneAll) PdfStatus.INDEXED.id else PdfStatus.PROCESSING.id,
                                            statusMessage = progressMsg,
                                            lastUpdatedAt = System.currentTimeMillis()
                                        )
                                    )
                                }
                            } else {
                                val err = aiResult.exceptionOrNull() ?: IllegalStateException("Error temporal")
                                if (err is DailyQuotaExhaustedException) {
                                    AppDiagnosticLogger.warn(
                                        TAG,
                                        "Cuota diaria agotada en lote ${item.batchIdx + 1}/$totalBatches de '${pdf.title}'",
                                        err
                                    )
                                    dbProgressMutex.withLock {
                                        if (dailyQuotaError == null) dailyQuotaError = err
                                    }
                                    this@coroutineScope.coroutineContext.cancelChildren()
                                } else {
                                    val friendlyErr = aiService.toFriendlySpanishError(err)
                                    AppDiagnosticLogger.error(
                                        TAG,
                                        "Lote ${item.batchIdx + 1}/$totalBatches de '${pdf.title}' falló 3 veces y se omitirá: $friendlyErr",
                                        err
                                    )
                                    dbProgressMutex.withLock {
                                        val latestChunk = dao.getChunksForPdfOnce(pdfId).firstOrNull { it.id == item.rawChunkId }
                                        val safeContentText = PdfOcrContentMerger.mergeChunkContent(
                                            existingContent = latestChunk?.contentText.orEmpty(),
                                            newBaseEmbeddedText = item.extractedText,
                                            fallbackPlaceholder = "[Páginas ${item.startPage}–${item.endPage} disponibles localmente.]"
                                        )
                                        dao.insertChunk(
                                            PdfChunkEntity(
                                                id = item.rawChunkId,
                                                pdfId = pdfId,
                                                batchIndex = item.batchIdx,
                                                startPage = item.startPage,
                                                endPage = item.endPage,
                                                chapterTitle = "Páginas ${item.startPage}–${item.endPage}",
                                                contentText = safeContentText,
                                                aiSummary = "",
                                                isAiIndexed = false,
                                                batchStatus = "FAILED",
                                                failedAttempts = 3,
                                                lastErrorMessage = friendlyErr
                                            )
                                        )
                                        skippedFailedCount++
                                        if (firstFailedBatch == null || item.batchIdx < firstFailedBatch!!) {
                                            firstFailedBatch = item.batchIdx
                                            firstFailureError = err
                                        }
                                        val skipMsg = "Lote ${item.batchIdx + 1}/$totalBatches con error tras 3 intentos; continuando..."
                                        val skipProgress = PdfBatchProgress(
                                            pdfId = pdfId,
                                            currentBatch = (aiCompletedCount + skippedFailedCount).coerceAtMost(totalBatches),
                                            totalBatches = totalBatches,
                                            message = skipMsg
                                        )
                                        updateProgress(pdfId, skipProgress)
                                        onProgress(skipProgress)
                                    }
                                }
                            }
                        }
                    }
                }.awaitAll()
            }

            clearProgress(pdfId)
            val dailyEx = dailyQuotaError
            if (dailyEx != null) {
                val pausedMsg = "Cuota diaria agotada • Reanuda automáticamente aprox. a las ${dailyEx.resetTimeLabel}."
                dao.updatePdf(
                    (dao.getPdfById(pdfId) ?: pdf).copy(
                        completedBatches = aiCompletedCount,
                        processedPages = totalPagesInRange,
                        isSparseOrScanned = sparseDetected,
                        failedBatchIndex = firstFailedBatch,
                        status = PdfStatus.PAUSED_RETRY.id,
                        statusMessage = pausedMsg,
                        lastUpdatedAt = System.currentTimeMillis()
                    )
                )
                return@withContext PdfBatchRunResult(
                    outcome = PdfBatchOutcome.DAILY_QUOTA_EXHAUSTED,
                    completedBatches = aiCompletedCount,
                    totalBatches = totalBatches,
                    message = pausedMsg,
                    failedBatchesCount = skippedFailedCount,
                    dailyResetAtMs = dailyEx.resetAtMs,
                    dailyResetLabel = dailyEx.resetTimeLabel
                )
            }

            if (skippedFailedCount > 0) {
                val err = firstFailureError ?: IllegalStateException("Error en lote")
                val friendlyMsg = aiService.toFriendlySpanishError(err)
                val finalPartialMsg = if (aiCompletedCount > 0) {
                    "$aiCompletedCount/$totalBatches lotes indexados • $skippedFailedCount con error (omitido sin bloquear): $friendlyMsg"
                } else {
                    "Los $skippedFailedCount lotes fallaron tras 3 intentos: $friendlyMsg"
                }
                val newStatus = if (aiCompletedCount > 0) PdfStatus.PARTIAL.id else PdfStatus.ERROR.id
                dao.updatePdf(
                    (dao.getPdfById(pdfId) ?: pdf).copy(
                        completedBatches = aiCompletedCount,
                        processedPages = totalPagesInRange,
                        isSparseOrScanned = sparseDetected,
                        failedBatchIndex = firstFailedBatch,
                        status = newStatus,
                        statusMessage = finalPartialMsg,
                        lastUpdatedAt = System.currentTimeMillis()
                    )
                )
                return@withContext PdfBatchRunResult(
                    outcome = PdfBatchOutcome.PARTIAL_WITH_ERRORS,
                    completedBatches = aiCompletedCount,
                    totalBatches = totalBatches,
                    message = finalPartialMsg,
                    failedBatchesCount = skippedFailedCount
                )
            }

            val latest = dao.getPdfById(pdfId)
            val finalMsg = latest?.statusMessage
                ?: "Indexado completo ($totalBatches/$totalBatches lotes)."
            PdfBatchRunResult(
                PdfBatchOutcome.COMPLETED,
                aiCompletedCount,
                totalBatches,
                finalMsg
            )
        } catch (e: CancellationException) {
            clearProgress(pdfId)
            val dailyEx = dailyQuotaError
            if (dailyEx != null) {
                val pausedMsg = "Cuota diaria agotada • Reanuda automáticamente aprox. a las ${dailyEx.resetTimeLabel}."
                dao.updatePdf(
                    (dao.getPdfById(pdfId) ?: pdf).copy(
                        completedBatches = aiCompletedCount,
                        processedPages = totalPagesInRange,
                        isSparseOrScanned = sparseDetected,
                        failedBatchIndex = firstFailedBatch,
                        status = PdfStatus.PAUSED_RETRY.id,
                        statusMessage = pausedMsg,
                        lastUpdatedAt = System.currentTimeMillis()
                    )
                )
                return@withContext PdfBatchRunResult(
                    outcome = PdfBatchOutcome.DAILY_QUOTA_EXHAUSTED,
                    completedBatches = aiCompletedCount,
                    totalBatches = totalBatches,
                    message = pausedMsg,
                    failedBatchesCount = skippedFailedCount,
                    dailyResetAtMs = dailyEx.resetAtMs,
                    dailyResetLabel = dailyEx.resetTimeLabel
                )
            }
            throw e
        } catch (e: Exception) {
            AppDiagnosticLogger.error(TAG, "Error general procesando lotes de '${pdf.title}'", e)
            clearProgress(pdfId)
            val errMsg = "Error (${AppDiagnosticLogger.describeThrowable(e).take(140)}). Se guardó el avance ($aiCompletedCount/$totalBatches lotes)."
            dao.updatePdf(
                (dao.getPdfById(pdfId) ?: pdf).copy(
                    completedBatches = aiCompletedCount,
                    processedPages = totalPagesInRange,
                    status = PdfStatus.PAUSED_RETRY.id,
                    failedBatchIndex = firstFailedBatch ?: aiCompletedCount.coerceIn(0, (totalBatches - 1).coerceAtLeast(0)),
                    statusMessage = errMsg
                )
            )
            PdfBatchRunResult(PdfBatchOutcome.ERROR, aiCompletedCount, totalBatches, errMsg)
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

    /**
     * Renderiza una única página 1-based a resolución legible para OCR (~1400 px en el lado largo,
     * dentro del rango 1200–1600 px) usando PdfRenderer nativo. El llamador debe reciclar el Bitmap
     * en un bloque `finally` justo tras terminar la llamada a Gemini.
     */
    suspend fun renderPdfPageForOcr(
        localFilePath: String,
        page1Based: Int,
        longEdgeTargetPx: Int = 1400
    ): Bitmap? = withContext(Dispatchers.IO) {
        val file = File(localFilePath)
        if (!file.exists()) return@withContext null
        val clampedTarget = longEdgeTargetPx.coerceIn(1200, 1600)
        val pageIndex = (page1Based - 1).coerceAtLeast(0)
        renderMutex.withLock {
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            var page: PdfRenderer.Page? = null
            try {
                pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                if (pageIndex < 0 || pageIndex >= renderer.pageCount) return@withLock null
                page = renderer.openPage(pageIndex)
                val pw = page.width.coerceAtLeast(1)
                val ph = page.height.coerceAtLeast(1)
                val currentLong = maxOf(pw, ph).toFloat()
                val scale = clampedTarget.toFloat() / currentLong
                val targetW = (pw * scale).toInt().coerceAtLeast(480)
                val targetH = (ph * scale).toInt().coerceAtLeast(480)
                val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            } catch (e: Exception) {
                Log.e(TAG, "PdfRenderer OCR failed for page $page1Based", e)
                null
            } finally {
                runCatching { page?.close() }
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
            }
        }
    }

    /**
     * Inspecciona localmente qué páginas del rango del PDF carecen de texto embebido (< 20 caracteres).
     * No realiza ninguna llamada a IA.
     */
    suspend fun inspectNoTextPagesForPdf(
        pdf: PdfDocumentEntity,
        forceRescan: Boolean = false
    ): List<Int> = withContext(Dispatchers.IO) {
        val startP = pdf.rangeStartPage.coerceIn(1, pdf.pageCount.coerceAtLeast(1))
        val endP = pdf.rangeEndPage.coerceIn(startP, pdf.pageCount.coerceAtLeast(1))
        val file = File(pdf.localFilePath)
        val fileSha256 = if (file.exists()) {
            PdfIndexHashCache.computeFileSha256(file)
        } else {
            "db_${pdf.id}_${pdf.fileSizeBytes}_${pdf.pageCount}"
        }

        val store = pageOcrStore
        if (!forceRescan && store != null) {
            store.getCachedNoTextScanIfMatches(pdf.id, fileSha256, startP, endP)?.let { cached ->
                return@withContext cached
            }
        }

        val noTextPages = if (file.exists()) {
            ensurePdfBoxInitialized()
            runCatching {
                PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                    val maxP = doc.numberOfPages.coerceAtLeast(1)
                    val s = startP.coerceIn(1, maxP)
                    val e = endP.coerceIn(s, maxP)
                    val stripper = PDFTextStripper().apply { sortByPosition = true }
                    (s..e).filter { p ->
                        stripper.startPage = p
                        stripper.endPage = p
                        val clean = sanitizePdfText(runCatching { stripper.getText(doc) }.getOrDefault(""))
                        clean.length < 20
                    }
                }
            }.getOrDefault(emptyList())
        } else {
            val chunks = dao.getChunksForPdfOnce(pdf.id)
            (startP..endP).filter { p ->
                val ch = chunks.firstOrNull { p in it.startPage..it.endPage }
                val base = ch?.contentText?.let {
                    PdfOcrContentMerger.stripPlaceholders(PdfOcrContentMerger.stripAllOcrBlocks(it))
                }.orEmpty()
                val hasOcrInChunk = ch?.contentText?.let { p in PdfOcrContentMerger.extractOcrPagesInText(it) } == true
                base.length < 20 || hasOcrInChunk
            }
        }

        if (store != null) {
            val chunks = dao.getChunksForPdfOnce(pdf.id)
            store.syncNoTextScanAndChunks(
                pdfId = pdf.id,
                fileSha256 = fileSha256,
                rangeStartPage = startP,
                rangeEndPage = endP,
                noTextPages = noTextPages,
                chunks = chunks
            )
        }
        noTextPages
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
