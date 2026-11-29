package app.spendsense.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import app.spendsense.core.domain.model.Budget
import app.spendsense.core.domain.model.BudgetPeriod
import app.spendsense.core.domain.model.FinancialGoal
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.RecurrenceFrequency
import app.spendsense.core.domain.model.RecurringRule
import app.spendsense.core.domain.model.TransactionType
import java.time.LocalDate

// Dates are stored as epoch days (LocalDate.toEpochDay()).

@Entity(
    tableName = "budgets",
    foreignKeys = [
        ForeignKey(entity = CategoryEntity::class, parentColumns = ["id"], childColumns = ["category_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = SubcategoryEntity::class, parentColumns = ["id"], childColumns = ["subcategory_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index(value = ["category_id"]), Index(value = ["subcategory_id"])],
)
data class BudgetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val currency: String,
    val period: BudgetPeriod,
    @ColumnInfo(name = "start_date") val startDate: Long,
    @ColumnInfo(name = "end_date") val endDate: Long?,
    @ColumnInfo(name = "category_id") val categoryId: Long?,
    @ColumnInfo(name = "subcategory_id") val subcategoryId: Long?,
    val rollover: Boolean,
    @ColumnInfo(name = "alert_at_percent") val alertAtPercent: Int,
    @ColumnInfo(name = "is_archived") val isArchived: Boolean,
)

@Entity(
    tableName = "financial_goals",
    foreignKeys = [
        ForeignKey(entity = AccountEntity::class, parentColumns = ["id"], childColumns = ["account_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index(value = ["account_id"])],
)
data class FinancialGoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "target_minor") val targetMinor: Long,
    val currency: String,
    @ColumnInfo(name = "account_id") val accountId: Long?,
    @ColumnInfo(name = "target_date") val targetDate: Long?,
    @ColumnInfo(name = "is_archived") val isArchived: Boolean,
)

@Entity(
    tableName = "recurring_rules",
    foreignKeys = [
        ForeignKey(entity = AccountEntity::class, parentColumns = ["id"], childColumns = ["account_id"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = AccountEntity::class, parentColumns = ["id"], childColumns = ["counter_account_id"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = CategoryEntity::class, parentColumns = ["id"], childColumns = ["category_id"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = SubcategoryEntity::class, parentColumns = ["id"], childColumns = ["subcategory_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [
        Index(value = ["account_id"]),
        Index(value = ["counter_account_id"]),
        Index(value = ["category_id"]),
        Index(value = ["subcategory_id"]),
        Index(value = ["next_due_date"]),
    ],
)
data class RecurringRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: TransactionType,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val currency: String,
    @ColumnInfo(name = "account_id") val accountId: Long?,
    @ColumnInfo(name = "counter_account_id") val counterAccountId: Long?,
    @ColumnInfo(name = "category_id") val categoryId: Long?,
    @ColumnInfo(name = "subcategory_id") val subcategoryId: Long?,
    @ColumnInfo(name = "merchant_name") val merchantName: String?,
    val frequency: RecurrenceFrequency,
    @ColumnInfo(name = "interval_count") val intervalCount: Int,
    @ColumnInfo(name = "start_date") val startDate: Long,
    @ColumnInfo(name = "end_date") val endDate: Long?,
    @ColumnInfo(name = "next_due_date") val nextDueDate: Long,
    @ColumnInfo(name = "auto_create") val autoCreate: Boolean,
    @ColumnInfo(name = "is_active") val isActive: Boolean,
)

fun BudgetEntity.asExternalModel() = Budget(
    id = id,
    name = name,
    amount = Money(amountMinor, currency),
    period = period,
    startDate = LocalDate.ofEpochDay(startDate),
    endDate = endDate?.let(LocalDate::ofEpochDay),
    categoryId = categoryId,
    subcategoryId = subcategoryId,
    rollover = rollover,
    alertAtPercent = alertAtPercent,
    isArchived = isArchived,
)

fun FinancialGoalEntity.asExternalModel() = FinancialGoal(
    id = id,
    name = name,
    target = Money(targetMinor, currency),
    accountId = accountId,
    targetDate = targetDate?.let(LocalDate::ofEpochDay),
    isArchived = isArchived,
)

fun RecurringRuleEntity.asExternalModel() = RecurringRule(
    id = id,
    name = name,
    type = type,
    amount = Money(amountMinor, currency),
    accountId = accountId,
    counterAccountId = counterAccountId,
    categoryId = categoryId,
    subcategoryId = subcategoryId,
    merchantName = merchantName,
    frequency = frequency,
    interval = intervalCount,
    startDate = LocalDate.ofEpochDay(startDate),
    endDate = endDate?.let(LocalDate::ofEpochDay),
    nextDueDate = LocalDate.ofEpochDay(nextDueDate),
    autoCreate = autoCreate,
    isActive = isActive,
)
