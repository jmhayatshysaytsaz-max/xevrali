package digital.bahram.ziruli

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class SupabaseAuthClient(context: Context) {
    private val appContext = context.applicationContext
    private val http = OkHttpClient()

    data class AuthResult(val accessToken: String, val refreshToken: String, val email: String, val userId: String)

    fun signIn(email: String, password: String): AuthResult =
        authenticate("token?grant_type=password", email, password)

    fun signUp(email: String, password: String): AuthResult =
        authenticate("signup", email, password)

    fun signOut(accessToken: String) {
        val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
        val publishableKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY
        if (!accessToken.isBlank() && baseUrl.startsWith("https://") && publishableKey.isNotBlank()) {
            val request = Request.Builder()
                .url("$baseUrl/auth/v1/logout")
                .header("apikey", publishableKey)
                .header("Authorization", "Bearer $accessToken")
                .post("{}".toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            http.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "خروج از حساب ناموفق بود (${response.code})." }
            }
        }
        appContext.getSharedPreferences("ziruli_session", Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun refreshSession(): AuthResult? {
        val prefs = appContext.getSharedPreferences("ziruli_session", Context.MODE_PRIVATE)
        val refreshToken = prefs.getString("refresh_token", null) ?: return null
        val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
        val publishableKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY
        if (!baseUrl.startsWith("https://") || publishableKey.isBlank()) return null
        val payload = JSONObject().put("refresh_token", refreshToken).toString()
        val request = Request.Builder()
            .url("$baseUrl/auth/v1/token?grant_type=refresh_token")
            .header("apikey", publishableKey)
            .header("Authorization", "Bearer $publishableKey")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                prefs.edit().clear().apply()
                return null
            }
            val json = JSONObject(raw)
            val access = json.optString("access_token")
            val newRefresh = json.optString("refresh_token")
            val userId = json.optJSONObject("user")?.optString("id")
                ?.takeIf { it.isNotBlank() } ?: prefs.getString("user_id", "").orEmpty()
            val email = json.optJSONObject("user")?.optString("email")
                ?.takeIf { it.isNotBlank() } ?: prefs.getString("email", "").orEmpty()
            if (access.isBlank() || userId.isBlank()) return null
            prefs.edit().putString("access_token", access)
                .putString("refresh_token", newRefresh.ifBlank { refreshToken })
                .putString("user_id", userId).putString("email", email).apply()
            return AuthResult(access, newRefresh, email, userId)
        }
    }

    private fun authenticate(path: String, email: String, password: String): AuthResult {
        val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
        val publishableKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY
        require(baseUrl.startsWith("https://") && publishableKey.isNotBlank()) {
            "تنظیمات اتصال به سرور هنوز در نسخهٔ آزمایشی وارد نشده است."
        }
        val payload = JSONObject().put("email", email.trim()).put("password", password).toString()
        val body = payload.toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder()
            .url("$baseUrl/auth/v1/$path")
            .header("apikey", publishableKey)
            .header("Authorization", "Bearer $publishableKey")
            .post(body)
            .build()

        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching {
                    val json = JSONObject(raw)
                    json.optString("msg").ifBlank {
                        json.optString("message").ifBlank { json.optString("error_description") }
                    }
                }.getOrNull().orEmpty()
                throw IllegalStateException(message.ifBlank { "ورود ناموفق بود (${response.code})." })
            }
            val json = JSONObject(raw)
            val access = json.optString("access_token")
            val refresh = json.optString("refresh_token")
            val userId = json.optJSONObject("user")?.optString("id").orEmpty()
            if (access.isBlank()) {
                throw IllegalStateException("حساب ساخته شد؛ اما هنوز نشست ورود دریافت نشده است. ایمیل را تأیید کن و سپس وارد شو.")
            }
            appContext.getSharedPreferences("ziruli_session", Context.MODE_PRIVATE)
                .edit()
                .putString("access_token", access)
                .putString("refresh_token", refresh)
                .putString("email", email.trim())
                .putString("user_id", userId)
                .apply()
            return AuthResult(access, refresh, email.trim(), userId)
        }
    }
}
