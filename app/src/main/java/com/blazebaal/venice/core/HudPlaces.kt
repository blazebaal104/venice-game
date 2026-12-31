// Where each thing of the HUD stands for this player: the four layouts, a few ready-made ones, left-handed. Only what somebody has
// moved is kept, tied to the nearest corner or edge in dp, so it stays in its corner on another screen; everything else is at
// home (core/HudItems) and follows whatever a new version changes there. Pure maths, tried by the logic tests.
package com.blazebaal.venice.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Where the player has put one thing: its middle, [ox] [oy] dp from the edge or the middle of the screen ([ax], [ay]: 0 left/top, 1 middle, 2 right/bottom); size, opacity, hidden */
data class HudPin(val ax: Int, val ay: Int, val ox: Float, val oy: Float, val k: Float = 1f, val a: Float = 1f, val off: Boolean = false)

/** Where it stands on this screen: its box in px, its size against the normal, its opacity */
class HudPlace(val item: HudItem, /** its box when nobody has touched anything, px */ val home: FloatArray, val box: FloatArray, val k: Float, val a: Float, val shown: Boolean, /** the player's own */ val moved: Boolean) {
    val cx get() = (box[0] + box[2]) / 2; val cy get() = (box[1] + box[3]) / 2; val w get() = box[2] - box[0]; val h get() = box[3] - box[1]
    /** exactly where the drawing code puts it: nothing to do */
    val plain = shown && k == 1f && a >= 0.995f && abs(cx - (home[0] + home[2]) / 2) < 0.01f && abs(cy - (home[1] + home[3]) / 2) < 0.01f
}

/** The player's HUD: one of the [Preset]s, left-handed or not, and what was moved in each layout. Never changed in place: every edit gives a new one (so undoing is keeping the old) */
data class HudLayout(val preset: Preset = Preset.STANDARD, val left: Boolean = false, val pins: Map<HudMode, Map<String, HudPin>> = emptyMap(), /** what there was to place when it was last saved */ val known: Set<String> = emptySet()) {
    enum class Preset(val label: String, val about: String) {
        STANDARD("Standard", "Il fuoco sotto il pollice, il centro libero"), CLASSIC("Classico", "Come prima: trim sempre in vista, fuoco più al centro"),
        BIG("Pollici grandi", "Comandi più grandi, strumenti più piccoli"), CLEAN("Essenziale", "Solo quello che serve, più trasparente") }
    val touched get() = pins.values.any { it.isNotEmpty() }
    fun pin(m: HudMode, id: String) = pins[m]?.get(id)
    fun with(m: HudMode, id: String, p: HudPin?): HudLayout { val q = LinkedHashMap(pins[m] ?: emptyMap()); if (p == null) q.remove(id) else q[id] = p; return copy(pins = pins + (m to q)) }

    // ---------------------------------------------------------------- kept as one line of text; what cannot be read is left at home, what this version does not know is kept for the next
    fun text(): String {
        val o = StringBuilder("1|${preset.name}|${if (left) 1 else 0}|${known.joinToString(",")}")
        for (m in HudMode.values()) { o.append('|').append(m.key).append(':'); o.append((pins[m] ?: emptyMap()).entries.joinToString(";") { (id, p) -> "$id=${p.ax},${p.ay},${r(p.ox)},${r(p.oy)},${r(p.k)},${r(p.a)},${if (p.off) 1 else 0}" }) }
        return o.toString()
    }
    private fun r(v: Float) = (Math.round(v * 100f) / 100f).toString()
    companion object {
        fun of(t: String): HudLayout {
            val f = t.split('|'); if (f.size < 4) return HudLayout()
            val pins = HashMap<HudMode, Map<String, HudPin>>()
            for (q in f.drop(4)) { val m = HudMode.values().firstOrNull { q.startsWith("${it.key}:") } ?: continue; val l = LinkedHashMap<String, HudPin>()
                for (e in q.drop(2).split(';')) { val id = e.substringBefore('=', ""); val v = e.substringAfter('=', "").split(','); if (id.isEmpty() || v.size < 7) continue; val n = v.map { it.toFloatOrNull()?.takeIf { x -> x.isFinite() } }; if (n.any { it == null }) continue
                    l[id] = HudPin(n[0]!!.toInt().coerceIn(0, 2), n[1]!!.toInt().coerceIn(0, 2), n[2]!!.coerceIn(-4000f, 4000f), n[3]!!.coerceIn(-4000f, 4000f), n[4]!!.coerceIn(HudPlaces.MIN_K, HudPlaces.MAX_K), n[5]!!.coerceIn(HudPlaces.MIN_A, 1f), n[6] == 1f) }
                pins[m] = l }
            return HudLayout(Preset.values().firstOrNull { it.name == f[1] } ?: Preset.STANDARD, f[2] == "1", pins, f[3].split(',').filter { it.isNotEmpty() }.toSet())
        }
    }
}

/** A layout worked out for one screen */
class HudPlaces(val lay: HudSafe.Layout, val mode: HudMode, val steer: Int, val layout: HudLayout) {
    companion object {
        const val MIN_K = 0.6f; const val MAX_K = 2f; const val MIN_A = 0.2f
        /** the way back to the menus: at least this big and this clear */ const val LOCK_K = 0.8f; const val LOCK_A = 0.6f
        private val controls = setOf("leva", "timone", "motore", "trim", "lift", "luci", "lavoro", "azione", "sirena", "faro", "laser", "parla", "fuoco", "mira", "ricarica", "riponi", "arma", "arresta", "cabina", "scendi", "passi", "nuota", "risali", "lampeggianti", "mulinello", "canna", "remo", "approda")
        /** what stands round the throttle: with the camera's hole on that side of the phone all of it moves in together */
        private val column = setOf("arma-light", "arma-laser", "arma-reticle", "arma-zoom", "leva", "motore", "trim", "lift", "luci", "lampeggianti", "fuoco", "mira", "ricarica", "riponi", "arma", "arresta", "azione")
        private val thumbs = setOf("fuoco", "mira", "ricarica", "riponi", "arma")
        private val extras = setOf("soldi", "danni", "lavori", "camera", "messaggi", "elica")
        fun touch(id: String) = id in controls || HudItems[id]?.locked == true
        fun together(a: HudItem, b: HudItem) = a !== b && a.modes and b.modes != 0 && a.jobs and b.jobs != 0 && b.id !in a.never.split(' ') && a.id !in b.never.split(' ')
        /** how much of the smaller of the two is under the other, 0..1 */
        fun cover(a: FloatArray, b: FloatArray): Float { val x = min(a[2], b[2]) - max(a[0], b[0]); val y = min(a[3], b[3]) - max(a[1], b[1]); if (x <= 0f || y <= 0f) return 0f; return x * y / min((a[2] - a[0]) * (a[3] - a[1]), (b[2] - b[0]) * (b[3] - b[1])) }
    }
    private val s = lay.s; private val w = lay.w; private val h = lay.h
    /** the picture's middle, where one aims: nothing of the HUD's own stands there */
    val target: FloatArray get() { val x = min(w * 0.14f, 94 * s); return floatArrayOf(w / 2 - x, h / 2 - 52 * s, w / 2 + x, h / 2 + 52 * s) }
    private fun flip(b: FloatArray) = floatArrayOf(w - b[2], b[1], w - b[0], b[3])

    /** moved so that all of it is on the screen, clear of the camera's hole */
    fun safe(b: FloatArray): FloatArray {
        val bw = b[2] - b[0]; val bh = b[3] - b[1]; val e = 3 * s; var x = b[0].coerceIn(min(e, (w - bw) / 2), max(w - bw - e, (w - bw) / 2)); var y = b[1].coerceIn(min(e, (h - bh) / 2), max(h - bh - e, (h - bh) / 2))
        for (c in lay.cuts) { if (x + bw + e <= c[0] || x - e >= c[2] || y + bh + e <= c[1] || y - e >= c[3]) continue
            // out by the shortest way that stays on the screen; under a hole in the top edge, not beside it
            val ways = listOf(floatArrayOf(c[2] + e, y), floatArrayOf(c[0] - e - bw, y), floatArrayOf(x, c[3] + e), floatArrayOf(x, c[1] - e - bh)).filter { it[0] >= 0f && it[0] + bw <= w && it[1] >= 0f && it[1] + bh <= h }
            (ways.filter { it[0] == x }.takeIf { (bw > w * 0.25f || c[1] <= 0f && c[0] > 0f && c[2] < w) && it.isNotEmpty() } ?: ways).minByOrNull { abs(it[0] - x) + abs(it[1] - y) }?.let { x = it[0]; y = it[1] } }
        return floatArrayOf(x, y, x + bw, y + bh)
    }
    private fun sized(b: FloatArray, k: Float): FloatArray { val x = (b[0] + b[2]) / 2; val y = (b[1] + b[3]) / 2; val q = (b[2] - b[0]) * k / 2; val z = (b[3] - b[1]) * k / 2; return floatArrayOf(x - q, y - z, x + q, y + z) }
    fun maxK(i: HudItem) = min(i.maxK, MAX_K); fun minK(i: HudItem) = if (i.locked) LOCK_K else MIN_K

    private val spot = HudSpot(lay, mode, steer)
    /** left-handed is worked out on the screen seen in a mirror, the camera's hole with it, and turned over at the end: whatever holds for the right hand holds for the left */
    private val hand = if (!layout.left) spot else HudSpot(HudSafe.Layout(w, h, s, lay.cuts.map { flip(it) }), mode, steer)
    /** what the ready-made layout asks of a thing: its box, size and opacity; null: not shown */
    private fun start(i: HudItem): Triple<FloatArray, Float, Float>? {
        val b = i.home(hand); val g = mode == HudMode.GUNS
        // the round wheel on a low screen, or with a large HUD: smaller, so that it ends under the damage card
        if (i.id == "timone" && steer == 2 && b != null) { val k = (b[3] - lay.margin - 176 * s) / (b[3] - b[1]); if (k < 1f) { val z = max(MIN_K, k); val dx = -(b[2] - b[0]) * (1f - z) / 2; val dy = (b[3] - b[1]) * (1f - z) / 2; return Triple(floatArrayOf(b[0] + dx, b[1] + dy, b[2] + dx, b[3] + dy), z, if (layout.preset == HudLayout.Preset.CLEAN) 0.7f else 1f) } }
        return when (layout.preset) {
            HudLayout.Preset.STANDARD -> b?.let { Triple(it, 1f, 1f) }
            HudLayout.Preset.CLASSIC -> if (!g) b?.let { Triple(it, 1f, 1f) } else when (i.id) {
                "motore", "trim", "lift", "luci" -> i.home(HudSpot(hand.lay, HudMode.DRIVE, steer))?.let { Triple(it, 1f, 1f) }
                "fuoco" -> Triple(hand.corner(232f, 52f, 100f, 100f), 1f, 1f); "mira" -> Triple(hand.corner(232f, 190f, 88f, 38f), 1f, 1f); "ricarica" -> Triple(hand.corner(201f, 136f, 58f, 44f), 1f, 1f); "riponi" -> Triple(hand.corner(264f, 136f, 58f, 44f), 1f, 1f); "arma" -> Triple(hand.corner(84f, 124f, 72f, 38f), 1f, 1f); "arresta" -> Triple(hand.corner(350f, 50f, 124f, 92f), 1f, 1f)
                "arma-light", "arma-reticle" -> Triple(hand.corner(318f, 121f, 38f, 38f), 1f, 1f); "arma-laser", "arma-zoom" -> Triple(hand.corner(318f, 163f, 38f, 38f), 1f, 1f)
                else -> b?.let { Triple(it, 1f, 1f) } }
            // bigger as far as there is room: tried from the largest down, never over a neighbour (see [resolve])
            HudLayout.Preset.BIG -> b?.let { Triple(it, if (touch(i.id) && !i.locked) 1.3f else if (i.id in setOf("tachimetro", "danni", "carburante", "soldi")) 0.85f else 1f, 1f) }
            HudLayout.Preset.CLEAN -> if (i.id in extras || g && i.id in setOf("carburante", "tachimetro")) null else b?.let { Triple(it, 1f, if (i.locked || i.id in thumbs) 0.85f else 0.7f) }
        }
    }
    private val map = HashMap<String, HudPlace>(); val all = ArrayList<HudPlace>()
    operator fun get(id: String) = map[id]
    /** the thing is not in this layout unless it is added: where it would come */
    private fun spare(i: HudItem): FloatArray = i.home(spot) ?: i.home(HudSpot(lay, HudMode.DRIVE, steer)) ?: floatArrayOf(w / 2 - 30 * s, h / 2 - 20 * s, w / 2 + 30 * s, h / 2 + 20 * s)

    init { resolve() }
    private fun resolve() {
        val here = HudItems.all.filter { it.modes and mode.bit != 0 }; val pins = layout.pins[mode] ?: emptyMap(); val put = HashMap<String, HudPlace>()
        // the player's own places first, then what is at home
        for (i in here) { val p = pins[i.id] ?: continue; val home = i.home(spot) ?: spare(i); val k = p.k.coerceIn(minK(i), maxK(i)); val x0 = (if (p.ax == 0) 0f else if (p.ax == 1) w / 2 else w) + p.ox * s; val x = if (layout.left) w - x0 else x0; val y = (if (p.ay == 0) 0f else if (p.ay == 1) h / 2 else h) + p.oy * s
            val bw = (home[2] - home[0]) * k / 2; val bh = (home[3] - home[1]) * k / 2
            put[i.id] = HudPlace(i, home, safe(floatArrayOf(x - bw, y - bh, x + bw, y + bh)), k, if (i.locked) max(LOCK_A, p.a) else p.a, i.locked || !p.off, true) }
        // nothing stands on the way back to the menus: pushed off it by the shortest way
        for (l in here) if (l.locked) { val b = put[l.id]?.box ?: l.home(hand)?.let { if (layout.left) flip(it) else it } ?: continue
            for ((id, q) in put.entries.toList()) if (id != l.id && cover(q.box, b) > 0.12f) put[id] = HudPlace(q.item, q.home, off(q.box, b), q.k, q.a, q.shown, true) }
        val waiting = here.filter { it.id !in put }; val base = HashMap<String, Triple<FloatArray, Float, Float>?>(); val steered = mode == HudMode.DRIVE || mode == HudMode.GUNS
        val dx = if (steered && lay.cuts.isNotEmpty()) HudItems["leva"]!!.home(hand)?.let { HudSafe.shiftX(it[0], it[1], it[2], it[3], hand.lay.cuts, w, 3 * s) } ?: 0f else 0f
        // a hole in the top edge (a phone folded out): all that hangs from the top comes down under it together
        val dy = lay.cuts.filter { it[1] <= 0f && it[0] > 0f && it[2] < w }.maxOfOrNull { it[3] + 3 * s - lay.margin }?.coerceIn(0f, h * 0.12f) ?: 0f
        for (i in waiting) base[i.id] = start(i)?.let { o -> if (dy > 0f && o.first[1] < h * 0.3f && o.first[3] < h * 0.62f) Triple(floatArrayOf(o.first[0], o.first[1] + dy, o.first[2], o.first[3] + dy), o.second, o.third) else o }?.let { q -> val b = if (steered && i.id in column) floatArrayOf(q.first[0] + dx, q.first[1], q.first[2] + dx, q.first[3]) else q.first.let { a -> val z = HudSafe.shiftX(a[0], a[1], a[2], a[3], hand.lay.cuts.filter { it[1] > 0f }, w, 3 * s); if (z == 0f || a[2] - a[0] > w * 0.4f) a else floatArrayOf(a[0] + z, a[1], a[2] + z, a[3]) }; val t = if (layout.left) flip(b) else b; Triple(if (!i.loose && lay.cuts.any { HudSafe.overlaps(t, it) }) safe(t) else t, q.second, q.third) }
        for (i in waiting) { val q = base[i.id]; val home = i.home(spot) ?: spare(i)
            if (q == null) { put[i.id] = HudPlace(i, home, if (layout.left) flip(home) else home, 1f, 1f, false, false); continue }
            var k = q.second; var b = sized(q.first, k)
            if (k > 1f) { while (k > 1f) { b = grown(q.first, k); val hit = here.any { o -> o !== i && !o.loose && together(i, o) && (put[o.id]?.takeIf { it.shown }?.box ?: base[o.id]?.first)?.let { cover(b, it) > 0f } == true } || cover(b, target) > 0f; if (!hit && b.contentEquals(safe(b))) break; k -= 0.05f }; if (k <= 1.001f) { k = 1f; b = q.first } }
            // a thing the layout was saved without, and the player has put something of his own where it wants to stand: the nearest free place
            if (layout.touched && layout.known.isNotEmpty() && i.id !in layout.known && !i.loose) b = free(i, b, put.values, base)
            put[i.id] = HudPlace(i, home, b, k, q.third, true, false) }
        for (i in here) { val p = put.getValue(i.id); map[i.id] = p; all.add(p) }
    }
    private fun off(q: FloatArray, b: FloatArray): FloatArray { val e = 4 * s; val bw = q[2] - q[0]; val bh = q[3] - q[1]
        return listOf(floatArrayOf(b[0] - e - bw, q[1]), floatArrayOf(b[2] + e, q[1]), floatArrayOf(q[0], b[1] - e - bh), floatArrayOf(q[0], b[3] + e)).map { safe(floatArrayOf(it[0], it[1], it[0] + bw, it[1] + bh)) }
            .filter { cover(it, b) <= 0.12f }.minByOrNull { abs(it[0] - q[0]) + abs(it[1] - q[1]) } ?: q }
    /** made bigger from the corner it stands in, so that it does not run off the screen */
    private fun grown(b: FloatArray, k: Float): FloatArray { val bw = (b[2] - b[0]) * k; val bh = (b[3] - b[1]) * k; val x = if (b[0] + b[2] < w * 0.8f) b[0] else if (b[0] + b[2] > w * 1.2f) b[2] - bw else (b[0] + b[2] - bw) / 2; val y = if (b[1] + b[3] > h * 1.1f) b[3] - bh else if (b[1] + b[3] < h * 0.8f) b[1] else (b[1] + b[3] - bh) / 2; return floatArrayOf(x, y, x + bw, y + bh) }
    private fun free(i: HudItem, b: FloatArray, put: Collection<HudPlace>, base: Map<String, Triple<FloatArray, Float, Float>?>): FloatArray {
        fun clear(q: FloatArray) = put.none { it.shown && !it.item.loose && together(i, it.item) && cover(q, it.box) > 0f } && base.none { (id, o) -> id != i.id && o != null && HudItems[id]?.let { !it.loose && together(i, it) } == true && cover(q, o.first) > 0f }
        if (clear(b)) return b
        var r = 10f; while (r < max(w, h) / s) { for (q in 0 until 24) { val a = q * PI.toFloat() / 12; val t = floatArrayOf(b[0] + cos(a) * r * s, b[1] + sin(a) * r * s, b[2] + cos(a) * r * s, b[3] + sin(a) * r * s); if (t.contentEquals(safe(t)) && cover(t, target) == 0f && clear(t)) return t }; r += 10f }
        return b
    }

    /** the pin that keeps a thing with its middle at [x], [y] px (tied to the nearest edge or the middle) */
    fun pin(x: Float, y: Float, k: Float, a: Float, off: Boolean = false): HudPin { val u = if (layout.left) w - x else x; val ax = if (u < w * 0.38f) 0 else if (u > w * 0.62f) 2 else 1; val ay = if (y < h * 0.38f) 0 else if (y > h * 0.62f) 2 else 1
        fun r(v: Float) = Math.round(v.coerceIn(-4000f, 4000f) * 100f) / 100f          // to what is written down: the same before and after it is saved
        return HudPin(ax, ay, r((u - (if (ax == 0) 0f else if (ax == 1) w / 2 else w)) / s), r((y - (if (ay == 0) 0f else if (ay == 1) h / 2 else h)) / s), r(k), r(a), off) }
    /** the things a job's screen shows that lie over one another: pairs of ids */
    fun clashes(jobs: Int) = clashes { it.jobs and jobs != 0 }
    fun clashes(on: (HudItem) -> Boolean): List<Pair<String, String>> { val o = ArrayList<Pair<String, String>>(); val l = all.filter { it.shown && !it.item.loose && on(it.item) }; for (i in l.indices) for (j in 0 until i) if (together(l[i].item, l[j].item) && cover(l[i].box, l[j].box) > 0.04f) o.add(l[j].item.id to l[i].item.id); return o }
}
