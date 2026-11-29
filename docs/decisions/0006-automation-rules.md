# 0006: How automatic detections become transactions

**Status:** accepted, 29 Nov 2026

Every automatic source (SMS, notification, statement row) produces a `Detection` and goes through
`ProcessDetectionUseCase`. The rules below are implemented in `core/domain/.../automation` and each
has unit tests.

## Order of processing

1. **Already seen?** A detection's fingerprint (one-way hash of the message) matches an existing
   source → skip. The message text itself is never stored.
2. **Accounts and type** (`TypeClassifier`). The account is found by last four digits (and bank
   name when two accounts share digits). Money to or from a person is `PERSON_TRANSFER`, never an
   expense or income. A second own account named in the message makes a `TRANSFER`,
   `CREDIT_CARD_PAYMENT` or `LOAN_REPAYMENT`. ATM withdrawals move money to the Cash account.
3. **Transfer pairing** (`TransferMatcher`). A debit on one own account and a credit on another for
   the same amount within 30 minutes become one transfer record. User-edited transactions are
   never changed.
4. **Duplicates** (`DedupEngine`): same reference number → same transaction; different reference
   numbers → different. Otherwise amount + direction + account + merchant + time:
   - a different source within 10 minutes (bank SMS + UPI app notification) → duplicate, merged;
   - the same kind of source again, a manual entry, or conflicting merchants → *possible*
     duplicate, saved pending review;
   - statement rows and manual entries match by day.
   A rejected transaction still absorbs its duplicates so they don't come back.
5. **Merchant** (`MerchantNormalizer`): gateway prefixes, UPI handles, reference numbers and legal
   suffixes are removed to get a matching key; known brands get their proper name.
6. **Category** (`CategorisationEngine`), in the spec's order: explicit user rules → merchant
   preferences → learned preferences (one per merchant; it decides after 2 identical user choices,
   and a different choice moves it and restarts the count) → built-in merchant mappings → keywords → none. Only categories of the right kind, never
   archived ones. A user's own choice is never replaced automatically.
7. **Refund link** (`RefundLinker`): same merchant key, within 120 days, enough left to refund,
   exactly one candidate (an exact amount match is preferred). Otherwise no link.
8. **Review** (`ReviewPolicy`).

## When a detection is confirmed

Money facts must be certain to count in totals: parser confidence ≥ 85, known type, known
account, and no possible duplicate. Otherwise the transaction is `PENDING_REVIEW` and excluded
from all totals.

A missing or guessed category (keyword match, confidence < 75) does not block counting the
money, but the transaction always gets a review entry marked *uncategorised*. Nothing is
categorised silently with low confidence.
