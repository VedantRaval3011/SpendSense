package app.spendsense.core.parser.capture

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.repository.UserPreferences
import app.spendsense.core.domain.usecase.ProcessDetectionUseCase
import app.spendsense.core.domain.usecase.ProcessOutcome
import app.spendsense.core.parser.IgnoreReason
import app.spendsense.core.parser.NotificationMessage
import app.spendsense.core.parser.SmsMessage
import app.spendsense.core.testing.FakeAccountRepository
import app.spendsense.core.testing.FakeCategoryRepository
import app.spendsense.core.testing.FakeMerchantRepository
import app.spendsense.core.testing.FakeReviewRepository
import app.spendsense.core.testing.FakeTransactionRepository
import app.spendsense.core.testing.FakeUserPreferencesRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CaptureProcessorTest {

    private val ist = ZoneId.of("Asia/Kolkata")
    private val clock = Clock.fixed(Instant.parse("2026-11-30T05:00:00Z"), ist)
    private val hdfc = Account(1, "HDFC Savings", AccountType.SAVINGS, institution = "HDFC Bank", lastFourDigits = "1234")
    private val transactions = FakeTransactionRepository()
    private val accounts = FakeAccountRepository(listOf(hdfc), transactions)
    private val prefs = FakeUserPreferencesRepository(UserPreferences(notificationCaptureEnabled = true, smsCaptureEnabled = true))
    private val process = ProcessDetectionUseCase(transactions, accounts, FakeCategoryRepository(), FakeMerchantRepository(), FakeReviewRepository(transactions), clock, ist, prefs)
    private val capture = CaptureProcessor(prefs, process, ist)

    private val at = Instant.parse("2026-11-30T04:10:00Z")
    private val sms = SmsMessage("AX-HDFCBK", "Rs.249.00 spent on HDFC Bank Card XX1234 at SWIGGY on 30-11-26. Not you? Call 1800000000", at)
    private val gpay = NotificationMessage("com.google.android.apps.nbu.paisa.user", "Payment successful", "Paid ₹249.00 to Swiggy", at.plusSeconds(20))

    @Test
    fun nothingIsReadWhileASourceIsOff() = runBlocking<Unit> {
        prefs.setSmsCaptureEnabled(false)
        prefs.setNotificationCaptureEnabled(false)
        assertEquals(CaptureOutcome.Disabled, capture.onSms(sms))
        assertEquals(CaptureOutcome.Disabled, capture.onNotification(gpay))
        assertTrue(transactions.items.value.isEmpty())
    }

    @Test
    fun otherAppsAreIgnoredBeforeTheSwitchIsEvenChecked() = runBlocking<Unit> {
        val chat = NotificationMessage("com.whatsapp", "Ravi", "Paid ₹500 to you", at)
        assertEquals(CaptureOutcome.Ignored(IgnoreReason.NOT_FROM_A_KNOWN_SOURCE), capture.onNotification(chat))
    }

    @Test
    fun liveSmsBecomesATransaction() = runBlocking<Unit> {
        val outcome = assertIs<CaptureOutcome.Processed>(capture.onSms(sms))
        assertIs<ProcessOutcome.Created>(outcome.outcome)
        val txn = transactions.items.value.values.single()
        assertEquals(SourceType.SMS, txn.primarySource)
        assertEquals(hdfc.id, txn.accountId)
    }

    @Test
    fun smsAndNotificationForTheSamePaymentArrivingTogetherAreOneTransaction() = runBlocking<Unit> {
        listOf(async { capture.onSms(sms) }, async { capture.onNotification(gpay) }).awaitAll()
        assertEquals(1, transactions.items.value.size)
        val id = transactions.items.value.keys.single()
        assertEquals(setOf(SourceType.SMS, SourceType.NOTIFICATION), transactions.sources[id]!!.map { it.type }.toSet())
    }

    @Test
    fun scanningPastMessagesTwiceAddsNothingTwice() = runBlocking<Unit> {
        val inbox = listOf(
            sms,
            SmsMessage("AX-HDFCBK", "123456 is your OTP for txn of Rs 500.00. Do not share.", at),
            SmsMessage("+919812345678", "Rs 500 debited from your A/c XX1234", at),
            SmsMessage("AX-HDFCBK", "Sent Rs.500.00 From HDFC Bank A/C *1234 To RAMESH KUMAR On 29/11/26 Ref 612398765432", at.minusSeconds(86_400)),
        )
        var progress = 0
        val first = capture.scanPast(inbox) { done, _ -> progress = done }
        assertEquals(4, first.messages)
        assertEquals(2, first.added + first.needsReview)
        assertEquals(2, first.ignored, "OTP and a personal number")
        assertEquals(4, progress)

        val again = capture.scanPast(inbox)
        assertEquals(0, again.added + again.needsReview)
        assertEquals(2, again.alreadyRecorded)
        assertEquals(2, transactions.items.value.size)
    }

    @Test
    fun aMessageSeenLiveIsNotAddedAgainByAScan() = runBlocking<Unit> {
        capture.onSms(sms)
        val scan = capture.scanPast(listOf(sms))
        assertEquals(1, scan.alreadyRecorded)
        assertEquals(1, transactions.items.value.size)
    }

    @Test
    fun aScanIsTheUsersExplicitRequestSoItRunsEvenWithLiveSmsOff() = runBlocking<Unit> {
        prefs.setSmsCaptureEnabled(false)
        assertEquals(1, capture.scanPast(listOf(sms)).let { it.added + it.needsReview })
    }
}
