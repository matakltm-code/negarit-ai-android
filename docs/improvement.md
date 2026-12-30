# Negarit AI — Project Analysis & Improvement Roadmap

A codebase-grounded audit of **Negarit AI (`ነጋሪት ድምፅ ረዳት`)** covering real runtime gaps, security hardening, offline AI readiness, Amharic/Ethiopian UX, test coverage, architecture modularity, and CI/CD polish. Every item references the exact file or component observed in the current repository.

**Current Snapshot**
- **Source Footprint:** ~6,444 total lines across 20 Kotlin files, 2 test files, 2 GitHub Actions workflows, 1 Python 16 KB alignment script, and docs.
- **Build & CI Status:** Compiles cleanly on Kotlin/Compose/AGP 9.1.1 (`applicationId = com.aistudio.negaritai.kxmpzq`, `namespace = com.example`, Gradle 9.3.1, Temurin JDK 21). Stage 1 & Stage 2 CI checks and the release pipeline are wired using the runner's preinstalled Android SDK.

**Priority Legend**
- **P0 — Critical / Production Blocker:** Must fix before shipping to real users or Google Play.
- **P1 — High Impact:** Core functionality, security, reliability, or testing improvements.
- **P2 — Medium / Quality & Maintainability:** Architecture, localization, accessibility, and developer experience.
- **P3 — Future / Nice to Have:** Platform expansion, adaptive layouts, and long-term polish.

---

## 1. Real Bugs & Functional Gaps (Fix First)

| Priority | Area | Current State (Observed) | Recommended Improvement |
| --- | --- | --- | --- |
| **P0** | **Onboarding start route** (`MainActivity.kt`) | `NavHost` hardcodes `startDestination = Route.ONBOARDING` even though `NegaritPreferencesRepository` already persists `onboardingComplete`. | Wait for initial DataStore emission (via a brief splash/loading gate) and route returning users directly to `Route.DASHBOARD`. |
| **P0** | **Downloader disconnected from ViewModel** (`NegaritViewModel.kt`, `ResumableModelDownloader.kt`) | `ResumableModelDownloader` implements real OkHttp HTTP `Range` (`206`/`200`), SHA-256 verification, and atomic rename, but `NegaritViewModel.toggleSlmDownload()` runs a coroutine `delay(220)` simulation loop instead of calling `downloader.download(...)`. `NegaritModelCatalog` also contains placeholder `.local` URLs and empty-file SHA-256 (`e3b0c442...`). | Host real HTTPS model artifacts on a CDN, pin real SHA-256 digests (plus optional signature), wire `toggleSlmDownload()` directly to `ResumableModelDownloader.download(...)`, and remove `touchDemoPartFile()`. Move downloads to `WorkManager` so large 240 MB SLM packs survive app backgrounding and process death. |
| **P1** | **Audio PCM not piped into ASR** (`NegaritViewModel.kt`, `AudioAndAsr.kt`) | `startVoiceCapture()` spawns `audioCaptureManager.capturePcmBurst()` in parallel while `SimulatedTinyAsrEngine.transcribeStream(pcmFlow = null, ...)` ignores real audio and ignores `preferences.vadSensitivityDb`. | Emit live `Flow<ShortArray>` frames from `AudioCaptureManager`, gate silence using the user's `vadSensitivityDb` threshold with real RMS metering, and display live dB meter feedback in the Voice Hub orb. |
| **P1** | **Hardcoded device storage** (`ModelManagerScreen.kt`) | Storage card hardcodes `"14.2 GB Free"` and a static bar width (`0.18f` / `0.30f`) instead of querying the device. | Query `StatFs(context.filesDir.path).availableBytes` / `totalBytes` and `downloader.computeDirectoryFootprintBytes()`, and block downloads when free storage < `model.sizeBytes * 1.25`. |
| **P1** | **Saved notes have no viewer UI** (`NegaritDatabase.kt`) | `LocalNoteEntity` and `LocalNoteDao` persist voice notes to Room, but there is no screen, tab, or bottom sheet to read, edit, share, or delete saved notes. | Add a "Notes" view (tab or modal sheet from Command History / Voice Hub) with full CRUD and search. |
| **P1** | **Background & Overlay services not wired** (`NegaritServices.kt`) | `NegaritVoiceService` (`foregroundServiceType="microphone"`) and `NegaritOverlayService` exist, but neither is triggered from UI toggles, and `NegaritOverlayService` has no `WindowManager` `TYPE_APPLICATION_OVERLAY` bubble view yet. | Wire a toggle in Settings/Voice Hub to start/stop `NegaritVoiceService` (requesting `POST_NOTIFICATIONS` on Android 13+) and implement the draggable floating bubble with drag-to-dismiss kill zone and single-tap trigger. |
| **P1** | **Hardcoded contacts map** (`DeterministicPlanner.kt`) | `knownContacts` contains only 4 static entries (`Abebe`, `Elsa`, `Dawit`, `Mom`). | Request optional `READ_CONTACTS` at runtime and perform fuzzy Amharic/English/phonetic lookup against `ContactsContract.CommonDataKinds.Phone`, falling back to a disambiguation card when multiple numbers match. |
| **P2** | **Duplicate seed / callback edge case** (`NegaritDatabase.kt`) | On first launch, `NegaritDatabase` uses an `arrayOfNulls<NegaritDatabase>(1)` reference inside `onCreate` to launch an untracked `CoroutineScope(Dispatchers.IO)` seed job. | Guard seeding via a clean `RoomDatabase.Callback` with an injected application scope (or pre-packaged asset / explicit first-run initializer) so tests and cold starts behave deterministically. |
| **P2** | **TTS lifecycle & locale fallback** (`ActionExecutor.kt`) | `TextToSpeech` is initialized unconditionally in `ActionExecutor.init`, even if the device lacks an `am-ET` offline voice pack, and `Application.onTerminate()` is never called on real Android devices. | Check `tts.setLanguage(Locale("am", "ET"))` return code (`LANG_MISSING_DATA` / `LANG_NOT_SUPPORTED`) and surface status in Settings diagnostics; manage TTS lifecycle via `DefaultLifecycleObserver` or lazy initialization. |
| **P2** | **Template comment in XML** (`app/src/main/res/xml/data_extraction_rules.xml`) | Still contains the default Android Studio `<!-- TODO: Use <include> and <exclude>... -->` comment despite `android:allowBackup="false"`. | Explicitly configure empty/excluded `<cloud-backup>` and `<device-transfer>` rules so local voice history and notes are never extracted. |

---

## 2. Offline AI & Amharic / Ethiopian Language Improvements

- **P0 — Real Native ASR Integration (`AsrEngine`):** Replace `SimulatedTinyAsrEngine` with a real on-device inference backend (e.g., Sherpa-ONNX / Zipformer INT8 or quantized TinyASR) packaged per-ABI (`arm64-v8a` primary, `x86_64` for emulator). Verify every bundled `.so` passes **16 KB page alignment** (`-Wl,-z,max-page-size=16384`) using `.github/scripts/check_16kb_alignment.py`.
- **P0 — Real Tier 2 SLM Integration (`SlmPlanner`):** Bind `SlmPlanner` to **LiteRT-LM / MediaPipe LLM Inference** running the downloaded `Gemma 3 270M Compact` `.tflite`/`.task` file with grammar-constrained JSON output validated against `ActionPlan` schema before execution.
- **P1 — Ge'ez Homophone & Variant Normalization (`DeterministicPlanner.kt`):** Amharic ASR outputs frequently interchange homophones. Add a pre-parse normalizer mapping:
  - `ሐ` / `ኀ` / `ኃ` → `ሀ`, `ሠ` → `ሰ`, `ዐ` → `አ`, `ፀ` → `ጸ`
  - Normalize Ge'ez punctuation (`፡`, `።`, `፣`) and strip trailing whitespace/filler words.
- **P1 — Ethiopic Numerals & Time Disambiguation (`DeterministicPlanner.kt`):** Currently `extractAlarmTime()` only parses ASCII digits and assumes any hour with `ማንቂያ` is morning (`(rawHour + 6) % 24`). Add:
  - Ethiopic numeral conversion (`፩`–`፺`, `፲`, `፳`, etc.).
  - Explicit time-of-day cues: `ጠዋት` (morning), `ከሰዓት` (afternoon), `ማታ` / `ምሽት` (evening), `ሌሊት` (night).
- **P1 — Multi-language Intent Grammars:** `SettingsScreen` offers **Afaan Oromo** and **Tigrigna**, but `DeterministicPlanner` only parses Amharic and English. Add dedicated rule tables (and corresponding test vectors) for `om` and `ti` alongside their Zipformer models.
- **P2 — Model Integrity & License Registry:** Document and embed the exact upstream license, version, and attribution notices for every downloadable ASR/SLM pack inside the Model Manager details sheet. Add **Ed25519 signature verification** (in addition to SHA-256) so a compromised CDN cannot swap model binaries.
- **P2 — Real Engine Diagnostics (`SettingsScreen.kt`):** Replace static labels (`"Active • INT4"`, `"~40 MB"`, `"16 KB Aligned • Pass"`) with live metrics (`Debug.MemoryInfo` / `Runtime`, loaded `asrEngine.isNativeLoaded`, real inference latency p50/p95, and `Build.SUPPORTED_ABIS`).

---

## 3. Security, Privacy & Play Policy Hardening

- **P0 — Re-authenticate Before Disabling Banking Safety Gate (`SettingsScreen.kt`):** Currently a single tap flips `Block Banking Apps from Voice Control` off silently. Guard disabling it with an explicit warning dialog and optional `BiometricPrompt` / device credential check (`BIOMETRIC_STRONG | DEVICE_CREDENTIAL`).
- **P0 — USSD & MMI Code Blocking (`ActionExecutor.kt`, `SafetyPolicy`):** `SafetyPolicy.BANKING_KEYWORDS` catches `*804#`, `*127#`, `*889#`, but `DialIntent` does not validate `phoneNumber`. Explicitly reject any `tel:` URI containing `*`, `#`, or URL-encoded `%23` / `%2A` before calling `ACTION_DIAL`.
- **P1 — HTTPS-Only & Cleartext Prevention (`AndroidManifest.xml`, `ResumableModelDownloader.kt`):** Add a strict `res/xml/network_security_config.xml` setting `cleartextTrafficPermitted="false"` and reject non-`https://` URLs inside `ResumableModelDownloader`.
- **P1 — Verify Release Signing Key & Fail Closed:** Once permanent keys are set up, remove the `ANDROID_KEY_ALIAS` / `ANDROID_KEYALIAS` dual fallback so there is a single canonical secret name across workflows and docs.
- **P1 — Release Minification & R8 Rules (`app/build.gradle.kts`, `app/proguard-rules.pro`):** Currently `isMinifyEnabled = false` and `proguard-rules.pro` contains only commented template examples. Enable `isMinifyEnabled = true` and `isShrinkResources = true` for `release`, add targeted keep rules (Room, OkHttp, future LiteRT-LM/JNI entry points), and test release APKs in CI before publishing.
- **P1 — Encrypted Local Storage Option:** Because command transcripts can include private contact names and SMS drafts, consider optional **SQLCipher** encryption (or Android Keystore-wrapped key) for `negarit_offline.db` and exclude the DB from device transfer backups.
- **P2 — Play Store `AccessibilityService` Compliance Review:** Keep `Standard Intents (Safe)` as the default and verify that if `Advanced Screen Control` is later implemented, it includes the mandatory Play Store prominent disclosure dialog before launching system Accessibility settings.

---

## 4. Architecture, Code Quality & Maintainability

- **P1 — Modularize Oversized Files (> 500 lines):**
  - `VoiceHubScreen.kt` (795 lines) → split into `VoiceOrbSection.kt`, `ConfirmationCard.kt`, `QuickIntentGrid.kt`, and `FloatingOverlayPreview.kt`.
  - `OnboardingScreen.kt` (534 lines) → extract `PermissionActionCard.kt` and `AccessibilityModeSelector.kt`.
  - `NegaritViewModel.kt` (518 lines) → split into focused feature ViewModels (`VoiceHubViewModel`, `ModelManagerViewModel`, `HistoryViewModel`, `SettingsViewModel`) or dedicated state holders so recompositions and test setups stay tightly scoped.
  - `ModelManagerScreen.kt` (499 lines) → extract `ModelPackCard.kt` and `IntentPlaygroundCard.kt`.
- **P1 — Type-Safe Navigation Compose:** Migrate string constants in `Route` (`"onboarding"`, `"dashboard"`, etc.) to `@Serializable` route objects once `kotlin-serialization` is added to `libs.versions.toml`.
- **P2 — Package & Namespace Refactor (Post-Export):** After moving permanently to Android Studio, refactor `namespace = "com.example"` and `package com.example.*` to match the real app domain (e.g. `et.negarit.ai` or `com.aistudio.negaritai.kxmpzq`).
- **P2 — Extract Hardcoded UI Strings for Real Localization:** Currently most labels in Compose screens are inline literals rather than `stringResource(R.string.*)`. Move all user-facing copy into `values/strings.xml`, `values-am/strings.xml`, `values-om/strings.xml`, and `values-ti/strings.xml`, and wire `AppCompatDelegate.setApplicationLocales(...)` so the in-app language picker updates every label, TalkBack description, and notification dynamically.
- **P2 — Remove Unused Dependencies & Commented Gradle Noise:** Clean up the commented-out Firebase/Retrofit/Moshi blocks in `app/build.gradle.kts` (and `libs.versions.toml` / `google-services` plugin if Firebase is not used) once permanently exported, cutting Gradle sync time and metadata bloat.
- **P2 — Room Schema Export & Explicit Migrations:** Switch `exportSchema = true` in `NegaritDatabase`, commit generated JSON schemas under `app/schemas/`, and add migration tests before any future entity change.
- **P2 — Replace `java.text.SimpleDateFormat` in `CommandHistoryScreen.kt`:** Use `java.time` (with core library desugaring for `minSdk = 24`) or `android.text.format.DateUtils.getRelativeTimeSpanString` for locale-aware timestamps.
- **P2 — Static Analysis & Formatting:** Add **Spotless** (or `ktlint`) and **Detekt** to catch style drift, unused imports, and complexity issues automatically in Stage 1 CI.

---

## 5. Testing Strategy (Currently Near-Zero Coverage)

Current tests are still starter placeholders (`ExampleUnitTest.kt` checks `2 + 2 == 4`; `ExampleRobolectricTest.kt` checks `app_name` is non-blank).

| Priority | Test Suite | What to Cover |
| --- | --- | --- |
| **P0** | **`DeterministicPlannerTest` (JVM)** | 40+ Amharic, English, mixed-script, and Ge'ez homophone cases across all 6 `ActionPlan` variants, Ethiopian vs. 24 h alarm times, malformed colons, empty strings, and banking keyword fallback. |
| **P0** | **`SafetyPolicyTest` (JVM)** | Fail-closed checks for every package in `BLOCKED_PACKAGES`, USSD patterns (`*804#`, `*127#`, `*889#`), `alwaysAskEnabled = false` still blocking banking launches, and `blockBankingAppsEnabled` hard-block behavior. |
| **P1** | **`ResumableModelDownloaderTest` (MockWebServer)** | `206 Partial Content` resume offset verification, fallback to `200 OK` full restart, Wi-Fi-only rejection, corrupted SHA-256 deletion & failure state, cancellation preserving `.part`, and atomic `.part` → `.bin` rename. |
| **P1** | **`NegaritDatabaseTest` (Robolectric)** | Insert/update/status transition/clearAll on `VoiceCommandDao`, `LocalNoteDao`, and search/filter flows. |
| **P1** | **`NegaritViewModelTest` (Coroutines Test)** | Voice capture stream handling, 5-second confirmation countdown timeout auto-aborting, confirm executing vs. hard-blocking banking intents, and edit-and-rerun updating Room. |
| **P2** | **Compose UI Tests (Robolectric)** | Onboarding mic gate unlocking `ጀምር / Get Started`, quick intent tile triggering confirmation card, Model Manager JSON playground output, History filter chips + inline edit, and Settings toggle persistence via `testTag`s. |
| **P2** | **Visual / Screenshot Regression** | Add **Paparazzi** or **Roborazzi** snapshots on key screens (dark theme, large font scale `1.5f`, Ge'ez glyphs) to catch text clipping and touch-target regressions on PRs. |

---

## 6. Accessibility, Motion & Responsive UI

- **P1 — TalkBack Live Regions:** Mark the live transcript box and the 5-second confirmation countdown card with `Modifier.semantics { liveRegion = LiveRegionMode.Polite / Assertive }` so screen-reader users hear recognized commands and countdown warnings without manually refocusing.
- **P1 — Font Scale (`1.3x`–`2.0x`) & Ge'ez Line Height Audit:** Noto Sans Ethiopic glyphs have taller vertical metrics than Latin caps. Test every pill, bottom nav label, and button at `fontScale = 1.5f` and ensure `maxLines` / `heightIn` never clip Ethiopic ascenders/descenders.
- **P2 — Adaptive `WindowSizeClass` Layouts:** Currently all screens wrap content inside `widthIn(max = 520.dp)`. On `Medium`/`Expanded` screens (tablets/foldables), switch `NegaritBottomNavBar` to a `NavigationRail`, render `CommandHistoryScreen` as a List-Detail split, and show `VoiceHubScreen` with Quick Intents beside the Voice Orb.
- **P2 — Haptic Feedback:** Trigger `HapticFeedbackType.LongPress` / `TextHandleMove` when the voice orb starts/stops listening, on confirmation arrival, and when a safety gate blocks an action.
- **P2 — High-Contrast Sunlight Verification:** Verify WCAG `>= 4.5:1` contrast ratios on every `onSurfaceVariant` / `secondary` / `outline` text pairing on `#131313` and `#201F1F` surfaces, especially for outdoor Ethiopian daylight usage.

---

## 7. CI/CD & Release Pipeline Polish

- **P1 — Extract Composite Action (`.github/actions/setup-android-env/action.yml`):** The exact JDK 21 + preinstalled Android SDK + Gradle + ephemeral `debug.keystore` setup block is currently duplicated 4 times across `ci-checks.yml` and `release.yml`. Extract it once to eliminate drift.
- **P1 — Upload R8 / ProGuard Mapping Files:** Once `isMinifyEnabled = true` is turned on, attach `app/build/outputs/mapping/release/mapping.txt` to every GitHub Release (or keep as a private CI artifact) for crash symbolication.
- **P1 — Add Dependency & Action Pinning:** Pin GitHub Actions to commit SHAs (instead of mutable tags like `@v4`/`@v5`) and add `.github/dependabot.yml` covering both `github-actions` and `gradle` dependencies.
- **P2 — Real Signing Verification Step in `release.yml`:** Run `apksigner verify --print-certs` on `negarit-ai-<version>-release.apk` and `jarsigner -verify` on the AAB before publishing, failing immediately if a release build is accidentally unsigned or mis-signed.
- **P2 — Conventional Commits / Grouped Changelog:** Enhance the changelog generator in `release.yml` to group commits under **Features**, **Fixes**, **Security**, and **Maintenance**, and attach `native-16kb-audit-report.txt` to the release.
- **P2 — Add `LICENSE` & `SECURITY.md`:** Add an explicit open-source or proprietary `LICENSE` file and a `SECURITY.md` explaining responsible disclosure for banking safety-gate bypasses or model-verification issues.

---

## Suggested Implementation Order

1. **Wave 1 (Foundations & Tests):** Add unit/Robolectric tests for `DeterministicPlanner`, `SafetyPolicy`, `ResumableModelDownloader`, and `NegaritDatabase`; fix `startDestination` onboarding persistence; add USSD blocking and `network_security_config.xml`.
2. **Wave 2 (Real Local Systems):** Wire `ResumableModelDownloader` to `NegaritViewModel` + `WorkManager`, replace hardcoded storage with `StatFs`, add Notes viewer UI, wire `ContactsContract` lookup, and extract `strings.xml` for real `am`/`en`/`om`/`ti` localization.
3. **Wave 3 (Native AI & Release Hardening):** Plug in native TinyASR (`AsrEngine`) and LiteRT-LM (`SlmPlanner`), verify 16 KB `.so` alignment in CI, enable R8 minification, verify signatures with `apksigner`, and modularize oversized Compose screens.
4. **Wave 4 (Scale & Polish):** Implement `WindowSizeClass` tablet/foldable layouts, live `NegaritOverlayService` bubble, biometric lock on banking toggle, and Paparazzi/Roborazzi screenshot tests.
