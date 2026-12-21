package com.zero.assistant.core

sealed interface ModelTransferState {
    data object Idle : ModelTransferState
    data object Queued : ModelTransferState
    data class Downloading(val receivedBytes: Long, val totalBytes: Long) : ModelTransferState
    data class Extracting(val entriesProcessed: Int, val extractedBytes: Long) : ModelTransferState
    data object Installing : ModelTransferState
    data object Installed : ModelTransferState
    data class Failed(val message: String) : ModelTransferState
    data object Cancelled : ModelTransferState
}

object VoiceModelDownloadQueue {
    private val executor = java.util.concurrent.Executors.newSingleThreadExecutor()

    fun execute(task: () -> Unit) {
        executor.execute(task)
    }
}
