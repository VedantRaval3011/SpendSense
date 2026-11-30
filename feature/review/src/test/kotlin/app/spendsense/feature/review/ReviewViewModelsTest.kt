package app.spendsense.feature.review

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.ReviewResolution
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.usecase.LearnFromUserCategoryUseCase
import app.spendsense.core.domain.usecase.ObserveAutoApprovedUseCase
import app.spendsense.core.domain.usecase.ObserveReviewQueueUseCase
import app.spendsense.core.domain.usecase.ProcessDetectionUseCase
import app.spendsense.core.domain.usecase.ResolveReviewUseCase
import app.spendsense.core.domain.usecase.SaveTransactionUseCase
import app.spendsense.core.testing.FakeAccountRepository
import app.spendsense.core.testing.FakeCategoryRepository
import app.spendsense.core.testing.FakeMerchantRepository
import app.spendsense.core.testing.FakeReviewRepository
import app.spendsense.core.testing.FakeTransactionRepository
import app.spendsense.core.testing.FakeUserPreferencesRepository
import app.spendsense.core.testing.MainDispatcherRule
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReviewViewModelsTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val ist = ZoneId.of("Asia/Kolkata")
    private val clock = Clock.fixed(Instant.parse("2026-11-20T12:40:00Z"), ist)
    private val bob = Account(1, "BOB Savings", AccountType.SAVINGS, lastFourDigits = "4821")
    private val icici = Account(2, "ICICI Savings", AccountType.SAVINGS, lastFourDigits = "0512")
    private val transactions = FakeTransactionRepository()
    private val accounts = FakeAccountRepository(listOf(bob, icici), transactions)
    private val categories = FakeCategoryRepository()
    private val merchants = FakeMerchantRepository()
    private val reviews = FakeReviewRepository(transactions)
    private val process = ProcessDetectionUseCase(transactions, accounts, categories, merchants, reviews, clock, ist, FakeUserPreferencesRepository())
    private val resolve = ResolveReviewUseCase(reviews, transactions, SaveTransactionUseCase(transactions, accounts, categories, LearnFromUserCategoryUseCase(merchants)))

    // The user's Bank of Baroda format, with made-up numbers.
    private val bobSms = "Rs.120.00 Dr. from A/C XXXXXX4821 and Cr. to 98123456@axl. Ref:612345678901. " +
        "AvlBal:Rs52000.50(2026:11:20 18:05:10). Not you? Call 18000000/5000-BOB"

    private fun tryVm() = TryMessageViewModel(process, clock, ist)
    private fun queueVm() = ReviewQueueViewModel(
        ObserveReviewQueueUseCase(reviews, transactions), ObserveAutoApprovedUseCase(reviews, transactions, clock), accounts, categories, resolve, ist,
    )

    private suspend fun TestScope.cards(vm: ReviewQueueViewModel): List<ReviewCard> {
        backgroundScope.launch { vm.uiState.collect {} }
        return vm.uiState.filter { !it.loading }.first().cards
    }

    @Test
    fun pastedAmbiguousUpiMessageGoesToReviewAndTheTextIsDropped() = runTest(UnconfinedTestDispatcher()) {
        val vm = tryVm()
        vm.onSenderChange("AD-BOBTXN")
        vm.onBodyChange(bobSms)
        vm.submit()

        val state = vm.uiState.value
        assertEquals("Added to the review queue", state.outcome)
        assertTrue(state.sentToReview)
        assertEquals("", state.body, "The pasted message is not kept")
        assertTrue(state.fields.any { it.label == "Account ending" && it.value == "4821" })
        val excerpt = state.fields.single { it.label == "Kept for review" }.value
        assertFalse("52000" in excerpt || "98123456" in excerpt)

        val txn = transactions.items.value.values.single()
        assertEquals(TransactionStatus.PENDING_REVIEW, txn.status)
        assertEquals(bob.id, txn.accountId)
    }

    @Test
    fun pastingTheSameMessageTwiceAddsItOnce() = runTest(UnconfinedTestDispatcher()) {
        val vm = tryVm()
        vm.onBodyChange(bobSms)
        vm.submit()
        vm.onBodyChange(bobSms)
        vm.submit()
        assertEquals("Already processed. The same message is never added twice", vm.uiState.value.outcome)
        assertEquals(1, transactions.items.value.size)
    }

    @Test
    fun otpIsNotAdded() = runTest(UnconfinedTestDispatcher()) {
        val vm = tryVm()
        vm.onSenderChange("AX-HDFCBK")
        vm.onBodyChange("123456 is your OTP for txn of Rs 500.00 at AMAZON on card XX1234. Do not share.")
        vm.submit()
        assertEquals("Not added: it's an OTP or verification message", vm.uiState.value.outcome)
        assertTrue(transactions.items.value.isEmpty())
    }

    @Test
    fun queueShowsTheCardAndAOneTapAnswerConfirmsIt() = runTest(UnconfinedTestDispatcher()) {
        tryVm().apply { onSenderChange("AD-BOBTXN"); onBodyChange(bobSms); submit() }
        val vm = queueVm()
        val card = cards(vm).single()

        assertEquals(12_000L, card.amountMinor)
        assertTrue(card.isMoneyOut)
        assertEquals("BOB Savings", card.accountName)
        assertEquals(listOf("Spent", "Sent to a person"), card.quickChoices.map { it.label })
        assertTrue(card.excerpt!!.startsWith("Rs.120.00"))

        vm.confirmAs(card, TransactionType.PERSON_TRANSFER)

        assertTrue(vm.uiState.filter { !it.loading }.first().cards.isEmpty())
        val txn = transactions.items.value.values.single()
        assertEquals(TransactionType.PERSON_TRANSFER, txn.type)
        assertEquals(TransactionStatus.CONFIRMED, txn.status)
        assertEquals(ReviewResolution.EDITED_AND_CONFIRMED, reviews.items.value.values.single().resolution)
        assertNull(reviews.items.value.values.single().maskedExcerpt)
    }

    @Test
    fun unknownAccountSendsTheUserToTheEditor() = runTest(UnconfinedTestDispatcher()) {
        tryVm().apply { onBodyChange(bobSms.replace("4821", "9999")); submit() }
        val vm = queueVm()
        val card = cards(vm).single()
        assertNull(card.accountName)
        assertFalse(card.canConfirmAsIs)

        vm.confirmAs(card, TransactionType.EXPENSE)

        val state = vm.uiState.value
        assertEquals(card.transactionId, state.openEditorFor)
        assertEquals("Choose which account this was", state.message)
        assertEquals(1, state.cards.size, "Still waiting until the account is chosen")
        vm.editorOpened()
        assertNull(vm.uiState.value.openEditorFor)
    }

    @Test
    fun notATransactionRemovesIt() = runTest(UnconfinedTestDispatcher()) {
        tryVm().apply { onBodyChange(bobSms); submit() }
        val vm = queueVm()
        vm.reject(cards(vm).single())
        assertEquals(TransactionStatus.REJECTED, transactions.items.value.values.single().status)
        assertTrue(vm.uiState.value.cards.isEmpty())
    }
}
