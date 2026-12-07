package com.diaryofad.app.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class GoogleDriveApi(private val auth: AuthManager) : DriveApi {
    private val api = "https://www.googleapis.com/drive/v3"
    private val upload = "https://www.googleapis.com/upload/drive/v3"
    private val fileFields = "id,name,size,md5Checksum"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Opens, runs [block], retries transient errors and refreshes the token once on 401. */
    private suspend fun <T> call(
        method: String,
        url: String,
        configure: (HttpURLConnection) -> Unit = {},
        block: (HttpURLConnection) -> T,
    ): T = withContext(Dispatchers.IO) {
        var attempt = 0
        var refreshed = false
        while (true) {
            val token = auth.accessToken()
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 20_000
                readTimeout = 60_000
                setRequestProperty("Authorization", "Bearer $token")
            }
            try {
                configure(conn)
                return@withContext block(conn)
            } catch (e: DriveException) {
                when {
                    e.code == 401 && !refreshed -> { refreshed = true; auth.invalidate(token) }
                    (e.code == 429 || e.code >= 500) && attempt < 3 -> { attempt++; delay(500L shl attempt) }
                    else -> throw e
                }
            } catch (e: java.io.IOException) {
                if (e is NeedsSignInException || attempt >= 3) throw e
                attempt++; delay(500L shl attempt)
            } finally {
                conn.disconnect()
            }
        }
        @Suppress("UNREACHABLE_CODE") error("unreachable")
    }

    private fun HttpURLConnection.requireOk(vararg ok: Int): Int {
        val c = responseCode
        if (c in ok || (ok.isEmpty() && c in 200..299)) return c
        val msg = runCatching { errorStream?.bufferedReader()?.readText() }.getOrNull().orEmpty().take(300)
        throw DriveException(c, msg)
    }

    private fun HttpURLConnection.json(): JSONObject = JSONObject(inputStream.bufferedReader().use { it.readText() })

    private fun JSONObject.toFile() = RemoteFile(
        id = getString("id"), name = optString("name"), size = optString("size", "0").toLongOrNull() ?: 0L,
        md5 = optString("md5Checksum").ifEmpty { null },
    )

    override suspend fun userEmail(): String =
        call("GET", "$api/about?fields=user(emailAddress)") { it.requireOk(); it.json().getJSONObject("user").getString("emailAddress") }

    override suspend fun startPageToken(): String =
        call("GET", "$api/changes/startPageToken?spaces=appDataFolder") { it.requireOk(); it.json().getString("startPageToken") }

    override suspend fun changes(token: String): ChangePage {
        val f = enc("nextPageToken,newStartPageToken,changes(fileId,removed,file($fileFields))")
        return call("GET", "$api/changes?pageToken=${enc(token)}&spaces=appDataFolder&pageSize=1000&includeRemoved=true&fields=$f") { c ->
            c.requireOk()
            val j = c.json()
            val files = ArrayList<RemoteFile>()
            val removed = ArrayList<String>()
            val arr = j.optJSONArray("changes")
            if (arr != null) for (i in 0 until arr.length()) {
                val ch = arr.getJSONObject(i)
                val file = ch.optJSONObject("file")
                if (ch.optBoolean("removed") || file == null) removed += ch.getString("fileId") else files += file.toFile()
            }
            ChangePage(files, removed, j.optString("nextPageToken").ifEmpty { null }, j.optString("newStartPageToken").ifEmpty { null })
        }
    }

    override suspend fun listAll(pageToken: String?): Pair<List<RemoteFile>, String?> {
        val f = enc("nextPageToken,files($fileFields)")
        val tok = pageToken?.let { "&pageToken=${enc(it)}" }.orEmpty()
        return call("GET", "$api/files?spaces=appDataFolder&pageSize=1000&fields=$f$tok") { c ->
            c.requireOk()
            val j = c.json()
            val arr = j.optJSONArray("files")
            val files = (0 until (arr?.length() ?: 0)).map { arr!!.getJSONObject(it).toFile() }
            files to j.optString("nextPageToken").ifEmpty { null }
        }
    }

    override suspend fun findByName(name: String): RemoteFile? {
        val q = enc("name = '${name.replace("'", "\\'")}' and trashed = false")
        return call("GET", "$api/files?spaces=appDataFolder&q=$q&fields=${enc("files($fileFields)")}") { c ->
            c.requireOk()
            c.json().optJSONArray("files")?.takeIf { it.length() > 0 }?.getJSONObject(0)?.toFile()
        }
    }

    override suspend fun createSmall(name: String, mime: String, bytes: ByteArray): RemoteFile {
        val boundary = "diary${System.nanoTime()}"
        val meta = JSONObject().put("name", name).put("parents", org.json.JSONArray().put("appDataFolder")).toString()
        val body = ByteArrayOutputStream().apply {
            write("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n".toByteArray())
            write("--$boundary\r\nContent-Type: $mime\r\n\r\n".toByteArray())
            write(bytes)
            write("\r\n--$boundary--".toByteArray())
        }.toByteArray()
        return call(
            "POST", "$upload/files?uploadType=multipart&fields=$fileFields",
            configure = {
                it.doOutput = true
                it.setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
                it.setFixedLengthStreamingMode(body.size)
            },
        ) { c ->
            c.outputStream.use { it.write(body) }
            c.requireOk(); c.json().toFile()
        }
    }

    override suspend fun downloadBytes(fileId: String): ByteArray =
        call("GET", "$api/files/$fileId?alt=media") { c -> c.requireOk(); c.inputStream.use { it.readBytes() } }

    override suspend fun download(fileId: String, offset: Long, sink: OutputStream, bufferSize: Int) {
        call(
            "GET", "$api/files/$fileId?alt=media",
            configure = { if (offset > 0) it.setRequestProperty("Range", "bytes=$offset-") },
        ) { c ->
            c.requireOk(200, 206)
            c.inputStream.use { copy(it, sink, bufferSize) }
        }
    }

    private fun copy(input: InputStream, out: OutputStream, size: Int) {
        val buf = ByteArray(size)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
    }

    override suspend fun startResumable(name: String, mime: String, size: Long): String {
        val meta = JSONObject().put("name", name).put("parents", org.json.JSONArray().put("appDataFolder")).toString().toByteArray()
        return call(
            "POST", "$upload/files?uploadType=resumable&fields=$fileFields",
            configure = {
                it.doOutput = true
                it.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                it.setRequestProperty("X-Upload-Content-Type", mime)
                it.setRequestProperty("X-Upload-Content-Length", size.toString())
                it.setFixedLengthStreamingMode(meta.size)
            },
        ) { c ->
            c.outputStream.use { it.write(meta) }
            c.requireOk()
            c.getHeaderField("Location") ?: throw DriveException(500, "No session URI")
        }
    }

    private fun parseProgress(c: HttpURLConnection): ChunkResult {
        val code = c.responseCode
        return when (code) {
            200, 201 -> ChunkResult.Done(c.json().toFile())
            308 -> {
                val range = c.getHeaderField("Range")
                ChunkResult.Progress(range?.substringAfter('-')?.toLongOrNull()?.plus(1) ?: 0L)
            }
            404, 410 -> ChunkResult.SessionLost
            else -> c.requireOk().let { ChunkResult.SessionLost }
        }
    }

    override suspend fun uploadChunk(session: String, source: File, offset: Long, length: Int, total: Long, bufferSize: Int): ChunkResult =
        call(
            "PUT", session,
            configure = {
                it.doOutput = true
                it.setFixedLengthStreamingMode(length)
                it.setRequestProperty("Content-Range", "bytes $offset-${offset + length - 1}/$total")
            },
        ) { c ->
            RandomAccessFile(source, "r").use { raf ->
                raf.seek(offset)
                val buf = ByteArray(bufferSize)
                var left = length
                c.outputStream.use { out ->
                    while (left > 0) {
                        val n = raf.read(buf, 0, minOf(buf.size, left))
                        if (n < 0) throw java.io.IOException("Source shorter than expected")
                        out.write(buf, 0, n); left -= n
                    }
                }
            }
            parseProgress(c)
        }

    override suspend fun queryUpload(session: String, total: Long): ChunkResult =
        call(
            "PUT", session,
            configure = {
                it.doOutput = true
                it.setFixedLengthStreamingMode(0)
                it.setRequestProperty("Content-Range", "bytes */$total")
            },
        ) { c -> c.outputStream.close(); parseProgress(c) }
}
