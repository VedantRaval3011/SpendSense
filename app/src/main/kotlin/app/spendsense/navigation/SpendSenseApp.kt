package app.spendsense.navigation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.spendsense.BuildConfig
import app.spendsense.core.ui.component.EmptyState
import app.spendsense.core.ui.component.SpendSenseIcons
import app.spendsense.feature.accounts.AccountArgs
import app.spendsense.feature.analytics.AnalyticsScreen
import app.spendsense.feature.accounts.AccountEditorScreen
import app.spendsense.feature.accounts.AccountsScreen
import app.spendsense.feature.categories.CategoriesScreen
import app.spendsense.feature.categories.CategoryArgs
import app.spendsense.feature.categories.CategoryEditorScreen
import app.spendsense.feature.dashboard.DashboardScreen
import app.spendsense.feature.review.AutomationScreen
import app.spendsense.feature.review.ExportScreen
import app.spendsense.feature.review.ImportExportScreen
import app.spendsense.feature.review.ImportStatementScreen
import app.spendsense.feature.review.PayeesScreen
import app.spendsense.feature.review.ReviewQueueScreen
import app.spendsense.feature.review.TryMessageScreen
import app.spendsense.feature.settings.PreferencesScreen
import app.spendsense.feature.settings.SecurityScreen
import app.spendsense.feature.settings.SettingsScreen
import app.spendsense.feature.transactions.editor.EditorArgs
import app.spendsense.feature.transactions.editor.TransactionEditorScreen
import app.spendsense.feature.transactions.history.TransactionsScreen
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpendSenseApp(navController: NavHostController = rememberNavController()) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val currentTab = TopLevelDestination.entries.firstOrNull { tab ->
        currentDestination?.hierarchy?.any { it.route == tab.route } == true
    }
    var showAddSheet by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            if (currentTab != null) {
                TopAppBar(
                    title = { Text(if (currentTab == TopLevelDestination.HOME) "SpendSense" else currentTab.label) },
                    actions = {
                        IconButton(onClick = { navController.navigate(Routes.SETTINGS) }) {
                            Icon(Icons.Filled.Settings, contentDescription = "Settings")
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (currentTab != null) {
                NavigationBar {
                    TopLevelDestination.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = tab == currentTab,
                            onClick = { navController.navigateToTab(tab) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (currentTab != null) {
                ExtendedFloatingActionButton(
                    onClick = { showAddSheet = true },
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("Add") },
                )
            }
        },
    ) { padding ->
        NavHost(navController = navController, startDestination = TopLevelDestination.HOME.route) {
            composable(TopLevelDestination.HOME.route) {
                DashboardScreen(
                    contentPadding = padding,
                    onManageAccounts = { navController.navigate(Routes.ACCOUNTS) },
                    onOpenTransaction = { id -> navController.navigate(Routes.editTransaction(id)) },
                    onSeeAllTransactions = { navController.navigateToTab(TopLevelDestination.TRANSACTIONS) },
                    onSeeAnalytics = { navController.navigateToTab(TopLevelDestination.ANALYTICS) },
                    onOpenReview = { navController.navigate(Routes.REVIEW) },
                )
            }
            composable(TopLevelDestination.TRANSACTIONS.route) {
                TransactionsScreen(
                    contentPadding = padding,
                    onOpenTransaction = { id -> navController.navigate(Routes.editTransaction(id)) },
                )
            }
            composable(TopLevelDestination.BUDGETS.route) {
                Placeholder(padding, "Budgets", "Monthly, weekly and category budgets with alerts arrive in Phase 3.")
            }
            composable(TopLevelDestination.ANALYTICS.route) { AnalyticsScreen(contentPadding = padding) }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    versionName = BuildConfig.VERSION_NAME,
                    onBack = { navController.popBackStack() },
                    onAccounts = { navController.navigate(Routes.ACCOUNTS) },
                    onCategories = { navController.navigate(Routes.CATEGORIES) },
                    onAutomation = { navController.navigate(Routes.AUTOMATION) },
                    onImport = { navController.navigate(Routes.IMPORT_EXPORT) },
                    onSecurity = { navController.navigate(Routes.SECURITY) },
                    onPreferences = { navController.navigate(Routes.PREFERENCES) },
                )
            }
            composable(Routes.IMPORT_EXPORT) {
                ImportExportScreen(
                    onBack = { navController.popBackStack() },
                    onImport = { navController.navigate(Routes.IMPORT) },
                    onExport = { navController.navigate(Routes.EXPORT) },
                )
            }
            composable(Routes.PAYEES) { PayeesScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.EXPORT) { ExportScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.SECURITY) { SecurityScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.PREFERENCES) { PreferencesScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.IMPORT) {
                ImportStatementScreen(
                    onBack = { navController.popBackStack() },
                    onOpenReview = { navController.navigate(Routes.REVIEW) },
                )
            }
            composable(Routes.AUTOMATION) {
                AutomationScreen(
                    onBack = { navController.popBackStack() },
                    onOpenQueue = { navController.navigate(Routes.REVIEW) },
                    onTryMessage = { navController.navigate(Routes.TRY_MESSAGE) },
                    onOpenPayees = { navController.navigate(Routes.PAYEES) },
                )
            }
            composable(Routes.REVIEW) {
                ReviewQueueScreen(
                    onBack = { navController.popBackStack() },
                    onEdit = { id -> navController.navigate(Routes.editTransaction(id)) },
                )
            }
            composable(Routes.TRY_MESSAGE) {
                TryMessageScreen(
                    onBack = { navController.popBackStack() },
                    onOpenQueue = { navController.navigate(Routes.REVIEW) },
                )
            }
            composable(Routes.ACCOUNTS) {
                AccountsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenAccount = { id -> navController.navigate(Routes.accountEditor(id)) },
                    onAddAccount = { navController.navigate(Routes.accountEditor()) },
                )
            }
            composable(
                Routes.ACCOUNT_EDITOR,
                arguments = listOf(navArgument(AccountArgs.ACCOUNT_ID) { type = NavType.LongType }),
            ) {
                AccountEditorScreen(onDone = { navController.popBackStack() })
            }
            composable(Routes.CATEGORIES) {
                CategoriesScreen(
                    onBack = { navController.popBackStack() },
                    onOpenCategory = { id -> navController.navigate(Routes.categoryEditor(id)) },
                    onAddCategory = { kind -> navController.navigate(Routes.categoryEditor(kind = kind.name)) },
                )
            }
            composable(
                Routes.CATEGORY_EDITOR,
                arguments = listOf(
                    navArgument(CategoryArgs.CATEGORY_ID) { type = NavType.LongType },
                    navArgument(CategoryArgs.KIND) { type = NavType.StringType; defaultValue = "EXPENSE" },
                ),
            ) {
                CategoryEditorScreen(onDone = { navController.popBackStack() })
            }
            composable(
                Routes.NEW_TRANSACTION,
                arguments = listOf(
                    navArgument(EditorArgs.TYPE) { type = NavType.StringType },
                    navArgument(EditorArgs.REFUND_OF) { type = NavType.LongType; defaultValue = 0L },
                ),
            ) {
                TransactionEditorScreen(
                    onDone = { navController.popBackStack() },
                    onRecordRefund = { id -> navController.navigate(Routes.newTransaction("REFUND", refundOf = id)) },
                )
            }
            composable(
                Routes.EDIT_TRANSACTION,
                arguments = listOf(navArgument(EditorArgs.TRANSACTION_ID) { type = NavType.LongType }),
            ) {
                TransactionEditorScreen(
                    onDone = { navController.popBackStack() },
                    onRecordRefund = { id ->
                        navController.navigate(Routes.newTransaction("REFUND", refundOf = id)) {
                            popUpTo(Routes.EDIT_TRANSACTION) { inclusive = true }
                        }
                    },
                )
            }
        }
    }

    if (showAddSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        fun choose(route: String) {
            scope.launch { sheetState.hide() }.invokeOnCompletion {
                showAddSheet = false
                navController.navigate(route)
            }
        }
        ModalBottomSheet(onDismissRequest = { showAddSheet = false }, sheetState = sheetState) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
                AddOption("Add expense", "Money you spent", SpendSenseIcons.Expense) { choose(Routes.newTransaction("EXPENSE")) }
                AddOption("Add income", "Money you received", SpendSenseIcons.Income) { choose(Routes.newTransaction("INCOME")) }
            }
        }
    }
}

/** Switches tab, keeping one copy of each tab on the back stack and restoring its state. */
private fun NavHostController.navigateToTab(tab: TopLevelDestination) {
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun AddOption(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        headlineContent = { Text(title, style = MaterialTheme.typography.titleMedium) },
        supportingContent = { Text(subtitle) },
    )
}

@Composable
private fun Placeholder(padding: PaddingValues, title: String, message: String) {
    Column(Modifier.fillMaxSize().padding(padding), verticalArrangement = Arrangement.Center) {
        EmptyState(title = title, message = message)
    }
}
