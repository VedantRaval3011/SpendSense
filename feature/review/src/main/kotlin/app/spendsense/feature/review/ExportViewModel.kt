package app.spendsense.feature.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.spendsense.core.domain.usecase.ExportTransactionsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

enum class ExportRange(val label: String) { ALL("All time"), THIS_MONTH("This month"), LAST_MONTH("Last month"), THIS_YEAR("This year"), CUSTOM("Choose dates") }

sealed interface ExportStage {
    data object Idle : ExportStage
    data object Preparing : ExportStage

    /** The CSV is ready; the screen asks where to save it, then calls [ExportViewModel.saved]. */
    data class Ready(val csv: String, val count: Int, val suggestedName: String) : ExportStage
    data class Saved(val count: Int, val fileName: String) : ExportStage
    data class Failed(val message: String) : ExportStage
}

data class ExportUiState(
    val range: ExportRange = ExportRange.ALL,
    val from: LocalDate,
    val to: LocalDate,
    val stage: ExportStage = ExportStage.Idle,
)

/**
 * Export: the CSV is built in memory, then written once to the file the user picks with the
 * system "Save as" screen. SpendSense keeps no copy.
 */
@HiltViewModel
class ExportViewModel @Inject constructor(
    private val export: ExportTransactionsUseCase,
    private val clock: Clock,
    private val zone: ZoneId,
) : ViewModel() {

    private val today get() = LocalDate.now(clock.withZone(zone))
    private val state = MutableStateFlow(ExportUiState(from = today.withDayOfMonth(1), to = today))
    val uiState: StateFlow<ExportUiState> = state.asStateFlow()

    fun setRange(range: ExportRange) = state.update { it.copy(range = range, stage = ExportStage.Idle) }
    fun setFrom(date: LocalDate) = state.update { it.copy(from = date, to = maxOf(date, it.to), stage = ExportStage.Idle) }
    fun setTo(date: LocalDate) = state.update { it.copy(to = date, from = minOf(date, it.from), stage = ExportStage.Idle) }

    fun prepare() {
        val s = state.value
        if (s.stage == ExportStage.Preparing) return
        val (from, to) = bounds(s)
        state.update { it.copy(stage = ExportStage.Preparing) }
        viewModelScope.launch {
            val result = runCatching { export(from, to) }.getOrElse {
                state.update { it.copy(stage = ExportStage.Failed("The export couldn't be prepared. Try again.")) }
                return@launch
            }
            if (result.count == 0) {
                state.update { it.copy(stage = ExportStage.Failed("No transactions in this period.")) }
                return@launch
            }
            val name = "spendsense-transactions-${from ?: result.from}-to-${to ?: result.to}.csv"
            state.update { it.copy(stage = ExportStage.Ready(result.csv, result.count, name)) }
        }
    }

    fun saved(fileName: String) = state.update { s ->
        val ready = s.stage as? ExportStage.Ready ?: return@update s
        s.copy(stage = ExportStage.Saved(ready.count, fileName))
    }

    fun failed(message: String) = state.update { it.copy(stage = ExportStage.Failed(message)) }

    /** The user closed "Save as" without choosing a place. */
    fun cancelled() = state.update { if (it.stage is ExportStage.Ready) it.copy(stage = ExportStage.Idle) else it }

    private fun bounds(s: ExportUiState): Pair<LocalDate?, LocalDate?> = when (s.range) {
        ExportRange.ALL -> null to null
        ExportRange.THIS_MONTH -> today.withDayOfMonth(1) to today
        ExportRange.LAST_MONTH -> today.minusMonths(1).withDayOfMonth(1).let { it to it.plusMonths(1).minusDays(1) }
        ExportRange.THIS_YEAR -> today.withDayOfYear(1) to today
        ExportRange.CUSTOM -> s.from to s.to
    }
}
