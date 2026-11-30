package app.spendsense.feature.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.spendsense.core.domain.model.ApprovalMode
import app.spendsense.core.domain.repository.MerchantRepository
import app.spendsense.core.domain.repository.ReviewRepository
import app.spendsense.core.domain.usecase.ApproveWaitingUseCase
import app.spendsense.core.domain.repository.UserPreferencesRepository
import app.spendsense.core.parser.capture.CaptureProcessor
import app.spendsense.core.parser.capture.ScanSummary
import app.spendsense.core.parser.capture.SmsInbox
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Duration
import java.util.Optional
import javax.inject.Inject

sealed interface ScanState {
    data object Idle : ScanState
    data class Running(val done: Int, val total: Int) : ScanState
    data class Done(val days: Int, val summary: ScanSummary) : ScanState
    data class Failed(val message: String) : ScanState
}

data class AutomationUiState(
    val pendingCount: Int = 0,
    val notificationCaptureEnabled: Boolean = false,
    /** False in the Play build, which has no SMS code or permission. */
    val smsSupported: Boolean = false,
    val smsCaptureEnabled: Boolean = false,
    val scan: ScanState = ScanState.Idle,
    val approvalMode: ApprovalMode = ApprovalMode.OFF,
    /** How many waiting transactions the current setting would approve now. */
    val approvableNow: Int = 0,
    val rememberedPayees: Int = 0,
    val message: String? = null,
)

@HiltViewModel
class AutomationViewModel @Inject constructor(
    reviews: ReviewRepository,
    private val preferences: UserPreferencesRepository,
    private val capture: CaptureProcessor,
    private val inbox: Optional<SmsInbox>,
    private val clock: Clock,
    private val approveWaiting: ApproveWaitingUseCase,
    merchants: MerchantRepository,
) : ViewModel() {

    private val scan = MutableStateFlow<ScanState>(ScanState.Idle)
    private val message = MutableStateFlow<String?>(null)

    val uiState: StateFlow<AutomationUiState> = combine(
        reviews.observeOpenCount(),
        preferences.preferences,
        scan,
        merchants.observePayeeMemories(),
        message,
    ) { pending, prefs, scanState, memories, note ->
        AutomationUiState(
            pendingCount = pending,
            notificationCaptureEnabled = prefs.notificationCaptureEnabled,
            smsSupported = inbox.isPresent,
            smsCaptureEnabled = prefs.smsCaptureEnabled && inbox.isPresent,
            scan = scanState,
            approvalMode = prefs.approvalMode,
            approvableNow = if (pending == 0) 0 else approveWaiting.count(prefs.approvalMode),
            rememberedPayees = memories.size,
            message = note,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutomationUiState(smsSupported = inbox.isPresent))

    fun setApprovalMode(mode: ApprovalMode) {
        viewModelScope.launch { preferences.setApprovalMode(mode) }
    }

    /** Applies the current setting to transactions already waiting. */
    fun approveWaitingNow() {
        viewModelScope.launch {
            val done = approveWaiting(uiState.value.approvalMode)
            message.value = if (done == 1) "1 transaction approved" else "$done transactions approved"
        }
    }

    fun messageShown() {
        message.value = null
    }

    /** Kept for screens that only need the count. */
    val pendingCount: StateFlow<Int> = reviews.observeOpenCount().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun setNotificationCapture(enabled: Boolean) {
        viewModelScope.launch { preferences.setNotificationCaptureEnabled(enabled) }
    }

    fun setSmsCapture(enabled: Boolean) {
        if (!inbox.isPresent) return
        viewModelScope.launch { preferences.setSmsCaptureEnabled(enabled) }
    }

    /** Reads bank SMS from the last [days] days. Only runs when the user taps it. */
    fun scanPast(days: Int) {
        val source = inbox.orElse(null) ?: return
        if (scan.value is ScanState.Running) return
        scan.value = ScanState.Running(0, 0)
        viewModelScope.launch {
            val result = runCatching {
                val messages = source.messagesSince(clock.instant().minus(Duration.ofDays(days.toLong())))
                scan.value = ScanState.Running(0, messages.size)
                capture.scanPast(messages) { done, total ->
                    if (done % PROGRESS_STEP == 0 || done == total) scan.update { ScanState.Running(done, total) }
                }
            }
            scan.value = result.fold(
                onSuccess = { ScanState.Done(days, it) },
                onFailure = { e ->
                    ScanState.Failed(
                        if (e is SecurityException) "SpendSense doesn't have permission to read SMS. Turn on Bank SMS above first."
                        else "The scan couldn't finish. Try again.",
                    )
                },
            )
        }
    }

    fun scanResultSeen() {
        if (scan.value !is ScanState.Running) scan.value = ScanState.Idle
    }

    private companion object {
        const val PROGRESS_STEP = 25
    }
}
