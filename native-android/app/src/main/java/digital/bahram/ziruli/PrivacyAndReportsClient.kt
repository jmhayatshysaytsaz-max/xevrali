package digital.bahram.ziruli

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

data class ZiruliPrivacySettings(
    val profilePhoto: String = "everyone",
    val lastSeen: String = "everyone",
    val onlineStatus: String = "everyone"
) {
    companion object {
        private val allowed = setOf("everyone", "contacts", "nobody")
        fun fromJson(json: JSONObject): ZiruliPrivacySettings {
            fun read(key: String): String = json.optString(key, "everyone").takeIf { it in allowed } ?: "everyone"
            return ZiruliPrivacySettings(read("profile_photo"), read("last_seen"), read("online_status"))
        }
    }

    fun toJson(): JSONObject = JSONObject()
        .put("profile_photo", profilePhoto)
        .put("last_seen", lastSeen)
        .put("online_status", onlineStatus)
}

class PrivacyAndReportsClient(
    private val baseUrl: String,
    private val publishableKey: String,
    private val accessToken: String
) {
    private val http = OkHttpClient()
    private fun request(url: String) = Request.Builder()
        .url(url)
        .header("apikey", publishableKey)
        .header("Authorization", "Bearer $accessToken")

    fun loadPrivacy(userId: String): ZiruliPrivacySettings {
        val url = baseUrl.trimEnd('/') +
            "/rest/v1/profiles?select=privacy&id=eq.${URLEncoder.encode(userId, "UTF-8")}"
        val req = request(url).get().build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت حریم خصوصی ناموفق بود (${response.code}). $raw" }
            val rows = JSONArray(raw)
            return if (rows.length() == 0) ZiruliPrivacySettings()
            else ZiruliPrivacySettings.fromJson(rows.optJSONObject(0)?.optJSONObject("privacy") ?: JSONObject())
        }
    }

    fun savePrivacy(userId: String, settings: ZiruliPrivacySettings) {
        require(settings.profilePhoto in setOf("everyone", "contacts", "nobody"))
        require(settings.lastSeen in setOf("everyone", "contacts", "nobody"))
        require(settings.onlineStatus in setOf("everyone", "contacts", "nobody"))
        val url = baseUrl.trimEnd('/') +
            "/rest/v1/profiles?id=eq.${URLEncoder.encode(userId, "UTF-8")}"
        val payload = JSONObject().put("privacy", settings.toJson())
        val req = request(url)
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .patch(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ذخیره حریم خصوصی ناموفق بود (${response.code}). $raw" }
        }
    }

    fun submitReport(
        reporterId: String,
        reportedUserId: String?,
        conversationId: String?,
        messageId: String?,
        reason: String
    ) {
        require(reason.trim().length in 3..1000) { "دلیل گزارش باید بین ۳ تا ۱۰۰۰ نویسه باشد." }
        require(reportedUserId == null || reportedUserId != reporterId) { "نمی‌توانی حساب خودت را گزارش کنی." }
        val payload = JSONObject()
            .put("reporter_id", reporterId)
            .put("reason", reason.trim())
        reportedUserId?.let { payload.put("reported_user_id", it) }
        conversationId?.let { payload.put("conversation_id", it) }
        messageId?.let { payload.put("message_id", it) }
        val req = request(baseUrl.trimEnd('/') + "/rest/v1/user_reports")
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ثبت گزارش ناموفق بود (${response.code}). $raw" }
        }
    }

    fun unblockUser(blockerUserId: String, blockedUserId: String) {
        val url = baseUrl.trimEnd('/') +
            "/rest/v1/user_blocks?blocker_id=eq.${URLEncoder.encode(blockerUserId, "UTF-8")}&blocked_id=eq.${URLEncoder.encode(blockedUserId, "UTF-8")}"
        val req = request(url).delete().build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "رفع مسدودسازی ناموفق بود (${response.code}). $raw" }
        }
    }
}
