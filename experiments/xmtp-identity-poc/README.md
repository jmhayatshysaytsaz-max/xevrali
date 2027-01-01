# XMTP identity proof of concept (isolated)

This experiment is intentionally separate from the GConnect production Android app. It uses synthetic XMTP identities only. Nothing in this folder changes the GConnect production schema, auth, messages, or release workflow.

## Implemented in this branch

- Native Android starter app using `org.xmtp:android:8.0.0`.
- Local signer creation and encrypted persistence in an Android Keystore-backed AES-256-GCM vault.
- A separate 32-byte local database encryption key and per-installation storage label.
- Create/open client screen for an explicitly supplied HTTPS self-hosted backend.
- Isolated Docker Compose definition for PostgreSQL 17 and the official XMTP backend image `ghcr.io/xmtp/backend:8.0.0-rc5`.
- A standalone short-lived pairing relay with owner/join capability tokens, request digest binding, 120-second expiry, one-time signature submission/consumption, rate limiting, body-size checks, constant-time token comparison, and no request-body logging.
- Node tests for the relay create/read/sign/result/consume path, bad token rejection, expiry, and replay rejection.
- Compile-only Android GitHub Actions workflow. It does not package or publish an APK.

## Not yet implemented or proven

- The Android UI does not yet generate/scan pairing QR codes or call the relay.
- The XMTP backend has not been run successfully in a public deployment or on two phones.
- The relay is not deployed; its in-memory pending sessions are intentionally lost on restart/sleep.
- No dedicated Supabase test project or Supabase JWT/account binding is configured. The existing GConnect and ZIRULI projects are not used.
- No successful Android compile result has yet been confirmed for the current HEAD.
- No synthetic two-user end-to-end encrypted DM test has been completed.
- No physical two-phone test has been performed.
- No APK has been packaged or released.

## Important protocol detail

A phone is not paired by copying its private key. To add a second independent XMTP identity to an existing inbox, XMTP requires approval from both the existing member and the new identity. The existing phone creates the SDK signature request and signs it with its existing local signer. The new phone signs the exact same SDK-generated signature text with its own local signer. Only public signature bytes and request metadata travel through the relay. The existing phone attaches the new signature and applies the completed SDK request. XMTP remains the authority that validates the identity update.

After the new identity is linked, each phone keeps its own installation key, local database, and database encryption key. The app must confirm that both resolve to the same inbox ID before reporting pairing success.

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

## Security boundary

- Never send or log signer private bytes, database keys, Android Keystore material, Supabase tokens, passwords, or recovery secrets.
- The relay uses random capability tokens for this isolated demo. This is not a substitute for production Supabase JWT authentication and account ownership checks.
- Fail closed on expiry, replay, altered request digest, backend mismatch, inbox mismatch, and new-identity mismatch.
- Keep this experiment separate from production GConnect until the protocol is independently reviewed and the user explicitly authorizes integration.
