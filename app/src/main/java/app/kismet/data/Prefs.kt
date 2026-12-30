package app.kismet.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import app.kismet.core.Settings
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json

val AppJson = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true }

class Prefs(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    /** Kept in its own file so backups can leave it out. */
    private val secrets = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(
        store.getString("settings", null)?.let { runCatching { AppJson.decodeFromString<Settings>(it) }.getOrNull() } ?: Settings(),
    )
    val settings: StateFlow<Settings> = _settings
    init {
        if (_settings.value.voiceModel == "voxtral-mini-transcribe-latest") {
            update { it.copy(voiceModel = Settings().voiceModel) }
        }
    }

    fun update(block: (Settings) -> Settings) {
        val next = block(_settings.value)
        _settings.value = next
        store.edit { putString("settings", AppJson.encodeToString(next)) }
    }

    private val _hasKey = MutableStateFlow(secrets.contains("mistral"))
    val hasKey: StateFlow<Boolean> = _hasKey

    /** The Mistral key, encrypted with a hardware-backed key that never leaves this phone. */
    var apiKey: String?
        get() = secrets.getString("mistral", null)?.let { runCatching { decrypt(it) }.getOrNull() }
        set(value) {
            if (value.isNullOrBlank()) secrets.edit { remove("mistral") } else {
                val sealed = encrypt(value.trim())
                secrets.edit { putString("mistral", sealed) }
            }
            _hasKey.value = !value.isNullOrBlank()
        }

    /** Last automatic reschedule, so its notification can undo it even after the app was closed. */
    var lastAuto: Change?
        get() = store.getString("lastAuto", null)?.let { runCatching { AppJson.decodeFromString<Change>(it) }.getOrNull() }
        set(value) = store.edit { if (value == null) remove("lastAuto") else putString("lastAuto", AppJson.encodeToString(value)) }

    /** Which app version and look the widget picker already has pictures of. */
    var previewKey: String?
        get() = store.getString("previews", null)
        set(value) = store.edit { putString("previews", value) }

    var welcomed: Boolean
        get() = store.getBoolean("welcomed", false)
        set(value) = store.edit { putBoolean("welcomed", value) }

    private fun secretKey(): SecretKey {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keys.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
            )
            generateKey()
        }
    }

    private fun encrypt(text: String): String {
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, secretKey()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    private fun decrypt(text: String): String {
        val bytes = Base64.decode(text, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, bytes, 0, 12)) }
        return String(cipher.doFinal(bytes, 12, bytes.size - 12))
    }

    private companion object {
        const val ALIAS = "kismet"
        const val TRANSFORM = "AES/GCM/NoPadding"
    }
}
