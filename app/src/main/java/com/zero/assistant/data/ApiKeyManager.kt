package com.zero.assistant.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

data class ApiKeyEntry(
    val id: String,
    val provider: ApiKeyManager.Provider,
    val baseUrl: String,
    val model: String,
    val enabled: Boolean,
)

class ApiKeyManager(context: Context) {
    private val preferences = context.applicationContext
        .getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    enum class Provider(val label: String, val baseUrl: String, val model: String) {
        GEMINI("Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash"),
        GROQ("Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
        OPEN_ROUTER("OpenRouter", "https://openrouter.ai/api/v1", "google/gemini-2.5-flash"),
        OPENAI("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
        DEEPSEEK("DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
        CUSTOM("Custom", "", ""),
    }

    fun entries(): List<ApiKeyEntry> {
        val array = runCatching {
            JSONArray(preferences.getString(KEY_ENTRIES, "[]"))
        }.getOrDefault(JSONArray())
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val provider = runCatching {
                Provider.valueOf(item.optString("provider"))
            }.getOrNull() ?: return@mapNotNull null
            ApiKeyEntry(
                id = item.optString("id"),
                provider = provider,
                baseUrl = item.optString("baseUrl"),
                model = item.optString("model"),
                enabled = item.optBoolean("enabled", true),
            )
        }
    }

    fun isEnabled(): Boolean = preferences.getBoolean(KEY_ENABLED, false)

    fun setEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun hasEnabledKeys(): Boolean = isEnabled() && entries().any { it.enabled }

    fun addKey(
        rawKey: String,
        overrideProvider: Provider? = null,
        customBaseUrl: String? = null,
        customModel: String? = null,
    ): Result<String> = runCatching {
        val key = rawKey.trim()
        require(key.length in MIN_KEY_LENGTH..MAX_KEY_LENGTH) { "Paste a valid API key." }
        val existing = entries()
        require(existing.size < MAX_KEYS) { "ZERO can store up to $MAX_KEYS API keys." }
        require(existing.none { entry -> apiKey(entry.id) == key }) { "That API key is already saved." }
        val provider = overrideProvider ?: detectProvider(key)
        val baseUrl = if (provider == Provider.CUSTOM) {
            requireValidHttpsUrl(customBaseUrl.orEmpty())
        } else {
            provider.baseUrl
        }
        val model = if (provider == Provider.CUSTOM) {
            customModel.orEmpty().trim().take(MAX_MODEL_LENGTH)
        } else {
            provider.model
        }
        require(model.isNotBlank()) { "Enter a model identifier." }
        val id = keyId(key)
        val metadata = JSONObject()
            .put("id", id)
            .put("provider", provider.name)
            .put("baseUrl", baseUrl)
            .put("model", model)
            .put("enabled", true)
        val encrypted = encrypt(key)
        val updated = JSONArray().apply {
            entries().forEach { entry ->
                put(
                    JSONObject()
                        .put("id", entry.id)
                        .put("provider", entry.provider.name)
                        .put("baseUrl", entry.baseUrl)
                        .put("model", entry.model)
                        .put("enabled", entry.enabled),
                )
            }
            put(metadata)
        }
        check(
            preferences.edit()
                .putString(KEY_ENTRIES, updated.toString())
                .putString(keyStorageKey(id), encrypted)
                .commit(),
        ) { "The API key could not be saved." }
        id
    }

    fun apiKey(id: String): String? =
        preferences.getString(keyStorageKey(id), null)?.let(::decrypt)

    fun setKeyEnabled(id: String, enabled: Boolean): Boolean {
        val updated = entries().map {
            if (it.id == id) it.copy(enabled = enabled) else it
        }
        return writeEntries(updated)
    }

    fun removeKey(id: String): Boolean {
        val current = entries()
        if (current.none { it.id == id }) return false
        val saved = writeEntries(current.filterNot { it.id == id })
        if (saved) preferences.edit().remove(keyStorageKey(id)).apply()
        return saved
    }

    fun diagnosticKeyState(): Pair<Int, String?> {
        val entries = entries()
        var usable = 0
        entries.forEach { entry ->
            try {
                decrypt(requireNotNull(preferences.getString(keyStorageKey(entry.id), null)))
                usable++
            } catch (failure: Exception) {
                return usable to "Saved API key #${usable + 1} could not be decrypted."
            }
        }
        return usable to null
    }

    fun enabledEntries(): List<ApiKeyEntry> =
        entries().filter { it.enabled }.mapNotNull { entry ->
            if (apiKey(entry.id) != null) entry else null
        }

    private fun writeEntries(entries: List<ApiKeyEntry>): Boolean {
        val array = JSONArray().apply {
            entries.forEach { entry ->
                put(
                    JSONObject()
                        .put("id", entry.id)
                        .put("provider", entry.provider.name)
                        .put("baseUrl", entry.baseUrl)
                        .put("model", entry.model)
                        .put("enabled", entry.enabled),
                )
            }
        }
        return preferences.edit().putString(KEY_ENTRIES, array.toString()).commit()
    }

    private fun requireValidHttpsUrl(value: String): String {
        val clean = value.trim()
        require(clean.startsWith("https://") && clean.length <= MAX_URL_LENGTH) {
            "Enter a complete HTTPS base URL."
        }
        return clean.trimEnd('/')
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val ciphertext = cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8))
        val payload = ByteBuffer.allocate(1 + cipher.iv.size + ciphertext.size)
            .put(cipher.iv.size.toByte())
            .put(cipher.iv)
            .put(ciphertext)
            .array()
        return Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val payload = ByteBuffer.wrap(Base64.decode(value, Base64.NO_WRAP))
        val ivSize = payload.get().toInt() and 0xFF
        require(ivSize in MIN_IV_SIZE..MAX_IV_SIZE && payload.remaining() > ivSize)
        val iv = ByteArray(ivSize).also(payload::get)
        val ciphertext = ByteArray(payload.remaining()).also(payload::get)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private fun keyStorageKey(id: String) = "$KEY_PREFIX$id"

    companion object {
        const val MAX_KEYS = 12
        const val MAX_MODEL_LENGTH = 120
        const val MAX_URL_LENGTH = 512

        fun detectProvider(key: String): Provider = when {
            key.startsWith("AIza") -> Provider.GEMINI
            key.startsWith("gsk_") -> Provider.GROQ
            key.startsWith("sk-or-") -> Provider.OPEN_ROUTER
            key.startsWith("sk-") -> Provider.OPENAI
            else -> throw IllegalArgumentException("Unknown API key prefix. Use a supported key or select Custom URL.")
        }

        fun keyId(value: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest(value.toByteArray(StandardCharsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
                .take(12)

        private const val PREFERENCES = "zero_universal_api"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_ENTRIES = "entries"
        private const val KEY_PREFIX = "encrypted_key."
        private const val KEY_ALIAS = "zero_universal_api_key_v1"
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val MIN_IV_SIZE = 12
        private const val MAX_IV_SIZE = 16
        private const val MIN_KEY_LENGTH = 12
        private const val MAX_KEY_LENGTH = 512
    }
}
