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

    override fun reload(): Boolean = runCatching {
        fileManager.ensureWritableFiles().isValid()
    }.getOrElse { failure ->
        android.util.Log.e(TAG, "Sherpa wake-word model files could not be prepared.", failure)
        false
    }

    override fun close() = Unit

    private companion object {
        const val TAG = "ZERO-Wake"
    }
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
                nativeRuntimeAvailable = type == WakeWordEngineType.SHERPA_ONNX && reloaded,
                message = when {
                    type == WakeWordEngineType.SHERPA_ONNX && !reloaded -> "Downloading Wake-Word model..."
                    type == WakeWordEngineType.SHERPA_ONNX -> "Sherpa-ONNX is active."
                    else -> "${type.name} model registry is active, but native runtime support is not bundled."
                },
            )
            reloaded
        }.getOrElse { failure ->
            android.util.Log.e("ZERO-Wake", "Wake-word engine could not be switched.", failure)
            mutableState.value = WakeWordControllerState(
                activeEngine = WakeWordEngineType.SHERPA_ONNX,
                nativeRuntimeAvailable = false,
                message = failure.message ?: "Downloading Wake-Word model...",
            )
            false
        }
    }

    fun reload(type: WakeWordEngineType = activeEngineType()): Boolean = synchronized(reloadLock) {
        if (type != activeEngineType()) setActiveEngine(type)
        else runCatching {
            Thread.sleep(HOT_RELOAD_PAUSE_MS)
            activeEngine?.reload() == true
        }.getOrElse { failure ->
            android.util.Log.e("ZERO-Wake", "Wake-word model reload failed.", failure)
            mutableState.value = mutableState.value.copy(
                nativeRuntimeAvailable = false,
                message = failure.message ?: "Downloading Wake-Word model...",
            )
            false
        }.also { reloaded ->
            if (!reloaded && type == WakeWordEngineType.SHERPA_ONNX) {
                mutableState.value = mutableState.value.copy(
                    nativeRuntimeAvailable = false,
                    message = "Downloading Wake-Word model...",
                )
            }
        }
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
