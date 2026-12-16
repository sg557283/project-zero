package com.zero.assistant

import android.content.Context
import com.google.gson.Gson
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal data class BotAvatarSpec(
    val theme_palette: Map<String, String> = emptyMap(),
    val avatars: List<BotAvatarDefinition> = emptyList(),
) {
    fun avatar(id: String): BotAvatarDefinition =
        avatars.firstOrNull { it.id == id } ?: error("Avatar spec '$id' is missing")
}
internal data class BotAvatarDefinition(
    val id: String = "",
    val name: String = "",
    val mode: String = "",
    val grid_resolution: String? = null,
    val dot_min_radius_dp: Float? = null,
    val dot_max_radius_dp: Float? = null,
    val left_edge_dispersion: Float? = null,
    val particle_count: Int? = null,
    val dot_radius_dp: Float? = null,
    val circular_mask: Boolean? = null,
    val concentric_rings: Int? = null,
    val petals_per_ring: Int? = null,
    val colors: BotAvatarColors = BotAvatarColors(),
    val animation: BotAvatarAnimation = BotAvatarAnimation(),
)

internal data class BotAvatarColors(
    val base: String? = null,
    val primary_dots: String? = null,
    val shadow_dots: String? = null,
    val aura_glow: String? = null,
    val highlight_stipple: String? = null,
    val midtone_stipple: String? = null,
    val eye_focus: String? = null,
    val secondary_dots: String? = null,
    val ring_stroke: String? = null,
    val face_dots: String? = null,
    val brow_mouth_accent: String? = null,
    val halo_gradient: List<String>? = null,
    val outer_petals: String? = null,
    val mid_scallops: String? = null,
    val inner_lotus: String? = null,
    val mirror_dots: String? = null,
    val center_core: String? = null,
)

internal data class BotAvatarAnimation(
    val mouth_lip_sync_gain: Float? = null,
    val particle_drift_px: Float? = null,
    val blink_interval_ms: Int? = null,
    val swirl_amplitude_deg: Float? = null,
    val eye_micro_saccade_ms: Int? = null,
    val supports_emotions: List<String>? = null,
    val idle_zoom_min: Float? = null,
    val idle_zoom_max: Float? = null,
    val idle_pulse_duration_ms: Int? = null,
    val speaking_zoom_max: Float? = null,
    val ring_counter_rotation_deg_per_sec: Float? = null,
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
        val expectedIds = setOf(
            "halftone_side_dissolve", "stipple_3d_face", "classic_halftone_portrait",
            "expressive_halftone_moon", "sacred_mandala_orb",
        )
        require(spec.avatars.map { it.id }.toSet() == expectedIds && spec.avatars.size == expectedIds.size) {
            "Bot avatar definitions are missing, duplicated, or unexpected"
        }
        spec.avatars.forEach { avatar ->
            require(avatar.name.isNotBlank()) { "Avatar name is missing for ${avatar.id}" }
            require(avatar.mode in setOf("INTERACTIVE_FACE", "PUMPING_DESIGN")) {
                "Invalid mode for avatar ${avatar.id}"
            }
            avatar.colors.hexColors().forEach(::validateHex)
            avatar.colors.halo_gradient?.forEach(::validateHex)
            avatar.grid_resolution?.let { resolution ->
                require(GRID_PATTERN.matches(resolution)) { "Invalid grid resolution for ${avatar.id}" }
            }
            avatar.dot_min_radius_dp?.let { require(it > 0f && it.isFinite()) }
            avatar.dot_max_radius_dp?.let { require(it > 0f && it.isFinite()) }
            require(
                avatar.dot_min_radius_dp == null || avatar.dot_max_radius_dp == null ||
                    avatar.dot_min_radius_dp <= avatar.dot_max_radius_dp,
            ) { "Invalid dot radius range for ${avatar.id}" }
            avatar.particle_count?.let { require(it in 1..5_000) }
            avatar.concentric_rings?.let { require(it in 1..16) }
            avatar.petals_per_ring?.let { require(it in 1..48) }
            avatar.animation.mouth_lip_sync_gain?.let { require(it in 0f..3f) }
            avatar.animation.blink_interval_ms?.let { require(it in 500..20_000) }
            avatar.animation.idle_pulse_duration_ms?.let { require(it in 500..20_000) }
        }
        return spec
    }

    private fun validateHex(value: String) {
        require(HEX_PATTERN.matches(value)) { "Invalid avatar color '$value'" }
    }

    private fun BotAvatarColors.hexColors(): List<String> = listOfNotNull(
        base, primary_dots, shadow_dots, aura_glow, highlight_stipple, midtone_stipple,
        eye_focus, secondary_dots, ring_stroke, face_dots, brow_mouth_accent,
        outer_petals, mid_scallops, inner_lotus, mirror_dots, center_core,
    )

    private val HEX_PATTERN = Regex("#[0-9A-Fa-f]{6}")
    private val GRID_PATTERN = Regex("[1-9][0-9]{0,2}x[1-9][0-9]{0,2}")
}

internal data class AvatarDot(
    val x: Float,
    val y: Float,
    val radiusDp: Float,
    val color: String,
    val alpha: Float = 1f,
)

internal object BotAvatarArtwork {
    fun dots(
        avatar: BotAvatarDefinition,
        diameterPx: Float,
        phase: Float,
        amplitude: Float,
        speaking: Boolean,
        emotion: String? = null,
    ): List<AvatarDot> = when (avatar.id) {
        "stipple_3d_face" -> stippleDots(avatar, diameterPx, phase, amplitude, speaking)
        else -> halftoneDots(avatar, diameterPx, phase, amplitude, speaking, emotion)
    }

    private fun halftoneDots(
        avatar: BotAvatarDefinition,
        diameterPx: Float,
        phase: Float,
        amplitude: Float,
        speaking: Boolean,
        emotion: String?,
    ): List<AvatarDot> {
        val (columns, rows) = avatar.grid_resolution.orEmpty().split('x').mapNotNull(String::toIntOrNull)
            .let { it.getOrNull(0).orDefault(32) to it.getOrNull(1).orDefault(32) }
        val output = ArrayList<AvatarDot>(columns * rows)
        val minRadius = avatar.dot_min_radius_dp ?: 0.35f
        val maxRadius = avatar.dot_max_radius_dp ?: 2f
        val mouthGain = avatar.animation.mouth_lip_sync_gain ?: 1f
        val drift = avatar.animation.particle_drift_px ?: 0f
        val primary = avatar.colors.primary_dots ?: avatar.colors.face_dots ?: "#F8FAFC"
        val shadow = avatar.colors.shadow_dots ?: avatar.colors.secondary_dots ?: primary
        val accent = avatar.colors.brow_mouth_accent ?: avatar.colors.aura_glow ?: primary
        val blinkInterval = avatar.animation.blink_interval_ms
        val blinkProgress = blinkInterval?.let { ((phase * 1_000f) % it) / it }
        val blinkScale = if (blinkProgress != null && blinkProgress < 0.045f) {
            (blinkProgress / 0.045f).coerceAtLeast(0.06f)
        } else {
            1f
        }
        val activeEmotion = emotion?.takeIf { it in avatar.animation.supports_emotions.orEmpty() }
        for (row in 0 until rows) for (column in 0 until columns) {
            val nx0 = (column / (columns - 1f)) * 2f - 1f
            val ny = (row / (rows - 1f)) * 2f - 1f
            val headHalfWidth = (0.68f - abs(ny) * 0.12f).coerceAtLeast(0.42f)
            val profileRight = when (avatar.id) {
                "halftone_side_dissolve" -> when {
                    ny < -0.28f -> 0.20f
                    ny < -0.02f -> 0.20f + (ny + 0.28f) * 0.20f
                    ny < 0.18f -> 0.25f + (ny + 0.02f) * 0.65f
                    else -> 0.38f - (ny - 0.18f) * 0.72f
                }
                else -> headHalfWidth
            }
            val inside = if (avatar.circular_mask == true) {
                nx0 * nx0 + ny * ny <= 0.78f
            } else {
                nx0 in -headHalfWidth..profileRight && ny in -0.88f..0.88f
            }
            if (!inside) continue
            val normalizedX = if (avatar.id == "halftone_side_dissolve") nx0 + 0.23f else nx0
            val eyeY = -0.25f
            val eyeLeft = abs(normalizedX + 0.27f) < 0.16f && abs(ny - eyeY) < 0.09f
            val eyeRight = avatar.id != "halftone_side_dissolve" &&
                abs(normalizedX - 0.27f) < 0.16f && abs(ny - eyeY) < 0.09f
            val eye = eyeLeft || eyeRight
            val mouthX = if (avatar.id == "halftone_side_dissolve") 0.12f else 0f
            val mouthY = if (activeEmotion == "SAD") 0.48f else 0.43f
            val mouthWidth = if (activeEmotion == "SURPRISED") 0.25f else 0.19f
            val mouthHeight = if (activeEmotion == "SURPRISED") 0.12f else 0.075f
            val mouth = abs(normalizedX - mouthX) < mouthWidth && abs(ny - mouthY) < mouthHeight
            val nose = abs(normalizedX - if (avatar.id == "halftone_side_dissolve") 0.28f else 0f) < 0.10f &&
                ny in -0.03f..0.27f
            val light = (1f - abs(normalizedX) * 0.36f - abs(ny + 0.03f) * 0.28f).coerceIn(0f, 1f)
            val spacing = 2f / maxOf(columns, rows)
            val dispersionSeed = ((row * 73 + column * 151) % 101) / 100f - 0.5f
            val disperse = if (avatar.id == "halftone_side_dissolve" && nx0 < -0.2f) {
                dispersionSeed * spacing * 2f * (avatar.left_edge_dispersion ?: 0f)
            } else 0f
            val driftNorm = if (diameterPx > 0f) sin(phase + row * 0.19f) * drift / diameterPx * 2f else 0f
            val lipWave = 0.55f + 0.45f * (0.5f + 0.5f * sin(phase * 3f + row * 0.17f))
            val lipPulse = if (speaking && mouth) amplitude.coerceIn(0f, 1f) * mouthGain * lipWave else 0f
            val mouthTravel = if (mouth) kotlin.math.sign(ny - mouthY) * lipPulse * 0.035f else 0f
            val expressiveEyeRadius = when {
                activeEmotion == "WINK" && eyeLeft -> minRadius
                activeEmotion == "SURPRISED" -> maxRadius
                activeEmotion == "LAUGH" -> maxRadius * 0.68f
                activeEmotion == "SAD" -> maxRadius * 0.76f
                else -> maxRadius * 0.92f * blinkScale
            }
            val radius = when {
                eye -> expressiveEyeRadius.coerceAtLeast(minRadius)
                mouth && activeEmotion == "SURPRISED" -> maxRadius * 0.9f
                mouth -> minRadius + (maxRadius - minRadius) * 0.55f
                nose -> maxRadius * 0.62f
                else -> minRadius + (maxRadius - minRadius) * (light * 0.48f + ((row + column) % 7) / 18f)
            }.coerceIn(minRadius, maxRadius)
            val color = when {
                activeEmotion != null && (eye || mouth) -> accent
                avatar.id == "expressive_halftone_moon" && (eye || mouth || nose) -> accent
                eye || mouth -> primary
                light < 0.40f -> shadow
                else -> primary
            }
            output += AvatarDot(
                x = (nx0 + disperse + driftNorm).coerceIn(-1f, 1f),
                y = ny + mouthTravel,
                radiusDp = radius,
                color = color,
                alpha = if (avatar.id == "halftone_side_dissolve" && nx0 < -0.2f) {
                    (0.52f + ((row * 37 + column * 17) % 48) / 100f).coerceIn(0.52f, 1f)
                } else {
                    if (light < 0.4f) 0.76f else 1f
                },
            )
        }
        return output
    }

    private fun stippleDots(
        avatar: BotAvatarDefinition,
        diameterPx: Float,
        phase: Float,
        amplitude: Float,
        speaking: Boolean,
    ): List<AvatarDot> {
        val count = avatar.particle_count ?: 650
        val colors = avatar.colors
        val output = ArrayList<AvatarDot>(count)
        val rotation = if (speaking) 0f else {
            sin(phase * 0.8f) * (avatar.animation.swirl_amplitude_deg ?: 3.5f) * PI.toFloat() / 180f
        }
        val drift = (avatar.animation.mouth_lip_sync_gain ?: 1f) * amplitude.coerceIn(0f, 1f)
        val saccadeDuration = avatar.animation.eye_micro_saccade_ms ?: 1_800
        val saccadePhase = (phase * 1_000f % saccadeDuration) / saccadeDuration
        for (index in 0 until count) {
            val fraction = (index + 0.5f) / count
            val angle = index * 2.3999632f + rotation
            val radial = kotlin.math.sqrt(fraction)
            val x0 = cos(angle) * radial * 0.77f
            val y0 = sin(angle) * radial * 0.88f
            val contour = 0.48f + 0.11f * sin(y0 * 5f)
            val insideFace = x0 > -0.42f && x0 < contour && y0 in -0.72f..0.66f
            val eye = insideFace && abs(x0 - 0.06f) < 0.075f && abs(y0 + 0.25f) < 0.045f
            val mouth = insideFace && x0 in 0.02f..0.28f && abs(y0 - 0.38f) < 0.035f
            val lipWave = 0.55f + 0.45f * (0.5f + 0.5f * sin(phase * 3f + index * 0.1f))
            val mouthTravel = if (speaking && mouth) kotlin.math.sign(y0 - 0.38f) * drift * lipWave * 0.018f else 0f
            val hash = (index * 37 % 97) / 96f
            val color = when {
                eye -> colors.eye_focus ?: "#FFFFFF"
                insideFace -> colors.eye_focus ?: "#FFFFFF"
                hash < 0.52f -> colors.highlight_stipple ?: "#00E5D4"
                else -> colors.midtone_stipple ?: "#8B5CF6"
            }
            val microSaccade = if (eye && diameterPx > 0f) {
                sin(saccadePhase * 2f * PI.toFloat() + index) * 0.003f
            } else 0f
            output += AvatarDot(
                x = (x0 + microSaccade).coerceIn(-1f, 1f),
                y = y0 + mouthTravel,
                radiusDp = avatar.dot_radius_dp ?: 0.75f,
                color = color,
                alpha = if (insideFace) 0.95f else (0.35f + hash * 0.35f),
            )
        }
        return output
    }

    private fun Int?.orDefault(default: Int): Int = this ?: default
}
