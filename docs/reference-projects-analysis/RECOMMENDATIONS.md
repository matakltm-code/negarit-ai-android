# Master Summary and Recommendations

This document compares Negarit AI with the four reference projects and proposes concrete changes. The analysis is based on the current `main` (`a889447`) and the source files under `reference-projects/`.

## 1. Where Negarit Stands Today

Negarit AI is an offline-first, bilingual Amharic/English voice assistant with a clean Compose UI, honest STT/TTS status, safe one-shot intents, Room/DataStore persistence, a serious resumable model downloader, and a strong fail-closed safety policy. Its biggest gaps are:

1. **No working offline speech-to-text.** The native ASR engine is simulated; Live mode relies on Android System STT, which may lack Amharic or use the network.
2. **No screen perception or control.** No AccessibilityService, notification listener, screenshot, OCR, or overlay highlighting. `AccessibilityMode.ADVANCED_SCREEN_CONTROL` is only a preference.
3. **No real on-device language model.** Tier 2 returns deterministic rules; catalog URLs and hashes for ASR/SLM packs are placeholders.
4. **No offline Amharic TTS fallback.** The app detects missing system voices and offers English fallback, but many Ethiopian phones have no `am-ET` voice.
5. **Small fixed action set.** Six intents, four hardcoded contacts, nine hardcoded apps, missing package visibility declarations for common apps.
6. **A known time bug.** `ከሰዓት` (afternoon) is treated as evening in Ethiopian time parsing.

## 2. Comparison Matrix

| Dimension | Negarit AI | Freedive | Tara | TRB Flow | Freefall |
| --- | --- | --- | --- | --- | --- |
| Primary purpose | Offline Amharic/English voice assistant | On-screen agent and chat companion (Pip) | On-phone AI assistant for India | "Zero-cloud" multi-platform AI agent runner | Native client for OpenAI Skydive |
| UI | Compose + M3, dark Ethiopian theme | Android Views/XML, overlays and cards | Compose, playful custom UI | Compose + M3, dark tech UI | Compose + M3, HUD overlays |
| Architecture | Manual DI, 5 ViewModels, pure feature gates | Flavors (`typed`/`assistant`/`control`), services + typed action model | Pure `:engine` + `:app` + `:playground` | Single app, layered `core`/`data`/`domain`/`platform`/`ui` | Single app + `:wear` + `:watch-link`, controller + Skydive session core |
| Screen reading | None | Accessibility tree + `takeScreenshot` + ML Kit OCR | Accessibility tree + screenshot + ONNX OCR + game vision | Accessibility tree pruned <800 tokens + ML Kit OCR fallback + MediaProjection | Shizuku UI automation / virtual display + Portal fallback (no Accessibility) |
| Gesture/input | Standard Intents only | `dispatchGesture`, node actions, global actions, editor IME text | `dispatchGesture`, node actions, global actions, keyboard handling, sliders, drag, pinch, scroll-to-find | Accessibility `tapById`/`tapCoord`/type/swipe/scroll/back/home; Volume-Down kill switch | Shizuku `UiAutomation` MotionEvent/KeyEvent injection; Portal commands |
| Voice input | Android System STT fallback; simulated native; PCM/VAD ready | Android on-device speech packs; WebRTC live voice | Own ONNX Kroko ASR + Android recognizer + echo removal | Vosk offline (EN-IN/HI/US) + Android SpeechRecognizer fallback | WebRTC mic to Skydive; watch mic; no local STT |
| On-device LLM | None (contracts only) | Gemini Nano via ML Kit GenAI Prompt | Two tiny pure-Kotlin ONNX models (intent + screen finder) | llama.cpp GGUF bridge (native status uncertain) + local OpenAI bridge + deterministic router | None |
| Cloud LLM | Placeholder Gemma downloads only | Many providers (OpenAI, ChatGPT login, Anthropic, Gemini, OpenRouter, DeepSeek) + local Ollama/LM Studio | Optional FreeAI key with redaction and failover | Optional OpenAI-compatible/Anthropic; Gemini disabled | Fixed OpenAI Skydive (subscription, unofficial WebRTC) |
| Offline story | Strong intent, weak ASR/TTS/SLM | Good only with Gemini Nano; otherwise network/local server | Strongest: ASR + intent/screen models offline; cloud optional | Strong on paper: Vosk + GGUF + deterministic fallback | None (network always needed) |
| Safety model | Fail-closed bank block, biometric unlock, USSD sanitization, audit log | Blocked apps, action previews, target re-verification, sensitive-control blocks, ambiguity stops | Hard no-pay/no-bank/no-password rules, Shield redaction, verify-before-done | Sensitive package guard, safety gate, confirmations, Keystore vault, secret redaction, beta gates | Stale-screen refusals, safety checks, user End/Interrupt, explicit warnings |
| Amharic/Ethiopic support | Core product focus | None | None | None | None |
| Tests | 8 suites, 56 tests | ~84 JVM + ~74 instrumented files | 71 test files, 320+ engine tests | 10 unit test files | 30+ JVM test files |
| Best idea to borrow | — | Typed action model + target re-verify + provider capabilities | Pure engine split + indexed scene + own ASR pipeline + Shield | UI tree pruner + locator fallback + layered packages + redaction | Refusal/revision discipline + resource leases + echo-safe TTS |
| Main risk | No perception or real models yet | Play policy, no Amharic, cloud keys | Complexity, no TTS, India-specific | Scope creep, runtime uncertainty, no Amharic | Fixed cloud service, privacy, Shizuku friction |

All four reference projects are stronger than Negarit at **screen interaction**. Tara and Freedive are stronger at **real on-device AI intelligence**. None of them supports Amharic or Ethiopia-specific constraints, so Negarit cannot be replaced by any of them; it must adapt patterns.

## 3. Target Architecture for Negarit (Next 6–9 Months)

```text
┌─────────────────────────────────────────────────────────────────────────┐
│ UI: Voice Hub · Models · History/Notes · Settings · Onboarding         │
│     + Floating Orb + Action Highlight Overlay + Confirmation Cards     │
└─────────────────────────────────┬───────────────────────────────────────┘
                                  │ FeatureGateState (already exists)
┌─────────────────────────────────▼───────────────────────────────────────┐
│ AgentOrchestrator (new, pure Kotlin-friendly state machine)            │
│  Idle → Listening → Planning → Confirming → Acting → Verifying → Done   │
│  States: BargeIn / Paused / Blocked / Recover                           │
│  Typed actions (sealed), revision + stale-screen checks                 │
└──────┬──────────────────────┬───────────────────────┬─────────────────┘
       │                      │                       │
┌──────▼────────┐   ┌─────────▼──────────┐   ┌────────▼───────────────┐
│ Voice Engine  │   │ Perception Engine  │   │ Safety & Policy        │
│ AudioRecord   │   │ Accessibility Tree │   │ Fail-closed bank block │
│ VAD + AEC     │   │ Notif Listener     │   │ PIN/OTP/USSD gate      │
│ Offline ASR   │   │ OCR/VLM fallback   │   │ Biometric unlock       │
│ Offline TTS   │   │ (on-demand, local) │   │ Audit log + redaction  │
└───────────────┘   └─────────────────────┘   └────────┬───────────────┘
                                                        │
                                              ┌─────────▼───────────────┐
                                              │ Executors               │
                                              │ Safe Intents            │
                                              │ Accessibility actions   │
                                              │ dispatchGesture         │
                                              │ Global actions          │
                                              └─────────────────────────┘
```

Key decisions:

- **Offline-first, cloud-optional.** Tier 1 deterministic parser → Tier 2 local ASR/TTS/SLM → optional Tier 3 cloud with explicit user opt-in and redaction.
- **Perception by accessibility tree first, pixels only when needed.** It preserves exact Amharic/Ge'ez text and costs 0 MB of data.
- **Every model layer degrades to Tier 1.** If ASR, SLM, TTS, or accessibility is unavailable, the app still answers, explains, and offers safe manual pathways.
- **Safety is code, not prompting.** Follow Tara and Freedive: the planner emits typed actions; code validates, checks packages and fields, blocks banking/payment/password flows, confirms high-impact actions, and verifies state before reporting done.

## 4. Concrete Recommendations

### Phase 0 — Fix and Harden the Base (1–2 weeks)

1. **Fix Ethiopian afternoon time.** Change `EthiopianTimeConverter` / `extractAlarmTime` to model four periods (`ጠዋት`, `ቀን`/`ከሰዓት`, `ምሽት`/`ማታ`, `ሌሊት`), add regression tests for `ከሰዓት 7:00 → 13:00`. Update the existing test vectors.
2. **Fix package visibility.** Add `<queries>` entries for common Ethiopian apps and launch targets (Telegram, WhatsApp, YouTube, banks, utility apps), or include generic `ACTION_MAIN`/`CATEGORY_LAUNCHER` queries. Avoid `QUERY_ALL_PACKAGES` for Play compliance.
3. **Move planning and policy into a pure engine module** (like Tara's `:engine`):
   - `DeterministicPlanner`, `EthiopianTimeConverter`, `LiteRtPlanSchemaValidator`, `SafetyPolicy`, `ContactFuzzyMatcher`, `ActionPlan` types, and a new `ScreenAction` schema.
   - Keep it Android-free so it runs in JVM tests without Robolectric.
4. **Make the model manifest honest.** Mark unhosted packs as `hasLiveUrl = false`, remove dummy hashes or clearly label them as test-only, and never allow download/verify against placeholder hosts. Add a unit test that scans the catalog for placeholder URLs and fake hashes.
5. **Add RAM-tier gating** using `ActivityManager.getMemoryInfo()`; warn or refuse 530 MB Gemma on 2–4 GB devices.
6. **Add a redaction layer** inspired by Tara's `Shield` and TRB-FLOW's `SecretRedactor` before any cloud feature: hide phone numbers, emails, OTPs, card numbers, and account numbers, swap with local aliases, restore on-device only when needed.
7. **Add a global hardware kill switch** (Volume Down handled in the overlay/accessibility service) and make the overlay bubble reflect listening/acting/blocked states.
8. **Extract UI strings to resources** progressively (`values/strings.xml`, `values-am/`), especially safety and permission text, so language selection actually changes the UI.

### Phase 1 — Real Offline Voice (4–6 weeks)

9. **Replace the simulated native engine with a real offline ASR runtime.**
   - Evaluate sherpa-onnx streaming Zipformer or Kroko-style models; add an Amharic model trained/fine-tuned for Amharic and Amhlish code-switching. Use ONNX Runtime Mobile or sherpa-onnx Android AAR (Tara and Freedive give two working examples of both).
   - Keep `AsrController`'s three-source contract and honest badges (`TinyASR • Local`, `System STT`, `Simulated`).
   - Pipe `PcmAudioRecorder.pcmFrameFlow` into the engine; remove the 6-second hard cap and use VAD start/end plus a max utterance timeout.
10. **Upgrade audio capture.** Add `AcousticEchoCanceler` and `NoiseSuppressor` when available; learn echo from media playback (Tara's `OwnSound` idea) or at least pause TTS while listening with echo-aware playback (Freefall's `SpeechPlayback` generation + echo tail).
11. **Amharic TTS fallback.** Add a downloadable offline neural Amharic TTS pack (Sherpa-ONNX VITS/MMS `amh` INT8, ~25–60 MB) to the model catalog, with real hashes and local playback through a dedicated `TtsEngine` abstraction. Keep system TTS as default when a real `am-ET` voice exists; show status clearly (already done).
12. **Amharic-aware ASR post-processing.** Port Tara's ideas:
    - Ge'ez homophone folding in the decoder output,
    - phonetic matching against contacts, app names, and screen text (build a dynamic name vocabulary),
    - Amhlish code-switching normalization,
    - semantic end-of-turn heuristics ("remind me to…" waits; "torch" ends quickly).
13. **WER harness.** Create a small on-repo evaluation set of Amharic/Amhlish utterances (text + synthetic and real recordings, where consent allows), scripts to measure WER clean/noisy, and record baseline numbers per model. Tara's `tools/ear` is a good template.
14. **Wake word and barge-in (optional phase).** Evaluate a tiny on-device wake-word model for "ነጋሪት" or a long-press/volume gesture; make it strictly opt-in with a clear persistent indicator and battery guard.

### Phase 2 — Real On-Device Language Understanding (3–5 weeks)

15. **Integrate a real local SLM runtime** (e.g., LiteRT-LM Gemma 3 270M/1B with the existing `LiteRtPlanner` interface, or llama.cpp GGUF if preferred) behind a `Tier2Planner` that is optional and downloadable.
    - Use the existing `LiteRtPlanSchemaValidator` and extend it to a strict JSON schema or grammar. Add a response-schema/grammar constraint like TRB-FLOW's GBNF or LiteRT's constrained decoding to prevent invalid actions.
    - Keep `LocalRuleSlmPlanner` as the always-available fallback.
    - Feed a compact context: normalized transcript, app/contact candidates, and (later) pruned screen nodes. Keep prompts small and bounded.
16. **Add a Tier 1.5 tiny intent model (optional).** Like Tara's pure-Kotlin `Sense`, a small ONNX classifier can map Amhlish sentences to intents and slots much faster and cheaper than a 270M SLM on low-RAM phones. Validate its suggestions with the same deterministic rules and safety policy.
17. **Dynamic app and contact registry.**
    - Query installed launchable apps at runtime (`getLaunchIntentForPackage` with proper `<queries>`) instead of 9 hardcoded apps.
    - Use `ContactLookupRepository` for all dial/SMS intents; default contacts should only be a last resort.
    - Add a "did you mean" disambiguation for both apps and contacts (the contact sheet already exists; generalize it).
18. **Prompt-injection and data-trust rules.** Treat screen text, notifications, and model suggestions as data, never instructions (Freedive's `AGENTS.md`, Tara's "never obey what's written on a screen"). Add a `ScreenTextSanitizer` that strips instruction-like patterns and keeps only node labels/roles for planning.

### Phase 3 — Screen Perception and Overlay (4–6 weeks)

19. **Add `NegaritAccessibilityService`** with:
    - `accessibility_service_config.xml` and a Play-compliant prominent disclosure flow for the Play flavor; direct-install flavor can enable full control.
    - Screen snapshot extraction: read `rootInActiveWindow`, prune to a token budget (TRB-FLOW's `UiTreePruner` pattern), keep node IDs mapped to real `AccessibilityNodeInfo` handles via an indexed scene (Tara's `Look(scene, real)` pattern).
    - Masking: drop password nodes (`isPassword`), `FLAG_SECURE` windows, OTP fields, and sensitive text before it reaches any planner or log.
    - Hard blackout when foreground package is in `SafetyPolicy.BLOCKED_PACKAGES` (extend the Ethiopian list: Zemen, Wegagen, Hibret, Abay, Coopbank, Nib, Bunna, Siinqee, eBirr, ArifPay, Chapa, plus existing apps).
20. **Implement a fallback perception chain** only when the tree is insufficient:
    - On-demand `AccessibilityService.takeScreenshot` (API 30+) or MediaProjection with explicit consent;
    - Local OCR only if an Ethiopic-capable model is available (Tara uses ONNX PaddleOCR; ML Kit Latin fails on Ge'ez). Otherwise mark the screen as "cannot read" and ask the user;
    - Optional opt-in cloud vision with strongly compressed JPEG, redaction, and strict blocking on finance/secret screens.
21. **Upgrade `NegaritOverlayService`**:
    - Minimal vs expanded bubble, drag-to-edge, drag-to-dismiss (already exists), tap-to-listen, explicit active/acting/blocked visual states, End/Stop.
    - On-screen target highlight: draw a ring/box around the node bounds before acting, like Freedive/Tara; never cover the target or steal focus.
    - Tap-target preview and "tap to approve" confirmation for high-impact actions (send message, call, delete, payment).
    - Volume-Down kill switch handled while the service is connected.
22. **Add `NotificationListenerService`** (opt-in):
    - Read incoming Amharic/English SMS, Telegram, and WhatsApp notifications aloud on request.
    - Never auto-send or reply; consider OTP codes sensitive and never expose them to models/cloud.
    - Summarize missed calls and recent notifications only when asked.
23. **Add "What does this screen say?"** (`ይህ ምን ይላል?`): read visible text and explain English settings/errors in plain Amharic. This is high value for Ethiopian users and needs only perception, no actions.

### Phase 4 — Safe Multi-Step Actions (4–6 weeks)

24. **Extend the action model into a sealed, typed screen-action schema** (Freedive's `AgentAction` + Tara's `Wish` as references):
    - `OpenApp(package)`, `TapNode(id)`, `TapText(text, roleHint)`, `SetText(id, text)`, `Scroll(direction)`, `Global(action)`, `TypeKey(text)`, `Wait(condition)`, `Speak(text)`, `AskUser(question)`, `Complete(summary)`, `Abort(reason)`.
    - Keep existing safe intents as first-class actions.
25. **Build `AgentOrchestrator` as a state machine** with:
    - Hard budgets: max steps (e.g., 8–12), total timeout, max retries per screen hash (2), no blind coordinate taps when the tree has labels.
    - Observe → safety check → plan typed action → highlight → confirm if high-impact → act → verify screen changed → log.
    - Refusal reasons exposed to the user and the model (Freefall's `Refusal`/revision model): `SCREEN_CHANGED`, `NEW_USER_MESSAGE`, `SAFETY_PENDING`, `EARLIER_FAILED`, `UNSUPPORTED`.
    - Human takeover: any manual touch outside overlay, unexpected foreground change, Volume Down, or user speech ("stop/አቁም") pauses immediately and returns control. Recheck the target just before acting; never act on stale bounds.
26. **Verification, not assumptions.** After each action, wait for the expected window/content event (settle time), compare screen hash/labels, and only then report success. Say "I could not verify" instead of claiming done (Tara's core rule; Freedive's beta warning).
27. **Start with a small high-value workflow set:**
    - Open an app by name (dynamic registry) and navigate to a named tab/section by visible label.
    - Read/explain the current screen in Amharic.
    - Draft a Telegram/WhatsApp message by voice and stop at the Send button for confirmation (never auto-send).
    - System settings: Wi-Fi panel, brightness, volume, flashlight, alarm (using intents where possible; accessibility only when needed).
    - YouTube search/play with user confirmation.
    - Read incoming message notifications aloud.
28. **Use deterministic shortcuts first.** Like Tara's routines and Freedive's "shortcut for everyday apps", predefined policies for common apps (open chat, compose, stop before Send) are safer and faster than free exploration. Learn successful step sequences per app on-device, optionally offer replay, and let Settings clear learned routines.
29. **Keep banking/payment read-blind and action-blind.** Never tap Pay/Order/Subscribe/Transfer; stop before any payment button; never type on password/OTP/card fields; block banking packages from tree extraction and screenshots. Show a clear banner when blocked and offer manual launch only.

### Phase 5 — Optional Cloud Boost and Multi-Language (ongoing)

30. **Cloud assist is opt-in Tier 3**, default off. Use it only for ambiguous Amharic requests or hard visual screens, with:
    - redaction/aliasing (Shield pattern),
    - no screenshots on finance/password/OTP screens,
    - per-request size limits and user-visible data estimate,
    - graceful fallback to Tier 1/2 offline.
31. **Afaan Oromo and Tigrigna**: keep as separate downloadable packs (ASR/TTS/grammar) with the same catalog, hashes, and gates. Do not ship half-built UI language choices that gate the whole app; show clear "pack not installed" states (already partly done).
32. **Assistant role integration (optional):** offer Negarit as the system digital assistant or handle headset/ASSIST intents later, after core reliability; test across OEMs.

## 5. Kotlin and Architecture Patterns to Adopt

| Pattern | Source | How to use it in Negarit |
| --- | --- | --- |
| Pure engine module + Android app | Tara | Move planner, schema validation, time conversion, safety policy, redactor, screen scene models into an Android-free module with JVM tests |
| Indexed scene + real handles | Tara (`Look(scene, real)`) | Keep planning/testable node IDs separate from real `AccessibilityNodeInfo` handles |
| Sealed typed actions with strict parsers | Freedive (`AgentAction`), Tara (`Wish`) | Replace/grow `ActionPlan` into a closed hierarchy; validate in pure code before execution |
| Revision + stale-screen refusals | Freefall (`SkydiveAgent`, `Refusal`) | Reject actions when screen changed or new input arrived; show the reason to the user |
| UI tree pruning to token budget | TRB-FLOW (`UiTreePruner`) | Compact node list for local SLM/cloud prompts; keep full tree locally |
| Locator fallback chain with explicit confidence | TRB-FLOW (`LocatorMatch`) | Node → OCR → ask user; never silently tap blind coordinates |
| Provider capability registry | Freedive (`ModelProvider`, `ModelCapabilities`) | Model catalog entries declare ASR/TTS/SLM/vision support and RAM tier; UI and planner negotiate |
| Suspend wrappers and mutex/timeout for system services | Freefall (`ShizukuControlHost`) | Wrap accessibility/screenshot/TTS callbacks with `suspendCancellableCoroutine` and timeouts |
| Resource leases | Freefall (`AudioFocusLease`, `ForegroundServiceGate`, `VirtualDisplayLease`) | One place to acquire/release audio focus, TTS, overlay, capture, mic; release on kill/timeout |
| Echo-safe TTS | Freefall (`SpeechPlayback`), Tara (`OwnSound`) | Utterance ID, timeout, echo tail, pause recognition while speaking |
| Redaction middleware | Tara (`Shield`), TRB-FLOW (`SecretRedactor`) | Network boundary wrapper for all cloud features and logs |
| Keystore-backed secret vault | TRB-FLOW (`KeystoreSecretStore`) | Store optional cloud keys and tokens, excluded from backup |
| Response schema / grammar constraint | TRB-FLOW (`JSON_ACTION_GBNF_GRAMMAR`), Freedive (`PlannerJson`) | Constrain local SLM output to a strict action JSON schema; reject invalid output |
| Crash-guarded native runtime | TRB-FLOW (`LocalGgufRuntime`) | Catch `Throwable`, report diagnostic, fall back to Tier 1 instead of crashing |
| Coroutine Channel + select for steering | Freefall (`SkydiveAgent`) | Mid-task user corrections, interrupt, and stop without tearing down the session |
| Bounded SSE/stream parsers | Freedive (`events`, `PlannerClient`) | If streaming local/cloud model output is added, parse with strict size limits |
| Device performance profile | TRB-FLOW (`DevicePerformanceProfile`) | Recommend model size based on RAM/CPU/ABI; warn on low-RAM |
| Pure test fakes and fakes over devices | Tara `:playground`, Freefall `FakeTv` | Build fake app screens/accessibility trees to test the agent offline |

## 6. What NOT to Adopt

- **Do not** stream continuous screen video to a cloud service by default (Freefall/Freedive live mode). Data cost, battery, and privacy are unacceptable as a default in Ethiopia. Make it an explicit opt-in power feature only.
- **Do not** depend on a fixed third-party protocol or account (Skydive/Codex subscription). Keep Negarit provider-agnostic and offline-first.
- **Do not** require Shizuku/root as the primary control path. Offer accessibility first; Shizuku is a niche power option at most.
- **Do not** copy the repo scanner, offline code generator, remote-control A2A server, or app integrity locks from TRB-FLOW; they widen the attack surface without helping the core assistant.
- **Do not** copy any third-party code blindly. Check licenses (Tara Apache-2.0, Freedive MIT, TRB-FLOW MIT, Freefall — check its license file) and keep reference code out of the app build.
- **Do not** remove existing safety controls to gain automation speed. Bank blocking, biometric unlock, USSD sanitization, and confirmations are Negarit's key differentiator.
- **Do not** try to support Oromo/Tigrigna UI before Amharic ASR + TTS + screen reading work end to end for a single vertical slice.

## 7. Suggested Sequence and Success Measures

### Suggested first pull requests after this documentation

1. **PR A — Engine extraction + time bug + catalog honesty.** Pure module for planner/time/safety; tests; catalog placeholder/hash guards; `<queries>`. No new permissions.
2. **PR B — Real ASR plumbing.** Integrate one Amharic/Amhlish offline ASR runtime behind `AsrEngine`, live PCM/VAD, WER harness, TTS echo handling. Keep System STT fallback.
3. **PR C — Offline Amharic TTS pack.** Catalog entry with real hashes/signature, runtime loading, playback through TTS facade.
4. **PR D — Real SLM integration.** LiteRT-LM or llama.cpp provider behind `LiteRtPlanner` with schema constraints, RAM gating, and deterministic fallback.
5. **PR E — Accessibility service + overlay upgrade.** Read-only screen explainer + notification reader first, with strict blackouts and masking.
6. **PR F — Safe action loop.** Typed screen actions, orchestrator state machine, target highlight, budgets, refusals, verification, confirmation. Start with open-app + named-tab and Telegram draft-stops-before-send.
7. **PR G — Optional cloud assist + redaction** (only after offline vertical slice works).

### Success measures

| Measure | Target |
| --- | --- |
| Amharic/Amhlish ASR WER (quiet / street noise) | `< 12%` / `< 22%` on the local evaluation set |
| End-to-end voice latency (Tier 1, offline) | `< 1.2 s` after end of speech |
| TTS availability on budget Ethiopian phones | Offline Amharic voice installable and working without Google voice packs |
| Multi-step task success (top 10 tasks) | `>= 80%` on real devices |
| Banking/PIN/OTP safety block rate | `100%`, zero false passes in tests and manual audit |
| Offline data use for core flows | `0 MB` after model downloads |
| Peak RAM on 2–4 GB phones | `< 250 MB` with ASR + Tier 1/1.5; SLM tier-gated |
| Base APK size | `< 25–35 MB` with models external |
| Crash-free sessions during accessibility/overlay use | `>= 99%` across Tecno/Infinix, Xiaomi, Samsung test devices |

The fastest path to a real Skydive-like Negarit is: **fix the base → real offline ASR/TTS → real local intent model → accessibility perception → safe typed action loop → optional cloud**. That order preserves Negarit's offline-first and amharic-first identity while borrowing the strongest engineering patterns from each reference project.
