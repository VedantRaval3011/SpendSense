# 0003: Transaction types and accounting rules

**Status:** accepted, 29 Nov 2026 (revised to match the master specification)

Amounts are positive paise. `direction` says which way money moved for the transaction's own
account. All arithmetic lives in `Ledger` (`:core:domain`); SQL aggregates that duplicate it are
tested against it.

| Type | Direction | Second account | Spending | Income | Balances |
| --- | --- | --- | --- | --- | --- |
| `EXPENSE` | debit | – | + | – | account − |
| `INCOME` | credit | – | – | + | account + |
| `REFUND` | credit | – (links to the original expense) | − | – | account + |
| `TRANSFER` | debit | required, own account | – | – | from −, to + |
| `CREDIT_CARD_PAYMENT` | debit | required, a credit card | – | – | bank −, card + |
| `LOAN_REPAYMENT` | debit | optional, a loan account | – | – | account −, loan + |
| `PERSON_TRANSFER` | either | – | – | – | account ∓ (reported separately) |
| `UNKNOWN` | either | – | – | – | none; detection only, must be classified |

Rules that prevent double counting:

- A card purchase is an `EXPENSE` on the card account (card balance goes negative = debt).
  Paying the bill is a `CREDIT_CARD_PAYMENT`, which only moves money. The purchase is counted once.
- A transfer is **one** record with two accounts, not an expense plus an income.
- A refund is never income. It reduces spending in its own category, or in the refunded expense's
  categories (proportionally, for split expenses). Total refunds can't exceed the original.
- Loan repayments are not spending by default; interest can be recorded as a split or expense.
- Money sent to people is not assumed to be spending. The user can re-type it as an expense.
- Only `CONFIRMED` transactions count. Pending detections and rejected ones never do.
- Accounts with transactions can't be deleted (archived instead), so balances never shift silently.

Payment apps such as Google Pay are a `PaymentMethod` (UPI), not accounts.
