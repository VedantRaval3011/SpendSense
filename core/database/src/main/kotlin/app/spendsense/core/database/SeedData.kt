package app.spendsense.core.database

import androidx.sqlite.db.SupportSQLiteDatabase
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.DefaultAccounts
import app.spendsense.core.domain.model.DefaultCategories
import app.spendsense.core.domain.model.Money

/** Built-in data written when the database is first created. Every statement is idempotent. */
internal object SeedData {

    fun seed(db: SupportSQLiteDatabase, nowMillis: Long = System.currentTimeMillis()) {
        seedCategories(db)
        seedCashAccount(db, nowMillis)
    }

    private fun seedCategories(db: SupportSQLiteDatabase) {
        DefaultCategories.all.forEachIndexed { index, category ->
            db.execSQL(
                "INSERT OR IGNORE INTO categories (name, kind, icon_key, color_argb, system_key, sort_order, is_archived) " +
                    "VALUES (?, ?, ?, ?, ?, ?, 0)",
                arrayOf<Any>(category.name, category.kind.name, category.iconKey, category.colorArgb, category.key, index),
            )
            category.subcategories.forEachIndexed { subIndex, sub ->
                db.execSQL(
                    "INSERT OR IGNORE INTO subcategories (category_id, name, icon_key, color_argb, system_key, sort_order, is_archived) " +
                        "SELECT id, ?, NULL, NULL, ?, ?, 0 FROM categories WHERE system_key = ?",
                    arrayOf<Any>(sub.name, sub.key, subIndex, category.key),
                )
            }
        }
    }

    private fun seedCashAccount(db: SupportSQLiteDatabase, nowMillis: Long) {
        db.execSQL(
            "INSERT INTO accounts (name, type, institution, last_four, opening_balance_minor, currency, icon_key, " +
                "color_argb, sort_order, is_archived, created_at, updated_at) " +
                "SELECT ?, ?, NULL, NULL, 0, ?, 'payments', NULL, 0, 0, ?, ? " +
                "WHERE NOT EXISTS (SELECT 1 FROM accounts)",
            arrayOf<Any>(DefaultAccounts.CASH_NAME, AccountType.CASH.name, Money.DEFAULT_CURRENCY, nowMillis, nowMillis),
        )
    }
}
