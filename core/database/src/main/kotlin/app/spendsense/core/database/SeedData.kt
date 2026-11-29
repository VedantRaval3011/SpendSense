package app.spendsense.core.database

import androidx.sqlite.db.SupportSQLiteDatabase
import app.spendsense.core.model.DefaultCategories

/** Built-in data written when the database is first created. Safe to run more than once. */
internal object SeedData {

    fun seedCategories(db: SupportSQLiteDatabase) {
        DefaultCategories.all.forEachIndexed { index, category ->
            db.execSQL(
                "INSERT OR IGNORE INTO categories (system_key, name, kind, sort_order, is_archived) " +
                    "VALUES (?, ?, ?, ?, 0)",
                arrayOf<Any>(category.key, category.name, category.kind.name, index),
            )
        }
    }
}
