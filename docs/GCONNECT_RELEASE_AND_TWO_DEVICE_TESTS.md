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

## Release signing gate

The Android release build now requires all four GitHub Actions secrets below. No signing key or APK is committed to this repository.

- `GCONNECT_KEYSTORE_BASE64`: one-line Base64 encoding of the dedicated GConnect release keystore.
- `GCONNECT_KEYSTORE_PASSWORD`: keystore password.
- `GCONNECT_KEY_ALIAS`: key alias inside the keystore.
- `GCONNECT_KEY_PASSWORD`: key password.

Keep the original keystore and passwords in a safe private location. Losing the keystore can prevent future updates from being signed with the same app identity. Never commit the keystore or put passwords in source code, chat, or workflow logs.

The workflow `GConnect Signed Release APK (manual only)` is manual-only. It must not be run until the four signing secrets are configured and the two-device gate plus Firebase/Google sign-in prerequisites are verified. It removes the temporary decoded keystore after the build.
