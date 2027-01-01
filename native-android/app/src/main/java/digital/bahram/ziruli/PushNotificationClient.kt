package digital.bahram.ziruli

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class PushNotificationClient(
    private val baseUrl: String,
    private val publishableKey: String,
    private val accessToken: String
) {
    private val http = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    private fun request(url: String) = Request.Builder().url(url)
        .header("apikey", publishableKey)
        .header("Authorization", "Bearer $accessToken")
        .header("Accept", "application/json")

    fun registerToken(userId: String, token: String, deviceId: String) {
        require(token.isNotBlank())
        val root=baseUrl.trimEnd('/')
        val safeDevice=URLEncoder.encode(deviceId,"UTF-8")
        val oldUrl="$root/rest/v1/gconnect_devices?user_id=eq.$userId&device_name=eq.$safeDevice"
        http.newCall(request(oldUrl).delete().build()).execute().use{r->
            val raw=r.body?.string().orEmpty();check(r.isSuccessful){"پاک‌سازی توکن قدیمی ناموفق بود (${r.code}). $raw"}
        }
        val payload=JSONObject().put("user_id",userId).put("device_name",deviceId.take(100))
            .put("platform","android").put("push_token",token).put("last_active_at",java.time.Instant.now().toString())
        val req=request("$root/rest/v1/gconnect_devices")
            .header("Content-Type","application/json").header("Prefer","return=minimal")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(req).execute().use{r->val raw=r.body?.string().orEmpty();check(r.isSuccessful){"ثبت توکن اعلان ناموفق بود (${r.code}). $raw"}}
    }

    fun sendMessageNotification(messageId: String) = sendNotification(JSONObject().put("message_id", messageId))

    fun sendCallNotification(callId: String) = sendNotification(JSONObject().put("call_id", callId))

    private fun sendNotification(payload: JSONObject) {
        val req = request(baseUrl.trimEnd('/') + "/functions/v1/gconnect-send-push")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ارسال اعلان ناموفق بود (${response.code}). $raw" }
        }
    }

    fun removeToken(token: String) {
        val safe=URLEncoder.encode(token,"UTF-8")
        val req=request(baseUrl.trimEnd('/')+"/rest/v1/gconnect_devices?push_token=eq.$safe").delete().build()
        http.newCall(req).execute().use{r->val raw=r.body?.string().orEmpty();check(r.isSuccessful){"حذف توکن اعلان ناموفق بود (${r.code}). $raw"}}
    }
}
