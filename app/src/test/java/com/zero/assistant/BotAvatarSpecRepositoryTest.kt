package com.zero.assistant

import com.google.gson.Gson
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BotAvatarSpecRepositoryTest {
    private val assets = File("src/main/assets")

    @Test
    fun avatarCatalogContainsOnlyTheTwoMandalaStylesAndArcReactor() {
        val spec = BotAvatarSpecRepository.parse(File(assets, "bot_avatars_spec.json").readText())

        assertEquals(
            setOf("mandala_orb", "sacred_mandala", "iron_arc_reactor_3d"),
            spec.avatars.map { it.id }.toSet(),
        )
        assertEquals(3, spec.avatars.size)
        assertEquals(
            setOf(
                BotAvatarStyle.MANDALA_GEOMETRIC_ORB,
                BotAvatarStyle.SACRED_MANDALA,
                BotAvatarStyle.ARC_REACTOR_3D_CORE,
            ),
            BotAvatarStyle.entries.toSet(),
        )
        assertEquals("mandala_orb", BotAvatarStyle.MANDALA_GEOMETRIC_ORB.specId())
        assertEquals("sacred_mandala", BotAvatarStyle.SACRED_MANDALA.specId())
        assertEquals(6, spec.avatar("mandala_orb").concentric_rings)
        assertEquals(12, spec.avatar("mandala_orb").petals_per_ring)
        assertEquals("#7EC8E3", spec.avatar("sacred_mandala").colors.outerPetal)
        assertEquals(8f, spec.avatar("sacred_mandala").animation.outerRotationDegPerSec)
    }

    @Test
    fun removedAvatarDefinitionsAreRejectedByCatalogValidation() {
        val source = File(assets, "bot_avatars_spec.json").readText()
        val withRemovedAvatar = source.replace(
            "\"id\": \"mandala_orb\"",
            "\"id\": \"classic_led_bot\"",
        )

        val failure = runCatching { BotAvatarSpecRepository.parse(withRemovedAvatar) }.exceptionOrNull()
        assertNotNull(failure)
        assertTrue(failure?.message.orEmpty().contains("only Mandala Orb, Sacred Mandala, and Arc Reactor"))
    }

    @Test
    fun standaloneArcReactorSpecMatchesTheMergedCatalogDefinition() {
        val standalone = Gson().fromJson(
            File(assets, "arc_reactor_3d_spec.json").readText(),
            StaticArcReactorSpec::class.java,
        )
        val merged = BotAvatarSpecRepository.parse(
            File(assets, "bot_avatars_spec.json").readText(),
            File(assets, "arc_reactor_3d_spec.json").readText(),
        )
            .avatar(BotAvatarStyle.ARC_REACTOR_3D_CORE.specId())

        assertEquals("zero_stipple_arc_reactor_static", standalone.id)
        assertEquals(320f, standalone.canvas.sizeDp)
        assertEquals(0.46f, standalone.canvas.radiusScale)
        assertEquals(false, standalone.animation.rotationEnabled)
        assertEquals("#3CE8C3", standalone.palette["coreTeal"])
        assertEquals(16, standalone.layers.outerArmorRing.notches.count)
        assertEquals(16, standalone.layers.turbineCoilRing.coilCount)
        assertEquals(20, standalone.layers.capsuleAndBullseyeTrack.capsuleSlots.totalCount)
        assertEquals(4200, standalone.layers.stippleTextureOverlay.count)
        assertEquals(standalone, merged.stipple_arc_reactor)
    }
}
