# Roadmap

Merges the master specification (Phases 1–4) with the earlier requirements list. Each step ends
with tests run, a CI build and a test APK. A later phase starts only when the previous one is
stable on a real phone.

## Phase 1: manual finance app (no SMS or notification access)

Goal: the spec's MVP. Create accounts, add income and expenses, custom categories and
subcategories, edit and delete, summaries, balances, category analytics, offline, protected.

| Step | Scope | Tests |
| --- | --- | --- |
| 1.1 ✔ | Modules, Gradle convention plugins, CI with permission gate; domain model (all spec transaction types, splits, linked refunds, accounts with opening balances); `Ledger` accounting rules; validator; encrypted schema v1 with every spec entity | Income, expenses, balances, transfers, refunds, card purchases and repayments, loan repayments, splits, validation; DAO queries; SQL balances = Ledger; key storage |
| 1.2 ✔ | `:core:data` repositories and use cases (save/edit/delete transaction with validation, accounts, categories), DataStore preferences | Repository and use-case tests with fakes |
| 1.3 ✔ | `:core:ui` design system; app shell: bottom navigation (Home, Transactions, Budgets, Analytics), global Add button (Add Income / Add Expense), Settings | Navigation and ViewModel tests |
| 1.4 ✔ | `:feature:transactions`: add/edit/delete expense and income with amount, merchant, category, subcategory, account, date, payment method, description, notes; transfers, card payments, loan repayments; splits; refund of an expense; history with month switcher, search and type filters. (`:feature:income` arrives with recurring income in Phase 3; Add income uses the same editor.) | Form rules, editor and history ViewModels |
| 1.5 ✔ | `:feature:accounts` (create, edit, archive, opening and calculated balances); `:feature:categories` (custom categories and subcategories, icons, colours, rename, archive, limits) | Balance display, category limits and precedence |
| 1.6 ✔ | `:feature:dashboard`, `:feature:analytics` (basic): month summary, income vs expenses, savings rate, category breakdown with subcategories, 6-month trend, what was not counted, account balances, top categories and recent transactions on Home (charts drawn with Compose, see decision 0005) | Report calculations |
| 1.7 | Security and data control: biometric app lock, CSV export, delete-all-data; `:feature:settings` | Lock state, export contents — **done:** lock with timeout and excused system screens, hidden recents preview, optional screenshot blocking, CSV export by period, delete all data with typed confirmation, pinned default account |
| 1.8 | Real-device testing and fixes | Bug-fix regression tests |

## Phase 2: automation

Started 29 Nov 2026 at the product owner's request, before steps 1.7 and 1.8. **Both remain
required before any release** (app lock, CSV export, delete-all-data, and real-device testing).

| Step | Scope | Tests |
| --- | --- | --- |
| 2.1 ✔ | Shared processing pipeline in `:core:domain`: merchant normalisation, categorisation engine in the spec's priority order, learning from repeated user choices, duplicate detection, own-account transfer and card-bill pairing, refund linking, review policy; repositories for merchants, rules and reviews (no schema change) | Every rule in isolation plus the pipeline end to end on the real database |
| 2.2 | `:core:parser`: bank SMS and payment-app notification parsers (India first), fingerprints and masked excerpts | Corpus of real-format messages per bank and app — **done:** 28 parser tests (ICICI, BOB, HDFC, SBI, Axis, Kotak; Google Pay, PhonePe) |
| 2.3 | Review queue screen: confirm, edit, reject, merge duplicates; category suggestions that teach the engine | ViewModel tests — **done:** one-tap "what was this?" answers, "Looks right", Edit (saving confirms), "Not a transaction", "Already recorded"; Home banner; Settings → Automation → Add from a bank SMS (paste a message through the real parser and pipeline) |
| 2.4 | `:import`: CSV statement import with column mapping, through the same pipeline (no permissions needed) | Sample bank CSVs, re-import skips duplicates — **done:** columns detected by header name (HDFC, ICICI, SBI, Axis, Kotak and generic layouts; debit/credit, signed amount or amount + Dr/Cr), preview before saving, import history. Lives in `:core:parser` (`statement` package) and `:feature:review`. Excel .xls (BIFF8) and .xlsx, and HTML or tab-separated files saved as .xls, are read too (format detected from the content). PDF not yet supported |
| 2.5 | `:capture`: notification listener for allowlisted payment apps, SMS receiver and inbox scan in the sideload `full` flavor, permission disclosure screens, `play` flavor without SMS | Flavor permission gates in CI, capture tests — **done:** `CaptureProcessor` in `:core:parser`, Android components in `:app` (`src/main` listener, `src/full` SMS receiver and inbox), switches off by default, disclosures, restricted-settings help, past-SMS scan (30/90/180 days) |
| 2.6 | Real-device testing of capture and fixes | Regression tests |

CSV import is pulled forward from Phase 4 because it is the only automatic path that needs no
special permission. Automation rules are recorded in decision 0006.

## Phase 3: planning

Budgets (weekly, monthly, custom, rollover, alerts), recurring transactions, financial goals,
insights (trends, recurring payment detection, unusual spending, month-end estimate),
attachments on transactions.

## Phase 4: extended

PDF statement import, advanced analytics and reports (CSV and PDF exports), optional
user-controlled encrypted backup, family features, premium.

## Earlier requirements: where each lands

| # | Requirement | Where |
| --- | --- | --- |
| 1 | Offline-first | Done (architecture, no network permission) |
| 2 | Don't store SMS text | Done (schema: fingerprints only; masked excerpt only while in review) |
| 3 | Deduplication engine | Schema ready now; engine in Phase 2 |
| 4 | Merchant normalisation, category correction | Manual correction in Phase 1 (1.4); normalisation and learning in Phase 2 |
| 5 | Imports without SMS permission | CSV in Phase 2, PDF in Phase 4 |
| 6 | Review queue | Schema ready now; screen in Phase 2 |
| 7 | Source tracking | Done (`transaction_sources`) |
| 8 | Distinct types | Done (8 types, accounting rules tested) |
| 9 | No data leaves the device | Done (no INTERNET, CI gate, no backups) |
| 10 | Parsing and dedup tests | Phase 2, with the engines |
