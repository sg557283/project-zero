package com.zero.assistant.data

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

class VolumeAccessibilityService : AccessibilityService() {
    private var volumeUpPressed = false
    private var volumeDownPressed = false
    private var volumeUpDownAt = 0L
    private var volumeDownDownAt = 0L
    private var volumePairLatched = false
    private var assistantOverlay: AssistantOverlayService? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        assistantOverlay = AssistantOverlayService(this)
        serviceInfo = serviceInfo?.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            eventTypes = 0
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
        } ?: AccessibilityServiceInfo().apply {
            flags = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
        }
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (!HardwareActivationSettings.volumePairEnabled(this) || event == null) return false
        val now = event.eventTime
        val isVolumeUp = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP
        val isVolumeDown = event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if (!isVolumeUp && !isVolumeDown) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            if (isVolumeUp && !volumeUpPressed) {
                volumeUpPressed = true
                volumeUpDownAt = now
            } else if (isVolumeDown && !volumeDownPressed) {
                volumeDownPressed = true
                volumeDownDownAt = now
            }
            if (volumeUpPressed && volumeDownPressed && !volumePairLatched &&
                kotlin.math.abs(volumeUpDownAt - volumeDownDownAt) <= VOLUME_PAIR_SYNC_WINDOW_MS
            ) {
                volumePairLatched = true
                activateAssistant()
            }
        } else if (event.action == KeyEvent.ACTION_UP) {
            if (isVolumeUp) {
                volumeUpPressed = false
                volumeUpDownAt = 0L
            } else {
                volumeDownPressed = false
                volumeDownDownAt = 0L
            }
            if (!volumeUpPressed && !volumeDownPressed) volumePairLatched = false
        }
        return false
    }

    private fun activateAssistant() {
        if (ZeroAccessibilityService.activeInstance() != null) return
        assistantOverlay?.toggleOverlay()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() {
        volumeUpPressed = false
        volumeDownPressed = false
        volumeUpDownAt = 0L
        volumeDownDownAt = 0L
        volumePairLatched = false
    }

    override fun onDestroy() {
        assistantOverlay?.destroy()
        assistantOverlay = null
        super.onDestroy()
    }

    private companion object {
        const val VOLUME_PAIR_SYNC_WINDOW_MS = 150L
    }
}
