package com.diaryofad.app.sync

import androidx.room.withTransaction
import com.diaryofad.app.data.Astra
import com.diaryofad.app.data.AppDatabase
import com.diaryofad.app.data.ImageEntity
import com.diaryofad.app.data.ImageStore
import com.diaryofad.app.data.InboxEntity
import com.diaryofad.app.data.KvEntity
import com.diaryofad.app.data.MediaEntity
import com.diaryofad.app.data.NoteEntity
import com.diaryofad.app.data.NoteRepository
import com.diaryofad.app.data.PendingBatchEntity
import com.diaryofad.app.data.RemoteFileEntity
import com.diaryofad.app.data.SettingsStore
import com.diaryofad.app.data.Stamp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

sealed interface SyncStatus {
    data object Idle : SyncStatus
    data object Syncing : SyncStatus
    data object NeedsSignIn : SyncStatus
    data class Error(val message: String) : SyncStatus
}

/**
 * Offline-first sync over Drive's appDataFolder, following the Astra Sync notes:
 *  - local commit + outbox row first, upload later;
 *  - small immutable metadata batches (b_<device>_<seq>.json) replayed idempotently;
 *  - media (previews first, originals resumable and on demand) kept separate from metadata;
 *  - per-field-group last-writer-wins stamps so every device converges.
 */
class SyncEngine(
    private val repo: NoteRepository,
    private val db: AppDatabase,
    private val drive: DriveApi,
    private val images: ImageStore,
    private val settings: SettingsStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val sync = db.sync()
    private val media = db.media()
    private val metaLock = Mutex()
    private val bulkLock = Mutex()
    private val dev get() = settings.deviceId

    private val _status = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
    val status: StateFlow<SyncStatus> = _status

    // ---------------------------------------------------------------- metadata sync

    /** One metadata worker per device: push outbox, pull change feed, move small previews. */
    suspend fun syncMetadata() = metaLock.withLock {
        _status.value = SyncStatus.Syncing
        try {
            ensureAccount()
            var guard = 0
            do {
                push()
                pull()
                uploadPreviews()
                guard++
            } while (sync.outboxSize() > 0 && guard < 5)
            fetchWantedPreviews()
            sync.putKv(KvEntity("lastSyncAt", clock().toString()))
            _status.value = SyncStatus.Idle
        } catch (e: NeedsSignInException) {
            _status.value = SyncStatus.NeedsSignIn
            throw e
        } catch (e: DriveException) {
            _status.value = if (e.isAuth) SyncStatus.NeedsSignIn else SyncStatus.Error(e.message ?: "Drive error")
            throw e
        } catch (e: Exception) {
            _status.value = SyncStatus.Error(e.message ?: e.javaClass.simpleName)
            throw e
        }
    }

    /** Account-bound state never leaks across Google accounts. */
    private suspend fun ensureAccount() {
        val email = drive.userEmail()
        val stored = sync.kv("account")
        if (stored == email) return
        db.withTransaction {
            if (stored != null) {
                sync.clearRemote(); sync.clearInbox(); sync.clearPending(); sync.clearAllOutbox()
                sync.deleteKv("pageToken"); sync.deleteKv("wantPreviews")
                media.resetRemoteState()
                repo.enqueueEverything()
            }
            sync.putKv(KvEntity("account", email))
        }
    }

    private suspend fun push() {
        sync.pending()?.let { uploadBatch(it) }
        while (true) {
            val rows = sync.outbox(Astra.BATCH_OPS)
            if (rows.isEmpty()) return
            val ops = JSONArray()
            val keys = StringBuilder()
            for (r in rows) {
                keys.append(r.entityKey).append('=').append(r.seq).append(';')
                val op = when (r.kind) {
                    "note" -> db.notes().get(r.entityId)?.let(::noteJson)
                    "image" -> db.images().get(r.entityId)?.let(::imageJson)
                    "media" -> media.get(r.entityId)?.let(::mediaJson)
                    else -> null
                }
                if (op != null) ops.put(op)
            }
            val seq = (sync.kv("batchSeq")?.toLongOrNull() ?: 0L) + 1
            val name = "b_${dev}_${seq.toString().padStart(10, '0')}.json"
            val body = JSONObject().put("v", 1).put("dev", dev).put("ops", ops).toString()
            val pending = PendingBatchEntity(name, body, keys.toString())
            db.withTransaction {
                sync.putKv(KvEntity("batchSeq", seq.toString()))
                sync.putPending(pending)
            }
            uploadBatch(pending)
        }
    }

    private suspend fun uploadBatch(p: PendingBatchEntity) {
        // A crash after upload but before bookkeeping must not create a duplicate file.
        val file = sync.remote(p.name)?.let { RemoteFile(it.fileId, p.name, it.size, null) }
            ?: drive.findByName(p.name)
            ?: drive.createSmall(p.name, "application/json", p.body.toByteArray())
        db.withTransaction {
            sync.putRemote(RemoteFileEntity(p.name, file.id, file.size))
            sync.markApplied(InboxEntity(p.name, clock()))
            p.keys.split(';').filter { it.isNotEmpty() }.forEach { kv ->
                val (k, s) = kv.split('=')
                sync.clearOutbox(k, s.toLong())
            }
            sync.clearPending()
        }
    }

    private suspend fun pull() {
        val token = sync.kv("pageToken")
        if (token == null) {
            // Take the cursor before listing so nothing created meanwhile is missed.
            val start = drive.startPageToken()
            var page: String? = null
            do {
                val (files, next) = drive.listAll(page)
                processFiles(files, emptyList())
                page = next
            } while (page != null)
            sync.putKv(KvEntity("pageToken", start))
            return
        }
        var cur: String = token
        while (true) {
            val page = drive.changes(cur)
            processFiles(page.files, page.removedIds)
            val next = page.nextToken ?: page.newStartToken ?: return
            sync.putKv(KvEntity("pageToken", next))
            if (page.nextToken == null) return
            cur = next
        }
    }

    private suspend fun processFiles(files: List<RemoteFile>, removed: List<String>) {
        removed.forEach { sync.forgetRemote(it) }
        val newMedia = ArrayList<String>()
        val touchedReminders = ArrayList<NoteEntity>()
        for (f in files) {
            sync.putRemote(RemoteFileEntity(f.name, f.id, f.size))
            when {
                f.name.startsWith("b_") -> {
                    if (sync.isApplied(f.name) > 0) continue
                    if (f.name.startsWith("b_${dev}_")) {
                        sync.markApplied(InboxEntity(f.name, clock()))
                        continue
                    }
                    val summary = applyBatch(f.name, drive.downloadBytes(f.id))
                    newMedia += summary.first
                    touchedReminders += summary.second
                }
                f.name.startsWith("m_") -> {
                    val id = f.name.removePrefix("m_").substringBefore('_')
                    val m = media.get(id) ?: continue
                    when {
                        f.name.endsWith("_o") -> if (m.origRemoteId != f.id) media.upsert(m.copy(origRemoteId = f.id))
                        f.name.endsWith("_p") -> if (m.prevRemoteId != f.id) media.upsert(m.copy(prevRemoteId = f.id))
                    }
                }
            }
        }
        if (newMedia.isNotEmpty()) {
            val want = (sync.kv("wantPreviews")?.split(',')?.filter { it.isNotEmpty() }.orEmpty() + newMedia).distinct().takeLast(500)
            sync.putKv(KvEntity("wantPreviews", want.joinToString(",")))
        }
        val now = clock()
        touchedReminders.forEach { n ->
            val at = n.reminderAt
            if (!n.deleted && at != null && at > now) repo.reminders?.schedule(n.id, NoteRepository.displayTitle(n), at)
            else repo.reminders?.cancel(n.id)
        }
    }

    // ---------------------------------------------------------------- apply (merge)

    /** Returns (new media ids, notes whose reminder state may have changed). */
    internal suspend fun applyBatch(name: String, bytes: ByteArray): Pair<List<String>, List<NoteEntity>> {
        val root = JSONObject(String(bytes))
        val ops = root.getJSONArray("ops")
        val newMedia = ArrayList<String>()
        val notes = ArrayList<NoteEntity>()
        db.withTransaction {
            for (i in 0 until ops.length()) {
                val o = ops.getJSONObject(i)
                when (o.getString("t")) {
                    "note" -> notes += mergeNote(o)
                    "image" -> mergeImage(o)
                    "media" -> if (mergeMedia(o)) newMedia += o.getString("id")
                }
            }
            sync.markApplied(InboxEntity(name, clock()))
        }
        return newMedia to notes
    }

    private suspend fun mergeNote(o: JSONObject): NoteEntity {
        val id = o.getString("id")
        repo.observeRemoteVer(maxOf(o.getLong("cv"), o.getLong("rv"), o.getLong("dv")))
        val cur = db.notes().get(id)
        val inContent = Stamp(o.getLong("cv"), o.getString("cd"))
        val inRem = Stamp(o.getLong("rv"), o.getString("rd"))
        val inDel = Stamp(o.getLong("dv"), o.getString("dd"))
        val remAt = if (o.isNull("remAt")) null else o.getLong("remAt")

        var n = cur ?: NoteEntity(
            id = id, body = "", title = "", preview = "", imageCount = 0, createdAt = o.getLong("createdAt"),
            updatedAt = o.getLong("updatedAt"), reminderAt = null, deleted = false, contentVer = 0, contentDev = "",
            reminderVer = 0, reminderDev = "", deleteVer = 0, deleteDev = "",
        )
        if (inContent > Stamp(n.contentVer, n.contentDev)) {
            val (t, p) = NoteRepository.summarize(o.getString("body"))
            n = n.copy(body = o.getString("body"), title = t, preview = p, contentVer = inContent.ver, contentDev = inContent.dev)
        }
        if (inRem > Stamp(n.reminderVer, n.reminderDev)) {
            n = n.copy(reminderAt = remAt, reminderVer = inRem.ver, reminderDev = inRem.dev)
        }
        if (inDel > Stamp(n.deleteVer, n.deleteDev)) {
            n = n.copy(deleted = o.getBoolean("del"), deleteVer = inDel.ver, deleteDev = inDel.dev)
        }
        // An edit newer than the deletion revives the note; both devices derive the same result.
        if (n.deleted && Stamp(n.contentVer, n.contentDev) > Stamp(n.deleteVer, n.deleteDev)) {
            n = n.copy(deleted = false, deleteVer = n.contentVer, deleteDev = n.contentDev)
        }
        n = n.copy(
            createdAt = minOf(n.createdAt, o.getLong("createdAt")),
            updatedAt = maxOf(n.updatedAt, o.getLong("updatedAt")),
            imageCount = db.images().liveCount(id),
        )
        if (n != cur) db.notes().upsert(n)
        return n
    }

    private suspend fun mergeImage(o: JSONObject) {
        val id = o.getString("id")
        repo.observeRemoteVer(maxOf(o.getLong("lv"), o.getLong("dv")))
        val cur = db.images().get(id)
        val inLayout = Stamp(o.getLong("lv"), o.getString("ld"))
        val inDel = Stamp(o.getLong("dv"), o.getString("dd"))
        var img = cur ?: ImageEntity(
            id, o.getString("noteId"), o.getString("mediaId"), 0f, 0f, 0.4f, 0f, 0, false,
            o.getLong("createdAt"), 0, "", 0, "",
        )
        if (inLayout > Stamp(img.layoutVer, img.layoutDev)) {
            img = img.copy(
                x = o.getDouble("x").toFloat(), y = o.getDouble("y").toFloat(), w = o.getDouble("w").toFloat(),
                rotation = o.getDouble("rot").toFloat(), z = o.getInt("z"), layoutVer = inLayout.ver, layoutDev = inLayout.dev,
            )
        }
        if (inDel > Stamp(img.deleteVer, img.deleteDev)) {
            img = img.copy(deleted = o.getBoolean("del"), deleteVer = inDel.ver, deleteDev = inDel.dev)
        }
        if (img.deleted && Stamp(img.layoutVer, img.layoutDev) > Stamp(img.deleteVer, img.deleteDev)) {
            img = img.copy(deleted = false, deleteVer = img.layoutVer, deleteDev = img.layoutDev)
        }
        if (img != cur) db.images().upsert(img)
        db.notes().get(img.noteId)?.let { n ->
            val c = db.images().liveCount(n.id)
            if (c != n.imageCount) db.notes().upsert(n.copy(imageCount = c))
        }
    }

    /** Returns true when the media row is new on this device. */
    private suspend fun mergeMedia(o: JSONObject): Boolean {
        val id = o.getString("id")
        if (media.get(id) != null) return false
        media.upsert(
            MediaEntity(
                id = id, size = o.getLong("size"), mime = o.getString("mime"), wPx = o.getInt("w"), hPx = o.getInt("h"),
                origPath = null, prevPath = null,
                origRemoteId = sync.remote("m_${id}_o")?.fileId, prevRemoteId = sync.remote("m_${id}_p")?.fileId,
                needsOrigUpload = false, needsPrevUpload = false, uploadSession = null, uploadOffset = 0,
                pinned = settings.keepOriginals.value, lastUsed = clock(),
            ),
        )
        return true
    }

    // ---------------------------------------------------------------- serialisation

    private fun noteJson(n: NoteEntity) = JSONObject()
        .put("t", "note").put("id", n.id).put("createdAt", n.createdAt).put("updatedAt", n.updatedAt)
        .put("body", n.body).put("cv", n.contentVer).put("cd", n.contentDev)
        .put("remAt", n.reminderAt ?: JSONObject.NULL).put("rv", n.reminderVer).put("rd", n.reminderDev)
        .put("del", n.deleted).put("dv", n.deleteVer).put("dd", n.deleteDev)

    private fun imageJson(i: ImageEntity) = JSONObject()
        .put("t", "image").put("id", i.id).put("noteId", i.noteId).put("mediaId", i.mediaId)
        .put("createdAt", i.createdAt).put("x", i.x.toDouble()).put("y", i.y.toDouble()).put("w", i.w.toDouble())
        .put("rot", i.rotation.toDouble()).put("z", i.z).put("lv", i.layoutVer).put("ld", i.layoutDev)
        .put("del", i.deleted).put("dv", i.deleteVer).put("dd", i.deleteDev)

    private fun mediaJson(m: MediaEntity) = JSONObject()
        .put("t", "media").put("id", m.id).put("size", m.size).put("mime", m.mime).put("w", m.wPx).put("h", m.hPx)

    // ---------------------------------------------------------------- media

    private suspend fun updateMedia(id: String, f: (MediaEntity) -> MediaEntity) = db.withTransaction {
        media.get(id)?.let { media.upsert(f(it)) }
    }

    /** Previews are tiny, so they travel with the metadata worker and arrive before originals. */
    private suspend fun uploadPreviews() {
        for (m in media.pendingPreviewUploads(50)) {
            val file = File(m.prevPath!!)
            if (!file.exists()) { updateMedia(m.id) { it.copy(needsPrevUpload = false) }; continue }
            val name = "m_${m.id}_p"
            val remote = sync.remote(name)?.let { RemoteFile(it.fileId, name, it.size, null) }
                ?: drive.findByName(name)
                ?: drive.createSmall(name, "image/jpeg", file.readBytes())
            sync.putRemote(RemoteFileEntity(name, remote.id, remote.size))
            updateMedia(m.id) { it.copy(needsPrevUpload = false, prevRemoteId = remote.id) }
        }
    }

    /** Previews for newly arrived media; originals are never fetched automatically. */
    private suspend fun fetchWantedPreviews() {
        val want = sync.kv("wantPreviews")?.split(',')?.filter { it.isNotEmpty() }.orEmpty()
        if (want.isEmpty()) return
        val remaining = ArrayList<String>()
        for (id in want) {
            val ok = runCatching { downloadPreview(id) }.getOrDefault(false)
            if (!ok) remaining += id
        }
        sync.putKv(KvEntity("wantPreviews", remaining.joinToString(",")))
    }

    suspend fun downloadPreview(id: String): Boolean {
        val m = media.get(id) ?: return false
        if (m.prevPath != null && File(m.prevPath).exists()) return true
        val remote = sync.remote("m_${id}_p") ?: return false
        val bytes = drive.downloadBytes(remote.fileId)
        if (remote.size > 0 && bytes.size.toLong() != remote.size) throw IOException("Preview size mismatch")
        withContext(Dispatchers.IO) {
            val dst = images.previewFile(id)
            val tmp = File(dst.path + ".tmp")
            tmp.writeBytes(bytes); tmp.renameTo(dst)
        }
        updateMedia(id) { it.copy(prevPath = images.previewFile(id).absolutePath, lastUsed = clock()) }
        images.trimPreviewCache()
        return true
    }

    /** On-demand original download; resumes from a partial file and verifies size and hash. */
    suspend fun downloadOriginal(id: String): Boolean = bulkLock.withLock {
        val m = media.get(id) ?: return false
        if (m.origPath != null && File(m.origPath).exists()) return true
        val remoteId = m.origRemoteId ?: sync.remote("m_${id}_o")?.fileId ?: return false
        withContext(Dispatchers.IO) {
            val dst = images.origFile(id)
            val part = File(dst.path + ".part")
            var offset = if (part.exists()) part.length() else 0L
            if (offset > m.size) { part.delete(); offset = 0 }
            if (offset < m.size) {
                FileOutputStream(part, true).use { drive.download(remoteId, offset, it, settings.bufferBytes.value) }
            }
            if (part.length() != m.size || md5Hex(part) != id) {
                part.delete()
                throw IOException("Downloaded original failed verification")
            }
            part.renameTo(dst)
        }
        updateMedia(id) { it.copy(origPath = images.origFile(id).absolutePath, lastUsed = clock()) }
        true
    }

    /** Bulk transfer: at most one at a time per device, chunked and resumable. */
    suspend fun uploadOriginals() = bulkLock.withLock {
        try {
            for (m in media.pendingOriginalUploads(20)) uploadOriginal(m)
            if (_status.value is SyncStatus.Error) _status.value = SyncStatus.Idle
        } catch (e: NeedsSignInException) {
            _status.value = SyncStatus.NeedsSignIn; throw e
        } catch (e: DriveException) {
            _status.value = if (e.isAuth) SyncStatus.NeedsSignIn else SyncStatus.Error(e.message ?: "Drive error"); throw e
        }
    }

    private suspend fun uploadOriginal(m0: MediaEntity) {
        val name = "m_${m0.id}_o"
        val file = File(m0.origPath!!)
        if (!file.exists()) { updateMedia(m0.id) { it.copy(needsOrigUpload = false) }; return }
        sync.remote(name)?.let { r ->
            updateMedia(m0.id) { it.copy(needsOrigUpload = false, origRemoteId = r.fileId, uploadSession = null, uploadOffset = 0) }
            return
        }
        val total = file.length()
        var offset = 0L
        var session = m0.uploadSession
        if (session != null) {
            when (val r = drive.queryUpload(session, total)) {
                is ChunkResult.Progress -> offset = r.confirmedOffset
                is ChunkResult.Done -> return finishOriginal(m0.id, r.file)
                ChunkResult.SessionLost -> session = null
            }
        }
        if (session == null) {
            drive.findByName(name)?.let { return finishOriginal(m0.id, it) }
            session = drive.startResumable(name, m0.mime, total)
            offset = 0
            updateMedia(m0.id) { it.copy(uploadSession = session, uploadOffset = 0) }
        }
        val chunk = settings.chunkBytes.value
        while (offset < total) {
            val len = minOf(chunk.toLong(), total - offset).toInt()
            when (val r = drive.uploadChunk(session!!, file, offset, len, total, settings.bufferBytes.value)) {
                is ChunkResult.Progress -> {
                    offset = r.confirmedOffset
                    updateMedia(m0.id) { it.copy(uploadOffset = offset) }
                }
                is ChunkResult.Done -> return finishOriginal(m0.id, r.file)
                ChunkResult.SessionLost -> {
                    updateMedia(m0.id) { it.copy(uploadSession = null, uploadOffset = 0) }
                    throw IOException("Upload session expired; will restart")
                }
            }
        }
    }

    private suspend fun finishOriginal(id: String, file: RemoteFile) {
        if (file.md5 != null && file.md5 != id) {
            updateMedia(id) { it.copy(uploadSession = null, uploadOffset = 0) }
            throw IOException("Uploaded original failed hash verification")
        }
        sync.putRemote(RemoteFileEntity("m_${id}_o", file.id, file.size))
        updateMedia(id) { it.copy(needsOrigUpload = false, origRemoteId = file.id, uploadSession = null, uploadOffset = 0) }
    }

    private fun md5Hex(f: File): String {
        val md = MessageDigest.getInstance("MD5")
        val buf = ByteArray(settings.bufferBytes.value)
        f.inputStream().use { i ->
            while (true) {
                val n = i.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Maintenance: evict replaceable data only, then stay within the preview cache cap. */
    suspend fun maintenance() {
        images.trimPreviewCache()
        if (!settings.keepOriginals.value) images.trimOriginals(1L shl 30)
    }
}
