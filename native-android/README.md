# GConnect Messenger — Native Android

This is the GConnect native Android client, built with **Kotlin + Jetpack Compose**. It does not use Flutter or WebView.

- Display name: GConnect Messenger
- Android application ID: `digital.bahram.gconnect`
- Supabase data model: isolated `gconnect_*` tables and RPCs
- Private media bucket: `gconnect-media`
- Push function: `gconnect-send-push`

The Kotlin source currently lives under the historical package namespace `digital.bahram.ziruli`. This namespace is an internal Android code identifier, not the installed application ID or a backend dependency. It is intentionally left stable for now so session preferences, encrypted local queues, manifest declarations, and notification routing are not broken by a broad package rename. Existing local preference names are also retained for compatibility; they do not connect the app to the old backend.

## Current implementation foundation

- Supabase email/password authentication and session refresh/restoration.
- Google OAuth PKCE client flow is present; the Supabase Google provider and redirect configuration still need verification before Google sign-in can be considered ready.
- GConnect profiles and server-generated public IDs.
- Direct conversations, group creation/invites, inbox loading, text messages, attachments, forwarding, reactions, and message receipts.
- Privacy preferences, profile editing/avatar upload, blocked users, conversation preferences, and report submission.
- Supabase Realtime subscriptions for message and receipt/reaction updates.
- FCM registration and GConnect push dispatch code, with lock-screen/preview preferences and notification routing to conversations/calls.
- WebRTC audio/video signaling and client coordination using Supabase call/ICE data.
- Encrypted local pending-message and pending-attachment queues. Pending items are not automatically sent; user retry is explicit.
- Local downloaded-attachment registry and first-run permission explanation.

These are implementation claims, not a substitute for end-to-end device acceptance testing. Some external providers and network paths are not yet configured or verified.

## Build

Requirements: JDK 17, Android SDK 36, and Gradle 8.13.

```bash
gradle :app:testDebugUnitTest --no-daemon
gradle :app:assembleDebug --no-daemon
```

Output:

```
app/build/outputs/apk/debug/app-debug.apk
```

The GitHub Actions workflows run Android unit tests and compile the debug app. The instrumented offline-queue tests are present under `app/src/androidTest`; they require an Android test device/emulator and are not the same as the no-emulator unit-test task.

## Required external configuration

- **Firebase / FCM:** configure the Android app for package `digital.bahram.gconnect`, then provide `FIREBASE_APP_ID`, `FIREBASE_API_KEY`, `FIREBASE_PROJECT_ID`, and `FIREBASE_SENDER_ID` as GitHub Actions secrets. Configure `FCM_SERVICE_ACCOUNT_JSON` as a Supabase Edge Function secret. Without these real values, the app can compile but push delivery is not verified.
- **Google OAuth:** configure and test the Google provider in Supabase and register the redirect URI `digital.bahram.gconnect://login-callback`. Do not claim Google sign-in works until it is tested.
- **WebRTC TURN:** `TURN_URL`, `TURN_URLS`, `TURN_USERNAME`, and `TURN_PASSWORD` are optional build inputs, but calls can fail behind restrictive NAT/firewalls without a working TURN relay. Do not insert placeholder credentials.
- **Supabase:** use the existing configured project and only GConnect schema objects from this client. Never ship a service-role key or other private server credential in the APK.

## Not yet release verified

- Real two-account messaging and media acceptance test.
- Real FCM push delivery and lock-screen behavior.
- Google OAuth provider setup and successful login.
- Audio/video calls across two physical devices and different networks.
- TURN relay behavior, call recovery, and call permission edge cases.
- Backup/restore behavior and Galaxy A15 physical-device acceptance.
- Signed release APK/AAB and release-key custody.

The current debug APK is not a final signed release. End-to-end encryption is not implemented or claimed.
