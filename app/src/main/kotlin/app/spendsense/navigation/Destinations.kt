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

    /** New transaction of a given type, optionally a refund of an expense. */
    const val NEW_TRANSACTION = "transaction/new/{type}?refundOf={refundOf}"
    const val EDIT_TRANSACTION = "transaction/edit/{transactionId}"

    fun newTransaction(type: String, refundOf: Long = 0) = "transaction/new/$type?refundOf=$refundOf"
    fun editTransaction(id: Long) = "transaction/edit/$id"
}
