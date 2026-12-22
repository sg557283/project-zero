package com.zero.assistant.call

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import com.zero.assistant.core.CallControlAction

object ZeroCallManager {
    fun placeCall(context: Context, number: String): Boolean {
        val clean = number.filter { it.isDigit() || it == '+' }.takeIf(String::isNotBlank)
            ?: return false
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) !=
            PackageManager.PERMISSION_GRANTED
        ) return false
        val manager = context.getSystemService(TelecomManager::class.java) ?: return false
        val telUri = Uri.fromParts("tel", clean, null)
        return try {
            manager.placeCall(telUri, Bundle.EMPTY)
            true
        } catch (_: SecurityException) {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_CALL, telUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                true
            }.getOrDefault(false)
        } catch (_: Exception) {
            false
        }
    }

    fun dialerRoleIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val role = context.getSystemService(RoleManager::class.java) ?: return null
            if (role.isRoleHeld(RoleManager.ROLE_DIALER)) return null
            return role.createRequestRoleIntent(RoleManager.ROLE_DIALER)
        }
        return Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
            .putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, context.packageName)
    }

    fun isDefaultDialer(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.getSystemService(RoleManager::class.java)
                ?.isRoleHeld(RoleManager.ROLE_DIALER) == true
        } else {
            context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage == context.packageName
        }

    fun execute(context: Context, action: CallControlAction): String {
        val audio = context.getSystemService(AudioManager::class.java)
            ?: return "Unavailable."
        return when (action) {
            CallControlAction.Answer -> {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                    return "Not supported."
                }
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) !=
                    PackageManager.PERMISSION_GRANTED
                ) return "Permission needed."
                runCatching { ZeroInCallService.answer() }.fold(
                    { "Call answered." },
                    { "Unable." },
                )
            }
            CallControlAction.End -> runCatching { ZeroInCallService.disconnect() }.fold(
                { "Call ended." },
                { "Unable." },
            )
            CallControlAction.Mute, CallControlAction.Unmute -> {
                val mute = action == CallControlAction.Mute
                runCatching { audio.isMicrophoneMute = mute }.fold(
                    { if (mute) "Muted." else "Unmuted." },
                    { "Unable." },
                )
            }
            CallControlAction.SpeakerOn, CallControlAction.SpeakerOff -> {
                val enabled = action == CallControlAction.SpeakerOn
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        if (enabled) {
                            val speaker = audio.availableCommunicationDevices.firstOrNull {
                                it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                            } ?: return "Unavailable."
                            check(audio.setCommunicationDevice(speaker)) {
                                "Unable."
                            }
                        } else {
                            audio.clearCommunicationDevice()
                        }
                    } else {
                        @Suppress("DEPRECATION")
                        audio.isSpeakerphoneOn = enabled
                    }
                }.fold(
                    { if (enabled) "Speaker on." else "Speaker off." },
                    { "Unable." },
                )
            }
        }
    }
}
