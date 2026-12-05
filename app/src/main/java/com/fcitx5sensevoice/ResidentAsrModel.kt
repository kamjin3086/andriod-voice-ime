package com.fcitx5sensevoice

import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * How long a warm recognizer survives after the voice panel is hidden.
 *
 * [idleMillis] null means the model is never released on its own: it stays loaded for the whole
 * life of the process, so the panel is ready on the first keystroke. The process can still be
 * stopped by Android under memory pressure; there is no foreground service keeping it alive.
 *
 * The order must match `R.array.model_residency_labels`.
 */
internal enum class ModelResidency(val code: String, val idleMillis: Long?) {
    RESIDENT("resident", null),
    HOUR("60m", 60 * 60_000L),
    QUARTER_HOUR("15m", 15 * 60_000L),
    FIVE_MINUTES("5m", 5 * 60_000L),
    ONE_MINUTE("1m", 60_000L),
    IMMEDIATE("immediate", 0L);

    companion object {
        val DEFAULT = RESIDENT

        fun fromCode(code: String?): ModelResidency = entries.firstOrNull { it.code == code } ?: DEFAULT
    }
}

/** Owns one native recognizer, never a Service, view, or editor. Access only on the ASR executor. */
internal class ResidentAsrModel {
    data class Acquisition(val engine: AsrEngine, val reused: Boolean)

    private data class Entry(val settings: StreamingAsrSettings, val engine: AsrEngine)
    private var entry: Entry? = null
    private var owner: Any? = null

    // True while the owner has reported that no panel is showing: the recognizer holds no
    // recording state, so dropping it costs only the next reload.
    private var idle = false

    val isIdle: Boolean get() = entry != null && idle

    fun isOwnedBy(token: Any): Boolean = owner === token

    fun acquire(token: Any, settings: StreamingAsrSettings, create: () -> AsrEngine): Acquisition {
        val cached = entry
        if (cached != null && cached.settings == settings) {
            // A new service may attach before Android destroys the old service instance.
            if (owner != null && owner !== token) cached.engine.reset()
            owner = token
            idle = false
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
        idle = false
        return Acquisition(engine, reused = false)
    }

    /** The panel is visible again, so a pending eviction must not drop the model. */
    fun markActive(token: Any): Boolean {
        if (!isOwnedBy(token)) return false
        idle = false
        return true
    }

    /** The panel is hidden but the owner lives on: keep the weights, allow idle eviction. */
    fun markIdle(token: Any): Boolean {
        if (!isOwnedBy(token)) return false
        if (!idle) {
            idle = true
            // Keep only recognizer weights/state. No PCM, hotword graph in a live stream or partial survives.
            entry?.engine?.reset()
        }
        return true
    }

    fun detach(token: Any): Boolean {
        if (!isOwnedBy(token)) return false
        owner = null
        idle = entry != null
        // Keep only recognizer weights/state. No PCM, hotword graph in a live stream or partial survives.
        entry?.engine?.reset()
        return true
    }

    fun evictIfIdle(): Boolean {
        if (!isIdle) return false
        evict()
        return true
    }

    private fun evict() {
        val discarded = entry
        entry = null
        owner = null
        idle = false
        discarded?.engine?.release()
    }
}

internal object ProcessAsr {
    val executor = ScheduledThreadPoolExecutor(1) { task -> Thread(task, "fcitx5-sensevoice-asr") }
        .apply { removeOnCancelPolicy = true }
    private val cache = ResidentAsrModel()
    private var idleEviction: ScheduledFuture<*>? = null

    // Read and written only on the executor; every entry point below posts there first.
    private var residency = ModelResidency.DEFAULT

    // Bumped whenever a warm model is dropped, so a panel that is still alive sees a stale handle
    // instead of feeding audio to a released recognizer.
    @Volatile
    var modelGeneration = 0L
        private set

    // Runs inline on the executor: acquiring blocks on the model, so callers are already worker-side.
    fun acquire(token: Any, settings: StreamingAsrSettings, create: () -> AsrEngine): ResidentAsrModel.Acquisition {
        cancelEviction()
        return cache.acquire(token, settings, create)
    }

    fun isOwnedBy(token: Any): Boolean = cache.isOwnedBy(token)

    /** Safe from any thread. The panel is open again: cancel any pending release. */
    fun activate(token: Any) {
        executor.execute {
            cancelEviction()
            cache.markActive(token)
        }
    }

    /** Safe from any thread. The panel is hidden: release the model once the residency window ends. */
    fun idle(token: Any) {
        executor.execute {
            if (!cache.markIdle(token)) return@execute
            scheduleEviction()
        }
    }

    /** Safe from any thread. The owner is gone; a new service may still reuse the warm model. */
    fun detach(token: Any) {
        executor.execute {
            if (!cache.detach(token)) return@execute
            scheduleEviction()
        }
    }

    /** Safe from any thread. Applies a residency change to the model that is already in memory. */
    fun configure(next: ModelResidency) {
        executor.execute {
            if (next == residency) return@execute
            residency = next
            cancelEviction()
            if (cache.isIdle) scheduleEviction()
        }
    }

    private fun scheduleEviction() {
        val millis = residency.idleMillis ?: return
        idleEviction = executor.schedule({
            idleEviction = null
            if (cache.evictIfIdle()) modelGeneration++
        }, millis, TimeUnit.MILLISECONDS)
    }

    private fun cancelEviction() {
        idleEviction?.cancel(false)
        idleEviction = null
    }
}
