package com.diaryofad.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        NoteEntity::class, ImageEntity::class, MediaEntity::class, OutboxEntity::class,
        RemoteFileEntity::class, InboxEntity::class, KvEntity::class, PendingBatchEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun notes(): NoteDao
    abstract fun images(): ImageDao
    abstract fun media(): MediaDao
    abstract fun sync(): SyncDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "diary.db")
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
