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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow

class PdfIndexingWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    @Volatile
    private var lastNotificationUpdateMs: Long = 0L

    override suspend fun doWork(): Result {
        val pdfIds = inputData.getLongArray(KEY_PDF_IDS) ?: longArrayOf()
        val startBatches = inputData.getIntArray(KEY_START_BATCHES) ?: IntArray(pdfIds.size)
        val useAiIndexing = inputData.getBoolean(KEY_USE_AI, true)

        if (pdfIds.isEmpty()) {
            return Result.success()
        }

        ensureNotificationChannel(applicationContext)
        setForeground(
            createForegroundInfo(
                title = "Indexando biblioteca en segundo plano",
                text = "Preparando ${pdfIds.size} documento(s)...",
                currentProgress = 0,
                maxProgress = 100,
                indeterminate = true
            )
        )

        val container = AppContainer.getInstance(applicationContext)
        container.networkMonitor.refresh()

        var completedPdfs = 0
        var localOnlyPdfs = 0
        var pausedOrFailedPdfs = 0
        var lastOutcomeMessage = ""

        try {
            for (index in pdfIds.indices) {
                currentCoroutineContext().ensureActive()
                if (isStopped) break

                val pdfId = pdfIds[index]
                val startBatch = startBatches.getOrElse(index) { 0 }
                val pdf = container.dao.getPdfById(pdfId) ?: continue
                if (container.pdfVault.isPdfCancelled(pdfId)) {
                    container.pdfVault.clearCancelledFlag(pdfId)
                    continue
                }

                val docHeader = if (pdfIds.size > 1) {
                    "PDF ${index + 1}/${pdfIds.size}: ${pdf.title}"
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

                val runResult = container.pdfVault.processPdfBatches(
                    pdfId = pdfId,
                    startFromBatch = startBatch,
                    useAiIndexing = useAiIndexing,
                    isOnline = container.networkMonitor.isOnline.value,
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
                    PdfBatchOutcome.PAUSED, PdfBatchOutcome.ERROR -> pausedOrFailedPdfs++
                }
            }

            postCompletionNotification(
                totalPdfs = pdfIds.size,
                completedPdfs = completedPdfs,
                localOnlyPdfs = localOnlyPdfs,
                pausedOrFailedPdfs = pausedOrFailedPdfs,
                lastMessage = lastOutcomeMessage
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
        lastMessage: String
    ) {
        if (!PdfIndexingWorkScheduler.hasNotificationPermission(applicationContext)) return
        val title = when {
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
        const val CHANNEL_ID = "pdf_indexing_progress"
        const val FOREGROUND_NOTIFICATION_ID = 9401
        const val SUMMARY_NOTIFICATION_ID = 9402

        const val KEY_PDF_IDS = "pdf_ids"
        const val KEY_START_BATCHES = "start_batches"
        const val KEY_USE_AI = "use_ai"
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
        useAiIndexing: Boolean
    ) {
        if (pdfIds.isEmpty()) return
        val request = OneTimeWorkRequestBuilder<PdfIndexingWorker>()
            .setInputData(
                workDataOf(
                    PdfIndexingWorker.KEY_PDF_IDS to pdfIds,
                    PdfIndexingWorker.KEY_START_BATCHES to startBatches,
                    PdfIndexingWorker.KEY_USE_AI to useAiIndexing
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
        useAiIndexing: Boolean
    ) {
        enqueueBatch(
            context = context,
            pdfIds = longArrayOf(pdfId),
            startBatches = intArrayOf(startFromBatch),
            useAiIndexing = useAiIndexing
        )
    }

    fun cancelAll(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(PdfIndexingWorker.UNIQUE_WORK_NAME)
    }

    fun observeWorkInfos(context: Context): Flow<List<WorkInfo>> {
        return WorkManager.getInstance(context.applicationContext)
            .getWorkInfosForUniqueWorkFlow(PdfIndexingWorker.UNIQUE_WORK_NAME)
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
