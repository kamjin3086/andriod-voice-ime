package com.fcitx5sensevoice

import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Owns one native recognizer, never a Service, view, or editor. Access only on the ASR executor. */
internal class ResidentAsrModel {
    data class Acquisition(val engine: AsrEngine, val reused: Boolean)

    private data class Entry(val settings: StreamingAsrSettings, val engine: AsrEngine)
    private var entry: Entry? = null
    private var owner: Any? = null

    fun isOwnedBy(token: Any): Boolean = owner === token

    fun acquire(token: Any, settings: StreamingAsrSettings, create: () -> AsrEngine): Acquisition {
        val cached = entry
        if (cached != null && cached.settings == settings) {
            // A new service may attach before Android destroys the old service instance.
            if (owner != null && owner !== token) cached.engine.reset()
            owner = token
            return Acquisition(cached.engine, reused = true)
        }
        evict()
        val engine = create()
        try {
            engine.init()
        } catch (error: Throwable) {
            engine.release()
            throw error
        }
        entry = Entry(settings, engine)
        owner = token
        return Acquisition(engine, reused = false)
    }

    fun detach(token: Any): Boolean {
        if (!isOwnedBy(token)) return false
        owner = null
        // Keep only recognizer weights/state. No PCM, hotword graph in a live stream or partial survives.
        entry?.engine?.reset()
        return true
    }

    fun evictIfIdle() {
        if (owner == null) evict()
    }

    private fun evict() {
        val discarded = entry
        entry = null
        owner = null
        discarded?.engine?.release()
    }
}

internal object ProcessAsr {
    val executor = ScheduledThreadPoolExecutor(1) { task -> Thread(task, "fcitx5-sensevoice-asr") }
        .apply { removeOnCancelPolicy = true }
    private val cache = ResidentAsrModel()
    private var idleEviction: ScheduledFuture<*>? = null

    // All methods below run on executor, including timeout, so inference and native release cannot race.
    fun acquire(token: Any, settings: StreamingAsrSettings, create: () -> AsrEngine): ResidentAsrModel.Acquisition {
        idleEviction?.cancel(false)
        idleEviction = null
        return cache.acquire(token, settings, create)
    }

    fun isOwnedBy(token: Any): Boolean = cache.isOwnedBy(token)

    fun detach(token: Any) {
        if (!cache.detach(token)) return
        idleEviction = executor.schedule({
            idleEviction = null
            cache.evictIfIdle()
        }, IDLE_KEEPALIVE_MINUTES, TimeUnit.MINUTES)
    }

    private const val IDLE_KEEPALIVE_MINUTES = 10L
}
