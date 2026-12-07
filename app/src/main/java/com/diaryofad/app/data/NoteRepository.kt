package com.diaryofad.app.data

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

fun interface ChangeListener { fun onLocalChange() }

interface ReminderHook {
    fun schedule(noteId: String, title: String, at: Long)
    fun cancel(noteId: String)
}

/** (version, device) pair; larger wins. Ties between devices break on the device id. */
data class Stamp(val ver: Long, val dev: String) : Comparable<Stamp> {
    override fun compareTo(other: Stamp): Int =
        if (ver != other.ver) ver.compareTo(other.ver) else dev.compareTo(other.dev)
}

class NoteRepository(
    val db: AppDatabase,
    val settings: SettingsStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    var onChange: ChangeListener? = null
    var reminders: ReminderHook? = null

    private val noteDao = db.notes()
    private val imageDao = db.images()
    private val syncDao = db.sync()
    private val mutex = Mutex()
    private val dev get() = settings.deviceId

    fun today(start: Long, q: String): Flow<List<NoteCard>> = noteDao.today(start, q)

    fun earlier(start: Long, q: String): Flow<PagingData<NoteCard>> =
        Pager(PagingConfig(pageSize = 40, initialLoadSize = 60, prefetchDistance = 30, enablePlaceholders = false)) {
            noteDao.earlier(start, q)
        }.flow

    fun observeNote(id: String) = noteDao.observe(id)
    fun observeImages(noteId: String) = imageDao.observeForNote(noteId)
    suspend fun note(id: String) = noteDao.get(id)

    /** Monotonic hybrid version: never goes backwards even if the wall clock does. */
    suspend fun nextVer(): Long {
        val last = syncDao.kv("lastVer")?.toLongOrNull() ?: 0L
        val v = maxOf(clock(), last + 1)
        syncDao.putKv(KvEntity("lastVer", v.toString()))
        return v
    }

    suspend fun observeRemoteVer(v: Long) {
        val last = syncDao.kv("lastVer")?.toLongOrNull() ?: 0L
        if (v > last) syncDao.putKv(KvEntity("lastVer", v.toString()))
    }

    private suspend fun enqueue(kind: String, id: String) {
        val seq = (syncDao.kv("outSeq")?.toLongOrNull() ?: 0L) + 1
        syncDao.putKv(KvEntity("outSeq", seq.toString()))
        syncDao.enqueue(OutboxEntity("$kind:$id", kind, id, seq))
    }

    private fun blank(id: String, now: Long) = NoteEntity(
        id = id, body = "", title = "", preview = "", imageCount = 0, createdAt = now, updatedAt = now,
        reminderAt = null, deleted = false, contentVer = 0, contentDev = "", reminderVer = 0,
        reminderDev = "", deleteVer = 0, deleteDev = "",
    )

    fun newId(): String = UUID.randomUUID().toString()

    /** Note row and outbox entry are committed together; sync happens afterwards. */
    suspend fun saveBody(id: String, body: String) {
        var changed = false
        mutex.withLock {
            db.withTransaction {
                val now = clock()
                val cur = noteDao.get(id)
                if (cur != null && cur.body == body && !cur.deleted) return@withTransaction
                val ver = nextVer()
                val (title, preview) = summarize(body)
                val base = cur ?: blank(id, now)
                noteDao.upsert(
                    base.copy(
                        body = body, title = title, preview = preview, updatedAt = now,
                        contentVer = ver, contentDev = dev,
                        deleted = false,
                        deleteVer = if (base.deleted) ver else base.deleteVer,
                        deleteDev = if (base.deleted) dev else base.deleteDev,
                    ),
                )
                enqueue("note", id)
                changed = true
            }
        }
        if (changed) onChange?.onLocalChange()
    }

    suspend fun ensureNote(id: String) = mutex.withLock {
        db.withTransaction {
            if (noteDao.get(id) == null) {
                val ver = nextVer()
                noteDao.upsert(blank(id, clock()).copy(contentVer = ver, contentDev = dev))
                enqueue("note", id)
            }
        }
    }

    suspend fun setReminder(id: String, at: Long?) {
        var note: NoteEntity? = null
        mutex.withLock {
            db.withTransaction {
                val cur = noteDao.get(id) ?: return@withTransaction
                val ver = nextVer()
                note = cur.copy(reminderAt = at, reminderVer = ver, reminderDev = dev)
                noteDao.upsert(note!!)
                enqueue("note", id)
            }
        }
        note?.let { n ->
            if (at != null) reminders?.schedule(n.id, displayTitle(n), at) else reminders?.cancel(n.id)
        }
        onChange?.onLocalChange()
    }

    suspend fun deleteNote(id: String) {
        mutex.withLock {
            db.withTransaction {
                val cur = noteDao.get(id) ?: return@withTransaction
                val ver = nextVer()
                noteDao.upsert(
                    cur.copy(
                        deleted = true, deleteVer = ver, deleteDev = dev, reminderAt = null,
                        reminderVer = ver, reminderDev = dev,
                    ),
                )
                enqueue("note", id)
            }
        }
        reminders?.cancel(id)
        onChange?.onLocalChange()
    }

    /** Undo for delete: a newer "not deleted" stamp beats the tombstone on every device. */
    suspend fun restoreNote(id: String) {
        mutex.withLock {
            db.withTransaction {
                val cur = noteDao.get(id) ?: return@withTransaction
                val ver = nextVer()
                noteDao.upsert(cur.copy(deleted = false, deleteVer = ver, deleteDev = dev))
                enqueue("note", id)
            }
        }
        onChange?.onLocalChange()
    }

    suspend fun addImage(noteId: String, mediaId: String, x: Float, y: Float, w: Float): String {
        val id = UUID.randomUUID().toString()
        mutex.withLock {
            db.withTransaction {
                val ver = nextVer()
                val now = clock()
                val z = (imageDao.allForNote(noteId).maxOfOrNull { it.z } ?: 0) + 1
                imageDao.upsert(ImageEntity(id, noteId, mediaId, x, y, w, 0f, z, false, now, ver, dev, 0, ""))
                enqueue("image", id)
                enqueue("media", mediaId)
                touchNote(noteId, now)
            }
        }
        onChange?.onLocalChange()
        return id
    }

    suspend fun updateLayout(id: String, x: Float, y: Float, w: Float, rotation: Float, z: Int? = null) {
        mutex.withLock {
            db.withTransaction {
                val cur = imageDao.get(id) ?: return@withTransaction
                val ver = nextVer()
                imageDao.upsert(
                    cur.copy(x = x, y = y, w = w, rotation = rotation, z = z ?: cur.z, layoutVer = ver, layoutDev = dev),
                )
                enqueue("image", id)
                touchNote(cur.noteId, clock())
            }
        }
        onChange?.onLocalChange()
    }

    suspend fun bringToFront(id: String) {
        val cur = imageDao.get(id) ?: return
        val top = (imageDao.allForNote(cur.noteId).maxOfOrNull { it.z } ?: 0) + 1
        if (cur.z < top) updateLayout(id, cur.x, cur.y, cur.w, cur.rotation, top)
    }

    suspend fun deleteImage(id: String) {
        mutex.withLock {
            db.withTransaction {
                val cur = imageDao.get(id) ?: return@withTransaction
                val ver = nextVer()
                imageDao.upsert(cur.copy(deleted = true, deleteVer = ver, deleteDev = dev))
                enqueue("image", id)
                touchNote(cur.noteId, clock())
            }
        }
        onChange?.onLocalChange()
    }

    /** Recompute the image badge and bump the sort time; image edits never touch text stamps. */
    private suspend fun touchNote(noteId: String, now: Long) {
        val n = noteDao.get(noteId) ?: return
        noteDao.upsert(n.copy(imageCount = imageDao.liveCount(noteId), updatedAt = maxOf(n.updatedAt, now)))
        enqueue("note", noteId)
    }

    suspend fun isEmpty(noteId: String): Boolean {
        val n = noteDao.get(noteId) ?: return true
        return n.deleted || (n.body.isBlank() && imageDao.liveCount(noteId) == 0)
    }

    /** Queue everything for upload, used when the signed-in account changes. */
    suspend fun enqueueEverything() = db.withTransaction {
        noteDao.allIds().forEach { enqueue("note", it) }
        imageDao.allIds().forEach { enqueue("image", it) }
        db.media().allIds().forEach { enqueue("media", it) }
    }

    companion object {
        fun summarize(body: String): Pair<String, String> {
            val lines = body.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.iterator()
            if (!lines.hasNext()) return "" to ""
            val title = lines.next().take(80)
            val rest = StringBuilder()
            while (lines.hasNext() && rest.length < 180) rest.append(lines.next()).append(' ')
            return title to rest.toString().trim().take(180)
        }

        fun displayTitle(n: NoteEntity) = n.title.ifBlank { n.preview.ifBlank { "Note" } }
    }
}
