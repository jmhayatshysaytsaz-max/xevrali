package digital.bahram.ziruli

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import android.net.Uri
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

data class ZiruliPrivacySettings(
    val profilePhoto: String = "everyone",
    val lastSeen: String = "everyone",
    val onlineStatus: String = "everyone",
    val notifications: Boolean = true,
    val readReceipts: Boolean = true,
    val showMessagePreview: Boolean = false,
    val lockScreenNotifications: Boolean = true
) {
    companion object {
        private val allowed = setOf("everyone", "contacts", "nobody")
        fun fromJson(json: JSONObject): ZiruliPrivacySettings {
            fun read(key: String): String = json.optString(key, "everyone").takeIf { it in allowed } ?: "everyone"
            return ZiruliPrivacySettings(read("profile_photo"), read("last_seen"), read("online_status"), json.optBoolean("notifications", true), json.optBoolean("read_receipts", true), json.optBoolean("show_message_preview", false), json.optBoolean("lock_screen_notifications", true))
        }
    }

    fun toJson(): JSONObject = JSONObject()
        .put("profile_photo", profilePhoto)
        .put("last_seen", lastSeen)
        .put("show_last_seen", lastSeen != "nobody")
        .put("online_status", onlineStatus)
        .put("notifications", notifications)
        .put("read_receipts", readReceipts)
        .put("show_message_preview", showMessagePreview)
        .put("lock_screen_notifications", lockScreenNotifications)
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


    fun loadOwnProfile(userId: String): Pair<String, String> {
        val url = baseUrl.trimEnd('/') + "/rest/v1/profiles?select=full_name,bio&id=eq.${URLEncoder.encode(userId, "UTF-8")}"
        val req = request(url).get().build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت اطلاعات حساب ناموفق بود (${response.code}). $raw" }
            val row = JSONArray(raw).optJSONObject(0) ?: JSONObject()
            return row.optString("full_name") to row.optString("bio")
        }
    }


    /** Encodes raw avatar object-key segments without changing their slash hierarchy. */
    private fun storageObjectUrl(objectPath: String): String {
        require(objectPath.isNotBlank() && !objectPath.startsWith("/") &&
            !objectPath.endsWith("/") && !objectPath.contains('\\')) {
            "مسیر تصویر در فضای ذخیره‌سازی معتبر نیست."
        }
        val segments = objectPath.split('/')
        require(segments.size >= 3 && segments.all {
            it.isNotBlank() && it != "." && it != ".." && !it.contains('\u0000')
        }) { "کلید تصویر معتبر نیست." }
        val encoded = segments.joinToString("/") { Uri.encode(it, "-_.~") }
        return baseUrl.trimEnd('/') + "/storage/v1/object/ziruli-media/" + encoded
    }

    fun updateOwnProfile(userId: String, fullName: String, displayName: String, bio: String) {
        require(fullName.trim().length in 2..80) { "نام حساب باید بین ۲ تا ۸۰ نویسه باشد." }
        require(displayName.length <= 80 && (displayName.isBlank() || displayName.trim().length in 2..80)) {
            "نام نمایشی باید خالی یا بین ۲ تا ۸۰ نویسه باشد."
        }
        require(bio.length <= 300) { "معرفی کوتاه حداکثر ۳۰۰ نویسه است." }
        val payload = JSONObject()
            .put("full_name", fullName.trim())
            .put("display_name", displayName.trim())
            .put("bio", bio.trim())
        val req = request(baseUrl.trimEnd('/') + "/rest/v1/profiles?id=eq.${URLEncoder.encode(userId, "UTF-8")}")
            .header("Content-Type", "application/json").header("Prefer", "return=minimal")
            .patch(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ذخیره اطلاعات حساب ناموفق بود (${response.code}). $raw" }
        }
    }

    fun changeOwnHandle(newHandle: String): String {
        val normalized = newHandle.trim()
        require(normalized.matches(Regex("[A-Za-z0-9_]{3,24}"))) {
            "نام کاربری باید ۳ تا ۲۴ نویسه و شامل حروف انگلیسی، عدد یا زیرخط باشد."
        }
        val payload = JSONObject().put("p_new_handle", normalized)
        val req = request(baseUrl.trimEnd('/') + "/rest/v1/rpc/change_my_handle")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) {
                if (response.code == 400 || response.code == 409) "تغییر نام کاربری فقط هر ۷ روز یک‌بار مجاز است. $raw"
                else "تغییر نام کاربری ناموفق بود (${response.code}). $raw"
            }
            return raw.trim().trim('"')
        }
    }

    fun uploadOwnAvatar(userId: String, mimeType: String, bytes: ByteArray) {
        require(mimeType in setOf("image/jpeg", "image/png", "image/webp")) { "تصویر پروفایل باید JPG، PNG یا WebP باشد." }
        require(bytes.isNotEmpty() && bytes.size <= 5 * 1024 * 1024) { "حجم تصویر پروفایل باید حداکثر ۵ مگابایت باشد." }
        val extension = when (mimeType) { "image/png" -> "png"; "image/webp" -> "webp"; else -> "jpg" }
        val objectPath = "profiles/$userId/avatar_${System.currentTimeMillis()}.$extension"
        val upload = request(storageObjectUrl(objectPath))
            .header("Content-Type", mimeType).header("x-upsert", "false")
            .post(bytes.toRequestBody(mimeType.toMediaType())).build()
        http.newCall(upload).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "بارگذاری تصویر پروفایل ناموفق بود (${response.code}). $raw" }
        }
        val payload = JSONObject().put("avatar_path", objectPath)
        val update = request(baseUrl.trimEnd('/') + "/rest/v1/profiles?id=eq.${URLEncoder.encode(userId, "UTF-8")}")
            .header("Content-Type", "application/json").header("Prefer", "return=minimal")
            .patch(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(update).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ثبت تصویر پروفایل ناموفق بود (${response.code}). $raw" }
        }
    }

    fun removeOwnAvatar(userId: String, objectPath: String?) {
        val safePath = objectPath?.takeIf { it.startsWith("profiles/$userId/") }
        if (!safePath.isNullOrBlank()) {
            val remove = request(storageObjectUrl(safePath))
                .delete()
                .build()
            http.newCall(remove).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                check(response.isSuccessful || response.code == 404) {
                    "حذف تصویر قبلی ناموفق بود (${response.code}). $raw"
                }
            }
        }
        val payload = JSONObject().put("avatar_path", JSONObject.NULL)
        val update = request(baseUrl.trimEnd('/') + "/rest/v1/profiles?id=eq.${URLEncoder.encode(userId, "UTF-8")}")
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .patch(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(update).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "حذف تصویر پروفایل از حساب ناموفق بود (${response.code}). $raw" }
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



    fun isAdmin(): Boolean {
        val req = request(baseUrl.trimEnd('/') + "/rest/v1/rpc/ziruli_is_admin")
            .header("Content-Type", "application/json")
            .post("{}".toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "بررسی دسترسی مدیریتی ناموفق بود (${response.code}). $raw" }
            return raw.trim().equals("true", ignoreCase = true)
        }
    }

    data class AdminReport(
        val id: String, val reporterId: String, val reportedUserId: String?,
        val conversationId: String?, val messageId: String?, val reason: String,
        val status: String, val createdAt: String, val adminNote: String?
    )

    fun loadAdminReports(status: String = "open", limit: Int = 50): List<AdminReport> {
        require(status in setOf("open", "reviewing", "closed", "all"))
        val payload = JSONObject().put("p_status", status).put("p_limit", limit.coerceIn(1, 200))
        val req = request(baseUrl.trimEnd('/') + "/rest/v1/rpc/ziruli_admin_list_reports")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت صف بررسی گزارش‌ها ناموفق بود (${response.code}). $raw" }
            val rows = JSONArray(raw)
            return (0 until rows.length()).mapNotNull { i ->
                val row = rows.optJSONObject(i) ?: return@mapNotNull null
                AdminReport(row.optString("id"), row.optString("reporter_id"),
                    row.optString("reported_user_id").takeIf { it.isNotBlank() && it != "null" },
                    row.optString("conversation_id").takeIf { it.isNotBlank() && it != "null" },
                    row.optString("message_id").takeIf { it.isNotBlank() && it != "null" },
                    row.optString("reason"), row.optString("status"), row.optString("created_at"),
                    row.optString("admin_note").takeIf { it.isNotBlank() && it != "null" })
            }
        }
    }

    fun reviewAdminReport(reportId: String, status: String, note: String? = null) {
        require(status in setOf("open", "reviewing", "closed"))
        val payload = JSONObject().put("p_report_id", reportId).put("p_status", status)
        note?.let { payload.put("p_admin_note", it.take(1000)) }
        val req = request(baseUrl.trimEnd('/') + "/rest/v1/rpc/ziruli_admin_review_report")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "به‌روزرسانی گزارش ناموفق بود (${response.code}). $raw" }
            check(raw.trim() == "true") { "گزارش موردنظر پیدا نشد." }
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
