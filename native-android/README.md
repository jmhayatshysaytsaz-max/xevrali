# ZIRULI native Android client

Native Android application built with Kotlin and Jetpack Compose. The Android target is `native-android`; it does not use Flutter or a WebView.

## Current implementation

- Supabase email/password authentication and session restoration.
- Access tokens, refresh tokens, and OAuth PKCE verifier data are encrypted at rest with AES-GCM using an Android Keystore key; existing plaintext session preferences are migrated on first startup and cleared after the encrypted copy is saved.
- Direct conversations, groups, invite codes, and public user handles.
- Editable profile and notification-preview settings.
- One authenticated Supabase Realtime WebSocket subscribed to all known private conversation channels.
- New text messages are sent as non-persistent Realtime Broadcast events. They are not inserted into `public.messages`.
- Incoming text messages are stored locally in encrypted SQLite (AES-GCM, Android Keystore).
- Failed outgoing text/media stays in an encrypted device-local outbox. The user must tap **ارسال مجدد** after internet returns; **لغو ارسال** removes the local pending item.
- Media is copied to app-private internal storage and relayed as Realtime chunks (maximum 20 MB per file). New media is not uploaded to Supabase Storage.
- Delivery acknowledgements remove an item from the local outbox only after a receiving device confirms delivery.
- Local message history is not pruned to the latest 100 messages. Android removes app-private data when the app is uninstalled; Android backup is disabled.
- Existing historical messages and files remain readable, but new persistent message writes, message updates, attachment metadata inserts, and media uploads are blocked by Supabase policies.

## Important behavior and limitations

- The server is a live relay, not an offline mailbox. If the recipient is offline, the sender keeps the message/file locally and must retry when the recipient is online. No message content is queued on the server.
- Realtime payloads are protected in transit by TLS but are **not end-to-end encrypted yet**. A reviewed device-to-device key exchange and E2EE protocol remain required.
- The current Realtime connection is app-process based. Reliable lock-screen/background delivery and quick replies still require Firebase Cloud Messaging and a secured server-side sender.
- Reactions, editing/deleting new Realtime messages, read receipts, and full media preview/camera/microphone flows still need local-first implementations.
- Existing legacy rows in Supabase were not deleted. They remain read-only history; no destructive cleanup was performed.
- Supabase Dashboard setting **Realtime → Settings → Allow public access to channels** must be disabled to enforce private-channel-only access.
- The app has not yet passed a two-physical-device acceptance test. A successful CI build is not proof of live delivery.

## Build

Requires JDK 17, Android SDK 36, and Gradle 8.13.

From the `native-android` directory:

```bash
gradle :app:assembleDebug --no-daemon
```

GitHub Actions workflow: `.github/workflows/ziruli-android.yml`. It uploads `ziruli-debug-apk` as a workflow artifact.

Latest confirmed successful build for the current transport code:
- Workflow run: [52815212427](https://github.com/jmhayatshysaytsaz-max/xevrali/actions/runs/52815212427)
- Commit: `79cce1c4a5ae357fb502f256d0ca8e0c6ac2f9ce`

## Supabase migrations

The hosted ZIRULI project has the original schema/security migrations plus:
- Private member-scoped Realtime conversation-channel policies.
- Policies disabling new persistent message/media writes.

The first five baseline migrations were applied before their SQL files were added to this repository; they still need to be exported for a fully reproducible fresh deployment.

## Security

- Only the publishable key is included in the Android app.
- Never put a Supabase secret/service-role key or Firebase service credential in the APK or public repository.
- Private Realtime channels are authorized against conversation membership.
- Local text cache/outbox uses AES-GCM with an Android Keystore key. Media files are held in app-private storage.

## Voice and video calling (in progress)

- Added the native WebRTC Android SDK and a first one-to-one media engine for microphone/video tracks, offer/answer creation, ICE candidate exchange, mute, camera toggle, and camera switching.
- Added an allow-listed ephemeral signaling relay over the authenticated private conversation Realtime channel. Signaling events are not written to the messages table.
- The call engine and relay are foundations only: the incoming-call UI, call controls in the conversation screen, event-to-engine wiring, call timeout/busy handling, Android audio routing, and foreground-call lifecycle are not yet integrated.
- The current default ICE configuration uses public STUN for development. Production reliability requires authenticated TURN credentials supplied by a backend function; never embed TURN secrets in the APK.
- Do not describe calls as working until the UI/signaling integration is complete, a TURN path is configured, CI passes, and two physical Android devices complete audio/video tests.
