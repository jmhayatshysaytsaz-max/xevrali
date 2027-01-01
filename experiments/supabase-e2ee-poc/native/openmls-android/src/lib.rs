//! Minimal Android-target compile probe for OpenMLS.
//! This is not yet a JNI API and must not be used for production messaging.

use openmls_rust_crypto::OpenMlsRustCrypto;

/// Returns a stable probe value after constructing the OpenMLS RustCrypto provider.
/// The provider is created locally; no network, account, or message data is used.
#[no_mangle]
pub extern "C" fn gconnect_openmls_android_probe() -> u32 {
    let _provider = OpenMlsRustCrypto::default();
    1
}
