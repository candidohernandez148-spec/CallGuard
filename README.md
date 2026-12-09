# CallGuard

CallGuard is an Android call-screening app built with **Kotlin + Jetpack Compose** and a small **Rust** filtering core.

## Project direction

- Android-native call screening through `CallScreeningService`.
- Local allowlist: only numbers explicitly added by the user are allowed; other incoming numbers are rejected.
- All allowlist data stays on-device in private app preferences.
- No account, ads, backend, network access, or `INTERNET` permission.
- Kotlin owns Android lifecycle, Telecom integration, permissions, and UI.
- Rust owns deterministic phone-number normalization and allowlist matching.

## Requirements

- Android Studio with Android SDK 35 and JDK 17.
- Android NDK (the CI workflow installs NDK 27.2.12479018).
- Rust stable and `cargo-ndk` (`cargo install cargo-ndk`).
- Android device running Android 10 (API 29) or newer to grant the Call Screening role. The app's minimum SDK is 27, but role-based activation is available from API 29.

## Build

The Gradle `preBuild` task compiles the Rust library for arm64-v8a, armeabi-v7a, and x86_64. Install the Android NDK and Rust tools first, then run:

```bash
gradle :app:assembleDebug
gradle :app:testDebugUnitTest
```

Open the repository in Android Studio after installing the prerequisites. The native build task currently uses Bash, so Windows users should build from WSL or a Bash-compatible environment.

## First prototype scope

1. Grant CallGuard the Android Call Screening role from the app.
2. Add trusted phone numbers to the local allowlist.
3. Incoming numbers matching an allowlist entry are allowed; unmatched, unavailable, or private numbers are rejected.

The first version uses exact digit-based matching after removing formatting characters. It does not yet sync contacts, identify callers, filter SMS, or provide a cloud lookup. Android and carrier behavior can vary, so validate screening on a real device before relying on it.

## Privacy

CallGuard does not request the `INTERNET` permission. The allowlist is stored in app-private SharedPreferences and is removed when the app is uninstalled or its data is cleared.
