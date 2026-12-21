package com.zero.assistant.wakeword

import org.junit.Assert.assertEquals
import org.junit.Test

class WakeWordSettingsTest {
    @Test
    fun migratesLegacyLowVoiceSensitivityToHigh() {
        assertEquals(
            WakeWordSettings.Sensitivity.High,
            WakeWordSettings.sensitivityFromStoredValue("LowVoice"),
        )
    }

    @Test
    fun readsCurrentSensitivityChoicesAndDefaultsUnknownValues() {
        assertEquals(
            WakeWordSettings.Sensitivity.Low,
            WakeWordSettings.sensitivityFromStoredValue("Low"),
        )
        assertEquals(
            WakeWordSettings.Sensitivity.Normal,
            WakeWordSettings.sensitivityFromStoredValue("Normal"),
        )
        assertEquals(
            WakeWordSettings.Sensitivity.High,
            WakeWordSettings.sensitivityFromStoredValue("High"),
        )
        assertEquals(
            WakeWordSettings.Sensitivity.Normal,
            WakeWordSettings.sensitivityFromStoredValue("unknown"),
        )
    }
}
