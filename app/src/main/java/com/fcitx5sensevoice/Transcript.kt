package com.fcitx5sensevoice

internal fun String.cleanTranscript(): String = trim()

/** Keep the newest words visible; this never modifies the final text sent to the editor. */
internal fun String.previewTail(maxChars: Int = 52): String {
    if (length <= maxChars) return this
    val cut = length - maxChars
    return "…" + substring(if (this[cut].isLowSurrogate()) cut + 1 else cut)
}
