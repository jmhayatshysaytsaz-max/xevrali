# ZIRULI End-to-End Encryption (E2EE) — Matrix Crypto Integration

## Decision

Use the Matrix Rust Crypto SDK Android binding:

- Maven coordinate: `org.matrix.rustcomponents:crypto-android:26.12.17`
- Upstream: `matrix-org/matrix-rust-components-kotlin`
- License: Apache-2.0
- The Signal `libsignal` AGPL route is not used.

## Important implementation boundary

The crypto binding is a cryptographic state machine, not a drop-in encryption function. It expects a client-server transport for device-key upload/query/claim, to-device key delivery, sync changes, and encrypted room events. ZIRULI currently uses Supabase PostgREST and stores message text in `messages.body`; merely adding the AAR does NOT enable E2EE.

No message may be advertised as E2EE until all client and server paths below are implemented and tested with two independent accounts/devices.

## Required design

1. **Device identity**
   - Derive stable Matrix-compatible user IDs from the existing Supabase Auth UUID (do not create a second account system).
   - Generate a unique device ID per installation.
   - Persist the crypto store in app-private storage.
   - Encrypt the crypto store with a random passphrase protected by Android Keystore.
   - Never upload private identity/session keys.

2. **Public key service**
   - Add RLS-protected tables for device identity keys, signed one-time keys, fallback keys, device-list versions, and one-time-key consumption.
   - Add atomic RPCs for key upload, device-key query, and one-time-key claim.
   - Bind every operation to `auth.uid()`; clients may only publish keys for their own device.
   - Do not expose private key material or allow arbitrary users to overwrite another user's device keys.

3. **To-device delivery and sync**
   - Add an authenticated per-device queue for encrypted key exchange and verification events.
   - Deliver only to active devices belonging to the intended recipient.
   - Add acknowledgement/claim semantics to prevent duplicate delivery and replay.
   - Feed device-list changes and to-device events into the crypto state machine before decrypting room events.

4. **Encrypted message transport**
   - Use the SDK's Olm/Megolm state machine and its outgoing request flow.
   - Map crypto requests to Supabase operations and call `mark_request_as_sent` only after a successful server response.
   - Persist ciphertext envelope, algorithm, sender device, and event metadata; never persist plaintext body for newly encrypted messages.
   - Decrypt on the recipient device only. Fail closed if keys/session are missing or authentication fails.
   - Do not silently fall back to plaintext when encryption fails.

5. **Compatibility and product behavior**
   - Existing plaintext history remains explicitly marked as legacy/not end-to-end encrypted; do not pretend it can be retroactively encrypted for both parties.
   - New direct messages must be encrypted before send once both devices have completed key setup.
   - Until key setup completes, show a clear secure-chat setup state; do not silently send plaintext.
   - Server-side search cannot inspect encrypted bodies; implement local decrypted search on the device.
   - Push payloads must contain no plaintext message content.
   - Group E2EE, media/file encryption, backup/recovery, and multi-device verification UX need their own acceptance scope; do not claim they are covered by this direct-message phase.

## Acceptance gates

- Two independent Supabase accounts can establish a session without any Matrix homeserver.
- Database inspection shows only ciphertext for new E2EE messages.
- A server/database operator cannot decrypt message bodies.
- Tampering, replay, unknown-device, missing-key, and key-change cases fail safely.
- App restart preserves crypto state; reinstall/device loss does not silently reset keys or impersonate the old device.
- Existing Supabase Auth accounts and existing plaintext history remain intact.
- Android CI resolves the AAR and compiles the app.
- Two physical devices pass send/receive, offline/manual-retry, key-change, and local-search tests.

## Current status (honest)

- [x] Apache-2.0 Matrix Android crypto dependency added on `feature/ziruli-e2ee-matrix`.
- [ ] Android crypto store wrapper and Android Keystore passphrase protection.
- [ ] Supabase device-key schema, RLS, and atomic RPCs.
- [ ] Per-device encrypted to-device queue and sync adapter.
- [ ] Olm/Megolm request transport and message encrypt/decrypt integration.
- [ ] Plaintext migration/compatibility guard and local decrypted search.
- [ ] CI build and two-device security acceptance tests.

**E2EE is not active yet.** The dependency commit is only the first integration step.
