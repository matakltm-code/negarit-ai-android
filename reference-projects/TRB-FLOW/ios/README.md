# TRB Flow for iOS (v2.0.0)

SwiftUI Xcode project targeting **iOS / iPadOS 16.0+** (`io.github.hackoilll000.trbflow.ios`).

## Build in Xcode or `macos-latest` CI
```bash
cd ios
xcodebuild -project TRBFlow.xcodeproj \
  -scheme TRBFlow \
  -configuration Release \
  -sdk iphoneos \
  CODE_SIGNING_ALLOWED=NO \
  CODE_SIGNING_REQUIRED=NO \
  build
```
Package unsigned `.ipa` from the built `.app`:
```bash
mkdir -p Payload
cp -R build/Release-iphoneos/TRBFlow.app Payload/
zip -qr TRB-Flow-v2.0.0-ios-unsigned.ipa Payload
```
Note: On Linux hosts without macOS/Xcode, `releases/ios/TRB-Flow-v2.0.0-ios-project.zip` ships this complete Xcode source bundle, while `.github/workflows/release.yml` builds the native `.app` / `.ipa` automatically on `macos-latest`.
