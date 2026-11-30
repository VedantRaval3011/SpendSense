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

## Parsing (`:core:parser`)

Pure Kotlin, no Android. `SmsParser` and `NotificationParser` turn text into a `Detection` or an
`Ignored(reason)`; the automation pipeline (ADR 0006) does the rest. The rules are plain regular
expressions, each covered by a sample message in `SmsParserTest` / `NotificationParserTest`.

- **Ignored:** OTPs, declined or failed payments, reminders and statements ("is due", "will be
  debited"), mandate set-ups, promotions, payment (collect) requests, personal phone numbers.
  A transaction alert's "Not you? … never share your OTP" footer is not read for these rules.
- **Kept:** amount (never the balance or limit), direction, 3–4 digit account/card ending, second
  account ending, counterparty, labelled reference number, date and time, payment method, bank.
- **Kind and confidence:** a card spend, a merchant name or a shop/QR UPI ID is a purchase; a
  person's name or phone-number UPI ID is a transfer out; an ID that could be either, and any
  unexplained credit, gets confidence 80 and goes to the review queue.
- **Privacy:** the message text is discarded. Only a SHA-256 fingerprint (for duplicates) and a
  masked excerpt (balances, account and reference numbers, UPI IDs and phone numbers hidden; the
  amount kept) leave the parser, and the excerpt is deleted when the review is resolved.
- **Notifications** are read only from an allowlist of UPI apps (Google Pay, PhonePe, Paytm,
  BHIM, Amazon Pay, CRED, MobiKwik).

## Remembered payees and automatic approval

Every time the user settles a detected transaction (confirms it, answers "what was this?", or
edits it), `LearnFromUserCategoryUseCase.rememberPayee` stores a `PayeeMemory` for its merchant
and direction: the kind chosen, the category, the name the user gave the payee, and how many times
in a row that kind was chosen (a different choice replaces it and starts the count again).
The next detection from the same payee in the same direction gets all of it filled in by
`ProcessDetectionUseCase` (category source `MERCHANT_PREFERENCE`), unless the message names one of
the user's own accounts, in which case it is a transfer whatever was remembered.

Approval is the user's choice (`ApprovalMode`, off by default):
- **OFF** – remembered choices are filled in; uncertain detections still wait for one tap.
- **REMEMBERED** – detections from payees the user has decided for are confirmed.
- **EVERYTHING_SAFE** – also new payees.

`ApprovalPolicy` never approves a possible duplicate, conflicting sources, or an unknown account or
kind. Anything approved this way keeps a review row resolved `AUTO_APPROVED` (with its original
reasons, excerpt deleted), listed in Review for 7 days with Edit and "Not a transaction".
"Remembered payees" lists every memory and can forget one. Stored in `payee_memory` (schema v2,
Room auto-migration from v1, covered by `MigrationTest`, which builds a v1 database from the
committed schema and opens it with the current code).

## App lock, export and erasing

- **App lock** (`AppLockController` in `:app`, rules in `AppLockPolicy`, `:core:domain`): locks on
  a cold start and after the chosen time in the background (immediately, 1, 5 or 30 minutes).
  Unlocking uses `BiometricPrompt` with weak biometrics or the phone's own PIN/pattern/password;
  the app keeps no PIN of its own. Trips to system screens the app opens itself (the phone's PIN
  screen, file pickers, settings) are excused through `AppLockBridge`, so they don't lock the user
  out. The app stays composed under the lock screen (hidden from accessibility) so unlocking
  returns to the same screen. With the lock on, the recent-apps preview is blank on Android 13+.
  "Block screenshots" (FLAG_SECURE) is separate and off by default.
- **Export** (`TransactionCsv`, `ExportTransactionsUseCase`): UTF-8 CSV with BOM, one row per
  transaction (one per split), signed amounts, formula-like text neutralised with an apostrophe.
  Written once to a file the user picks; SpendSense keeps no copy.
- **Delete all data** (`AndroidDataEraser`): typed confirmation (and unlock, when the lock is on);
  closes and deletes the database, destroys the key file and the Keystore key, deletes settings
  and caches, then restarts the app in a fresh process.

## Automatic capture

Two builds (`distribution` flavour): **full**, sideloaded, may read bank SMS; **play**, for Google
Play, has no SMS permission or SMS code at all (`SmsInbox` is bound only in `src/full`, injected as
`Optional`). CI checks the merged permissions of both: never INTERNET, ACCESS_NETWORK_STATE or
SEND_SMS; no READ_SMS/RECEIVE_SMS in play; RECEIVE_SMS present in full.

Every captured message goes through `CaptureProcessor` (`:core:parser`, unit-tested on the JVM):
it checks the user's switch for that source (both off by default), parses, and runs the pipeline
under a mutex, so an SMS and the UPI app's notification for one payment arriving together become
one transaction with two sources.

- `PaymentNotificationListener` (both builds): needs notification access. Returns immediately for
  any package outside `NotificationParser.APPS` without reading the notification; skips group
  summaries and ongoing notifications.
- `BankSmsReceiver` (full): `SMS_RECEIVED`, multi-part messages joined, personal numbers dropped
  before their text is read. Work continues past `onReceive` with `goAsync()` in an app scope.
- `AndroidSmsInbox` (full): reads sender, text and date for a user-requested scan of the last
  30/90/180 days. Re-scanning is safe: fingerprints make every message count once.
- Settings → Automation shows a plain-language disclosure before asking for notification access
  or SMS permission, and explains Android 13+ "restricted settings" for sideloaded apps.

## Statement import

`SpreadsheetReader` recognises the file from its bytes, not its name: CSV/TSV text, legacy Excel
.xls (`XlsReader`: OLE2 compound file + BIFF8 records, including split string tables, RK/MULRK
numbers and cached formula results), .xlsx (`XlsxReader`: zip + XML with DTDs disabled and a cap
on how far each part may expand), or an HTML table saved as .xls (common with Indian banks).
Excel date cells arrive as day numbers and are converted. Encrypted (password-protected) workbooks
and files encrypted by a work profile's app protection (Microsoft Intune wraps files saved by
managed apps in an `MSMAMARPCRYPT` AES container) are reported as protected, with how to get an
unprotected copy; SpendSense never tries to decrypt them. Unknown binary data is reported as unreadable. All readers are pure Kotlin with no third-party library; fixtures
written by openpyxl, xlwt and LibreOffice (`tools/gen_statement_fixtures.py`) and a fuzz test
over corrupted copies keep them honest.

`StatementParser` (`:core:parser`) then works out the layout from the cells (`ColumnInference`),
because every bank, and sometimes every download, differs:

1. **Data lines** are lines with a date (day- or month-first, named months, ISO, Excel date cells)
   and at least one amount. The header is the nearest text line above the first one, combined with
   a group label above it if there is one ("Amount" over Debit | Credit). No header is fine.
2. **Columns are profiled** over the data lines: dates, amounts, Dr/Cr words, long text,
   reference-like codes. Serial numbers and long account/reference numbers are not money. Up to
   six likeliest money columns are kept.
3. **Every reading of the money columns is checked against the running balance**, oldest-first and
   newest-first: money out + money in (either way round), a signed amount, an amount with a Dr/Cr
   column or suffix, or an unsigned amount whose direction is how the balance moved. A reading the
   balance confirms on nine lines in ten wins, whatever the columns are called.
4. **Without a usable balance**, column names, then narration words ("salary", "refund", "POS"…)
   decide, and the preview asks the user to check. If money in and out still can't be told apart,
   nothing is guessed: the user picks the columns (`NeedsMapping`).
5. **Lines**: wrapped narrations (text-only lines between two transactions) are joined to the line
   above; totals and notes are skipped; a line whose direction depends on a balance that isn't
   there (the first line of an unsigned file) is left out and reported.

The preview shows how sure the reading is ("the balance adds up on 41 of 41 lines"), and every
column can be changed there, including swapping money in and out. The layout used for an import
is remembered (`ImportLayoutRepository`, a DataStore file holding column positions keyed by a
hash of the header names, no statement content) and reused for the next file with the same columns.

Each line becomes a `Detection` with the account the user picked (`Detection.accountId`),
`dateOnly = true`, and a fingerprint built from account, date, direction, amount, narration,
reference and its occurrence number in the file, so a re-imported or overlapping statement is
recognised line by line while two identical ₹20 lines on one day stay two transactions. The
narration decides the kind (UPI to a known brand or a merchant ID → purchase; to a person →
transfer at confidence 80, so review). Narrations are stored with long numbers masked; the file
itself is never copied. `ImportDetectionsUseCase` runs the lines through the normal pipeline and
records an `import_history` row with the counts.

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
