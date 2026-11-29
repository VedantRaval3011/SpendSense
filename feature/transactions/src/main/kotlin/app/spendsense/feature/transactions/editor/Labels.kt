package app.spendsense.feature.transactions.editor

import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.PaymentMethod
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.validation.ValidationError

/** Short labels for the type chips, in the order they appear. */
internal val typeChips: List<Pair<TransactionType, String>> = listOf(
    TransactionType.EXPENSE to "Expense",
    TransactionType.INCOME to "Income",
    TransactionType.TRANSFER to "Transfer",
    TransactionType.CREDIT_CARD_PAYMENT to "Card bill",
    TransactionType.LOAN_REPAYMENT to "Loan / EMI",
    TransactionType.REFUND to "Refund",
    TransactionType.PERSON_TRANSFER to "Person",
)

internal fun paymentMethodLabel(method: PaymentMethod): String = when (method) {
    PaymentMethod.UPI -> "UPI"
    PaymentMethod.DEBIT_CARD -> "Debit card"
    PaymentMethod.CREDIT_CARD -> "Credit card"
    PaymentMethod.NET_BANKING -> "Net banking"
    PaymentMethod.IMPS -> "IMPS"
    PaymentMethod.NEFT -> "NEFT"
    PaymentMethod.RTGS -> "RTGS"
    PaymentMethod.CASH -> "Cash"
    PaymentMethod.CHEQUE -> "Cheque"
    PaymentMethod.AUTO_DEBIT -> "Auto-debit / mandate"
    PaymentMethod.WALLET -> "Wallet"
    PaymentMethod.ATM -> "ATM"
    PaymentMethod.OTHER -> "Other"
}

internal fun accountTypeLabel(type: AccountType): String = when (type) {
    AccountType.SAVINGS -> "Savings"
    AccountType.CURRENT -> "Current"
    AccountType.CASH -> "Cash"
    AccountType.CREDIT_CARD -> "Credit card"
    AccountType.LOAN -> "Loan"
    AccountType.OTHER -> "Other"
}

internal fun FormError.message(): String = when (this) {
    FormError.TYPE_REQUIRED -> "Choose what kind of transaction this is"
    FormError.AMOUNT_REQUIRED -> "Enter an amount"
    FormError.AMOUNT_INVALID -> "Enter a valid amount, up to 2 decimal places"
    FormError.AMOUNT_ZERO -> "Amount must be more than zero"
    FormError.ACCOUNT_REQUIRED -> "Choose an account"
    FormError.DESTINATION_REQUIRED -> "Choose where the money went"
    FormError.SAME_ACCOUNT -> "From and to accounts must be different"
    FormError.SPLIT_AMOUNT_INVALID -> "Every split part needs an amount"
    FormError.SPLITS_DO_NOT_ADD_UP -> "Split parts must add up to the total"
    FormError.SPLIT_NEEDS_TWO_PARTS -> "A split needs at least two parts"
}

internal fun ValidationError.message(): String = when (this) {
    ValidationError.AccountNotFound -> "That account no longer exists"
    ValidationError.CurrencyMismatch -> "Accounts use different currencies"
    is ValidationError.WrongDestinationAccountType -> "Choose a ${accountTypeLabel(required).lowercase()} account to pay into"
    ValidationError.ZeroAmount -> "Amount must be more than zero"
    ValidationError.CategoryNotAllowed -> "This type can't have a category"
    ValidationError.CategoryNotFound -> "That category no longer exists"
    ValidationError.CategoryKindMismatch -> "Pick a category of the right kind"
    ValidationError.SubcategoryMismatch -> "That subcategory belongs to another category"
    ValidationError.OriginalNotFound -> "The original expense no longer exists"
    ValidationError.RefundOfNonExpense -> "Only expenses can be refunded"
    ValidationError.RefundExceedsOriginal -> "Refunds can't add up to more than the original expense"
}

internal fun titleFor(type: TransactionType, editing: Boolean): String = when {
    editing -> "Edit transaction"
    type == TransactionType.INCOME -> "Add income"
    type == TransactionType.EXPENSE -> "Add expense"
    type == TransactionType.REFUND -> "Add refund"
    else -> "Add transaction"
}

internal fun merchantLabel(type: TransactionType): String = when (type) {
    TransactionType.INCOME -> "Received from"
    TransactionType.REFUND -> "Refunded by"
    TransactionType.PERSON_TRANSFER -> "Person"
    else -> "Merchant / payee"
}
