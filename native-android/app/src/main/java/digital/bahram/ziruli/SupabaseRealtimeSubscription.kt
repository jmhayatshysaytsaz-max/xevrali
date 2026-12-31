package digital.bahram.ziruli

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class SupabaseRealtimeSubscription(
    baseUrl: String,
    private val publishableKey: String,
    private val accessToken: String,
    private val conversationId: String,
    private val onChange: () -> Unit
) {
    private val http = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).build()
    private val heartbeat = Executors.newSingleThreadScheduledExecutor()
    private val refs = AtomicInteger(1)
    private var socket: WebSocket? = null
    private val endpoint = baseUrl.trimEnd('/')
        .replaceFirst("https://", "wss://")
        .replaceFirst("http://", "ws://") +
        "/realtime/v1/websocket?apikey=" + URLEncoder.encode(publishableKey, "UTF-8") + "&vsn=1.0.0"

    fun connect() {
        val request = Request.Builder().url(endpoint).build()
        socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val join = JSONObject()
                    .put("topic", "realtime:public:messages")
                    .put("event", "phx_join")
                    .put("ref", refs.getAndIncrement().toString())
                    .put("payload", JSONObject()
                        .put("access_token", accessToken)
                        .put("config", JSONObject()
                            .put("broadcast", JSONObject().put("ack", false).put("self", false))
                            .put("presence", JSONObject().put("key", ""))
                            .put("postgres_changes", org.json.JSONArray().put(
                                JSONObject()
                                    .put("event", "*")
                                    .put("schema", "public")
                                    .put("table", "messages")
                                    .put("filter", "conversation_id=eq.$conversationId")
                            ))
                        )
                    )
                webSocket.send(join.toString())
                heartbeat.scheduleAtFixedRate({
                    val frame = JSONObject()
                        .put("topic", "phoenix")
                        .put("event", "heartbeat")
                        .put("payload", JSONObject())
                        .put("ref", refs.getAndIncrement().toString())
                    webSocket.send(frame.toString())
                }, 25, 25, TimeUnit.SECONDS)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val event = runCatching { JSONObject(text).optString("event") }.getOrDefault("")
                if (event == "postgres_changes" || event == "INSERT" || event == "UPDATE" || event == "DELETE") {
                    onChange()
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                onChange()
            }
        })
    }

    fun close() {
        heartbeat.shutdownNow()
        socket?.close(1000, "conversation closed")
        socket = null
        http.dispatcher.executorService.shutdown()
    }
}
