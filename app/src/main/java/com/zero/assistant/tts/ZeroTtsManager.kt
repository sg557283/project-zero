package com.zero.assistant.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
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
import java.util.concurrent.Executors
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
                    matchaSession = MatchaTtsSession(directory)
                    matchaSessionDirectory = directory.absolutePath
                }
                requireNotNull(matchaSession)
            }
            val audio = session.generate(text)
            playOfflineSamples(audio.samples, audio.sampleRate)
            true
        } catch (failure: Throwable) {
            onFailure(failure.message ?: "Matcha synthesis failed.")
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
                    if (voiceId?.startsWith("matcha:") == true) {
                        if (!speakMatcha(sentence) { failureMessage = it } && failureMessage == null) {
                            failureMessage = "The selected Matcha voice is not installed."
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
                            failureMessage = failure.message ?: "Selected Edge-TTS voice playback failed."
                        } else if (!speakOffline(sentence, {}, { failureMessage = it })) {
                            failureMessage = failure.message ?: "Edge-TTS failed and no offline voice is available."
                        }
                    }
                } catch (failure: Throwable) {
                    if (!speakOffline(sentence, {}, { failureMessage = it })) {
                        failureMessage = failure.message ?: "TTS failed."
                    }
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

    private fun playEdgeMp3(bytes: ByteArray) {
        val file = java.io.File(appContext.cacheDir, "zero-edge-${System.nanoTime()}.mp3")
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var track: AudioTrack? = null
        try {
            file.writeBytes(bytes)
            extractor.setDataSource(file.absolutePath)
            val audioTrackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("Edge-TTS audio stream contains no audio track.")
            val inputFormat = extractor.getTrackFormat(audioTrackIndex)
            val mime = requireNotNull(inputFormat.getString(MediaFormat.KEY_MIME))
            extractor.selectTrack(audioTrackIndex)
            codec = MediaCodec.createDecoderByType(mime)
            val decoder = requireNotNull(codec)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()
            var inputEnded = false
            var outputEnded = false
            var channels = 1
            var bytesPerSample = 2
            var writtenBytes = 0L
            while (!outputEnded) {
                if (!inputEnded) {
                    val inputIndex = decoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (inputIndex >= 0) {
                        val inputBuffer = requireNotNull(decoder.getInputBuffer(inputIndex))
                        inputBuffer.clear()
                        val sampleSize = extractor.readSampleData(inputBuffer, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(
                                inputIndex,
                                0,
                                0,
                                0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputEnded = true
                        } else {
                            decoder.queueInputBuffer(
                                inputIndex,
                                0,
                                sampleSize,
                                extractor.sampleTime,
                                0,
                            )
                            extractor.advance()
                        }
                    }
                }
                val info = MediaCodec.BufferInfo()
                when (val outputIndex = decoder.dequeueOutputBuffer(info, CODEC_TIMEOUT_US)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val format = decoder.outputFormat
                        val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        val encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else AudioFormat.ENCODING_PCM_16BIT
                        bytesPerSample = when (encoding) {
                            AudioFormat.ENCODING_PCM_FLOAT -> 4
                            else -> 2
                        }
                        track?.let { old ->
                            old.stop()
                            old.release()
                        }
                        val channelMask = if (channels >= 2) {
                            AudioFormat.CHANNEL_OUT_STEREO
                        } else {
                            AudioFormat.CHANNEL_OUT_MONO
                        }
                        val minimumBuffer = AudioTrack.getMinBufferSize(sampleRate, channelMask, encoding)
                        check(minimumBuffer > 0) { "Decoded Edge-TTS audio format is unsupported." }
                        track = AudioTrack.Builder()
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
                            .setBufferSizeInBytes(minimumBuffer)
                            .setTransferMode(AudioTrack.MODE_STREAM)
                            .build()
                        activeTrack.set(track)
                        track?.play()
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outputIndex >= 0) {
                        val outputBuffer = requireNotNull(decoder.getOutputBuffer(outputIndex))
                        if (info.size > 0) {
                            val currentTrack = requireNotNull(track) {
                                "Edge-TTS decoder did not provide an output format."
                            }
                            outputBuffer.position(info.offset)
                            outputBuffer.limit(info.offset + info.size)
                            val result = currentTrack.write(
                                outputBuffer,
                                info.size,
                                AudioTrack.WRITE_BLOCKING,
                            )
                            check(result >= 0) { "Edge-TTS audio could not be played." }
                            writtenBytes += result
                        }
                        outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        decoder.releaseOutputBuffer(outputIndex, false)
                    }
                }
            }
            val currentTrack = requireNotNull(track)
            val targetFrames = writtenBytes / (channels * bytesPerSample)
            val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(45)
            while (currentTrack.playbackHeadPosition.toLong() < targetFrames &&
                System.nanoTime() < deadline
            ) {
                Thread.sleep(10L)
            }
            check(currentTrack.playbackHeadPosition.toLong() >= targetFrames) {
                "Edge-TTS playback timed out."
            }
        } finally {
            track?.let { current ->
                runCatching { current.stop() }
                current.release()
                activeTrack.compareAndSet(current, null)
            }
            codec?.let { current ->
                runCatching { current.stop() }
                current.release()
            }
            extractor.release()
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
        private const val CODEC_TIMEOUT_US = 10_000L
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
