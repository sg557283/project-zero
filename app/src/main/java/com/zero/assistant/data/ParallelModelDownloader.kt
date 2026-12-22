package com.zero.assistant.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

internal object ParallelModelDownloader {
    private const val PARALLEL_THRESHOLD_BYTES = 8L * 1024L * 1024L
    private const val PARALLEL_PARTS = 4
    private const val BUFFER_SIZE = 256 * 1024

    val client: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(Dispatcher().apply {
            maxRequests = 16
            maxRequestsPerHost = 8
        })
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(false)
        .build()

    suspend fun download(
        url: String,
        destination: File,
        expectedSize: Long? = null,
        onProgress: (received: Long, total: Long) -> Unit,
        checkActive: () -> Unit,
        onCallChanged: (Call, active: Boolean) -> Unit,
    ): Long = withContext(Dispatchers.IO) {
        val source = requireNotNull(url.toHttpUrlOrNull()) { "Model download URL is invalid." }
        check(source.isHttps) { "Model download source must use HTTPS." }
        check(destination.parentFile?.isDirectory == true || destination.parentFile?.mkdirs() == true) {
            "Could not create model download cache."
        }
        checkActive()
        currentCoroutineContext().ensureActive()

        val rangeInfo = runCatching { probeRanges(source, checkActive, onCallChanged) }.getOrNull()
        if (rangeInfo != null && rangeInfo.acceptsRanges && rangeInfo.length > PARALLEL_THRESHOLD_BYTES) {
            expectedSize?.let { check(it == rangeInfo.length) { "Downloaded model size did not match the catalog." } }
            try {
                downloadRanges(source, destination, rangeInfo.length, onProgress, checkActive, onCallChanged)
                return@withContext rangeInfo.length
            } catch (failure: UnsupportedRangesException) {
                destination.delete()
            }
        }

        downloadSingleStream(source, destination, expectedSize ?: rangeInfo?.length, onProgress, checkActive, onCallChanged)
    }

    private fun probeRanges(
        source: okhttp3.HttpUrl,
        checkActive: () -> Unit,
        onCallChanged: (Call, Boolean) -> Unit,
    ): RangeInfo? {
        val call = client.newCall(Request.Builder().url(source).head().build())
        onCallChanged(call, true)
        return try {
            call.execute().use { response ->
                if (!response.request.url.isHttps || !response.isSuccessful) return null
                val length = response.header("Content-Length")?.toLongOrNull() ?: return null
                RangeInfo(response.header("Accept-Ranges").equals("bytes", ignoreCase = true), length)
            }
        } finally {
            call.cancel()
            onCallChanged(call, false)
            checkActive()
        }
    }

    private suspend fun downloadRanges(
        source: okhttp3.HttpUrl,
        destination: File,
        total: Long,
        onProgress: (Long, Long) -> Unit,
        checkActive: () -> Unit,
        onCallChanged: (Call, Boolean) -> Unit,
    ) = coroutineScope {
        destination.delete()
        RandomAccessFile(destination, "rw").use { file -> file.setLength(total) }
        val channel = RandomAccessFile(destination, "rw").channel
        val received = AtomicLong(0L)
        try {
            (0 until PARALLEL_PARTS).map { part ->
                async(Dispatchers.IO) {
                    val start = total * part / PARALLEL_PARTS
                    val endExclusive = total * (part + 1) / PARALLEL_PARTS
                    val end = endExclusive - 1L
                    val call = client.newCall(
                        Request.Builder()
                            .url(source)
                            .header("Range", "bytes=$start-$end")
                            .get()
                            .build(),
                    )
                    onCallChanged(call, true)
                    try {
                        call.execute().use { response ->
                            if (!response.request.url.isHttps) throw IOException("Model download redirected away from HTTPS.")
                            val contentRange = "bytes $start-$end/$total"
                            if (response.code != 206 || response.header("Content-Range") != contentRange) {
                                throw UnsupportedRangesException()
                            }
                            val body = requireNotNull(response.body) { "Model server returned an empty range." }
                            val input = BufferedInputStream(body.byteStream(), BUFFER_SIZE)
                            val buffer = ByteArray(BUFFER_SIZE)
                            var position = start
                            var partReceived = 0L
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                checkActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                if (position + count.toLong() > endExclusive) throw IOException("Model range exceeded its requested length.")
                                val bytes = ByteBuffer.wrap(buffer, 0, count)
                                var written = 0
                                while (bytes.hasRemaining()) {
                                    written += channel.write(bytes, position + written.toLong())
                                }
                                position += count.toLong()
                                partReceived += count.toLong()
                                onProgress(received.addAndGet(count.toLong()), total)
                            }
                            if (partReceived != endExclusive - start) throw UnsupportedRangesException()
                        }
                    } finally {
                        call.cancel()
                        onCallChanged(call, false)
                    }
                }
            }.awaitAll()
        } catch (failure: Throwable) {
            destination.delete()
            throw failure
        } finally {
            channel.close()
        }
    }

    private fun downloadSingleStream(
        source: okhttp3.HttpUrl,
        destination: File,
        expectedSize: Long?,
        onProgress: (Long, Long) -> Unit,
        checkActive: () -> Unit,
        onCallChanged: (Call, Boolean) -> Unit,
    ): Long {
        val call = client.newCall(Request.Builder().url(source).get().build())
        onCallChanged(call, true)
        try {
            call.execute().use { response ->
                if (!response.request.url.isHttps) throw IOException("Model download redirected away from HTTPS.")
                if (response.code != 200) throw IOException("Model server returned HTTP ${response.code}.")
                val body = requireNotNull(response.body) { "Model server returned an empty body." }
                val announcedLength = body.contentLength().takeIf { it >= 0L } ?: expectedSize ?: 0L
                if (expectedSize != null && body.contentLength() >= 0L && body.contentLength() != expectedSize) {
                    throw IOException("Downloaded model size did not match the catalog.")
                }
                var received = 0L
                BufferedOutputStream(FileOutputStream(destination), BUFFER_SIZE).use { output ->
                    BufferedInputStream(body.byteStream(), BUFFER_SIZE).use { input ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            checkActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            received += count
                            if (expectedSize != null && received > expectedSize) {
                                throw IOException("Model download exceeded the catalog size.")
                            }
                            output.write(buffer, 0, count)
                            onProgress(received, announcedLength)
                        }
                    }
                }
                if (expectedSize != null && received != expectedSize) {
                    throw IOException("Downloaded model size did not match the catalog.")
                }
                return received
            }
        } finally {
            call.cancel()
            onCallChanged(call, false)
        }
    }

    private data class RangeInfo(val acceptsRanges: Boolean, val length: Long)

    private class UnsupportedRangesException : IOException("Server did not honor byte-range requests.")
}
