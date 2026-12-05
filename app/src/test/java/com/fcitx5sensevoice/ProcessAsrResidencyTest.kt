package com.fcitx5sensevoice

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Behaviour of the process-wide residency switch, driven through the real ASR worker.
 * This is the only suite allowed to touch [ProcessAsr], which keeps one cache per JVM.
 */
class ProcessAsrResidencyTest {
    private val owner = Any()

    @Test
    fun timedResidencyReleasesTheModelOnceThePanelIsClosed() {
        val engine = CountingEngine()
        val generationBefore = ProcessAsr.modelGeneration
        onExecutor { ProcessAsr.configure(ModelResidency.IMMEDIATE) }
        onExecutor { ProcessAsr.acquire(owner, streamingSettings) { engine } }
        assertTrue(ProcessAsr.isOwnedBy(owner))

        ProcessAsr.idle(owner)
        awaitUntil { engine.releases == 1 }
        assertFalse(ProcessAsr.isOwnedBy(owner))
        // The panel that was still alive must see a new generation and reload instead of reusing it.
        assertTrue(ProcessAsr.modelGeneration > generationBefore)
        assertFalse(onExecutor { ProcessAsr.acquire(owner, streamingSettings) { engine } }.reused)
        ProcessAsr.idle(owner)
        awaitUntil { engine.releases == 2 }
        resetToResident()
    }

    @Test
    fun residentResidencySurvivesThePanelClosingAndReopening() {
        val engine = CountingEngine()
        onExecutor { ProcessAsr.configure(ModelResidency.RESIDENT) }
        onExecutor { ProcessAsr.acquire(owner, streamingSettings) { engine } }

        ProcessAsr.idle(owner)
        Thread.sleep(IDLE_OBSERVATION_MS)
        assertEquals(0, engine.releases)
        assertTrue(ProcessAsr.isOwnedBy(owner))

        // Waking the panel cancels the window, and a switch to a timed option must not evict an open panel.
        ProcessAsr.activate(owner)
        onExecutor { ProcessAsr.configure(ModelResidency.IMMEDIATE) }
        assertEquals(0, engine.releases)

        ProcessAsr.idle(owner)
        awaitUntil { engine.releases == 1 }
        resetToResident()
    }

    private fun resetToResident() {
        onExecutor { ProcessAsr.configure(ModelResidency.RESIDENT) }
    }

    // Distinct settings keep the suites independent of whichever cache entry is still warm.
    private val streamingSettings = StreamingAsrSettings(hotwords = listOf("residency probe"))

    private fun <T> onExecutor(block: () -> T): T {
        val done = CountDownLatch(1)
        var outcome: Result<T>? = null
        ProcessAsr.executor.execute {
            outcome = runCatching(block)
            done.countDown()
        }
        assertTrue("asr worker stalled", done.await(5, TimeUnit.SECONDS))
        return requireNotNull(outcome).getOrThrow()
    }

    private fun awaitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 2_000
        while (System.currentTimeMillis() < deadline && !condition()) {
            Thread.sleep(20)
        }
        assertTrue("residency did not take effect in time", condition())
    }

    private class CountingEngine : AsrEngine {
        @Volatile
        var releases = 0

        override fun init() = Unit
        override fun reset() = Unit
        override fun release() {
            releases++
        }

        override fun acceptAudio(samples: ShortArray) = AsrUpdate()
        override fun finish() = ""
    }

    private companion object {
        const val IDLE_OBSERVATION_MS = 300L
    }
}
