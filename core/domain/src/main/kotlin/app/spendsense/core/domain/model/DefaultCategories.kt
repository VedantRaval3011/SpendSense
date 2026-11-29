package app.spendsense.core.domain.model

/**
 * Built-in categories, seeded on first launch. Users can rename, recolour, archive and extend
 * them. [key]s never change once released, because rules and migrations refer to them.
 */
data class DefaultCategory(
    val key: String,
    val name: String,
    val kind: CategoryKind,
    val iconKey: String,
    val colorArgb: Long,
    val subcategories: List<DefaultSubcategory> = emptyList(),
)

data class DefaultSubcategory(val key: String, val name: String)

object DefaultCategories {

    private fun sub(key: String, name: String) = DefaultSubcategory(key, name)

    val expense: List<DefaultCategory> = listOf(
        DefaultCategory(
            "food", "Food & dining", CategoryKind.EXPENSE, "restaurant", 0xFFE5734BL,
            listOf(sub("food.restaurants", "Restaurants"), sub("food.delivery", "Food delivery"), sub("food.cafes", "Cafés & snacks")),
        ),
        DefaultCategory("groceries", "Groceries", CategoryKind.EXPENSE, "local_grocery_store", 0xFF4CAF50L),
        DefaultCategory(
            "shopping", "Shopping", CategoryKind.EXPENSE, "shopping_bag", 0xFFAB47BCL,
            listOf(sub("shopping.clothing", "Clothing"), sub("shopping.electronics", "Electronics"), sub("shopping.home", "Home & household")),
        ),
        DefaultCategory(
            "transport", "Transport", CategoryKind.EXPENSE, "directions_car", 0xFF42A5F5L,
            listOf(sub("transport.fuel", "Fuel"), sub("transport.cab", "Cab & auto"), sub("transport.public", "Public transport"), sub("transport.parking", "Parking & tolls")),
        ),
        DefaultCategory(
            "bills", "Bills & utilities", CategoryKind.EXPENSE, "receipt_long", 0xFF26A69AL,
            listOf(sub("bills.electricity", "Electricity"), sub("bills.mobile", "Mobile & internet"), sub("bills.water_gas", "Water & gas"), sub("bills.dth", "DTH & cable")),
        ),
        DefaultCategory("housing", "Rent & housing", CategoryKind.EXPENSE, "home", 0xFF8D6E63L),
        DefaultCategory("health", "Health", CategoryKind.EXPENSE, "medical_services", 0xFFEF5350L),
        DefaultCategory("education", "Education", CategoryKind.EXPENSE, "school", 0xFF5C6BC0L),
        DefaultCategory("entertainment", "Entertainment", CategoryKind.EXPENSE, "movie", 0xFFFFA726L),
        DefaultCategory("subscriptions", "Subscriptions", CategoryKind.EXPENSE, "subscriptions", 0xFF7E57C2L),
        DefaultCategory("travel", "Travel", CategoryKind.EXPENSE, "flight", 0xFF29B6F6L),
        DefaultCategory("personal_care", "Personal care", CategoryKind.EXPENSE, "spa", 0xFFEC407AL),
        DefaultCategory("insurance", "Insurance", CategoryKind.EXPENSE, "verified_user", 0xFF78909CL),
        DefaultCategory("fees", "Fees, charges & interest", CategoryKind.EXPENSE, "account_balance", 0xFF90A4AEL),
        DefaultCategory("gifts", "Gifts & donations", CategoryKind.EXPENSE, "redeem", 0xFFD4E157L),
        DefaultCategory("other_expense", "Other expense", CategoryKind.EXPENSE, "category", 0xFF9E9E9EL),
    )

    val income: List<DefaultCategory> = listOf(
        DefaultCategory("salary", "Salary", CategoryKind.INCOME, "payments", 0xFF2E7D32L),
        DefaultCategory("freelance", "Freelancing", CategoryKind.INCOME, "work", 0xFF00897BL),
        DefaultCategory("business", "Business income", CategoryKind.INCOME, "storefront", 0xFF1565C0L),
        DefaultCategory("rental", "Rental income", CategoryKind.INCOME, "apartment", 0xFF6D4C41L),
        DefaultCategory("investment", "Investment income", CategoryKind.INCOME, "trending_up", 0xFF00838FL),
        DefaultCategory("interest", "Interest", CategoryKind.INCOME, "savings", 0xFF558B2FL),
        DefaultCategory("gifts_received", "Gifts received", CategoryKind.INCOME, "card_giftcard", 0xFFC0CA33L),
        DefaultCategory("other_income", "Other income", CategoryKind.INCOME, "add_card", 0xFF757575L),
    )

    val all: List<DefaultCategory> = expense + income

    fun byKey(key: String): DefaultCategory? = all.firstOrNull { it.key == key }
}

/** Accounts created on first launch so manual entry works immediately. */
object DefaultAccounts {
    const val CASH_NAME = "Cash"
}
