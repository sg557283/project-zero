package com.zero.assistant.core

sealed interface ModelTransferState {
    data object Idle : ModelTransferState
    data class Downloading(val receivedBytes: Long, val totalBytes: Long) : ModelTransferState
    data object Installing : ModelTransferState
    data object Installed : ModelTransferState
    data class Failed(val message: String) : ModelTransferState
    data object Cancelled : ModelTransferState
}
