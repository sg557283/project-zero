package com.zero.assistant.data

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsMatchaModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import java.io.File

class MatchaTtsSession(context: Context, directory: File) : AutoCloseable {
    private val files = SherpaTtsModelFilesResolver.resolve(
        context,
        directory,
        preferredModelName = "model-steps-3.onnx",
    )
    private val engine = OfflineTts(
        null,
        OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                matcha = OfflineTtsMatchaModelConfig(
                    acousticModel = files.model.absolutePath,
                    vocoder = directory.walkTopDown()
                        .firstOrNull { it.isFile && it.name.equals("vocos-22khz-univ.onnx", ignoreCase = true) }
                        ?.absolutePath
                        ?: error("Matcha Vocos vocoder file is missing."),
                    tokens = files.tokens.absolutePath,
                    dataDir = files.espeakData.absolutePath,
                ),
                numThreads = 2,
                debug = false,
                provider = "cpu",
            ),
        ),
    )

    fun generate(text: String) = engine.generate(text, 0, 1.0f)

    override fun close() {
        engine.release()
    }
}
