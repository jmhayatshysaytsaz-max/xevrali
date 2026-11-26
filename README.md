# Xevrali (زِورالی) — Native Flutter Android & iOS Client

Shared Flutter + Dart mobile application connecting to the Xevrali Express backend (`server.ts`).

## Backend Connection

By default the mobile app targets:
`https://ais-pre-eca6i2shushpscqrzpnpuv-1020882385750.europe-west2.run.app`

Override at build/run time with:
```bash
flutter run --dart-define=API_BASE_URL=http://10.0.2.2:3000
```

## Android (APK & AAB)

1. Ensure Flutter SDK (3.22+), JDK 17, and Android SDK (API 35) are installed.
2. Create `android/key.properties` for release signing (optional; falls back to debug signing if omitted).
3. Build an installable APK or Play Store App Bundle (AAB):
```bash
cd flutter_app
flutter pub get
flutter build apk --release --split-per-abi
flutter build appbundle --release
```
Outputs:
- `build/app/outputs/flutter-apk/app-arm64-v8a-release.apk` (optimized for Samsung Galaxy A15 / modern ARM64 phones)
- `build/app/outputs/bundle/release/app-release.aab`

## iOS (Xcode, IPA, TestFlight & App Store)

1. On macOS with Xcode 15+ and CocoaPods:
```bash
cd flutter_app
flutter pub get
cd ios && pod install && cd ..
flutter build ipa --release --export-options-plist=ios/ExportOptions.plist
```
2. Open `ios/Runner.xcworkspace` in Xcode to set your Apple Developer Team & Bundle Identifier (`com.gapchat.app`), then archive and upload to TestFlight / App Store Connect.
