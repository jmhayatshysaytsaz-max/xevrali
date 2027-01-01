//! OpenMLS Android native bridge prototype.
//! The exported probe is only a native build check. MLS protocol behaviour is
//! exercised by the isolated two-client integration tests in tests/.

use openmls_rust_crypto::OpenMlsRustCrypto;

/// Returns a stable value after constructing the OpenMLS RustCrypto provider.
/// No network, account, or production message data is used.
#[no_mangle]
pub extern "C" fn gconnect_openmls_android_probe() -> u32 {
    let _provider = OpenMlsRustCrypto::default();
    1
}
