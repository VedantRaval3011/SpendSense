package app.spendsense.core.data.di

import app.spendsense.core.data.repository.DataStoreImportLayoutRepository
import app.spendsense.core.data.repository.DataStoreUserPreferencesRepository
import app.spendsense.core.data.repository.RoomAccountRepository
import app.spendsense.core.data.repository.RoomCategoryRepository
import app.spendsense.core.data.repository.RoomMerchantRepository
import app.spendsense.core.data.repository.RoomImportRepository
import app.spendsense.core.data.repository.RoomReviewRepository
import app.spendsense.core.data.repository.RoomTransactionRepository
import app.spendsense.core.domain.repository.AccountRepository
import app.spendsense.core.domain.repository.CategoryRepository
import app.spendsense.core.domain.repository.MerchantRepository
import app.spendsense.core.data.AndroidDataEraser
import app.spendsense.core.domain.repository.DataEraser
import app.spendsense.core.domain.repository.ImportLayoutRepository
import app.spendsense.core.domain.repository.ImportRepository
import app.spendsense.core.domain.repository.ReviewRepository
import app.spendsense.core.domain.repository.TransactionRepository
import app.spendsense.core.domain.repository.UserPreferencesRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import java.time.ZoneId
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal abstract class DataModule {

    @Binds
    abstract fun bindsAccountRepository(impl: RoomAccountRepository): AccountRepository

    @Binds
    abstract fun bindsCategoryRepository(impl: RoomCategoryRepository): CategoryRepository

    @Binds
    abstract fun bindsTransactionRepository(impl: RoomTransactionRepository): TransactionRepository

    @Binds
    abstract fun bindsMerchantRepository(impl: RoomMerchantRepository): MerchantRepository

    @Binds
    abstract fun bindsReviewRepository(impl: RoomReviewRepository): ReviewRepository

    @Binds
    abstract fun bindsImportRepository(impl: RoomImportRepository): ImportRepository

    @Binds
    abstract fun bindsImportLayoutRepository(impl: DataStoreImportLayoutRepository): ImportLayoutRepository

    @Binds
    abstract fun bindsDataEraser(impl: AndroidDataEraser): DataEraser

    @Binds
    abstract fun bindsUserPreferencesRepository(impl: DataStoreUserPreferencesRepository): UserPreferencesRepository

    companion object {
        @Provides
        @Singleton
        fun providesClock(): Clock = Clock.systemUTC()

        /** Not a singleton: picks up a time-zone change the next time a screen is created. */
        @Provides
        fun providesZoneId(): ZoneId = ZoneId.systemDefault()
    }
}
