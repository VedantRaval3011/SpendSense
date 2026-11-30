package app.spendsense.core.ui.security

/**
 * Lets any screen tell the app lock it is about to open a system screen (file picker, settings,
 * the phone's PIN screen), so coming back from it doesn't ask the user to unlock again.
 * The activity connects the real lock on start.
 */
object AppLockBridge {
    @Volatile var onLeavingOnPurpose: () -> Unit = {}
    @Volatile var onStayed: () -> Unit = {}

    fun leavingOnPurpose() = onLeavingOnPurpose()

    /** The system screen closed without the app going to the background. */
    fun stayed() = onStayed()
}
