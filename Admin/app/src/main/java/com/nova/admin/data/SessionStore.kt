package com.nova.admin.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The signed-in admin's session. Tokens are encrypted at rest with an Android Keystore
 * AES-256-GCM key (same scheme as the rider app), and `desk_auth.xml` is excluded from backup.
 * Only an account whose role is `admin` is ever stored: one account, one role.
 */
object SessionStore {
    private const val PREFS = "desk_auth"
    private const val KEY_SESSION = "session"
    private const val KEYSTORE_ALIAS = "nova_desk_auth_key"
    private const val AES_GCM = "AES/GCM/NoPadding"
    private const val ENC_PREFIX = "v1:"

    private var prefs: SharedPreferences? = null

    var session: Session? by mutableStateOf(null)
        private set

    val user: User? get() = session?.user

    fun init(context: Context) {
        if (prefs != null) return
        val store = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = store
        session = store.getString(KEY_SESSION, null)
            ?.let { decrypt(it) }
            ?.let { runCatching { Api.json.decodeFromString(Session.serializer(), it) }.getOrNull() }
            ?.takeIf { it.user.role == "admin" }
    }

    fun save(value: Session) {
        session = value
        val raw = Api.json.encodeToString(Session.serializer(), value)
        encrypt(raw)?.let { prefs?.edit()?.putString(KEY_SESSION, it)?.apply() }
    }

    fun clear() {
        session = null
        prefs?.edit()?.remove(KEY_SESSION)?.apply()
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(KEYSTORE_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String? = runCatching {
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val body = Base64.encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        "$ENC_PREFIX$iv:$body"
    }.getOrNull()

    private fun decrypt(encoded: String): String? = runCatching {
        if (!encoded.startsWith(ENC_PREFIX)) return null
        val parts = encoded.removePrefix(ENC_PREFIX).split(':', limit = 2)
        if (parts.size != 2) return null
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()
}
