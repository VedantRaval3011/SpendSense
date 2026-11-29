# 0003: Separate transaction types; absolute amounts

**Status:** accepted, 29 Nov 2026

| Type | Direction | Counts as |
| --- | --- | --- |
| `EXPENSE` | debit | spending |
| `REFUND` | credit | negative spending (not income) |
| `INCOME` | credit | income |
| `TRANSFER` | debit or credit | neither (money to/from another person, e.g. UPI P2P) |
| `SELF_TRANSFER` | debit or credit | neither (between own accounts, credit card bill payments) |
| `CASH_WITHDRAWAL` | debit | neither (spending is tracked if the user logs cash expenses) |
| `UNKNOWN` | debit or credit | nothing; always in review, cannot be confirmed |

`PaymentChannel` (UPI, card, IMPS, …) is separate from type: a UPI payment can be an expense or a
transfer. Amounts are stored as positive paise; direction carries the sign. Invalid combinations
(a debit refund, a credit expense) are rejected by the model.
