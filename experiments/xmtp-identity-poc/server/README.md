# Isolated XMTP test server

This folder contains a local-only XMTP backend stack. It is not connected to GConnect production data.

## Start the XMTP backend locally

1. Install Docker Engine and Docker Compose.
2. Copy `.env.example` to `.env`.
3. Replace `POSTGRES_PASSWORD` in `.env` with a long random local-only password.
4. From this folder, run `docker compose up -d`.
5. Check `docker compose ps` and `docker compose logs xmtp-backend`.

The PostgreSQL service uses major version 17. XMTP is pinned to the official `ghcr.io/xmtp/backend:8.0.0-rc5` image. The test backend binds only to localhost port 5050. The stable backend identifier in `xmtp-backend/config.toml` must not be changed after any test phone connects; XMTP clients bind their local database to that identifier.

No S3 attachment store is configured in this first experiment. Remote attachment upload is therefore intentionally unavailable.

## Pairing relay

The sibling `../relay` directory contains the separate HTTPS QR signature relay. It holds only short-lived public pairing metadata and a public signature response; it never receives private keys, local database keys, or Supabase tokens. The relay is memory-only by design: restarts, deploys, and sleep can invalidate pending pairings. Pairings expire after 120 seconds and can be consumed only once.

Run locally:

```sh
cd ../relay
npm test
npm start
```

The relay binds to port 3000 by default. Put it behind HTTPS before scanning QR codes from a second device.

## Hosting decision (January 2, 2027)

A public, always-on, zero-cost host for the XMTP gRPC backend has not been verified. Render free services sleep after 15 minutes without inbound traffic, and free Postgres expires 30 days after creation. Render also documents no native external gRPC/mTLS support, which fails a core XMTP backend requirement. Do not deploy the XMTP backend to Render.

The local Docker Compose stack is ready for controlled development and automated tests, not public production. No paid plan, paid database, or external host has been created.
