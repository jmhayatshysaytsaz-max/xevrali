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
        require(userId.isNotBlank()) { "حساب کاربری برای ثبت اعلان مشخص نیست." }
        require(token.length in 20..4096) { "توکن اعلان معتبر نیست." }
        require(deviceId.isNotBlank()) { "شناسهٔ دستگاه مشخص نیست." }
        val payload = JSONObject()
            .put("target_user_id", userId)
            .put("target_device_name", deviceId.take(100))
            .put("target_platform", "android")
            .put("target_push_token", token)
        val req = request(baseUrl.trimEnd('/') + "/rest/v1/rpc/gconnect_register_device_token")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ثبت امن توکن اعلان ناموفق بود (${response.code}). $raw" }
        }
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
