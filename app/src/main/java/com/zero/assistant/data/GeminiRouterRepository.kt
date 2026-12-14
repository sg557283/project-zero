package com.zero.assistant.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.zero.assistant.core.StreamingTtsManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicReference

data class ConversationMessage(val role: String, val text: String)

class ShortTermConversationMemory(private val maxTurns: Int = 5) {
    private val messages = ArrayDeque<ConversationMessage>()

    @Synchronized
    fun snapshot(): List<ConversationMessage> = messages.toList()

    @Synchronized
    fun remember(user: String, assistant: String) {
        messages.addLast(ConversationMessage("user", user))
        messages.addLast(ConversationMessage("model", assistant))
        while (messages.size > maxTurns.coerceAtLeast(1) * 2) messages.removeFirst()
    }
}

class GeminiRouterRepository(context: Context) : AssistantAiProvider {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val memory = ShortTermConversationMemory()

    fun isEnabled(): Boolean = preferences.getBoolean(ONLINE_ENABLED, false)

    fun setEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(ONLINE_ENABLED, enabled).apply()
    }

    fun apiKeyIds(): List<String> = loadKeys().map(::keyId)

    @Synchronized
    fun addApiKey(apiKey: String): Result<String> = runCatching {
        val cleanKey = apiKey.trim()
        require(cleanKey.length in MIN_KEY_LENGTH..MAX_KEY_LENGTH) { "Enter a valid Gemini API key." }
        val existing = loadKeys()
        require(existing.none { it == cleanKey }) { "That Gemini API key is already saved." }
        require(existing.size < MAX_KEYS) { "Remove a key before adding another (maximum $MAX_KEYS)." }
        val updated = JSONArray().apply {
            (existing + cleanKey).forEach { put(encrypt(it)) }
        }
        check(preferences.edit().putString(KEYS, updated.toString()).commit()) { "Could not save the Gemini API key." }
        keyId(cleanKey)
    }

    @Synchronized
    fun removeApiKey(id: String): Boolean {
        val updated = loadKeys().filterNot { keyId(it) == id }
        if (updated.size == loadKeys().size) return false
        val saved = preferences.edit().putString(KEYS, JSONArray().apply { updated.forEach { put(encrypt(it)) } }.toString()).commit()
        if (saved) preferences.edit().putInt(NEXT_KEY, 0).apply()
        return saved
    }

    fun conversationSnapshot(): List<ConversationMessage> = memory.snapshot()

    suspend fun parseWhatsAppMessage(prompt: String): Result<Pair<String, String>> = try {
        val response = route(
            "Return only strict JSON: {\"recipient\":\"...\",\"message\":\"...\"}. Extract the recipient name and draft a clean, natural WhatsApp message for: $prompt",
            null,
            spokenResponse = false,
        )
        val start = response.indexOf('{')
        val end = response.lastIndexOf('}')
        require(start >= 0 && end > start) { "Gemini did not return structured WhatsApp JSON." }
        val json = JSONObject(response.substring(start, end + 1))
        val recipient = json.optString("recipient").trim()
        val message = json.optString("message").trim()
        require(recipient.isNotBlank() && message.isNotBlank()) { "Gemini could not identify the recipient and message." }
        Result.success(recipient to message)
    } catch (failure: CancellationException) {
        throw failure
    } catch (failure: Exception) {
        Result.failure(failure)
    }

    suspend fun draftNotificationReply(senderName: String, incomingText: String): Result<String> = try {
        val response = route(
            "Draft one concise, natural, polite reply in the user's likely tone. " +
                "Do not add a greeting or explanation. Incoming sender: $senderName. Incoming message: $incomingText",
            null,
            spokenResponse = false,
        )
        val draft = response.trim().trim('"')
        require(draft.isNotBlank()) { "Gemini could not draft a notification reply." }
        Result.success(draft)
    } catch (failure: CancellationException) {
        throw failure
    } catch (failure: Exception) {
        Result.failure(failure)
    }

    override suspend fun answer(prompt: String): String = route(prompt, null)

    override suspend fun streamAnswer(prompt: String, onSentence: suspend (String) -> Unit): String =
        route(prompt, onSentence)

    internal suspend fun streamScreenAnswer(
        prompt: String,
        onSentence: suspend (String) -> Unit,
    ): String = route(prompt, onSentence, rememberConversation = false)

    private suspend fun route(
        prompt: String,
        onSentence: (suspend (String) -> Unit)?,
        spokenResponse: Boolean = true,
        rememberConversation: Boolean = true,
    ): String {
        require(prompt.isNotBlank()) { "Ask a question before sending." }
        val keys = synchronized(this) { loadKeys() }
        require(keys.isNotEmpty()) { "Add a Gemini API key in ZERO settings before asking an online question." }
        val searchGrounded = rememberConversation && LIVE_INFO_PATTERN.containsMatchIn(prompt)
        val startAt = preferences.getInt(NEXT_KEY, 0).mod(keys.size)
        var lastFailure: IOException? = null
        for (offset in keys.indices) {
            val index = (startAt + offset) % keys.size
            try {
                val response = request(
                    keys[index],
                    prompt,
                    searchGrounded,
                    onSentence,
                    spokenResponse,
                    includeConversation = rememberConversation,
                )
                if (rememberConversation) memory.remember(prompt.trim(), response)
                preferences.edit().putInt(NEXT_KEY, (index + 1) % keys.size).apply()
                return response
            } catch (failure: KeyQuotaException) {
                lastFailure = failure
            } catch (failure: IOException) {
                lastFailure = failure
            }
        }
        preferences.edit().putInt(NEXT_KEY, (startAt + 1) % keys.size).apply()
        throw lastFailure ?: IOException("Gemini is temporarily unavailable.")
    }

    private suspend fun request(
        apiKey: String,
        prompt: String,
        searchGrounded: Boolean,
        onSentence: (suspend (String) -> Unit)?,
        spokenResponse: Boolean,
        includeConversation: Boolean,
    ): String {
        val connectionRef = AtomicReference<HttpURLConnection?>()
        val job = currentCoroutineContext()[Job]
        val cancellationHandle = job?.invokeOnCompletion { cause ->
            if (cause is CancellationException) connectionRef.getAndSet(null)?.disconnect()
        }
        return try {
            withContext(Dispatchers.IO) {
                currentCoroutineContext().ensureActive()
                val streaming = onSentence != null
                val method = if (streaming) "streamGenerateContent?alt=sse" else "generateContent"
                val connection = (URL("$API_BASE/$MODEL:$method").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = false
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("x-goog-api-key", apiKey)
                }
                connectionRef.set(connection)
                try {
                    val requestContents = JSONArray()
                    if (includeConversation) {
                        memory.snapshot().forEach { message ->
                            requestContents.put(
                                JSONObject().put(
                                    "role",
                                    message.role,
                                ).put(
                                    "parts",
                                    JSONArray().put(JSONObject().put("text", message.text)),
                                ),
                            )
                        }
                    }
                    requestContents.put(
                        JSONObject().put(
                            "role",
                            "user",
                        ).put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", prompt.trim())),
                        ),
                    )
                    val body = JSONObject().put("contents", requestContents)
                    if (spokenResponse) {
                        body.put(
                            "systemInstruction",
                            JSONObject().put(
                                "parts",
                                JSONArray().put(JSONObject().put("text", SPOKEN_RESPONSE_INSTRUCTION)),
                            ),
                        )
                    }
                    if (searchGrounded) body.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
                    connection.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
                    currentCoroutineContext().ensureActive()
                    val status = connection.responseCode
                    if (status !in 200..299) {
                        val errorBody = runCatching {
                            (connection.errorStream ?: connection.inputStream)
                                .bufferedReader(StandardCharsets.UTF_8)
                                .use { it.readText() }
                        }.getOrDefault("")
                        val isQuota = status == HTTP_TOO_MANY_REQUESTS || QUOTA_PATTERN.containsMatchIn(errorBody)
                        if (isQuota) throw KeyQuotaException("Gemini key quota or rate limit was reached.")
                        throw IOException("Gemini request failed (HTTP $status).")
                    }
                    if (streaming) {
                        val accumulated = StringBuilder()
                        val readySentences = ArrayDeque<String>()
                        val splitter = StreamingTtsManager(readySentences::addLast)
                        connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val line = reader.readLine() ?: break
                                if (!line.startsWith(SSE_DATA_PREFIX)) continue
                                val data = line.removePrefix(SSE_DATA_PREFIX).trim()
                                if (data.isEmpty() || data == SSE_DONE) continue
                                val text = extractCandidateText(data)
                                if (text.isEmpty()) continue
                                accumulated.append(text)
                                splitter.accept(text)
                                while (readySentences.isNotEmpty()) {
                                    onSentence?.invoke(readySentences.removeFirst())
                                }
                            }
                        }
                        splitter.finish()
                        while (readySentences.isNotEmpty()) {
                            onSentence?.invoke(readySentences.removeFirst())
                        }
                        accumulated.toString().trim().takeIf(String::isNotBlank)
                            ?: throw IOException("Gemini returned an empty answer.")
                    } else {
                        val response = connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                        extractCandidateText(response).trim().takeIf(String::isNotBlank)
                            ?: throw IOException("Gemini returned an empty answer.")
                    }
                } finally {
                    connectionRef.compareAndSet(connection, null)
                    connection.disconnect()
                }
            }
        } finally {
            cancellationHandle?.dispose()
            connectionRef.getAndSet(null)?.disconnect()
        }
    }

    private fun extractCandidateText(response: String): String {
        val parts = JSONObject(response).getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts")
        return buildString {
            for (index in 0 until parts.length()) append(parts.optJSONObject(index)?.optString("text").orEmpty())
        }
    }

    private fun loadKeys(): List<String> = runCatching {
        val saved = preferences.getString(KEYS, null) ?: return emptyList()
        val array = JSONArray(saved)
        (0 until array.length()).mapNotNull { index -> runCatching { decrypt(array.getString(index)) }.getOrNull() }
    }.getOrDefault(emptyList())

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8))
        return Base64.encodeToString(ByteBuffer.allocate(1 + iv.size + encrypted.size).put(iv.size.toByte()).put(iv).put(encrypted).array(), Base64.NO_WRAP)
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
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private fun keyId(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(StandardCharsets.UTF_8))
        .take(8)
        .joinToString("") { "%02x".format(it) }

    private class KeyQuotaException(message: String) : IOException(message)

    private companion object {
        const val PREFERENCES = "zero_gemini_router"
        const val KEYS = "encrypted_keys"
        const val ONLINE_ENABLED = "online_enabled"
        const val NEXT_KEY = "next_key"
        const val KEY_ALIAS = "zero_gemini_router_key_v1"
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val API_BASE = "https://generativelanguage.googleapis.com/v1beta/models"
        const val MODEL = "gemini-2.5-flash"
        const val MAX_KEYS = 10
        const val MIN_KEY_LENGTH = 20
        const val MAX_KEY_LENGTH = 256
        const val MIN_IV_SIZE = 12
        const val MAX_IV_SIZE = 16
        const val GCM_TAG_BITS = 128
        const val CONNECT_TIMEOUT_MS = 8_000
        const val READ_TIMEOUT_MS = 35_000
        const val SPOKEN_RESPONSE_INSTRUCTION =
            "Respond in 1 to 2 short, natural spoken sentences. Never use markdown, bullet points, asterisks, or emojis."
        const val HTTP_TOO_MANY_REQUESTS = 429
        const val SSE_DATA_PREFIX = "data:"
        const val SSE_DONE = "[DONE]"
        val LIVE_INFO_PATTERN = Regex("\\b(news|weather|live|score|scores|current price|price now|today's price|stock price|exchange rate|traffic|latest)\\b", RegexOption.IGNORE_CASE)
        val QUOTA_PATTERN = Regex("quota|rate.?limit|resource.?exhausted", RegexOption.IGNORE_CASE)
    }
}