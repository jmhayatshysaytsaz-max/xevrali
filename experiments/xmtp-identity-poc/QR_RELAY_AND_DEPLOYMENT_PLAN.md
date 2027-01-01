# XMTP PoC: isolated backend and QR relay

Status: the local backend definition and HTTP relay code are present on `xmtp-identity-poc`. The relay has automated tests, but no public relay is deployed and no Android QR integration or physical two-phone test is complete.

## Isolation

- Use synthetic XMTP identities only.
- Do not use the production GConnect Supabase project, production users, or production message history.
- Do not modify `main`, `gconnect-foundation`, or PR #10.
- The relay is only a short-lived signature mailbox. It is not the XMTP message server.
- Never send private keys, Android Keystore material, database encryption keys, Supabase tokens, passwords, or recovery secrets to the relay.

## Dedicated XMTP backend

The local stack in `server/docker-compose.yml` runs PostgreSQL 17 and pins the official XMTP backend container to `ghcr.io/xmtp/backend:8.0.0-rc5`. It binds the gRPC endpoint to localhost port 5050 and keeps all durable protocol state in the database. The stable backend identifier is `com.bahramdigital.gconnect.xmtp-poc`; do not change it after test clients have connected. Attachments are not enabled in this phase.

The stack is a local development definition, not a public deployment. No production Supabase database is used.

## Zero-cost hosting decision (January 2, 2027)

A public, always-on, zero-cost host for the XMTP backend has not been verified. XMTP requires PostgreSQL 17+ with durable storage and a server that stays running, with TLS termination that preserves native gRPC/gRPC-Web traffic. Render free web services sleep after 15 minutes without inbound traffic, and free Postgres expires after 30 days. Render also documents no native external gRPC/mTLS support, so Render is unsuitable for the XMTP backend. Do not deploy the XMTP gRPC backend there.

The separate HTTP pairing relay may be hosted as a free test service, but its memory-only sessions can be cleared by sleep/restart and each session is only 120 seconds. No service is deployed and no paid plan has been selected.

## Correct XMTP identity-linking flow

An identity association is approved by both parties: an existing inbox member and the new identity. The two signers must be different. An installation key cannot add another installation key. For this PoC, each phone has its own local Ethereum-style XMTP signer; no private key is copied.

1. Phone B generates or opens its own local signer and displays a QR containing only its public identity and the expected backend identifier.
2. Phone A scans and verifies that identity. Phone A creates the SDK `unsafeAddAccountSignatureRequest(newIdentity, allowInboxReassign = false)`.
3. Phone A obtains the SDK-generated `signatureText()`, signs it locally with the existing inbox signer, and submits the signature plus public challenge details to the relay.
4. Phone A displays the relay's one-time pairing QR. Phone B scans it, retrieves the exact challenge, verifies the backend identifier, request digest, inbox ID, and that the requested new identity equals its own local signer.
5. After explicit user approval, Phone B signs the exact SDK-generated signature text with its own local signer and submits only the public 65-byte ECDSA signature and request digest.
6. Phone A retrieves the returned public signature, attaches it to the still-pending SDK request, and applies the request with `unsafeApplySignatureRequest`.
7. Phone B creates/opens its client with its own signer. Both phones must resolve the same inbox ID while keeping separate installation IDs, signer keys, local DBs, and database encryption keys.

The signature request object should remain in memory on Phone A until the relay exchange completes. If the app is closed, discard/cancel the pending session and begin again; do not attempt to rebuild an arbitrary request from QR text.

## Relay contract implemented

The Node relay under `relay/` uses only built-in Node modules and an in-memory Map. It implements:

- `POST /v1/pairings`: create challenge; returns owner capability and QR payload with a separate join capability.
- `GET /v1/pairings/{id}`: joiner reads the public signature challenge.
- `POST /v1/pairings/{id}/signature`: joiner submits one 65-byte ECDSA signature bound to the digest and expected new identity.
- `GET /v1/pairings/{id}/result`: owner checks for the new signature.
- `POST /v1/pairings/{id}/consume`: owner atomically consumes the result once.
- `DELETE /v1/pairings/{id}`: owner cancels a pending session.
- `GET /healthz`: simple liveness endpoint.

Each token is 256 random bits. Only token hashes are retained. The relay uses a 120-second expiry, constant-time token comparison, payload limits, per-IP creation rate limiting, one response per session, one-time consumption, and no request-body logging. It does not claim that a signature is cryptographically valid; the XMTP SDK/backend validates it.

The capability-token relay is only a self-contained synthetic PoC. It does not authenticate with Supabase JWTs or prove that two accounts belong to the same human. Production use requires dedicated Supabase test/production authentication, ownership checks, stronger abuse controls, and security review. No existing Supabase project is used.

## Automated checks

The GitHub workflow compiles Kotlin sources only and runs the relay's Node tests. It does not build an APK. A successful CI run is still required before considering the Android code verified.

## Physical tests still required

1. Install a debug app on Phone A and Phone B after a separate APK build is explicitly authorized.
2. Create local XMTP identities on both phones and perform the two-QR identity-linking flow.
3. Confirm both clients resolve one identical inbox ID and each has a different installation ID.
4. Create a separate synthetic test user/inbox and exchange a DM with the linked inbox; verify that the backend stores only encrypted XMTP envelopes.
5. Test expiry, replay, wrong token, altered digest, wrong new identity, backend mismatch, app restart, lost-device revocation, and recovery.
6. Do not report the physical-device test as complete until the user performs it on both devices and supplies the results.
