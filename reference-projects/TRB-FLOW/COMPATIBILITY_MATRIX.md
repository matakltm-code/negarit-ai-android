# Universal Open-Source Distribution Compatibility Matrix (`v2.0.0`)

This matrix reflects the verified `v2.0.0` (`versionCode = 2`) release state of **TRB Flow (JARVIS Phone OS)** (`io.github.hackoilll000.trbflow`, `minSdk = 24`, `targetSdk = 37`).

| Platform / Store | Source Compatibility | Binary Format | Update / CI Support | Current Status |
| --- | --- | --- | --- | --- |
| **GitHub Releases (`v2.0.0`)** | Full Kotlin + Desktop Java + SwiftUI source | 4 Split APKs (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `universal`), Windows `.zip`, Linux `.tar.gz`, iOS bundle | Automated multi-platform CI via `.github/workflows/release.yml` + `SHA256SUMS.txt` | **Ready** — built, `.so`-verified & checksummed under `releases/`. |
| **Orion Store** | Public GitHub repo URL + Fastlane | Split Release APK assets (`arm64-v8a` / `armeabi-v7a` / `universal`) | Automatic tag & asset tracking | **Ready** — complete `fastlane/metadata/android/en-US/` (512x512 icon, 1024x500 featureGraphic, 6 phone & 2 tablet screenshots), `ORION_STORE.md`, `PRIVACY.md`. |
| **Obtainium** | Public GitHub repo URL | Split APK assets with ABI regex filtering | Automatic tag/asset tracking | **Ready** — clean `TRB-Flow-v2.0.0-android-<abi>.apk` naming. |
| **IzzyOnDroid** | Public GitHub repo | Developer-signed Release APKs | Repository-managed | **Ready for submission** — complete Fastlane metadata, MIT license, `PRIVACY.md`, zero analytics/ads. |
| **F-Droid (Main Repo)** | Full source build required | Built & signed by F-Droid | Repository-managed | Root MIT `LICENSE` + Fastlane metadata complete; upstream Foss build recipe would need source builds for prebuilt `.aar` JNI libs (`llamacpp-kotlin`, `vosk-android`). |
| **Windows / Linux / iOS** | Native Desktop (`desktop/`) & SwiftUI (`ios/`) | Windows `x64` `.zip`, Linux `x64` `.tar.gz`, iOS Xcode bundle / CI `.ipa` | Automated `windows-latest`, `ubuntu-latest`, `macos-latest` runners in `release.yml` | **Ready** — packaged under `releases/windows/`, `releases/linux/`, and `releases/ios/`. |

## Fastlane Metadata Verified (`fastlane/metadata/android/en-US/`)
- `title.txt` (`TRB Flow`)
- `short_description.txt` (≤ 80 chars)
- `full_description.txt` (≤ 4,000 chars)
- `changelogs/1.txt`, `changelogs/2.txt`
- `images/icon.png` (512×512), `images/featureGraphic.png` (1024×500)
- `images/phoneScreenshots/1.png` .. `6.png` (1080×2400)
- `images/tabletScreenshots/1.png` .. `2.png` (1920×1200)
