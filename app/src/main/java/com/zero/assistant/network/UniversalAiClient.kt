package com.zero.assistant.network

import android.content.Context
import android.net.Uri
import com.zero.assistant.core.StreamingTtsManager
import com.zero.assistant.data.ApiKeyEntry
import com.zero.assistant.data.ApiKeyManager
import com.zero.assistant.voice.VoiceResponseFormatter
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

data class AiToolResponse(
    val action: String,
    val answer: String = "",
    val query: String = "",
    val recipient: String = "",
    val message: String = "",
    val appName: String = "",
    val memory: String = "",
)

data class UniversalPcmAudio(
    val bytes: ByteArray,
    val sampleRate: Int,
    val mimeType: String,
)

class UniversalAiClient(context: Context) {
    private val appContext = context.applicationContext
    private val keyManager = ApiKeyManager(appContext)
    private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder()
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
        .writeTimeout(WRITE_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
        .build()
    private val activeSpeechCall = AtomicReference<Call?>()

    fun isEnabled(): Boolean = keyManager.isEnabled()

    fun isPotentialDeviceAction(prompt: String): Boolean =
        DEVICE_ACTION_PATTERN.containsMatchIn(prompt)

    fun setEnabled(enabled: Boolean) = keyManager.setEnabled(enabled)

    fun isHdVoiceEnabled(): Boolean = preferences.getBoolean(HD_VOICE_ENABLED, false)

    fun setHdVoiceEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(HD_VOICE_ENABLED, enabled).apply()
    }

    fun isHdVoiceReady(): Boolean =
        isEnabled() && isHdVoiceEnabled() &&
            keyManager.enabledEntries().any { it.provider == ApiKeyManager.Provider.GEMINI }

    fun apiKeyIds(): List<String> = keyManager.entries().map(ApiKeyEntry::id)

    fun diagnosticKeyState(): Pair<Int, String?> = keyManager.diagnosticKeyState()

    suspend fun testApiKey(id: String): Result<Unit> = try {
        val entry = keyManager.entries().firstOrNull { it.id == id }
            ?: throw IllegalArgumentException("That API key is no longer saved.")
        val key = keyManager.apiKey(id)
            ?: throw IllegalArgumentException("That API key could not be decrypted.")
        request(
            entry,
            key,
            "Reply with OK.",
            stream = false,
            onSentence = null,
            inlineImage = null,
            systemInstruction = SPOKEN_RESPONSE_INSTRUCTION,
        )
        Result.success(Unit)
    } catch (failure: CancellationException) {
        throw failure
    } catch (failure: Exception) {
        Result.failure(failure)
    }

    suspend fun answer(prompt: String): String =
        route(prompt, stream = false, onSentence = null)

    suspend fun streamAnswer(
        prompt: String,
        onSentence: suspend (String) -> Unit,
    ): String = route(prompt, stream = true, onSentence = onSentence)

    suspend fun streamScreenAnswer(
        prompt: String,
        onSentence: suspend (String) -> Unit,
    ): String = streamAnswer(prompt, onSentence)

    suspend fun answerWithImage(prompt: String, imageUri: Uri): String {
        val image = readInlineImage(imageUri)
        return route(prompt, stream = false, onSentence = null, inlineImage = image)
    }

    suspend fun parseWhatsAppMessage(prompt: String): Result<Pair<String, String>> = try {
        val response = answer(
            "Return only strict JSON: {\"recipient\":\"...\",\"message\":\"...\"}. " +
                "Extract the recipient name and draft a clean, natural WhatsApp message for: $prompt",
        )
        val start = response.indexOf('{')
        val end = response.lastIndexOf('}')
        require(start >= 0 && end > start) { "The API did not return structured WhatsApp JSON." }
        val json = JSONObject(response.substring(start, end + 1))
        val recipient = json.optString("recipient").trim()
        val message = json.optString("message").trim()
        require(recipient.isNotBlank() && message.isNotBlank()) {
            "The API could not identify the recipient and message."
        }
        Result.success(recipient to message)
    } catch (failure: CancellationException) {
        throw failure
    } catch (failure: Exception) {
        Result.failure(failure)
    }

    suspend fun draftNotificationReply(senderName: String, incomingText: String): Result<String> = try {
        val response = answer(
            "Draft one concise, natural, polite reply in the user's likely tone. " +
                "Do not add a greeting or explanation. Incoming sender: $senderName. Incoming message: $incomingText",
        ).trim().trim('"')
        require(response.isNotBlank()) { "The API could not draft a notification reply." }
        Result.success(response)
    } catch (failure: CancellationException) {
        throw failure
    } catch (failure: Exception) {
        Result.failure(failure)
    }

    suspend fun answerWithIntentBridge(prompt: String): AiToolResponse {
        val response = route(
            "Return only strict JSON with action, answer, query, recipient, message, appName, and memory fields. " +
                "Supported actions: ANSWER, PLAY_MUSIC, SEND_WHATSAPP, OPEN_APP, SAVE_MEMORY. Prompt: $prompt",
            stream = false,
            onSentence = null,
            systemInstruction = TOOL_RESPONSE_INSTRUCTION,
        )
        val start = response.indexOf('{')
        val end = response.lastIndexOf('}')
        require(start >= 0 && end > start) { "The API did not return a valid tool response." }
        val json = JSONObject(response.substring(start, end + 1))
        return AiToolResponse(
            action = json.optString("action").trim().uppercase(),
            answer = json.optString("answer").trim(),
            query = json.optString("query").trim(),
            recipient = json.optString("recipient").trim(),
            message = json.optString("message").trim(),
            appName = json.optString("appName").trim(),
            memory = json.optString("memory").trim(),
        )
    }

    fun synthesizeSpeechPcm(text: String, voiceName: String): UniversalPcmAudio {
        require(text.isNotBlank() && text.length <= MAX_TTS_CHARACTERS) {
            "Cloud voice text is empty or too long."
        }
        val entries = keyManager.enabledEntries()
            .filter { it.provider == ApiKeyManager.Provider.GEMINI }
        require(entries.isNotEmpty()) { "Add an enabled Gemini API key for cloud voice." }
        var lastFailure: Throwable? = null
        entries.forEach { entry ->
            val key = keyManager.apiKey(entry.id)
                ?: return@forEach
            try {
                return requestSpeech(key, text, voiceName)
            } catch (failure: HttpStatusException) {
                lastFailure = failure
                if (failure.status !in FAILOVER_STATUSES) throw failure
            } catch (failure: Exception) {
                lastFailure = failure
            }
        }
        throw IOException("No Gemini voice key could complete the request.", lastFailure)
    }

    private fun requestSpeech(key: String, text: String, voiceName: String): UniversalPcmAudio {
        val request = Request.Builder()
            .url(GEMINI_TTS_URL)
            .post(
                JSONObject()
                    .put(
                        "contents",
                        JSONArray().put(
                            JSONObject()
                                .put("role", "user")
                                .put("parts", JSONArray().put(JSONObject().put("text", text))),
                        ),
                    )
                    .put(
                        "generationConfig",
                        JSONObject()
                            .put("responseModalities", JSONArray().put("AUDIO"))
                            .put(
                                "speechConfig",
                                JSONObject().put(
                                    "voiceConfig",
                                    JSONObject().put(
                                        "prebuiltVoiceConfig",
                                        JSONObject().put("voiceName", voiceName),
                                    ),
                                ),
                            ),
                    )
                    .toString()
                    .toRequestBody(JSON_MEDIA_TYPE),
            )
            .header("x-goog-api-key", key)
            .build()
        val call = http.newCall(request)
        activeSpeechCall.set(call)
        return try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw HttpStatusException(response.code, "Gemini voice request failed.")
                }
                val responseJson = JSONObject(response.body?.string().orEmpty())
                val inline = responseJson
                    .optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optJSONObject("inlineData")
                    ?: throw IOException("Gemini returned no voice audio.")
                val mime = inline.optString("mimeType")
                val data = inline.optString("data")
                require(mime.startsWith("audio/") && data.isNotBlank()) {
                    "Gemini returned unsupported voice audio."
                }
                val pcm = android.util.Base64.decode(data, android.util.Base64.NO_WRAP)
                require(pcm.isNotEmpty() && pcm.size % 2 == 0) {
                    "Gemini returned invalid PCM audio."
                }
                val sampleRate = Regex("rate=(\\d+)").find(mime)?.groupValues?.get(1)?.toIntOrNull()
                    ?: DEFAULT_TTS_SAMPLE_RATE
                UniversalPcmAudio(pcm, sampleRate, mime)
            }
        } finally {
            activeSpeechCall.compareAndSet(call, null)
        }
    }

    fun cancelSpeechRequest() {
        activeSpeechCall.getAndSet(null)?.cancel()
    }

    private suspend fun route(
        prompt: String,
        stream: Boolean,
        onSentence: (suspend (String) -> Unit)?,
        inlineImage: InlineImage? = null,
        systemInstruction: String? = null,
    ): String {
        val entries = keyManager.enabledEntries()
        require(keyManager.isEnabled() && entries.isNotEmpty()) {
            "Enable Universal API routing and add an API key."
        }
        var lastFailure: Throwable? = null
        entries.forEach { entry ->
            val key = keyManager.apiKey(entry.id)
            if (key.isNullOrBlank()) return@forEach
            try {
                return request(
                    entry,
                    key,
                    prompt,
                    stream,
                    onSentence,
                    inlineImage,
                    systemInstruction,
                )
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: HttpStatusException) {
                lastFailure = failure
                if (failure.status !in FAILOVER_STATUSES) throw failure
            } catch (failure: Exception) {
                lastFailure = failure
            }
        }
        throw IOException("No enabled API key could complete the request.", lastFailure)
    }

    private suspend fun request(
        entry: ApiKeyEntry,
        key: String,
        prompt: String,
        stream: Boolean,
        onSentence: (suspend (String) -> Unit)?,
        inlineImage: InlineImage?,
        systemInstruction: String?,
    ): String {
        val callRef = AtomicReference<Call?>()
        val job = currentCoroutineContext()[Job]
        val cancellationHandle = job?.invokeOnCompletion { cause ->
            if (cause is CancellationException) callRef.getAndSet(null)?.cancel()
        }
        return try {
            withContext(Dispatchers.IO) {
                currentCoroutineContext().ensureActive()
                val userContent: Any = if (inlineImage == null) {
                    prompt
                } else {
                    JSONArray()
                        .put(JSONObject().put("type", "text").put("text", prompt))
                        .put(
                            JSONObject()
                                .put("type", "image_url")
                                .put(
                                    "image_url",
                                    JSONObject().put(
                                        "url",
                                        "data:${inlineImage.mimeType};base64,${inlineImage.base64}",
                                    ),
                                ),
                        )
                }
                val instruction = systemInstruction ?: if (VoiceResponseFormatter.isExplanationRequest(prompt)) {
                    EXPLAIN_RESPONSE_INSTRUCTION
                } else {
                    SPOKEN_RESPONSE_INSTRUCTION
                }
                val messages = JSONArray()
                    .put(JSONObject().put("role", "system").put("content", instruction))
                    .put(
                        JSONObject()
                            .put("role", "user")
                            .put("content", userContent),
                    )
                val payload = JSONObject()
                    .put("model", entry.model)
                    .put("messages", messages)
                    .put("stream", stream)
                    .toString()
                val request = Request.Builder()
                    .url(entry.baseUrl.trimEnd('/') + "/chat/completions")
                    .header("Authorization", "Bearer $key")
                    .header("Content-Type", JSON_MEDIA_TYPE.toString())
                    .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                    .apply {
                        if (stream) header("Accept", "text/event-stream")
                    }
                    .build()
                val call = http.newCall(request)
                callRef.set(call)
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        throw HttpStatusException(response.code, "API request failed.")
                    }
                    if (stream) readStream(response, onSentence) else {
                        val body = response.body?.string().orEmpty()
                        extractCompleteAnswer(body)
                    }
                }
            }
        } finally {
            cancellationHandle?.dispose()
            callRef.getAndSet(null)?.cancel()
        }
    }

    private suspend fun readStream(
        response: Response,
        onSentence: (suspend (String) -> Unit)?,
    ): String {
        val complete = StringBuilder()
        val readySentences = ArrayDeque<String>()
        val splitter = StreamingTtsManager(readySentences::addLast)
        response.body?.source()?.use { source ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith(SSE_DATA_PREFIX)) continue
                val data = line.removePrefix(SSE_DATA_PREFIX).trim()
                if (data.isEmpty() || data == SSE_DONE) continue
                val delta = extractStreamDelta(data) ?: continue
                complete.append(delta)
                splitter.accept(delta)
                if (onSentence != null) {
                    while (readySentences.isNotEmpty()) onSentence(readySentences.removeFirst())
                }
            }
        }
        splitter.finish()
        if (onSentence != null) {
            while (readySentences.isNotEmpty()) onSentence(readySentences.removeFirst())
        }
        val answer = complete.toString().trim()
        require(answer.isNotBlank()) { "The API returned an empty response." }
        return answer
    }

    private fun extractCompleteAnswer(body: String): String =
        JSONObject(body)
            .getJSONArray("choices")
            .getJSONObject(0)
            .getJSONObject("message")
            .getString("content")
            .trim()

    private fun extractStreamDelta(data: String): String? =
        JSONObject(data)
            .optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("delta")
            ?.optString("content")
            ?.takeIf(String::isNotBlank)

    private fun readInlineImage(uri: Uri): InlineImage {
        val mime = appContext.contentResolver.getType(uri) ?: "image/jpeg"
        require(mime in SUPPORTED_IMAGE_MIME_TYPES) { "Choose a JPEG, PNG, or WebP image." }
        val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IOException("The selected image could not be read.")
        require(bytes.isNotEmpty() && bytes.size <= MAX_IMAGE_BYTES) {
            "The selected image is empty or too large."
        }
        return InlineImage(mime, android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))
    }

    private data class InlineImage(val mimeType: String, val base64: String)

    private class HttpStatusException(val status: Int, message: String) : IOException(message)

    companion object {
        const val SPOKEN_RESPONSE_INSTRUCTION =
            "Answer directly in 1 to 3 short spoken sentences. Never add an introduction, outro, markdown, asterisks, hashes, bullets, emojis, or headings."
        const val EXPLAIN_RESPONSE_INSTRUCTION =
            "Explain clearly in 5 to 8 short spoken sentences using simple language. Use a logical sequence, no intro or outro, and no markdown, asterisks, hashes, bullets, emojis, or headings."
        const val TOOL_RESPONSE_INSTRUCTION =
            "Return only valid JSON with the requested fields. Never use markdown or prose outside the JSON object."
        private const val PREFERENCES = "zero_universal_ai"
        private const val HD_VOICE_ENABLED = "hd_voice_enabled"
        private const val CONNECT_TIMEOUT_SECONDS = 15L
        private const val READ_TIMEOUT_SECONDS = 45L
        private const val WRITE_TIMEOUT_SECONDS = 15L
        private const val GEMINI_TTS_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-preview-tts:generateContent"
        private const val DEFAULT_TTS_SAMPLE_RATE = 24_000
        private const val MAX_TTS_CHARACTERS = 4_000
        private const val MAX_IMAGE_BYTES = 12 * 1024 * 1024
        private const val SSE_DATA_PREFIX = "data:"
        private const val SSE_DONE = "[DONE]"
        private val FAILOVER_STATUSES = setOf(401, 402, 429)
        private val SUPPORTED_IMAGE_MIME_TYPES = setOf("image/jpeg", "image/png", "image/webp")
        private val DEVICE_ACTION_PATTERN = Regex(
            "(?:play|pause|stop|open|send|message|save|remember|call|dial|whatsapp|youtube|music)",
            RegexOption.IGNORE_CASE,
        )
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
