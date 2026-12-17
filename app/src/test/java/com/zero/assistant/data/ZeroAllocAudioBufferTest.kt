package com.zero.assistant.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZeroAllocAudioBufferTest {
    @Test
    fun reusesFixedFramesAndPreservesOrderAcrossWraparound() {
        val buffer = ZeroAllocAudioBuffer(frameSize = 3, capacityFrames = 2)
        val output = ShortArray(3)

        assertTrue(buffer.writeShortFrame(shortArrayOf(1, 2, 3)))
        assertTrue(buffer.writeShortFrame(shortArrayOf(4, 5, 6)))
        assertFalse(buffer.writeShortFrame(shortArrayOf(7, 8, 9)))
        assertTrue(buffer.readShortFrameInto(output))
        assertArrayEquals(shortArrayOf(1, 2, 3), output)
        assertTrue(buffer.writeShortFrame(shortArrayOf(7, 8, 9)))
        assertTrue(buffer.readShortFrameInto(output))
        assertArrayEquals(shortArrayOf(4, 5, 6), output)
        assertTrue(buffer.readShortFrameInto(output))
        assertArrayEquals(shortArrayOf(7, 8, 9), output)
        assertFalse(buffer.readShortFrameInto(output))
    }

    @Test
    fun storesFloatAndPcm16ViewsWithoutAllocatingPerFrame() {
        val buffer = ZeroAllocAudioBuffer(frameSize = 2, capacityFrames = 1)
        val shorts = ShortArray(2)
        val floats = FloatArray(2)

        assertTrue(buffer.writeFloatFrame(floatArrayOf(0.5f, -0.5f)))
        assertTrue(buffer.readShortFrameInto(shorts))
        assertArrayEquals(shortArrayOf(16_384, -16_384), shorts)

        assertTrue(buffer.writeShortFrame(shortArrayOf(8_192, -8_192)))
        assertTrue(buffer.readFloatFrameInto(floats))
        assertEquals(0.25f, floats[0], 0.0001f)
        assertEquals(-0.25f, floats[1], 0.0001f)
    }
}
