package digital.bahram.ziruli

import android.content.Context
import android.net.Uri
import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom

class SupabaseAuthClient(context: Context) {
    private val appContext = context.applicationContext
    private val http = OkHttpClient()

    data class AuthResult(val accessToken: String, val refreshToken: String, val email: String, val userId: String)

    fun signIn(email: String, password: String): AuthResult =
        authenticate("token?grant_type=password", email, password)

    fun signUp(email: String, password: String): AuthResult {
        val json = requestAuth("signup", JSONObject().put("email", email.trim()).put("password", password))
        if (json.optString("access_token").isBlank()) {
            throw IllegalStateException(
                "از سرور نشست ورود دریافت نشد. اگر این ایمیل قبلاً با Google ثبت شده، «ادامه با Google» را بزن؛ ثبت‌نام دوباره حساب تازه‌ای نمی‌سازد. اگر ایمیل تازه است، تنظیم تأیید ایمیل سرور باید بررسی شود."
            )
        }
        return saveSession(json, email.trim())
    }

    fun createGoogleOAuthUrl(): String {
        val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
        require(baseUrl.startsWith("https://")) { "آدرس سرور زیورالی معتبر نیست." }

        val verifierBytes = ByteArray(64).also { SecureRandom().nextBytes(it) }
        val verifier = Base64.encodeToString(verifierBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val challengeBytes = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        val challenge = Base64.encodeToString(challengeBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

        appContext.getSharedPreferences("ziruli_session", Context.MODE_PRIVATE)
            .edit().putString("oauth_code_verifier", verifier).apply()

        return Uri.parse("$baseUrl/auth/v1/authorize").buildUpon()
            .appendQueryParameter("provider", "google")
            .appendQueryParameter("redirect_to", OAUTH_REDIRECT_URI)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "s256")
            .build().toString()
    }

    fun completeGoogleOAuth(callbackUrl: String): AuthResult {
        val uri = Uri.parse(callbackUrl)
        val providerError = uri.getQueryParameter("error_description")
            ?: uri.getQueryParameter("error")
        if (!providerError.isNullOrBlank()) {
            throw IllegalStateException("ورود گوگل کامل نشد: $providerError")
        }
        val code = uri.getQueryParameter("code")
            ?: throw IllegalStateException("کد بازگشت از گوگل دریافت نشد.")
        val prefs = appContext.getSharedPreferences("ziruli_session", Context.MODE_PRIVATE)
        val verifier = prefs.getString("oauth_code_verifier", null)
            ?: throw IllegalStateException("درخواست ورود منقضی شده است؛ دوباره ورود با گوگل را بزن.")
        val json = requestAuth(
            "token?grant_type=pkce",
            JSONObject().put("auth_code", code).put("code_verifier", verifier)
        )
        prefs.edit().remove("oauth_code_verifier").apply()
        val email = json.optJSONObject("user")?.optString("email").orEmpty()
        return saveSession(json, email)
    }

    fun signOut(accessToken: String) {
        val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
        val publishableKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY
        if (accessToken.isNotBlank() && baseUrl.startsWith("https://") && publishableKey.isNotBlank()) {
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

    /**
     * Restores the existing account. Temporary network/server failures must not
     * erase the locally stored session or make the user create another account.
     */
    fun restoreSession(): AuthResult? {
        val storedSession = readStoredSession()
        val prefs = appContext.getSharedPreferences("ziruli_session", Context.MODE_PRIVATE)
        if (prefs.getString("refresh_token", null).isNullOrBlank()) return storedSession
        return try {
            refreshSession()
        } catch (_: IOException) {
            // Keep the last known session and let the chat retry when connectivity returns.
            storedSession
        }
    }

    private fun readStoredSession(): AuthResult? {
        val prefs = appContext.getSharedPreferences("ziruli_session", Context.MODE_PRIVATE)
        val access = prefs.getString("access_token", null).orEmpty()
        val userId = prefs.getString("user_id", null).orEmpty()
        if (access.isBlank() || userId.isBlank()) return null
        return AuthResult(access, prefs.getString("refresh_token", null).orEmpty(),
            prefs.getString("email", null).orEmpty(), userId)
    }

    fun refreshSession(): AuthResult? {
        val prefs = appContext.getSharedPreferences("ziruli_session", Context.MODE_PRIVATE)
        val refreshToken = prefs.getString("refresh_token", null) ?: return null
        val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
        val publishableKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY
        if (!baseUrl.startsWith("https://") || publishableKey.isBlank()) {
            throw IOException("تنظیمات اتصال به سرور در دسترس نیست؛ نشست قبلی حفظ شد.")
        }
        val request = Request.Builder()
            .url("$baseUrl/auth/v1/token?grant_type=refresh_token")
            .header("apikey", publishableKey)
            .header("Authorization", "Bearer $publishableKey")
            .post(JSONObject().put("refresh_token", refreshToken).toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val errorText = raw.lowercase()
                val invalidRefreshToken = response.code in 400..401 && listOf(
                    "invalid_grant", "invalid refresh token", "refresh token not found",
                    "refresh_token_not_found", "refresh token is invalid"
                ).any { errorText.contains(it) }
                if (invalidRefreshToken) {
                    prefs.edit().clear().apply()
                    return null
                }
                throw IOException("فعلاً اتصال به سرور برقرار نشد (${response.code}). نشست قبلی حفظ شد.")
            }
            val json = try { JSONObject(raw) } catch (error: Exception) {
                throw IOException("پاسخ سرور قابل خواندن نبود؛ نشست قبلی حفظ شد.", error)
            }
            val access = json.optString("access_token")
            val newRefresh = json.optString("refresh_token")
            val userId = json.optJSONObject("user")?.optString("id")?.takeIf { it.isNotBlank() }
                ?: prefs.getString("user_id", "").orEmpty()
            val email = json.optJSONObject("user")?.optString("email")?.takeIf { it.isNotBlank() }
                ?: prefs.getString("email", "").orEmpty()
            if (access.isBlank() || userId.isBlank()) {
                throw IOException("سرور نشست تازه‌ای برنگرداند؛ نشست قبلی حفظ شد.")
            }
            prefs.edit().putString("access_token", access).putString("refresh_token", newRefresh)
                .putString("user_id", userId).putString("email", email).apply()
            return AuthResult(access, newRefresh, email, userId)
        }
    }
    private fun authenticate(path: String, email: String, password: String): AuthResult {
        val json = requestAuth(path, JSONObject().put("email", email.trim()).put("password", password))
        if (json.optString("access_token").isBlank()) {
            throw IllegalStateException("ورود نشست معتبری برنگرداند. ایمیل یا رمز را بررسی کن.")
        }
        return saveSession(json, email.trim())
    }

    private fun saveSession(json: JSONObject, email: String): AuthResult {
        val access = json.optString("access_token")
        val refresh = json.optString("refresh_token")
        val userId = json.optJSONObject("user")?.optString("id").orEmpty()
        if (access.isBlank() || userId.isBlank()) throw IllegalStateException("سرور نشست ورود معتبری برنگرداند.")
        appContext.getSharedPreferences("ziruli_session", Context.MODE_PRIVATE).edit()
            .putString("access_token", access).putString("refresh_token", refresh)
            .putString("email", email).putString("user_id", userId).apply()
        return AuthResult(access, refresh, email, userId)
    }

    private fun requestAuth(path: String, payload: JSONObject): JSONObject {
        val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
        val publishableKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY
        require(baseUrl.startsWith("https://") && publishableKey.isNotBlank()) {
            "تنظیمات اتصال به سرور هنوز در نسخهٔ آزمایشی وارد نشده است."
        }
        val request = Request.Builder().url("$baseUrl/auth/v1/$path")
            .header("apikey", publishableKey).header("Authorization", "Bearer $publishableKey")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching {
                    val error = JSONObject(raw)
                    error.optString("msg").ifBlank { error.optString("message").ifBlank { error.optString("error_description") } }
                }.getOrNull().orEmpty()
                throw IllegalStateException(message.ifBlank { "درخواست ناموفق بود (${response.code})." })
            }
            return if (raw.isBlank()) JSONObject() else JSONObject(raw)
        }
    }

    companion object {
        const val OAUTH_REDIRECT_URI = "digital.bahram.ziruli://login-callback"
    }
}
