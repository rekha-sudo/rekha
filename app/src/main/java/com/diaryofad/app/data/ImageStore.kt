package com.diaryofad.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID

class ImageStore(
    private val context: Context,
    private val db: AppDatabase,
    private val settings: SettingsStore,
    root: File = context.filesDir,
) {
    val mediaDir = File(root, "media").apply { mkdirs() }
    val previewDir = File(root, "previews").apply { mkdirs() }

    fun origFile(id: String) = File(mediaDir, "$id.orig")
    fun previewFile(id: String) = File(previewDir, "$id.jpg")

    /** Streams the picked image into private storage while hashing it; never loads it fully into memory. */
    suspend fun import(uri: Uri): MediaEntity = withContext(Dispatchers.IO) {
        val tmp = File(mediaDir, "import-${UUID.randomUUID()}.tmp")
        val md5 = MessageDigest.getInstance("MD5")
        var size = 0L
        val buf = ByteArray(settings.bufferBytes.value)
        context.contentResolver.openInputStream(uri)!!.use { input ->
            FileOutputStream(tmp).use { out ->
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n); md5.update(buf, 0, n); size += n
                }
            }
        }
        val id = md5.digest().joinToString("") { "%02x".format(it) }
        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
        val orig = origFile(id)
        if (orig.exists()) tmp.delete() else tmp.renameTo(orig)

        val (w, h) = buildPreview(orig, previewFile(id), settings.previewPx.value)
        val now = System.currentTimeMillis()
        val existing = db.media().get(id)
        val media = (
            existing ?: MediaEntity(
                id = id, size = size, mime = mime, wPx = w, hPx = h, origPath = null, prevPath = null,
                origRemoteId = null, prevRemoteId = null, needsOrigUpload = true, needsPrevUpload = true,
                uploadSession = null, uploadOffset = 0, pinned = false, lastUsed = now,
            )
            ).copy(
            origPath = orig.absolutePath,
            prevPath = previewFile(id).absolutePath,
            lastUsed = now,
            // A re-import after eviction must not re-upload what Drive already has.
            needsOrigUpload = existing?.let { it.origRemoteId == null } ?: true,
            needsPrevUpload = existing?.let { it.prevRemoteId == null } ?: true,
        )
        db.media().upsert(media)
        media
    }

    /** Writes a downscaled JPEG; returns the displayed (EXIF-corrected) size of the original. */
    fun buildPreview(src: File, dst: File, maxPx: Int): Pair<Int, Int> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(src.path, bounds)
        val orientation = runCatching {
            ExifInterface(src.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val rotate = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        val swap = rotate == 90f || rotate == 270f
        val w0 = if (swap) bounds.outHeight else bounds.outWidth
        val h0 = if (swap) bounds.outWidth else bounds.outHeight
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = BitmapFactory.decodeFile(src.path, opts) ?: return w0 to h0
        val scale = maxPx.toFloat() / maxOf(bmp.width, bmp.height)
        if (scale < 1f || rotate != 0f) {
            val m = Matrix().apply {
                if (scale < 1f) postScale(scale, scale)
                if (rotate != 0f) postRotate(rotate)
            }
            val t = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            if (t !== bmp) bmp.recycle()
            bmp = t
        }
        dst.parentFile?.mkdirs()
        val tmp = File(dst.path + ".tmp")
        FileOutputStream(tmp).use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        tmp.renameTo(dst)
        bmp.recycle()
        return w0 to h0
    }

    /** Rebuilds a missing preview from a local original (e.g. after a cache clear). */
    suspend fun ensurePreview(id: String) = withContext(Dispatchers.IO) {
        val m = db.media().get(id) ?: return@withContext
        if (m.prevPath != null && File(m.prevPath).exists()) return@withContext
        val o = origFile(id)
        if (o.exists()) {
            buildPreview(o, previewFile(id), settings.previewPx.value)
            db.media().upsert(m.copy(prevPath = previewFile(id).absolutePath))
        }
    }

    fun cacheBytes(): Long = previewDir.listFiles()?.sumOf { it.length() } ?: 0L
    fun originalsBytes(): Long =
        mediaDir.listFiles()?.filter { it.name.endsWith(".orig") }?.sumOf { it.length() } ?: 0L

    /**
     * Evicts only replaceable data: previews already uploaded, oldest first. Unsynced originals,
     * queued upload sources and pinned media are never touched.
     */
    suspend fun trimPreviewCache() = withContext(Dispatchers.IO) {
        val cap = settings.previewCacheMib.value.toLong() shl 20
        var total = cacheBytes()
        if (total <= cap) return@withContext
        for (m in db.media().evictablePreviews()) {
            if (total <= cap) break
            val f = previewFile(m.id)
            val len = f.length()
            if (f.delete()) {
                total -= len
                db.media().upsert(m.copy(prevPath = null))
            }
        }
    }

    suspend fun clearPreviewCache() = withContext(Dispatchers.IO) {
        for (m in db.media().evictablePreviews()) {
            if (previewFile(m.id).delete()) db.media().upsert(m.copy(prevPath = null))
        }
    }

    /** Drops synced, unpinned originals (oldest first) beyond the limit. */
    suspend fun trimOriginals(limitBytes: Long) = withContext(Dispatchers.IO) {
        if (settings.keepOriginals.value) return@withContext
        var total = db.media().originalsBytes()
        for (m in db.media().evictableOriginals()) {
            if (total <= limitBytes) break
            if (origFile(m.id).delete()) {
                total -= m.size
                db.media().upsert(m.copy(origPath = null))
            }
        }
    }
}
