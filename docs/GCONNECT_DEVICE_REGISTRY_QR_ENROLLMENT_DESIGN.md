# GConnect E2EE device registry and QR enrollment design

Date: 2027-01-02
Status: design only. No database objects or application code changed.

## 1. Verified current-state findings

- The active native Android app is under `native-android/`; its manifest is `native-android/app/src/main/AndroidManifest.xml` and explicitly sets `android:allowBackup="false"`.
- The repository also contains a separate legacy/root `android/` Flutter manifest. It is not the active native GConnect Android app and must not be used as the basis for native implementation.
- Existing Supabase project: `nbnymappdkxwtmyeheyu`. Existing Supabase Auth remains the account authentication system.
- Existing `public.gconnect_devices` is the push-notification/FCM installation registry. It contains `user_id`, `device_name`, `platform`, `push_token`, activity and revocation timestamps. Its current RLS policy is owner-scoped. It is used by `gconnect_register_device_token`.
- **Do not repurpose or overload `gconnect_devices` for cryptographic identities.** FCM token lifecycle and E2EE device identity lifecycle are different security domains.
- No E2EE device registry, QR enrollment challenge store, protocol identity key store, or recovery archive was found in the inspected GConnect schema.
- The E2EE protocol/library has not been selected. Therefore protocol-specific public-key/pre-key columns and signature verification formats are intentionally not finalized.

## 2. Separation of responsibilities

| Area | Responsibility | Must not contain |
|---|---|---|
| Supabase Auth | Authenticate the account | E2EE private keys or recovery secrets |
| `gconnect_devices` | FCM push-token routing | Protocol identity keys, pre-keys, QR approval state |
| Proposed `gconnect_crypto_devices` | Public cryptographic device identity and lifecycle | Private keys, raw recovery secrets, access/refresh tokens |
| Proposed enrollment challenge store | Short-lived one-time QR enrollment state | Private key material or long-lived bearer credentials |
| Proposed encrypted backup store | Opaque encrypted recovery archive | Decryption secret or plaintext protocol state |

## 3. Proposed isolated data model (not a migration)

### A. `gconnect_crypto_devices`

One row per enrolled cryptographic app installation.

Suggested protocol-neutral fields:
- `id uuid primary key`
- `user_id uuid not null references auth.users(id)`
- `device_id uuid not null` — random app-installation identifier, unique per account
- `device_label text` — user-editable display label, length-limited
- `platform text not null` — initially `android`
- `protocol_id text not null` and `protocol_version text not null`
- `identity_public_key bytea not null` — public material only; exact encoding awaits protocol choice
- `identity_fingerprint text not null` — canonical fingerprint computed/validated according to the selected protocol
- `registration_signature bytea not null` — signature over a canonical registration payload
- `status text not null` — `pending`, `active`, `revoked`
- `created_at`, `last_seen_at`, `approved_at`, `revoked_at` timestamps
- optional `approved_by_device_id uuid` for audit linkage

Constraints to settle in migration:
- Unique `(user_id, device_id)`.
- Unique active identity per `(user_id, identity_fingerprint)` unless the selected protocol explicitly requires a different rotation model.
- Status/timestamp consistency checks.
- No client-supplied `user_id` trust: derive the account from `auth.uid()` in RPCs.

### B. `gconnect_device_enrollment_challenges`

Short-lived server-side state for QR enrollment.

Suggested fields:
- `id uuid primary key`
- `user_id uuid not null`
- `new_device_id uuid not null`
- `challenge_hash bytea not null` — store a hash of the random challenge, not the reusable raw value
- `new_device_ephemeral_public_key bytea not null`
- `new_device_identity_public_key bytea not null`
- `new_device_fingerprint text not null`
- `protocol_id text not null`, `protocol_version text not null`
- `state text not null` — `pending`, `approved`, `consumed`, `expired`, `cancelled`
- `expires_at timestamptz not null`
- `attempt_count integer not null default 0`
- `approved_by_device_id uuid`
- `approval_signature bytea` — format fixed only after protocol selection
- `created_at`, `approved_at`, `consumed_at`

Rules:
- Very short expiry (initial target 2–5 minutes, configurable after UX/security review).
- One-time state transition enforced atomically in the database.
- Expired, consumed, cancelled or revoked-device challenges cannot be approved or consumed.
- Limit failed lookups/attempts and rate-limit challenge creation per account/device.
- QR payload contains only challenge identifier/token, new device public identity/fingerprint, ephemeral public key, protocol/version and expiry metadata. Never include Supabase session tokens or private material.
- Store only a hash of the random high-entropy challenge token; compare hashes server-side.

### C. Optional protocol key-bundle table

A separate `gconnect_crypto_prekeys` table may be required for public signed pre-keys and one-time pre-keys. Do not define it until the selected library specifies:
- key types and binary encodings,
- signed-pre-key signature semantics,
- one-time pre-key replenishment and atomic claim behavior,
- expiry/rotation and duplicate prevention,
- whether group key packages require a distinct table.

Only public pre-key material may be published. Private pre-key material stays encrypted locally.

## 4. RPC/API contract (names are proposals, not deployed)

1. `gconnect_crypto_register_pending_device(...)`
   - Authenticated new device submits its public identity and proof-of-possession signature.
   - Server derives `user_id = auth.uid()`, validates payload sizes/version and creates a pending record.
   - It must not activate a device by account login alone.

2. `gconnect_crypto_create_enrollment_challenge(...)`
   - Authenticated new device creates a random challenge and short-lived QR payload.
   - Server records only challenge hash and public/ephemeral fields.

3. `gconnect_crypto_approve_enrollment(challenge_id, challenge_token, approval_signature)`
   - Existing active trusted device proves possession of its own private identity key by signing the canonical challenge transcript.
   - Server checks that the approving device belongs to the same account, is active, is not revoked, and that challenge is pending/unexpired/unused.
   - Server validates signature only according to the selected protocol's audited verification implementation.
   - Approval is an explicit user action after fingerprint comparison on both devices.

4. `gconnect_crypto_consume_enrollment(challenge_id, challenge_token)`
   - New device atomically consumes an approved challenge once.
   - The service returns only the approved public metadata and encrypted transfer envelope/ciphertext relay references.
   - The server never receives plaintext history keys or the old device's private identity key.

5. `gconnect_crypto_list_devices()`
   - Returns only the signed-in user's safe device metadata and fingerprints.

6. `gconnect_crypto_revoke_device(device_id)`
   - Authenticated user requests revocation; require confirmation and, where possible, proof from another active device.
   - Mark revoked atomically, prevent future enrollment approvals/key distribution to that device, invalidate its outstanding public pre-keys, and initiate protocol-defined session/key rotation.
   - Revocation cannot erase ciphertext already downloaded by the revoked device.

7. `gconnect_crypto_publish_prekeys(...)` and `gconnect_crypto_claim_prekey(...)`
   - Add only after the selected protocol's exact public pre-key semantics are known.
   - Claims must be atomic and one-time for one-time pre-keys.

## 5. Authorization and database hardening

- Enable RLS on all new tables.
- Deny direct client INSERT/UPDATE/DELETE for cryptographic lifecycle rows; use narrowly scoped RPCs with explicit authorization and validation.
- Any SECURITY DEFINER RPC must set a fixed safe `search_path`, derive caller identity from `auth.uid()`, validate ownership and device status, and have EXECUTE revoked from `public` and `anon`, granted only to `authenticated` where appropriate.
- Never accept a caller-provided account ID as authoritative.
- Do not expose challenge hashes, approval signatures, internal failure details, or other users' device metadata through broad SELECT policies.
- Use transaction locks/conditional updates for approve/consume/revoke to prevent races and replay.
- Add rate limits and audit events without logging QR bearer tokens, private keys, recovery secrets, or decrypted payloads.
- Keep service-role credentials exclusively server-side; never embed them in Android.

## 6. QR enrollment sequence

1. New phone signs in with existing Supabase Auth.
2. New phone creates a fresh device identity in Android Keystore and registers as pending.
3. New phone requests a short-lived challenge and displays the QR.
4. Existing active phone scans it, displays device label and fingerprint, and asks the user to compare the fingerprint shown on both phones.
5. Existing phone signs the challenge transcript with its own device key and submits approval.
6. Backend atomically marks challenge approved after verifying signature, same-account ownership, expiry and unused state.
7. New phone consumes the challenge once. The trusted phone and new phone establish an authenticated encrypted device-to-device transfer; server is only a ciphertext relay if a relay is needed.
8. New phone stores its own protocol state encrypted with its own Android Keystore wrapping key; it never imports the old device's private identity key.
9. Both devices show the linked device in settings.

A QR code is not sufficient proof by itself: it can be photographed or relayed. Fingerprint confirmation and a signed challenge are mandatory.

## 7. Recovery and revocation boundaries

- Recovery secret remains separate from Supabase password and email/OTP flows.
- Recovery archive, if implemented, is opaque ciphertext; only client-side KDF/decryption is permitted.
- Losing every trusted device and the recovery secret can make old E2EE history permanently unrecoverable.
- Revocation blocks future use and key distribution but cannot remotely erase data already copied to a lost device.
- Identity-key changes must produce a visible safety warning and require explicit re-verification.

## 8. Implementation gates

1. Select the E2EE protocol/library and complete license/API/maintenance review.
2. Define exact public-key, signature, fingerprint and pre-key encodings from that protocol.
3. Prototype Android Keystore support on the target Galaxy A15; verify actual security level rather than assuming StrongBox.
4. Finalize schema and RPC SQL with RLS and race/replay tests.
5. Implement local key storage and device lifecycle.
6. Implement QR flow and encrypted transfer.
7. Implement recovery and revocation/key rotation.
8. Security review and physical two-device tests.

## 9. Explicit non-changes in this step

- No database migration or RPC was applied.
- Existing `gconnect_devices`, push token records, Supabase Auth, accounts, messages and legacy tables were not changed.
- No protocol library or dependency was selected or added.
- No Android application code changed.
- No private keys, QR challenges or recovery secrets were generated.
- No APK was built.
- PR #10 remains draft/open and unmerged; `main` is untouched.

## References

- Android Keystore: https://developer.android.com/privacy-and-security/keystore
- OWASP Android Keystore guidance: https://mas.owasp.org/MASTG-KNOW-0043/
