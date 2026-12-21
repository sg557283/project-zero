package com.zero.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HumanoidVoiceCatalogTest {
    @Test
    fun containsAllRequestedVoicesInTheirGenderGroups() {
        val expectedFemale = setOf(
            "vits-piper-hi_IN-priyamvada-medium",
            "vits-piper-en_US-amy-medium",
            "vits-piper-en_US-lessac-high",
            "vits-piper-en_GB-cori-high",
        )
        val expectedMale = setOf(
            "vits-piper-hi_IN-pratham-medium",
            "vits-piper-en_US-ryan-medium",
            "vits-piper-en_GB-alan-medium",
            "vits-piper-en_GB-northern_english_male-medium",
        )

        assertEquals(expectedFemale, HumanoidVoiceCatalog.female.map { it.modelId }.toSet())
        assertEquals(expectedMale, HumanoidVoiceCatalog.male.map { it.modelId }.toSet())
        assertEquals(8, HumanoidVoiceCatalog.all.map { it.modelId }.toSet().size)
        assertTrue(HumanoidVoiceCatalog.all.all {
            it.archiveSizeBytes > 0L && it.sha256.matches(Regex("[a-f0-9]{64}")) &&
                it.downloadUrl.endsWith("${it.archiveId}.tar.bz2")
        })
    }

    @Test
    fun exposesOnlyTheDocumentedKokoroEnglishSpeakers() {
        assertEquals(
            listOf("af_bella" to 1, "af_sky" to 4, "bm_lewis" to 10),
            KokoroSpeakerCatalog.english.map { it.name to it.speakerId },
        )
        assertTrue(KokoroSpeakerCatalog.english.all { it.languageTag.startsWith("en-") })
        assertTrue(KokoroSpeakerCatalog.english.filter { it.gender == HumanoidVoiceGender.Female }.map { it.name }
            .containsAll(listOf("af_bella", "af_sky")))
        assertTrue(KokoroSpeakerCatalog.english.filter { it.gender == HumanoidVoiceGender.Male }.map { it.name }
            .contains("bm_lewis"))
        assertTrue(KokoroSpeakerCatalog.speaker("af_heart") == null)
        assertTrue(KokoroSpeakerCatalog.speaker("hf_alpha") == null)
        assertTrue(KokoroSpeakerCatalog.speaker("am_adam") == null)
    }
}
