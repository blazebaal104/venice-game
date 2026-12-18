package com.blazebaal.venice.ui

import android.graphics.Bitmap
import java.util.concurrent.Executors

/** Byte-budgeted, access-ordered cache. A canvas can still reference an evicted bitmap, so never
 * recycle it manually. All published bitmaps are immutable by convention. */
internal class MapTileCache<K, V>(private val budget: Int, private val bytes: (V) -> Int) {
    private val map = LinkedHashMap<K, V>(32, 0.75f, true)
    private var used = 0
    @Synchronized operator fun get(key: K): V? = map[key]
    @Synchronized fun contains(key: K) = map.containsKey(key)
    @Synchronized fun put(key: K, value: V) {
        map.put(key, value)?.let { used -= bytes(it) }
        used += bytes(value)
        val it = map.entries.iterator()
        while (used > budget && it.hasNext()) { val e = it.next(); used -= bytes(e.value); it.remove() }
    }
}

/** At most [workers] running tasks, no historical FIFO of tiles from obsolete viewports.
 * Replacing the list does not cancel in-flight jobs; their results are useful cache entries. */
internal class LatestMapWork<K>(workers: Int, name: String, private val cached: (K) -> Boolean,
                                private val build: (K) -> Boolean) {
    private val executor = Executors.newFixedThreadPool(workers) { r ->
        Thread(r, name).apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }
    private val lock = Any()
    private val running = HashSet<K>()
    private val failed = LinkedHashMap<K, Long>()
    private var wanted = emptyList<K>()
    private var done: (() -> Unit)? = null
    private val limit = workers

    fun request(keys: List<K>, callback: () -> Unit) {
        synchronized(lock) {
            wanted = keys
            done = callback
            pump()
        }
    }

    private fun pump() {
        val now = android.os.SystemClock.elapsedRealtime()
        while (running.size < limit) {
            val key = wanted.firstOrNull { !running.contains(it) && !cached(it) && (failed[it] ?: 0L) <= now } ?: break
            running.add(key)
            executor.execute {
                var ok = false
                try { ok = build(key) } catch (e: Exception) {
                    android.util.Log.w("MapTiles", "Tile failed", e)
                } finally {
                    val callback = synchronized(lock) {
                        running.remove(key)
                        if (!ok && key in wanted) {
                            failed[key] = android.os.SystemClock.elapsedRealtime() + 15_000L
                            while (failed.size > 256) failed.remove(failed.keys.first())
                        } else failed.remove(key)
                        pump()
                        if (key in wanted) done else null
                    }
                    callback?.invoke()
                }
            }
        }
    }
}

internal fun bitmapBytes(b: Bitmap) = b.allocationByteCount
