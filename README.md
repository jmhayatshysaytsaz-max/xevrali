# GConnect Messenger

**BAHRAM DIGITAL** — Native Android messaging application.

GConnect's selected client is a native Android app built with **Kotlin and Jetpack Compose** in `native-android/`. Its Android application ID is `digital.bahram.gconnect`.

## Project boundaries

- GConnect uses its own Supabase schema objects, all prefixed with `gconnect_`, and its own private `gconnect-media` storage bucket.
- Push delivery is routed through the `gconnect-send-push` Edge Function.
- The Android build uses only the `native-android/` project. The older Flutter, React/Vite, Express, and ZIRULI/Xevrali files are retained as historical reference material; they are not GConnect runtime or build dependencies.
- Do not run or deploy the legacy Flutter/web/server instructions as a way to build GConnect.
- Development work is isolated on `gconnect-foundation`. Keep `main` unchanged until the user explicitly approves merging the draft pull request.

## Build the native Android app

Requirements: JDK 17, Android SDK 36, and Gradle 8.13.

From `native-android/`:

```bash
gradle :app:testDebugUnitTest --no-daemon
gradle :app:assembleDebug --no-daemon
```

The debug APK is created at:

```
native-android/app/build/outputs/apk/debug/app-debug.apk
```

GitHub Actions validates the native Android project and builds a debug APK artifact. A debug build is for testing only; it is not a signed release APK/AAB.

## Backend

GConnect uses the existing Supabase project with a separate `gconnect_*` data model. Existing ZIRULI tables, records, and the legacy `ziruli-send-push` function are not used by the GConnect client and must not be deleted as part of GConnect work.

Never put Supabase service-role keys, Firebase service-account JSON, OAuth client secrets, or other private credentials in the Android app or Git repository. Configure deployment secrets only in the relevant service settings.

## Release readiness

This branch is still a draft foundation, not a release-ready messenger. Production readiness requires real two-account/device tests for authentication, messaging, media, push notifications, and WebRTC calls; provider configuration for Google OAuth and Firebase; TURN configuration/testing where required; backup/restore validation; and a signed release build.

End-to-end encryption is not implemented or claimed.
