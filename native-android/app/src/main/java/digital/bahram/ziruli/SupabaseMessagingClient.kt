package digital.bahram.ziruli
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import android.net.Uri
import okhttp3.RequestBody
import okhttp3.MediaType
import okio.BufferedSink
import java.io.InterruptedIOException
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URLEncoder
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.time.Instant

data class ZiruliConversation(
    val id: String,
    val title: String,
    val kind: String,
    val description: String = "",
    val avatarPath: String? = null,
    val groupAllowMessages: Boolean = true,
    val groupAllowMedia: Boolean = true,
    val groupAllowFiles: Boolean = true,
    val groupAllowGroupCalls: Boolean = false,
    val groupAllowImages: Boolean = true,
    val groupAllowVideos: Boolean = true,
    val groupAllowVoiceMessages: Boolean = true,
    val groupAllowGroupVideoCalls: Boolean = false,
    val groupAllowJoinGroupCalls: Boolean = true
)
data class ZiruliMessage(val id: String, val senderId: String, val body: String, val createdAt: String, val attachmentPath: String? = null, val editedAt: String? = null, val deletedAt: String? = null, val attachmentMimeType: String? = null, val messageType: String = "text", val replyToId: String? = null, val forwardedFromId: String? = null, val deliveredByOthers: Boolean = false, val readByOthers: Boolean = false, val attachmentSizeBytes: Long? = null, val latitude: Double? = null, val longitude: Double? = null)
data class ZiruliProfile(
    val id: String,
    val handle: String,
    val fullName: String,
    val avatarPath: String?,
    val bio: String,
    val role: String = "member",
    val bannedAt: String? = null,
    val publicCode: String = "",
    val canSendMessages: Boolean = true,
    val canSendMedia: Boolean = true,
    val canSendFiles: Boolean = true,
    val canSendLinks: Boolean = true,
    val canSendImages: Boolean = true,
    val canSendVideos: Boolean = true,
    val canSendVoiceMessages: Boolean = true,
    val canStartGroupCalls: Boolean = true,
    val canJoinGroupCalls: Boolean = true,
    val adminPermissions: Map<String, Boolean> = emptyMap(),
    val displayName: String = ""
)
data class ZiruliSearchResult(val kind: String, val title: String, val detail: String, val conversationId: String, val messageId: String? = null, val profileId: String? = null)

private fun inferAttachmentMimeType(fileName: String, providedMimeType: String): String {
    val supplied = providedMimeType.substringBefore(';').trim().lowercase()
    if (supplied.isNotBlank() && supplied != "application/octet-stream") return supplied
    return when (fileName.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "heic", "heif" -> "image/heic"
        "mp4", "m4v" -> "video/mp4"
        "mov" -> "video/quicktime"
        "webm" -> "video/webm"
        "3gp" -> "video/3gpp"
        "mp3" -> "audio/mpeg"
        "m4a", "mp4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "ogg", "oga" -> "audio/ogg"
        "wav" -> "audio/wav"
        "pdf" -> "application/pdf"
        "txt", "log" -> "text/plain"
        "zip" -> "application/zip"
        "csv" -> "text/csv"
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xls" -> "application/vnd.ms-excel"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "ppt" -> "application/vnd.ms-powerpoint"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        else -> supplied.ifBlank { "application/octet-stream" }
    }
}

private class ProgressRequestBody(
    private val bytes: ByteArray,
    private val mimeType: MediaType,
    private val onProgress: (Long, Long) -> Unit,
    private val shouldCancel: () -> Boolean
) : RequestBody() {
    override fun contentType(): MediaType = mimeType
    override fun contentLength(): Long = bytes.size.toLong()
    override fun writeTo(sink: BufferedSink) {
        var offset = 0
        val total = bytes.size
        while (offset < total) {
            if (shouldCancel()) throw InterruptedIOException("بارگذاری به درخواست کاربر لغو شد.")
            val count = minOf(16 * 1024, total - offset)
            sink.write(bytes, offset, count)
            offset += count
            onProgress(offset.toLong(), total.toLong())
        }
        sink.flush()
    }
}

class SupabaseMessagingClient(private val baseUrl: String, private val publishableKey: String, private val accessToken: String) {
    private val http = OkHttpClient()
    private fun auth(request: Request.Builder) = request.header("apikey", publishableKey).header("Authorization", "Bearer $accessToken")
    private fun nowIsoUtc(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())


    /** Encodes raw Storage object-key segments while preserving folder hierarchy. */
    private fun storageObjectUrl(objectPath: String, signed: Boolean = false): String {
        require(objectPath.isNotBlank() && !objectPath.startsWith("/") &&
            !objectPath.endsWith("/") && !objectPath.contains('\\')) {
            "مسیر فایل در فضای ذخیره‌سازی معتبر نیست."
        }
        val segments = objectPath.split('/')
        require(segments.size >= 2 && segments.all {
            it.isNotBlank() && it != "." && it != ".." && !it.contains('\u0000')
        }) { "ساختار کلید فایل معتبر نیست." }
        val encoded = segments.joinToString("/") { Uri.encode(it, "-_.~") }
        val route = if (signed) "/storage/v1/object/sign/ziruli-media/"
            else "/storage/v1/object/ziruli-media/"
        return baseUrl.trimEnd('/') + route + encoded
    }

    private fun requireUuid(value: String, field: String) {
        try { UUID.fromString(value) }
        catch (_: IllegalArgumentException) { throw IllegalArgumentException("$field معتبر نیست.") }
    }

    private fun requestMessagePush(messageId: String) {
        runCatching {
            val payload = JSONObject().put("message_id", messageId).toString()
            val req = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/functions/v1/ziruli-send-push"))
                .header("Content-Type", "application/json")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
            http.newCall(req).enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, error: java.io.IOException) = Unit
                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) { response.close() }
            })
        }
    }

    fun loadConversations(userId: String): List<ZiruliConversation> {
        val url = baseUrl.trimEnd('/') + "/rest/v1/conversation_members?select=conversation_id,conversations(id,kind,title,description,avatar_path,last_message_at,group_allow_messages,group_allow_media,group_allow_files,group_allow_group_calls,group_allow_images,group_allow_videos,group_allow_voice_messages,group_allow_group_video_calls,group_allow_join_group_calls)&user_id=eq.$userId"
        val req = auth(Request.Builder().url(url)).get().build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت گفتگوها ناموفق بود (${response.code}). $raw" }
            val rows = JSONArray(raw)
            val hiddenIds = loadHiddenConversationIds(userId)
            val favoriteIds = loadFavoriteConversationIds(userId)
            return (0 until rows.length()).mapNotNull { i ->
                val conversation = rows.optJSONObject(i)?.optJSONObject("conversations") ?: return@mapNotNull null
                val id = conversation.optString("id")
                if (id.isBlank() || id in hiddenIds) return@mapNotNull null
                ZiruliConversation(
                    id = id,
                    title = conversation.optString("title").ifBlank { "گفتگوی خصوصی" },
                    kind = conversation.optString("kind"),
                    description = conversation.optString("description"),
                    avatarPath = conversation.optString("avatar_path").takeIf { it.isNotBlank() && it != "null" },
                    groupAllowMessages = conversation.optBoolean("group_allow_messages", true),
                    groupAllowMedia = conversation.optBoolean("group_allow_media", true),
                    groupAllowFiles = conversation.optBoolean("group_allow_files", true),
                    groupAllowGroupCalls = conversation.optBoolean("group_allow_group_calls", false),
                    groupAllowImages = conversation.optBoolean("group_allow_images", true),
                    groupAllowVideos = conversation.optBoolean("group_allow_videos", true),
                    groupAllowVoiceMessages = conversation.optBoolean("group_allow_voice_messages", true),
                    groupAllowGroupVideoCalls = conversation.optBoolean("group_allow_group_video_calls", false),
                    groupAllowJoinGroupCalls = conversation.optBoolean("group_allow_join_group_calls", true)
                )
            }.sortedByDescending { it.id in favoriteIds }
        }
    }

    fun searchMessages(conversationId: String, query: String): List<ZiruliMessage> {
        val term = query.trim()
        if (term.isBlank()) return emptyList()
        return loadMessages(conversationId, 500).filter {
            it.deletedAt == null && (it.body.contains(term, ignoreCase = true) ||
                it.attachmentPath?.contains(term, ignoreCase = true) == true)
        }
    }

    fun searchConversations(userId: String, query: String): List<ZiruliConversation> {
        val term = query.trim()
        if (term.isBlank()) return emptyList()
        return loadConversations(userId).filter { it.title.contains(term, ignoreCase = true) || it.description.contains(term, ignoreCase = true) }
    }

    /** Searches only conversations and member profiles visible to the signed-in user. */
    fun searchAccount(userId: String, query: String): List<ZiruliSearchResult> {
        val term = query.trim()
        if (term.length < 2) return emptyList()
        val results = mutableListOf<ZiruliSearchResult>()
        val encodedTerm = URLEncoder.encode(term, "UTF-8")
        val peopleUrl = baseUrl.trimEnd('/') + "/rest/v1/profiles?select=id,handle,full_name,display_name,bio&or=(handle.ilike.*$encodedTerm*,full_name.ilike.*$encodedTerm*,display_name.ilike.*$encodedTerm*)&id=neq.$userId&limit=30"
        val peopleRequest = auth(Request.Builder().url(peopleUrl)).get().build()
        val people = http.newCall(peopleRequest).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "جست‌وجوی کاربران ناموفق بود (${response.code}). $raw" }
            val rows = JSONArray(raw)
            (0 until rows.length()).mapNotNull { index ->
                val row = rows.optJSONObject(index) ?: return@mapNotNull null
                val id = row.optString("id")
                if (id.isBlank()) return@mapNotNull null
                ZiruliSearchResult(
                    "person",
                    row.optString("display_name").ifBlank { row.optString("full_name") }.ifBlank { row.optString("handle").ifBlank { "کاربر زیورالی" } },
                    row.optString("handle").takeIf { it.isNotBlank() }?.let { "@$it" } ?: "کاربر زیورالی",
                    "",
                    profileId = id
                )
            }
        }
        results += people
        val chats = loadConversations(userId)
        chats.forEach { conversation ->
            val isGroup = conversation.kind == "group" || conversation.kind == "channel"
            if (isGroup && (conversation.title.contains(term, true) || conversation.description.contains(term, true))) {
                results += ZiruliSearchResult("group", conversation.title, "گروه · ${conversation.description.take(90)}", conversation.id)
            }
            val members = runCatching { loadConversationMembers(conversation.id) }.getOrDefault(emptyList())
            members.filter { it.id != userId && (it.fullName.contains(term, true) || it.handle.contains(term, true)) }
                .forEach { member -> results += ZiruliSearchResult("person", member.fullName.ifBlank { member.handle.ifBlank { "کاربر زیورالی" } }, if (member.handle.isBlank()) "مخاطب این گفتگو" else "@${member.handle}", conversation.id) }
            searchMessages(conversation.id, term).forEach { message ->
                val file = !message.attachmentPath.isNullOrBlank()
                results += ZiruliSearchResult(if (file) "file" else "message", if (file) message.body.ifBlank { "فایل پیوست" } else message.body.take(120), "${conversation.title} · ${message.createdAt.replace('T', ' ').take(16)}", conversation.id, message.id)
            }
        }
        return results.distinctBy { "${it.kind}:${it.profileId ?: it.conversationId}:${it.messageId ?: it.title}" }.take(100)
    }

    fun loadMessages(conversationId: String, limit: Int = 100): List<ZiruliMessage> {
        val safeLimit = limit.coerceIn(1, 500)
        val url = baseUrl.trimEnd('/') + "/rest/v1/messages?select=id,sender_id,body,created_at,metadata,edited_at,deleted_at,reply_to_id,forwarded_from_id&conversation_id=eq.$conversationId&order=created_at.desc&limit=$safeLimit"
        val req = auth(Request.Builder().url(url)).get().build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت پیام‌ها ناموفق بود (${response.code}). $raw" }
            val rows = JSONArray(raw)
            val parsed = (0 until rows.length()).mapNotNull { i ->
                val row = rows.optJSONObject(i) ?: return@mapNotNull null
                val metadata = row.optJSONObject("metadata")
                ZiruliMessage(
                    id = row.optString("id"),
                    senderId = row.optString("sender_id"),
                    body = row.optString("body"),
                    createdAt = row.optString("created_at"),
                    attachmentPath = metadata?.optString("path")?.takeIf { it.isNotBlank() && it != "null" },
                    editedAt = row.optString("edited_at").takeIf { it.isNotBlank() && it != "null" },
                    deletedAt = row.optString("deleted_at").takeIf { it.isNotBlank() && it != "null" },
                    attachmentMimeType = metadata?.optString("mime_type")?.takeIf { it.isNotBlank() && it != "null" },
                    messageType = row.optString("message_type", "text"),
                    replyToId = row.optString("reply_to_id").takeIf { it.isNotBlank() && it != "null" },
                    forwardedFromId = row.optString("forwarded_from_id").takeIf { it.isNotBlank() && it != "null" },
                    attachmentSizeBytes = metadata?.optLong("size")?.takeIf { it > 0L },
                    latitude = metadata?.optDouble("latitude")?.takeIf { metadata.has("latitude") && !metadata.isNull("latitude") },
                    longitude = metadata?.optDouble("longitude")?.takeIf { metadata.has("longitude") && !metadata.isNull("longitude") }
                )
            }.reversed()
            if (parsed.isEmpty()) return parsed
            val ids = parsed.joinToString(",") { it.id }
            val receiptsUrl = baseUrl.trimEnd('/') + "/rest/v1/message_receipts?select=message_id,delivered_at,read_at&message_id=in.($ids)"
            val receiptsRequest = auth(Request.Builder().url(receiptsUrl)).get().build()
            val states = http.newCall(receiptsRequest).execute().use { receiptResponse ->
                val receiptRaw = receiptResponse.body?.string().orEmpty()
                check(receiptResponse.isSuccessful) { "دریافت وضعیت تحویل پیام‌ها ناموفق بود (${receiptResponse.code}). $receiptRaw" }
                val receiptRows = JSONArray(receiptRaw)
                val result = mutableMapOf<String, Pair<Boolean, Boolean>>()
                for (index in 0 until receiptRows.length()) {
                    val receipt = receiptRows.optJSONObject(index) ?: continue
                    val id = receipt.optString("message_id")
                    val delivered = receipt.optString("delivered_at").let { it.isNotBlank() && it != "null" }
                    val read = receipt.optString("read_at").let { it.isNotBlank() && it != "null" }
                    val previous = result[id] ?: (false to false)
                    result[id] = (previous.first || delivered) to (previous.second || read)
                }
                result
            }
            return parsed.map { message ->
                val state = states[message.id] ?: (false to false)
                message.copy(deliveredByOthers = state.first, readByOthers = state.second)
            }
        }
    }

    fun loadConversationMedia(conversationId: String, limit: Int = 500): List<ZiruliMessage> =
        loadMessages(conversationId, limit.coerceIn(1, 500))
            .filter { it.attachmentPath != null && it.deletedAt == null }

    private fun rpc(name: String, payload: JSONObject): String {
        val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val req = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/rpc/$name"))
            .header("Content-Type", "application/json")
            .post(body).build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "عملیات ناموفق بود (${response.code}). $raw" }
            if (raw.isBlank()) return ""
            return JSONTokener(raw).nextValue().toString().trim('"')
        }
    }

    fun ensureMyPublicCode(userId: String): String {
        val url = baseUrl.trimEnd('/') + "/rest/v1/profiles?select=public_code,public_code_confirmed&id=eq.$userId"
        val req = auth(Request.Builder().url(url)).get().build()
        val existing = http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت شناسه عمومی ناموفق بود (${response.code}). $raw" }
            val row = JSONArray(raw).optJSONObject(0)
            row?.optString("public_code")?.takeIf { it.isNotBlank() && it != "null" && row.optBoolean("public_code_confirmed") }
        }
        if (existing != null) return existing
        repeat(5) {
            val generated = rpc("generate_ziruli_public_code", JSONObject())
            try {
                rpc("set_my_public_code", JSONObject().put("p_code", generated))
                return generated
            } catch (_: Exception) { }
        }
        throw IllegalStateException("ساخت شناسه ۸ رقمی انجام نشد؛ دوباره تلاش کن.")
    }

    fun createDirectConversationByPublicCode(publicCode: String): String {
        val code = publicCode.trim()
        require(code.matches(Regex("[0-9]{8}"))) { "شناسه کاربر باید دقیقاً ۸ رقم باشد." }
        val otherUserId = rpc("find_user_by_public_code", JSONObject().put("p_code", code))
        check(otherUserId.isNotBlank() && otherUserId != "null") { "کاربری با این شناسه پیدا نشد." }
        return createDirectConversation(otherUserId)
    }

    fun createDirectConversation(otherUserId: String): String =
        rpc("create_direct_conversation", JSONObject().put("p_other_user", otherUserId.trim()))

    fun createGroupConversation(title: String): String =
        rpc("create_group_conversation", JSONObject().put("p_title", title.trim())
            .put("p_kind", "group").put("p_description", ""))

    fun createConversationInvite(conversationId: String, expiresInHours: Int? = 168): String {
        require(expiresInHours == null || expiresInHours in 1..720) { "اعتبار دعوت باید بین ۱ تا ۷۲۰ ساعت باشد." }
        val payload = JSONObject().put("p_conversation_id", conversationId)
            .put("p_expires_in_hours", expiresInHours ?: JSONObject.NULL)
        return rpc("create_conversation_invite", payload)
    }

    fun updateGroupPermissions(
        conversationId: String,
        allowMessages: Boolean,
        allowMedia: Boolean,
        allowFiles: Boolean,
        allowGroupCalls: Boolean,
        allowImages: Boolean,
        allowVideos: Boolean,
        allowVoiceMessages: Boolean,
        allowGroupVideoCalls: Boolean,
        allowGroupCallJoin: Boolean
    ) {
        val payload = JSONObject()
            .put("group_allow_messages", allowMessages)
            .put("group_allow_media", allowMedia)
            .put("group_allow_files", allowFiles)
            .put("group_allow_group_calls", allowGroupCalls)
            .put("group_allow_images", allowImages)
            .put("group_allow_videos", allowVideos)
            .put("group_allow_voice_messages", allowVoiceMessages)
            .put("group_allow_group_video_calls", allowGroupVideoCalls)
            .put("group_allow_join_group_calls", allowGroupCallJoin)
            .put("updated_at", nowIsoUtc())
        val request = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/conversations?id=eq.$conversationId"))
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .patch(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ذخیره مجوزهای گروه ناموفق بود (${response.code}). $raw" }
        }
    }

    fun updateGroupDetails(conversationId: String, title: String, description: String) {
        require(title.trim().length in 2..80) { "نام گروه باید بین ۲ تا ۸۰ نویسه باشد." }
        require(description.length <= 500) { "توضیحات گروه حداکثر ۵۰۰ نویسه است." }
        val payload = JSONObject().put("title", title.trim()).put("description", description.trim()).put("updated_at", nowIsoUtc())
        val request = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/conversations?id=eq.$conversationId"))
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .patch(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ویرایش اطلاعات گروه ناموفق بود (${response.code}). $raw" }
        }
    }

    fun updateGroupAvatar(
        conversationId: String,
        userId: String,
        mimeType: String,
        bytes: ByteArray,
        previousObjectPath: String? = null
    ) {
        require(mimeType in setOf("image/jpeg", "image/png", "image/webp")) { "تصویر گروه باید JPG، PNG یا WebP باشد." }
        require(bytes.isNotEmpty() && bytes.size <= 5 * 1024 * 1024) { "حجم تصویر گروه باید حداکثر ۵ مگابایت باشد." }
        requireUuid(conversationId, "شناسه گروه")
        requireUuid(userId, "شناسه مدیر")
        val extension = when (mimeType) { "image/png" -> "png"; "image/webp" -> "webp"; else -> "jpg" }
        val objectPath = "$conversationId/$userId/group_avatar_${System.currentTimeMillis()}.$extension"
        val upload = auth(Request.Builder().url(storageObjectUrl(objectPath)))
            .header("Content-Type", mimeType)
            .header("x-upsert", "false")
            .post(bytes.toRequestBody(mimeType.toMediaType()))
            .build()
        http.newCall(upload).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "بارگذاری تصویر گروه ناموفق بود (${response.code}). $raw" }
        }
        try {
            val payload = JSONObject().put("avatar_path", objectPath).put("updated_at", nowIsoUtc())
            val update = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/conversations?id=eq.$conversationId"))
                .header("Content-Type", "application/json")
                .header("Prefer", "return=minimal")
                .patch(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            http.newCall(update).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                check(response.isSuccessful) { "ثبت تصویر گروه ناموفق بود (${response.code}). $raw" }
            }
        } catch (error: Exception) {
            runCatching {
                http.newCall(auth(Request.Builder().url(storageObjectUrl(objectPath))).delete().build())
                    .execute().use { it.close() }
            }
            throw error
        }
        previousObjectPath
            ?.takeIf { it != objectPath && it.startsWith("$conversationId/") && it.substringAfterLast('/').startsWith("group_avatar_") }
            ?.let { oldPath ->
                runCatching {
                    http.newCall(auth(Request.Builder().url(storageObjectUrl(oldPath))).delete().build())
                        .execute().use { response -> response.close() }
                }
            }
    }

    fun removeGroupAvatar(conversationId: String, objectPath: String?) {
        requireUuid(conversationId, "شناسه گروه")
        if (!objectPath.isNullOrBlank()) {
            require(
                objectPath.startsWith("$conversationId/") &&
                    objectPath.substringAfterLast('/').startsWith("group_avatar_")
            ) { "کلید تصویر این گروه معتبر نیست." }
        }
        // Remove the database reference first. A later Storage cleanup failure must
        // never leave a conversation pointing to a deleted image object.
        val payload = JSONObject().put("avatar_path", JSONObject.NULL).put("updated_at", nowIsoUtc())
        val update = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/conversations?id=eq.$conversationId"))
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .patch(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(update).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "حذف تصویر از اطلاعات گروه ناموفق بود (${response.code}). $raw" }
        }
        objectPath?.takeIf { it.isNotBlank() }?.let { oldPath ->
            runCatching {
                val delete = auth(Request.Builder().url(storageObjectUrl(oldPath))).delete().build()
                http.newCall(delete).execute().use { response -> response.close() }
            }
        }
    }

    fun revokeConversationInvites(conversationId: String) {
        val payload = JSONObject().put("revoked_at", nowIsoUtc()).toString()
        val url = baseUrl.trimEnd('/') + "/rest/v1/conversation_invites?conversation_id=eq.$conversationId&revoked_at=is.null"
        val request = auth(Request.Builder().url(url))
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .patch(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "لغو دعوت‌های گروه ناموفق بود (${response.code}). $raw" }
        }
    }
    fun joinConversationByInvite(code: String): String =
        rpc("join_conversation_by_invite", JSONObject().put("p_code", code.trim()))

    fun updatePresence(userId: String, online: Boolean) {
        val payload = JSONObject().put("presence", if (online) "online" else "offline")
        if (!online) payload.put("last_seen_at", nowIsoUtc())
        val request = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/profiles?id=eq.$userId"))
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .patch(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "به‌روزرسانی وضعیت آنلاین ناموفق بود (${response.code}). $raw" }
        }
    }

    fun markMessagesDelivered(messages: List<ZiruliMessage>, userId: String) {
        val incoming = messages.filter { it.senderId != userId && it.deletedAt == null }
        if (incoming.isEmpty()) return
        val stamp = nowIsoUtc()
        val payload = JSONArray()
        incoming.forEach { message ->
            payload.put(JSONObject().put("message_id", message.id).put("user_id", userId).put("delivered_at", stamp))
        }
        val request = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/message_receipts?on_conflict=message_id,user_id"))
            .header("Content-Type", "application/json")
            .header("Prefer", "resolution=merge-duplicates,return=minimal")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ثبت رسید تحویل پیام‌ها ناموفق بود (${response.code}). $raw" }
        }
    }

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
        val req = auth(Request.Builder().url(storageObjectUrl(objectPath, signed = true)))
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

    fun downloadAttachmentBytes(
        objectPath: String,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
        shouldCancel: () -> Boolean = { false }
    ): ByteArray {
        val signedUrl = createSignedAttachmentUrl(objectPath)
        val request = Request.Builder().url(signedUrl).get().build()
        http.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "دریافت فایل ناموفق بود (${response.code})." }
            val body = response.body ?: throw IllegalStateException("فایل خالی یا در دسترس نیست.")
            val total = body.contentLength()
            val output = ByteArrayOutputStream()
            body.byteStream().use { input ->
                val buffer = ByteArray(16 * 1024)
                var received = 0L
                onProgress(0L, total)
                while (true) {
                    if (shouldCancel()) throw InterruptedIOException("دریافت فایل به درخواست کاربر لغو شد.")
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    output.write(buffer, 0, count)
                    received += count
                    onProgress(received, total)
                }
                if (received == 0L) throw IllegalStateException("فایل خالی یا در دسترس نیست.")
            }
            return output.toByteArray()
        }
    }
    fun sendAttachment(
        conversationId: String,
        userId: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        messageType: String = "file",
        clientMessageId: String = UUID.randomUUID().toString(),
        onProgress: (Long, Long) -> Unit = { _, _ -> },
        shouldCancel: () -> Boolean = { false }
    ) {
        require(bytes.isNotEmpty()) { "فایل خالی است." }
        require(bytes.size <= 20 * 1024 * 1024) { "حداکثر حجم فایل ۲۰ مگابایت است." }
        val normalizedMimeType = inferAttachmentMimeType(fileName, mimeType)
        require(
            normalizedMimeType.startsWith("image/") ||
                normalizedMimeType.startsWith("video/") ||
                normalizedMimeType.startsWith("audio/") ||
                normalizedMimeType.startsWith("application/") ||
                normalizedMimeType.startsWith("text/")
        ) { "نوع این پیوست پشتیبانی نمی‌شود: " + normalizedMimeType }
        require(messageType in setOf("file", "image", "video", "audio", "voice")) { "نوع پیام پیوست معتبر نیست." }
        require(messageType != "image" || normalizedMimeType.startsWith("image/")) { "نوع فایل با پیام تصویری هماهنگ نیست." }
        require(messageType != "video" || normalizedMimeType.startsWith("video/")) { "نوع فایل با پیام ویدئویی هماهنگ نیست." }
        require(messageType !in setOf("audio", "voice") || normalizedMimeType.startsWith("audio/")) { "نوع فایل با پیام صوتی هماهنگ نیست." }
        requireUuid(conversationId, "شناسه گفتگو")
        requireUuid(userId, "شناسه کاربر")
        requireUuid(clientMessageId, "شناسه پیام")
        val safeName = fileName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^\\p{L}\\p{N}._-]"), "_")
            .trim('.').take(100).ifBlank { "attachment" }
        val effectiveMessageType = when {
            messageType == "voice" -> "voice"
            normalizedMimeType.startsWith("image/") -> "image"
            normalizedMimeType.startsWith("video/") -> "video"
            normalizedMimeType.startsWith("audio/") -> "audio"
            else -> "file"
        }
        val objectPath = "$conversationId/$userId/$effectiveMessageType/${clientMessageId}_$safeName"
        var messageId: String? = null
        var uploaded = false
        var messageCreated = false
        try {
            val uploadBody = ProgressRequestBody(bytes, normalizedMimeType.toMediaType(), onProgress, shouldCancel)
            val upload = auth(Request.Builder().url(storageObjectUrl(objectPath)))
                .header("Content-Type", normalizedMimeType)
                .header("x-upsert", "true")
                .post(uploadBody).build()
            http.newCall(upload).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                check(response.isSuccessful) { "بارگذاری فایل ناموفق بود (${response.code}). $raw" }
                uploaded = true
            }
            if (shouldCancel()) throw InterruptedIOException("بارگذاری به درخواست کاربر لغو شد.")

            val messagePayload = JSONObject()
                .put("conversation_id", conversationId)
                .put("sender_id", userId)
                .put("body", safeName)
                .put("message_type", effectiveMessageType)
                .put("client_message_id", clientMessageId)
                .put("metadata", JSONObject().put("bucket", "ziruli-media").put("path", objectPath)
                    .put("mime_type", normalizedMimeType).put("size", bytes.size))
                .toString()
            val messageRequest = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/messages?on_conflict=sender_id,client_message_id"))
                .header("Content-Type", "application/json")
                .header("Prefer", "resolution=ignore-duplicates,return=representation")
                .post(messagePayload.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
            val insertedId = http.newCall(messageRequest).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                check(response.isSuccessful) { "ثبت پیام فایل ناموفق بود (${response.code}). $raw" }
                JSONArray(raw).optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }
            }
            if (insertedId != null) {
                messageId = insertedId
                messageCreated = true
            } else {
                val lookupUrl = baseUrl.trimEnd('/') + "/rest/v1/messages?select=id&sender_id=eq.$userId&client_message_id=eq.$clientMessageId&limit=1"
                messageId = http.newCall(auth(Request.Builder().url(lookupUrl)).get().build()).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    check(response.isSuccessful) { "بازیابی پیام تکراری ناموفق بود (${response.code}). $raw" }
                    JSONArray(raw).optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }
                        ?: throw IllegalStateException("شناسه پیام فایل دریافت نشد.")
                }
            }

            val attachmentLookup = baseUrl.trimEnd('/') + "/rest/v1/message_attachments?select=id&message_id=eq.$messageId&limit=1"
            val attachmentExists = http.newCall(auth(Request.Builder().url(attachmentLookup)).get().build()).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                check(response.isSuccessful) { "بررسی مشخصات فایل ناموفق بود (${response.code}). $raw" }
                JSONArray(raw).length() > 0
            }
            if (!attachmentExists) {
                val attachmentPayload = JSONObject()
                    .put("message_id", messageId)
                    .put("uploaded_by", userId)
                    .put("bucket_id", "ziruli-media")
                    .put("object_path", objectPath)
                    .put("file_name", safeName)
                    .put("mime_type", normalizedMimeType)
                    .put("byte_size", bytes.size)
                    .toString()
                http.newCall(
                    auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/message_attachments"))
                        .header("Content-Type", "application/json")
                        .header("Prefer", "return=minimal")
                        .post(attachmentPayload.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
                ).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    check(response.isSuccessful) { "ثبت مشخصات فایل ناموفق بود (${response.code}). $raw" }
                }
            }
            messageId?.let { requestMessagePush(it) }
        } catch (error: Exception) {
            if (messageCreated) messageId?.let { id ->
                runCatching {
                    http.newCall(auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/messages?id=eq.$id")).delete().build())
                        .execute().use { }
                }
            }
            if (uploaded) runCatching {
                http.newCall(auth(Request.Builder().url(storageObjectUrl(objectPath))).delete().build())
                    .execute().use { }
            }
            throw error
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

    fun forwardMessage(messageId: String, targetConversationId: String, userId: String) {
        val sourceUrl = baseUrl.trimEnd('/') + "/rest/v1/messages?select=body,message_type,metadata&id=eq.$messageId&limit=1"
        val sourceRequest = auth(Request.Builder().url(sourceUrl)).get().build()
        val source = http.newCall(sourceRequest).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت پیام برای فوروارد ناموفق بود (${response.code}). $raw" }
            JSONArray(raw).optJSONObject(0) ?: throw IllegalStateException("پیام اصلی پیدا نشد.")
        }
        val metadata = JSONObject(source.optJSONObject("metadata")?.toString() ?: "{}")
        val originalPath = metadata.optString("path").takeIf { it.isNotBlank() && it != "null" }
        var forwardedPath: String? = null
        if (originalPath != null) {
            val bytes = downloadAttachmentBytes(originalPath)
            val originalName = originalPath.substringAfterLast('/').takeLast(100)
            val storedType = source.optString("message_type", "file").takeIf { it in setOf("image", "video", "voice", "audio") } ?: "file"
            val newPath = "$targetConversationId/$userId/$storedType/${System.currentTimeMillis()}_forward_$originalName"
            val mimeType = metadata.optString("mime_type", "application/octet-stream")
            val upload = auth(Request.Builder().url(storageObjectUrl(newPath)))
                .header("Content-Type", mimeType)
                .header("x-upsert", "false")
                .post(bytes.toRequestBody(mimeType.toMediaType()))
                .build()
            http.newCall(upload).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                check(response.isSuccessful) { "کپی رسانه برای فوروارد ناموفق بود (${response.code}). $raw" }
            }
            metadata.put("bucket", "ziruli-media").put("path", newPath).put("size", bytes.size)
            forwardedPath = newPath
        }
        val payload = JSONObject()
            .put("conversation_id", targetConversationId)
            .put("sender_id", userId)
            .put("body", source.optString("body"))
            .put("message_type", source.optString("message_type", "text"))
            .put("metadata", metadata)
            .put("forwarded_from_id", messageId)
        val request = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/messages"))
            .header("Content-Type", "application/json")
            .header("Prefer", "return=representation")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val forwardedMessageId = http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "فوروارد پیام ناموفق بود (${response.code}). $raw" }
            JSONArray(raw).optJSONObject(0)?.optString("id").orEmpty()
        }
        if (forwardedPath != null && forwardedMessageId.isNotBlank()) {
            val mimeType = metadata.optString("mime_type", "application/octet-stream")
            val attachment = JSONObject().put("message_id", forwardedMessageId).put("uploaded_by", userId)
                .put("bucket_id", "ziruli-media").put("object_path", forwardedPath)
                .put("file_name", forwardedPath.substringAfterLast('/')).put("mime_type", mimeType)
                .put("byte_size", metadata.optLong("size"))
            val attachmentRequest = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/message_attachments"))
                .header("Content-Type", "application/json")
                .header("Prefer", "return=minimal")
                .post(attachment.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            http.newCall(attachmentRequest).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                check(response.isSuccessful) { "ثبت پیوست فورواردشده ناموفق بود (${response.code}). $raw" }
            }
        }
        if (forwardedMessageId.isNotBlank()) requestMessagePush(forwardedMessageId)
    }
    fun sendLocationMessage(
        conversationId: String,
        userId: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float?
    ) {
        require(latitude in -90.0..90.0 && longitude in -180.0..180.0) { "مختصات موقعیت معتبر نیست." }
        val metadata = JSONObject()
            .put("latitude", latitude)
            .put("longitude", longitude)
        accuracyMeters?.takeIf { it > 0f }?.let { metadata.put("accuracy_meters", it.toDouble()) }
        val clientMessageId = UUID.randomUUID().toString()
        val payload = JSONObject()
            .put("conversation_id", conversationId)
            .put("sender_id", userId)
            .put("body", "موقعیت مکانی")
            .put("message_type", "location")
            .put("metadata", metadata)
            .put("client_message_id", clientMessageId)
            .toString()
        val request = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/messages?on_conflict=sender_id,client_message_id"))
            .header("Content-Type", "application/json")
            .header("Prefer", "resolution=ignore-duplicates,return=minimal")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ارسال موقعیت مکانی ناموفق بود (${response.code}). $raw" }
        }
        val idUrl = baseUrl.trimEnd('/') + "/rest/v1/messages?select=id&sender_id=eq.$userId&client_message_id=eq.$clientMessageId&limit=1"
        val messageId = runCatching {
            http.newCall(auth(Request.Builder().url(idUrl)).get().build()).execute().use { response ->
                if (!response.isSuccessful) null else JSONArray(response.body?.string().orEmpty()).optJSONObject(0)?.optString("id")
            }
        }.getOrNull()
        if (!messageId.isNullOrBlank()) requestMessagePush(messageId)
    }

    fun sendText(conversationId: String, userId: String, text: String, replyToId: String? = null, clientMessageId: String = UUID.randomUUID().toString()) {
        val payload = JSONObject().put("conversation_id", conversationId).put("sender_id", userId)
            .put("body", text).put("message_type", "text").put("metadata", JSONObject()).put("client_message_id", clientMessageId).apply { if (!replyToId.isNullOrBlank()) put("reply_to_id", replyToId) }.toString()
        val body = payload.toRequestBody("application/json; charset=utf-8".toMediaType())
        val req = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/messages?on_conflict=sender_id,client_message_id"))
            .header("Content-Type", "application/json").header("Prefer", "resolution=ignore-duplicates,return=minimal").post(body).build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ارسال پیام ناموفق بود (${response.code}). $raw" }
        }
        val idUrl = baseUrl.trimEnd('/') + "/rest/v1/messages?select=id&sender_id=eq.$userId&client_message_id=eq.$clientMessageId&limit=1"
        val messageId = runCatching {
            http.newCall(auth(Request.Builder().url(idUrl)).get().build()).execute().use { response ->
                if (!response.isSuccessful) null else JSONArray(response.body?.string().orEmpty()).optJSONObject(0)?.optString("id")
            }
        }.getOrNull()
        if (!messageId.isNullOrBlank()) requestMessagePush(messageId)
    }

    fun loadProfileCards(profileIds: List<String>): List<ZiruliProfile> {
        val ids = profileIds.distinct().filter { it.matches(Regex("[0-9a-fA-F-]{36}")) }
        if (ids.isEmpty()) return emptyList()
        val payload = JSONObject().put("p_profile_ids", JSONArray().apply { ids.forEach { put(it) } })
        val profileRequest = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/rpc/get_ziruli_profiles"))
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val visibleProfiles = http.newCall(profileRequest).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت اطلاعات پروفایل ناموفق بود (${response.code}). $raw" }
            val rows = JSONArray(raw)
            (0 until rows.length()).mapNotNull { index ->
                val row = rows.optJSONObject(index) ?: return@mapNotNull null
                val id = row.optString("id")
                if (id.isBlank()) return@mapNotNull null
                ZiruliProfile(
                    id = id,
                    handle = row.optString("handle"),
                    fullName = row.optString("full_name"),
                    avatarPath = row.optString("avatar_path").takeIf { it.isNotBlank() && it != "null" },
                    bio = row.optString("bio"),
                    publicCode = "",
                    displayName = row.optString("display_name")
                )
            }
        }.associateBy { it.id }

        // public_code is granted as a profile column to authenticated users; avatar_path
        // is deliberately obtained only from the privacy-filtered get_ziruli_profiles RPC.
        val encodedIds = ids.joinToString(",")
        val codeUrl = baseUrl.trimEnd('/') + "/rest/v1/profiles?select=id,public_code&id=in.($encodedIds)"
        val codeRequest = auth(Request.Builder().url(codeUrl)).get().build()
        val codes = http.newCall(codeRequest).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت شناسه عمومی پروفایل ناموفق بود (${response.code}). $raw" }
            val rows = JSONArray(raw)
            (0 until rows.length()).mapNotNull { index ->
                val row = rows.optJSONObject(index) ?: return@mapNotNull null
                val id = row.optString("id")
                val code = row.optString("public_code").takeIf { it.isNotBlank() && it != "null" } ?: ""
                id.takeIf { it.isNotBlank() }?.let { it to code }
            }.toMap()
        }
        return ids.mapNotNull { id -> visibleProfiles[id]?.copy(publicCode = codes[id].orEmpty()) }
    }

    fun loadProfileCard(profileId: String): ZiruliProfile? =
        loadProfileCards(listOf(profileId)).firstOrNull()

    fun loadConversationMembers(conversationId: String): List<ZiruliProfile> {
        data class MemberRow(
            val userId: String,
            val role: String,
            val bannedAt: String?,
            val adminPermissions: Map<String, Boolean>
        )
        val membersUrl = baseUrl.trimEnd('/') + "/rest/v1/conversation_members?select=user_id,role,banned_at,permissions&conversation_id=eq.$conversationId&order=joined_at.asc"
        val membersReq = auth(Request.Builder().url(membersUrl)).get().build()
        val members = http.newCall(membersReq).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت اعضای گفتگو ناموفق بود (${response.code}). $raw" }
            val rows = JSONArray(raw)
            (0 until rows.length()).mapNotNull { index ->
                rows.optJSONObject(index)?.let { row ->
                    val adminPermissions = mutableMapOf<String,Boolean>()
                    row.optJSONObject("permissions")?.let { permissionObject ->
                        val keys = permissionObject.keys()
                        while (keys.hasNext()) {
                            val key = keys.next()
                            adminPermissions[key] = permissionObject.optBoolean(key, false)
                        }
                    }
                    MemberRow(
                        userId = row.optString("user_id"),
                        role = row.optString("role", "member"),
                        bannedAt = row.optString("banned_at").takeIf { it.isNotBlank() && it != "null" },
                        adminPermissions = adminPermissions
                    )
                }
            }
        }
        if (members.isEmpty()) return emptyList()
        val restrictionsUrl = baseUrl.trimEnd('/') +
            "/rest/v1/member_restrictions?select=user_id,can_send_messages,can_send_media,can_send_files,can_send_links,can_send_images,can_send_videos,can_send_voice_messages,can_start_group_calls,can_join_group_calls,expires_at&conversation_id=eq.$conversationId"
        val restrictionsRequest = auth(Request.Builder().url(restrictionsUrl)).get().build()
        val restrictions = http.newCall(restrictionsRequest).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت مجوزهای اعضای گروه ناموفق بود (${response.code}). $raw" }
            val rows = JSONArray(raw)
            (0 until rows.length()).mapNotNull { index ->
                rows.optJSONObject(index)?.let { row ->
                    val expiry = row.optString("expires_at").takeIf { it.isNotBlank() && it != "null" }
                    val active = expiry == null || runCatching { Instant.parse(expiry).isAfter(Instant.now()) }.getOrDefault(false)
                    if (!active) null else row.optString("user_id") to row
                }
            }.toMap()
        }
        val profiles = loadProfileCards(members.map { it.userId }).associateBy { it.id }
        return members.mapNotNull { item ->
            val id = item.userId
            val restriction = restrictions[id]
            profiles[id]?.copy(
                role = item.role,
                bannedAt = item.bannedAt,
                canSendMessages = restriction?.optBoolean("can_send_messages", true) ?: true,
                canSendMedia = restriction?.optBoolean("can_send_media", true) ?: true,
                canSendFiles = restriction?.optBoolean("can_send_files", true) ?: true,
                canSendLinks = restriction?.optBoolean("can_send_links", true) ?: true,
                canSendImages = restriction?.optBoolean("can_send_images", true) ?: true,
                canSendVideos = restriction?.optBoolean("can_send_videos", true) ?: true,
                canSendVoiceMessages = restriction?.optBoolean("can_send_voice_messages", true) ?: true,
                canStartGroupCalls = restriction?.optBoolean("can_start_group_calls", true) ?: true,
                canJoinGroupCalls = restriction?.optBoolean("can_join_group_calls", true) ?: true,
                adminPermissions = item.adminPermissions
            )
        }
    }

    fun setConversationPreference(
        conversationId: String,
        userId: String,
        favorite: Boolean? = null,
        muted: Boolean? = null,
        hidden: Boolean? = null,
        theme: String? = null
    ) {
        val payload = JSONObject().put("conversation_id", conversationId).put("user_id", userId)
            .put("updated_at", nowIsoUtc())
        favorite?.let { payload.put("is_favorite", it) }
        muted?.let { payload.put("is_muted", it) }
        hidden?.let { payload.put("hidden_at", if (it) nowIsoUtc() else JSONObject.NULL) }
        theme?.let { payload.put("theme_key", theme) }
        val req = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/conversation_preferences?on_conflict=conversation_id,user_id"))
            .header("Content-Type", "application/json")
            .header("Prefer", "resolution=merge-duplicates,return=minimal")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ذخیره تنظیم گفت‌وگو ناموفق بود (${response.code}). $raw" }
        }
    }

    fun manageGroupMember(conversationId: String, targetUserId: String, action: String) {
        require(action in setOf("promote_admin", "demote_admin", "remove_member", "ban_member", "unban_member"))
        rpc("manage_ziruli_group_member", JSONObject().put("p_conversation_id", conversationId).put("p_target_user_id", targetUserId).put("p_action", action))
    }

    fun setAdminPermissions(
        conversationId: String,
        targetUserId: String,
        permissions: Map<String, Boolean>
    ) {
        val allowed = setOf(
            "change_group_name","change_group_photo","change_group_description",
            "add_members","remove_members","appoint_admin","restrict_members",
            "manage_group_permissions","start_group_calls","join_group_calls",
            "manage_call_participants"
        )
        require(permissions.keys.all { it in allowed }) { "مجوز مدیر شامل گزینه نامعتبر است." }
        val values = JSONObject().apply { permissions.forEach { (key,value) -> put(key,value) } }
        rpc(
            "set_ziruli_admin_permissions",
            JSONObject()
                .put("p_conversation_id", conversationId)
                .put("p_target_user_id", targetUserId)
                .put("p_permissions", values)
        )
    }

    fun loadBlockedUsers(userId: String): List<ZiruliProfile> {
        val url = baseUrl.trimEnd('/') + "/rest/v1/user_blocks?select=blocked_id&blocker_id=eq.$userId&order=created_at.desc"
        val request = auth(Request.Builder().url(url)).get().build()
        val ids = http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت فهرست کاربران مسدود ناموفق بود (${response.code}). $raw" }
            val rows = JSONArray(raw)
            (0 until rows.length()).mapNotNull { rows.optJSONObject(it)?.optString("blocked_id")?.takeIf { id -> id.isNotBlank() } }
        }
        if (ids.isEmpty()) return emptyList()
        val payload = JSONObject().put("p_profile_ids", JSONArray().apply { ids.forEach { put(it) } })
        val profileRequest = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/rpc/get_ziruli_profiles"))
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val profiles = http.newCall(profileRequest).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت مشخصات کاربران مسدود ناموفق بود (${response.code}). $raw" }
            val rows = JSONArray(raw)
            (0 until rows.length()).mapNotNull { index -> rows.optJSONObject(index)?.let { row -> ZiruliProfile(row.optString("id"), row.optString("handle"), row.optString("full_name"), row.optString("avatar_path").takeIf { it.isNotBlank() && it != "null" }, row.optString("bio")) } }
        }.associateBy { it.id }
        return ids.mapNotNull { profiles[it] }
    }
    fun setMemberRestrictions(
        conversationId: String,
        targetUserId: String,
        adminUserId: String,
        canSendMessages: Boolean,
        canSendMedia: Boolean,
        canSendFiles: Boolean,
        canSendLinks: Boolean,
        canSendImages: Boolean = true,
        canSendVideos: Boolean = true,
        canSendVoiceMessages: Boolean = true,
        canStartGroupCalls: Boolean = true,
        canJoinGroupCalls: Boolean = true
    ) {
        val payload = JSONObject()
            .put("conversation_id", conversationId)
            .put("user_id", targetUserId)
            .put("restricted_by", adminUserId)
            .put("can_send_messages", canSendMessages)
            .put("can_send_media", canSendMedia)
            .put("can_send_files", canSendFiles)
            .put("can_send_links", canSendLinks)
            .put("can_send_images", canSendImages)
            .put("can_send_videos", canSendVideos)
            .put("can_send_voice_messages", canSendVoiceMessages)
            .put("can_start_group_calls", canStartGroupCalls)
            .put("can_join_group_calls", canJoinGroupCalls)
        val req = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/member_restrictions?on_conflict=conversation_id,user_id"))
            .header("Content-Type", "application/json")
            .header("Prefer", "resolution=merge-duplicates,return=minimal")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ذخیره محدودیت عضو ناموفق بود (${response.code}). $raw" }
        }
    }
    fun leaveGroup(conversationId: String) {
        rpc("leave_group", JSONObject().put("p_conversation_id", conversationId))
    }

    fun blockUser(otherUserId: String, currentUserId: String) {
        val payload = JSONObject().put("blocker_id", currentUserId).put("blocked_id", otherUserId)
        val req = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/user_blocks"))
            .header("Content-Type", "application/json")
            .header("Prefer", "resolution=ignore-duplicates,return=minimal")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "مسدودکردن کاربر ناموفق بود (${response.code}). $raw" }
        }
    }

    private fun loadCurrentUserId(): String {
        val req = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/auth/v1/user")).get().build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "بررسی حساب فعلی ناموفق بود (${response.code}). $raw" }
            return JSONObject(raw).optString("id")
        }
    }

    fun loadHiddenConversationIds(userId: String): Set<String> {
        val url = baseUrl.trimEnd('/') + "/rest/v1/conversation_preferences?select=conversation_id&user_id=eq.$userId&hidden_at=not.is.null"
        val req = auth(Request.Builder().url(url)).get().build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت فهرست گفتگوها ناموفق بود (${response.code}). $raw" }
            val rows = JSONArray(raw)
            return (0 until rows.length()).mapNotNull { rows.optJSONObject(it)?.optString("conversation_id") }.toSet()
        }
    }


    fun loadFavoriteConversationIds(userId: String): Set<String> {
        val url = baseUrl.trimEnd('/') + "/rest/v1/conversation_preferences?select=conversation_id&user_id=eq.$userId&is_favorite=eq.true"
        val req = auth(Request.Builder().url(url)).get().build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت فهرست منتخب‌ها ناموفق بود (${response.code}). $raw" }
            val rows = JSONArray(raw)
            return (0 until rows.length()).mapNotNull { rows.optJSONObject(it)?.optString("conversation_id") }.toSet()
        }
    }

    fun loadConversationTheme(conversationId: String, userId: String): String {
        val url = baseUrl.trimEnd('/') + "/rest/v1/conversation_preferences?select=theme_key&conversation_id=eq.$conversationId&user_id=eq.$userId"
        val req = auth(Request.Builder().url(url)).get().build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "دریافت زمینه گفت‌وگو ناموفق بود (${response.code}). $raw" }
            val rows = JSONArray(raw)
            return if (rows.length() == 0) "default" else rows.optJSONObject(0)?.optString("theme_key", "default") ?: "default"
        }
    }

}
