package app.spendsense.core.database

import android.content.Context
import androidx.room.Room
import app.spendsense.core.database.security.DatabaseKeyException
import app.spendsense.core.database.security.PassphraseStore
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/** Opens the on-device database, encrypted with SQLCipher (AES-256). */
object EncryptedDatabaseFactory {

    fun create(context: Context, passphrases: PassphraseStore): SpendSenseDatabase {
        val databaseFile = context.getDatabasePath(SpendSenseDatabase.NAME)
        if (databaseFile.exists() && !passphrases.hasKey()) {
            throw DatabaseKeyException("Encrypted database found without its key")
        }
        System.loadLibrary("sqlcipher")
        return Room.databaseBuilder(context, SpendSenseDatabase::class.java, SpendSenseDatabase.NAME)
            .openHelperFactory(SupportOpenHelperFactory(passphrases.getOrCreate()))
            .applySpendSenseConfig()
            .build()
    }
}
