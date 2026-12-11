# CallGuard

CallGuard is an Android-native call identification and screening app built with **Kotlin, Jetpack Compose, Android Telecom, and a small Rust number-matching library**. Its screening rules, allowlist, contact lookups, and histories are processed and stored locally on the device.

## Current project scope

- Screen incoming telephone calls delivered by Android to the app's `CallScreeningService`.
- Record incoming and outgoing call-screening events that Android Telecom delivers to that service.
- Apply local allow modes, a saved-number allowlist, schedule and pause controls, repeat-caller and recent-callback exceptions, and optional international-number filtering.
- Allow, reject, or silence screened incoming calls according to the active policy.
- Display protection status, rules, and local activity in three sections: **Protección**, **Reglas**, and **Actividad**.
- No account or advertising. Call screening, contact matching, allowlists, and local spam rules remain on-device. Optional community reputation lookups are available only after the user enables an explicit opt-in; they run after Android has received the call decision and never block calls.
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

## Complete architecture diagrams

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
        Decision["CallDecision.kt<br/>pure allow/block decisions"]
        Preferences["CallGuardPreferences.kt<br/>saved allowlist"]
        Contacts["ContactsRepository.kt<br/>PhoneLookup and display name"]
        Region["CountryCode.kt<br/>SIM-first region detection"]
        Matcher["NumberMatcher.kt"]
        PhoneNumbers["PhoneNumbers.kt<br/>offline libphonenumber matching"]
        NativeBridge["NativeFilter.kt<br/>JNI bridge"]
        Notifier["BlockedCallNotifier.kt<br/>quiet local notification"]
        SharedPrefs[("SharedPreferences<br/>policy, allowlist and histories")]
    end

    subgraph Native["Native library"]
        Rust["rust/src/lib.rs<br/>exact digit normalization and match"]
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
    UI -->|"read/update settings"| Policy
    UI -->|"read/update allowlist"| Preferences
    UI -->|"display local contact count"| Contacts
    Screening --> Policy
    Screening --> Decision
    Screening --> Preferences
    Screening --> Matcher
    Screening --> Contacts
    Screening --> Region
    Screening -->|"respondToCall()"| Telecom
    Contacts --> ContactsProvider
    Region --> Telephony
    Policy <--> SharedPrefs
    Preferences <--> SharedPrefs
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
    participant P as CallPolicy
    participant C as ContactsRepository
    participant A as CallGuardPreferences
    participant R as CountryCode
    participant M as NumberMatcher
    participant D as CallDecision
    participant H as Local history
    participant N as BlockedCallNotifier

    OS->>S: onScreenCall(incoming details)
    S->>S: Read number and presentation
    S->>P: isFilteringNow()
    alt Protection disabled, paused, or outside schedule
        P-->>S: Filtering inactive
        S->>OS: respondToCall(allow)
    else Filtering active
        P-->>S: Current allow mode and rules
        opt READ_CONTACTS granted and mode/rules need contacts
            S->>C: isNumberInContactsStrict(number)
            C-->>S: Contact match / no match
        end
        S->>A: getAllowedNumbers()
        A-->>S: Local allowlist
        S->>R: ownRegion()
        R-->>S: SIM region, network fallback, or unknown
        S->>M: matches(number, allowlist, region)
        M->>M: Rust exact-digit JNI fast path
        opt No native match
            M->>M: Kotlin libphonenumber fallback
        end
        M-->>S: Allowlist match
        S->>P: wasRecentlyCalled() / repeated caller
        P-->>S: Callback and repeat exceptions
        S->>D: Evaluate mode, number, contacts, exceptions and foreign rule
        D-->>S: Allow or block
        alt Policy or native linkage error
            S->>S: Fail-open: allow incoming call
        else Rejected and silence option enabled
            S->>OS: respondToCall(setSilenceCall)
        else Rejected and silence disabled
            S->>OS: respondToCall(disallow + reject)
        else Allowed
            S->>OS: respondToCall(allow)
        end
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
    participant H as SharedPreferences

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
        Settings[("SharedPreferences<br/>policy and allowlist")]
        Activity[("SharedPreferences<br/>activity and filtered history")]
        Callback[("SharedPreferences<br/>recent callbacks / repeat callers")]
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
    Screening --> Matching
    Matching --> Policy
    Settings --> Policy
    Policy --> TelecomResponse
    Policy --> Activity
    Policy --> Callback
    Settings --> UIOutput
    Activity --> UIOutput
    Activity --> Alert

    NoCloud["Screening path stays local · optional reputation lookup only after opt-in"]
    NoCloud -. "No app data upload path" .- Processing
```

**Platform boundaries:** Android only delivers eligible calls to third-party screening services. The service does not receive every restricted/private/unknown caller-ID event. CallGuard does not implement SMS screening, WhatsApp-specific or other third-party VoIP integration, system call-log access, default-dialer operation, or final call-outcome tracking.

### VoIP and messaging-app boundary

CallGuard's `CallScreeningService` handles telephone calls whose Telecom handle uses the `tel` scheme. It is not a general observer for WhatsApp, Telegram, or other messenger audio/video calls. A messenger's call history appearing in the phone app does not mean that Android delivers those calls to CallGuard's screening service.

Android's newer unified VoIP call-history integration (Android 16.1 / API 36.1 and later) is designed for each VoIP calling app to register its own calls through Jetpack Telecom's `CallsManager`. The system dialer can then display those registered records. It is not a passive API that lets CallGuard subscribe to another app's private call events. This project therefore does not claim WhatsApp call detection or blocking.

References: [Android CallScreeningService API](https://developer.android.com/reference/android/telecom/CallScreeningService) · [Android unified call history](https://developer.android.com/develop/connectivity/telecom/call-log-integration)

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
- **Nadie:** reject every incoming call delivered to the screening service while protection is active, including private numbers. This mode overrides contacts, the saved allowlist, repeat callers, and recent-callback exceptions.

The allowlist is managed in the app and stored locally. Only valid phone numbers are accepted; malformed text is rejected. Number comparison is strict: CallGuard does not match two numbers merely because their last seven digits are equal. The Rust fast path accepts exact full-digit matches with ordinary phone formatting, while Kotlin/libphonenumber handles valid regional equivalents.

### Master protection, schedule, and pause

- The master protection switch is enabled by default.
- The daily schedule is disabled by default. Its initial time range is **20:00–06:00**.
- When enabled, the schedule supports intervals that cross midnight. Equal start and end times mean all day.
- Temporary pause choices are **30, 60, or 120 minutes**.
- When protection is disabled, paused, or outside its active schedule, screened calls are allowed.

### Local spam reputation

- Users can add a valid phone number to an on-device spam list and classify it as possible fraud, identity impersonation, sales and advertising, automated calls, debt collection, surveys, silent or abandoned calls, harassment or threats, or another unwanted call. Reports can be entered manually or created from an incoming call in the local activity history.
- Each report stores its canonical E.164 number, category, report timestamp, and origin (manual or history). The versioned v2 record format migrates valid v1 entries on first access and ignores malformed records.
- The canonical-number index is stored alongside the records and queried with exact E.164 membership during call screening. Formatting variants normalize to the same number; suffix-only matches are never used.
- The Reglas screen can search the list, filter by category, change a report's category, and remove an entry. The report date and origin are displayed when available.
- During active protection, a number on this list is rejected (or silenced when that option is enabled). A saved contact (when **Contactos** mode is active) or an explicit allowlist entry remains trusted; recent-callback and repeat-caller exceptions do not override a spam report.
- The list is user-maintained, stored in private app preferences, and is never uploaded or synchronized. CallGuard does not ship with an invented or unverified spam-number database, and it does not claim automatic community-wide spam identification.
- Unknown numbers are not automatically labeled as spam. The repository currently does not contain a verified third-party/community reputation feed or automatic scoring based on other users' reports.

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
- Selecting the blocked-call notification opens the **Actividad** section, where blocked, silenced, and other detected call events appear together.
- History and preferences are stored on-device; they are not uploaded.

## Android permissions and platform limits

The manifest declares only:

- `READ_CONTACTS`: optional. Requested only when the active policy needs contact matching or contact exceptions; also used for the contact count and resolving a caller's saved display name.
- `POST_NOTIFICATIONS`: optional. Used for local filtered-call notifications on Android versions that require it.

CallGuard does **not** declare SMS permissions, `READ_CALL_LOG`, Accessibility, or notification-listener permissions. It does not become the default dialer or default SMS app.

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
- Kotlin/JVM unit tests run with simulated policy inputs, including strict phone-number validation, permission requirements, and daytime/overnight schedule boundaries.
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


## Optional community reputation service

The repository now includes a separately deployable Cloudflare Workers + D1 API under `server/`. It is an optional companion service, not part of the call-screening critical path. The on-device Kotlin + Rust engine remains authoritative and must continue to work offline.

The API supports batched E.164 reputation lookups and Turnstile-verified user-submitted reports. A community signal requires at least three reports and 60% category agreement; unknown numbers are never labeled safe, and community data must not automatically block calls. The Worker does not store contacts, call histories, device identifiers, or IP addresses.

**Android reputation lookup is optional and disabled by default.** The Protección screen includes an explicit opt-in. When enabled, after Android has already received the call-screening response, CallGuard may send only that incoming caller's canonical E.164 number to the API for an aggregated advisory lookup. The lookup has short timeouts, a six-hour same-number cache, and never affects allow/reject/silence decisions. Network failure is ignored. No contacts, call history, device identifiers, or outgoing numbers are uploaded. In-app report submission remains on the hosted Turnstile-verified web form; the Android app opens that form rather than bypassing its anti-abuse checks. See [server/README.md](server/README.md) for setup, deployment, privacy, and abuse-control instructions. Cloudflare resources must be created in the developer's own account; this repository does not provision a live server.
