package app.spendsense.core.database

import dagger.Lazy
import javax.inject.Inject

/** Closes the open database before its files are deleted ("Delete all data"). */
class DatabaseCloser @Inject constructor(private val database: Lazy<SpendSenseDatabase>) {
    fun close() {
        runCatching { if (database.get().isOpen) database.get().close() }
    }
}
