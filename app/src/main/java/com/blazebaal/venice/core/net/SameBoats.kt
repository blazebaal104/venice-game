// Everybody in a room sees the same boats, in the same place. The traffic is told by core/NpcRunner; here is what used to be each phone's own:
//   the vaporetti   one phone sails them for all (the claim "fleet/boss", gone with it, then the next one goes on from where they are) and casts "fleet" five times a second:
//                   every one that is near anybody. Whoever isn't the boss draws what he hears and nothing else near him, whatever his own timetable, ACTV's report or settings say.
//   a phone's own   the boat it is after, the patrols of its radio, those of a big call ("own", eight times a second, only while another player is near enough to meet them).
// What isn't heard any more is gone after [GONE_MS], from the picture and from what is solid at the same time. Pure: render/LiveBoats and render/GameRenderer use it, tools/play/test/SameTest.kt runs it with two real clients.
package com.blazebaal.venice.core.net

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import kotlin.math.*

/** a boat told by another phone: where it was at [stamp] and how it goes on */
class Told(val id: Int) {
    var x = 0f; var y = 0f; var h = 0f; var v = 0f; var w = 0f; var stamp = 0.0; /** last heard, this phone's reading of the room's clock */ var heard = 0.0
    private var ex = 0f; private var ey = 0f; private var eh = 0f; private var since = 0.0; private var soft = 0.3; private var fresh = true
    /** what it is: a vaporetto's kind, state, throttle, line, how late (s); another's: its pose array and half length, beam */ var kind = 0; var state = 0; var cmd = 0f; var line = ""; var late = 0f; var pose = FloatArray(0); var half = 3f; var beam = 2f; var owner = 0
    fun put(nx: Float, ny: Float, nh: Float, nv: Float, at: Double, now: Double) {
        if (at <= stamp) return; val o = FloatArray(4); if (!fresh) at(now, o); val dt = ((at - stamp) / 1000.0).toFloat(); w = if (!fresh && dt in 0.04f..1.2f) (wrap(nh - h) / dt).coerceIn(-0.6f, 0.6f) else 0f
        x = nx; y = ny; h = nh; v = nv; stamp = at; heard = now; since = now; ex = 0f; ey = 0f; eh = 0f
        // from where it is seen to where it is: what it is off by goes little by little; much too far, at once
        if (!fresh) { val q = FloatArray(4); at(now, q); val dx = o[0] - q[0]; val dy = o[1] - q[1]; val e = hypot(dx, dy); if (e < 45f) { ex = dx; ey = dy; eh = wrap(o[2] - q[2]); soft = (0.3 + e * 0.2).coerceAtMost(4.0) } }; fresh = false
    }
    /** x, y, heading, speed at [now]: on along its curve for a second and a half, then slower and slower */
    fun at(now: Double, o: FloatArray) { val t = ((now - stamp) / 1000.0).coerceIn(0.0, 6.0).toFloat(); val k = min(t, 1.2f); val go = if (t > 1.5f) v * 1.5f + v * 2f * (1f - exp(-(t - 1.5f) * 0.5f)) else v * t; val mid = h + w * k * 0.5f; val f = exp(-((now - since) / 1000.0).coerceAtLeast(0.0) / soft).toFloat()
        o[0] = x + cos(mid) * go + ex * f; o[1] = y + sin(mid) * go + ey * f; o[2] = wrap(h + w * k + eh * f); o[3] = if (t > 1.5f) v * exp(-(t - 1.5f) * 0.5f) else v }
    companion object { fun wrap(a: Float): Float { var x = a; while (x > PI) x -= 2f * PI.toFloat(); while (x < -PI) x += 2f * PI.toFloat(); return x } }
}

class SameBoats(private val post: Post, private val now: () -> Double) {
    companion object {
        /** the boss tells what is within this of anybody; whoever listens shows nothing of his own within it */ const val NEAR = 900f
        const val FLEET_MS = 200.0; const val OWN_MS = 125.0; const val GONE_MS = 2500.0; const val OWN_GONE_MS = 1500.0; const val BOSS = "fleet/boss"; private const val MOST = 80; /** the ids of the others' own boats in the traffic's lists */ const val FIRST = 993000
    }
    /** one vaporetto as the boss has it */ class Vap(val id: Int, val x: Float, val y: Float, val h: Float, val v: Float, val kind: Int, val state: Int, val cmd: Float, val late: Float, val line: String)
    private val fleet = HashMap<Int, Told>(); private val own = HashMap<Long, Told>(); private var asking = false; private var askT = 0.0; private var fleetT = 0.0; private var ownT = 0.0; private var saidOwn = false; private var bossHeard = 0.0; private var wasBoss = false; private var bossWas = 0
    private val stops = listOf(post.on("fleet") { m -> if (m.isCast && m.topic == "fleet" && m.who != post.me) hearFleet(m) }, post.on("own") { m -> if (m.isCast && m.topic == "own" && m.who != post.me) hearOwn(m) })
    fun close() { stops.forEach { it() }; if (boss) post.drop(BOSS) }

    // ---- the vaporetti
    /** this phone sails them for everybody */ val boss get() = post.owns(BOSS)
    /** another phone does, and is heard: only what it says is there */ val led: Boolean get() { val b = post.get(BOSS) ?: return false; return b.owner != post.me && now() - bossHeard < GONE_MS }
    /** once a frame. [able]: this phone has a timetable and is in the city; false gives them up. [alone]: nobody else in the room */
    fun lead(able: Boolean) {
        val t = now(); val b = post.get(BOSS); if (!post.ready) return
        if (boss) { if (!able) post.drop(BOSS) } else if (able && !asking && t > askT) {
            if (b == null) { asking = true; askT = t + 1500; post.claim(BOSS) { asking = false } }
            // it is his, and he says nothing (a page open over the game, a phone that sleeps): whoever asks first goes on in his place
            else { if (b.owner != bossWas) { bossWas = b.owner; bossHeard = t }; if (t - bossHeard > GONE_MS - 700) { asking = true; askT = t + 1500; post.set(BOSS, ByteArray(0), expect = b.rev, ttl = 2) { asking = false } } } }
        if (boss != wasBoss) { wasBoss = boss; if (boss) fleet.clear() }
        fleet.values.removeAll { t - it.heard > GONE_MS }
    }
    /** the boss, once a frame: everything on the water; [players]: x, y of everybody, himself too */
    fun tell(all: List<Vap>, players: List<FloatArray>) {
        val t = now(); if (!boss || t - fleetT < FLEET_MS) return; fleetT = t
        val l = all.filter { b -> players.any { abs(it[0] - b.x) < NEAR && abs(it[1] - b.y) < NEAR } }.take(MOST)
        for ((i, part) in l.chunked(70).ifEmpty { listOf(emptyList()) }.withIndex()) post.cast("fleet", Post.build { writeByte(1); writeDouble(t); writeByte(i); writeByte(part.size)
            for (b in part) { writeInt(b.id); writeFloat(b.x); writeFloat(b.y); writeShort((Told.wrap(b.h) / PI * 32000).toInt()); writeShort((b.v * 200).toInt().coerceIn(-32000, 32000)); writeByte(b.kind); writeByte(b.state); writeByte((b.cmd * 100).toInt().coerceIn(-100, 100)); writeShort(b.late.toInt().coerceIn(-30000, 30000)); writeUTF(b.line.take(6)) } })
    }
    private fun hearFleet(m: Mail) { val b = post.get(BOSS); if (b != null && b.owner != m.who) return; val t = now()
        try { DataInputStream(ByteArrayInputStream(m.data)).run { if (readUnsignedByte() < 1) return; val at = readDouble(); readUnsignedByte(); val n = readUnsignedByte(); bossHeard = t
            repeat(n) { val id = readInt(); val x = readFloat(); val y = readFloat(); val h = readShort() / 32000f * PI.toFloat(); val v = readShort() / 200f; val k = readUnsignedByte(); val st = readUnsignedByte(); val cmd = readByte() / 100f; val late = readShort().toFloat(); val line = readUTF()
                if (!x.isFinite() || !y.isFinite()) return@repeat; val q = fleet.getOrPut(id) { Told(id) }; q.put(x, y, h, v, at, t); q.kind = k; q.state = st; q.cmd = cmd; q.late = late; q.line = line } } } catch (e: Exception) { } }
    /** what the boss says is there (not for him): by number */ fun heard(): Collection<Told> = fleet.values

    // ---- what a phone has for itself
    /** the boats this phone alone knows of: their numbers, poses (x, y, heading, variant, speed, people...), half length and beam; [others]: where the other players are */
    fun tellOwn(ids: List<Int>, poses: List<FloatArray>, sizes: List<FloatArray>, others: List<FloatArray>) {
        val t = now(); if (t - ownT < OWN_MS) return
        val l = ids.indices.filter { i -> val p = poses[i]; others.any { abs(it[0] - p[0]) < NEAR && abs(it[1] - p[1]) < NEAR } }.take(14); if (l.isEmpty() && !saidOwn) return; ownT = t; saidOwn = l.isNotEmpty()
        var k = 0; do { var size = 12; val part = ArrayList<Int>(); while (k < l.size) { val b = 14 + poses[l[k]].size * 4; if (size + b > 2600) break; size += b; part.add(l[k]); k++ }
            post.cast("own", Post.build { writeByte(1); writeDouble(t); writeByte(if (k >= l.size) 1 else 0); writeByte(part.size); for (i in part) { writeInt(ids[i]); writeFloat(sizes[i][0]); writeFloat(sizes[i][1]); val p = poses[i]; writeByte(min(p.size, 250)); for (q in 0 until min(p.size, 250)) writeFloat(p[q]) } }) } while (k < l.size)
    }
    private fun hearOwn(m: Mail) { val t = now(); try { DataInputStream(ByteArrayInputStream(m.data)).run { if (readUnsignedByte() < 1) return; val at = readDouble(); val last = readUnsignedByte() == 1; val n = readUnsignedByte(); val seen = HashSet<Long>()
        repeat(n) { val id = readInt(); val hl = readFloat(); val bm = readFloat(); val p = FloatArray(readUnsignedByte()) { readFloat() }; if (p.size < 6 || p.any { !it.isFinite() }) return@repeat
            val key = m.who.toLong() shl 32 or (id.toLong() and 0xffffffffL); seen.add(key); val q = own.getOrPut(key) { Told(slot()) }; q.put(p[0], p[1], p[2], p[4], at, t); if (q.pose.size != p.size) q.pose = p else p.copyInto(q.pose); q.half = hl.coerceIn(1f, 40f); q.beam = bm.coerceIn(0.5f, 12f); q.owner = m.who; q.kind = id }
        // told, and all there was: what he doesn't name any more is not there any more
        if (last && n < 14) own.keys.removeAll { (it shr 32).toInt() == m.who && it !in seen && (own[it]?.stamp ?: 0.0) < at - 60 } } } catch (e: Exception) { } }
    private fun slot(): Int { val used = own.values.mapTo(HashSet()) { it.id }; var i = FIRST; while (i in used) i++; return i }
    private val o = FloatArray(4)
    /** the other phones' own boats as they are now, into the traffic's lists. [but]: an owner's boat not to be shown (your own driver's, whom you follow by other means) */
    fun ownBoats(but: (Int, Int) -> Boolean = { _, _ -> false }): List<Told> { val t = now(); own.values.removeAll { t - it.heard > OWN_GONE_MS }; val l = own.values.filter { !but(it.owner, it.kind) }; for (q in l) { q.at(t, o); q.pose[0] = o[0]; q.pose[1] = o[1]; q.pose[2] = o[2]; q.pose[4] = o[3] }; return l }
    fun forget(who: Int) { own.keys.removeAll { (it shr 32).toInt() == who } }
}
