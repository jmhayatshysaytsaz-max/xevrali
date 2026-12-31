package digital.bahram.ziruli
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ZiruliConversation(val id: String, val title: String, val kind: String)
data class ZiruliMessage(val id: String, val senderId: String, val body: String, val createdAt: String, val attachmentPath: String? = null, val editedAt: String? = null, val deletedAt: String? = null)

class SupabaseMessagingClient(private val baseUrl: String, private val publishableKey: String, private val accessToken: String) {
    private val http = OkHttpClient()
    private fun auth(request: Request.Builder) = request.header("apikey", publishableKey).header("Authorization", "Bearer $accessToken")
    private fun nowIsoUtc(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())

    fun loadConversations(userId: String): List<ZiruliConversation> {
        val url = baseUrl.trimEnd('/') + "/rest/v1/conversation_members?select=conversation_id,conversations(id,kind,title,last_message_at)&user_id=eq.$userId"
        val req = auth(Request.Builder().url(url)).get().build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت گفتگوها ناموفق بود (${response.code}). $raw" }
            val rows = JSONArray(raw)
            return (0 until rows.length()).mapNotNull { i ->
                val conversation = rows.optJSONObject(i)?.optJSONObject("conversations") ?: return@mapNotNull null
                val id = conversation.optString("id")
                if (id.isBlank()) return@mapNotNull null
                ZiruliConversation(id, conversation.optString("title").ifBlank { "گفتگوی خصوصی" }, conversation.optString("kind"))
            }
        }
    }

    fun loadMessages(conversationId: String): List<ZiruliMessage> {
        val url = baseUrl.trimEnd('/') + "/rest/v1/messages?select=id,sender_id,body,created_at,metadata,edited_at,deleted_at&conversation_id=eq.$conversationId&order=created_at.desc&limit=100"
        val req = auth(Request.Builder().url(url)).get().build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت پیام‌ها ناموفق بود (${response.code}). $raw" }
            val rows = JSONArray(raw)
            return (0 until rows.length()).mapNotNull { i ->
                val row = rows.optJSONObject(i) ?: return@mapNotNull null
                ZiruliMessage(row.optString("id"), row.optString("sender_id"), row.optString("body"), row.optString("created_at"), row.optJSONObject("metadata")?.optString("path")?.takeIf { it.isNotBlank() }, row.optString("edited_at").takeIf { it.isNotBlank() && it != "null" }, row.optString("deleted_at").takeIf { it.isNotBlank() && it != "null" })
            }.reversed()
        }
    }

    private fun rpc(name: String, payload: JSONObject): String {
        val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val req = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/rpc/$name"))
            .header("Content-Type", "application/json")
            .post(body).build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "عملیات ناموفق بود (${response.code}). $raw" }
            return JSONTokener(raw).nextValue().toString().trim('"')
        }
    }

    fun loadMyProfile(userId: String): JSONObject {
        val url = baseUrl.trimEnd('/') + "/rest/v1/profiles?select=full_name,handle,public_code,public_code_confirmed,avatar_path&id=eq.$userId"
        val req = auth(Request.Builder().url(url)).get().build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت پروفایل ناموفق بود (${response.code}). $raw" }
            val rows = JSONArray(raw)
            return rows.optJSONObject(0) ?: JSONObject()
        }
    }

    fun updateMyProfileName(userId: String, fullName: String) {
        require(fullName.trim().isNotEmpty()) { "نام نمایشی را وارد کن." }
        val payload = JSONObject().put("full_name", fullName.trim()).toString()
        val update = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/profiles?id=eq.$userId"))
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .patch(payload.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(update).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ذخیره نام پروفایل ناموفق بود (${response.code}). $raw" }
        }
    }

    fun uploadProfileAvatar(userId: String, bytes: ByteArray): String {
        require(bytes.isNotEmpty() && bytes.size <= 5 * 1024 * 1024) { "عکس باید کمتر از ۵ مگابایت باشد." }
        val objectPath = "profiles/$userId/avatar_${System.currentTimeMillis()}.jpg"
        val upload = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/storage/v1/object/ziruli-media/$objectPath"))
            .header("Content-Type", "image/jpeg")
            .header("x-upsert", "true")
            .post(bytes.toRequestBody("image/jpeg".toMediaType())).build()
        http.newCall(upload).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "بارگذاری عکس پروفایل ناموفق بود (${response.code}). $raw" }
        }
        val payload = JSONObject().put("avatar_path", objectPath).toString()
        val update = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/profiles?id=eq.$userId"))
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .patch(payload.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(update).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ذخیره عکس پروفایل ناموفق بود (${response.code}). $raw" }
        }
        return createSignedAttachmentUrl(objectPath)
    }

    fun loadMyHandle(userId: String): String? {
        val url = baseUrl.trimEnd('/') + "/rest/v1/profiles?select=handle&id=eq.$userId"
        val req = auth(Request.Builder().url(url)).get().build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت شناسه ناموفق بود (${response.code}). $raw" }
            val rows = JSONArray(raw)
            return if (rows.length() == 0) null else rows.optJSONObject(0)?.optString("handle")
        }
    }

    fun changeMyHandle(newHandle: String) {
        val body = JSONObject().put("p_new_handle", newHandle.trim())
            .toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val req = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/rpc/change_my_handle"))
            .header("Content-Type", "application/json").post(body).build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "تغییر شناسه ناموفق بود (${response.code}). $raw" }
        }
    }

    fun createDirectConversationByHandle(handle: String): String {
        val encoded = URLEncoder.encode(handle.trim().removePrefix("@"), "UTF-8")
        val url = baseUrl.trimEnd('/') + "/rest/v1/profiles?select=id&handle=eq.$encoded"
        val req = auth(Request.Builder().url(url)).get().build()
        val userId = http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "جستجوی شناسه ناموفق بود (${response.code}). $raw" }
            JSONArray(raw).optJSONObject(0)?.optString("id").orEmpty()
        }
        check(userId.isNotBlank()) { "این شناسه پیدا نشد." }
        return createDirectConversation(userId)
    }

    fun createDirectConversation(otherUserId: String): String =
        rpc("create_direct_conversation", JSONObject().put("p_other_user", otherUserId.trim()))

    fun setMyPublicCode(code: String) {
        require(code.matches(Regex("[0-9]{8}"))) { "کد کاربری باید دقیقاً ۸ رقم باشد." }
        val payload = JSONObject().put("p_code", code).toString()
        val request = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/rpc/set_my_public_code"))
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ذخیره کد کاربری ناموفق بود (${response.code}). $raw" }
        }
    }

    fun findUserByPublicCode(code: String): String {
        require(code.matches(Regex("[0-9]{8}"))) { "کد کاربر باید دقیقاً ۸ رقم باشد." }
        return rpc("find_user_by_public_code", JSONObject().put("p_code", code))
            .takeIf { it.isNotBlank() && it != "null" }
            ?: throw IllegalStateException("کاربری با این کد پیدا نشد.")
    }

    fun createDirectConversationByPublicCode(code: String): String {
        val targetUserId = findUserByPublicCode(code)
        return createDirectConversation(targetUserId)
    }

    fun createGroupConversation(title: String): String =
        rpc("create_group_conversation", JSONObject().put("p_title", title.trim())
            .put("p_kind", "group").put("p_description", ""))

    fun createConversationInvite(conversationId: String): String =
        rpc("create_conversation_invite", JSONObject().put("p_conversation_id", conversationId))

    fun joinConversationByInvite(code: String): String =
        rpc("join_conversation_by_invite", JSONObject().put("p_code", code.trim()))

    fun markMessagesRead(messages: List<ZiruliMessage>, userId: String) {
        val unread = messages.filter { it.senderId != userId }
        if (unread.isEmpty()) return
        val stamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
        val payload = JSONArray()
        unread.forEach { message ->
            payload.put(JSONObject().put("message_id", message.id).put("user_id", userId)
                .put("delivered_at", stamp).put("read_at", stamp))
        }
        val req = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/message_receipts?on_conflict=message_id,user_id"))
            .header("Content-Type", "application/json")
            .header("Prefer", "resolution=merge-duplicates,return=minimal")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ثبت رسید خواندن پیام‌ها ناموفق بود (${response.code}). $raw" }
        }
    }

    fun createSignedAttachmentUrl(objectPath: String): String {
        val payload = JSONObject().put("expiresIn", 3600).toString()
        val req = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/storage/v1/object/sign/ziruli-media/$objectPath"))
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت لینک فایل ناموفق بود (${response.code}). $raw" }
            val signed = JSONObject(raw).optString("signedURL")
            check(signed.isNotBlank()) { "لینک امن فایل دریافت نشد." }
            return if (signed.startsWith("http")) signed else baseUrl.trimEnd('/') + signed
        }
    }

    fun sendAttachment(
        conversationId: String,
        userId: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ) {
        require(bytes.isNotEmpty()) { "فایل خالی است." }
        require(bytes.size <= 20 * 1024 * 1024) { "حداکثر حجم فایل ۲۰ مگابایت است." }
        val allowedMimeTypes = setOf(
            "image/jpeg", "image/png", "image/webp", "image/gif",
            "video/mp4", "video/webm", "audio/mpeg", "audio/mp4",
            "audio/ogg", "audio/webm", "application/pdf", "text/plain",
            "application/zip", "application/octet-stream"
        )
        require(mimeType in allowedMimeTypes) { "این نوع فایل فعلاً پشتیبانی نمی‌شود: $mimeType" }
        val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(100).ifBlank { "attachment" }
        val objectPath = "$conversationId/$userId/${System.currentTimeMillis()}_$safeName"
        val uploadBody = bytes.toRequestBody(mimeType.toMediaType())
        val upload = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/storage/v1/object/ziruli-media/$objectPath"))
            .header("Content-Type", mimeType)
            .header("x-upsert", "false")
            .post(uploadBody).build()
        http.newCall(upload).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "بارگذاری فایل ناموفق بود (${response.code}). $raw" }
        }

        val messagePayload = JSONObject()
            .put("conversation_id", conversationId)
            .put("sender_id", userId)
            .put("body", safeName)
            .put("message_type", "file")
            .put("metadata", JSONObject().put("bucket", "ziruli-media").put("path", objectPath)
                .put("mime_type", mimeType).put("size", bytes.size))
            .toString()
        val messageReq = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/messages"))
            .header("Content-Type", "application/json")
            .header("Prefer", "return=representation")
            .post(messagePayload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val messageId = http.newCall(messageReq).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ثبت پیام فایل ناموفق بود (${response.code}). $raw" }
            JSONArray(raw).optJSONObject(0)?.optString("id").orEmpty()
        }
        check(messageId.isNotBlank()) { "شناسه پیام فایل دریافت نشد." }

        val attachmentPayload = JSONObject()
            .put("message_id", messageId)
            .put("uploaded_by", userId)
            .put("bucket_id", "ziruli-media")
            .put("object_path", objectPath)
            .put("file_name", safeName)
            .put("mime_type", mimeType)
            .put("byte_size", bytes.size)
            .toString()
        val attachmentReq = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/message_attachments"))
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .post(attachmentPayload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(attachmentReq).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ثبت مشخصات فایل ناموفق بود (${response.code}). $raw" }
        }
    }

    fun toggleReaction(messageId: String, userId: String, reaction: String = "❤️") {
        val root = baseUrl.trimEnd('/') + "/rest/v1/message_reactions"
        val query = "?select=message_id&message_id=eq.$messageId&user_id=eq.$userId&reaction=eq.${URLEncoder.encode(reaction, "UTF-8")}"
        val get = auth(Request.Builder().url(root + query)).get().build()
        val exists = http.newCall(get).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "بررسی واکنش ناموفق بود (${response.code}). $raw" }
            JSONArray(raw).length() > 0
        }
        val request = if (exists) {
            auth(Request.Builder().url(root + "?message_id=eq.$messageId&user_id=eq.$userId&reaction=eq.${URLEncoder.encode(reaction, "UTF-8")}"))
                .delete().build()
        } else {
            val payload = JSONObject().put("message_id", messageId).put("user_id", userId)
                .put("reaction", reaction).toString()
            auth(Request.Builder().url(root)).header("Content-Type", "application/json")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        }
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ثبت واکنش ناموفق بود (${response.code}). $raw" }
        }
    }

    fun editMessage(messageId: String, newText: String) {
        require(newText.isNotBlank()) { "متن پیام نمی‌تواند خالی باشد." }
        val payload = JSONObject().put("body", newText.trim())
            .put("edited_at", nowIsoUtc()).toString()
        val req = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/messages?id=eq.$messageId"))
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .patch(payload.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ویرایش پیام ناموفق بود (${response.code}). $raw" }
        }
    }

    fun deleteMessage(messageId: String) {
        val payload = JSONObject().put("deleted_at", nowIsoUtc())
            .put("body", "این پیام حذف شده است").toString()
        val req = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/messages?id=eq.$messageId"))
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .patch(payload.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "حذف پیام ناموفق بود (${response.code}). $raw" }
        }
    }

    fun sendText(conversationId: String, userId: String, text: String) {
        val payload = JSONObject().put("conversation_id", conversationId).put("sender_id", userId)
            .put("body", text).put("message_type", "text").put("metadata", JSONObject()).toString()
        val body = payload.toRequestBody("application/json; charset=utf-8".toMediaType())
        val req = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/messages"))
            .header("Content-Type", "application/json").header("Prefer", "return=minimal").post(body).build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ارسال پیام ناموفق بود (${response.code}). $raw" }
        }
    }
}
