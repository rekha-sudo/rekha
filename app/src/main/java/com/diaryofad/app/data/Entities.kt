package com.diaryofad.app.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Each sync-relevant field group carries its own (ver, dev) stamp so independent edits made on
 * different devices merge instead of overwriting each other (Astra: "merge independent fields").
 */
@Entity(tableName = "notes", indices = [Index(value = ["deleted", "updatedAt"])])
data class NoteEntity(
    @PrimaryKey val id: String,
    val body: String,
    val title: String,
    val preview: String,
    val imageCount: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val reminderAt: Long?,
    val deleted: Boolean,
    val contentVer: Long,
    val contentDev: String,
    val reminderVer: Long,
    val reminderDev: String,
    val deleteVer: Long,
    val deleteDev: String,
)

/** Light projection used by the home lists; never loads the (possibly huge) body. */
data class NoteCard(
    val id: String,
    val title: String,
    val preview: String,
    val imageCount: Int,
    val updatedAt: Long,
    val reminderAt: Long?,
)

@Entity(tableName = "images", indices = [Index("noteId"), Index("mediaId")])
data class ImageEntity(
    @PrimaryKey val id: String,
    val noteId: String,
    val mediaId: String,
    /** Left edge as a fraction of the page width. */
    val x: Float,
    /** Top edge in dp from the top of the page. */
    val y: Float,
    /** Width as a fraction of the page width. */
    val w: Float,
    val rotation: Float,
    val z: Int,
    val deleted: Boolean,
    val createdAt: Long,
    val layoutVer: Long,
    val layoutDev: String,
    val deleteVer: Long,
    val deleteDev: String,
)

/** Media id is the MD5 of the original bytes: it doubles as identity and integrity check. */
@Entity(tableName = "media")
data class MediaEntity(
    @PrimaryKey val id: String,
    val size: Long,
    val mime: String,
    val wPx: Int,
    val hPx: Int,
    val origPath: String?,
    val prevPath: String?,
    val origRemoteId: String?,
    val prevRemoteId: String?,
    val needsOrigUpload: Boolean,
    val needsPrevUpload: Boolean,
    val uploadSession: String?,
    val uploadOffset: Long,
    val pinned: Boolean,
    val lastUsed: Long,
)

/** Dirty set. One row per entity: repeated edits coalesce and the latest state is sent. */
@Entity(tableName = "outbox")
data class OutboxEntity(
    @PrimaryKey val entityKey: String,
    val kind: String,
    val entityId: String,
    val seq: Long,
)

@Entity(tableName = "remote_files")
data class RemoteFileEntity(
    @PrimaryKey val name: String,
    val fileId: String,
    val size: Long,
)

/** Batches already applied (or authored by this device); makes replay duplicate-free. */
@Entity(tableName = "inbox")
data class InboxEntity(@PrimaryKey val batchName: String, val appliedAt: Long)

@Entity(tableName = "kv")
data class KvEntity(@PrimaryKey val k: String, val v: String)

@Entity(tableName = "pending_batch")
data class PendingBatchEntity(
    @PrimaryKey val name: String,
    val body: String,
    /** "entityKey=seq;..." snapshot so only unchanged outbox rows are cleared after upload. */
    val keys: String,
)

