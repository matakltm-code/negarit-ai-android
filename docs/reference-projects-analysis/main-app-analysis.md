# Negarit AI — Main App Analysis

Negarit AI (`ነጋሪት ድምፅ ረዳት`) is an offline-first, bilingual Amharic (`አማርኛ`) and English voice assistant for Android. It is built with Kotlin, Jetpack Compose, and Material 3. This document describes what the code does today and where the gaps are.

## 1. Snapshot

| Item | Value |
| --- | --- |
| Namespace / application ID | `com.example` / `com.aistudio.negaritai.kxmpzq` |
| SDK | `minSdk 24`, `targetSdk 37`, `compileSdk 37` |
| Build | AGP 9.1.1, Kotlin 2.4.21, Gradle 9.3.1, JDK 11 bytecode target |
| UI | Jetpack Compose BOM `2026.06.01`, Material 3, Navigation Compose 2.8.9, `FragmentActivity` host |
| Data | Room 2.7.0 (schema v2, exported), Preferences DataStore 1.1.7 |
| Background work | WorkManager 2.10.1, foreground services |
| Networking | OkHttp 4.10.0 only (no Retrofit/Moshi at runtime) |
| Security | `androidx.biometric` 1.1.0, custom `SafetyPolicy` |
| Main source | 53 Kotlin files, about 14.9k lines under `app/src/main/java` |
| Tests | 8 JVM/Robolectric suites, 56 `@Test` methods |

There is no Firebase, no ML Kit, no ONNX Runtime, no LiteRT-LM runtime, and no native speech library in the Gradle dependencies. The app is currently a **safe, offline, single-shot intent launcher** with a strong UI and safety foundation. It is not yet a screen-reading agent.

## 2. Architecture

### 2.1 Manual dependency injection

`NegaritApplication` creates one `AppContainer` (`app/src/main/java/com/example/NegaritApplication.kt`). The container owns:

- `NegaritDatabase` + `HistoryRepository` (Room)
- `NegaritPreferencesRepository` (DataStore)
- `ModelStorageLayout`, `ModelRegistryMigrator`, `ResumableModelDownloader`
- `AudioCaptureManager` (`PcmAudioRecorder` + VAD)
- `AsrEngine` = `SimulatedTinyAsrEngine` (hardcoded today)
- `AsrController`
- `SlmPlanner` = `LocalRuleSlmPlanner` (wraps the deterministic parser)
- `ContactLookupRepository`
- `TtsFeedbackManager`
- `ActionExecutor`

The container calls `reconcileModelRegistry()` in the background at startup. The application also registers `ActivityLifecycleCallbacks` and `onTrimMemory` to release idle TTS resources.

### 2.2 State and ViewModel split

`NegaritViewModel` (about 200 lines) is a facade over four focused ViewModels:

| ViewModel | Lines | Responsibility |
| --- | --- | --- |
| `VoiceHubViewModel` | 659 | Mic capture, ASR collection, planning, confirmation, execution, overlay preview |
| `ModelManagerViewModel` | 760 | Model catalog, downloads, verification, custom URLs, playground |
| `HistoryViewModel` | 159 | Command history and offline notes CRUD |
| `SettingsViewModel` | 107 | Language, VAD threshold, safety toggles |

`FeatureGateCalculator.compute(...)` in `model/FeatureGateState.kt` is a pure function. It derives one `FeatureGateState` from permissions, model states, demo mode, STT availability, TTS status, and preferences. This drives Voice Hub gating, model CTAs, overlay gating, and warnings. It is directly unit-testable.

### 2.3 Persistence

- **Room** (`data/local/NegaritDatabase.kt`): entities `VoiceCommandEntity` (`voice_commands`) and `LocalNoteEntity` (`local_notes`). `MIGRATION_1_2` adds `auditSource`. `exportSchema = true`, with `app/schemas/.../2.json` committed.
- **DataStore** (`NegaritPreferencesRepository.kt`): onboarding flag, language, VAD dB, voice confirmation, always-ask, banking block, direct call, Wi-Fi-only download, accessibility mode, demo mode, persisted model records.

## 3. UI Framework

- Single activity, `MainActivity : FragmentActivity`, with edge-to-edge dark system bars.
- `NegaritApp` composable waits for the first DataStore emission (`onboardingCompleteResolved`), shows a loader, then picks `Route.ONBOARDING` or `Route.DASHBOARD`. Returning users no longer see onboarding every launch.
- `Scaffold` with top header, bottom navigation bar, snackbar host, and a `NavHost` with fade transitions.
- Routes (`ui/components/NegaritComponents.kt`): `ONBOARDING`, `DASHBOARD` (Voice Hub), `MODEL_MANAGER`, `COMMAND_HISTORY`, `SETTINGS`.
- Compose screens are split into smaller files:
  - Voice Hub: `VoiceHubScreen`, `VoiceOrbSection`, `VoiceGateBanner`, `ConfirmationCard`, `QuickIntentGrid`, `DraggableOverlayBubble`, `ContactDisambiguationSheet`.
  - Model Manager: `ModelManagerScreen`, `ModelPackCard`, `StorageOverviewCard`, `IntentPlaygroundCard`, `CustomUrlDialog`.
  - History/Notes: `CommandHistoryScreen`, `CommandHistoryList`, `OfflineNotesSection`.
  - Settings/Onboarding: `SettingsScreen`, `TtsStatusCard`, `EngineDiagnosticsCard`, `OnboardingScreen`, `PermissionActionCard`, `AccessibilityModeSelector`.
- Theme: Ethiopian green/gold dark palette and bundled `Noto Sans Ethiopic`, `Red Hat Text`, `Radio Canada Big`, `Source Code Pro` fonts. TalkBack live-region semantics were added for safety and transcript updates.
- UI copy is mostly inline bilingual strings (Amharic / English). `values/strings.xml` covers only a small part (service notification, app name, tile labels). Language selection does not switch the full UI through Android locales.

## 4. Permissions and Services

### 4.1 Manifest permissions (`app/src/main/AndroidManifest.xml`)

- `RECORD_AUDIO` — microphone capture.
- `SYSTEM_ALERT_WINDOW` — floating overlay bubble.
- `INTERNET`, `ACCESS_NETWORK_STATE` — resumable model downloads.
- `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`.
- `READ_CONTACTS` — optional fuzzy contact lookup.
- `CALL_PHONE` — optional direct call (default is `ACTION_DIAL`).
- `SET_ALARM` — alarm intent.
- `<queries>` only contains intent filters for `RecognitionService`, `TTS_SERVICE`, overlay settings, app details, settings, and Xiaomi permission editor. There is **no** package list for Telegram, WhatsApp, YouTube, or other launch targets. Android 11+ package visibility may block those lookups.

### 4.2 Services and receivers

- **`NegaritVoiceService`**: a microphone foreground service with an ongoing notification and a Stop action. It is started when native ASR capture begins and stopped on errors or kill. It does **not** own capture or recognition; it only shows status and provides a kill switch. It guards missing mic permission and catches foreground-start exceptions.
- **`NegaritOverlayService`**: a real `WindowManager` overlay (`TYPE_APPLICATION_OVERLAY`) with a 56dp bubble labeled `ነ`, drag, edge snapping, and a bottom drag-to-dismiss zone. A tap starts `MainActivity` with `EXTRA_START_VOICE_CAPTURE`. There is no target highlight, no cursor, and no in-overlay listening state beyond the static bubble.
- **`ModelDownloadWorker`** + WorkManager `SystemForegroundService` (`dataSync`): runs resumable model downloads with network/storage constraints and a foreground notification.
- **`ModelPackageReplacedReceiver`**: reconciles the model registry after app updates without re-downloading.

### 4.3 What is not present

- No `AccessibilityService`.
- No `NotificationListenerService`.
- No `MediaProjection` / `VirtualDisplay` / screenshot capture.
- No screen OCR or vision model.
- No Shizuku or root integration.
- No floating target highlight or on-screen action preview.

`AccessibilityMode.ADVANCED_SCREEN_CONTROL` exists in onboarding and settings, but it only stores a preference. It does not enable any screen perception or control.

## 5. AI and Voice Integration

### 5.1 Speech-to-text (`engine/AsrController.kt`, `engine/AudioAndAsr.kt`)

`AsrController` defines three explicit sources with honest UI badges:

| Source | Badge | Behavior |
| --- | --- | --- |
| `NATIVE_TINY_ASR` | `TinyASR • Local` | Uses native `AsrEngine` when `isNativeLoaded` is true and the model is verified; streams live PCM frames (`pcmFrameFlow`, 6 s window, VAD threshold from preferences) |
| `SYSTEM_STT` | `System STT` | Android `SpeechRecognizer` via `callbackFlow`, language tags `am-ET` / `en-US` / `om-ET` / `ti-ET` |
| `SIMULATED` | `Simulated` | `SimulatedTinyAsrEngine` cycles hardcoded Amharic phrases, only in demo mode |

Reality check: `AppContainer` always injects `SimulatedTinyAsrEngine`. Its `isNativeLoaded` is false and it ignores PCM input. Therefore, in Live mode the app falls back to **Android System STT**. The real offline TinyASR path is wired but has no runtime library yet.

Audio capture (`PcmAudioRecorder`):

- `AudioRecord` with `VOICE_RECOGNITION`, 16 kHz, mono, 16-bit PCM.
- Bounded 5-second `PcmRingBuffer`.
- Live RMS dB metering (`currentDb`) and `VadEnergyGate` with hang-over (`isVadOpen`), displayed in Voice Hub.
- No `AcousticEchoCanceler`, no `NoiseSuppressor`, no wake word, no continuous listening mode or barge-in.

### 5.2 Planning (`engine/DeterministicPlanner.kt`)

Tier 1 is a deterministic bilingual parser (`DeterministicPlanner`):

- Normalizes Ethiopic punctuation and whitespace.
- Folds Ge'ez homophones (`ሐ/ኀ→ሀ`, `ሠ→ሰ`, `ዐ→አ`, `ፀ→ጸ`).
- Converts Ethiopic numerals (`፩`–`፺`) to digits.
- Handles six intents: `DialIntent`, `SmsDraftIntent`, `LaunchAppIntent`, `AlarmIntent`, `TorchToggle`, `SaveNote`.
- Uses four hardcoded contacts and nine hardcoded apps (six of them financial apps marked sensitive).
- Falls back to `SaveNote` for unknown input when parsed through `parse()`.
- `EthiopianTimeConverter` converts between Ethiopian local time and 24-hour time. `extractAlarmTime` treats `ከሰዓት` (afternoon) as evening/night, so an afternoon LT time can land 12 hours off. Existing `docs/skydive-analysis-and-amharic-plan.md` already flags this bug.

Tier 2 is a contract, not a runtime:

- `LiteRtPlanner` / `SlmPlanner` interface exists.
- `LocalRuleSlmPlanner` simply calls the deterministic parser with `tier = 2`.
- `LiteRtPlanSchemaValidator.parseAndValidate(...)` strictly validates JSON for the six intents, package name syntax, phone sanitization, hour/minute bounds, and safety flags.
- There is no LiteRT-LM dependency, no model loading, and no inference code.

Contact lookup (`engine/ContactLookupRepository.kt`):

- `ContactFuzzyMatcher` handles Ge'ez homophones, Amharic/Latin aliases, Levenshtein scoring, and phone sanitization.
- Wired to UI with a disambiguation bottom sheet. Falls back to contacts when the voice transcript matches a real contact.

### 5.3 Text-to-speech (`engine/TtsFeedbackManager.kt`)

- Lazy `TextToSpeech` with generation counter; re-initializes safely.
- Checks `isLanguageAvailable` for Amharic / English / Oromo / Tigrigna. Falls back to English if allowed and available.
- `AudioFocusRequest` with ducking, `UtteranceProgressListener`, and `isSpeaking` state.
- Status flow: `INITIALIZING`, `READY`, `MISSING_VOICE_PACK`, `UNAVAILABLE`, `DISABLED`. Settings shows the status and an "Install Voice Pack" action.
- Speaks confirmation summaries, errors, and execution outcomes (`VoiceHubViewModel` calls `speakConfirmation` at those points).
- Limitation: on many Ethiopian devices Google TTS has no offline `am-ET` voice. The app reports the missing pack and can speak English instead, but there is no bundled neural Amharic TTS.

### 5.4 Model catalog and downloads (`engine/NegaritModelCatalog.kt`, `ResumableModelDownloader.kt`, `ModelManifestValidator.kt`, `service/ModelDownloadWorker.kt`)

- Catalog entries: `amharic_tiny_asr_int4` (35 MB), `oromo_zipformer` (42 MB, coming soon), `tigrigna_zipformer` (38 MB, coming soon), `gemma_3_270m_compact` (240 MB), `gemma_3_1b_it_litert` (530 MB).
- Catalog URLs point to placeholder host `https://models.negarit.local/...` unless `NEGARIT_MODEL_BASE_URL` (HTTPS) is set at build time.
- Pinned hashes: the Amharic ASR hash is the SHA-256 of an empty file (`e3b0c442...`); the Gemma 270M hash is a fake looking sample; the Gemma 1B hash is empty. These are not real artifacts.
- `ResumableModelDownloader`: OkHttp Range `206`/`200` support, `.part` file, atomic rename, SHA-256 verification, optional Ed25519 signature verification (`ModelManifestValidator`), HTTPS-only enforcement, custom HTTPS URL validation, retry-after handling.
- `ModelDownloadWorker`: WorkManager `CoroutineWorker` with `dataSync` foreground notification, Wi-Fi/unmetered constraint, storage check, progress, cancellation.
- `ModelRegistryMigrator`: non-destructive reconciliation of `filesDir/negarit_models/registry.json` across app updates; preserves downloaded models and `.part` files. This is a mature touch.
- No RAM-tier check (`ActivityManager.getMemoryInfo`) gates the 530 MB model.

### 5.5 Safety (`model/NegaritModels.kt` `SafetyPolicy`)

- `BLOCKED_PACKAGES`: Telebirr, CBE Mobile Banking, CBE Birr, Amole/Dashen, Awash Birr, Bank of Abyssinia, M-Pesa Ethiopia, `com.android.phone`.
- `BANKING_AND_SECRET_KEYWORDS`: bank names, `password`, `pin`, `otp`, `cvv`, `secret`, Amharic terms, common USSD codes.
- `USSD_PATTERN` regex detects `*123#` style codes.
- `isHardBlocked` blocks sensitive packages/transcripts when banking protection is on.
- `canProceedWithManualLaunch` only allows manual launch of a blocked app.
- `ActionExecutor.sanitizeDialNumber` rejects `*`, `#`, `%23`, `%2A`, `;`, `,`, `/`, `?`, `@` and requires `^\+?\d{3,15}$`.
- Disabling banking protection in Settings requires a warning dialog plus `BiometricPrompt` / device credential (`BankingSafetyAuthHelper`), fail-closed.
- All commands are logged to Room with status, tier, latency, safety flag, source.

## 6. Execution Layer

`ActionExecutor` supports only six safe actions:

1. Dialer (`ACTION_DIAL`) or opt-in direct call (`ACTION_CALL` with `CALL_PHONE`); falls back to dialer on `SecurityException`.
2. SMS draft (`ACTION_SENDTO smsto:`), does not press Send.
3. Launch one of nine hardcoded apps via `getLaunchIntentForPackage`.
4. Set alarm (`ACTION_SET_ALARM`).
5. Flashlight toggle via `CameraManager.setTorchMode`.
6. Save note (handled by ViewModel/Room) and share note (`ACTION_SEND` chooser).

There is no `AccessibilityNodeInfo.performAction`, no `dispatchGesture`, no global Back/Home/Recents actions, and no multi-step observe-plan-act loop.

## 7. Current Gaps (Prioritized)

### P0 — Blocks real assistant behavior

1. **No real offline ASR.** Native engine is simulated; Live mode relies on Android System STT, which may lack Amharic or use the network.
2. **No screen perception or control.** No AccessibilityService, notification listener, screenshot, OCR, or overlay highlighting.
3. **No real on-device SLM.** Tier 2 returns deterministic rules; model packs are placeholders with fake hashes and unreachable `.local` URLs.
4. **No real TTS fallback for Amharic.** Depends on system voice packs that many Ethiopian phones lack.

### P1 — Correctness, reach, and safety

5. Ethiopian afternoon time bug (`ከሰዓት`) in `extractAlarmTime`.
6. Only 4 hardcoded contacts and 9 hardcoded apps; missing package `<queries>` for Android 11+ visibility.
7. App launch list includes banking apps only as blocked targets; other installed apps cannot be launched by voice.
8. No Oromo/Tigrigna runtime models (marked coming soon); selecting them gates everything.
9. No RAM-tier gate for 530 MB Gemma pack; risk of OOM on 2–4 GB phones.
10. Confirm card timeout is 5 seconds; kill switch exists for voice service and pipeline, but overlay bubble only opens the app.
11. Banking list misses newer Ethiopian wallets and any non-listed financial app; keyword list is heuristic and English/Amharic only.
12. Voice service does not actually run foreground capture/ASR; if the app process is killed, no continuous listener exists.

### P2 — Product and maintainability

13. UI strings are inline bilingual literals; switching language does not localize the UI.
14. No notification reading ("read my messages aloud").
15. No wake word, barge-in, or live partial-intent execution beyond early parse.
16. No screen explainer ("what does this screen say?").
17. Large files remain (`ModelManagerViewModel` 760 lines, `VoiceHubViewModel` 659, `ModelPackCard` 647, `VoiceHubScreen` 692).
18. No instrumented tests for services; tests are strong on pure logic, gates, downloader, DB, and ViewModel.

## 8. Strengths to Keep

- Clean manual DI and a single reactive `FeatureGateState`; easy to reason about and test.
- Honest source badges for STT and TTS; no silent mislabeling.
- Fail-closed safety policy, biometric gate, USSD sanitization, audit log, and clear manual-launch escape hatch.
- Solid resumable downloader with SHA-256, optional Ed25519, atomic rename, WorkManager, and update-safe registry reconciliation.
- Rich bilingual Compose UI with Ethiopian typography and accessibility semantics.
- 56 focused unit tests with MockWebServer, Room, Robolectric, and pure planner tests.

These strengths are a good base. The reference projects show how to add perception, real offline models, multi-step control, and richer overlays without giving up safety.
