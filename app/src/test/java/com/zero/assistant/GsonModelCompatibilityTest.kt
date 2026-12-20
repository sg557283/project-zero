package com.zero.assistant

import com.google.gson.Gson
import com.zero.assistant.core.BatteryAlertSettings
import com.zero.assistant.core.BatteryAlertState
import com.zero.assistant.core.LocalNote
import com.zero.assistant.core.PlannerReminder
import com.zero.assistant.core.ShortcutAction
import com.zero.assistant.core.UserShortcut
import com.zero.assistant.data.VaultFile
import com.zero.assistant.data.VaultFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class GsonModelCompatibilityTest {
    @Test
    fun gsonModelsExposeNoArgConstructorsAndDeserializeDefaults() {
        val modelTypes = listOf(
            PlannerReminder::class.java,
            LocalNote::class.java,
            ShortcutAction::class.java,
            UserShortcut::class.java,
            BatteryAlertSettings::class.java,
            BatteryAlertState::class.java,
            VaultFile::class.java,
            VaultFolder::class.java,
            BotAvatarSpec::class.java,
            BotAvatarDefinition::class.java,
            ArcReactorLayer::class.java,
            ArcReactorPhysics::class.java,
            BotAvatarColors::class.java,
            BotAvatarAnimation::class.java,
        )

        modelTypes.forEach { type ->
            assertNotNull("${type.name} must have a JVM no-arg constructor", type.getDeclaredConstructor())
        }

        val gson = Gson()
        val shortcut = gson.fromJson("""{"actions":[{}]}""", UserShortcut::class.java)
        assertEquals("", shortcut.name)
        assertEquals(ShortcutAction(), shortcut.actions.single())
        assertEquals(BatteryAlertState(), gson.fromJson("{}", BatteryAlertState::class.java))
    }
}
