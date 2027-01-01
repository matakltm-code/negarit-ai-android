# Tara — Deep Analysis

Repository: `akhileshchandaluri/Tara` (directory `reference-projects/Tara`). Tara is a free, open-source Android voice assistant "made in India" that opens apps, taps, types, scrolls, plays, and books. It stops at Pay, never types a password, and stays out of banking apps. Its README describes it as inspired by Skydive but built for Android from the start.

## 1. Snapshot and Build

| Item | Value |
| --- | --- |
| Modules | `:engine` (pure Kotlin), `:app` (Android app), `:playground` (fake apps for testing) |
| Namespace / application ID | `dev.tara.app` / `dev.tara.pocket` |
| SDK | `minSdk 28`, `targetSdk 35`, `compileSdk 35` |
| Build | Kotlin 2.x, Compose compiler, kotlinx.serialization, Android Gradle Plugin; JDK 17 |
| App libraries | ONNX Runtime (`ai.onnxruntime`), Compose UI/foundation/animation, activity-compose, lifecycle, core-ktx, shapes, profileinstaller, coroutines, serialization, OkHttp |
| Engine dependencies | Only coroutines core + serialization JSON (pure JVM Kotlin) |
| Tests | 71 test files across `engine` and `app`; README claims 320+ engine tests with no phone or key |
| Code size | `engine`: 73 Kotlin files; core app files up to 1,323 lines (`Worker.kt`), `Hands.kt` 1,186 lines, `Ears.kt` 584 lines |

The build includes a custom Gradle `FetchEar` task that downloads a pinned Kroko ASR ONNX model (70 MB) once and packs pieces into assets. Model binaries are not in the repo.

## 2. Architecture and Tech Stack

Tara is split into a pure-Kotlin **engine** and an Android **app**, which is a strong testability choice.

### 2.1 `:engine` (`engine/src/main/kotlin/dev/tara/engine`)

Pure Kotlin, no Android imports. Examples:

- `Sense.kt` — small neural sentence model that maps text to typed `Clause(Kind, sure, words, slots, other, rival)`. `Kind` is a large enum of wishes (torch, call, message, open, scroll, tap, type, pay, login, translate, etc.). `Sort` is slot kinds (APP, WHO, TEXT, THING, PLACE, WHEN, LIKE, NUM, LANG).
- `Words.kt`, `Spell.kt`, `Turn.kt`, `Slips.kt`, `Mend.kt`, `Listen`-related files — text normalization, Devanagari→Latin mapping, Hinglish handling, name matching by sound, end-of-speech heuristics, correction learning ("no, I said Bhavana"), re-segmentation of repeated words.
- `Wire.kt`, `Talk`-support types — model-agnostic streaming event types, error taxonomy (`Snag`, `Trouble`, `Piece`).
- `Shield.kt` — redacts secrets before anything leaves the phone and swaps phone numbers/emails for aliases (restored on the phone).
- `Guard.kt`, `Pilot.kt`, `Here.kt`, `Atlas.kt` — safety guard, cloud-pilot limits, context/geography knowledge.
- `Sketch.kt` — SVG parser to stroke points for model-drawn images.
- `play/` — specialized eyes (`ChessEye`, `SeatEye`, `TickEye`, `Grid`, `Pixels`) for games, seat maps, and grids.
- `Words/` — large name, place, dish, film, brand dictionaries for India.

### 2.2 `:app` (`app/src/main/kotlin/dev/tara/app`)

- `Tara.kt` — application/service locator.
- `MainActivity.kt`, `AskActivity.kt` (system ASSIST/VOICE_COMMAND panel), `PickActivity`, `SnapActivity` (camera), `ui/` — Compose screens with playful naming (`Home`, `Desk`, `Settings`, `Connect`, `Allow`, `Practice`, `Diary`, `Rooms`, `Stage`, `Easel`, `Sky`, `Print`).
- `data/` — `Store`, `Models`, `Vault`, `Maker`, `News`.
- `phone/` — Android capabilities:
  - **`Hands.kt`** (1,186 lines): AccessibilityService. Reads nodes, builds engine `Scene` with real Android node handles aligned by index, dispatches gestures, performs node actions, manages windows, keyboard, trails, and blocked screens.
  - **`Eyes.kt`**: screenshots through the AccessibilityService, plus pixel data; never stores pictures.
  - **`Glasses.kt`**: on-device OCR with ONNX Runtime using PaddleOCR English detection/recognition models (`lines.onnx`, `letters.onnx`, `letters.txt`).
  - **`Gaze.kt`**: in-memory rolling screen history ("what was on screen a minute ago"), "this" reference resolution, watch-for-content rules, skips private screens and is cleared on pause.
  - **`Ears.kt`** (584 lines): audio capture, Android `SpeechRecognizer` plus own ONNX streaming ASR, echo cancellation using Android's 20-band audio spectrum (`OwnSound`) while media plays, speech gate, correction handling.
  - **`Inner.kt`**: ONNX Runtime streaming Kroko ASR (Zipformer) with incremental memory tensors; own ear works offline.
  - `Notices.kt`: NotificationListenerService.
  - `Awake.kt`: microphone foreground service.
  - `Door.kt`, `Phone.kt`, `Errands.kt`, `Apps.kt`, `Clockwork.kt`, `Album.kt`, `Letters.kt`, `Papers.kt`, `People.kt`, `Playing.kt`, `Post.kt`, `Recorder.kt`, `Shots.kt`, `Sentry.kt`, `Unpacked.kt`, `Updater.kt`, `Voice.kt`, `Web.kt`, `Widget.kt`, `Buddy.kt`, `Charter.kt`, `Gaze.kt`.
- `agent/` — cloud and orchestration: `Agent.kt`, `Worker.kt` (1,323 lines), `Talk.kt` (model HTTP), `Herald.kt`, `Player.kt`, `Sight.kt`, `Boards.kt`.
- `run/Runner.kt` — step loop with checks.
- `ui/` — Compose UI using custom shapes, animations, fonts (Roboto Flex subset), and AMOLED/dark-light design.

There is **no DI framework**; `Tara` acts as a service locator. There is **no Shizuku** (only mentioned in marketing docs).

## 3. Screen Reading and UI Automation

### 3.1 Accessibility service (`Hands.kt`)

- Service declared in `AndroidManifest.xml` as `dev.tara.app.phone.Hands`, permission `BIND_ACCESSIBILITY_SERVICE`, metadata XML `@xml/hands`.
- Builds a `Scene` from the accessibility tree: app package, nodes with role, label, bounds, scroll/editable/password flags, window size, keyboard state. Keeps a parallel list of real `AccessibilityNodeInfo` handles so a node index maps 1:1 to the real Android node (`Look.real(node)`).
- Executes:
  - Node actions (`performAction`): click, long-click, set text, scroll.
  - Gestures (`dispatchGesture`): tap, double-tap, drag, swipe, pinch/zoom, long press, "flick" sideway on notifications/rows, scroll-to-find.
  - Global actions: Home, Back, Recents, notifications, quick settings, lock, power, screenshot, split screen.
  - Text entry: set text or key events; can keep drafts on "hide keyboard".
- Tracks screen change (`quiet` time since last event) and waits for UI to settle; checks result and reports "done" only when the screen shows it.
- Maintains an app trail for "go back to where I was".
- `Guard.kt` + `Hands.kt` block banking/payment/password screens and password fields.
- Explicit rules from README "What she never does": no Pay/Place order/Subscribe/Transfer (prepares everything, leaves button to user), no typing on password/OTP/card pages, no banking/payment/password apps, no sending without showing and asking, never treats screen text as instructions.

### 3.2 Seeing beyond the tree

- **`Eyes.kt`** captures screenshots on demand for screens the tree does not describe (games, drawings, maps, videos). It turns the bitmap into pixels, does not persist images.
- **`Glasses.kt`** runs local ONNX OCR (English PaddleOCR) on the phone for canvas/Flutter/WebView screens with no labels. It returns `Painted` lines with screen positions.
- **`play/`** has specialized vision modules for chess boards, grids, seat maps, ticks/checkmarks, rows. The BookMyShow demo finds two adjacent free seats and verifies they are marked.
- **`Gaze.kt`** keeps in-memory rolling screen history for deictic references and watch rules; never writes it or sends it; skips private screens.

### 3.3 Learning and routines

- "She learns by heart": when the same words led to the same button twice, she stores the routine on-device and presses it without asking a model; Settings can forget it (`Charter.kt`, `Store.kt`, `Learn` in engine).
- Routines can trigger on screen content (`Trigger.Seen`), time, etc.
- "She begins before you've finished": after a few words the app already opens while the rest is still being spoken.

## 4. Voice and LLM/AI Handling

### 4.1 Speech input

- **Own ear**: `Inner.kt` + `Ears.kt` run a streaming Kroko ASR (Zipformer) ONNX model on-device via ONNX Runtime. Model fetched once by Gradle, packed into assets. `Mel.kt` produces log-mel frames; model emits token pieces; `Spell.kt` follows 8 readings at once with name boosting from screen/app/contact names and sound-alike matching; `Turn.kt` decides end-of-speech semantically; `Slips.kt` learns corrections; `Mend.kt` re-segments repeats. README measured 9.9% WER quiet / 17.2% noisy on synthetic Indian-accent data with all components.
- **Android recognizer** is also used, and the two "ears" cross-check what one is unsure about.
- **Echo removal**: while media plays, Android reports loudness in 20 pitch bands; `OwnSound` learns the speaker-to-mic profile and subtracts it, so Tara can hear "next song" over the video.
- **Speech gate**: waits for words, not a fixed clock; "remind me to..." gets time to think.

### 4.2 Language models

- **Tara's own tiny models on-device** (ONNX, trained by `tools/mind`):
  - `Sense`: sentence→wishes classifier with slots (pure Kotlin neural inference using `Lore`, `Net`, `Dense`).
  - Screen-finder model: picks the button matching a wish from the page.
  - Trained on synthetic sentences (`tools/mind/*.txt`), exported to small `.bin` files (sub-MB to ~1 MB). Pure Kotlin inference avoids runtime dependencies for these.
- **Optional cloud (FreeAI)**:
  - `Talk.kt` is the only network model client. Uses OkHttp with SSE streaming, retries/failover routes, model "forms" scoring which models work well on this phone, per-request timeouts (6 s connect, 35 s read, 15 s write), no redirects.
  - FreeAI is a free key service that forwards to free providers; it is not part of Tara. Users can also use another OpenAI-compatible service or a model on their own computer.
  - `Shield.kt` runs before anything leaves the phone: secrets (OTP, card, password, key, ID) are blacked out; phone numbers and emails become aliases like `[phone-1]` and are restored on the device when the answer returns.
  - README states: without a FreeAI key Tara still does most everyday things (messages, alarms, settings, selfies, film tickets, orders, scrolling, music, screen reading); FreeAI adds questions, writing, drawing, and long errands.
- **No on-device TTS.** There is no `TextToSpeech` usage in the app source. Replies are shown as text in the panel; voice output is not part of the current implementation.

### 4.3 Agent loop and safety

- `Runner.kt` runs steps; `Worker.kt` plans with routines, own models, or FreeAI; `Agent.kt` handles the cloud conversation (10-minute conversation continuation, secret mode that stops saving).
- `Guard.kt` enforces the "never" rules in plain code before every action: payment, password, banking, sending confirmation, prompt-injection checks (`Shield` also filters what models see).
- `Herald.kt` presents prompts and confirmations to the user.
- Cloud models never touch the phone directly: they emit short commands that pass the same guards and runners as typed requests.

## 5. Strengths

- **Best offline speech story among the four.** Bundled streaming ASR (ONNX), echo suppression over media, sound-based name matching, semantic end-of-speech, correction handling. It works without internet and without Google speech services.
- **Local intent/screen-classifier models in pure Kotlin.** Tiny footprint, no native runtime for NLU, fast, and fully testable on JVM.
- **Extremely strong phone automation.** Accessibility node actions + gestures + screenshots + local OCR + game-specific vision + keyboard handling + screen-settle checks + verify-before-done.
- **Privacy engineering.** `Shield` aliasing, never storing screenshots, in-memory screen history, explicit no-pay/no-bank/no-password rules, WhatsApp/Telegram/Bank blocking.
- **Learning and personalization.** Routine replay without a model, watch-for-content triggers, correction learning, and a "go back to where I was" trail.
- **Clean module split.** Pure `engine` has 320+ JVM tests; `:playground` provides fake apps for deterministic UI tests.
- **Excellent product documentation** and transparency about measured limits.

## 6. Limitations and Risks

- **Not Amharic / not Ethiopian.** Own ASR model is English (Indian accent); dictionaries and phonetic rules target Indian English/Hindi names and places. No Ge'ez text, homophones, or Ethiopian apps. Could not be reused directly for Negarit's speech, but the architecture is a template.
- **No TTS.** Text-only replies in the current code.
- **Cloud LLM is third-party (FreeAI)**; quality depends on free providers, and FreeAI's providers may train on requests (Tara warns users). Without a key, complex open-ended tasks are limited.
- **Very large and complex codebase.** `Worker.kt` 1,323 lines, `Hands.kt` 1,186 lines with custom naming; no DI framework; heavy use of custom models/scripts; steep learning curve.
- **Requires many permissions** (NFC, location, camera, calendar, contacts, write settings, install/update packages, accessibility, notification listener) to unlock all features; some are scary for privacy-sensitive users.
- **Cleartext allowed** in the manifest (`usesCleartextTraffic="true"`) for local model servers; a security tradeoff noted for review.
- **Auto-update** via `REQUEST_INSTALL_PACKAGES` and GitHub releases; not Play-policy friendly for an accessibility agent.
- **The README itself says** unproven on many real devices/voices; some flows (real Amazon/Flipkart prices, other phone makers, posting photos) still open.
- **Onboarding and UI** are English/Indian-market; no offline TTS makes hands-free use incomplete compared to its voice input.

## 7. Notable Kotlin Patterns

1. **Pure engine module with zero Android imports**, serializable models, 320+ JVM tests. This is the cleanest way to make NLU/planning logic testable.
2. **Indexed scene + parallel real-node list** (`Look(scene, real)`) so engine-level node IDs map to real `AccessibilityNodeInfo` without leaking Android types into the engine. Excellent separation for testable planning.
3. **Tiny pure-Kotlin neural inference** (`Lore`, `Net`, `Dense` in `Sense.kt`) for intent and screen models with no heavy runtime; cache with LRU for repeated sentences.
4. **Event-streaming HTTP client with error taxonomy** (`Snag`, `Trouble`, `Piece` in `Wire.kt`, `Talk.kt`) — one place for timeouts, retry-after, model quirks, and failover.
5. **Redaction middleware** (`Shield.hide` / `reveal`) with reversible aliases and permanent secret removal, applied at the network boundary.
6. **Domain-specific vision helpers** (`play/SeatEye`, `ChessEye`, `RowEye`, `TickEye`) — small, testable algorithms instead of one giant VLM call.
7. **Correction/learning loops** (`Slips`, `Mend`, routines) that improve on-device without cloud data.
8. **Measured WER harness** (`tools/ear/say.py`, `enc.py`, `says.txt`, `tools/mind`) with synthetic data and reproducible evaluations.

## 8. Relevance to Negarit AI

- The **pure engine + Android app** split is the most directly reusable idea: move `DeterministicPlanner`, `LiteRtPlanSchemaValidator`, time conversion, and future screen action planning into a pure module with JVM tests.
- The **indexed `Scene` model plus real handles** pattern is ideal for a future `NegaritAccessibilityService` and testable `AgentOrchestrator`.
- `Shield` aliasing is a strong privacy pattern for cloud assist: hide phone numbers, emails, OTPs, and banking words before any cloud call and restore locally.
- Tara's own-asr model is not Amharic, but the **pipeline design** (Mel → streaming model → spell/beam search with contact/screen name boosting → semantic end-of-turning → correction) is exactly what an Amharic offline ASR pipeline needs. Its WER harness is a good model for measuring Amharic ASR.
- Small pure-Kotlin intent and screen-finder models can complement a heavier Gemma/LiteRT model for fast Tier 1.5 decisions on low-RAM phones.
- Follow its hard safety rules: stop at pay, never type passwords/OTP, never read banking apps, verify screen state before saying done.
- Avoid copying the entire codebase or the Indian-specific dictionaries; take the architecture and safety patterns.
