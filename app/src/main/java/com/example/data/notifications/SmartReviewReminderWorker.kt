package com.example.data.notifications

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.MainActivity
import com.example.R
import com.example.data.local.ConceptMasteryState
import com.example.data.local.SenseiDatabase
import com.example.model.SmartReviewScheduler
import java.util.Calendar
import java.util.concurrent.TimeUnit

private const val SMART_REVIEW_WORK_NAME = "smart_review_daily_reminder"
private const val SMART_REVIEW_NOTIF_ID = 5309
private const val SMART_REVIEW_CHANNEL_ID = "pinguinito_exam_reminders"

class SmartReviewReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!ExamReminderScheduler.hasNotificationPermission(applicationContext)) {
            return Result.success()
        }
        return runCatching {
            val db = SenseiDatabase.getInstance(applicationContext)
            val dao = db.senseiDao()
            val now = System.currentTimeMillis()
            val endOfToday = SmartReviewScheduler.endOfDayMillis(now)
            val dueConcepts = dao.getConceptsDueByOnce(endOfToday)
            if (dueConcepts.isEmpty()) {
                return@runCatching Result.success()
            }

            val topics = dao.getAllTopicsOnce()
            val crossRefs = dao.getAllCrossRefsOnce()
            val grouped = SmartReviewScheduler.groupPendingConceptsByTopic(
                topics = topics,
                concepts = dueConcepts,
                crossRefs = crossRefs,
                savedQuestions = emptyList(),
                savedFlashcards = emptyList(),
                nowMillis = now
            )
            val weakCount = dueConcepts.count { it.masteryState == ConceptMasteryState.WEAK.id }
            val urgentTopic = grouped.firstOrNull { it.daysUntilExam != null && it.daysUntilExam in 0..7 }

            val title = "Hoy toca repasar (${dueConcepts.size} conceptos)"
            val body = buildString {
                if (urgentTopic != null) {
                    val whenLabel = if (urgentTopic.daysUntilExam == 0) "hoy" else "en ${urgentTopic.daysUntilExam} día(s)"
                    append("Examen de ${urgentTopic.topicName} $whenLabel. ")
                }
                if (weakCount > 0) {
                    append("Tienes $weakCount conceptos débiles prioritarios. ¡Un repaso rápido con Pingüi!")
                } else {
                    append("Haz una sesión rápida local con tus preguntas y tarjetas guardadas.")
                }
            }

            ExamReminderScheduler.createNotificationChannel(applicationContext)
            val intent = Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                applicationContext,
                SMART_REVIEW_NOTIF_ID,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(applicationContext, SMART_REVIEW_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .build()

            NotificationManagerCompat.from(applicationContext).notify(SMART_REVIEW_NOTIF_ID, notification)
            Result.success()
        }.getOrElse {
            Result.success()
        }
    }
}

object SmartReviewReminderScheduler {

    fun scheduleDaily(
        context: Context,
        enabled: Boolean,
        hour: Int,
        minute: Int
    ) {
        val wm = WorkManager.getInstance(context.applicationContext)
        if (!enabled) {
            wm.cancelUniqueWork(SMART_REVIEW_WORK_NAME)
            return
        }

        val initialDelayMs = computeInitialDelayMillis(
            hour = hour.coerceIn(0, 23),
            minute = minute.coerceIn(0, 59)
        )
        val request = PeriodicWorkRequestBuilder<SmartReviewReminderWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            .addTag(SMART_REVIEW_WORK_NAME)
            .build()

        wm.enqueueUniquePeriodicWork(
            SMART_REVIEW_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    internal fun computeInitialDelayMillis(
        hour: Int,
        minute: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        val target = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= nowMillis + 15_000L) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return (target.timeInMillis - nowMillis).coerceAtLeast(60_000L)
    }
}
