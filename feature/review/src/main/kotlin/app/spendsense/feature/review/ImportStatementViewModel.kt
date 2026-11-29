package app.spendsense.feature.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.ImportHistory
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.repository.AccountRepository
import app.spendsense.core.domain.repository.ImportRepository
import app.spendsense.core.domain.usecase.ImportDetectionsUseCase
import app.spendsense.core.domain.usecase.ImportSummary
import app.spendsense.core.parser.statement.StatementParser
import app.spendsense.core.parser.statement.StatementReadResult
import app.spendsense.core.parser.statement.StatementRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** What the file contains, shown before anything is saved. */
data class StatementPreview(
    val fileName: String,
    val columns: List<Pair<String, String>>,
    val rowCount: Int,
    val skippedLines: Int,
    val from: LocalDate,
    val to: LocalDate,
    val totalOutMinor: Long,
    val totalInMinor: Long,
    val sample: List<StatementRow>,
)

sealed interface ImportStage {
    data object ChooseFile : ImportStage
    data object Reading : ImportStage
    data class Preview(val preview: StatementPreview) : ImportStage
    data class Importing(val done: Int, val total: Int) : ImportStage
    data class Finished(val summary: ImportSummary) : ImportStage
    data class Failed(val message: String) : ImportStage
}

data class ImportUiState(
    val stage: ImportStage = ImportStage.ChooseFile,
    val accounts: List<Account> = emptyList(),
    val accountId: Long? = null,
    val history: List<ImportHistory> = emptyList(),
)

/**
 * Statement import: pick a CSV file and the account it belongs to, check the preview, import.
 * The file is read once into memory and never copied; only the transactions are saved.
 * Needs no permission: the system file picker grants access to the one chosen file.
 */
@HiltViewModel
class ImportStatementViewModel internal constructor(
    accounts: AccountRepository,
    imports: ImportRepository,
    private val importDetections: ImportDetectionsUseCase,
    zone: ZoneId,
    private val parseDispatcher: CoroutineDispatcher,
) : ViewModel() {

    @Inject
    constructor(
        accounts: AccountRepository,
        imports: ImportRepository,
        importDetections: ImportDetectionsUseCase,
        zone: ZoneId,
    ) : this(accounts, imports, importDetections, zone, Dispatchers.Default)

    private val parser = StatementParser(zone)
    private val local = MutableStateFlow(ImportUiState())
    private var rows: List<StatementRow> = emptyList()

    val uiState: StateFlow<ImportUiState> = combine(
        local,
        accounts.observeAccounts(includeArchived = false),
        imports.observeImports(),
    ) { state, accountList, history ->
        state.copy(
            accounts = accountList,
            accountId = state.accountId?.takeIf { id -> accountList.any { it.id == id } } ?: accountList.singleOrNull()?.id,
            history = history.filter { it.sourceType == SourceType.CSV_IMPORT }.take(HISTORY),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ImportUiState())

    fun onAccountChange(id: Long) = local.update { it.copy(accountId = id) }

    /** [read] returns the file's bytes; it runs off the main thread in the screen. */
    fun onFileChosen(fileName: String, read: suspend () -> ByteArray) {
        local.update { it.copy(stage = ImportStage.Reading) }
        viewModelScope.launch {
            val bytes = runCatching { read() }.getOrElse {
                local.update { s -> s.copy(stage = ImportStage.Failed("The file could not be opened.")) }
                return@launch
            }
            val stage = withContext(parseDispatcher) { preview(fileName, bytes) }
            local.update { it.copy(stage = stage) }
        }
    }

    fun import() {
        val state = uiState.value
        val preview = (state.stage as? ImportStage.Preview)?.preview ?: return
        val accountId = state.accountId ?: return
        val toImport = rows
        local.update { it.copy(stage = ImportStage.Importing(0, toImport.size)) }
        viewModelScope.launch {
            val summary = importDetections(
                source = SourceType.CSV_IMPORT,
                label = preview.fileName,
                skippedLines = preview.skippedLines,
                detectionsFor = { importId -> parser.detections(toImport, accountId, importId, preview.fileName) },
                onProgress = { done, total -> if (done % PROGRESS_STEP == 0 || done == total) local.update { it.copy(stage = ImportStage.Importing(done, total)) } },
            )
            rows = emptyList()
            local.update { it.copy(stage = ImportStage.Finished(summary)) }
        }
    }

    fun startOver() {
        rows = emptyList()
        local.update { it.copy(stage = ImportStage.ChooseFile) }
    }

    private fun preview(fileName: String, bytes: ByteArray): ImportStage {
        if (bytes.size > MAX_BYTES) return ImportStage.Failed("This file is too large. Export a shorter period (up to about a year) and try again.")
        return when (val result = parser.readFile(bytes)) {
            StatementReadResult.NotAStatement -> ImportStage.Failed(
                "No statement found in this file. SpendSense reads CSV and Excel (.xls, .xlsx) statements that have a date column " +
                    "and debit/credit or amount columns. PDF statements aren't supported yet.",
            )
            StatementReadResult.Unreadable -> ImportStage.Failed(
                "This file couldn't be read. It may be damaged or password-protected. Download it again without a password, " +
                    "or open it in a spreadsheet app and save it as CSV or .xlsx.",
            )
            is StatementReadResult.Read -> {
                if (result.rows.isEmpty()) return ImportStage.Failed("The statement has a header but no transaction lines.")
                rows = result.rows
                val headers = result.headers
                fun name(i: Int?) = i?.let { headers.getOrNull(it) }
                val m = result.mapping
                ImportStage.Preview(
                    StatementPreview(
                        fileName = fileName,
                        columns = listOfNotNull(
                            name(m.date)?.let { "Date" to it },
                            name(m.description)?.let { "Description" to it },
                            name(m.debit)?.let { "Money out" to it },
                            name(m.credit)?.let { "Money in" to it },
                            name(m.amount)?.let { "Amount" to it },
                            name(m.drCr)?.let { "Debit / credit" to it },
                            name(m.reference)?.let { "Reference" to it },
                        ),
                        rowCount = result.rows.size,
                        skippedLines = result.skippedLines,
                        from = result.rows.minOf { it.date },
                        to = result.rows.maxOf { it.date },
                        totalOutMinor = result.rows.filter { it.direction == Direction.DEBIT }.sumOf { it.amountMinor },
                        totalInMinor = result.rows.filter { it.direction == Direction.CREDIT }.sumOf { it.amountMinor },
                        sample = result.rows.take(SAMPLE),
                    ),
                )
            }
        }
    }

    companion object {
        /** 10 MB: years of statement lines, even as an .xls. */
        const val MAX_BYTES = 10 * 1024 * 1024
        private const val SAMPLE = 5
        private const val HISTORY = 10
        private const val PROGRESS_STEP = 10
    }
}
