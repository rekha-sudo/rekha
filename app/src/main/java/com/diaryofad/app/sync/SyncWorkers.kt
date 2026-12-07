package com.diaryofad.app.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.diaryofad.app.container
import com.diaryofad.app.data.SettingsStore
import java.util.concurrent.TimeUnit

/** Small metadata + previews. Cheap, runs on any connection. */
class MetaSyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext.container
        if (!c.settings.signedIn) return Result.success()
        return try {
            c.engine.syncMetadata()
            c.engine.maintenance()
            Result.success()
        } catch (_: NeedsSignInException) {
            Result.success()
        } catch (e: DriveException) {
            if (e.isAuth || runAttemptCount >= 6) Result.success() else Result.retry()
        } catch (_: Exception) {
            if (runAttemptCount >= 6) Result.success() else Result.retry()
        }
    }
}

/** Original images: one bulk transfer at a time, unmetered by default. */
class MediaSyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext.container
        if (!c.settings.signedIn) return Result.success()
        return try {
            c.engine.uploadOriginals()
            Result.success()
        } catch (_: NeedsSignInException) {
            Result.success()
        } catch (e: DriveException) {
            if (e.isAuth || runAttemptCount >= 8) Result.success() else Result.retry()
        } catch (_: Exception) {
            if (runAttemptCount >= 8) Result.success() else Result.retry()
        }
    }
}

class SyncScheduler(context: Context, private val settings: SettingsStore) {
    private val wm by lazy { WorkManager.getInstance(context) }

    private val metaConstraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    private fun mediaConstraints() = Constraints.Builder()
        .setRequiredNetworkType(if (settings.allowMobileData.value) NetworkType.CONNECTED else NetworkType.UNMETERED)
        .setRequiresStorageNotLow(true)
        .build()

    /** Triggered on every edit; KEEP coalesces bursts into the already-queued run. */
    fun requestSync() {
        wm.enqueueUniqueWork(
            "sync-meta", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<MetaSyncWorker>()
                .setConstraints(metaConstraints)
                .setInitialDelay(2, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build(),
        )
        requestMedia(ExistingWorkPolicy.KEEP)
    }

    /** Immediate run for the "Sync now" button. */
    fun syncNow() {
        wm.enqueueUniqueWork(
            "sync-meta", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<MetaSyncWorker>().setConstraints(metaConstraints).build(),
        )
        requestMedia(ExistingWorkPolicy.REPLACE)
    }

    fun requestMedia(policy: ExistingWorkPolicy) {
        wm.enqueueUniqueWork(
            "sync-media", policy,
            OneTimeWorkRequestBuilder<MediaSyncWorker>()
                .setConstraints(mediaConstraints())
                .setInitialDelay(5, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build(),
        )
    }

    /** Recovery net: catches anything a killed worker left behind. */
    fun schedulePeriodic() {
        wm.enqueueUniquePeriodicWork(
            "sync-periodic", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<MetaSyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(metaConstraints).build(),
        )
    }

    fun cancelAll() {
        wm.cancelUniqueWork("sync-meta"); wm.cancelUniqueWork("sync-media"); wm.cancelUniqueWork("sync-periodic")
    }
}
