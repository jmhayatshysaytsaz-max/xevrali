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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Device-only encrypted outbox. Failed messages are never uploaded automatically.
 * They are sent only after the user taps Retry.
 */
class ZiruliLocalMessageCache(context: Context) {
    private val db = OutboxDatabase(context.applicationContext)
    private val keyAlias = "ziruli_local_outbox_aes_v1"

    fun enqueue(conversationId: String, senderId: String, body: String, id: String): ZiruliMessage {
        val createdAt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
        val message = ZiruliMessage(id, senderId, body, createdAt, localOnly = true)
        val payload = JSONObject()
            .put("id", id).put("sender_id", senderId).put("body", body)
            .put("created_at", createdAt).toString()
        val values = ContentValues().apply {
            put("message_id", id)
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
        val messages = mutableListOf<ZiruliMessage>()
        db.readableDatabase.query(
            "pending_outbox", arrayOf("encrypted_payload"),
            "conversation_id=?", arrayOf(conversationId),
            null, null, "created_at ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                try {
                    val item = JSONObject(decrypt(cursor.getString(0)))
                    messages += ZiruliMessage(
                        id = item.getString("id"),
                        senderId = item.getString("sender_id"),
                        body = item.getString("body"),
                        createdAt = item.getString("created_at"),
                        localOnly = true
                    )
                } catch (_: Exception) { }
            }
        }
        return messages
    }

    fun remove(messageId: String) {
        db.writableDatabase.delete("pending_outbox", "message_id=?", arrayOf(messageId))
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8))
        return JSONObject()
            .put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(encrypted, Base64.NO_WRAP)).toString()
    }

    private fun decrypt(value: String): String {
        val json = JSONObject(value)
        val iv = Base64.decode(json.getString("iv"), Base64.NO_WRAP)
        val encrypted = Base64.decode(json.getString("data"), Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(encrypted), StandardCharsets.UTF_8)
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).build()
        )
        return generator.generateKey()
    }

    private class OutboxDatabase(context: Context) :
        SQLiteOpenHelper(context, "ziruli_local_outbox.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE pending_outbox (" +
                    "message_id TEXT PRIMARY KEY NOT NULL," +
                    "conversation_id TEXT NOT NULL," +
                    "created_at TEXT NOT NULL," +
                    "encrypted_payload TEXT NOT NULL)"
            )
            db.execSQL("CREATE INDEX pending_outbox_conversation ON pending_outbox(conversation_id, created_at)")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }
}
