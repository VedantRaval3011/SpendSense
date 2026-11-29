package app.spendsense.core.domain.model

import java.time.LocalDate

/** A spending limit for a period, overall (no category) or for one category/subcategory. */
data class Budget(
    val id: Long,
    val name: String,
    val amount: Money,
    val period: BudgetPeriod,
    val startDate: LocalDate,
    /** Required for CUSTOM periods. */
    val endDate: LocalDate? = null,
    val categoryId: Long? = null,
    val subcategoryId: Long? = null,
    val rollover: Boolean = false,
    /** Alert when spending reaches this percentage of the budget. */
    val alertAtPercent: Int = 80,
    val isArchived: Boolean = false,
) {
    init {
        require(amount.minorUnits > 0) { "Budget must be more than zero" }
        require(period != BudgetPeriod.CUSTOM || (endDate != null && !endDate.isBefore(startDate))) {
            "A custom budget needs an end date on or after its start"
        }
        require(alertAtPercent in 1..100) { "Alert threshold must be 1–100%" }
        require(subcategoryId == null || categoryId != null) { "A subcategory needs its category" }
    }
}

data class FinancialGoal(
    val id: Long,
    val name: String,
    val target: Money,
    /** Optional account whose balance tracks progress (for example a savings account). */
    val accountId: Long? = null,
    val targetDate: LocalDate? = null,
    val isArchived: Boolean = false,
) {
    init {
        require(target.minorUnits > 0) { "Goal target must be more than zero" }
    }
}

/** A repeating income or expense (rent, salary, subscriptions). */
data class RecurringRule(
    val id: Long,
    val name: String,
    val type: TransactionType,
    val amount: Money,
    val accountId: Long?,
    val counterAccountId: Long? = null,
    val categoryId: Long? = null,
    val subcategoryId: Long? = null,
    val merchantName: String? = null,
    val frequency: RecurrenceFrequency,
    /** Every [interval] periods, e.g. 3 with MONTHLY = quarterly. */
    val interval: Int = 1,
    val startDate: LocalDate,
    val endDate: LocalDate? = null,
    val nextDueDate: LocalDate,
    /** Create the transaction automatically when due, or only remind. */
    val autoCreate: Boolean = false,
    val isActive: Boolean = true,
) {
    init {
        require(type != TransactionType.UNKNOWN) { "A recurring rule needs a real type" }
        require(interval in 1..365) { "Interval must be 1–365" }
        require(endDate == null || !endDate.isBefore(startDate)) { "End date before start date" }
    }
}
