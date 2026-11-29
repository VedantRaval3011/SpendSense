package app.spendsense.core.domain.usecase

import app.spendsense.core.domain.accounting.Ledger
import app.spendsense.core.domain.accounting.PeriodTotals
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.repository.TransactionRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject

data class MonthTotals(val month: YearMonth, val totals: PeriodTotals)

/** Income and spending for each of the [months] months ending with [lastMonth], oldest first. */
class ObserveMonthlyTrendUseCase @Inject constructor(private val transactions: TransactionRepository) {
    operator fun invoke(lastMonth: YearMonth, months: Int, zone: ZoneId, currencyCode: String = "INR"): Flow<List<MonthTotals>> {
        require(months in 1..36) { "months must be 1..36" }
        val first = lastMonth.minusMonths(months - 1L)
        return transactions.observeAllConfirmed().map { all ->
            val byMonth = all.groupBy { YearMonth.from(it.occurredAt.atZone(zone)) }
            (0 until months).map { offset ->
                val month = first.plusMonths(offset.toLong())
                MonthTotals(month, Ledger.totals(byMonth[month].orEmpty(), currencyCode))
            }
        }
    }
}

/**
 * How many detections in a period are still waiting for review. Reports show this so the user
 * knows the numbers may change once they are confirmed.
 */
class ObservePendingCountUseCase @Inject constructor(private val transactions: TransactionRepository) {
    operator fun invoke(start: Instant, end: Instant): Flow<Int> =
        transactions.observeBetween(start, end).map { list -> list.count { it.status == TransactionStatus.PENDING_REVIEW } }
}
