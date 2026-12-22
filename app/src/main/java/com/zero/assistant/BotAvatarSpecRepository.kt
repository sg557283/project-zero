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
    val stipple_arc_reactor: StaticArcReactorSpec? = null,
    val colors: BotAvatarColors = BotAvatarColors(),
    val animation: BotAvatarAnimation = BotAvatarAnimation(),
)

@Keep
internal data class StaticArcReactorSpec(
    val id: String = "",
    val version: String = "",
    val canvas: StaticReactorCanvas = StaticReactorCanvas(),
    val animation: StaticReactorAnimation = StaticReactorAnimation(),
    val palette: Map<String, String> = emptyMap(),
    val layers: StaticReactorLayers = StaticReactorLayers(),
)

@Keep
internal data class StaticReactorCanvas(
    val sizeDp: Float = 320f,
    val radiusScale: Float = 0.46f,
    val background: String = "#060A0F",
)

@Keep
internal data class StaticReactorAnimation(
    val rotationEnabled: Boolean = false,
    val outerRotationDeg: Float = 0f,
    val innerRotationDeg: Float = 0f,
    val zoomEnabled: Boolean = false,
    val pulseEnabled: Boolean = false,
    val scale: Float = 1f,
)

@Keep
internal data class StaticReactorLayers(
    val ambientAura: ReactorAura = ReactorAura(),
    val starField: ReactorStarField = ReactorStarField(),
    val outerArmorRing: ReactorOuterArmorRing = ReactorOuterArmorRing(),
    val turbineCoilRing: ReactorTurbineCoilRing = ReactorTurbineCoilRing(),
    val capsuleAndBullseyeTrack: ReactorCapsuleTrack = ReactorCapsuleTrack(),
    val innerBridgeAssembly: ReactorInnerBridgeAssembly = ReactorInnerBridgeAssembly(),
    val centralCore: ReactorCentralCore = ReactorCentralCore(),
    val stippleTextureOverlay: ReactorStippleTexture = ReactorStippleTexture(),
)

@Keep
internal data class ReactorColorStop(val color: String = "#000000", val alpha: Float = 1f)

@Keep
internal data class ReactorAura(val radiusMultiplier: Float = 1f, val stops: List<ReactorColorStop> = emptyList())

@Keep
internal data class ReactorStarField(
    val count: Int = 0,
    val seed: Long = 0L,
    val distanceRange: List<Float> = emptyList(),
    val radiusRangePx: List<Float> = emptyList(),
    val alphaRange: List<Float> = emptyList(),
    val colors: List<String> = emptyList(),
)

@Keep
internal data class ReactorStroke(val color: String = "#000000", val alpha: Float = 1f, val widthPx: Float = 1f)

@Keep
internal data class ReactorNotches(
    val count: Int = 0,
    val angleOffsetDeg: Float = 0f,
    val widthRatio: Float = 0f,
    val heightRatio: Float = 0f,
    val topInsetPx: Float = 0f,
    val fillColor: String = "#000000",
    val strokeColor: String = "#000000",
    val strokeAlpha: Float = 1f,
    val strokeWidthPx: Float = 1f,
)

@Keep
internal data class ReactorOuterArmorRing(
    val innerRadius: Float = 0f,
    val outerRadius: Float = 1f,
    val gradient: List<ReactorColorStop> = emptyList(),
    val outerRimStroke: ReactorStroke = ReactorStroke(),
    val innerRimStroke: ReactorStroke = ReactorStroke(),
    val notches: ReactorNotches = ReactorNotches(),
)

@Keep
internal data class ReactorWireWindings(
    val divisions: Int = 0,
    val color: String = "#000000",
    val alpha: Float = 1f,
    val strokeWidthPx: Float = 1f,
)

@Keep
internal data class ReactorCoilOutline(val color: String = "#000000", val alpha: Float = 1f, val strokeWidthPx: Float = 1f)

@Keep
internal data class ReactorDividerBars(
    val angleOffsetDeg: Float = 0f,
    val widthToCoilRatio: Float = 0f,
    val gradientTopToBottom: List<String> = emptyList(),
)

@Keep
internal data class ReactorTurbineCoilRing(
    val innerRadius: Float = 0f,
    val outerRadius: Float = 1f,
    val chamberColor: String = "#000000",
    val coilCount: Int = 0,
    val coilWidthCircumferenceRatio: Float = 0f,
    val coilHeightSpanRatio: Float = 0f,
    val cornerRadiusPx: Float = 0f,
    val coilGradientTopToBottom: List<String> = emptyList(),
    val wireWindings: ReactorWireWindings = ReactorWireWindings(),
    val coilOutline: ReactorCoilOutline = ReactorCoilOutline(),
    val dividerBars: ReactorDividerBars = ReactorDividerBars(),
)

@Keep
internal data class ReactorBullseyes(
    val anglesDeg: List<Float> = emptyList(),
    val radiusToTrackRatio: Float = 0f,
    val fillColor: String = "#000000",
    val ringColor: String = "#000000",
    val ringWidthPx: Float = 1f,
    val centerDotRatio: Float = 0f,
)

@Keep
internal data class ReactorCapsuleSlots(
    val perQuadrant: Int = 0,
    val stepDeg: Float = 0f,
    val totalCount: Int = 0,
    val widthToTrackRatio: Float = 0f,
    val heightToTrackRatio: Float = 0f,
    val fillColor: String = "#000000",
    val strokeColor: String = "#000000",
    val strokeAlpha: Float = 1f,
    val strokeWidthPx: Float = 1f,
)

@Keep
internal data class ReactorCapsuleTrack(
    val innerRadius: Float = 0f,
    val outerRadius: Float = 1f,
    val trackGradient: List<ReactorColorStop> = emptyList(),
    val rimStroke: ReactorStroke = ReactorStroke(),
    val cardinalBullseyes: ReactorBullseyes = ReactorBullseyes(),
    val capsuleSlots: ReactorCapsuleSlots = ReactorCapsuleSlots(),
)

@Keep
internal data class ReactorBridges(
    val count: Int = 0,
    val angleStepDeg: Float = 0f,
    val angleOffsetDeg: Float = 0f,
    val widthToCoreRatio: Float = 0f,
    val heightSpanMultiplier: Float = 1f,
    val cornerRadiusPx: Float = 0f,
    val fillColor: String = "#000000",
    val strokeColor: String = "#000000",
    val strokeAlpha: Float = 1f,
    val strokeWidthPx: Float = 1f,
)

@Keep
internal data class ReactorInnerBridgeAssembly(
    val coreRadius: Float = 0f,
    val ringInnerRadius: Float = 0f,
    val ringOuterRadius: Float = 1f,
    val moatColor: String = "#000000",
    val ringFill: ReactorColorStop = ReactorColorStop(),
    val rimStroke: ReactorStroke = ReactorStroke(),
    val bridges: ReactorBridges = ReactorBridges(),
)

@Keep
internal data class ReactorCentralCore(
    val radius: Float = 0f,
    val glowRadiusMultiplier: Float = 1f,
    val scale: Float = 1f,
    val stops: List<ReactorColorStop> = emptyList(),
)

@Keep
internal data class ReactorRadialColorBand(
    val maxNormR: Float = 1f,
    val color: String? = null,
    val lerpFrom: String? = null,
    val lerpTo: String? = null,
    val alphaMultiplier: Float = 1f,
)

@Keep
internal data class ReactorStippleTexture(
    val count: Int = 0,
    val seed: Long = 0L,
    val radialDistribution: String = "sqrt_uniform",
    val dotSizeRangePx: List<Float> = emptyList(),
    val alphaRange: List<Float> = emptyList(),
    val darkGrainProbability: Float = 0f,
    val darkGrainAlphaMultiplier: Float = 1f,
    val radialColorBands: List<ReactorRadialColorBand> = emptyList(),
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
    private const val REACTOR_ASSET_NAME = "arc_reactor_3d_spec.json"
    @Volatile private var cached: BotAvatarSpec? = null

    fun load(context: Context): BotAvatarSpec {
        cached?.let { return it }
        return synchronized(this) {
            cached ?: context.applicationContext.assets.open(ASSET_NAME).bufferedReader().use { avatars ->
                val reactor = context.applicationContext.assets.open(REACTOR_ASSET_NAME).bufferedReader().use { it.readText() }
                parse(avatars.readText(), reactor).also { spec -> cached = spec }
            }
        }
    }

    fun preload(context: Context): BotAvatarSpec = load(context)

    fun parse(json: String, reactorJson: String? = null): BotAvatarSpec {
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
        val staticReactor = reactorJson?.let {
            Gson().fromJson(it, StaticArcReactorSpec::class.java)
                ?: throw IllegalArgumentException("Static arc reactor specification is empty")
        }
        staticReactor?.let(::validateStaticReactor)
        return if (staticReactor == null) {
            spec
        } else {
            spec.copy(avatars = spec.avatars.map { avatar ->
                if (avatar.id == "iron_arc_reactor_3d") avatar.copy(stipple_arc_reactor = staticReactor) else avatar
            })
        }
    }

    private fun validateStaticReactor(spec: StaticArcReactorSpec) {
        require(spec.id == "zero_stipple_arc_reactor_static") { "Static arc reactor specification has an unexpected id" }
        require(spec.canvas.sizeDp > 0f && spec.canvas.radiusScale in 0f..0.5f)
        require(spec.animation.scale > 0f && !spec.animation.rotationEnabled && !spec.animation.zoomEnabled && !spec.animation.pulseEnabled)
        (spec.palette.values + spec.canvas.background).forEach(::validateHex)
        val layers = spec.layers
        (layers.ambientAura.stops.map { it.color } +
            layers.outerArmorRing.gradient.map { it.color } +
            layers.turbineCoilRing.coilGradientTopToBottom +
            layers.capsuleAndBullseyeTrack.trackGradient.map { it.color } +
            layers.innerBridgeAssembly.ringFill.color +
            layers.centralCore.stops.map { it.color } +
            layers.starField.colors +
            layers.outerArmorRing.notches.fillColor + layers.outerArmorRing.notches.strokeColor +
            layers.turbineCoilRing.chamberColor + layers.turbineCoilRing.wireWindings.color +
            layers.turbineCoilRing.coilOutline.color + layers.turbineCoilRing.dividerBars.gradientTopToBottom +
            layers.capsuleAndBullseyeTrack.cardinalBullseyes.fillColor +
            layers.capsuleAndBullseyeTrack.cardinalBullseyes.ringColor +
            layers.capsuleAndBullseyeTrack.capsuleSlots.fillColor +
            layers.capsuleAndBullseyeTrack.capsuleSlots.strokeColor +
            layers.innerBridgeAssembly.moatColor + layers.innerBridgeAssembly.rimStroke.color +
            layers.innerBridgeAssembly.bridges.fillColor + layers.innerBridgeAssembly.bridges.strokeColor +
            layers.stippleTextureOverlay.radialColorBands.flatMap { listOfNotNull(it.color, it.lerpFrom, it.lerpTo) }
            ).forEach(::validateHex)
        require(layers.starField.count >= 0 && layers.stippleTextureOverlay.count >= 0)
        require(layers.outerArmorRing.notches.count > 0 && layers.turbineCoilRing.coilCount > 0)
        require(layers.capsuleAndBullseyeTrack.capsuleSlots.totalCount > 0 && layers.innerBridgeAssembly.bridges.count > 0)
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
