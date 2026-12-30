package digital.bahram.ziruli

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Device-local encrypted store for conversation messages and metadata. Media bytes are kept in the app-private files directory.
 * The AES key is generated and retained by Android Keystore and is never uploaded.
 */
class ZiruliLocalMessageCache(context: Context) {
    private val db = CacheDatabase(context.applicationContext)
    private val keyAlias = "ziruli_local_messages_aes_v1"

    fun save(conversationId: String, messages: List<ZiruliMessage>) {
        val writable = db.writableDatabase
        writable.beginTransaction()
        try {
            messages.forEach { message ->
                val json = JSONObject()
                    .put("id", message.id)
                    .put("sender_id", message.senderId)
                    .put("body", message.body)
                    .put("created_at", message.createdAt)
                    .put("attachment_path", message.attachmentPath)
                    .put("edited_at", message.editedAt)
                    .put("deleted_at", message.deletedAt)
                    .put("local_only", message.localOnly)
                    .put("ephemeral", message.ephemeral)
                    .put("attachment_mime_type", message.attachmentMimeType)
                    .toString()
                val values = ContentValues().apply {
                    put("conversation_id", conversationId)
                    put("message_id", message.id)
                    put("created_at", message.createdAt)
                    put("encrypted_payload", encrypt(json))
                }
                writable.insertWithOnConflict(
                    "cached_messages",
                    null,
                    values,
                    SQLiteDatabase.CONFLICT_REPLACE
                )
            }
            writable.setTransactionSuccessful()
        } finally {
            writable.endTransaction()
        }
    }

    /** Enqueue a failed text or media message locally; no network call is made here. */
    fun enqueuePending(
        conversationId: String,
        senderId: String,
        body: String,
        messageId: String,
        attachmentPath: String? = null,
        attachmentMimeType: String? = null
    ): ZiruliMessage {
        val createdAt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
        val message = ZiruliMessage(
            id = messageId, senderId = senderId, body = body, createdAt = createdAt,
            attachmentPath = attachmentPath,
            localOnly = true,
            ephemeral = true,
            attachmentMimeType = attachmentMimeType
        )
        val payload = JSONObject().put("id", messageId).put("sender_id", senderId)
            .put("body", body).put("created_at", createdAt)
            .put("attachment_path", attachmentPath)
            .put("attachment_mime_type", attachmentMimeType)
            .put("local_only", true).put("ephemeral", true).toString()
        val values = ContentValues().apply {
            put("message_id", messageId)
            put("conversation_id", conversationId)
            put("created_at", createdAt)
            put("encrypted_payload", encrypt(payload))
        }
        db.writableDatabase.insertWithOnConflict(
            "pending_outbox", null, values, SQLiteDatabase.CONFLICT_REPLACE
        )
        return message
    }

    fun loadPending(conversationId: String): List<ZiruliMessage> {
        val result = mutableListOf<ZiruliMessage>()
        db.readableDatabase.query(
            "pending_outbox", arrayOf("encrypted_payload"),
            "conversation_id=?", arrayOf(conversationId), null, null, "created_at ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                try {
                    val json = JSONObject(decrypt(cursor.getString(0)))
                    result += ZiruliMessage(
                        id = json.getString("id"),
                        senderId = json.getString("sender_id"),
                        body = json.getString("body"),
                        createdAt = json.getString("created_at"),
                        attachmentPath = json.optString("attachment_path").takeIf { it.isNotBlank() && it != "null" },
                        localOnly = true,
                        ephemeral = true,
                        attachmentMimeType = json.optString("attachment_mime_type").takeIf { it.isNotBlank() && it != "null" }
                    )
                } catch (_: Exception) { }
            }
        }
        return result
    }

    fun removePending(messageId: String) {
        db.writableDatabase.delete("pending_outbox", "message_id=?", arrayOf(messageId))
    }

    fun removeMessage(conversationId: String, messageId: String) {
        db.writableDatabase.delete(
            "cached_messages", "conversation_id=? AND message_id=?",
            arrayOf(conversationId, messageId)
        )
    }

    fun load(conversationId: String): List<ZiruliMessage> {
        val result = mutableListOf<ZiruliMessage>()
        db.readableDatabase.query(
            "cached_messages",
            arrayOf("encrypted_payload"),
            "conversation_id=?",
            arrayOf(conversationId),
            null,
            null,
            "created_at ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                try {
                    val json = JSONObject(decrypt(cursor.getString(0)))
                    result += ZiruliMessage(
                        id = json.optString("id"),
                        senderId = json.optString("sender_id"),
                        body = json.optString("body"),
                        createdAt = json.optString("created_at"),
                        attachmentPath = json.optString("attachment_path").takeIf { it.isNotBlank() && it != "null" },
                        editedAt = json.optString("edited_at").takeIf { it.isNotBlank() && it != "null" },
                        deletedAt = json.optString("deleted_at").takeIf { it.isNotBlank() && it != "null" },
                        localOnly = json.optBoolean("local_only", false),
                        ephemeral = json.optBoolean("ephemeral", false),
                        attachmentMimeType = json.optString("attachment_mime_type").takeIf { it.isNotBlank() && it != "null" }
                    )
                } catch (_: Exception) {
                    // Ignore a damaged or undecryptable cache row; never block opening a chat.
                }
            }
        }
        return result
    }

    private fun encrypt(plainText: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
        return JSONObject()
            .put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .toString()
    }

    private fun decrypt(payload: String): String {
        val json = JSONObject(payload)
        val iv = Base64.decode(json.getString("iv"), Base64.NO_WRAP)
        val data = Base64.decode(json.getString("data"), Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(data), StandardCharsets.UTF_8)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private class CacheDatabase(context: Context) :
        SQLiteOpenHelper(context, "ziruli_local_cache.db", null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE cached_messages (" +
                    "conversation_id TEXT NOT NULL, " +
                    "message_id TEXT NOT NULL, " +
                    "created_at TEXT NOT NULL, " +
                    "encrypted_payload TEXT NOT NULL, " +
                    "PRIMARY KEY(conversation_id, message_id))"
            )
            db.execSQL(
                "CREATE INDEX cached_messages_conversation_time " +
                    "ON cached_messages(conversation_id, created_at)"
            )
            createPendingOutbox(db)
        }

        private fun createPendingOutbox(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS pending_outbox (" +
                    "message_id TEXT PRIMARY KEY NOT NULL, " +
                    "conversation_id TEXT NOT NULL, " +
                    "created_at TEXT NOT NULL, " +
                    "encrypted_payload TEXT NOT NULL)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS pending_outbox_conversation_time " +
                    "ON pending_outbox(conversation_id, created_at)"
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) createPendingOutbox(db)
        }
    }
}
