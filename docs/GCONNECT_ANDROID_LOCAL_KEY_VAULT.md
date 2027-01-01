# GConnect Android local E2EE key vault

Date: 2027-01-02  
Status: local encrypted key-vault foundation implemented on branch `gconnect-secure-device-key-vault`.

## Implemented

- `DeviceKeyVault` creates one AES-256-GCM wrapping key inside Android Keystore.
- Keystore key material is non-exportable through the public app API; this class never returns the wrapping key bytes.
- Serialized protocol secret material can be stored/read as authenticated encrypted records.
- Each record uses a fresh randomized GCM IV and record-specific associated data, preventing ciphertext from being moved to another record name unnoticed.
- Encrypted records are saved atomically in `noBackupFilesDir/gconnect_e2ee_key_vault`.
- The app manifest already has `android:allowBackup="false"`; this vault additionally uses the no-backup app-private directory.
- A missing or permanently invalidated Keystore key is surfaced as an error. The code does not silently generate a replacement when encrypted records exist.
- Integrity failures, malformed records, and unsupported versions fail closed.
- `isWrappingKeyHardwareBacked()` reports the Android platform result. Hardware/TEE availability is not assumed and StrongBox is not claimed.

## Security boundaries and what is not yet complete

- This class is storage only. It does not generate MLS identity/signature keys and does not yet connect to the OpenMLS Rust/JNI proof of concept.
- The selected MLS library must create its own protocol-valid key material and serialize it using supported APIs before bytes are passed to this vault. Do not invent key formats or implement cryptographic primitives in app code.
- Existing offline-message and attachment queues already use their own Android Keystore AES-GCM aliases. They have not been migrated or changed by this step.
- This does not yet implement backup/recovery, trusted-device transfer, QR enrollment, device revocation, or key rotation.
- The vault wrapping key is installation/device-local. Clearing app data, uninstalling the app, factory reset, or losing/invalidating the Keystore key can make stored secrets unrecoverable unless a later, separately designed recovery flow exists.
- Signing out of the account must not automatically delete this vault; keys must remain associated with the device until an explicit device removal/secure-wipe flow is implemented.
- No private key, wrapping key, or plaintext message is uploaded to Supabase by this feature.

## Tests added

Instrumentation tests cover:
1. encrypted-at-rest bytes and read across a fresh vault instance;
2. record-ID binding through AES-GCM associated data;
3. tamper detection;
4. deletion of one record without damaging other records.

These tests require an Android runtime/emulator to execute. CI may compile instrumentation tests without executing them; a physical-device test remains required.

## Files

- `native-android/app/src/main/java/digital/bahram/ziruli/DeviceKeyVault.kt`
- `native-android/app/src/androidTest/java/digital/bahram/ziruli/DeviceKeyVaultInstrumentedTest.kt`
