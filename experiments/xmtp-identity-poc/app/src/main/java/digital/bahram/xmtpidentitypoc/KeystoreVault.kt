package digital.bahram.xmtpidentitypoc

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Small PoC vault. AES key is non-exportable in Android Keystore; each secret
 * is encrypted independently with AES-256-GCM and a fresh 96-bit nonce.
 *
 * This is intentionally local-only. It is not a cloud backup/recovery system.
 */
internal class KeystoreVault(context: Context) {
    private val directory = File(context.noBackupFilesDir, "xmtp_identity_poc").apply { mkdirs() }
    private val alias = "xmtp.identity.poc.aes.v1"
    private val random = SecureRandom()

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    fun read(name: String): ByteArray? {
        val file = File(directory, safeName(name))
        if (!file.isFile) return null
        val envelope = file.readBytes()
        require(envelope.size > 12) { "Stored secret envelope is incomplete" }
        val nonce = envelope.copyOfRange(0, 12)
        val ciphertext = envelope.copyOfRange(12, envelope.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, nonce))
        return cipher.doFinal(ciphertext)
    }

    fun write(name: String, plaintext: ByteArray) {
        val nonce = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(), GCMParameterSpec(128, nonce))
        val encrypted = cipher.doFinal(plaintext)
        File(directory, safeName(name)).writeBytes(nonce + encrypted)
    }

    fun randomSecret32(): ByteArray = ByteArray(32).also(random::nextBytes)

    private fun safeName(value: String): String {
        require(value.matches(Regex("[a-z0-9._-]{1,64}")))
        return value
    }
}
