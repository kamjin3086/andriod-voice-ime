package com.fcitx5sensevoice

internal data class AsrUpdate(
    /** A replacement for the entire panel preview; null leaves it unchanged. */
    val preview: String? = null,
    val endpoint: Boolean = false,
)

/** All calls are serialized on the ASR worker. One reset/finish cycle per recording. */
internal interface AsrEngine {
    fun init()
    fun reset()
    fun acceptAudio(samples: ShortArray): AsrUpdate
    fun finish(): String
    fun release()
}

internal const val ASR_SAMPLE_RATE = 16_000

internal data class StreamingAsrSettings(
    val hotwords: List<String> = emptyList(),
    val silenceSeconds: Float = DEFAULT_SILENCE_SECONDS,
) {
    companion object {
        const val DEFAULT_SILENCE_SECONDS = 1.5f
        val SILENCE_CHOICES = listOf(1f, DEFAULT_SILENCE_SECONDS, 2f, 3f)

        fun fromStored(hotwords: String?, silenceSeconds: Float): StreamingAsrSettings =
            StreamingAsrSettings(
                hotwords = parseHotwords(hotwords.orEmpty()),
                silenceSeconds = silenceSeconds.takeIf { it in SILENCE_CHOICES } ?: DEFAULT_SILENCE_SECONDS,
            )
    }
}

// sherpa interprets '/' as a phrase separator and ':' as a score. Only accept plain phrases.
// BMP Han is intentional: JNI uses modified UTF-8, which is not valid UTF-8 for astral characters.
private val HOTWORD_PHRASE = Regex("[A-Za-z0-9\\u3400-\\u9FFF]+(?:[ \\t]+[A-Za-z0-9\\u3400-\\u9FFF]+)*")
private val HOTWORD_SPACES = Regex("[ \\t]+")
internal const val HOTWORD_MAX_INPUT = 1_024

internal fun parseHotwords(input: String): List<String> = input.take(HOTWORD_MAX_INPUT + 1)
    .lineSequence()
    .map(String::trim)
    .filter { it.length in 1..64 && HOTWORD_PHRASE.matches(it) }
    .map { it.replace(HOTWORD_SPACES, " ") }
    .distinct()
    .take(32)
    .toList()

internal data class RecognitionTarget(val session: Long, val recording: Long) {
    fun isCurrent(viewActive: Boolean, editorSession: Long, recordingGeneration: Long): Boolean =
        viewActive && session == editorSession && recording == recordingGeneration
}
