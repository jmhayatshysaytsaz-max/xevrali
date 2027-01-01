# GConnect release and two-device verification

This checklist is intentionally a manual gate. A successful Android compile is not proof of live messaging, push delivery, or WebRTC behavior.

## Two-device end-to-end test gate

Use two physical Android devices and two distinct GConnect accounts. Record the app version, Android version, network type, and result for each check.

- [ ] Both accounts sign in without creating replacement accounts; each has its own permanent 8-digit public ID.
- [ ] Account A opens a direct conversation with B; both see the same conversation.
- [ ] Send text in both directions with the receiver foregrounded, backgrounded, and after reopening the app.
- [ ] Verify sent, delivered, and read states update on the correct device.
- [ ] Reply, edit, delete, react, and forward; verify the result on both devices and confirm another user's message cannot be edited/deleted by the wrong account.
- [ ] Send and receive image, video, audio/voice, and document attachments; verify file size/type rejection and that downloaded files open.
- [ ] Verify message push notifications with app foregrounded, backgrounded, and swiped away; tap each notification and confirm it opens the correct conversation.
- [ ] Verify lock-screen preview/privacy settings and muted/blocked conversation behavior.
- [ ] Start audio and video calls; test answer, reject, end, microphone/camera permissions, and return from background.
- [ ] Repeat calls on the same Wi-Fi and across different networks (Wi-Fi to mobile data). Record any ICE/TURN failure.
- [ ] Create a group and a channel; verify member/admin permissions, invite joining, and channel publish restrictions.

A check is complete only when observed on both devices. Do not mark push as verified until Firebase app configuration, FCM credentials, and a real push are confirmed.

## Media forwarding implementation

Media forwarding now uploads a fresh copy to the destination conversation and calls `gconnect_register_forwarded_attachment`. The server validates source and destination membership, block state for direct conversations, channel publishing role, group media/file restrictions, source attachment existence, size, and destination object-path ownership. The new message retains `forwarded_from_id` and copies the original MIME type and byte size from trusted attachment metadata. This code still requires two-device verification for image, video, audio/voice, and document files.

## Firebase and Google sign-in configuration

See `docs/GCONNECT_FIREBASE_AND_GOOGLE_SETUP.md` for the step-by-step dashboard setup. Device tokens are now registered through the authenticated `gconnect_register_device_token` RPC, which validates `auth.uid()` and performs an atomic token refresh/ownership transfer. A successful RPC grant check is not proof of device push delivery; there are currently no registered device tokens until the app is installed and signed in.

## TURN build configuration

The Android Gradle build accepts these protected GitHub Actions secrets:

- `TURN_URL` or `TURN_URLS`: one or more `turn:` / `turns:` endpoints (comma- or semicolon-separated in `TURN_URLS`).
- `TURN_USERNAME` and `TURN_PASSWORD`: credentials supplied by the selected TURN operator.
- Repository variable `TURN_ONLY`: set to `true` only after a working TURN endpoint is configured; otherwise keep it unset or `false`.

These values are passed to both validation and manual release builds. The project does not select, provision, or pay for a TURN provider. Without a real TURN endpoint, calls continue using STUN where possible and may fail on restrictive networks.

## Remaining release blockers (do not skip)

- [ ] Verify media forwarding on two physical devices for image, video, audio/voice, and documents. The Android client now downloads the source attachment through a signed URL and re-uploads it into the destination conversation; server authorization, size/type limits, and channel/block restrictions still need live verification.
- [ ] Configure and verify Firebase Android app values and the Supabase FCM service-account secret; send a real push notification.
- [ ] Configure and verify Google OAuth provider settings and the Android redirect URI `digital.bahram.gconnect://login-callback`.
- [ ] Supply a TURN service URL, username, and credential through protected build secrets/properties, then test calls across Wi-Fi and mobile networks. STUN-only connectivity is not reliable behind every NAT; no TURN provider is selected or provisioned yet.
- [ ] Verify the admin report queue with the actual super-admin account, including list, filters, refresh, and status changes.
- [ ] Complete the full two-device end-to-end checklist above, including account, chat, group, channel, receipts, media, notifications, and calls.
- [ ] Decide and implement a reviewed end-to-end encryption design before claiming WhatsApp-equivalent E2EE; current messaging must not be described as end-to-end encrypted.
- [ ] Configure the four release-signing secrets below, then create and verify the signed release APK/AAB only after explicit approval.

## Release signing gate

The Android release build now requires all four GitHub Actions secrets below. No signing key or APK is committed to this repository.

- `GCONNECT_KEYSTORE_BASE64`: one-line Base64 encoding of the dedicated GConnect release keystore.
- `GCONNECT_KEYSTORE_PASSWORD`: keystore password.
- `GCONNECT_KEY_ALIAS`: key alias inside the keystore.
- `GCONNECT_KEY_PASSWORD`: key password.

Keep the original keystore and passwords in a safe private location. Losing the keystore can prevent future updates from being signed with the same app identity. Never commit the keystore or put passwords in source code, chat, or workflow logs.

The workflow `GConnect Signed Release APK (manual only)` is manual-only. It must not be run until the four signing secrets are configured and the two-device gate plus Firebase/Google sign-in prerequisites are verified. It removes the temporary decoded keystore after the build.
