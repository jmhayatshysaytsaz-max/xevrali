use openmls::{
    prelude::{tls_codec::*, *},
    *,
};
use openmls_basic_credential::{BasicCredential, SignatureKeyPair};
use openmls_rust_crypto::OpenMlsRustCrypto;
use openmls_traits::signatures::Signer;

fn identity(
    label: &[u8],
    provider: &impl openmls::storage::OpenMlsProvider,
    suite: Ciphersuite,
) -> (CredentialWithKey, SignatureKeyPair) {
    let credential = BasicCredential::new(label.to_vec());
    let signer = SignatureKeyPair::new(suite.signature_algorithm()).unwrap();
    signer.store(provider.storage()).unwrap();

    (
        CredentialWithKey {
            credential: credential.into(),
            signature_key: signer.to_public_vec().into(),
        },
        signer,
    )
}

#[test]
fn two_independent_clients_exchange_keypackage_welcome_and_ciphertext() {
    // Two independent providers model two separate installations.\n    // All test identities and key material are ephemeral and local to this test.
    let alice_provider = OpenMlsRustCrypto::default();
    let bob_provider = OpenMlsRustCrypto::default();
    let suite = Ciphersuite::MLS_128_DHKEMX25519_AES128GCM_SHA256_ED25519;

    let (alice_credential, alice_signer) = identity(b"Alice-test", &alice_provider, suite);
    let (bob_credential, bob_signer) = identity(b"Bob-test", &bob_provider, suite);

    // Bob creates a one-time public KeyPackage. Its private bundle remains
    // inside Bob's provider; only the public KeyPackage is given to Alice.
    let bob_key_package = KeyPackage::builder()
        .build(
            suite,
            &bob_provider,
            &bob_signer,
            bob_credential.clone(),
        )
        .expect("Bob KeyPackage generation failed");

    let create_config = MlsGroupCreateConfig::builder()
        .ciphersuite(suite)
        .use_ratchet_tree_extension(true)
        .build();

    let mut alice_group = MlsGroup::new(
        &alice_provider,
        &alice_signer,
        &create_config,
        alice_credential,
    )
    .expect("Alice group creation failed");

    // Alice adds Bob. The Commit advances Alice's epoch; Welcome carries the
    // encrypted join material that only Bob's private KeyPackage can open.
    let (_commit, welcome, _group_info) = alice_group
        .add_members(
            &alice_provider,
            &alice_signer,
            std::slice::from_ref(bob_key_package.key_package()),
        )
        .expect("Alice could not add Bob");
    alice_group
        .merge_pending_commit(&alice_provider)
        .expect("Alice could not merge the add-member commit");

    let welcome_message: MlsMessageIn = welcome.into();
    let welcome = welcome_message
        .into_welcome()
        .expect("expected MLS Welcome");

    let join_config = MlsGroupJoinConfig::builder()
        .use_ratchet_tree_extension(true)
        .build();

    let mut bob_group = StagedWelcome::new_from_welcome(
        &bob_provider,
        &join_config,
        welcome,
        None,
    )
    .expect("Bob could not stage Welcome")
    .into_group(&bob_provider)
    .expect("Bob could not join the MLS group");

    assert_eq!(alice_group.members().count(), 2);
    assert_eq!(bob_group.members().count(), 2);
    assert_eq!(
        alice_group.epoch_authenticator().as_slice(),
        bob_group.epoch_authenticator().as_slice(),
        "both clients must agree on the same MLS epoch"
    );

    // Alice encrypts locally; Bob receives only the serialized MLS message.
    let plaintext = b"gconnect two-client MLS test";
    let encrypted = alice_group
        .create_message(&alice_provider, &alice_signer, plaintext)
        .expect("Alice message encryption failed");
    let wire_bytes = encrypted.to_bytes().expect("MLS serialization failed");

    // Confirm the wire representation does not contain the plaintext.
    assert!(
        !wire_bytes.windows(plaintext.len()).any(|w| w == plaintext),
        "plaintext unexpectedly appeared in the serialized MLS envelope"
    );

    let incoming = MlsMessageIn::tls_deserialize_exact(wire_bytes)
        .expect("Bob could not parse the MLS envelope");
    let protocol_message: ProtocolMessage = incoming
        .try_into_protocol_message()
        .expect("expected an MLS protocol message");
    let processed = bob_group
        .process_message(&bob_provider, protocol_message)
        .expect("Bob could not authenticate/decrypt Alice's message");

    match processed.into_content() {
        ProcessedMessageContent::ApplicationMessage(message) => {
            assert_eq!(message.into_bytes(), plaintext);
        }
        _ => panic!("expected an authenticated MLS application message"),
    }
}
