package app.spendsense.core.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import app.spendsense.core.domain.repository.ImportLayoutRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** Remembered statement layouts: column positions per layout hash. No statement content. */
@Singleton
internal class DataStoreImportLayoutRepository internal constructor(
    private val store: DataStore<Preferences>,
) : ImportLayoutRepository {

    @Inject
    constructor(@ApplicationContext context: Context) : this(
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("import_layouts") },
    )

    override suspend fun layout(signature: String): String? = store.data.first()[key(signature)]

    override suspend fun saveLayout(signature: String, encoded: String) {
        if (signature.isBlank()) return
        store.edit { it[key(signature)] = encoded }
    }

    private fun key(signature: String) = stringPreferencesKey("layout_$signature")
}
