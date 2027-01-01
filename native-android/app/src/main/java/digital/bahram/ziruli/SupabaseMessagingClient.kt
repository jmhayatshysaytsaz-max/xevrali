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
import java.util.UUID
import kotlin.concurrent.thread

data class ZiruliConversation(val id: String, val title: String, val kind: String, val description: String = "", val avatarPath: String? = null)
data class ZiruliMessage(val id: String, val senderId: String, val body: String, val createdAt: String, val attachmentPath: String? = null, val editedAt: String? = null, val deletedAt: String? = null, val attachmentMimeType: String? = null, val messageType: String = "text", val replyToId: String? = null, val forwardedFromId: String? = null, val deliveredByOthers: Boolean = false, val readByOthers: Boolean = false, val reactionSummary: String = "", val deliveredCount: Int = 0, val readCount: Int = 0, val recipientCount: Int = 0)
data class ZiruliProfile(val id: String, val handle: String, val fullName: String, val avatarPath: String?, val bio: String, val role: String = "member", val bannedAt: String? = null)
data class ZiruliSearchResult(val kind: String, val title: String, val detail: String, val conversationId: String, val messageId: String? = null, val profileId: String? = null)

class SupabaseMessagingClient(private val baseUrl: String, private val publishableKey: String, private val accessToken: String) {
    private val http = OkHttpClient()
    private fun auth(request: Request.Builder) = request.header("apikey", publishableKey).header("Authorization", "Bearer $accessToken")
    private fun nowIsoUtc(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())



    fun loadConversations(userId: String): List<ZiruliConversation> {
        val raw = rpc("gconnect_list_inbox", JSONObject())
        val rows = JSONArray(raw)
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = row.optString("conversation_id")
            if (id.isBlank() || id == "null") return@mapNotNull null
            ZiruliConversation(id, row.optString("title").ifBlank { "گفتگوی خصوصی" },
                row.optString("kind"), row.optString("description"),
                row.optString("avatar_path").takeIf { it.isNotBlank() && it != "null" })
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

    /** Searches profiles, visible conversations, messages and attachment names through an authenticated RPC. */
    fun searchAccount(userId: String, query: String): List<ZiruliSearchResult> {
        val term = query.trim()
        if (term.length < 2) return emptyList()
        val rows = JSONArray(rpc("gconnect_search_account", JSONObject().put("search_term", term)))
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val kind = row.optString("result_kind")
            val title = row.optString("title")
            val detail = row.optString("detail")
            val conversationId = row.optString("conversation_id").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
            val messageId = row.optString("message_id").takeIf { it.isNotBlank() && it != "null" }
            val profileId = row.optString("profile_id").takeIf { it.isNotBlank() && it != "null" }
            if (title.isBlank()) return@mapNotNull null
            ZiruliSearchResult(kind, title, detail, conversationId, messageId, profileId)
        }
    }

    fun loadMessages(conversationId:String,limit:Int=100):List<ZiruliMessage> {
        val safeLimit=limit.coerceIn(1,500)
        val url=baseUrl.trimEnd('/')+"/rest/v1/gconnect_messages?select=id,sender_id,body,created_at,edited_at,deleted_at,reply_to_id,forwarded_from_id,message_type&conversation_id=eq.$conversationId&order=created_at.asc&limit=$safeLimit"
        val rows=http.newCall(auth(Request.Builder().url(url)).get().build()).execute().use{r->
            val raw=r.body?.string().orEmpty();check(r.isSuccessful){"دریافت پیام‌ها ناموفق بود (${r.code}). $raw"};JSONArray(raw)
        }
        val ids=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)?.optString("id")?.takeIf{v->v.isNotBlank()}}
        if(ids.isEmpty()) return emptyList()
        val inIds=ids.joinToString(",")
        val attachmentUrl=baseUrl.trimEnd('/')+"/rest/v1/gconnect_attachments?select=message_id,storage_path,mime_type&message_id=in.($inIds)"
        val attachments=http.newCall(auth(Request.Builder().url(attachmentUrl)).get().build()).execute().use{r->
            val raw=r.body?.string().orEmpty();check(r.isSuccessful){"دریافت پیوست‌ها ناموفق بود (${r.code}). $raw"}
            val a=JSONArray(raw);(0 until a.length()).mapNotNull{i->a.optJSONObject(i)?.let{it.optString("message_id") to (it.optString("storage_path") to it.optString("mime_type"))}}.toMap()
        }
        val receiptUrl=baseUrl.trimEnd('/')+"/rest/v1/gconnect_message_receipts?select=message_id,user_id,delivered_at,read_at&message_id=in.($inIds)"
        val receipts=http.newCall(auth(Request.Builder().url(receiptUrl)).get().build()).execute().use{r->
            val raw=r.body?.string().orEmpty();check(r.isSuccessful){"دریافت وضعیت پیام‌ها ناموفق بود (${r.code}). $raw"}
            val a=JSONArray(raw)
            (0 until a.length()).mapNotNull{i->a.optJSONObject(i)?.let{row->
                row.optString("message_id") to Triple(row.optString("user_id"),
                    row.optString("delivered_at").let{v->v.isNotBlank()&&v!="null"},
                    row.optString("read_at").let{v->v.isNotBlank()&&v!="null"})
            }}.groupBy({it.first},{it.second})
        }
        val activeMemberIds=loadConversationMembers(conversationId).filter{it.bannedAt==null}.map{it.id}.toSet()
        val reactionUrl=baseUrl.trimEnd('/')+"/rest/v1/gconnect_message_reactions?select=message_id,emoji&message_id=in.($inIds)"
        val reactionSummary=http.newCall(auth(Request.Builder().url(reactionUrl)).get().build()).execute().use{r->
            val raw=r.body?.string().orEmpty();check(r.isSuccessful){"دریافت واکنش‌ها ناموفق بود (${r.code}). $raw"}
            val a=JSONArray(raw)
            (0 until a.length()).mapNotNull{i->a.optJSONObject(i)?.let{it.optString("message_id") to it.optString("emoji")}}
                .groupBy({it.first},{it.second})
                .mapValues { (_, emojis) -> emojis.groupingBy { it }.eachCount().entries
                    .sortedByDescending { it.value }.joinToString(" · ") { "${it.key} ${it.value}" } }
        }
        val currentUserId=loadCurrentUserId()
        return (0 until rows.length()).mapNotNull{i->rows.optJSONObject(i)?.let{row->
            val id=row.optString("id");val sender=row.optString("sender_id");val att=attachments[id]
            val status=receipts[id].orEmpty().filter{it.first!=sender}
            val deliveredCount=status.count{it.second}
            val readCount=status.count{it.third}
            val recipientCount=if(sender==currentUserId) activeMemberIds.count{it!=sender} else 0
            ZiruliMessage(id,sender,row.optString("body"),row.optString("created_at"),
                attachmentPath=att?.first,editedAt=row.optString("edited_at").takeIf{it.isNotBlank()&&it!="null"},
                deletedAt=row.optString("deleted_at").takeIf{it.isNotBlank()&&it!="null"},
                attachmentMimeType=att?.second,messageType=row.optString("message_type","text"),
                replyToId=row.optString("reply_to_id").takeIf{it.isNotBlank()&&it!="null"},
                forwardedFromId=row.optString("forwarded_from_id").takeIf{it.isNotBlank()&&it!="null"},
                deliveredByOthers=sender==currentUserId&&deliveredCount>0,
                readByOthers=sender==currentUserId&&readCount>0,
                reactionSummary=reactionSummary[id].orEmpty(),
                deliveredCount=deliveredCount,readCount=readCount,recipientCount=recipientCount)
        }}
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
        val raw = rpc("gconnect_ensure_profile", JSONObject().put("requested_name", ""))
        val rows = JSONArray(raw)
        val code = rows.optJSONObject(0)?.optString("public_id").orEmpty()
        check(code.matches(Regex("[0-9]{8}"))) { "شناسهٔ ۸ رقمی از سرور دریافت نشد." }
        return code
    }

    fun createDirectConversationByPublicCode(publicCode: String): String {
        val code = publicCode.trim()
        require(code.matches(Regex("[0-9]{8}"))) { "شناسه کاربر باید دقیقاً ۸ رقم باشد." }
        return rpc("gconnect_open_direct", JSONObject().put("target_public_id", code))
    }

    fun createDirectConversation(otherUserId:String):String {
        val url=baseUrl.trimEnd('/')+"/rest/v1/gconnect_profiles?select=public_id&id=eq.$otherUserId&limit=1"
        val row=http.newCall(auth(Request.Builder().url(url)).get().build()).execute().use{r->
            val raw=r.body?.string().orEmpty();check(r.isSuccessful){"یافتن حساب مقصد ناموفق بود (${r.code}). $raw"};JSONArray(raw).optJSONObject(0)?:throw IllegalArgumentException("کاربر پیدا نشد.")
        }
        return createDirectConversationByPublicCode(row.optString("public_id"))
    }

    fun createGroupConversation(title:String):String {
        require(title.trim().isNotEmpty()){"نام گروه را وارد کن."}
        return rpc("gconnect_create_group",JSONObject().put("group_title",title.trim()).put("group_description",""))
    }

    fun createChannelConversation(title: String, description: String = ""): String {
        require(title.trim().length in 1..80) { "نام کانال باید بین ۱ تا ۸۰ نویسه باشد." }
        require(description.length <= 500) { "توضیحات کانال حداکثر ۵۰۰ نویسه است." }
        return rpc("gconnect_create_channel", JSONObject()
            .put("channel_title", title.trim())
            .put("channel_description", description.trim()))
    }

    fun updateGroupDetails(conversationId: String, title: String, description: String) {
        require(title.trim().length in 2..80) { "نام گروه باید بین ۲ تا ۸۰ نویسه باشد." }
        require(description.length <= 500) { "توضیحات گروه حداکثر ۵۰۰ نویسه است." }
        val payload = JSONObject().put("title", title.trim()).put("description", description.trim()).put("updated_at", nowIsoUtc())
        val request = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/gconnect_conversations?id=eq.$conversationId"))
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .patch(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ویرایش اطلاعات گروه ناموفق بود (${response.code}). $raw" }
        }
    }

    fun updateGroupAvatar(conversationId: String, userId: String, mimeType: String, bytes: ByteArray) {
        require(mimeType in setOf("image/jpeg", "image/png", "image/webp")) { "تصویر گروه باید JPG، PNG یا WebP باشد." }
        require(bytes.isNotEmpty() && bytes.size <= 5 * 1024 * 1024) { "حجم تصویر گروه باید حداکثر ۵ مگابایت باشد." }
        val extension = when (mimeType) { "image/png" -> "png"; "image/webp" -> "webp"; else -> "jpg" }
        val objectPath = "$conversationId/$userId/group_avatar_${System.currentTimeMillis()}.$extension"
        val upload = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/storage/v1/object/gconnect-media/$objectPath"))
            .header("Content-Type", mimeType)
            .header("x-upsert", "false")
            .post(bytes.toRequestBody(mimeType.toMediaType()))
            .build()
        http.newCall(upload).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "بارگذاری تصویر گروه ناموفق بود (${response.code}). $raw" }
        }
        val payload = JSONObject().put("avatar_path", objectPath).put("updated_at", nowIsoUtc())
        val update = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/rest/v1/gconnect_conversations?id=eq.$conversationId"))
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .patch(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(update).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ثبت تصویر گروه ناموفق بود (${response.code}). $raw" }
        }
    }

    fun createConversationInvite(conversationId: String, validHours: Int = 168): String =
        rpc("gconnect_create_conversation_invite", JSONObject()
            .put("target_conversation", conversationId)
            .put("valid_hours", validHours.coerceIn(1, 720)))

    fun revokeConversationInvites(conversationId: String) {
        rpc("gconnect_revoke_conversation_invites", JSONObject().put("target_conversation", conversationId))
    }
    fun joinConversationByInvite(code: String): String =
        rpc("gconnect_join_conversation_by_invite", JSONObject().put("invite_code", code.trim()))

    fun updatePresence(userId:String,online:Boolean) {
        val payload=JSONObject().put("presence",if(online)"online" else "offline")
        if(!online) payload.put("last_seen_at",nowIsoUtc())
        val req=auth(Request.Builder().url(baseUrl.trimEnd('/')+"/rest/v1/gconnect_profiles?id=eq.$userId")
            .header("Content-Type","application/json").header("Prefer","return=minimal")
            .patch(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))).build()
        http.newCall(req).execute().use{r->val raw=r.body?.string().orEmpty();check(r.isSuccessful){"به‌روزرسانی وضعیت آنلاین ناموفق بود (${r.code}). $raw"}}
    }

    fun markMessagesDelivered(messages: List<ZiruliMessage>, userId: String) {
        recordMessageReceipts(messages, userId, markRead = false)
    }

    fun markMessagesRead(messages: List<ZiruliMessage>, userId: String) {
        recordMessageReceipts(messages, userId, markRead = true)
    }

    private fun recordMessageReceipts(messages: List<ZiruliMessage>, userId: String, markRead: Boolean) {
        val incoming=messages.filter { it.senderId!=userId && it.deletedAt==null }
        if(incoming.isEmpty()) return
        val ids=JSONArray()
        incoming.forEach { ids.put(it.id) }
        rpc("gconnect_record_message_receipts", JSONObject()
            .put("target_message_ids", ids)
            .put("mark_read", markRead))
    }

    fun createSignedAttachmentUrl(objectPath: String): String {
        val payload = JSONObject().put("expiresIn", 3600).toString()
        val req = auth(Request.Builder().url(baseUrl.trimEnd('/') + "/storage/v1/object/sign/gconnect-media/$objectPath"))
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

    fun downloadAttachmentBytes(objectPath: String): ByteArray {
        val signedUrl = createSignedAttachmentUrl(objectPath)
        val request = Request.Builder().url(signedUrl).get().build()
        http.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "دریافت فایل ناموفق بود (${response.code})." }
            return response.body?.bytes() ?: throw IllegalStateException("فایل خالی یا در دسترس نیست.")
        }
    }
    fun sendAttachment(conversationId:String,userId:String,fileName:String,mimeType:String,bytes:ByteArray,messageType:String="file",clientMessageId:String=UUID.randomUUID().toString()): String {
        require(bytes.isNotEmpty()){"فایل خالی است."}; require(bytes.size<=20*1024*1024){"حداکثر حجم فایل ۲۰ مگابایت است."}
        val allowed=setOf("image/jpeg","image/png","image/webp","image/gif","video/mp4","video/webm","audio/mpeg","audio/mp4","audio/ogg","audio/webm","application/pdf","text/plain","application/zip","application/octet-stream")
        require(mimeType in allowed){"این نوع فایل پشتیبانی نمی‌شود: $mimeType"}
        require(messageType in setOf("file","image","video","audio","voice")){"نوع پیوست معتبر نیست."}
        val safeName=fileName.replace(Regex("[^A-Za-z0-9._-]"),"_").take(100).ifBlank{"attachment"}
        val objectPath="$conversationId/$userId/${clientMessageId}_$safeName"
        val upload=auth(Request.Builder().url(baseUrl.trimEnd('/')+"/storage/v1/object/gconnect-media/$objectPath")
            .header("Content-Type",mimeType).header("x-upsert","true").post(bytes.toRequestBody(mimeType.toMediaType()))).build()
        http.newCall(upload).execute().use{r->val raw=r.body?.string().orEmpty();check(r.isSuccessful){"بارگذاری فایل ناموفق بود (${r.code}). $raw"}}
        return try {
            val messageId = rpc("gconnect_register_attachment",JSONObject().put("target_conversation",conversationId)
                .put("display_file_name",safeName).put("object_path",objectPath).put("file_mime_type",mimeType)
                .put("file_byte_size",bytes.size).put("attachment_type",messageType).put("request_nonce",clientMessageId))
            notifyMessageSent(messageId)
            messageId
        } catch(e:Exception) {
            runCatching { http.newCall(auth(Request.Builder().url(baseUrl.trimEnd('/')+"/storage/v1/object/gconnect-media/$objectPath").delete()).build()).execute().use{} }
            throw e
        }
    }

    fun toggleReaction(messageId: String, userId: String, reaction: String = "❤️") {
        require(reaction in setOf("❤️", "👍", "😂", "😮", "😢", "🙏")) { "واکنش انتخاب‌شده معتبر نیست." }
        rpc("gconnect_toggle_message_reaction", JSONObject()
            .put("target_message", messageId)
            .put("target_emoji", reaction))
    }

    fun editMessage(messageId: String, newText: String) {
        require(newText.isNotBlank()){"متن پیام نمی‌تواند خالی باشد."}
        val req=auth(Request.Builder().url(baseUrl.trimEnd('/')+"/rest/v1/gconnect_messages?id=eq.$messageId")).header("Content-Type","application/json").header("Prefer","return=minimal").patch(JSONObject().put("body",newText.trim()).put("edited_at",nowIsoUtc()).toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(req).execute().use { r->val raw=r.body?.string().orEmpty();check(r.isSuccessful){"ویرایش پیام ناموفق بود (${r.code}). $raw"}}
    }

    fun deleteMessage(messageId: String) {
        val req=auth(Request.Builder().url(baseUrl.trimEnd('/')+"/rest/v1/gconnect_messages?id=eq.$messageId")).header("Content-Type","application/json").header("Prefer","return=minimal").patch(JSONObject().put("deleted_at",nowIsoUtc()).put("body","این پیام حذف شده است").toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(req).execute().use { r->val raw=r.body?.string().orEmpty();check(r.isSuccessful){"حذف پیام ناموفق بود (${r.code}). $raw"}}
    }

    fun forwardMessage(message: ZiruliMessage,targetConversationId:String,userId:String): String {
        val sourcePath = message.attachmentPath
        if (!sourcePath.isNullOrBlank() && message.deletedAt == null) {
            val mime = message.attachmentMimeType?.takeIf { it.isNotBlank() }
                ?: "application/octet-stream"
            val bytes = downloadAttachmentBytes(sourcePath)
            require(bytes.isNotEmpty()) { "فایل اصلی خالی یا در دسترس نیست." }
            require(bytes.size <= 20 * 1024 * 1024) { "حجم فایل برای فوروارد بیشتر از ۲۰ مگابایت است." }

            val requestNonce = UUID.randomUUID().toString()
            val safeName = message.body.replace(Regex("[^A-Za-z0-9._-]"), "_")
                .take(100).ifBlank { "gconnect-forwarded-file" }
            val destinationPath = "$targetConversationId/$userId/${requestNonce}_$safeName"
            val upload = auth(Request.Builder()
                .url(baseUrl.trimEnd('/') + "/storage/v1/object/gconnect-media/$destinationPath")
                .header("Content-Type", mime)
                .header("x-upsert", "false")
                .post(bytes.toRequestBody(mime.toMediaType())))
                .build()
            http.newCall(upload).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                check(response.isSuccessful) { "بارگذاری نسخهٔ فورواردشده ناموفق بود (${response.code}). $raw" }
            }

            return try {
                val forwardedId = rpc("gconnect_register_forwarded_attachment", JSONObject()
                    .put("source_message", message.id)
                    .put("target_conversation", targetConversationId)
                    .put("request_nonce", requestNonce)
                    .put("object_path", destinationPath)
                    .put("display_file_name", safeName))
                notifyMessageSent(forwardedId)
                forwardedId
            } catch (error: Exception) {
                runCatching {
                    http.newCall(auth(Request.Builder()
                        .url(baseUrl.trimEnd('/') + "/storage/v1/object/gconnect-media/$destinationPath")
                        .delete()).build()).execute().use { }
                }
                throw error
            }
        }

        val forwardedId = rpc("gconnect_forward_text",JSONObject().put("source_message",message.id)
            .put("target_conversation",targetConversationId).put("request_nonce",UUID.randomUUID().toString()))
        notifyMessageSent(forwardedId)
        return forwardedId
    }
    fun sendText(conversationId: String, userId: String, text: String, replyToId: String? = null, clientMessageId: String = UUID.randomUUID().toString()): String {
        require(text.isNotBlank()) { "متن پیام خالی است." }
        val messageId = rpc("gconnect_send_text", JSONObject()
            .put("target_conversation", conversationId)
            .put("message_text", text)
            .put("request_nonce", clientMessageId)
            .put("reply_message", replyToId ?: JSONObject.NULL))
        notifyMessageSent(messageId)
        return messageId
    }

    private fun notifyMessageSent(messageId: String) {
        if (messageId.isBlank()) return
        thread(name = "GConnectMessagePush", isDaemon = true) {
            runCatching {
                PushNotificationClient(baseUrl, publishableKey, accessToken).sendMessageNotification(messageId)
            }
        }
    }

    fun loadConversationMembers(conversationId:String):List<ZiruliProfile> {
        val rows=JSONArray(rpc("gconnect_get_conversation_profiles",JSONObject().put("target_conversation",conversationId)))
        return (0 until rows.length()).mapNotNull { index ->
            val row=rows.optJSONObject(index) ?: return@mapNotNull null
            val id=row.optString("user_id")
            if(id.isBlank()||id=="null") return@mapNotNull null
            val username=row.optString("username")
            val avatar=row.optString("avatar_path").takeIf{it.isNotBlank()&&it!="null"}
            val banned=row.optString("banned_at").takeIf{it.isNotBlank()&&it!="null"}
            ZiruliProfile(id,username,row.optString("display_name"),avatar,row.optString("about"),
                row.optString("role","member"),banned)
        }
    }

    fun setConversationPreference(conversationId: String,userId: String,favorite: Boolean?=null,muted: Boolean?=null,hidden: Boolean?=null,theme: String?=null) {
        val payload=JSONObject().put("conversation_id",conversationId).put("user_id",userId).put("updated_at",nowIsoUtc())
        favorite?.let{payload.put("is_favorite",it)}; muted?.let{payload.put("is_muted",it)}
        hidden?.let{payload.put("hidden_at",if(it) nowIsoUtc() else JSONObject.NULL)}; theme?.let{payload.put("theme_key",it)}
        val req=auth(Request.Builder().url(baseUrl.trimEnd('/')+"/rest/v1/gconnect_conversation_preferences?on_conflict=conversation_id,user_id"))
            .header("Content-Type","application/json").header("Prefer","resolution=merge-duplicates,return=minimal")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(req).execute().use{r->val raw=r.body?.string().orEmpty();check(r.isSuccessful){"ذخیره تنظیم گفت‌وگو ناموفق بود (${r.code}). $raw"}}
    }

    fun manageGroupMember(conversationId:String,targetUserId:String,action:String) {
        require(action in setOf("promote_admin","demote_admin","remove_member","ban_member","unban_member"))
        rpc("gconnect_manage_group_member",JSONObject().put("target_conversation",conversationId).put("target_user",targetUserId).put("action_key",action))
    }

    fun loadBlockedUsers(userId:String):List<ZiruliProfile> {
        val url=baseUrl.trimEnd('/')+"/rest/v1/gconnect_blocked_users?select=blocked_id&owner_id=eq.$userId&order=created_at.desc"
        val ids=http.newCall(auth(Request.Builder().url(url)).get().build()).execute().use{r->
            val raw=r.body?.string().orEmpty();check(r.isSuccessful){"دریافت فهرست مسدودها ناموفق بود (${r.code}). $raw"}
            val rows=JSONArray(raw);(0 until rows.length()).mapNotNull{rows.optJSONObject(it)?.optString("blocked_id")?.takeIf{v->v.isNotBlank()}}
        }
        if(ids.isEmpty()) return emptyList()
        val joined=ids.joinToString(",")
        val purl=baseUrl.trimEnd('/')+"/rest/v1/gconnect_profiles?select=id,username,display_name,about&id=in.($joined)"
        val profiles=http.newCall(auth(Request.Builder().url(purl)).get().build()).execute().use{r->
            val raw=r.body?.string().orEmpty();check(r.isSuccessful){"دریافت مشخصات کاربران مسدود ناموفق بود (${r.code}). $raw"}
            val rows=JSONArray(raw);(0 until rows.length()).mapNotNull{i->rows.optJSONObject(i)?.let{row->ZiruliProfile(row.optString("id"),row.optString("username"),row.optString("display_name"),row.optString("avatar_path").takeIf{it.isNotBlank()&&it!="null"},row.optString("about"))}}.associateBy{it.id}
        }
        return ids.mapNotNull{profiles[it]}
    }
    fun setMemberRestrictions(conversationId:String,targetUserId:String,adminUserId:String,canSendMessages:Boolean,canSendMedia:Boolean,canSendFiles:Boolean,canSendLinks:Boolean) {
        val payload=JSONObject().put("conversation_id",conversationId).put("user_id",targetUserId).put("restricted_by",adminUserId)
            .put("can_send_messages",canSendMessages).put("can_send_media",canSendMedia).put("can_send_files",canSendFiles).put("can_send_links",canSendLinks).put("updated_at",nowIsoUtc())
        val req=auth(Request.Builder().url(baseUrl.trimEnd('/')+"/rest/v1/gconnect_member_restrictions?on_conflict=conversation_id,user_id"))
            .header("Content-Type","application/json").header("Prefer","resolution=merge-duplicates,return=minimal")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(req).execute().use{r->val raw=r.body?.string().orEmpty();check(r.isSuccessful){"ذخیره محدودیت عضو ناموفق بود (${r.code}). $raw"}}
    }
    fun leaveGroup(conversationId:String) {
        rpc("gconnect_leave_group",JSONObject().put("target_conversation",conversationId))
    }

    fun blockUser(otherUserId:String,currentUserId:String) {
        val payload=JSONObject().put("owner_id",currentUserId).put("blocked_id",otherUserId)
        val req=auth(Request.Builder().url(baseUrl.trimEnd('/')+"/rest/v1/gconnect_blocked_users"))
            .header("Content-Type","application/json").header("Prefer","resolution=ignore-duplicates,return=minimal")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(req).execute().use{r->val raw=r.body?.string().orEmpty();check(r.isSuccessful){"مسدودکردن کاربر ناموفق بود (${r.code}). $raw"}}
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
        val url=baseUrl.trimEnd('/')+"/rest/v1/gconnect_conversation_preferences?select=conversation_id&user_id=eq.$userId&hidden_at=not.is.null"
        val req=auth(Request.Builder().url(url)).get().build()
        return http.newCall(req).execute().use{r->val raw=r.body?.string().orEmpty();check(r.isSuccessful){"دریافت فهرست گفتگوها ناموفق بود (${r.code}). $raw"};val rows=JSONArray(raw);(0 until rows.length()).mapNotNull{rows.optJSONObject(it)?.optString("conversation_id")}.toSet()}
    }


    fun loadFavoriteConversationIds(userId: String): Set<String> {
        val url=baseUrl.trimEnd('/')+"/rest/v1/gconnect_conversation_preferences?select=conversation_id&user_id=eq.$userId&is_favorite=eq.true"
        val req=auth(Request.Builder().url(url)).get().build()
        return http.newCall(req).execute().use{r->val raw=r.body?.string().orEmpty();check(r.isSuccessful){"دریافت فهرست منتخب‌ها ناموفق بود (${r.code}). $raw"};val rows=JSONArray(raw);(0 until rows.length()).mapNotNull{rows.optJSONObject(it)?.optString("conversation_id")}.toSet()}
    }

    fun loadConversationTheme(conversationId: String,userId: String): String {
        val url=baseUrl.trimEnd('/')+"/rest/v1/gconnect_conversation_preferences?select=theme_key&conversation_id=eq.$conversationId&user_id=eq.$userId"
        val req=auth(Request.Builder().url(url)).get().build()
        return http.newCall(req).execute().use{r->val raw=r.body?.string().orEmpty();check(r.isSuccessful){"دریافت زمینه گفت‌وگو ناموفق بود (${r.code}). $raw"};val rows=JSONArray(raw);if(rows.length()==0)"default" else rows.optJSONObject(0)?.optString("theme_key","default")?:"default"}
    }

}
