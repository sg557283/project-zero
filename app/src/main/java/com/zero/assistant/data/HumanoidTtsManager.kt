package com.zero.assistant.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import com.zero.assistant.core.HumanoidVoiceCatalog
import com.zero.assistant.core.HumanoidVoiceGender
import com.zero.assistant.core.HumanoidVoiceSpec
import com.zero.assistant.core.VoiceModelTransferState
import com.zero.assistant.wakeword.WakeWordModelRepository
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

class HumanoidTtsManager(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val modelRoot = WakeWordModelRepository.ttsRoot(appContext)
    private val cacheRoot = File(appContext.cacheDir, "models/tts")
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadJobs = ConcurrentHashMap<String, Job>()
    private val activeConnections = ConcurrentHashMap<String, Call>()
    private val operationLock = Any()
    private val transferStates = ConcurrentHashMap<String, MutableStateFlow<VoiceModelTransferState>>()
    private val cancelledOperations = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var activeOperationId: String? = null
    @Volatile private var closed = false

    private val mutableActiveVoiceId = MutableStateFlow(
        preferences.getString(ACTIVE_VOICE_ID, null)
            ?.takeIf { id -> HumanoidVoiceCatalog.voice(id)?.let(::isInstalled) == true },
    )
    val activeVoiceId: StateFlow<String?> = mutableActiveVoiceId.asStateFlow()
    private val mutablePreferredGender = MutableStateFlow(
        preferences.getString(PREFERRED_GENDER, null)
            ?.let { value -> HumanoidVoiceGender.entries.firstOrNull { it.name == value } }
            ?: preferences.getString(ACTIVE_VOICE_ID, null)
                ?.let(HumanoidVoiceCatalog::voice)
                ?.gender,
    )
    val preferredGender: StateFlow<HumanoidVoiceGender?> = mutablePreferredGender.asStateFlow()

    fun state(voiceId: String): StateFlow<VoiceModelTransferState> =
        stateFlow(requireVoice(voiceId)).asStateFlow()

    fun isInstalled(voiceId: String): Boolean =
        HumanoidVoiceCatalog.voice(voiceId)?.let(::isInstalled) == true

    fun installedVoices(): List<HumanoidVoiceSpec> =
        HumanoidVoiceCatalog.all.filter { resolveInstalledModelDirectory(it) != null }

    fun modelDirectory(voiceId: String): File? =
        HumanoidVoiceCatalog.voice(voiceId)?.let(::resolveInstalledModelDirectory)

    fun activate(voiceId: String): Boolean {
        val spec = HumanoidVoiceCatalog.voice(voiceId) ?: return false
        if (closed || !isInstalled(spec)) return false
        val saved = preferences.edit().putString(ACTIVE_VOICE_ID, spec.voiceId).commit()
        if (saved) mutableActiveVoiceId.value = spec.voiceId
        return saved
    }

    fun deactivate() {
        preferences.edit().remove(ACTIVE_VOICE_ID).apply()
        mutableActiveVoiceId.value = null
    }

    fun setPreferredGender(gender: HumanoidVoiceGender): Boolean {
        if (closed) return false
        val saved = preferences.edit().putString(PREFERRED_GENDER, gender.name).commit()
        if (saved) mutablePreferredGender.value = gender
        return saved
    }

    fun download(voiceId: String): Boolean {
        val spec = HumanoidVoiceCatalog.voice(voiceId) ?: return false
        return queueDownload(spec, allowInstalled = false)
    }

    fun redownload(voiceId: String): Boolean {
        val spec = HumanoidVoiceCatalog.voice(voiceId) ?: return false
        return queueDownload(spec, allowInstalled = true)
    }

    private fun queueDownload(spec: HumanoidVoiceSpec, allowInstalled: Boolean): Boolean {
        synchronized(operationLock) {
            val state = stateFlow(spec).value
            if (closed || (!allowInstalled && isInstalled(spec)) ||
                state == VoiceModelTransferState.Queued || state is VoiceModelTransferState.Downloading ||
                state is VoiceModelTransferState.Extracting || activeOperationId == spec.voiceId ||
                downloadJobs.containsKey(spec.voiceId)
            ) return false
            cancelledOperations.remove(spec.voiceId)
            stateFlow(spec).value = VoiceModelTransferState.Queued
            val job = downloadScope.launch(start = CoroutineStart.LAZY) {
                if (closed || spec.voiceId in cancelledOperations) {
                    stateFlow(spec).value = VoiceModelTransferState.Cancelled
                } else {
                    stateFlow(spec).value = VoiceModelTransferState.Downloading(0L, spec.archiveSizeBytes)
                    downloadAndInstall(spec)
                }
            }
            downloadJobs[spec.voiceId] = job
            job.invokeOnCompletion { downloadJobs.remove(spec.voiceId, job) }
            job.start()
            return true
        }
    }

    fun cancel(voiceId: String): Boolean {
        val spec = HumanoidVoiceCatalog.voice(voiceId) ?: return false
        val state = stateFlow(spec).value
        val job = downloadJobs[spec.voiceId] ?: return false
        cancelledOperations.add(spec.voiceId)
        activeConnections[spec.voiceId]?.cancel()
        job.cancel()
        stateFlow(spec).value = VoiceModelTransferState.Cancelled
        return true
    }

    fun remove(voiceId: String, onComplete: (Boolean) -> Unit): Boolean {
        val spec = HumanoidVoiceCatalog.voice(voiceId) ?: return false
        synchronized(operationLock) {
            val state = stateFlow(spec).value
            if (closed || activeOperationId == spec.voiceId || downloadJobs.containsKey(spec.voiceId) ||
                state == VoiceModelTransferState.Queued ||
                state is VoiceModelTransferState.Downloading || state is VoiceModelTransferState.Extracting ||
                !modelDirectory(spec).exists() || executor.isShutdown
            ) return false
            activeOperationId = spec.voiceId
            stateFlow(spec).value = VoiceModelTransferState.Removing
            if (mutableActiveVoiceId.value == spec.voiceId) {
                if (!preferences.edit().remove(ACTIVE_VOICE_ID).commit()) {
                    activeOperationId = null
                    stateFlow(spec).value = VoiceModelTransferState.Installed
                    return false
                }
                mutableActiveVoiceId.value = null
            }
            return try {
                executor.execute {
                    val removed = deleteTree(modelDirectory(spec))
                    stateFlow(spec).value = if (removed) {
                        VoiceModelTransferState.Idle
                    } else {
                        VoiceModelTransferState.RemoveFailed("Some voice files could not be removed.")
                    }
                    synchronized(operationLock) { activeOperationId = null }
                    mainHandler.post { onComplete(removed) }
                }
                true
            } catch (_: RejectedExecutionException) {
                activeOperationId = null
                stateFlow(spec).value = VoiceModelTransferState.Installed
                false
            }
        }
    }

    override fun close() {
        closed = true
        downloadJobs.values.forEach(Job::cancel)
        activeConnections.values.forEach(Call::cancel)
        downloadScope.cancel()
        executor.shutdownNow()
    }

    private fun downloadAndInstall(spec: HumanoidVoiceSpec) {
        val cacheFile = File(cacheRoot, "${spec.modelId}.tar.bz2.part")
        val companion = spec.companionAsset
        val companionCacheFile = companion?.let {
            File(cacheRoot, "${spec.modelId}-${it.fileName}.part")
        }
        try {
            val totalDownloadBytes = spec.archiveSizeBytes + (companion?.sizeBytes ?: 0L)
            val requiredBytes = totalDownloadBytes + MIN_FREE_SPACE_BYTES
            check(modelRoot.exists() || modelRoot.mkdirs()) { "Unable to access offline voice storage." }
            check(cacheRoot.exists() || cacheRoot.mkdirs()) { "Unable to access voice download cache." }
            if (StatFs(modelRoot.absolutePath).availableBytes < requiredBytes) {
                error("Not enough free storage. Free at least ${requiredBytes / MIB} MiB and retry.")
            }
            cacheFile.delete()
            companionCacheFile?.delete()
            downloadArchive(spec, cacheFile, totalDownloadBytes)
            if (companion != null && companionCacheFile != null) {
                downloadAsset(
                    spec = spec,
                    url = companion.downloadUrl,
                    expectedSize = companion.sizeBytes,
                    destination = companionCacheFile,
                    receivedOffset = spec.archiveSizeBytes,
                    totalDownloadBytes = totalDownloadBytes,
                )
            }
            checkCancelled(spec.voiceId)
            check(cacheFile.length() == spec.archiveSizeBytes) { "Downloaded archive size did not match the catalog." }
            check(sha256(cacheFile, spec.voiceId) == spec.sha256) { "Downloaded archive checksum did not match the catalog." }
            if (companion != null && companionCacheFile != null) {
                check(companionCacheFile.length() == companion.sizeBytes) {
                    "Downloaded ${companion.fileName} size did not match the catalog."
                }
                check(sha256(companionCacheFile, spec.voiceId) == companion.sha256) {
                    "Downloaded ${companion.fileName} checksum did not match the catalog."
                }
            }
            installArchive(spec, cacheFile, companionCacheFile)
            stateFlow(spec).value = VoiceModelTransferState.Installed
        } catch (_: VoiceDownloadCancelledException) {
            cacheFile.delete()
            companionCacheFile?.delete()
            stateFlow(spec).value = VoiceModelTransferState.Cancelled
        } catch (_: CancellationException) {
            cacheFile.delete()
            companionCacheFile?.delete()
            stateFlow(spec).value = VoiceModelTransferState.Cancelled
        } catch (failure: Exception) {
            cacheFile.delete()
            companionCacheFile?.delete()
            stateFlow(spec).value = if (spec.voiceId in cancelledOperations || closed) {
                VoiceModelTransferState.Cancelled
            } else {
                VoiceModelTransferState.Failed(failure.message ?: "Voice download or installation failed.")
            }
        } finally {
            activeConnections.remove(spec.voiceId)?.cancel()
        }
    }

    private fun downloadArchive(spec: HumanoidVoiceSpec, cacheFile: File, totalDownloadBytes: Long) =
        downloadAsset(
            spec = spec,
            url = spec.downloadUrl,
            expectedSize = spec.archiveSizeBytes,
            destination = cacheFile,
            receivedOffset = 0L,
            totalDownloadBytes = totalDownloadBytes,
        )

    private fun downloadAsset(
        spec: HumanoidVoiceSpec,
        url: String,
        expectedSize: Long,
        destination: File,
        receivedOffset: Long,
        totalDownloadBytes: Long,
    ) {
        val source = requireNotNull(url.toHttpUrlOrNull()) { "Voice model URL is invalid." }
        check(source.isHttps) { "Voice model source must use HTTPS." }
        val call = httpClient.newCall(Request.Builder().url(source).get().build())
        activeConnections[spec.voiceId] = call
        try {
            call.execute().use { response ->
                check(response.request.url.isHttps) { "Voice model redirects must use HTTPS." }
                check(response.code == 200) { "Voice model server returned HTTP ${response.code}." }
                val body = requireNotNull(response.body) { "Voice model server returned an empty body." }
                val announcedLength = body.contentLength()
                if (announcedLength >= 0L) {
                    check(announcedLength == expectedSize) { "Voice model size did not match the catalog." }
                }
                var received = 0L
                BufferedOutputStream(FileOutputStream(destination), IO_BUFFER_SIZE).use { output ->
                    BufferedInputStream(body.byteStream(), IO_BUFFER_SIZE).use { input ->
                        val buffer = ByteArray(IO_BUFFER_SIZE)
                        while (true) {
                            checkCancelled(spec.voiceId)
                            val count = input.read(buffer)
                            if (count < 0) break
                            received += count
                            check(received <= expectedSize) { "Voice model download exceeded the catalog size." }
                            output.write(buffer, 0, count)
                            stateFlow(spec).value = VoiceModelTransferState.Downloading(
                                receivedOffset + received,
                                totalDownloadBytes,
                            )
                        }
                        output.flush()
                    }
                }
            }
        } finally {
            call.cancel()
            activeConnections.remove(spec.voiceId, call)
        }
    }

    private fun installArchive(spec: HumanoidVoiceSpec, archive: File, companionFile: File?) {
        val staging = File(modelRoot, ".${spec.modelId}-${UUID.randomUUID()}.partial")
        val extractedRoot = File(staging, spec.archiveRoot)
        check(staging.mkdir()) { "Unable to create a temporary voice model directory." }
        try {
            extractTarBz2(archive, staging, extractedRoot, spec)
            val modelFolder = staging.walkTopDown()
                .filter(File::isDirectory)
                .firstOrNull { isValidModelDirectory(it, spec, requireCompanionAsset = false) }
                ?: error("The voice archive is missing required model files.")
            if (companionFile != null) {
                val companion = requireNotNull(spec.companionAsset)
                val installedAsset = File(modelFolder, companion.fileName)
                BufferedInputStream(FileInputStream(companionFile), IO_BUFFER_SIZE).use { input ->
                    BufferedOutputStream(FileOutputStream(installedAsset), IO_BUFFER_SIZE).use { output ->
                        input.copyTo(output, IO_BUFFER_SIZE)
                    }
                }
            }
            check(isValidModelDirectory(modelFolder, spec)) {
                "The installed voice model is missing required files."
            }
            check(!closed) { "Voice model manager is closed." }
            val destination = modelDirectory(spec)
            val backup = File(modelRoot, ".${spec.modelId}-${UUID.randomUUID()}.backup")
            if (destination.exists()) check(destination.renameTo(backup)) { "Unable to stage the previous voice files." }
            try {
                check(modelFolder.renameTo(destination)) { "Unable to activate the installed voice model files." }
                deleteTree(backup)
            } catch (failure: Exception) {
                if (backup.exists()) backup.renameTo(destination)
                throw failure
            }
        } finally {
            deleteTree(staging)
            archive.delete()
            companionFile?.delete()
        }
    }

    private fun extractTarBz2(
        archive: File,
        staging: File,
        expectedRoot: File,
        spec: HumanoidVoiceSpec,
    ) {
        var extractedBytes = 0L
        var entries = 0
        BZip2CompressorInputStream(
            BufferedInputStream(FileInputStream(archive), IO_BUFFER_SIZE),
        ).use { bzip ->
            TarArchiveInputStream(bzip).use { tar ->
                while (true) {
                    checkCancelled(spec.voiceId)
                    val entry = tar.nextEntry ?: break
                    entries++
                    stateFlow(spec).value = VoiceModelTransferState.Extracting(entries, extractedBytes)
                    check(entries <= MAX_ARCHIVE_ENTRIES) { "Voice archive contains too many files." }
                    check(!entry.isSymbolicLink && !entry.isLink && !entry.isSparse) {
                        "Voice archive contains an unsupported link."
                    }
                    val segments = safeSegments(entry.name, expectedRoot.name)
                    if (segments.isEmpty()) continue
                    val target = segments.fold(expectedRoot) { parent, segment -> File(parent, segment) }
                    val canonical = target.canonicalFile
                    val rootPath = expectedRoot.canonicalPath + File.separator
                    check(canonical.path == expectedRoot.canonicalPath || canonical.path.startsWith(rootPath)) {
                        "Voice archive contains an unsafe path."
                    }
                    if (entry.isDirectory) {
                        check(canonical.mkdirs() || canonical.isDirectory) { "Unable to create a voice model directory." }
                    } else {
                        check(entry.isFile) { "Voice archive contains an unsupported file type." }
                        check(canonical.parentFile?.let { it.mkdirs() || it.isDirectory } == true) {
                            "Unable to create a voice model file directory."
                        }
                        BufferedOutputStream(FileOutputStream(canonical), IO_BUFFER_SIZE).use { output ->
                            val buffer = ByteArray(IO_BUFFER_SIZE)
                            while (true) {
                                checkCancelled(spec.voiceId)
                                val count = tar.read(buffer)
                                if (count < 0) break
                                extractedBytes += count
                                check(extractedBytes <= MAX_EXTRACTED_BYTES) {
                                    "Voice archive exceeds the extraction limit."
                                }
                                output.write(buffer, 0, count)
                                stateFlow(spec).value = VoiceModelTransferState.Extracting(entries, extractedBytes)
                            }
                        }
                    }
                }
            }
        }
        check(expectedRoot.isDirectory && expectedRoot.parentFile == staging) { "Voice archive root is invalid." }
    }

    private fun safeSegments(entryName: String, expectedRoot: String): List<String> {
        check(entryName.isNotBlank() && '\u0000' !in entryName && '\\' !in entryName) {
            "Voice archive contains an unsafe path."
        }
        check(!entryName.startsWith('/') && !Regex("^[A-Za-z]:").containsMatchIn(entryName)) {
            "Voice archive contains an absolute path."
        }
        val segments = entryName.split('/').filter { it.isNotEmpty() }
        check(segments.isNotEmpty() && segments.none { it == "." || it == ".." }) {
            "Voice archive contains an unsafe path."
        }
        check(segments.first() == expectedRoot) { "Voice archive has an unexpected root." }
        return segments.drop(1)
    }

    private fun isInstalled(spec: HumanoidVoiceSpec): Boolean =
        resolveInstalledModelDirectory(spec) != null

    private fun resolveInstalledModelDirectory(spec: HumanoidVoiceSpec): File? {
        val installedRoot = modelDirectory(spec)
        if (isValidModelDirectory(installedRoot, spec)) return installedRoot
        if (!modelRoot.isDirectory) return null

        val expectedModelName = when (spec.engine) {
            com.zero.assistant.core.HumanoidVoiceEngine.Piper ->
                "${spec.modelId.removePrefix("vits-piper-")}.onnx"
            com.zero.assistant.core.HumanoidVoiceEngine.Matcha -> "model-steps-3.onnx"
        }
        val rootPath = modelRoot.canonicalPath + File.separator
        val modelFiles = modelRoot.walkTopDown()
            .filter { it.isFile && it.name.equals(expectedModelName, ignoreCase = true) }
        for (modelFile in modelFiles) {
            var candidate = modelFile.parentFile
            while (candidate != null && candidate.canonicalPath.startsWith(rootPath)) {
                if (isValidModelDirectory(candidate, spec)) return candidate
                candidate = candidate.parentFile
            }
        }
        return null
    }

    private fun isValidModelDirectory(
        directory: File,
        spec: HumanoidVoiceSpec,
        requireCompanionAsset: Boolean = true,
    ): Boolean {
        val files = directory.walkTopDown().filter(File::isFile).toList()
        val onnxFiles = files.filter { it.extension.equals("onnx", ignoreCase = true) && it.length() > 0L }
        val modelPresent = when (spec.engine) {
            com.zero.assistant.core.HumanoidVoiceEngine.Piper -> onnxFiles.isNotEmpty()
            com.zero.assistant.core.HumanoidVoiceEngine.Matcha ->
                files.any { it.name.equals("model-steps-3.onnx", ignoreCase = true) && it.length() > 0L } &&
                    (!requireCompanionAsset ||
                        spec.companionAsset?.let {
                            files.any { asset ->
                                asset.name.equals(it.fileName, ignoreCase = true) && asset.length() > 0L
                            }
                        } == true)
        }
        return directory.isDirectory &&
            modelPresent &&
            files.any { it.name.equals("tokens.txt", ignoreCase = true) && it.length() > 0L } &&
            SherpaTtsModelFilesResolver.hasEspeakData(appContext, directory)
    }

    private fun modelDirectory(spec: HumanoidVoiceSpec): File = File(modelRoot, spec.modelId)

    private fun stateFlow(spec: HumanoidVoiceSpec): MutableStateFlow<VoiceModelTransferState> =
        transferStates.getOrPut(spec.voiceId) {
            MutableStateFlow(
                when {
                    isInstalled(spec) -> VoiceModelTransferState.Installed
                    modelDirectory(spec).exists() ->
                        VoiceModelTransferState.RemoveFailed("The installed voice files are incomplete.")
                    else -> VoiceModelTransferState.Idle
                },
            )
        }

    private fun requireVoice(voiceId: String): HumanoidVoiceSpec =
        requireNotNull(HumanoidVoiceCatalog.voice(voiceId)) { "Unknown humanoid voice: $voiceId" }

    private fun sha256(file: File, voiceId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                checkCancelled(voiceId)
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun checkCancelled(voiceId: String) {
        if (voiceId in cancelledOperations || closed) {
            throw VoiceDownloadCancelledException()
        }
    }

    private fun deleteTree(file: File): Boolean {
        if (!file.exists()) return true
        return try {
            file.walkBottomUp().all { it.delete() }
        } catch (_: SecurityException) {
            false
        }
    }

    private class VoiceDownloadCancelledException : Exception()

    companion object {
        private const val PREFERENCES = "zero_humanoid_tts"
        private const val ACTIVE_VOICE_ID = "active_voice_id"
        private const val PREFERRED_GENDER = "preferred_gender"
        private const val MIB = 1024L * 1024L
        private const val MIN_FREE_SPACE_BYTES = 64L * MIB
        private const val MAX_EXTRACTED_BYTES = 256L * MIB
        private const val MAX_ARCHIVE_ENTRIES = 20_000
        private const val IO_BUFFER_SIZE = 65_536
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
    }
}
