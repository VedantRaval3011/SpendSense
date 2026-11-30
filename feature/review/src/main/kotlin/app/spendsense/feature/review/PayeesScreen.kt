package app.spendsense.feature.review

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.repository.CategoryRepository
import app.spendsense.core.domain.repository.MerchantRepository
import app.spendsense.core.ui.component.EmptyState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PayeeRow(val id: Long, val name: String, val decision: String, val times: Int)

@HiltViewModel
class PayeesViewModel @Inject constructor(
    private val merchants: MerchantRepository,
    categories: CategoryRepository,
) : ViewModel() {

    val rows: StateFlow<List<PayeeRow>> = combine(merchants.observePayeeMemories(), categories.observeAllCategories()) { memories, cats ->
        val names = cats.associate { it.id to it.name }
        memories.map { m ->
            val kind = ReviewQueueViewModel.choiceLabel(m.type, m.direction)
            val way = if (m.direction == Direction.DEBIT) "Paying them" else "Paid by them"
            PayeeRow(
                id = m.id,
                name = m.displayName ?: "Unnamed payee",
                decision = listOfNotNull("$way: $kind", m.categoryId?.let(names::get)).joinToString(" · "),
                times = m.timesConfirmed,
            )
        }.sortedBy { it.name.lowercase() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun forget(id: Long) = viewModelScope.launch { merchants.forgetPayee(id) }
}

/** What SpendSense learned from the user's choices, per payee; each can be forgotten. */
@Composable
fun PayeesScreen(onBack: () -> Unit, viewModel: PayeesViewModel = hiltViewModel()) {
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    BackScaffold("Remembered payees", onBack) { padding ->
        if (rows.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(padding)) {
                EmptyState(
                    title = "Nothing remembered yet",
                    message = "When you confirm or change a detected transaction, SpendSense remembers your choice for that person or shop.",
                )
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 16.dp)) {
                item {
                    Text(
                        "Forgetting a payee means the next transaction with them asks you again.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                items(rows, key = { it.id }) { row ->
                    ListItem(
                        headlineContent = { Text(row.name) },
                        supportingContent = { Text(row.decision + if (row.times > 1) " · chosen ${row.times} times" else "") },
                        trailingContent = { TextButton(onClick = { viewModel.forget(row.id) }) { Text("Forget") } },
                    )
                }
            }
        }
    }
}
