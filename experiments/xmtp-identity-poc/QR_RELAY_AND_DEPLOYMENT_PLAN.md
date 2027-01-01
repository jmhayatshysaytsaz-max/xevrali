# XMTP PoC: isolated backend and QR relay

Status: Android Kotlin sources compile. The Node relay tests pass. The official XMTP backend plus PostgreSQL 17 identity-association and encrypted-DM integration test passes in GitHub Actions. No public backend/relay deployment or physical two-phone test has been completed.

## Isolation

- Use synthetic XMTP identities only.
- Do not use the production GConnect Supabase project, production users, or production message history.
- Do not modify `main`, `gconnect-foundation`, or PR #10.
- The relay is only a short-lived signature mailbox. It is not the XMTP message server.
- Never send private keys, Android Keystore material, database encryption keys, Supabase tokens, passwords, or recovery secrets to the relay.

## Dedicated XMTP backend

The local stack in `server/docker-compose.yml` runs PostgreSQL 17 and pins the official XMTP backend container to `ghcr.io/xmtp/backend:8.0.0-rc5`. It binds the gRPC endpoint to localhost port 5050 and keeps all durable protocol state in the database. The stable backend identifier is `com.bahramdigital.gconnect.xmtp-poc`; do not change it after test clients have connected. Attachments are not enabled in this phase.

The same backend container and PostgreSQL 17 were launched in GitHub Actions. The gRPC listener came up and the integration test passed: two identities resolve to one inbox; a third identity sent a DM that the recipient synced and decrypted. This proves the protocol path in automated CI, not a public deployment.

## Zero-cost hosting decision (January 2, 2027)

A public, always-on, zero-cost host for the XMTP backend has not been verified. XMTP needs PostgreSQL 17+ with durable storage and a server that stays running, with TLS termination that preserves native gRPC/gRPC-Web traffic. Render free web services sleep after 15 minutes without inbound traffic, and free Postgres expires after 30 days. Render also documents no native external gRPC/mTLS support, so Render is unsuitable for the XMTP backend. Its attempt to create the separate relay service returned HTTP 402 requesting payment information. No service is deployed and no paid plan has been selected.

## Correct XMTP identity-linking flow in the PoC

Each phone generates its own local XMTP signer. No private key is copied.

1. Phone B prepares a QR containing only its public XMTP identity and the expected backend ID/URL.
2. Phone A scans that QR, loads its existing inbox from its own encrypted local database, and creates the SDK `unsafeAddAccountSignatureRequest(newIdentity, false)`.
3. Phone A sends the public challenge (backend ID, inbox ID, new identity, exact SDK signature text) to the relay and displays a second QR containing only relay URL, short-lived one-time join capability, pairing ID, request digest, inbox, backend and public identity.
4. Phone B scans the second QR, checks that the public identity belongs to its local signer, checks the configured relay/backend, checks the digest and expiry, asks the user to approve, signs the exact SDK-generated text, and sends only the public 65-byte ECDSA signature to the relay.
5. Phone A retrieves the signature, attaches it to its still-live SDK request, and applies the request with `unsafeApplySignatureRequest`.
6. Phone B builds a client using its own signer and separate local database key. It checks that XMTP resolves the same inbox ID as Phone A.

The existing client that created the request is the authority for the pending inbox update; the new identity signs the association request. The Android path has compiled, but the QR exchange has not yet been exercised on physical devices.

## Relay contract implemented

The Node relay under `relay/` uses only built-in Node modules and an in-memory Map. It implements:

- `POST /v1/pairings`: create challenge; returns owner capability and QR payload with a separate join capability.
- `GET /v1/pairings/{id}`: joiner reads the public signature challenge.
- `POST /v1/pairings/{id}/signature`: joiner submits one 65-byte ECDSA signature bound to the digest and expected new identity.
- `GET /v1/pairings/{id}/result`: owner checks for the new signature.
- `POST /v1/pairings/{id}/consume`: owner consumes the result once.
- `DELETE /v1/pairings/{id}`: owner cancels a pending session.
- `GET /healthz`: simple liveness endpoint.

Each token is 256 random bits. Only token hashes are retained. The relay uses a 120-second expiry, constant-time token comparison, payload limits, per-IP creation rate limiting, one response per session, one-time consumption, and no request-body logging. It does not claim that a signature is cryptographically valid; the XMTP SDK/backend validates it.

The capability-token relay is only a self-contained synthetic PoC. It does not authenticate with Supabase JWTs or prove that two accounts belong to the same human. Production use requires dedicated Supabase authentication, ownership checks, stronger abuse controls, durable/reliable session semantics, and security review. No existing Supabase project is used.

## Automated checks

- Android compile-only GitHub workflow: passed with Gradle 8.13 and Java 17. It does not package an APK.
- Relay security tests: passed.
- XMTP backend integration test: passed with PostgreSQL 17 and the official backend container; both identities shared an inbox and a separate test account exchanged a decrypted DM.

## Physical tests still required

1. Use a public HTTPS relay URL and a public, stable XMTP backend URL after a suitable host is chosen.
2. Install a debug app on Phone A and Phone B after a separate APK build is explicitly authorized.
3. Perform the two-QR identity-linking flow.
4. Confirm both phones resolve one identical inbox ID and each has a different installation ID.
5. Exchange a DM with a separate synthetic test user and confirm receipt/decryption on both devices.
6. Test expiry, replay, wrong token, altered digest, wrong new identity, backend mismatch, app restart, lost-device revocation, and recovery.

Do not report the physical-device test as complete until it has actually been run on both phones and the results checked.
