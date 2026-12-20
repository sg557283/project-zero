package com.zero.assistant.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import com.zero.assistant.audio.PipelineTextToSpeech
import com.zero.assistant.core.OfflineTtsVoice
import com.zero.assistant.core.SpeechOutputEngine
import com.zero.assistant.core.StreamingTtsManager
import com.zero.assistant.voice.VoiceResponseFormatter
import com.zero.assistant.data.HumanoidTtsManager
import com.zero.assistant.data.KokoroTtsSession
import com.zero.assistant.data.ModelDownloadManager
import com.zero.assistant.data.PiperTtsSession
import com.zero.assistant.network.UniversalAiClient
import com.zero.assistant.network.UniversalPcmAudio
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

enum class ZeroVoiceGender { MALE, FEMALE }

class ZeroTtsManager(
    context: Context,
    private val humanoidManager: HumanoidTtsManager? = null,
    private val kokoroManager: ModelDownloadManager? = null,
) : PipelineTextToSpeech, SpeechOutputEngine {
    private val appContext = context.applicationContext
    private val universalAi = UniversalAiClient(appContext)
    private val edgeTts = EdgeTtsClient()
    private val executor = Executors.newSingleThreadExecutor()
    private val activeTrack = AtomicReference<AudioTrack?>()
    private val activePlayer = AtomicReference<MediaPlayer?>()
    private var localSession: PiperTtsSession? = null
    private var localSessionDirectory: String? = null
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
                if (kokoroSessionDirectory != directory.absolutePath) {
                    releaseKokoroSession()
                    kokoroSession = KokoroTtsSession(directory, "en-us")
                    kokoroSessionDirectory = directory.absolutePath
                }
                requireNotNull(kokoroSession)
            }
            val audio = session.generate(text, speaker.speakerId)
            playOfflineSamples(audio.samples, audio.sampleRate)
            true
        } catch (failure: Throwable) {
            onFailure(failure.message ?: "Kokoro synthesis failed.")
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
                    if (voiceId?.startsWith("piper:") == true && speakOffline(sentence, {}, { failureMessage = it })) {
                        continue
                    }
                    if (voiceId?.startsWith("kokoro:") == true && speakKokoro(sentence, voiceId, { failureMessage = it })) {
                        continue
                    }
                    val gender = selectedGender()
                    val edgeVoice = edgeVoice(sentence, gender)
                    val selectedEdge = voiceId?.takeIf { it.startsWith("edge:") }
                        ?.removePrefix("edge:")
                    try {
                        val selected = selectedEdge?.let(::edgeVoiceById) ?: edgeVoice
                        playEdgeMp3(
                            edgeTts.synthesize(sentence, selected.voice, selected.pitch, selected.rate),
                        )
                    } catch (_: Throwable) {
                        try {
                            playPcm(
                                universalAi.synthesizeSpeechPcm(
                                    sentence,
                                    if (gender == ZeroVoiceGender.MALE) "Puck" else "Kore",
                                ),
                            )
                        } catch (_: Throwable) {
                            if (!speakOffline(sentence, {}, { failureMessage = it })) {
                                failureMessage = "TTS failed."
                            }
                        }
                    }
                } catch (failure: Throwable) {
                    if (!speakOffline(sentence, {}, { failureMessage = it })) {
                        failureMessage = failure.message ?: "TTS failed."
                    }
                }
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
        } ?: return false
        return manager.activate(voice.voiceId).also { success ->
            if (success) releaseLocalSession()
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
            releaseLocalSession()
            releaseKokoroSession()
            return appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .edit().putString("voice_id", voiceId).commit()
        }
        if (voiceId.startsWith("kokoro:")) {
            val speaker = voiceId.removePrefix("kokoro:")
            val manager = kokoroManager ?: return false
            if (com.zero.assistant.core.KokoroSpeakerCatalog.speaker(speaker) == null ||
                manager.modelDirectory() == null || !manager.activate()
            ) return false
            releaseLocalSession()
            releaseKokoroSession()
            return appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .edit().putString("voice_id", voiceId).commit()
        }
        val manager = humanoidManager ?: return false
        if (!manager.activate(voiceId)) return false
        releaseLocalSession()
        releaseKokoroSession()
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
        activePlayer.getAndSet(null)?.let { player ->
            runCatching { player.stop() }
            runCatching { player.release() }
        }
    }

    override fun release() {
        closed = true
        stop()
        releaseLocalSession()
        releaseKokoroSession()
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
                if (localSessionDirectory != directory.absolutePath) {
                    releaseLocalSession()
                    localSession = PiperTtsSession(directory)
                    localSessionDirectory = directory.absolutePath
                }
                requireNotNull(localSession)
            }
            val audio = session.generate(text)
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
            onFailure(failure.message ?: "Offline TTS failed.")
            false
        }
    }

    private fun releaseLocalSession() {
        localSession?.close()
        localSession = null
        localSessionDirectory = null
    }

    private fun playOfflineSamples(samples: FloatArray, sampleRate: Int) {
        val pcm = ShortArray(samples.size) { index ->
            (samples[index].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
        }
        val track = buildTrack(sampleRate, pcm.size * 2)
        activeTrack.set(track)
        track.write(pcm, 0, pcm.size)
        track.play()
        while (track.playbackHeadPosition < pcm.size) Thread.sleep(10L)
        track.stop()
        track.release()
        activeTrack.compareAndSet(track, null)
    }

    private fun playPcm(pcm: UniversalPcmAudio) {
        val track = buildTrack(pcm.sampleRate, pcm.bytes.size)
        activeTrack.set(track)
        track.write(pcm.bytes, 0, pcm.bytes.size)
        track.play()
        while (track.playbackHeadPosition < track.bufferSizeInFrames) Thread.sleep(10L)
        track.stop()
        track.release()
        activeTrack.compareAndSet(track, null)
    }

    private fun playEdgeMp3(bytes: ByteArray) {
        val file = java.io.File(appContext.cacheDir, "zero-edge-${System.nanoTime()}.mp3")
        var player: MediaPlayer? = null
        try {
            file.writeBytes(bytes)
            player = MediaPlayer()
            val current = requireNotNull(player)
            activePlayer.set(current)
            current.setDataSource(file.absolutePath)
            current.prepare()
            val completed = java.util.concurrent.CountDownLatch(1)
            current.setOnCompletionListener {
                completed.countDown()
            }
            current.start()
            check(completed.await(45, java.util.concurrent.TimeUnit.SECONDS)) {
                "Edge-TTS playback timed out."
            }
        } finally {
            player?.let { current ->
                runCatching { current.stop() }
                runCatching { current.release() }
                activePlayer.compareAndSet(current, null)
            }
            file.delete()
        }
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

    private fun buildTrack(sampleRate: Int, bufferBytes: Int): AudioTrack =
        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

    companion object {
        private const val PREFERENCES = "zero_tts"
        private const val PREFERRED_GENDER = "preferred_gender"
        private val edgeVoices = listOf(
            OfflineTtsVoice("edge:hi-IN-SwaraNeural", "SwaraNeural · Online Free Edge-TTS", "hi-IN", "Hindi", 400),
            OfflineTtsVoice("edge:hi-IN-MadhurNeural", "MadhurNeural · Online Free Edge-TTS", "hi-IN", "Hindi", 400),
            OfflineTtsVoice("edge:en-GB-RyanNeural", "RyanNeural · J.A.R.V.I.S. · Online Free Edge-TTS", "en-GB", "English (UK)", 400),
        )

        fun setGender(context: Context, gender: ZeroVoiceGender) {
            context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .edit()
                .putString(PREFERRED_GENDER, gender.name)
                .apply()
        }
    }
}
