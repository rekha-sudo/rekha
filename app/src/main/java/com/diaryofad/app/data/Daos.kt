package com.diaryofad.app.data

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(note: NoteEntity)

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun get(id: String): NoteEntity?

    @Query("SELECT * FROM notes WHERE id = :id")
    fun observe(id: String): Flow<NoteEntity?>

    @Query("SELECT id, title, preview, imageCount, updatedAt, reminderAt FROM notes WHERE deleted = 0 AND updatedAt >= :start AND (:q = '' OR body LIKE '%' || :q || '%') ORDER BY updatedAt DESC LIMIT 300")
    fun today(start: Long, q: String): Flow<List<NoteCard>>

    @Query("SELECT id, title, preview, imageCount, updatedAt, reminderAt FROM notes WHERE deleted = 0 AND updatedAt < :start AND (:q = '' OR body LIKE '%' || :q || '%') ORDER BY updatedAt DESC")
    fun earlier(start: Long, q: String): PagingSource<Int, NoteCard>

    @Query("SELECT * FROM notes WHERE deleted = 0 AND reminderAt IS NOT NULL AND reminderAt > :now")
    suspend fun upcomingReminders(now: Long): List<NoteEntity>

    @Query("SELECT id FROM notes")
    suspend fun allIds(): List<String>
}

@Dao
interface ImageDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(image: ImageEntity)

    @Query("SELECT * FROM images WHERE id = :id")
    suspend fun get(id: String): ImageEntity?

    @Query("SELECT * FROM images WHERE noteId = :noteId AND deleted = 0 ORDER BY z, createdAt")
    fun observeForNote(noteId: String): Flow<List<ImageEntity>>

    @Query("SELECT * FROM images WHERE noteId = :noteId")
    suspend fun allForNote(noteId: String): List<ImageEntity>

    @Query("SELECT COUNT(*) FROM images WHERE noteId = :noteId AND deleted = 0")
    suspend fun liveCount(noteId: String): Int

    @Query("SELECT COUNT(*) FROM images WHERE mediaId = :mediaId AND deleted = 0")
    suspend fun liveRefs(mediaId: String): Int

    @Query("SELECT id FROM images")
    suspend fun allIds(): List<String>
}

@Dao
interface MediaDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(media: MediaEntity)

    @Query("SELECT * FROM media WHERE id = :id")
    suspend fun get(id: String): MediaEntity?

    @Query("SELECT * FROM media WHERE id IN (:ids)")
    fun observeIn(ids: List<String>): Flow<List<MediaEntity>>

    @Query("SELECT id FROM media")
    suspend fun allIds(): List<String>

    @Query("SELECT * FROM media WHERE needsPrevUpload = 1 AND prevPath IS NOT NULL LIMIT :n")
    suspend fun pendingPreviewUploads(n: Int): List<MediaEntity>

    @Query("SELECT * FROM media WHERE needsOrigUpload = 1 AND origPath IS NOT NULL LIMIT :n")
    suspend fun pendingOriginalUploads(n: Int): List<MediaEntity>

    @Query("SELECT * FROM media WHERE prevPath IS NULL LIMIT :n")
    suspend fun missingPreviews(n: Int): List<MediaEntity>

    @Query("SELECT COUNT(*) FROM media WHERE needsOrigUpload = 1 OR needsPrevUpload = 1")
    fun pendingUploadCount(): Flow<Int>

    @Query("SELECT * FROM media WHERE origPath IS NOT NULL AND needsOrigUpload = 0 AND origRemoteId IS NOT NULL AND pinned = 0 ORDER BY lastUsed ASC")
    suspend fun evictableOriginals(): List<MediaEntity>

    @Query("SELECT COALESCE(SUM(size), 0) FROM media WHERE origPath IS NOT NULL")
    suspend fun originalsBytes(): Long

    @Query("SELECT * FROM media WHERE prevPath IS NOT NULL AND needsPrevUpload = 0 ORDER BY lastUsed ASC")
    suspend fun evictablePreviews(): List<MediaEntity>

    @Query("UPDATE media SET lastUsed = :t WHERE id = :id")
    suspend fun touch(id: String, t: Long)

    @Query("UPDATE media SET pinned = :pinned")
    suspend fun pinAll(pinned: Boolean)

    @Query("UPDATE media SET origRemoteId = NULL, prevRemoteId = NULL, uploadSession = NULL, uploadOffset = 0, needsOrigUpload = (origPath IS NOT NULL), needsPrevUpload = (prevPath IS NOT NULL)")
    suspend fun resetRemoteState()
}

@Dao
interface SyncDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(row: OutboxEntity)

    @Query("SELECT * FROM outbox ORDER BY seq LIMIT :n")
    suspend fun outbox(n: Int): List<OutboxEntity>

    @Query("SELECT COUNT(*) FROM outbox")
    fun outboxCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM outbox")
    suspend fun outboxSize(): Int

    @Query("DELETE FROM outbox WHERE entityKey = :key AND seq <= :seq")
    suspend fun clearOutbox(key: String, seq: Long)

    @Query("DELETE FROM outbox")
    suspend fun clearAllOutbox()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putRemote(file: RemoteFileEntity)

    @Query("SELECT * FROM remote_files WHERE name = :name")
    suspend fun remote(name: String): RemoteFileEntity?

    @Query("DELETE FROM remote_files WHERE fileId = :fileId")
    suspend fun forgetRemote(fileId: String)

    @Query("DELETE FROM remote_files")
    suspend fun clearRemote()

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun markApplied(row: InboxEntity): Long

    @Query("SELECT COUNT(*) FROM inbox WHERE batchName = :name")
    suspend fun isApplied(name: String): Int

    @Query("DELETE FROM inbox")
    suspend fun clearInbox()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putKv(kv: KvEntity)

    @Query("SELECT v FROM kv WHERE k = :k")
    suspend fun kv(k: String): String?

    @Query("SELECT v FROM kv WHERE k = :k")
    fun observeKv(k: String): Flow<String?>

    @Query("DELETE FROM kv WHERE k = :k")
    suspend fun deleteKv(k: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putPending(batch: PendingBatchEntity)

    @Query("SELECT * FROM pending_batch LIMIT 1")
    suspend fun pending(): PendingBatchEntity?

    @Query("DELETE FROM pending_batch")
    suspend fun clearPending()
}
