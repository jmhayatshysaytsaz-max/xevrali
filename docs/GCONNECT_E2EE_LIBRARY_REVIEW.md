# GConnect E2EE library review

Review date: 2027-01-02
Status: research only; no cryptographic dependency added and no message behavior changed.

## Decision summary

Do not add a cryptographic dependency yet. The available candidates have material integration or product risks that must be resolved before they can safely protect real user conversations.

## Candidate A: Signal libsignal (Android)

Official project: https://github.com/signalapp/libsignal

- Implements the Signal Protocol, including Double Ratchet, and publishes Android artifacts for arm64-v8a.
- Requires both `libsignal-android` and `libsignal-client`, plus a dedicated Maven repository.
- The upstream README explicitly says use outside Signal is unsupported and APIs/implementations may change without notice.
- License is AGPLv3. This creates a significant distribution and source-compliance question for GConnect; it must be reviewed before adoption.
- Therefore technically relevant, but not approved for integration without a legal/license decision and a pinned-version compatibility spike.

## Candidate B: OpenMLS

Official project: https://github.com/openmls/openmls
Protocol: IETF RFC 9420, https://www.rfc-editor.org/rfc/rfc9420

- OpenMLS is a Rust implementation of MLS, a group messaging protocol designed for two or more participants.
- Its project documentation lists aarch64 Android among targets that are built in CI but are currently marked unsupported/not tested.
- Android integration would require a maintained JNI/UniFFI bridge, native build/release pipeline, state persistence design, and independent Android tests.
- This is not a drop-in Kotlin library and is not the first choice for a direct-message pilot.

## Candidate C: Molly fork of libsignal

Project: https://github.com/mollyim/libsignal
Published Android artifact metadata: https://central.sonatype.com/artifact/im.molly/libsignal-android

- It offers Android artifacts and is a fork of libsignal.
- The published metadata identifies AGPL-3.0-only licensing.
- A fork does not remove upstream protocol/API compatibility, maintenance, and license obligations.
- Not approved until maintenance cadence, patch divergence, API surface, and license implications are independently reviewed.

## Required gate before implementation

1. Decide whether GConnect can comply with AGPLv3 obligations or require a permissively licensed alternative.
2. Select a protocol with a documented multi-device model and a maintained Android integration.
3. Pin an exact release and verify artifact provenance, arm64-v8a support, minSdk 23 compatibility, and reproducible CI resolution.
4. Prototype only in an isolated branch/module with synthetic test accounts; do not alter production message tables or legacy history.
5. Define device key backup/recovery, revocation, key changes, and multi-device fan-out before any real user data is encrypted.
6. Obtain an independent security review before enabling E2EE for users.

## Explicit non-changes

- No dependency was added to the Android app.
- No Supabase schema, RPC, Auth, message, attachment, or storage data was changed.
- No plaintext legacy message was migrated or relabeled.
- No E2EE badge or security claim was added to the UI.
- PR #10 remains open and unmerged; main remains untouched.
- No APK or release artifact was built.

## Sources reviewed

- Signal libsignal README: https://github.com/signalapp/libsignal
- OpenMLS README: https://github.com/openmls/openmls
- OpenMLS platform support: https://openmls.tech/
- Molly libsignal Android artifact: https://central.sonatype.com/artifact/im.molly/libsignal-android
- IETF MLS RFC 9420: https://www.rfc-editor.org/rfc/rfc9420
