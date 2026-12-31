# ZIRULI native Android client

Native Android client built with Kotlin and Jetpack Compose. The Flutter, web, and Express code remains in the repository as migration/reference material; this app does not use Flutter or a WebView.

## Implemented in the current migration branch

- Supabase email/password authentication and Google OAuth using PKCE deep-link callback.
- Existing Supabase account/session restoration; transient network failures do not automatically erase the stored session or create a replacement account.
- Main messenger home with separate Conversations, Library, and More tabs and a fixed bottom navigation bar.
- Direct conversation creation using a user-confirmed eight-digit public code.
- Profile settings for display name, avatar upload, user handle, and selecting a unique eight-digit public code.
- Server-side requirement that a user confirm a handle and eight-digit code before starting new chats or sending text/media.
- Group creation and invite-code joining from the More/settings area.
- Text messaging, read receipts, message edit/soft-delete, heart reactions, and private file upload/download links.
- First-launch runtime permission request for camera, microphone, contacts, and notifications. Photo/file selection uses Android's system document picker.
- Supabase migrations for public user codes, code confirmation, and private avatar storage policies.

## Build

Requires JDK 17, Android SDK 36, and Gradle 8.13.

```bash
gradle :app:assembleDebug --no-daemon
```

GitHub Actions workflow: `.github/workflows/ziruli-android.yml`.

## Not yet complete or device-verified

This branch is **not release-ready**. The following work remains before claiming full parity with the earlier messenger:

- Voice and video calling, including signaling and call-state handling.
- Push notifications and notification privacy controls.
- Local offline send queue with explicit failed / retry / cancel states.
- Full media preview and in-app audio/video playback and camera capture.
- Full migration of earlier features such as polls, forwarding, typing/presence, starred messages, group-admin controls, and privacy settings.
- True Supabase Realtime subscriptions (the current open-chat refresh is polling).
- A full two-device acceptance test on the Galaxy A15 and another Android device.
- Release signing and production AAB/APK.

Do not treat a successful debug build as proof that the listed product features are complete.