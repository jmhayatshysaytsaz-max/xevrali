package digital.bahram.ziruli

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class PendingZiruliMessage(
    val id: String,
    val conversationId: String,
    val body: String,
    val createdAt: Long,
    val replyToId: String? = null
)

/** Text pending queue is encrypted with an Android Keystore AES-GCM key and never auto-sends. */
class OfflineMessageQueue(context: Context, userId: String) {
    private val prefs = context.applicationContext.getSharedPreferences("ziruli_pending_$userId", Context.MODE_PRIVATE)
    private val keyAlias = "ziruli_text_queue_${userId.hashCode().toUInt().toString(16)}"
    private val encryptedKey = "pending_messages_encrypted"
    private val legacyKey = "pending_messages"

    @Synchronized
    fun load(): List<PendingZiruliMessage> {
        val encrypted = prefs.getString(encryptedKey, null)
        if (!encrypted.isNullOrBlank()) {
            return runCatching { parse(String(decrypt(Base64.decode(encrypted, Base64.NO_WRAP)), Charsets.UTF_8)) }.getOrDefault(emptyList())
        }
        // One-time migration of older local-only plaintext queue data into encrypted storage.
        val legacy = prefs.getString(legacyKey, null) ?: return emptyList()
        val migrated = runCatching { parse(legacy) }.getOrDefault(emptyList())
        if (migrated.isNotEmpty()) save(migrated)
        prefs.edit().remove(legacyKey).commit()
        return migrated
    }

    @Synchronized
    fun add(conversationId: String, body: String, replyToId: String? = null): PendingZiruliMessage {
        val message = PendingZiruliMessage(UUID.randomUUID().toString(), conversationId, body, System.currentTimeMillis(), replyToId)
        save(load() + message)
        return message
    }

    @Synchronized
    fun remove(id: String) {
        save(load().filterNot { it.id == id })
    }

    private fun parse(raw: String): List<PendingZiruliMessage> {
        val rows = runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = row.optString("id")
            val conversationId = row.optString("conversation_id")
            val body = row.optString("body")
            if (id.isBlank() || conversationId.isBlank() || body.isBlank()) null
            else PendingZiruliMessage(id, conversationId, body, row.optLong("created_at"), row.optString("reply_to_id").takeIf { it.isNotBlank() && it != "null" })
        }
    }

    private fun save(items: List<PendingZiruliMessage>) {
        val rows = JSONArray()
        items.forEach { item ->
            rows.put(JSONObject().put("id", item.id).put("conversation_id", item.conversationId)
                .put("body", item.body).put("created_at", item.createdAt).put("reply_to_id", item.replyToId))
        }
        val cipherText = Base64.encodeToString(encrypt(rows.toString().toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        check(prefs.edit().putString(encryptedKey, cipherText).remove(legacyKey).commit()) { "ذخیره رمزگذاری‌شده صف پیام‌ها ناموفق بود." }
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }

    private fun encrypt(bytes: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        return byteArrayOf(cipher.iv.size.toByte()) + cipher.iv + cipher.doFinal(bytes)
    }

    private fun decrypt(bytes: ByteArray): ByteArray {
        require(bytes.isNotEmpty()) { "صف پیام آفلاین خراب است." }
        val ivSize = bytes[0].toInt() and 0xff
        require(ivSize in 12..16 && bytes.size > ivSize + 1) { "ساختار صف پیام آفلاین نامعتبر است." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, bytes.copyOfRange(1, 1 + ivSize)))
        return cipher.doFinal(bytes.copyOfRange(1 + ivSize, bytes.size))
    }
}
