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


## 2027-01-02 follow-up: protocol selection decision

### Current evidence rechecked

**Signal libsignal**
- The current upstream README describes platform-agnostic Java/Swift/TypeScript APIs backed by Rust, including the Signal Protocol/Double Ratchet, and a device-transfer component.
- The README lists Android artifacts for arm64-v8a.
- Upstream explicitly says use outside Signal is unsupported and that APIs/implementations, including bridge layers, may change without notice.
- The repository is licensed under AGPLv3.
- Conclusion: technically the closest fit for a mature 1:1 asynchronous messaging protocol and device-transfer model, but **not approved for GConnect integration** until licensing/distribution implications are reviewed and a stable supported integration path is demonstrated.

**OpenMLS**
- OpenMLS implements IETF MLS (RFC 9420), a group messaging protocol.
- Its README currently lists `aarch64-linux-android` as built on CI but unsupported/not tested.
- Conclusion: relevant for a later group-encryption investigation, but **not approved as the immediate Android implementation**. It requires an Android JNI/UniFFI bridge, native build pipeline, persistence integration and device-level tests. Its group focus does not by itself solve the current 1:1 multi-device rollout.

**Molly libsignal fork**
- A fork does not remove the upstream protocol/API compatibility burden. The previously reviewed published Android artifact is AGPL-3.0-only.
- Conclusion: not approved as a licensing workaround or as a default dependency.

### Decision

No production E2EE library/protocol dependency is selected in this step.

Recommended direction, subject to the gates below:
1. Keep the Signal Protocol family as the **technical reference candidate** for private 1:1 messaging, but do not integrate upstream libsignal until the AGPLv3 obligations and support/maintenance risk are resolved.
2. Keep MLS/OpenMLS as a **separate future group-encryption candidate**, not as a substitute for the 1:1 protocol or a drop-in Android SDK.
3. Do not write a custom Double Ratchet, X3DH/PQXDH, MLS, key exchange, signature, or cryptographic storage implementation.
4. Do not use a fork solely to bypass licensing or upstream support constraints.
5. If GConnect must remain under a permissive/open-source-compatible distribution model without AGPL obligations, run a separate candidate search for a maintained, independently audited implementation with explicit Android support and a documented multi-device model. Do not assume a generic Noise/Tink/crypto-primitives library is a complete messaging protocol.

### Blocking gates before a final choice

- Written legal review of AGPLv3 obligations for the intended GConnect distribution and source-availability model, or a separately vetted alternative license.
- Confirmed project maintenance policy and compatibility/version pinning strategy.
- Reproducible Gradle resolution for the exact artifact and Android ABI/minSdk 23.
- Verified support for asynchronous multi-device fan-out, device linking, key changes, revocation and session recovery.
- Test vectors/interoperability tests and an isolated proof-of-concept using synthetic accounts only.
- Independent security review before real-user rollout.

### Architecture implications

- The existing app remains plaintext at the application layer until a complete protocol is integrated; TLS/RLS do not make it E2EE.
- Existing legacy messages must remain explicitly legacy plaintext; no automatic server-side conversion or misleading encryption badge.
- Device registry/QR design remains protocol-neutral until exact identity/signature/key-bundle formats are selected.
- Group chats and channels must not be labeled E2EE based only on a future 1:1 implementation.
- No changes to Supabase Auth, current tables/RPCs, message payloads, Android dependencies, or application code were made by this review.

### Sources rechecked

- Signal libsignal README: https://github.com/signalapp/libsignal/blob/main/README.md
- OpenMLS README/platform targets: https://github.com/openmls/openmls/blob/main/README.md
- OpenMLS project and maintenance information: https://openmls.tech/
- MLS standard: https://www.rfc-editor.org/rfc/rfc9420
- Signal libsignal license: https://www.gnu.org/licenses/agpl-3.0.html
