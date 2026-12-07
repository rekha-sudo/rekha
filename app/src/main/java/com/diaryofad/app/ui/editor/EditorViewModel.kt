package com.diaryofad.app.ui

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.diaryofad.app.AppContainer
import com.diaryofad.app.data.ImageEntity
import com.diaryofad.app.data.MediaEntity
import com.diaryofad.app.data.NoteEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import androidx.compose.runtime.snapshotFlow
import java.io.File

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class EditorViewModel(private val c: AppContainer, val noteId: String) : ViewModel() {
    var text by mutableStateOf(TextFieldValue(""))
    var loaded by mutableStateOf(false)
    var importing by mutableStateOf(false)

    val note: StateFlow<NoteEntity?> = c.repo.observeNote(noteId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val images: StateFlow<List<ImageEntity>> = c.repo.observeImages(noteId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val media: StateFlow<Map<String, MediaEntity>> = images
        .flatMapLatest { list -> c.db.media().observeIn(list.map { it.mediaId }.distinct()) }
        .map { list -> list.associateBy { it.id } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val inFlight = HashSet<String>()

    init {
        viewModelScope.launch {
            val n = c.repo.note(noteId)
            if (n != null && !n.deleted) text = TextFieldValue(n.body, TextRange(n.body.length))
            loaded = true
            snapshotFlow { text.text }.debounce(450).collect { persist(it) }
        }
    }

    private suspend fun persist(t: String) {
        if (!loaded) return
        if (c.repo.note(noteId) == null && t.isBlank()) return
        c.repo.saveBody(noteId, t)
    }

    /** Runs in the app scope so a quick back-press never loses the last keystrokes. */
    fun finish() {
        val t = text.text
        c.scope.launch {
            persist(t)
            if (c.repo.isEmpty(noteId)) c.repo.deleteNote(noteId)
        }
    }

    fun flush() {
        val t = text.text
        c.scope.launch { persist(t) }
    }

    fun deleteNote() = c.scope.launch { c.repo.deleteNote(noteId) }
    fun setReminder(at: Long?) = c.scope.launch { c.repo.setReminder(noteId, at) }
    val canExactAlarms get() = c.reminders.canScheduleExact

    fun addImages(uris: List<Uri>, viewportTopDp: Float) {
        viewModelScope.launch {
            importing = true
            try {
                c.repo.ensureNote(noteId)
                uris.forEachIndexed { i, uri ->
                    val m = runCatching { c.images.import(uri) }.getOrNull() ?: return@forEachIndexed
                    val n = images.value.size + i
                    c.repo.addImage(noteId, m.id, 0.1f + (n % 4) * 0.05f, viewportTopDp + 24f + (n % 5) * 18f, 0.5f)
                }
            } finally {
                importing = false
            }
        }
    }

    fun commitLayout(id: String, x: Float, y: Float, w: Float, rotation: Float) {
        c.scope.launch { c.repo.updateLayout(id, x, y, w, rotation); c.repo.bringToFront(id) }
    }

    fun bringToFront(id: String) = c.scope.launch { c.repo.bringToFront(id) }
    fun deleteImage(id: String) = c.scope.launch { c.repo.deleteImage(id) }

    /** Fetch missing pictures on demand: previews for everything shown, the original once selected. */
    fun ensureMedia(m: MediaEntity, wantOriginal: Boolean) {
        val key = m.id + if (wantOriginal) ":o" else ":p"
        val needOrig = wantOriginal && (m.origPath == null || !File(m.origPath).exists())
        val needPrev = m.prevPath == null || !File(m.prevPath).exists()
        if (!needOrig && !needPrev) { c.scope.launch { c.db.media().touch(m.id, System.currentTimeMillis()) }; return }
        if (!inFlight.add(key)) return
        c.scope.launch(Dispatchers.IO) {
            try {
                if (needPrev) {
                    c.images.ensurePreview(m.id)
                    if (c.settings.signedIn) runCatching { c.engine.downloadPreview(m.id) }
                }
                if (needOrig && c.settings.signedIn) runCatching { c.engine.downloadOriginal(m.id) }
            } finally {
                inFlight.remove(key)
            }
        }
    }
}
