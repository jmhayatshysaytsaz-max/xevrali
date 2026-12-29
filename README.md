# ZIRULI (زِورالی)

Messaging application by **BAHRAM DIGITAL**.

This repository contains the in-progress ZIRULI messaging application by BAHRAM DIGITAL. The target Android client is native Kotlin + Jetpack Compose in `native-android/`. Earlier Flutter, React/Vite, and Express code is retained as migration/reference material; it is not the selected native Android architecture.

## Legacy Flutter reference client

Run these commands from the repository root:

```bash
flutter pub get
flutter analyze
flutter test
flutter run --target lib/main.dart
```

The legacy Flutter release build is not the selected delivery path. Use the native Android build instructions in `native-android/README.md`.

```bash
flutter build apk --release
flutter build appbundle --release
```

## Backend

Install dependencies and start the API:

```bash
npm install
npm run start
```

The server listens on port 3000 by default. Set `PORT` to override it.
The optional Gemini endpoint requires `GEMINI_API_KEY`; never commit API keys.

Health check: `GET /api/health`.

## Web client

Start the Vite development server in a separate terminal:

```bash
npm run dev:web
```

Build the web client:

```bash
npm run build
```

## Data and uploads

The backend stores runtime data in the repository's `data/` directory.
Keep runtime data and secrets out of Git; back up production data before deployment.


## Native Android migration (in progress)

The `native-android/` directory is the Kotlin + Jetpack Compose Android client. The previous Flutter, React/Vite, and Express code is retained as reference material and is not the selected native Android architecture.

A GitHub Actions workflow is provided at `.github/workflows/ziruli-android.yml` to build a debug APK artifact. A successful build and artifact have **not** yet been verified. Google OAuth, password recovery, true realtime subscriptions, push notifications, full media preview/capture, remaining feature parity, and device testing remain outstanding.


### Native Android migration update

The native Kotlin + Jetpack Compose client now has an initial Supabase Auth flow, persisted session restoration, online text conversations, direct chats by public handle, group creation/invite joining, seven-day handle-change enforcement, read receipts, private attachment upload/download, own-message editing and soft deletion, heart reactions, and server-side sign-out. While a conversation is open, messages currently refresh by polling every six seconds; true Supabase Realtime and FCM push notifications are still pending.

The backend also includes hardening for profile handle cooldowns, group invite creation, banned-member rejoin prevention, profile column permissions, and safer RPC search paths. Three authenticated SECURITY DEFINER RPC warnings remain in the Supabase security advisor for the direct-chat, group-creation, and invite-join operations; these are intentional server-side atomic operations with authenticated-user checks, not a clean zero-warning security report.

The GitHub Actions workflow is configured to build a debug APK, but it has not yet been observed running successfully. No APK artifact is confirmed. The first five baseline Supabase migrations still need to be exported into this repository; nine later migration files now use the exact versions recorded in the hosted database.
