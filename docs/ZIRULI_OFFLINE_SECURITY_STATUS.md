# ZIRULI — offline security and encryption status

## Implemented protections

- Supabase REST, Realtime and Storage requests use HTTPS/TLS and the signed-in Supabase access token.
- Database access is governed by Supabase RLS. Message inserts require the authenticated sender to be a member of the conversation; group restriction triggers and block checks are applied server-side.
- Offline text messages are encrypted at rest using AES-256-GCM with a key stored in Android Keystore.
- Offline attachments and voice notes are encrypted at rest using AES-GCM with an Android Keystore key.
- Offline queue contents remain in app-private storage and are not uploaded until the user explicitly selects Retry. Cancel removes the local pending item.
- Stable client IDs are used for text and attachment retry paths to reduce duplicate messages.
- The offline queue survives process death and app updates while app data and Android Keystore keys remain intact. It is not recoverable after uninstall/data wipe; this is intentional because unsent content must remain local and must not be sent to a server backup.

## Not implemented: end-to-end encryption

ZIRULI does not currently implement end-to-end encryption (E2EE). TLS protects data in transit and RLS controls server-side access, but the Supabase backend can still read message content and attachment bytes. Local encryption of the unsent queue is not E2EE.

A proper E2EE rollout needs a reviewed protocol and library, per-device identity keys, authenticated key verification, direct-chat session establishment, group sender-key distribution and rotation, multi-device recovery, attachment encryption, key-change handling, and security testing. Do not invent a home-grown cryptographic protocol or describe the app as end-to-end encrypted until that work is implemented and independently reviewed.

## Database security review status

The new FCM token table has RLS enabled and one owner-scoped authenticated policy. Existing message, membership, block, invite and group-restriction rules are present. However, the current Supabase security advisor still reports:
- nine pre-existing SECURITY DEFINER RPCs executable by authenticated users; each must be reviewed individually before changing execution privileges;
- anonymous-access policy lint warnings across existing tables and Storage/realtime objects, although a direct `pg_policies` query for explicit `anon`/`public` policy roles returned no rows;
- leaked-password protection disabled in Supabase Auth.

These findings are not silently waived. The full RPC/table audit and enabling leaked-password protection remain open security work.
