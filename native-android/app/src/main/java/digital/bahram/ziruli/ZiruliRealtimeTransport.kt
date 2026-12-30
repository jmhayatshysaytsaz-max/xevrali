package digital.bahram.ziruli

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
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
                            if (eventName.isNotBlank()) onEvent(eventName, eventPayload)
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
        return sendBroadcast("ziruli_message", JSONObject()
            .put("id", message.id).put("sender_id", message.senderId)
            .put("body", message.body).put("created_at", message.createdAt))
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
