package com.diaryofad.app

import com.diaryofad.app.sync.ChangePage
import com.diaryofad.app.sync.ChunkResult
import com.diaryofad.app.sync.DriveApi
import com.diaryofad.app.sync.RemoteFile
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest

/** In-memory stand-in for one Google account's appDataFolder, shared by several fake devices. */
class FakeDriveStore {
    class Entry(val id: String, val name: String, val bytes: ByteArray)

    val files = LinkedHashMap<String, Entry>()
    val log = ArrayList<String>() // file ids in change order
    var nextId = 1
    val sessions = HashMap<String, Triple<String, Long, java.io.ByteArrayOutputStream>>()
    val chunkOffsets = ArrayList<Long>()
    var failAfterChunks: Int? = null
    var createdCount = 0

    fun put(name: String, bytes: ByteArray): Entry {
        val e = Entry("f${nextId++}", name, bytes)
        files[e.id] = e; log += e.id; createdCount++
        return e
    }

    fun md5(b: ByteArray) = MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02x".format(it) }
    fun RemoteFile(e: Entry) = RemoteFile(e.id, e.name, e.bytes.size.toLong(), md5(e.bytes))
}

class FakeDriveApi(private val store: FakeDriveStore, var email: String) : DriveApi {
    override suspend fun userEmail() = email
    override suspend fun startPageToken() = store.log.size.toString()

    override suspend fun changes(token: String): ChangePage {
        val from = token.toInt()
        val files = store.log.drop(from).mapNotNull { store.files[it] }.map { with(store) { RemoteFile(it) } }
        return ChangePage(files, emptyList(), null, store.log.size.toString())
    }

    override suspend fun listAll(pageToken: String?) =
        store.files.values.map { with(store) { RemoteFile(it) } } to null

    override suspend fun findByName(name: String) =
        store.files.values.firstOrNull { it.name == name }?.let { with(store) { RemoteFile(it) } }

    override suspend fun createSmall(name: String, mime: String, bytes: ByteArray) =
        with(store) { RemoteFile(put(name, bytes)) }

    override suspend fun downloadBytes(fileId: String) = store.files.getValue(fileId).bytes

    override suspend fun download(fileId: String, offset: Long, sink: OutputStream, bufferSize: Int) {
        sink.write(store.files.getValue(fileId).bytes, offset.toInt(), store.files.getValue(fileId).bytes.size - offset.toInt())
    }

    override suspend fun startResumable(name: String, mime: String, size: Long): String {
        val s = "session-${store.sessions.size + 1}"
        store.sessions[s] = Triple(name, size, java.io.ByteArrayOutputStream())
        return s
    }

    override suspend fun uploadChunk(session: String, source: File, offset: Long, length: Int, total: Long, bufferSize: Int): ChunkResult {
        val (name, size, buf) = store.sessions[session] ?: return ChunkResult.SessionLost
        if (buf.size().toLong() != offset) return ChunkResult.Progress(buf.size().toLong())
        store.failAfterChunks?.let { left ->
            if (left <= 0) { store.failAfterChunks = null; throw IOException("simulated network drop") }
            store.failAfterChunks = left - 1
        }
        val chunk = ByteArray(length)
        RandomAccessFile(source, "r").use { it.seek(offset); it.readFully(chunk) }
        store.chunkOffsets += offset
        buf.write(chunk)
        return if (buf.size().toLong() == size) {
            store.sessions.remove(session)
            ChunkResult.Done(with(store) { RemoteFile(put(name, buf.toByteArray())) })
        } else ChunkResult.Progress(buf.size().toLong())
    }

    override suspend fun queryUpload(session: String, total: Long): ChunkResult {
        val s = store.sessions[session] ?: return ChunkResult.SessionLost
        return ChunkResult.Progress(s.third.size().toLong())
    }
}
