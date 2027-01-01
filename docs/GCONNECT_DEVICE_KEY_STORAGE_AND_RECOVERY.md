# GConnect device private-key storage and recovery design

Date: 2027-01-02
Status: architecture proposal only. No cryptographic code or database changes made.

## 1. Findings in the current Android project

- The active native app manifest is `native-android/app/src/main/AndroidManifest.xml`; it sets `android:allowBackup="false"`. (The separate legacy/root `android/` Flutter manifest is not the native GConnect app.)
- The existing Supabase Auth session is stored by the current auth client in app preferences; it is an account login credential, not an E2EE identity key and must never be repurposed as one.
- There is no E2EE device-key store, device-linking flow, encrypted key backup, or key recovery flow in the current app.
- A successful Supabase login on a second phone must not automatically grant access to old E2EE message keys.
- Because Android Keystore keys are device-bound and normally non-exportable, reinstalling or moving to another phone cannot be treated as a transparent copy of the old device's private key.

## 2. Per-device key hierarchy

Each app installation receives a random stable device ID and an independent protocol identity.

### Device-bound keys
- Generate device signing/agreement keys using the selected audited E2EE protocol/library, not custom cryptographic primitives.
- Store non-exportable Android Keystore wrapping/authentication keys under app-private aliases.
- Encrypt local protocol state (ratchet/session state, pre-key private material where supported, local key metadata) with an authenticated encryption scheme; wrap the local database key using Android Keystore.
- Prefer hardware-backed Keystore/TEE where available. Treat StrongBox as an optional capability, not a hard requirement; handle unsupported algorithms and StrongBoxUnavailableException with a documented fallback.
- Check and record key security level locally. Do not claim hardware backing unless verified; remote attestation is a separate privacy-sensitive feature and is not required for the first version.
- Require device unlock or recent biometric/PIN authentication for high-risk export/recovery operations, not for every ordinary message unless UX testing supports it.

### Public registration
- Publish only public identity/pre-key material and device metadata to authenticated GConnect endpoints.
- Never upload private identity keys, raw backup keys, Keystore blobs that are assumed portable, or Supabase access/refresh tokens as encryption material.
- Bind every published key bundle to account ID, device ID, protocol version, and a signed key identity.
- Device list and key changes must be authenticated and auditable.

## 3. Preferred second-device enrollment: trusted-device QR approval

1. New phone signs in to the existing Supabase account. This authenticates the account only; it does not yet decrypt E2EE history.
2. New phone creates its own device ID and fresh key pair in its own Keystore, then displays a short-lived QR challenge containing the new device's public key/fingerprint and a random nonce.
3. Existing trusted phone scans the QR and shows a clear device name, approximate context, and matching safety number/fingerprint for user confirmation.
4. Existing phone signs an enrollment approval with its device identity and sends the approval to the service. Server validates account membership, nonce expiry, one-time use, and revocation state.
5. Existing phone establishes an authenticated encrypted channel directly to the new phone's ephemeral public key and transfers only the protocol-defined account/device state and user-approved history key material. The service relays ciphertext only.
6. New phone stores its own local state encrypted under its own Keystore wrapping key. The old phone's private device key is never copied.
7. Both phones show the new device in a device-management screen. User can revoke it later.

QR enrollment must be one-time, short-lived, replay-protected, and visibly confirmed on the trusted phone. A QR code alone is not proof of proximity if it can be photographed or relayed; the user must compare/confirm the fingerprint on both screens.

## 4. Lost-device and account recovery

Offer a separate user-held recovery secret generated randomly by the app (high entropy, not derived directly from the account password).

- Show the recovery secret once, with a confirmation step and clear warning that losing it and all trusted devices may make old encrypted history unrecoverable.
- Derive a backup wrapping key from the recovery secret using a vetted password KDF with a random salt and parameters selected for Android performance; use a high-entropy random recovery secret rather than a short PIN.
- Encrypt a backup archive containing only protocol-supported recoverable account state and user-selected history keys. Use authenticated encryption and bind account ID, backup version, and protocol version as associated data.
- Store only the encrypted archive, salt, nonce, and non-secret metadata on the service. The service must not know the recovery secret or be able to decrypt the archive.
- On a new phone, user signs in to the existing account, enters the recovery secret, verifies the archive metadata, decrypts locally, then generates a fresh device identity and registers it.
- Revoke lost devices and rotate/replenish protocol keys after recovery. Notify other active devices where possible.

Do not use the Supabase password, email reset link, SMS/OTP, FCM token, or service-role key as the recovery key. Password reset must not silently restore E2EE keys.

## 5. Backup scope and limitations

- Device identity private keys should remain device-bound; do not copy them to another phone.
- Transfer/backup only protocol-defined state that the chosen library explicitly supports exporting safely. Some ratchet/session state may require protocol-specific migration rather than copying arbitrary database files.
- Keep Android Auto Backup disabled for E2EE key material. If general chat cache backup is later introduced, explicitly exclude key stores, secrets, and encrypted key envelopes unless the dedicated recovery flow owns them.
- Uninstall, factory reset, lost device, damaged secure hardware, or cleared app data can make device-bound keys unavailable. Explain the recovery consequences before enabling E2EE.
- If the user has neither a trusted device nor their recovery secret, old E2EE content may be permanently unrecoverable. Do not add a server backdoor.

## 6. Device revocation and key-change safety

- Maintain a per-account device registry with device ID, public identity fingerprint, creation/last-seen timestamps, protocol version, status, and revocation timestamp.
- Only the authenticated device owner can enroll/revoke devices; use server-validated RPCs and least-privilege RLS.
- Revocation must stop new key distribution and message delivery to that device, invalidate its outstanding pre-keys, and trigger protocol-defined session/key rotation with remaining devices.
- Existing ciphertext already downloaded by a revoked/lost device cannot be remotely erased. State this limitation honestly.
- Surface unexpected identity-key changes and require explicit user verification before suppressing warnings.

## 7. Recommended UX

- Settings → Privacy & Security → Your devices.
- Show this phone as “This device” and other linked devices with last-active time and a fingerprint/safety number.
- “Link a device” starts the QR flow.
- “Create recovery key” and “Restore with recovery key” are separate, explicit actions.
- “Sign out device” and “Revoke lost device” are distinct actions with confirmation.
- Do not display “E2EE enabled” until the protocol, key lifecycle, and recipient-device coverage are actually active and verified.

## 8. Implementation gates (not started)

1. Select the E2EE protocol/library and settle license/maintenance questions.
2. Prototype Android Keystore generation/wrapping on minSdk and target devices; verify Galaxy A15 capability without assuming StrongBox.
3. Define device registry schema/RPCs in new isolated `gconnect_*` objects with RLS tests; no existing auth or legacy data mutation.
4. Implement local encrypted state storage and key invalidation handling.
5. Implement QR trusted-device enrollment and anti-replay tests.
6. Implement user-held recovery secret and encrypted backup/restore with tamper/wrong-secret tests.
7. Implement revocation, key rotation, notifications, and multi-device protocol behavior.
8. Conduct independent security review and physical two-device tests before enabling E2EE.

## 9. Explicit non-changes in this design step

- No Android source code or dependency changed.
- No Supabase migration, table, RPC, Auth setting, or existing record changed.
- No existing accounts, messages, attachments, or history changed.
- No device keys or recovery secrets were generated.
- No APK was built.
- PR #10 remains open/unmerged and `main` remains untouched.

## References

- Android Keystore: https://developer.android.com/privacy-and-security/keystore
- Android key attestation: https://developer.android.com/privacy-and-security/security-key-attestation
- Android StrongBox considerations: https://developer.android.com/privacy-and-security/keystore
- OWASP MAS Android Keystore guidance: https://mas.owasp.org/MASTG-KNOW-0043/
