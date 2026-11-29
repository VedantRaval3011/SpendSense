# Architecture

## Principles

1. **Offline-first.** Every feature works without a network. There is no server.
2. **Data minimisation.** Message text is parsed in memory and discarded. Only the parsed fields
   are stored, plus a one-way fingerprint to avoid processing the same message twice.
3. **One pipeline for every source.** SMS, notifications, statement rows and manual entries all
   become *observations* that go through the same normalise → classify → deduplicate → categorise
   steps, so a payment seen three ways is stored once.
4. **Types are never blurred.** Expenses, refunds, income, person-to-person transfers, transfers
   between own accounts and cash withdrawals are different `TransactionType`s. Amounts are always
   positive; `Direction` (debit/credit) says which way money moved.
5. **Uncertainty is visible.** Low-confidence detections go to a review queue and are excluded
   from totals until the user confirms them.
6. **Pure Kotlin where possible.** Parsing, deduplication, merchant normalisation and
   categorisation live in modules with no Android dependency, so they are fast to unit-test.

## Layers and modules

MVVM with Clean Architecture: Compose screens → ViewModels → use cases (`:core:domain`) →
repository interfaces (`:core:domain`) implemented in `:core:data` → DAOs (`:core:database`).
Dependencies point inwards only; `:core:domain` depends on nothing. The module list and the step
each one arrives in are in [decisions/0004-modules.md](decisions/0004-modules.md).

## Accounting

All money arithmetic is in `Ledger` (`:core:domain`). Transaction types and the rules that prevent
double counting are in [decisions/0003-transaction-types.md](decisions/0003-transaction-types.md).

## Data model (schema v1)

| Table | Spec entity | Purpose |
| --- | --- | --- |
| `accounts` | Account | Savings, current, cash, credit card, loan, other; opening balance (signed), last four digits only, archive |
| `transactions` | Transaction | Type, direction, amount (paise), time, account and counter account, merchant, description, note, category/subcategory with source and confidence, payment method, reference number, linked refund original, recurring rule, status, first source, user-edited flag, created/updated times |
| `transaction_splits` | TransactionSplit | Parts of a split transaction; must add up to the amount |
| `transaction_sources` | TransactionSource | Each sighting (manual, SMS, notification, CSV, PDF, recurring) with origin, time, confidence, parser version, unique fingerprint. **No message text** |
| `detection_reviews` | DetectionReview | Review queue entry: reasons, confidence, masked excerpt (deleted on resolution), resolution |
| `categories` / `subcategories` | Category / Subcategory | Built-in (stable key, still editable) and custom; icon, colour, order, archive |
| `merchants` / `merchant_aliases` | Merchant | Canonical merchants and the spellings that map to them |
| `merchant_rules` | MerchantRule | Categorisation rules with origin (user, preference, learned, default, keyword) and confirmation count |
| `budgets` | Budget | Overall or category budgets: weekly, monthly, custom, rollover, alert threshold |
| `financial_goals` | FinancialGoal | Target amount and date, optional linked account |
| `recurring_rules` | RecurringRule | Repeating income/expense with frequency, interval, next due date |
| `import_history` | ImportHistory | One row per statement import with outcome counts |

Seeded on first launch: 16 expense and 8 income categories (with subcategories) and a Cash account.

## Security

- SQLCipher (AES-256) encrypts the whole database file.
- The SQLCipher passphrase is 256 random bits, encrypted with an AES-GCM key that lives in the
  Android Keystore and cannot be exported. The encrypted passphrase is stored in no-backup storage.
- If the key can't be read, the app stops and reports it rather than creating a new key, which
  would orphan the existing database.
- The Keystore key does not require the user to unlock, because capture runs in the background.
  An in-app biometric lock (later step) protects the UI.
- `allowBackup=false` and data extraction rules exclude everything from cloud backup and device
  transfer.
- No `INTERNET` permission. CI fails the build if one is ever merged in.

## Testing

- Pure Kotlin modules: JUnit tests on the JVM.
- Database: Robolectric tests against an in-memory database with the same schema and seed data.
- Every schema change adds a migration and a migration test against the exported schema JSON in
  `core/database/schemas`. There is no destructive-migration fallback.
