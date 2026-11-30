package com.fcitx5sensevoice

import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class XAsrNativeTest {
    @Test
    fun packagedModelStartsStreamsWithAndWithoutHotwords() {
        exercise(StreamingAsrSettings())
        exercise(StreamingAsrSettings(hotwords = listOf("Android Studio", "鸿蒙系统")))
    }

    private fun exercise(settings: StreamingAsrSettings) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = context.cacheDir.resolve("voice-smoke.pcm")
        val engine = AsrEngines.create(context, settings)
        try {
            engine.init()
            // A physical microphone is not needed for the native verification path.
            val pcm = fixture.readBytes()
            val samples = ShortArray(pcm.size / 2)
            ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
            var heardPartial = false
            for (start in samples.indices step 1_600) {
                val update = engine.acceptAudio(samples.copyOfRange(start, minOf(start + 1_600, samples.size)))
                if (!update.preview.isNullOrBlank()) heardPartial = true
            }
            assertTrue("expected live preview before flush", heardPartial)
            var ended = false
            repeat(30) { if (!ended) ended = engine.acceptAudio(ShortArray(1_600)).endpoint }
            assertTrue("speech followed by silence should end the utterance", ended)
            val final = engine.finish()
            assertTrue("expected phrase in final '$final'", final.contains("Android Studio", ignoreCase = true))
            assertEquals("", engine.finish())

            ended = false
            repeat(75) { if (!ended) ended = engine.acceptAudio(ShortArray(1_600)).endpoint }
            assertTrue("silence must eventually stop capture", ended)
            assertEquals("", engine.finish())
        } finally {
            engine.release()
        }
    }
}
