package digital.bahram.ziruli

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class PendingZiruliMessage(
    val id: String,
    val conversationId: String,
    val body: String,
    val createdAt: Long,
    val replyToId: String? = null
)

class OfflineMessageQueue(context: Context, userId: String) {
    private val prefs = context.applicationContext.getSharedPreferences("ziruli_pending_$userId", Context.MODE_PRIVATE)
    private val key = "pending_messages"

    @Synchronized
    fun load(): List<PendingZiruliMessage> {
        val raw = prefs.getString(key, "[]") ?: "[]"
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

    @Synchronized
    fun add(conversationId: String, body: String, replyToId: String? = null): PendingZiruliMessage {
        val message = PendingZiruliMessage(UUID.randomUUID().toString(), conversationId, body, System.currentTimeMillis(), replyToId)
        val rows = JSONArray()
        load().forEach { rows.put(toJson(it)) }
        rows.put(toJson(message))
        check(prefs.edit().putString(key, rows.toString()).commit()) { "ذخیره صف پیام‌های ارسال‌نشده ناموفق بود." }
        return message
    }

    @Synchronized
    fun remove(id: String) {
        val rows = JSONArray()
        load().filterNot { it.id == id }.forEach { rows.put(toJson(it)) }
        prefs.edit().putString(key, rows.toString()).apply()
    }

    private fun toJson(message: PendingZiruliMessage) = JSONObject()
        .put("id", message.id)
        .put("conversation_id", message.conversationId)
        .put("body", message.body)
        .put("created_at", message.createdAt)
        .put("reply_to_id", message.replyToId)
}
