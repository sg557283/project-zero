package com.zero.assistant.data

internal class PcmFrameRingBuffer(private val capacity: Int) {
    private val frames = arrayOfNulls<ByteArray>(capacity)
    private var nextIndex = 0
    private var size = 0

    init {
        require(capacity > 0) { "A PCM ring buffer must contain at least one frame." }
    }

    fun add(frame: ByteArray) {
        frames[nextIndex] = frame.copyOf()
        nextIndex = (nextIndex + 1) % capacity
        size = minOf(size + 1, capacity)
    }

    fun drain(): List<ByteArray> {
        val oldestIndex = (nextIndex - size + capacity) % capacity
        val result = List(size) { offset ->
            requireNotNull(frames[(oldestIndex + offset) % capacity])
        }
        clear()
        return result
    }

    fun clear() {
        frames.fill(null)
        nextIndex = 0
        size = 0
    }
}
