# Privacy Policy — TRB Flow (JARVIS Phone OS)

**Last Updated:** December 2026  
**Package ID:** `io.github.hackoilll000.trbflow`  
**Maintainer:** Ayush Mondal (`@hackoilll000`)

## 1. Zero Telemetry & Zero Cloud Guarantee
TRB Flow operates **100% offline by default** with **zero analytics, zero crash-reporting trackers, zero advertising SDKs, and zero mandatory cloud accounts or API keys**.

## 2. On-Device Data Processing
- **LLM Prompts & Context:** Processed locally via embedded `llama.cpp` GGUF models on your device, or via a user-configured loopback/LAN OpenAI-compatible bridge (`http://127.0.0.1:11434/v1`) that you control.
- **Voice Recognition:** Offline speech recognition uses local Alpha Cephei Vosk acoustic models stored inside app-private storage (`filesDir`). Audio is never uploaded to any external server.
- **Accessibility & Screen OCR:** Accessibility UI trees and optional MediaProjection OCR frames are processed strictly in RAM for immediate on-device UI automation, then discarded. Password-marked fields are automatically masked (`••••`, `editable=false`), and sensitive banking, UPI/payment, password manager, and lock-screen packages are hard-blocked by `SensitivePackageGuard`.
- **Local Audit Log & Task History:** Stored exclusively on-device in a local Room SQLite database inside app-private storage. You can clear history at any time.

## 3. Optional User-Initiated Network Connections
The app makes network requests **only when you explicitly trigger them**:
1. Downloading open-source GGUF models from Hugging Face or Vosk voice packs from Alpha Cephei.
2. Checking for public app updates via the GitHub Releases API (`api.github.com`) or scanning repositories you enter in the Repo Scanner.
3. Optional HTTP loopback/LAN server (`127.0.0.1:8765`) when you toggle on the **Local A2A Protocol Server**.

## 4. Permissions Summary
- `RECORD_AUDIO`: Requested only when you tap voice/wake-word controls.
- `SYSTEM_ALERT_WINDOW`: Optional overlay for the floating status pill, red `STOP` kill switch, and 3D cursor.
- `BIND_ACCESSIBILITY_SERVICE`: Optional user-enabled service for cross-app UI navigation and Volume Down Emergency Kill Switch.
- No broad storage permissions (`READ_EXTERNAL_STORAGE` / `READ_MEDIA_*`) are requested; Android Photo Picker / Storage Access Framework (`OpenDocument`) handles file selection.

## 5. Contact
Questions or security reports: https://github.com/hackoilll000/TRB-FLOW/issues
