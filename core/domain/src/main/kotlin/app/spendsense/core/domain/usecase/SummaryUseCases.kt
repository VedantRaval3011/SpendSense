package app.spendsense.core.domain.usecase

import app.spendsense.core.domain.accounting.CategoryKey
import app.spendsense.core.domain.accounting.Ledger
import app.spendsense.core.domain.accounting.PeriodTotals
import app.spendsense.core.domain.repository.TransactionRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject

/** A reporting period as a half-open range of instants [start, end). */
data class Period(val start: Instant, val end: Instant) {
    init {
        require(start < end) { "Period must end after it starts" }
    }

    companion object {
        fun month(month: YearMonth, zone: ZoneId) = Period(
            month.atDay(1).atStartOfDay(zone).toInstant(),
            month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant(),
        )

        fun day(date: LocalDate, zone: ZoneId) = Period(
            date.atStartOfDay(zone).toInstant(),
            date.plusDays(1).atStartOfDay(zone).toInstant(),
        )

        /** Inclusive custom range of days. */
        fun days(from: LocalDate, toInclusive: LocalDate, zone: ZoneId) = Period(
            from.atStartOfDay(zone).toInstant(),
            toInclusive.plusDays(1).atStartOfDay(zone).toInstant(),
        )
    }
}

data class PeriodSummary(
    val period: Period,
    val totals: PeriodTotals,
    val spendingByCategory: Map<CategoryKey, Long>,
    val incomeByCategory: Map<CategoryKey, Long>,
    val transactionCount: Int,
)

/**
 * Income, spending and category breakdown for a period. Refunds in the period find their
 * original expense in the full history, so they reduce the right category.
 */
class ObservePeriodSummaryUseCase @Inject constructor(private val transactions: TransactionRepository) {
    operator fun invoke(period: Period, currencyCode: String = "INR"): Flow<PeriodSummary> =
        combine(
            transactions.observeBetween(period.start, period.end),
            transactions.observeAllConfirmed(),
        ) { inPeriod, history ->
            PeriodSummary(
                period = period,
                totals = Ledger.totals(inPeriod, currencyCode),
                spendingByCategory = Ledger.spendingByCategory(inPeriod, history, currencyCode),
                incomeByCategory = Ledger.incomeByCategory(inPeriod, currencyCode),
                transactionCount = inPeriod.count { it.isCounted },
            )
        }
}
