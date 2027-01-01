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
- [x] Add password recovery and password reset callback flow in native auth client; provider redirect and real email delivery need external acceptance test.
- [x] Add profile name, bio and avatar editing plus explicit sign-out; password change is supported by auth client but is not yet surfaced in the account screen.
- [ ] Confirm transient network failures never erase a valid cached session.
- Acceptance: existing accounts can sign in; Google returns to the app and creates a valid session; no duplicate account/system is created.

## 2. Messaging

- [x] Conversation list and text message REST send/read code exists.
- [x] Own-message edit and soft-delete code exists.
- [x] Heart reaction code exists.
- [x] Read-receipt table and client write code exist.
- [x] Add authenticated Supabase Realtime subscriptions with a slower fallback refresh; connection/reconnect behavior still needs device acceptance testing.
- [x] Implement reply/quote using messages.reply_to_id.
- [x] Implement forwarding using messages.forwarded_from_id; media is copied into the destination conversation's storage path.
- [x] Load receipt rows and show sent/delivered/read indicators; multi-device acceptance remains.
- [ ] Add typing and presence/last-seen updates with privacy enforcement.
- [ ] Add message search and pagination.
- [x] Add native AAC voice recording and upload as voice messages; playback currently opens the device's media handler and needs device testing.
- Acceptance: two independent accounts on two devices can send/receive, reply, forward, react, edit/delete, and see correct receipts without manual refresh.

## 3. Media and files

- [x] Private Storage upload and signed-URL creation code exists for a restricted MIME list and size cap.
- [x] Image preview component exists; native inline video playback added.
- [x] Storage Access Framework save-to-device flow and tracked local-download accounting/cleanup are integrated.
- [x] Add inline native video playback for video attachments; supported document types can be opened through Android's installed document handler and saved through the Storage Access Framework (embedded PDF rendering remains partial).
- [x] Add voice-note recording/upload and in-app playback.
- [x] Enforce a 20 MB attachment limit and MIME allow-list; infer image/video/audio message type from MIME and remove uploaded Storage objects / message rows when later attachment registration fails.
- [x] Add a bounded per-conversation media gallery (up to 500 most recent attachments).
- [x] Keep local-download cleanup separate from cloud message/attachment records; clearing local copies does not delete original messages.
- [ ] Add byte-level upload progress and resumable/cancel controls; failed-upload cleanup exists, but interrupted uploads are not resumable.
- Acceptance: photo/video/audio/document can be sent and received between two accounts and opened/saved safely.

## 4. Groups

- [x] Group creation, invite creation, join-by-invite, member loading and leave-group code exists.
- [x] Database has conversation_members roles/permissions and member_restrictions.
- [x] Add owner-controlled promote/demote operations with server-side role checks.
- [x] Add remove/ban/unban operations with server-side role checks.
- [x] Add group avatar upload for owners/admins using private Storage and the existing server-side conversation-admin update policy; device visibility test remains.
- [x] Add group name and description editing for admins.
- [x] Add invite sharing and revoke-active-invites controls.
- [x] Add server-validated expiring invite codes (default 7 days; supported range 1–720 hours) while retaining the legacy invite RPC for older clients.
- [x] Enforce restrictions for text/media/files/links in UI and database triggers for both groups and channels.
- Acceptance: owner/admin/member permissions are enforced server-side, not only hidden in UI.

## 5. Calls and notifications

- [x] Implement native 1:1 audio calls with Supabase SDP/ICE signaling, WebRTC audio track, incoming-call prompt, accept/reject, microphone mute, hang-up, unanswered-call timeout, stale-call recovery and active-call deduplication. Build and two-device network acceptance remain external.
- [x] Implement native 1:1 video calls with Camera2 capture, local/remote video rendering, camera toggle and speaker routing. Build, TURN relay credentials and two-device acceptance remain external.
- [x] Add an Android microphone/camera foreground service with an ongoing call notification to keep an already-started call alive while the app is backgrounded; background incoming-call ringing still requires FCM.
- [x] Add Firebase Messaging SDK integration, optional Firebase app initialization, FCM token refresh persistence, authenticated token registration, and sign-out token removal.
- [x] Add a deployed JWT-protected Supabase Edge Function for message and incoming-call FCM data pushes; Android handles foreground/background notification rendering and notification taps.
- [x] Per-conversation mute and global notification preference are enforced by the push function before sending.
- [x] Add message-preview and lock-screen visibility controls; Android channels use private/secret lock-screen visibility.
- External setup/test: FCM is not yet operational until Firebase Android app values are added as GitHub secrets and the FCM service-account JSON is added as the Supabase Edge Function secret `FCM_SERVICE_ACCOUNT_JSON`. The Edge Function currently returns 503 when that secret is absent. Two-device foreground/background/terminated acceptance is still required. Android force-stop may suppress delivery until the app is opened again. TURN URL/username/password are optional Gradle properties; without a TURN relay, some carrier/NAT combinations may fail.
- Acceptance: notifications arrive when app is backgrounded/closed; calls connect between two devices and handle permissions/network loss.

## 6. Offline behavior and security

- [x] Local text pending queue exists; queued messages are not uploaded until user taps retry.
- [x] Persist queue changes synchronously and use stable client message IDs plus a unique database index to prevent duplicate text-message retries after process interruption.
- [x] Add an encrypted app-private AES-GCM queue for offline attachments and voice notes, with explicit retry/cancel controls; bytes are not uploaded until the user taps retry.
- [x] Encrypt pending text-message queue contents at rest with an Android Keystore AES-GCM key; preserve/migrate older local queue entries.
- [x] Verify connectivity before retry, persist queues across app restarts, and never auto-send queued text or attachments.
- [ ] End-to-end encryption is not implemented. Transport uses TLS and server-side access is constrained by Supabase Auth/RLS, but the server can access message content; do not claim E2EE.
- [ ] Complete a full table/RPC RLS audit. Existing block and group-restriction rules are enforced server-side, but a full audit and independent security test remain.
- Acceptance: offline text and attachment/voice content remains encrypted only on sender device until explicit retry; text and media retries use stable client IDs to avoid duplicates; cancel removes only local pending item.

## 7. Appearance and settings

- [x] Conversation-specific theme preference and menu/details foundation exists.
- [x] First-run runtime permission request foundation exists.
- [ ] Finish simple, uncluttered Telegram-like conversation list and consistent chat screen.
- [x] Settings entry remains inside More Options; profile, privacy, notification preference, blocked-user and storage controls are present.
- [ ] Complete notification delivery/channel controls, full account security controls, and device-specific settings. Profile, privacy, theme, storage and notification preference controls are implemented.
- [x] About page includes Z logo and BAHRAM DIGITAL.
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

- [ ] Search messages and conversation names are implemented; global people/group/file search and exact result navigation remain.
- [ ] Show result type, conversation and timestamp; open the exact result.
- [ ] Respect RLS and block/privacy settings.
- Acceptance: search results are relevant and only visible to the signed-in user.

## 10. Privacy (selected)

- [x] Settings for profile photo visibility, last seen and online status are stored; profile avatar Storage read policy now enforces everyone/contacts/nobody (contacts = shared direct conversation).
- [x] Store preferences in profiles.privacy; restrict direct sensitive-column reads and expose a privacy-filtered profile RPC. Realtime privacy behavior still needs a second-account test.
- [ ] Provide sensible defaults and explain what each option exposes.
- Acceptance: a second account cannot see fields disallowed by the profile owner.

## 11. Storage management (selected)

- [x] Show tracked downloaded media usage and per-chat breakdown.
- [x] Clear tracked local downloaded copies without deleting cloud message metadata or original messages.
- [x] Confirm before destructive local cleanup.
- Acceptance: clearing cache leaves message history intact and files can be downloaded again.

## 12. Group safety (selected)

- [x] Database includes member_restrictions structure.
- [x] Add admin UI to apply/remove member restrictions.
- [x] Invite management and member moderation UI are present; confirm complete admin/member flows on two devices.
- [x] Add database trigger checks for text, media, files and links.
- Acceptance: restricted members cannot bypass limits through direct API calls.

## 13. Reporting and blocking (selected)

- [x] User block table and initial block operation exist.
- [x] Add report submission UI and reason storage. Admin-only review RPCs and native review queue UI are implemented; a trusted server-side app_metadata role=admin claim is required.
- [x] Add blocked-users list and unblock UI.
- [x] Enforce message blocking and reject invite joins when a block exists.
- Acceptance: block/report controls are usable and enforced on server.

## Current verified repository/database observations

- Native source files include AuthScreen, MainActivity, ChatHomeScreen, ConversationActions, MessageImagePreview, OfflineMessageQueue, SupabaseAuthClient, SupabaseMessagingClient, CallSignalingClient, WebRtcCallEngine, WebRtcCallCoordinator, ZiruliCallForegroundService and native call dialogs/video surface.
- Supabase schema includes conversations, conversation_members, conversation_invites, conversation_preferences, messages, message_attachments, message_receipts, message_reactions, profiles, user_blocks, member_restrictions, polls, poll_options and poll_votes.
- Existing Supabase functions include direct/group conversation creation, invite create/join, leave_group, public-code generation/lookup/set and handle change.
- The current native client has an authenticated Supabase Realtime websocket subscription with a 30-second polling fallback; reconnect behavior still needs device acceptance testing.
- WebRTC signaling tables (ziruli_calls and ziruli_call_ice_candidates), participant RLS, call-update guard trigger and duplicate-active-call index are applied in hosted Supabase and represented by migration files in this branch. Native audio/video call UI is integrated into direct chats with incoming prompt, caller profile name, accept/reject, mic/camera controls, local/remote video surfaces, hang-up, unanswered timeout and stale-call cleanup. The branch has not been compiled or tested on two devices. STUN is configured by default; TURN properties are supported but no relay credentials are configured.
- Password recovery, profile privacy controls, report submission/review UI, group restrictions and avatar controls exist in code. FCM push delivery and real audio/video calling remain blocked on provider configuration and integration.
- Some baseline migrations were applied to the hosted project before all migration files were added to the repository. A fresh-project migration replay is not yet proven reproducible.
- The latest auth change serializes Google OAuth callback processing before cached-session refresh. This is a code-level correction only; it is not yet confirmed by a successful new build and real-device sign-in.

## Work rule

Do not mark a checkbox complete without code evidence and a corresponding test or clearly stated external acceptance requirement. Do not build or deliver a release APK while critical account, messaging, or visible-button checks remain open.


## Implementation log — 2026-12-31

- Applied Supabase migrations for privacy-filtered profile reads, group restriction URL matching, blocked-user invite rejection, role-checked group moderation, and idempotent client message IDs. The hosted database reports each migration as successful.
- Added native code for reply, forwarding (including media copy), receipts, voice recording/upload, save-to-device, group moderation and invite management, report submission, blocked-user management, password recovery, authenticated Realtime subscriptions, idempotent offline text retries, and per-chat local download management.
- Changed the native Android workflow to manual dispatch only so feature pushes do not create premature APK artifacts. A previous automatic CI run passed on an earlier commit; the latest additions have not yet been compiled.
- New work: fixed malformed Compose group-details screen; added group avatar upload; added profile name/bio/avatar settings; added global notification preference persistence; added admin-only report-review RPCs and native queue UI; enforced profile-avatar Storage visibility; optimized report RLS auth.uid() evaluation. DB checks confirmed the new RPCs, columns and avatar policy exist.
- Still outstanding: FCM delivery and token lifecycle require Firebase project configuration; background/terminated-app incoming-call delivery is not implemented; TURN relay credentials are not configured; E2EE is not implemented; queued media/voice retry is not implemented; video/document in-app preview and media gallery remain partial; contacts-based privacy currently uses shared direct conversations as the contact proxy; admin review requires a trusted admin app_metadata claim; current HEAD has not yet been compiled; real-device and two-account tests remain external.


## Implementation log — additional work (2026-12-31)

- Fixed a malformed Compose block in ConversationActions.kt that would have prevented compilation; restored the group details header and moved group edit controls to a valid composable location.
- Added group avatar upload from the native group info page. The upload path is constrained to the current conversation and authenticated uploader; the conversation update is still governed by the database's owner/admin policy.
- Added profile display-name and bio editing, profile avatar upload, global notification preference toggle, and persistence of notification/read-receipt preferences without overwriting existing privacy keys.
- Added secure report-review fields, index, admin-only list/update RPCs, and native report queue UI. RPCs require JWT app_metadata.role = 'admin'; no admin claim was granted automatically.
- Added a Storage SELECT policy for profile avatars that enforces everyone/contacts/nobody. For the contacts option, a contact is currently defined as another member of a shared direct conversation.
- Updated report RLS policies to use (select auth.uid()) and confirmed the new database columns, functions and Storage policy exist.
- The current branch's latest changes are not yet compiled. GitHub Actions workflow is manual-dispatch-only; the previous successful run belongs to an earlier commit and is not evidence for current HEAD.


## Implementation log — integration hardening (2026-12-31)

- Fixed admin report review status handling to use the database's existing allowed values: open, reviewing, and closed. Verified the admin-role probe returns true for a simulated trusted admin claim and false for an ordinary authenticated claim; the report-list RPC rejected a non-admin claim with SQLSTATE 42501.
- Added a safe admin-role probe so the native report-review entry is hidden unless the access token contains app_metadata.role=admin. No admin claim was assigned to any account.
- Added group avatar path to conversation loading and signed-URL image display in the native conversation list.
- Added password-change UI and wired it to the existing Supabase Auth update-password endpoint.
- Added missing foreign-key indexes and removed a redundant profile UPDATE policy. The latest Supabase performance advisor no longer reports unindexed foreign keys or auth RLS initialization-plan warnings; unused-index notices are expected until usage grows.
- Attempted to start a fresh Android compile from the current branch, but the available environment could not resolve github.com and the GitHub connection exposed read/write file operations but no workflow-dispatch action. Therefore no compile result exists for the latest HEAD. The existing CI success is from an earlier commit and must not be treated as verification of these changes.


## Database migration and security caveats — 2026-12-31

- Hosted Supabase reports 36 applied migrations. The current repository branch contains 26 SQL migration files. Eleven older hosted migrations are not present as replayable SQL files in either the current feature branch or main. One repository migration has a different filename from the corresponding hosted migration name. The live database is updated, but a clean fresh-project migration replay is still not reproducible from this repository alone; do not claim otherwise.
- Admin report RPCs now run as SECURITY INVOKER and rely on explicit RLS admin policies plus the JWT app_metadata.role=admin claim. The admin list RPC was exercised with a simulated admin claim and returned successfully; the same RPC rejected a non-admin claim with SQLSTATE 42501. The admin-role probe returned true/false for the respective simulated claims.
- Supabase security advisor still reports nine pre-existing SECURITY DEFINER RPC warnings, authenticated-role/anonymous-access lint notices, and leaked-password protection disabled. These were not silently dismissed. Review each legacy RPC's authorization before changing its execution mode; enable leaked-password protection in the Supabase Auth dashboard when acceptable.
- No production user account was assigned an admin claim. The report-review UI stays hidden unless a trusted admin claim is supplied server-side.


## Implementation log — native WebRTC calls (2026-12-31)

- Applied and recorded Supabase call signaling tables, participant-only RLS policies, a trigger that prevents participants from changing call identity/offer fields or making unauthorized status transitions, a partial unique index preventing duplicate active calls between the same pair, and RLS checks that prevent blocked users from creating calls or adding new ICE signaling candidates.
- Added Kotlin call signaling client for SDP offers/answers and ICE candidate exchange; added native WebRTC audio/video engine, Camera2 capture, local/remote video renderers and a coordinator for outgoing/incoming calls.
- Integrated audio/video call buttons into private conversation headers. Added incoming call prompt with caller profile name, accept/reject, microphone mute, camera toggle, hang-up, speaker routing, unanswered-call timeout, stale ringing/abandoned call recovery, and call-state feedback.
- Optional TURN relay values can be supplied as Gradle properties: TURN_URL, TURN_USERNAME and TURN_PASSWORD. No TURN service or credentials have been provisioned; STUN-only calls may fail on restrictive carrier NATs.
- No FCM project/credentials are configured, so incoming calls are surfaced by foreground in-app polling only; background/terminated-app ringing is not yet implemented. The foreground service is intended to keep an already active call alive when the app is backgrounded, but that behavior has not been device-tested.
- Current HEAD has not been compiled after the WebRTC integration. No physical Galaxy A15 test or two-account call test has been performed. Do not mark call acceptance complete until build and real-device tests pass.


## Implementation log — call networking hardening (2026-12-31)

- Added an Android call-network monitor that observes validated connectivity, Wi-Fi/cellular/VPN transport, metered status and OS-reported upstream/downstream bandwidth estimates while a call is active. Network changes and constrained-link estimates are surfaced in the call status.
- Added support for multiple TURN/TURNS endpoints, including provider-supplied TCP/TLS URI parameters, while retaining the legacy single `TURN_URL` property.
- Added configurable relay-only diagnostic mode (`TURN_ONLY=true`) and a small ICE candidate pool. Normal operation remains `TURN_ONLY=false` so direct ICE paths remain available with TURN fallback.
- Added `docs/ZIRULI_CALL_NETWORK_SETUP.md` with safe Gradle/CI secret handling and a provider setup/validation checklist.
- Not completed: provisioning a real TURN service and credentials. No provider account/secret or relay hostname was available; no public/anonymous TURN credentials were inserted. Calls on restrictive carrier NATs remain unverified until a real relay is configured and two-device tests pass. Network monitor bandwidth values are Android estimates, not measured packet loss/jitter. Network-change reporting is implemented, but negotiated ICE restart/re-offer after a hard network switch is not yet implemented. FCM background/terminated incoming-call delivery remains separate and incomplete.


- Follow-up hardening: the Android manual-build workflow now accepts TURN provider values from GitHub Actions secrets (`TURN_URL`, `TURN_URLS`, `TURN_USERNAME`, `TURN_PASSWORD`) and optional repository variable `TURN_ONLY`; no secrets are present in tracked files. The workflow remains manual-only and was not dispatched. Latest call-network hardening commit before this matrix update: `c3359b3e446cef37589eda268e5abe147cd87e55`.


## Implementation log — account and messaging completion pass (2026-12-31)

### Account / authentication
- Added separate signup password policy (minimum 8 characters) and password confirmation in the native sign-up UI; sign-in retains its existing 6-character input floor and server-side validation.
- Added matching client-side email/password validation before the Supabase signup request.
- Expanded password-recovery callback handling to recognize recovery token hashes, PKCE authorization codes, and access-token fragments, and route recovery callbacks separately from Google OAuth.
- Existing Supabase Auth account/session storage remains the only account system. No replacement auth schema or duplicate account creation path was added.
- Remaining external dependency: whether email confirmation is required is controlled by the Supabase project's Auth provider configuration, not by the Android client. The app cannot silently bypass a server-required confirmation. Google OAuth provider configuration and redirect allow-list still require real project/device verification.

### Messaging and search
- Added account-wide search entry point and result UI for public profile names/handles, joined groups/channels, message text, and attachment names/paths. Results are limited to data available to the authenticated user; profile search returns only public identity fields and does not fetch private avatar/presence fields.
- Selecting a profile result opens an existing conversation when available or creates a direct conversation through the existing authenticated RPC. Selecting a message/group/file result opens its conversation.
- Search currently scans the latest 500 messages per accessible conversation; older-history pagination and large-account performance testing remain open.
- Added lifecycle-aware online presence updates while the app is in the foreground and last-seen timestamp update when it leaves the foreground. Profile updates use the existing owner-only RLS rule.
- Added exponential-backoff reconnection for the Supabase Realtime message subscription after a socket/network failure; existing periodic refresh remains as a fallback.
- Added native in-app voice-message playback from signed Storage URLs; voice recording/upload already existed.
- Existing send/read receipts, edit/delete, reactions, reply, forward and offline text queue remain in the codebase; their end-to-end behavior still needs multi-account/device acceptance testing.

### Verification status
- These changes are committed to `feature/ziruli-complete-v1`; they have not yet been compiled or run on a physical Android device.
- No APK was built. Build and device tests remain deferred until the implementation pass is complete, as requested.

- Follow-up in the same pass: delivery receipts are now recorded separately from read receipts for recent messages in other accessible conversations while the app is foregrounded; opening a conversation records read receipts. This is foreground polling, not an FCM/background delivery guarantee.


## Implementation log — calls, notifications and offline security (2026-12-31)

- Added Firebase Messaging SDK support with optional FirebaseOptions initialization from Gradle properties, an Android FCM receive service, private/secret lock-screen notification channels, and notification tap intents.
- Added the `ziruli_push_tokens` table with authenticated owner-only RLS, native token registration and sign-out cleanup.
- Deployed Supabase Edge Function `ziruli-send-push` (JWT required). It supports message and incoming-call push payloads, recipient block/mute/global-notification filtering, preview privacy and lock-screen privacy. It requires the Firebase service-account JSON in Supabase secret `FCM_SERVICE_ACCOUNT_JSON`; without it, the function returns HTTP 503. Firebase app identifiers must also be supplied as GitHub Actions secrets for the Android build. No credentials were available in this environment, so live FCM delivery has not been activated or verified.
- Incoming-call push opens the app; the existing foreground call-signaling poll then displays the native incoming-call prompt. A force-stopped Android app may not receive FCM until manually opened.
- Added AES-GCM Android Keystore encryption for local pending text and attachment/voice queues. Added explicit manual retry/cancel UI for queued attachments and voice notes. Pending media uses stable client message IDs and deterministic Storage paths for idempotent retry.
- End-to-end encryption is still not implemented. Supabase TLS/RLS and encrypted local pending queues are not E2EE; server-side message content remains readable to the service/database.
- GitHub Actions run 52962810247 completed successfully on 2026-12-31. `:app:assembleDebug` passed after replacing the unavailable legacy WebRTC artifact. The `:app:testDebugUnitTest` task completed as `NO-SOURCE`: the repository currently contains no Android unit tests, so no test cases were executed. This validates compilation only, not physical-device acceptance or live FCM delivery. The validation workflow does not publish an APK artifact.


## Implementation log — additional offline and database hardening (2026-12-31)

- Hardened the encrypted offline attachment queue: its metadata (conversation ID, filename, MIME type, message type, byte size and timestamp) is now encrypted with the same Android Keystore AES-GCM protection as queued file bytes. Existing plaintext metadata is migrated on first read and removed after encrypted persistence succeeds.
- Offline attachment writes now use a temporary file followed by rename before metadata is committed, reducing the chance of a partially written queue item being presented as valid.
- Audited live public-schema RLS policies: all inspected ZIRULI application policies explicitly target the authenticated role; the policies do not grant anonymous row access.
- Removed all direct anon table and sequence privileges from the public schema and revoked anonymous function execution. Also removed inherited PUBLIC execute grants from the two trigger-only functions set_updated_at() and ziruli_guard_call_updates(); PostgreSQL trigger invocation remains in place. Verified: zero anon table grants, zero anon-executable public functions, 122 authenticated table grants retained, and the call-guard trigger still exists.
- Reviewed the nine remaining SECURITY DEFINER RPC definitions. Each has an empty search_path, no anonymous EXECUTE privilege, and an authentication check or authenticated privacy-filtering contract. They remain SECURITY DEFINER where needed to perform controlled membership writes or expose privacy-filtered profile fields; do not convert them blindly. Supabase advisor continues to warn about authenticated execution of these nine privileged RPCs, which requires continued focused review.
- Supabase advisor still reports leaked-password protection disabled. This is a project Auth dashboard setting and cannot be changed through the available database migration interface.
- Still not complete: end-to-end encryption for sent messages/media; real FCM activation (requires Firebase project identifiers and a server service-account credential); TURN relay provisioning (requires a real relay provider and credentials); device acceptance tests. These are provider/key or protocol-level requirements, not tasks that can be solved by adding arbitrary code or dummy credentials.


## Security and calling hardening update — 2026-12-31

### Verified database security review

- All 18 application tables in the exposed `public` schema have RLS enabled. The inspected `public`, `storage`, and `realtime` policies target the `authenticated` role; no policy in the inspected schemas targets `anon` or `PUBLIC`.
- Direct grants to `anon` on public tables and sequences were revoked, and anonymous function execution was revoked. A follow-up check returned zero `anon` table grants and zero public-schema functions executable by `anon`. The `authenticated` table grants remain in place.
- The nine remaining `SECURITY DEFINER` RPCs are intentional application operations that need controlled access to membership writes or privacy-filtered profile reads. They have an empty `search_path`, require a valid authenticated user or an authenticated privacy scope, and are not executable by `anon`. Supabase's security advisor still warns because authenticated users can invoke these privileged RPCs; each must remain narrowly scoped and continue to be tested. Do not blanket-convert them to `SECURITY INVOKER`, as several would stop working or lose required authorization boundaries.
- The advisor's anonymous-policy warning conflicts with the live policy catalog and grants queried directly: policies show `{authenticated}`, and anonymous table/function grants are zero. Treat this as a linter finding requiring follow-up, not evidence that anonymous table access was proven.
- Leaked-password protection remains disabled. The connected Supabase toolset exposes database and Edge Function operations but not the Auth password-security dashboard setting, so this cannot be enabled from this session.

### Incoming-call notification actions

- Incoming FCM call notifications now include explicit Answer and Reject actions.
- Both actions open the native app with the call ID and action intent. Once the authenticated chat screen receives the matching ringing call, Answer enters the existing permission and WebRTC flow; Reject updates the call status through authenticated signaling.
- Notification intents no longer trigger an unnecessary OAuth/session restoration when they do not contain an OAuth callback URL.
- These actions are code-complete but still require a configured FCM project and physical-device acceptance tests.

### Still open in security/calling scope

- E2EE is not implemented. Offline queue AES-GCM only protects data stored locally before manual retry; sent message bodies and attachment bytes remain readable by the Supabase backend. Do not describe ZIRULI as end-to-end encrypted until an established, reviewed protocol is integrated end-to-end, including per-device identity, signed and one-time prekeys, session state, identity verification/key-change UX, encrypted attachments, multi-device recovery, group key distribution/rotation, and protocol tests.
- The official Signal `libsignal` README says use outside Signal is unsupported and its APIs may change; its Android artifacts are AGPL-3.0. Any adoption requires a deliberate license/maintenance decision and complete protocol integration, not merely adding a dependency. No custom cryptographic protocol should be improvised.
- FCM cannot send real notifications until a Firebase Android app is configured for package `digital.bahram.ziruli`, the four client identifiers are provided to CI, and `FCM_SERVICE_ACCOUNT_JSON` is stored as a Supabase Edge Function secret. Keep private keys out of source control and chat.
- TURN relay service and credentials remain unavailable. STUN-only calls can fail on restrictive NAT/mobile networks; a real provider and secure credentials are required.
- Supabase Auth leaked-password protection requires the Dashboard Auth password-security setting; it remains open until enabled and verified in the advisor.
- No physical Samsung A15 or second-device call/push test has been performed.
