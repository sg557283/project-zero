package com.zero.assistant.core

enum class VoiceModelCategory(val label: String) {
    Simple("Simple"),
    EmotionBased("Emotion-Based"),
    SpeechRecognition("Offline STT & Wake"),
}

data class VoiceModelSpec(
    val id: String,
    val name: String,
    val summary: String,
    val language: String,
    val category: VoiceModelCategory,
    val downloadUrl: String,
    val archiveSizeBytes: Long,
    val sha256: String,
    val archiveRoot: String,
    val license: String,
    val licenseUrl: String,
)

object VoiceModelCatalog {
    const val KOKORO_ID = "kokoro-en-v0_19"
    const val KOKORO_SHA256 = "912804855a04745fa77a30be545b3f9a5d15c4d66db00b88cbcd4921df605ac7"

    val actionBrain = MobileActionBrainSpec(
        id = "functiongemma-270m-mobile-actions",
        title = "FunctionGemma 270M • Mobile Action Brain",
        subtitle = "Google AI Edge • Offline Device & App Control (~289 MB INT8)",
        downloadUrl = "https://huggingface.co/JackJ1/functiongemma-270m-it-mobile-actions-litertlm/resolve/5d08507ee504b40476f8ab68486050837a093003/mobile-actions_q8_ekv1024.litertlm",
        sizeBytes = 284_426_240L,
        sha256 = "510c8257d1f9d12b5be630b5d6a593732e10896e9ee0b3f3d20b2eebff8e1b13",
        source = "JackJ1/functiongemma-270m-it-mobile-actions-litertlm",
        license = "Gemma Terms of Use",
        licenseUrl = "https://ai.google.dev/gemma/terms",
    )

    val models = listOf(
        VoiceModelSpec(
            id = KOKORO_ID,
            name = "Kokoro English · v0.19",
            summary = "English female af_heart / af_bella / af_nicole / af_sarah / af_sky and male bm_lewis voices; no Hindi support",
            language = "English",
            category = VoiceModelCategory.EmotionBased,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-en-v0_19.tar.bz2",
            archiveSizeBytes = 319_625_534,
            sha256 = KOKORO_SHA256,
            archiveRoot = "kokoro-en-v0_19",
            license = "Apache-2.0",
            licenseUrl = "https://huggingface.co/hexgrad/Kokoro-82M",
        ),
    )

    fun model(id: String): VoiceModelSpec? = models.firstOrNull { it.id == id }
}

enum class HumanoidVoiceGender(val label: String) {
    Female("Female"),
    Male("Male"),
}

data class KokoroSpeakerSpec(
    val name: String,
    val speakerId: Int,
    val displayName: String,
    val gender: HumanoidVoiceGender,
    val languageTag: String,
    val languageLabel: String,
    val style: String? = null,
)

object KokoroSpeakerCatalog {
    val english = listOf(
        KokoroSpeakerSpec("af_heart", 0, "Heart", HumanoidVoiceGender.Female, "en-US", "English (US)"),
        KokoroSpeakerSpec("af_bella", 1, "Bella", HumanoidVoiceGender.Female, "en-US", "English (US)"),
        KokoroSpeakerSpec(
            "af_nicole", 2, "Nicole", HumanoidVoiceGender.Female, "en-US", "English (US)",
            "Soft Whisper-Warm Female",
        ),
        KokoroSpeakerSpec(
            "af_sarah", 3, "Sarah", HumanoidVoiceGender.Female, "en-US", "English (US)",
            "Siri-Style Calm Female",
        ),
        KokoroSpeakerSpec("af_sky", 4, "Sky", HumanoidVoiceGender.Female, "en-US", "English (US)"),
        KokoroSpeakerSpec("bm_lewis", 10, "Lewis", HumanoidVoiceGender.Male, "en-GB", "English (UK)"),
    )

    fun speaker(name: String): KokoroSpeakerSpec? = english.firstOrNull { it.name == name }

    fun speaker(speakerId: Int): KokoroSpeakerSpec? = english.firstOrNull { it.speakerId == speakerId }
}

enum class HumanoidVoiceEngine {
    Piper,
    Matcha,
}

data class HumanoidVoiceAsset(
    val fileName: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256: String,
)

data class HumanoidVoiceSpec(
    val modelId: String,
    val name: String,
    val accent: String,
    val gender: HumanoidVoiceGender,
    val style: String,
    val languageTag: String,
    val languageLabel: String,
    val archiveSizeBytes: Long,
    val sha256: String,
    val engine: HumanoidVoiceEngine = HumanoidVoiceEngine.Piper,
    val archiveIdOverride: String? = null,
    val downloadUrlOverride: String? = null,
    val companionAsset: HumanoidVoiceAsset? = null,
) {
    val voiceId: String
        get() = "${if (engine == HumanoidVoiceEngine.Matcha) "matcha" else "piper"}:$modelId"
    val archiveId: String get() = archiveIdOverride ?: "$modelId-int8"
    val archiveRoot: String get() = archiveId
    val downloadUrl: String
        get() = downloadUrlOverride
            ?: "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$archiveId.tar.bz2"
}

object HumanoidVoiceCatalog {
    val female = listOf(
        HumanoidVoiceSpec(
            "vits-piper-hi_IN-priyamvada-medium", "Priyamvada", "Hindi / Hinglish",
            HumanoidVoiceGender.Female, "Natural Female", "hi-IN", "Hindi / Hinglish",
            21_097_319, "2997c7bbc211e524af83dfdffe7712942f10bd76c079a526af2e09d1f36a92f2",
        ),
        HumanoidVoiceSpec(
            "vits-piper-en_US-amy-medium", "Amy", "English US",
            HumanoidVoiceGender.Female, "Warm Female", "en-US", "English (US)",
            21_028_122, "bd23c0aa629eb3719448582f45ede49e8fa6a679061fed5eab16a6a6fd8e7e82",
        ),
        HumanoidVoiceSpec(
            "vits-piper-en_US-lessac-high", "Lessac", "English US",
            HumanoidVoiceGender.Female, "Expressive Assistant · High", "en-US", "English (US)",
            35_022_847, "f06e85ae07ca11adae6d3b8cedff4b600fa1181a354f1f86779866b86b2fdb33",
        ),
        HumanoidVoiceSpec(
            "vits-piper-en_GB-cori-high", "Cori", "English UK",
            HumanoidVoiceGender.Female, "Studio HD Female", "en-GB", "English (UK)",
            35_038_210, "115adb9000159c3a90076fff8ba75ae4d26ccbbc749a444a24dc277b0dad872b",
        ),
        HumanoidVoiceSpec(
            "vits-piper-en_US-kristin-medium", "Kristin", "English US",
            HumanoidVoiceGender.Female, "Friendly Conversational Female · ~60 MB", "en-US", "English (US)",
            67_259_230, "c2206f572df2956c50b1ae3367eebce3853c663e890cba8048cd62b1e4dbe6c7",
            archiveIdOverride = "vits-piper-en_US-kristin-medium",
        ),
        HumanoidVoiceSpec(
            "matcha-icefall-en_US-ljspeech", "Matcha LJSpeech", "English US",
            HumanoidVoiceGender.Female, "Fast Natural Female · ~130 MB incl. vocoder", "en-US", "English (US)",
            76_739_781, "717def62b56028ff489cbc84c769b177c861467ee79684982901a784d539260c",
            engine = HumanoidVoiceEngine.Matcha,
            archiveIdOverride = "matcha-icefall-en_US-ljspeech",
            downloadUrlOverride =
                "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/" +
                    "matcha-icefall-en_US-ljspeech.tar.bz2",
            companionAsset = HumanoidVoiceAsset(
                fileName = "vocos-22khz-univ.onnx",
                downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/vocoder-models/vocos-22khz-univ.onnx",
                sizeBytes = 53_884_024,
                sha256 = "0574a135aa1db2de6e181050db2ec528496cacd4a4701fc5d7faf9f9804c0081",
            ),
        ),
    )

    val male = listOf(
        HumanoidVoiceSpec(
            "vits-piper-hi_IN-pratham-medium", "Pratham", "Hindi / Hinglish",
            HumanoidVoiceGender.Male, "Clear Male", "hi-IN", "Hindi / Hinglish",
            20_987_965, "20f568c56207c13b9a0d9478aec8b7d1449122e618aeebc7211f6abc942b58b7",
        ),
        HumanoidVoiceSpec(
            "vits-piper-en_US-ryan-medium", "Ryan", "English US",
            HumanoidVoiceGender.Male, "Clear Male", "en-US", "English (US)",
            21_083_446, "376eb489d42e98cb49f0e13a633e8d88580bd247ed8aacc298a733210404f771",
        ),
        HumanoidVoiceSpec(
            "vits-piper-en_GB-alan-medium", "Alan - J.A.R.V.I.S. Style", "English UK",
            HumanoidVoiceGender.Male, "Classic British Male", "en-GB", "English (UK)",
            21_103_831, "f0b2526c9600657141ccbbe412f6159dceedab5bab4ba4e8857d9443acb50de4",
        ),
        HumanoidVoiceSpec(
            "vits-piper-en_GB-northern_english_male-medium", "Northern English Male", "English UK",
            HumanoidVoiceGender.Male, "J.A.R.V.I.S.-Style British Male", "en-GB", "English (UK)",
            21_100_291, "9b2afdc8f35426f6b2739f255e67841679a52b56d19ece874a1eae208cb88ad1",
        ),
    )

    val all = female + male
    fun voice(id: String): HumanoidVoiceSpec? = all.firstOrNull { it.voiceId == id || it.modelId == id }
}

data class MobileActionBrainSpec(
    val id: String,
    val title: String,
    val subtitle: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256: String,
    val source: String,
    val license: String,
    val licenseUrl: String,
)

sealed interface VoiceModelTransferState {
    data object Idle : VoiceModelTransferState
    data object Queued : VoiceModelTransferState
    data class Downloading(val receivedBytes: Long, val totalBytes: Long) : VoiceModelTransferState
    data class Extracting(val entriesProcessed: Int, val extractedBytes: Long) : VoiceModelTransferState
    data object Paused : VoiceModelTransferState
    data object Installing : VoiceModelTransferState
    data object Removing : VoiceModelTransferState
    data object Installed : VoiceModelTransferState
    data class Failed(val message: String) : VoiceModelTransferState
    data class RemoveFailed(val message: String) : VoiceModelTransferState
    data object Cancelled : VoiceModelTransferState
}
