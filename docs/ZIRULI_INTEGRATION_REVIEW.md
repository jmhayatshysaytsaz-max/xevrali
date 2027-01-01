# ZIRULI integration review

Target branch: `main`
Integration source: `feature/ziruli-complete-v1`

## Preserved foundations
- Native Kotlin + Jetpack Compose Android application.
- Existing Supabase project, Auth identities, and session restoration.
- Existing conversation, message, group, invite, and attachment data model.

## Integrated native capabilities in source
- Realtime subscription with fallback refresh.
- Reply, forward, reactions, read receipts, edit and soft-delete.
- Image/video/document/voice attachment paths and local download management.
- Explicit-retry encrypted offline message and attachment queues.
- Group roles, moderation, restrictions, invite management.
- Profile/privacy controls, block/report flows and settings.
- Audio/video call signaling and WebRTC client foundations.
- FCM registration and push-delivery function integration.

## Release blockers / external acceptance
- Firebase client values and the FCM service-account secret must be configured before push delivery can operate.
- TURN relay credentials are required for reliable calls across restrictive NAT/mobile networks.
- Google OAuth provider/redirect settings and real-account callback must be verified.
- Run two-account/two-device acceptance tests, including Galaxy A15, permissions, background notifications, calls, offline retry/cancel, and media.
- Review Supabase migration deployment against the already-hosted schema before applying any new migration.
- E2EE is not implemented; do not describe the current transport/RLS and local queue encryption as end-to-end encryption.
- The implementation matrix in `docs/ZIRULI_IMPLEMENTATION_MATRIX.md` is the release checklist. A successful CI build is not proof of production readiness.

## Build artifact
CI must build the exact integration commit and upload its APK artifact before it is offered as the new test APK.
