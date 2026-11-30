package app.spendsense.core.database

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase
import app.spendsense.core.database.dao.AccountDao
import app.spendsense.core.database.dao.CategoryDao
import app.spendsense.core.database.dao.MerchantDao
import app.spendsense.core.database.dao.PlanningDao
import app.spendsense.core.database.dao.ReviewDao
import app.spendsense.core.database.dao.TransactionDao
import app.spendsense.core.database.entity.AccountEntity
import app.spendsense.core.database.entity.BudgetEntity
import app.spendsense.core.database.entity.CategoryEntity
import app.spendsense.core.database.entity.DetectionReviewEntity
import app.spendsense.core.database.entity.FinancialGoalEntity
import app.spendsense.core.database.entity.ImportHistoryEntity
import app.spendsense.core.database.entity.MerchantAliasEntity
import app.spendsense.core.database.entity.MerchantEntity
import app.spendsense.core.database.entity.MerchantRuleEntity
import app.spendsense.core.database.entity.PayeeMemoryEntity
import app.spendsense.core.database.entity.RecurringRuleEntity
import app.spendsense.core.database.entity.SubcategoryEntity
import app.spendsense.core.database.entity.TransactionEntity
import app.spendsense.core.database.entity.TransactionSourceEntity
import app.spendsense.core.database.entity.TransactionSplitEntity

@Database(
    entities = [
        AccountEntity::class,
        CategoryEntity::class,
        SubcategoryEntity::class,
        MerchantEntity::class,
        MerchantAliasEntity::class,
        MerchantRuleEntity::class,
        TransactionEntity::class,
        TransactionSplitEntity::class,
        TransactionSourceEntity::class,
        DetectionReviewEntity::class,
        ImportHistoryEntity::class,
        BudgetEntity::class,
        FinancialGoalEntity::class,
        RecurringRuleEntity::class,
        PayeeMemoryEntity::class,
    ],
    version = 2,
    exportSchema = true,
    // v2 adds payee_memory; Room generates the migration from the committed v1 and v2 schemas,
    // so existing data is kept.
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
@TypeConverters(Converters::class)
abstract class SpendSenseDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun categoryDao(): CategoryDao
    abstract fun merchantDao(): MerchantDao
    abstract fun transactionDao(): TransactionDao
    abstract fun reviewDao(): ReviewDao
    abstract fun planningDao(): PlanningDao

    companion object {
        const val NAME = "spendsense.db"
    }
}

/**
 * Settings shared by the real (encrypted) database and test databases.
 * There is deliberately no destructive-migration fallback: a missing migration must fail
 * loudly rather than wipe the user's financial history.
 */
fun <T : RoomDatabase> RoomDatabase.Builder<T>.applySpendSenseConfig(): RoomDatabase.Builder<T> =
    addMigrations(*Migrations.ALL)
        .addCallback(
            object : RoomDatabase.Callback() {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    SeedData.seed(db)
                }
            },
        )
