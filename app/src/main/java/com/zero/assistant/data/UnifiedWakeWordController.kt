package com.zero.assistant.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface WakeWordEngine : AutoCloseable {
    val engineType: WakeWordEngineType
    fun reload(): Boolean
    override fun close()
}

class SherpaKwsEngine(context: Context) : WakeWordEngine {
    override val engineType = WakeWordEngineType.SHERPA_ONNX
    private val fileManager = WakeWordFileManager(context.applicationContext)

    init { fileManager.ensureWritableFiles() }

    override fun reload(): Boolean = runCatching {
        fileManager.ensureWritableFiles()
        fileManager.keywordsFile.isFile && fileManager.keywordsFile.length() > 0L
    }.getOrDefault(false)

    override fun close() = Unit
}

class OpenWakeWordEngine(context: Context) : WakeWordEngine {
    override val engineType = WakeWordEngineType.OPEN_WAKE_WORD
    private val store = WakeWordModelStore(context.applicationContext)

    init { store.ensureDirectories() }

    override fun reload(): Boolean = false
    override fun close() = Unit
}

class PorcupineEngine(context: Context) : WakeWordEngine {
    override val engineType = WakeWordEngineType.PORCUPINE
    private val store = WakeWordModelStore(context.applicationContext)

    init { store.ensureDirectories() }

    override fun reload(): Boolean = false
    override fun close() = Unit
}

class UnifiedWakeWordController(context: Context) {
    private val appContext = context.applicationContext
    private val registry = WakeWordRegistry(appContext)
    private val reloadLock = Any()
    private val mutableState = MutableStateFlow(WakeWordControllerState())
    val state: StateFlow<WakeWordControllerState> = mutableState.asStateFlow()

    @Volatile private var activeEngine: WakeWordEngine? = SherpaKwsEngine(appContext)

    fun activeEngineType(): WakeWordEngineType = activeEngine?.engineType ?: WakeWordEngineType.SHERPA_ONNX

    fun setActiveEngine(type: WakeWordEngineType): Boolean = synchronized(reloadLock) {
        Thread.sleep(HOT_RELOAD_PAUSE_MS)
        runCatching {
            activeEngine?.close()
            activeEngine = when (type) {
                WakeWordEngineType.SHERPA_ONNX -> SherpaKwsEngine(appContext)
                WakeWordEngineType.OPEN_WAKE_WORD -> OpenWakeWordEngine(appContext)
                WakeWordEngineType.PORCUPINE -> PorcupineEngine(appContext)
            }
            val reloaded = activeEngine?.reload() == true
            mutableState.value = WakeWordControllerState(
                activeEngine = type,
                nativeRuntimeAvailable = type == WakeWordEngineType.SHERPA_ONNX,
                message = if (type == WakeWordEngineType.SHERPA_ONNX) "Sherpa-ONNX is active."
                else "${type.name} model registry is active, but native runtime support is not bundled.",
            )
            reloaded
        }.getOrElse { failure ->
            mutableState.value = WakeWordControllerState(
                activeEngine = WakeWordEngineType.SHERPA_ONNX,
                nativeRuntimeAvailable = false,
                message = failure.message ?: "Wake-word engine could not switch.",
            )
            false
        }
    }

    fun reload(type: WakeWordEngineType = activeEngineType()): Boolean = synchronized(reloadLock) {
        if (type != activeEngineType()) setActiveEngine(type)
        else runCatching {
            Thread.sleep(HOT_RELOAD_PAUSE_MS)
            activeEngine?.reload() == true
        }.getOrDefault(false)
    }

    fun close() = synchronized(reloadLock) {
        activeEngine?.close()
        activeEngine = null
    }

    data class WakeWordControllerState(
        val activeEngine: WakeWordEngineType = WakeWordEngineType.SHERPA_ONNX,
        val nativeRuntimeAvailable: Boolean = true,
        val message: String = "Sherpa-ONNX is active.",
    )

    companion object {
        private const val HOT_RELOAD_PAUSE_MS = 50L
    }
}
