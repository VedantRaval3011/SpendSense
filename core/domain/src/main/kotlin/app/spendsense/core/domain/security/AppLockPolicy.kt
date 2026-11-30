package app.spendsense.core.domain.security

/**
 * When the app lock engages. Pure logic, driven by the activity's start/stop and the settings.
 *
 * - Cold start with the lock on: locked.
 * - Back from the background after at least the timeout: locked.
 * - Leaving on purpose for a system screen the app itself opened (the phone's PIN screen during
 *   unlock, the file picker, notification settings) doesn't count as leaving.
 * - Turning the lock off unlocks; turning it on doesn't lock the user out of the screen they're on.
 */
class AppLockPolicy(private val now: () -> Long) {

    var locked: Boolean = false
        private set

    private var enabled = false
    private var timeoutMillis = 0L
    private var backgroundedAt: Long? = null
    private var purposefulLeaveUntil: Long? = null

    fun onSettings(lockEnabled: Boolean, timeoutSeconds: Int, coldStart: Boolean) {
        val wasEnabled = enabled
        enabled = lockEnabled
        timeoutMillis = timeoutSeconds.coerceAtLeast(0) * 1_000L
        when {
            !lockEnabled -> locked = false
            coldStart && !wasEnabled -> locked = true
        }
    }

    /** The app is about to open a system screen; the next trip to the background is expected. */
    fun leavingOnPurpose() {
        purposefulLeaveUntil = now() + PURPOSEFUL_WINDOW_MILLIS
    }

    /** The system screen didn't take the app to the background after all (fingerprint dialog). */
    fun cancelLeavingOnPurpose() {
        purposefulLeaveUntil = null
    }

    fun onBackground() {
        val purposeful = purposefulLeaveUntil?.let { now() <= it } == true
        purposefulLeaveUntil = null
        backgroundedAt = if (purposeful) null else now()
    }

    fun onForeground() {
        val at = backgroundedAt ?: return
        backgroundedAt = null
        if (enabled && now() - at >= timeoutMillis) locked = true
    }

    fun unlocked() {
        locked = false
    }

    private companion object {
        /** A system screen opened by the app must be left for within this time to be excused. */
        const val PURPOSEFUL_WINDOW_MILLIS = 15 * 60 * 1_000L
    }
}
