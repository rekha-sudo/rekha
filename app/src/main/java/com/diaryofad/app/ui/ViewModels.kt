package com.diaryofad.app.ui

import android.app.PendingIntent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.diaryofad.app.AppContainer
import com.diaryofad.app.data.Astra
import com.diaryofad.app.data.NoteCard
import com.diaryofad.app.sync.SyncStatus
import com.diaryofad.app.sync.TokenResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

inline fun <reified T : ViewModel> factory(crossinline make: () -> T) = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <V : ViewModel> create(modelClass: Class<V>): V = make() as V
}

private fun startOfToday(): Long = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

class HomeViewModel(private val c: AppContainer) : ViewModel() {
    var query by mutableStateOf("")
        private set
    private val queryFlow = MutableStateFlow("")

    /** Re-emits at local midnight so cards move from Today to Earlier without a restart. */
    private val todayStart: Flow<Long> = flow {
        while (true) {
            emit(startOfToday())
            val next = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            delay((next - System.currentTimeMillis()).coerceAtLeast(1_000) + 500)
        }
    }.distinctUntilChanged()

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    private val args = combine(todayStart, queryFlow.debounce(150)) { s, q -> s to q.trim().replace("%", "").replace("_", "") }

    @OptIn(ExperimentalCoroutinesApi::class)
    val today: StateFlow<List<NoteCard>> = args
        .flatMapLatest { (s, q) -> c.repo.today(s, q) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val earlier: Flow<PagingData<NoteCard>> = args
        .flatMapLatest { (s, q) -> c.repo.earlier(s, q) }
        .cachedIn(viewModelScope)

    val status: StateFlow<SyncStatus> = c.engine.status
    val signedIn get() = c.settings.signedIn

    fun updateQuery(q: String) { query = q; queryFlow.value = q }

    fun delete(id: String) = c.scope.launch { c.repo.deleteNote(id) }
    fun restore(id: String) = c.scope.launch { c.repo.restoreNote(id) }
    fun setReminder(id: String, at: Long?) = c.scope.launch { c.repo.setReminder(id, at) }
    fun newNoteId() = c.repo.newId()
    val canExactAlarms get() = c.reminders.canScheduleExact
}

class AppViewModel(private val c: AppContainer) : ViewModel() {
    private val _signedIn = MutableStateFlow(c.settings.signedIn)
    val signedIn: StateFlow<Boolean> = _signedIn
    val consentRequests: SharedFlow<PendingIntent> = MutableSharedFlow<PendingIntent>(extraBufferCapacity = 1)
    private val consent get() = consentRequests as MutableSharedFlow<PendingIntent>
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

    val account: StateFlow<String?> = c.db.sync().observeKv("account")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val lastSyncAt: StateFlow<Long?> = c.db.sync().observeKv("lastSyncAt").map { it?.toLongOrNull() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val pendingChanges: StateFlow<Int> =
        combine(c.db.sync().outboxCount(), c.db.media().pendingUploadCount()) { a, b -> a + b }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    val status: StateFlow<SyncStatus> = c.engine.status
    val settings = c.settings
    val lock = c.lock

    /** True once the master password was entered on this visit to Settings; resets on leaving. */
    var lockSettingsOpen by mutableStateOf(false)
    var sessionMaster: String? = null

    fun relockSettings() { lockSettingsOpen = false; sessionMaster = null }

    suspend fun lockCall(block: () -> com.diaryofad.app.data.AppLock.Result) =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { block() }

    fun skipRelockOnce() { c.skipRelockOnce = true }

    val packageName: String = "com.diaryofad.app"
    val sha1: String? get() = c.auth.signingSha1()
    val canExactAlarms get() = c.reminders.canScheduleExact

    fun signIn() {
        viewModelScope.launch {
            when (val r = c.auth.authorize()) {
                is TokenResult.Token -> completeSignIn()
                is TokenResult.NeedsConsent -> consent.emit(r.pendingIntent)
                is TokenResult.Failure -> _messages.emit(
                    "Google sign-in failed: ${r.error.message ?: "unknown error"}. Check the OAuth client in Google Cloud (package name + SHA-1).",
                )
            }
        }
    }

    fun onConsentResult(data: android.content.Intent?) {
        if (c.auth.tokenFromIntent(data) != null) completeSignIn()
        else viewModelScope.launch { _messages.emit("Sign-in was cancelled") }
    }

    private fun completeSignIn() {
        c.settings.signedIn = true
        _signedIn.value = true
        c.scheduler.schedulePeriodic()
        c.scheduler.syncNow()
    }

    fun signOut() {
        c.settings.signedIn = false
        _signedIn.value = false
        c.scheduler.cancelAll()
    }

    fun syncNow() = c.scheduler.syncNow()

    // ---- Astra settings
    fun setChunk(v: Int) { c.settings.setChunkBytes(v) }
    fun setBuffer(v: Int) { c.settings.setBufferBytes(v) }
    fun setPreviewPx(v: Int) { c.settings.setPreviewPx(v) }
    fun setCacheMib(v: Int) { c.settings.setPreviewCacheMib(v); viewModelScope.launch { c.images.trimPreviewCache() } }
    fun setMobile(v: Boolean) {
        c.settings.setAllowMobileData(v)
        if (_signedIn.value) c.scheduler.requestMedia(androidx.work.ExistingWorkPolicy.REPLACE)
    }
    fun setKeepOriginals(v: Boolean) {
        c.settings.setKeepOriginals(v)
        viewModelScope.launch { c.db.media().pinAll(v) }
    }
    fun resetAstraDefaults() {
        c.settings.setChunkBytes(Astra.CHUNK_BYTES); c.settings.setBufferBytes(Astra.BUFFER_BYTES)
        c.settings.setPreviewPx(Astra.PREVIEW_PX); c.settings.setPreviewCacheMib(Astra.PREVIEW_CACHE_MIB)
        c.settings.setAllowMobileData(false)
    }

    val previewBytes = MutableStateFlow(0L)
    val originalBytes = MutableStateFlow(0L)
    fun refreshStorage() = viewModelScope.launch {
        previewBytes.value = c.images.cacheBytes(); originalBytes.value = c.images.originalsBytes()
    }
    fun clearPreviewCache() = viewModelScope.launch { c.images.clearPreviewCache(); refreshStorage() }
}

