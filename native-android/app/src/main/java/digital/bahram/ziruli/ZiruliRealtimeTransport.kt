package digital.bahram.ziruli

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import android.util.Base64
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Private Supabase Broadcast transport. Messages are sent without persistence/replay. */
class ZiruliRealtimeTransport(
    private val baseUrl: String,
    private val publishableKey: String,
    private val accessToken: String,
    private val conversationId: String,
    private val mediaDirectory: File,
    private val onConnectionChanged: (Boolean) -> Unit,
    private val onEvent: (String, JSONObject) -> Unit
) {
    private val topic = "realtime:conversation:$conversationId"
    private val joinRef = "1"
    private val refs = AtomicLong(1)
    private val http = OkHttpClient.Builder().pingInterval(25, TimeUnit.SECONDS).build()
    private val heartbeat: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
    @Volatile private var socket: WebSocket? = null
    @Volatile var isConnected: Boolean = false
        private set
    @Volatile var isConnecting: Boolean = false
        private set
    @Volatile private var heartbeatStarted = false
    private data class IncomingAttachment(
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

    fun connect() {
        if (socket != null || isConnected || isConnecting) return
        isConnecting = true
        val wsBase = baseUrl.trimEnd('/').replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
        val url = "$wsBase/realtime/v1/websocket?apikey=${URLEncoder.encode(publishableKey, "UTF-8")}&vsn=1.0.0"
        socket = http.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                socket = webSocket
                val config = JSONObject()
                    .put("broadcast", JSONObject().put("ack", false).put("self", false))
                    .put("presence", JSONObject().put("enabled", false).put("key", ""))
                    .put("postgres_changes", JSONArray())
                    .put("private", true)
                val join = JSONObject()
                    .put("topic", topic).put("event", "phx_join")
                    .put("payload", JSONObject().put("config", config).put("access_token", accessToken))
                    .put("ref", joinRef).put("join_ref", joinRef)
                webSocket.send(join.toString())
                if (!heartbeatStarted) {
                    heartbeatStarted = true
                    heartbeat.scheduleAtFixedRate({
                        if (isConnected) {
                            socket?.send(JSONObject().put("topic", "phoenix").put("event", "heartbeat")
                                .put("payload", JSONObject()).put("ref", refs.incrementAndGet().toString()).toString())
                        }
                    }, 25, 25, TimeUnit.SECONDS)
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val root = JSONObject(text)
                    when (root.optString("event")) {
                        "phx_reply" -> {
                            if (root.optString("ref") == joinRef) {
                                val ok = root.optJSONObject("payload")?.optString("status") == "ok"
                                isConnected = ok
                                isConnecting = false
                                onConnectionChanged(ok)
                                if (!ok) {
                                    if (socket === webSocket) socket = null
                                    webSocket.close(4003, "private channel authorization failed")
                                }
                            }
                        }
                        "phx_error", "phx_close" -> {
                            isConnected = false
                            isConnecting = false
                            onConnectionChanged(false)
                            if (socket === webSocket) socket = null
                            webSocket.close(4003, "realtime channel closed")
                        }
                        "broadcast" -> {
                            val payload = root.optJSONObject("payload") ?: return
                            val eventName = payload.optString("event")
                            val eventPayload = payload.optJSONObject("payload") ?: JSONObject()
                            when (eventName) {
                                "ziruli_attachment_start" -> beginIncomingAttachment(eventPayload)
                                "ziruli_attachment_chunk" -> appendIncomingAttachmentChunk(eventPayload)
                                "ziruli_attachment_end" -> finishIncomingAttachment(eventPayload)
                                else -> if (eventName.isNotBlank()) onEvent(eventName, eventPayload)
                            }
                        }
                    }
                } catch (_: Exception) { }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                isConnected = false
                isConnecting = false
                onConnectionChanged(false)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (socket === webSocket) socket = null
                isConnected = false
                isConnecting = false
                onConnectionChanged(false)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (socket === webSocket) socket = null
                isConnected = false
                isConnecting = false
                onConnectionChanged(false)
            }
        })
    }

    fun sendMessage(message: ZiruliMessage): Boolean {
        if (!isConnected) return false
        val path = message.attachmentPath
        return if (path.isNullOrBlank()) {
            sendBroadcast("ziruli_message", JSONObject()
                .put("id", message.id).put("sender_id", message.senderId)
                .put("body", message.body).put("created_at", message.createdAt))
        } else {
            sendAttachment(message)
        }
    }

    private fun sendAttachment(message: ZiruliMessage): Boolean {
        val file = File(message.attachmentPath ?: return false)
        if (!file.isFile || file.length() <= 0L || file.length() > 20L * 1024L * 1024L) return false
        val chunkSize = 96 * 1024
        val chunkCount = ((file.length() + chunkSize - 1) / chunkSize).toInt()
        val mimeType = message.attachmentMimeType ?: "application/octet-stream"
        if (!sendBroadcast("ziruli_attachment_start", JSONObject()
                .put("message_id", message.id)
                .put("sender_id", message.senderId)
                .put("file_name", message.body)
                .put("mime_type", mimeType)
                .put("created_at", message.createdAt)
                .put("byte_size", file.length())
                .put("chunk_count", chunkCount))) return false

        return try {
            FileInputStream(file).use { input ->
                val buffer = ByteArray(chunkSize)
                var index = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    val encoded = Base64.encodeToString(buffer.copyOf(count), Base64.NO_WRAP)
                    val sent = sendBroadcast("ziruli_attachment_chunk", JSONObject()
                        .put("message_id", message.id).put("index", index).put("data", encoded))
                    if (!sent) return false
                    index++
                    Thread.sleep(25)
                }
            }
            sendBroadcast("ziruli_attachment_end", JSONObject().put("message_id", message.id))
        } catch (_: Exception) {
            false
        }
    }

    private fun beginIncomingAttachment(payload: JSONObject) {
        val id = payload.optString("message_id")
        val expectedBytes = payload.optLong("byte_size", -1L)
        val chunks = payload.optInt("chunk_count", -1)
        if (id.isBlank() || expectedBytes <= 0L || expectedBytes > 20L * 1024L * 1024L ||
            chunks <= 0 || chunks > 256 || !id.matches(Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) ||
            payload.optString("sender_id").isBlank() || incomingAttachments.size >= 5) return
        mediaDirectory.mkdirs()
        val part = File(mediaDirectory, "$id.part")
        part.delete()
        incomingAttachments[id] = IncomingAttachment(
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
        if (payload.optInt("index", -1) != incoming.nextChunk) {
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
        if (incoming.receivedBytes != incoming.expectedBytes || incoming.nextChunk != incoming.expectedChunks) {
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
            .put("id", id).put("sender_id", incoming.senderId)
            .put("body", incoming.fileName).put("created_at", incoming.createdAt)
            .put("attachment_path", completed.absolutePath)
            .put("attachment_mime_type", incoming.mimeType))
    }

    fun sendDeliveryAck(messageId: String, receiverId: String): Boolean {
        if (!isConnected) return false
        return sendBroadcast("ziruli_delivery_ack", JSONObject()
            .put("message_id", messageId).put("receiver_id", receiverId))
    }

    private fun sendBroadcast(eventName: String, payload: JSONObject): Boolean {
        val frame = JSONObject()
            .put("topic", topic).put("event", "broadcast")
            .put("payload", JSONObject().put("type", "broadcast").put("event", eventName).put("payload", payload))
            .put("ref", refs.incrementAndGet().toString()).put("join_ref", joinRef)
        return socket?.send(frame.toString()) == true
    }

    fun disconnect() {
        isConnected = false
        isConnecting = false
        onConnectionChanged(false)
        val leave = JSONObject().put("topic", topic).put("event", "phx_leave")
            .put("payload", JSONObject()).put("ref", refs.incrementAndGet().toString()).put("join_ref", joinRef)
        socket?.send(leave.toString())
        socket?.close(1000, "conversation closed")
        socket = null
    }

    fun close() {
        disconnect()
        heartbeat.shutdownNow()
        http.dispatcher.executorService.shutdown()
    }
}
