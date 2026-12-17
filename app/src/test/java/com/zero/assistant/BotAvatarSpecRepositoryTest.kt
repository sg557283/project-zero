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
            BotAvatarDefinition::class.java,
        )
        val merged = BotAvatarSpecRepository.parse(File(assets, "bot_avatars_spec.json").readText())
            .avatar(BotAvatarStyle.ARC_REACTOR_3D_CORE.specId())

        assertEquals("iron_arc_reactor_3d", standalone.id)
        assertEquals("3D Stipple Arc Reactor", standalone.name)
        assertEquals("PUMPING_3D_REACTOR", standalone.mode)
        assertEquals("#00F5D4", standalone.palette["plasma_teal"])
        assertEquals(5, standalone.layers.size)
        assertEquals(16, standalone.layers[1].coil_count)
        assertEquals(45, standalone.physics_3d?.ambient_star_particles)
        assertEquals(standalone, merged)
    }
}
