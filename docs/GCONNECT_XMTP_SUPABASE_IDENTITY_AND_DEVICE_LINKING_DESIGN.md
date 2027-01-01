# GConnect Supabase account binding and XMTP device-linking design

Date: 2027-01-02
Status: architecture design only. No app code, Supabase schema, Auth settings, or XMTP deployment changed.

## 1. Decision and security boundary

Keep **Supabase Auth as the only GConnect account-login system**. XMTP supplies a separate cryptographic messaging identity and installation model. A successful Supabase login proves control of the GConnect account; it does not, by itself, prove control of an XMTP inbox or grant access to XMTP message keys.

The account relationship is a server-verified, one-to-one binding:

- One Supabase `auth.users.id` maps to one XMTP inbox on one explicitly named XMTP deployment.
- One XMTP inbox may be bound to only one Supabase user within that deployment.
- The inbox's first XMTP identity is recorded as its recovery identity.
- Each additional phone gets its own XMTP identity signer and its own installation. The existing trusted installation approves that new identity using the XMTP identity-association protocol. **No private signer key is copied from the old phone to the new phone.**
- The current Supabase account, login session, conversations, and legacy messages are not replaced or recreated by this binding.

Do not use a Supabase JWT, refresh token, email address, password, FCM token, service-role key, or user ID as an XMTP signer, XMTP private key, or local database encryption key. Do not expose email/phone/profile details as XMTP identity handles by default.

## 2. Verified current-state constraints

- The active Android app is native Kotlin/Jetpack Compose under `native-android/`; its current Gradle config sets `minSdk = 23`, Java source/target 17, and Kotlin JVM target 17.
- The current Supabase project remains `nbnymappdkxwtmyeheyu`; its PostgreSQL server reported version 17.12 in a read-only query.
- Current `public.gconnect_devices` is the FCM/push-token registry (user, device label, platform, push token, activity and revocation timestamps). It is **not** an XMTP identity/installation registry and must not be repurposed as one.
- A read-only catalog query found no `gconnect_xmtp_*` mapping or challenge tables.
- Existing Supabase Auth remains authoritative. No second Auth product, shadow user account, email-code flow, or wallet login is introduced by this design.
- No current GConnect database, Auth, or messaging behavior was altered during this review.

## 3. XMTP identity model facts relevant to the design

The current XMTP model distinguishes:
- **Inbox ID:** stable message destination.
- **Identity:** a signer/address associated with an inbox.
- **Recovery identity:** the first identity associated with the inbox; it authorizes identity removal, installation revocation, and recovery-identity changes.
- **Installation:** one app instance with its own cryptographic installation keys and local state.

XMTP's current default is 10 active installations per inbox. The identity update log defaults to 256 cumulative entries; adding/revoking identities and installations consumes entries, and revocation does not reduce the count. The app must reuse its same local database and database key across launches so it does not register a new installation every time.

XMTP's Kotlin SDK exposes `SDKClient.generateKeys()` and `LocalSigningKey`. A local key-pair signer uses secp256k1 and derives an Ethereum-style address; XMTP states that this needs no wallet or blockchain. The 32-byte private signer material controls the identity and must be stored as a secret. The SDK's local database encryption key is a separate 32-byte value and must also remain stable across launches.

Most importantly for QR linking, XMTP's identity-association flow is a two-party proof:
1. The existing inbox member/installation signs the account-association update with its installation key.
2. The new identity signs the same update with its own signer.
3. The update is applied only after the required signatures are present.

The current Kotlin SDK exposes `unsafeAddAccountSignatureRequest(identity, allowInboxReassign)`, `SignatureRequest.signatureText()`, `SignatureRequest.addSignature(Signature.Ecdsa(...))`, and `unsafeApplySignatureRequest(request)`. The SDK implementation of the association request pre-signs it using the existing installation key. The public `unsafeAddAccount(newSigner, allowInboxReassign)` combines this flow by signing the request with the new signer. This means the GConnect UI can relay a signing request to the new phone without exporting its private key.

## 4. Proposed Supabase metadata model (not a migration)

These tables are proposals only. Do not apply DDL until the XMTP self-hosted backend and verifier are available and the design passes review.

### A. `gconnect_xmtp_accounts`

One row per Supabase account and XMTP deployment:

- `user_id uuid primary key references auth.users(id)`
- `deployment_id text not null` — immutable deployment identifier, not a user-controlled URL
- `inbox_id text not null`
- `recovery_identity_kind text not null` — initially XMTP Ethereum key-pair signer
- `recovery_identity text not null` — public identifier only
- `status text not null` — pending, active, suspended
- `created_at timestamptz not null`, `updated_at timestamptz not null`

Required uniqueness:
- `unique (deployment_id, inbox_id)`
- `unique (deployment_id, recovery_identity_kind, recovery_identity)`

The database must reject a second inbox for the same Supabase user and reject binding the same inbox or recovery identity to a different Supabase user. Rebinding is a separate recovery/security process; never set `allowInboxReassign = true` in normal enrollment.

### B. `gconnect_xmtp_installations`

One row per app installation, containing public metadata only:

- `id uuid primary key`
- `user_id uuid not null references gconnect_xmtp_accounts(user_id)`
- `app_device_id uuid not null` — random GConnect install identifier, independent of the FCM token
- `deployment_id text not null`
- `xmtp_installation_id text not null`
- `identity_kind text not null`
- `identity_identifier text not null` — public XMTP identifier for this device
- `device_label text not null`, length-limited
- `sdk_version text not null`
- `status text not null` — pending, active, revocation_pending, revoked
- `created_at timestamptz not null`, `last_seen_at timestamptz`, `revoked_at timestamptz`

Unique constraints must prevent an XMTP installation from being attached to two GConnect users in the same deployment. Treat this table as a UI/audit mirror only. XMTP's verified identity log and installation authorization remain authoritative for cryptographic access.

Do not store signer private keys, installation private keys, XMTP database encryption keys, recovery secrets, raw backup keys, Supabase sessions, or FCM bearer credentials here.

### C. `gconnect_xmtp_link_challenges`

Short-lived, one-time QR/signature relay state:

- random challenge ID and `user_id` assigned by the server from the verified Supabase JWT
- target `inbox_id` and immutable deployment ID
- proposed new public XMTP identity kind/identifier and random app device ID
- hash of a random high-entropy challenge token (not the raw token)
- state: pending, request_ready, signed, applied, consumed, expired, cancelled
- optional XMTP signature-request text/digest and returned public signature bytes, only for the short relay window
- approving existing installation ID
- expiry, attempt count, created/approved/consumed timestamps

Initial expiry target: 2–5 minutes, then tune from testing. Enforce state transitions atomically; cap failed attempts and active challenges per account. Delete or irreversibly purge completed relay payloads promptly. QR contains only the opaque challenge reference/token, the new public identity/fingerprint display data, deployment/version information, and expiry. It must never contain a Supabase access/refresh token, signer private key, local database key, recovery secret, or plaintext message history.

## 5. Initial account binding flow

1. The user signs in normally through the existing Supabase Auth client. The app does not create another Supabase account if any later XMTP step fails.
2. The Android app creates one XMTP `LocalSigningKey` on-device and keeps it locally. It creates the initial XMTP client against the configured self-hosted deployment. This first identity becomes the inbox recovery identity.
3. The app obtains the resulting `inboxId` and public identity from the SDK, then requests a short-lived binding challenge from a GConnect authenticated endpoint.
4. The challenge is derived from server-verified `auth.uid()`, deployment ID, inbox ID, recovery identity, random nonce, issue time, and expiry. The device signs the domain-separated challenge with the XMTP signer (ERC-191 through the SDK signer interface).
5. The endpoint must independently verify both:
   - the signature proves control of the submitted XMTP identity; and
   - the configured XMTP backend's latest identity state places that exact identity as the recovery identity for the submitted inbox.
6. Only after both checks pass may the server atomically create the unique Supabase-user-to-inbox mapping. The server rejects an existing different mapping, an identity already mapped to another Supabase account, an expired/replayed challenge, or any mismatch.
7. The app stores the mapping result locally and confirms it on the next authenticated launch. If the bind request times out after XMTP inbox creation, retry with the **same locally stored signer and inbox**; do not generate a replacement identity automatically.

Fail closed if a server-side implementation cannot independently inspect/verify XMTP's identity state. Never trust a client-supplied `inbox_id`, address, or claim that a client was registered as sufficient proof by itself.

## 6. QR enrollment flow for another phone

1. The new phone signs into the same existing Supabase account. It generates a fresh XMTP `LocalSigningKey` locally and derives a new public identity. It creates a random app-device ID and displays a short-lived QR challenge. Its private key never leaves the phone.
2. The existing trusted phone scans the QR. It confirms the target account, proposed device label, deployment, and new public identity. The app also shows the same short public identity on both screens for user comparison.
3. The existing phone loads the active XMTP client for the account's existing inbox and calls `unsafeAddAccountSignatureRequest(newPublicIdentity, allowInboxReassign = false)`. The SDK constructs the identity-association update and includes the existing installation's protocol signature.
4. The two phones exchange the exact XMTP signature-request text through the short-lived authenticated relay. The new phone checks that the request targets the expected inbox and its own public identity, then signs it locally with its new XMTP `LocalSigningKey`. Only the public signature returns through the relay; no private key is sent to the old phone or server.
5. The existing phone attaches the new identity's signature with the SDK's `SignatureRequest.addSignature` and applies the request with `unsafeApplySignatureRequest`. If the request is changed, expired, already consumed, targets another inbox, or has a different identity, abort.
6. Once the association is visible in XMTP's latest inbox state, the new phone creates its own client with its own signer, unique local database path, and its own database-encryption key. It uses the same XMTP deployment and verifies that the SDK resolves the new identity to the already-bound inbox.
7. The new client registers a separate XMTP installation. The app independently verifies the inbox ID, identity association, and new installation authorization against the XMTP backend before marking the GConnect installation row active.
8. Both devices refresh their list of trusted devices. If a stage fails, preserve the pending transaction for a safe retry; do not silently create another signer, another inbox, or another Supabase account.

The short-lived relay is a courier, not an authority. The proof of the new identity comes from its XMTP signature; the proof that an existing device approved the association comes from XMTP's installation signature. Supabase login alone cannot add an installation.

## 7. Server validation and RLS requirements

- All user-facing functions keep JWT verification enabled. Supabase's verified caller identity supplies `auth.uid()`; never accept a caller-provided `user_id` as authority.
- All challenge creation, approval, consumption, and account binding are scoped to that UID and expected inbox/deployment.
- No direct authenticated-client INSERT/UPDATE/DELETE on the binding, installation, or challenge tables. Expose narrow RPC/Edge Function operations only.
- Any privileged function must validate the user context and bind all writes to that user before using an admin client. Never put a Supabase service-role key in the Android app or return it to the caller.
- The XMTP backend's own API-key/JWT authentication is a separate service boundary. Do not assume a Supabase JWT is accepted by the XMTP backend unless its verifier is explicitly configured and tested.
- The verifier must query the trusted XMTP deployment (or use an audited server-side XMTP verifier) to confirm the public identity belongs to the expected inbox and the installation is authorized. Client-provided values are hints until independently checked.
- Avoid putting real names, email addresses, phone numbers, profile images, or private app metadata into public XMTP identity/handle fields.

## 8. Key storage and recovery requirements

- Each device's XMTP LocalSigningKey is its own 32-byte secret. Keep it in app-private storage encrypted under a separate non-exportable Android Keystore wrapping key; do not store plaintext hex in preferences, logs, analytics, crash reports, or Supabase.
- The stable recovery identity key is especially important: XMTP assigns the first identity the recovery role. Its secure recovery path must be completed and tested before production E2EE is enabled. A high-entropy user-held recovery secret can encrypt a recovery archive containing the recovery signer material and protocol-supported state; store only ciphertext and non-secret KDF metadata server-side.
- A per-device XMTP database-encryption key is a separate random 32-byte value wrapped by that device's Android Keystore key. Never reuse the signer private key as the SQLCipher key. Keep the same key, database path, and salt across restarts. Do not auto-replace a wrong/lost key with a new one against the same database.
- Keep Android Auto Backup disabled for private signer material and the XMTP encrypted database unless a separately reviewed backup format restores the matching key and database together.
- The Supabase password reset or a new authenticated session does not restore XMTP identity keys.
- If all trusted devices and the recovery secret are lost, the old cryptographic identity/history may be unrecoverable. Do not add a server backdoor.

## 9. Device revocation and known limitations

- The recovery identity is required for XMTP installation revocation and identity removal. Secondary device identities do not replace the first recovery identity.
- A lost phone revocation should first execute the XMTP protocol revocation for the selected installation using the recovery signer, then remove that device's associated identity if appropriate, then mark the GConnect metadata row revoked after XMTP confirms the change.
- Use `revocation_pending` until the XMTP update is verified; do not mark a device cryptographically revoked merely because a Supabase row changed.
- Revocation prevents future protocol authorization after the update propagates, but cannot erase plaintext or ciphertext/history already downloaded to the lost phone.
- XMTP's device-sync feature synchronizes certain per-user preferences and push state; it does not itself transfer message history. History restoration is a separate archive/backup workflow and requires the archive key.
- Respect the deployment's active-installation cap and cumulative identity-log update cap. Persist each installation's local database so normal app restarts do not create new installations. Monitor update counts and provide clear recovery/admin UX before limits are reached.

## 10. Legacy compatibility

- Supabase Auth accounts and profiles remain unchanged.
- Existing Supabase conversation IDs, GConnect message rows, media objects, read receipts, search, moderation reports, and notifications are not automatically transferred to XMTP.
- Existing plaintext messages remain legacy plaintext and must never be shown with an E2EE label.
- A future cutover must be explicit and versioned: new XMTP conversations can be introduced while old Supabase conversations remain readable under the legacy path. Conversation mapping, history import/archive, push privacy, search, reporting, media, and group policy require separate designs and tests.
- This identity-binding document does not approve any E2EE production rollout by itself.

## 11. Required isolated proof-of-concept tests

Use only synthetic Supabase accounts and a disposable isolated XMTP deployment/database:

1. First phone creates one XMTP inbox; server binding is unique and retries do not create a second inbox.
2. Second phone logs into the same Supabase user but cannot add itself until the first trusted installation approves.
3. QR/session expiry, wrong user, wrong inbox, altered request text, replayed signature, duplicate identity, and `allowInboxReassign = false` conflicts all fail safely.
4. The new phone keeps a distinct signer, installation ID, local database, and database-encryption key; no private signer bytes appear in relay or server logs.
5. Both devices resolve the exact same inbox ID, can send and receive synthetic encrypted messages, and survive process restart without registering duplicate installations.
6. Revoke one installation with the recovery identity; confirm the backend stops authorizing it for future protocol operations. Confirm that previously downloaded local history remains on that device, as expected.
7. Restore the recovery identity from the user-held recovery secret on a clean test device; verify it can revoke the lost installation and that it does not create a second Supabase account.
8. Confirm the archive path for historical message restoration separately from preference/device sync.
9. Test active-installation and cumulative identity-update limits, interruption, offline resume, and backend restart.

## 12. Explicit non-changes in this step

- No Supabase migration, table, function, policy, account, profile, message, attachment, or storage object was modified.
- No Supabase Auth provider, claim hook, or sign-in behavior changed.
- No XMTP SDK dependency, JNI library, backend, database, or S3 storage was deployed.
- No private key, recovery secret, or credential was generated or uploaded.
- No GConnect Android application code changed.
- PR #10 remains open and unmerged; `main` remains untouched.
- No APK or release artifact was built.

## 13. Sources reviewed

- XMTP identity model: https://xmtp.org/protocol/identity/
- XMTP inbox and installation lifecycle/limits: https://xmtp.org/sdk/inboxes/
- XMTP signer and LocalSigningKey storage: https://xmtp.org/sdk/signer/
- XMTP two-party signature requirements: https://xmtp.org/protocol/signatures/
- XMTP Kotlin SDK 8 upgrade guide: https://xmtp.org/get-started/migrate-to-self-hosted/kotlin-sdk-upgrade-guide/
- XMTP identity association implementation (existing installation signature): https://github.com/xmtp/libxmtp/blob/main/crates/xmtp_mls_identity/src/identity_updates.rs
- XMTP SDK identity methods and signature request application: https://github.com/xmtp/libxmtp/blob/main/crates/xmtp_sdk/src/client_identity.rs
- Supabase Edge Function authorization: https://supabase.com/docs/guides/functions/auth
- Supabase JWT verification: https://supabase.com/docs/guides/auth/jwts
