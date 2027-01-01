# GConnect Messenger — Firebase push and call notification setup

The Android app and Supabase Edge Function now contain the FCM integration path. Push delivery remains inactive until the Firebase project values and server service-account secret are configured.

## Firebase Android app values

1. Create or open the Firebase project used by GConnect Messenger.
2. Add an Android app with package name `digital.bahram.gconnect` (the Android `applicationId`).
3. Enable Firebase Cloud Messaging for the project.
4. Copy these four values from the Firebase Android app/project settings:
   - `FIREBASE_APP_ID` — Android app ID (not the package name).
   - `FIREBASE_API_KEY` — Firebase Web API key.
   - `FIREBASE_PROJECT_ID` — Firebase project ID.
   - `FIREBASE_SENDER_ID` — project number / messaging sender ID.
5. Add them as GitHub Actions repository secrets with exactly those names. Both validation and manual Android build workflows pass them as Gradle properties. The values are identifiers used by the client SDK; never put a service-account private key in the Android app.

## FCM server credential

1. In Google Cloud for the same Firebase project, enable the Firebase Cloud Messaging API.
2. Create a dedicated service account with permission to send FCM messages (Firebase Cloud Messaging API Admin / `cloudmessaging.messages.create`).
3. Generate a JSON key for that service account.
4. In Supabase Dashboard → Project Settings → Edge Functions → Secrets, add:
   - Name: `FCM_SERVICE_ACCOUNT_JSON`
   - Value: the complete service-account JSON.
5. Never commit the JSON key to GitHub or include it in the Android APK.

The deployed function is `gconnect-send-push` and requires a valid Supabase user JWT. It uses only the isolated `gconnect_*` tables and does not replace the legacy ZIRULI push function. It uses Supabase's Edge Function service-role environment internally to read recipients and preferences. It sends message and incoming-call data messages, excludes blocked/muted recipients, honors the global notification toggle, and applies message-preview and lock-screen privacy settings.

## Android behavior

- The app registers the FCM token against `public.gconnect_devices` using the signed-in Supabase session.
- Tokens are scoped to the current GConnect account and device; sign-out removes the registered token.
- Android notifications use private lock-screen visibility by default; users can hide lock-screen content and message previews from the in-app privacy settings.
- Incoming-call push opens GConnect Messenger. Once the app is foregrounded, the existing authenticated call-signaling poll displays the incoming-call prompt.
- Android force-stop is a platform restriction: after the user force-stops the app in system settings, Android may suppress FCM delivery until the app is opened again. Do not promise wake-up from force-stop.

## Acceptance checks still required

- Add the Firebase values and server secret above.
- The current GitHub Actions logs show all four Firebase client values are empty. Add the Firebase values above before producing a push-enabled APK. Install a build containing those values on two separate Android devices.
- Verify message delivery with the recipient app foregrounded, backgrounded, and swiped away.
- Verify incoming audio/video call notifications, notification tap behavior, notification permission denial, mute, block, preview privacy, and lock-screen privacy.
- Check FCM delivery logs and remove invalid device tokens.

Until those steps pass, the GConnect function and client dispatch path are implemented and deployed, but FCM delivery is not verified as operational.
