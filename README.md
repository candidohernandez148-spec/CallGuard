# CallGuard

CallGuard is an Android-native call identification and screening app built with **Kotlin, Jetpack Compose, Android Telecom, and a small Rust number-matching library**. Its screening rules, allowlist, contact lookups, and histories are processed and stored locally on the device.

## Current project scope

- Screen incoming telephone calls delivered by Android to the app's `CallScreeningService`.
- Record incoming and outgoing call-screening events that Android Telecom delivers to that service.
- Apply local allow modes, a saved-number allowlist, schedule and pause controls, repeat-caller and recent-callback exceptions, and optional international-number filtering.
- Allow, reject, or silence screened incoming calls according to the active policy.
- Display protection status, rules, and local activity in three sections: **Protección**, **Reglas**, and **Actividad**.
- No account, advertising, backend, cloud synchronization, or runtime Internet access.
- SMS handling and WhatsApp-specific/third-party VoIP integration are not implemented. CallGuard does not claim to identify every call made by other apps.

## Technology and architecture

| Layer | Implementation |
| --- | --- |
| Android app and UI | Kotlin, Jetpack Compose, Material 3 |
| Call integration | Android `CallScreeningService` and `ROLE_CALL_SCREENING` |
| Policy and persistence | Kotlin and on-device SharedPreferences |
| Contacts | Android Contacts Provider, queried locally |
| Phone-number parsing | Bundled Google libphonenumber metadata |
| Native fast path | Rust library exposed to Kotlin through JNI |
| Automated tests | Rust unit tests and Kotlin/JVM unit tests |

### Incoming-call flow

1. Android Telecom delivers an eligible incoming call to `CallGuardScreeningService`.
2. CallGuard reads the current protection state, allow mode, schedule, pause state, exceptions, and saved allowlist.
3. If contact access is granted and the selected rules need it, CallGuard looks up only the caller's number through Android's PhoneLookup provider. It does not need to import the full address book for each call.
4. The number matcher first tries Rust's exact digit-normalization fast path, then uses Kotlin/libphonenumber for region-aware comparison.
5. The policy decides whether to allow, reject, or silence the call. The Telecom response is sent before optional history persistence and notification work.
6. The event is stored locally. If the call is rejected or silenced, it is also added to the filtered-call history.

If policy evaluation or the native matcher fails unexpectedly, the incoming call is allowed (fail-open) rather than risking an accidental rejection. The screening path is kept short and does not run a permanent polling service.

### Outgoing-call events

When Android Telecom delivers an outgoing call event to the selected screening role, CallGuard records an **outgoing detected** activity entry. If the recent-callback exception is enabled and a number is supplied, it also remembers that number locally for up to seven days.

These events only mean Android delivered call details to CallGuard. They do **not** establish that a call connected, was answered, was missed, or completed, and they do not provide call duration. The app does not read the system call log to infer final outcomes.

## Call protection rules

### Allow modes

- **Contactos:** allow numbers found in the device contacts, plus saved allowlist entries and enabled exceptions.
- **Mi lista:** allow numbers explicitly saved in CallGuard's allowlist, plus enabled exceptions. Contact membership alone does not grant access in this mode.
- **Nadie:** reject numbered incoming calls while protection is active; the mode intentionally overrides repeat-caller and recent-callback exceptions.

The allowlist is managed in the app and stored locally. Number comparison is strict: CallGuard does not match two numbers merely because their last seven digits are equal.

### Master protection, schedule, and pause

- The master protection switch is enabled by default.
- The daily schedule is disabled by default. Its initial time range is **20:00–06:00**.
- When enabled, the schedule supports intervals that cross midnight. Equal start and end times mean all day.
- Temporary pause choices are **30, 60, or 120 minutes**.
- When protection is disabled, paused, or outside its active schedule, screened calls are allowed.

### Exceptions and advanced rules

- **Llamadas repetidas:** optionally allow a repeat caller when the same number calls again within three minutes. This exception is unavailable in **Nadie** mode.
- **Devoluciones:** optionally allow numbers the user dialed within the previous seven days. Android must deliver the outgoing call details to CallGuard for the number to be remembered.
- **Números internacionales:** optionally reject valid numbers classified as belonging to another country. The device SIM country is preferred; network country is used only as a fallback. Unknown, invalid, or unclassifiable numbers are not guessed to be foreign. Known contacts, saved allowlist entries, and recent callbacks remain exceptions. On dual-SIM devices, the device region may not represent the SIM used for a particular call.
- **Silenciar bloqueadas:** suppress the ringtone instead of rejecting the call. The call remains available in the phone app; silence is not a hard block.
- **Avisos de bloqueo:** optionally show one quiet, updating local notification for rejected calls. Android 13 and later require notification permission for these alerts.

## Activity and local history

- **Actividad** stores up to 200 incoming and outgoing screening events, sorted newest first.
- Entries show the available contact display name, phone number, direction, event label, and timestamp. If Android supplies no caller number, the entry uses **Número privado**.
- The event labels describe detection or the screening action. They do not imply that an incoming or outgoing call was answered, connected, missed, or completed.
- The filtered-call history stores up to 100 rejected or silenced calls and preserves older-format entries when reading history.
- The notification opens the app's filtered-call history.
- History and preferences are stored on-device; they are not uploaded.

## Android permissions and platform limits

The manifest declares only:

- `READ_CONTACTS`: optional. Used for contact matching, contact count, and resolving a caller's saved display name.
- `POST_NOTIFICATIONS`: optional. Used for local filtered-call notifications on Android versions that require it.

CallGuard does **not** declare `INTERNET`, SMS permissions, `READ_CALL_LOG`, Accessibility, or notification-listener permissions. It does not become the default dialer or default SMS app.

The user must grant CallGuard Android's **Call Screening** role for the core screening service to receive eligible calls. The app supports Android 10 (API 29) and later. Android may withhold restricted, unknown, unavailable, or payphone caller-ID calls from third-party screening services; CallGuard cannot guarantee handling calls the platform does not deliver.

Without `READ_CONTACTS`, Android may withhold calls from saved contacts before they reach a third-party screening service. Contact lookup and the displayed contact count are also unavailable. In **Contactos** mode, this can limit protection because CallGuard cannot verify contact membership for calls it receives. If the contacts provider fails during policy evaluation, CallGuard fails open.

## Build requirements

- Android Studio / Android SDK with **API 35**.
- **JDK 17**.
- Android NDK (CI currently installs **27.2.12479018**).
- Rust stable with targets `aarch64-linux-android`, `armv7-linux-androideabi`, and `x86_64-linux-android`.
- `cargo-ndk` (`cargo install cargo-ndk`).
- Gradle **8.9** for the current CI workflow.

The Android app uses `minSdk 29`, `targetSdk 35`, `versionName 0.1.0`, and `versionCode 1`.

The Gradle `preBuild` task invokes `scripts/build-rust.sh`, which builds the Rust library for **arm64-v8a**, **armeabi-v7a**, and **x86_64** and places the JNI libraries under `app/src/main/jniLibs`.

Run from the repository root after installing the requirements:

```bash
cargo test --manifest-path rust/Cargo.toml
gradle :app:assembleDebug
gradle :app:testDebugUnitTest
gradle :app:assembleRelease
```

A local Release build requires the signing environment variables described below.

## Automated verification and device testing

The GitHub Actions workflow `.github/workflows/android.yml` runs on pushes to `main`, pull requests targeting `main`, and manual dispatch.

- Rust unit tests run with synthetic inputs.
- Android Debug APK is built.
- Kotlin/JVM unit tests run with simulated policy inputs.
- On non-pull-request runs, the workflow also prepares the configured signing keystore and builds a signed Release APK.
- Debug and signed Release APKs are uploaded as workflow artifacts when their corresponding build steps run.

These are automated build and unit-test checks. The tests do not provision an emulator, connect a physical Android device, use a SIM, place or receive a real call, or interact with a carrier. A passing workflow verifies only the covered code paths; it is not a real-device or mobile-network certification. Physical-device testing must be performed separately.

## Release signing in GitHub Actions

For push and manual workflow runs, configure these repository Actions secrets under **Settings → Secrets and variables → Actions**:

- `KEYSTORE_BASE64`: Base64-encoded release keystore file (`.jks` or `.keystore`).
- `KEYSTORE_PASSWORD`: keystore password.
- `KEY_ALIAS`: signing key alias.
- `KEY_PASSWORD`: key password.

The workflow decodes the keystore into the runner's temporary directory and passes credentials through environment variables. It uploads the signed artifact as `CallGuard-release-signed`. Never commit the keystore or print secret values in logs. A local `assembleRelease` also requires `KEYSTORE_PATH` plus the same password and alias environment variables.

## Reference and licensing

[BlockCall](https://github.com/blockcallcm/BlockCall) (GPL-3.0) was reviewed as a functional reference for call-screening features. CallGuard retains its own Kotlin + Rust architecture and does not vendor BlockCall source files. Review BlockCall's license before copying or adapting any of its code in future changes.
