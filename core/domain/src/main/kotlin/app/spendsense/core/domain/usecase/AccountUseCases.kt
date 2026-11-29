package app.spendsense.core.domain.usecase

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.repository.AccountRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import javax.inject.Inject

data class AccountWithBalance(val account: Account, val balanceMinor: Long) {
    /** For cards and loans, the amount owed (positive), or 0 if in credit. */
    val amountOwedMinor: Long get() = if (account.type.isLiability && balanceMinor < 0) -balanceMinor else 0
}

data class AccountsOverview(val accounts: List<AccountWithBalance>) {
    /** Assets minus card and loan debt, across active accounts. */
    val netWorthMinor: Long get() = accounts.filterNot { it.account.isArchived }.sumOf { it.balanceMinor }
    val assetsMinor: Long get() = accounts.filter { !it.account.type.isLiability && !it.account.isArchived }.sumOf { it.balanceMinor }
    val liabilitiesMinor: Long get() = accounts.filter { it.account.type.isLiability && !it.account.isArchived }.sumOf { it.amountOwedMinor }
}

class ObserveAccountsUseCase @Inject constructor(private val accounts: AccountRepository) {
    operator fun invoke(includeArchived: Boolean = false): Flow<AccountsOverview> =
        combine(accounts.observeAccounts(includeArchived), accounts.observeBalances()) { list, balances ->
            AccountsOverview(list.map { AccountWithBalance(it, balances[it.id] ?: it.openingBalanceMinor) })
        }
}

sealed interface AccountSaveResult {
    data class Saved(val id: Long) : AccountSaveResult
    data object NameRequired : AccountSaveResult
    data object DuplicateName : AccountSaveResult
}

class SaveAccountUseCase @Inject constructor(private val accounts: AccountRepository) {
    suspend operator fun invoke(account: Account): AccountSaveResult {
        val name = account.name.trim()
        if (name.isEmpty()) return AccountSaveResult.NameRequired
        val clash = accounts.observeAccounts(includeArchived = true).first()
            .any { it.id != account.id && it.name.trim().equals(name, ignoreCase = true) }
        if (clash) return AccountSaveResult.DuplicateName
        val cleaned = account.copy(name = name)
        return if (account.id == 0L) {
            AccountSaveResult.Saved(accounts.insert(cleaned))
        } else {
            accounts.update(cleaned)
            AccountSaveResult.Saved(account.id)
        }
    }
}

enum class AccountRemoval { DELETED, ARCHIVED }

/**
 * Removes an account. One with transactions is archived instead of deleted: deleting it would
 * change the balances of other accounts it transferred money to or from.
 */
class RemoveAccountUseCase @Inject constructor(private val accounts: AccountRepository) {
    suspend operator fun invoke(id: Long): AccountRemoval =
        if (accounts.transactionCount(id) == 0) {
            accounts.delete(id)
            AccountRemoval.DELETED
        } else {
            accounts.setArchived(id, true)
            AccountRemoval.ARCHIVED
        }
}

