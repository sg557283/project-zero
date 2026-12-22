package com.zero.assistant.stt

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineStream
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.zero.assistant.audio.PipelineSpeechToText
import com.zero.assistant.core.ModelTransferState
import com.zero.assistant.wakeword.WakeWordModelRepository
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FileInputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

data class SttModelSpec(
    val id: String,
    val name: String,
    val language: String,
    val sizeLabel: String,
    val downloadUrl: String,
)

sealed interface SttLoadState {
    data object Idle : SttLoadState
    data class Loading(val modelId: String) : SttLoadState
    data class Ready(val modelId: String) : SttLoadState
    data class Failed(val modelId: String, val message: String) : SttLoadState
}

class ZeroSttManager(context: Context) : PipelineSpeechToText, AutoCloseable {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val modelRoot = WakeWordModelRepository.sttRoot(appContext)
    private val cacheRoot = File(appContext.cacheDir, "models/stt")
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadJobs = ConcurrentHashMap<String, Job>()
    private val downloadCalls = ConcurrentHashMap<String, Call>()
    private val downloadLock = Any()
    private val mutableStates = MutableStateFlow<Map<String, ModelTransferState>>(emptyMap())
    val states: StateFlow<Map<String, ModelTransferState>> = mutableStates.asStateFlow()
    private val mutableActiveModelId = MutableStateFlow<String?>(
        preferences.getString(ACTIVE_MODEL, null)
            ?.takeIf { modelDirectory(it).isDirectory },
    )
    val activeModelId: StateFlow<String?> = mutableActiveModelId.asStateFlow()
    private val mutableLoadState = MutableStateFlow<SttLoadState>(SttLoadState.Idle)
    val modelLoadState: StateFlow<SttLoadState> = mutableLoadState.asStateFlow()
    private var activeRuntime: Runtime? = null
    private var activeRuntimeModelId: String? = null
    private var activeAudioRecord: AudioRecord? = null
    private var captureThread: Thread? = null
    private val active = AtomicBoolean(false)
    @Volatile private var closed = false

    val catalog: List<SttModelSpec> = listOf(
        SttModelSpec(
            id = "sherpa-onnx-streaming-zipformer-en-20M-2023-02-17",
            name = "English real-time Zipformer",
            language = "English",
            sizeLabel = "128 MB",
            downloadUrl =
                "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/" +
                    "sherpa-onnx-streaming-zipformer-en-20M-2023-02-17.tar.bz2",
        ),
        SttModelSpec(
            id = "sherpa-onnx-whisper-tiny",
            name = "Hindi + English Whisper Tiny",
            language = "Hindi / English",
            sizeLabel = "75 MB",
            downloadUrl =
                "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/" +
                    "sherpa-onnx-whisper-tiny.tar.bz2",
        ),
        SttModelSpec(
            id = "sherpa-onnx-whisper-base",
            name = "Hindi + English Whisper Base",
            language = "Hindi / English",
            sizeLabel = "140 MB",
            downloadUrl =
                "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/" +
                    "sherpa-onnx-whisper-base.tar.bz2",
        ),
    )

    init {
        mutableStates.value = catalog.associate { spec ->
            spec.id to if (validateModelDirectory(modelDirectory(spec.id), spec.id)) {
                ModelTransferState.Installed
            } else {
                ModelTransferState.Idle
            }
        }
    }

    fun download(modelId: String): Boolean {
        val spec = catalog.firstOrNull { it.id == modelId } ?: return false
        return queueDownload(spec, redownload = false)
    }

    fun redownload(modelId: String): Boolean {
        val spec = catalog.firstOrNull { it.id == modelId } ?: return false
        return queueDownload(spec, redownload = true)
    }

    private fun queueDownload(spec: SttModelSpec, redownload: Boolean): Boolean = synchronized(downloadLock) {
        val state = mutableStates.value[spec.id]
        if (closed || downloadJobs.containsKey(spec.id) ||
            (!redownload && validateModelDirectory(modelDirectory(spec.id), spec.id)) ||
            state == ModelTransferState.Queued || state is ModelTransferState.Downloading ||
            state is ModelTransferState.Extracting
        ) return@synchronized false

        updateTransferState(spec.id, ModelTransferState.Queued)
        val job = downloadScope.launch(start = CoroutineStart.LAZY) {
            try {
                if (redownload && modelDirectory(spec.id).exists() &&
                    !modelDirectory(spec.id).deleteRecursively()
                ) {
                    updateTransferState(
                        spec.id,
                        ModelTransferState.Failed("Could not remove the previous STT model."),
                    )
                } else if (closed) {
                    updateTransferState(spec.id, ModelTransferState.Cancelled)
                } else {
                    updateTransferState(
                        spec.id,
                        ModelTransferState.Downloading(0L, expectedArchiveBytes(spec)),
                    )
                    downloadAndInstall(spec)
                }
            } catch (failure: CancellationException) {
                updateTransferState(spec.id, ModelTransferState.Cancelled)
            } catch (failure: Exception) {
                updateTransferState(
                    spec.id,
                    ModelTransferState.Failed(failure.message ?: "STT model download failed."),
                )
            }
        }
        downloadJobs[spec.id] = job
        job.invokeOnCompletion { downloadJobs.remove(spec.id, job) }
        job.start()
        true
    }

    fun activate(modelId: String): Boolean {
        if (closed || !validateModelDirectory(modelDirectory(modelId), modelId)) return false
        mutableLoadState.value = SttLoadState.Loading(modelId)
        return try {
            releaseRuntime()
            activeRuntime = createRuntime(modelDirectory(modelId), modelId)
            activeRuntimeModelId = modelId
            preferences.edit().putString(ACTIVE_MODEL, modelId).commit().also { saved ->
                if (saved) mutableActiveModelId.value = modelId
            }
            mutableLoadState.value = SttLoadState.Ready(modelId)
            true
        } catch (failure: Throwable) {
            mutableLoadState.value = SttLoadState.Failed(
                modelId,
                failure.message ?: "STT model could not be loaded.",
            )
            false
        }
    }

    fun currentActiveModelId(): String? = mutableActiveModelId.value

    fun diagnosticModelDirectory(): File? =
        mutableActiveModelId.value?.let { id ->
            modelDirectory(id).takeIf { validateModelDirectory(it, id) }
        }

    fun hasVerifiedInstalledModel(): Boolean =
        verifiedInstalledModelId() != null

    fun verifiedInstalledModelId(): String? {
        mutableActiveModelId.value?.let { id ->
            if (validateModelDirectory(modelDirectory(id), id)) return id
        }
        return catalog.firstOrNull { spec ->
            validateModelDirectory(modelDirectory(spec.id), spec.id)
        }?.id
    }

    fun loadActiveModel(onComplete: (Result<Unit>) -> Unit) {
        val modelId = mutableActiveModelId.value
        if (modelId == null) {
            onComplete(Result.failure(IllegalStateException("Select a downloaded STT model.")))
            return
        }
        executor.execute {
            val result = runCatching {
                check(activate(modelId)) { "STT model could not be activated." }
            }
            onComplete(result)
        }
    }

    fun installedStorageLabel(): String =
        "%.1f MiB".format(
            catalog.sumOf { spec ->
                modelDirectory(spec.id).walkTopDown()
                    .filter(File::isFile)
                    .sumOf(File::length)
            } / MIB.toDouble(),
        )

    override fun start(onResult: (String) -> Unit, onFailure: (String) -> Unit) {
        if (active.getAndSet(true)) return
        try {
            val modelId = verifiedInstalledModelId()
                ?: throw IllegalStateException("No verified offline Sherpa STT model is installed.")
            if (activeRuntimeModelId != modelId) {
                check(activate(modelId)) { "STT model could not be activated." }
            }
            val runtime = requireNotNull(activeRuntime)
            startCapture(runtime, onResult, onFailure)
        } catch (failure: Throwable) {
            active.set(false)
            onFailure(failure.message ?: "STT could not start.")
        }
    }

    override fun stop() {
        active.set(false)
        runCatching { activeAudioRecord?.stop() }
        runCatching { activeAudioRecord?.release() }
        activeAudioRecord = null
        captureThread = null
    }

    override fun release() {
        stop()
        releaseRuntime()
    }

    override fun close() {
        if (closed) return
        closed = true
        downloadCalls.values.forEach(Call::cancel)
        downloadJobs.values.forEach(Job::cancel)
        downloadScope.cancel()
        release()
        executor.shutdownNow()
    }

    private fun downloadAndInstall(spec: SttModelSpec) {
        val archive = File(cacheRoot, "${spec.id}.tar.bz2.part")
        try {
            check(cacheRoot.exists() || cacheRoot.mkdirs()) { "Could not create STT cache." }
            check(!closed) { "STT model manager is closed." }
            val source = requireNotNull(spec.downloadUrl.toHttpUrlOrNull()) { "STT model URL is invalid." }
            check(source.isHttps) { "STT model source must use HTTPS." }
            val call = httpClient.newCall(Request.Builder().url(source).get().build())
            downloadCalls[spec.id] = call
            call.execute().use { response ->
                check(response.request.url.isHttps) { "STT model redirects must use HTTPS." }
                check(response.code == 200) { "STT model server returned HTTP ${response.code}." }
                val body = requireNotNull(response.body) { "STT model server returned an empty body." }
                val totalBytes = body.contentLength().takeIf { it > 0L }
                    ?: expectedArchiveBytes(spec)
                var receivedBytes = 0L
                BufferedInputStream(body.byteStream(), IO_BUFFER_SIZE).use { input ->
                        BufferedOutputStream(FileOutputStream(archive), IO_BUFFER_SIZE).use { output ->
                            val buffer = ByteArray(IO_BUFFER_SIZE)
                        while (true) {
                            check(!closed) { "STT model manager is closed." }
                            val count = input.read(buffer)
                            if (count < 0) break
                            receivedBytes += count
                            output.write(buffer, 0, count)
                            updateTransferState(
                                spec.id,
                                ModelTransferState.Downloading(receivedBytes, totalBytes),
                            )
                        }
                    }
                }
            }
            extractArchive(spec, archive)
            archive.delete()
            updateTransferState(spec.id, ModelTransferState.Installed)
        } catch (failure: CancellationException) {
            updateTransferState(spec.id, ModelTransferState.Cancelled)
        } catch (failure: Exception) {
            updateTransferState(
                spec.id,
                if (closed) ModelTransferState.Cancelled else
                    ModelTransferState.Failed(failure.message ?: "STT model download failed."),
            )
        } finally {
            downloadCalls.remove(spec.id)?.cancel()
            archive.delete()
        }
    }

    private fun extractArchive(spec: SttModelSpec, archive: File) {
        val staging = File(modelRoot, ".${spec.id}.partial")
        check(staging.exists() || staging.mkdirs()) { "Could not create STT staging directory." }
        try {
            var entriesProcessed = 0
            var extractedBytes = 0L
            val bufferedArchive = BufferedInputStream(FileInputStream(archive), IO_BUFFER_SIZE)
            val bzip = BZip2CompressorInputStream(bufferedArchive)
            TarArchiveInputStream(bzip).use { tar ->
                while (true) {
                    val entry = tar.nextTarEntry ?: break
                    entriesProcessed++
                    updateTransferState(spec.id, ModelTransferState.Extracting(entriesProcessed, 0L))
                    if (entry.isDirectory) continue
                    val destination = File(staging, entry.name)
                    val canonical = destination.canonicalPath
                    check(canonical.startsWith(staging.canonicalPath + File.separator)) {
                        "STT archive contains an unsafe path."
                    }
                    check(destination.parentFile?.exists() == true ||
                        destination.parentFile?.mkdirs() == true) { "Could not create model directory." }
                    BufferedOutputStream(FileOutputStream(destination), IO_BUFFER_SIZE).use { output ->
                        val buffer = ByteArray(IO_BUFFER_SIZE)
                        while (true) {
                            check(!closed) { "STT model manager is closed." }
                            val count = tar.read(buffer)
                            if (count < 0) break
                            extractedBytes += count
                            output.write(buffer, 0, count)
                            updateTransferState(
                                spec.id,
                                ModelTransferState.Extracting(entriesProcessed, extractedBytes),
                            )
                        }
                    }
                }
            }
            val destination = modelDirectory(spec.id)
            check(validateModelDirectory(staging, spec.id)) { "STT archive is missing required model files." }
            if (destination.exists()) destination.deleteRecursively()
            check(staging.renameTo(destination)) { "Could not activate STT model." }
        } finally {
            if (staging.exists()) staging.deleteRecursively()
        }
    }

    private fun validateModelDirectory(directory: File, modelId: String): Boolean {
        val files = directory.walkTopDown().filter(File::isFile).toList()
        val tokens = files.firstOrNull { it.name == "tokens.txt" }
        val encoders = files.filter { it.name.contains("encoder", ignoreCase = true) && it.extension == "onnx" }
        val decoders = files.filter { it.name.contains("decoder", ignoreCase = true) && it.extension == "onnx" }
        if (tokens == null || tokens.length() <= 0L ||
            encoders.none { it.length() > 0L } ||
            decoders.none { it.length() > 0L }
        ) return false
        if (modelId.contains("streaming")) {
            return files.any {
                it.name.contains("joiner", ignoreCase = true) &&
                    it.extension == "onnx" && it.length() > 0L
            }
        }
        return true
    }

    private fun createRuntime(directory: File, modelId: String): Runtime {
        val files = directory.walkTopDown().filter(File::isFile).toList()
        val tokens = files.firstOrNull { it.name == "tokens.txt" }
            ?: error("STT tokens.txt is missing.")
        val encoder = files.firstOrNull {
            it.name.contains("encoder", ignoreCase = true) && it.extension == "onnx"
        } ?: error("STT encoder model is missing.")
        val decoder = files.firstOrNull {
            it.name.contains("decoder", ignoreCase = true) && it.extension == "onnx"
        } ?: error("STT decoder model is missing.")
        return if (modelId.contains("streaming")) {
            val joiner = files.firstOrNull {
                it.name.contains("joiner", ignoreCase = true) && it.extension == "onnx"
            } ?: error("STT joiner model is missing.")
            StreamingRuntime(
                OnlineRecognizer(
                    null,
                    OnlineRecognizerConfig(
                        featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                        modelConfig = OnlineModelConfig(
                            transducer = OnlineTransducerModelConfig(
                                encoder = encoder.absolutePath,
                                decoder = decoder.absolutePath,
                                joiner = joiner.absolutePath,
                            ),
                            tokens = tokens.absolutePath,
                            numThreads = 2,
                            provider = "cpu",
                        ),
                        enableEndpoint = true,
                        decodingMethod = "greedy_search",
                        maxActivePaths = 4,
                    ),
                ),
            )
        } else {
            OfflineRuntime(
                OfflineRecognizer(
                    null,
                    OfflineRecognizerConfig(
                        featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                        modelConfig = OfflineModelConfig(
                            whisper = OfflineWhisperModelConfig(
                                encoder = encoder.absolutePath,
                                decoder = decoder.absolutePath,
                                language = "",
                                task = "transcribe",
                                tailPaddings = 1000,
                            ),
                            tokens = tokens.absolutePath,
                            numThreads = 2,
                            provider = "cpu",
                        ),
                        decodingMethod = "greedy_search",
                    ),
                ),
            )
        }
    }

    private fun startCapture(
        runtime: Runtime,
        onResult: (String) -> Unit,
        onFailure: (String) -> Unit,
    ) {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        check(minBuffer > 0) { "Microphone buffer is unavailable." }
        val record = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuffer * 4,
        )
        check(record.state == AudioRecord.STATE_INITIALIZED) { "Microphone could not be initialized." }
        activeAudioRecord = record
        captureThread = Thread({
            try {
                record.startRecording()
                val frame = ShortArray(FRAME_SIZE)
                when (runtime) {
                    is StreamingRuntime -> captureStreaming(runtime, record, frame, onResult)
                    is OfflineRuntime -> captureOffline(runtime, record, frame, onResult)
                }
            } catch (failure: Exception) {
                onFailure(failure.message ?: "STT capture failed.")
            } finally {
                active.set(false)
                runCatching { record.stop() }
                runCatching { record.release() }
                activeAudioRecord = null
            }
        }, "ZERO-STT").apply { start() }
    }

    private fun captureStreaming(
        runtime: StreamingRuntime,
        record: AudioRecord,
        frame: ShortArray,
        onResult: (String) -> Unit,
    ) {
        val stream = runtime.recognizer.createStream()
        try {
            while (active.get()) {
                val count = record.read(frame, 0, frame.size)
                if (count <= 0) continue
                stream.acceptWaveform(frame.take(count).map { it / 32768f }.toFloatArray(), SAMPLE_RATE)
                while (runtime.recognizer.isReady(stream)) runtime.recognizer.decode(stream)
                if (runtime.recognizer.isEndpoint(stream)) {
                    val text = runtime.recognizer.getResult(stream).text.trim()
                    runtime.recognizer.reset(stream)
                    if (text.isNotBlank()) {
                        onResult(text)
                        return
                    }
                }
            }
        } finally {
            stream.release()
        }
    }

    private fun captureOffline(
        runtime: OfflineRuntime,
        record: AudioRecord,
        frame: ShortArray,
        onResult: (String) -> Unit,
    ) {
        val stream = runtime.recognizer.createStream()
        val samples = ArrayList<Float>()
        val started = SystemClock.elapsedRealtime()
        try {
            while (active.get() && SystemClock.elapsedRealtime() - started < MAX_OFFLINE_CAPTURE_MS) {
                val count = record.read(frame, 0, frame.size)
                if (count <= 0) continue
                repeat(count) { index -> samples += frame[index] / 32768f }
            }
            stream.acceptWaveform(samples.toFloatArray(), SAMPLE_RATE)
            runtime.recognizer.decode(stream)
            val text = runtime.recognizer.getResult(stream).text.trim()
            onResult(text)
        } finally {
            stream.release()
        }
    }

    private fun releaseRuntime() {
        activeRuntime?.close()
        activeRuntime = null
        activeRuntimeModelId = null
    }

    private fun modelDirectory(modelId: String): File = File(modelRoot, modelId)

    private fun updateTransferState(modelId: String, state: ModelTransferState) {
        mutableStates.update { current -> current + (modelId to state) }
    }

    private fun expectedArchiveBytes(spec: SttModelSpec): Long =
        (spec.sizeLabel.substringBefore(' ').toDoubleOrNull() ?: 0.0).let {
            (it * MIB).toLong()
        }

    private sealed interface Runtime : AutoCloseable

    private class StreamingRuntime(val recognizer: OnlineRecognizer) : Runtime {
        override fun close() = recognizer.release()
    }

    private class OfflineRuntime(val recognizer: OfflineRecognizer) : Runtime {
        override fun close() = recognizer.release()
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME_SIZE = 512
        private const val PREFERENCES = "zero_stt"
        private const val ACTIVE_MODEL = "active_model"
        private val httpClient = OkHttpClient.Builder()
            .dispatcher(okhttp3.Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 16
            })
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(false)
            .build()
        private const val MAX_OFFLINE_CAPTURE_MS = 12_000L
        private const val MIB = 1024L * 1024L
        private const val IO_BUFFER_SIZE = 65_536
    }
}
