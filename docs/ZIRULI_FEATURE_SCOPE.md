# ZIRULI Messenger — agreed product scope

Product: **ZIRULI Messenger (زیرولی)**
Brand: **ZIRULI**
Publisher/developer: **BAHRAM DIGITAL (بهرام دیجیتال)**
Android package: `digital.bahram.ziruli`

This document records the user-approved behavior and is not a claim that every item is already implemented.

## 1. Native app and architecture
- The deliverable is a real native Android application built with Kotlin and Jetpack Compose, not a WebView or a website.
- GitHub contains the Android client and build workflow.
- Supabase is used for authentication, user profiles, required message routing, and backend services.
- Keep message/media content on the device wherever practical. A minimal encrypted server queue is the necessary exception for offline delivery.

## 2. Sign-in and account
- Sign in with the user's Gmail/email address and a separate ZIRULI account password.
- The latest user decision is to remove the Google sign-in button; do not present Google OAuth as the chosen sign-in method unless the user changes this decision.
- Email ownership verification and password recovery must use a verification flow when configured.
- Never store passwords as plaintext; use Supabase Auth.
- Keep the stable Supabase user UUID separate from the public username/handle.
- Public handle changes are limited to once every seven days.

## 3. User profile
- Each user has a profile with public handle, display/full name, avatar, and bio.
- Profile fields and online/last-seen visibility must respect the user's privacy settings.
- Other users can see only the profile information the owner permits.
- Provide profile view and edit entry points inside the app.

## 4. Chats and messages
- Support private one-to-one conversations and groups with invite codes.
- Display sender identity and message content clearly in the conversation.
- Support text messages and file attachments, with room for image, video, audio, and document previews.
- Keep delivery/read receipts, message reactions, editing and deletion of the sender's own messages.
- Show a useful empty state when there are no conversations or no messages.
- Refresh/sync messages when the app is online; replace the current six-second polling with a proper realtime path when available.

## 5. Offline delivery and local storage
- If the recipient is offline, queue the message temporarily on the server in encrypted form so it can be delivered later.
- The server should not need plaintext message content for routing.
- When the recipient reconnects, deliver and store the message on the device; after successful delivery acknowledgement, delete the temporary server copy according to the agreed retention policy.
- Store received messages and media locally on the phone as far as practical.
- This queue requires minimal routing metadata (recipient/sender IDs, timestamps, delivery state, and device routing token); this is the deliberate exception to keeping content local.

## 6. Notifications — selected appearance: lock-screen style #4
- Use the selected Samsung/Android lock-screen notification style (reference option 4).
- Notification should show sender name and avatar where Android permits, message preview, and received time.
- Tapping the notification opens the exact conversation.
- Provide a quick-reply action where Android and the app state permit it.
- Add a privacy setting to hide message text on the lock screen.
- The app obtains and registers its own FCM device token; users must never be asked to copy/paste a token.
- Request Android notification permission from the user at an appropriate time. Do not bypass the user's choice.
- Background push delivery requires Firebase Cloud Messaging setup and a valid `google-services.json` for package `digital.bahram.ziruli`; do not claim push is active until configured and tested.

## 7. App settings and publisher information
- Place settings and privacy controls inside the app's more-options/settings area.
- Include an About screen identifying BAHRAM DIGITAL as the developer/publisher and ZIRULI as the brand/product.
- Do not invent a developer contact email; use the real address supplied by the owner.

## 8. Implementation status at the time this scope was recorded
- Existing native client has initial Supabase sign-in, direct/group conversations, text/file sending, read receipts, reactions, editing/deletion, and handle changes.
- Profile columns already exist in Supabase: `handle`, `full_name`, `avatar_path`, `bio`, `presence`, `last_seen_at`, and `privacy`; the native profile UI still needs to be connected.
- The current native client still polls messages every six seconds.
- FCM push notifications, device-token registration, lock-screen privacy controls, and quick reply are not yet implemented.
- Current message/file handling still uses Supabase storage/database directly; encrypted temporary delivery queue and durable local message/media storage are not yet implemented.
- The current native sign-up UI does not yet complete email verification and password recovery.
- Do not mark any of these outstanding items complete without code changes and a successful build/test.
