package com.zero.assistant.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.zero.assistant.R
import com.zero.assistant.core.AssistantIntent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.util.UUID

class BookmarkedAudioRecorder(context: Context) {
    private val appContext = context.applicationContext
    private val dao = OfflineFeatureDatabase.get(appContext).offlineFeatureDao()

    fun execute(intent: AssistantIntent): String {
        return when (intent) {
            is AssistantIntent.StartBookmarkedRecording -> {
                check(
                    ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED,
                ) { "Microphone permission is required to record a local lecture." }
                val serviceIntent = Intent(appContext, BookmarkedRecordingService::class.java)
                    .setAction(BookmarkedRecordingService.ACTION_START)
                    .putExtra(BookmarkedRecordingService.EXTRA_TITLE, intent.sessionTitle)
                ForegroundServiceGuard.startMicrophone(appContext, serviceIntent).getOrThrow()
                "Starting local recording. Use an important-point bookmark to mark chapters."
            }
            is AssistantIntent.AddRecordingBookmark -> {
                check(activeSessionBlocking() != null) { "Start a lecture or meeting recording before adding a bookmark." }
                appContext.startService(
                    Intent(appContext, BookmarkedRecordingService::class.java)
                        .setAction(BookmarkedRecordingService.ACTION_BOOKMARK)
                        .putExtra(BookmarkedRecordingService.EXTRA_BOOKMARK_TAG, intent.noteTag),
                )
                "Important point bookmarked in the local recording."
            }
            AssistantIntent.StopBookmarkedRecording -> {
                check(activeSessionBlocking() != null) { "There is no active local recording to stop." }
                appContext.startService(
                    Intent(appContext, BookmarkedRecordingService::class.java)
                        .setAction(BookmarkedRecordingService.ACTION_STOP),
                )
                "Stopping and saving the local recording."
            }
            else -> error("Unsupported recording action.")
        }
    }

    fun recentSessionsBlocking(): List<RecordedSessionEntity> =
        kotlinx.coroutines.runBlocking(Dispatchers.IO) { dao.recentRecordedSessions() }

    fun bookmarksBlocking(sessionId: String): List<RecordingBookmarkEntity> =
        kotlinx.coroutines.runBlocking(Dispatchers.IO) { dao.recordingBookmarks(sessionId) }

    private fun activeSessionBlocking(): RecordedSessionEntity? =
        kotlinx.coroutines.runBlocking(Dispatchers.IO) { dao.activeRecordedSession() }
}

class BookmarkedRecordingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var dao: OfflineFeatureDao
    private var recorder: MediaRecorder? = null
    private var activeSession: RecordedSessionEntity? = null
    private var startedElapsed = 0L
    private var sessionPersisted: CompletableDeferred<Unit>? = null

    override fun onCreate() {
        super.onCreate()
        dao = OfflineFeatureDatabase.get(applicationContext).offlineFeatureDao()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startRecording(intent.getStringExtra(EXTRA_TITLE).orEmpty())
            ACTION_BOOKMARK -> addBookmark(intent.getStringExtra(EXTRA_BOOKMARK_TAG).orEmpty())
            ACTION_STOP -> stopRecording()
            else -> {
                stopSelf(startId)
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        finishRecording()
        scope.cancel()
        super.onDestroy()
    }

    private fun startRecording(rawTitle: String) {
        if (recorder != null) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "Recording could not start because microphone permission is not granted.")
            stopSelf()
            return
        }
        val directory = File(filesDir, RECORDING_DIRECTORY)
        if (!directory.exists() && !directory.mkdirs()) {
            Log.e(TAG, "The private recording folder could not be created.")
            stopSelf()
            return
        }
        val title = sanitizeTitle(rawTitle)
        val id = UUID.randomUUID().toString()
        val outputFile = File(directory, "$id.m4a")
        val foregroundResult = ForegroundServiceGuard.promoteMicrophone(this, NOTIFICATION_ID, recordingNotification())
        if (foregroundResult.isFailure) {
            Log.e(TAG, "The recording service could not enter foreground mode.", foregroundResult.exceptionOrNull())
            stopSelf()
            return
        }
        var mediaRecorder: MediaRecorder? = null
        try {
            val createdRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else MediaRecorder()
            mediaRecorder = createdRecorder
            createdRecorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            createdRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            createdRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            createdRecorder.setAudioEncodingBitRate(96_000)
            createdRecorder.setAudioSamplingRate(44_100)
            createdRecorder.setOutputFile(outputFile.absolutePath)
            createdRecorder.prepare()
            createdRecorder.start()
            val now = System.currentTimeMillis()
            val session = RecordedSessionEntity(
                id = id,
                title = title,
                audioPath = outputFile.absolutePath,
                startedAt = now,
            )
            recorder = createdRecorder
            activeSession = session
            sessionPersisted = CompletableDeferred()
            startedElapsed = SystemClock.elapsedRealtime()
            WakeAudioFrameRouter.startSession()
            scope.launch {
                try {
                    dao.insertRecordedSession(session)
                    sessionPersisted?.complete(Unit)
                } catch (failure: Exception) {
                    sessionPersisted?.completeExceptionally(failure)
                    Log.e(TAG, "The recording started but its local session record could not be saved.", failure)
                    stopSelf()
                }
            }
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, recordingNotification(title))
        } catch (failure: Throwable) {
            runCatching { mediaRecorder?.release() }
            outputFile.delete()
            Log.e(TAG, "The local recording could not be started.", failure)
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
        }
    }

    private fun addBookmark(rawTag: String) {
        val session = activeSession ?: return
        val offset = (SystemClock.elapsedRealtime() - startedElapsed).coerceAtLeast(0L)
        val tag = rawTag.trim().take(80).ifBlank { "Important Point" }
        val samples = WakeAudioFrameRouter.snapshotLastTenSeconds()
        scope.launch {
            runCatching { sessionPersisted?.await() }
                .onFailure { Log.e(TAG, "A bookmark was skipped because the recording session was not saved.", it) }
                .getOrElse { return@launch }
            val bookmarkId = runCatching {
                dao.insertRecordingBookmark(
                    RecordingBookmarkEntity(
                        sessionId = session.id,
                        timestampMillis = offset,
                        noteTag = tag,
                    ),
                )
            }.onFailure { Log.e(TAG, "The recording bookmark could not be saved.", it) }.getOrNull()
                ?: return@launch
            val transcript = transcribeLocally(samples)
            if (transcript.isNotBlank()) {
                runCatching { dao.updateRecordingTranscript(bookmarkId, transcript) }
                    .onFailure { Log.e(TAG, "The offline bookmark transcript could not be saved.", it) }
            }
        }
    }

    private suspend fun transcribeLocally(samples: ShortArray): String = withContext(Dispatchers.IO) {
        if (samples.size < MIN_TRANSCRIBE_SAMPLES) return@withContext ""
        val manager = runCatching { SpeechModelManager(applicationContext) }
            .onFailure { Log.i(TAG, "Offline speech model is not available for bookmark transcription.", it) }
            .getOrNull() ?: return@withContext ""
        try {
            val modelResult = CompletableDeferred<Result<Model>>()
            manager.loadActiveModel { modelResult.complete(it) }
            val model = modelResult.await().getOrElse {
                Log.i(TAG, "No offline speech model is installed for bookmark transcription.", it)
                return@withContext ""
            }
            val recognizer = Recognizer(model, SAMPLE_RATE_HZ.toFloat())
            try {
                val pcm = ByteArray(samples.size * BYTES_PER_SAMPLE)
                samples.forEachIndexed { index, sample ->
                    val value = sample.toInt()
                    pcm[index * 2] = value.toByte()
                    pcm[index * 2 + 1] = (value shr 8).toByte()
                }
                recognizer.acceptWaveForm(pcm, pcm.size)
                JSONObject(recognizer.finalResult).optString("text").trim().take(MAX_TRANSCRIPT_CHARS)
            } finally {
                recognizer.close()
            }
        } catch (failure: Exception) {
            Log.w(TAG, "The previous audio could not be transcribed offline.", failure)
            ""
        } finally {
            manager.close()
        }
    }

    private fun stopRecording() {
        finishRecording()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun finishRecording() {
        val mediaRecorder = recorder ?: return
        val session = activeSession
        recorder = null
        activeSession = null
        val endedAt = System.currentTimeMillis()
        val duration = (SystemClock.elapsedRealtime() - startedElapsed).coerceAtLeast(0L)
        startedElapsed = 0L
        WakeAudioFrameRouter.stopSession()
        val recordedSuccessfully = try {
            mediaRecorder.stop()
            true
        } catch (failure: RuntimeException) {
            Log.w(TAG, "The recording ended before a valid audio file was finalized.", failure)
            false
        } finally {
            mediaRecorder.reset()
            mediaRecorder.release()
        }
        session?.let { active ->
            runCatching { runBlocking(Dispatchers.IO) { dao.finishRecordedSession(active.id, endedAt, duration) } }
                .onFailure { Log.e(TAG, "The local recording session could not be finalized.", it) }
        }
        sessionPersisted = null
        if (!recordedSuccessfully) session?.audioPath?.let(::File)?.delete()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "ZERO Local Recording", NotificationManager.IMPORTANCE_LOW),
        )
    }

    private fun recordingNotification(title: String = "ZERO is recording locally") =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_zero)
            .setContentTitle(title)
            .setContentText("Audio stays in ZERO's private app storage.")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

    private fun sanitizeTitle(value: String): String =
        value.trim().replace(Regex("[^A-Za-z0-9 _-]"), "").replace(Regex("\\s+"), "_")
            .take(64).ifBlank { "Lecture_Note" }

    companion object {
        const val ACTION_START = "com.zero.assistant.action.START_RECORDING"
        const val ACTION_BOOKMARK = "com.zero.assistant.action.BOOKMARK_RECORDING"
        const val ACTION_STOP = "com.zero.assistant.action.STOP_RECORDING"
        const val EXTRA_TITLE = "recording_title"
        const val EXTRA_BOOKMARK_TAG = "bookmark_tag"
        private const val TAG = "ZERO-Recorder"
        private const val CHANNEL_ID = "zero_local_recording"
        private const val NOTIFICATION_ID = 7_931
        private const val RECORDING_DIRECTORY = "recordings"
        private const val SAMPLE_RATE_HZ = 16_000
        private const val BYTES_PER_SAMPLE = 2
        private const val MIN_TRANSCRIBE_SAMPLES = SAMPLE_RATE_HZ * 2
        private const val MAX_TRANSCRIPT_CHARS = 1_000
    }
}

internal object WakeAudioFrameRouter {
    private const val SAMPLE_RATE_HZ = 16_000
    private const val RING_CAPACITY = SAMPLE_RATE_HZ * 10
    private val ring = ShortArray(RING_CAPACITY)
    @Volatile private var enabled = false
    private var writeIndex = 0
    private var samplesStored = 0

    @Synchronized
    fun startSession() {
        ring.fill(0)
        writeIndex = 0
        samplesStored = 0
        enabled = true
    }

    @Synchronized
    fun stopSession() {
        enabled = false
        ring.fill(0)
        writeIndex = 0
        samplesStored = 0
    }

    fun publish(samples: ShortArray) {
        if (!enabled) return
        synchronized(this) {
            if (!enabled) return
            samples.forEach { sample ->
                ring[writeIndex] = sample
                writeIndex = (writeIndex + 1) % ring.size
            }
            samplesStored = minOf(ring.size, samplesStored + samples.size)
        }
    }

    @Synchronized
    fun snapshotLastTenSeconds(): ShortArray {
        val count = samplesStored.coerceAtMost(ring.size)
        val snapshot = ShortArray(count)
        val start = (writeIndex - count + ring.size) % ring.size
        for (index in 0 until count) snapshot[index] = ring[(start + index) % ring.size]
        return snapshot
    }
}
