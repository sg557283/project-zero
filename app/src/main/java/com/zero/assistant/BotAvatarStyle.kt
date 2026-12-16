package com.zero.assistant

import android.content.Context
import android.net.Uri

enum class BotAvatarStyle(val title: String, val description: String) {
    CLASSIC_LED_BOT("Classic LED Bot", "Expressive dot-matrix eyes and mouth"),
    HALFTONE_PORTRAIT_FACE("Halftone Portrait", "Glowing variable-size portrait dots"),
    PARTICLE_STIPPLE_FACE("Particle Stipple", "A softly swirling teal and purple profile"),
    MANDALA_GEOMETRIC_ORB("Mandala Orb", "A breathing geometric lattice"),
    CUSTOM_IMAGE_AVATAR("Custom Image", "A gallery image with an optional talking pulse"),
}

enum class CustomAvatarMotion {
    TALKING_FACE,
    PUMPING_DESIGN,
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
