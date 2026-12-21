package com.zero.assistant.data

import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import android.content.Context
import java.io.File

class PiperTtsSession(context: Context, directory: File) : AutoCloseable {
    private val files = SherpaTtsModelFilesResolver.resolve(context, directory)
    private val engine = OfflineTts(
        null,
        OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = files.model.absolutePath,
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
