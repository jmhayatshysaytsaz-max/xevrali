# XMTP identity proof of concept (isolated)

This experiment is intentionally separate from the GConnect production Android app. It uses synthetic XMTP identities only. Nothing in this folder changes the GConnect production schema, auth, messages, or release workflow.

## Implemented

- Native Android starter app using `org.xmtp:android:8.0.0`.
- Local signer creation and encrypted persistence in an Android Keystore-backed AES-256-GCM vault.
- A separate 32-byte local database encryption key and per-installation storage label.
- Create/open client screen for an explicitly supplied HTTPS self-hosted backend.
- QR generation and camera scanning for the two-stage pairing flow.
- XMTP identity signature request on Phone A; Phone B signs the exact SDK-generated request text with its own local signer; Phone A applies the returned public signature.
- Separate Android local keys and databases; no private key is copied between devices.
- Isolated Docker Compose definition for PostgreSQL 17 and the official XMTP backend image `ghcr.io/xmtp/backend:8.0.0-rc5`.
- A standalone short-lived pairing relay with owner/join capability tokens, request digest binding, 120-second expiry, one-time signature submission/consumption, rate limiting, body-size checks, constant-time token comparison, and no request-body logging.
- Node tests for relay create/read/sign/result/consume, bad-token rejection, expiry, and replay rejection.

## Automated checks: passed

The current branch CI run (compile-only workflow) successfully:
- Set up Java 17 and Android SDK 36.
- Compiled the PoC Android Kotlin sources with Gradle 8.13.
- Ran the Node pairing relay tests.

The current backend integration CI run successfully:
- Started PostgreSQL 17.
- Started the official XMTP backend container and confirmed its gRPC listener.
- Created two independent XMTP identities and linked the second identity to the first identity's inbox.
- Confirmed both identities resolve to the same inbox ID.
- Created a third independent synthetic user and sent an XMTP DM.
- Synced and decrypted the message on the recipient client and verified the text.

These are automated GitHub Actions tests against an ephemeral backend. They are not a physical two-phone test.

## Not yet implemented or proven

- No public backend has been deployed. The Docker Compose stack is ready for local development and CI only.
- No free public always-on gRPC host with durable PostgreSQL 17 has been verified.
- The Android QR/camera flow has compiled but has not yet been run on two physical phones.
- The relay is not deployed; its in-memory pending sessions are intentionally lost on restart/sleep.
- No dedicated Supabase test project or Supabase JWT/account binding is configured. Existing GConnect/ZIRULI projects are not used.
- No lost-device revocation, production recovery, or multi-device security review has been completed.
- No APK has been packaged or released.

## Run the local backend

1. Install Docker Engine and Docker Compose.
2. Copy `server/.env.example` to `server/.env`.
3. Replace the placeholder password with a long random local-only value.
4. From `server/`, run `docker compose up -d`.
5. Check `docker compose ps` and `docker compose logs xmtp-backend`.

The test database uses PostgreSQL 17. Keep the stable backend identifier in `server/xmtp-backend/config.toml` unchanged after a client first connects. No S3 attachment store is configured in this first experiment.

## Run relay tests locally

```sh
cd relay
npm test
npm start
```

The relay listens on port 3000 by default. Put it behind HTTPS before using it from remote Android devices. Its in-memory sessions last at most 120 seconds; they are not durable and are not suitable for production.

## Run backend identity and DM test locally

Start the backend using the instructions above, then:

```sh
cd integration
npm install
XMTP_BACKEND_URL=http://127.0.0.1:5050 npm test
```

This creates synthetic identities in memory and verifies account association plus encrypted DM delivery. It is an isolated protocol test, not a production security audit.

## Hosting decision (January 2, 2027)

A public, always-on, zero-cost host for the XMTP backend has not been verified. Render free web services sleep after 15 minutes without inbound traffic, and free Postgres expires 30 days after creation. Render also documents no native external gRPC/mTLS support, and its attempt to provision the relay returned HTTP 402 requesting payment information. No Render service, paid plan, or card was added.

The local Docker Compose stack is ready for controlled development and automated tests, not public production. No paid plan, paid database, or external host has been created.

## Security boundary

- Never send or log signer private bytes, database keys, Android Keystore material, Supabase tokens, passwords, or recovery secrets.
- The relay uses random capability tokens for this isolated demo. This is not a substitute for production Supabase JWT authentication and account ownership checks.
- Fail closed on expiry, replay, altered request digest, backend mismatch, inbox mismatch, and new-identity mismatch.
- Keep this experiment separate from production GConnect until the protocol is independently reviewed and the user explicitly authorizes integration.
