# Security Summary

| Reviewed Files |
| :--- |
| `server.ts` |
| `server/store.ts` |
| `server/media.ts` |
| `server/realtime.ts` |
| `flutter_app/lib/services/ws_service.dart` |
| `flutter_app/lib/services/api_service.dart` |
| `flutter_app/lib/state/chat_store.dart` |
| `flutter_app/lib/screens/status_screen.dart` |
| `flutter_app/lib/screens/settings_screens.dart` |
| `flutter_app/android/app/src/main/AndroidManifest.xml` |

| Issues Resolved | Risk | Fix Applied |
| :--- | :--- | :--- |
| Missing HTTP rate limiting on auth, uploads, and AI proxy routes | High | Added per-IP sliding-window rate limiters on `/api/auth/login`, `/api/auth/register`, `/api/media/upload`, and `/api/chat` returning HTTP 429 on abuse. |
| Prototype-property token lookup & unbounded non-expiring sessions | Medium | Replaced raw `store.sessions[token]` checks with `resolveSessionUserId` using `Object.prototype.hasOwnProperty`, minimum token length validation, 30-day session expiration, and a 20-session-per-user cap (`issueSession`). |
| Missing security headers & un-sandboxed media responses | Medium | Added `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, and `Referrer-Policy: no-referrer` on `/api/*`, plus `Content-Security-Policy: default-src 'none'; sandbox` on `/api/media/:filename`. |
| Arbitrary `data:` URLs allowed in attachments and unverified Base64 images in statuses | Medium | Restricted `sanitizeAttachment` `data:` URLs to safe media/document MIME prefixes (blocking `data:text/html` and `data:image/svg+xml`); updated `POST /api/statuses` to persist `data:image/` payloads through magic-byte verification (`saveDataUrlAsMedia`) and strictly validate `/api/media/*`, `https://`, and `#RRGGBB` colors. |
| Missing validation on contact block, chat mute, avatar URLs, and call logs | Medium | Enforced 8-digit/self/AI exclusion and canonical ID resolution on `POST /api/contacts/:id1/block`, membership/target validation on `POST /api/chats/:contactId/mute`, strict `https://` or `/api/media/*` URL checks on user/group avatars and call avatars, and clamped call duration to `[0, 86400]`. |
| Inconsistent secondary ID (`id2`) resolution across DM endpoints | Low | Added `resolveCanonicalPeerId` and applied it consistently in `GET /api/messages`, `GET /api/messages/search`, `resolveAuthorizedRoom`, `setPinnedMessage`, and `handleMessageRead`. |
| Non-cryptographic 8-digit ID generation and lack of backup recovery on `store.json` | Low | Switched `generateUniqueEightDigitId` to `crypto.randomInt` and added `.bak` snapshot copying + fallback recovery in `saveStore` / `loadStore`. |
| WebSocket reconnect race, broken network status images, and Flutter 3.22 API mismatch | Low | Added `_connectGen` race guard in `WsService`, enabled `/api/media/*` upload & `Image.network` rendering in `StatusComposerScreen`/`StatusViewerScreen`, wrapped `StarredMessagesScreen` in `AnimatedBuilder`, and replaced `.withValues(alpha:)` with `.withAlpha(...)`. |

| Safeguards Verified |
| :--- |
| Password hashing uses `crypto.scryptSync` with per-user 16-byte random salt and `crypto.timingSafeEqual` verification. |
| Uploaded avatars and images require JPEG/PNG/WebP/GIF magic-byte signatures, blocking spoofed SVG/HTML payloads (`HTTP 400`). |
| Media reads resolve via `path.basename` and `UPLOADS_DIR + path.sep` containment (`resolveSafeUploadedFile`). |
| Group/channel management, message edits, reactions, pinning, polls, and deletions enforce participant, sender, and admin/owner authorization on both HTTP and WebSocket paths (`HTTP 403` / WS `FORBIDDEN`). |
| All API secrets remain server-side (`process.env.GEMINI_API_KEY`) and WebSocket handshakes enforce token authentication and per-user/per-IP connection limits. |

## PoC Verification

All backend integration and security regression assertions executed directly against the running Express + WebSocket server (`http://127.0.0.1:3000`) and exited cleanly (`ALL_BACKEND_E2E_AND_SECURITY_TESTS_PASSED`):

1. **Prototype Session Guard & Rate Limiting**: Sending `Authorization: Bearer constructor` / `toString` / `__proto__` to `GET /api/sync` and `/ws` returned `HTTP 401` and rejected WebSocket upgrades. Sending >30 rapid requests to `POST /api/auth/login` triggered `HTTP 429`.
2. **Attachment & Media Upload Hardening**: Submitting a `data:text/html` message attachment returned `HTTP 400`. Uploading `<svg><script>1</script></svg>` to `POST /api/groups/:id/avatar` or `data:image/svg+xml` to `POST /api/statuses` returned `HTTP 400`. Uploading a valid PNG returned `/api/media/<file>.png`, and fetching it verified `Content-Security-Policy: default-src 'none'; sandbox` and `X-Content-Type-Options: nosniff`.
3. **Authorization & Multi-User Real-Time Flow**: Verified non-sender message edit (`HTTP 403`), non-participant reaction (`HTTP 403`), non-admin group avatar upload (`HTTP 403`), and non-member poll vote (`HTTP 403`). Verified secondary ID (`id2`) DM messaging, `GET /api/messages` and `/api/messages/search` retrieval, read receipts obeying `privacy.readReceipts`, typing indicators, replies, reactions, polls, invite link join/revoke, block/mute validation, and call record sanitization.
4. **TypeScript & Production Web Build**: `npx tsc --noEmit` and `npm run build` (`vite build`) both passed cleanly after all edits.
5. **Flutter Tooling Scope**: `flutter` and `dart` SDKs are not installed in this Linux container, so `flutter analyze`, `flutter test`, and native APK/AAB/IPA builds were not executed here.
