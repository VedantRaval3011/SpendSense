package app.spendsense.core.database.di

import android.content.Context
import app.spendsense.core.database.EncryptedDatabaseFactory
import app.spendsense.core.database.SpendSenseDatabase
import app.spendsense.core.database.dao.AccountDao
import app.spendsense.core.database.dao.CategoryCorrectionDao
import app.spendsense.core.database.dao.CategoryDao
import app.spendsense.core.database.dao.ImportBatchDao
import app.spendsense.core.database.dao.MerchantDao
import app.spendsense.core.database.dao.TransactionDao
import app.spendsense.core.database.security.AndroidKeystoreKeyWrapper
import app.spendsense.core.database.security.PassphraseStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal object DatabaseModule {

    @Provides
    @Singleton
    fun providesPassphraseStore(@ApplicationContext context: Context): PassphraseStore =
        PassphraseStore(
            // noBackupFilesDir is excluded from cloud and device-transfer backups.
            file = File(context.noBackupFilesDir, "database.key"),
            wrapper = AndroidKeystoreKeyWrapper(),
        )

    @Provides
    @Singleton
    fun providesDatabase(
        @ApplicationContext context: Context,
        passphrases: PassphraseStore,
    ): SpendSenseDatabase = EncryptedDatabaseFactory.create(context, passphrases)

    @Provides
    fun providesTransactionDao(db: SpendSenseDatabase): TransactionDao = db.transactionDao()

    @Provides
    fun providesCategoryDao(db: SpendSenseDatabase): CategoryDao = db.categoryDao()

    @Provides
    fun providesMerchantDao(db: SpendSenseDatabase): MerchantDao = db.merchantDao()

    @Provides
    fun providesAccountDao(db: SpendSenseDatabase): AccountDao = db.accountDao()

    @Provides
    fun providesImportBatchDao(db: SpendSenseDatabase): ImportBatchDao = db.importBatchDao()

    @Provides
    fun providesCategoryCorrectionDao(db: SpendSenseDatabase): CategoryCorrectionDao = db.categoryCorrectionDao()
}
