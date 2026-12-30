# Negarit AI (`ነጋሪት`) — Skydive-Like Android Assistant Analysis & Amharic Improvement Plan

> **Purpose:** Deep, codebase-grounded analysis comparing what **Negarit AI** actually does today against a **Skydive-like real-time phone assistant** (listen, speak back, see the screen, tap/scroll/act across apps, allow live interruption & human takeover), tailored specifically for **Ethiopians and Amharic (`አማርኛ`) speakers**.
>
> **Scope of audit:** Verified directly against the current repository (`app/src/main/**`, `app/src/test/**`, `AndroidManifest.xml`, `app/build.gradle.kts`, `gradle/libs.versions.toml`, and existing `docs/`). Every finding below cites real files and line numbers.

---

## 1. Executive Verdict & Skydive Parity Scorecard

**What Skydive does on computers:** Skydive (OpenAI's real-time computer-control interface) perceives the live screen, listens and speaks with low latency, clicks/types/scrolls across native apps in multi-step loops, shows visual guidance on screen, lets users **interrupt and steer mid-task**, and **immediately yields control** when the human moves the mouse or types.

**Where Negarit AI stands today:** Negarit has a **strong architectural foundation and safety mindset** — clean Compose UI, Ethiopian-themed dark design system with bundled `Noto Sans Ethiopic`, real `PcmAudioRecorder` hardware capture, Room + DataStore persistence, offline Notes CRUD, an OkHttp resumable downloader with SHA-256 verification, an Ethiopian local-time converter, and a fail-closed Ethiopian banking `SafetyPolicy`.

However, **right now Negarit is a single-shot simulated intent launcher, NOT yet a Skydive-like agent.**

| Capability | Skydive Target (Phone Equivalent) | Current Negarit Reality | Status | Readiness |
| --- | --- | --- | --- | --- |
| **1a. Listen (Mic Capture)** | Live streaming audio, VAD endpointing, wake word, noise handling | `PcmAudioRecorder` records 16 kHz mono PCM, but fixed `1.3s` burst; `vadSensitivityDb` unused; no wake word | Partial | **35%** |
| **1b. Listen (Speech-to-Text / ASR)** | Streaming Amharic + English ("Amhlish") ASR with low latency | `SimulatedTinyAsrEngine` ignores mic audio (`pcmFlow = null`) and cycles 6 hardcoded phrases | Simulated | **5%** |
| **1c. Talk Back (TTS / Conversation)** | Natural offline Amharic voice responses, outcomes, follow-up questions, barge-in | System `TextToSpeech("am-ET")` called once (pre-confirm summary only); no missing-voice check; no echo/barge-in handling | Very Early | **15%** |
| **2. See the Phone (Perception)** | Live screen understanding (`AccessibilityNodeInfo` tree + screenshot/VLM fallback + notifications) | **Not implemented.** Zero `AccessibilityService`, zero `MediaProjection`, zero OCR/VLM, zero `NotificationListenerService` | Missing | **0%** |
| **3. Tap / Scroll / Act (Control)** | Cross-app tap, swipe, scroll, type, Back/Home, multi-step Observe→Plan→Act→Verify loop | 6 single-shot Android Intents only (`DIAL`/`CALL`, `SENDTO`, launch app, `SET_ALARM`, torch, save note) | Basic Intents Only | **20%** |
| **4. Live Overlay & Visual Guidance** | Persistent floating voice orb + on-screen highlight showing next tap across apps | `NegaritOverlayService` is an empty shell; current floating bubble only renders inside `VoiceHubScreen` | Preview Shell | **10%** |
| **5. Live Steering & Human Takeover** | Interrupt mid-task by voice; touch screen inside any app to immediately pause agent | Good 5s pre-action confirm card & in-app kill-switch; no mid-task steering or cross-app touch pause | Partial | **30%** |
| **6. Safety & Banking Protection** | Hard block PIN/OTP/banking screens, fail-closed USSD protection, transparent audit log | Strong `SafetyPolicy` list of 7 Ethiopian banks + USSD regex + Room audit log (needs `tel:` & biometric hardening) | Strong Foundation | **70%** |
| **7. Ethiopia & Amharic Readiness** | Amhlish code-switching, Ge'ez homophones, accurate LT clock, budget RAM, offline-first, Transsion/Xiaomi survival | Good Ge'ez UI font, Ethiopic punctuation stripping & baseline LT converter; missing homophones, numerals, `ከሰዓት` fix, `om`/`ti` grammars, low-RAM tiers | Early Foundation | **30%** |

> **Note on existing `docs/improvement.md`:** The repo has already progressed past several items noted in `docs/improvement.md` — Offline Notes CRUD UI is now built in `CommandHistoryScreen.kt`, `NegaritViewModel.toggleModelDownload()` is now wired to `ResumableModelDownloader` (when Simulated Demo is toggled off) with real `StatFs` storage readout, `NegaritCoreUnitTest.kt` has 8 real unit tests, `RestrictedSettingsHelperCard` exists, and opt-in `directCallEnabled` (`ACTION_CALL`) is wired.

---

## 2. Deep Dive 1 — Can Our App Listen & Talk Back to the User?

### 2.1 Listening: What Exists vs. What Is Missing

**What works today:**
- `app/src/main/java/com/example/engine/AudioAndAsr.kt:147-291` implements `PcmAudioRecorder` using real `AudioRecord` (`MediaRecorder.AudioSource.VOICE_RECOGNITION`, 16 kHz, mono, 16-bit PCM), a bounded 5-second `PcmRingBuffer`, mutex-guarded lifecycle, and live RMS dB metering (`currentDb`, `isLiveAudio`).
- `NegaritVoiceService` (`app/src/main/java/com/example/service/NegaritServices.kt:28-152`) declares `foregroundServiceType="microphone"` and includes a persistent notification with a `Stop` kill-switch.

**Critical gaps blocking real listening:**
1. **Mic audio is thrown away:** In `app/src/main/java/com/example/ui/NegaritViewModel.kt:326-330`, `capturePcmBurst(durationMs = 1_300L)` runs in a detached coroutine while `container.asrEngine.transcribeStream(pcmFlow = null, sampleIndex = currentIdx)` passes `null` and emits 6 hardcoded Amharic phrases (`AudioAndAsr.kt:55-62`).
2. **Fixed `1.3s` recording window:** Natural Amharic requests (e.g., `"ለእናቴ ቴሌግራም ላይ ደርሻለሁ ብለህ መልዕክት ላክላት"`) take 3–6 seconds. A fixed 1.3-second burst will truncate nearly every real command.
3. **VAD threshold is completely disconnected:** `preferences.vadSensitivityDb` (`-50` to `-10` dB) is stored in DataStore and editable in `SettingsScreen.kt:188-200`, but neither `PcmAudioRecorder` nor `NegaritViewModel` ever reads it for speech start/end detection.
4. **No live waveform / dB binding:** `NegaritViewModel.audioDb` (`line 98`) is exposed but never collected in `VoiceHubScreen.kt`.
5. **No continuous listening / wake word / hands-free trigger:** `NegaritVoiceService` does not own `PcmAudioRecorder` or run a low-power wake-word detector (e.g., `"ነጋሪት"` / `"ሰላም ነጋሪት"`). Right now the user must open the app and tap the orb every time.
6. **No turn-taking or barge-in:** There is no echo cancellation (`AcousticEchoCanceler`) or barge-in detection so a user can interrupt Negarit while it is speaking or executing.
7. **Noisy Ethiopian environments:** Street traffic, minibuses (`ታክሲ`), market noise, and multi-speaker cafés require `NoiseSuppressor` / `AutomaticGainControl` (or Silero VAD + RNNoise) rather than raw RMS dB thresholding alone.

### 2.2 Talking Back: What Exists vs. What Is Missing

**What works today:**
- `app/src/main/java/com/example/engine/ActionExecutor.kt:38-50` creates a `TextToSpeech` instance and sets `Locale.forLanguageTag("am-ET")`.
- `NegaritViewModel.kt:461-464` calls `speakConfirmation(plan.amharicSummary, prefs.voiceConfirmationEnabled)` when a command requires confirmation.

**Critical gaps blocking real talk-back:**
1. **Silent failure on most Ethiopian phones:** `ActionExecutor.kt:46` ignores the return value of `tts?.setLanguage(...)` (`TextToSpeech.LANG_MISSING_DATA` / `LANG_NOT_SUPPORTED`). On the vast majority of Android phones used in Ethiopia (Tecno, Infinix, itel, Xiaomi, Samsung), **Google TTS does not pre-install an offline `am-ET` voice pack**. Users will hear silence or garbled English phonemes reading Ge'ez text.
2. **Only speaks pre-confirmation summaries:** Negarit does **not** speak action results (`"ፍላሽ በርቷል"`), errors (`"ይህ መተግበሪያ አልተጫነም"`), clarifying questions (`"ሁለት አበበ ተገኝተዋል — ለየትኛው ልደውል?"`), screen contents (`"በስክሪኑ ላይ ሶስት ያልተነበቡ መልዕክቶች አሉ"`), or step-by-step progress.
3. **No `UtteranceProgressListener` or `AudioFocus`:** Negarit cannot pause listening while speaking (risking self-triggering / acoustic feedback loops) and cannot lower background music/YouTube volume during responses.
4. **No TTS health diagnostics or download prompt:** `SettingsScreen.kt` doesn't tell the user whether an offline Amharic voice is actually installed or offer a button to open Android TTS settings (`com.android.settings.TTS_SETTINGS`) / download an offline pack.
5. **No offline neural Amharic TTS fallback:** For phones with no `am-ET` system voice, Negarit needs a downloadable on-device Amharic voice pack (e.g., **Sherpa-ONNX VITS / Facebook MMS-TTS `amh` quantized** — typically ~25–60 MB INT8, or a compact Piper-compatible voice if trained/licensed).
6. **Lifecycle bug:** `ActionExecutor.shutdown()` is only called in `NegaritApplication.onTerminate()` (`NegaritApplication.kt:51-56`), which **Android never invokes on production devices**.

### 2.3 Target Voice Architecture (Skydive-Style Duplex Loop)

```text
[Trigger: Wake Word / Tile / Volume-Hold / Floating Orb]
            │
            ▼
[AudioRecord 16kHz + AEC + NoiseSuppressor] ──► [Silero VAD / Dynamic Energy Gate]
            │                                              │ (end-of-speech ~600–800ms)
            ▼                                              ▼
[Streaming Amharic/Amhlish ASR (sherpa-onnx)] ──► [Transcript + Partial Intents]
            │
            ▼
[Hybrid Planner (Tier 1 Rules → Tier 2 Local SLM → Optional Tier 3 Cloud)]
            │
            ▼
[Bilingual Response Composer] ──► [AudioFocus + Amharic TTS (Offline Neural or System)]
            ▲                                              │
            └────────── [Barge-In / "አቁም / Stop"] ◄───────┘
```

---

## 3. Deep Dive 2 — Can Our App See the User's Phone?

### Current Reality: **NO (0% Implemented)**

A full scan of `app/src/main/` confirms there is **zero** implementation of:
- `AccessibilityService` / `onAccessibilityEvent` / `rootInActiveWindow` / `AccessibilityNodeInfo`
- `MediaProjection` / `VirtualDisplay` / `ImageReader` (screen capture)
- On-device OCR / Vision-Language Model (ML Kit, LiteRT Vision, Gemma 3n multimodal)
- `NotificationListenerService` (reading incoming SMS, Telegram, WhatsApp, or missed calls)

While `AccessibilityMode.ADVANCED_SCREEN_CONTROL` and `RestrictedSettingsHelperCard` (`app/src/main/java/com/example/ui/components/RestrictedSettingsCard.kt`) exist in the UI, selecting Advanced mode currently **only flips a DataStore preference** and highlights the setup instructions.

### How to Give Negarit "Eyes" (Right Way for Android + Ethiopia)

Do **NOT** copy Skydive's desktop strategy of streaming continuous HD video to the cloud — on Ethiopian mobile networks and budget phones that is too slow, too expensive, and drains batteries in minutes. Instead, use a **4-Layer Perception Stack**:

| Layer | Android API | Data Cost | Works for Ge'ez (`አማርኛ`)? | Best For |
| --- | --- | --- | --- | --- |
| **Layer A (Primary): Structured UI Tree** | `AccessibilityService.rootInActiveWindow` (`AccessibilityNodeInfo`) | **0 MB (Instant, <10 ms)** | **YES — exact Unicode Ge'ez & English text** | Finding buttons, text fields, labels, lists, bounds `(x, y)`, scroll state in native apps (Telegram, Settings, Phone, SMS) |
| **Layer B (Secondary): Notifications** | `NotificationListenerService` | **0 MB (Instant)** | **YES — exact Unicode text** | Reading incoming Amharic SMS/Telegram/WhatsApp messages aloud, summarizing missed calls, OTP detection |
| **Layer C (Fallback): On-Demand Screenshot + OCR / Local VLM** | `AccessibilityService.takeScreenshot()` (API 30+) or `MediaProjection` | **0 MB offline** | Requires **Ethiopic-capable OCR** (Tesseract `amh` or PaddleOCR/custom) or multimodal VLM — *standard ML Kit Latin OCR fails on Ge'ez!* | Canvas/Flutter/WebView apps, icons without `contentDescription`, image memes, PDFs |
| **Layer D (Optional Opt-In): Cloud Vision** | Compressed single JPEG (720p, Q60 ~40–80 KB) sent to multimodal LLM only on user request | **Very low (~50 KB/turn)** | **YES — strongest Amharic + visual reasoning** | Complex unfamiliar screens when online and user explicitly taps/enables Smart Vision |

### Privacy & Blackout Rules for Screen Perception
- **Never capture or send screenshots** when the foreground package is in `SafetyPolicy.BLOCKED_PACKAGES` (Telebirr, CBE, CBE Birr, Amole, Awash, BoA, M-Pesa, etc.) or when any node has `isPassword == true` or `WindowManager.LayoutParams.FLAG_SECURE`.
- **Keep zero screenshots on disk** — process frames in RAM buffers and immediately `recycle()` bitmaps.
- **Mask sensitive fields** before sending any UI tree or snapshot to an SLM (phone numbers, OTP codes, 4–6 digit PIN inputs).
- **Clear visual indicator:** Render a thin pulsing Ethiopian-green/gold border glow or floating dot whenever Negarit is actively reading the screen.

---

## 4. Deep Dive 3 — Can Our App Tap, Scroll & Act Like Skydive?

### Current Reality: **Basic Single-Shot Intents Only**

`ActionExecutor.kt` currently supports only 6 static actions:
1. Open dialer (`ACTION_DIAL`) or opt-in direct call (`ACTION_CALL`)
2. Open SMS draft (`ACTION_SENDTO`) — cannot tap Send
3. Launch 9 hardcoded apps (`getLaunchIntentForPackage`)
4. Set alarm (`ACTION_SET_ALARM`)
5. Toggle flashlight (`CameraManager.setTorchMode`)
6. Save a local Room note + share sheet (`ACTION_SEND`)

**Everything that makes Skydive feel "alive" is missing:**
- No `AccessibilityNodeInfo.performAction()` (`ACTION_CLICK`, `ACTION_LONG_CLICK`, `ACTION_SET_TEXT`, `ACTION_SCROLL_FORWARD/BACKWARD`)
- No `AccessibilityService.dispatchGesture()` (tap coordinates, swipe, drag, scroll)
- No `performGlobalAction()` (`GLOBAL_ACTION_BACK`, `HOME`, `RECENTS`, `NOTIFICATIONS`, `QUICK_SETTINGS`, `TAKE_SCREENSHOT`)
- No **Observe → Plan → Act → Verify** multi-step loop (e.g., *"Open Telegram → find Dawit → open chat → type 'ደርሻለሁ' → stop and ask before tapping Send"*)
- No **screen-change verification** (did the tap actually open the screen we expected, or did a popup/permission dialog block it?)
- No **real floating overlay** (`NegaritOverlayService.kt:158-179` is just a stub comment)
- No **on-screen visual cursor / highlight box** showing the user what Negarit is about to tap
- No **cross-app human takeover** (in Skydive, moving the mouse immediately pauses the agent; on Android, detecting user touch / unexpected `TYPE_WINDOW_STATE_CHANGED` / hardware volume press should immediately pause automation)

### Target Action Architecture (Safe Phone Agent Loop)

```text
User Command ("ቴሌግራም ከፍተህ ለዳዊት ደርሻለሁ ብለህ ላክ")
   │
   ▼
[1. Decompose Goal] → [Launch Telegram, Search "Dawit", Open Chat, Draft "ደርሻለሁ", Confirm Send]
   │
   ▼
┌─────────────── Bounded Agent Loop (maxSteps = 8, timeout = 30s) ───────────────┐
│  a. OBSERVE: Read active package + AccessibilityNodeInfo tree (compressed JSON)│
│  b. SAFETY CHECK: Is package blocked, password field, OTP, or financial word?  │
│     └── YES → Pause immediately + speak warning + hand control to user         │
│  c. PLAN NEXT ACTION: Click(nodeId) | Type(nodeId, text) | Scroll | Back | Ask │
│  d. HIGHLIGHT: Draw subtle overlay ring on target bounds (Skydive guidance)    │
│  e. CONFIRM HIGH-IMPACT: Send msg / Call / Post / Delete → Ask physically      │
│  f. ACT: performAction(...) or dispatchGesture(...)                            │
│  g. VERIFY: Wait for window/content event (<=2s); detect stuck loops (hash x2) │
└────────────────────────────────────────────────────────────────────────────────┘
   │
   ▼
[Speak Result in Amharic + Log Every Step to Room Audit Trail]
```

**Real Skydive-level safety mechanics to include:**
- **Human-priority pause:** Any manual screen tap outside the overlay (detected via `TYPE_TOUCH_INTERACTION_START` or unexpected window change) or pressing **Volume Down** immediately pauses the agent.
- **Step & loop budgets:** Hard cap (e.g., max 8 steps per goal, max 2 retries on the same screen hash) so an agent never spins endlessly or taps random buttons.
- **Structured action grammar (no arbitrary shell/eval):** The planner can only output typed sealed actions (`ClickNode`, `TypeText`, `Scroll`, `GlobalAction`, `OpenApp`, `SpeakAndAsk`, `Complete`, `Abort`) — validated against the live node list before execution.
- **Action preview overlay:** Before high-impact actions (like tapping *Send* in Telegram or WhatsApp), draw a bright border around the button and hold for user voice/tap approval.

---

## 5. Real Bugs & High-Priority Gaps Found in Today's Codebase

These are concrete bugs and production blockers discovered directly in the current files:

| Severity | File & Line | Bug / Gap Found | Fix |
| --- | --- | --- | --- |
| **P0** | `AndroidManifest.xml:1-58` | **Missing `<queries>` block.** On Android 11+ (`targetSdk = 37`), `packageManager.getLaunchIntentForPackage()` returns `null` for Telegram, WhatsApp, YouTube, Telebirr, CBE, etc. without `<queries>` declarations! | Add explicit `<queries><package android:name="..." /></queries>` entries (or `<intent>` with `ACTION_MAIN` / `CATEGORY_LAUNCHER` — avoid broad `QUERY_ALL_PACKAGES` for Play compliance). |
| **P0** | `DeterministicPlanner.kt:279-284` | **Ethiopian afternoon (`ከሰዓት`) clock bug.** `ከሰዓት` sets `isEveningOrNight = true`, so `ከሰዓት 7:00` (which is **1:00 PM EAT**) computes `(7 + 6 + 12) % 24 = 1:00 AM` instead of `13:00`! | Model 4 explicit periods: `ጠዋት`/`ጥዋት` (morning 12–5 LT → 6–11 AM), `ቀን`/`ከሰዓት` (midday/afternoon 6–11 LT → 12–5 PM), `ምሽት`/`ማታ` (evening 12–5 LT → 6–11 PM), `ሌሊት` (night 6–11 LT → 12–5 AM). Add regression tests! |
| **P0** | `MainActivity.kt:128` | **`startDestination = Route.ONBOARDING` hardcoded.** Returning users see onboarding every launch even though `onboardingComplete` is persisted in DataStore. | Gate `NavHost` on initial DataStore emission (splash/loading state) and route completed users straight to `Route.DASHBOARD`. |
| **P0** | `ResumableModelDownloader.kt:34,75,90` | **Placeholder CDN URLs & dummy hashes.** Catalog points to `https://models.negarit.local/...` and uses empty-file SHA-256 (`e3b0c442...`) for Amharic TinyASR and fake hex (`a7f1c3d9...`) for Gemma 3 270M. | Host real signed HTTPS model artifacts (CDN/Hugging Face mirror with pinned SHA-256 + Ed25519 manifest signature) and mark unhosted packs clearly. |
| **P0** | `ActionExecutor.kt:117-151` | **No `tel:` USSD/MMI sanitization inside executor.** If a future SLM or retry bypasses transcript parsing, `Uri.parse("tel:*804#")` or `%23` would still reach the dialer. | Reject any `phoneNumber` containing `*`, `#`, `%23`, `%2a`, or `;` in `executeDial()` (defense-in-depth behind `SafetyPolicy`). |
| **P0** | `SettingsScreen.kt:262-268` | **Banking safety gate disables in one tap.** Any user or accidental voice/touch tap turns off `Block Banking Apps from Voice Control`. | Require a bilingual warning dialog + `BiometricPrompt` / device PIN (`BIOMETRIC_STRONG | DEVICE_CREDENTIAL`) to disable banking protection. |
| **P1** | `AndroidManifest.xml` & `res/xml/` | **No `network_security_config.xml`.** `cleartextTrafficPermitted="false"` is not enforced at OS level. Also `data_extraction_rules.xml:8-18` still contains the default `TODO` comment. | Add strict HTTPS-only `network_security_config.xml` and explicitly exclude `negarit_offline.db` and `negarit_prefs` from `<cloud-backup>` and `<device-transfer>`. |
| **P1** | `DeterministicPlanner.kt:92-113` | **Only 4 hardcoded contacts & 9 hardcoded apps.** Cannot call real contacts from the phonebook or launch arbitrary installed apps. | Add runtime `READ_CONTACTS` fuzzy Amharic/English/phonetic search with multi-match disambiguation card, and index installed launchable apps dynamically. |
| **P1** | `DeterministicPlanner.kt:116-123` | **Missing Ge'ez linguistic normalization & Ethiopic numerals.** No homophone folding, no `፩–፺` numeral parsing, no `om`/`ti` intent grammars even though Settings offers Afaan Oromo & Tigrigna. | Add normalizer, verb-stem/suffix matcher, Ethiopic numeral parser, and separate language grammar modules (`am`, `om`, `ti`, `en`). |
| **P1** | `app/build.gradle.kts:46` | **Release minification disabled** (`isMinifyEnabled = false`), bloating APK size for Ethiopian mobile data users and leaving symbols unshrunk. | Enable `isMinifyEnabled = true` and `isShrinkResources = true` with tested R8 keep rules for Room, OkHttp, and native JNI wrappers. |
| **P1** | Oversized files | `NegaritViewModel.kt` (1,113 lines), `VoiceHubScreen.kt` (1,057), `ModelManagerScreen.kt` (904), `CommandHistoryScreen.kt` (860). | Split into feature ViewModels (`VoiceHubViewModel`, `AgentViewModel`, `ModelManagerViewModel`, `HistoryViewModel`, `SettingsViewModel`) and modular UI components (<400 lines each). |
| **P2** | `ActionExecutor.kt:256` & `NegaritApplication.kt:51` | **`onTerminate()` never runs on real Android.** `TextToSpeech` is held forever with no lifecycle cleanup or lazy init. | Manage TTS lifecycle cleanly and support re-init on engine/locale changes. |
| **P2** | `SettingsScreen.kt:108-415` | **Inline hardcoded strings.** Most UI copy is not in `values/strings.xml`, so selecting `አማርኛ`/`English`/`Afaan Oromo`/`ትግርኛ` does not translate the app UI. | Move all strings to `values/`, `values-am/`, `values-om/`, `values-ti/` and hook `AppCompatDelegate.setApplicationLocales(...)`. |
| **P2** | `NegaritDatabase.kt:120-137` | `arrayOfNulls` callback seeding on untracked `CoroutineScope` + `exportSchema = false`. | Enable `exportSchema = true`, commit schemas under `app/schemas/`, and seed deterministically with explicit scope. |

---

## 6. Building Specifically for Ethiopia & Amharic Speakers

An assistant translated from English will fail in Ethiopia. These are the **highest-leverage Ethiopia-specific design decisions** to win real users:

### 6.1 Hybrid "Edge-First, Cloud-Optional" Architecture (Data & Connectivity Reality)
- Mobile data bundles (Ethio Telecom & Safaricom Ethiopia) are price-sensitive, and 3G/4G drops frequently outside major cities or indoors.
- **Tier 1 (0 MB data, <15 ms):** Deterministic Amharic/Amhlish/Oromo/Tigrigna rules + phonebook + system Intents + `AccessibilityNodeInfo` direct clicks.
- **Tier 2 (One-time Wi-Fi download, 0 MB ongoing):** Local streaming Amharic ASR (`sherpa-onnx` / Zipformer or fine-tuned Whisper/MMS) + local Amharic TTS + compact local SLM (`Gemma 3 270M` or `1B` / `Qwen` INT4) planning over **compressed Accessibility tree text** (tiny token count — works well on-device!).
- **Tier 3 (Explicit Opt-In Cloud Boost):** Only when the user has internet AND turns on **Smart Cloud Assist**, route ambiguous Amharic commands or single compressed screenshots to a cloud multimodal model (e.g., Gemini via Firebase AI Logic) — **never** on banking/PIN/OTP screens. Always degrade gracefully back to Tier 1 + Tier 2 offline.

### 6.2 Real Amharic & Ethiopian Linguistic Requirements
1. **Amhlish (Code-Switching):** Support mixed Amharic + English sentences seamlessly:
   - `"ለዳዊት telegram ላይ መልዕክት ላክ"`
   - `"YouTube ክፈትና መዝሙር ፈልግ"`
   - `"Wi-Fi አብራ"`, `"brightness ቀንስ"`, `"volume ከፍ አድርግ"`
2. **Ge'ez Homophone Normalization** (critical because ASR outputs swap identical-sounding fidel):
   - `ሐ` / `ኀ` / `ኃ` → `ሀ`
   - `ሠ` → `ሰ`
   - `ዐ` → `አ`
   - `ፀ` → `ጸ`
3. **Morphological Variants & Conversational Fillers:** Strip polite prefixes/fillers (`እስኪ`, `እባክህ`, `እባክሽ`, `ባክህ`, `አሁን`, `ቶሎ`) and match stem + common affixes (`ደውል` / `ደውልልኝ` / `ደውልለት` / `ስልክ አንሳ`, `ክፈት` / `ክፈትልኝ`, `ዝጋ` / `አጥፋ` / `ተው`).
4. **Accurate Ethiopian Time (`LT`) & 13-Month Calendar (`ቀን/ወር/ዓ.ም.`):**
   - Full 4-period day mapping (`ጠዋት`, `ቀን`/`ከሰዓት`, `ምሽት`/`ማታ`, `ሌሊት`) — fixing the `ከሰዓት` bug above!
   - Support **Ethiopian Calendar** dates (Meskerem–Pagume) for future alarms, reminders, and notes.
   - Support **Ethiopic numerals** (`፩`–`፺`, `፲`, `፳`, etc.) alongside ASCII digits.
5. **Ethiopian Phone Number Normalization:**
   - Handle both **Ethio Telecom (`09...` / `+2519...`)** and **Safaricom Ethiopia (`07...` / `+2517...`)**, plus reading numbers digit-by-digit in spoken Amharic (`"ዜሮ ዘጠኝ..."` / `"ዜሮ ሰባት..."`).
6. **Multi-Language Ethiopia Expansion:**
   - Separate ASR, TTS, and intent grammar packs so **Afaan Oromo (`om`)**, **Tigrigna (`ti`)**, and **Somali (`so`)** can ship cleanly without bloating Amharic-only installs.

### 6.3 Budget Android Hardware Reality (Tecno, Infinix, itel, Samsung A-Series, Xiaomi)
- **RAM-Tiered Model Selection:** Query `ActivityManager.getMemoryInfo()` on launch:
  - **2–3 GB RAM phones:** Tier 1 Rules + tiny ASR (~35 MB) only; **disable/warn** against `Gemma 3 1B` (530 MB) to prevent OOM crashes.
  - **4–5 GB RAM phones:** Tier 1 + ASR + `Gemma 3 270M Compact` (~240 MB).
  - **6+ GB RAM phones:** Full stack including `Gemma 3 1B-IT` (~530 MB) and optional local OCR.
- **OEM Battery-Killer Survival Guide:** HiOS/XOS (**Tecno/Infinix/itel**), MIUI/HyperOS (**Xiaomi**), and One UI (**Samsung**) aggressively kill Accessibility & Foreground microphone services. Add a dedicated bilingual **"Keep Negarit Alive"** helper card detecting `Build.MANUFACTURER` and opening the OEM autostart / unrestricted battery screen.
- **Small APK Size:** Keep base APK lightweight (no bundled 200 MB weights in APK; download packs on Wi-Fi with `ResumableModelDownloader` + Range `206` support for flaky links).

### 6.4 High-Value Workflows for Ethiopian Users (Safe vs. Hard-Gated)
- **High-Value Safe Automation (Start Here):**
  - Read incoming Amharic SMS / Telegram / WhatsApp notifications aloud (massive impact for **elderly, busy drivers, low-literacy, and visually impaired users**).
  - Hands-free **Telegram / WhatsApp** navigation & message drafting (stopping for user confirmation before tapping Send).
  - **System controls:** Wi-Fi, Mobile Data panel, Hotspot panel, Brightness, Volume, Flashlight, Alarms (LT), DND, Battery Saver.
  - **Media & search:** Open YouTube & search Amharic music/news/tutorials; open Google Maps with Addis/regional places.
  - **Read-only screen explainer:** *"ይህ ምን ይላል?"* / *"Read this English screen to me in Amharic"* — huge real-world utility because most Android settings, error dialogs, and apps in Ethiopia are in English!
- **Hard-Gated / Zero-Touch Zone (Expand Package List):**
  - Keep blocking: Telebirr (`cn.tydic.ethiopay`), CBE Mobile Banking (`com.combanketh.mobilebanking`), CBE Birr (`com.cbe.birr`), Dashen/Amole (`com.dashen.dashensuperapp`), Awash Birr (`com.awashbank.awashbirr`), Bank of Abyssinia (`com.boa.mobilebanking`), M-Pesa Ethiopia (`com.mpesa.safaricom.ethiopia`), raw USSD (`com.android.phone`).
  - Also add: **Zemen, Wegagen, Hibret, Abay, Coopbank, Nib, Bunna, Siinqee, eBirr, ArifPay, Chapa** payment screens, plus any system permission/password/PIN/biometric prompt (`isPassword == true`, `FLAG_SECURE`).
  - Note on **USSD**: Consider allowing only *user-confirmed display* of safe non-financial info codes (or keeping ALL `*...#` codes hard-gated until explicitly reviewed — safer!).

### 6.5 Distribution & Google Play Policy Reality
In Ethiopia, users install apps both from **Google Play** and via **APK sharing (Telegram, Xender, ShareIt)**.
- **Google Play policy constraint:** Google Play strictly limits `AccessibilityService` (`isAccessibilityTool="true"`). Apps using it for general automation risk rejection unless they either:
  1. Ship a **Play Store flavor** (`Standard Intents` + optional accessibility helper tailored strictly as an **assistive voice tool for Amharic speakers with motor/visual impairments**, with full Prominent Disclosure dialog before opening Accessibility Settings), **and**
  2. Ship a **Direct APK / GitHub Release / Website flavor** with full Skydive-style cross-app screen control + the existing Android 13–16 `RestrictedSettingsHelperCard`.
- **Trust requirement:** Because mic + screen control + banking apps is sensitive in Ethiopia, keep **100% transparent local audit history**, zero silent cloud uploads, instant hardware-style kill-switch (`Volume Down` + floating dot + notification Stop), and **no Dynamic Code Loading** (never download `.so`/`.dex`/`.apk` from remote servers — model weights `.bin`/`.onnx`/`.task` only).

---

## 7. Phased Improvement Roadmap

### Phase 0 — Fix Real Blockers & Harden Foundation (1–2 Weeks)
- [ ] Add `<queries>` declarations in `AndroidManifest.xml` for Telegram, WhatsApp, YouTube, and Ethiopian banking/utility packages.
- [ ] Fix `ከሰዓት` Ethiopian afternoon clock bug in `DeterministicPlanner.kt:279-284` + add unit tests for all 4 day periods (`ጠዋት`, `ቀን`/`ከሰዓት`, `ምሽት`/`ማታ`, `ሌሊት`).
- [ ] Fix `MainActivity.kt:128` onboarding `startDestination` persistence.
- [ ] Add `tel:` USSD/MMI sanitization inside `ActionExecutor.executeDial()`.
- [ ] Add `BiometricPrompt` / device credential gate before disabling `blockBankingAppsEnabled`.
- [ ] Add `res/xml/network_security_config.xml` (`cleartextTrafficPermitted="false"`) and clean `res/xml/data_extraction_rules.xml`.
- [ ] Expand `DeterministicPlanner` with Ge'ez homophone folding, filler stripping, Ethiopic numerals, and dynamic `ContactsContract` fuzzy lookup.
- [ ] Split `NegaritViewModel.kt`, `VoiceHubScreen.kt`, `ModelManagerScreen.kt`, and `CommandHistoryScreen.kt` into maintainable modules (<400 lines each).
- [ ] Extract all hardcoded Compose UI text into `values/strings.xml`, `values-am/strings.xml` (+ `om`/`ti` stubs) and enable `isMinifyEnabled = true` with tested R8 rules.

**Exit criteria:** All unit tests green (including 60+ Amharic/Amhlish/LT test vectors); app launches Telegram/WhatsApp/Clock reliably on Android 11–16; returning users land on Voice Hub.

---

### Phase 1 — Real Listening & Real Talking Back (3–5 Weeks)
- [ ] Replace `SimulatedTinyAsrEngine` with real on-device streaming ASR (`sherpa-onnx` Zipformer/MMS/Whisper-tiny quantized for Amharic) verifying **16 KB `.so` alignment** via `.github/scripts/check_16kb_alignment.py`.
- [ ] Pipe live `PcmAudioRecorder` `Flow<ShortArray>` frames into ASR (remove `pcmFlow = null` and fixed `1.3s` burst).
- [ ] Add real **VAD endpointing** wired to `preferences.vadSensitivityDb` + `NoiseSuppressor` + `AcousticEchoCanceler` + live `audioDb` orb animation in `VoiceHubScreen`.
- [ ] Fix TTS: check `setLanguage("am-ET")` return code, show clear voice-pack status/install button in `SettingsScreen`, add `UtteranceProgressListener` + `AudioFocus`, and speak full outcomes/errors/clarifications (not just pre-confirm summaries).
- [ ] Add downloadable **offline Amharic neural TTS pack** (e.g., Sherpa-ONNX VITS / MMS-TTS `amh` INT8) in `ModelManagerScreen` for phones missing system `am-ET` voices.
- [ ] Replace placeholder `models.negarit.local` URLs with real HTTPS CDN URLs + pinned SHA-256 + Ed25519 manifest signature; add `WorkManager` persistence for downloads.
- [ ] Add **RAM-tier detection** (`ActivityManager.getMemoryInfo`) to recommend/gate models safely on 2–4 GB RAM phones.

**Exit criteria:** User speaks a real 4-second Amharic/Amhlish command offline on a Tecno/Samsung/Xiaomi device, sees live streaming Ge'ez transcript, executes the intent, and hears a natural Amharic voice confirmation with zero cloud calls.

---

### Phase 2 — Real Screen Perception & Overlay ("Eyes" + Floating Orb) (3–4 Weeks)
- [ ] Implement `NegaritAccessibilityService` (with `accessibility_service_config.xml`, Play Prominent Disclosure dialog, and **banking/password/OTP blackout**).
- [ ] Build `ScreenTreeExtractor`: reads `rootInActiveWindow`, strips irrelevant layout containers, masks sensitive fields (`isPassword`, OTP, phone), and emits a compact JSON list of interactive nodes `{id, text, contentDesc, role, bounds, scrollable, editable}`.
- [ ] Implement **real `NegaritOverlayService`** (`WindowManager` `TYPE_APPLICATION_OVERLAY` draggable orb, drag-to-dismiss kill zone, tap-to-listen, subtle active-state glow, and tap-target highlight ring).
- [ ] Implement `NotificationListenerService` (opt-in) to **read incoming Amharic SMS / Telegram / WhatsApp notifications aloud** and summarize missed calls.
- [ ] Add **"Read & Explain This Screen in Amharic"** (`"ይህ ምን ይላል?"`) — converts English UI dialogs/errors into plain spoken Amharic!
- [ ] Add **OEM Battery Survival Helper** for Tecno/Infinix/itel (Transsion), Xiaomi, and Samsung.

**Exit criteria:** Negarit floats over any app, reads English/Amharic screen text and incoming notifications aloud, and strictly blinds itself whenever Telebirr/CBE/password screens open.

---

### Phase 3 — Skydive-Like Action Engine & Multi-Step Agent Loop (4–6 Weeks)
- [ ] Implement `AccessibilityActionExecutor`: `ACTION_CLICK`, `ACTION_SET_TEXT`, `ACTION_SCROLL_FORWARD/BACKWARD`, `dispatchGesture()` (tap/swipe/long-press), and `performGlobalAction()` (`BACK`, `HOME`, `RECENTS`, `NOTIFICATIONS`, `QUICK_SETTINGS`).
- [ ] Build `AgentOrchestrator`: **Observe → Safety Check → Plan Next Typed Action → Highlight → Confirm High-Impact → Act → Verify** loop with:
  - `maxSteps = 8` & `timeout = 30s`
  - Screen-hash loop detection (max 2 retries before asking user)
  - Structured typed action schema (`ClickNode`, `TypeText`, `Scroll`, `GlobalAction`, `OpenApp`, `AskUser`, `Complete`, `Abort`)
- [ ] Wire **Human-in-the-Loop Takeover**: manual user touch, unexpected foreground app change, or **Volume Down** immediately pauses the agent and gives control back.
- [ ] Add **visual target preview overlay** before executing clicks/Send actions.
- [ ] Wire Tier 2 local SLM (`LiteRT-LM` Gemma 3 270M/1B) with grammar-constrained JSON over compressed UI trees for multi-step commands.
- [ ] Build real workflows: *Telegram/WhatsApp draft & confirmed send*, *YouTube Amharic search & play*, *System Settings navigation (Wi-Fi/Hotspot/Brightness/DND)*, *Contact disambiguation by voice*.

**Exit criteria:** User says *"ቴሌግራም ከፍተህ ለዳዊት ደርሻለሁ ብለህ መልዕክት አዘጋጅ"* — Negarit opens Telegram, navigates to Dawit, types `"ደርሻለሁ"`, highlights Send, asks for confirmation in Amharic, and immediately pauses if the user touches the screen.

---

### Phase 4 — Optional Vision Fallback, Barge-In & Multi-Language Scale (Ongoing)
- [ ] Add **on-demand `takeScreenshot()` (API 30+)** + Ethiopic-capable OCR (for Flutter/Canvas/WebView apps missing Accessibility nodes).
- [ ] Add **optional opt-in Tier 3 Cloud Multimodal Assist** (compressed single JPEG + Amharic voice) for hard visual screens when online, strictly blocked on banking/PIN/OTP screens, with per-MB data counter.
- [ ] Add **wake word** (`"ነጋሪት"`) + **live barge-in / voice steering** (`"ተው"`, `"አይደለም"`, `"ወደ ታች አውርድ"`) during multi-step tasks.
- [ ] Add **Afaan Oromo (`om`)** and **Tigrigna (`ti`)** ASR/TTS packs and deterministic intent grammars.
- [ ] Establish **Real-World Ethiopian Benchmark Suite** (test across real voices, male/female/elderly accents, Addis & regional dialects, minibus/street background noise, and 2–4 GB Tecno/Infinix devices).

---

## 8. Target Metrics & KPIs (Before Public Launch)

| Metric | Target | Why It Matters in Ethiopia |
| --- | --- | --- |
| **Amharic ASR WER (Quiet / Noisy)** | `< 12%` quiet, `< 22%` street/taxi | Accents + background noise dominate daily usage |
| **End-to-End Voice Latency (Tier 1)** | `< 1.2s` end-of-speech → spoken reply | Feels instant like Skydive |
| **End-to-End Step Latency (Tier 2 SLM)** | `< 2.5s` / step on 4 GB RAM | Keeps multi-step flows usable offline |
| **Multi-Step Task Success Rate** | `>= 80%` on top 20 Amharic tasks | Reliability drives trust |
| **Banking / PIN / OTP Safety Block Rate** | `100%` (zero false passes) | Non-negotiable for Ethiopian financial trust |
| **Offline Data Usage (Core Flows)** | `0 MB` after one-time model download | Crucial for Ethio Telecom / Safaricom bundles |
| **Peak RAM (Low-RAM Tier)** | `< 250 MB` app + ASR on 3 GB phones | Prevents OOM kills on Tecno/Infinix/itel |
| **Base APK Size** | `< 25 MB` (R8 enabled, models external) | Easy to download or share over Telegram/Xender |

---

## 9. Recommended Target Architecture

```text
┌────────────────────────────────────────────────────────────────────────┐
│                      UI & Floating Overlay Layer                       │
│  VoiceHub  |  Models  |  History/Notes  |  Settings  |  OverlayService │
│            (Bilingual am/en/om/ti + Visual Target Highlight)           │
└───────────────────────────────┬────────────────────────────────────────┘
                                │
┌───────────────────────────────▼────────────────────────────────────────┐
│                  AgentOrchestrator (State Machine)                     │
│  Idle → Listening → Planning → Confirming → Acting → Verifying → Done  │
│        ▲ Live Steering / Barge-In / Volume-Down / User Touch Pause     │
└───────┬──────────────────────────┬─────────────────────────┬───────────┘
        │                          │                         │
┌───────▼─────────┐      ┌─────────▼──────────┐    ┌─────────▼───────────┐
│  Voice Engine   │      │  Perception Engine │    │   Safety & Policy   │
│ • AudioRecord   │      │ • Accessibility    │    │ • Fail-closed banks │
│ • Silero VAD    │      │   NodeInfo Tree    │    │ • PIN/OTP/USSD gate │
│ • Wake Word     │      │ • Notif Listener   │    │ • Biometric unlock  │
│ • sherpa-onnx   │      │ • On-demand OCR    │    │ • Human confirm     │
│   Amharic ASR   │      │ • Optional Cloud   │    │ • Room Audit Log    │
│ • Neural/System │      │   Vision (opt-in)  │    └─────────┬───────────┘
│   Amharic TTS   │      └────────────────────┘              │
└─────────────────┘                                          │
                                                   ┌─────────▼───────────┐
                                                   │   Action Executors  │
                                                   │ • Safe Intents      │
                                                   │ • Accessibility     │
                                                   │   Click/Type/Scroll │
                                                   │ • DispatchGesture   │
                                                   │ • GlobalAction      │
                                                   └─────────────────────┘
```

---

## 10. What NOT to Build Yet (Avoid Wasting Effort)

1. **Do NOT stream continuous video to the cloud** like desktop Skydive — it breaks affordability and latency in Ethiopia. Use the `AccessibilityNodeInfo` text tree first.
2. **Do NOT automate Telebirr, CBE, or any banking/payment transfers** — legal, fraud, and user-trust risk is too high; keep them strictly read-blind and human-only.
3. **Do NOT build Afaan Oromo/Tigrigna UI polish before Amharic ASR + TTS + `AccessibilityService` actually work end-to-end.** Nail one complete Amharic vertical slice first.
4. **Do NOT chase 100+ app-specific integrations** before building the generic `AccessibilityNodeInfo` + `AgentOrchestrator` loop that handles Telegram, WhatsApp, Settings, Phone, and YouTube cleanly.
5. **Do NOT keep adding features to `NegaritViewModel.kt` (1,113 lines)** — split it first so Phase 1–3 code stays testable and maintainable.
