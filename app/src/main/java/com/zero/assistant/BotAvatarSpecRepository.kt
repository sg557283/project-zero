package com.zero.assistant

import android.content.Context
import androidx.annotation.Keep
import com.google.gson.Gson

@Keep
internal data class BotAvatarSpec(
    val theme_palette: Map<String, String> = emptyMap(),
    val avatars: List<BotAvatarDefinition> = emptyList(),
) {
    fun avatar(id: String): BotAvatarDefinition =
        avatars.firstOrNull { it.id == id } ?: error("Avatar spec '$id' is missing")
}

@Keep
internal data class BotAvatarDefinition(
    val id: String = "",
    val name: String = "",
    val mode: String = "",
    val type: String? = null,
    val concentric_rings: Int? = null,
    val petals_per_ring: Int? = null,
    val palette: Map<String, String> = emptyMap(),
    val layers: List<ArcReactorLayer> = emptyList(),
    val physics_3d: ArcReactorPhysics? = null,
    val colors: BotAvatarColors = BotAvatarColors(),
    val animation: BotAvatarAnimation = BotAvatarAnimation(),
)

@Keep
internal data class ArcReactorLayer(
    val name: String = "",
    val radius_ratio: Float? = null,
    val inner_ratio: Float? = null,
    val segments: Int? = null,
    val rivet_dots: Int? = null,
    val stipple_density: Float? = null,
    val color_start: String? = null,
    val color_end: String? = null,
    val coil_count: Int? = null,
    val coil_wire_striations: Int? = null,
    val oval_pills_per_quadrant: Int? = null,
    val quadrant_anchor_nodes: Int? = null,
    val radial_struts: Int? = null,
    val color: String? = null,
    val core_center: String? = null,
    val core_mid: String? = null,
    val core_outer_glow: String? = null,
    val stipple_grain: Boolean? = null,
    val rotation_deg_per_sec: Float? = null,
    val z_elevation_dp: Float? = null,
)

@Keep
internal data class ArcReactorPhysics(
    val perspective_camera_distance: Float = 12f,
    val idle_tilt_x_deg: Float = 10f,
    val idle_tilt_y_deg: Float = 10f,
    val gyroscope_parallax_enabled: Boolean = false,
    val idle_pump_scale_min: Float = 0.97f,
    val idle_pump_scale_max: Float = 1.03f,
    val speaking_pump_scale_max: Float = 1.11f,
    val thinking_speed_multiplier: Float = 2.4f,
    val ambient_star_particles: Int = 45,
)

@Keep
internal data class BotAvatarColors(
    val base: String? = null,
    val outer_petals: String? = null,
    val mid_scallops: String? = null,
    val inner_lotus: String? = null,
    val mirror_dots: String? = null,
    val center_core: String? = null,
    val outerPetal: String? = null,
    val violetRing: String? = null,
    val magentaRing: String? = null,
    val softPinkBase: String? = null,
    val cyanWave: String? = null,
    val goldAccent: String? = null,
    val mirrorTint: String? = null,
    val centerSilver: String? = null,
    val omStroke: String? = null,
)

@Keep
internal data class BotAvatarAnimation(
    val idle_zoom_min: Float? = null,
    val idle_zoom_max: Float? = null,
    val idle_pulse_duration_ms: Int? = null,
    val speaking_zoom_max: Float? = null,
    val ring_counter_rotation_deg_per_sec: Float? = null,
    val outerRotationDegPerSec: Float? = null,
    val innerCounterRotationDegPerSec: Float? = null,
    val breathingMinScale: Float? = null,
    val breathingMaxScale: Float? = null,
    val breathingPeriodMs: Int? = null,
    val speakingBoostMultiplier: Float? = null,
)

internal object BotAvatarSpecRepository {
    private const val ASSET_NAME = "bot_avatars_spec.json"
    @Volatile private var cached: BotAvatarSpec? = null

    fun load(context: Context): BotAvatarSpec {
        cached?.let { return it }
        return synchronized(this) {
            cached ?: context.applicationContext.assets.open(ASSET_NAME).bufferedReader().use {
                parse(it.readText()).also { spec -> cached = spec }
            }
        }
    }

    fun preload(context: Context): BotAvatarSpec = load(context)

    fun parse(json: String): BotAvatarSpec {
        val spec = Gson().fromJson(json, BotAvatarSpec::class.java)
            ?: throw IllegalArgumentException("Bot avatar spec is empty")
        val requiredPalette = setOf(
            "obsidian_bg", "luminous_teal", "deep_teal", "electric_purple", "royal_violet",
            "crisp_white", "silver_mist", "warm_gold_accent", "rose_coral_accent",
        )
        require(spec.theme_palette.keys == requiredPalette) { "Bot avatar theme palette is incomplete" }
        spec.theme_palette.values.forEach(::validateHex)

        val expectedIds = setOf("mandala_orb", "sacred_mandala", "iron_arc_reactor_3d")
        require(spec.avatars.map { it.id }.toSet() == expectedIds && spec.avatars.size == expectedIds.size) {
            "Avatar definitions must contain only Mandala Orb, Sacred Mandala, and Arc Reactor"
        }
        spec.avatars.forEach { avatar ->
            require(avatar.name.isNotBlank()) { "Avatar name is missing for ${avatar.id}" }
            require(
                avatar.mode in setOf("PUMPING_DESIGN", "PUMPING_3D_REACTOR") ||
                    avatar.type == "MANDALA",
            ) {
                "Invalid mode for avatar ${avatar.id}"
            }
            avatar.colors.hexColors().forEach(::validateHex)
            avatar.palette.values.forEach(::validateHex)
            avatar.layers.forEach { layer ->
                require(layer.name.isNotBlank()) { "Arc reactor layer name is missing" }
                listOfNotNull(
                    layer.color_start,
                    layer.color_end,
                    layer.color,
                    layer.core_center,
                    layer.core_mid,
                    layer.core_outer_glow,
                ).forEach(::validateHex)
                layer.radius_ratio?.let { require(it in 0f..1f) }
                layer.inner_ratio?.let { require(it in 0f..1f) }
                layer.stipple_density?.let { require(it in 0f..1f) }
                layer.rotation_deg_per_sec?.let { require(it.isFinite()) }
                layer.z_elevation_dp?.let { require(it.isFinite()) }
            }
            avatar.physics_3d?.let { physics ->
                require(physics.perspective_camera_distance > 0f && physics.perspective_camera_distance.isFinite())
                require(physics.idle_pump_scale_min in 0.5f..1.5f)
                require(physics.idle_pump_scale_max in physics.idle_pump_scale_min..1.5f)
                require(physics.speaking_pump_scale_max in physics.idle_pump_scale_max..1.5f)
                require(physics.ambient_star_particles in 0..200)
            }
            avatar.concentric_rings?.let { require(it in 1..16) }
            avatar.petals_per_ring?.let { require(it in 1..48) }
            avatar.animation.idle_pulse_duration_ms?.let { require(it in 500..20_000) }
            avatar.animation.breathingPeriodMs?.let { require(it in 500..20_000) }
            avatar.animation.idle_zoom_min?.let { require(it in 0.5f..1.5f) }
            avatar.animation.idle_zoom_max?.let { require(it in 0.5f..1.5f) }
            avatar.animation.breathingMinScale?.let { require(it in 0.5f..1.5f) }
            avatar.animation.breathingMaxScale?.let { require(it in 0.5f..1.5f) }
            avatar.animation.speakingBoostMultiplier?.let { require(it in 0.5f..3f) }
        }
        val reactor = spec.avatar("iron_arc_reactor_3d")
        require(reactor.layers.size == 5 && reactor.physics_3d != null) {
            "Arc Reactor specification is incomplete"
        }
        return spec
    }

    private fun validateHex(value: String) {
        require(HEX_PATTERN.matches(value)) { "Invalid avatar color '$value'" }
    }

    private fun BotAvatarColors.hexColors(): List<String> = listOfNotNull(
        base, outer_petals, mid_scallops, inner_lotus, mirror_dots, center_core,
        outerPetal, violetRing, magentaRing, softPinkBase, cyanWave, goldAccent,
        mirrorTint, centerSilver, omStroke,
    )

    private val HEX_PATTERN = Regex("#[0-9A-Fa-f]{6}")
}
