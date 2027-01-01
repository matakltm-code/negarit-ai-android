# Freedive — Deep Analysis

Repository: `LarryWg/freedive` (directory `reference-projects/freedive`). Freedive is an open-source Android companion ("Pip") that answers questions, draws ink over apps, and, in its Control flavor, operates apps by voice or text with step-by-step preview, review, and Stop.

## 1. Snapshot and Build

| Item | Value |
| --- | --- |
| Package | `dev.freedive` (flavors add `.assistant`, `.control`) |
| Flavors | `typed` (chat), `assistant` (Android 12+, voice interaction service), `control` (Android 12+, on-screen agent) |
| SDK | `minSdk 26` (`assistant`/`control` minSdk 31), `compileSdk`/`targetSdk` 36 |
| Build | AGP 8.10.1, Kotlin 2.1.20, JDK 17, Gradle Kotlin DSL |
| UI | Classic Android Views/XML layouts + custom views (no Compose) |
| Libraries (control) | OkHttp 5.3.2, `io.github.webrtc-sdk:android:150.7871.10`, ML Kit `genai-prompt:1.0.0`, ML Kit `text-recognition:16.0.1` |
| Tests | ~84 JVM/Robolectric test files and ~74 instrumented test files; `src/test`, `src/testAssistant`, `src/testControl` |

The Gradle file uses product flavors and source sets (`src/assistant`, `src/control`) to ship three APKs from one codebase. `bundle.language.enableSplit = false` keeps both UI languages (English and Simplified Chinese) in every bundle.

## 2. Architecture and Tech Stack

- **`src/main/kotlin/dev/freedive`**: shared core UI and logic, including `MainActivity`, `Session`, `LocalVoice`, `Commands`, `HomeScreen`, `Calculations`, `Conversions`, `WorldClock`, `WebSearch`, `Suggestions`, `PersonalPhrases`, `EditorActions`, `GuideInk`, `QuickAccess`.
- **`src/assistant/kotlin`**: voice interaction surface (`CommandPill`, `VoicePill`, `GuidePanel`, `DestinationReview`, `PipButton`, `PipCursor`, `ScreenArtwork`).
- **`src/control/kotlin`**: the full screen agent. Important files:
  - `ControlService.kt` — AccessibilityService that owns overlays, window inspection, and gesture execution.
  - `ControlTree.kt`, `ScreenGroup.kt`, `Others` — screen extraction and grouping into targets.
  - `Agent*.kt` — action model, screen snapshot, run loop, geometry, gestures, vision, journal, objectives, progress, targeting.
  - `PlannerClient.kt`, `ModelTransport.kt`, `ModelCapabilities.kt`, `ModelSettings.kt`, `PlannerJson.kt` — model providers and strict JSON action parsing.
  - `Live*.kt`, `RealtimeChannel.kt`, `GeminiLive.kt`, `GeminiCaptions.kt` — live voice/video sessions.
  - `PipInkOverlay.kt`, `PipInkView.kt`, `InkDrawing.kt`, `AnswerOverlay.kt`, `AgentStrip.kt`, `PipBar.kt` — overlays and drawing.
  - `BlockedApps.kt`, `ControlCommands.kt`, `ControlPlan.kt`, `ControlRunner.kt` — safety blocks and plan execution.
- **`org/webrtc/PipAvc.kt`** — WebRTC AVC integration.
- Plain Android Views and XML, with no DI framework; services connect through static references (`ControlService.connected`).

## 3. Screen Reading and UI Automation

Freedive uses **AccessibilityService** as the backbone. It does **not** use Shizuku, root, or an accessibility-free portal.

- **`ControlService : AccessibilityService`** (`src/control/.../ControlService.kt`):
  - Reads `rootInActiveWindow` and `AccessibilityWindowInfo` trees; builds a compact list of interactive targets (`ControlTree`).
  - Draws overlays through `WindowManager` while attached to the accessibility service.
  - Uses `dispatchGesture` (`GestureDescription`/`Path`) for tap, hold, swipe, drag, pinch/zoom, and scroll (`AgentGesture.kt`).
  - Uses `performGlobalAction` for Home/Back/Recents/Notifications/Quick Settings (`SystemNavigation.kt`).
  - Uses Android's input method / editor APIs for text (`EditorInput.kt`, `KeypadInput.kt`).
  - Interacts only with accessibility nodes and window bounds, not raw screen coordinates when possible.
- **Screenshot perception**:
  - `AgentVision.kt` uses `AccessibilityService.takeScreenshot` (Android 14+/API 34+ path) for still frames, validates frame freshness (max 600 ms, capture interval 350 ms), masks sensitive content, and enforces size limits (~656 KB).
  - `LivePeer.kt` uses `MediaProjection` + `ScreenCapturerAndroid` to send live video/audio through WebRTC. This is gated by a `FOREGROUND_SERVICE_MEDIA_PROJECTION` foreground service (`LiveCallService`).
  - ML Kit text recognition is used where structured nodes are missing.
- **Safety and targeting**:
  - `BlockedApps.kt` maintains a list of blocked packages; sensitive/blocked windows cannot be read or acted on.
  - `AgentGesture.kt` refuses gestures on sensitive targets (`editor`, `checkable`, risky labels such as pay/delete/confirm), refuses drag/swipe when controls require a person, and rechecks the target's bounds and identity after animation settle time.
  - Each action is previewed. The model proposes one typed action against one observation. `AgentAction` is a closed sealed hierarchy: `Open`, `AppSearch`, `Tap(id)`, `Hold`, `Swipe`, `Drag`, `Point`, `Type`, `Scroll`, `Draw`, `Answer`, `Draft`, `Done`, `Navigate`, `Wait`, `Inspect`, `Group`, `Blocked`.
  - `BlockReason` distinguishes missing target, keyboard blocking, loading timeout, ambiguity, unavailable app, sensitive, uncertain, unsupported.
  - `AgentTurn` limits: reply 16 KB, turn limit 20, history limit 10, label planner max 40 labels.
  - `AGENTS.md` states the design rules: data on phone by default, screen text is data not instructions, preview one action, recheck the target, stop on ambiguity or focus loss, verify results.
- **Drawing mode**:
  - `AgentAction.Draw(InkDrawing, canvas, append)` draws real strokes on an overlay (`PipInkOverlay`), can also dispatch real input strokes into the current app's canvas, and builds line by line.
  - `InkLine`/`InkStream` stream partial drawings from model output before the model finishes.
- **Second display / background**:
  - Pip workspace supports a simulated Android secondary display (Android 16+) where chat stays on the main screen while an app runs on another display. `docs/ANDROID.md` and `docs/pip-workspace.md` describe this.

## 4. Voice and LLM/AI Handling

### 4.1 Model providers

`ModelProvider` in `PlannerClient.kt` supports:

| Provider | Endpoint | Notes |
| --- | --- | --- |
| `PHONE` | Gemini Nano via ML Kit `genai-prompt` | On-device; availability depends on device; prompt shorter; text controls; download only after user tap |
| `CHATGPT` | `https://api.openai.com/v1` with account sign-in | Uses Responses API, asks for plan access, `store=false`, tokens in memory |
| `OPENAI` | `https://api.openai.com/v1` | API key |
| `ANTHROPIC` | `https://api.anthropic.com/v1` | SSE streaming |
| `GEMINI` | `https://generativelanguage.googleapis.com/v1beta/openai` | Optional Gemini Live captions |
| `OPENROUTER`, `DEEPSEEK` | compatible endpoints | Key required |
| `OLLAMA`, `LM_STUDIO` | `http://127.0.0.1:11434/v1`, `http://127.0.0.1:1234/v1` | Local server on phone (`127.0.0.1`) or LAN; HTTP allowed only for loopback keyless |
| `CUSTOM` | user base URL ending in `/v1` | HTTPS required for remote |

Default is a phone question ("offline-ish" chat fits general answers via Gemini Nano when supported). For desktop demos the maintainers ran Qwen3.5-4B on a Mac, showing that a local computer server is an expected path.

### 4.2 Request/response contract

- `PlannerClient` uses streaming HTTP (`chat/completions` or `/responses`) with OkHttp and an `events` parser that handles SSE `data:` frames, complete JSON, proxy-wrapped chunks, and a size limit (256 KB per event, 64 KB reply).
- The model must return strict JSON for a single action. `AgentAction` has strict parsers (`JsonReader`) with limits and requires text to be trimmed and visible.
- Requests are one-shot bodies (`oneShot`) so OkHttp does not replay POSTs on 503.
- Timeouts: 30 s normal, 120 s for drawing.
- Model capabilities (image support, reasoning effort, Responses mode) are tracked per provider/model; unsupported fields are not sent. On-the-fly downgrade: if the catalog says a model does not support images, image frames are not included.
- `ModelTransport` reuses connections and an on-device `GenerativeModel` per selection; switching models cancels old calls.

### 4.3 Voice

- `LocalVoice.kt` uses Android `SpeechRecognizer`/`RecognizerIntent` with partial results. On Android 13+ it checks installed on-device speech packs without starting audio (`checkSpeechPacks`), so it prefers an on-device recognizer when present.
- The `control` flavor ships a `VoiceInteractionService` (`DiveService`) and `DiveSessions`, letting Freedive act as the system digital assistant.
- Plain requests wait for the final transcript. "Plan while listening" is optional: ChatGPT can prepare a reply/action from one stable partial, and a correction discards it.
- **Live mode** opens a WebRTC audio + screen session: it streams audio/video to the provider, can follow the screen during a task, and supports barge-in/interruption and captions. GPT-Live and Gemini Live are supported paths; Gemini Live only answers screen questions, not actions.
- Spoken replies: answers are shown as overlay text cards and optionally spoken; the codebase includes audio playback paths in `LiveConversation`/`LivePeer`/`PipRun`.
- No dedicated on-device Whisper/sherpa model; local recognition relies on Android on-device speech packs, and local LLM relies on Gemini Nano or a local server.

## 5. Strengths

- **Excellent action safety model.** One action per observation, typed action schema, target re-verification, previews, ambiguity stops, sensitive-control blocks, and explicit human takeover.
- **Strong provider abstraction.** One agent loop works with cloud APIs, local Ollama/LM Studio, Gemini Nano, and ChatGPT sign-in. Capabilities are negotiated rather than assumed.
- **True live multimodal support** via WebRTC for live audio/video, with careful consent and separate toggles for text, screenshots, screen video, and microphone.
- **Polished overlays and ink.** Click-through drawing preview, streaming partial ink, answer cards with repositioning, floating input bar, and a Stop control.
- **Solid engineering discipline.** Flood of unit and instrumented tests across flavors; strict JSON parsing; size limits; focus on timeouts and cancellation; extensive docs (`docs/ANDROID.md`, `control-commands.md`, `custom-models.md`, `control-languages.md`, `evaluation.md`).
- **Multilingual UI**: English and Simplified Chinese resources; `ControlLanguages.kt` handles request-language detection and UI localization.

## 6. Limitations and Risks

- **No built-in fully offline LLM path except Gemini Nano.** Without a supported Gemini Nano device or a local server, actions need cloud API keys or a network. This is a poor fit for offline-first users in Ethiopia.
- **No Amharic/Ethiopic support.** Speech recognition relies on installed Android language packs; overlay text and planner prompts are English/Chinese focused. No Ge'ez handling exists.
- **Accessibility approach is Play-policy sensitive.** The project itself notes that Control is a direct-install preview because Google Play restricts autonomous accessibility agents. Distribution is via GitHub releases.
- **Complexity.** Over 100 files in `src/control`, 74 instrumented tests requiring emulators, flavors, and extensive screens; copying the whole approach is heavy for a smaller team.
- **Continuous video streaming** (live mode) is expensive in data and battery — not suitable as a default for Ethiopian mobile data.
- **Early success reporting**: the README warns the beta can report success before the intended screen is reached; popups and changing layouts still interrupt.
- **Gemini Nano availability is device-bound**, and ML Kit GenAI Prompt API requires supported hardware and downloaded model.

## 7. Notable Kotlin Patterns

1. **Sealed action DSL** (`AgentAction`) with strict `JsonReader` parsing, limits (`AGENT_REPLY_LIMIT`, `AGENT_TURN_LIMIT`), and capability gating (`availableFromSettings`). Great model for Negarit's `ActionPlan` if it adds screen actions.
2. **Pure geometry and gesture functions** (`canAgentDrag`, `canAgentSwipe`, `windowMotionMs`) separated from the service so Robolectric/unit tests can verify safety rules without a device.
3. **Provider as enum + validated config** (`PlannerConfig.validatedBase()`) that rejects malformed endpoints, wrong provider URLs, bad tokens, and missing keys before any network call.
4. **Transport session object** (`ModelTransport : AutoCloseable`) that tracks active calls, reuses connections, and cancels on model switch/sign-out.
5. **Freshness checks on screen frames** (`MAX_FRAME_AGE_MS`, `stillMatches`): frames carry their source window and expire, so the agent never acts on stale coordinates.
6. **Streaming parsers for SSE and partial ink**, with bounded buffers and robust handling of chunk boundaries.
7. **Foreground/media safety**: `LiveCallService` with explicit `mediaProjection|microphone` types, `stopWithTask=true`, and clear Start/Stop semantics.

## 8. Relevance to Negarit AI

Useful ideas for Negarit:

- Adopt a **closed typed action set** with per-action validation, preconditions, and target re-verification before adding screen control.
- Add **frame freshness and window identity checks** if screenshots are introduced.
- Split **safe deterministic navigation** (open app, tap by visible label in a named app) from **model-driven exploration**, mirroring Freedive's "quick navigation vs classic planner vs review each step".
- Copy the **capability-negotiation pattern** for the model catalog and downloader (model supports images? JSON mode? context size? RAM tier?).
- Avoid live video streaming as default; use it only as an opt-in "live mode" when the user has data and enables it.
- Do not copy the whole View-based overlay/agent stack; take the patterns, not the code.
