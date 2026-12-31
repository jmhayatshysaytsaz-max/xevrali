package digital.bahram.ziruli

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class DownloadedZiruliAttachment(
    val uri: String,
    val conversationId: String,
    val displayName: String,
    val byteSize: Long
)

class DownloadedAttachmentRegistry(context: Context, userId: String) {
    private val prefs = context.applicationContext.getSharedPreferences("ziruli_downloads_$userId", Context.MODE_PRIVATE)
    private val key = "downloads"

    @Synchronized
    fun load(): List<DownloadedZiruliAttachment> {
        val raw = prefs.getString(key, "[]") ?: "[]"
        val rows = runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val uri = row.optString("uri")
            val conversationId = row.optString("conversation_id")
            if (uri.isBlank() || conversationId.isBlank()) null
            else DownloadedZiruliAttachment(uri, conversationId, row.optString("display_name"), row.optLong("byte_size"))
        }
    }

    @Synchronized
    fun record(item: DownloadedZiruliAttachment) {
        val next = load().filterNot { it.uri == item.uri }.toMutableList()
        next.add(item)
        persist(next)
    }

    @Synchronized
    fun remove(uri: String) {
        persist(load().filterNot { it.uri == uri })
    }

    @Synchronized
    fun totalBytes(): Long = load().sumOf { it.byteSize }

    private fun persist(items: List<DownloadedZiruliAttachment>) {
        val rows = JSONArray()
        items.forEach { item ->
            rows.put(JSONObject()
                .put("uri", item.uri)
                .put("conversation_id", item.conversationId)
                .put("display_name", item.displayName)
                .put("byte_size", item.byteSize))
        }
        check(prefs.edit().putString(key, rows.toString()).commit()) { "ذخیره فهرست دانلودها ناموفق بود." }
    }
}
