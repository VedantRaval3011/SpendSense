package app.spendsense.core.domain.automation

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.ReviewReason
import app.spendsense.core.domain.model.TransactionType

/**
 * Finds the user's own account a detection refers to, by the ending digits the bank shows (three
 * or four). Only active accounts are considered; ambiguity is settled by bank name or not at all.
 */
object AccountResolver {
    fun resolve(suffix: String?, institution: String?, accounts: List<Account>): Account? {
        if (suffix == null) return null
        val matches = matching(suffix, accounts)
        if (matches.size <= 1) return matches.firstOrNull()
        // Same last four digits at two banks: use the institution to choose, otherwise give up.
        if (institution.isNullOrBlank()) return null
        return matches.filter { account ->
            val bank = account.institution
            !bank.isNullOrBlank() && (bank.contains(institution, ignoreCase = true) || institution.contains(bank, ignoreCase = true))
        }.singleOrNull()
    }

    fun matching(suffix: String, accounts: List<Account>): List<Account> =
        accounts.filter { !it.isArchived && it.lastFourDigits?.endsWith(suffix) == true }
}

/** A detection mapped onto the domain's transaction types and the user's accounts. */
data class Classification(
    val type: TransactionType,
    val direction: Direction,
    val accountId: Long?,
    val counterAccountId: Long?,
    val reasons: Set<ReviewReason>,
    /** True when this is the receiving side of a move between own accounts whose sending side may already exist. */
    val isIncomingLeg: Boolean = false,
    /** True when this is the sending side of a move whose destination wasn't named. */
    val isOutgoingLeg: Boolean = false,
)

/**
 * Decides the transaction type. Moves between the user's own accounts are recognised when the
 * message names the other account's last four digits; otherwise money to or from someone is a
 * PERSON_TRANSFER, never an expense or income, until the user says so.
 */
object TypeClassifier {

    fun classify(detection: Detection, accounts: List<Account>): Classification {
        val active = accounts.filterNot { it.isArchived }
        val own = detection.accountId?.let { id -> active.firstOrNull { it.id == id } }
            ?: AccountResolver.resolve(detection.accountSuffix, detection.institution, active)
        val other = detection.counterpartySuffix?.let { suffix -> AccountResolver.matching(suffix, active).filter { it.id != own?.id }.singleOrNull() }
        val missingAccount = if (own == null) setOf(ReviewReason.UNKNOWN_ACCOUNT) else emptySet()

        fun simple(type: TransactionType, extra: Set<ReviewReason> = emptySet()) =
            Classification(type, detection.direction, own?.id, null, missingAccount + extra)

        fun moveTo(destination: Account) = Classification(
            type = typeForDestination(destination),
            direction = Direction.DEBIT,
            accountId = own?.id,
            counterAccountId = destination.id,
            reasons = missingAccount,
        )

        return when (detection.kind) {
            DetectionKind.PURCHASE -> simple(TransactionType.EXPENSE)
            DetectionKind.INCOME, DetectionKind.SALARY -> simple(TransactionType.INCOME)
            DetectionKind.REFUND -> simple(TransactionType.REFUND)
            DetectionKind.TRANSFER_OUT -> when {
                other != null && own != null -> moveTo(other)
                else -> simple(TransactionType.PERSON_TRANSFER).copy(isOutgoingLeg = own != null)
            }
            DetectionKind.TRANSFER_IN -> when {
                other != null && own != null -> Classification(typeForDestination(own), Direction.DEBIT, other.id, own.id, emptySet())
                own?.type == AccountType.CREDIT_CARD -> incomingCardPayment(own)
                else -> simple(TransactionType.PERSON_TRANSFER).copy(isIncomingLeg = own != null)
            }
            DetectionKind.ATM_WITHDRAWAL -> {
                val cash = active.filter { it.type == AccountType.CASH }.singleOrNull()
                if (cash != null && own != null && cash.id != own.id) moveTo(cash)
                else simple(TransactionType.UNKNOWN, setOf(ReviewReason.UNKNOWN_TYPE))
            }
            DetectionKind.CARD_BILL_PAYMENT -> {
                val card = other?.takeIf { it.type == AccountType.CREDIT_CARD }
                    ?: active.filter { it.type == AccountType.CREDIT_CARD }.singleOrNull().takeIf { detection.counterpartySuffix == null }
                if (card != null && own != null && card.id != own.id) moveTo(card)
                else simple(TransactionType.UNKNOWN, setOf(ReviewReason.UNKNOWN_ACCOUNT)).copy(isOutgoingLeg = own != null)
            }
            DetectionKind.CARD_PAYMENT_RECEIVED ->
                if (own != null) incomingCardPayment(own) else simple(TransactionType.UNKNOWN, setOf(ReviewReason.UNKNOWN_ACCOUNT))
            DetectionKind.UNKNOWN -> simple(TransactionType.UNKNOWN, setOf(ReviewReason.UNKNOWN_TYPE))
        }
    }

    /** A credit on a card whose paying account isn't named: wait for (or match) the bank's debit. */
    private fun incomingCardPayment(card: Account) = Classification(
        type = TransactionType.UNKNOWN,
        direction = Direction.CREDIT,
        accountId = card.id,
        counterAccountId = null,
        reasons = setOf(ReviewReason.UNKNOWN_ACCOUNT),
        isIncomingLeg = true,
    )

    fun typeForDestination(destination: Account): TransactionType = when (destination.type) {
        AccountType.CREDIT_CARD -> TransactionType.CREDIT_CARD_PAYMENT
        AccountType.LOAN -> TransactionType.LOAN_REPAYMENT
        else -> TransactionType.TRANSFER
    }
}
