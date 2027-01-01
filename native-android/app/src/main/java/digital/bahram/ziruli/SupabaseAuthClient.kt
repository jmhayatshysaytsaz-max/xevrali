package digital.bahram.ziruli

import android.content.Context
import android.net.Uri
import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

class SupabaseAuthClient(context: Context) {
    private val appContext = context.applicationContext
    private val http = OkHttpClient()

    data class AuthResult(val accessToken: String, val refreshToken: String, val email: String, val userId: String)

    fun signIn(email: String, password: String): AuthResult =
        authenticate("token?grant_type=password", email, password)

    fun signUp(email: String, password: String): AuthResult {
        require(email.trim().contains("@")) { "ایمیل معتبر وارد کن." }
        require(password.length >= 8) { "رمز ثبت‌نام باید حداقل ۸ نویسه باشد." }
        val json = requestAuth("signup", JSONObject().put("email", email.trim().lowercase()).put("password", password))
        if (json.optString("access_token").isBlank()) {
            throw IllegalStateException("حساب ساخته شد، اما سرور هنوز تأیید ایمیل را اجباری کرده است. در تنظیمات Supabase بخش Authentication → Providers → Email، گزینه Confirm email را خاموش کن؛ سپس با همین ایمیل و رمز وارد شو.")
        }
        return saveSession(json, email.trim().lowercase())
    }

    fun sendPasswordRecovery(email: String) {
        require(email.trim().contains("@")) { "ایمیل معتبر وارد کن." }
        val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
        val request = Request.Builder()
            .url(Uri.parse("$baseUrl/auth/v1/recover").buildUpon().appendQueryParameter("redirect_to", OAUTH_REDIRECT_URI).build().toString())
            .header("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            .header("Authorization", "Bearer ${BuildConfig.SUPABASE_PUBLISHABLE_KEY}")
            .post(JSONObject().put("email", email.trim()).toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ارسال ایمیل بازیابی ناموفق بود (${response.code}). $raw" }
        }
    }

    fun isPasswordRecoveryCallback(callbackUrl: String): Boolean {
        val uri = Uri.parse(callbackUrl)
        val fragment = callbackFragment(uri)
        return uri.getQueryParameter("type") == "recovery" ||
            uri.getQueryParameter("token_hash") != null ||
            fragment?.getQueryParameter("type") == "recovery"
    }

    fun completePasswordRecovery(callbackUrl: String): AuthResult {
        val uri = Uri.parse(callbackUrl)
        val fragment = callbackFragment(uri)
        val tokenHash = uri.getQueryParameter("token_hash") ?: fragment?.getQueryParameter("token_hash")
        if (!tokenHash.isNullOrBlank()) {
            val json = requestAuth("verify", JSONObject().put("token_hash", tokenHash).put("type", "recovery"))
            return saveSession(json, json.optJSONObject("user")?.optString("email").orEmpty())
        }
        val code = uri.getQueryParameter("code") ?: fragment?.getQueryParameter("code")
        if (!code.isNullOrBlank()) {
            val verifier = appContext.getSharedPreferences("ziruli_session", Context.MODE_PRIVATE)
                .getString("oauth_code_verifier", null)
                ?: throw IllegalStateException("درخواست بازیابی منقضی شده است؛ پیوند بازیابی را دوباره درخواست کن.")
            val json = requestAuth("token?grant_type=pkce", JSONObject().put("auth_code", code).put("code_verifier", verifier))
            appContext.getSharedPreferences("ziruli_session", Context.MODE_PRIVATE).edit().remove("oauth_code_verifier").apply()
            return saveSession(json, json.optJSONObject("user")?.optString("email").orEmpty())
        }
        val access = fragment?.getQueryParameter("access_token")
            ?: uri.getQueryParameter("access_token")
            ?: throw IllegalStateException("پیوند بازیابی معتبر نیست یا منقضی شده است.")
        val refresh = fragment?.getQueryParameter("refresh_token") ?: uri.getQueryParameter("refresh_token").orEmpty()
        val userRequest = Request.Builder()
            .url(BuildConfig.SUPABASE_URL.trimEnd('/') + "/auth/v1/user")
            .header("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            .header("Authorization", "Bearer $access")
            .get().build()
        val user = http.newCall(userRequest).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "اعتبارسنجی پیوند بازیابی ناموفق بود (${response.code})." }
            JSONObject(raw)
        }
        val json = JSONObject().put("access_token", access).put("refresh_token", refresh).put("user", user)
        return saveSession(json, user.optString("email"))
    }

    private fun callbackFragment(uri: Uri): Uri? {
        val raw = uri.encodedFragment?.takeIf { it.isNotBlank() } ?: return null
        return Uri.parse("https://gconnect.invalid/?$raw")
    }

    fun updatePassword(accessToken: String, newPassword: String) {
        require(newPassword.length >= 8) { "رمز جدید باید حداقل ۸ نویسه باشد." }
        val request = Request.Builder()
            .url(BuildConfig.SUPABASE_URL.trimEnd('/') + "/auth/v1/user")
            .header("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            .header("Authorization", "Bearer $accessToken")
            .put(JSONObject().put("password", newPassword).toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "تغییر رمز عبور ناموفق بود (${response.code}). $raw" }
        }
    }

    fun ensureGConnectProfile(accessToken: String, displayName: String = ""): String {
        val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
        val request = Request.Builder()
            .url("$baseUrl/rest/v1/rpc/gconnect_ensure_profile")
            .header("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            .header("Authorization", "Bearer $accessToken")
            .header("Content-Type", "application/json")
            .post(JSONObject().put("requested_name", displayName).toString()
                .toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "ساخت شناسه GConnect ناموفق بود (${response.code}). $raw" }
            val rows = org.json.JSONArray(raw)
            check(rows.length() > 0) { "سرور شناسه GConnect را برنگرداند." }
            return rows.getJSONObject(0).optString("public_id")
                .also { check(it.matches(Regex("[0-9]{8}"))) { "شناسه دریافتی معتبر نیست." } }
        }
    }

    fun createGoogleOAuthUrl(): String {
        val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
        require(baseUrl.startsWith("https://")) { "آدرس سرور GConnect معتبر نیست." }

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
        if (uri.scheme != OAUTH_REDIRECT_SCHEME || uri.host != OAUTH_REDIRECT_HOST) {
            throw IllegalStateException("نشانی بازگشت ورود گوگل معتبر نیست.")
        }
        val fragment = callbackFragment(uri)
        val prefs = appContext.getSharedPreferences("ziruli_session", Context.MODE_PRIVATE)
        val providerError = uri.getQueryParameter("error_description")
            ?: fragment?.getQueryParameter("error_description")
            ?: uri.getQueryParameter("error")
            ?: fragment?.getQueryParameter("error")
            ?: uri.getQueryParameter("error_code")
            ?: fragment?.getQueryParameter("error_code")
        if (!providerError.isNullOrBlank()) {
            prefs.edit().remove("oauth_code_verifier").apply()
            throw IllegalStateException("ورود گوگل کامل نشد: $providerError")
        }
        val code = uri.getQueryParameter("code")
            ?: fragment?.getQueryParameter("code")
            ?: throw IllegalStateException("کد بازگشت از گوگل دریافت نشد.")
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

    fun cachedSession(): AuthResult? {
        val prefs = appContext.getSharedPreferences("ziruli_session", Context.MODE_PRIVATE)
        val access = prefs.getString("access_token", null)?.takeIf { it.isNotBlank() } ?: return null
        val refresh = prefs.getString("refresh_token", "").orEmpty()
        val userId = prefs.getString("user_id", "").orEmpty()
        if (userId.isBlank()) return null
        return AuthResult(access, refresh, prefs.getString("email", "").orEmpty(), userId)
    }

    fun refreshSession(): AuthResult? {
        val prefs = appContext.getSharedPreferences("ziruli_session", Context.MODE_PRIVATE)
        val refreshToken = prefs.getString("refresh_token", null) ?: return null
        val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
        val publishableKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY
        if (!baseUrl.startsWith("https://") || publishableKey.isBlank()) return null
        val request = Request.Builder()
            .url("$baseUrl/auth/v1/token?grant_type=refresh_token")
            .header("apikey", publishableKey)
            .header("Authorization", "Bearer $publishableKey")
            .post(JSONObject().put("refresh_token", refreshToken).toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val invalidRefresh = response.code == 400 &&
                    (raw.contains("invalid_grant", ignoreCase = true) ||
                     raw.contains("refresh_token_not_found", ignoreCase = true) ||
                     raw.contains("invalid_refresh_token", ignoreCase = true))
                if (invalidRefresh) {
                    prefs.edit().clear().apply()
                    return null
                }
                throw IllegalStateException("تمدید نشست موقتاً ناموفق بود (${response.code}). اطلاعات ورود ذخیره‌شده پاک نشد.")
            }
            val json = JSONObject(raw)
            val access = json.optString("access_token")
            val newRefresh = json.optString("refresh_token")
            val userId = json.optJSONObject("user")?.optString("id")?.takeIf { it.isNotBlank() }
                ?: prefs.getString("user_id", "").orEmpty()
            val email = json.optJSONObject("user")?.optString("email")?.takeIf { it.isNotBlank() }
                ?: prefs.getString("email", "").orEmpty()
            if (access.isBlank() || userId.isBlank()) return null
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
        const val OAUTH_REDIRECT_SCHEME = "digital.bahram.gconnect"
        const val OAUTH_REDIRECT_HOST = "login-callback"
        const val OAUTH_REDIRECT_URI = "${OAUTH_REDIRECT_SCHEME}://${OAUTH_REDIRECT_HOST}"
    }
}
