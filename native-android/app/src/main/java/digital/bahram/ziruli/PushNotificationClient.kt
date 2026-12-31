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
        val root = baseUrl.trimEnd('/')
        val safeDevice = URLEncoder.encode(deviceId, "UTF-8")
        http.newCall(request("$root/rest/v1/ziruli_push_tokens?user_id=eq.$userId&device_id=eq.$safeDevice").delete().build())
            .execute().use { response ->
                val raw = response.body?.string().orEmpty()
                check(response.isSuccessful) { "پاک‌سازی توکن قدیمی اعلان ناموفق بود (${response.code}). $raw" }
            }
        val payload = JSONObject().put("token", token).put("user_id", userId)
            .put("platform", "android").put("device_id", deviceId).put("enabled", true).toString()
        val req = request("$root/rest/v1/ziruli_push_tokens?on_conflict=token")
            .header("Content-Type", "application/json")
            .header("Prefer", "resolution=merge-duplicates,return=minimal")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ثبت توکن اعلان ناموفق بود (${response.code}). $raw" }
        }
    }

    fun removeToken(token: String) {
        val safe = URLEncoder.encode(token, "UTF-8")
        val req = request(baseUrl.trimEnd('/') + "/rest/v1/ziruli_push_tokens?token=eq.$safe")
            .delete().build()
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "حذف توکن اعلان ناموفق بود (${response.code}). $raw" }
        }
    }
}
