package com.diaryofad.app.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.diaryofad.app.DiaryApp
import com.diaryofad.app.MainActivity
import com.diaryofad.app.R
import com.diaryofad.app.container
import com.diaryofad.app.data.AppDatabase
import com.diaryofad.app.data.NoteRepository
import com.diaryofad.app.data.ReminderHook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderScheduler(private val context: Context) : ReminderHook {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    private fun intent(noteId: String, title: String = ""): PendingIntent = PendingIntent.getBroadcast(
        context, noteId.hashCode(),
        Intent(context, ReminderReceiver::class.java).setAction("com.diaryofad.app.REMIND").setPackage(context.packageName)
            .putExtra(EXTRA_NOTE, noteId).putExtra(EXTRA_TITLE, title),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val canScheduleExact: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()

    override fun schedule(noteId: String, title: String, at: Long) {
        val pi = intent(noteId, title)
        if (canScheduleExact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    override fun cancel(noteId: String) {
        alarms.cancel(intent(noteId))
    }

    suspend fun rescheduleAll(db: AppDatabase) {
        val now = System.currentTimeMillis()
        db.notes().upcomingReminders(now).forEach { schedule(it.id, NoteRepository.displayTitle(it), it.reminderAt!!) }
    }

    companion object {
        const val EXTRA_NOTE = "noteId"
        const val EXTRA_TITLE = "title"
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val noteId = intent.getStringExtra(ReminderScheduler.EXTRA_NOTE) ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val note = context.container.db.notes().get(noteId)
                // The reminder may have been removed or the note deleted on another device.
                if (note == null || note.deleted || note.reminderAt == null) return@launch
                show(context, noteId, NoteRepository.displayTitle(note), note.preview)
            } finally {
                pending.finish()
            }
        }
    }

    private fun show(context: Context, noteId: String, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val open = PendingIntent.getActivity(
            context, noteId.hashCode(),
            Intent(context, MainActivity::class.java).putExtra(ReminderScheduler.EXTRA_NOTE, noteId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, DiaryApp.REMINDER_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_note)
            .setContentTitle(title)
            .setContentText(text.ifBlank { "Reminder from Diary of AD" })
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.ifBlank { "Reminder from Diary of AD" }))
            .setColor(0xFF2E3A59.toInt())
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(noteId.hashCode(), n)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val c = context.container
                c.reminders.rescheduleAll(c.db)
            } finally {
                pending.finish()
            }
        }
    }
}
