package com.diaryofad.app.sync

import java.io.File
import java.io.IOException
import java.io.OutputStream

data class RemoteFile(val id: String, val name: String, val size: Long, val md5: String?)

data class ChangePage(
    val files: List<RemoteFile>,
    val removedIds: List<String>,
    val nextToken: String?,
    val newStartToken: String?,
)

sealed interface ChunkResult {
    data class Progress(val confirmedOffset: Long) : ChunkResult
    data class Done(val file: RemoteFile) : ChunkResult
    data object SessionLost : ChunkResult
}

class DriveException(val code: Int, message: String) : IOException("Drive $code: $message") {
    val isAuth get() = code == 401 || code == 403
}

class NeedsSignInException : IOException("Google sign-in required")

/** Narrow view of Drive's appDataFolder so the sync engine can be tested against a fake. */
interface DriveApi {
    suspend fun userEmail(): String
    suspend fun startPageToken(): String
    suspend fun changes(token: String): ChangePage
    suspend fun listAll(pageToken: String?): Pair<List<RemoteFile>, String?>
    suspend fun findByName(name: String): RemoteFile?
    suspend fun createSmall(name: String, mime: String, bytes: ByteArray): RemoteFile
    suspend fun downloadBytes(fileId: String): ByteArray

    /** Streams from [offset] into [sink] so interrupted downloads can resume. */
    suspend fun download(fileId: String, offset: Long, sink: OutputStream, bufferSize: Int)

    suspend fun startResumable(name: String, mime: String, size: Long): String
    suspend fun uploadChunk(session: String, source: File, offset: Long, length: Int, total: Long, bufferSize: Int): ChunkResult
    suspend fun queryUpload(session: String, total: Long): ChunkResult
}
