# Supabase ciphertext relay + client-side MLS PoC

Status: architecture/prototype stage. This is a separate experimental branch, not production code. It replaces the requirement for a separately hosted XMTP gRPC backend with the existing Supabase API, Postgres and Realtime services as an opaque delivery mailbox. It does not claim that end-to-end encryption is implemented yet.

## Why this route

The XMTP backend needs a separate always-on gRPC service and isolated PostgreSQL database. A permanent free host has not been verified. This PoC instead uses the existing Supabase service already required by GConnect:
- Postgres stores encrypted protocol envelopes and public key packages.
- Supabase Realtime notifies online recipients that new envelope IDs are available.
- Offline recipients fetch pending encrypted envelopes when they reconnect.
- Android clients encrypt/decrypt locally using an MLS implementation.
- Supabase must never receive plaintext message bodies or private key material.

This avoids a new always-on application server. It does not guarantee perpetual free hosting or uptime: Supabase Free projects can pause after one week of inactivity and have quotas/no uptime SLA. Current published Free limits include 500 MB database, 1 GB Storage, 5 GB egress, 2 million Realtime messages/month and 200 peak concurrent connections. Recheck limits before rollout.

## Cryptographic engine candidate (not yet approved)

OpenMLS is the first engine to spike because it implements IETF MLS (RFC 9420), is permissively licensed, and its project site says it can target Android through Rust. However, the OpenMLS GitHub README currently labels Android targets as built but unsupported/not tested. Therefore:
- Do not call this production-ready.
- First build a tiny arm64 Android NDK + UniFFI/JNI integration on the existing minSdk 23 / Java 17 baseline.
- Run upstream MLS test vectors and two-client interop tests.
- Verify state persistence, restart recovery, key package rotation, device removal and group membership changes.
- If the Android spike fails or lacks a maintainable release path, stop and reassess; never replace it with handwritten MLS/Double Ratchet code.

OpenMLS is a crypto engine, not a messaging server. Supabase supplies the mailbox/transport layer.

## Target data flow

1. Each installation generates its own MLS credential and private key material locally.
2. The app stores MLS state encrypted at rest; Android Keystore protects the local wrapping key.
3. Each active device publishes only signed public KeyPackages and non-secret device metadata.
4. The sender creates/updates the MLS group state and encrypts the application message locally.
5. The client inserts only the resulting MLS ciphertext envelope plus routing metadata into a dedicated table.
6. Supabase Realtime emits a notification/event; recipients fetch the envelope from Postgres.
7. Each authorized recipient device processes the MLS event locally and decrypts it.
8. A device that was offline later fetches unacknowledged envelopes and processes them in protocol order.
9. Supabase never sees the plaintext or the MLS private state.

## Proposed isolated objects (design only; no migration applied)

Use new gconnect_e2ee_* tables and RPCs only. Do not reuse or rename existing gconnect_devices (currently used for FCM/push registration). Do not alter legacy gconnect_messages, gconnect_send_text, ZIRULI tables, Supabase Auth, or existing records.
- gconnect_e2ee_devices: account ID, random installation ID, device public credential/fingerprint, protocol version, status, created/last-seen/revoked timestamps.
- gconnect_e2ee_key_packages: device ID, package ID, public KeyPackage bytes, signature/credential metadata, expiry/consumption state. Never store private KeyPackage secrets.
- gconnect_e2ee_envelopes: conversation/group ID, sender device ID, client-generated idempotency ID, protocol epoch, ciphertext bytes, created timestamp. No plaintext preview, body, title, or attachment key.
- gconnect_e2ee_delivery: envelope ID, recipient device ID, delivered/processed timestamps, retry state.
- gconnect_e2ee_pairing_sessions: short-lived QR challenge digest, public device info, expiry and one-time status. No private keys or bearer tokens in logs.

Actual schema names, RLS and RPC definitions must be reconciled with the current branch's existing migrations before any database change. This document does not authorize changing a live Supabase project.

## Authorization and isolation

- Existing Supabase Auth remains authoritative; no replacement accounts or forced re-registration.
- Use the authenticated JWT subject to bind every device to its existing auth.users.id.
- A device can publish only its own public KeyPackages and send envelopes only for conversations where its account is an active member.
- Recipients can fetch only envelopes addressed to their active devices/conversations.
- Use narrowly scoped RPCs/transactions for consuming one-time KeyPackages and pairing sessions; prevent race conditions and replay.
- Never put a service-role key in Android.
- Never log plaintext, private keys, local MLS state, recovery secrets, or complete encrypted payloads.
- Keep all new objects isolated and preserve all existing users, conversations, messages and history.

## QR device linking

- New phone signs in with the existing Supabase Auth account, generates its own independent MLS device identity, and displays a short-lived QR challenge containing only public identity/fingerprint, nonce, backend/project identifier and expiry.
- Trusted phone scans, displays the new device/fingerprint, and asks the user to approve.
- Trusted phone signs the challenge using the protocol-supported device credential and sends the public proof to a narrowly scoped RPC.
- Server checks same account, active trusted device, expiry, one-time nonce and digest.
- New device is added as a separate MLS participant/device using protocol-defined key package and welcome/commit events. Never copy the old phone's private key.
- Both phones verify the resulting conversation/group epoch and show the new device in device management.
- Device revocation removes the device from future MLS epochs and stops future envelope/key-package delivery. It cannot erase ciphertext or plaintext already downloaded by a revoked device.

The exact MLS credential/signature APIs and device-to-account model must be verified against the selected OpenMLS release before implementing QR. Do not invent an adapter around an unsupported API.

## Media and push boundaries

- First PoC is text-only.
- Later attachments must be encrypted on the sender phone with a fresh random content key and authenticated encryption; upload ciphertext only; encrypt the content key inside the MLS message.
- Push payloads for E2EE chats must be generic and contain no plaintext preview.
- Server-side full-text search cannot search encrypted message bodies; encrypted chats need local decrypted search.
- Admin moderation cannot inspect E2EE content. User reports may include selected decrypted evidence only after explicit user consent.
- Group encryption is naturally covered by MLS, but channel/public-post confidentiality requires a separate explicit access/key policy.

## Free-tier constraints

Supabase pricing currently lists Free quotas and notes that inactive projects can pause after one week. This approach removes the separate XMTP backend host, but does not promise 24/7 availability or unlimited free operation. The existing Supabase project and account/organization billing state must be checked before any live schema write. No new project, paid service, or card is requested or created here.

## Implementation sequence

1. Branch and architecture: done. This README exists on gconnect-supabase-e2ee-poc; no production branch or Supabase data was changed.
2. Android engine spike: ARM64 NDK compile probe passed on GitHub Actions. This proves native compilation only, not runtime execution on a Galaxy A15 or Kotlin/JNI integration.
3. MLS protocol test: a two-client Alice/Bob integration test has been added. It creates independent providers and credentials, creates Bob's KeyPackage, adds Bob using MLS Commit + Welcome, checks that both clients agree on the epoch authenticator, then sends a serialized encrypted application message and verifies Bob decrypts it. CI execution is still pending; do not treat this test as passed until its GitHub Actions run is green.
4. Supabase transport prototype: add an isolated local/test schema and RLS tests only after confirming the correct non-production Supabase project. Test ciphertext insert, Realtime notification, offline fetch, retry/idempotency and recipient isolation.
5. QR device linking: implement only after device credentials and MLS add/remove operations are proven.
6. Android app integration: add a separate module behind a feature flag; do not route real conversations through it yet.
7. Security and physical tests: two real phones, app restart, offline queue, new device, revocation, recovery, replay, tamper and metadata leakage review.
8. Production gate: independent security review and explicit user approval before any real account/chat is migrated or any E2EE badge is displayed.

## Current remaining work

- OpenMLS Android ARM64 compilation is proven; runtime, JNI/UniFFI and physical-device execution remain unproven.
- The isolated Alice/Bob MLS integration test is written but has not yet been verified by a successful CI run.
- No actual Supabase E2EE schema, RLS, RPC or Realtime subscription has been created.
- No QR device-linking flow has been implemented.
- No Android APK has been packaged.
- No two-phone test has been performed.
- No production account/message has been changed.

## Safety and scope

- Keep this branch separate from main, gconnect-foundation, xmtp-identity-poc and PR #10.
- Do not merge or deploy without explicit approval.
- No APK/release build in this stage.
- Do not claim E2EE until the complete protocol and device lifecycle are tested.