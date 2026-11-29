package app.spendsense.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import app.spendsense.core.database.entity.BudgetEntity
import app.spendsense.core.database.entity.FinancialGoalEntity
import app.spendsense.core.database.entity.ImportHistoryEntity
import app.spendsense.core.database.entity.RecurringRuleEntity
import kotlinx.coroutines.flow.Flow

/** Budgets, goals, recurring rules and import history. Screens for these arrive in later phases. */
@Dao
interface PlanningDao {
    @Insert
    suspend fun insertBudget(budget: BudgetEntity): Long

    @Update
    suspend fun updateBudget(budget: BudgetEntity)

    @Query("SELECT * FROM budgets WHERE is_archived = 0 ORDER BY name")
    fun observeBudgets(): Flow<List<BudgetEntity>>

    @Insert
    suspend fun insertGoal(goal: FinancialGoalEntity): Long

    @Query("SELECT * FROM financial_goals WHERE is_archived = 0 ORDER BY name")
    fun observeGoals(): Flow<List<FinancialGoalEntity>>

    @Insert
    suspend fun insertRecurringRule(rule: RecurringRuleEntity): Long

    @Update
    suspend fun updateRecurringRule(rule: RecurringRuleEntity)

    @Query("SELECT * FROM recurring_rules WHERE is_active = 1 AND next_due_date <= :epochDay ORDER BY next_due_date")
    suspend fun dueRecurringRules(epochDay: Long): List<RecurringRuleEntity>

    @Insert
    suspend fun insertImport(history: ImportHistoryEntity): Long

    @Update
    suspend fun updateImport(history: ImportHistoryEntity)

    @Query("SELECT * FROM import_history ORDER BY imported_at DESC")
    fun observeImports(): Flow<List<ImportHistoryEntity>>
}
