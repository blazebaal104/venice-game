// Model files read before the loading screen gets to them, on the phone's other cores: the drawing thread finds them ready
// and only has to hand them to the GPU. A few at a time (they are big once unpacked), in the order they will be asked for.
package com.blazebaal.venice.render

import com.blazebaal.venice.core.FleetBake
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean

class Ahead(private val ctx: android.content.Context, assets: List<String>, threads: Int, atOnce: Int) {
    private class Slot(val n: Int) { val taken = AtomicBoolean(); val done = CountDownLatch(1); @Volatile var data: FloatArray? = null }
    private val order = assets.distinct(); private var passed = 0
    private val slots = ConcurrentHashMap<String, Slot>(); private val room = Semaphore(atOnce); @Volatile private var over = false
    init {
        for ((i, a) in order.withIndex()) slots[a] = Slot(i)
        val next = java.util.concurrent.atomic.AtomicInteger()
        repeat(threads) { n -> Thread({
            while (!over) {
                val a = order.getOrNull(next.getAndIncrement()) ?: break; room.acquireUninterruptibly(); val s = slots[a]
                if (over || s == null || !s.taken.compareAndSet(false, true)) { room.release(); continue }
                try { s.data = FleetBake.readMesh(ctx.assets.open(a)) } catch (e: Throwable) { android.util.Log.w("Venice", "ahead: $a: $e") } finally { s.done.countDown() }
            }
        }, "ahead-$n").apply { isDaemon = true; priority = Thread.NORM_PRIORITY; start() } }
    }
    /** the file if it was read (waiting for it if somebody is at it), null if the caller has to read it; once */
    fun take(asset: String): FloatArray? {
        val s = slots.remove(asset) ?: return null
        // what lies well before it in the order was never asked for: let go, or it would keep the readers waiting for room for ever
        while (passed < s.n - 16) slots.remove(order[passed++])?.let { o -> if (!o.taken.compareAndSet(false, true)) { o.done.await(); o.data = null; room.release() } }
        if (s.taken.compareAndSet(false, true)) return null          // nobody got to it yet
        s.done.await(); room.release(); return s.data.also { s.data = null }
    }
    /** loading is over: whatever nobody asked for goes */
    fun close() { over = true; slots.clear(); room.release(1000) }

    companion object {
        /** while the game loads; readMeshFloats asks it first */
        @Volatile var now: Ahead? = null; set(v) { field = v; readAhead = v?.let { a -> { n -> a.take(n) } } }
    }
}
