# ZIRULI native Android client

This is the Kotlin + Jetpack Compose Android client foundation. Existing Flutter, web, and Express files remain in the repository as migration references; the Android target is native Kotlin and does not use a WebView.

## Implemented in this branch

- Supabase email/password sign-up and sign-in only; Gmail addresses work as ordinary email addresses. No Google OAuth or email OTP flow is present in the native UI.
- Refresh-token session restoration and local sign-out.
- Online conversation list and text message send/read.
- Direct conversations started by a public user handle.
- Group creation, invite-code creation, and joining by invite.
- User handle display and server-enforced seven-day change cooldown.
- Private file upload/download links for supported MIME types; 20 MB maximum, matching the private `ziruli-media` bucket.
- Message read receipts.
- Edit and soft-delete own messages (server RLS limits updates to the message author).
- Toggle a heart reaction on messages.
- Server-side Supabase logout with local session cleanup.
- Automatic message refresh polling while a conversation is open (6-second interval). This is a temporary fallback, not a Supabase Realtime websocket subscription.

## Build

Requires JDK 17, Android SDK 36, and Gradle 8.13.

```bash
gradle :app:assembleDebug
```

GitHub Actions workflow: `.github/workflows/ziruli-android.yml`. It installs Android SDK 36, builds a debug APK, and uploads the APK as an artifact. The latest confirmed successful build before the Google sign-in changes is run 51; the current Google sign-in changes are awaiting a fresh build.

## Supabase migrations

The hosted project currently has 14 migration entries. This repository now includes the nine later migrations with their matching Supabase version timestamps. The first five baseline migrations (core schema, RPC permission lockdown, private RLS helpers, storage/realtime, and group/message triggers) were applied before migration files were added and still need to be exported into this repository for a fully reproducible fresh deployment.

## Supabase configuration

The app is configured with the ZIRULI Supabase project URL and its public publishable key. For Google account selection, pass `-PGOOGLE_WEB_CLIENT_ID=<web-client-id>` to Gradle after creating OAuth credentials. The key is client-safe and must remain protected by Row Level Security. Never place a service-role or secret key in the Android app.

## Remaining work / not yet verified

- Supabase Auth must have Email → Confirm email disabled to allow immediate registration without an email code. This project setting has not yet been changed from ChatGPT.
- Password recovery (requires provider configuration).
- True Supabase Realtime subscriptions (current screen polls every six seconds).
- Push notifications via Firebase Cloud Messaging (requires Firebase project configuration).
- Full feature parity with the previous client: polls, message forwarding, typing/presence, admin controls, profile media, and privacy settings. Message reactions and own-message edit/soft-delete have initial native UI support.
- Full media preview/player experience and camera/microphone capture.
- Unit/integration tests and physical Galaxy A15 two-device acceptance test.
- Release signing and production AAB/APK.

Do not treat this foundation as a release-ready messenger until the outstanding work and device tests are completed.
