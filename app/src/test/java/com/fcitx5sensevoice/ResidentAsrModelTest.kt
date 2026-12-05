package com.fcitx5sensevoice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ResidentAsrModelTest {
    private val cache = ResidentAsrModel()
    private val settings = StreamingAsrSettings()
    private val first = Any()
    private val second = Any()

    @Test
    fun rebindReusesModelButDiscardsRecording() {
        val engine = TestEngine()
        assertFalse(cache.acquire(first, settings) { engine }.reused)
        assertTrue(cache.detach(first))
        assertEquals(1, engine.resets)
        assertFalse(cache.isOwnedBy(first))

        val acquisition = cache.acquire(second, settings) { error("should not load again") }
        assertTrue(acquisition.reused)
        assertSame(engine, acquisition.engine)
        assertEquals(1, engine.loads)
        assertEquals(0, engine.releases)
    }

    @Test
    fun staleDetachCannotResetOrEvictNewOwnersStream() {
        val engine = TestEngine()
        cache.acquire(first, settings) { engine }
        cache.acquire(second, settings) { error("should be warm") }
        assertEquals(1, engine.resets)
        assertFalse(cache.detach(first))
        cache.evictIfIdle()
        assertTrue(cache.isOwnedBy(second))
        assertEquals(1, engine.resets)
        assertEquals(0, engine.releases)
    }

    @Test
    fun idleEvictionAndSettingsChangeReleaseOldModel() {
        val oldEngine = TestEngine()
        val newEngine = TestEngine()
        cache.acquire(first, settings) { oldEngine }
        cache.detach(first)
        assertFalse(cache.acquire(second, settings.copy(hotwords = listOf("GitHub"))) { newEngine }.reused)
        assertEquals(1, oldEngine.releases)
        assertEquals(0, newEngine.releases)

        cache.detach(second)
        cache.evictIfIdle()
        cache.evictIfIdle()
        assertEquals(1, newEngine.releases)
        assertFalse(cache.acquire(first, settings) { TestEngine() }.reused)
    }

    @Test
    fun failedLoadReleasesItsHandleAndCanRetry() {
        val broken = TestEngine(failToLoad = true)
        assertThrows(IllegalStateException::class.java) { cache.acquire(first, settings) { broken } }
        assertFalse(cache.isOwnedBy(first))
        assertEquals(1, broken.releases)
        assertFalse(cache.acquire(first, settings) { TestEngine() }.reused)
    }

    @Test
    fun hidingThePanelDiscardsStreamStateButKeepsWeights() {
        val engine = TestEngine()
        cache.acquire(first, settings) { engine }
        assertTrue(cache.markIdle(first))
        assertEquals(1, engine.resets)
        assertTrue(cache.markIdle(first))
        assertEquals(1, engine.resets)
        assertEquals(0, engine.releases)
        assertTrue(cache.isIdle)
    }

    @Test
    fun idleModelIsReleasedOnlyWhileThePanelStaysHidden() {
        val engine = TestEngine()
        cache.acquire(first, settings) { engine }
        cache.markIdle(first)
        assertTrue(cache.markActive(first))
        assertFalse(cache.isIdle)
        cache.evictIfIdle()
        assertEquals(0, engine.releases)
        assertTrue(cache.acquire(second, settings) { error("should stay warm") }.reused)

        cache.markIdle(second)
        assertFalse(cache.markActive(first))
        cache.evictIfIdle()
        assertEquals(1, engine.releases)
        assertFalse(cache.isIdle)
    }

    @Test
    fun residencyFallsBackToResidentAndOnlyResidentNeverTimesOut() {
        assertEquals(ModelResidency.RESIDENT, ModelResidency.fromCode(null))
        assertEquals(ModelResidency.RESIDENT, ModelResidency.fromCode("weekly"))
        assertEquals(ModelResidency.FIVE_MINUTES, ModelResidency.fromCode("5m"))
        assertEquals(ModelResidency.DEFAULT, ModelResidency.RESIDENT)
        assertEquals(null, ModelResidency.RESIDENT.idleMillis)
        assertEquals(
            listOf(3_600_000L, 900_000L, 300_000L, 60_000L, 0L),
            ModelResidency.entries.drop(1).map { it.idleMillis },
        )
    }

    private class TestEngine(private val failToLoad: Boolean = false) : AsrEngine {
        var loads = 0
        var resets = 0
        var releases = 0

        override fun init() {
            loads++
            check(!failToLoad)
        }
        override fun reset() { resets++ }
        override fun release() { releases++ }
        override fun acceptAudio(samples: ShortArray) = AsrUpdate()
        override fun finish() = ""
    }
}
