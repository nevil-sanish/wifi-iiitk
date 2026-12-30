package com.campus.wifilogin

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Settings on this phone only. The password is encrypted with a key the phone will not export. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("wifi-login", Context.MODE_PRIVATE)

    val username get() = prefs.getString("username", null)
    val hasLogin get() = username != null && prefs.contains("password")

    var autoLogin: Boolean
        get() = hasLogin && prefs.getBoolean("auto", true)
        set(value) = prefs.edit().putBoolean("auto", value).apply()

    var failures: Int
        get() = prefs.getInt("failures", 0)
        set(value) = prefs.edit().putInt("failures", value).apply()

    var history: List<String>
        get() = prefs.getString("history", "").orEmpty().lines().filter(String::isNotEmpty)
        set(value) = prefs.edit().putString("history", value.joinToString("\n")).apply()

    fun saveLogin(username: String, password: String) {
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(password.toByteArray())
        prefs.edit()
            .putString("username", username)
            .putString("password", Base64.encodeToString(sealed, Base64.NO_WRAP))
            .putInt("failures", 0)
            .apply()
    }

    fun password(): String? {
        val sealed = Base64.decode(prefs.getString("password", null) ?: return null, Base64.NO_WRAP)
        return try {
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, IV_BYTES))
            cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES).decodeToString()
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    fun forgetLogin() = prefs.edit().remove("username").remove("password").remove("failures").apply()

    private fun key(): SecretKey {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keys.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }.generateKey()
    }

    private companion object {
        const val KEY_ALIAS = "portal-password"
        const val CIPHER = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
