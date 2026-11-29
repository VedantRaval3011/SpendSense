package app.spendsense.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import app.spendsense.core.database.entity.AccountEntity
import kotlinx.coroutines.flow.Flow

/** One account with its calculated balance. */
data class AccountBalanceRow(val accountId: Long, val balanceMinor: Long)

@Dao
interface AccountDao {
    @Insert
    suspend fun insert(account: AccountEntity): Long

    @Update
    suspend fun update(account: AccountEntity)

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun getById(id: Long): AccountEntity?

    @Query("SELECT * FROM accounts WHERE is_archived = 0 ORDER BY sort_order, name")
    fun observeActive(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY is_archived, sort_order, name")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("UPDATE accounts SET is_archived = :archived, updated_at = :nowMillis WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean, nowMillis: Long)

    @Query("SELECT COUNT(*) FROM transactions WHERE account_id = :id OR counter_account_id = :id")
    suspend fun transactionCount(id: Long): Int

    /** Fails with a constraint error if the account still has transactions; archive it instead. */
    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun delete(id: Long)

    /**
     * Calculated balances. Must match [app.spendsense.core.domain.accounting.Ledger.balanceMinor];
     * a database test checks both give the same result.
     */
    @Query(
        """
        SELECT a.id AS accountId,
               a.opening_balance_minor
               + COALESCE((SELECT SUM(CASE t.direction WHEN 'CREDIT' THEN t.amount_minor ELSE -t.amount_minor END)
                           FROM transactions t
                           WHERE t.account_id = a.id AND t.status = 'CONFIRMED' AND t.currency = a.currency), 0)
               + COALESCE((SELECT SUM(t.amount_minor)
                           FROM transactions t
                           WHERE t.counter_account_id = a.id AND t.status = 'CONFIRMED' AND t.currency = a.currency), 0)
               AS balanceMinor
        FROM accounts a
        """,
    )
    fun observeBalances(): Flow<List<AccountBalanceRow>>
}
