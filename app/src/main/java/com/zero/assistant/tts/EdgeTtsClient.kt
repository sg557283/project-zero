package com.zero.assistant.tts

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString

class EdgeTtsClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    fun synthesize(
        text: String,
        voiceName: String,
        pitch: String = "0%",
        rate: String = "+0%",
    ): ByteArray {
        require(text.isNotBlank()) { "Edge-TTS text is empty." }
        val result = AtomicReference<ByteArray?>()
        val failure = AtomicReference<Throwable?>()
        val complete = CountDownLatch(1)
        val audio = ByteArrayOutputStream()
        val connectionId = UUID.randomUUID().toString().replace("-", "")
        val request = Request.Builder()
            .url("$EDGE_WSS?TrustedClientToken=$TRUSTED_TOKEN&ConnectionId=$connectionId")
            .header("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckhndhapmp")
            .header("User-Agent", EDGE_USER_AGENT)
            .build()
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(configMessage())
                webSocket.send(ssmlMessage(text, voiceName, pitch, rate))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (text.contains("Path:turn.end")) {
                    result.set(audio.toByteArray())
                    complete.countDown()
                    webSocket.close(1000, null)
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val data = bytes.toByteArray()
                if (data.size < 2) return
                val headerLength = ((data[0].toInt() and 0xff) shl 8) or
                    (data[1].toInt() and 0xff)
                val audioStart = 2 + headerLength
                if (data.size > audioStart) {
                    audio.write(data, audioStart, data.size - audioStart)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                failure.set(t)
                complete.countDown()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (result.get() == null && failure.get() == null) {
                    failure.set(IOException("Edge-TTS connection closed before audio completed."))
                }
                complete.countDown()
            }
        }
        val socket = http.newWebSocket(request, listener)
        check(complete.await(45, TimeUnit.SECONDS)) { "Edge-TTS timed out." }
        socket.cancel()
        failure.get()?.let { throw IOException("Edge-TTS synthesis failed.", it) }
        val bytes = result.get() ?: throw IOException("Edge-TTS returned no audio.")
        check(bytes.isNotEmpty()) { "Edge-TTS returned empty audio." }
        return bytes
    }

    private fun configMessage(): String =
        "X-Timestamp:${timestamp()}\r\n" +
            "Content-Type:application/json; charset=utf-8\r\n" +
            "Path:speech.config\r\n\r\n" +
            "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{\"sentenceBoundaryEnabled\":\"false\"," +
            "\"wordBoundaryEnabled\":\"true\"},\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}"

    private fun ssmlMessage(
        text: String,
        voiceName: String,
        pitch: String,
        rate: String,
    ): String =
        "X-Timestamp:${timestamp()}\r\n" +
            "Content-Type:application/ssml+xml\r\n" +
            "Path:ssml\r\n\r\n" +
            "<speak version=\"1.0\" xmlns=\"http://www.w3.org/2001/10/synthesis\" xml:lang=\"en-US\">" +
            "<voice name=\"$voiceName\">" +
            "<prosody pitch=\"$pitch\" rate=\"$rate\">${escapeXml(text)}</prosody>" +
            "</voice></speak>"

    private fun escapeXml(text: String): String =
        text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

    private fun timestamp(): String =
        java.time.Instant.now().toString().replace("Z", "GMT")

    companion object {
        private const val EDGE_WSS =
            "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1"
        private const val TRUSTED_TOKEN =
            "6A5AA1D4EAFF4E9FB5E4C10B7F8F21E94A4D6B5B3CCAFF75AE7B67C2E1FCD0E"
        private const val EDGE_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
