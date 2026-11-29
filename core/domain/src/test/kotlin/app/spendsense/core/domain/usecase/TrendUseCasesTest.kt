package app.spendsense.core.domain.usecase

import app.spendsense.core.domain.Fixtures.rupees
import app.spendsense.core.domain.Fixtures.txn
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.repository.NewSource
import app.spendsense.core.testing.FakeTransactionRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TrendUseCasesTest {

    private val ist = ZoneId.of("Asia/Kolkata")
    private val transactions = FakeTransactionRepository()
    private var n = 0

    private suspend fun add(t: app.spendsense.core.domain.model.Transaction) = transactions.insert(t, NewSource(SourceType.MANUAL, "f${n++}"))

    @Test
    fun trendGroupsByLocalMonthIncludingEmptyMonths() = runBlocking<Unit> {
        add(txn(TransactionType.INCOME, 80_000).copy(occurredAt = Instant.parse("2026-09-30T19:00:00Z"))) // 1 Oct IST
        add(txn(TransactionType.EXPENSE, 1_000).copy(occurredAt = Instant.parse("2026-10-15T10:00:00Z")))
        add(txn(TransactionType.EXPENSE, 2_000).copy(occurredAt = Instant.parse("2026-11-15T10:00:00Z")))
        add(txn(TransactionType.EXPENSE, 9_000, status = TransactionStatus.PENDING_REVIEW).copy(occurredAt = Instant.parse("2026-11-16T10:00:00Z")))

        val trend = ObserveMonthlyTrendUseCase(transactions)(YearMonth.of(2026, 11), 4, ist).first()

        assertEquals(listOf(YearMonth.of(2026, 8), YearMonth.of(2026, 9), YearMonth.of(2026, 10), YearMonth.of(2026, 11)), trend.map { it.month })
        assertEquals(listOf(0L, 0L, rupees(80_000), 0L), trend.map { it.totals.incomeMinor })
        assertEquals(listOf(0L, 0L, rupees(1_000), rupees(2_000)), trend.map { it.totals.netSpendingMinor })
        assertFailsWith<IllegalArgumentException> { ObserveMonthlyTrendUseCase(transactions)(YearMonth.of(2026, 11), 0, ist) }
    }

    @Test
    fun pendingCountCoversOnlyThePeriod() = runBlocking<Unit> {
        add(txn(TransactionType.EXPENSE, 10, status = TransactionStatus.PENDING_REVIEW).copy(occurredAt = Instant.parse("2026-11-16T10:00:00Z")))
        add(txn(TransactionType.EXPENSE, 10, status = TransactionStatus.PENDING_REVIEW).copy(occurredAt = Instant.parse("2026-10-16T10:00:00Z")))
        add(txn(TransactionType.EXPENSE, 10).copy(occurredAt = Instant.parse("2026-11-17T10:00:00Z")))
        val nov = Period.month(YearMonth.of(2026, 11), ist)
        assertEquals(1, ObservePendingCountUseCase(transactions)(nov.start, nov.end).first())
    }
}
