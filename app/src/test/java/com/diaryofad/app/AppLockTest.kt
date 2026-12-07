package com.diaryofad.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.diaryofad.app.data.AppLock
import com.diaryofad.app.data.AppLock.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AppLockTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private var now = 1_000_000L

    private fun lock(): AppLock {
        ctx.getSharedPreferences("diary_lock", Context.MODE_PRIVATE).edit().clear().commit()
        return AppLock(ctx) { now }
    }

    @Test fun masterGuardsEnableDisableAndReset() {
        val l = lock()
        assertEquals(Result.NotSet, l.enable("whatever", "1234"))
        assertEquals(Result.TooShort, l.createMaster("abc"))
        assertEquals(Result.Ok, l.createMaster("master-pw"))
        // The master password is set once and cannot be overwritten.
        assertEquals(Result.NotSet, l.createMaster("other-pw"))

        assertTrue(l.enable("wrong-pw", "1234") is Result.Wrong)
        assertFalse(l.enabled.value)
        assertEquals(Result.TooShort, l.enable("master-pw", "12"))
        assertEquals(Result.Ok, l.enable("master-pw", "1234"))
        assertTrue(l.enabled.value)

        assertEquals(Result.Ok, l.unlock("1234"))
        assertTrue(l.unlock("0000") is Result.Wrong)

        // App password can only be reset with the master password.
        assertTrue(l.resetAppPassword("1234", "9999") is Result.Wrong)
        assertEquals(Result.Ok, l.resetAppPassword("master-pw", "9999"))
        assertTrue(l.unlock("1234") is Result.Wrong)
        assertEquals(Result.Ok, l.unlock("9999"))

        assertTrue(l.disable("9999") is Result.Wrong)
        assertTrue(l.enabled.value)
        assertEquals(Result.Ok, l.disable("master-pw"))
        assertFalse(l.enabled.value)
    }

    @Test fun repeatedWrongGuessesLockOutThenRecover() {
        val l = lock()
        l.createMaster("master-pw"); l.enable("master-pw", "1234")
        repeat(4) { assertTrue(l.unlock("bad") is Result.Wrong) }
        assertTrue(l.unlock("bad") is Result.LockedOut)
        // Even the right password is refused during the lockout.
        assertTrue(l.unlock("1234") is Result.LockedOut)
        now += 31_000
        assertEquals(Result.Ok, l.unlock("1234"))
    }

    @Test fun stateSurvivesRestart() {
        val l = lock()
        l.createMaster("master-pw"); l.enable("master-pw", "1234")
        val again = AppLock(ctx) { now }
        assertTrue(again.enabled.value)
        assertEquals(Result.Ok, again.unlock("1234"))
    }
}
