package app.spendsense.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: AccountType,
    val institution: String?,
    /** Last four digits only; never the full number. */
    @ColumnInfo(name = "last_four") val lastFour: String?,
    /** Signed: debt on a card or loan is negative. */
    @ColumnInfo(name = "opening_balance_minor") val openingBalanceMinor: Long,
    val currency: String,
    @ColumnInfo(name = "icon_key") val iconKey: String?,
    @ColumnInfo(name = "color_argb") val colorArgb: Long?,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "is_archived") val isArchived: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

fun AccountEntity.asExternalModel() = Account(
    id = id,
    name = name,
    type = type,
    institution = institution,
    lastFourDigits = lastFour,
    openingBalanceMinor = openingBalanceMinor,
    currencyCode = currency,
    iconKey = iconKey,
    colorArgb = colorArgb,
    isArchived = isArchived,
)

fun Account.asEntity(sortOrder: Int, createdAt: Long, updatedAt: Long) = AccountEntity(
    id = id,
    name = name,
    type = type,
    institution = institution,
    lastFour = lastFourDigits,
    openingBalanceMinor = openingBalanceMinor,
    currency = currencyCode,
    iconKey = iconKey,
    colorArgb = colorArgb,
    sortOrder = sortOrder,
    isArchived = isArchived,
    createdAt = createdAt,
    updatedAt = updatedAt,
)
