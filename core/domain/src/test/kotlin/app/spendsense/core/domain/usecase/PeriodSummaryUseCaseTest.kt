package app.spendsense.core.domain.usecase

import app.spendsense.core.domain.Fixtures.FOOD
import app.spendsense.core.domain.Fixtures.rupees
import app.spendsense.core.domain.Fixtures.txn
import app.spendsense.core.domain.accounting.CategoryKey
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.repository.NewSource
import kotlinx.coroutines.flow.first
import app.spendsense.core.testing.FakeAccountRepository
import app.spendsense.core.testing.FakeCategoryRepository
import app.spendsense.core.testing.FakeTransactionRepository
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PeriodSummaryUseCaseTest {

    private val ist = ZoneId.of("Asia/Kolkata")
    private val transactions = FakeTransactionRepository()
    private var fp = 0

    private suspend fun add(t: app.spendsense.core.domain.model.Transaction) =
        transactions.insert(t, NewSource(SourceType.MANUAL, "f${fp++}"))

    @Test
    fun monthBoundariesFollowTheUsersTimeZone() {
        val nov = Period.month(YearMonth.of(2026, 11), ist)
        assertEquals(Instant.parse("2026-10-31T18:30:00Z"), nov.start)
        assertEquals(Instant.parse("2026-11-30T18:30:00Z"), nov.end)
        assertEquals(Instant.parse("2026-11-30T18:30:00Z"), Period.days(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), ist).end)
        assertFailsWith<IllegalArgumentException> { Period(nov.end, nov.start) }
    }

    @Test
    fun summaryUsesHistoryForRefundsAndIgnoresPending() = runBlocking<Unit> {
        val octPurchase = add(txn(TransactionType.EXPENSE, 2_000, categoryId = FOOD).copy(occurredAt = Instant.parse("2026-10-20T10:00:00Z")))
        add(txn(TransactionType.REFUND, 500, linkedTo = octPurchase).copy(occurredAt = Instant.parse("2026-11-05T10:00:00Z")))
        add(txn(TransactionType.INCOME, 80_000).copy(occurredAt = Instant.parse("2026-11-01T04:00:00Z")))
        add(txn(TransactionType.EXPENSE, 9_000, status = TransactionStatus.PENDING_REVIEW).copy(occurredAt = Instant.parse("2026-11-10T10:00:00Z")))

        val summary = ObservePeriodSummaryUseCase(transactions)(Period.month(YearMonth.of(2026, 11), ist)).first()

        assertEquals(rupees(80_000), summary.totals.incomeMinor)
        assertEquals(-rupees(500), summary.totals.netSpendingMinor)
        assertEquals(-rupees(500), summary.spendingByCategory[CategoryKey(FOOD, null)])
        assertEquals(2, summary.transactionCount)
    }
}
