package com.fcitx5sensevoice

import android.content.Context
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.File

internal object AsrEngines {
    fun create(context: Context, settings: StreamingAsrSettings): AsrEngine =
        XAsrEngine(ModelManager(context).installFromAssets(X_ASR_480), settings)
}

internal val X_ASR_480 = ModelBundle(
    directory = "models/xasr-480ms-2026-06-05",
    hashes = mapOf(
        "encoder.int8.onnx" to "908596dcc137a73b95be908ca55e88caa1b3dbbe8027c171615f4b0609c5eb1e",
        "decoder.onnx" to "a1cbc9eac2d5e3fb6617a218c67ad6daaa7f4e0fd225f08b2c22ab0413c8c257",
        "joiner.int8.onnx" to "aedb7fa697b2ab43f20499826fff7c997eea7d67db77be97769aeeeb726e63b3",
        "tokens.txt" to "b818a60878b9aae978cbb8ad594acbd403d76d1af2e31ef4197c84e2dbdba27c",
        "bpe.vocab" to "4bd5e99eff7234648615bf1403906745a5d5699e486bd07c495c149e77c1cac0",
    ),
)

internal class XAsrEngine(
    private val model: File,
    private val settings: StreamingAsrSettings,
) : AsrEngine {
    private var recognizer: OnlineRecognizer? = null
    private var stream: OnlineStream? = null
    private var preview = ""

    override fun init() {
        if (recognizer != null) return
        recognizer = OnlineRecognizer(
            config = OnlineRecognizerConfig(
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = model.resolve("encoder.int8.onnx").path,
                        decoder = model.resolve("decoder.onnx").path,
                        joiner = model.resolve("joiner.int8.onnx").path,
                    ),
                    tokens = model.resolve("tokens.txt").path,
                    numThreads = 1,
                    // X-ASR's SentencePiece vocabulary also encodes Chinese (e.g. ▁火).
                    modelingUnit = "bpe",
                    bpeVocab = model.resolve("bpe.vocab").path,
                ),
                enableEndpoint = true,
                endpointConfig = EndpointConfig(
                    rule1 = EndpointRule(false, 6f, 0f),
                    rule2 = EndpointRule(true, settings.silenceSeconds, 0f),
                    rule3 = EndpointRule(false, 0f, 30f),
                ),
                // Four paths improved Mandarin fidelity over greedy in the smoke corpus.
                decodingMethod = "modified_beam_search",
                maxActivePaths = 4,
            ),
        )
    }

    override fun reset() {
        stream?.release()
        stream = null
        preview = ""
    }

    override fun acceptAudio(samples: ShortArray): AsrUpdate {
        val activeRecognizer = checkNotNull(recognizer)
        val activeStream = stream ?: activeRecognizer.createStream(settings.hotwords.joinToString("/"))
            .also { stream = it }
        activeStream.acceptWaveform(samples.toNormalizedFloatArray(), ASR_SAMPLE_RATE)
        val changed = if (decodeReady(activeRecognizer, activeStream)) {
            val updated = activeRecognizer.getResult(activeStream).text.cleanTranscript()
            updated.takeIf { it != preview }.also { preview = updated }
        } else {
            null
        }
        return AsrUpdate(changed, activeRecognizer.isEndpoint(activeStream))
    }

    override fun finish(): String {
        val activeStream = stream ?: return ""
        val activeRecognizer = checkNotNull(recognizer)
        return try {
            // Sherpa's Android example pads the tail so the last partial chunk becomes decodable.
            activeStream.acceptWaveform(FloatArray(ASR_SAMPLE_RATE * 8 / 10), ASR_SAMPLE_RATE)
            activeStream.inputFinished()
            decodeReady(activeRecognizer, activeStream)
            activeRecognizer.getResult(activeStream).text.cleanTranscript()
        } finally {
            reset()
        }
    }

    override fun release() {
        reset()
        recognizer?.release()
        recognizer = null
    }

    private fun decodeReady(recognizer: OnlineRecognizer, stream: OnlineStream): Boolean {
        var decoded = false
        while (recognizer.isReady(stream)) {
            recognizer.decode(stream)
            decoded = true
        }
        return decoded
    }
}
