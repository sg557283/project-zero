package com.zero.assistant.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PcmFrameRingBufferTest {
    @Test
    fun drainsFramesInCaptureOrderAndKeepsOnlyTheNewestFrames() {
        val buffer = PcmFrameRingBuffer(capacity = 3)
        val first = byteArrayOf(1)
        buffer.add(first)
        first[0] = 9
        buffer.add(byteArrayOf(2))
        buffer.add(byteArrayOf(3))
        buffer.add(byteArrayOf(4))

        val frames = buffer.drain()

        assertEquals(3, frames.size)
        assertArrayEquals(byteArrayOf(2), frames[0])
        assertArrayEquals(byteArrayOf(3), frames[1])
        assertArrayEquals(byteArrayOf(4), frames[2])
        assertEquals(emptyList<ByteArray>(), buffer.drain())
    }
}
