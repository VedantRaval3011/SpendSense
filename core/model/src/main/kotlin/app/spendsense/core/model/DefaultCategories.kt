package app.spendsense.core.model

/** A built-in category, seeded on first launch. [key] never changes once released. */
data class DefaultCategory(val key: String, val name: String, val kind: CategoryKind)

object DefaultCategories {
    val all: List<DefaultCategory> = listOf(
        DefaultCategory("food_dining", "Food & dining", CategoryKind.EXPENSE),
        DefaultCategory("groceries", "Groceries", CategoryKind.EXPENSE),
        DefaultCategory("shopping", "Shopping", CategoryKind.EXPENSE),
        DefaultCategory("transport", "Transport", CategoryKind.EXPENSE),
        DefaultCategory("fuel", "Fuel", CategoryKind.EXPENSE),
        DefaultCategory("bills_utilities", "Bills & utilities", CategoryKind.EXPENSE),
        DefaultCategory("mobile_internet", "Mobile & internet", CategoryKind.EXPENSE),
        DefaultCategory("rent_housing", "Rent & housing", CategoryKind.EXPENSE),
        DefaultCategory("health", "Health", CategoryKind.EXPENSE),
        DefaultCategory("education", "Education", CategoryKind.EXPENSE),
        DefaultCategory("entertainment", "Entertainment", CategoryKind.EXPENSE),
        DefaultCategory("subscriptions", "Subscriptions", CategoryKind.EXPENSE),
        DefaultCategory("travel", "Travel", CategoryKind.EXPENSE),
        DefaultCategory("personal_care", "Personal care", CategoryKind.EXPENSE),
        DefaultCategory("emi_loans", "EMI & loans", CategoryKind.EXPENSE),
        DefaultCategory("insurance", "Insurance", CategoryKind.EXPENSE),
        DefaultCategory("fees_charges", "Fees & charges", CategoryKind.EXPENSE),
        DefaultCategory("gifts_donations", "Gifts & donations", CategoryKind.EXPENSE),
        DefaultCategory("other_expense", "Other expense", CategoryKind.EXPENSE),
        DefaultCategory("salary", "Salary", CategoryKind.INCOME),
        DefaultCategory("interest", "Interest", CategoryKind.INCOME),
        DefaultCategory("cashback_rewards", "Cashback & rewards", CategoryKind.INCOME),
        DefaultCategory("other_income", "Other income", CategoryKind.INCOME),
        DefaultCategory("transfers", "Transfers", CategoryKind.TRANSFER),
        DefaultCategory("self_transfer", "Own accounts", CategoryKind.TRANSFER),
        DefaultCategory("cash", "Cash", CategoryKind.TRANSFER),
        DefaultCategory("investments", "Investments", CategoryKind.TRANSFER),
    )

    fun byKey(key: String): DefaultCategory? = all.firstOrNull { it.key == key }
}
