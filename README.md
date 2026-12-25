<div align="center">
  <img src="app/src/main/res/drawable-nodpi/stitch_app_logo.jpeg" alt="SMS Expense Tracker logo" width="120" />
  <h1>SMS Expense Tracker</h1>
  <p>Understand your spending with a private, offline-first Android expense tracker.</p>
  <p>
    <a href="#features">Features</a> ·
    <a href="#getting-started">Get started</a> ·
    <a href="#privacy">Privacy</a> ·
    <a href="#development">Development</a>
  </p>
</div>

---

## Features

- Import supported bank SMS messages and review uncertain matches.
- Browse transactions, identify payees, and add categories, notes, and splits.
- Explore spending trends, merchant totals, and category budgets.
- Exclude equal-amount payments returned by the same counterparty within seven days from budgets and analysis. Both transactions remain in history.
- Store data locally on the device; no account or cloud sync is required.

## Getting started

1. Open the project in Android Studio with JDK 17 and Android SDK Platform 36.
2. Sync Gradle and run the `app` configuration on an Android 8.0+ device or emulator.
3. Add transactions manually, or grant SMS access in Settings to import supported messages.

SMS access is sensitive. This project is intended for local development and personal evaluation. Sideloaded apps and Play distribution can have different permission behavior.

## Privacy

SMS and transaction data stay on the device in a SQLCipher-encrypted Room database. Its random 256-bit key is wrapped by AES-GCM with a non-exportable Android Keystore key. SMS workers receive only an encrypted database row ID; message text is not written into WorkManager input data. The app does not request internet access and disables Android backup. Only fictional SMS examples are included in the repository. Do not commit real messages, exported databases, signing keys, or private evaluation files.

Encryption protects database files at rest. It does not protect data from a compromised or unlocked phone while the app is running, malicious code running as the app, or someone who can use the app on the device. The database key is tied to Android Keystore and is not portable to a new phone; encrypted portable export and restore are not implemented.

The parser is still under evaluation. Its included held-out sample is small and fictional; reported results do not establish accuracy on real bank messages. Review imported transactions before relying on totals. SMS permission handling and distribution requirements should be assessed before sharing builds broadly.

## Development

Run unit tests and build a debug APK:

```bash
./gradlew :parser:test :app:testDebugUnitTest :app:assembleDebug
```

On Windows, use `gradlew.bat` in place of `./gradlew`. The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

The app uses Kotlin, Jetpack Compose, Room, DataStore, Hilt, and WorkManager. See [project scope](docs/scope.md), [design notes](docs/design-system.md), and [current progress](PROGRESS.md).
