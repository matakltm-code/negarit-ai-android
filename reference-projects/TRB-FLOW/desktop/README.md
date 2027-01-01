# TRB Flow Desktop (v2.0.0)

100% free, zero-cloud desktop console for **Windows x64** and **Linux x64**.

## Capabilities
- **GGUF Header Inspector:** Validates local `.gguf` binary headers and file sizes before passing to `llama-server` or mobile devices.
- **Local OpenAI Bridge Client:** Connects to local `llama-server` / `Ollama` at `http://127.0.0.1:11434/v1` with `api_key = "local-free"`.
- **A2A Android Controller:** Discovers `GET /.well-known/agent.json` and delegates multi-step automation tasks over `POST /a2a` (`127.0.0.1:8765` or LAN IP) to JARVIS Phone OS on Android.
- **Offline Fallback Router:** Supports local `save note: ...` offline capture when no model server is active.

## Run
- **Linux x64:** `./trb-flow.sh` (or `java -jar trb-flow-desktop-v2.0.0.jar`)
- **Windows x64:** Double-click `TRB-Flow.bat` (requires Java 17+)
- **CLI Verification:** `java -jar trb-flow-desktop-v2.0.0.jar --version`
