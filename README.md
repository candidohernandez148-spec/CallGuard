# CallGuard

CallGuard is an Android call-screening app built with **Kotlin + Jetpack Compose** and a small **Rust** filtering core.

## Project direction

- Android-native call screening through `CallScreeningService`.
- Contact-based allowlist: phone numbers saved in the device address book are allowed; numbers not found in contacts are rejected.
- Contacts are read locally when an incoming call is screened. Changes to the address book apply to the next call without manual re-import.
- Contacts are not uploaded, copied to a server, or synchronized with a backend.
- No account, ads, backend, network access, or `INTERNET` permission.
- Kotlin owns Android lifecycle, Telecom integration, contacts permission, and UI.
- Rust owns deterministic phone-number normalization and contact-number matching.
- Google libphonenumber supplies bundled, offline international-number metadata; it makes no runtime network requests.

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

## How it works

1. Grant CallGuard the Android Call Screening role.
2. Optionally grant contacts access when using the Contacts allow mode.
3. On incoming calls, CallGuard evaluates the selected mode, local allowlist, schedule, pause state and enabled exceptions.
4. Contact matching and number normalization are performed locally; outgoing calls observed by Telecom can be remembered for the seven-day callback exception.

The app reads contacts at call time, so additions and deletions apply to the next screened call. Android normally withholds calls from saved contacts from the screening service unless READ_CONTACTS is granted. In Contacts mode, this system behavior lets saved contacts ring while CallGuard screens the unknown callers Android delivers; without the permission, contact lookup and contact counts are unavailable. In Saved List and Nobody modes, missing READ_CONTACTS limits protection because Android may omit calls from contacts before CallGuard can evaluate them. If the contacts provider or native matcher fails unexpectedly, CallGuard allows the call rather than risking a false block. Unknown/private numbers are filtered only while the applicable protection rules are active. Android and carrier behavior can vary; validate screening on a real device before relying on it.

## Privacy

CallGuard does not request the `INTERNET` permission. `READ_CONTACTS` is optional and used only for contact matching; `POST_NOTIFICATIONS` is optional and used only for user-requested local alerts. Contact data and call history stay on the device and are not transmitted to a server.

## Call protection features

CallGuard keeps its Android-native Kotlin + Jetpack Compose app and Rust number matcher. The local policy layer adds:

- Three allow modes: contacts plus your saved allowlist, saved allowlist only, or nobody.
- A master protection switch and an optional daily schedule (default 20:00–06:00; the schedule can be turned off).
- Temporary pauses of 30, 60, or 120 minutes.
- Optional repeat-caller handling: a second call from the same number within three minutes is allowed. This exception does not override the strict “Nobody” mode.
- A local blocked-call history capped at 100 entries.
- A local allowlist editor in the home screen.

The schedule and pause are evaluated at call time. The screening service stays short and synchronous; it does not run a permanent background polling loop. If the contacts provider or native matcher fails unexpectedly, the service allows the call rather than accidentally rejecting a legitimate caller.

## Advanced call controls

CallGuard can also:

- Allow callbacks from numbers the user dialed in the previous seven days. Android reports outgoing calls to the selected call-screening role; the app stores at most 50 recent numbers locally and expires them after seven days.
- Optionally identify explicit international numbers (plus prefix or 00 prefix) using bundled phone-number metadata and the device's default SIM region (network region only as a fallback). Shared calling-code regions are distinguished where metadata permits. On dual-SIM devices, Android's default telephony subscription may not identify the SIM associated with a specific incoming call, so international classification remains a conservative device-region estimate. Unknown or invalid numbers are never guessed to be foreign. Contacts, saved allowlist numbers and recent callbacks remain exceptions.
- Silence a call instead of rejecting it. Android keeps the call available in the dialer, but suppresses its ringtone; it is not a hard block.
- Show one quiet, updating notification for filtered calls. Android 13 and later require the user to grant notification permission.

These features do not use an Internet connection or upload call history. The country-code lookup is offline and intentionally conservative; local-format numbers are never guessed to be international.

## SMS

SMS silencing has been removed. Android does not provide a reliable way for a non-default SMS app to selectively silence notifications generated by another messaging app. CallGuard does not request SMS permissions and does not become the default SMS application.

## Reference and licensing

BlockCall (GPL-3.0) was reviewed as a functional reference for call-screening features: https://github.com/blockcallcm/BlockCall. CallGuard retains its own Kotlin + Rust architecture and does not vendor BlockCall source files. Review BlockCall's license before copying or adapting any of its code in future changes.

