package com.diaryofad.app.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID

/** Astra Sync starting points. They are tuning knobs, not measured limits. */
object Astra {
    const val CHUNK_BYTES = 1 shl 20
    const val BUFFER_BYTES = 64 shl 10
    const val PREVIEW_PX = 256
    const val PREVIEW_CACHE_MIB = 32
    const val DRIVE_CHUNK_GRANULARITY = 256 shl 10
    const val BATCH_OPS = 200
}

class SettingsStore(context: Context, prefsName: String = "diary_settings") {
    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    val deviceId: String = prefs.getString("deviceId", null) ?: UUID.randomUUID().toString().also {
        prefs.edit { putString("deviceId", it) }
    }

    private fun intFlow(key: String, def: Int) = MutableStateFlow(prefs.getInt(key, def))
    private fun boolFlow(key: String, def: Boolean) = MutableStateFlow(prefs.getBoolean(key, def))

    private val _chunk = intFlow("chunk", Astra.CHUNK_BYTES)
    private val _buffer = intFlow("buffer", Astra.BUFFER_BYTES)
    private val _previewPx = intFlow("previewPx", Astra.PREVIEW_PX)
    private val _cacheMib = intFlow("cacheMib", Astra.PREVIEW_CACHE_MIB)
    private val _mobile = boolFlow("mobile", false)
    private val _keepOriginals = boolFlow("keepOriginals", false)
    private val _theme = intFlow("themeMode", 0)

    val chunkBytes: StateFlow<Int> = _chunk
    val bufferBytes: StateFlow<Int> = _buffer
    val previewPx: StateFlow<Int> = _previewPx
    val previewCacheMib: StateFlow<Int> = _cacheMib
    val allowMobileData: StateFlow<Boolean> = _mobile
    val keepOriginals: StateFlow<Boolean> = _keepOriginals

    /** 0 = Omnitrix dark (default), 1 = light, 2 = follow system. */
    val themeMode: StateFlow<Int> = _theme
    fun setThemeMode(v: Int) { prefs.edit { putInt("themeMode", v) }; _theme.value = v }

    fun setChunkBytes(v: Int) {
        // Drive requires resumable chunks to be multiples of 256 KiB.
        val fixed = (v / Astra.DRIVE_CHUNK_GRANULARITY).coerceAtLeast(1) * Astra.DRIVE_CHUNK_GRANULARITY
        prefs.edit { putInt("chunk", fixed) }; _chunk.value = fixed
    }
    fun setBufferBytes(v: Int) { prefs.edit { putInt("buffer", v) }; _buffer.value = v }
    fun setPreviewPx(v: Int) { prefs.edit { putInt("previewPx", v) }; _previewPx.value = v }
    fun setPreviewCacheMib(v: Int) { prefs.edit { putInt("cacheMib", v) }; _cacheMib.value = v }
    fun setAllowMobileData(v: Boolean) { prefs.edit { putBoolean("mobile", v) }; _mobile.value = v }
    fun setKeepOriginals(v: Boolean) { prefs.edit { putBoolean("keepOriginals", v) }; _keepOriginals.value = v }

    var signedIn: Boolean
        get() = prefs.getBoolean("signedIn", false)
        set(v) = prefs.edit { putBoolean("signedIn", v) }
}
