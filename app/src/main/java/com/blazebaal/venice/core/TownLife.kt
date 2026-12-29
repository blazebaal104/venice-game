// Who of core/TownPlan is about right now, who they are this time, what they wear and what they do while they stand: from the hour, the season, the weather. Nobody is
// worked out who is not near. The same on every phone, but for the weather each of them has. Pure: render/Town draws them, audio/TownSound makes them heard.
package com.blazebaal.venice.core

import kotlin.math.*

class TownLife(val plan: TownPlan, /** the movements there are (tools/town/moves.py): name, seconds */ clips: List<Pair<String, Float>>) {
    /** somebody, for one round of theirs */
    class Who { var round = Long.MIN_VALUE; var here = false; var seed = 0; var man = false; /** 0..7 women, 8..15 men: which body */ var body = 0; /** 0 as in summer, 1 a jacket, 2 a coat */ var fit = 0; var scale = 1f; var up = 0; var low = 0; var hair = 0; var worn = 0; var tint = 0; var tint2 = 0
        /** how far the umbrella is up */ var umb = 0f; var brings = false; /** seconds of theirs left out: it began to rain, they got up */ var ahead = 0f; var wet = -1f; val pose = TownPlan.Pose(); var load = 0; /** how they go: SUF */ var way = 0; var act = -1; var was = -1; var actT = 0f; var actN = -1; var seen = false; var since = 0f }
    /** one to draw: where, the movements by number, how much of the second */
    class Shown { var x = 0f; var y = 0f; var z = 0f; var yaw = 0f; var a = 0; var fa = 0f; var b = 0; var fb = 0f; var w = 0f; var d = 0f; lateinit var who: Who; var holds = 0; var beat = 0; var up = false }
    private val index = clips.withIndex().associate { it.value.first to it.index }; private val secs = FloatArray(clips.size) { clips[it].second }
    private fun ix(n: String) = index[n] ?: index.getValue("idle"); private val loops = BooleanArray(clips.size)
    /** the plan's movements in each way of going: a man's, under an umbrella, with a tray, a trolley, a crate, a suitcase, a woman's */
    private val base = Array(7) { m -> IntArray(10) { val n = TownPlan.CLIPS[it]; index[n + SUF[m]] ?: ix(n) } }; private val stand = IntArray(7) { index["idle" + SUF[it]] ?: ix("idle") }
    private val does = arrayOf(arrayOf("look", "point", "photo", "look", "bored", "phone", "photo", "idle", "photo"), arrayOf("talk", "argue", "idle", "nod", "talk", "think", "shrug", "talk"), arrayOf("talk", "idle", "think", "nod", "talk", "look"), arrayOf("idle", "text", "phone", "bored", "text", "look", "think"),
        arrayOf("talk", "idle", "hold", "dismiss", "pick", "talk", "nod"), arrayOf("pick", "idle"), arrayOf("look", "think"), arrayOf("idle"), arrayOf("siteat", "siteat", "sit", "sitpoint", "sit2"), arrayOf("sitdrink", "sit2", "sitpoint", "sitdrink", "sit"), arrayOf("sit", "sit2", "sitpoint", "sit")).map { l -> l.map { ix(it) }.toIntArray() }.toTypedArray()
    private val drinks = ix("drink"); private val sitting = ix("sit"); val once = clips.map { it.first in ONCE }.toBooleanArray(); private val photo = ix("photo"); private val sitdrink = ix("sitdrink"); private val call = ix("phone"); private val text = ix("text"); private val sweep = ix("sweep")
    private val who = arrayOfNulls<Who>(plan.runs.size); private val whoP = arrayOfNulls<Who>(plan.posts.size)
    val shown = ArrayList<Shown>(); private val pool = ArrayList<Shown>(); private var near = IntArray(256); private var nearN = 0; private var nearP = IntArray(64); private var nearPN = 0; private var nextLook = 0.0; private var lx = 1e9f; private var ly = 1e9f
    // the world as it is
    var hour = 12f; var raining = false; var warmth = 12f; var foggy = false; /** of all there could be: weak phones show fewer */ var share = 1f
    /** for the ears: how many talk near by, sit at tables, sell, walk on a bridge; where, on average */ val heard = Array(4) { FloatArray(3) }

    fun density(kind: Int): Float { val c = CURVES[kind]; val h = ((hour % 24f) + 24f) % 24f; val i = h.toInt() % 24; val v = c[i] + (c[(i + 1) % 24] - c[i]) * (h - h.toInt()); val wt = if (raining) (if (kind == 1) 0.12f else if (kind == 0) 0.42f else 0.7f) else 1f; val cold = if (warmth < 3f) 0.75f else if (warmth < 8f) 0.9f else 1f; return v * wt * cold * (if (foggy) 0.7f else 1f) * share }
    /** 0 shops, 1 cafés, 2 the market: open? */
    fun open(kind: Int): Boolean = when (kind) { 0 -> hour in 9f..19.75f; 1 -> hour >= 7f || hour < 0.5f; else -> hour in 6.8f..13.6f }
    private fun hash(a: Int, b: Long): Int { var v = a * 374761393 + (b xor (b ushr 32)).toInt() * 668265263; v = (v xor (v ushr 13)) * 1274126177; return v xor (v ushr 16) }
    private fun u(seed: Int, k: Int) = ((hash(seed, k.toLong()) ushr 4) and 0xffff) / 65536f
    /** [other]: those of one group are never of the same body; [cases]: how many of them pull a suitcase */
    private fun dress(w: Who, seed: Int, man: Boolean, load: Int, kind: Int, group: Int = 0, other: Int = 0, cases: Float = 0f) { w.seed = seed; w.man = man; w.body = (if (man) 8 else 0) + (if (group != 0) ((u(group, 1) * 8f).toInt() + other) and 7 else (u(seed, 1) * 8f).toInt()); w.scale = (if (man) 0.94f else 0.93f) + 0.11f * u(seed, 2); val cold = warmth + (u(seed, 3) - 0.5f) * 5f
        w.fit = if (cold > 17.5f) 0 else if (u(seed, 4) < (if (cold < 8f) 0.52f else 0.25f)) 2 else 1; w.up = if (w.fit == 0) SUMMER[(u(seed, 5) * SUMMER.size).toInt()] else COATS[(u(seed, 5) * COATS.size).toInt()]; w.low = TROUSERS[(u(seed, 6) * TROUSERS.size).toInt()]; w.hair = if (u(seed, 7) < 0.55f) 0 else 1 + (u(seed, 8) * 4f).toInt()
        var g = 0; if (cold < 9f) { val q = u(seed, 9); if (q < 0.34f) g = g or CAP else if (q < 0.44f) g = g or HAT; if (u(seed, 10) < 0.5f) g = g or SCARF } else if (u(seed, 9) < 0.06f) g = g or HAT; if (load == TownPlan.L_BAG) g = g or BAG; if (load == TownPlan.L_NONE && kind == 0 && u(seed, 11) < 0.22f) g = g or PACK
        w.worn = g; w.tint = COATS[(u(seed, 12) * COATS.size).toInt()]; w.tint2 = BRIGHT[(u(seed, 13) * BRIGHT.size).toInt()]; w.brings = u(seed, 14) < 0.82f && load < TownPlan.L_TROLLEY; w.load = load
        if (load == TownPlan.L_TRAY) { w.fit = if (w.fit == 0) 0 else 1; w.up = 0x1c1d20; w.low = 0x141416; w.worn = 0 }; if (load == TownPlan.L_TROLLEY) { w.fit = min(1, w.fit); w.up = if (u(seed, 5) < 0.5f) 0x2f5b8c else 0xb8562a; w.worn = w.worn and CAP }
        w.way = if (load == TownPlan.L_TRAY) 2 else if (load == TownPlan.L_TROLLEY) (if (u(seed, 16) < 0.4f) 4 else 3) else if (load == TownPlan.L_NONE && u(seed, 17) < cases) 5 else if (man) 0 else 6; if (w.way == 5) w.brings = false }
    /** [now]: seconds, the same for everybody; [seen]: could the player see somebody there? [reach] metres, [most] people */
    fun update(now: Double, dt: Float, x: Float, y: Float, reach: Float, most: Int, seen: (Float, Float, Float) -> Boolean) {
        if (now >= nextLook || now < nextLook - 5 || hypot(x - lx, y - ly) > 12f) { nextLook = now + 0.7; lx = x; ly = y; nearN = 0; val r = reach + 16f
            for (q in plan.runs) if (x > q.minX - r && x < q.maxX + r && y > q.minY - r && y < q.maxY + r) { val t = plan.into(q, now); if (t < q.length || t > plan.period - 1.5f) { if (nearN == near.size) near = near.copyOf(nearN * 2); near[nearN++] = q.id } else who[q.id]?.here = false }
            nearPN = 0; for (i in plan.posts.indices) { val p = plan.posts[i]; if (hypot(p.x - x, p.y - y) < r) { if (nearPN == nearP.size) nearP = nearP.copyOf(nearPN * 2); nearP[nearPN++] = i } } }
        pool.addAll(shown); shown.clear(); for (h in heard) h.fill(0f)
        for (k in 0 until nearN) { val r = plan.runs[near[k]]; val t0 = plan.into(r, now); val w = who[r.id] ?: Who().also { who[r.id] = it }; val rd = plan.round(r, now)
            if (w.round != rd) { w.round = rd; val sd = hash(r.id * 7 + 3, rd); w.ahead = 0f; w.wet = -1f; w.act = -1; w.actN = -1; w.pose.beat = 0; val g = if (r.group != 0) hash(r.group, rd) else sd; val rank = (r.rank + ((g ushr 8) and 0xff) / 256f) % 1f; w.here = rank < density(r.hours) && !(raining && r.halts.isNotEmpty() && r.halts[0].what in HATES_RAIN) && !(r.hours != 0 && r.hours < 4 && r.halts.isNotEmpty() && !open(if (r.hours == 1) 1 else if (r.hours == 2) 2 else 0)); if (w.here) { dress(w, sd, r.man, r.load, r.hours, if (r.group != 0) g else 0, r.id, if (r.hours != 0) 0f else if (hypot((r.minX + r.maxX) / 2 - STATION_X, (r.minY + r.maxY) / 2 - STATION_Y) < 260f) 0.42f else 0.05f); w.umb = if (raining && w.brings) 1f else 0f } }
            if (!w.here) continue; var t = t0 + w.ahead; if (t >= r.length) { w.here = false; continue }; val p = w.pose
            if (!plan.pose(r, t, p)) continue
            // rain: whoever sits or stands about in it leaves, one after the other
            if (raining && p.halt >= 0 && r.halts[p.halt].what in HATES_RAIN) { if (w.wet < 0f) w.wet = 1.5f + 9f * u(w.seed, 20); w.wet -= dt; if (w.wet <= 0f) { val left = r.halts[p.halt].secs - 0.41f - p.since; if (left > 0f) { w.ahead += left; t += left; plan.pose(r, t, p) }; w.wet = 3f } }
            val up = if (raining && w.brings && !(p.halt >= 0 && r.halts[p.halt].sits)) 1f else 0f; w.umb += (up - w.umb).coerceIn(-dt / 0.8f, dt / 0.8f)
            val d = hypot(p.x - x, p.y - y); if (d > reach) { w.seen = false; continue }; val s = take(); s.who = w; s.x = p.x; s.y = p.y; s.z = p.z; s.yaw = p.yaw; s.d = d; s.beat = r.beats[p.beat * 4].toInt(); s.up = false; s.holds = 0
            val m = if (w.way in 2..5) w.way else if (w.umb > 0.5f) 1 else w.way; val hold = p.a == TownPlan.C_HOLD || p.a == TownPlan.C_SITS
            if (hold) { act(s, w, r.halts[p.halt].what, p.since, now, m, dt); if (p.w > 0.01f) { s.b = base[m][p.b]; s.fb = p.fb; s.w = p.w }; if (d < 45f) hear(if (r.halts[p.halt].sits) 1 else 0, p.x, p.y, d) }
            else { s.a = base[m][p.a]; s.fa = p.fa; if (p.w > 0.01f) { s.b = base[m][p.b]; s.fb = p.fb; s.w = p.w } else if (w.umb > 0.01f && w.umb < 0.99f && m !in 2..5) { s.a = base[w.way][p.a]; s.b = base[1][p.a]; s.fb = s.fa; s.w = w.umb } else s.w = 0f; if (d < 40f && p.z > 1.7f) hear(3, p.x, p.y, d) }
            if (w.umb > 0.4f && m !in 2..5) s.holds = s.holds or UMBRELLA; if (m == 2) s.holds = s.holds or TRAY; if (m == 3) s.holds = s.holds or TROLLEY; if (m == 4) s.holds = s.holds or CRATE; if (m == 5) s.holds = s.holds or CASE; shown.add(s) }
        for (k in 0 until nearPN) { val i = nearP[k]; val p = plan.posts[i]; val d = hypot(p.x - x, p.y - y); val w = whoP[i] ?: Who().also { whoP[i] = it }; val want = (if (p.what == TownPlan.SERVE || p.what == TownPlan.BUY) open(2) else if (p.hours == 4) p.rank < density(4) else if (p.what == TownPlan.LOOK || p.what == TownPlan.CHAT) !raining && p.rank < density(0) else open(1) && !raining && p.rank < density(1)); val day = floor(now / 1500.0).toLong()
            // they come and go while nobody is looking
            if (w.round == Long.MIN_VALUE || (want != w.here || w.round != day) && (d > reach * 0.95f || !seen(p.x, p.y, p.z))) { if (w.round != day) dress(w, hash(i * 13 + 5, day), p.man, 0, p.hours); w.round = day; w.here = want; if (p.what == TownPlan.SERVE) w.worn = w.worn and (CAP or SCARF) }
            if (!w.here || d > reach) continue; val s = take(); s.who = w; s.x = p.x; s.y = p.y; s.z = p.z; s.yaw = p.yaw; s.d = d; s.w = 0f; s.holds = 0; s.beat = TownPlan.HOLD; act(s, w, p.what, (now % 100000.0).toFloat(), now, 0, dt); if (d < 60f) hear(if (p.what == TownPlan.SERVE) 2 else 1, p.x, p.y, d); shown.add(s) }
        clock = now % 100000.0; stops?.update(dt, x, y, reach, boats, boatsN, seen) { w -> take().also { it.who = w; shown.add(it) } }
        if (shown.size > most) { shown.sortBy { it.d }; while (shown.size > most) pool.add(shown.removeAt(shown.size - 1)) } }
    /** somebody who is in no plan (core/TownStops) */
    fun newcomer(seed: Int): Who { val w = Who(); val sd = hash(seed, 77L); dress(w, sd, u(sd, 50) < 0.48f, if (u(sd, 51) < 0.2f) TownPlan.L_BAG else 0, 0); w.here = true; return w }
    fun gaits(m: Int) = base[m]
    // ---- aboard the traffic's boats: the same people, in their own colours, where the far figures were
    private val riders = HashMap<Int, Who>(); private var ridersAt = 0
    /** somebody aboard boat [id], the [k]th: [z] is where their feet are; the colours are the boat people's own (jobs/NpcPeople), so that nobody changes on the way */
    fun aboard(id: Int, k: Int, x: Float, y: Float, z: Float, yaw: Float, stands: Boolean, d: Float, own: IntArray?, now: Double, dt: Float) {
        val w = riders.getOrPut(id * 16 + k) { if (riders.size > 160) riders.clear(); newcomer(id * 16 + k).also { w -> w.worn = w.worn and (CAP or SCARF); w.umb = 0f; own?.let { c -> w.up = c[0]; w.low = c[1] } } }
        val s = take(); s.who = w; s.x = x; s.y = y; s.z = z; s.yaw = yaw; s.d = d; s.w = 0f; s.holds = 0; s.up = false; s.beat = TownPlan.HOLD
        if (stands) { s.a = stand[0]; s.fa = loop(s.a, w.seed) } else act(s, w, TownPlan.BENCH, (now % 100000.0).toFloat(), now, 0, dt); shown.add(s) }
    private val waiting = arrayOf("idle", "text", "phone", "bored", "look", "text", "think", "idle").map { ix(it) }.toIntArray(); private var clock = 0.0
    fun waits(s: Shown, k: Int, wet: Boolean) { val c = if (wet) stand[1] else waiting[k % waiting.size]; s.a = c; s.fa = loop(c, s.who.seed) }
    fun waits2(s: Shown, k: Int, w: Float) { val c = waiting[k % waiting.size]; s.b = c; s.fb = loop(c, s.who.seed); s.w = w * w * (3f - 2f * w) }
    private fun loop(c: Int, seed: Int): Float { val f = clock / secs[c] + u(seed, 33); return (f - floor(f)).toFloat() }
    /** the stops near by, once their boats are known */ var stops: TownStops? = null; var boats = FloatArray(0); var boatsN = 0
    private fun take() = if (pool.isEmpty()) Shown() else pool.removeAt(pool.size - 1)
    private fun hear(k: Int, x: Float, y: Float, d: Float) { val g = 1f / (1f + d * d / 90f); heard[k][0] += g; heard[k][1] += x * g; heard[k][2] += y * g }
    /** what they do while they stay: one thing after another, one flowing into the next */
    private fun act(s: Shown, w: Who, what: Int, since: Float, now: Double, m: Int, dt: Float) { val span = 7f + 6f * u(w.seed, 30); val n = ((since + 40f * u(w.seed, 31)) / span).toInt(); val evening = hour > 17.2f || hour < 1f; val glass = what == TownPlan.CHAT && evening && u(w.seed, 32) < 0.55f && !raining
        if (n != w.actN) { w.actN = n; val l = does[what.coerceIn(0, does.size - 1)]; var c = l[(u(w.seed, 40 + n % 512) * l.size).toInt().coerceAtMost(l.size - 1)]; if (glass && u(w.seed, 90 + n % 512) < 0.7f) c = drinks; if (what == TownPlan.SERVE && hour > 12.8f && u(w.seed, 140 + n % 512) < 0.5f) c = sweep; if (m in 1..5 && what !in TownPlan.SITS) c = stand[m]; w.was = w.act; w.act = c; w.actT = if (w.was < 0 || w.was == c) 1f else 0f }
        w.actT = min(1f, w.actT + dt / 0.55f); s.a = w.act; s.fa = phase(w.act, w.seed, now, since, span); s.w = 0f; if (w.actT < 1f) { s.b = w.was; s.fb = phase(w.was, w.seed, now, since, span, true); val e = w.actT; s.w = 1f - e * e * (3f - 2f * e) }
        if (glass || w.act == sitdrink) s.holds = s.holds or GLASS; if (m == 0 || m == 6) { if (w.act == photo || w.act == text) s.holds = s.holds or PHONE; if (w.act == call) s.holds = s.holds or CALL }; if (w.act == sweep) s.holds = s.holds or BROOM }
    private fun phase(c: Int, seed: Int, now: Double, since: Float, span: Float, old: Boolean = false): Float { if (once[c]) { val q = (since + 40f * u(seed, 31)) % span; return if (old) 1f else (q / secs[c]).coerceIn(0f, 1f) }; val f = now / secs[c] + u(seed, 33); return (f - floor(f)).toFloat() }

    companion object {
        const val CAP = 1; const val HAT = 2; const val SCARF = 4; const val PACK = 8; const val BAG = 16; /** held: */ const val UMBRELLA = 1; const val TRAY = 2; const val TROLLEY = 4; const val GLASS = 8; const val PHONE = 16; const val CASE = 32; const val CALL = 64; const val BROOM = 128; const val CRATE = 256
        const val STATION_X = -1330f; const val STATION_Y = 790f
        private val SUF = arrayOf("", "u", "t", "p", "c", "v", "f"); private val ONCE = setOf("wave", "point", "nod", "shrug", "dismiss", "pick"); private val HATES_RAIN = setOf(TownPlan.LOOK, TownPlan.CHAT, TownPlan.EAT, TownPlan.DRINK, TownPlan.BENCH)
        /** by the hour: everybody, who eats and drinks outside, the market, the shops, who carries goods */
        val CURVES = arrayOf(floatArrayOf(.10f, .05f, .03f, .02f, .02f, .05f, .12f, .28f, .50f, .62f, .75f, .92f, 1f, 1f, .92f, .88f, .90f, .95f, .92f, .82f, .68f, .52f, .36f, .20f), floatArrayOf(.10f, 0f, 0f, 0f, 0f, 0f, .02f, .15f, .35f, .45f, .55f, .75f, 1f, 1f, .85f, .60f, .60f, .75f, .95f, 1f, .95f, .75f, .50f, .28f), floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, .15f, .6f, .95f, 1f, 1f, .95f, .75f, .30f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
            floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, .2f, .6f, .85f, 1f, .9f, .8f, .8f, .9f, 1f, 1f, .9f, .5f, .1f, 0f, 0f, 0f), floatArrayOf(0f, 0f, 0f, 0f, .1f, .5f, .9f, 1f, 1f, 1f, .9f, .7f, .4f, .3f, .5f, .5f, .4f, .2f, .1f, 0f, 0f, 0f, 0f, 0f))
        val COATS = intArrayOf(0x1b1c1f, 0x22262e, 0x1f2a40, 0x2a3a52, 0x8a6f4a, 0x6f6a62, 0x4a4d50, 0x5a2028, 0x2f4034, 0x9a8f7c, 0xc9c0ac, 0x7d2f28, 0x3a2f28, 0x151517, 0xa8762e, 0x4f5f70); val SUMMER = intArrayOf(0xe8e4da, 0x9fb7cc, 0xc05a4a, 0x3a5f86, 0xe0c060, 0x5a8a6a, 0x2b2b2f, 0xd8a0a8, 0xf2f2f0, 0x7f9f4f)
        val TROUSERS = intArrayOf(0x2a3448, 0x35435c, 0x1c1d21, 0x4a4238, 0x26282c, 0x5a5348, 0x3c2f2a, 0x1f2937, 0x6a6458); val BRIGHT = intArrayOf(0x1d1e22, 0x1d2f55, 0x7a1f26, 0x1d1e22, 0x2f5a44, 0xc8a02c, 0x6a2f5a, 0x2a6f8a, 0x1d1e22, 0xb0b4b8)
    }
}
