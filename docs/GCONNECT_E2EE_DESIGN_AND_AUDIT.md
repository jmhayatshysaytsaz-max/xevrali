# GConnect end-to-end encryption (E2EE) design and audit

Status: design/audit only. No encryption has been implemented by this document.

## 1. Current security boundary observed in the code

The current Android messaging client sends message text to the authenticated `gconnect_send_text` RPC as `message_text`, reads the `body` column from `gconnect_messages`, and updates that body directly when editing. The message model exposes the body as ordinary text.

Attachments are uploaded as the original byte array to the `gconnect-media` Storage bucket. Downloads and media forwarding read and upload those bytes without a client-side encryption step.

Consequently, the current implementation is **not end-to-end encrypted**. Supabase authentication, RLS, RPC membership checks, signed attachment URLs, and TLS protect access and transport, but they do not prevent the service/database/storage operators or a sufficiently privileged backend component from accessing plaintext.

## 2. Goals and non-goals

Goals:
- Encrypt private-conversation message content and attachment bytes on sender devices before they reach Supabase.
- Decrypt only on authorized recipient devices.
- Keep Supabase responsible for authentication, membership, routing, ciphertext storage, receipts, and delivery—not plaintext access.
- Preserve existing accounts, conversation IDs, message IDs, and legacy history.
- Support multiple devices per account with explicit device identity and key lifecycle.
- Make migration gradual and visible; never silently label legacy plaintext as encrypted.

Non-goals for the first stage:
- Claiming that the whole app is encrypted merely because message bodies are encrypted.
- Encrypting public profile fields, presence, timestamps, group names, or other metadata by default.
- Adding cryptographic algorithms or custom key exchange primitives from scratch.
- Enabling E2EE for groups/channels until a reviewed group-key protocol is selected.

## 3. Required architecture

### Device identity and keys
- Each installation must have its own cryptographic device identity and private key material.
- Private keys must remain on-device and be protected using Android Keystore-backed key encryption where supported.
- Publish only public identity/pre-key material through dedicated authenticated GConnect tables/RPCs.
- Device revocation, key rotation, lost-device recovery, and new-device verification must be defined before enabling E2EE.
- A server-side account password, Supabase service role, or FCM token must never be used as an encryption key.

### Direct messages
- Use a maintained, audited protocol/library for asynchronous multi-device messaging (Signal-style X3DH/PQXDH + Double Ratchet, or a supported equivalent); do not implement primitives manually.
- Encrypt the message payload on the sender device. The server stores only versioned ciphertext and the minimum routing metadata.
- Include authenticated associated data binding the ciphertext to conversation ID, sender device ID, message ID/nonce, and protocol version to prevent cross-context substitution.
- Handle out-of-order delivery, duplicate retries, replay protection, device additions, and key changes.
- Until a recipient device has valid published key material, the app must clearly report that encrypted delivery is unavailable rather than silently sending plaintext.

### Attachments
- Generate a fresh random content-encryption key per attachment and encrypt bytes locally with an authenticated encryption mode (for example AES-GCM using a vetted implementation).
- Upload ciphertext only. Encrypt the content key and attachment metadata inside the message payload for each authorized recipient device/session.
- Media forwarding must download ciphertext, decrypt only on the forwarding device, then re-encrypt with a new content key for the destination conversation. Never copy a key across unrelated conversations.
- Preserve size limits and MIME validation, but treat MIME/name as untrusted metadata.

### Groups and channels
- Do not reuse a single static group key without rotation.
- Select and review a group protocol such as MLS (RFC 9420) or a proven sender-key design with explicit membership-change rekeying.
- Membership additions/removals must create a new epoch/key state; removed members must not decrypt future messages.
- Channels require a clear publisher/reader key policy. Admin-only publishing does not itself provide confidentiality.

### Push, search, moderation, and backups
- FCM payloads must contain no plaintext message preview for E2EE conversations; send a generic notification and fetch ciphertext after opening the app.
- Server-side full-text search cannot search encrypted message bodies. Add local decrypted search or an explicitly opt-in privacy trade-off; never index plaintext on the server while claiming E2EE.
- Server-side moderation cannot inspect encrypted content. Reports may allow the reporting user to attach selected decrypted evidence with explicit consent.
- Backups must be encrypted with a key unavailable to Supabase. Recovery and lost-key consequences must be explained to users.
- Receipts, timestamps, sender/recipient IDs, conversation membership, and traffic patterns remain metadata unless separately protected.

## 4. Safe migration plan

1. **Protocol and dependency review (current stage):** choose a maintained Android-compatible implementation, review license, maintenance status, platform support, multi-device behavior, and interoperability. Do not write custom crypto.
2. **Schema addition only:** add isolated `gconnect_*_devices`, public-key/pre-key, and encrypted-payload fields/tables with strict RLS/RPC policies. Do not rewrite or delete legacy rows.
3. **Local key store:** implement device registration, secure local storage, key backup/recovery UX, and revocation tests.
4. **Direct-message pilot:** enable E2EE only for newly created/test direct conversations after both sides have compatible keys. Keep legacy messages readable as legacy plaintext, clearly marked.
5. **Attachment encryption:** implement encrypted upload/download and re-encrypt-on-forward; test corruption, tampering, retry, and large files.
6. **Push and search changes:** remove plaintext previews for encrypted chats and add local search.
7. **Group/channel protocol:** only after direct-message protocol and lifecycle are independently reviewed and tested.
8. **Security review and two-device tests:** verify no plaintext in database rows, storage objects, logs, push payloads, or analytics; test new device, revoked device, lost key, replay, tampering, offline delivery, and membership changes.

## 5. Compatibility constraints

- Keep the existing Supabase Auth project and all current user accounts.
- Keep current `gconnect_*` isolation and do not alter legacy ZIRULI tables.
- Preserve current conversation/message identifiers and existing history.
- Do not migrate old plaintext messages by pretending they are encrypted; optional user-initiated re-send is safer than an impossible server-side conversion.
- Existing text search, admin moderation, message previews, and media forwarding will need explicit E2EE-aware behavior.
- Do not change `main`, merge PR #10, or create a release APK as part of this design stage.

## 6. Current conclusion

The present app is not E2EE. The next implementation decision depends on a vetted protocol/library choice and a clear multi-device key-recovery model. Until those are settled, adding ad-hoc encryption or only encrypting database columns would create a misleading and potentially unsafe security claim.
