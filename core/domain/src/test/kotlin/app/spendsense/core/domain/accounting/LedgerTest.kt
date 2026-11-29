package app.spendsense.core.domain.accounting

import app.spendsense.core.domain.Fixtures.FOOD
import app.spendsense.core.domain.Fixtures.GROCERIES
import app.spendsense.core.domain.Fixtures.HOUSEHOLD
import app.spendsense.core.domain.Fixtures.SALARY
import app.spendsense.core.domain.Fixtures.card
import app.spendsense.core.domain.Fixtures.cash
import app.spendsense.core.domain.Fixtures.loan
import app.spendsense.core.domain.Fixtures.rupees
import app.spendsense.core.domain.Fixtures.savings
import app.spendsense.core.domain.Fixtures.split
import app.spendsense.core.domain.Fixtures.txn
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType.CREDIT_CARD_PAYMENT
import app.spendsense.core.domain.model.TransactionType.EXPENSE
import app.spendsense.core.domain.model.TransactionType.INCOME
import app.spendsense.core.domain.model.TransactionType.LOAN_REPAYMENT
import app.spendsense.core.domain.model.TransactionType.PERSON_TRANSFER
import app.spendsense.core.domain.model.TransactionType.REFUND
import app.spendsense.core.domain.model.TransactionType.TRANSFER
import app.spendsense.core.domain.model.TransactionType.UNKNOWN
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LedgerTest {

    // --- Income and expenses -------------------------------------------------

    @Test
    fun incomeIsSummedAndRaisesTheBalance() {
        val txns = listOf(txn(INCOME, 80_000, categoryId = SALARY), txn(INCOME, 5_000))
        assertEquals(rupees(85_000), Ledger.totals(txns).incomeMinor)
        assertEquals(rupees(135_000), Ledger.balanceMinor(savings, txns))
    }

    @Test
    fun expensesAreSummedAndLowerTheBalance() {
        val txns = listOf(txn(EXPENSE, 1_200), txn(EXPENSE, 300, account = cash))
        val totals = Ledger.totals(txns)
        assertEquals(rupees(1_500), totals.expensesMinor)
        assertEquals(rupees(1_500), totals.netSpendingMinor)
        assertEquals(rupees(48_800), Ledger.balanceMinor(savings, txns))
        assertEquals(-rupees(300), Ledger.balanceMinor(cash, txns))
    }

    @Test
    fun onlyConfirmedTransactionsCount() {
        val txns = listOf(
            txn(EXPENSE, 100),
            txn(EXPENSE, 900, status = TransactionStatus.PENDING_REVIEW),
            txn(EXPENSE, 700, status = TransactionStatus.REJECTED),
            txn(UNKNOWN, 400, status = TransactionStatus.PENDING_REVIEW),
        )
        assertEquals(rupees(100), Ledger.totals(txns).netSpendingMinor)
        assertEquals(rupees(49_900), Ledger.balanceMinor(savings, txns))
    }

    @Test
    fun openingBalanceIsTheStartingPoint() {
        assertEquals(rupees(50_000), Ledger.balanceMinor(savings, emptyList()))
        assertEquals(-rupees(200_000), Ledger.balanceMinor(loan, emptyList()))
    }

    // --- Refunds -------------------------------------------------------------

    @Test
    fun refundReducesSpendingAndIsNeverIncome() {
        val purchase = txn(EXPENSE, 2_000, categoryId = FOOD)
        val refund = txn(REFUND, 500, linkedTo = purchase.id)
        val totals = Ledger.totals(listOf(purchase, refund))

        assertEquals(rupees(1_500), totals.netSpendingMinor)
        assertEquals(0L, totals.incomeMinor)
        assertEquals(rupees(48_500), Ledger.balanceMinor(savings, listOf(purchase, refund)))
    }

    @Test
    fun uncategorisedRefundReducesTheOriginalCategory() {
        val purchase = txn(EXPENSE, 2_000, categoryId = FOOD)
        val refund = txn(REFUND, 500, linkedTo = purchase.id)
        val byCategory = Ledger.spendingByCategory(listOf(purchase, refund))
        assertEquals(rupees(1_500), byCategory[CategoryKey(FOOD, null)])
    }

    @Test
    fun refundOfASplitPurchaseIsSpreadProportionally() {
        val purchase = txn(EXPENSE, 1_000, splits = listOf(split(800, GROCERIES), split(200, HOUSEHOLD)))
        val refund = txn(REFUND, 100, linkedTo = purchase.id)
        val byCategory = Ledger.spendingByCategory(listOf(purchase, refund))
        assertEquals(rupees(720), byCategory[CategoryKey(GROCERIES, null)])
        assertEquals(rupees(180), byCategory[CategoryKey(HOUSEHOLD, null)])
    }

    @Test
    fun refundFindsOriginalOutsideTheReportedPeriod() {
        val octoberPurchase = txn(EXPENSE, 2_000, categoryId = FOOD)
        val novemberRefund = txn(REFUND, 2_000, linkedTo = octoberPurchase.id)
        val november = Ledger.spendingByCategory(listOf(novemberRefund), allTransactions = listOf(octoberPurchase, novemberRefund))
        assertEquals(-rupees(2_000), november[CategoryKey(FOOD, null)])
    }

    // --- Transfers between own accounts --------------------------------------

    @Test
    fun transferMovesMoneyWithoutChangingSpendingOrIncome() {
        val atm = txn(TRANSFER, 3_000, account = savings, counter = cash)
        val txns = listOf(atm)
        val totals = Ledger.totals(txns)

        assertEquals(0L, totals.netSpendingMinor)
        assertEquals(0L, totals.incomeMinor)
        assertEquals(rupees(3_000), totals.transfersMinor)
        assertEquals(rupees(47_000), Ledger.balanceMinor(savings, txns))
        assertEquals(rupees(3_000), Ledger.balanceMinor(cash, txns))
        assertEquals(rupees(50_000), Ledger.netWorthMinor(listOf(savings, cash), txns))
    }

    // --- Credit cards --------------------------------------------------------

    @Test
    fun cardPurchaseIsSpendingAndBuildsCardDebt() {
        val purchase = txn(EXPENSE, 4_000, account = card, categoryId = FOOD)
        assertEquals(rupees(4_000), Ledger.totals(listOf(purchase)).netSpendingMinor)
        assertEquals(-rupees(4_000), Ledger.balanceMinor(card, listOf(purchase)))
        assertEquals(rupees(50_000), Ledger.balanceMinor(savings, listOf(purchase)))
    }

    @Test
    fun payingTheCardBillIsNotCountedAsSpendingAgain() {
        val purchases = listOf(
            txn(EXPENSE, 4_000, account = card, categoryId = FOOD),
            txn(EXPENSE, 1_000, account = card, categoryId = GROCERIES),
        )
        val payment = txn(CREDIT_CARD_PAYMENT, 5_000, account = savings, counter = card)
        val txns = purchases + payment
        val totals = Ledger.totals(txns)

        assertEquals(rupees(5_000), totals.netSpendingMinor, "spending counted once, at purchase")
        assertEquals(rupees(5_000), totals.creditCardPaymentsMinor)
        assertEquals(0L, Ledger.balanceMinor(card, txns), "card fully paid off")
        assertEquals(rupees(45_000), Ledger.balanceMinor(savings, txns))
    }

    @Test
    fun partialCardPaymentLeavesOutstandingDebt() {
        val txns = listOf(
            txn(EXPENSE, 10_000, account = card),
            txn(CREDIT_CARD_PAYMENT, 6_000, account = savings, counter = card),
        )
        assertEquals(-rupees(4_000), Ledger.balanceMinor(card, txns))
    }

    @Test
    fun refundToTheCardReducesCardDebt() {
        val purchase = txn(EXPENSE, 3_000, account = card)
        val refund = txn(REFUND, 3_000, account = card, linkedTo = purchase.id)
        assertEquals(0L, Ledger.balanceMinor(card, listOf(purchase, refund)))
        assertEquals(0L, Ledger.totals(listOf(purchase, refund)).netSpendingMinor)
    }

    // --- Loans and people ----------------------------------------------------

    @Test
    fun loanRepaymentReducesTheLoanAndIsNotSpending() {
        val emi = txn(LOAN_REPAYMENT, 15_000, account = savings, counter = loan)
        val totals = Ledger.totals(listOf(emi))
        assertEquals(0L, totals.netSpendingMinor)
        assertEquals(rupees(15_000), totals.loanRepaymentsMinor)
        assertEquals(-rupees(185_000), Ledger.balanceMinor(loan, listOf(emi)))
        assertEquals(rupees(35_000), Ledger.balanceMinor(savings, listOf(emi)))
    }

    @Test
    fun loanRepaymentWithoutALoanAccountStillLowersTheBank() {
        val emi = txn(LOAN_REPAYMENT, 15_000, account = savings)
        assertEquals(rupees(35_000), Ledger.balanceMinor(savings, listOf(emi)))
    }

    @Test
    fun moneyToAndFromPeopleIsTrackedSeparately() {
        val sent = txn(PERSON_TRANSFER, 700, direction = Direction.DEBIT)
        val received = txn(PERSON_TRANSFER, 250, direction = Direction.CREDIT)
        val totals = Ledger.totals(listOf(sent, received))
        assertEquals(0L, totals.netSpendingMinor)
        assertEquals(0L, totals.incomeMinor)
        assertEquals(rupees(700), totals.sentToPeopleMinor)
        assertEquals(rupees(250), totals.receivedFromPeopleMinor)
        assertEquals(rupees(49_550), Ledger.balanceMinor(savings, listOf(sent, received)))
    }

    // --- Categories and savings ----------------------------------------------

    @Test
    fun splitExpenseCountsEachPartInItsCategory() {
        val txns = listOf(
            txn(EXPENSE, 1_000, splits = listOf(split(800, GROCERIES), split(200, HOUSEHOLD))),
            txn(EXPENSE, 50),
        )
        val byCategory = Ledger.spendingByCategory(txns)
        assertEquals(rupees(800), byCategory[CategoryKey(GROCERIES, null)])
        assertEquals(rupees(200), byCategory[CategoryKey(HOUSEHOLD, null)])
        assertEquals(rupees(50), byCategory[CategoryKey.UNCATEGORISED])
    }

    @Test
    fun incomeByCategory() {
        val byCategory = Ledger.incomeByCategory(listOf(txn(INCOME, 80_000, categoryId = SALARY), txn(EXPENSE, 10)))
        assertEquals(mapOf(CategoryKey(SALARY, null) to rupees(80_000)), byCategory)
    }

    @Test
    fun savingsRateUsesNetSpending() {
        val totals = Ledger.totals(
            listOf(
                txn(INCOME, 100_000),
                txn(EXPENSE, 60_000),
                txn(REFUND, 10_000),
                txn(TRANSFER, 20_000, counter = cash),
            ),
        )
        assertEquals(rupees(50_000), totals.savedMinor)
        assertEquals(5_000L, totals.savingsRateBasisPoints)
        assertNull(Ledger.totals(listOf(txn(EXPENSE, 10))).savingsRateBasisPoints)
    }
}
