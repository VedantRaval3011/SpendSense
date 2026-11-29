# SpendSense

An offline-first, privacy-first personal finance app for Android. It works fully by hand
(accounts, income, expenses, custom categories), and later automates entry from bank SMS
(where Google Play allows), payment notifications and statements, entirely on the phone.

**Privacy promise for the initial release:** the app has no internet permission, the database
is encrypted with SQLCipher, and nothing is included in cloud backups. Financial data cannot
leave the device.

## Status

Phase 1, steps 1.1–1.6: project structure, build, CI, domain model with accounting rules, the
encrypted database, and the data layer, the app shell, adding, editing and browsing transactions, managing accounts and categories, and analytics. See the [roadmap](docs/phase-1-plan.md).

## Stack

Kotlin, Jetpack Compose (Material 3), Room + SQLCipher, Hilt, coroutines/Flow.
minSdk 26, targetSdk 36. Built with Gradle 9.7 and AGP 9.3.

## Modules

| Module | Kind | Holds |
| --- | --- | --- |
| `:app` | Android app | Activity, navigation, theme, screens (for now a foundation status screen) |
| `:core:domain` | Pure Kotlin | Models, accounting rules (`Ledger`), validation, repository interfaces, use cases |
| `:core:security` | Android library | Keystore-protected database key |
| `:core:database` | Android library | Room schema v1 (all spec entities), DAOs, SQLCipher encryption |
| `:core:data` | Android library | Repository implementations (Room, DataStore preferences) |
| `:core:ui` | Android library | Theme, Indian money formatting, icons, shared components |
| `:core:testing` | Pure Kotlin | In-memory repositories and coroutine rules for tests |
| `:feature:analytics` | Feature | Income vs spending, savings rate, category breakdown, 6-month trend |
| `:feature:accounts` | Feature | Accounts with balances, opening balances, archive |
| `:feature:categories` | Feature | Custom categories and subcategories, icons, colours, archive |
| `:feature:dashboard` | Feature | Home: this month's income, spending, savings; account balances |
| `:feature:settings` | Feature | Settings sections from the spec |
| `:feature:transactions` | Feature | Add/edit/delete any transaction type, splits, refunds; history with search and filters |
| `build-logic` | Gradle included build | Convention plugins shared by all modules |

Planned modules are listed in [docs/decisions/0004-modules.md](docs/decisions/0004-modules.md).

## Building

You don't need to build locally: every push runs [Android CI](.github/workflows/android.yml),
which runs unit tests, lint, builds the debug APK, checks the APK has no network or SMS
permission, and (on `main`) publishes a **Test build** pre-release with the APK attached.

To build on your own machine (JDK 17+ and the Android SDK):

```bash
./gradlew test :app:assembleDebug
```

## Installing a test build

1. Open the repository's **Releases** page on your phone and pick the newest *Test build*.
2. Download the `.apk` and allow your browser to install apps when asked.
3. Later test builds install over the old one and keep your data (they share one debug key).
