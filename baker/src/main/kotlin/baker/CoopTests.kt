package baker

import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.core.net.MateBody
import java.io.File
import kotlin.math.*

/** two officers in one launch: how whoever rides walks, sits and holds his laser, what the other is told of it, and that no eye ever looks into a body */
fun coopTests(assets: String, world: WorldMap, check: (String, () -> String) -> Unit) {
    for (f in listOf("jobs/people.bin", "jobs/walk.bin", "jobs/scene.bin", "jobs/police_mocap.bin", "jobs/police/fight.bin")) File(assets, f).takeIf { it.isFile }?.inputStream()?.use { Mocap.load(it) }
    fun mesh(f: String) = File(assets, "boats/police/$f.mesh").inputStream().use { FleetBake.readMesh(it) }
    val deck by lazy { Decks(mesh("launch_1") + mesh("interior_0"), STRIDE, Aboard::head) }

    check("co-op: on foot everywhere aboard: every place is reached from every other, the cabin and back out, and nobody climbs the rail") {
        val l = Spot.values().filter { it != Spot.FEET }; var most = 0f
        for (a in l) for (b in l) { if (a === b) continue; val w = DeckWalk(deck, a.x, a.y); require(w.on) { "nowhere to stand at $a" }; require(hypot(w.x - a.x, w.y - a.y) < 0.25f) { "$a stands ${hypot(w.x - a.x, w.y - a.y)} m off" }; w.over(b.x, b.y); var t = 0f; while (w.going && t < 20f) { w.step(1f / 30f, 0f, 0f, 0f, emptyList()); t += 1f / 30f; require(w.z < 0.75f) { "$a to $b: climbs to ${w.z}" } }
            require(w.on && hypot(w.x - b.x, w.y - b.y) < 0.35f) { "$a to $b: ends at ${w.x} ${w.y} on ${w.on}" }; most = max(most, t) }
        "${l.size} places, the longest way %.1f s".format(most) }
    check("co-op: looking round doesn't move him, the stick does, all the way round, and he never leaves the deck") {
        val w = DeckWalk(deck, Spot.LEAN_L.x, Spot.LEAN_L.y); val x = w.x; val y = w.y; for (i in 0..600) w.step(1f / 30f, 0f, 0f, i * 0.05f, emptyList()); require(hypot(w.x - x, w.y - y) < 0.01f) { "he walked ${hypot(w.x - x, w.y - y)} m by looking" }
        val r = java.util.Random(4); var went = 0f; var in0 = 0; for (i in 0..40000) { val a = (i / 90) * 1.7f + r.nextFloat() * 0.2f; val x0 = w.x; val y0 = w.y; w.step(1f / 30f, 1f, 0f, a, emptyList()); went += hypot(w.x - x0, w.y - y0); if (Aboard.inCabin(w.x, w.y)) in0++; require(deck.stands(w.x, w.y) && w.z in 0.2f..0.75f) { "off the deck at ${w.x} ${w.y} ${w.z}" } }
        require(in0 > 200) { "he never found the cabin" }; "%.0f m walked, %d%% of it inside".format(went, in0 * 100 / 40000) }

    class Doll(n: String) { val skins = ArrayList<BodyRig.Companion.Skin>(); val rig = File(assets, "characters/$n.chr").inputStream().use { BodyRig.read(it, skins) }; val body = BodyPose(rig); val name = n
        val worn = skins.filter { it.kind in listOf(2, 7, 8, 9, 10, 11) }; val h = 1f
        /** eye and neck's foot in the act's frame */ fun spot(px: Float, py: Float, pz: Float) = floatArrayOf(body.x + h * (-py * cos(body.yaw) - px * sin(body.yaw)), body.y + h * (-py * sin(body.yaw) + px * cos(body.yaw)), body.z + h * pz)
        fun eye() = spot(body.eye[0], body.eye[1], body.eye[2]); fun nape() = neck(rig.head); fun neck(j: Int = rig.neck.firstOrNull() ?: rig.head): FloatArray { val s = body.skin; val o = j * 12; val p = FloatArray(3) { rig.rest[j * 3 + it] }; val q = FloatArray(3) { s[o + it * 4] * p[0] + s[o + it * 4 + 1] * p[1] + s[o + it * 4 + 2] * p[2] + s[o + it * 4 + 3] }; return spot(q[0], q[1], q[2]) }
        /** how much of the picture is the inside of the clothes: per mille of it. [cam] looks to [yaw], [down] */
        fun open(cam: FloatArray, yaw: Float, down: Float): Float { val W = 96; val H = 44; val z = FloatArray(W * H) { 9e9f }; val back = BooleanArray(W * H); val ty = tan(Math.toRadians(41.0)).toFloat(); val tx = ty * 2.16f
            val fx = cos(yaw) * cos(down); val fy = sin(yaw) * cos(down); val fz = -sin(down); val rx = sin(yaw); val ry = -cos(yaw); val ux = -ry * -fz * 1f; val u0 = cos(yaw) * sin(down); val u1 = sin(yaw) * sin(down); val u2 = cos(down)
            for (s in worn) { val v = s.verts; val P = FloatArray(s.nVerts * 3); val N = FloatArray(s.nVerts * 3); val sk = body.skin
                for (i in 0 until s.nVerts) { val o = i * 32; val x = v.getFloat(o); val y = v.getFloat(o + 4); val w = v.getFloat(o + 8); val a = v.get(o + 12) / 127f; val b = v.get(o + 13) / 127f; val c = v.get(o + 14) / 127f; var qx = 0f; var qy = 0f; var qz = 0f; var na = 0f; var nb = 0f; var nc = 0f
                    for (k in 0..3) { val g = (v.get(o + 28 + k).toInt() and 255) / 255f; if (g == 0f) continue; val m = (v.get(o + 24 + k).toInt() and 255) * 12; qx += g * (sk[m] * x + sk[m + 1] * y + sk[m + 2] * w + sk[m + 3]); qy += g * (sk[m + 4] * x + sk[m + 5] * y + sk[m + 6] * w + sk[m + 7]); qz += g * (sk[m + 8] * x + sk[m + 9] * y + sk[m + 10] * w + sk[m + 11]); na += g * (sk[m] * a + sk[m + 1] * b + sk[m + 2] * c); nb += g * (sk[m + 4] * a + sk[m + 5] * b + sk[m + 6] * c); nc += g * (sk[m + 8] * a + sk[m + 9] * b + sk[m + 10] * c) }
                    val p = spot(qx, qy, qz); for (k in 0..2) P[i * 3 + k] = p[k] - cam[k]; N[i * 3] = -nb * cos(body.yaw) - na * sin(body.yaw); N[i * 3 + 1] = -nb * sin(body.yaw) + na * cos(body.yaw); N[i * 3 + 2] = nc }
                val sx = FloatArray(3); val sy = FloatArray(3); val sz = FloatArray(3); var t = 0
                while (t + 2 < s.idx.size) { var ok = true; var f = 0f; for (k in 0..2) { val i = s.idx[t + k] * 3; val d = P[i] * fx + P[i + 1] * fy + P[i + 2] * fz; if (d < 0.1f) { ok = false; break }; sz[k] = d; sx[k] = ((P[i] * rx + P[i + 1] * ry) / d / tx * 0.5f + 0.5f) * W; sy[k] = (0.5f - (P[i] * u0 + P[i + 1] * u1 + P[i + 2] * u2) / d / ty * 0.5f) * H; f += N[i] * P[i] + N[i + 1] * P[i + 1] + N[i + 2] * P[i + 2] }; t += 3; if (!ok) continue
                    val x0 = max(0, floor(min(sx[0], min(sx[1], sx[2]))).toInt()); val x1 = min(W - 1, ceil(max(sx[0], max(sx[1], sx[2]))).toInt()); val y0 = max(0, floor(min(sy[0], min(sy[1], sy[2]))).toInt()); val y1 = min(H - 1, ceil(max(sy[0], max(sy[1], sy[2]))).toInt()); val ar = (sx[1] - sx[0]) * (sy[2] - sy[0]) - (sx[2] - sx[0]) * (sy[1] - sy[0]); if (abs(ar) < 1e-6f) continue
                    for (yy in y0..y1) for (xx in x0..x1) { val px = xx + 0.5f; val py = yy + 0.5f; val a = ((sx[1] - px) * (sy[2] - py) - (sx[2] - px) * (sy[1] - py)) / ar; val b = ((sx[2] - px) * (sy[0] - py) - (sx[0] - px) * (sy[2] - py)) / ar; val c = 1f - a - b; if (a < 0f || b < 0f || c < 0f) continue; val d = a * sz[0] + b * sz[1] + c * sz[2]; if (d < z[yy * W + xx]) { z[yy * W + xx] = d; back[yy * W + xx] = s.kind != 2 && f > 0f && d < 0.6f || s.kind == 2 && d < 0.135f } } } }
            return back.count { it } * 1000f / (W * H) } }
    check("co-op: through one's own eyes nobody is hollow: standing, leaning, sitting and at the wheel, looking everywhere, up and down") {
        val o = ArrayList<String>(); var top = 0f; var before = 0f; var n = 0
        for (who in listOf("mhp_bruce", "mhp_ada", "rb_m01", "rb_f01").filter { File(assets, "characters/$it.chr").isFile }) for (pose in 0..4) { val d = Doll(who); val f = Fighter(1)
            for (yi in 0 until 12) { val look = Pilot.wrap(yi * PI.toFloat() / 6f); for (down in floatArrayOf(-0.6f, 0.2f, 0.7f, 1.0f)) { for (i in 0 until 40) { val dt = 1f / 30f; when (pose) { 0 -> f.roam(dt, -1.9f, 0f, 0.36f, look, look, down, false); 3 -> f.roam(dt, 0.1f, 0.06f, 0.36f, look, look, down, false); 4 -> f.roam(dt, 0.1f, 0.06f, 0.36f, look + 0.6f, look, down, false); 1 -> f.deck(dt, -1.9f, 0.6f, 0.36f, look, false, false, Fighter.LEAN * max(0f, cos(look)), false); else -> f.sits(dt, 0.55f, 0.44f, 0.86f, 0.36f, look, down) }; d.body.update(f.act, dt, d.h) }
                val e = d.eye(); before = max(before, d.open(e, look, down)); val k = d.neck(); NeckView.clear(e, k, d.nape(), look, down); val b = d.open(e, look, down); n++; top = max(top, b); if (b > 4f) o.add("$who pose $pose look %.1f down %.1f: %.0f".format(look, down, b)) } } }
        require(o.isEmpty()) { "${o.size} of $n views into the collar: ${o.take(12)}" }; "$n views, at most %.1f per mille (it was %.0f)".format(top, before) }
    check("co-op: nobody's head goes through the cabin's ceiling, however tall, standing or walking in and out") {
        var low = 9f; var worst = ""; for (who in listOf("mhp_bruce", "mhp_ada", "mhp_victor").filter { File(assets, "characters/$it.chr").isFile }) for (tall in floatArrayOf(0.94f, 1f, 1.08f)) { val d = Doll(who); val f = Fighter(1); val w = DeckWalk(deck, -1.9f, 0.3f); w.over(Spot.CABIN.x, Spot.CABIN.y); var t = 0f; while (t < 14f) { val dt = 1f / 30f; t += dt; if (t > 8f && !w.going && !Aboard.inCabin(w.x, w.y).not() && t < 8.1f) w.over(-1.6f, 0.33f); w.step(dt, 0f, 0f, 0f, emptyList()); f.roam(dt, w.x, w.y, w.z, w.yaw, w.yaw, 0.1f, false); d.body.update(f.act, dt, tall)
                val b = d.body; val e = b.eye; val x = b.x + tall * (-e[1] * cos(b.yaw) - e[0] * sin(b.yaw)); val y = b.y + tall * (-e[1] * sin(b.yaw) + e[0] * cos(b.yaw)); val z = b.z + tall * e[2]; if (t < 1f) continue; val free = Aboard.roof(x, y) - z; if (free < low) { low = free; worst = "$who x$tall at %.2f %.2f, %.1f s".format(x, y, t) } } }
        require(low > 0.06f) { "the eyes come to %.2f m of it: $worst".format(low) }; "the eyes stay %.2f m under it".format(low) }
    check("co-op: how an officer holds himself arrives as it was sent, and rubbish doesn't") {
        val m = MateBody(Spot.BENCH_R, -2.95f, -0.56f, 0.86f, 0.1f, -2.4f, 0.7f, MateBody.TALK or MateBody.HELMET); val r = MateBody.read(m.pack())!!; require(r.like(m)) { "changed on the way" }; require(MateBody.read(MateBody(null, 0f, 0f, 0f, 0f, 7f, 0f, 0).pack())!!.let { it.spot == null && abs(it.look - (7f - 2 * PI.toFloat())) < 0.01f }); require(MateBody.read(ByteArray(3)) == null && MateBody.read(ByteArray(15) { 60 }) == null); "${MateBody.SIZE} bytes, ten times a second" }
    check("co-op: the laser in his hand: raised, the boat in the ring, its speed; a wall or another boat in between and it begins again") {
        val L = HandLaser; L.reset(); L.toggle(); val dt = 1f / 30f; var t = 0f; var got = 0f; fun l(off: Float, seen: Boolean = true) = listOf(HandLaser.Seen(3, off, 60f, 42f, seen), HandLaser.Seen(4, 0.5f, 30f, 9f, true))
        while (t < 1.2f) { t += dt; L.update(dt, l(0.02f)) }; require(L.id == 3 && L.hold in 0.2f..0.9f) { "id ${L.id} hold ${L.hold}" }; for (i in 0..20) L.update(dt, l(0.02f, false)); require(L.id == -1) { "it holds a boat behind a wall" }
        t = 0f; while (t < 3f && got == 0f) { t += dt; if (L.update(dt, l(0.02f))) got = L.kmh }; require(got == 42f) { "read $got" }; require(t in 1.2f..1.6f) { "after $t s" }; L.close(); for (i in 0..30) L.update(dt, l(0.02f)); require(L.up == 0f && L.id == -1); L.reset(); "read after %.1f s".format(t) }
    check("co-op: three in handcuffs from two officers of one launch sit in three places; the next has none of theirs") {
        val rd = Raid.caught(world, 5, 77, "barchino", "", 0f, 0f, 0f, listOf("", "", ""), 4f, 4f, emptyList()); val m = rd.men.toList(); require(m.size == 3) { "${m.size} men" }
        for ((i, q) in m.withIndex()) { q.does = Raid.Does.HANDS; rd.take(q, if (i % 2 == 0) 11 else 12, false, 1f, true, ArrayList(), setOf(11, 12)); q.does = Raid.Does.CUFFED }; val b = m.map { it.bench }; require(m.all { it.does == Raid.Does.CUFFED } && b.toSet() == setOf(0, 1, 2)) { "seats $b" }; "seats $b" }
}
