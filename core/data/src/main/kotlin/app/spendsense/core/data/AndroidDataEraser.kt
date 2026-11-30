package app.spendsense.core.data

import android.content.Context
import app.spendsense.core.database.SpendSenseDatabase
import app.spendsense.core.domain.repository.DataEraser
import app.spendsense.core.security.PassphraseStore
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Delete all data". Order matters: the database is closed and deleted, then its key file and
 * the Keystore key are destroyed (so even a leftover copy of the database could never be
 * decrypted), then settings and caches. The caller restarts the app straight after.
 */
@Singleton
internal class AndroidDataEraser @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: Lazy<SpendSenseDatabase>,
    private val passphrases: PassphraseStore,
) : DataEraser {

    override suspend fun eraseEverything() = withContext(Dispatchers.IO) {
        runCatching { database.get().close() }
        context.deleteDatabase(SpendSenseDatabase.NAME)
        passphrases.destroy()
        File(context.filesDir, "datastore").deleteRecursively()
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        Unit
    }
}
