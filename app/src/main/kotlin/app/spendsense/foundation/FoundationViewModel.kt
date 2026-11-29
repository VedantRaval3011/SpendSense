package app.spendsense.foundation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.spendsense.core.database.SpendSenseDatabase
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
 * Proves the foundation works on a real phone: the encrypted database opens, is seeded,
 * and can be queried. Replaced by the dashboard once repositories exist (Phase 1, step 3).
 */
@HiltViewModel
class FoundationViewModel @Inject constructor(
    // Lazy so that key unwrapping and database opening happen off the main thread,
    // and a key failure is shown on screen instead of crashing at injection time.
    database: Lazy<SpendSenseDatabase>,
) : ViewModel() {

    val uiState: StateFlow<FoundationUiState> = flow {
        val db = database.get()
        emitAll(
            combine(
                db.categoryDao().observeAll(),
                db.accountDao().observeActive(),
                db.transactionDao().observeVisibleCount(),
                db.reviewDao().observeOpenCount(),
            ) { categories, accounts, transactions, review ->
                FoundationUiState.Ready(categories.size, accounts.size, transactions, review)
            },
        )
    }
        .flowOn(Dispatchers.IO)
        .catch { emit(FoundationUiState.Failed(it.message ?: it::class.java.simpleName)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FoundationUiState.Loading)
}
