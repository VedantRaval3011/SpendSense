package app.spendsense.feature.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.ImportHistory
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.repository.AccountRepository
import app.spendsense.core.domain.repository.ImportLayoutRepository
import app.spendsense.core.domain.repository.ImportRepository
import app.spendsense.core.domain.usecase.ImportDetectionsUseCase
import app.spendsense.core.domain.usecase.ImportSummary
import app.spendsense.core.parser.statement.ColumnInfo
import app.spendsense.core.parser.statement.ColumnMapping
import app.spendsense.core.parser.statement.ColumnRole
import app.spendsense.core.parser.statement.InferenceReport
import app.spendsense.core.parser.statement.Protection
import app.spendsense.core.parser.statement.StatementParser
import app.spendsense.core.parser.statement.StatementReadResult
import app.spendsense.core.parser.statement.StatementRow
import app.spendsense.core.parser.statement.Table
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

/** The file as read, plus what the user can change about how it is read. */
data class StatementLayout(
    val fileName: String,
    val columns: List<ColumnInfo>,
    /** Which column each role uses; roles not in the map aren't in this file. */
    val choices: Map<ColumnRole, Int>,
    val warnings: List<String>,
)

/** What the file contains, shown before anything is saved. */
data class StatementPreview(
    val layout: StatementLayout,
    val rowCount: Int,
    val skippedLines: Int,
    val from: LocalDate,
    val to: LocalDate,
    val totalOutMinor: Long,
    val totalInMinor: Long,
    val sample: List<StatementRow>,
    val report: InferenceReport,
) {
    val fileName: String get() = layout.fileName

    /** Role → header, for the "columns found" list. */
    val columns: List<Pair<String, String>>
        get() = layout.choices.entries.sortedBy { it.key.ordinal }.map { (role, i) -> roleLabel(role) to (layout.columns.getOrNull(i)?.label ?: "?") }
}

sealed interface ImportStage {
    data object ChooseFile : ImportStage
    data object Reading : ImportStage
    data class Preview(val preview: StatementPreview) : ImportStage

    /** Dates and amounts were found but the columns need the user's choice before anything can be read. */
    data class ChooseColumns(val layout: StatementLayout) : ImportStage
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

fun roleLabel(role: ColumnRole): String = when (role) {
    ColumnRole.DATE -> "Date"
    ColumnRole.DESCRIPTION -> "Description"
    ColumnRole.MONEY_OUT -> "Money out"
    ColumnRole.MONEY_IN -> "Money in"
    ColumnRole.AMOUNT -> "Amount"
    ColumnRole.DEBIT_CREDIT -> "Debit / credit"
    ColumnRole.REFERENCE -> "Reference"
    ColumnRole.BALANCE -> "Balance"
}

/**
 * Statement import: pick a file (CSV, .xls, .xlsx) and the account it belongs to, check the
 * preview, import. The layout is worked out from the cells and checked against the balance; the
 * user can change any column in the preview, and the layout they import with is remembered for
 * the next file with the same columns. The file is read into memory once and never copied.
 */
@HiltViewModel
class ImportStatementViewModel internal constructor(
    accounts: AccountRepository,
    imports: ImportRepository,
    private val layouts: ImportLayoutRepository,
    private val importDetections: ImportDetectionsUseCase,
    zone: ZoneId,
    private val parseDispatcher: CoroutineDispatcher,
) : ViewModel() {

    @Inject
    constructor(
        accounts: AccountRepository,
        imports: ImportRepository,
        layouts: ImportLayoutRepository,
        importDetections: ImportDetectionsUseCase,
        zone: ZoneId,
    ) : this(accounts, imports, layouts, importDetections, zone, Dispatchers.Default)

    private val parser = StatementParser(zone)
    private val local = MutableStateFlow(ImportUiState())

    /** The current file, kept in memory only while this screen is open. */
    private var table: Table = emptyList()
    private var signature = ""
    private var mapping: ColumnMapping? = null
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
            if (bytes.size > MAX_BYTES) {
                local.update { it.copy(stage = ImportStage.Failed("This file is too large. Export a shorter period (up to about a year) and try again.")) }
                return@launch
            }
            val first = withContext(parseDispatcher) { parser.readFile(bytes) }
            // Same columns as a file imported before: use the layout the user confirmed then.
            val sig = (first as? StatementReadResult.Read)?.layoutSignature ?: (first as? StatementReadResult.NeedsMapping)?.layoutSignature
            val saved = sig?.takeIf { it.isNotEmpty() }?.let { layouts.layout(it) }?.let(ColumnMapping::decode)
            val result = if (saved != null) withContext(parseDispatcher) { parser.readFile(bytes) { s -> saved.takeIf { s == sig } } } else first
            local.update { it.copy(stage = stageFor(fileName, result)) }
        }
    }

    /** The user picked a different column for [role] (null: not in this file). */
    fun chooseColumn(role: ColumnRole, column: Int?) {
        val layout = currentLayout() ?: return
        val choices = layout.choices.toMutableMap()
        if (column == null) choices.remove(role) else {
            // One column, one role.
            choices.entries.removeAll { it.value == column && it.key != role }
            choices[role] = column
        }
        if (role == ColumnRole.MONEY_OUT || role == ColumnRole.MONEY_IN) { choices.remove(ColumnRole.AMOUNT); choices.remove(ColumnRole.DEBIT_CREDIT) }
        if (role == ColumnRole.AMOUNT && column != null) { choices.remove(ColumnRole.MONEY_OUT); choices.remove(ColumnRole.MONEY_IN) }
        reread(layout.fileName, choices)
    }

    /** Money out and money in are the wrong way round. */
    fun swapMoneyColumns() {
        val layout = currentLayout() ?: return
        val choices = layout.choices.toMutableMap()
        val out = choices[ColumnRole.MONEY_OUT]
        val inn = choices[ColumnRole.MONEY_IN]
        if (out == null && inn == null) return
        if (inn == null) choices.remove(ColumnRole.MONEY_OUT) else choices[ColumnRole.MONEY_OUT] = inn
        if (out == null) choices.remove(ColumnRole.MONEY_IN) else choices[ColumnRole.MONEY_IN] = out
        reread(layout.fileName, choices)
    }

    fun import() {
        val state = uiState.value
        val preview = (state.stage as? ImportStage.Preview)?.preview ?: return
        val accountId = state.accountId ?: return
        val toImport = rows
        val used = mapping
        local.update { it.copy(stage = ImportStage.Importing(0, toImport.size)) }
        viewModelScope.launch {
            val summary = importDetections(
                source = SourceType.CSV_IMPORT,
                label = preview.fileName,
                skippedLines = preview.skippedLines,
                detectionsFor = { importId -> parser.detections(toImport, accountId, importId, preview.fileName) },
                onProgress = { done, total -> if (done % PROGRESS_STEP == 0 || done == total) local.update { it.copy(stage = ImportStage.Importing(done, total)) } },
            )
            // Importing with this layout confirms it: the next file with the same columns uses it.
            if (used != null && signature.isNotEmpty()) layouts.saveLayout(signature, used.encode())
            clearFile()
            local.update { it.copy(stage = ImportStage.Finished(summary)) }
        }
    }

    fun startOver() {
        clearFile()
        local.update { it.copy(stage = ImportStage.ChooseFile) }
    }

    private fun clearFile() {
        table = emptyList()
        rows = emptyList()
        mapping = null
        signature = ""
    }

    private fun currentLayout(): StatementLayout? = when (val stage = local.value.stage) {
        is ImportStage.Preview -> stage.preview.layout
        is ImportStage.ChooseColumns -> stage.layout
        else -> null
    }

    private fun reread(fileName: String, choices: Map<ColumnRole, Int>) {
        val m = parser.mappingFromChoices(table, choices)
        if (m == null) {
            val layout = currentLayout() ?: return
            val why = when {
                ColumnRole.DATE !in choices -> "Choose the date column."
                listOf(ColumnRole.MONEY_OUT, ColumnRole.MONEY_IN, ColumnRole.AMOUNT).none { it in choices } -> "Choose the amount column, or the money out and money in columns."
                else -> "The amounts have no sign. Choose a Debit / credit column or a Balance column so money in and out can be told apart."
            }
            local.update { it.copy(stage = ImportStage.ChooseColumns(layout.copy(choices = choices, warnings = listOf(why)))) }
            return
        }
        local.update { it.copy(stage = stageFor(fileName, parser.read(table, mapping = m))) }
    }

    private fun stageFor(fileName: String, result: StatementReadResult): ImportStage = when (result) {
        StatementReadResult.NotAStatement -> ImportStage.Failed(
            "No statement found in this file. SpendSense looks for lines with a date and an amount, in CSV or Excel (.xls, .xlsx). " +
                "PDF statements aren't supported yet.",
        )
        is StatementReadResult.Protected -> ImportStage.Failed(
            when (result.protection) {
                Protection.WORK_APP ->
                    "This file is locked by your work profile's app protection (Microsoft Intune). It was saved through a " +
                        "work-managed app, such as Edge, Outlook or OneDrive signed in with a work account, and only work apps can open it. " +
                        "Download the statement again from your bank's app or a personal browser, then choose that file."
                Protection.PASSWORD ->
                    "This file is password-protected. Download the statement again without a password, or open it with the password " +
                        "in a spreadsheet app and save a copy without one."
            },
        )
        StatementReadResult.Unreadable -> ImportStage.Failed(
            "This file couldn't be read. It may be damaged or password-protected. Download it again without a password, " +
                "or open it in a spreadsheet app and save it as CSV or .xlsx.",
        )
        is StatementReadResult.NeedsMapping -> {
            table = result.table
            signature = result.layoutSignature
            mapping = null
            rows = emptyList()
            ImportStage.ChooseColumns(StatementLayout(fileName, result.columns, emptyMap(), result.warnings.ifEmpty { listOf("Choose which column is which.") }))
        }
        is StatementReadResult.Read -> {
            table = result.table
            signature = result.layoutSignature
            mapping = result.mapping
            rows = result.rows
            val choices = ColumnRole.entries.mapNotNull { role -> result.mapping.column(role)?.let { role to it } }.toMap()
            ImportStage.Preview(
                StatementPreview(
                    layout = StatementLayout(fileName, result.columns, choices, result.report.warnings),
                    rowCount = result.rows.size,
                    skippedLines = result.skippedLines,
                    from = result.rows.minOf { it.date },
                    to = result.rows.maxOf { it.date },
                    totalOutMinor = result.rows.filter { it.direction == Direction.DEBIT }.sumOf { it.amountMinor },
                    totalInMinor = result.rows.filter { it.direction == Direction.CREDIT }.sumOf { it.amountMinor },
                    sample = result.rows.take(SAMPLE),
                    report = result.report,
                ),
            )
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
