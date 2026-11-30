package app.spendsense.core.domain.security

import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppLockPolicyTest {
    private var clock = 0L
    private val policy = AppLockPolicy { clock }

    @Test
    fun coldStartWithLockOnIsLocked() {
        policy.onSettings(lockEnabled = true, timeoutSeconds = 0, coldStart = true)
        assertTrue(policy.locked)
        policy.unlocked()
        assertFalse(policy.locked)
    }

    @Test
    fun lockOffNeverLocks() {
        policy.onSettings(false, 0, coldStart = true)
        policy.onBackground(); clock += 3_600_000; policy.onForeground()
        assertFalse(policy.locked)
    }

    @Test
    fun locksAfterTheTimeoutNotBefore() {
        policy.onSettings(true, 60, coldStart = true)
        policy.unlocked()
        policy.onBackground(); clock += 59_000; policy.onForeground()
        assertFalse(policy.locked, "59 s away with a 1 min timeout")
        policy.onBackground(); clock += 60_000; policy.onForeground()
        assertTrue(policy.locked)
    }

    @Test
    fun immediatelyMeansAnyRealTripAway() {
        policy.onSettings(true, 0, coldStart = true)
        policy.unlocked()
        policy.onBackground(); clock += 1; policy.onForeground()
        assertTrue(policy.locked)
    }

    @Test
    fun theAppsOwnSystemScreensDontLock() {
        policy.onSettings(true, 0, coldStart = true)
        policy.unlocked()
        policy.leavingOnPurpose()
        policy.onBackground(); clock += 120_000; policy.onForeground()
        assertFalse(policy.locked, "File picker or the phone's PIN screen")
        policy.onBackground(); clock += 1; policy.onForeground()
        assertTrue(policy.locked, "The excuse covers one trip only")
    }

    @Test
    fun anExcuseExpires() {
        policy.onSettings(true, 0, coldStart = true)
        policy.unlocked()
        policy.leavingOnPurpose()
        clock += 16 * 60_000
        policy.onBackground(); clock += 1; policy.onForeground()
        assertTrue(policy.locked)
    }

    @Test
    fun turningTheLockOnDoesntLockTheCurrentScreenButTurningItOffUnlocks() {
        policy.onSettings(false, 0, coldStart = true)
        policy.onSettings(true, 0, coldStart = false)
        assertFalse(policy.locked)
        policy.onBackground(); clock += 1; policy.onForeground()
        assertTrue(policy.locked)
        policy.onSettings(false, 0, coldStart = false)
        assertFalse(policy.locked)
    }
}
