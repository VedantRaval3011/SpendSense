package app.spendsense.core.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.spendsense.core.database.entity.PayeeMemoryEntity
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.TransactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * Phones already have a version-1 database with the user's data. This builds one exactly as
 * version 1 was (from the committed schema), fills it, then opens it with the current code:
 * Room runs the automatic migration and fails if the result differs from the expected schema.
 */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun createVersion1(file: File) {
        val schema = JSONObject(File("schemas/app.spendsense.core.database.SpendSenseDatabase/1.json").readText()).getJSONObject("database")
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        db.execSQL("PRAGMA foreign_keys = OFF")
        val entities = schema.getJSONArray("entities")
        val tableFields = mutableMapOf<String, List<JSONObject>>()
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
            entity.optJSONArray("indices")?.let { indices ->
                for (j in 0 until indices.length()) db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
            val fields = entity.getJSONArray("fields")
            tableFields[table] = (0 until fields.length()).map { fields.getJSONObject(it) }
        }
        val setup = schema.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
        // The user's data: a merchant and an account (every required column filled).
        db.execSQL("INSERT INTO merchants (id, name, normalized_key, created_at) VALUES (7, 'Swiggy', 'swiggy', 1)")
        val accountColumns = tableFields.getValue("accounts").filter { it.optBoolean("notNull") && it.getString("columnName") != "id" }
        val values = accountColumns.map { if (it.getString("affinity") == "TEXT") "'SAVINGS'" else "0" }
        db.execSQL("INSERT INTO accounts (id, ${accountColumns.joinToString { it.getString("columnName") }}) VALUES (3, ${values.joinToString()})")
        db.version = 1
        db.close()
    }

    @Test
    fun version1DataSurvivesTheMoveToVersion2() = runTest {
        val name = "migration-test.db"
        context.deleteDatabase(name)
        createVersion1(context.getDatabasePath(name).apply { parentFile?.mkdirs() })

        val db = Room.databaseBuilder(context, SpendSenseDatabase::class.java, name).allowMainThreadQueries().build()
        try {
            // Opening runs the migration and Room's schema check.
            val merchant = assertNotNull(db.merchantDao().getByKey("swiggy"), "Existing merchants are kept")
            assertEquals(7L, merchant.id)
            db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM accounts").use { c ->
                c.moveToFirst()
                assertEquals(1, c.getInt(0), "Existing accounts are kept")
            }
            // The new table works.
            db.merchantDao().upsertPayeeMemory(
                PayeeMemoryEntity(merchantId = 7, direction = Direction.DEBIT, type = TransactionType.EXPENSE, categoryId = null, subcategoryId = null, displayName = "Swiggy", timesConfirmed = 1, lastConfirmedAt = 1),
            )
            assertEquals(TransactionType.EXPENSE, db.merchantDao().payeeMemory(7, "DEBIT")?.type)
            assertEquals(1, db.merchantDao().observePayeeMemories().first().size)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
