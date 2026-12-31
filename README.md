# CallGuard

CallGuard is an Android-native call identification and screening app built with **Kotlin, Jetpack Compose, Android Telecom, and a Rust library for number matching and call identification**. Its screening rules, allowlist, contact lookups, and histories are processed and stored locally on the device.

## Version 0.6.0

**First steps.** In Protección, review contact access and select the Android screening role. Use Reglas → Simular y permitir to check an example without placing a call. Android 13 and newer hide the task preview. On older devices the secure window also prevents screenshots.

**Local screening.** Open Ajustes → Spam y países to select regions or import a UTF-8 TXT file (one valid international number starting with + per line, up to 1 MB and 50,000 unique numbers). Review the count before replacing the encrypted list. No reputation service is contacted. The numbering plan indicates the number's region, not a caller's location. A match or repeated calls can have innocent explanations. Risk labels describe local signals, not verified fraud.

- With protection active, Nadie and the manual blacklist still win. Emergency exceptions precede country, pattern and prefix blocks. These blocks also affect contacts. Check the preview before applying them. It reports matching numbers, including up to 20 examples, without saving the address book.
- After explicit exceptions, the imported list applies to unknown callers with contact permission. Meeting mode silences other unknown callers for one hour. Stronger blocks, the protection schedule, pause and the master switch still apply.
- Optional campaign detection uses the third distinct unknown number within 90 seconds sharing all but the final three digits. It requires contact permission, numbers of at least ten characters including +, and non-private mode. It uses the existing per-line and per-profile burst cache. Simulation does not add attempts.

**Profiles.** Create profiles in Ajustes → Perfiles y automatización. Add weekly time windows, optionally bounded by calendar dates. The newest matching window wins. Overnight windows use the starting day. Identical times cover a full day. Each call resolves the current profile in local time without a background polling service. Manual selection changes the fallback profile. Configure Descanso with Solo favoritos for a family-only schedule after marking those contacts as favorites. The active profile's own filtering schedule still applies.

**Activity.** Open Resumen in Actividad and tap a day in the weekly chart. Use Silenciadas for a dedicated filter. Select a group to delete its events together after confirmation. Deletion affects local activity and corresponding blocked entries, not the phone's call log or recent exception caches. The number menu includes local decision counts and a temporary one-hour permission. Undo is available in Activity after a successful manual block.

**Recovery.** The optional daily snapshot uses a separate Android Keystore key and atomic storage inside the app. Android can defer periodic jobs. Turning the option off deletes the snapshot. Export a password-protected backup before changing devices or uninstalling. Both formats include custom profiles, schedules, countries and the imported list. Neither includes call history, temporary exceptions or meeting status.

### Physical-device verification before distribution

Use a test phone and synthetic contacts. Test role removal, denial and re-grant of contact permission, locked recent-app previews, large fonts and TalkBack. Check a matching prefix preview, confirm and undo a block, exercise a meeting with a contact and an unknown test line, and verify the decision history for each SIM. Check scheduled transitions across midnight and the next daily snapshot after reboot. Restore only on a disposable test installation. Confirm the original installation can upgrade with the same signing key.

## Version 0.5.2

The screening service completes pending import recovery before using the active profile. Blocked alerts require a newly saved event and respect private mode. When favorites are required, a recent callback alone cannot grant access without contact permission. Explicit exceptions retain their existing priority.

History keeps the original number plus its international form when known at call time. Old national entries without reliable country information remain readable but are not automatically grouped or added to lists. To add such a number, use its full international form in Reglas or Mi lista. Lists show 20 entries per page.

If both local copies are unreadable, retry opening storage first. The recovery screen accepts a password-protected CallGuard backup with explicit confirmation. It verifies a new database before switching to it and retains the original separately. History, detected lines and temporary permissions are not recovered. The app lock remains in force.

## Version 0.5.1

Callback, repeat and burst tracking uses the active profile and the phone account supplied by Android. When the account is unavailable, the app uses a separate per-profile bucket. The prior version stored these short-lived exceptions without identifying their line or profile. They no longer grant access after updating. Existing call history, permanent lists and explicitly granted temporary permissions remain available.

## Version 0.5.0

Casa keeps the 0.4 settings. Trabajo and Descanso keep independent modes, schedules, favorites, contacts-only flags, repeat and callback rules, international filtering, silencing and rotating-number protection. Descanso starts with silencing enabled. Lists, line overrides, pause and the master switch remain shared.

With screening active, Nadie and the manual blocklist take precedence. Emergency exceptions then override patterns and prefixes. A question mark matches one digit. Ranges are inclusive, of equal length, with an identical first three digits. Optional rotating protection rejects the third distinct unknown caller within 90 seconds. This needs contact access and is disabled in private mode.

The encrypted mirror repairs a single damaged collection if its other copy is readable. Both copies share the database and Android Keystore key. Loss of the key or severe file damage requires a separate backup. The import journal restores old preferences after an interrupted import. Export verifies the written bytes.

Android 14 emulator tests run on synthetic numbers only. The signed upgrade uses the 0.5.0 artifact while retained. Robolectric tests cover API 29–36. Performance results on a virtual device are not physical-device guarantees.

## Version 0.4.0

The app migrates its call history, callback/repeat caches and local lists to AES-GCM authenticated SQLite collections with an Android Keystore key. It checks the decrypted snapshot before removing the original preference. Settings remain in private preferences. Encrypted, password-protected exports cover general rules, theme and permanent lists, excluding call history, temporary permissions, SIM overrides and the app lock. The app cannot recover lost passwords.

Private mode skips new history and recent-call exceptions, retaining previous records. Prefix blocks apply even to contacts. Temporary permissions can override Contacts-only mode but never override Nobody, prefix blocks or the manual blocklist. The simulator uses the same decisions without updating attempts. Line settings require Android to supply a stable account. The widget opens the app and reports the master switch. The Quick Settings tile is unavailable while app lock is enabled.

The weekly graph uses retained events. Filtering latency is measured before the system response. Synthetic stress tests are separate from Android provider and hardware tests. The Android 14 smoke workflow uses a fresh virtual device and a synthetic entry.

## Existing features

Open the gear to select AMOLED, light, dark or system colors. The optional app lock uses Android biometrics or the device credential. It covers the UI after the activity stops, suppresses caller details in CallGuard notifications and leaves screening active. It leaves the system call log unchanged.

Automatic cleanup is off until confirmed. A 7, 15 or 30 day window applies to both local histories immediately and through a persisted daily job. Android may defer jobs. Manual lists are preserved. Today's count covers the retained filtered history (up to 100 entries). Activity statistics cover the last 200 retained events. Grouping is by validated number, with the most recent event displayed. Search and filters apply before grouping.

When available, the phone account supplied by Android selects the SIM for region detection. Otherwise the device SIM/network is used. The contacts provider is queried live. Diagnostics check permissions, role, configuration and native library loading, without making a call.

## Current project scope

- Screen incoming telephone calls delivered by Android to the app's `CallScreeningService`.
- Record incoming and outgoing call-screening events that Android Telecom delivers to that service.
- Apply local allow modes, a saved-number allowlist, schedule and pause controls, repeat-caller and recent-callback exceptions, and optional international-number filtering.
- Allow, reject, or silence screened incoming calls according to the active policy.
- Display protection status, rules, and local activity in three sections: **Protección**, **Reglas**, and **Actividad**.
- Fully offline: no Internet permission, network requests, accounts, advertising, cloud services, community lookups, or synchronization. Call screening, contact matching, allowlists, spam rules, settings, and histories remain on-device.
- SMS handling and WhatsApp-specific/third-party VoIP integration are not implemented. CallGuard does not claim to identify every call made by other apps.

## Technology and architecture

| Layer | Implementation |
| --- | --- |
| Android app and UI | Kotlin, Jetpack Compose, Material 3, lifecycle-aware StateFlow |
| Presentation | CallGuardViewModel, ProtectionViewModel and HistoryViewModel |
| Domain | EvaluateCall, CallDecision, profiles, schedules and repository interfaces |
| Call integration | Android `CallScreeningService` and `ROLE_CALL_SCREENING` |
| Data | Android repositories, SharedPreferences and encrypted SQLite collections in Vault |
| Contacts | Android Contacts Provider, queried locally |
| Phone-number parsing | Bundled Google libphonenumber metadata |
| Native fast path | Rust library exposed to Kotlin through JNI |
| Automated tests | Rust unit tests and Kotlin/JVM unit tests |

### Clean Architecture and MVVM

The Android module uses packages under [com.callguard](app/src/main/java/com/callguard). `CallGuardFactory` injects local repositories into the three ViewModels. The domain package has no Android, Compose, storage or JNI imports. The screening service can evaluate a call without starting an activity or a ViewModel.

- **Screening** uses one `ScreeningSession` per call. `EvaluateCall` chooses which facts to request and in which order. `AdvancedRules` provides Android lookups and forwards preview mode to both attempt counters.
- **Protection and rules** share one settings snapshot. The repository resolves the current profile on each read and write, observes external changes and refreshes when a pause expires or a scheduled profile can change.
- **Activity** observes the encrypted history and number lists only while visible. The related StateFlows discard their cached rows after the last collector leaves. Read errors offer a retry. The UI keeps temporary selection and dialog state.
- **Preferences** holds the theme, access lock, profiles and retention settings. Screen-specific Android permission requests, biometric prompts and file pickers stay in the UI. Advanced rule editors and backup controls still use some platform adapters directly.

The JVM tests in `domain/screening` exercise decision precedence with simulated inputs. The tests in `presentation` inject a fake history repository and verify cancellation, retries and write failures.

## Architecture diagrams

The diagrams below describe the implementation currently present in this repository. They distinguish the Android components, local data sources, decision path, and the separate incoming/outgoing event flows.

### Component and dependency map

```mermaid
flowchart TB
    subgraph Android["Android platform"]
        Telecom["Android Telecom"]
        Role["ROLE_CALL_SCREENING"]
        ContactsProvider["Contacts Provider / PhoneLookup"]
        Telephony["TelephonyManager<br/>SIM and network country"]
        Notifications["Android NotificationManager"]
        Lifecycle["Android Activity / lifecycle"]
    end

    subgraph App["CallGuard Android application · Kotlin"]
        Manifest["AndroidManifest.xml<br/>permissions and service declaration"]
        Activity["MainActivity.kt<br/>Compose host and navigation"]
        UI["CallPolicyControls.kt<br/>Protección · Reglas · Actividad"]
        Screening["CallGuardScreeningService.kt<br/>onScreenCall()"]
        Policy["CallPolicy.kt<br/>rules, exceptions, history"]
        VM["presentation<br/>ViewModels and StateFlow"]
        Repos["data<br/>Android repositories"]
        Adapter["AdvancedRules.kt<br/>Android screening session"]
        Decision["domain/screening<br/>EvaluateCall and CallDecision"]
        Preferences["CallGuardPreferences.kt<br/>saved allowlist"]
        Contacts["ContactsRepository.kt<br/>PhoneLookup and display name"]
        Region["CountryCode.kt<br/>SIM-first region detection"]
        Matcher["NumberMatcher.kt"]
        PhoneNumbers["PhoneNumbers.kt<br/>offline libphonenumber matching"]
        NativeBridge["NativeFilter.kt<br/>JNI bridge"]
        Notifier["BlockedCallNotifier.kt<br/>quiet local notification"]
        SharedPrefs[("SharedPreferences<br/>settings and change signals")]
        Vault[("Vault<br/>encrypted SQLite collections")]
    end

    subgraph Native["Native library"]
        Rust["rust/src/lib.rs + identity.rs<br/>matching, classification and alert privacy"]
        JNI["libcallguard_native.so"]
    end

    subgraph Build["Build and automated checks"]
        Gradle["Gradle :app:preBuild"]
        Script["scripts/build-rust.sh"]
        Cargo["cargo-ndk"]
        CI[".github/workflows/android.yml"]
        KotlinTests["Kotlin/JVM tests"]
        RustTests["Rust unit tests"]
    end

    Telecom -->|"eligible call details"| Screening
    Role -. "authorizes screening role" .-> Screening
    Manifest --> Screening
    Manifest --> Activity
    Activity --> UI
    UI -->|"actions"| VM
    VM -->|"state"| UI
    VM -->|"domain interfaces"| Repos
    Repos --> Policy
    Repos --> Preferences
    Repos --> Contacts
    Repos --> SharedPrefs
    Screening --> Adapter
    Adapter --> Decision
    Adapter --> Policy
    Adapter --> Preferences
    Adapter --> Contacts
    Adapter --> Region
    Adapter --> Vault
    Preferences --> Matcher
    Screening -->|"respondToCall()"| Telecom
    Contacts --> ContactsProvider
    Region --> Telephony
    Policy <--> SharedPrefs
    Preferences <--> Vault
    Policy <--> Vault
    Screening -->|"persist call events"| Policy
    Screening -->|"rejected-call alert"| Notifier
    Notifier --> Notifications
    Notifier -->|"opens filtered history"| Activity
    Matcher --> NativeBridge
    NativeBridge --> JNI
    JNI --> Rust
    Matcher -->|"fallback / regional match"| PhoneNumbers
    Region -->|"region metadata"| PhoneNumbers

    Gradle --> Script
    Script --> Cargo
    Cargo -->|"arm64-v8a · armeabi-v7a · x86_64"| JNI
    CI --> RustTests
    CI --> Gradle
    CI --> KotlinTests
```

### Incoming-call decision sequence

```mermaid
sequenceDiagram
    autonumber
    participant OS as Android Telecom
    participant S as CallGuardScreeningService
    participant A as AdvancedRules
    participant D as EvaluateCall
    participant C as ContactsRepository
    participant H as Local history
    participant N as BlockedCallNotifier

    OS->>S: onScreenCall(incoming details)
    S->>A: decide(policy, number, signal, line)
    A->>D: Evaluate the current session
    D->>A: Check active state, mode and number
    opt Active mode with a visible number and no final decision
        D->>A: Check explicit lists and local rules in priority order
        opt Still undecided and contacts needed and permitted
            D->>A: Request contact match
            A->>C: lookupMatch(number, signal)
            C-->>A: Contact, favorite or no match
            A-->>D: Match only
        end
        opt Still undecided
            D->>A: Query applicable local risk signals and exceptions
        end
    end
    D-->>A: Decision and reason
    A-->>S: Verdict with optional caller information
    alt Evaluation fails or times out
        S->>OS: Allow the call
    else Silenced
        S->>OS: respondToCall(setSilenceCall)
    else Rejected
        S->>OS: respondToCall(disallow + reject)
    else Allowed
        S->>OS: respondToCall(allow)
    end
    Note over S,OS: The Telecom response is sent before optional history and notification work.
    S->>C: Optional display-name lookup (if permission granted)
    C-->>S: Contact name or unavailable
    S->>H: Save incoming event and timestamp locally
    opt Rejected or silenced
        S->>H: Add filtered-call history entry
        opt Rejected and notifications enabled/permitted
            S->>N: Show/update quiet local notification
        end
    end
```

### Outgoing-call event sequence

```mermaid
sequenceDiagram
    autonumber
    participant OS as Android Telecom
    participant S as CallGuardScreeningService
    participant P as CallPolicy
    participant C as ContactsRepository
    participant H as Vault

    OS->>S: onScreenCall(outgoing details)
    S->>S: Read supplied number, if available
    opt Recent-callback exception enabled and number available
        S->>P: rememberOutgoing(number)
        P->>H: Store number and timestamp (up to 7 days)
    end
    opt READ_CONTACTS granted and number available
        S->>C: lookupDisplayName(number)
        C-->>S: Display name or null
    end
    S->>P: recordCall(OUTGOING, OUTGOING_DETECTED)
    P->>H: Persist local activity event
    S-->>OS: Return without incoming-call response
    Note over OS,H: Detection does not prove connection, answer, missed status, completion, or duration.
```

### Local data boundaries

```mermaid
flowchart LR
    subgraph Inputs["On-device inputs"]
        CallDetails["Call details delivered by Telecom"]
        AddressBook["Contacts Provider"]
        SimInfo["SIM / network country"]
        UserRules["User-entered allowlist and settings"]
    end

    subgraph Processing["Local CallGuard processing"]
        Screening["Kotlin screening service"]
        Matching["Rust fast path + Kotlin fallback"]
        Policy["Kotlin policy and decision rules"]
    end

    subgraph Storage["On-device storage"]
        Settings[("SharedPreferences<br/>settings")]
        Lists[("Vault<br/>number lists")]
        Activity[("Vault<br/>activity and filtered history")]
        Callback[("Vault<br/>recent callbacks / repeat callers")]
    end

    subgraph Outputs["Local outputs"]
        TelecomResponse["Telecom allow / reject / silence response"]
        UIOutput["Compose screens and history"]
        Alert["Optional local notification"]
    end

    CallDetails --> Screening
    AddressBook --> Screening
    SimInfo --> Policy
    UserRules --> Settings
    UserRules --> Lists
    Lists --> Policy
    Screening --> Matching
    Matching --> Policy
    Settings --> Policy
    Policy --> TelecomResponse
    Policy --> Activity
    Policy --> Callback
    Settings --> UIOutput
    Activity --> UIOutput
    Activity --> Alert

    Offline["100% local · no Internet permission or network path"]
    Offline -. "All call decisions and data stay on-device" .- Processing
```

**Platform boundaries:** Android only delivers eligible calls to third-party screening services. The service does not receive every restricted/private/unknown caller-ID event. CallGuard does not implement SMS screening, WhatsApp-specific or other third-party VoIP integration, system call-log access, default-dialer operation, or final call-outcome tracking.

### VoIP and messaging-app boundary

CallGuard's `CallScreeningService` handles telephone calls whose Telecom handle uses the `tel` scheme. It is not a general observer for WhatsApp, Telegram, or other messenger audio/video calls. A messenger's call history appearing in the phone app does not mean that Android delivers those calls to CallGuard's screening service.

Android's newer unified VoIP call-history integration (Android 16.1 / API 36.1 and later) is designed for each VoIP calling app to register its own calls through Jetpack Telecom's `CallsManager`. The system dialer can then display those registered records. It is not a passive API that lets CallGuard subscribe to another app's private call events. This project therefore does not claim WhatsApp call detection or blocking.

References: [Android CallScreeningService API](https://developer.android.com/reference/android/telecom/CallScreeningService) · [Android unified call history](https://developer.android.com/develop/connectivity/telecom/call-log-integration)

### Incoming-call flow

1. Android Telecom delivers an eligible incoming call to `CallGuardScreeningService`.
2. CallGuard reads the current protection state, allow mode, schedule, pause state, exceptions, and saved allowlist.
3. Explicit lists use the canonical E.164 set first. Legacy entries may require the Rust digit matcher and Kotlin/libphonenumber for regional equivalents.
4. If no earlier rule has decided the call, contact access is granted and the selected rules need it, CallGuard queries the caller's number through Android's PhoneLookup provider.
5. The policy decides whether to allow, reject, or silence the call. The Telecom response is sent before optional history persistence and notification work.
6. The event is stored locally. If the call is rejected or silenced, it is also added to the filtered-call history.

If policy evaluation or the native matcher fails unexpectedly, the incoming call is allowed (fail-open) rather than risking an accidental rejection. The screening path is kept short and does not run a permanent polling service.

### Outgoing-call events

When Android Telecom delivers an outgoing call event to the selected screening role, CallGuard records an **outgoing detected** activity entry. If the recent-callback exception is enabled and a number is supplied, it also remembers that number locally for up to seven days.

These events only mean Android delivered call details to CallGuard. They do **not** establish that a call connected, was answered, was missed, or completed, and they do not provide call duration. The app does not read the system call log to infer final outcomes.

## Call protection rules

### Allow modes

- **Contactos:** by default, **Solo contactos** ignores the saved list, repeat callers and callbacks, including on upgrade. Disable this switch to use the saved list and optional exceptions. Repeat calls and callbacks default to off. Existing explicit settings are retained.
- **Mi lista:** allow numbers explicitly saved in CallGuard's allowlist, plus enabled exceptions. Contact membership alone does not grant access in this mode.
- **Nadie:** reject every incoming call delivered to the screening service while protection is active, including private numbers. This mode overrides contacts, the saved allowlist, repeat callers, and recent-callback exceptions.

The allowlist is managed in the app and stored locally. Only valid phone numbers are accepted; malformed text is rejected. Number comparison is strict: CallGuard does not match two numbers merely because their last seven digits are equal. The Rust fast path accepts exact full-digit matches with ordinary phone formatting, while Kotlin/libphonenumber handles valid regional equivalents.

### Master protection, schedule, and pause

- The master protection switch is enabled by default.
- The daily schedule is disabled by default. Its initial time range is **20:00–06:00**.
- When enabled, the schedule supports intervals that cross midnight. Equal start and end times mean all day.
- Temporary pause choices are **30, 60, or 120 minutes**.
- When protection is disabled, paused, or outside its active schedule, screened calls are allowed.

### Manual blocking

A number added to **Lista negra** in Reglas or Actividad overrides contacts, favorites and exceptions during active protection. CallGuard checks the manual blocklist before querying contacts. The separate category storage code is not connected to screening or the interface. There is no automatic spam classification.

A worker evaluates incoming calls. If the decision is still pending after 3.5 seconds, the service attempts to allow the call and cancel the lookup. Provider failures also allow undecided calls.

### Exceptions and advanced rules

- **Llamadas repetidas:** optionally allow a repeat caller when the same number calls again within three minutes. This exception is unavailable in **Nadie** mode.
- **Devoluciones:** optionally allow numbers the user dialed within the previous seven days. Android must deliver the outgoing call details to CallGuard for the number to be remembered.
- **Números internacionales:** optionally reject valid numbers classified as belonging to another country. The call SIM country is preferred when available; network country is used only as a fallback. Unknown, invalid, or unclassifiable numbers are not guessed to be foreign. Known contacts, saved allowlist entries, and recent callbacks remain exceptions. On dual-SIM devices, the device region may not represent the SIM used for a particular call.
- **Silenciar bloqueadas:** suppress the ringtone instead of rejecting the call. The call remains available in the phone app; silence is not a hard block.
- **Avisos de bloqueo:** optionally show one quiet, updating local notification for rejected calls. Android 13 and later require notification permission for these alerts.

## Rust and Kotlin identification

Rust classifies current and legacy history outcomes and chooses whether an identification alert may show a contact name, a number, a generic label or nothing. Kotlin passes only status codes and availability flags for these decisions. It keeps contact details, permissions, Android Telecom and Compose on the Android side. The Kotlin fallback preserves privacy if the library is unavailable.

To exercise the JNI entry points directly on a development host with JDK 21, run the following from the repository root. The host library is for JVM tests only. Android packaging builds its own libraries for all three supported ABIs.

```bash
cargo build --manifest-path rust/Cargo.toml
CALLGUARD_REQUIRE_JNI=1 \
  gradle :app:testDebugUnitTest --tests '*NativeBridgeTest' --rerun-tasks -x buildRust
```

## Activity and local history

In **Protección**, select CallGuard as the Android screening app. Contact access is optional for identification by name. In **Ajustes → Identificar llamadas**, enable a silent 30-second notification for allowed incoming and detected outgoing calls. It shows a saved name or the available number. This setting is off by default. Private mode suppresses these alerts, and app lock or number masking hides caller details. Android controls which calls are delivered and when notifications appear.

**Entrantes** includes allowed, rejected and silenced events. **Salientes** includes outgoing events. The two totals cover the retained history. **Agrupar** keeps different directions and outcomes separate.

- **Ver más** shows another 20 events. **Borrar historial** clears both local histories and recent exception records after confirmation. It preserves manual lists and the system call log.
- **Actividad** stores up to 200 incoming and outgoing screening events, sorted newest first.
- Entries show the available contact display name, phone number, direction, event label, and timestamp. If Android supplies no caller number, the entry uses **Número privado**.
- The event labels describe detection or the screening action. They do not imply that an incoming or outgoing call was answered, connected, missed, or completed.
- The filtered-call history stores up to 100 rejected or silenced calls and preserves older-format entries when reading history.
- Selecting the blocked-call notification opens the **Actividad** section, where blocked, silenced, and other detected call events appear together.
- History and preferences are stored on-device; they are not uploaded.

## Android permissions and platform limits

The manifest declares only:

- `USE_BIOMETRIC` enables the optional local app lock with device credential fallback.
- `RECEIVE_BOOT_COMPLETED` lets Android persist the optional daily cleanup job across reboots.

- `READ_CONTACTS`: optional. Used for contact rules, counts and identifying saved callers. You can grant it independently of the selected mode.
- `POST_NOTIFICATIONS`: optional. Used for local call identification and filtered-call notifications on Android versions that require it.

CallGuard does **not** declare SMS permissions, `READ_CALL_LOG`, Accessibility, or notification-listener permissions. It does not become the default dialer or default SMS app.

The user must grant CallGuard Android's **Call Screening** role for the core screening service to receive eligible calls. The app supports Android 10 (API 29) and later. Android may withhold restricted, unknown, unavailable, or payphone caller-ID calls from third-party screening services; CallGuard cannot guarantee handling calls the platform does not deliver.

Without `READ_CONTACTS`, Android may withhold calls from saved contacts before they reach a third-party screening service. Contact lookup and the displayed contact count are also unavailable. In **Contactos** mode, this can limit protection because CallGuard cannot verify contact membership for calls it receives. If the contacts provider fails during policy evaluation, CallGuard fails open.

## Build requirements

- Android Studio / Android SDK with **API 35**.
- **JDK 21** (tests for Android 16, bytecode target 17).
- Android NDK (CI currently installs **27.2.12479018**).
- Rust stable with targets `aarch64-linux-android`, `armv7-linux-androideabi`, and `x86_64-linux-android`.
- `cargo-ndk` (`cargo install cargo-ndk`).
- Gradle **8.9** for the current CI workflow.

The Android app uses `minSdk 29`, `targetSdk 35`, `versionName 0.6.0`, and `versionCode 9`.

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
- Kotlin/JVM unit tests run with simulated policy inputs, including strict phone-number validation, permission requirements, and daytime/overnight schedule boundaries.
- Only pushes and manual runs on `main` can build a signed Release APK. Credentials are scoped to the signing step, after unit and JNI tests.
- Debug and signed Release APKs are uploaded as workflow artifacts when their corresponding build steps run.

An Android 14 emulator checks launch, reboot, list persistence and synthetic incoming calls. These checks do not certify a physical device, outgoing carrier calls or dual-SIM behavior.

## Release signing in GitHub Actions

For push and manual workflow runs on `main`, configure these repository Actions secrets under **Settings → Secrets and variables → Actions**:

- `KEYSTORE_BASE64`: Base64-encoded release keystore file (`.jks` or `.keystore`).
- `KEYSTORE_PASSWORD`: keystore password.
- `KEY_ALIAS`: signing key alias.
- `KEY_PASSWORD`: key password.

The workflow decodes the keystore into the runner's temporary directory and passes credentials through environment variables. It uploads the signed artifact as `CallGuard-release-signed`. Never commit the keystore or print secret values in logs. A local `assembleRelease` also requires `KEYSTORE_PATH` plus the same password and alias environment variables.

To prepare a prerelease, run **Publish signed Android release** on `main` with the successful signed Android build run ID and a matching tag such as `v0.6.0`. The build must come from a push or a manual dispatch on the current commit of this repository’s `main`. Both paths run the same emulator checks. Push and manual runs have separate concurrency groups. A new pull request build can cancel an outdated build for the same PR.

## Reference and licensing

[BlockCall](https://github.com/blockcallcm/BlockCall) (GPL-3.0) was reviewed as a functional reference for call-screening features. CallGuard retains its own Kotlin + Rust architecture and does not vendor BlockCall source files. Review BlockCall's license before copying or adapting any of its code in future changes.

