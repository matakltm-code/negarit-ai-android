# Orion Store, Obtainium & F-Droid Distribution Guide

**App Name:** TRB Flow (`JARVIS Phone OS`)  
**Package ID:** `io.github.hackoilll000.trbflow`  
**Current Release:** `v2.0.0` (`versionCode = 2`)  
**License:** MIT (`LICENSE`)  
**Min / Target SDK:** API 24 (Android 7.0) – API 37 (Android 16+)  

## 1. Supported ABI Assets (`releases/android/`)
Choose the APK matching your CPU architecture (or install `universal` if unsure):
| APK Asset | Target Devices | Native Libraries Included |
| --- | --- | --- |
| `TRB-Flow-v2.0.0-android-arm64-v8a.apk` | Modern 64-bit phones & tablets (Lenovo Tab P12 Dimensity 7050, Vivo T4x Dimensity 7300, Snapdragon, Tensor) | `arm64-v8a/librnllama.so`, `librnllama_v8.so`, `librnllama_v8_2.so`, `librnllama_v8_2_dotprod.so`, `librnllama_v8_2_i8mm.so`, `librnllama_v8_2_dotprod_i8mm.so`, `libvosk.so`, `libjnidispatch.so` |
| `TRB-Flow-v2.0.0-android-armeabi-v7a.apk` | Legacy / budget 32-bit ARM Android phones (strict 450 MB model & RAM guardrails) | `armeabi-v7a/librnllama.so`, `libvosk.so`, `libjnidispatch.so` |
| `TRB-Flow-v2.0.0-android-x86_64.apk` | Chromebooks, Android Studio emulators, Android-x86 | `x86_64/librnllama.so`, `librnllama_x86_64.so`, `libvosk.so`, `libjnidispatch.so` |
| `TRB-Flow-v2.0.0-android-universal.apk` | Single APK containing all 3 ABIs | All `arm64-v8a`, `armeabi-v7a`, and `x86_64` `.so` libraries |

## 2. Signing Verification & Checksums
All release APKs and cross-platform archives have verified SHA-256 checksums published in [`releases/SHA256SUMS.txt`](releases/SHA256SUMS.txt).

Inspect signing certificate fingerprint locally before trusting updates:
```bash
apksigner verify --print-certs releases/android/arm64-v8a/TRB-Flow-v2.0.0-android-arm64-v8a.apk
# Or with keytool:
keytool -printcert -jarfile releases/android/arm64-v8a/TRB-Flow-v2.0.0-android-arm64-v8a.apk
```
To pin your own release keystore certificate in source builds, copy the SHA-256 hex fingerprint into `AppIntegrityGuard.PINNED_RELEASE_CERT_SHA256`.

## 3. Fastlane Metadata Verification
All Orion Store / IzzyOnDroid / F-Droid Fastlane assets live under `fastlane/metadata/android/en-US/`:
- `title.txt`
- `short_description.txt` (≤ 80 chars)
- `full_description.txt` (≤ 4,000 chars)
- `changelogs/1.txt`, `changelogs/2.txt`
- `images/icon.png` (512×512 PNG)
- `images/featureGraphic.png` (1024×500 PNG)
- `images/phoneScreenshots/1.png` .. `6.png` (1080×2400 PNG)
- `images/tabletScreenshots/1.png` .. `2.png` (1920×1200 PNG)
