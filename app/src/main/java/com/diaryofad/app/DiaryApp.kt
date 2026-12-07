package com.diaryofad.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.diaryofad.app.data.AppDatabase
import com.diaryofad.app.data.ChangeListener
import com.diaryofad.app.data.ImageStore
import com.diaryofad.app.data.NoteRepository
import com.diaryofad.app.data.SettingsStore
import com.diaryofad.app.reminders.ReminderScheduler
import com.diaryofad.app.sync.AuthManager
import com.diaryofad.app.sync.GoogleDriveApi
import com.diaryofad.app.sync.SyncEngine
import com.diaryofad.app.sync.SyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = AppDatabase.create(context)
    val settings = SettingsStore(context)
    val repo = NoteRepository(db, settings)
    val images = ImageStore(context, db, settings)
    val auth = AuthManager(context)
    val engine = SyncEngine(repo, db, GoogleDriveApi(auth), images, settings)
    val scheduler = SyncScheduler(context, settings)
    val reminders = ReminderScheduler(context)
    val lock = com.diaryofad.app.data.AppLock(context)

    /** Set before leaving the app on purpose (photo picker, system settings) so returning does not relock. */
    @Volatile var skipRelockOnce = false

    init {
        repo.reminders = reminders
        repo.onChange = ChangeListener { if (settings.signedIn) scheduler.requestSync() }
    }
}

class DiaryApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(REMINDER_CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Note reminders you set in Diary of AD"
            },
        )
        if (container.settings.signedIn) container.scheduler.schedulePeriodic()
        container.scope.launch { container.reminders.rescheduleAll(container.db) }
    }

    companion object {
        const val REMINDER_CHANNEL = "reminders"
    }
}

val Context.container: AppContainer get() = (applicationContext as DiaryApp).container
