// Another patrol comes to collect somebody who stands on a quay in handcuffs: its launch lies alongside, the officer at the wheel gets up, ties her,
// steps ashore, walks round behind them, takes their arm, sees them aboard and onto the bench, comes back and sits down. It is a matter of how
// long ago she came alongside, so every phone sees the same (core/Convoy carries [write]'s numbers and waits as long as [length]). Pure.
package com.blazebaal.venice.core

import kotlin.math.*

class Fetch(world: WorldMap, /** x y heading nx ny footX footY footZ edge side | their x y z yaw | x y of whoever else stands about */ d: FloatArray) {
    private val berth = GoAshore.Berth(d[0], d[1], d[2], d[9], d[5], d[6], d[7], d[8], d[3], d[4]); private val others = List((d.size - 14) / 2) { floatArrayOf(d[14 + it * 2], d[15 + it * 2]) }
    val go = GoAshore(CallPoint(d[5], d[6], d[3], d[4], 0, ""), Paving(world, d[5], d[6], 30f), berth, d[0], d[1], d[2], 0f, ArrayList<FloatArray>().also { world.posts(d[0], d[1], 9f, it) })
    val him: Custody; private var all = 0f; private var step = 0; private var t = 0f; private val x = d[10]; private val y = d[11]; val over get() = go.step >= GoAshore.Step.CAST; val seated get() = him.step == Custody.Step.DONE
    val officer = Act(); val man = Act()
    init { val o = go.local(x, y); him = Custody(go.walk, go.side, o[0], o[1], d[12], d[13] - d[2], true); him.stands() }
    /** as it is [since] seconds after she lay still */
    fun update(since: Float, body: BodyPose?) { var n = 0; while (all < since && !over && n++ < 6000) one(1f / 30f); him.pose(man, body); him.hands(officer, body) }
    private fun one(dt: Float) {
        all += dt; t += dt; go.led = him.step == Custody.Step.WALK
        when (step) {
            0 -> if (go.still && t > 1f) { val b = him.behind(); val m = go.world(b[0], b[1]); if (!go.along(m[0], m[1], others)) go.along(m[0], m[1], emptyList()); step = 1; t = 0f }
            1 -> if (go.still && t > 0.4f || t > 25f) { him.go(go.edgeFrom(x, y, others)); step = 2; t = 0f }
            2 -> if (him.step == Custody.Step.DONE || t > 60f) { go.stand(); go.leave(others); step = 3 }
        }
        if (step in 1..2 && !go.led) { go.face[0] = him.him.x; go.face[1] = him.him.y; go.face[2] = him.him.z + 1.35f }
        go.update(dt, officer); him.update(dt); him.events.clear()
    }
    companion object {
        /** how long it takes, s; 0: it can't be done from there */
        fun length(world: WorldMap, d: FloatArray): Float { val f = Fetch(world, d); while (!f.over && f.all < 180f) f.one(1f / 30f); return if (f.over && f.seated) f.all else 0f }
        fun pack(b: GoAshore.Berth, x: Float, y: Float, z: Float, yaw: Float, others: List<FloatArray>) = floatArrayOf(b.x, b.y, b.h, b.nx, b.ny, b.footX, b.footY, b.z, b.edge, b.side, x, y, z, yaw) + others.take(5).flatMap { listOf(it[0], it[1]) }.toFloatArray()
    }
}
