# GConnect Firebase Push and Google Sign-in setup

This guide is for the existing GConnect Android app and existing Supabase project. Do not create a replacement Auth project, new user table, or a new sign-in system.

## 1. Firebase Android app configuration

The Android application ID is:

`digital.bahram.gconnect`

Register an Android app with this exact package name in the Firebase project. The Android project initializes Firebase with `FirebaseOptions` directly, so the current build does not depend on committing `google-services.json`.

Add these GitHub Actions repository secrets under **Settings → Secrets and variables → Actions → New repository secret**:

- `FIREBASE_APP_ID` — Firebase Android App ID for package `digital.bahram.gconnect`.
- `FIREBASE_API_KEY` — Firebase project's Android API key.
- `FIREBASE_PROJECT_ID` — exact Firebase project ID.
- `FIREBASE_SENDER_ID` — Firebase project's numeric sender/project number.

Do not place service-account private keys in GitHub source files or the APK.

## 2. FCM server credential in Supabase

The deployed function `gconnect-send-push` is active and requires a valid user JWT. It sends through Firebase Cloud Messaging HTTP v1 and reads the secret named `FCM_SERVICE_ACCOUNT_JSON`.

In Supabase Dashboard:

1. Open project `nbnymappdkxwtmyeheyu`.
2. Open **Edge Functions → Secrets** (direct page: [Edge Function Secrets](https://supabase.com/dashboard/project/nbnymappdkxwtmyeheyu/functions/secrets)).
3. Add a secret with key `FCM_SERVICE_ACCOUNT_JSON`.
4. Paste the complete service-account JSON created for the same Firebase project, then save.

Keep that JSON private. Never send it in chat, never commit it to GitHub, and never place it in Android BuildConfig. The function reads this value server-side; changes take effect without redeploying the function.

## 3. Device token registration

The Android client now registers a token through the authenticated RPC `gconnect_register_device_token` instead of directly deleting/inserting device rows. The server verifies that the requested user is the signed-in user and atomically transfers/refreshes the FCM token record for that app installation.

The app currently has no registered device tokens in the production table. This is expected until a built app is installed, opened with a signed-in account, and obtains an FCM token. Do not treat push as tested until a real notification is received on a second device.

## 4. Google OAuth provider

The Android app already uses Supabase Auth's Google authorization-code PKCE flow. Its exact app callback is:

`digital.bahram.gconnect://login-callback`

Configure the provider in the existing Supabase project:

1. In Google Cloud Console, create or select the Google Cloud project used for sign-in.
2. Configure the OAuth consent screen and create an OAuth 2.0 Client ID for a **Web application**.
3. Add this exact authorized redirect URI to the Google OAuth client:

   `https://nbnymappdkxwtmyeheyu.supabase.co/auth/v1/callback`

4. In Supabase Dashboard, open **Authentication → Sign In / Providers → Google**, enable Google, and enter the Google Client ID and Client Secret. Save.
5. In Supabase **Authentication → URL Configuration → Redirect URLs**, add the exact app callback:

   `digital.bahram.gconnect://login-callback`

6. Keep the Google Client Secret only in Supabase's provider settings. It must not be added to Android source, GitHub actions, or any app build.

The Android manifest already declares the `digital.bahram.gconnect://login-callback` deep link. The app validates that callback host/scheme and exchanges the one-time authorization code using the locally stored PKCE verifier.

## 5. Required live tests

After the secrets and provider configuration are saved:

- Install the same signed test build on two physical Android devices and sign into two distinct existing GConnect accounts.
- Confirm both accounts can complete Google sign-in and return to the app without creating an unexpected duplicate account.
- Confirm each device registers one current FCM token in `gconnect_devices`.
- Send a real message while the recipient app is backgrounded; verify notification title/body, correct conversation opening, lock-screen privacy, and muted/blocked settings.
- Repeat after rotating the FCM token or reinstalling the app.
- Do not mark the push or Google OAuth release gates complete until these checks pass.

## References

- Supabase Google sign-in: https://supabase.com/docs/guides/auth/social-sign-in/auth-google
- Supabase redirect URL allow-list: https://supabase.com/docs/guides/auth/redirect-urls
- Supabase Edge Function secrets: https://supabase.com/docs/guides/functions/secrets
