# ZIRULI Messenger — agreed product scope and implementation status

Product: **ZIRULI Messenger (زیرولی)**
Brand: **ZIRULI**
Publisher/developer: **BAHRAM DIGITAL (بهرام دیجیتال)**
Android package: `digital.bahram.ziruli`

This document records the agreed behavior. It distinguishes implemented code from work that still needs device testing.

## 1. Native app and architecture
- Deliver a real native Android app built with Kotlin and Jetpack Compose, not a WebView or website.
- GitHub contains the Android client and build workflow.
- Supabase is used for authentication, user profiles, conversation membership, invites, and private Realtime routing.
- The server must not persist new message text or media. It relays messages live and does not act as an offline mailbox.
- New messages and media are stored on the participating phones.

## 2. Sign-in and account
- Sign in with a Gmail/email address and a separate ZIRULI account password.
- The latest user decision is to remove the Google sign-in button unless the user changes this decision.
- Never store passwords as plaintext; use Supabase Auth.
- Keep the stable Supabase user UUID separate from the public username/handle.
- Public handle changes are limited to once every seven days.

## 3. User profile
- Each user has a profile with public handle, display/full name, avatar, and bio.
- Profile fields and online/last-seen visibility must respect privacy settings.
- Other users can see only the profile information the owner permits.
- Provide profile view and edit entry points inside the app.

## 4. Chats and messages
- Support private one-to-one conversations and groups with invite codes.
- Subscribe to every known conversation through one authenticated Realtime WebSocket per app session.
- Relay new text messages through non-persistent private Realtime Broadcast events.
- The receiver stores the message in its own local encrypted SQLite store.
- A delivery acknowledgement is sent only after the receiving device stores the message.
- Existing legacy server messages remain readable, but no new messages are inserted into the server messages table.
- Read receipts, reactions, editing/deleting of new Realtime messages, and full media preview/camera/microphone flows still require local-first implementation.

## 5. Offline delivery and local storage
- If the sender has no internet, the message stays only on the sender's phone. The UI shows red **ارسال نشد**.
- When internet returns, show **ارسال مجدد** and **لغو ارسال**. Sending happens only when the user taps Retry; Cancel removes the local pending item.
- If the recipient is offline, Realtime cannot deliver to that device and the server does not queue the message. The sender retains it locally and must retry when the recipient is online.
- The local outbox is encrypted with AES-GCM using an Android Keystore key.
- Message history is stored locally without the previous 100-message pruning.
- Media is copied to app-private internal storage and relayed in Realtime chunks, with a 20 MB per-file limit. No new media is uploaded to Supabase Storage.
- Uninstalling the app removes local history and media. Android backup is disabled; there is no cloud chat backup.
- Existing legacy message/media rows were not deleted and remain read-only history.

## 6. Notifications — selected appearance: lock-screen style #4
- Use the selected Samsung/Android lock-screen notification style.
- Provide sender identity, preview, received time, notification tap-through, and quick reply where supported.
- Provide a privacy setting to hide message text on the lock screen.
- The app obtains and registers its own FCM device token; users must never copy/paste a token.
- FCM background delivery and quick reply are not implemented yet. Do not claim push is active until Firebase configuration and real-device tests pass.

## 7. App settings and publisher information
- Place settings and privacy controls inside the app's more-options/settings area.
- Include an About screen identifying BAHRAM DIGITAL as the developer/publisher and ZIRULI as the brand/product.
- Do not invent a developer contact email.

## 8. Security and rollout requirements
- Realtime channels are private and authorized by conversation membership.
- Disable **Supabase Dashboard → Realtime → Settings → Allow public access to channels** before release.
- Realtime payloads use TLS but are not end-to-end encrypted yet. A reviewed device-to-device key exchange and E2EE protocol remain required.
- Do not place service-role or Firebase service credentials in the Android app or public repository.
- The first five baseline Supabase migrations still need to be exported into this repository for reproducible fresh deployment.
- Keep the PR as a draft until CI and two-physical-device tests pass. Do not merge to `main` prematurely.

## 9. Verified status
- Current code includes local failed-message outbox, private Realtime transport for all known conversations, local media chunk transfer, and server write restrictions.
- Current latest CI build succeeded: [workflow run 52815212427](https://github.com/jmhayatshysaytsaz-max/xevrali/actions/runs/52815212427).
- Live two-device message delivery, media round-trip, offline/retry behavior, private-channel authorization, background notifications, and E2EE are not yet verified.
