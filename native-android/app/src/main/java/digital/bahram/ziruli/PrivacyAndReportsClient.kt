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

    fun loadPrivacy(userId:String):ZiruliPrivacySettings {
        val url=baseUrl.trimEnd('/')+"/rest/v1/gconnect_user_settings?select=photo_visibility,last_seen_visibility,online_visibility,notifications_enabled,read_receipts_enabled,show_message_preview,lock_screen_notifications&user_id=eq.$userId"
        val req=request(url).get().build()
        return http.newCall(req).execute().use{r->
            val raw=r.body?.string().orEmpty();check(r.isSuccessful){"دریافت حریم خصوصی ناموفق بود (${r.code}). $raw"}
            val row=JSONArray(raw).optJSONObject(0)?:return@use ZiruliPrivacySettings()
            ZiruliPrivacySettings(row.optString("photo_visibility","everyone"),row.optString("last_seen_visibility","everyone"),
                row.optString("online_visibility","everyone"),row.optBoolean("notifications_enabled",true),
                row.optBoolean("read_receipts_enabled",true),row.optBoolean("show_message_preview",false),row.optBoolean("lock_screen_notifications",true))
        }
    }

    fun savePrivacy(userId:String,settings:ZiruliPrivacySettings) {
        require(settings.profilePhoto in setOf("everyone","contacts","nobody"));require(settings.lastSeen in setOf("everyone","contacts","nobody"));require(settings.onlineStatus in setOf("everyone","contacts","nobody"))
        val payload=JSONObject().put("user_id",userId).put("photo_visibility",settings.profilePhoto)
            .put("last_seen_visibility",settings.lastSeen).put("online_visibility",settings.onlineStatus)
            .put("notifications_enabled",settings.notifications).put("read_receipts_enabled",settings.readReceipts)
            .put("show_message_preview",settings.showMessagePreview).put("lock_screen_notifications",settings.lockScreenNotifications)
        val req=request(baseUrl.trimEnd('/')+"/rest/v1/gconnect_user_settings?on_conflict=user_id")
            .header("Content-Type","application/json").header("Prefer","resolution=merge-duplicates,return=minimal")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(req).execute().use{r->val raw=r.body?.string().orEmpty();check(r.isSuccessful){"ذخیره حریم خصوصی ناموفق بود (${r.code}). $raw"}}
    }


    fun loadOwnProfile(userId:String):Pair<String,String> {
        val url=baseUrl.trimEnd('/')+"/rest/v1/gconnect_profiles?select=display_name,about&id=eq.$userId"
        val req=request(url).get().build()
        return http.newCall(req).execute().use{r->val raw=r.body?.string().orEmpty();check(r.isSuccessful){"دریافت اطلاعات حساب ناموفق بود (${r.code}). $raw"};val row=JSONArray(raw).optJSONObject(0)?:JSONObject();row.optString("display_name") to row.optString("about")}
    }

    fun updateOwnProfile(userId:String,fullName:String,bio:String) {
        require(fullName.trim().length in 2..80){"نام نمایشی باید بین ۲ تا ۸۰ نویسه باشد."};require(bio.length<=300){"معرفی کوتاه حداکثر ۳۰۰ نویسه است."}
        val payload=JSONObject().put("display_name",fullName.trim()).put("about",bio.trim()).put("updated_at",java.time.Instant.now().toString())
        val req=request(baseUrl.trimEnd('/')+"/rest/v1/gconnect_profiles?id=eq.$userId").header("Content-Type","application/json").header("Prefer","return=minimal")
            .patch(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(req).execute().use{r->val raw=r.body?.string().orEmpty();check(r.isSuccessful){"ذخیره اطلاعات حساب ناموفق بود (${r.code}). $raw"}}
    }

    fun uploadOwnAvatar(userId:String,mimeType:String,bytes:ByteArray) {
        require(mimeType in setOf("image/jpeg","image/png","image/webp")){"تصویر پروفایل باید JPG، PNG یا WebP باشد."}
        require(bytes.isNotEmpty()&&bytes.size<=5*1024*1024){"حجم تصویر پروفایل باید حداکثر ۵ مگابایت باشد."}
        val ext=when(mimeType){"image/png"->"png";"image/webp"->"webp";else->"jpg"}
        val path="profiles/$userId/avatar_${System.currentTimeMillis()}.$ext"
        val upload=request(baseUrl.trimEnd('/')+"/storage/v1/object/gconnect-media/$path").header("Content-Type",mimeType).header("x-upsert","false")
            .post(bytes.toRequestBody(mimeType.toMediaType())).build()
        http.newCall(upload).execute().use{r->val raw=r.body?.string().orEmpty();check(r.isSuccessful){"بارگذاری تصویر پروفایل ناموفق بود (${r.code}). $raw"}}
        val update=request(baseUrl.trimEnd('/')+"/rest/v1/gconnect_profiles?id=eq.$userId").header("Content-Type","application/json").header("Prefer","return=minimal")
            .patch(JSONObject().put("avatar_path",path).put("updated_at",java.time.Instant.now().toString()).toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(update).execute().use{r->val raw=r.body?.string().orEmpty();check(r.isSuccessful){"ثبت تصویر پروفایل ناموفق بود (${r.code}). $raw"}}
    }

    fun submitReport(reporterId:String,reportedUserId:String?,conversationId:String?,messageId:String?,reason:String) {
        require(reason.trim().length in 3..1000){"دلیل گزارش باید بین ۳ تا ۱۰۰۰ نویسه باشد."};require(reportedUserId==null||reportedUserId!=reporterId){"نمی‌توانی حساب خودت را گزارش کنی."}
        val payload=JSONObject().put("reporter_id",reporterId).put("reason",reason.trim())
        reportedUserId?.let{payload.put("reported_user_id",it)};conversationId?.let{payload.put("conversation_id",it)};messageId?.let{payload.put("message_id",it)}
        val req=request(baseUrl.trimEnd('/')+"/rest/v1/gconnect_user_reports").header("Content-Type","application/json").header("Prefer","return=minimal")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(req).execute().use{r->val raw=r.body?.string().orEmpty();check(r.isSuccessful){"ثبت گزارش ناموفق بود (${r.code}). $raw"}}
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

    fun unblockUser(blockerUserId:String,blockedUserId:String) {
        val url=baseUrl.trimEnd('/')+"/rest/v1/gconnect_blocked_users?owner_id=eq.$blockerUserId&blocked_id=eq.$blockedUserId"
        val req=request(url).delete().build()
        http.newCall(req).execute().use{r->val raw=r.body?.string().orEmpty();check(r.isSuccessful){"رفع مسدودسازی ناموفق بود (${r.code}). $raw"}}
    }
}
