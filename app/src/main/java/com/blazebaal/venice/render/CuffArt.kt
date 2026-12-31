// Handcuffs that are really on: each hoop is made to the measure of the wrist it closes on (core/PoliceKit.wrist) and hangs on that hand's joint, so wherever the arm goes it goes
// too; the chain runs from one to the other. For everybody in handcuffs, on a bench, on their feet or being taken (render/PoliceScene, render/RaidScene). GL thread.
package com.blazebaal.venice.render

import com.blazebaal.venice.core.*
import java.util.concurrent.Executors
import kotlin.math.*

class CuffArt {
    private class Pair2(val of: ChrData) { @Volatile var at: Array<FloatArray?>? = null; @Volatile var data: Array<FloatArray?>? = null; val mesh = arrayOfNulls<Mesh>(2); val hand = IntArray(2) { -1 }; var used = 0L }
    private val all = LinkedHashMap<ChrData, Pair2>(); private var frame = 0L; private var link: Mesh? = null; private val m = FloatArray(16); private val q = FloatArray(16); private val c = Array(2) { FloatArray(3) }; private val e = Array(2) { FloatArray(3) }; private var bad = 0
    fun release() { for (p in all.values) p.mesh.forEach { it?.release() }; all.clear(); link?.release(); link = null }
    fun lost() { all.clear(); link = null }
    private fun of(d: ChrData): Pair2 = all.getOrPut(d) { Pair2(d).also { p -> worker.execute { try {
        fun j(a: String, b: String) = d.joints.indexOfFirst { it.name == a || it.name == b }
        val s = d.parts.map { it.verts to it.nVerts }; val at = arrayOfNulls<FloatArray>(2); val data = arrayOfNulls<FloatArray>(2)
        for (k in 0..1) { val h = if (k == 0) j("hand_l", "Bip01 L Hand") else j("hand_r", "Bip01 R Hand"); if (h < 0) continue; val f = d.joints[h].parent; if (f < 0) continue; p.hand[k] = h; val w = PoliceKit.wrist(FloatArray(3) { d.joints[h].rest[12 + it] }, FloatArray(3) { d.joints[f].rest[12 + it] }, s) ?: continue; at[k] = w; data[k] = PoliceKit.bracelet(w).also { MeshIndex.prepare(it) } }
        p.at = at; p.data = data } catch (x: Throwable) { android.util.Log.e("Venice", "cuffs", x) } } } }
    /** with the generic program [p]: [n] of them closed, the first on the left wrist */
    fun draw(p: Program, a: Actor, n: Int = 2) {
        val d = a.chr ?: return; if (!a.ready || n <= 0) return; val w = of(d); w.used = ++frame; if (all.size > 14) all.entries.minByOrNull { it.value.used }?.let { o -> if (o.value !== w) { o.value.mesh.forEach { it?.release() }; all.remove(o.key) } }
        val data = w.data ?: return; val at = w.at ?: return
        for (k in 0 until min(2, n)) { val t = at[k] ?: return; if (!a.jointMatrix(w.hand[k], m)) return; val g = w.mesh[k] ?: Mesh(data[k]!!).also { w.mesh[k] = it }; p.mat4("uModel", m); g.draw(); for (r in 0..2) { c[k][r] = m[r] * t[0] + m[4 + r] * t[1] + m[8 + r] * t[2] + m[12 + r]; e[k][r] = m[r] * t[3] + m[4 + r] * t[4] + m[8 + r] * t[5] } }
        if (n < 2) return; val h = PoliceKit.hoop(at[0]!!)
        // from the rim of each hoop nearest to the other
        for (k in 0..1) { val o = c[1 - k]; val u = FloatArray(3) { o[it] - c[k][it] }; val l = u[0] * e[k][0] + u[1] * e[k][1] + u[2] * e[k][2]; for (i in 0..2) u[i] -= e[k][i] * l; val s = max(1e-4f, sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2])); for (i in 0..2) ends[k][i] = c[k][i] + u[i] / s * h }
        val x = FloatArray(3) { ends[1][it] - ends[0][it] }; val l = sqrt(x[0] * x[0] + x[1] * x[1] + x[2] * x[2]); if (l < 0.004f || l > 0.24f) return; for (i in 0..2) x[i] /= l; val y = if (abs(x[2]) < 0.9f) floatArrayOf(-x[1], x[0], 0f) else floatArrayOf(0f, -x[2], x[1]); val yl = sqrt(y[0] * y[0] + y[1] * y[1] + y[2] * y[2]); for (i in 0..2) y[i] /= yl; val z = floatArrayOf(x[1] * y[2] - x[2] * y[1], x[2] * y[0] - x[0] * y[2], x[0] * y[1] - x[1] * y[0])
        val lk = link ?: Mesh(PoliceKit.link().also { MeshIndex.prepare(it) }).also { link = it }; val many = (l / PoliceKit.LINK).roundToInt().coerceIn(1, 14)
        for (i in 0 until many) { val t = (i + 0.5f) / many; val even = i % 2 == 0; for (r in 0..2) { q[r] = x[r]; q[4 + r] = if (even) y[r] else z[r]; q[8 + r] = if (even) z[r] else -y[r]; q[12 + r] = ends[0][r] + x[r] * l * t }; q[3] = 0f; q[7] = 0f; q[11] = 0f; q[15] = 1f; p.mat4("uModel", q); lk.draw() }
    }
    private val ends = Array(2) { FloatArray(3) }
    private companion object { val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "cuffs").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } } }
}
