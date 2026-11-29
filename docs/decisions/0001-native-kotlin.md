# 0001: Native Kotlin and Jetpack Compose

**Status:** accepted, 29 Nov 2026

SMS reading, `NotificationListenerService`, WorkManager and the Android Keystore are core to the
product. In React Native, Flutter or Capacitor they would still be written in Kotlin, with a
bridge to a second language, and background capture would depend on a JS/Dart runtime that is
usually not running. Native Kotlin keeps one language and one process path.

Trade-off: no iOS from the same code. iOS does not allow reading SMS or other apps'
notifications, so the core product cannot exist there anyway.
