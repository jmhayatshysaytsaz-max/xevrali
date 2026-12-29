# ZIRULI (زِورالی)

Messaging application by **BAHRAM DIGITAL**.

This repository currently contains:
- A Flutter Android/iOS client (Dart sources under `lib/`).
- An Express + WebSocket backend (`server.ts`, `store.ts`, `realtime.ts`, `media.ts`).
- A React/Vite web client.

## Flutter client

Run these commands from the repository root:

```bash
flutter pub get
flutter analyze
flutter test
flutter run --target lib/main.dart
```

Android release builds are not ready yet: the Android source/configuration files have been restored, but the Gradle wrapper files are still missing. Generate/restore the Gradle wrapper before running these commands:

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

The new `native-android/` directory is the Kotlin + Jetpack Compose migration target. It now contains a native sign-in/sign-up entry point and an initial Supabase-backed conversation/message screen. The previous Flutter, React/Vite, and Express code is retained as the feature reference during migration; it is not the final Android architecture.

A GitHub Actions workflow is provided at `.github/workflows/ziruli-android.yml` to build a debug APK artifact. A successful build and artifact have **not** yet been verified. Google OAuth, session refresh/recovery, realtime subscriptions, media, push notifications, complete feature parity, and device testing remain outstanding.
