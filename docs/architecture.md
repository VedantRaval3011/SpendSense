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

## Modules

```
:app                      Activity, navigation, theme
:core:model        (JVM)  Domain types                                   ✔ step 1
:core:database            Room + SQLCipher, DAOs, key management         ✔ step 1
:core:domain       (JVM)  Dedup engine, merchant normaliser, categoriser   step 2
:core:data                Repositories: the only API features use          step 3
:core:designsystem        Shared Compose components                        step 3
:feature:transactions     List, detail, manual entry, category correction  steps 3, 5
:feature:review           Review queue                                     step 4
:feature:import           CSV statement import (works without SMS access)  step 4
:core:parser       (JVM)  Bank SMS / notification parsers                  Phase 2
:capture                  SMS receiver, notification listener, workers     Phase 2
```

Dependencies point downwards only: features → data → domain/database → model.

## Data model (schema v1)

| Table | Purpose |
| --- | --- |
| `transactions` | One row per real-world money movement: amount (paise), direction, type, channel, time, account, merchant, category (+ how it was chosen), reference number, review status and reasons, confidence, first source |
| `transaction_observations` | Each sighting of a transaction by a source (SMS, notification, CSV, PDF, manual) with origin, time, confidence, parser version and a unique fingerprint. **No message text.** |
| `accounts` | User's bank accounts, cards and wallets; last four digits only |
| `merchants` / `merchant_aliases` | Canonical merchants and the normalised raw strings that map to them |
| `categories` | Built-in (stable `system_key`) and user categories |
| `category_corrections` | History of the user re-categorising, used to learn merchant rules |
| `import_batches` | One row per statement import with added/duplicate/review/failed counts |

`transactions.review_snippet` is the one exception to "no message text": a masked excerpt kept only
while a transaction waits for review, and cleared the moment the review is resolved.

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
