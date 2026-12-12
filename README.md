# Famir Habits

A minimal, Apple-style daily habit tracker for Amir and Fatima (Android, Jetpack Compose).

- Each person installs the app on their own phone and picks their name on first launch.
- Starter habits can be renamed, recoloured, reordered or deleted, and new ones added.
- Tick habits for today or any of the last 7 days; streaks, best streak and a 5-week view per habit.
- Optional daily reminder (only fires if habits are left).
- Sharing progress between the two phones uses Firebase (anonymous sign-in + Firestore over REST).
  It switches on automatically when `app/google-services.json` is present at build time.
  CI writes that file from the `GOOGLE_SERVICES_JSON` repository secret, if set.

## Build

GitHub Actions builds a debug APK on every push and attaches it to a pre-release.
Locally: `gradle assembleDebug` with the Android SDK installed.
