# Changelog

All notable changes to **TRB Flow (JARVIS Phone OS)** are documented here.

## [2.0.0] — 2026-12-28
### Fixed (Root-Cause Native & Hardware Crash Fixes)
- **32-bit `armeabi-v7a` Crash Fix:** Removed broken `packaging.jniLibs.excludes` filters in `app/build.gradle.kts` that stripped `armeabi-v7a/librnllama.so` and `armeabi-v7a/libvosk.so`. Enforced strict 32-bit memory safety (`ctx 512..1024`, `batch 64`, `threads 2..4`, max `450 MB` GGUF, live `availMem` pre-load check).
- **MediaTek `arm64-v8a` Crash Fix (Lenovo Tab P12 Dimensity 7050 & Vivo T4x Dimensity 7300):** Restored `arm64-v8a/librnllama_v8.so`, `librnllama_v8_2.so`, `librnllama_v8_2_i8mm.so`, `librnllama_v8_2_dotprod_i8mm.so` (and `x86_64/librnllama_x86_64.so`). Enforced CPU-safe inference defaults (`n_gpu_layers = 0`) to prevent Mali GPU Vulkan/OpenCL driver crashes and capped big.LITTLE MediaTek thread counts (`2..4`).
- **Zero-Crash `LocalGgufRuntime` Hardening:** Wrapped `LlamaHelper` initialization, loading, unloading, and token generation in `Throwable` catchers (`UnsatisfiedLinkError`, `OutOfMemoryError`, `NoClassDefFoundError`) with clean fallback to the built-in offline command router.
- **Responsive Large-Tablet UI:** Added `widthIn(max = 920.dp)` centered container in `FreefallNavHost` and adaptive two-column `DiagnosticsScreen` for 12.7" tablets in portrait and landscape.

### Added
- **Gradle ABI Split APKs (`versionCode = 2`):** Dedicated `arm64-v8a`, `armeabi-v7a`, `x86_64`, and `universal` release APKs under `releases/android/`.
- **JARVIS Phone OS Core:** ARTEMIS pruned `<800`-token Accessibility UI tree + ML Kit OCR fallback, ADK Planner/Executor/Verifier Pro mode, Local OpenAI Bridge (`http://127.0.0.1:11434/v1`), Local A2A JSON-RPC 2.0 server (`127.0.0.1:8765`), `SensitivePackageGuard`, Room SQLite Audit Log, and Dark Tech Studio UI.
- **Orion Store & Open-Source Store Compliance:** Complete Fastlane metadata (`512x512` icon, `1024x500` feature graphic, 6 phone + 2 tablet screenshots), `PRIVACY.md`, and `ORION_STORE.md`.
- **Cross-Platform Desktop (`desktop/`) & iOS (`ios/`) Targets:** Added Java Swing Desktop console for Windows x64 / Linux x64, SwiftUI Xcode project for iOS, and automated multi-platform CI in `.github/workflows/release.yml`.

## [1.0.0-beta] — 2026-12-23
### Added
- Initial **TRB Flow** release with customizable Vosk multi-wake-word voice control, Hugging Face GGUF downloader (8x parallel range), sculpted 3D AI Arrow Cursor, Universal Repo Scanner, and APK Integrity Guard.
