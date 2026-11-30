package app.spendsense.feature.review

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.parser.statement.ColumnRole
import app.spendsense.core.ui.component.LabelValueRow
import app.spendsense.core.ui.component.PickerField
import app.spendsense.core.ui.component.PickerOption
import app.spendsense.core.ui.component.SectionCard
import app.spendsense.core.ui.security.AppLockBridge
import app.spendsense.core.ui.format.MoneyFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportStatementScreen(
    onBack: () -> Unit,
    onOpenReview: () -> Unit,
    viewModel: ImportStatementViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            viewModel.onFileChosen(displayName(context, uri)) { readBytes(context, uri) }
        }
    }
    fun pick() {
        AppLockBridge.leavingOnPurpose()
        picker.launch(
            arrayOf(
                "text/csv", "text/comma-separated-values", "text/plain", "application/csv",
                "application/vnd.ms-excel", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/octet-stream", "text/html", "*/*",
            ),
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Import statement") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PickerField(
                label = "Account this statement is for",
                selectedLabel = state.accounts.firstOrNull { it.id == state.accountId }?.name,
                options = state.accounts.map { PickerOption(it.id, it.name) },
                onSelect = viewModel::onAccountChange,
                enabled = state.stage is ImportStage.ChooseFile || state.stage is ImportStage.Preview || state.stage is ImportStage.Failed,
                modifier = Modifier.fillMaxWidth(),
            )
            when (val stage = state.stage) {
                ImportStage.ChooseFile -> ChooseFile(onPick = ::pick, enabled = state.accountId != null)
                ImportStage.Reading -> CircularProgressIndicator()
                is ImportStage.Failed -> {
                    Text(stage.message, color = MaterialTheme.colorScheme.error)
                    ChooseFile(onPick = ::pick, enabled = state.accountId != null)
                }
                is ImportStage.Preview -> PreviewCard(
                    preview = stage.preview,
                    canImport = state.accountId != null,
                    onImport = viewModel::import,
                    onCancel = viewModel::startOver,
                    onChoose = viewModel::chooseColumn,
                    onSwap = viewModel::swapMoneyColumns,
                )
                is ImportStage.ChooseColumns -> ChooseColumnsCard(stage.layout, onChoose = viewModel::chooseColumn, onCancel = viewModel::startOver)
                is ImportStage.Importing -> {
                    Text("Importing ${stage.done} of ${stage.total}…")
                    LinearProgressIndicator(progress = { if (stage.total == 0) 0f else stage.done / stage.total.toFloat() }, modifier = Modifier.fillMaxWidth())
                }
                is ImportStage.Finished -> SectionCard(title = "Import finished") {
                    val s = stage.summary
                    LabelValueRow("Added", "${s.added}")
                    LabelValueRow("Waiting for review", "${s.needsReview}")
                    LabelValueRow("Already recorded", "${s.alreadyRecorded}")
                    if (s.skipped > 0) LabelValueRow("Lines skipped", "${s.skipped}")
                    if (s.needsReview > 0) Button(onClick = onOpenReview, modifier = Modifier.fillMaxWidth()) { Text("Review ${s.needsReview} now") }
                    OutlinedButton(onClick = viewModel::startOver, modifier = Modifier.fillMaxWidth()) { Text("Import another file") }
                }
            }
            if (state.history.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("Recent imports", style = MaterialTheme.typography.titleSmall)
                val zone = ZoneId.systemDefault()
                state.history.forEach { h ->
                    Column {
                        Text(h.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${DAY.format(h.importedAt.atZone(zone))} · ${h.addedCount} added · ${h.reviewCount} to review · ${h.duplicateCount} already recorded",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChooseFile(onPick: () -> Unit, enabled: Boolean) {
    Text(
        "Download your statement from net banking as Excel (.xls or .xlsx) or CSV, then choose it here. Lines already recorded (imported before, or seen as an SMS) " +
            "aren't added twice, and anything uncertain goes to the review queue.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Button(onClick = onPick, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text("Choose statement file") }
    if (!enabled) Text("Add an account first in Settings → Accounts.", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun PreviewCard(
    preview: StatementPreview,
    canImport: Boolean,
    onImport: () -> Unit,
    onCancel: () -> Unit,
    onChoose: (ColumnRole, Int?) -> Unit,
    onSwap: () -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val report = preview.report
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(preview.fileName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${preview.rowCount} transactions · ${DAY.format(preview.from)} to ${DAY.format(preview.to)}", style = MaterialTheme.typography.bodyMedium)
            LabelValueRow("Money out", MoneyFormat.format(preview.totalOutMinor))
            LabelValueRow("Money in", MoneyFormat.format(preview.totalInMinor))
            if (preview.skippedLines > 0) {
                Text("${preview.skippedLines} other lines (totals, notes) will be skipped.", style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider()
            when {
                report.remembered -> Confidence("Using the layout you confirmed for this bank before.", good = true)
                report.balanceVerified -> Confidence("Columns checked: the balance adds up on ${report.balanceMatches} of ${report.balanceChecked} lines.", good = true)
                else -> Confidence("Please check the columns and the first lines below before importing.", good = false)
            }
            report.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Columns", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { editing = !editing }) { Text(if (editing) "Done" else "Change") }
            }
            if (editing) {
                ColumnEditor(preview.layout, onChoose)
                if (ColumnRole.MONEY_OUT in preview.layout.choices || ColumnRole.MONEY_IN in preview.layout.choices) {
                    OutlinedButton(onClick = onSwap, modifier = Modifier.fillMaxWidth()) { Text("Swap money out and money in") }
                }
            } else {
                preview.columns.forEach { (what, header) -> LabelValueRow(what, header) }
            }
            HorizontalDivider()
            Text("First lines", style = MaterialTheme.typography.labelLarge)
            preview.sample.forEach { row ->
                Row {
                    Text(
                        "${DAY.format(row.date)}  ${row.description}",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        MoneyFormat.format(if (row.direction == Direction.DEBIT) -row.amountMinor else row.amountMinor),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Button(onClick = onImport, enabled = canImport, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text("Import ${preview.rowCount} transactions")
            }
            OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Choose a different file") }
        }
    }
}

@Composable
private fun ChooseColumnsCard(layout: StatementLayout, onChoose: (ColumnRole, Int?) -> Unit, onCancel: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(layout.fileName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "SpendSense found dates and amounts but needs you to say which column is which. This is remembered for the next file from this bank.",
                style = MaterialTheme.typography.bodyMedium,
            )
            layout.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            ColumnEditor(layout, onChoose)
            OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Choose a different file") }
        }
    }
}

/** One picker per role; each lists the file's columns with a sample value so they can be told apart. */
@Composable
private fun ColumnEditor(layout: StatementLayout, onChoose: (ColumnRole, Int?) -> Unit) {
    val options = listOf(PickerOption<Int?>(null, "Not in this file")) + layout.columns.map { c ->
        PickerOption<Int?>(c.index, if (c.samples.isEmpty()) c.label else "${c.label} (e.g. ${c.samples.first().take(24)})")
    }
    ColumnRole.entries.forEach { role ->
        val selected = layout.choices[role]
        PickerField(
            label = roleLabel(role) + roleHint(role),
            selectedLabel = selected?.let { i -> layout.columns.getOrNull(i)?.label } ?: "Not in this file",
            options = options,
            onSelect = { onChoose(role, it) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun roleHint(role: ColumnRole): String = when (role) {
    ColumnRole.AMOUNT -> " (one column for both)"
    ColumnRole.DEBIT_CREDIT -> " (Dr/Cr words)"
    else -> ""
}

@Composable
private fun Confidence(text: String, good: Boolean) {
    Text(
        (if (good) "✓ " else "⚠ ") + text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (good) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
    )
}

private fun displayName(context: Context, uri: Uri): String =
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull() ?: "statement.csv"

/** Reads at most a little over the import limit, so a huge file can't exhaust memory. */
private suspend fun readBytes(context: Context, uri: Uri): ByteArray = withContext(Dispatchers.IO) {
    val input = context.contentResolver.openInputStream(uri) ?: error("Cannot open file")
    input.use { stream ->
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (out.size() <= ImportStatementViewModel.MAX_BYTES) {
            val n = stream.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        out.toByteArray()
    }
}
