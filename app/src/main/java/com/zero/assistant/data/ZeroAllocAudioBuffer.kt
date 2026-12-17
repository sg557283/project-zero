package com.zero.assistant.data

import java.util.concurrent.atomic.AtomicLong

internal class ZeroAllocAudioBuffer(
    private val frameSize: Int,
    private val capacityFrames: Int,
) {
    private val shortFrames = ShortArray(frameSize * capacityFrames)
    private val floatFrames = FloatArray(frameSize * capacityFrames)
    private val writeSequence = AtomicLong(0L)
    private val readSequence = AtomicLong(0L)

    init {
        require(frameSize > 0) { "Audio buffer frame size must be positive." }
        require(capacityFrames > 0) { "Audio buffer capacity must be positive." }
    }

    val availableFrames: Int
        get() = (writeSequence.get() - readSequence.get()).coerceIn(0L, capacityFrames.toLong()).toInt()

    fun writeShortFrame(samples: ShortArray, sampleCount: Int = samples.size): Boolean {
        require(sampleCount in 0..frameSize && samples.size >= sampleCount) {
            "PCM frame length must fit the configured audio frame."
        }
        val sequence = writeSequence.get()
        if (sequence - readSequence.get() >= capacityFrames) return false

        val offset = (sequence % capacityFrames).toInt() * frameSize
        for (index in 0 until frameSize) {
            val sample = if (index < sampleCount) samples[index] else 0.toShort()
            shortFrames[offset + index] = sample
            floatFrames[offset + index] = sample / PCM_SCALE
        }
        writeSequence.lazySet(sequence + 1L)
        return true
    }

    fun writeFloatFrame(samples: FloatArray, sampleCount: Int = samples.size): Boolean {
        require(sampleCount in 0..frameSize && samples.size >= sampleCount) {
            "Float frame length must fit the configured audio frame."
        }
        val sequence = writeSequence.get()
        if (sequence - readSequence.get() >= capacityFrames) return false

        val offset = (sequence % capacityFrames).toInt() * frameSize
        for (index in 0 until frameSize) {
            val sample = if (index < sampleCount) samples[index] else 0f
            floatFrames[offset + index] = sample
            shortFrames[offset + index] =
                (sample.coerceIn(-1f, 1f) * PCM_SCALE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        writeSequence.lazySet(sequence + 1L)
        return true
    }

    fun readShortFrameInto(destination: ShortArray): Boolean {
        require(destination.size >= frameSize) { "Destination buffer must fit the configured audio frame." }
        val sequence = readSequence.get()
        if (sequence >= writeSequence.get()) return false

        val offset = (sequence % capacityFrames).toInt() * frameSize
        shortFrames.copyInto(destination, endIndex = offset + frameSize, startIndex = offset)
        return readSequence.compareAndSet(sequence, sequence + 1L)
    }

    fun readFloatFrameInto(destination: FloatArray): Boolean {
        require(destination.size >= frameSize) { "Destination buffer must fit the configured audio frame." }
        val sequence = readSequence.get()
        if (sequence >= writeSequence.get()) return false

        val offset = (sequence % capacityFrames).toInt() * frameSize
        floatFrames.copyInto(destination, endIndex = offset + frameSize, startIndex = offset)
        return readSequence.compareAndSet(sequence, sequence + 1L)
    }

    fun discardOldestFrame(): Boolean {
        while (true) {
            val read = readSequence.get()
            if (read >= writeSequence.get()) return false
            if (readSequence.compareAndSet(read, read + 1L)) return true
        }
    }

    fun clear() {
        readSequence.set(writeSequence.get())
    }

    private companion object {
        const val PCM_SCALE = 32_768f
    }
}
