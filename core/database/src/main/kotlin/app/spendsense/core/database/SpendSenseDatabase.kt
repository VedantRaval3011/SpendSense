package app.spendsense.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase
import app.spendsense.core.database.dao.AccountDao
import app.spendsense.core.database.dao.CategoryCorrectionDao
import app.spendsense.core.database.dao.CategoryDao
import app.spendsense.core.database.dao.ImportBatchDao
import app.spendsense.core.database.dao.MerchantDao
import app.spendsense.core.database.dao.TransactionDao
import app.spendsense.core.database.entity.AccountEntity
import app.spendsense.core.database.entity.CategoryCorrectionEntity
import app.spendsense.core.database.entity.CategoryEntity
import app.spendsense.core.database.entity.ImportBatchEntity
import app.spendsense.core.database.entity.MerchantAliasEntity
import app.spendsense.core.database.entity.MerchantEntity
import app.spendsense.core.database.entity.TransactionEntity
import app.spendsense.core.database.entity.TransactionObservationEntity

@Database(
    entities = [
        AccountEntity::class,
        CategoryEntity::class,
        MerchantEntity::class,
        MerchantAliasEntity::class,
        TransactionEntity::class,
        TransactionObservationEntity::class,
        ImportBatchEntity::class,
        CategoryCorrectionEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class SpendSenseDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun categoryDao(): CategoryDao
    abstract fun merchantDao(): MerchantDao
    abstract fun transactionDao(): TransactionDao
    abstract fun importBatchDao(): ImportBatchDao
    abstract fun categoryCorrectionDao(): CategoryCorrectionDao

    companion object {
        const val NAME = "spendsense.db"
    }
}

/**
 * Settings shared by the real (encrypted) database and test databases.
 * There is deliberately no destructive-migration fallback: a missing migration must
 * fail loudly rather than wipe the user's financial history.
 */
fun <T : RoomDatabase> RoomDatabase.Builder<T>.applySpendSenseConfig(): RoomDatabase.Builder<T> =
    addMigrations(*Migrations.ALL)
        .addCallback(
            object : RoomDatabase.Callback() {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    SeedData.seedCategories(db)
                }
            },
        )
