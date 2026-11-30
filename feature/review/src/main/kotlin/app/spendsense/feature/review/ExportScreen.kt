package app.spendsense.feature.review

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spendsense.core.ui.component.DateField
import app.spendsense.core.ui.security.AppLockBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings → Import / export. */
@Composable
fun ImportExportScreen(onBack: () -> Unit, onImport: () -> Unit, onExport: () -> Unit) {
    BackScaffold("Import / export", onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ListItem(
                modifier = Modifier.clickable(onClick = onImport),
                leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
                headlineContent = { Text("Import a bank statement") },
                supportingContent = { Text("Excel (.xls, .xlsx) or CSV from net banking") },
            )
            ListItem(
                modifier = Modifier.clickable(onClick = onExport),
                leadingContent = { Icon(Icons.Filled.Share, contentDescription = null) },
                headlineContent = { Text("Export transactions") },
                supportingContent = { Text("A CSV file that opens in Excel or Google Sheets") },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportScreen(onBack: () -> Unit, viewModel: ExportViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val ready = state.stage as? ExportStage.Ready
    val scope = rememberCoroutineScope()

    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
        val csv = (viewModel.uiState.value.stage as? ExportStage.Ready)?.csv
        if (uri == null || csv == null) {
            viewModel.cancelled()
        } else {
            scope.launch {
                writeCsv(context, uri, csv).fold(
                    onSuccess = viewModel::saved,
                    onFailure = { viewModel.failed("The file couldn't be written. Try another location.") },
                )
            }
        }
    }
    // Ask where to save as soon as the file is ready.
    LaunchedEffect(ready) {
        if (ready != null) {
            AppLockBridge.leavingOnPurpose()
            saveAs.launch(ready.suggestedName)
        }
    }

    BackScaffold("Export transactions", onBack) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Period", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExportRange.entries.forEach { r ->
                    FilterChip(selected = state.range == r, onClick = { viewModel.setRange(r) }, label = { Text(r.label) })
                }
            }
            if (state.range == ExportRange.CUSTOM) {
                DateField("From", state.from, viewModel::setFrom, Modifier.fillMaxWidth())
                DateField("To", state.to, viewModel::setTo, Modifier.fillMaxWidth())
            }
            Text(
                "Includes every transaction in the period, with its account, category, merchant and source. Ones waiting for review " +
                    "are marked; removed detections are left out. Money out is negative, so the amounts can be added up.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "The file is saved where you choose and isn't encrypted: anyone with the file can read it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            Button(onClick = viewModel::prepare, enabled = state.stage != ExportStage.Preparing, modifier = Modifier.fillMaxWidth()) {
                Text("Export CSV")
            }
            when (val stage = state.stage) {
                ExportStage.Preparing -> CircularProgressIndicator()
                is ExportStage.Saved -> Text("Saved ${stage.count} transactions to ${stage.fileName}.", color = MaterialTheme.colorScheme.primary)
                is ExportStage.Failed -> Text(stage.message, color = MaterialTheme.colorScheme.error)
                else -> Unit
            }
        }
    }
}

/** Writes the CSV to the chosen document off the main thread; returns the file's display name. */
private suspend fun writeCsv(context: android.content.Context, uri: Uri, csv: String): Result<String> = runCatching {
    withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
            ?: error("Cannot open file")
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "the chosen file"
    }
}
