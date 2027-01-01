# XMTP identity proof of concept (isolated)

This experiment is intentionally separate from the GConnect production Android app. It is based on the official XMTP Android SDK 8.0.0 and is intended for synthetic test identities only.

## Scope of this first scaffold

- Create and persist one XMTP signer per Android installation.
- Create/open an XMTP client against an explicitly supplied self-hosted backend URL.
- Display the public XMTP identity and inbox ID for verification.
- Keep the XMTP signer secret and local database encryption key separate.
- Provide a base for the later two-phone QR identity-association test.

## Not yet implemented / not yet proven

- There is no self-hosted XMTP backend deployed for this experiment.
- There is no Supabase test project or test-account binding endpoint deployed.
- The QR relay and cross-device signature exchange are not implemented in this scaffold.
- No two-phone test has been performed.
- No APK is built or released from this branch.

The reason for staging this work is important: an identity-association request needs a signature from the current inbox installation and a signature from the new identity. A QR that merely copies a key or public address is not a secure device-linking flow. The second phone must sign the exact XMTP request locally, and the first phone must apply the completed request. The relay must be one-time, authenticated, and short-lived.

## Build prerequisites

- JDK 17
- Android SDK 36
- Gradle 8.13+
- Android API 23+ device
- A dedicated XMTP self-hosted backend URL (not the existing Supabase database)
- Later phase: a dedicated Supabase test project and short-lived challenge relay

The project uses `org.xmtp:android:8.0.0`, which is the SDK version documented by XMTP at the time this scaffold was prepared. Do not point it at the production GConnect database or use real user accounts.

## Suggested two-phone test sequence after the relay is implemented

1. Install the same test build on both phones.
2. Phone A signs in as synthetic Supabase user A and creates the first XMTP inbox.
3. Phone B signs in as the same synthetic user A, creates a new local signer, and displays a QR challenge.
4. Phone A scans and verifies the new public identity/fingerprint, then creates the XMTP identity-association request with reassignment disabled.
5. Phone B signs that exact request locally; only the public signature returns through the relay.
6. Phone A applies the completed request; phone B creates its own installation for the existing inbox.
7. Verify both phones resolve to the same inbox ID but retain different signer identities, installation IDs, database files, and database encryption keys.
8. Separately test synthetic user B on one phone and exchange an encrypted DM with user A. Do not use the same test identity for two unrelated inboxes.
9. Test expiry, replay, altered request, wrong inbox, app restart, lost-device revocation, and recovery.

## Security rules

- Never log or display signer private bytes or database encryption keys.
- Never send Supabase access/refresh tokens, passwords, recovery secrets, or private keys in QR.
- Keep each phone's signer and database encryption key under that phone's Android Keystore wrapping key.
- Keep one stable database key and local database per installation across app restarts.
- Fail closed on backend mismatch, inbox mismatch, expired/replayed challenge, or identity reassignment.
- This experiment must not alter GConnect's existing Supabase Auth, history, schema, or messaging path.
