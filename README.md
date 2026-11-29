# SpendSense

An offline-first, privacy-first Android expense tracker. It builds a transaction history from
bank statements, payment notifications and (where Google Play allows) bank SMS, entirely on
the phone.

**Privacy promise for the initial release:** the app has no internet permission, the database
is encrypted with SQLCipher, and nothing is included in cloud backups. Financial data cannot
leave the device.

## Status

Phase 1, step 1: project structure, build, CI and the encrypted database. See
[docs/phase-1-plan.md](docs/phase-1-plan.md).

## Stack

Kotlin, Jetpack Compose (Material 3), Room + SQLCipher, Hilt, coroutines/Flow.
minSdk 26, targetSdk 36. Built with Gradle 9.7 and AGP 9.3.

## Modules

| Module | Kind | Holds |
| --- | --- | --- |
| `:app` | Android app | Activity, navigation, theme, screens (for now a foundation status screen) |
| `:core:model` | Pure Kotlin | Domain types: `Money`, `TransactionType`, `Direction`, `TransactionSource`, review states |
| `:core:database` | Android library | Room schema, DAOs, SQLCipher encryption, Keystore-protected key |
| `build-logic` | Gradle included build | Convention plugins shared by all modules |

Planned modules are listed in [docs/architecture.md](docs/architecture.md).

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
