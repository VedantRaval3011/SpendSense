package app.spendsense.feature.accounts

import androidx.lifecycle.SavedStateHandle
import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.repository.NewSource
import app.spendsense.core.domain.usecase.AccountRemoval
import app.spendsense.core.domain.usecase.ObserveAccountsUseCase
import app.spendsense.core.domain.usecase.RemoveAccountUseCase
import app.spendsense.core.domain.usecase.SaveAccountUseCase
import app.spendsense.core.testing.FakeAccountRepository
import app.spendsense.core.testing.FakeTransactionRepository
import app.spendsense.core.testing.MainDispatcherRule
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AccountEditorViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val cash = Account(1, "Cash", AccountType.CASH)
    private val transactions = FakeTransactionRepository()
    private val accounts = FakeAccountRepository(listOf(cash), transactions)

    private fun editor(id: Long = 0) = AccountEditorViewModel(
        SavedStateHandle(mapOf(AccountArgs.ACCOUNT_ID to id)),
        accounts,
        SaveAccountUseCase(accounts),
        RemoveAccountUseCase(accounts),
    )

    @Test
    fun createsACreditCardWithOutstandingDebt() = runTest(UnconfinedTestDispatcher()) {
        val vm = editor()
        vm.onNameChange("ICICI Card")
        vm.onTypeChange(AccountType.CREDIT_CARD)
        vm.onLastFourChange("12-34x5")
        vm.onOpeningAmountChange("8,000")
        vm.save()

        assertTrue(vm.uiState.value.finished)
        val card = accounts.items.value.values.first { it.name == "ICICI Card" }
        assertEquals("1234", card.lastFourDigits)
        assertEquals(-800_000L, card.openingBalanceMinor)
    }

    @Test
    fun duplicateNamesAreRejected() = runTest(UnconfinedTestDispatcher()) {
        val vm = editor()
        vm.onNameChange("cash")
        vm.save()
        assertTrue(vm.uiState.value.duplicateName)
        assertEquals(1, accounts.items.value.size)
    }

    @Test
    fun usedAccountIsArchivedAndItsTypeLocked() = runTest(UnconfinedTestDispatcher()) {
        transactions.insert(
            Transaction(0, TransactionType.EXPENSE, Direction.DEBIT, Money(100), Instant.EPOCH, accountId = 1),
            NewSource(SourceType.MANUAL, "f"),
        )
        val vm = editor(1)
        assertTrue(vm.uiState.value.form!!.typeLocked)
        vm.onTypeChange(AccountType.SAVINGS)
        assertEquals(AccountType.CASH, vm.uiState.value.form!!.type)

        vm.remove()
        assertEquals(AccountRemoval.ARCHIVED, vm.uiState.value.removal)
        assertTrue(accounts.get(1)!!.isArchived)
    }

    @Test
    fun listSeparatesArchivedAccounts() = runTest(UnconfinedTestDispatcher()) {
        accounts.insert(Account(0, "Old wallet", AccountType.CASH, isArchived = true))
        val vm = AccountsViewModel(ObserveAccountsUseCase(accounts))
        backgroundScope.launch { vm.uiState.collect {} }
        val state = vm.uiState.filter { !it.isLoading }.first()
        assertEquals(listOf("Cash"), state.active.map { it.account.name })
        assertEquals(listOf("Old wallet"), state.archived.map { it.account.name })
    }
}
