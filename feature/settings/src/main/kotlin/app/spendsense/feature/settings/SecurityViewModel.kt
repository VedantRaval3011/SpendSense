package app.spendsense.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.repository.AccountRepository
import app.spendsense.core.domain.repository.DataEraser
import app.spendsense.core.domain.repository.UserPreferences
import app.spendsense.core.domain.repository.UserPreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Lock timeouts offered, in seconds. */
val LOCK_TIMEOUTS: List<Pair<Int, String>> = listOf(0 to "Immediately", 60 to "After 1 minute", 300 to "After 5 minutes", 1800 to "After 30 minutes")

sealed interface EraseState {
    data object Idle : EraseState
    data object Erasing : EraseState
    /** Everything is gone; the screen restarts the app. */
    data object Erased : EraseState
    data class Failed(val message: String) : EraseState
}

@HiltViewModel
class SecurityViewModel @Inject constructor(
    private val preferences: UserPreferencesRepository,
    private val eraser: DataEraser,
) : ViewModel() {

    val prefs: StateFlow<UserPreferences> = preferences.preferences.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    private val erase = MutableStateFlow<EraseState>(EraseState.Idle)
    val eraseState: StateFlow<EraseState> = erase.asStateFlow()

    /** Called only after the user has unlocked once, so the lock can't be set on a phone that can't unlock it. */
    fun setLockEnabled(enabled: Boolean) = viewModelScope.launch { preferences.setAppLockEnabled(enabled) }

    fun setTimeout(seconds: Int) = viewModelScope.launch { preferences.setLockTimeoutSeconds(seconds) }

    fun setBlockScreenshots(enabled: Boolean) = viewModelScope.launch { preferences.setBlockScreenshots(enabled) }

    /** The confirmation word must be typed exactly; the screen also asks to unlock first when the lock is on. */
    fun eraseEverything(confirmation: String) {
        if (confirmation.trim() != CONFIRM_WORD || erase.value == EraseState.Erasing) return
        erase.value = EraseState.Erasing
        viewModelScope.launch {
            erase.value = runCatching { eraser.eraseEverything() }.fold(
                onSuccess = { EraseState.Erased },
                onFailure = { EraseState.Failed("Something couldn't be deleted. Try again, or uninstall the app to remove everything.") },
            )
        }
    }

    companion object {
        const val CONFIRM_WORD = "DELETE"
    }
}

data class PreferencesUiState(
    val accounts: List<Account> = emptyList(),
    val defaultAccountId: Long? = null,
    val currencyCode: String = "INR",
)

@HiltViewModel
class PreferencesViewModel @Inject constructor(
    accounts: AccountRepository,
    private val preferences: UserPreferencesRepository,
) : ViewModel() {

    val uiState: StateFlow<PreferencesUiState> = combine(accounts.observeAccounts(includeArchived = false), preferences.preferences) { list, prefs ->
        PreferencesUiState(list, prefs.pinnedAccountId?.takeIf { id -> list.any { it.id == id } }, prefs.currencyCode)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PreferencesUiState())

    /** null: preselect whichever account was used last. */
    fun setDefaultAccount(id: Long?) = viewModelScope.launch { preferences.setPinnedAccount(id) }
}
