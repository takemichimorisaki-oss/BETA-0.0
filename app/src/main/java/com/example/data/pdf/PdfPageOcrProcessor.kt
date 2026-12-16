package com.example.data.pdf

import android.content.Context
import com.example.data.ai.DailyQuotaExhaustedException
import com.example.data.ai.SenseiAiService
import com.example.data.local.PdfChunkEntity
import com.example.data.local.PdfDocumentEntity
import com.example.data.local.SenseiDao
import com.example.data.util.AppDiagnosticLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "PdfPageOcrProcessor"

enum class PdfOcrRunOutcome {
    COMPLETED,
    PARTIAL_WITH_ERRORS,
    NO_IMAGE_PAGES,
    PAUSED,
    OFFLINE,
    DAILY_QUOTA_EXHAUSTED,
    ERROR
}

data class PdfOcrRunResult(
    val outcome: PdfOcrRunOutcome,
    val totalNoTextPages: Int = 0,
    val newlyProcessedPages: Int = 0,
    val cacheOrChunkHits: Int = 0,
    val imageOnlyPagesCount: Int = 0,
    val failedPagesCount: Int = 0,
    val message: String,
    val dailyResetAtMs: Long = 0L,
    val dailyResetLabel: String = ""
)

class PdfPageOcrProcessor(
    private val context: Context,
    private val dao: SenseiDao,
    private val aiService: SenseiAiService,
    private val pdfVault: PdfVaultManager,
    val ocrStore: PdfPageOcrStore
) {
    private val pausedPdfIds = ConcurrentHashMap.newKeySet<Long>()
    private val chunkWriteMutex = Mutex()

    private val _activeProgress = MutableStateFlow<Map<Long, PdfOcrRunProgress>>(emptyMap())
    val activeProgress: StateFlow<Map<Long, PdfOcrRunProgress>> = _activeProgress.asStateFlow()

    val statusSnapshotsByPdf: StateFlow<Map<Long, PdfOcrPdfStatusSnapshot>>
        get() = ocrStore.statusSnapshotsByPdf

    fun pausePdfOcr(pdfId: Long) {
        pausedPdfIds.add(pdfId)
        _activeProgress.value = _activeProgress.value - pdfId
    }

    fun clearPauseFlag(pdfId: Long) {
        pausedPdfIds.remove(pdfId)
    }

    fun isPaused(pdfId: Long): Boolean = pdfId in pausedPdfIds

    /**
     * Calcula localmente la estimación de llamadas antes de pedir confirmación al usuario.
     * Cero llamadas a la IA.
     */
    suspend fun estimateCostForPdf(
        pdfId: Long,
        onlyFailedPages: Boolean = false
    ): PdfOcrCostEstimate? = withContext(Dispatchers.IO) {
        val pdf = dao.getPdfById(pdfId) ?: return@withContext null
        val file = File(pdf.localFilePath)
        val fileSha256 = computeSafeSha(pdf, file)
        val noTextPages = pdfVault.inspectNoTextPagesForPdf(pdf)
        val chunks = dao.getChunksForPdfOnce(pdfId)
        val effectiveRecords = ocrStore.getEffectiveOcrRecordsForPdf(pdfId, fileSha256, chunks)
        val snapshot = ocrStore.syncNoTextScanAndChunks(
            pdfId = pdf.id,
            fileSha256 = fileSha256,
            rangeStartPage = pdf.rangeStartPage.coerceIn(1, pdf.pageCount.coerceAtLeast(1)),
            rangeEndPage = pdf.rangeEndPage.coerceIn(1, pdf.pageCount.coerceAtLeast(1)),
            noTextPages = noTextPages,
            chunks = chunks
        )

        val pendingPages = noTextPages.filter { it !in effectiveRecords }
        val failedRetryCount = snapshot.failedOcrPages.keys.count { it !in effectiveRecords }
        val ocrCalls = if (onlyFailedPages) failedRetryCount else pendingPages.size

        // Estimación orientativa de ventanas de 1–2 págs. para actualizar el mapa tras OCR
        val startP = pdf.rangeStartPage.coerceIn(1, pdf.pageCount.coerceAtLeast(1))
        val endP = pdf.rangeEndPage.coerceIn(startP, pdf.pageCount.coerceAtLeast(1))
        val readableTotalPages = ((endP - startP + 1) - snapshot.imageOnlyOcrPages.size).coerceAtLeast(1)
        val estimatedMapCalls = ((readableTotalPages + 1) / 2).coerceAtLeast(1)
        val existingConcepts = dao.getConceptsForPdfOnce(pdfId).isNotEmpty() ||
            dao.getConceptSectionsForPdfOnce(pdfId).isNotEmpty()

        PdfOcrCostEstimate(
            pdfId = pdfId,
            pdfTitle = pdf.title,
            totalNoTextPages = noTextPages.size,
            alreadyReadPages = noTextPages.count { it in effectiveRecords },
            pendingOcrApiCalls = ocrCalls,
            failedRetryCalls = failedRetryCount,
            estimatedMapCallsAfterOcr = estimatedMapCalls,
            hasExistingConceptMap = existingConcepts
        )
    }

    suspend fun refreshSnapshotForPdf(
        pdf: PdfDocumentEntity,
        forceRescan: Boolean = false
    ): PdfOcrPdfStatusSnapshot = withContext(Dispatchers.IO) {
        val file = File(pdf.localFilePath)
        val fileSha256 = computeSafeSha(pdf, file)
        val noTextPages = pdfVault.inspectNoTextPagesForPdf(pdf, forceRescan = forceRescan)
        val chunks = dao.getChunksForPdfOnce(pdf.id)
        ocrStore.getEffectiveOcrRecordsForPdf(pdf.id, fileSha256, chunks)
        ocrStore.syncNoTextScanAndChunks(
            pdfId = pdf.id,
            fileSha256 = fileSha256,
            rangeStartPage = pdf.rangeStartPage.coerceIn(1, pdf.pageCount.coerceAtLeast(1)),
            rangeEndPage = pdf.rangeEndPage.coerceIn(1, pdf.pageCount.coerceAtLeast(1)),
            noTextPages = noTextPages,
            chunks = chunks
        )
    }

    suspend fun runOcrForPdf(
        pdfId: Long,
        isOnline: Boolean,
        onlyFailedPages: Boolean = false,
        onProgress: suspend (PdfOcrRunProgress) -> Unit = {}
    ): PdfOcrRunResult = withContext(Dispatchers.IO) {
        val pdf = dao.getPdfById(pdfId)
            ?: return@withContext PdfOcrRunResult(
                outcome = PdfOcrRunOutcome.ERROR,
                message = "El PDF ya no existe en la bóveda."
            )

        clearPauseFlag(pdfId)
        val file = File(pdf.localFilePath)
        val fileSha256 = computeSafeSha(pdf, file)
        val noTextPages = pdfVault.inspectNoTextPagesForPdf(pdf)
        val chunks = dao.getChunksForPdfOnce(pdfId)
        val effectiveRecords = ocrStore.getEffectiveOcrRecordsForPdf(pdfId, fileSha256, chunks)

        // Sincronizar hacia pdf_chunks cualquier página que ya estuviera en caché SHA-256 pero faltara en chunk
        var cacheOrChunkHits = 0
        noTextPages.forEach { p ->
            val rec = effectiveRecords[p] ?: return@forEach
            val chunkHasBlock = chunks.any { ch ->
                p in ch.startPage..ch.endPage && p in PdfOcrContentMerger.extractOcrPagesInText(ch.contentText)
            }
            if (!chunkHasBlock) {
                persistPageOcrIntoChunks(pdf, rec)
            }
            cacheOrChunkHits++
        }

        val currentSnapshot = ocrStore.syncNoTextScanAndChunks(
            pdfId = pdfId,
            fileSha256 = fileSha256,
            rangeStartPage = pdf.rangeStartPage.coerceIn(1, pdf.pageCount.coerceAtLeast(1)),
            rangeEndPage = pdf.rangeEndPage.coerceIn(1, pdf.pageCount.coerceAtLeast(1)),
            noTextPages = noTextPages,
            chunks = dao.getChunksForPdfOnce(pdfId)
        )

        val targetPages = if (onlyFailedPages) {
            currentSnapshot.failedOcrPages.keys
                .filter { it !in effectiveRecords }
                .sorted()
        } else {
            noTextPages.filter { it !in effectiveRecords }.sorted()
        }

        if (noTextPages.isEmpty()) {
            return@withContext PdfOcrRunResult(
                outcome = PdfOcrRunOutcome.NO_IMAGE_PAGES,
                totalNoTextPages = 0,
                message = "\"${pdf.title}\" no tiene páginas sin texto embebido."
            )
        }

        if (targetPages.isEmpty()) {
            val imgOnlyCount = currentSnapshot.imageOnlyOcrPages.size
            return@withContext PdfOcrRunResult(
                outcome = PdfOcrRunOutcome.COMPLETED,
                totalNoTextPages = noTextPages.size,
                newlyProcessedPages = 0,
                cacheOrChunkHits = cacheOrChunkHits,
                imageOnlyPagesCount = imgOnlyCount,
                message = "Las ${noTextPages.size} páginas con imagen de \"${pdf.title}\" ya tienen lectura OCR guardada ($cacheOrChunkHits en texto/caché)."
            )
        }

        if (!isOnline) {
            return@withContext PdfOcrRunResult(
                outcome = PdfOcrRunOutcome.OFFLINE,
                totalNoTextPages = noTextPages.size,
                cacheOrChunkHits = cacheOrChunkHits,
                message = "Sin conexión a internet para leer ${targetPages.size} páginas con imagen de \"${pdf.title}\"."
            )
        }

        if (!file.exists()) {
            return@withContext PdfOcrRunResult(
                outcome = PdfOcrRunOutcome.ERROR,
                totalNoTextPages = noTextPages.size,
                cacheOrChunkHits = cacheOrChunkHits,
                message = "No se encontró el archivo PDF local para renderizar las páginas."
            )
        }

        val totalTarget = targetPages.size
        var newlyProcessed = 0
        var imageOnlyNew = 0
        var failedCount = 0

        val startProg = PdfOcrRunProgress(
            pdfId = pdfId,
            processedPages = 0,
            totalTargetPages = totalTarget,
            failedPages = 0,
            currentPage = targetPages.first(),
            message = "Leyendo con visión OCR 0/$totalTarget páginas con imagen..."
        )
        updateProgress(pdfId, startProg)
        onProgress(startProg)

        try {
            for ((idx, pageNum) in targetPages.withIndex()) {
                currentCoroutineContext().ensureActive()
                if (isPaused(pdfId)) {
                    clearProgress(pdfId)
                    return@withContext PdfOcrRunResult(
                        outcome = PdfOcrRunOutcome.PAUSED,
                        totalNoTextPages = noTextPages.size,
                        newlyProcessedPages = newlyProcessed,
                        cacheOrChunkHits = cacheOrChunkHits,
                        imageOnlyPagesCount = currentSnapshot.imageOnlyOcrPages.size + imageOnlyNew,
                        failedPagesCount = failedCount,
                        message = "OCR pausado en pág. $pageNum ($newlyProcessed/$totalTarget leídas y guardadas)."
                    )
                }

                // Re-verificar caché/chunks por si otra corrida o chunk ya la pobló
                val refreshedChunks = dao.getChunksForPdfOnce(pdfId)
                val cachedNow = PdfOcrContentMerger.extractOcrRecordsFromChunks(refreshedChunks, fileSha256)[pageNum]
                    ?: ocrStore.getCachedPage(fileSha256, pageNum)
                if (cachedNow != null) {
                    persistPageOcrIntoChunks(pdf, cachedNow)
                    ocrStore.putSuccessRecord(pdfId, cachedNow)
                    cacheOrChunkHits++
                    newlyProcessed++
                    continue
                }

                val readingProg = PdfOcrRunProgress(
                    pdfId = pdfId,
                    processedPages = idx,
                    totalTargetPages = totalTarget,
                    failedPages = failedCount,
                    currentPage = pageNum,
                    message = "OCR pág. $pageNum (${idx + 1}/$totalTarget)..."
                )
                updateProgress(pdfId, readingProg)
                onProgress(readingProg)

                val bmp = pdfVault.renderPdfPageForOcr(pdf.localFilePath, pageNum, longEdgeTargetPx = 1400)
                if (bmp == null) {
                    val errMsg = "No se pudo renderizar la página $pageNum para OCR."
                    ocrStore.markPageFailed(pdfId, pageNum, errMsg)
                    failedCount++
                    continue
                }

                val aiResult = try {
                    aiService.extractPageOcrWithRetry(
                        pdfTitle = pdf.title,
                        pageNumber = pageNum,
                        totalPages = pdf.pageCount.coerceAtLeast(pageNum),
                        pageBitmap = bmp,
                        onRetryStatus = { _, _, waitMsg ->
                            val retryProg = PdfOcrRunProgress(
                                pdfId = pdfId,
                                processedPages = idx,
                                totalTargetPages = totalTarget,
                                failedPages = failedCount,
                                currentPage = pageNum,
                                message = waitMsg,
                                isRetrying = true
                            )
                            updateProgress(pdfId, retryProg)
                            onProgress(retryProg)
                        }
                    )
                } finally {
                    if (!bmp.isRecycled) bmp.recycle()
                }

                if (aiResult.isSuccess) {
                    val parsed = aiResult.getOrThrow()
                    val record = PageOcrRecord(
                        fileSha256 = fileSha256,
                        pageNumber = pageNum,
                        status = if (parsed.isImageOnlyNoReadableText) {
                            PageOcrStatus.IMAGE_ONLY_NO_TEXT
                        } else {
                            PageOcrStatus.COMPLETED
                        },
                        transcribedText = parsed.transcribedText,
                        visualDescription = parsed.visualDescription,
                        illegibilityNotes = parsed.illegibilityNotes,
                        updatedAt = System.currentTimeMillis()
                    )
                    persistPageOcrIntoChunks(pdf, record)
                    ocrStore.putSuccessRecord(pdfId, record)
                    ocrStore.clearFailedPage(pdfId, pageNum)
                    newlyProcessed++
                    if (record.status == PageOcrStatus.IMAGE_ONLY_NO_TEXT) {
                        imageOnlyNew++
                    }

                    val stepProg = PdfOcrRunProgress(
                        pdfId = pdfId,
                        processedPages = idx + 1,
                        totalTargetPages = totalTarget,
                        failedPages = failedCount,
                        currentPage = pageNum,
                        message = if (record.status == PageOcrStatus.IMAGE_ONLY_NO_TEXT) {
                            "OCR pág. $pageNum: solo imagen clínica (${idx + 1}/$totalTarget)"
                        } else {
                            "OCR pág. $pageNum guardada (${idx + 1}/$totalTarget)"
                        }
                    )
                    updateProgress(pdfId, stepProg)
                    onProgress(stepProg)
                } else {
                    val err = aiResult.exceptionOrNull() ?: IllegalStateException("Error OCR pág. $pageNum")
                    if (err is DailyQuotaExhaustedException) {
                        clearProgress(pdfId)
                        return@withContext PdfOcrRunResult(
                            outcome = PdfOcrRunOutcome.DAILY_QUOTA_EXHAUSTED,
                            totalNoTextPages = noTextPages.size,
                            newlyProcessedPages = newlyProcessed,
                            cacheOrChunkHits = cacheOrChunkHits,
                            imageOnlyPagesCount = currentSnapshot.imageOnlyOcrPages.size + imageOnlyNew,
                            failedPagesCount = failedCount,
                            message = "Cuota diaria agotada en OCR pág. $pageNum ($newlyProcessed/$totalTarget guardadas). Reanuda aprox. ${err.resetTimeLabel}.",
                            dailyResetAtMs = err.resetAtMs,
                            dailyResetLabel = err.resetTimeLabel
                        )
                    }

                    val friendly = aiService.toFriendlySpanishError(err)
                    AppDiagnosticLogger.error(
                        TAG,
                        "OCR pág. $pageNum de '${pdf.title}' falló; continúa sin bloquear las demás: $friendly",
                        err
                    )
                    ocrStore.markPageFailed(pdfId, pageNum, friendly)
                    failedCount++
                }
            }

            clearProgress(pdfId)
            val finalSnapshot = ocrStore.syncNoTextScanAndChunks(
                pdfId = pdfId,
                fileSha256 = fileSha256,
                rangeStartPage = pdf.rangeStartPage.coerceIn(1, pdf.pageCount.coerceAtLeast(1)),
                rangeEndPage = pdf.rangeEndPage.coerceIn(1, pdf.pageCount.coerceAtLeast(1)),
                noTextPages = noTextPages,
                chunks = dao.getChunksForPdfOnce(pdfId)
            )
            val remainingFailed = finalSnapshot.failedOcrPages.size

            return@withContext if (failedCount > 0 || remainingFailed > 0) {
                PdfOcrRunResult(
                    outcome = PdfOcrRunOutcome.PARTIAL_WITH_ERRORS,
                    totalNoTextPages = noTextPages.size,
                    newlyProcessedPages = newlyProcessed,
                    cacheOrChunkHits = cacheOrChunkHits,
                    imageOnlyPagesCount = finalSnapshot.imageOnlyOcrPages.size,
                    failedPagesCount = remainingFailed.coerceAtLeast(failedCount),
                    message = "OCR parcial en \"${pdf.title}\": $newlyProcessed/$totalTarget leídas • ${remainingFailed.coerceAtLeast(failedCount)} página(s) fallida(s) para reintentar."
                )
            } else {
                val imgNote = if (finalSnapshot.imageOnlyOcrPages.isNotEmpty()) {
                    " • ${finalSnapshot.imageOnlyOcrPages.size} solo imagen"
                } else ""
                PdfOcrRunResult(
                    outcome = PdfOcrRunOutcome.COMPLETED,
                    totalNoTextPages = noTextPages.size,
                    newlyProcessedPages = newlyProcessed,
                    cacheOrChunkHits = cacheOrChunkHits,
                    imageOnlyPagesCount = finalSnapshot.imageOnlyOcrPages.size,
                    failedPagesCount = 0,
                    message = "OCR completado en \"${pdf.title}\": $newlyProcessed páginas leídas$imgNote."
                )
            }
        } catch (e: CancellationException) {
            clearProgress(pdfId)
            throw e
        } catch (e: Exception) {
            clearProgress(pdfId)
            AppDiagnosticLogger.error(TAG, "Error general ejecutando OCR de '${pdf.title}'", e)
            return@withContext PdfOcrRunResult(
                outcome = PdfOcrRunOutcome.ERROR,
                totalNoTextPages = noTextPages.size,
                newlyProcessedPages = newlyProcessed,
                cacheOrChunkHits = cacheOrChunkHits,
                failedPagesCount = failedCount,
                message = "Error en OCR: ${aiService.toFriendlySpanishError(e)}"
            )
        }
    }

    /**
     * Fusiona de forma idempotente el bloque `[OCR Pág. N]` en `pdf_chunks.contentText`
     * preservando intacto el texto embebido de páginas hermanas en el mismo lote, y genera
     * preguntas locales marcadas con origen `"OCR"` (solo si no es página "SOLO IMAGEN").
     */
    suspend fun persistPageOcrIntoChunks(
        pdf: PdfDocumentEntity,
        record: PageOcrRecord
    ) = chunkWriteMutex.withLock {
        val chunks = dao.getChunksForPdfOnce(pdf.id)
        val existingChunk = chunks.firstOrNull { record.pageNumber in it.startPage..it.endPage }
        val pageBlock = record.toChunkBlock()

        val targetChunk: PdfChunkEntity = if (existingChunk != null) {
            val mergedText = PdfOcrContentMerger.mergeChunkContent(
                existingContent = existingChunk.contentText,
                updatedOcrBlocks = mapOf(record.pageNumber to pageBlock),
                fallbackPlaceholder = "[Páginas ${existingChunk.startPage}–${existingChunk.endPage} disponibles localmente.]"
            )
            val updated = existingChunk.copy(contentText = mergedText)
            if (updated.contentText != existingChunk.contentText) {
                dao.insertChunk(updated)
            }
            updated
        } else {
            val startP = pdf.rangeStartPage.coerceIn(1, pdf.pageCount.coerceAtLeast(1))
            val endP = pdf.rangeEndPage.coerceIn(startP, pdf.pageCount.coerceAtLeast(1))
            val batchIdx = ((record.pageNumber - startP).coerceAtLeast(0)) / 5
            val batchStart = (startP + batchIdx * 5).coerceIn(startP, endP)
            val batchEnd = (batchStart + 4).coerceAtMost(endP)
            val mergedText = PdfOcrContentMerger.mergeChunkContent(
                existingContent = "",
                updatedOcrBlocks = mapOf(record.pageNumber to pageBlock)
            )
            val created = PdfChunkEntity(
                pdfId = pdf.id,
                batchIndex = batchIdx,
                startPage = batchStart,
                endPage = batchEnd,
                chapterTitle = "Páginas $batchStart–$batchEnd",
                contentText = mergedText,
                aiSummary = "",
                isAiIndexed = false
            )
            val insertedId = dao.insertChunk(created)
            created.copy(id = insertedId)
        }

        // Solo generar preguntas locales marcadas como "OCR" si la página contiene texto estudiable real
        if (record.status == PageOcrStatus.COMPLETED && record.transcribedText.isNotBlank()) {
            val topicId = dao.getTopicIdsForPdf(pdf.id).firstOrNull() ?: 1L
            val allQuestions = dao.getAllQuestionsOnce().filter { it.chunkId == targetChunk.id }
            val existingOcrQuestions = allQuestions.filter {
                it.sourceHint.startsWith("OCR", ignoreCase = true)
            }
            val newOcrQuestions = aiService.buildLocalOcrQuestionsFromChunk(
                topicId = topicId,
                pdfId = pdf.id,
                chunkId = targetChunk.id,
                pdfTitle = pdf.title,
                startPage = targetChunk.startPage,
                endPage = targetChunk.endPage,
                chunkContentText = targetChunk.contentText
            )
            if (newOcrQuestions.isNotEmpty() && existingOcrQuestions.size != newOcrQuestions.size) {
                // Conservar preguntas previas de páginas hermanas; reemplazar únicamente las preguntas placeholder
                val placeholderIds = allQuestions.filter { q ->
                    q.sourceHint.startsWith("OCR", ignoreCase = true) ||
                        q.correctAnswer.startsWith("Consulta las páginas ", ignoreCase = true)
                }.map { it.id }.toSet()
                val preservedQuestions = allQuestions.filterNot { it.id in placeholderIds }
                dao.deleteQuestionsForChunk(targetChunk.id)
                if (preservedQuestions.isNotEmpty()) {
                    dao.insertQuestions(preservedQuestions.map { it.copy(id = 0) })
                }
                dao.insertQuestions(newOcrQuestions)
            }
        }
    }

    private fun computeSafeSha(pdf: PdfDocumentEntity, file: File): String {
        return if (file.exists()) {
            PdfIndexHashCache.computeFileSha256(file)
        } else {
            "db_${pdf.id}_${pdf.fileSizeBytes}_${pdf.pageCount}"
        }
    }

    private fun updateProgress(pdfId: Long, progress: PdfOcrRunProgress) {
        _activeProgress.value = _activeProgress.value + (pdfId to progress)
    }

    private fun clearProgress(pdfId: Long) {
        _activeProgress.value = _activeProgress.value - pdfId
    }
}
