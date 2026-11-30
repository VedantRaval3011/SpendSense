package app.spendsense.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.ui.graphics.vector.ImageVector
import app.spendsense.core.ui.component.SpendSenseIcons

/** The four tabs in the bottom navigation bar, in the order the spec lists them. */
enum class TopLevelDestination(val route: String, val label: String, val icon: ImageVector) {
    HOME("home", "Home", Icons.Filled.Home),
    TRANSACTIONS("transactions", "Transactions", SpendSenseIcons.Transactions),
    BUDGETS("budgets", "Budgets", SpendSenseIcons.Budgets),
    ANALYTICS("analytics", "Analytics", SpendSenseIcons.Analytics),
}

object Routes {
    const val SETTINGS = "settings"
    const val ACCOUNTS = "accounts"
    const val ACCOUNT_EDITOR = "accounts/edit/{accountId}"
    const val CATEGORIES = "categories"
    const val AUTOMATION = "automation"
    const val REVIEW = "review"
    const val TRY_MESSAGE = "automation/try-sms"
    const val IMPORT = "import"
    const val IMPORT_EXPORT = "import-export"
    const val EXPORT = "export"
    const val PAYEES = "automation/payees"
    const val SECURITY = "security"
    const val PREFERENCES = "preferences"
    const val CATEGORY_EDITOR = "categories/edit/{categoryId}?kind={kind}"

    fun accountEditor(id: Long = 0) = "accounts/edit/$id"
    fun categoryEditor(id: Long = 0, kind: String = "EXPENSE") = "categories/edit/$id?kind=$kind"

    /** New transaction of a given type, optionally a refund of an expense. */
    const val NEW_TRANSACTION = "transaction/new/{type}?refundOf={refundOf}"
    const val EDIT_TRANSACTION = "transaction/edit/{transactionId}"

    fun newTransaction(type: String, refundOf: Long = 0) = "transaction/new/$type?refundOf=$refundOf"
    fun editTransaction(id: Long) = "transaction/edit/$id"
}
