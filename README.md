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

1. Grant CallGuard access to read contacts.
2. Grant CallGuard the Android Call Screening role.
3. On each incoming call, CallGuard reads the phone numbers in the local address book and passes them to the Rust matcher.
4. Numbers matching a contact are allowed; unknown, unavailable, or private numbers are rejected.

The app reads contacts at call time, so additions and deletions take effect on the next screened call. If contacts permission is revoked or the contacts provider cannot be read, the filter fails closed and rejects the call. Android and carrier behavior can vary; validate screening on a real device before relying on it.

## Privacy

CallGuard requests only `READ_CONTACTS` for local caller matching and does not request the `INTERNET` permission. Contact data is read from Android's Contacts Provider and is not transmitted or persisted by CallGuard.

## Optional SMS silencing

- SMS silencing is opt-in and disabled by default.
- CallGuard listens for Android's `SMS_RECEIVED` broadcast; it does not become the default SMS app and does not write, delete, or store SMS messages.
- The sender is checked against the local Contacts Provider using the same Rust number matcher as call screening.
- Messages from contacts are left alone. For an unknown sender, CallGuard briefly applies a contacts-only priority notification policy while the messaging app posts its notification, then restores the previous notification policy.
- This requires `RECEIVE_SMS`, `READ_CONTACTS`, and the user's special Do Not Disturb policy access. Android/carrier/device behavior can vary. Some Android installers may restrict granting `RECEIVE_SMS`; the feature remains inactive unless all required access is granted.
- The temporary priority policy can briefly affect other notifications during the SMS arrival window. If Do Not Disturb was already active, CallGuard does not change it.
- SMS is still received and retained by the user's existing messaging app. This feature does not block SMS, RCS, WhatsApp, or other internet-messaging services.
- No message body or phone number is transmitted or persisted by CallGuard.
