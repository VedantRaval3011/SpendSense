package app.spendsense.core.ui.security

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Fingerprint or face, falling back to the phone's own PIN, pattern or password. The app keeps
 * no PIN of its own: unlocking SpendSense is exactly as strong as unlocking the phone.
 */
object DeviceAuth {

    /** Weak biometrics or device credential: the combination Android supports on every version we run on. */
    private const val ALLOWED = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    enum class Availability { READY, NO_SCREEN_LOCK, UNAVAILABLE }

    fun availability(context: Context): Availability = when (BiometricManager.from(context).canAuthenticate(ALLOWED)) {
        BiometricManager.BIOMETRIC_SUCCESS -> Availability.READY
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> Availability.NO_SCREEN_LOCK
        else -> Availability.UNAVAILABLE
    }

    sealed interface Result {
        data object Success : Result
        data object Cancelled : Result
        data class Failed(val message: String) : Result
    }

    fun authenticate(activity: FragmentActivity, title: String, subtitle: String? = null, onResult: (Result) -> Unit) {
        // The PIN/pattern screen takes the app to the background; that must not count as leaving.
        AppLockBridge.leavingOnPurpose()
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    AppLockBridge.stayed()
                    onResult(Result.Success)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    AppLockBridge.stayed()
                    val cancelled = errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                        errorCode == BiometricPrompt.ERROR_CANCELED
                    onResult(if (cancelled) Result.Cancelled else Result.Failed(errString.toString()))
                }
                // onAuthenticationFailed (a fingerprint not recognised) keeps the prompt open: nothing to do.
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .apply { subtitle?.let(::setSubtitle) }
            .setAllowedAuthenticators(ALLOWED)
            .setConfirmationRequired(false)
            .build()
        prompt.authenticate(info)
    }
}

/** The FragmentActivity hosting a Compose screen, for BiometricPrompt. */
tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}
