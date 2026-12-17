package com.zero.assistant

import android.content.Context

internal enum class BotFaceMode {
    Idle,
    Listening,
    Thinking,
    Speaking,
    ActingOnScreen,
    Success,
    Sad,
}

internal enum class BotOverlayState {
    LISTENING,
    THINKING,
    SPEAKING,
    OFFLINE_ACTION_SUCCESS,
    SURPRISED,
    SAD,
    IDLE,
}

enum class BotAvatarStyle(val title: String, val description: String) {
    MANDALA_GEOMETRIC_ORB("Mandala Orb", "A breathing geometric lattice"),
    SACRED_MANDALA("Sacred Mandala", "A breathing, rotating procedural mandala"),
    ARC_REACTOR_3D_CORE("Arc Reactor 3D Core", "A layered 3D stipple-energy reactor"),
}

internal fun BotAvatarStyle.specId(): String = when (this) {
    BotAvatarStyle.MANDALA_GEOMETRIC_ORB -> "mandala_orb"
    BotAvatarStyle.SACRED_MANDALA -> "sacred_mandala"
    BotAvatarStyle.ARC_REACTOR_3D_CORE -> "iron_arc_reactor_3d"
}

object BotAvatarPreferences {
    private const val FILE_NAME = "zero_bot_avatar"
    private const val KEY_STYLE = "style"
    private const val KEY_IMAGE_URI = "image_uri"
    private const val KEY_CUSTOM_MOTION = "custom_motion"

    fun style(context: Context): BotAvatarStyle {
        val preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
        val savedStyle = preferences.getString(KEY_STYLE, null)
        val resolvedStyle = savedStyle
            ?.let { name -> BotAvatarStyle.entries.firstOrNull { it.name == name } }
            ?: BotAvatarStyle.SACRED_MANDALA
        if (savedStyle != null && savedStyle != resolvedStyle.name) {
            check(
                preferences.edit()
                    .putString(KEY_STYLE, resolvedStyle.name)
                    .remove(KEY_IMAGE_URI)
                    .remove(KEY_CUSTOM_MOTION)
                    .commit(),
            ) { "Removed bot avatar style could not be migrated." }
        }
        return resolvedStyle
    }

    fun saveStyle(context: Context, style: BotAvatarStyle) {
        check(
            context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_STYLE, style.name).commit(),
        ) { "Bot avatar style could not be saved." }
        FloatingBotOverlayService.refreshAvatar(context)
    }
}
