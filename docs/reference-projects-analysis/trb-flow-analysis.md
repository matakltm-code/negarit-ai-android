# TRB Flow (JARVIS Phone OS) — Deep Analysis

Repository: `hackoilll000/TRB-FLOW` (directory `reference-projects/TRB-FLOW`). TRB Flow v2.0.0 describes itself as a "100% free, zero-cloud autonomous AI agent and offline GGUF runner" for Android, Windows, Linux, and iOS, with a dark "tech studio" UI. The Android package still uses the internal name `trbflow` but many classes and docs use the project's earlier name "Freefall" (for example `FreefallDatabase`, `FreefallViewModel`, `FreefallNavHost`). It is unrelated to `colonelpanic8/freefall`.

## 1. Snapshot and Build

| Item | Value |
| --- | --- |
| Module | Single `:app` Android module (plus desktop Java and iOS SwiftUI folders) |
| Namespace / application ID | `io.github.hackoilll000.trbflow` |
| SDK | `minSdk 24`, `targetSdk 37`, `compileSdk 37` (AGP 9.x style release DSL) |
| Version | 2.0.0 (versionCode 2) |
| Build | Kotlin, Compose compiler, KSP, Gradle Kotlin DSL |
| Android stack | Jetpack Compose + Material 3, Room (KSP), DataStore, Ktor server (CIO), OkHttp, Moshi, WorkManager-style foreground download service |
| AI/ML libraries | `llamacpp-kotlin` 0.5.3 (`io.github.ljcamargo:llamacpp-kotlin`), Vosk Android 0.3.75 (AAR), ML Kit text recognition (Latin), JNA AAR |
| Other | Custom Compose icons (`TrbIcons.kt` 837 lines), certificates/network security config, `usesCleartextTraffic="false"` |
| Size | About 15.7k lines of Kotlin under `app/src/main/java`; largest files `ArtemisExecutionEngine.kt` (1,015), `TrbIcons.kt` (837), `AssistantScreen.kt` (728), `FreefallViewModel.kt` (519) |
| Tests | 10 unit test files under `app/src/test` (JVM/Robolectric, including ARTEMIS and ABI safety tests per README) |

Non-Android folders exist in the same repo: `desktop/` (Java 17 console for Windows/Linux with GGUF header inspector and local OpenAI bridge client) and `ios/` (SwiftUI Xcode project with `LocalGgufBridge.swift` and `OfflineCommandRouter.swift`). `releases/` was removed from this repository copy along with APKs.

## 2. Architecture and Tech Stack

The package layout is well organized by layer:

- **`core/`**
  - `model/FreefallModels.kt` — typed domain models (`AgentCommand`, `CommandType`, `ExecutionMode`, `RiskLevel`, `SafetyDecision`, `SessionState`, `TaskEvent`, `ScreenObservation`, `UiNodeInfo`).
  - `automation/` — `JarvisAccessibilityService.kt`, `ArtemisExecutionEngine.kt`, `JsonActionParser.kt`, `UiTreePruner.kt`, `DynamicFirstLocator.kt`, `BuiltInRoutines.kt`.
  - `a2a/` — `A2aLocalServer.kt`, `A2aJsonRpcRouter.kt`: local A2A HTTP JSON-RPC server (Ktor CIO) at `127.0.0.1:8765` with bearer token; `/.well-known/agent.json`.
  - `llm/LocalLlmProvider.kt` — embedded llama.cpp provider and local OpenAI bridge provider, plus `JSON_ACTION_GBNF_GRAMMAR` for structured action output.
  - `database/FreefallDatabase.kt`, `data/history/*`, `data/preferences/SettingsRepository.kt`, `data/model_registry/LocalModelRepository.kt`.
  - `permissions/` — `PermissionStatusHelper`, `RestrictedPermissionHelper` (for restricted settings / MIUI-style flows).
  - `safety/SensitivePackageGuard.kt`; `security/` — `KeystoreSecretStore`, `SecretRedactor`, `AppIntegrityGuard`.
  - `diagnostics/DeviceDiagnostics.kt`, `DevicePerformanceProfile.kt`; `logging/SanitizedLogger.kt`; `text/FuzzyMatcher.kt`.
- **`domain/`** — `agent/AgentOrchestrator.kt`, `agent/AndroidInteractionEngine.kt`; `commands/CommandParser.kt`, `OfflineCodeGenerator.kt`; `decision/DecisionEngine.kt`; `providers/*` (`AIProvider`, `LocalOnDeviceProvider`, `OpenAICompatibleProvider`, `ProviderRegistry`); `huggingface/*` (`HuggingFaceApiClient`, `GgufInspector`, `ModelDownloadManager`); `download/ParallelRangeDownloader.kt` (8 parallel range downloader); `voice/OfflineVoiceModelManager.kt`; `safety/SafetyGate.kt`; `remote/RemoteControlManager.kt`, `GitHubUpdateChecker.kt`; `scanner/UniversalRepoScanner.kt`.
- **`platform/`** — `accessibility/NativeAndroidInteractionEngine.kt`; `audio/BackgroundVoiceControlService.kt`, `VoiceController.kt`, `FreefallVoiceTileService.kt`; `overlay/FloatingOverlayService.kt`, `AgentCursorOverlay.kt`, `CursorShowcaseRunner.kt`; `screen_capture/ScreenCaptureService.kt`; `download/ModelDownloadService.kt`; `files/MobileFileCreator.kt`; `media/MobileMediaAndWebHelper.kt`; `applications/InstalledAppsHelper.kt`.
- **`ui/`** — `FreefallViewModel.kt`, `FreefallNavHost.kt`, `ui/screens/` (15 screens: Assistant, LiveSession, ModelManager, Permissions, PrivacySecurity, Diagnostics, Routines, TaskHistory, RepoScanner, Settings, Onboarding, AboutCredits, More), `ui/components/` (Beta Disclaimer Gate, Permission Setup Sheet, Remote Control Gate, Interactive Cursor Stage, Tamper Blocked Screen, Offline Voice Pack Card), `ui/theme/` (custom colors, shapes, typography, 837-line custom icon set).

Application wiring (`TrbFlowApplication.kt`) builds repositories, providers, runtime helpers, and the orchestrator manually. The architecture docs describe `com.example` and older class names in places, so the docs are slightly out of sync with the actual package.

## 3. Screen Reading and UI Automation

### 3.1 Accessibility service

- **`JarvisAccessibilityService`** (declared with `BIND_ACCESSIBILITY_SERVICE`, metadata `@xml/accessibility_service_config`):
  - Captures compact, pruned UI trees (`UiTreePruner`) aimed at fewer than 800 tokens.
  - Tracks last observed package and a `ConcurrentHashMap<Int, Rect>` node-bound registry.
  - Executes ARTEMIS primitives: `tapById`, `tapCoord`, `typeText`, `swipe`, `scroll`, `pressBack`, `pressHome`, `openApp`, `wait`.
  - Implements **Volume Down** key interception (`onKeyEvent`) as an instant emergency kill switch.
  - Blocks reading/tapping via `SensitivePackageGuard` before accessing banking, UPI/payment, password manager, or lock-screen packages.
- **`NativeAndroidInteractionEngine`** (`platform/accessibility`) and **`AndroidInteractionEngine`** (`domain/agent`) abstract interaction so the orchestrator is not tied directly to the service.
- **`DynamicFirstLocator`** implements a "dynamic-first, coordinate-fallback" pattern:
  1. Match node ID / view ID / text / content description in the pruned accessibility tree.
  2. If the app is custom-drawn (Canvas/Flutter/WebView) with no labels, use on-device ML Kit Latin text recognition (OCR) on the screen image and tap the OCR bounding box.
  3. Last-resort heuristic normalized coordinate fallback (0–1000 grid) with a listed reason.
  - A `LocatorMatch` sealed class records the outcome (node, OCR, heuristic, not found) so prompts can tell the model which locator was used.
- **MediaProjection**: `ScreenCaptureService` is a `mediaProjection` foreground service for screenshots and OCR fallback; permission declared. Password fields are skipped.
- **Overlays**: `FloatingOverlayService` (persistent floating control pill and voice HUD) + `AgentCursorOverlay` (visual 3D cursor stage). Requires `SYSTEM_ALERT_WINDOW`.

### 3.2 Agent engine

- `AgentOrchestrator` coordinates observe → plan → act; `ArtemisExecutionEngine` (1,015 lines) is the main execution engine with modes (`FLASH`, etc.), confirmation requests, risk levels, task state, audit logging, and a 15.7k-line multi-file app overall.
- `DecisionEngine` (362 lines) implements deterministic offline fallback planning when the model is unavailable.
- `CommandParser` parses line-by-line command syntax (0–1000 normalized screen grid from the desktop lineage).
- Commands can be typed, spoken, sent from the local A2A server, or triggered from routines.
- Built-in routines (`BuiltInRoutines`) and `RoutinesScreen`; `TaskHistoryScreen` and audit logs use Room.

### 3.3 Safety

- `SensitivePackageGuard` is a blocklist of Indian and global UPI apps, banks, password managers, 2FA apps, and lock screen packages, with categories and reasons.
- `SafetyGate.evaluate(...)` checks destructive shell patterns and blocks password fields; credentials/payments/sends/deletions pause for explicit user confirmation; silence/timeout never approves.
- `KeystoreSecretStore` stores API keys and Hugging Face tokens with Android Keystore AES-256-GCM, excluded from backups.
- `SecretRedactor` strips Bearer tokens, `sk-`, `hf_`, `AIza`, query tokens, URL credentials, and registered runtime secrets from logs, errors, and history exports.
- `SanitizedLogger` wraps logs; `AppIntegrityGuard` and `TamperBlockedScreen` guard app integrity; `BetaDisclaimerGate` and `RemoteControlGate` gate risky features.
- Manifest explicitly removes transitive high-risk permissions (`READ_SMS`, `RECEIVE_SMS`, `SEND_SMS`, `READ_CALL_LOG`, `BIND_NOTIFICATION_LISTENER_SERVICE`, `REQUEST_INSTALL_PACKAGES`, `QUERY_ALL_PACKAGES`) with `tools:node="remove"`.

## 4. Voice and LLM/AI Handling

### 4.1 Speech input

- **Offline Vosk** in `VoiceController`: `org.vosk.Model`, `Recognizer`, `SpeechService`; `OfflineVoiceModelManager` downloads compact Vosk packs (English-India, Hindi, English-US) from a remote source, unzips nested folders, tracks status, and exposes an `OfflineVoicePackCard`.
- Fallback to Android `SpeechRecognizer` when no Vosk pack is downloaded.
- Foreground voice service (`BackgroundVoiceControlService`) with microphone type and a quick-settings tile (`FreefallVoiceTileService`).

### 4.2 On-device LLM

- **Backend A — Embedded llama.cpp**: `LocalGgufRuntime` uses `org.nehuatl.llamacpp.LlamaHelper` via `llamacpp-kotlin`. It validates GGUF headers (`GgufInspector`), loads with context length from settings, streams tokens, handles native crashes with `Throwable` guards (`UnsatisfiedLinkError`, `OutOfMemoryError`, `NoClassDefFoundError`), and falls back to the built-in offline command router.
- **Backend B — Local OpenAI bridge**: `LocalLlmProvider` / `OpenAICompatibleProvider` connect to `http://127.0.0.1:11434/v1` (Termux `llama-server` or Ollama), API key `"local-free"`.
- **Grammar-constrained JSON**: `JSON_ACTION_GBNF_GRAMMAR` guides model output toward valid action JSON; `JsonActionParser` parses it.
- **Hugging Face store**: `HuggingFaceApiClient` discovers GGUF models on the Hub; `ModelDownloadManager` + `ParallelRangeDownloader` download with resumable range requests, SHA-256 verification, path confinement inside `filesDir/models/`, and GGUF magic-byte checks. `ModelManagerScreen` exposes import, download, CPU-safe defaults (no GPU layers, thread caps), and device diagnostics/ABI checks.
- **Discrepancy to note**: the build depends on `llamacpp-kotlin`, but `docs/FEATURE_PARITY.md` and `docs/ANDROID_ARCHITECTURE.md` say the native `libllama.so` execution library is not bundled in the shipped build, so embedded inference is "Partial" unless the library is supplied; the offline router keeps the app usable. Verify before depending on embedded runtime.
- **Cloud providers**: OpenAI-compatible, Anthropic (SSE), and a Gemini/Firebase notice provider. Gemini was declined in setup; no API key is embedded. All optional providers are disabled without user keys.

### 4.3 Agent and automation protocol

- `AgentOrchestrator` + `ArtemisExecutionEngine` can run with the embedded model, local bridge, or cloud provider; if all fail, `DecisionEngine` builds a deterministic offline fallback plan.
- `LocalGgufRuntime` reports metrics (tokens generated, elapsed ms, tokens/s, RAM used/total, KV cache reuse, low-RAM mmap).
- `RemoteControlManager` and `A2aLocalServer` expose an authenticated local A2A endpoint (`/.well-known/agent.json`, `POST /a2a`), intended for Termux/PC delegation on `127.0.0.1:8765`.
- `UniversalRepoScanner`/`RepoScannerScreen` appears to inspect repositories/models for compatibility; `OfflineCodeGenerator` generates local scripts/routines. These are secondary features.

## 5. Strengths

- **Broadest feature set of the four.** Offline speech (Vosk), local GGUF store, embedded llama.cpp wrapper, GBNF grammar for structured actions, A2A server, routines, accessibility agent, OCR fallback, MediaProjection capture, overlays, Wear/TV? (no, that is Freefall), diagnostics, repo scanner, desktop/iOS siblings.
- **Clear layered package structure** (`core`/`data`/`domain`/`platform`/`ui`) with typed models and interfaces between layers.
- **Practical fallback design**: model → local bridge → deterministic offline router; accessibility tree → ML Kit OCR → normalized coordinates. The app stays usable when a component is missing.
- **Security effort**: Keystore AES-256-GCM vault, secret redactor, sanitized logger, permission removal, integrity guard, sensitive-package guard, safety gate, confirmation gates, no cleartext traffic.
- **Strong device pragmatism**: CPU-only defaults, thread caps for big.LITTLE MediaTek, RAM-aware model recommendations, ABI checks, native crash guards, download path confinement and GGUF validation.
- **Good user-facing permission/setup UX**: permission setup sheet, restricted-permission helper, diagnostics screen, privacy/security screen, beta disclaimer.

## 6. Limitations and Risks

- **Fragmented identity and docs.** Package `io.github.hackoilll000.trbflow`, but classes are still named `Freefall*`; `docs/ANDROID_ARCHITECTURE.md` references `com.example` and classes that no longer exist/are renamed. README screenshots and claims (4 split APKs, desktop, iOS) exceed what is easily verified on Android alone.
- **Embedded LLM runtime uncertainty.** Docs say `libllama.so` is not bundled; the dependency may still work only if the AAR ships the native library. Needs device verification.
- **No Amharic/Ethiopic support.** Vosk packs are English/Hindi; ML Kit OCR is Latin only; llama models may understand some Amharic but prompts/grammar are English. No Ge'ez normalization or Ethiopian banks in `SensitivePackageGuard` (it lists Indian/global finance apps).
- **Large monolithic code** (1,015-line `ArtemisExecutionEngine`, 728-line `AssistantScreen`) and a very wide feature surface (repo scanner, code generator, A2A server, remote control) that increases attack surface and maintenance cost.
- **Local A2A/remote-control server** is an extra network listener (loopback with bearer token) and adds risk if misconfigured. Not needed for a consumer Amharic assistant.
- **Aggressive app integrity/remote gates** can block legitimate devices/roots; not core to the assistant.
- **High permission/feature complexity** (Vosk downloads, Hugging Face tokens, llama models, accessibility, screen capture, overlay, notifications) may confuse non-technical users.
- **Cleartext** is disabled in manifest, but local OpenAI bridge on `127.0.0.1` needs HTTP; confirm how it is exempted in `network_security_config.xml` before adopting.
- **Compose UI is highly custom** (837-line icon file, 15 screens) and English-only; not directly reusable for Amharic UI.

## 7. Notable Kotlin Patterns

1. **Provider registry + capability descriptors** (`AIProvider`, `ProviderDescriptor`, `ProviderCapabilities`, `ProviderRegistry`): the UI and orchestrator ask providers for streaming/vision/offline/key requirements instead of hardcoding behavior.
2. **Grammar-constrained JSON for actions** (`JSON_ACTION_GBNF_GRAMMAR` + `JsonActionParser`): a good pattern when using llama.cpp for control; the equivalent for LiteRT-LM would be a response schema/grammar.
3. **Locator match sealed class** (`AccessibilityNodeMatch`, `OcrCoordinateMatch`, `HeuristicCoordinateFallback`, `NotFound`) with explicit confidence label: transparent fallback chain.
4. **UI tree pruning to a token budget** (`UiTreePruner`, `<800 tokens`): essential for small local models and cheap cloud calls.
5. **Secret redaction and sanitized logging** applied at boundaries (`SecretRedactor`, `SanitizedLogger`, `KeystoreSecretStore`).
6. **Parallel range downloader** (`ParallelRangeDownloader`, 302 lines) with resume and hash verification; a useful upgrade idea over a single-stream downloader.
7. **GGUF inspection** (`GgufInspector`) before loading: validate magic, header fields, and size, then refuse unsupported files.
8. **Crash-guarded native runtime** (`LocalGgufRuntime` catches `Throwable` and falls back to a deterministic router): the right approach for OEM-specific native crashes on budget phones.
9. **Device diagnostics and performance profile** (`DeviceDiagnostics`, `DevicePerformanceProfile`) feeding model selection and UI recommendations.
10. **Volume-Down key interception** in the accessibility service as a hardware kill switch.

## 8. Relevance to Negarit AI

- Adopt the **layered package structure** (`core`/`data`/`domain`/`platform`/`ui`) or a lighter version of it as Negarit grows beyond 53 files.
- The **UI tree pruner + locator fallback** (accessibility node → OCR → coordinates) is directly relevant for a future screen agent; replace ML Kit Latin OCR with an Ethiopic-capable OCR/VLM or keep OCR as an opt-in.
- **Structured JSON/GBNF constraints** should be added to Negarit's existing `LiteRtPlanSchemaValidator` as a response schema for whatever on-device model is adopted.
- **Fallback to deterministic router** (as `DecisionEngine` does) matches Negarit's Tier 1 philosophy; make every new AI layer degrade to Tier 1, never break.
- **Keystore-secret vault, secret redactor, sanitized logger** are good additions before adding any cloud option to Negarit.
- **Volume-Down kill switch** and **sensitive-package guard** are worth mirroring in Negarit's overlay/accessibility design (with Ethiopian banks listed, as Negarit already does).
- **Avoid** the repo-scanner, offline code generator, remote-control/A2A server, and app integrity locks — they add surface without helping the core Amharic assistant.
- **Parallel range downloads** and **GGUF/model header validation** are useful if Negarit moves to larger multi-part model packs.
