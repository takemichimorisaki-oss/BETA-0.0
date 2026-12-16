package com.example.data.pdf

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.AppContainer
import com.example.MainActivity
import com.example.R
import com.example.data.util.AppDiagnosticLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class PdfIndexingWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    @Volatile
    private var lastNotificationUpdateMs: Long = 0L

    override suspend fun doWork(): Result {
        val autoResumePaused = inputData.getBoolean(KEY_AUTO_RESUME_PAUSED, false)
        val inputPdfIds = inputData.getLongArray(KEY_PDF_IDS) ?: longArrayOf()
        val inputStartBatches = inputData.getIntArray(KEY_START_BATCHES) ?: IntArray(inputPdfIds.size)
        val useAiIndexing = inputData.getBoolean(KEY_USE_AI, true)
        val includeFailedBatches = inputData.getBoolean(KEY_INCLUDE_FAILED_BATCHES, false)
        val onlyFailedBatches = inputData.getBoolean(KEY_ONLY_FAILED_BATCHES, false)
        val generateConceptMap = inputData.getBoolean(KEY_GENERATE_CONCEPT_MAP, false)
        val onlyConceptMap = inputData.getBoolean(KEY_ONLY_CONCEPT_MAP, false)
        val onlyFailedConceptSections = inputData.getBoolean(KEY_ONLY_FAILED_CONCEPT_SECTIONS, false)
        val regenerateConceptMap = inputData.getBoolean(KEY_REGENERATE_CONCEPT_MAP, false)
        val resumeStagedRegen = inputData.getBoolean(KEY_RESUME_STAGED_REGEN, true)
        val runPageOcr = inputData.getBoolean(KEY_RUN_PAGE_OCR, false)
        val onlyFailedOcrPages = inputData.getBoolean(KEY_ONLY_FAILED_OCR_PAGES, false)

        val container = AppContainer.getInstance(applicationContext)
        container.networkMonitor.refresh()
        val userPrefs = container.preferences.preferencesFlow.first()
        container.rateLimiterQueue.updateRpmLimit(userPrefs.geminiRpmLimit)
        if (autoResumePaused) {
            container.rateLimiterQueue.clearDailyQuotaBlockAndNotify()
            container.preferences.clearDailyQuotaBlock()
        } else if (userPrefs.dailyQuotaResetAtMs > System.currentTimeMillis()) {
            container.rateLimiterQueue.restorePersistedDailyBlock(
                userPrefs.dailyQuotaResetAtMs,
                userPrefs.dailyQuotaResetLabel
            )
        }

        val targetPairs: List<Pair<Long, Int>> = if (autoResumePaused) {
            val pausedPdfs = container.dao.getPausedRetryPdfsOnce()
            pausedPdfs.map { pdf ->
                pdf.id to container.pdfVault.firstPendingAiBatchIndex(pdf)
            }
        } else {
            inputPdfIds.indices.map { idx ->
                inputPdfIds[idx] to inputStartBatches.getOrElse(idx) { 0 }
            }
        }

        if (targetPairs.isEmpty()) {
            return Result.success()
        }

        ensureNotificationChannel(applicationContext)
        setForeground(
            createForegroundInfo(
                title = "Indexando biblioteca en segundo plano",
                text = "Preparando ${targetPairs.size} documento(s)...",
                currentProgress = 0,
                maxProgress = 100,
                indeterminate = true
            )
        )

        var completedPdfs = 0
        var localOnlyPdfs = 0
        var pausedOrFailedPdfs = 0
        var lastOutcomeMessage = ""

        try {
            for (index in targetPairs.indices) {
                currentCoroutineContext().ensureActive()
                if (isStopped) break

                val (pdfId, startBatch) = targetPairs[index]
                val pdf = container.dao.getPdfById(pdfId) ?: continue
                if (container.pdfVault.isPdfCancelled(pdfId)) {
                    container.pdfVault.clearCancelledFlag(pdfId)
                    continue
                }

                val docHeader = if (targetPairs.size > 1) {
                    "PDF ${index + 1}/${targetPairs.size}: ${pdf.title}"
                } else {
                    pdf.title
                }

                setForeground(
                    createForegroundInfo(
                        title = "Indexando $docHeader",
                        text = "Disponible para estudiar mientras se procesan los lotes...",
                        currentProgress = 0,
                        maxProgress = pdf.totalBatches.coerceAtLeast(1),
                        indeterminate = true
                    )
                )
                setProgress(
                    workDataOf(
                        KEY_ACTIVE_PDF_ID to pdfId,
                        KEY_ACTIVE_TITLE to pdf.title,
                        KEY_CURRENT_BATCH to 0,
                        KEY_TOTAL_BATCHES to pdf.totalBatches.coerceAtLeast(1),
                        KEY_STATUS_MESSAGE to "Iniciando lotes..."
                    )
                )

                val onMapProg: suspend (ConceptMapProgress) -> Unit = { mapProg ->
                    val now = System.currentTimeMillis()
                    if (now - lastNotificationUpdateMs >= 450L || mapProg.completedSections >= mapProg.totalSections) {
                        lastNotificationUpdateMs = now
                        val notifTitle = if (regenerateConceptMap || runPageOcr || mapProg.isRegeneration) {
                            "Regenerando mapa: $docHeader"
                        } else {
                            "Mapa de conceptos: $docHeader"
                        }
                        runCatching {
                            setForeground(
                                createForegroundInfo(
                                    title = notifTitle,
                                    text = mapProg.message,
                                    currentProgress = mapProg.completedSections.coerceIn(0, mapProg.totalSections.coerceAtLeast(1)),
                                    maxProgress = mapProg.totalSections.coerceAtLeast(1),
                                    indeterminate = mapProg.isRetrying
                                )
                            )
                        }
                    }
                }

                if (runPageOcr) {
                    setForeground(
                        createForegroundInfo(
                            title = "Leyendo imágenes (OCR): $docHeader",
                            text = "Preparando páginas escaneadas...",
                            currentProgress = 0,
                            maxProgress = 1,
                            indeterminate = true
                        )
                    )
                    val ocrResult = container.pageOcrProcessor.runOcrForPdf(
                        pdfId = pdfId,
                        isOnline = container.networkMonitor.isOnline.value,
                        onlyFailedPages = onlyFailedOcrPages,
                        onProgress = { ocrProg ->
                            val now = System.currentTimeMillis()
                            if (now - lastNotificationUpdateMs >= 450L || ocrProg.processedPages >= ocrProg.totalTargetPages) {
                                lastNotificationUpdateMs = now
                                runCatching {
                                    setForeground(
                                        createForegroundInfo(
                                            title = "Leyendo imágenes (OCR): $docHeader",
                                            text = ocrProg.message,
                                            currentProgress = ocrProg.processedPages.coerceIn(0, ocrProg.totalTargetPages.coerceAtLeast(1)),
                                            maxProgress = ocrProg.totalTargetPages.coerceAtLeast(1),
                                            indeterminate = ocrProg.isRetrying
                                        )
                                    )
                                }
                                runCatching {
                                    setProgress(
                                        workDataOf(
                                            KEY_ACTIVE_PDF_ID to pdfId,
                                            KEY_ACTIVE_TITLE to pdf.title,
                                            KEY_CURRENT_BATCH to ocrProg.processedPages,
                                            KEY_TOTAL_BATCHES to ocrProg.totalTargetPages.coerceAtLeast(1),
                                            KEY_STATUS_MESSAGE to ocrProg.message
                                        )
                                    )
                                }
                            }
                        }
                    )
                    lastOutcomeMessage = ocrResult.message
                    when (ocrResult.outcome) {
                        PdfOcrRunOutcome.DAILY_QUOTA_EXHAUSTED -> {
                            pausedOrFailedPdfs++
                            container.preferences.setDailyQuotaBlock(
                                resetAtMs = ocrResult.dailyResetAtMs,
                                resetLabel = ocrResult.dailyResetLabel
                            )
                            if (ocrResult.dailyResetAtMs > 0L) {
                                PdfIndexingWorkScheduler.scheduleAutoResumeAt(
                                    context = applicationContext,
                                    resetAtMs = ocrResult.dailyResetAtMs
                                )
                            }
                            break
                        }
                        PdfOcrRunOutcome.PAUSED,
                        PdfOcrRunOutcome.OFFLINE,
                        PdfOcrRunOutcome.PARTIAL_WITH_ERRORS,
                        PdfOcrRunOutcome.ERROR -> {
                            pausedOrFailedPdfs++
                        }
                        PdfOcrRunOutcome.COMPLETED,
                        PdfOcrRunOutcome.NO_IMAGE_PAGES -> {
                            if (ocrResult.failedPagesCount == 0 && !isStopped && !container.conceptMapGenerator.isPaused(pdfId)) {
                                val mapResult = container.conceptMapGenerator.regenerateConceptMapForPdf(
                                    pdfId = pdfId,
                                    isOnline = container.networkMonitor.isOnline.value,
                                    onlyFailedSections = false,
                                    resumeExistingStaging = false,
                                    onProgress = onMapProg
                                )
                                lastOutcomeMessage = "${ocrResult.message} • ${mapResult.message}"
                                when (mapResult.outcome) {
                                    ConceptMapRunOutcome.COMPLETED,
                                    ConceptMapRunOutcome.NO_TEXT_ONLY -> completedPdfs++
                                    ConceptMapRunOutcome.DAILY_QUOTA_EXHAUSTED -> {
                                        pausedOrFailedPdfs++
                                        container.preferences.setDailyQuotaBlock(
                                            resetAtMs = mapResult.dailyResetAtMs,
                                            resetLabel = mapResult.dailyResetLabel
                                        )
                                        if (mapResult.dailyResetAtMs > 0L) {
                                            PdfIndexingWorkScheduler.scheduleAutoResumeAt(
                                                context = applicationContext,
                                                resetAtMs = mapResult.dailyResetAtMs
                                            )
                                        }
                                        break
                                    }
                                    ConceptMapRunOutcome.PAUSED,
                                    ConceptMapRunOutcome.OFFLINE,
                                    ConceptMapRunOutcome.PARTIAL_WITH_ERRORS,
                                    ConceptMapRunOutcome.ERROR -> pausedOrFailedPdfs++
                                }
                            } else if (ocrResult.failedPagesCount == 0) {
                                completedPdfs++
                            } else {
                                pausedOrFailedPdfs++
                            }
                        }
                    }
                    continue
                }

                val batchOutcome = if (!onlyConceptMap) {
                    val runResult = container.pdfVault.processPdfBatches(
                        pdfId = pdfId,
                        startFromBatch = startBatch,
                        useAiIndexing = useAiIndexing,
                        isOnline = container.networkMonitor.isOnline.value,
                        includeFailedBatches = includeFailedBatches,
                        onlyFailedBatches = onlyFailedBatches,
                        onProgress = { progress ->
                            val now = System.currentTimeMillis()
                            if (now - lastNotificationUpdateMs >= 450L || progress.currentBatch >= progress.totalBatches) {
                                lastNotificationUpdateMs = now
                                runCatching {
                                    setForeground(
                                        createForegroundInfo(
                                            title = "Indexando $docHeader",
                                            text = progress.message,
                                            currentProgress = progress.currentBatch.coerceIn(0, progress.totalBatches.coerceAtLeast(1)),
                                            maxProgress = progress.totalBatches.coerceAtLeast(1),
                                            indeterminate = progress.isRetrying
                                        )
                                    )
                                }
                                runCatching {
                                    setProgress(
                                        workDataOf(
                                            KEY_ACTIVE_PDF_ID to pdfId,
                                            KEY_ACTIVE_TITLE to pdf.title,
                                            KEY_CURRENT_BATCH to progress.currentBatch,
                                            KEY_TOTAL_BATCHES to progress.totalBatches,
                                            KEY_STATUS_MESSAGE to progress.message
                                        )
                                    )
                                }
                            }
                        }
                    )
                    lastOutcomeMessage = runResult.message
                    when (runResult.outcome) {
                        PdfBatchOutcome.COMPLETED -> completedPdfs++
                        PdfBatchOutcome.LOCAL_ONLY -> localOnlyPdfs++
                        PdfBatchOutcome.PARTIAL_WITH_ERRORS,
                        PdfBatchOutcome.PAUSED,
                        PdfBatchOutcome.ERROR -> pausedOrFailedPdfs++
                        PdfBatchOutcome.DAILY_QUOTA_EXHAUSTED -> {
                            pausedOrFailedPdfs++
                            container.preferences.setDailyQuotaBlock(
                                resetAtMs = runResult.dailyResetAtMs,
                                resetLabel = runResult.dailyResetLabel
                            )
                            val pausedRemainingMsg = "Cuota diaria agotada • Reanuda automáticamente aprox. a las ${runResult.dailyResetLabel}."
                            for (remIndex in (index + 1) until targetPairs.size) {
                                val remId = targetPairs[remIndex].first
                                val remPdf = container.dao.getPdfById(remId) ?: continue
                                if (remPdf.status != com.example.model.PdfStatus.INDEXED.id) {
                                    container.dao.updatePdf(
                                        remPdf.copy(
                                            status = com.example.model.PdfStatus.PAUSED_RETRY.id,
                                            statusMessage = pausedRemainingMsg,
                                            lastUpdatedAt = System.currentTimeMillis()
                                        )
                                    )
                                    pausedOrFailedPdfs++
                                }
                            }
                            if (runResult.dailyResetAtMs > 0L) {
                                PdfIndexingWorkScheduler.scheduleAutoResumeAt(
                                    context = applicationContext,
                                    resetAtMs = runResult.dailyResetAtMs
                                )
                            }
                            break
                        }
                    }
                    runResult.outcome
                } else {
                    PdfBatchOutcome.COMPLETED
                }

                val shouldRunConceptMap = (onlyConceptMap || (generateConceptMap && useAiIndexing)) &&
                    batchOutcome != PdfBatchOutcome.DAILY_QUOTA_EXHAUSTED &&
                    batchOutcome != PdfBatchOutcome.LOCAL_ONLY &&
                    !container.conceptMapGenerator.isPaused(pdfId)

                if (shouldRunConceptMap) {
                    val mapResult = if (regenerateConceptMap) {
                        container.conceptMapGenerator.regenerateConceptMapForPdf(
                            pdfId = pdfId,
                            isOnline = container.networkMonitor.isOnline.value,
                            onlyFailedSections = onlyFailedConceptSections,
                            resumeExistingStaging = resumeStagedRegen,
                            onProgress = onMapProg
                        )
                    } else {
                        container.conceptMapGenerator.generateConceptMapForPdf(
                            pdfId = pdfId,
                            isOnline = container.networkMonitor.isOnline.value,
                            onlyFailedSections = onlyFailedConceptSections,
                            onProgress = onMapProg
                        )
                    }
                    if (onlyConceptMap) {
                        lastOutcomeMessage = mapResult.message
                        when (mapResult.outcome) {
                            ConceptMapRunOutcome.COMPLETED,
                            ConceptMapRunOutcome.NO_TEXT_ONLY -> completedPdfs++
                            ConceptMapRunOutcome.PAUSED,
                            ConceptMapRunOutcome.OFFLINE,
                            ConceptMapRunOutcome.PARTIAL_WITH_ERRORS,
                            ConceptMapRunOutcome.ERROR -> pausedOrFailedPdfs++
                            ConceptMapRunOutcome.DAILY_QUOTA_EXHAUSTED -> {
                                pausedOrFailedPdfs++
                                container.preferences.setDailyQuotaBlock(
                                    resetAtMs = mapResult.dailyResetAtMs,
                                    resetLabel = mapResult.dailyResetLabel
                                )
                                if (mapResult.dailyResetAtMs > 0L) {
                                    PdfIndexingWorkScheduler.scheduleAutoResumeAt(
                                        context = applicationContext,
                                        resetAtMs = mapResult.dailyResetAtMs
                                    )
                                }
                                break
                            }
                        }
                    } else if (mapResult.outcome == ConceptMapRunOutcome.DAILY_QUOTA_EXHAUSTED) {
                        container.preferences.setDailyQuotaBlock(
                            resetAtMs = mapResult.dailyResetAtMs,
                            resetLabel = mapResult.dailyResetLabel
                        )
                        if (mapResult.dailyResetAtMs > 0L) {
                            PdfIndexingWorkScheduler.scheduleAutoResumeAt(
                                context = applicationContext,
                                resetAtMs = mapResult.dailyResetAtMs
                            )
                        }
                        break
                    }
                }
            }

            postCompletionNotification(
                totalPdfs = targetPairs.size,
                completedPdfs = completedPdfs,
                localOnlyPdfs = localOnlyPdfs,
                pausedOrFailedPdfs = pausedOrFailedPdfs,
                lastMessage = lastOutcomeMessage,
                wasOcrRun = runPageOcr
            )

            return Result.success(
                workDataOf(
                    KEY_COMPLETED_COUNT to completedPdfs,
                    KEY_LOCAL_COUNT to localOnlyPdfs,
                    KEY_PAUSED_COUNT to pausedOrFailedPdfs
                )
            )
        } catch (e: CancellationException) {
            AppDiagnosticLogger.warn(TAG, "PdfIndexingWorker cancelado por el usuario o sistema")
            throw e
        } catch (e: Exception) {
            AppDiagnosticLogger.error(TAG, "Error inesperado en PdfIndexingWorker", e)
            return Result.failure(
                workDataOf(KEY_STATUS_MESSAGE to (e.localizedMessage ?: "Error en worker de indexación"))
            )
        }
    }

    private fun createForegroundInfo(
        title: String,
        text: String,
        currentProgress: Int,
        maxProgress: Int,
        indeterminate: Boolean
    ): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sensei_pingui)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setProgress(maxProgress.coerceAtLeast(1), currentProgress.coerceIn(0, maxProgress.coerceAtLeast(1)), indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(buildAppPendingIntent())
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                FOREGROUND_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(FOREGROUND_NOTIFICATION_ID, notification)
        }
    }

    private fun postCompletionNotification(
        totalPdfs: Int,
        completedPdfs: Int,
        localOnlyPdfs: Int,
        pausedOrFailedPdfs: Int,
        lastMessage: String,
        wasOcrRun: Boolean = false
    ) {
        if (!PdfIndexingWorkScheduler.hasNotificationPermission(applicationContext)) return
        val title = when {
            wasOcrRun && pausedOrFailedPdfs == 0 && completedPdfs > 0 -> "Lectura OCR y mapa completados"
            wasOcrRun -> "Lectura OCR finalizada con avisos"
            pausedOrFailedPdfs == 0 && completedPdfs > 0 -> "Biblioteca indexada"
            pausedOrFailedPdfs == 0 && localOnlyPdfs > 0 -> "PDFs listos en modo local"
            else -> "Indexación finalizada con avisos"
        }
        val body = when {
            totalPdfs == 1 && lastMessage.isNotBlank() -> lastMessage
            pausedOrFailedPdfs > 0 ->
                "$completedPdfs indexado(s), $localOnlyPdfs local(es), $pausedOrFailedPdfs pausado(s) para reintentar."
            else ->
                "$completedPdfs documento(s) listos para estudiar con IA."
        }

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sensei_pingui)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(buildAppPendingIntent())
            .build()

        runCatching {
            NotificationManagerCompat.from(applicationContext).notify(SUMMARY_NOTIFICATION_ID, notification)
        }
    }

    private fun buildAppPendingIntent(): PendingIntent {
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            applicationContext,
            FOREGROUND_NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        private const val TAG = "PdfIndexingWorker"
        const val UNIQUE_WORK_NAME = "sensei_pdf_batch_indexing"
        const val AUTO_RESUME_WORK_NAME = "sensei_pdf_daily_auto_resume"
        const val CHANNEL_ID = "pdf_indexing_progress"
        const val FOREGROUND_NOTIFICATION_ID = 9401
        const val SUMMARY_NOTIFICATION_ID = 9402

        const val KEY_PDF_IDS = "pdf_ids"
        const val KEY_START_BATCHES = "start_batches"
        const val KEY_USE_AI = "use_ai"
        const val KEY_INCLUDE_FAILED_BATCHES = "include_failed_batches"
        const val KEY_ONLY_FAILED_BATCHES = "only_failed_batches"
        const val KEY_GENERATE_CONCEPT_MAP = "generate_concept_map"
        const val KEY_ONLY_CONCEPT_MAP = "only_concept_map"
        const val KEY_ONLY_FAILED_CONCEPT_SECTIONS = "only_failed_concept_sections"
        const val KEY_REGENERATE_CONCEPT_MAP = "regenerate_concept_map"
        const val KEY_RESUME_STAGED_REGEN = "resume_staged_regen"
        const val KEY_RUN_PAGE_OCR = "run_page_ocr"
        const val KEY_ONLY_FAILED_OCR_PAGES = "only_failed_ocr_pages"
        const val KEY_AUTO_RESUME_PAUSED = "auto_resume_paused"
        const val KEY_ACTIVE_PDF_ID = "active_pdf_id"
        const val KEY_ACTIVE_TITLE = "active_title"
        const val KEY_CURRENT_BATCH = "current_batch"
        const val KEY_TOTAL_BATCHES = "total_batches"
        const val KEY_STATUS_MESSAGE = "status_message"
        const val KEY_COMPLETED_COUNT = "completed_count"
        const val KEY_LOCAL_COUNT = "local_count"
        const val KEY_PAUSED_COUNT = "paused_count"

        fun ensureNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val existing = nm.getNotificationChannel(CHANNEL_ID)
                if (existing == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "Indexación de PDFs en segundo plano",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Muestra el avance por lotes de la biblioteca mientras se indexan los PDFs."
                        setSound(null, null)
                        enableVibration(false)
                    }
                    nm.createNotificationChannel(channel)
                }
            }
        }
    }
}

object PdfIndexingWorkScheduler {

    fun enqueueBatch(
        context: Context,
        pdfIds: LongArray,
        startBatches: IntArray,
        useAiIndexing: Boolean,
        includeFailedBatches: Boolean = false,
        generateConceptMap: Boolean = false
    ) {
        if (pdfIds.isEmpty()) return
        val request = OneTimeWorkRequestBuilder<PdfIndexingWorker>()
            .setInputData(
                workDataOf(
                    PdfIndexingWorker.KEY_PDF_IDS to pdfIds,
                    PdfIndexingWorker.KEY_START_BATCHES to startBatches,
                    PdfIndexingWorker.KEY_USE_AI to useAiIndexing,
                    PdfIndexingWorker.KEY_INCLUDE_FAILED_BATCHES to includeFailedBatches,
                    PdfIndexingWorker.KEY_GENERATE_CONCEPT_MAP to generateConceptMap
                )
            )
            .addTag(PdfIndexingWorker.UNIQUE_WORK_NAME)
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(
                PdfIndexingWorker.UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
    }

    fun enqueuePageOcrForPdf(
        context: Context,
        pdfId: Long,
        onlyFailedPages: Boolean = false
    ) {
        val request = OneTimeWorkRequestBuilder<PdfIndexingWorker>()
            .setInputData(
                workDataOf(
                    PdfIndexingWorker.KEY_PDF_IDS to longArrayOf(pdfId),
                    PdfIndexingWorker.KEY_START_BATCHES to intArrayOf(0),
                    PdfIndexingWorker.KEY_USE_AI to true,
                    PdfIndexingWorker.KEY_RUN_PAGE_OCR to true,
                    PdfIndexingWorker.KEY_ONLY_FAILED_OCR_PAGES to onlyFailedPages
                )
            )
            .addTag(PdfIndexingWorker.UNIQUE_WORK_NAME)
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(
                PdfIndexingWorker.UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
    }

    fun enqueueSinglePdf(
        context: Context,
        pdfId: Long,
        startFromBatch: Int,
        useAiIndexing: Boolean,
        includeFailedBatches: Boolean = false,
        generateConceptMap: Boolean = false
    ) {
        enqueueBatch(
            context = context,
            pdfIds = longArrayOf(pdfId),
            startBatches = intArrayOf(startFromBatch),
            useAiIndexing = useAiIndexing,
            includeFailedBatches = includeFailedBatches,
            generateConceptMap = generateConceptMap
        )
    }

    fun enqueueConceptMapForPdf(
        context: Context,
        pdfId: Long,
        onlyFailedSections: Boolean = false,
        isRegeneration: Boolean = false,
        resumeExistingStaging: Boolean = true
    ) {
        val request = OneTimeWorkRequestBuilder<PdfIndexingWorker>()
            .setInputData(
                workDataOf(
                    PdfIndexingWorker.KEY_PDF_IDS to longArrayOf(pdfId),
                    PdfIndexingWorker.KEY_START_BATCHES to intArrayOf(0),
                    PdfIndexingWorker.KEY_USE_AI to true,
                    PdfIndexingWorker.KEY_GENERATE_CONCEPT_MAP to true,
                    PdfIndexingWorker.KEY_ONLY_CONCEPT_MAP to true,
                    PdfIndexingWorker.KEY_ONLY_FAILED_CONCEPT_SECTIONS to onlyFailedSections,
                    PdfIndexingWorker.KEY_REGENERATE_CONCEPT_MAP to isRegeneration,
                    PdfIndexingWorker.KEY_RESUME_STAGED_REGEN to resumeExistingStaging
                )
            )
            .addTag(PdfIndexingWorker.UNIQUE_WORK_NAME)
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(
                PdfIndexingWorker.UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
    }

    fun enqueueRetryFailedBatches(
        context: Context,
        pdfId: Long,
        useAiIndexing: Boolean = true
    ) {
        val request = OneTimeWorkRequestBuilder<PdfIndexingWorker>()
            .setInputData(
                workDataOf(
                    PdfIndexingWorker.KEY_PDF_IDS to longArrayOf(pdfId),
                    PdfIndexingWorker.KEY_START_BATCHES to intArrayOf(0),
                    PdfIndexingWorker.KEY_USE_AI to useAiIndexing,
                    PdfIndexingWorker.KEY_INCLUDE_FAILED_BATCHES to true,
                    PdfIndexingWorker.KEY_ONLY_FAILED_BATCHES to true
                )
            )
            .addTag(PdfIndexingWorker.UNIQUE_WORK_NAME)
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(
                PdfIndexingWorker.UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
    }

    fun scheduleAutoResumeAt(
        context: Context,
        resetAtMs: Long
    ) {
        val delayMs = (resetAtMs - System.currentTimeMillis()).coerceAtLeast(15_000L)
        val request = OneTimeWorkRequestBuilder<PdfIndexingWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(
                workDataOf(
                    PdfIndexingWorker.KEY_AUTO_RESUME_PAUSED to true,
                    PdfIndexingWorker.KEY_USE_AI to true
                )
            )
            .addTag(PdfIndexingWorker.AUTO_RESUME_WORK_NAME)
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(
                PdfIndexingWorker.AUTO_RESUME_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
    }

    fun cancelAll(context: Context) {
        val wm = WorkManager.getInstance(context.applicationContext)
        wm.cancelUniqueWork(PdfIndexingWorker.UNIQUE_WORK_NAME)
        wm.cancelUniqueWork(PdfIndexingWorker.AUTO_RESUME_WORK_NAME)
    }

    fun observeWorkInfos(context: Context): Flow<List<WorkInfo>> {
        return WorkManager.getInstance(context.applicationContext)
            .getWorkInfosForUniqueWorkFlow(PdfIndexingWorker.UNIQUE_WORK_NAME)
    }

    suspend fun isUniqueWorkActive(context: Context): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val wm = WorkManager.getInstance(context.applicationContext)
            val mainActive = wm.getWorkInfosForUniqueWork(PdfIndexingWorker.UNIQUE_WORK_NAME)
                .get()
                .any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
            val autoActive = wm.getWorkInfosForUniqueWork(PdfIndexingWorker.AUTO_RESUME_WORK_NAME)
                .get()
                .any { it.state == WorkInfo.State.RUNNING }
            mainActive || autoActive
        }.getOrDefault(false)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(true)
    }

    fun buildBatteryOptimizationSettingsIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }
}
