package com.zero.assistant.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.util.Log
import com.zero.assistant.audio.PipelineTextToSpeech
import com.zero.assistant.core.OfflineTtsVoice
import com.zero.assistant.core.SpeechOutputEngine
import com.zero.assistant.core.StreamingTtsManager
import com.zero.assistant.voice.VoiceResponseFormatter
import com.zero.assistant.data.HumanoidTtsManager
import com.zero.assistant.data.KokoroTtsSession
import com.zero.assistant.data.ModelDownloadManager
import com.zero.assistant.data.MatchaTtsSession
import com.zero.assistant.data.PiperTtsSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

enum class ZeroVoiceGender { MALE, FEMALE }

class ZeroTtsManager(
    context: Context,
    private val humanoidManager: HumanoidTtsManager? = null,
    private val kokoroManager: ModelDownloadManager? = null,
) : PipelineTextToSpeech, SpeechOutputEngine {
    private val appContext = context.applicationContext
    private val edgeTts = EdgeTtsClient()
    private val executor = Executors.newSingleThreadExecutor()
    private val activeTrack = AtomicReference<AudioTrack?>()
    private var localSession: PiperTtsSession? = null
    private var localSessionDirectory: String? = null
    private var matchaSession: MatchaTtsSession? = null
    private var matchaSessionDirectory: String? = null
    private var kokoroSession: KokoroTtsSession? = null
    private var kokoroSessionDirectory: String? = null
    private var completionListener: (() -> Unit)? = null
    private var errorListener: ((String) -> Unit)? = null
    @Volatile private var closed = false

    fun setGender(gender: ZeroVoiceGender) {
        setGender(appContext, gender)
    }

    private fun speakKokoro(
        text: String,
        voiceId: String,
        onFailure: (String) -> Unit,
    ): Boolean {
        val manager = kokoroManager ?: return false
        val directory = manager.modelDirectory() ?: return false
        val speaker = com.zero.assistant.core.KokoroSpeakerCatalog
            .speaker(voiceId.removePrefix("kokoro:")) ?: return false
        return try {
            val session = synchronized(this) {
                releaseLocalSession()
                releaseMatchaSession()
                if (kokoroSessionDirectory != directory.absolutePath) {
                    releaseKokoroSession()
                    kokoroSession = KokoroTtsSession(appContext, directory, "en-us")
                    kokoroSessionDirectory = directory.absolutePath
                }
                requireNotNull(kokoroSession)
            }
            val audio = runBlocking {
                withContext(Dispatchers.IO) { session.generate(text, speaker.speakerId) }
            }
            playOfflineSamples(audio.samples, audio.sampleRate)
            true
        } catch (failure: Throwable) {
            onFailure(rootFailureMessage(failure))
            false
        }
    }

    private fun speakMatcha(
        text: String,
        onFailure: (String) -> Unit,
    ): Boolean {
        val manager = humanoidManager ?: return false
        val voiceId = manager.activeVoiceId.value ?: return false
        val directory = manager.modelDirectory(voiceId) ?: return false
        return try {
            val session = synchronized(this) {
                releaseLocalSession()
                releaseKokoroSession()
                if (matchaSessionDirectory != directory.absolutePath) {
                    releaseMatchaSession()
                    matchaSession = MatchaTtsSession(appContext, directory)
                    matchaSessionDirectory = directory.absolutePath
                }
                requireNotNull(matchaSession)
            }
            val audio = runBlocking { withContext(Dispatchers.IO) { session.generate(text) } }
            playOfflineSamples(audio.samples, audio.sampleRate)
            true
        } catch (failure: Throwable) {
            onFailure(rootFailureMessage(failure))
            false
        }
    }

    private fun releaseKokoroSession() {
        kokoroSession?.close()
        kokoroSession = null
        kokoroSessionDirectory = null
    }

    override fun speak(text: String, onComplete: () -> Unit, onFailure: (String) -> Unit) {
        if (closed) {
            onFailure("TTS is closed.")
            return
        }

        executor.execute {
            val cleanText = VoiceResponseFormatter.formatForSpeech(text)
            val sentences = mutableListOf<String>()
            val splitter = StreamingTtsManager(sentences::add)
            splitter.accept(cleanText)
            splitter.finish()
            var failureMessage: String? = null
            for (sentence in sentences) {
                try {
                    val voiceId = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                        .getString("voice_id", null)
                    if (voiceId?.startsWith("piper:") == true) {
                        if (!speakOffline(sentence, {}, { failureMessage = it }) && failureMessage == null) {
                            failureMessage = "The selected Piper voice is not installed."
                        }
                        continue
                    }
                    if (voiceId?.startsWith("kokoro:") == true) {
                        if (!speakKokoro(sentence, voiceId) { failureMessage = it } && failureMessage == null) {
                            failureMessage = "The selected Kokoro voice is not installed."
                        }
                        continue
                    }
                    if (voiceId?.startsWith("matcha:") == true) {
                        if (!speakMatcha(sentence) { failureMessage = it } && failureMessage == null) {
                            failureMessage = "The selected Matcha voice is not installed or could not be played."
                        }
                        continue
                    }
                    val gender = selectedGender()
                    val edgeVoice = edgeVoice(sentence, gender)
                    val selectedEdge = voiceId?.takeIf { it.startsWith("edge:") }
                        ?.removePrefix("edge:")
                    try {
                        val selected = selectedEdge?.let(::edgeVoiceById) ?: edgeVoice
                        if (selectedEdge != null) releaseOfflineSessions()
                        playEdgeMp3(
                            edgeTts.synthesize(sentence, selected.voice, selected.pitch, selected.rate),
                        )
                    } catch (failure: Throwable) {
                        if (selectedEdge != null) {
                            failureMessage = rootFailureMessage(failure)
                        } else if (!speakOffline(sentence, {}, { failureMessage = it })) {
                            failureMessage = rootFailureMessage(failure)
                        }
                    }
                } catch (failure: Throwable) {
                    failureMessage = rootFailureMessage(failure)
                }
            }
            synchronized(this) {
                releaseOfflineSessions()
            }
            failureMessage?.let(onFailure) ?: onComplete()
        }
    }

    override fun initialize(onInitialized: (Boolean) -> Unit) {
        onInitialized(!closed)
    }

    override fun selectOfflineVoice(languageTag: String): Boolean {
        val manager = humanoidManager ?: return false
        val voice = manager.installedVoices().firstOrNull {
            it.languageTag.substringBefore('-').equals(
                languageTag.substringBefore('-'),
                ignoreCase = true,
            )
        } ?: run {
            val speaker = com.zero.assistant.core.KokoroSpeakerCatalog.english.firstOrNull()
                ?.takeIf { languageTag.startsWith("en", ignoreCase = true) }
                ?: return false
            return selectVoice("kokoro:${speaker.name}")
        }
        return manager.activate(voice.voiceId).also { success ->
            if (success) releaseOfflineSessions()
        }
    }

    override fun availableOfflineVoices(): List<OfflineTtsVoice> =
        humanoidManager?.installedVoices()?.map { voice ->
            OfflineTtsVoice(
                id = voice.voiceId,
                displayName = "${voice.name} · ${voice.style}",
                languageTag = voice.languageTag,
                languageLabel = voice.languageLabel,
                quality = if (voice.style.contains("HD", ignoreCase = true)) 600 else 550,
            )
        }.orEmpty() + edgeVoices + if (kokoroManager?.modelDirectory() != null) {
            com.zero.assistant.core.KokoroSpeakerCatalog.english.map { speaker ->
                OfflineTtsVoice(
                    id = "kokoro:${speaker.name}",
                    displayName = "Kokoro · ${speaker.displayName}",
                    languageTag = speaker.languageTag,
                    languageLabel = speaker.languageLabel,
                    quality = 500,
                )
            }
        } else emptyList()

    override fun selectVoice(voiceId: String): Boolean {
        if (voiceId.startsWith("edge:")) {
            releaseOfflineSessions()
            return appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .edit().putString("voice_id", voiceId).commit()
        }
        if (voiceId.startsWith("kokoro:")) {
            val speaker = voiceId.removePrefix("kokoro:")
            val manager = kokoroManager ?: return false
            if (com.zero.assistant.core.KokoroSpeakerCatalog.speaker(speaker) == null ||
                manager.modelDirectory() == null || !manager.activate()
            ) return false
            releaseOfflineSessions()
            return appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .edit().putString("voice_id", voiceId).commit()
        }
        val manager = humanoidManager ?: return false
        releaseOfflineSessions()
        if (!manager.activate(voiceId)) return false
        return true
    }

    override fun setOnSpeechComplete(listener: () -> Unit) {
        completionListener = listener
    }

    override fun setOnSpeechError(listener: (String) -> Unit) {
        errorListener = listener
    }

    override fun speak(text: String): Boolean {
        if (closed || text.isBlank()) return false
        speak(text, completionListener ?: {}, errorListener ?: {})
        return true
    }

    override fun shutdown() = release()

    override fun stop() {
        activeTrack.getAndSet(null)?.let { track ->
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    override fun release() {
        closed = true
        stop()
        releaseOfflineSessions()
        executor.shutdownNow()
    }

    private fun selectedGender(): ZeroVoiceGender {
        val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        return when (preferences.getString(PREFERRED_GENDER, "Female")) {
            "Male" -> ZeroVoiceGender.MALE
            "Female" -> ZeroVoiceGender.FEMALE
            else -> runCatching {
                ZeroVoiceGender.valueOf(preferences.getString(PREFERRED_GENDER, "FEMALE").orEmpty())
            }.getOrDefault(ZeroVoiceGender.FEMALE)
        }
    }

    private fun speakOffline(
        text: String,
        onComplete: () -> Unit,
        onFailure: (String) -> Unit,
    ): Boolean {
        val manager = humanoidManager ?: return false
        val voiceId = manager.activeVoiceId.value ?: return false
        val directory = manager.modelDirectory(voiceId) ?: return false
        return try {
            val session = synchronized(this) {
                releaseMatchaSession()
                releaseKokoroSession()
                if (localSessionDirectory != directory.absolutePath) {
                    releaseLocalSession()
                    localSession = PiperTtsSession(appContext, directory)
                    localSessionDirectory = directory.absolutePath
                }
                requireNotNull(localSession)
            }
            val audio = runBlocking {
                withContext(Dispatchers.IO) { session.generate(text) }
            }
            if (audio.samples.isEmpty()) {
                val files = session.modelFiles
                val message = "Sherpa-ONNX returned empty preview audio. " +
                    "onnx=${files.model.absolutePath}; " +
                    "tokens.txt=${files.tokens.absolutePath}; " +
                    "espeak-ng-data=${files.espeakData.absolutePath}"
                Log.e("ZERO-TTS", message)
                error(message)
            }
            val samples = if (voiceId.contains("en_GB-alan") ||
                voiceId.contains("northern_english_male")
            ) {
                tuneJarvisSamples(audio.samples, audio.sampleRate)
            } else {
                audio.samples
            }
            playOfflineSamples(samples, audio.sampleRate)
            onComplete()
            true
        } catch (failure: Throwable) {
            onFailure(rootFailureMessage(failure))
            false
        }
    }

    private fun releaseLocalSession() {
        localSession?.close()
        localSession = null
        localSessionDirectory = null
    }

    private fun releaseMatchaSession() {
        matchaSession?.close()
        matchaSession = null
        matchaSessionDirectory = null
    }

    @Synchronized
    private fun releaseOfflineSessions() {
        releaseLocalSession()
        releaseMatchaSession()
        releaseKokoroSession()
    }

    private fun playOfflineSamples(samples: FloatArray, sampleRate: Int) {
        require(samples.isNotEmpty()) { "Sherpa-ONNX returned empty audio samples." }
        require(sampleRate > 0) { "Sherpa-ONNX returned an invalid sample rate: $sampleRate." }
        val encoding = AudioFormat.ENCODING_PCM_FLOAT
        val channelMask = AudioFormat.CHANNEL_OUT_MONO
        val bufferBytes = AudioTrack.getMinBufferSize(sampleRate, channelMask, encoding)
        check(bufferBytes > 0) { "The generated TTS sample rate is not supported by AudioTrack." }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(encoding)
                    .setSampleRate(sampleRate)
                    .setChannelMask(channelMask)
                    .build(),
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        activeTrack.set(track)
        try {
            check(track.state == AudioTrack.STATE_INITIALIZED) {
                "AudioTrack could not initialize for TTS playback."
            }
            track.play()
            var offset = 0
            while (offset < samples.size) {
                val written = track.write(samples, offset, samples.size - offset, AudioTrack.WRITE_BLOCKING)
                check(written > 0) { "AudioTrack failed to write generated TTS samples (code $written)." }
                offset += written
            }
            val expectedFrames = samples.size.toLong()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
            while (track.playbackHeadPosition.toLong() < expectedFrames && System.nanoTime() < deadline) {
                Thread.sleep(10L)
            }
            check(track.playbackHeadPosition.toLong() >= expectedFrames) {
                "TTS audio playback timed out."
            }
        } finally {
            try {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop()
            } finally {
                track.release()
                activeTrack.compareAndSet(track, null)
            }
        }
    }

    private fun playEdgeMp3(bytes: ByteArray) {
        val file = java.io.File(appContext.cacheDir, "zero-edge-${System.nanoTime()}.mp3")
        val player = MediaPlayer()
        val playbackFinished = CountDownLatch(1)
        val playbackFailure = AtomicReference<Throwable?>()
        try {
            check(bytes.isNotEmpty()) { "Edge-TTS returned an empty MP3 file." }
            file.outputStream().use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            check(file.isFile && file.length() > 0L) { "Edge-TTS audio could not be saved for playback." }
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            player.setOnCompletionListener { playbackFinished.countDown() }
            player.setOnErrorListener { _, what, extra ->
                playbackFailure.set(IllegalStateException("MediaPlayer failed for Edge-TTS audio (what=$what, extra=$extra)."))
                playbackFinished.countDown()
                true
            }
            player.setDataSource(file.absolutePath)
            player.prepare()
            check(player.duration > 0) { "Edge-TTS MP3 has no playable audio duration." }
            player.start()
            val timeoutSeconds = (player.duration / 1_000L + 15L).coerceIn(15L, 90L)
            check(playbackFinished.await(timeoutSeconds, TimeUnit.SECONDS)) {
                "Edge-TTS audio playback timed out."
            }
            playbackFailure.get()?.let { throw it }
        } finally {
            player.release()
            file.delete()
        }
    }

    private fun rootFailureMessage(failure: Throwable): String {
        var root = failure
        while (root.cause != null && root.cause !== root) root = root.cause!!
        return root.message?.takeIf(String::isNotBlank) ?: root.javaClass.simpleName
    }

    private fun edgeVoice(text: String, gender: ZeroVoiceGender): EdgeVoice {
        val hindi = text.any { it in '\u0900'..'\u097F' }
        return if (hindi) {
            if (gender == ZeroVoiceGender.MALE) {
                EdgeVoice("hi-IN-MadhurNeural", "0%", "+0%")
            } else {
                EdgeVoice("hi-IN-SwaraNeural", "0%", "+0%")
            }
        } else if (gender == ZeroVoiceGender.MALE) {
            EdgeVoice("en-GB-RyanNeural", "-8%", "+2%")
        } else {
            EdgeVoice("en-US-AriaNeural", "0%", "+0%")
        }
    }

    private fun edgeVoiceById(voiceId: String): EdgeVoice = when (voiceId) {
        "hi-IN-SwaraNeural" -> EdgeVoice(voiceId, "0%", "+0%")
        "hi-IN-MadhurNeural" -> EdgeVoice(voiceId, "0%", "+0%")
        "en-GB-RyanNeural" -> EdgeVoice(voiceId, "-8%", "+2%")
        "en-US-AvaMultilingualNeural",
        "en-US-EmmaMultilingualNeural",
        "en-IN-NeerjaNeural" ->
            EdgeVoice(voiceId, "0%", "+0%")
        else -> error("Unknown Edge-TTS voice: $voiceId")
    }

    private fun tuneJarvisSamples(samples: FloatArray, sampleRate: Int): FloatArray {
        val targetRate = (sampleRate - 5).coerceAtLeast(8_000)
        val resampled = FloatArray((samples.size * targetRate / sampleRate).coerceAtLeast(1))
        for (index in resampled.indices) {
            val source = index * sampleRate.toFloat() / targetRate
            val lower = source.toInt().coerceIn(0, samples.lastIndex)
            val upper = (lower + 1).coerceAtMost(samples.lastIndex)
            val fraction = source - lower
            resampled[index] = samples[lower] * (1f - fraction) + samples[upper] * fraction
        }
        val pitchAdjusted = FloatArray((resampled.size * 0.92f).toInt().coerceAtLeast(1))
        for (index in pitchAdjusted.indices) {
            val source = index / 0.92f
            val lower = source.toInt().coerceIn(0, resampled.lastIndex)
            val upper = (lower + 1).coerceAtMost(resampled.lastIndex)
            val fraction = source - lower
            pitchAdjusted[index] =
                resampled[lower] * (1f - fraction) + resampled[upper] * fraction
        }
        var previous = 0f
        return FloatArray(pitchAdjusted.size) { index ->
            previous += (pitchAdjusted[index] - previous) * 0.18f
            previous
        }
    }

    private data class EdgeVoice(val voice: String, val pitch: String, val rate: String)

    companion object {
        private const val PREFERENCES = "zero_tts"
        private const val PREFERRED_GENDER = "preferred_gender"
        private val edgeVoices = listOf(
            OfflineTtsVoice("edge:hi-IN-SwaraNeural", "SwaraNeural · Online Free Edge-TTS", "hi-IN", "Hindi", 400),
            OfflineTtsVoice("edge:hi-IN-MadhurNeural", "MadhurNeural · Online Free Edge-TTS", "hi-IN", "Hindi", 400),
            OfflineTtsVoice("edge:en-GB-RyanNeural", "RyanNeural · J.A.R.V.I.S. · Online Free Edge-TTS", "en-GB", "English (UK)", 400),
            OfflineTtsVoice(
                "edge:en-US-AvaMultilingualNeural",
                "Ava · Siri-Style Warm Female · Online Free Edge-TTS",
                "en-US",
                "English (US)",
                400,
            ),
            OfflineTtsVoice(
                "edge:en-US-EmmaMultilingualNeural",
                "Emma · Expressive Conversational Female · Online Free Edge-TTS",
                "en-US",
                "English (US)",
                400,
            ),
            OfflineTtsVoice(
                "edge:en-IN-NeerjaNeural",
                "Neerja · Indian English Soft Female · Online Free Edge-TTS",
                "en-IN",
                "English (India)",
                400,
            ),
        )

        fun setGender(context: Context, gender: ZeroVoiceGender) {
            context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .edit()
                .putString(PREFERRED_GENDER, gender.name)
                .apply()
        }
    }
}
