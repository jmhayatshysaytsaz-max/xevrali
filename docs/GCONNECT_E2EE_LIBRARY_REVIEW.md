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


## 2027-01-02 follow-up: permissive-license Android alternatives

This follow-up screens alternatives against the actual GConnect constraints: native Kotlin/Android client, existing Supabase delivery and account architecture, asynchronous delivery while recipients are offline, multiple devices per account, and no new paid service. A permissive license alone is not enough; a generic cryptographic toolkit is not a complete messaging protocol.

### Candidate D: Matrix Rust SDK / matrix-sdk-crypto-ffi

Official projects:
- https://github.com/matrix-org/matrix-rust-sdk
- https://github.com/matrix-org/matrix-rust-components-kotlin

Evidence:
- The Matrix Rust SDK is Apache-2.0 and is maintained/sponsored by Element; Element uses it in Element X on Android and iOS.
- Its `matrix-sdk-crypto` crate is described as a standalone E2EE state machine with no network I/O.
- The upstream bindings directory explicitly lists UniFFI Kotlin bindings for `matrix-sdk-crypto`; the Kotlin distribution repository publishes Android AARs and documents Android targets including `aarch64-linux-android`.
- The SDK's own README describes the SDK as production-ready and used by Element X, while its generated bindings and API may evolve with upstream releases.

Assessment:
- **Best permissively licensed candidate discovered for a deeper technical spike**, because it has an actual maintained Android/Kotlin distribution path and an established production user.
- Important incompatibility: this is Matrix E2EE (Olm/Megolm/Matrix device and room semantics), not a generic drop-in Signal replacement for GConnect's custom Supabase message protocol. The crypto FFI is Matrix-specific even though it has no network I/O. Integrating it would require adapting GConnect's identity, device, key distribution, event, persistence, and recovery model to the Matrix crypto state machine; it may effectively pull GConnect toward Matrix protocol semantics.
- Do not add the AAR or call this compatible until a code-level API and protocol-fit review proves that it can be used without replacing the existing Supabase architecture or creating an unsafe custom protocol adapter.
- Status: **investigate further; not approved for production integration**.

### Candidate E: Cossack Labs Themis

Official project: https://github.com/cossacklabs/themis
Documentation: https://docs.cossacklabs.com/themis/crypto-theory/cryptosystems/secure-session/

Evidence:
- The project repository identifies Apache-2.0 licensing and provides Java/Kotlin Android APIs.
- Secure Session supports authenticated peer negotiation, forward secrecy, replay protection, and persistent/restorable session state.

Assessment:
- Useful cryptographic building blocks, but Secure Session is a stateful peer-session mechanism and Secure Message is a general public-key message primitive.
- The documentation does not establish a complete asynchronous multi-device messaging protocol with pre-key delivery, independent device identities, per-device fan-out, device linking/revocation, and history recovery matching GConnect's requirements.
- Adopting it would leave GConnect responsible for designing and reviewing substantial protocol lifecycle logic. That would be an unsafe substitute for adopting a complete, independently reviewed messaging protocol.
- Status: **not suitable as the complete GConnect E2EE protocol**; retain only as a possible building-block reference, not a selected dependency.

### Candidate F: Trixnity Kotlin Matrix SDK

Official project: https://github.com/connect2x-de/trixnity
Matrix SDK directory: https://matrix.org/ecosystem/sdks/

Evidence:
- Trixnity is a Kotlin multiplatform Matrix SDK; the Matrix SDK directory lists the core Trixnity SDK as stable and Apache-2.0.
- The Trixnity project documents an Android/JVM target and a `trixnity-olm` module wrapping the legacy libolm implementation.
- The separate Trixnity Messenger project is listed as AGPL-3.0-only.

Assessment:
- Kotlin/Android integration is attractive, but its documented Olm wrapper uses libolm. Matrix.org has formally deprecated libolm in favour of vodozemac and recommends migration to vodozemac; new work should not select a deprecated crypto implementation.
- Trixnity is also Matrix-oriented, not a drop-in protocol module for the current Supabase messaging architecture.
- The AGPL-3.0-only Trixnity Messenger project is not a permissive-license workaround.
- Status: **not selected** unless the project demonstrates a maintained vodozemac-backed Android crypto path under a suitable license and a compatible integration model.

### Comparative result

| Candidate | License / Android path | Fit for GConnect today | Result |
|---|---|---|---|
| Matrix Rust SDK crypto FFI | Apache-2.0; Kotlin UniFFI and Android AAR path | Strong engineering maturity, but Matrix-specific device/room model and integration changes | Further technical review |
| Themis | Apache-2.0; Java/Kotlin Android APIs | Secure primitives/session, not a complete offline multi-device messaging protocol | Not a complete solution |
| Trixnity | Apache-2.0 core; Kotlin Android; libolm wrapper documented | Matrix-specific and legacy libolm concern; Messenger package AGPL-only | Not selected |
| Signal libsignal | AGPLv3; Android artifacts | Strong protocol fit, but licensing and unsupported external-use concerns remain | Not approved |
| OpenMLS | Rust; Android target built but unsupported/not tested | Group protocol, not immediate DM solution; JNI/UniFFI and integration work | Future group candidate |

### Updated decision

No candidate has yet passed all GConnect gates. The Matrix Rust SDK crypto FFI is the leading permissive-license research candidate, but it is **not yet a selected protocol**. The next safe step is a read-only API and architecture compatibility review of its Kotlin crypto bindings and device/key lifecycle, comparing those interfaces against GConnect's existing device registry and QR-enrollment design. If the required Matrix semantics cannot be used without replacing Supabase delivery or inventing a bespoke adapter, reject it rather than forcing integration.

No cryptographic dependency, application code, database schema, Supabase data, or message behavior was changed in this follow-up. No APK was built. PR #10 remains open and unmerged; `main` remains untouched.

### Sources added

- Matrix Rust SDK README and license: https://github.com/matrix-org/matrix-rust-sdk
- Matrix Rust SDK bindings overview: https://github.com/matrix-org/matrix-rust-sdk/blob/main/bindings/README.md
- Matrix Kotlin Android distribution and build targets: https://github.com/matrix-org/matrix-rust-components-kotlin
- Matrix.org SDK catalogue and license classifications: https://matrix.org/ecosystem/sdks/
- Matrix.org libolm deprecation and vodozemac migration: https://matrix.org/blog/2024/08/libolm-deprecation/
- Themis repository and Android APIs: https://github.com/cossacklabs/themis
- Themis Secure Session design: https://docs.cossacklabs.com/themis/crypto-theory/cryptosystems/secure-session/
- Trixnity Kotlin SDK: https://github.com/connect2x-de/trixnity


## 2027-01-02 follow-up: Matrix crypto FFI API/architecture compatibility

A read-only source inspection was performed on the upstream matrix-sdk-crypto-ffi Rust and Kotlin distribution repositories.

### Confirmed API shape

- The FFI crate explicitly wraps matrix-sdk-crypto using UniFFI and is Apache-2.0.
- Its implementation exposes an OlmMachine constructed around a Matrix user ID and device ID.
- The FFI surface includes Matrix RoomId, Matrix to-device requests and sync changes, room-key handling, device lists, cross-signing, device verification, and Matrix key-backup/recovery operations.
- Its Cargo manifest directly depends on ruma, matrix-sdk-crypto, matrix-sdk-sqlite, and vodozemac. This is evidence that the binding is a Matrix crypto state machine and persistence integration, not a generic message-encryption API.
- The Android binding build instructions require Rust, Android NDK, cross-compilation targets, and packaging a native shared library. The Kotlin distribution repository supplies an AAR route, but its release must be pinned to the exact underlying Rust SDK commit/version.

### Compatibility result for GConnect

GConnect currently routes messages through its own Supabase RPCs, conversation IDs, membership rules, and gconnect_* device design. The Matrix FFI expects Matrix account/device identifiers, Matrix room identifiers, Matrix sync/to-device events, Matrix room-key lifecycle, and Matrix-specific persistence.

Therefore, the crypto FFI cannot safely be treated as a generic drop-in library for the existing Supabase protocol. Making it work would require either:
1. adopting Matrix protocol semantics and a compatible Matrix homeserver/client architecture, which is outside the current approved architecture; or
2. writing and maintaining a custom adapter that translates GConnect's Supabase events/device lifecycle into the Matrix crypto state machine, which risks incomplete protocol semantics and defeats the goal of using a supported ready-made protocol.

**Decision:** do not integrate matrix-sdk-crypto-ffi into the current GConnect Supabase architecture as a drop-in E2EE engine. Keep it as a high-quality reference for how a production Android client handles device verification, cross-signing, and encrypted key backup. Reconsider only if the product architecture is explicitly changed to Matrix or upstream offers a generic supported protocol interface.

This narrows the permissive-license search: Themis is a building-block toolkit rather than a complete asynchronous multi-device protocol; Matrix Rust SDK is mature and Android-capable but tightly coupled to Matrix semantics; Trixnity's documented Olm wrapper uses deprecated libolm. No reviewed permissive candidate currently meets all GConnect constraints.

### Additional source files inspected

- https://github.com/matrix-org/matrix-rust-sdk/blob/main/bindings/matrix-sdk-crypto-ffi/README.md
- https://github.com/matrix-org/matrix-rust-sdk/blob/main/bindings/matrix-sdk-crypto-ffi/Cargo.toml
- https://github.com/matrix-org/matrix-rust-sdk/blob/main/bindings/matrix-sdk-crypto-ffi/src/machine.rs
- https://github.com/matrix-org/matrix-rust-sdk/blob/main/bindings/matrix-sdk-crypto-ffi/src/lib.rs
- https://github.com/matrix-org/matrix-rust-components-kotlin
