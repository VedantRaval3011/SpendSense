package app.spendsense.core.database

import androidx.room.migration.Migration

/**
 * Every schema change after version 1 adds a [Migration] here, and a migration test that
 * opens the previous exported schema (see core/database/schemas).
 */
internal object Migrations {
    val ALL: Array<Migration> = emptyArray()
}
