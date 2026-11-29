package app.spendsense.foundation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.repository.CategoryRepository
import app.spendsense.core.domain.repository.TransactionRepository
import app.spendsense.core.domain.usecase.ObserveAccountsUseCase
import dagger.Lazy
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

sealed interface FoundationUiState {
    data object Loading : FoundationUiState

    data class Ready(
        val categoryCount: Int,
        val accountCount: Int,
        val transactionCount: Int,
        val reviewCount: Int,
    ) : FoundationUiState

    data class Failed(val reason: String) : FoundationUiState
}

/**
 * Proves the foundation works on a real phone: the encrypted database opens, is seeded, and
 * can be queried through the data layer. Replaced by the dashboard in step 1.6.
 */
@HiltViewModel
class FoundationViewModel @Inject constructor(
    // Lazy so that unwrapping the key and opening the database happen off the main thread,
    // and a key failure is shown on screen instead of crashing at injection time.
    private val categories: Lazy<CategoryRepository>,
    private val accounts: Lazy<ObserveAccountsUseCase>,
    private val transactions: Lazy<TransactionRepository>,
) : ViewModel() {

    val uiState: StateFlow<FoundationUiState> = flow<FoundationUiState> {
        emitAll(
            combine(
                categories.get().observeAllCategories(),
                accounts.get().invoke(),
                transactions.get().observeRecent(limit = MAX_COUNTED),
            ) { categoryList, overview, recent ->
                FoundationUiState.Ready(
                    categoryCount = categoryList.size,
                    accountCount = overview.accounts.size,
                    transactionCount = recent.size,
                    reviewCount = recent.count { it.status == TransactionStatus.PENDING_REVIEW },
                )
            },
        )
    }
        .flowOn(Dispatchers.IO)
        .catch { emit(FoundationUiState.Failed(it.message ?: it::class.java.simpleName)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FoundationUiState.Loading)

    private companion object {
        const val MAX_COUNTED = 10_000
    }
}
