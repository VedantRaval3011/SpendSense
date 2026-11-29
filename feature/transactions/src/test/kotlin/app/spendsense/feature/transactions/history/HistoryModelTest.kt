package app.spendsense.feature.transactions.history

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.Subcategory
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionType
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals

class HistoryModelTest {

    private val ist = ZoneId.of("Asia/Kolkata")
    private val builder = RowBuilder(
        accounts = listOf(Account(1, "Cash", AccountType.CASH), Account(2, "HDFC", AccountType.SAVINGS), Account(3, "ICICI Card", AccountType.CREDIT_CARD)),
        categories = listOf(Category(10, "Food & dining", CategoryKind.EXPENSE, "restaurant", 0xFFE5734B)),
        subcategories = listOf(Subcategory(100, 10, "Food delivery")),
        zone = ist,
    )

    private fun txn(type: TransactionType, at: String = "2026-11-29T10:00:00Z", direction: Direction = type.allowedDirections.first(), counter: Long? = null, merchant: String? = null, category: Long? = null, sub: Long? = null) =
        Transaction(1, type, direction, Money(25_000), Instant.parse(at), accountId = 1, counterAccountId = counter, merchantName = merchant, categoryId = category, subcategoryId = sub)

    @Test
    fun expenseRowShowsMerchantCategoryAndAccount() {
        val row = builder.build(txn(TransactionType.EXPENSE, merchant = "Swiggy", category = 10, sub = 100))
        assertEquals("Swiggy", row.title)
        assertEquals("Food & dining · Food delivery · Cash", row.subtitle)
        assertEquals(AmountStyle.OUT, row.amountStyle)
        assertEquals(0xFFE5734B, row.categoryColor)
    }

    @Test
    fun transfersShowBothAccountsWithoutASign() {
        val row = builder.build(txn(TransactionType.CREDIT_CARD_PAYMENT, counter = 3))
        assertEquals("Card bill payment", row.title)
        assertEquals("Cash → ICICI Card", row.subtitle)
        assertEquals(AmountStyle.MOVED, row.amountStyle)
    }

    @Test
    fun moneyInIsMarkedIn() {
        assertEquals(AmountStyle.IN, builder.build(txn(TransactionType.INCOME)).amountStyle)
        assertEquals(AmountStyle.IN, builder.build(txn(TransactionType.REFUND)).amountStyle)
        assertEquals(AmountStyle.IN, builder.build(txn(TransactionType.PERSON_TRANSFER, direction = Direction.CREDIT)).amountStyle)
        assertEquals("Received from a person", builder.build(txn(TransactionType.PERSON_TRANSFER, direction = Direction.CREDIT)).title)
        assertEquals(AmountStyle.OUT, builder.build(txn(TransactionType.LOAN_REPAYMENT)).amountStyle, "no loan account: money just left")
    }

    @Test
    fun rowsAreGroupedByLocalDayNewestFirst() {
        val late = builder.build(txn(TransactionType.EXPENSE, at = "2026-11-29T19:00:00Z")) // 30 Nov 00:30 IST
        val early = builder.build(txn(TransactionType.EXPENSE, at = "2026-11-29T05:00:00Z"))
        val groups = groupByDay(listOf(early, late))
        assertEquals(listOf(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 11, 29)), groups.map { it.date })
    }

    @Test
    fun filtersCoverEveryUserType() {
        val covered = TypeFilter.entries.filter { it != TypeFilter.ALL }.flatMap { it.types }.toSet()
        assertEquals(TransactionType.entries.filter { it.isUserSelectable }.toSet(), covered)
    }
}
