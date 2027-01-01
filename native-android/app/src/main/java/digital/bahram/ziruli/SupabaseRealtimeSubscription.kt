package digital.bahram.ziruli

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class SupabaseRealtimeSubscription(
    baseUrl: String,
    private val publishableKey: String,
    private val accessToken: String,
    private val conversationId: String,
    private val onChange: () -> Unit
) {
    private val http = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).build()
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private val refs = AtomicInteger(1)
    private val closed = AtomicBoolean(false)
    private val retryCount = AtomicInteger(0)
    private val currentSocket = AtomicReference<WebSocket?>(null)
    private val heartbeatTask = AtomicReference<ScheduledFuture<*>?>(null)
    private val endpoint = baseUrl.trimEnd('/')
        .replaceFirst("https://", "wss://")
        .replaceFirst("http://", "ws://") +
        "/realtime/v1/websocket?apikey=" + URLEncoder.encode(publishableKey, "UTF-8") + "&vsn=1.0.0"

    fun connect() {
        if (!closed.get()) openSocket()
    }

    private fun openSocket() {
        if (closed.get()) return
        val request = Request.Builder().url(endpoint).build()
        val created = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (closed.get()) {
                    webSocket.close(1000, "conversation closed")
                    return
                }
                currentSocket.set(webSocket)
                retryCount.set(0)
                val join = JSONObject()
                    .put("topic", "realtime:public:gconnect_messages")
                    .put("event", "phx_join")
                    .put("ref", refs.getAndIncrement().toString())
                    .put("payload", JSONObject()
                        .put("access_token", accessToken)
                        .put("config", JSONObject()
                            .put("broadcast", JSONObject().put("ack", false).put("self", false))
                            .put("presence", JSONObject().put("key", ""))
                            .put("postgres_changes", org.json.JSONArray()
                                .put(JSONObject()
                                    .put("event", "*")
                                    .put("schema", "public")
                                    .put("table", "gconnect_messages")
                                    .put("filter", "conversation_id=eq.$conversationId"))
                                // RLS limits receipt events to the current user and senders
                                // of their messages; this refreshes delivered/read ticks live.
                                .put(JSONObject()
                                    .put("event", "*")
                                    .put("schema", "public")
                                    .put("table", "gconnect_message_receipts"))
                                .put(JSONObject()
                                    .put("event", "*")
                                    .put("schema", "public")
                                    .put("table", "gconnect_message_reactions"))
                            )
                        )
                    )
                webSocket.send(join.toString())
                heartbeatTask.getAndSet(scheduler.scheduleAtFixedRate({
                    if (!closed.get()) {
                        val frame = JSONObject()
                            .put("topic", "phoenix")
                            .put("event", "heartbeat")
                            .put("payload", JSONObject())
                            .put("ref", refs.getAndIncrement().toString())
                        currentSocket.get()?.send(frame.toString())
                    }
                }, 25, 25, TimeUnit.SECONDS))?.cancel(true)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val event = runCatching { JSONObject(text).optString("event") }.getOrDefault("")
                if (event == "postgres_changes" || event == "INSERT" || event == "UPDATE" || event == "DELETE") {
                    onChange()
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                onChange()
                scheduleReconnect(webSocket)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                scheduleReconnect(webSocket)
            }
        })
        currentSocket.set(created)
    }

    private fun scheduleReconnect(failedSocket: WebSocket) {
        if (closed.get()) return
        currentSocket.compareAndSet(failedSocket, null)
        heartbeatTask.getAndSet(null)?.cancel(true)
        val attempt = retryCount.incrementAndGet().coerceAtMost(5)
        val waitSeconds = (1L shl (attempt - 1)).coerceAtMost(30L)
        scheduler.schedule({
            if (!closed.get() && currentSocket.get() == null) openSocket()
        }, waitSeconds, TimeUnit.SECONDS)
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        heartbeatTask.getAndSet(null)?.cancel(true)
        currentSocket.getAndSet(null)?.close(1000, "conversation closed")
        scheduler.shutdownNow()
        http.dispatcher.executorService.shutdown()
    }
}
