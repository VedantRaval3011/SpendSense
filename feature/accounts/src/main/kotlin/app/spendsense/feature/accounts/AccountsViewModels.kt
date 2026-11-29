package app.spendsense.feature.accounts

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.repository.AccountRepository
import app.spendsense.core.domain.usecase.AccountRemoval
import app.spendsense.core.domain.usecase.AccountSaveResult
import app.spendsense.core.domain.usecase.AccountWithBalance
import app.spendsense.core.domain.usecase.ObserveAccountsUseCase
import app.spendsense.core.domain.usecase.RemoveAccountUseCase
import app.spendsense.core.domain.usecase.SaveAccountUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AccountsUiState(
    val active: List<AccountWithBalance> = emptyList(),
    val archived: List<AccountWithBalance> = emptyList(),
    val assetsMinor: Long = 0,
    val liabilitiesMinor: Long = 0,
    val netWorthMinor: Long = 0,
    val isLoading: Boolean = true,
)

@HiltViewModel
class AccountsViewModel @Inject constructor(observeAccounts: ObserveAccountsUseCase) : ViewModel() {
    val uiState: StateFlow<AccountsUiState> = observeAccounts(includeArchived = true).map { overview ->
        AccountsUiState(
            active = overview.accounts.filterNot { it.account.isArchived },
            archived = overview.accounts.filter { it.account.isArchived },
            assetsMinor = overview.assetsMinor,
            liabilitiesMinor = overview.liabilitiesMinor,
            netWorthMinor = overview.netWorthMinor,
            isLoading = false,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AccountsUiState())
}

data class AccountEditorUiState(
    val form: AccountForm? = null,
    val errors: List<AccountFormError> = emptyList(),
    val duplicateName: Boolean = false,
    val isSaving: Boolean = false,
    val finished: Boolean = false,
    /** Set after "Remove": deleted outright, or archived because it has transactions. */
    val removal: AccountRemoval? = null,
    val notFound: Boolean = false,
)

object AccountArgs {
    const val ACCOUNT_ID = "accountId"
}

@HiltViewModel
class AccountEditorViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val accounts: AccountRepository,
    private val saveAccount: SaveAccountUseCase,
    private val removeAccount: RemoveAccountUseCase,
) : ViewModel() {

    private val accountId: Long = savedState.get<Long>(AccountArgs.ACCOUNT_ID) ?: 0L
    private val state = MutableStateFlow(AccountEditorUiState())
    val uiState: StateFlow<AccountEditorUiState> = state.asStateFlow()

    init {
        viewModelScope.launch {
            if (accountId == 0L) {
                state.update { it.copy(form = AccountForm()) }
            } else {
                val account = accounts.get(accountId)
                state.update {
                    if (account == null) it.copy(notFound = true) else it.copy(form = AccountForm.from(account, accounts.transactionCount(accountId)))
                }
            }
        }
    }

    private fun edit(transform: AccountForm.() -> AccountForm) = state.update { s ->
        val form = s.form?.transform()
        s.copy(form = form, errors = if (s.errors.isEmpty()) s.errors else form?.validate().orEmpty(), duplicateName = false)
    }

    fun onNameChange(text: String) = edit { copy(name = text.take(AccountForm.MAX_NAME + 5)) }
    fun onTypeChange(type: AccountType) = edit { withType(type) }
    fun onInstitutionChange(text: String) = edit { copy(institution = text.take(40)) }
    fun onLastFourChange(text: String) = edit { copy(lastFour = text.filter(Char::isDigit).take(4)) }
    fun onOpeningAmountChange(text: String) = edit { copy(openingAmountText = text.filter { it.isDigit() || it == '.' || it == ',' }.take(16)) }
    fun onColorChange(argb: Long) = edit { copy(colorArgb = argb) }
    fun onArchivedChange(archived: Boolean) = edit { copy(isArchived = archived) }

    fun save() {
        val form = state.value.form ?: return
        val errors = form.validate()
        if (errors.isNotEmpty()) {
            state.update { it.copy(errors = errors) }
            return
        }
        state.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            when (saveAccount(form.toAccount())) {
                is AccountSaveResult.Saved -> state.update { it.copy(isSaving = false, finished = true) }
                AccountSaveResult.DuplicateName -> state.update { it.copy(isSaving = false, duplicateName = true) }
                AccountSaveResult.NameRequired -> state.update { it.copy(isSaving = false, errors = listOf(AccountFormError.NAME_REQUIRED)) }
            }
        }
    }

    fun remove() {
        if (accountId == 0L) return
        viewModelScope.launch {
            val result = removeAccount(accountId)
            state.update { it.copy(removal = result) }
        }
    }
}
