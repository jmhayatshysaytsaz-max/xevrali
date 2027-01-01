package digital.bahram.ziruli

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DeviceKeyVaultInstrumentedTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun secretIsEncryptedAtRestAndCanBeReadByANewVaultInstance() {
        val recordId = "identity-" + UUID.randomUUID()
        val secret = "private-MLS-key-material-not-plaintext".toByteArray()
        val vault = DeviceKeyVault(context)

        try {
            vault.storeSecret(recordId, secret)
            val encryptedFile = recordFile(recordId)
            assertTrue(encryptedFile.isFile)
            assertFalse(
                encryptedFile.readBytes().toString(Charsets.ISO_8859_1)
                    .contains("private-MLS-key-material-not-plaintext")
            )

            val restored = DeviceKeyVault(context).readSecret(recordId)
            assertNotNull(restored)
            assertArrayEquals(secret, requireNotNull(restored))
        } finally {
            vault.deleteSecret(recordId)
        }
    }

    @Test
    fun changingRecordIdCannotDecryptAnotherRecordsCiphertext() {
        val sourceId = "identity-source-" + UUID.randomUUID()
        val destinationId = "identity-destination-" + UUID.randomUUID()
        val vault = DeviceKeyVault(context)

        try {
            vault.storeSecret(sourceId, byteArrayOf(1, 2, 3, 4, 5))
            val copiedEnvelope = recordFile(sourceId).readBytes()
            recordFile(destinationId).writeBytes(copiedEnvelope)

            try {
                DeviceKeyVault(context).readSecret(destinationId)
                throw AssertionError("Ciphertext was accepted under a different record ID.")
            } catch (_: VaultIntegrityException) {
                // Expected: record ID is authenticated as AES-GCM associated data.
            }
        } finally {
            vault.deleteSecret(sourceId)
            vault.deleteSecret(destinationId)
        }
    }

    @Test
    fun tamperedCiphertextFailsAuthentication() {
        val recordId = "tamper-" + UUID.randomUUID()
        val vault = DeviceKeyVault(context)

        try {
            vault.storeSecret(recordId, "secret payload".toByteArray())
            val file = recordFile(recordId)
            val bytes = file.readBytes()
            bytes[bytes.lastIndex] = (bytes.last().toInt() xor 0x01).toByte()
            file.writeBytes(bytes)

            try {
                DeviceKeyVault(context).readSecret(recordId)
                throw AssertionError("Tampered ciphertext was accepted.")
            } catch (_: VaultIntegrityException) {
                // Expected: AES-GCM authentication tag must reject changed bytes.
            }
        } finally {
            vault.deleteSecret(recordId)
        }
    }

    @Test
    fun deletingOneRecordDoesNotDeleteOtherRecordsOrTheWrappingKey() {
        val firstId = "first-" + UUID.randomUUID()
        val secondId = "second-" + UUID.randomUUID()
        val vault = DeviceKeyVault(context)

        try {
            vault.storeSecret(firstId, byteArrayOf(10, 20, 30))
            vault.storeSecret(secondId, byteArrayOf(40, 50, 60))
            vault.deleteSecret(firstId)

            assertNull(vault.readSecret(firstId))
            assertArrayEquals(byteArrayOf(40, 50, 60), vault.readSecret(secondId))
            // This reports the Android platform's result; it does not assume hardware backing.
            vault.isWrappingKeyHardwareBacked()
        } finally {
            vault.deleteSecret(firstId)
            vault.deleteSecret(secondId)
        }
    }

    private fun recordFile(recordId: String): File =
        File(File(context.noBackupFilesDir, "gconnect_e2ee_key_vault"), "$recordId.gkv")
}
