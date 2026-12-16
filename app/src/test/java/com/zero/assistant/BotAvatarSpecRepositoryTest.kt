package com.zero.assistant

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BotAvatarSpecRepositoryTest {
    @Test
    fun bundledAvatarSpecHasExactPaletteAndArtworkDimensions() {
        val source = File("src/main/assets/bot_avatars_spec.json")
        val spec = BotAvatarSpecRepository.parse(source.readText())

        assertEquals(
            mapOf(
                "obsidian_bg" to "#080A0F",
                "luminous_teal" to "#00E5D4",
                "deep_teal" to "#0D9488",
                "electric_purple" to "#8B5CF6",
                "royal_violet" to "#7C3AED",
                "crisp_white" to "#F8FAFC",
                "silver_mist" to "#CBD5E1",
                "warm_gold_accent" to "#FACC15",
                "rose_coral_accent" to "#F43F5E",
            ),
            spec.theme_palette,
        )
        assertEquals(6, spec.avatar("sacred_mandala_orb").concentric_rings)
        assertEquals(12, spec.avatar("sacred_mandala_orb").petals_per_ring)

        val sideProfile = spec.avatar("halftone_side_dissolve")
        assertEquals("36x36", sideProfile.grid_resolution)
        val dots = BotAvatarArtwork.dots(
            sideProfile,
            diameterPx = 120f,
            phase = 0f,
            amplitude = 0f,
            speaking = false,
        )
        assertTrue(dots.size > 250)
        assertTrue(dots.all { it.radiusDp in 0.4f..2.3f })
        assertEquals(650, BotAvatarArtwork.dots(
            spec.avatar("stipple_3d_face"),
            diameterPx = 120f,
            phase = 0f,
            amplitude = 0f,
            speaking = false,
        ).size)
    }

    @Test
    fun speakingAmplitudeMovesHalftoneMouthDotsWithoutBreakingRadiusLimits() {
        val avatar = BotAvatarSpecRepository.parse(File("src/main/assets/bot_avatars_spec.json").readText())
            .avatar("classic_halftone_portrait")
        val idle = BotAvatarArtwork.dots(avatar, 120f, 0f, 0f, false)
        val speaking = BotAvatarArtwork.dots(avatar, 120f, 1f, 1f, true)

        assertEquals(idle.size, speaking.size)
        assertTrue(speaking.all { it.radiusDp in 0.3f..2.5f })
        assertTrue(speaking.zip(idle).any { (talking, still) -> talking.y != still.y })
    }

    @Test
    fun expressiveMoonAppliesConfiguredSurprisedEmotion() {
        val avatar = BotAvatarSpecRepository.parse(File("src/main/assets/bot_avatars_spec.json").readText())
            .avatar("expressive_halftone_moon")
        val neutral = BotAvatarArtwork.dots(avatar, 120f, 1f, 0f, false)
        val surprised = BotAvatarArtwork.dots(avatar, 120f, 1f, 0f, false, "SURPRISED")

        assertTrue("SURPRISED" in avatar.animation.supports_emotions.orEmpty())
        assertEquals(neutral.size, surprised.size)
        assertTrue(neutral.zip(surprised).any { (still, expressive) -> still.radiusDp != expressive.radiusDp })
    }

    @Test
    fun newHomeOrbDesignsLoadExactPalettesAndGenerateProceduralArtwork() {
        val spec = BotAvatarSpecRepository.parse(File("src/main/assets/bot_avatars_spec.json").readText())
        val mandala = spec.avatar("sacred_mandala")
        val muse = spec.avatar("halftone_muse")

        assertEquals("MANDALA", mandala.type)
        assertEquals("#7EC8E3", mandala.colors.outerPetal)
        assertEquals(8.0f, mandala.animation.outerRotationDegPerSec)
        assertEquals("HALFTONE_PORTRAIT", muse.type)
        assertEquals("#38BDF8", muse.colors.dotAccent)
        assertTrue(BotAvatarArtwork.dots(muse, 160f, 0f, 0f, false).size > 500)
    }
}
