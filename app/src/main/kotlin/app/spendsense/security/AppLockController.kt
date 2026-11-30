package app.spendsense.security

import android.os.SystemClock
import app.spendsense.core.domain.repository.UserPreferencesRepository
import app.spendsense.core.domain.security.AppLockPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

enum class LockState { CHECKING, LOCKED, UNLOCKED }

/** App-wide lock state: [AppLockPolicy] fed by the activity lifecycle and the user's settings. */
@Singleton
class AppLockController @Inject constructor(preferences: UserPreferencesRepository) {

    private val policy = AppLockPolicy { SystemClock.elapsedRealtime() }
    private val state = MutableStateFlow(LockState.CHECKING)
    val lockState: StateFlow<LockState> = state.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    init {
        scope.launch {
            var first = true
            preferences.preferences.collect { prefs ->
                policy.onSettings(prefs.appLockEnabled, prefs.lockTimeoutSeconds, coldStart = first)
                first = false
                publish()
            }
        }
    }

    fun onBackground() = policy.onBackground()

    fun onForeground() {
        policy.onForeground()
        if (state.value != LockState.CHECKING) publish()
    }

    fun leavingOnPurpose() = policy.leavingOnPurpose()

    fun stayed() = policy.cancelLeavingOnPurpose()

    fun unlocked() {
        policy.unlocked()
        publish()
    }

    private fun publish() {
        state.value = if (policy.locked) LockState.LOCKED else LockState.UNLOCKED
    }
}
