package app.spendsense.core.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import app.spendsense.core.domain.model.ApprovalMode
import app.spendsense.core.domain.repository.UserPreferences
import app.spendsense.core.domain.repository.UserPreferencesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Non-financial settings only. Financial data lives in the encrypted database.
 * Singleton because only one DataStore may be open per file.
 */
@Singleton
internal class DataStoreUserPreferencesRepository internal constructor(
    private val store: DataStore<Preferences>,
) : UserPreferencesRepository {

    @Inject
    constructor(@ApplicationContext context: Context) : this(
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("user_preferences") },
    )

    override val preferences: Flow<UserPreferences> = store.data.map { prefs ->
        UserPreferences(
            currencyCode = prefs[CURRENCY] ?: UserPreferences().currencyCode,
            appLockEnabled = prefs[APP_LOCK] ?: false,
            defaultAccountId = prefs[DEFAULT_ACCOUNT],
            notificationCaptureEnabled = prefs[CAPTURE_NOTIFICATIONS] ?: false,
            smsCaptureEnabled = prefs[CAPTURE_SMS] ?: false,
            pinnedAccountId = prefs[PINNED_ACCOUNT],
            lockTimeoutSeconds = prefs[LOCK_TIMEOUT] ?: 0,
            blockScreenshots = prefs[BLOCK_SCREENSHOTS] ?: false,
            approvalMode = prefs[APPROVAL_MODE]?.let { name -> ApprovalMode.entries.firstOrNull { it.name == name } } ?: ApprovalMode.OFF,
        )
    }

    override suspend fun setAppLockEnabled(enabled: Boolean) {
        store.edit { it[APP_LOCK] = enabled }
    }

    override suspend fun setNotificationCaptureEnabled(enabled: Boolean) {
        store.edit { it[CAPTURE_NOTIFICATIONS] = enabled }
    }

    override suspend fun setSmsCaptureEnabled(enabled: Boolean) {
        store.edit { it[CAPTURE_SMS] = enabled }
    }

    override suspend fun setPinnedAccount(accountId: Long?) {
        store.edit { if (accountId == null) it.remove(PINNED_ACCOUNT) else it[PINNED_ACCOUNT] = accountId }
    }

    override suspend fun setLockTimeoutSeconds(seconds: Int) {
        store.edit { it[LOCK_TIMEOUT] = seconds.coerceAtLeast(0) }
    }

    override suspend fun setApprovalMode(mode: ApprovalMode) {
        store.edit { it[APPROVAL_MODE] = mode.name }
    }

    override suspend fun setBlockScreenshots(enabled: Boolean) {
        store.edit { it[BLOCK_SCREENSHOTS] = enabled }
    }

    override suspend fun setDefaultAccount(accountId: Long?) {
        store.edit { prefs -> if (accountId == null) prefs.remove(DEFAULT_ACCOUNT) else prefs[DEFAULT_ACCOUNT] = accountId }
    }

    private companion object {
        val CURRENCY = stringPreferencesKey("currency_code")
        val APP_LOCK = booleanPreferencesKey("app_lock_enabled")
        val DEFAULT_ACCOUNT = longPreferencesKey("default_account_id")
        val CAPTURE_NOTIFICATIONS = booleanPreferencesKey("capture_notifications")
        val CAPTURE_SMS = booleanPreferencesKey("capture_sms")
        val LOCK_TIMEOUT = intPreferencesKey("lock_timeout_seconds")
        val PINNED_ACCOUNT = longPreferencesKey("pinned_account_id")
        val APPROVAL_MODE = stringPreferencesKey("approval_mode")
        val BLOCK_SCREENSHOTS = booleanPreferencesKey("block_screenshots")
    }
}
