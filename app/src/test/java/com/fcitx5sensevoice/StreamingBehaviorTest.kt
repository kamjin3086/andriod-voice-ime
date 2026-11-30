package com.fcitx5sensevoice

import android.text.InputType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingBehaviorTest {
    @Test
    fun hotwordsAreBoundedPlainPhrases() {
        assertEquals(
            listOf("Android Studio", "鸿蒙系统", "Kotlin 2"),
            parseHotwords(" Android\tStudio\r\n鸿蒙系统\nKotlin 2\nbad:99\na/b\n!\nAndroid Studio\n𠀀"),
        )
        assertEquals(32, parseHotwords((1..60).joinToString("\n") { "Term $it" }).size)
        assertEquals(listOf("Valid"), parseHotwords("a".repeat(65) + "\nValid"))
        assertTrue(parseHotwords("a".repeat(1024) + "\nToo far").isEmpty())
    }

    @Test
    fun endpointPreferenceUsesOnlySupportedValues() {
        assertEquals(1.5f, StreamingAsrSettings.fromStored(null, Float.NaN).silenceSeconds)
        assertEquals(2f, StreamingAsrSettings.fromStored("", 2f).silenceSeconds)
    }

    @Test
    fun stalePartialAndFinalTargetsAreRejected() {
        val target = RecognitionTarget(13, 8)
        assertTrue(target.isCurrent(viewActive = true, editorSession = 13, recordingGeneration = 8))
        assertFalse(target.isCurrent(viewActive = false, editorSession = 13, recordingGeneration = 8))
        assertFalse(target.isCurrent(viewActive = true, editorSession = 14, recordingGeneration = 8))
        // Cancel, or a successful final already consumed this recording.
        assertFalse(target.isCurrent(viewActive = true, editorSession = 13, recordingGeneration = 9))
    }

    @Test
    fun voiceCannotStartInPasswordEditors() {
        val text = InputType.TYPE_CLASS_TEXT
        listOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        ).forEach { assertFalse(isVoiceAllowedForInputType(text or it or InputType.TYPE_TEXT_FLAG_MULTI_LINE)) }
        assertFalse(isVoiceAllowedForInputType(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
        assertFalse(isVoiceAllowed(null))
        assertTrue(isVoiceAllowedForInputType(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
    }

    @Test
    fun previewShowsLatestTextWithoutSplittingSurrogates() {
        val transcript = "previous🙂最新"
        assertEquals("…最新", transcript.previewTail(3))
        assertEquals("…🙂最新", transcript.previewTail(4))
        assertEquals(transcript, transcript.previewTail())
    }
}
