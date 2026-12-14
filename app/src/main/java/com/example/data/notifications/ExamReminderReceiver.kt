package com.example.data.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ExamReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action.orEmpty()
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == ExamReminderScheduler.ACTION_CHECK_EXAM_REMINDERS
        ) {
            ExamReminderScheduler.evaluateAndNotifyDueExams(context)
            ExamReminderScheduler.rescheduleFromCache(context)
        }
    }
}
