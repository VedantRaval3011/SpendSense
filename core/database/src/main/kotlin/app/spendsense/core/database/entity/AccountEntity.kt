package app.spendsense.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.spendsense.core.model.Account
import app.spendsense.core.model.AccountType

@Entity(
    tableName = "accounts",
    indices = [Index(value = ["institution", "last_four"])],
)
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "display_name") val displayName: String,
    val institution: String?,
    val type: AccountType,
    /** Last four digits only; never the full number. */
    @ColumnInfo(name = "last_four") val lastFour: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

fun AccountEntity.asExternalModel() = Account(
    id = id,
    displayName = displayName,
    institution = institution,
    type = type,
    lastFourDigits = lastFour,
)
