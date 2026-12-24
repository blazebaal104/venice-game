// The other players inside the same police station: where each is, sitting or walking, what gesture they make. Each phone tells its own a few times a second (less
// while nothing moves), the others draw it a moment late, between the last two tellings, so that it walks and doesn't jump. A seat or a desk belongs to one:
// when two take the same at once, the lower number keeps it. No Android, no GL.
package com.blazebaal.venice.core

import java.nio.ByteBuffer
import kotlin.math.*

class StationMates(private val plan: () -> StationPlan?) {
    /** gestures: what is said with it, over the head, and the recording */
    enum class Sign(val label: String, val word: String, val clip: String) { WAVE("SALUTA", "Ciao!", "wave"), SALUTE("AGLI ORDINI", "Agli ordini!", "s_salute"), YES("SÌ", "Va bene.", "nod"), NO("NO", "No.", "no"), THANKS("GRAZIE", "Grazie!", "thanks"), SHRUG("BOH", "E chi lo sa?", "shrug"), COME("ANDIAMO", "Andiamo!", "ask"), THINK("CI PENSO", "Fammi pensare...", "think") }
    class Now(val x: Float, val y: Float, val yaw: Float, val pitch: Float, /** the place in plan.spots one sits on, -1 none */ val seat: Int, /** the last gesture, -1 none, and how many there have been */ val sign: Int, val count: Int, val cup: Boolean)
    class Mate(val who: Int) {
        val act = Act(); @Volatile var name = ""; @Volatile var x = 0f; @Volatile var y = 0f; var yaw = 0f; var pitch = 0f; @Volatile var seat: StationPlan.Spot? = null; var cup = false
        internal var ax = 0f; internal var ay = 0f; internal var aw = 0f; internal var bx = 0f; internal var by = 0f; internal var bw = 0f; internal var u = 1f; internal var every = 0.15f; internal var since = 0f; internal var first = true; internal var count = -1; internal var sat = 0f; internal var clipK = 0f
        @Volatile var sign: Sign? = null; @Volatile var signT = 9f; internal var clock = (who and 0xff) * 0.1f; internal var speed = 0f; internal val cupG = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.036f, Grip.Kind.WRAP, slips = false)
        /** the words over the head while they are fresh */ val word get() = if (signT < 2.6f) sign?.word ?: "" else ""
    }
    private val map = LinkedHashMap<Int, Mate>(); @Volatile var all: List<Mate> = emptyList(); private set
    fun clear() { map.clear(); all = emptyList() }
    fun gone(who: Int) { if (map.remove(who) != null) all = map.values.toList() }
    fun hear(who: Int, n: Now) {
        val p = plan() ?: return; val m = map.getOrPut(who) { Mate(who) }; if (all.size != map.size) all = map.values.toList()
        // where they are drawn now is where they come from
        if (m.first || hypot(n.x - m.x, n.y - m.y) > 4f) { m.first = false; m.ax = n.x; m.ay = n.y; m.aw = n.yaw; m.x = n.x; m.y = n.y; m.yaw = n.yaw; m.u = 1f } else { m.ax = m.x; m.ay = m.y; m.aw = m.yaw; m.every += (m.since.coerceIn(0.06f, 0.6f) - m.every) * 0.3f; m.u = 0f }
        m.bx = n.x; m.by = n.y; m.bw = n.yaw; m.pitch = n.pitch; m.since = 0f; m.seat = p.spots.getOrNull(n.seat)?.takeIf { it.kind == "seat" || it.kind == "disp" }; m.cup = n.cup; if (m.count >= 0 && n.count != m.count && n.sign >= 0) { m.sign = Sign.values().getOrNull(n.sign); m.signT = 0f }; m.count = n.count
    }
    /** who else has this seat: true, you must leave it to them */
    fun taken(s: StationPlan.Spot, me: Int, sitting: Boolean) = all.any { it.seat === s && (!sitting || it.who < me) }
    /** those who stand or walk: what you and the officers don't walk through */ fun bodies(): List<FloatArray> = all.filter { it.seat == null }.map { floatArrayOf(it.x, it.y, 0.25f) }

    fun update(dt: Float) {
        val p = plan() ?: return; val old = ArrayList<Int>()
        for (m in map.values) { m.since += dt; m.clock += dt; m.signT += dt; if (m.since > 6f) old.add(m.who)
            m.u = min(1f, m.u + dt / (m.every * 1.15f)); val x0 = m.x; val y0 = m.y; m.x = m.ax + (m.bx - m.ax) * m.u; m.y = m.ay + (m.by - m.ay) * m.u; m.yaw = m.aw + wrap(m.bw - m.aw) * m.u; val v = if (dt > 0f) hypot(m.x - x0, m.y - y0) / dt else 0f; m.speed += (v - m.speed) * min(1f, dt * 8f); pose(m, p, dt) }
        if (old.isNotEmpty()) { old.forEach { map.remove(it) }; all = map.values.toList() }
    }
    private fun wrap(a: Float): Float { var d = a; while (d > PI) d -= 2f * PI.toFloat(); while (d < -PI) d += 2f * PI.toFloat(); return d }
    private fun pose(m: Mate, p: StationPlan, dt: Float) {
        val a = m.act; val s = m.seat; m.sat = (m.sat + dt / (if (s != null) 0.8f else -0.6f)).coerceIn(0f, 1f); a.left = null; a.right = null; a.reach = 0.42f; a.lean = 0f; a.side = 0f; a.twist = 0f; a.stance = 0.24f; a.lookPitch = (-m.pitch * 0.7f).coerceIn(-0.5f, 0.6f); a.bend = 0.02f; a.clipHead = 0.4f; a.stand = Mocap.clip("idle"); a.standT = m.clock
        val clip: Mocap.Clip?; val g = m.sign?.takeIf { m.signT < (Mocap.clip(it.clip)?.seconds ?: 2f) }
        if (s != null && m.sat > 0.35f) { a.body = Act.Body.SIT; a.x = s.x; a.y = s.y; a.z = s.z; a.seat = s.z - p.floor(s.x + 0.3f * cos(s.a), s.y + 0.3f * sin(s.a)); a.yaw = s.a; a.lookYaw = wrap(m.yaw - s.a).coerceIn(-1.1f, 1.1f); a.bend = 0.05f; clip = if (g != null) Mocap.clip(g.clip) else if (s.kind == "disp") Mocap.clip("s_type") ?: Mocap.clip("sit") else Mocap.clip("sit"); a.stand = null }
        else { a.body = Act.Body.STAND; a.x = m.x; a.y = m.y; a.z = p.floor(m.x, m.y); a.yaw = m.yaw; a.lookYaw = 0f; clip = if (m.speed > 0.2f) null else if (g != null) Mocap.clip(g.clip) else Mocap.clip("idle") }
        val want = if (clip == null) 0f else 1f; if (clip != null && clip !== a.clip && m.clipK > 0.05f && a.clip != null) m.clipK = max(0f, m.clipK - dt * 5f) else { if (clip != null) a.clip = clip; m.clipK += (want - m.clipK) * (1f - exp(-dt * 6f)) }
        val c = a.clip; if (c == null || m.clipK < 0.01f) { a.clipLegs = 0f; a.clipBack = 0f; if (clip == null) a.clip = null } else { a.clipT = if (c.loop) m.clock else min(m.signT, c.seconds); a.clipBack = m.clipK * (if (a.body == Act.Body.SIT && g != null) 0.7f else 0.95f); a.clipLegs = if (c.name == "idle" || c.name == "sit" || c.name == "s_type") m.clipK * 0.9f else 0f }
        if (m.cup && g == null) { val co = cos(a.yaw); val si = sin(a.yaw); m.cupG.p[0] = a.x + co * 0.36f + si * 0.16f; m.cupG.p[1] = a.y + si * 0.36f - co * 0.16f; m.cupG.p[2] = if (a.body == Act.Body.SIT) a.z + 0.40f else a.z + 1.12f; m.cupG.back[0] = si; m.cupG.back[1] = -co; m.cupG.back[2] = 0f; a.right = m.cupG }
    }

    companion object {
        /** what you are doing now, in 16 bytes; [site]: which station */
        fun pack(site: Int, n: Now): ByteArray = ByteBuffer.allocate(16).put(1).put(site.toByte()).putShort((n.x * 200f).roundToInt().toShort()).putShort((n.y * 200f).roundToInt().toShort()).putShort(((n.yaw / (2f * PI.toFloat())).let { it - floor(it) } * 65535f).toInt().toShort()).put((n.pitch * 60f).roundToInt().coerceIn(-120, 120).toByte()).putShort(n.seat.toShort()).put(n.sign.toByte()).put(n.count.toByte()).put(if (n.cup) 1 else 0).array()
        fun unpack(b: ByteArray): Pair<Int, Now>? { if (b.size < 15 || b[0].toInt() != 1) return null; val q = ByteBuffer.wrap(b); q.get(); val s = q.get().toInt(); val x = q.short / 200f; val y = q.short / 200f; var w = (q.short.toInt() and 0xffff) / 65535f * 2f * PI.toFloat(); if (w > PI) w -= 2f * PI.toFloat(); return s to Now(x, y, w, q.get() / 60f, q.short.toInt(), q.get().toInt(), q.get().toInt() and 0xff, q.get().toInt() and 1 == 1) }
    }
}
