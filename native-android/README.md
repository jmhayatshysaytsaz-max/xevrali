# ZIRULI native Android client

This directory begins the Kotlin + Jetpack Compose Android client. Existing Flutter, web, and Express files remain untouched while the native client is migrated feature by feature.

## Build
Requires JDK 17, Android SDK 36, and Gradle 8.13.
```bash
gradle :app:assembleDebug
```
The GitHub Actions workflow `.github/workflows/ziruli-android.yml` builds and uploads a debug APK artifact.

## Supabase configuration
Provide Gradle properties `SUPABASE_URL` and `SUPABASE_PUBLISHABLE_KEY` at build time; never commit credentials. The publishable key is intended for client apps and must be protected by RLS. Never place a service-role or secret key in the Android app.

Current implementation includes email/password sign-up and sign-in against Supabase Auth. Gmail addresses can be used as email addresses; Google OAuth is not yet configured. The current screen is a foundation only and does not yet load conversations or messages.

## Remaining migration work
- Persist and refresh auth sessions; implement logout and account recovery.
- Add Google OAuth after Google OAuth client configuration is supplied.
- Map existing chat/group features to the Supabase schema and implement repositories.
- Add realtime subscriptions, media upload/download, and push notifications (requires Firebase/FCM project credentials).
- Port all remaining Flutter screens and behavior to native Compose.
- Run automated tests and a physical Galaxy A15 acceptance test.
