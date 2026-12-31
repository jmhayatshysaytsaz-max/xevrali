package digital.bahram.ziruli

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class PendingZiruliAttachment(
    val id: String,
    val conversationId: String,
    val fileName: String,
    val mimeType: String,
    val messageType: String,
    val encryptedFileName: String,
    val byteSize: Long,
    val createdAt: Long
)

/** Encrypted, app-private offline attachment queue. Nothing is uploaded until the user taps Retry. */
class OfflineAttachmentQueue(context: Context, userId: String) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("ziruli_pending_attachments_${userId}", Context.MODE_PRIVATE)
    private val directory = File(app.filesDir, "ziruli_pending_attachments").apply { mkdirs() }
    private val keyAlias = "ziruli_offline_${userId.hashCode().toUInt().toString(16)}"
    private val metadataKey = "pending_encrypted"
    private val legacyMetadataKey = "pending"

    @Synchronized
    fun load(): List<PendingZiruliAttachment> {
        val encrypted = prefs.getString(metadataKey, null)
        if (!encrypted.isNullOrBlank()) {
            val decoded = decrypt(Base64.decode(encrypted, Base64.NO_WRAP))
            return parseMetadata(String(decoded, Charsets.UTF_8))
        }

        // Migrate older plaintext metadata to encrypted storage before returning it.
        val legacy = prefs.getString(legacyMetadataKey, null) ?: return emptyList()
        val migrated = parseMetadata(legacy)
        persistMetadata(migrated)
        check(prefs.edit().remove(legacyMetadataKey).commit()) {
            "پاک‌سازی فراداده قدیمی صف آفلاین ناموفق بود."
        }
        return migrated
    }

    @Synchronized
    fun add(conversationId: String, fileName: String, mimeType: String, messageType: String, bytes: ByteArray): PendingZiruliAttachment {
        require(conversationId.isNotBlank()) { "شناسه گفت‌وگو نامعتبر است." }
        require(bytes.isNotEmpty()) { "فایل خالی است." }
        require(bytes.size <= 20 * 1024 * 1024) { "حداکثر حجم فایل آفلاین ۲۰ مگابایت است." }
        val id = UUID.randomUUID().toString()
        val encryptedName = "$id.bin"
        val target = File(directory, encryptedName)
        val temporary = File(directory, "$id.tmp")
        try {
            temporary.writeBytes(encrypt(bytes))
            check(temporary.renameTo(target)) { "ذخیره امن فایل آفلاین ناموفق بود." }
            val item = PendingZiruliAttachment(
                id, conversationId, fileName, mimeType, messageType,
                encryptedName, bytes.size.toLong(), System.currentTimeMillis()
            )
            persistMetadata(load() + item)
            return item
        } catch (error: Throwable) {
            temporary.delete()
            target.delete()
            throw error
        }
    }

    @Synchronized
    fun read(item: PendingZiruliAttachment): ByteArray {
        val file = File(directory, item.encryptedFileName)
        require(file.isFile) { "فایل رمزگذاری‌شده صف آفلاین پیدا نشد." }
        return decrypt(file.readBytes())
    }

    @Synchronized
    fun remove(id: String) {
        val current = load()
        val removed = current.firstOrNull { it.id == id }
        persistMetadata(current.filterNot { it.id == id })
        removed?.let { File(directory, it.encryptedFileName).delete() }
    }

    private fun parseMetadata(raw: String): List<PendingZiruliAttachment> {
        val rows = JSONArray(raw)
        return (0 until rows.length()).mapNotNull { i ->
            val row = rows.optJSONObject(i) ?: return@mapNotNull null
            runCatching {
                PendingZiruliAttachment(
                    id = row.getString("id"),
                    conversationId = row.getString("conversation_id"),
                    fileName = row.getString("file_name"),
                    mimeType = row.getString("mime_type"),
                    messageType = row.getString("message_type"),
                    encryptedFileName = row.getString("encrypted_file_name"),
                    byteSize = row.getLong("byte_size"),
                    createdAt = row.getLong("created_at")
                )
            }.getOrNull()
        }.filter { File(directory, it.encryptedFileName).isFile }
    }

    private fun persistMetadata(items: List<PendingZiruliAttachment>) {
        val rows = JSONArray()
        items.forEach { item ->
            rows.put(
                JSONObject()
                    .put("id", item.id)
                    .put("conversation_id", item.conversationId)
                    .put("file_name", item.fileName)
                    .put("mime_type", item.mimeType)
                    .put("message_type", item.messageType)
                    .put("encrypted_file_name", item.encryptedFileName)
                    .put("byte_size", item.byteSize)
                    .put("created_at", item.createdAt)
            )
        }
        val encoded = Base64.encodeToString(encrypt(rows.toString().toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        check(prefs.edit().putString(metadataKey, encoded).remove(legacyMetadataKey).commit()) {
            "ذخیره رمزگذاری‌شده اطلاعات صف آفلاین ناموفق بود."
        }
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(bytes: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        return byteArrayOf(iv.size.toByte()) + iv + cipher.doFinal(bytes)
    }

    private fun decrypt(bytes: ByteArray): ByteArray {
        require(bytes.isNotEmpty()) { "فایل صف آفلاین خراب است." }
        val ivSize = bytes[0].toInt() and 0xff
        require(ivSize in 12..16 && bytes.size > ivSize + 1) { "ساختار فایل صف آفلاین نامعتبر است." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, bytes.copyOfRange(1, 1 + ivSize)))
        return cipher.doFinal(bytes.copyOfRange(1 + ivSize, bytes.size))
    }
}
