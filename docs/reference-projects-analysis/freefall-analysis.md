# Freefall — Deep Analysis

Repository: `colonelpanic8/freefall` (directory `reference-projects/freefall`). Freefall is a native client for **OpenAI Skydive**. It lets a user ask Skydive a question by voice or text and see answers drawn over apps, or lets Skydive operate the phone. It ships a Rust desktop client and a standalone Kotlin Android app. The Android app connects directly to Skydive over WebRTC.

> **Unofficial client:** Freefall targets Skydive's undocumented WebRTC protocol. It needs a signed-in Codex/ChatGPT account with Skydive access, streams screen video to the service, and cannot point at standard OpenAI API keys or third-party/OpenAI-compatible providers. It also differs from `reference-projects/TRB-FLOW`, whose internal class names still say "Freefall".

## 1. Snapshot and Build

| Item | Value |
| --- | --- |
| Package | `io.github.colonelpanic8.freefall` |
| Modules | `android/` root, `:app`, `:wear` (Wear OS app), `:watch-link` (shared watch protocol) |
| SDK | `minSdk 24`, `targetSdk 37`, `compileSdk 37` (minorApiLevel 1), buildTools 37.0.0 |
| Build | Kotlin 2.x, Compose compiler, kotlinx.serialization, Android Gradle Plugin 9.x style, ktlint 1.8.0 |
| UI | Jetpack Compose + Material 3, custom `FreefallTheme` |
| Android libraries | Compose BOM + activity-compose + material-icons + lifecycle-runtime, kotlinx coroutines + play-services, kotlinx serialization JSON, OkHttp, `play-services-wearable`, `rikka.shizuku:api`, `rikka.shizuku:provider`, `io.github.webrtc-sdk:android` (WebRTC), core library desugaring |
| R8 / lint | Release minify is **off by default** ("WebRTC's JNI_OnLoad aborts under R8 minification"); lint `abortOnError`, `warningsAsErrors`, `checkDependencies`, ktlint |
| Size | About 18.5k lines of Kotlin in `app/src/main/java`; largest `FreefallHudOverlay.kt` (1,503), `FreefallApp.kt` (1,384), `FreefallController.kt` (1,016), `AndroidSkydiveSession.kt` (959), `SettingsSheet.kt` (913), `ShizukuControlHost.kt` (834) |
| Tests | 30+ JVM test files under `android/app/src/test` covering Skydive signaling/commands/agent/prompts, Shizuku text/primitives/control, virtual display lease, watch, TV, settings, notifications, auth; uses MockWebServer and `tls` |

The manifest also sees `tools:overrideLibrary="rikka.shizuku.api"`, a `ShizukuProvider`, and `android:usesCleartextTraffic="false"` with a network security config.

## 2. Architecture and Tech Stack

### 2.1 App layers (`android/app/src/main/java/io/github/colonelpanic8/freefall`)

- **`FreefallApplication` / `MainActivity` / `FreefallController`**: application shell and controller. `FreefallController` is the central state machine for sign-in, Shizuku/Portal route selection, session start/stop, foreground service, wake-lock, network checks, notification snapshots, TV setup, and watch mic. It exposes StateFlows and uses structured coroutines.
- **`skydive/`** — protocol and session core:
  - `SkydiveSignaling` — HTTP signaling to `https://chatgpt.com/realtime/sd` with bearer auth (Responses/WebRTC offer). `SkydivePrompts` holds system prompts.
  - `SkydiveSession`, `SkydivePeer`, `AndroidSkydiveSession` — WebRTC peer setup, data-channel command loop, screen/audio tracks, session lifecycle.
  - `SkydiveAgent` — the agent runtime: session phases (`CONNECTING`, `LISTENING`, `ACTING`, `THINKING`, `NEW_CONVERSATION`, `TURN_ENDED`, `SERVICE_ERROR`), typed refusals (`SCREEN_CONTROL_PAUSED`, `SCREEN_CHANGED_LOOK_AGAIN`, `NEW_USER_MESSAGE_PENDING`, `SAFETY_CHECK_PENDING`, `EARLIER_COMMAND_FAILED`, `UNSUPPORTED_ACTION`), corrections channel, revision counter, interrupt/replace conversation, effect counting, step progress.
  - `SkydiveCommands` — decodes desktop Skydive commands in transmitted video pixels into Android `ScreenCommand`: `Draw`, `Input(PortalCommand)`, `Wait`, `Move`, `Finished`, `Hangup`, `Inspect`; tracks pointer, drag start, held modifiers, unplaced state after size change.
  - `SkydiveInk` / `SkydiveInk.kt` — ink/stroke decoding for drawings.
  - `ScreenFrame`, `ScreenDetail`, `ScreenStartup`, `StartupBudget`, `MediaClock`, `StartupNetwork`.
  - `ScreenWebRtcFactory` — lazily creates WebRTC `PeerConnectionFactory` for screen-only sessions (48 kHz, muted) and watch-microphone sessions; uses `ScreenEncoderFactory` (`org/webrtc/ScreenEncoderFactory.kt`, custom) and `JavaAudioDeviceModule`.
  - `overlay/SkydiveInkOverlay.kt` (745 lines) — click-through overlay (`FLAG_NOT_FOCUSABLE`, touch-through) that draws Skydive's ink and cursor.
  - `overlay/FreefallHudOverlay.kt` (1,503 lines) — floating HUD/control bar with minimal/expanded modes, drag-to-edge, tap-to-read latest reply, End/Interrupt, portrait/landscape positions, sharing indicator, drawing/tap toggles.
  - `FreefallTts.kt`, `SpeechPlayback.kt`, `MicrophoneLevel.kt` — TTS with `AudioFocusLease`, `UtteranceProgressListener`, generation IDs, echo tail delay, and auto-stop timeout.
- **`assistant/`** — Android digital assistant integration:
  - `FreefallVoiceInteractionService`, `FreefallVoiceInteractionSession(Service)`, `AssistantActivity` (`ACTION_ASSIST`/`VOICE_ASSIST`), headset alias (`BLUETOOTH_PRIVILEGED`), `AssistantCues`, `HeadsetRequest`.
  - `FreefallRecognitionService` is a minimal stub required by the system schema; it returns an error (recognition happens over the session audio stream, not via this service).
- **`control/`** — screen control without Accessibility:
  - `ShizukuControlHost` (834 lines) binds Freefall's user service running in the `com.android.shell` UID (2000) via Shizuku. `ShizukuControlUserService` is the service side. `ShizukuPrimitives` injects touches/keys. `ShizukuVirtualDisplay` owns a headless `VirtualDisplay` under the shell UID. `ShizukuText`/`ShizukuControlUserService` handle text entry and key events.
  - `PortalClient`, `PortalCommand`, `PortalIdentity` — fallback local transport to the `com.mobilerun.portal` app (Portal), selectable as "Portal first".
  - `VirtualDisplayLease`, `VirtualAppsActivity`, `ScreenControlStatus`.
- **`notifications/`** — `FreefallNotificationListener` (opt-in NotificationListenerService) and `VirtualNotificationsActivity`; notification summaries (up to 10 recent) can be included in a session prompt, and opening the notification list shows contents to Skydive.
- **`auth/`** — `ChatGptLogin`, `ChatGptSignIn`, `ChatGptAccountStore`, `SecretStore`, `HttpCall`, `JsonExt`: ChatGPT device-code login, token storage, authorize requests with `chatgpt-account-id` and `originator`, HTTP helpers with bounded JSON parsing.
- **`tv/`** — `LgTvDiscovery`, `LgTvSetup`, `LgTv`, `LgTvControl`, `SsapClient` (webOS second-screen protocol): control an LG webOS TV on the local network instead of the phone; live preview, tap/scroll/nav, replies on TV; no Shizuku or overlay needed.
- **`watch/`** — `WatchLink`, `WatchListenerService`, `WatchCompanion`, `WatchSessions`, `WatchMicrophone`: Wear OS companion. The watch supplies the microphone; the phone runs the session even while locked; replies on the watch.
- **`data/`** — `FreefallSettings`, `AppLog`.
- **`ui/`** — `FreefallApp`, `SettingsSheet`, `TvControls`, `Dictation`, `LogPage`, `FreefallBrand`, `FreefallTheme`.
- **`android/wear/`** — Wear OS app (`WatchApplication`, `MainActivity`, `AskComplicationService`, `Dial`, `Microphone`, `PhoneClient`, `ReplyNotifications`, `Speech`, `ScreenActivity`).
- **`android/watch-link/`** — shared watch wire protocol (`WatchLink` constant/data model).
- **`service/`** — `FreefallService` foreground service (`specialUse|shortService|microphone`) for live sessions/overlay annotations/phone input, persists while user switches apps; `ForegroundServiceGate`.
- **`FreefallController`** ties it together: sign-in state, Shizuku/Portal probing, `ShizukuRouteTracker`, wake lock (`PowerManager`), keyguard state, connectivity capabilities, permission checks, session job lifecycle.

## 3. Screen Reading and UI Automation

Freefall deliberately **does not use an AccessibilityService**. This avoids Play accessibility policy and OEM accessibility restrictions, at the cost of requiring Shizuku (wireless debugging/root) or Portal.

### 3.1 Shizuku route (primary)

- **`ShizukuControlHost`**:
  - Requests/checks Shizuku permission, binds a user service in the `com.android.shell` process (UID 2000) through `Shizuku.bindUserService`.
  - Owns a coroutine dispatcher on a dedicated thread for Shizuku calls, uses mutexes and timeouts, tracks route status (`ScreenControlStatus`, `ShizukuRouteTracker`).
  - Handles `ShizukuUnavailableException`, server restart, binder death, and a helper restart path; tracks whether a gesture was already dispatched (`dispatched`) and can repair/retry service binding.
- **Input injection (`ShizukuPrimitives`)**:
  - Uses `UiAutomation` / `InputManager` inside the shell UID to inject `MotionEvent` and `KeyEvent` directly into the input pipeline.
  - Fixed primitives: tap (50 ms), drag, swipe, pinch (16 ms frame steps, 32 ms settle), key events (ENTER, MOVE_END, DEL, TAB, DPAD arrows), global actions limited to a small allowlist (codes 1, 2, 4, 8 = Back/Home/Recents/Notifications).
  - Text insertion via key events / `ShizukuText` rather than a clipboard-only hack.
- **Virtual display (`ShizukuVirtualDisplay`)**:
  - Creates a headless offscreen `VirtualDisplay` owned by `com.android.shell` (UID 2000) via a `ContextWrapper` with `AttributionSource`.
  - Captures frames through `ImageReader`, routes input directly to that display's `displayId` via `InputManagerGlobal` reflection.
  - Supports background sessions on a separate display while chat stays on the main screen; `VirtualAppsActivity` provides an app grid on that display.
  - Requires Android 13+ (API 33) and Shizuku; has a `VirtualDisplayLease` and careful lifecycle/cleanup.
- **Screen capture**:
  - `ScreenFrame` wraps JPEG bytes with capture time; `ScreenWebRtcFactory` feeds frames into WebRTC video tracks (`ScreenEncoderFactory`).
  - Shizuku can capture the real display or the virtual display on behalf of the app without per-session MediaProjection consent (screen control runs under shell permission).
- **Reality of screen action**:
  - Skydive sees a continually streamed video frame of the screen (pixels), not an accessibility tree. Freefall translates Skydive's coordinate-based commands from video pixels into device coordinates and injects touches/keys.
  - `ScreenStartup`/`StartupBudget` stops startup after 20 seconds if required services/network stay unavailable; `ForegroundServiceGate` handles foreground-service start rules.

### 3.2 Portal fallback

- `PortalClient` talks to the `com.mobilerun.portal` app on the phone (HTTP on loopback/device port with an identity). It offers an alternative `ScreenTransport` for commands/screenshots when Shizuku is unavailable or when "Portal first" is chosen.
- The README notes MediaTek/ColorOS Shizuku crash issues and recommends Portal + latest Shizuku as fallback.

### 3.3 LG TV and Wear

- **LG webOS TV**: `LgTvDiscovery` (SSDP/mDNS), `LgTvSetup` (pairing prompt), `SsapClient` (SSAP protocol over WebSocket), `LgTvControl` (pointer/remote commands, preview frames). The session keeps running while the phone is locked; replies can appear on TV; drawings are not shown on TV; no Shizuku/overlay permission needed. Android 17+ asks for `ACCESS_LOCAL_NETWORK`.
- **Wear OS**: watch app collects voice and sends to phone; phone runs session and returns replies/steps; optional speaker playback on watch and screen view via phone button.

## 4. Voice and LLM/AI Handling

### 4.1 Model: fixed to OpenAI Skydive

- **No local LLM, no pluggable providers.** The README says explicitly: backend is fixed to Skydive and cannot point at standard OpenAI API keys or third-party/OpenAI-compatible providers such as Ollama or OpenRouter.
- **Auth**: ChatGPT device-code login (`ChatGptLogin`). `SubscriptionAccess` attaches bearer token, `originator: freefall`, and `chatgpt-account-id`. `ChatGptAccountStore` saves account/installation ID hashes; tokens are kept in `SecretStore` (encrypted at rest, likely Android Keystore-backed; per manifest `allowBackup=true` but data extraction rules apply).
- **Signaling**: `SkydiveSignaling` posts a WebRTC offer to `https://chatgpt.com/realtime/sd` with a session descriptor (platform `android`, command extensions `hangup`, drawing `ink`/`annotations.clear`, reasoning effort, timing flags, custom instructions, replies mode, virtual-display flag, TV flag, notification summary). It uses `SkydiveEvents/1` user agent, no redirects, short timeouts, bounded JSON, and retry classification. It checks subscription/usage before/after.
- **Transport**: WebRTC data channel carries Skydive commands/events; media tracks carry screen video (always in session) and microphone audio (when listening). `ScreenWebRtcFactory` uses a custom `ScreenEncoderFactory`, I420 frames, video capture from ImageReader/VirtualDisplay, and `JavaAudioDeviceModule` for phone mic. `SkydivePeer`/`SkydiveSession` manage peer connection state, ICE, data channel, audio/video sinks.
- **Reasoning and prompt**: `SkydivePrompts` defines prompts for overlay/live/watch/in-app replies; custom instructions are user settings sent each session; reasoning effort is fixed at a low level.
- **Live behavior**: continuous session; user can speak/type follow-ups; `Turn ended` keeps sharing active; `Interrupt` starts a fresh conversation; `End` closes it. There is no local fallback for AI; without network/account/subscription it cannot work.

### 4.2 Speech I/O

- **Input**:
  - Phone microphone captured as WebRTC audio track (VOICE_RECOGNITION source) when listening; mic stays muted for screen-only sessions.
  - Wear OS watch supplies the microphone (`WatchMicrophone`) when paired / Assistant route; phone need not open its own mic.
  - Android Digital Assistant role: `FreefallVoiceInteractionService` + `FreefallVoiceInteractionSession`, `AssistantActivity` for `ACTION_ASSIST`/`VOICE_ASSIST`, headset alias; `AssistantCues` plays rising/falling chimes for listen/end.
  - No local speech recognizer: recognition happens by Skydive on the audio stream; `FreefallRecognitionService` is only a schema stub.
  - Hands-free mode needs Android 13+ and Shizuku; uses a virtual display with the user's signed-in apps.
- **Output**:
  - Replies appear as HUD overlay text, ink/annotations on a click-through overlay, optional TTS playback (`FreefallTts`), and on TV/watch where supported.
  - `SpeechPlayback` tracks the active utterance ID, echoes, timeout (5 s + 150 ms/char, capped 120 s), and releases audio focus with `AudioFocusLease`; TTS changes run on the main dispatcher; echo tail prevents the mic from hearing the assistant.
  - `FreefallTts` uses Android `TextToSpeech` with AudioFocus; no custom Amharic voice.
  - `FreefallHudOverlay` handles minimal controls, draw/tap visibility, share indicator, and End/Interrupt; overlay permission is required.

### 4.3 Session rules and safety

- `SkydiveAgent` refuses commands when:
  - Freefall UI is open (`SCREEN_CONTROL_PAUSED`),
  - the screen changed after Skydive chose a point (`SCREEN_CHANGED_LOOK_AGAIN`),
  - a new user message hasn't been delivered yet,
  - a safety check is still pending,
  - an earlier command failed,
  - action is unsupported.
- It tracks revisions so late commands from an old screen are rejected, counts effects, collects steps (with number/kind/detail/status/duration/backend), shows them in the HUD, and keeps `refusals` counts for the model.
- `VirtualDisplayLease` and `ForegroundServiceGate` enforce clean lifecycle; `ScreenStartup`/`StartupBudget` cap startup at 20 seconds.
- Sensitive windows: README warns live sessions stream screen video and can interact with signed-in apps; close sensitive windows before connecting. Shizuku shell bypasses normal accessibility restrictions, so safety relies on the model's prompts, the agent's refusals, and user control (End/Interrupt, pause when Freefall UI is open), not on per-field masking.
- App-level protections: `ForegroundServiceGate`, `HeadsetRequest` permission/role checks, `AssistantCues`, `FreefallHudOverlay` explicit sharing indicator, debug logs/viewer (`LogPage`, `AppLog`).

### 4.4 Sign-in and account handling

- `ChatGptLogin` implements device-code OAuth flow with `CLIENT_ID`, issuer `https://auth.openai.com`, polling with intervals, `authorization_code`/PKCE, bounded response parsing.
- `ChatGptAccountStore` stores account metadata/installation ID; `SubscriptionAccess` checks access and usage; the session fails with specific errors for plan/subscription problems.
- `SecretStore` stores tokens securely; `HttpCall`/`JsonExt` provide bounded HTTP/JSON helpers with `JsonObject` and limits.

## 5. Strengths

- **Deep, production-quality systems Android.** Real WebRTC streaming, Shizuku user-service binding with restart/recovery, virtual displays owned by shell, Wear OS companion, LG TV second-screen, Android Digital Assistant role, foreground service gating, keyguard/locked-phone handling, wake locks, notification listener.
- **Highest-fidelity "Skydive-like" experience** of the four: continuous live screen + voice, free-form ink/drawings on a click-through overlay, live cursor, follow-ups in the same session, interrupt/hangup, HUD controls, virtual/background sessions, watch/TV surfaces.
- **Robust protocol handling**: strict JSON, bounded parsing, offer freshness, revision checks, refusals for stale screens, startup budget, explicit error banners, no silent provider switching.
- **Voice pipeline polish**: AudioFocus lease, TTS generation/timeout/echo tail, rising/falling cues, headset alias, watch mic, multi-surface replies.
- **Engineering quality**: ktlint, lint `warningsAsErrors`, 30+ unit tests focused on risky parts (signaling, Shizuku text, control host, portal, virtual display lease, watch, TV, settings), strict signing config, F-Droid/Obtainium distribution and detailed setup runbook.
- **Clear scope and honesty**: README/protocol docs openly state the unofficial protocol, account/subscription requirement, video streaming privacy warning, and OEM caveats.

## 6. Limitations and Risks

- **Fixed, unofficial backend.** Only OpenAI Skydive; no offline/local model, no OpenAI API key, no third-party providers. Requires a signed-in Codex/ChatGPT account with Skydive access and consumes usage. Not viable for offline-first Ethiopian users without connectivity/accounts.
- **Heavy privacy exposure by design.** Streams screen video and microphone audio to OpenAI. Close sensitive windows; no on-device privacy filtering comparable to Tara's `Shield` or Freedive's masked frames. Freefall relies on the model and user discipline.
- **Shizuku dependency and OEM crashes.** Shizuku setup is technical (wireless debugging/ADB or root); known MediaTek/ColorOS crash bug; requires restart after reboot; Portal fallback exists but adds another app dependency.
- **No Amharic/Ethiopic support.** Speech recognition by Skydive (likely English-focused); prompts, UI, and TTS are English; no Ge'ez normalization or Ethiopian banking/payment awareness.
- **Data and battery cost.** Continuous WebRTC video streaming is expensive on Ethiopian mobile data and low-end phones; startup requires network; virtual display requires Android 13+ and compatible hardware.
- **Not Play-friendly.** Shizuku, direct APK, F-Droid/Obtainium distribution; F-Droid/Play Protect caveats; no R8 minification due to WebRTC JNI.
- **Large, complex codebase.** 18.5k lines in app alone; 1,503-line overlay; tight coupling to WebRTC and platform reflection; steep learning curve.
- **Gated features and hardware assumptions.** Virtual display/background mode, Wear OS, LG TV, and locked-phone use are niche; `REQUEST_INSTALL_PACKAGES`/role requirements and permissions are many.
- **No local screenshot/accessibility fallback.** If Shizuku/Portal are unavailable, screen sessions cannot run; non-Shizuku users cannot use control at all.

## 7. Notable Kotlin Patterns

1. **Coroutine `Channel` + `select` for corrections and session commands** (`SkydiveAgent`: `Channel<Correction>`, `select` over exchange/commands, `withTimeoutOrNull`, `Deferred`) — clean cancellation and mid-flight steering.
2. **Bounded serialization parsing** with `kotlinx.serialization` (`buildJsonObject`, `jsonObject`, `jsonPrimitive`, `longOrNull`) and strict validation helpers (`obj`, `str`, `doubleOrNull`) instead of reflective parsers.
3. **Sealed screen command and refusal types** (`ScreenCommand`, `Refusal`) with explicit error codes; commands rejected one at a time without killing the session.
4. **Suspend wrappers around binder/callback APIs** (`suspendCancellableCoroutine` + `resumeWithException`, dedicated dispatcher, mutex, timeouts) in `ShizukuControlHost` — makes remote shell calls look like ordinary suspending functions.
5. **State machine phases** (`SessionPhase`, `SessionOutcome`, `SessionResult`, `SessionProgress`) exposed to UI via `StateFlow`.
6. **Resource leases** (`AudioFocusLease`, `VirtualDisplayLease`, `ForegroundServiceGate`) — acquire/release with `held` flag, prevent duplicate grants and leaks.
7. **Custom WebRTC factory and frame types** (`ScreenWebRtcFactory`, `ScreenFrame`, `ScreenEncoderFactory`) with lazy initialization and separate factories for watch vs phone.
8. **Echo-safe TTS** (`SpeechPlayback` generation token, `activeId`, timeout and `release` on 250 ms echo tail).
9. **Pure, testable protocol decoders**: `SkydiveCommands` separated from transport, `FakeTv` in tests, `ShizukuText` unit tests, signaling tests with MockWebServer.
10. **Strict lint/format gate** (`ktlint`, `warningsAsErrors`, `checkDependencies`) and environment-driven versioning/signing.

## 8. Relevance to Negarit AI

- **Do not** make Negarit a fixed Skydive client or stream video to a single cloud backend. That breaks offline-first, privacy, and data-cost requirements for Ethiopia.
- **Do adopt**:
  - **Typed refusal/revision discipline**: reject a stale action if the screen changed, if a newer user message is pending, or if an earlier command failed. This is a strong safety pattern for a future Negarit agent.
  - **Resource leases** (`AudioFocusLease`, foreground-service gating) around TTS, mic, overlay, and capture; clean release on kill/timeout.
  - **Echo-safe TTS pipeline** (utterance ID, timeout, echo tail) combined with Negarit's existing `AudioFocus` and `UtteranceProgressListener`.
  - **Protocol decoders separated from transport** and pure JVM tests (`SkydiveCommands`, `ShizukuText`) — use the same separation for a Negarit screen command decoder and action validator.
  - **HUD/overlay ergonomics**: minimal vs expanded states, drag-to-edge, explicit sharing indicator, tap-to-read reply, End/Interrupt — useful ideas for Negarit's floating bubble and overlay.
  - **Refusal notifications**: when an action is blocked, tell the user why ("screen changed", "Freefall open") instead of failing silently.
- **Treat Shizuku and screen-video streaming as optional power-user modes**, not defaults. Prefer Accessibility tree + local processing for the base experience.
- **Voice interaction role / assistant integration** (Android ASSIST, headset button, watch mic) is a good long-term idea for hands-free use, but requires permissions and testing across OEMs.
- **Do not copy** the Skydive protocol, WebRTC stack, or ChatGPT auth; they are tied to a service Negarit should not depend on.
