// Which event comes next, where, and how hard: by how many officers are on duty, by the hour, never the same twice in a row, never where nobody can stand
// or moor; and the long stories, a chapter now and then until they are told. Pure logic.
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

class SceneDirector(private val points: List<CallPoint>, private val spots: (CallPoint) -> List<FloatArray>?, private val r: Random) {
    private val kinds = ArrayDeque<SceneKind>(); private val places = ArrayDeque<String>(); private var n = 0
    /** how far each story has got: its id, chapters done */ val told = HashMap<String, Int>(); /** the stars of the last chapter played of each, well or badly */ val last = HashMap<String, Int>()
    /** seconds to the next one */ fun gap(officers: Int, open: Int) = (150f / (0.7f + 0.3f * max(1, officers)) * (0.75f + 0.5f * r.nextFloat())) * (if (open >= officers + 1) 2.2f else 1f)
    /** near enough to [x], [y] to go there by boat, not on top of you; [skill] 0..1: how practised the officers are: more goes otherwise than it looks */
    fun next(x: Float, y: Float, night: Boolean, officers: Int, skill: Float, only: SceneKind? = null): SceneEvent? {
        val k0 = only ?: kind(night, officers); var saga: Saga? = null; var ch = 0
        if (only == null && n > 0 && n % 4 == 0) Saga.ALL.filter { val q = told[it.id] ?: 0; q < it.chapters.size && it.chapters[q].kind != kinds.lastOrNull() }.sortedByDescending { told[it.id] ?: 0 }.firstOrNull()?.let { saga = it; ch = told[it.id] ?: 0 }
        val k = saga?.chapters?.get(ch)?.kind ?: k0
        val near = points.filter { it.name.isNotBlank() && it.name !in places && hypot(it.cx - x, it.cy - y) in 220f..1900f }.shuffled(r).ifEmpty { points.filter { it.name.isNotBlank() && hypot(it.cx - x, it.cy - y) in 120f..4000f }.shuffled(r) }
        for (p in near.take(40)) { val s = spots(p) ?: continue; if (s.size < 7) continue
            val tw = if (saga != null) Twist.NONE else if (k.twists.isEmpty() || r.nextFloat() > 0.30f + 0.35f * skill) Twist.NONE else k.twists[r.nextInt(k.twists.size)]
            n++; kinds.addLast(k); while (kinds.size > 9) kinds.removeFirst(); places.addLast(p.name); while (places.size > 12) places.removeFirst()
            return SceneEvent("${r.nextInt(1 shl 30).toString(36)}$n", k, r.nextLong(), p, s, tw, saga, ch).also { e -> saga?.let { last[it.id] }?.let { if (it > 0) e.apply("past:$it") } } }
        return null
    }
    private fun kind(night: Boolean, officers: Int): SceneKind { val l = SceneKind.values().filter { it !in kinds && !(it.armed && officers < 1) }; var s = 0f; val w = l.map { k -> (k.weight * (if (night) k.night else 1f)).also { s += it } }; var u = r.nextFloat() * s; for ((i, k) in l.withIndex()) { u -= w[i]; if (u <= 0f) return k }; return l.last() }
    /** a chapter closed well: the story goes on */ fun close(e: SceneEvent, stars: Int): Boolean { val s = e.saga ?: return false; if (stars > 0 && (told[s.id] ?: 0) == e.chapter) last[s.id] = stars; if (stars < 3 || (told[s.id] ?: 0) != e.chapter) return false; told[s.id] = e.chapter + 1; return true }
}
