package digital.bahram.ziruli

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts authentication tokens and OAuth verifier data at rest with an AES-GCM key
 * that never leaves Android Keystore. Existing plaintext session preferences are
 * migrated once and cleared only after the encrypted copy has been committed.
 */
class ZiruliEncryptedSessionStore(context: Context) {
    private val appContext = context.applicationContext
    private val encryptedPrefs = appContext.getSharedPreferences("ziruli_secure_session_v1", Context.MODE_PRIVATE)
    private val legacyPrefs = appContext.getSharedPreferences("ziruli_session", Context.MODE_PRIVATE)
    private val lock = Any()

    init {
        migrateLegacySession()
    }

    fun getString(key: String, defaultValue: String? = null): String? = synchronized(lock) {
        readValues().optString(key).takeIf { it.isNotEmpty() } ?: defaultValue
    }

    fun putString(key: String, value: String?) = synchronized(lock) {
        val values = readValues()
        if (value == null) values.remove(key) else values.put(key, value)
        writeValues(values)
    }

    fun remove(key: String) = synchronized(lock) {
        val values = readValues()
        values.remove(key)
        writeValues(values)
    }

    fun clear() = synchronized(lock) {
        writeValues(JSONObject())
        legacyPrefs.edit().clear().apply()
    }

    private fun migrateLegacySession(): Unit = synchronized(lock) {
        val legacy = legacyPrefs.all
        if (legacy.isEmpty()) return@synchronized
        val current = readValues()
        legacy.forEach { (key, value) ->
            if (value is String && !current.has(key)) current.put(key, value)
        }
        writeValues(current)
        legacyPrefs.edit().clear().commit()
    }

    private fun readValues(): JSONObject {
        val payload = encryptedPrefs.getString("payload", null) ?: return JSONObject()
        return try {
            val envelope = JSONObject(payload)
            val iv = Base64.decode(envelope.getString("iv"), Base64.NO_WRAP)
            val ciphertext = Base64.decode(envelope.getString("data"), Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            JSONObject(String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8))
        } catch (error: Exception) {
            throw IllegalStateException("نشست رمزگذاری‌شده قابل خواندن نیست؛ برای حفظ امنیت دوباره وارد حساب شو.", error)
        }
    }

    private fun writeValues(values: JSONObject) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val ciphertext = cipher.doFinal(values.toString().toByteArray(StandardCharsets.UTF_8))
        val envelope = JSONObject()
            .put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(ciphertext, Base64.NO_WRAP))
            .toString()
        check(encryptedPrefs.edit().putString("payload", envelope).commit()) {
            "ذخیره امن نشست ناموفق بود."
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEY_ALIAS = "ziruli_auth_session_aes_v1"
    }
}
