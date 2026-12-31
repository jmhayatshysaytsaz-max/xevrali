package digital.bahram.ziruli

import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** One authenticated WebSocket subscribes to all of this user's private conversation channels. */
class ZiruliRealtimeTransport(
    private val baseUrl: String,
    private val publishableKey: String,
    private val accessToken: String,
    private val userId: String,
    private val mediaDirectory: File,
    private val onConnectionChanged: (Boolean) -> Unit,
    private val onEvent: (String, JSONObject) -> Unit
) {
    private val refs = AtomicLong(1)
    private val http = OkHttpClient.Builder().pingInterval(25, TimeUnit.SECONDS).build()
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
    private val pendingConversationIds = ConcurrentHashMap.newKeySet<String>()
    private val joinedTopics = ConcurrentHashMap.newKeySet<String>()
    private val topicJoinRefs = ConcurrentHashMap<String, String>()
    private val refTopics = ConcurrentHashMap<String, String>()
    @Volatile private var socket: WebSocket? = null
    @Volatile var isConnected: Boolean = false
        private set
    @Volatile var isConnecting: Boolean = false
        private set
    @Volatile private var schedulerStarted = false
    private var heartbeatTicks = 0

    private data class IncomingAttachment(
        val conversationId: String,
        val senderId: String,
        val fileName: String,
        val mimeType: String,
        val createdAt: String,
        val expectedBytes: Long,
        val expectedChunks: Int,
        val partFile: File,
        var nextChunk: Int = 0,
        var receivedBytes: Long = 0
    )
    private val incomingAttachments = ConcurrentHashMap<String, IncomingAttachment>()

    private fun topic(conversationId: String) = "realtime:conversation:$conversationId"

    fun subscribeToConversations(conversationIds: List<String>) {
        conversationIds.filter { it.isNotBlank() }.forEach { pendingConversationIds.add(it) }
        if (isConnected) joinPendingChannels()
    }

    fun connect() {
        if (socket != null || isConnected || isConnecting) return
        isConnecting = true
        val wsBase = baseUrl.trimEnd('/').replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
        val url = "$wsBase/realtime/v1/websocket?apikey=${URLEncoder.encode(publishableKey, "UTF-8")}&vsn=1.0.0"
        socket = http.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                socket = webSocket
                isConnecting = false
                isConnected = true
                onConnectionChanged(true)
                joinPendingChannels()
                if (!schedulerStarted) {
                    schedulerStarted = true
                    scheduler.scheduleAtFixedRate({
                        if (isConnected) {
                            joinPendingChannels()
                            heartbeatTicks++
                            if (heartbeatTicks % 5 == 0) {
                                socket?.send(JSONObject().put("topic", "phoenix").put("event", "heartbeat")
                                    .put("payload", JSONObject()).put("ref", refs.incrementAndGet().toString()).toString())
                            }
                        }
                    }, 5, 5, TimeUnit.SECONDS)
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val root = JSONObject(text)
                    when (root.optString("event")) {
                        "phx_reply" -> {
                            val ref = root.optString("ref")
                            val joinedTopic = refTopics.remove(ref)
                            if (joinedTopic != null) {
                                val ok = root.optJSONObject("payload")?.optString("status") == "ok"
                                if (ok) joinedTopics.add(joinedTopic)
                                else {
                                    joinedTopics.remove(joinedTopic)
                                    topicJoinRefs.remove(joinedTopic)
                                }
                            }
                        }
                        "phx_error", "phx_close" -> {
                            val failedTopic = root.optString("topic")
                            joinedTopics.remove(failedTopic)
                            topicJoinRefs.remove(failedTopic)
                            refTopics.entries.removeIf { it.value == failedTopic }
                        }
                        "broadcast" -> {
                            val payload = root.optJSONObject("payload") ?: return
                            val eventName = payload.optString("event")
                            val eventPayload = payload.optJSONObject("payload") ?: JSONObject()
                            val channelConversationId = root.optString("topic")
                                .removePrefix("realtime:conversation:")
                            if (eventName.isNotBlank() &&
                                channelConversationId.isNotBlank() &&
                                eventPayload.optString("conversation_id") == channelConversationId) {
                                handleBroadcast(eventName, eventPayload)
                            }
                        }
                    }
                } catch (_: Exception) { }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                isConnected = false
                onConnectionChanged(false)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (socket === webSocket) socket = null
                isConnected = false
                joinedTopics.clear()
                topicJoinRefs.clear()
                refTopics.clear()
                onConnectionChanged(false)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (socket === webSocket) socket = null
                isConnected = false
                isConnecting = false
                joinedTopics.clear()
                topicJoinRefs.clear()
                refTopics.clear()
                onConnectionChanged(false)
            }
        })
    }

    private fun joinPendingChannels() {
        if (!isConnected) return
        pendingConversationIds.forEach { conversationId ->
            val channelTopic = topic(conversationId)
            if (joinedTopics.contains(channelTopic) || topicJoinRefs.containsKey(channelTopic)) return@forEach
            val ref = refs.incrementAndGet().toString()
            topicJoinRefs[channelTopic] = ref
            refTopics[ref] = channelTopic
            val config = JSONObject()
                .put("broadcast", JSONObject().put("ack", false).put("self", false))
                .put("presence", JSONObject().put("enabled", false).put("key", userId))
                .put("postgres_changes", JSONArray())
                .put("private", true)
            val join = JSONObject().put("topic", channelTopic).put("event", "phx_join")
                .put("payload", JSONObject().put("config", config).put("access_token", accessToken))
                .put("ref", ref).put("join_ref", ref)
            if (socket?.send(join.toString()) != true) {
                topicJoinRefs.remove(channelTopic)
                refTopics.remove(ref)
            }
        }
    }

    private fun handleBroadcast(eventName: String, payload: JSONObject) {
        when (eventName) {
            "ziruli_attachment_start" -> beginIncomingAttachment(payload)
            "ziruli_attachment_chunk" -> appendIncomingAttachmentChunk(payload)
            "ziruli_attachment_end" -> finishIncomingAttachment(payload)
            else -> onEvent(eventName, payload)
        }
    }

    fun sendMessage(message: ZiruliMessage, conversationId: String): Boolean {
        val channelTopic = topic(conversationId)
        if (!isConnected || !joinedTopics.contains(channelTopic)) return false
        val path = message.attachmentPath
        return if (path.isNullOrBlank()) {
            sendBroadcast(channelTopic, "ziruli_message", JSONObject()
                .put("conversation_id", conversationId)
                .put("id", message.id).put("sender_id", message.senderId)
                .put("body", message.body).put("created_at", message.createdAt))
        } else {
            sendAttachment(message, conversationId, channelTopic)
        }
    }

    fun sendDeliveryAck(messageId: String, conversationId: String, receiverId: String): Boolean {
        val channelTopic = topic(conversationId)
        if (!isConnected || !joinedTopics.contains(channelTopic)) return false
        return sendBroadcast(channelTopic, "ziruli_delivery_ack", JSONObject()
            .put("conversation_id", conversationId)
            .put("message_id", messageId).put("receiver_id", receiverId))
    }

    /** Relays ephemeral call signaling only inside an authenticated private conversation channel. */
    fun sendCallSignal(conversationId: String, eventName: String, payload: JSONObject): Boolean {
        val allowedEvents = setOf(
            "ziruli_call_offer", "ziruli_call_answer", "ziruli_call_ice",
            "ziruli_call_end", "ziruli_call_reject", "ziruli_call_busy"
        )
        if (eventName !in allowedEvents) return false
        val channelTopic = topic(conversationId)
        if (!isConnected || !joinedTopics.contains(channelTopic)) return false
        val safePayload = JSONObject(payload.toString()).put("conversation_id", conversationId)
        return sendBroadcast(channelTopic, eventName, safePayload)
    }

    private fun sendAttachment(message: ZiruliMessage, conversationId: String, channelTopic: String): Boolean {
        val file = File(message.attachmentPath ?: return false)
        if (!file.isFile || file.length() <= 0L || file.length() > 20L * 1024L * 1024L) return false
        val chunkSize = 96 * 1024
        val chunkCount = ((file.length() + chunkSize - 1) / chunkSize).toInt()
        val mimeType = message.attachmentMimeType ?: "application/octet-stream"
        if (!sendBroadcast(channelTopic, "ziruli_attachment_start", JSONObject()
                .put("conversation_id", conversationId)
                .put("message_id", message.id).put("sender_id", message.senderId)
                .put("file_name", message.body).put("mime_type", mimeType)
                .put("created_at", message.createdAt).put("byte_size", file.length())
                .put("chunk_count", chunkCount))) return false

        return try {
            FileInputStream(file).use { input ->
                val buffer = ByteArray(chunkSize)
                var index = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    val encoded = Base64.encodeToString(buffer.copyOf(count), Base64.NO_WRAP)
                    val sent = sendBroadcast(channelTopic, "ziruli_attachment_chunk", JSONObject()
                        .put("conversation_id", conversationId)
                        .put("message_id", message.id).put("sender_id", message.senderId)
                        .put("index", index).put("data", encoded))
                    if (!sent) return false
                    index++
                    Thread.sleep(25)
                }
            }
            sendBroadcast(channelTopic, "ziruli_attachment_end", JSONObject()
                .put("conversation_id", conversationId)
                .put("message_id", message.id).put("sender_id", message.senderId))
        } catch (_: Exception) {
            false
        }
    }

    private fun beginIncomingAttachment(payload: JSONObject) {
        val id = payload.optString("message_id")
        val conversationId = payload.optString("conversation_id")
        val expectedBytes = payload.optLong("byte_size", -1L)
        val chunks = payload.optInt("chunk_count", -1)
        if (id.isBlank() || conversationId.isBlank() || expectedBytes <= 0L ||
            expectedBytes > 20L * 1024L * 1024L || chunks <= 0 || chunks > 256 ||
            !id.matches(Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) ||
            payload.optString("sender_id").isBlank() || incomingAttachments.size >= 5) return
        mediaDirectory.mkdirs()
        val part = File(mediaDirectory, "$id.part")
        part.delete()
        incomingAttachments[id] = IncomingAttachment(
            conversationId = conversationId,
            senderId = payload.optString("sender_id"),
            fileName = payload.optString("file_name").take(120),
            mimeType = payload.optString("mime_type").ifBlank { "application/octet-stream" },
            createdAt = payload.optString("created_at"),
            expectedBytes = expectedBytes,
            expectedChunks = chunks,
            partFile = part
        )
    }

    private fun appendIncomingAttachmentChunk(payload: JSONObject) {
        val id = payload.optString("message_id")
        val incoming = incomingAttachments[id] ?: return
        if (payload.optString("conversation_id") != incoming.conversationId ||
            payload.optInt("index", -1) != incoming.nextChunk) {
            incoming.partFile.delete()
            incomingAttachments.remove(id)
            return
        }
        try {
            val bytes = Base64.decode(payload.getString("data"), Base64.NO_WRAP)
            if (incoming.receivedBytes + bytes.size > incoming.expectedBytes) throw IllegalStateException("oversize")
            FileOutputStream(incoming.partFile, true).use { it.write(bytes) }
            incoming.receivedBytes += bytes.size
            incoming.nextChunk++
        } catch (_: Exception) {
            incoming.partFile.delete()
            incomingAttachments.remove(id)
        }
    }

    private fun finishIncomingAttachment(payload: JSONObject) {
        val id = payload.optString("message_id")
        val incoming = incomingAttachments.remove(id) ?: return
        if (payload.optString("conversation_id") != incoming.conversationId ||
            incoming.receivedBytes != incoming.expectedBytes || incoming.nextChunk != incoming.expectedChunks) {
            incoming.partFile.delete()
            return
        }
        val completed = File(mediaDirectory, "$id.media")
        completed.delete()
        if (!incoming.partFile.renameTo(completed)) {
            incoming.partFile.delete()
            return
        }
        onEvent("ziruli_attachment_received", JSONObject()
            .put("conversation_id", incoming.conversationId)
            .put("id", id).put("sender_id", incoming.senderId)
            .put("body", incoming.fileName).put("created_at", incoming.createdAt)
            .put("attachment_path", completed.absolutePath)
            .put("attachment_mime_type", incoming.mimeType))
    }

    private fun sendBroadcast(channelTopic: String, eventName: String, payload: JSONObject): Boolean {
        val joinRef = topicJoinRefs[channelTopic] ?: return false
        val frame = JSONObject().put("topic", channelTopic).put("event", "broadcast")
            .put("payload", JSONObject().put("type", "broadcast").put("event", eventName).put("payload", payload))
            .put("ref", refs.incrementAndGet().toString()).put("join_ref", joinRef)
        return socket?.send(frame.toString()) == true
    }

    fun disconnect() {
        isConnected = false
        isConnecting = false
        onConnectionChanged(false)
        val active = socket
        joinedTopics.forEach { channelTopic ->
            val leave = JSONObject().put("topic", channelTopic).put("event", "phx_leave")
                .put("payload", JSONObject()).put("ref", refs.incrementAndGet().toString())
                .put("join_ref", topicJoinRefs[channelTopic] ?: "")
            active?.send(leave.toString())
        }
        active?.close(1000, "offline")
        socket = null
        joinedTopics.clear()
        topicJoinRefs.clear()
        refTopics.clear()
    }

    fun close() {
        disconnect()
        scheduler.shutdownNow()
        http.dispatcher.executorService.shutdown()
    }
}
