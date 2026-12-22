package com.zero.assistant.wakeword

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

object OwnerVoiceEnrollment {
    private const val SAMPLE_RATE = 16_000
    private const val SAMPLE_DURATION_MS = 2_500L

    suspend fun captureThree(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return@withContext Result.failure(IllegalStateException("Microphone permission is required for owner voice enrollment."))
        }
        runCatching {
            val verifier = OwnerVoiceVerifier(context)
            val samples = mutableListOf<FloatArray>()
            repeat(3) {
                val buffer = ShortArray(SAMPLE_RATE * (SAMPLE_DURATION_MS / 1_000L).toInt())
                val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                check(minBuffer > 0) { "Microphone buffer size is unavailable." }
                val record = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuffer, buffer.size * 2),
                )
                try {
                    check(record.state == AudioRecord.STATE_INITIALIZED) { "Microphone could not be initialized for voice enrollment." }
                    record.startRecording()
                    var offset = 0
                    while (offset < buffer.size) {
                        val count = record.read(buffer, offset, buffer.size - offset)
                        if (count < 0) throw IllegalStateException("Microphone read failed during owner voice enrollment.")
                        if (count == 0) continue
                        offset += count
                    }
                    val rms = sqrt(buffer.fold(0.0) { sum, sample -> sum + sample.toDouble() * sample.toDouble() } / buffer.size)
                    check(rms >= 160.0) { "Please speak for all 2.5 seconds of the enrollment sample." }
                    samples += FloatArray(buffer.size) { buffer[it] / 32_768f }
                } finally {
                    runCatching { record.stop() }
                    record.release()
                }
            }
            verifier.enrollFromSamples(samples, SAMPLE_RATE).getOrThrow()
        }
    }
}
