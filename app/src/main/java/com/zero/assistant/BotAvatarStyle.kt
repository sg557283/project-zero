package com.zero.assistant

import android.content.Context
import android.net.Uri

enum class BotAvatarStyle(val title: String, val description: String) {
    CLASSIC_LED_BOT("Classic LED Bot", "Expressive dot-matrix eyes and mouth"),
    HALFTONE_PORTRAIT_FACE("Halftone Portrait", "Glowing variable-size portrait dots"),
    HALFTONE_SIDE_DISSOLVE("Dissolving Halftone Profile", "A profile dissolving into drifting halftone dots"),
    CLASSIC_HALFTONE_PORTRAIT("Monochrome Halftone Muse", "A high-density monochrome dot portrait"),
    HALFTONE_MUSE("Halftone Muse", "A living sky-blue halftone portrait"),
    EXPRESSIVE_HALFTONE_MOON("Expressive Halftone Moon", "An expressive circular halftone face"),
    PARTICLE_STIPPLE_FACE("Particle Stipple", "A softly swirling teal and purple profile"),
    MANDALA_GEOMETRIC_ORB("Mandala Orb", "A breathing geometric lattice"),
    SACRED_MANDALA("Sacred Mandala", "A breathing, rotating procedural mandala"),
    CUSTOM_IMAGE_AVATAR("Custom Image", "A gallery image with an optional talking pulse"),
}

enum class CustomAvatarMotion {
    TALKING_FACE,
    PUMPING_DESIGN,
}

internal fun BotAvatarStyle.specId(): String = when (this) {
    BotAvatarStyle.HALFTONE_SIDE_DISSOLVE -> "halftone_side_dissolve"
    BotAvatarStyle.PARTICLE_STIPPLE_FACE -> "stipple_3d_face"
    BotAvatarStyle.CLASSIC_HALFTONE_PORTRAIT -> "classic_halftone_portrait"
    BotAvatarStyle.HALFTONE_MUSE -> "halftone_muse"
    BotAvatarStyle.EXPRESSIVE_HALFTONE_MOON -> "expressive_halftone_moon"
    BotAvatarStyle.MANDALA_GEOMETRIC_ORB -> "sacred_mandala_orb"
    BotAvatarStyle.SACRED_MANDALA -> "sacred_mandala"
    BotAvatarStyle.CLASSIC_LED_BOT,
    BotAvatarStyle.HALFTONE_PORTRAIT_FACE,
    BotAvatarStyle.CUSTOM_IMAGE_AVATAR,
    -> "classic_halftone_portrait"
}

object BotAvatarPreferences {
    private const val FILE_NAME = "zero_bot_avatar"
    private const val KEY_STYLE = "style"
    private const val KEY_IMAGE_URI = "image_uri"
    private const val KEY_CUSTOM_MOTION = "custom_motion"

    fun style(context: Context): BotAvatarStyle =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getString(KEY_STYLE, null)
            ?.let { name -> BotAvatarStyle.entries.firstOrNull { it.name == name } }
            ?: BotAvatarStyle.CLASSIC_LED_BOT

    fun imageUri(context: Context): Uri? =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getString(KEY_IMAGE_URI, null)
            ?.let(Uri::parse)

    fun customMotion(context: Context): CustomAvatarMotion =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CUSTOM_MOTION, null)
            ?.let { name -> CustomAvatarMotion.entries.firstOrNull { it.name == name } }
            ?: CustomAvatarMotion.TALKING_FACE

    fun saveStyle(context: Context, style: BotAvatarStyle) {
        check(
            context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_STYLE, style.name).commit(),
        ) { "Bot avatar style could not be saved." }
        FloatingBotOverlayService.refreshAvatar(context)
    }

    fun saveImage(context: Context, uri: Uri) {
        check(
            context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_IMAGE_URI, uri.toString())
                .putString(KEY_STYLE, BotAvatarStyle.CUSTOM_IMAGE_AVATAR.name)
                .commit(),
        ) { "Custom bot image could not be saved." }
        FloatingBotOverlayService.refreshAvatar(context)
    }

    fun saveCustomMotion(context: Context, motion: CustomAvatarMotion) {
        check(
            context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_CUSTOM_MOTION, motion.name).commit(),
        ) { "Custom avatar motion could not be saved." }
        FloatingBotOverlayService.refreshAvatar(context)
    }
}
