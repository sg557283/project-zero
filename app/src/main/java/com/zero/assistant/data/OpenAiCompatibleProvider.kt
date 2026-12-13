package com.zero.assistant.data

import com.zero.assistant.core.AiProviderContract
import com.zero.assistant.core.StreamingTtsManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicReference

interface AssistantAiProvider {
    suspend fun answer(prompt: String): String

    suspend fun streamAnswer(prompt: String, onSentence: suspend (String) -> Unit): String {
        val sentences = mutableListOf<String>()
        val splitter = StreamingTtsManager { sentences.add(it) }
        val response = answer(prompt)
        splitter.accept(response)
        splitter.finish()
        sentences.forEach { onSentence(it) }
        return response
    }
}

class OpenAiCompatibleProvider(
    private val endpoint: String,
    private val model: String,
    private val apiKey: String,
) : AssistantAiProvider {
    override suspend fun answer(prompt: String): String = request(prompt, stream = false, onSentence = {})

    override suspend fun streamAnswer(prompt: String, onSentence: suspend (String) -> Unit): String =
        request(prompt, stream = true, onSentence = onSentence)

    private suspend fun request(
        prompt: String,
        stream: Boolean,
        onSentence: suspend (String) -> Unit,
    ): String {
        require(AiProviderContract.validHttpsEndpoint(endpoint)) { "The configured provider endpoint is not a valid HTTPS URL." }
        require(model.isNotBlank() && apiKey.isNotBlank() && prompt.isNotBlank()) { "Online AI configuration is incomplete." }
        val connectionRef = AtomicReference<HttpURLConnection?>()
        val job = currentCoroutineContext()[kotlinx.coroutines.Job]
        val cancellationHandle = job?.invokeOnCompletion { cause ->
            if (cause is CancellationException) connectionRef.getAndSet(null)?.disconnect()
        }
        return try {
            withContext(Dispatchers.IO) {
                currentCoroutineContext().ensureActive()
                val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = false
                    doOutput = true
                    setRequestProperty("Authorization", "Bearer $apiKey")
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    if (stream) setRequestProperty("Accept", "text/event-stream")
                }
                connectionRef.set(connection)
                try {
                    val payload = JSONObject()
                        .put("model", model)
                        .put(
                            "messages",
                            JSONArray()
                                .put(JSONObject().put("role", "system").put("content", SPOKEN_RESPONSE_INSTRUCTION))
                                .put(JSONObject().put("role", "user").put("content", prompt)),
                        )
                        .put("stream", stream)
                        .toString()
                    connection.outputStream.use { it.write(payload.toByteArray(StandardCharsets.UTF_8)) }
                    currentCoroutineContext().ensureActive()
                    val status = connection.responseCode
                    if (status !in 200..299) throw providerError(status)
                    val responseText = if (stream) {
                        readStream(connection, onSentence)
                    } else {
                        connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                            .let(::extractCompleteAnswer)
                    }
                    val answer = responseText.trim()
                    if (answer.isBlank()) throw IOException("The provider returned an empty response.")
                    answer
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

    private suspend fun readStream(
        connection: HttpURLConnection,
        onSentence: suspend (String) -> Unit,
    ): String {
        val completeAnswer = StringBuilder()
        val readySentences = java.util.ArrayDeque<String>()
        val sentenceSplitter = StreamingTtsManager(readySentences::addLast)
        connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val line = reader.readLine() ?: break
                if (!line.startsWith(SSE_DATA_PREFIX)) continue
                val data = line.removePrefix(SSE_DATA_PREFIX).trim()
                if (data == SSE_DONE || data.isEmpty()) continue
                val content = extractStreamDelta(data) ?: continue
                completeAnswer.append(content)
                sentenceSplitter.accept(content)
                while (readySentences.isNotEmpty()) onSentence(readySentences.removeFirst())
            }
        }
        sentenceSplitter.finish()
        while (readySentences.isNotEmpty()) onSentence(readySentences.removeFirst())
        val answer = completeAnswer.toString().trim()
        if (answer.isBlank()) throw IOException("The provider returned an empty response.")
        return answer
    }

    private fun extractCompleteAnswer(responseText: String): String =
        JSONObject(responseText)
            .getJSONArray("choices")
            .getJSONObject(0)
            .getJSONObject("message")
            .getString("content")

    private fun extractStreamDelta(data: String): String? {
        val delta = JSONObject(data)
            .optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("delta")
            ?.opt("content")
        return when (delta) {
            is String -> delta
            is JSONArray -> buildString {
                for (index in 0 until delta.length()) {
                    val part = delta.optJSONObject(index)?.optString("text").orEmpty()
                    append(part)
                }
            }
            else -> null
        }
    }

    private fun providerError(status: Int): IOException = when (status) {
        401, 403 -> IOException("The provider rejected the API key. Check its permissions in Settings.")
        429 -> IOException("The provider rate limit was reached. Try again later.")
        in 500..599 -> IOException("The provider is temporarily unavailable (HTTP $status).")
        else -> IOException("The provider request failed (HTTP $status).")
    }

    private companion object {
        const val SSE_DATA_PREFIX = "data:"
        const val SSE_DONE = "[DONE]"
        const val CONNECT_TIMEOUT_MS = 8_000
        const val READ_TIMEOUT_MS = 25_000
        const val SPOKEN_RESPONSE_INSTRUCTION =
            "Respond in 1 to 2 short, natural spoken sentences. Never use markdown, bullet points, asterisks, or emojis."
    }
}