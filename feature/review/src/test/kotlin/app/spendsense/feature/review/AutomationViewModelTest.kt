package app.spendsense.feature.review

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.usecase.ApproveWaitingUseCase
import app.spendsense.core.domain.usecase.ProcessDetectionUseCase
import app.spendsense.core.parser.SmsMessage
import app.spendsense.core.parser.capture.CaptureProcessor
import app.spendsense.core.parser.capture.SmsInbox
import app.spendsense.core.testing.FakeAccountRepository
import app.spendsense.core.testing.FakeCategoryRepository
import app.spendsense.core.testing.FakeMerchantRepository
import app.spendsense.core.testing.FakeReviewRepository
import app.spendsense.core.testing.FakeTransactionRepository
import app.spendsense.core.testing.FakeUserPreferencesRepository
import app.spendsense.core.testing.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AutomationViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val ist = ZoneId.of("Asia/Kolkata")
    private val clock = Clock.fixed(Instant.parse("2026-11-30T05:00:00Z"), ist)
    private val transactions = FakeTransactionRepository()
    private val accounts = FakeAccountRepository(listOf(Account(1, "HDFC", AccountType.SAVINGS, lastFourDigits = "1234")), transactions)
    private val reviews = FakeReviewRepository(transactions)
    private val prefs = FakeUserPreferencesRepository()
    private val capture = CaptureProcessor(
        prefs, ProcessDetectionUseCase(transactions, accounts, FakeCategoryRepository(), FakeMerchantRepository(), reviews, clock, ist, prefs), ist,
    )

    private class FakeInbox(private val messages: List<SmsMessage>) : SmsInbox {
        var askedSince: Instant? = null
        override suspend fun messagesSince(since: Instant): List<SmsMessage> {
            askedSince = since
            return messages.filter { !it.receivedAt.isBefore(since) }
        }
    }

    private val inbox = FakeInbox(
        listOf(
            SmsMessage("AX-HDFCBK", "Rs.249.00 spent on HDFC Bank Card XX1234 at SWIGGY on 25-11-26.", Instant.parse("2026-11-25T08:00:00Z")),
            SmsMessage("AX-HDFCBK", "123456 is your OTP. Do not share.", Instant.parse("2026-11-26T08:00:00Z")),
        ),
    )

    private val merchants = FakeMerchantRepository()

    private fun vm(sms: Boolean = true) = AutomationViewModel(
        reviews, prefs, capture, if (sms) Optional.of(inbox) else Optional.empty(), clock,
        ApproveWaitingUseCase(reviews, transactions, merchants), merchants,
    )

    private suspend fun TestScope.ready(vm: AutomationViewModel) {
        backgroundScope.launch { vm.uiState.collect {} }
        vm.uiState.first()
    }

    @Test
    fun switchesAreOffUntilTheUserTurnsThemOn() = runTest(UnconfinedTestDispatcher()) {
        val vm = vm()
        ready(vm)
        assertFalse(vm.uiState.value.notificationCaptureEnabled)
        assertFalse(vm.uiState.value.smsCaptureEnabled)
        vm.setNotificationCapture(true)
        vm.setSmsCapture(true)
        assertTrue(vm.uiState.value.notificationCaptureEnabled)
        assertTrue(vm.uiState.value.smsCaptureEnabled)
        assertTrue(prefs.preferences.first().smsCaptureEnabled)
    }

    @Test
    fun playBuildHasNoSms() = runTest(UnconfinedTestDispatcher()) {
        val vm = vm(sms = false)
        ready(vm)
        assertFalse(vm.uiState.value.smsSupported)
        vm.setSmsCapture(true)
        assertFalse(prefs.preferences.first().smsCaptureEnabled, "Can't be switched on where it doesn't exist")
        vm.scanPast(30)
        assertIs<ScanState.Idle>(vm.uiState.value.scan)
    }

    @Test
    fun scanReadsTheChosenPeriodAndReports() = runTest(UnconfinedTestDispatcher()) {
        val vm = vm()
        ready(vm)
        vm.scanPast(30)
        val done = assertIs<ScanState.Done>(vm.uiState.value.scan)
        assertEquals(clock.instant().minus(Duration.ofDays(30)), inbox.askedSince)
        assertEquals(2, done.summary.messages)
        assertEquals(1, done.summary.added + done.summary.needsReview)
        assertEquals(1, done.summary.ignored)
        assertEquals(1, transactions.items.value.size)
        vm.scanResultSeen()
        assertIs<ScanState.Idle>(vm.uiState.value.scan)
    }

    @Test
    fun approvalModeIsSavedAndWaitingOnesCanBeApproved() = runTest(UnconfinedTestDispatcher()) {
        val vm = vm()
        ready(vm)
        assertEquals(app.spendsense.core.domain.model.ApprovalMode.OFF, vm.uiState.value.approvalMode)
        // A detection of someone new waits for review.
        prefs.setSmsCaptureEnabled(true)
        capture.onSms(SmsMessage("AX-HDFCBK", "Sent Rs.500.00 From HDFC Bank A/C *1234 To 98123456@ybl On 29/11/26", Instant.parse("2026-11-29T08:00:00Z")))
        vm.setApprovalMode(app.spendsense.core.domain.model.ApprovalMode.EVERYTHING_SAFE)
        val state = vm.uiState.first { it.approvalMode == app.spendsense.core.domain.model.ApprovalMode.EVERYTHING_SAFE }
        assertEquals(state.pendingCount, state.approvableNow)
        if (state.approvableNow > 0) {
            vm.approveWaitingNow()
            assertEquals(0, vm.uiState.first { it.message != null }.pendingCount)
        }
    }
}
