package app.spendsense.feature.accounts

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.Money

enum class AccountFormError { NAME_REQUIRED, NAME_TOO_LONG, LAST_FOUR_INVALID, OPENING_BALANCE_INVALID }

/**
 * The account editor's fields. For cards and loans the user enters the amount owed as a positive
 * number; it is stored as a negative opening balance (see Ledger).
 */
data class AccountForm(
    val id: Long = 0,
    val name: String = "",
    val type: AccountType = AccountType.SAVINGS,
    val institution: String = "",
    val lastFour: String = "",
    val openingAmountText: String = "",
    val colorArgb: Long? = null,
    val iconKey: String? = null,
    val isArchived: Boolean = false,
    /** Accounts that already have transactions can't change type (card payments depend on it). */
    val typeLocked: Boolean = false,
) {
    val isNew: Boolean get() = id == 0L

    val openingLabel: String get() = if (type.isLiability) "Amount owed when you start tracking" else "Opening balance"

    fun validate(): List<AccountFormError> = buildList {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) add(AccountFormError.NAME_REQUIRED)
        if (trimmed.length > MAX_NAME) add(AccountFormError.NAME_TOO_LONG)
        if (lastFour.isNotEmpty() && !lastFour.matches(Regex("""\d{4}"""))) add(AccountFormError.LAST_FOUR_INVALID)
        if (openingAmountText.isNotBlank() && Money.parseMajor(openingAmountText) == null) add(AccountFormError.OPENING_BALANCE_INVALID)
    }

    fun withType(newType: AccountType): AccountForm = if (typeLocked) this else copy(type = newType)

    fun toAccount(): Account {
        check(validate().isEmpty()) { "Form is not valid" }
        val amount = if (openingAmountText.isBlank()) 0L else Money.parseMajor(openingAmountText)!!.minorUnits
        return Account(
            id = id,
            name = name.trim(),
            type = type,
            institution = institution.trim().ifEmpty { null },
            lastFourDigits = lastFour.ifEmpty { null },
            openingBalanceMinor = if (type.isLiability) -amount else amount,
            iconKey = iconKey,
            colorArgb = colorArgb,
            isArchived = isArchived,
        )
    }

    companion object {
        const val MAX_NAME = 40

        fun from(account: Account, transactionCount: Int): AccountForm {
            val owed = if (account.type.isLiability) -account.openingBalanceMinor else account.openingBalanceMinor
            return AccountForm(
                id = account.id,
                name = account.name,
                type = account.type,
                institution = account.institution.orEmpty(),
                lastFour = account.lastFourDigits.orEmpty(),
                openingAmountText = if (owed == 0L) "" else formatInput(owed),
                colorArgb = account.colorArgb,
                iconKey = account.iconKey,
                isArchived = account.isArchived,
                typeLocked = transactionCount > 0,
            )
        }

        private fun formatInput(minor: Long): String {
            val sign = if (minor < 0) "-" else ""
            val abs = kotlin.math.abs(minor)
            val paise = abs % 100
            return sign + if (paise == 0L) "${abs / 100}" else "${abs / 100}.${paise.toString().padStart(2, '0')}"
        }
    }
}

fun accountTypeLabel(type: AccountType): String = when (type) {
    AccountType.SAVINGS -> "Savings"
    AccountType.CURRENT -> "Current"
    AccountType.CASH -> "Cash wallet"
    AccountType.CREDIT_CARD -> "Credit card"
    AccountType.LOAN -> "Loan"
    AccountType.OTHER -> "Other"
}
