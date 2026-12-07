package com.diaryofad.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.diaryofad.app.data.AppDatabase
import com.diaryofad.app.data.ImageStore
import com.diaryofad.app.data.MediaEntity
import com.diaryofad.app.data.NoteRepository
import com.diaryofad.app.data.ReminderHook
import com.diaryofad.app.data.SettingsStore
import com.diaryofad.app.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SyncEngineTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val tick = AtomicLong(1_000_000)
    private val dbs = ArrayList<AppDatabase>()

    inner class Device(val name: String, store: FakeDriveStore, email: String = "me@example.com") {
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build().also { dbs += it }
        val settings = SettingsStore(ctx, "prefs-$name-${System.nanoTime()}")
        val repo = NoteRepository(db, settings) { tick.incrementAndGet() }
        val root = File(ctx.cacheDir, "dev-$name-${System.nanoTime()}").apply { mkdirs() }
        val images = ImageStore(ctx, db, settings, root)
        val drive = FakeDriveApi(store, email)
        val engine = SyncEngine(repo, db, drive, images, settings) { tick.incrementAndGet() }
        val scheduled = HashMap<String, Long>()

        init {
            repo.reminders = object : ReminderHook {
                override fun schedule(noteId: String, title: String, at: Long) { scheduled[noteId] = at }
                override fun cancel(noteId: String) { scheduled.remove(noteId) }
            }
        }

        fun sync() = runBlocking { engine.syncMetadata() }
        fun note(id: String) = runBlocking { db.notes().get(id) }
    }

    @Before fun setUp() { tick.set(1_000_000) }
    @After fun tearDown() { dbs.forEach { it.close() } }

    @Test fun offlineSaveThenSyncReachesSecondDevice() = runBlocking {
        val store = FakeDriveStore()
        val a = Device("a", store); val b = Device("b", store)
        a.repo.saveBody("n1", "Groceries\nmilk, eggs")
        // Saved locally and queued before any network call.
        assertEquals(1, a.db.sync().outboxSize())
        assertEquals("Groceries", a.note("n1")!!.title)
        a.sync(); b.sync()
        assertEquals(0, a.db.sync().outboxSize())
        val got = b.note("n1")!!
        assertEquals("Groceries\nmilk, eggs", got.body)
        assertEquals("milk, eggs", got.preview)
    }

    @Test fun independentFieldEditsMergeAndDevicesConverge() = runBlocking {
        val store = FakeDriveStore()
        val a = Device("a", store); val b = Device("b", store)
        a.repo.saveBody("n1", "v1"); a.sync(); b.sync()
        // Concurrent offline edits: A changes the text, B sets a reminder.
        a.repo.saveBody("n1", "v2 from A")
        b.repo.setReminder("n1", 9_999_999_999_000L)
        a.sync(); b.sync(); a.sync()
        for (d in listOf(a, b)) {
            val n = d.note("n1")!!
            assertEquals("v2 from A", n.body)
            assertEquals(9_999_999_999_000L, n.reminderAt)
        }
        // The reminder also gets scheduled on the other phone.
        assertEquals(9_999_999_999_000L, a.scheduled["n1"])
    }

    @Test fun conflictingTextEditsPickTheSameWinnerEverywhere() = runBlocking {
        val store = FakeDriveStore()
        val a = Device("a", store); val b = Device("b", store)
        a.repo.saveBody("n1", "base"); a.sync(); b.sync()
        a.repo.saveBody("n1", "A wins?")
        b.repo.saveBody("n1", "B later")
        a.sync(); b.sync(); a.sync(); b.sync()
        assertEquals(a.note("n1")!!.body, b.note("n1")!!.body)
        assertEquals("B later", a.note("n1")!!.body)
    }

    @Test fun deleteIsKeptUnlessAnEditIsNewer() = runBlocking {
        val store = FakeDriveStore()
        val a = Device("a", store); val b = Device("b", store)
        a.repo.saveBody("keep", "x"); a.repo.saveBody("gone", "y"); a.sync(); b.sync()
        // Delete is newer than B's last edit: it wins everywhere.
        b.repo.saveBody("gone", "y edited"); a.repo.deleteNote("gone")
        // Edit is newer than the delete: note is revived on both.
        a.repo.deleteNote("keep"); b.repo.saveBody("keep", "x revived")
        a.sync(); b.sync(); a.sync(); b.sync()
        assertTrue(a.note("gone")!!.deleted); assertTrue(b.note("gone")!!.deleted)
        assertFalse(a.note("keep")!!.deleted); assertFalse(b.note("keep")!!.deleted)
        assertEquals("x revived", a.note("keep")!!.body)
    }

    @Test fun replayingBatchesIsDuplicateFree() = runBlocking {
        val store = FakeDriveStore()
        val a = Device("a", store); val b = Device("b", store)
        a.repo.saveBody("n1", "hello"); a.sync(); b.sync()
        val files = store.createdCount
        // Nothing changed: more syncs must neither upload nor change anything.
        a.sync(); b.sync(); a.sync()
        assertEquals(files, store.createdCount)
        // Force B to forget its change cursor and inbox: a full replay must be harmless.
        b.db.sync().deleteKv("pageToken"); b.db.sync().clearInbox()
        val before = b.note("n1")
        b.sync()
        assertEquals(before, b.note("n1"))
        // And a crash after upload but before bookkeeping must not duplicate the batch file.
        a.repo.saveBody("n2", "second")
        a.sync()
        val names = store.files.values.map { it.name }
        assertEquals(names.size, names.toSet().size)
    }

    @Test fun freshDeviceRestoresEverything() = runBlocking {
        val store = FakeDriveStore()
        val a = Device("a", store)
        repeat(30) { a.repo.saveBody("n$it", "note $it") }
        a.sync()
        val fresh = Device("fresh", store)
        fresh.sync()
        assertEquals(30, fresh.db.notes().allIds().size)
        assertEquals("note 17", fresh.note("n17")!!.body)
    }

    @Test fun interruptedOriginalUploadResumesFromConfirmedOffset() = runBlocking {
        val store = FakeDriveStore()
        val a = Device("a", store)
        val bytes = ByteArray(3 * 1024 * 1024 + 123) { (it * 31).toByte() }
        val id = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
        val orig = a.images.origFile(id).also { it.writeBytes(bytes) }
        a.db.media().upsert(
            MediaEntity(id, bytes.size.toLong(), "image/jpeg", 100, 80, orig.path, null, null, null, true, false, null, 0, false, 0),
        )
        store.failAfterChunks = 2 // two chunks land, the third drops
        runCatching { a.engine.uploadOriginals() }
        assertEquals(listOf(0L, 1048576L), store.chunkOffsets)
        assertNotNull(a.db.media().get(id)!!.uploadSession)
        a.engine.uploadOriginals()
        // Resumed at 2 MiB instead of restarting from zero.
        assertEquals(listOf(0L, 1048576L, 2097152L, 3145728L), store.chunkOffsets)
        val m = a.db.media().get(id)!!
        assertFalse(m.needsOrigUpload); assertNotNull(m.origRemoteId); assertNull(m.uploadSession)
        assertTrue(store.files.values.any { it.name == "m_${id}_o" && it.bytes.contentEquals(bytes) })
    }

    @Test fun pictureTravelsPreviewFirstThenOriginalOnDemandWithHashCheck() = runBlocking {
        val store = FakeDriveStore()
        val a = Device("a", store); val b = Device("b", store)
        val bytes = ByteArray(300_000) { (it % 251).toByte() }
        val id = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
        val orig = a.images.origFile(id).also { it.writeBytes(bytes) }
        val prev = a.images.previewFile(id).also { it.writeBytes(ByteArray(2000) { 7 }) }
        a.db.media().upsert(
            MediaEntity(id, bytes.size.toLong(), "image/jpeg", 640, 480, orig.path, prev.path, null, null, true, true, null, 0, false, 0),
        )
        a.repo.saveBody("n1", "with picture")
        a.repo.addImage("n1", id, 0.1f, 40f, 0.5f)
        a.sync(); a.engine.uploadOriginals(); b.sync()
        val onB = b.db.media().get(id)!!
        assertNotNull("preview arrives with metadata sync", onB.prevPath)
        assertNull("original is not auto-downloaded", onB.origPath)
        assertEquals(1, b.note("n1")!!.imageCount)
        assertTrue(b.engine.downloadOriginal(id))
        assertTrue(b.images.origFile(id).readBytes().contentEquals(bytes))
        // A corrupted remote original is rejected rather than marked available.
        val bad = Device("bad", store)
        bad.sync()
        store.files.values.first { it.name == "m_${id}_o" }.let { e ->
            store.files[e.id] = FakeDriveStore.Entry(e.id, e.name, ByteArray(bytes.size) { 1 })
        }
        val failed = runCatching { bad.engine.downloadOriginal(id) }
        assertTrue(failed.isFailure)
        assertNull(bad.db.media().get(id)!!.origPath)
    }

    @Test fun switchingAccountsIsolatesStateAndReuploadsToTheNewAccount() = runBlocking {
        val store1 = FakeDriveStore(); val store2 = FakeDriveStore()
        val a = Device("a", store1, "one@example.com")
        a.repo.saveBody("n1", "mine"); a.sync()
        assertEquals(1, store1.files.values.count { it.name.startsWith("b_") })
        // Same phone, different Google account (new empty Drive).
        val api2 = FakeDriveApi(store2, "two@example.com")
        val engine2 = SyncEngine(a.repo, a.db, api2, a.images, a.settings) { tick.incrementAndGet() }
        engine2.syncMetadata()
        assertEquals("two@example.com", a.db.sync().kv("account"))
        val other = Device("other", store2, "two@example.com")
        other.sync()
        assertEquals("mine", other.note("n1")!!.body)
        // Account 1's folder was left untouched by the switch.
        assertEquals(1, store1.files.values.count { it.name.startsWith("b_") })
    }
}
