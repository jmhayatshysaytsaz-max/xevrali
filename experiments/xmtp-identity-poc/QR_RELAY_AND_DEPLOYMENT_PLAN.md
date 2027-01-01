# XMTP PoC: isolated backend and QR relay plan

Status: design specification only. No service is deployed and no real QR pairing is claimed.

## Hard isolation boundaries

- This experiment uses synthetic test accounts only.
- Do not use the production GConnect Supabase project, production users, or production message history.
- Do not modify `main`, `gconnect-foundation`, or PR #10.
- The QR relay is not an XMTP message server. It only carries a short-lived, authenticated signature exchange.
- The relay must never receive signer private keys, Android Keystore material, Supabase refresh tokens, passwords, or database encryption keys.

## XMTP backend requirements

The current self-hosted XMTP backend is a continuously running server process and requires PostgreSQL 17+ with persistent storage. The server itself can be a container or Linux amd64/arm64 binary; TLS must terminate at a trusted HTTPS reverse proxy. The backend applies its database migrations at startup. The database is the durable backend state; the server process has no durable local state.

For attachments, use an S3-compatible object store only when attachment tests are added. It is not required for the first identity-linking proof.

Official references:
- https://xmtp.org/deploy/overview/
- https://xmtp.org/get-started/quickstart/
- https://xmtp.org/sdk/use-signatures/
- https://xmtp.org/specs/ident-identity-updates/

## Zero-cost hosting gate

Do not deploy to a paid service or enable a paid plan. Before deployment, verify all of the following in the provider's current plan:
1. A PostgreSQL 17+ database with durable storage and no forced short expiry.
2. A server/container that can stay online for the duration of a two-phone test.
3. Public HTTPS and the required gRPC transport support.
4. No mandatory credit card or paid upgrade.
5. No unexpected idle shutdown that makes the test unreliable.

If no provider satisfies all five, keep the PoC local and report that an always-on zero-cost public backend has not been secured. Do not silently substitute the production Supabase project.

## QR pairing protocol

### Phase A: create a pairing challenge (existing phone A)

1. The user must already be authenticated as synthetic Supabase test account A.
2. Phone A asks XMTP SDK to prepare an identity-association signature request for the new phone's public identity. The SDK-generated signature text is authoritative; never construct or edit it in the relay.
3. Phone A creates a relay session with a cryptographically random, single-use token (at least 128 bits), a request digest, the target inbox ID, expected new public identity, backend identifier, and a short expiry (target 2 minutes).
4. The QR contains only the relay origin, opaque session ID/token, expiry, backend identifier, and request digest. It contains no private key, auth token, or raw signer material.

### Phase B: approve on new phone B

1. Phone B authenticates as the same synthetic Supabase account A using the normal test login.
2. Phone B scans the QR and fetches the pending public signature request through the relay.
3. Phone B displays the inbox ID, new public identity, and backend identifier for confirmation.
4. After explicit user approval, Phone B signs the exact SDK-provided signature text with its own local XMTP identity signer.
5. Phone B sends only the resulting public signature and request digest to the relay.

### Phase C: finalize on phone A

1. Phone A retrieves the returned signature and checks session expiry, request digest, inbox ID, backend identifier, and expected new identity.
2. Phone A applies the completed SDK signature request.
3. XMTP backend validation is the final authority; the relay's checks do not replace XMTP signature validation.
4. The relay atomically marks the session consumed and deletes the payload. Replays, expired sessions, mismatched inboxes, and changed requests fail closed.

## Relay API contract (planned)

- `POST /v1/pairings`: authenticated existing device creates a pending session; server stores a minimal opaque request payload and expiry.
- `GET /v1/pairings/{id}`: authenticated new device retrieves the pending request.
- `POST /v1/pairings/{id}/signature`: authenticated new device submits the signature for the exact request digest.
- `POST /v1/pairings/{id}/consume`: authenticated existing device consumes the signature; one atomic transition only.
- `DELETE /v1/pairings/{id}`: creator cancels a pending session.

All endpoints require HTTPS, strict body-size limits, rate limits, authenticated Supabase JWTs from the dedicated test project, account ownership checks, constant-time token comparison, short expiry, one-time consumption, and no sensitive request-body logging. Persist only the minimum relay data. The relay must not decide that a signature is valid; XMTP does that.

## Two-phone test sequence

1. Phone A and Phone B install the same debug test app, once the user explicitly authorizes building it.
2. Use synthetic account A on both phones for QR identity association.
3. Verify both devices resolve to the same XMTP inbox ID while retaining separate installation keys, local databases, and database encryption keys.
4. Separately sign in as synthetic account B on one phone and exchange an encrypted DM with account A.
5. Test replay, expiry, wrong-account, wrong-inbox, changed-payload, backend mismatch, app restart, lost-device revocation, and recovery.
6. Record logs with identifiers redacted; never log signatures or credentials.

## Current blockers

- The compile-only GitHub Actions workflow is being repaired; the first two attempts failed in Android SDK setup before Kotlin compilation.
- The backend has not been deployed.
- A zero-cost always-on host has not been verified.
- The relay service is not implemented or deployed.
- No QR is implemented.
- No APK has been built.
- No physical two-phone test has been performed.
