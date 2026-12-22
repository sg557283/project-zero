package com.zero.assistant.wakeword

import android.content.Context
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

sealed interface VoiceMatchResult {
    data class Matched(val score: Float) : VoiceMatchResult
    data class Rejected(val score: Float) : VoiceMatchResult
    data class Error(val exactReason: String) : VoiceMatchResult
}

class OwnerVoiceVerifier(private val context: Context) {
    companion object {
        const val SPEAKER_MODEL_FILE = "speaker.onnx"
    }

    fun enrollFromSamples(samplesList: List<FloatArray>, sampleRate: Int = 16_000): Result<Unit> = runCatching {
        check(samplesList.isNotEmpty()) { "At least one owner voice sample is required." }
        val embeddings = samplesList.map { computeEmbedding(it, sampleRate) }
        val dimension = embeddings.first().size
        check(embeddings.all { it.size == dimension }) { "Speaker embeddings have inconsistent dimensions." }
        val centroid = FloatArray(dimension)
        embeddings.forEach { embedding ->
            for (index in centroid.indices) centroid[index] += embedding[index]
        }
        for (index in centroid.indices) centroid[index] /= embeddings.size.toFloat()
        persistEmbedding(normalize(centroid))
        RedModeConfig.setVoiceMatchEnabled(context, true)
    }.recoverCatching { failure ->
        throw IllegalStateException(failure.message ?: "Owner voice enrollment failed.")
    }

    fun verify(audioSamples: FloatArray, sampleRate: Int = 16_000): VoiceMatchResult {
        val ownerFile = RedModeConfig.ownerEmbeddingFile(context)
        if (!ownerFile.isFile) return VoiceMatchResult.Error("Owner voiceprint is missing. Enroll it in Wake-Word settings.")
        val owner = runCatching { loadEmbedding(ownerFile) }.getOrElse {
            return VoiceMatchResult.Error("Owner voiceprint could not be loaded: ${it.message ?: it.javaClass.simpleName}")
        }
        val live = runCatching { computeEmbedding(audioSamples, sampleRate) }.getOrElse {
            return VoiceMatchResult.Error(it.message ?: "Owner speaker model failed to compute an embedding.")
        }
        val liveNormalized = normalize(live)
        val score = cosine(owner, liveNormalized)
        return if (score >= RedModeConfig.threshold(context)) {
            VoiceMatchResult.Matched(score)
        } else {
            VoiceMatchResult.Rejected(score)
        }
    }

    private fun computeEmbedding(samples: FloatArray, sampleRate: Int): FloatArray {
        val modelFile = File(RedModeConfig.speakerModelDir(context), SPEAKER_MODEL_FILE)
        if (!modelFile.isFile || modelFile.length() <= 0L) {
            throw IllegalStateException("Owner speaker model is missing: ${modelFile.absolutePath}")
        }
        val config = SpeakerEmbeddingExtractorConfig(
            model = modelFile.absolutePath,
            numThreads = 1,
            debug = false,
            provider = "cpu",
        )
        val extractor = SpeakerEmbeddingExtractor(null, config)
        try {
            val stream = extractor.createStream()
            try {
                stream.acceptWaveform(samples, sampleRate)
                stream.inputFinished()
                check(extractor.isReady(stream)) { "Owner speaker model is not ready for the supplied audio." }
                val embedding = extractor.compute(stream)
                check(embedding.isNotEmpty()) { "Owner speaker model returned an empty embedding." }
                return normalize(embedding)
            } finally {
                stream.release()
            }
        } finally {
            extractor.release()
        }
    }

    private fun persistEmbedding(embedding: FloatArray) {
        val file = RedModeConfig.ownerEmbeddingFile(context)
        val parent = file.parentFile ?: throw IllegalStateException("Owner voiceprint directory is unavailable.")
        check(parent.exists() || parent.mkdirs()) { "Could not create owner voiceprint directory." }
        val temporary = File(parent, "${file.name}.tmp")
        temporary.delete()
        val buffer = ByteBuffer.allocate(4 + embedding.size * 4).order(ByteOrder.BIG_ENDIAN)
        buffer.putInt(embedding.size)
        embedding.forEach(buffer::putFloat)
        FileOutputStream(temporary).use { it.write(buffer.array()) }
        check(temporary.renameTo(file) || (file.delete() && temporary.renameTo(file))) {
            "Could not atomically activate owner voiceprint."
        }
    }

    private fun loadEmbedding(file: File): FloatArray {
        FileInputStream(file).use { input ->
            val header = ByteArray(4)
            check(input.read(header) == 4) { "Invalid owner voiceprint header." }
            val size = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN).int
            check(size in 1..4096) { "Invalid owner voiceprint dimension." }
            val bytes = input.readBytes()
            check(bytes.size == size * 4) { "Owner voiceprint size mismatch." }
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
            return FloatArray(size) { buffer.float }
        }
    }

    private fun normalize(vector: FloatArray): FloatArray {
        val length = sqrt(vector.fold(0.0) { sum, value -> sum + value * value }.toFloat()).coerceAtLeast(1e-9f)
        return FloatArray(vector.size) { vector[it] / length }
    }

    private fun cosine(left: FloatArray, right: FloatArray): Float {
        check(left.size == right.size) { "Owner voice embedding dimensions differ." }
        var dot = 0f
        left.indices.forEach { dot += left[it] * right[it] }
        return dot.coerceIn(-1f, 1f)
    }
}
