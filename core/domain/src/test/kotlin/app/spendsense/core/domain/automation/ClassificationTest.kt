package app.spendsense.core.domain.automation

import app.spendsense.core.domain.automation.AutomationFixtures.accounts
import app.spendsense.core.domain.automation.AutomationFixtures.bank
import app.spendsense.core.domain.automation.AutomationFixtures.card
import app.spendsense.core.domain.automation.AutomationFixtures.cash
import app.spendsense.core.domain.automation.AutomationFixtures.detection
import app.spendsense.core.domain.automation.AutomationFixtures.loan
import app.spendsense.core.domain.automation.AutomationFixtures.sbi
import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.ReviewReason
import app.spendsense.core.domain.model.TransactionType
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClassificationTest {

    @Test
    fun resolvesAccountsByLastFourAndBank() {
        assertEquals(bank, AccountResolver.resolve("1234", null, accounts))
        assertNull(AccountResolver.resolve("0000", null, accounts))
        val twin = Account(9, "Axis", AccountType.SAVINGS, institution = "Axis Bank", lastFourDigits = "1234")
        assertNull(AccountResolver.resolve("1234", null, accounts + twin), "ambiguous without a bank name")
        assertEquals(twin, AccountResolver.resolve("1234", "AXIS", accounts + twin))
        assertNull(AccountResolver.resolve("1234", null, listOf(bank.copy(isArchived = true))))
    }

    @Test
    fun threeDigitEndingsMatch() {
        assertEquals(bank, AccountResolver.resolve("234", null, accounts), "ICICI-style XX234")
        val other = Account(9, "ICICI Savings", AccountType.SAVINGS, institution = "ICICI Bank", lastFourDigits = "5234")
        assertNull(AccountResolver.resolve("234", null, accounts + other), "two accounts end in 234")
        assertEquals(other, AccountResolver.resolve("234", "ICICI Bank", accounts + other))
    }

    @Test
    fun purchasesIncomeAndRefundsKeepTheirTypes() {
        assertEquals(TransactionType.EXPENSE, TypeClassifier.classify(detection(DetectionKind.PURCHASE), accounts).type)
        assertEquals(TransactionType.INCOME, TypeClassifier.classify(detection(DetectionKind.SALARY), accounts).type)
        assertEquals(TransactionType.REFUND, TypeClassifier.classify(detection(DetectionKind.REFUND), accounts).type)
    }

    @Test
    fun moneyToSomeoneIsAPersonTransferNotAnExpense() {
        val c = TypeClassifier.classify(detection(DetectionKind.TRANSFER_OUT, counterparty = "Rahul"), accounts)
        assertEquals(TransactionType.PERSON_TRANSFER, c.type)
        assertTrue(c.isOutgoingLeg)
        assertTrue(c.reasons.isEmpty())
    }

    @Test
    fun namedOwnAccountMakesATransfer() {
        val out = TypeClassifier.classify(detection(DetectionKind.TRANSFER_OUT, counterLast4 = "5555"), accounts)
        assertEquals(TransactionType.TRANSFER, out.type)
        assertEquals(bank.id to sbi.id, out.accountId to out.counterAccountId)

        val incoming = TypeClassifier.classify(detection(DetectionKind.TRANSFER_IN, last4 = "5555", counterLast4 = "1234"), accounts)
        assertEquals(TransactionType.TRANSFER, incoming.type)
        assertEquals(bank.id to sbi.id, incoming.accountId to incoming.counterAccountId, "recorded from the sending side")
        assertEquals(Direction.DEBIT, incoming.direction)

        val emi = TypeClassifier.classify(detection(DetectionKind.TRANSFER_OUT, counterLast4 = "7777"), accounts)
        assertEquals(TransactionType.LOAN_REPAYMENT, emi.type)
        assertEquals(loan.id, emi.counterAccountId)
    }

    @Test
    fun cardBillAndAtm() {
        val bill = TypeClassifier.classify(detection(DetectionKind.CARD_BILL_PAYMENT, counterLast4 = "9876"), accounts)
        assertEquals(TransactionType.CREDIT_CARD_PAYMENT, bill.type)
        assertEquals(card.id, bill.counterAccountId)

        val received = TypeClassifier.classify(detection(DetectionKind.CARD_PAYMENT_RECEIVED, last4 = "9876"), accounts)
        assertTrue(received.isIncomingLeg)
        assertEquals(card.id, received.accountId)

        val atm = TypeClassifier.classify(detection(DetectionKind.ATM_WITHDRAWAL), accounts)
        assertEquals(TransactionType.TRANSFER, atm.type)
        assertEquals(cash.id, atm.counterAccountId)
    }

    @Test
    fun unknownAccountOrTypeNeedsReview() {
        val c = TypeClassifier.classify(detection(DetectionKind.PURCHASE, last4 = "0000"), accounts)
        assertEquals(setOf(ReviewReason.UNKNOWN_ACCOUNT), c.reasons)
        assertEquals(setOf(ReviewReason.UNKNOWN_TYPE), TypeClassifier.classify(detection(DetectionKind.UNKNOWN), accounts).reasons)
    }

    @Test
    fun detectionsRejectImpossibleInput() {
        assertFailsWith<IllegalArgumentException> { detection(DetectionKind.PURCHASE, direction = Direction.CREDIT) }
        assertFailsWith<IllegalArgumentException> { detection(DetectionKind.PURCHASE, last4 = "123456") }
        assertFailsWith<IllegalArgumentException> { detection(DetectionKind.PURCHASE, last4 = "12") }
    }
}
