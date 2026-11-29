package app.spendsense.feature.categories

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spendsense.core.domain.model.CategoryKind
import app.spendsense.core.domain.model.Subcategory
import app.spendsense.core.ui.component.CategoryIcons
import app.spendsense.core.ui.component.ColorAvatar
import app.spendsense.core.ui.component.ColorPicker
import app.spendsense.core.ui.component.EmptyState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoriesScreen(
    onBack: () -> Unit,
    onOpenCategory: (Long) -> Unit,
    onAddCategory: (CategoryKind) -> Unit,
    viewModel: CategoriesViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showArchived by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Categories") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { onAddCategory(state.kind) },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text(if (state.kind == CategoryKind.EXPENSE) "Add expense category" else "Add income category") },
            )
        },
    ) { padding ->
        LazyColumn(contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 88.dp)) {
            item {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(state.kind == CategoryKind.EXPENSE, { viewModel.onKindChange(CategoryKind.EXPENSE) }, label = { Text("Expense") })
                    FilterChip(state.kind == CategoryKind.INCOME, { viewModel.onKindChange(CategoryKind.INCOME) }, label = { Text("Income") })
                }
            }
            items(state.active, key = { it.category.id }) { row -> CategoryListRow(row, onOpenCategory) }
            if (state.archived.isNotEmpty()) {
                item {
                    TextButton(onClick = { showArchived = !showArchived }, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Text(if (showArchived) "Hide archived (${state.archived.size})" else "Show archived (${state.archived.size})")
                    }
                }
                if (showArchived) items(state.archived, key = { it.category.id }) { row -> CategoryListRow(row, onOpenCategory) }
            }
            if (!state.isLoading && state.active.isEmpty()) {
                item { EmptyState("No categories", "Add one with the button below.") }
            }
        }
    }
}

@Composable
private fun CategoryListRow(row: CategoryRow, onOpen: (Long) -> Unit) {
    ListItem(
        modifier = Modifier.clickable { onOpen(row.category.id) },
        leadingContent = { ColorAvatar(row.category.colorArgb, row.category.iconKey, row.category.name) },
        headlineContent = { Text(row.category.name) },
        supportingContent = {
            Text(
                when (row.subcategoryCount) {
                    0 -> "No subcategories"
                    1 -> "1 subcategory"
                    else -> "${row.subcategoryCount} subcategories"
                },
            )
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CategoryEditorScreen(onDone: () -> Unit, viewModel: CategoryEditorViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.finished) { if (state.finished) onDone() }

    // Dialog for adding (target = null) or renaming a subcategory.
    var dialogOpen by rememberSaveable { mutableStateOf(false) }
    var dialogTargetId by rememberSaveable { mutableStateOf<Long?>(null) }
    var dialogText by rememberSaveable { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (state.isNew) "New category" else "Edit category") },
                navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = { IconButton(onClick = viewModel::save, enabled = state.loaded) { Icon(Icons.Filled.Check, contentDescription = "Save") } },
            )
        },
    ) { padding ->
        if (state.notFound) {
            EmptyState("Category not found", "It may have been deleted.", Modifier.padding(padding))
            return@Scaffold
        }
        if (!state.loaded) return@Scaffold
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ColorAvatar(state.colorArgb, state.iconKey, state.name.ifBlank { "?" }, size = 48)
                OutlinedTextField(
                    value = state.name,
                    onValueChange = viewModel::onNameChange,
                    label = { Text("Name") },
                    singleLine = true,
                    isError = state.error != null,
                    supportingText = state.error?.message()?.let { { Text(it) } },
                    modifier = Modifier.weight(1f),
                )
            }

            if (state.isNew) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(state.kind == CategoryKind.EXPENSE, { viewModel.onKindChange(CategoryKind.EXPENSE) }, label = { Text("Expense") })
                    FilterChip(state.kind == CategoryKind.INCOME, { viewModel.onKindChange(CategoryKind.INCOME) }, label = { Text("Income") })
                }
            } else if (state.isBuiltIn) {
                Text(
                    "Built-in category: you can rename, recolour or archive it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text("Icon", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CategoryIcons.choices.forEach { (key, icon) ->
                    val selected = key == state.iconKey
                    Box(
                        Modifier
                            .size(44.dp)
                            .background(if (selected) Color(state.colorArgb) else MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                            .border(if (selected) 2.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                            .clickable { viewModel.onIconChange(key) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, contentDescription = key.replace('_', ' '), tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Text("Colour", style = MaterialTheme.typography.titleSmall)
            ColorPicker(selected = state.colorArgb, onSelect = viewModel::onColorChange)

            if (!state.isNew) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Archived", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Hidden when adding transactions; past transactions keep it",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = state.isArchived, onCheckedChange = viewModel::onArchivedChange)
                }
            }

            Button(onClick = viewModel::save, modifier = Modifier.fillMaxWidth()) { Text("Save") }

            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Subcategories", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (state.canAddSubcategory) {
                    TextButton(onClick = {
                        dialogTargetId = null
                        dialogText = ""
                        dialogOpen = true
                    }) { Text("Add") }
                }
            }
            if (state.isNew) {
                Text("Save the category first, then add subcategories.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (state.subcategories.isEmpty()) {
                Text("None yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            state.subcategories.forEach { sub ->
                SubcategoryRow(
                    subcategory = sub,
                    onRename = {
                        dialogTargetId = sub.id
                        dialogText = sub.name
                        dialogOpen = true
                    },
                    onArchivedChange = { viewModel.setSubcategoryArchived(sub, it) },
                )
            }
        }
    }

    if (dialogOpen) {
        val target = state.subcategories.firstOrNull { it.id == dialogTargetId }
        AlertDialog(
            onDismissRequest = {
                dialogOpen = false
                viewModel.clearSubcategoryError()
            },
            title = { Text(if (target == null) "New subcategory" else "Rename subcategory") },
            text = {
                OutlinedTextField(
                    value = dialogText,
                    onValueChange = { dialogText = it.take(40) },
                    singleLine = true,
                    label = { Text("Name") },
                    isError = state.subcategoryError != null,
                    supportingText = state.subcategoryError?.message()?.let { { Text(it) } },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.saveSubcategory(dialogText, target)
                    if (dialogText.isNotBlank()) dialogOpen = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = {
                    dialogOpen = false
                    viewModel.clearSubcategoryError()
                }) { Text("Cancel") }
            },
        )
    }
    // Duplicate names are only known after saving; show the problem if the dialog already closed.
    state.subcategoryError?.message()?.let { message ->
        if (!dialogOpen) {
            AlertDialog(
                onDismissRequest = viewModel::clearSubcategoryError,
                title = { Text("Subcategory not saved") },
                text = { Text(message) },
                confirmButton = { TextButton(onClick = viewModel::clearSubcategoryError) { Text("OK") } },
            )
        }
    }
}

@Composable
private fun SubcategoryRow(subcategory: Subcategory, onRename: () -> Unit, onArchivedChange: (Boolean) -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onRename),
        headlineContent = { Text(subcategory.name) },
        supportingContent = { Text(if (subcategory.isArchived) "Archived · tap to rename" else "Tap to rename") },
        trailingContent = {
            TextButton(onClick = { onArchivedChange(!subcategory.isArchived) }) {
                Text(if (subcategory.isArchived) "Restore" else "Archive")
            }
        },
    )
}
