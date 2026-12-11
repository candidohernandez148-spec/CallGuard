# CallGuard

CallGuard is an Android call-screening app built with **Kotlin + Jetpack Compose** and a small **Rust** filtering core.

## Project direction

- Android-native call screening through `CallScreeningService`.
- Contact-based allowlist: phone numbers saved in the device address book are allowed; numbers not found in contacts are rejected.
- Contacts are read locally when an incoming call is screened. Changes to the address book apply to the next call without manual re-import.
- Contacts are not uploaded, copied to a server, or synchronized with a backend.
- No account, ads, backend, network access, or `INTERNET` permission.
- Kotlin owns Android lifecycle, Telecom integration, contacts permission, and UI.
- Rust provides an exact-digit fast path; Kotlin uses bundled Google libphonenumber for strict region-aware phone-number comparison.
- Google libphonenumber supplies bundled, offline international-number metadata; it makes no runtime network requests.

## Requirements

- Android Studio with Android SDK 35 and JDK 17.
- Android NDK (the CI workflow installs NDK 27.2.12479018).
- Rust stable and `cargo-ndk` (`cargo install cargo-ndk`).
- Android 10 (API 29) or newer. The app sets minSdk 29 because the standard Android Call Screening role is required for its core function.

## Build

The Gradle `preBuild` task compiles the Rust library for arm64-v8a, armeabi-v7a, and x86_64. Install the Android NDK and Rust tools first, then run:

```bash
cargo test --manifest-path rust/Cargo.toml
gradle :app:assembleDebug
gradle :app:testDebugUnitTest
gradle :app:assembleRelease
```

## Automated testing policy

CallGuard uses **simulated and automated tests only**. CI runs Rust unit tests and Kotlin/JVM unit tests against synthetic phone numbers, policy inputs, timestamps, and regional-number examples. The workflow builds Debug and unsigned Release APKs and does not provision an emulator, connect an Android device, place or receive a real call, use a SIM, or interact with a carrier. The Release artifact is unsigned and must be signed through a controlled release process before distribution. No real-call/device test is part of the acceptance criteria. A passing simulation verifies only the tested code paths; it does not certify behavior on a handset or mobile network.

## How it works

1. Grant CallGuard the Android Call Screening role.
2. Optionally grant contacts access when using the Contacts allow mode.
3. On incoming calls, CallGuard evaluates the selected mode, local allowlist, schedule, pause state and enabled exceptions.
4. Contact matching and number normalization are performed locally; outgoing calls observed by Telecom can be remembered for the seven-day callback exception.

The app reads contacts at call time, so additions and deletions apply to the next screened call. If contacts access or the call-screening role is denied, the home screen keeps a manual recovery path. Android normally withholds calls from saved contacts from the screening service unless READ_CONTACTS is granted. In Contacts mode, this system behavior lets saved contacts ring while CallGuard screens the unknown callers Android delivers; without the permission, contact lookup and contact counts are unavailable. In Saved List and Nobody modes, missing READ_CONTACTS limits protection because Android may omit calls from contacts before CallGuard can evaluate them. If the contacts provider or native matcher fails unexpectedly, CallGuard allows the call rather than risking a false block. Unknown numbers delivered by Android are evaluated only while the applicable protection rules are active. Calls whose caller-ID presentation is restricted, unknown, unavailable, or payphone may not be delivered to a third-party CallScreeningService at all; CallGuard cannot promise to block those calls through this API.

## Privacy

CallGuard does not request the `INTERNET` permission. `READ_CONTACTS` is optional and used only for contact matching; `POST_NOTIFICATIONS` is optional and used only for user-requested local alerts. Contact data and call history stay on the device and are not transmitted to a server.

## Call protection features

CallGuard keeps its Android-native Kotlin + Jetpack Compose app and Rust number matcher. The local policy layer adds:

- Three allow modes: contacts plus your saved allowlist, saved allowlist only, or nobody.
- A master protection switch and an optional daily schedule (disabled by default; when enabled, the initial interval is 20:00–06:00).
- Temporary pauses of 30, 60, or 120 minutes.
- Optional repeat-caller handling: a second call from the same number within three minutes is allowed. This exception does not override the strict “Nobody” mode.
- A local blocked-call history capped at 100 entries.
- A local activity history for incoming and outgoing call-screening events. These entries mean the call was detected by Android Telecom; they do not claim that the call was answered, connected, missed, or completed. The screening role does not provide final call outcomes or duration.
- A local allowlist editor in the home screen.

The schedule and pause are evaluated at call time. The screening service stays short and synchronous; it does not run a permanent background polling loop. If the contacts provider or native matcher fails unexpectedly, the service allows the call rather than accidentally rejecting a legitimate caller.

## Advanced call controls

CallGuard can also:

- Allow callbacks from numbers the user dialed in the previous seven days. Android reports outgoing calls to the selected call-screening role; the app stores at most 50 recent numbers locally and expires them after seven days.
- Optionally identify international numbers using bundled phone-number metadata and region-aware international dialing prefixes, with the device's default SIM region (network region only as a fallback). Shared calling-code regions are distinguished where metadata permits. On dual-SIM devices, Android's default telephony subscription may not identify the SIM associated with a specific incoming call, so international classification remains a conservative device-region estimate. Unknown or invalid numbers are never guessed to be foreign. Contacts, saved allowlist numbers and recent callbacks remain exceptions.
- Silence a call instead of rejecting it. Android keeps the call available in the dialer, but suppresses its ringtone; it is not a hard block.
- Show one quiet, updating notification for filtered calls. Android 13 and later require the user to grant notification permission.

These features do not use an Internet connection or upload call history. The country-code lookup is offline and intentionally conservative; local-format numbers are never guessed to be international.

## SMS

SMS silencing has been removed. Android does not provide a reliable way for a non-default SMS app to selectively silence notifications generated by another messaging app. CallGuard does not request SMS permissions and does not become the default SMS application.

## Reference and licensing

BlockCall (GPL-3.0) was reviewed as a functional reference for call-screening features: https://github.com/blockcallcm/BlockCall. CallGuard retains its own Kotlin + Rust architecture and does not vendor BlockCall source files. Review BlockCall's license before copying or adapting any of its code in future changes.



### Signed release APK (GitHub Actions)

The workflow signs the Release APK using four repository Actions secrets. Configure these exact names under **Settings → Secrets and variables → Actions**:

- `KEYSTORE_BASE64`: Base64 encoding of the release keystore file (`.jks` or `.keystore`).
- `KEYSTORE_PASSWORD`: keystore password.
- `KEY_ALIAS`: signing key alias.
- `KEY_PASSWORD`: key password.

The workflow decodes the keystore only into the runner's temporary directory, passes credentials through environment variables, and uploads `CallGuard-release-signed`. Never commit the keystore or print secret values in logs. A local `assembleRelease` also requires the same environment variables and a valid `KEYSTORE_PATH`.
