package app.spendsense.core.domain.automation

import app.spendsense.core.domain.automation.AutomationFixtures.T0
import app.spendsense.core.domain.automation.AutomationFixtures.accounts
import app.spendsense.core.domain.automation.AutomationFixtures.bank
import app.spendsense.core.domain.automation.AutomationFixtures.card
import app.spendsense.core.domain.automation.AutomationFixtures.detection
import app.spendsense.core.domain.automation.AutomationFixtures.existing
import app.spendsense.core.domain.automation.AutomationFixtures.sbi
import app.spendsense.core.domain.model.CategorySource
import app.spendsense.core.domain.model.Confidence
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.ReviewReason
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import org.junit.Test
import java.time.Duration
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MatchingTest {

    private val dedup = DedupEngine(ZoneId.of("Asia/Kolkata"))
    private fun classify(d: Detection) = TypeClassifier.classify(d, accounts)
    private fun cand(t: app.spendsense.core.domain.model.Transaction, vararg sources: SourceType) = Candidate(t, sources.toSet())

    // --- Deduplication ---------------------------------------------------------

    @Test
    fun sameReferenceIsTheSameTransaction() {
        val d = detection(DetectionKind.PURCHASE, source = SourceType.NOTIFICATION, ref = "UPI 4321-1234-5678", at = T0.plus(Duration.ofHours(5)))
        val existing = cand(existing(7, TransactionType.EXPENSE, ref = "432112345678"), SourceType.SMS)
        assertEquals(DedupDecision.Duplicate(7), dedup.evaluate(d, classify(d), listOf(existing)))
    }

    @Test
    fun differentReferencesAreDifferentTransactions() {
        val d = detection(DetectionKind.PURCHASE, source = SourceType.NOTIFICATION, ref = "111111111111")
        val existing = cand(existing(7, TransactionType.EXPENSE, ref = "222222222222"), SourceType.SMS)
        assertEquals(DedupDecision.New, dedup.evaluate(d, classify(d), listOf(existing)))
    }

    @Test
    fun smsAndNotificationMinutesApartAreOnePayment() {
        val sms = cand(existing(7, TransactionType.EXPENSE), SourceType.SMS)
        val notification = detection(DetectionKind.PURCHASE, source = SourceType.NOTIFICATION, counterparty = "Swiggy", at = T0.plus(Duration.ofMinutes(4)))
        assertEquals(DedupDecision.Duplicate(7), dedup.evaluate(notification, classify(notification), listOf(sms)))

        val late = notification.copy(occurredAt = T0.plus(Duration.ofMinutes(25)))
        assertEquals(DedupDecision.New, dedup.evaluate(late, classify(late), listOf(sms)))
    }

    @Test
    fun sameSourceTwiceIsOnlyPossible() {
        val first = cand(existing(7, TransactionType.EXPENSE), SourceType.SMS)
        val second = detection(DetectionKind.PURCHASE, at = T0.plus(Duration.ofMinutes(2)))
        assertEquals(DedupDecision.Possible(7), dedup.evaluate(second, classify(second), listOf(first)))
    }

    @Test
    fun manualEntriesAreOnlyPossibleDuplicates() {
        val manual = cand(existing(7, TransactionType.EXPENSE, at = T0.minus(Duration.ofHours(3))), SourceType.MANUAL)
        val sms = detection(DetectionKind.PURCHASE)
        assertEquals(DedupDecision.Possible(7), dedup.evaluate(sms, classify(sms), listOf(manual)))
    }

    @Test
    fun differentAccountsOrMerchantsDoNotMerge() {
        val other = cand(existing(7, TransactionType.EXPENSE, account = sbi), SourceType.SMS)
        val d = detection(DetectionKind.PURCHASE, source = SourceType.NOTIFICATION)
        assertEquals(DedupDecision.New, dedup.evaluate(d, classify(d), listOf(other)))

        val zomato = cand(existing(8, TransactionType.EXPENSE, merchant = "Zomato"), SourceType.SMS)
        val swiggy = detection(DetectionKind.PURCHASE, source = SourceType.NOTIFICATION, counterparty = "Swiggy")
        assertEquals(DedupDecision.Possible(8), dedup.evaluate(swiggy, classify(swiggy), listOf(zomato)))
    }

    @Test
    fun statementRowsMatchByDay() {
        val sms = cand(existing(7, TransactionType.EXPENSE, at = T0), SourceType.SMS)
        val row = detection(DetectionKind.PURCHASE, source = SourceType.CSV_IMPORT, dateOnly = true, at = T0.plus(Duration.ofHours(9)))
        assertEquals(DedupDecision.Duplicate(7), dedup.evaluate(row, classify(row), listOf(sms)))
        val weekLater = row.copy(occurredAt = T0.plus(Duration.ofDays(7)))
        assertEquals(DedupDecision.New, dedup.evaluate(weekLater, classify(weekLater), listOf(sms)))
    }

    @Test
    fun aRejectedDuplicateStillAbsorbsTheSighting() {
        val rejected = cand(existing(7, TransactionType.EXPENSE, status = TransactionStatus.REJECTED), SourceType.SMS)
        val d = detection(DetectionKind.PURCHASE, source = SourceType.NOTIFICATION)
        assertEquals(DedupDecision.Duplicate(7), dedup.evaluate(d, classify(d), listOf(rejected)))
    }

    // --- Transfer pairing ------------------------------------------------------

    @Test
    fun creditOnSecondAccountCompletesTheTransfer() {
        val debit = cand(existing(7, TransactionType.PERSON_TRANSFER, direction = Direction.DEBIT), SourceType.SMS)
        val credit = detection(DetectionKind.TRANSFER_IN, last4 = "5555", at = T0.plus(Duration.ofMinutes(3)))
        val pairing = TransferMatcher.find(credit, classify(credit), listOf(debit), accounts)
        assertEquals(TransferPairing(7, bank.id, sbi.id, TransactionType.TRANSFER), pairing)
    }

    @Test
    fun cardPaymentReceivedPairsWithTheBankDebit() {
        val bankDebit = cand(existing(7, TransactionType.UNKNOWN, direction = Direction.DEBIT, status = TransactionStatus.PENDING_REVIEW), SourceType.SMS)
        val onCard = detection(DetectionKind.CARD_PAYMENT_RECEIVED, last4 = "9876", at = T0.plus(Duration.ofMinutes(10)))
        val pairing = TransferMatcher.find(onCard, classify(onCard), listOf(bankDebit), accounts)
        assertEquals(TransferPairing(7, bank.id, card.id, TransactionType.CREDIT_CARD_PAYMENT), pairing)
    }

    @Test
    fun debitArrivingSecondAlsoPairs() {
        val credit = cand(existing(7, TransactionType.PERSON_TRANSFER, account = sbi, direction = Direction.CREDIT), SourceType.SMS)
        val debit = detection(DetectionKind.TRANSFER_OUT, at = T0.plus(Duration.ofMinutes(1)))
        assertEquals(TransferPairing(7, bank.id, sbi.id, TransactionType.TRANSFER), TransferMatcher.find(debit, classify(debit), listOf(credit), accounts))
    }

    @Test
    fun pairingSkipsUserEditedAmbiguousAndDistantMatches() {
        val credit = detection(DetectionKind.TRANSFER_IN, last4 = "5555")
        val edited = cand(existing(7, TransactionType.PERSON_TRANSFER, userEdited = true), SourceType.SMS)
        assertNull(TransferMatcher.find(credit, classify(credit), listOf(edited), accounts))
        val two = listOf(cand(existing(7, TransactionType.PERSON_TRANSFER), SourceType.SMS), cand(existing(8, TransactionType.PERSON_TRANSFER), SourceType.SMS))
        assertNull(TransferMatcher.find(credit, classify(credit), two, accounts), "ambiguous")
        val far = cand(existing(9, TransactionType.PERSON_TRANSFER, at = T0.minus(Duration.ofHours(2))), SourceType.SMS)
        assertNull(TransferMatcher.find(credit, classify(credit), listOf(far), accounts))
    }

    // --- Refund linking --------------------------------------------------------

    @Test
    fun refundLinksToTheOnlyMatchingExpense() {
        val amazon = existing(7, TransactionType.EXPENSE, rupees = 1_000, merchant = "Amazon", at = T0.minus(Duration.ofDays(10)))
        val swiggy = existing(8, TransactionType.EXPENSE, rupees = 1_000, merchant = "Swiggy", at = T0.minus(Duration.ofDays(2)))
        assertEquals(7L, RefundLinker.find(40_000, "amazon", T0, listOf(amazon, swiggy)) { 0 })
        assertNull(RefundLinker.find(40_000, "amazon", T0, listOf(amazon)) { 70_000 }, "not enough left to refund")
        assertNull(RefundLinker.find(40_000, null, T0, listOf(amazon)) { 0 })
        val another = existing(9, TransactionType.EXPENSE, rupees = 400, merchant = "Amazon", at = T0.minus(Duration.ofDays(1)))
        assertEquals(9L, RefundLinker.find(40_000, "amazon", T0, listOf(amazon, another)) { 0 }, "exact amount preferred")
    }

    // --- Review policy ---------------------------------------------------------

    @Test
    fun confidentWellKnownDetectionsAreConfirmed() {
        val c = classify(detection(DetectionKind.PURCHASE))
        val category = CategoryDecision(1, null, CategorySource.DEFAULT_MERCHANT, Confidence(80))
        assertEquals(ReviewOutcome(TransactionStatus.CONFIRMED, emptySet()), ReviewPolicy.decide(95, c, category, needsCategory = true, possibleDuplicate = false))
    }

    @Test
    fun uncertainMoneyFactsAreHeldForReview() {
        val c = classify(detection(DetectionKind.PURCHASE))
        assertEquals(TransactionStatus.PENDING_REVIEW, ReviewPolicy.decide(60, c, null, needsCategory = false, possibleDuplicate = false).status)
        assertEquals(TransactionStatus.PENDING_REVIEW, ReviewPolicy.decide(95, c, null, needsCategory = false, possibleDuplicate = true).status)
        assertEquals(TransactionStatus.PENDING_REVIEW, ReviewPolicy.decide(95, classify(detection(DetectionKind.PURCHASE, last4 = "0000")), null, false, false).status)
    }

    @Test
    fun uncertainCategoryCountsButIsQueued() {
        val c = classify(detection(DetectionKind.PURCHASE))
        val guess = CategoryDecision(1, null, CategorySource.KEYWORD, Confidence(60))
        assertEquals(ReviewOutcome(TransactionStatus.CONFIRMED, setOf(ReviewReason.UNCATEGORISED)), ReviewPolicy.decide(95, c, guess, true, false))
        assertEquals(ReviewOutcome(TransactionStatus.CONFIRMED, setOf(ReviewReason.UNCATEGORISED)), ReviewPolicy.decide(95, c, null, true, false))
    }
}
