package app.spendsense.core.ui.component

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Icons a category or account can use. Keys are stored in the database, so they never change.
 * Built-in categories were seeded with Material Symbols names; those map to the closest icon here.
 */
object CategoryIcons {

    /** Icons offered in the picker, in display order. Built lazily: icons are only needed on screen. */
    val choices: List<Pair<String, ImageVector>> by lazy { buildChoices() }

    private fun buildChoices(): List<Pair<String, ImageVector>> = listOf(
        "shopping_cart" to Icons.Filled.ShoppingCart,
        "home" to Icons.Filled.Home,
        "favorite" to Icons.Filled.Favorite,
        "star" to Icons.Filled.Star,
        "place" to Icons.Filled.LocationOn,
        "person" to Icons.Filled.Person,
        "face" to Icons.Filled.Face,
        "phone" to Icons.Filled.Phone,
        "call" to Icons.Filled.Call,
        "email" to Icons.Filled.Email,
        "build" to Icons.Filled.Build,
        "settings" to Icons.Filled.Settings,
        "calendar" to Icons.Filled.DateRange,
        "notifications" to Icons.Filled.Notifications,
        "lock" to Icons.Filled.Lock,
        "refresh" to Icons.Filled.Refresh,
        "create" to Icons.Filled.Create,
        "thumb_up" to Icons.Filled.ThumbUp,
        "check" to Icons.Filled.CheckCircle,
        "work" to Icons.Filled.AccountBox,
        "warning" to Icons.Filled.Warning,
        "info" to Icons.Filled.Info,
        "wallet" to SpendSenseIcons.Budgets,
        "chart" to SpendSenseIcons.Analytics,
        "receipt" to SpendSenseIcons.Transactions,
        "money_in" to SpendSenseIcons.Income,
        "money_out" to SpendSenseIcons.Expense,
    )

    private val byKey by lazy { choices.toMap() }

    /** The stored keys, without touching any graphics (safe in plain JVM tests). */
    val keys: List<String> = listOf(
        "shopping_cart", "home", "favorite", "star", "place", "person", "face", "phone", "call", "email",
        "build", "settings", "calendar", "notifications", "lock", "refresh", "create", "thumb_up", "check",
        "work", "warning", "info", "wallet", "chart", "receipt", "money_in", "money_out",
    )

    /** Seed icon names (Material Symbols) → the nearest available icon key. */
    private val seedAliases = mapOf(
        "restaurant" to "favorite",
        "local_grocery_store" to "shopping_cart",
        "shopping_bag" to "shopping_cart",
        "directions_car" to "place",
        "receipt_long" to "receipt",
        "medical_services" to "favorite",
        "school" to "create",
        "movie" to "star",
        "subscriptions" to "refresh",
        "flight" to "place",
        "spa" to "face",
        "verified_user" to "lock",
        "account_balance" to "warning",
        "redeem" to "thumb_up",
        "category" to "info",
        "payments" to "money_in",
        "storefront" to "work",
        "apartment" to "home",
        "trending_up" to "chart",
        "savings" to "wallet",
        "card_giftcard" to "thumb_up",
        "add_card" to "money_in",
    )

    fun forKey(key: String): ImageVector? = byKey[key] ?: seedAliases[key]?.let(byKey::get)

    /** The picker key that represents [key], so a seeded icon shows as selected. */
    fun normalise(key: String?): String? = when {
        key == null -> null
        key in keys -> key
        else -> seedAliases[key]
    }
}
