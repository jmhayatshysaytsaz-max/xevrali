# ZIRULI — Implementation and Acceptance Matrix

This is the single source of truth for completing the native Android messenger. It records requirements and evidence separately. A feature is not marked complete merely because a screen or database table exists.

## Product baseline

- Product: ZIRULI / زیورالی
- Brand: BAHRAM DIGITAL
- Native Android: Kotlin + Jetpack Compose; no Flutter or WebView in the Android client.
- Backend: existing Supabase project and existing Supabase Auth identities.
- Preserve the existing repository, database records, auth identities, and working features. Extend in place; do not replace the authentication system.
- Visual direction: simple, uncluttered, familiar Telegram-like conversation list; black/emerald brand accents.
- User ID/public code already exists. Do not add a separate username requirement.
- Do not create a release APK until implementation and code-level checks are complete. A successful compile is not proof of working login, realtime, push, calls, or multi-device behavior.

## Status vocabulary

- **Implemented (code):** native code exists, but may still need integration/acceptance tests.
- **Partial:** some path exists but behavior is incomplete or uses a temporary fallback.
- **Not implemented:** no complete native implementation is present.
- **External setup/test:** requires provider configuration, credentials, or real-device testing.

## 1. Account and authentication

- [x] Existing Supabase Auth is the only account system.
- [x] Email/password sign-in and sign-up code exists.
- [x] Cached session and refresh-token restoration code exists.
- [x] Google OAuth PKCE start/callback code exists.
- [ ] Verify OAuth redirect allow-list and Google provider credentials in Supabase/Google Cloud.
- [ ] Verify callback handling on Android with a real Google account and an existing account.
- [ ] Fix email sign-up behavior when Confirm Email is enabled; never imply a session exists when Supabase returns no access token.
- [ ] Add password recovery and password reset callback flow.
- [ ] Add account/profile management and explicit sign-out/device-session handling.
- [ ] Confirm transient network failures never erase a valid cached session.
- Acceptance: existing accounts can sign in; Google returns to the app and creates a valid session; no duplicate account/system is created.

## 2. Messaging

- [x] Conversation list and text message REST send/read code exists.
- [x] Own-message edit and soft-delete code exists.
- [x] Heart reaction code exists.
- [x] Read-receipt table and client write code exist.
- [ ] Replace six-second polling with authenticated Supabase Realtime subscriptions.
- [ ] Implement reply/quote using messages.reply_to_id.
- [ ] Implement forwarding using messages.forwarded_from_id.
- [ ] Show reliable sent/delivered/read states from receipts.
- [ ] Add typing and presence/last-seen updates with privacy enforcement.
- [ ] Add message search and pagination.
- [ ] Add voice recording and playback.
- Acceptance: two independent accounts on two devices can send/receive, reply, forward, react, edit/delete, and see correct receipts without manual refresh.

## 3. Media and files

- [x] Private Storage upload and signed-URL creation code exists for a restricted MIME list.
- [x] Image preview component exists.
- [ ] Add robust download/save-to-device flow with Android scoped storage.
- [ ] Add video playback and document preview.
- [ ] Add voice-note upload/playback.
- [ ] Add upload progress, retry/cancel, size/type validation and cleanup after failed uploads.
- [ ] Add media gallery per conversation.
- [ ] Add attachment cleanup rules that never delete the original message when clearing local downloads.
- Acceptance: photo/video/audio/document can be sent and received between two accounts and opened/saved safely.

## 4. Groups

- [x] Group creation, invite creation, join-by-invite, member loading and leave-group code exists.
- [x] Database has conversation_members roles/permissions and member_restrictions.
- [ ] Add UI and backend operations to promote/demote admins.
- [ ] Add member removal/ban and unban controls with role checks.
- [ ] Add group name, description and avatar editing.
- [ ] Add invite link sharing, expiration/revocation UI and invite management.
- [ ] Enforce restrictions for text/media/files/links in both UI and database policies.
- Acceptance: owner/admin/member permissions are enforced server-side, not only hidden in UI.

## 5. Calls and notifications

- [ ] Real audio calling (not a decorative button).
- [ ] Real video calling (not a decorative button).
- [ ] Firebase Cloud Messaging integration and notification token lifecycle.
- [ ] Background/terminated-app notification delivery.
- [ ] Per-conversation mute and global notification settings.
- [ ] Samsung lock-screen notification privacy controls.
- External setup/test: Firebase project, Android app registration, FCM credentials, notification channel and two-device testing.
- Acceptance: notifications arrive when app is backgrounded/closed; calls connect between two devices and handle permissions/network loss.

## 6. Offline behavior and security

- [x] Local text pending queue exists; queued messages are not uploaded until user taps retry.
- [ ] Persist queue transactionally and protect against duplicate retry after process death.
- [ ] Add explicit retry/cancel UI for queued attachments and voice notes.
- [ ] Verify connectivity before retry, preserve queue after app restart, and never auto-send queued content.
- [ ] Add end-to-end encryption design and implementation or clearly document transport/server-side protection limits; do not claim E2EE until verified.
- [ ] Audit RLS for every table and RPC; enforce block/restriction rules server-side.
- Acceptance: offline messages remain only on sender device until explicit retry; retry exactly once; cancel removes only local pending item.

## 7. Appearance and settings

- [x] Conversation-specific theme preference and menu/details foundation exists.
- [x] First-run runtime permission request foundation exists.
- [ ] Finish simple, uncluttered Telegram-like conversation list and consistent chat screen.
- [ ] Complete settings entry inside More Options.
- [ ] Implement privacy, notification, appearance, storage, account and device settings.
- [ ] Complete About page with Z logo and BAHRAM DIGITAL.
- [ ] Audit every visible button: working action, disabled state, or removed if not supported.
- Acceptance: no dead controls, no misleading success messages, layout remains usable on Galaxy A15.

## 8. Build and release verification

- [x] GitHub Actions debug APK workflow exists.
- [ ] Unit tests for auth parsing, queue behavior, and message state.
- [ ] Instrumented/UI smoke tests for navigation and critical controls.
- [ ] Build only after feature implementation and static/code checks.
- [ ] Verify APK artifact checksum and installability.
- [ ] Physical Galaxy A15 test and two-device acceptance test remain external.
- [ ] User handles final signing, AAB, icon, store metadata and publishing.
- Acceptance: build succeeds and the tested artifact corresponds to the reviewed commit.

## 9. Search (selected)

- [ ] Search messages, people, groups and files.
- [ ] Show result type, conversation and timestamp; open the exact result.
- [ ] Respect RLS and block/privacy settings.
- Acceptance: search results are relevant and only visible to the signed-in user.

## 10. Privacy (selected)

- [ ] Settings for profile photo visibility, last seen and online status.
- [ ] Store preferences in profiles.privacy and enforce them in server reads/realtime.
- [ ] Provide sensible defaults and explain what each option exposes.
- Acceptance: a second account cannot see fields disallowed by the profile owner.

## 11. Storage management (selected)

- [ ] Show local downloaded media usage and per-chat breakdown.
- [ ] Clear local downloaded copies without deleting cloud message metadata or original messages.
- [ ] Confirm before destructive local cleanup.
- Acceptance: clearing cache leaves message history intact and files can be downloaded again.

## 12. Group safety (selected)

- [x] Database includes member_restrictions structure.
- [ ] Admin UI to restrict message/media/file/link posting.
- [ ] Invite management and member moderation UI.
- [ ] Server-side checks for each restricted action.
- Acceptance: restricted members cannot bypass limits through direct API calls.

## 13. Reporting and blocking (selected)

- [x] User block table and initial block operation exist.
- [ ] Add report submission workflow, report reason and review queue.
- [ ] Add blocked-users management and unblock UI.
- [ ] Ensure blocked users cannot message or rejoin through invite paths.
- Acceptance: block/report controls are usable and enforced on server.

## Current verified repository/database observations

- Native source files currently present: AuthScreen, MainActivity, ChatHomeScreen, ConversationActions, MessageImagePreview, OfflineMessageQueue, SupabaseAuthClient, SupabaseMessagingClient.
- Supabase schema includes conversations, conversation_members, conversation_invites, conversation_preferences, messages, message_attachments, message_receipts, message_reactions, profiles, user_blocks, member_restrictions, polls, poll_options and poll_votes.
- Existing Supabase functions include direct/group conversation creation, invite create/join, leave_group, public-code generation/lookup/set and handle change.
- The current native client still uses polling rather than a Realtime websocket subscription.
- Password recovery, complete profile privacy UI, report workflow, admin restriction UI, FCM push, and real calling are not yet complete in the native client.
- Some baseline migrations were applied to the hosted project before all migration files were added to the repository. A fresh-project migration replay is not yet proven reproducible.
- The latest auth change serializes Google OAuth callback processing before cached-session refresh. This is a code-level correction only; it is not yet confirmed by a successful new build and real-device sign-in.

## Work rule

Do not mark a checkbox complete without code evidence and a corresponding test or clearly stated external acceptance requirement. Do not build or deliver a release APK while critical account, messaging, or visible-button checks remain open.
