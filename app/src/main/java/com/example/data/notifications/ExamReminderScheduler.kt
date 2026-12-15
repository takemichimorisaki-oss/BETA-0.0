package com.example.data.notifications

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.model.PenguinExamReminder
import com.example.model.PenguinNotificationSettings
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

object ExamReminderScheduler {

    const val ACTION_CHECK_EXAM_REMINDERS = "com.example.action.CHECK_PINGUINITO_EXAMS"
    private const val CHANNEL_ID = "pinguinito_exam_reminders"
    private const val PREFS_NAME = "pinguinito_exam_reminders_cache"
    private const val KEY_EXAMS_JSON = "exams_json"
    private const val KEY_ENABLED = "notif_enabled"
    private const val KEY_DAYS = "notif_days"
    private const val KEY_HOUR = "notif_hour"
    private const val KEY_MINUTE = "notif_minute"
    private const val KEY_SENT_KEYS = "sent_dedup_keys"
    private const val ALARM_REQUEST_CODE = 4201

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Recordatorios de Pingüinito",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Avisos tiernos de Pingüinito para tus próximos exámenes y repaso."
            }
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.createNotificationChannel(channel)
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun syncCacheAndReschedule(
        context: Context,
        exams: List<PenguinExamReminder>,
        settings: PenguinNotificationSettings
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val examsJson = encodeExamsToJson(exams)
        val daysCsv = settings.enabledDaysSet().joinToString(",")
        prefs.edit()
            .putString(KEY_EXAMS_JSON, examsJson)
            .putBoolean(KEY_ENABLED, settings.enabled)
            .putString(KEY_DAYS, daysCsv)
            .putInt(KEY_HOUR, settings.reminderHour.coerceIn(0, 23))
            .putInt(KEY_MINUTE, settings.reminderMinute.coerceIn(0, 59))
            .apply()

        createNotificationChannel(context)
        if (settings.enabled && exams.isNotEmpty()) {
            scheduleNextDailyAlarm(context, settings.reminderHour, settings.reminderMinute)
            // Check immediately for same-day / exact milestone notifications without duplicates
            evaluateAndNotifyDueExams(context)
        } else {
            cancelScheduledAlarm(context)
        }
    }

    fun scheduleNextDailyAlarm(context: Context, hour: Int, minute: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = buildAlarmPendingIntent(context)
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now + 15_000L) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        runCatching {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                cal.timeInMillis,
                pendingIntent
            )
        }
    }

    fun rescheduleFromCache(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ENABLED, true)) return
        val exams = decodeExamsFromJson(prefs.getString(KEY_EXAMS_JSON, "[]") ?: "[]")
        if (exams.isEmpty()) return
        val hour = prefs.getInt(KEY_HOUR, 9)
        val minute = prefs.getInt(KEY_MINUTE, 0)
        scheduleNextDailyAlarm(context, hour, minute)
    }

    fun cancelScheduledAlarm(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarmManager.cancel(buildAlarmPendingIntent(context))
    }

    fun evaluateAndNotifyDueExams(context: Context) {
        createNotificationChannel(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ENABLED, true)) return
        if (!hasNotificationPermission(context)) return

        val exams = decodeExamsFromJson(prefs.getString(KEY_EXAMS_JSON, "[]") ?: "[]")
        if (exams.isEmpty()) return

        val enabledDays = (prefs.getString(KEY_DAYS, "7,3,1,0") ?: "7,3,1,0")
            .split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .toSet()

        val sentKeys = (prefs.getStringSet(KEY_SENT_KEYS, emptySet()) ?: emptySet()).toMutableSet()
        val now = System.currentTimeMillis()
        var changed = false

        for (exam in exams) {
            val daysLeft = exam.daysUntil(now)
            if (daysLeft !in enabledDays) continue
            val dedupKey = "${exam.id}_d$daysLeft"
            if (dedupKey in sentKeys) continue

            val title = when (daysLeft) {
                0 -> "¡Hoy es tu examen de ${exam.subject}!"
                1 -> "¡Mañana examen de ${exam.subject}!"
                else -> "Pingüinito te recuerda tu examen 🐧"
            }
            val body = exam.notificationMessageForDays(daysLeft)
            val notifId = (exam.id.hashCode() * 31 + daysLeft) and 0x7FFFFFFF
            postNotification(context, notifId, title, body)
            sentKeys.add(dedupKey)
            changed = true
        }

        if (changed) {
            prefs.edit().putStringSet(KEY_SENT_KEYS, sentKeys.toList().takeLast(200).toSet()).apply()
        }
    }

    fun sendTestNotification(context: Context, nearestExam: PenguinExamReminder?) {
        createNotificationChannel(context)
        if (!hasNotificationPermission(context)) return
        val body = if (nearestExam != null) {
            val days = nearestExam.daysUntil().coerceAtLeast(0)
            nearestExam.notificationMessageForDays(days)
        } else {
            "¡Holaaa! 🐧 Soy Pingüinito. Así te avisaré cuando se acerquen tus exámenes."
        }
        postNotification(
            context = context,
            notificationId = 9009,
            title = "Recordatorio de Pingüinito 🐧",
            body = body
        )
    }

    private fun postNotification(
        context: Context,
        notificationId: Int,
        title: String,
        body: String
    ) {
        if (!hasNotificationPermission(context)) return
        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val tapPending = PendingIntent.getActivity(
            context,
            notificationId,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sensei_pingui)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(tapPending)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }

    private fun buildAlarmPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, ExamReminderReceiver::class.java).apply {
            action = ACTION_CHECK_EXAM_REMINDERS
        }
        return PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun encodeExamsToJson(exams: List<PenguinExamReminder>): String {
        val arr = JSONArray()
        exams.forEach { exam ->
            arr.put(
                JSONObject().apply {
                    put("id", exam.id)
                    put("subject", exam.subject)
                    put("examName", exam.examName)
                    put("examDateMillis", exam.examDateMillis)
                    put("examTimeText", exam.examTimeText)
                    put("createdAt", exam.createdAt)
                }
            )
        }
        return arr.toString()
    }

    fun decodeExamsFromJson(raw: String): List<PenguinExamReminder> {
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val subject = obj.optString("subject").trim()
                    val examName = obj.optString("examName").trim()
                    val dateMillis = obj.optLong("examDateMillis", 0L)
                    if (id.isNotEmpty() && subject.isNotEmpty() && dateMillis > 0L) {
                        add(
                            PenguinExamReminder(
                                id = id,
                                subject = subject,
                                examName = examName.ifBlank { subject },
                                examDateMillis = dateMillis,
                                examTimeText = obj.optString("examTimeText", "").trim(),
                                createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                            )
                        )
                    }
                }
            }.sortedBy { it.examDateMillis }
        }.getOrDefault(emptyList())
    }
}
