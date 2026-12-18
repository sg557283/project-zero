package com.zero.assistant

import com.google.gson.Gson
import com.zero.assistant.core.BatteryAlertSettings
import com.zero.assistant.core.BatteryAlertState
import com.zero.assistant.core.LocalNote
import com.zero.assistant.core.PlannerReminder
import com.zero.assistant.core.ShortcutAction
import com.zero.assistant.core.SpeechModelCatalog
import com.zero.assistant.core.SpeechModelSpec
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
            SpeechModelCatalog::class.java,
            SpeechModelSpec::class.java,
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
        val catalog = gson.fromJson("""{"version":1,"models":[{}]}""", SpeechModelCatalog::class.java)
        assertEquals(1, catalog.version)
        assertEquals("", catalog.models.single().id)
        val shortcut = gson.fromJson("""{"actions":[{}]}""", UserShortcut::class.java)
        assertEquals("", shortcut.name)
        assertEquals(ShortcutAction(), shortcut.actions.single())
        assertEquals(BatteryAlertState(), gson.fromJson("{}", BatteryAlertState::class.java))
    }
}
