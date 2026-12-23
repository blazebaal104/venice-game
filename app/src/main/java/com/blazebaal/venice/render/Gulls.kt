// Gulls (yellow-legged gulls, the Venetian "cocai"): perched on the bricole and on the roof edges around you, taking
// off when you come close (or a vaporetto does), circling and gliding over the canals with the odd flap, landing on a
// free pole again. A tiny low-poly bird (body, head, yellow bill, grey wings with black tips) drawn instanced; the wing
// beat and the folding are done in the vertex shader. Calls are reported to the audio engine from where each bird is.
package com.blazebaal.venice.render

import android.opengl.GLES30.*
import com.blazebaal.venice.core.WorldMap
import com.blazebaal.venice.core.Z
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

class Gulls(private val world: WorldMap) {
    private class G(var x: Float, var y: Float, var z: Float, var h: Float) {
        var state = PERCH; var t = 0f; var vx = 0f; var vy = 0f; var vz = 0f
        var phase = 0f; var amp = 0f; var fold = 1f; var bank = 0f; var flapT = 0f; var flapOn = 0f
        var cx = 0f; var cy = 0f; var cz = 25f; var rad = 40f; var dir = 1f; var life = 40f
        var tx = 0f; var ty = 0f; var tz = 0f; var spot = 0L; var callT = 5f; var speed = 9f
        // the long call when perched: notes left, time to the next one, the head-throw pose
        var notes = 0; var noteT = 0f; var pose = 0f
        // canal flyers re-pick their heading along the water now and then
        var steerT = 0f; var want = 0f
        var follow = -1
        var feast = false               // circling over a shoal
        var floating = false            // resting on the water (out on the lagoon), bobbing
        var post = false                // on a bricola: it turns to watch you
    }
    /** swallows: a flock high up, fast and erratic, chasing insects round a centre that drifts */
    private class S(var x: Float, var y: Float, var z: Float) {
        var vx = 0f; var vy = 0f; var vz = 0f; var ox = 0f; var oy = 0f; var oz = 0f; var reT = 0f; var phase = 0f; var flap = 1f; var h = 0f; var bank = 0f
    }
    private val swallows = ArrayList<S>()
    private var flockX = 0f; private var flockY = 0f; private var flockZ = 50f; private var flockVX = 0f; private var flockVY = 0f
    private var flockLife = 0f; private var flockNext = 20f
    private var month = 0; private var monthT = 0f   // Calendar every frame, for the month, was waste
    private val birds = ArrayList<G>()
    /** fish near the surface: x, y, how wide the gulls circle there (null: none). They come one after the other and stay */
    var shoal: FloatArray? = null; private var shoalT = 0f
    private fun feast(dt: Float, camX: Float, camY: Float, active: Float) {
        val s = shoal ?: return; if (active < 0.3f || hypot(s[0] - camX, s[1] - camY) > 175f) return
        shoalT -= dt; if (shoalT > 0f || birds.size >= maxN) return
        shoalT = 0.7f; var n = 0; for (b in birds) if (b.feast) { n++; if (b.state == FLY) { b.cx += (s[0] - b.cx) * 0.2f; b.cy += (s[1] - b.cy) * 0.2f; if (rnd.nextFloat() < 0.10f) b.cz = rr(4f, 16f) } }
        if (n >= (if (com.blazebaal.venice.ui.Settings.simple) 4 else 8)) return
        // from the side away from you, already in the air
        val a = atan2(s[1] - camY, s[0] - camX) + rr(-0.7f, 0.7f); val g = G(s[0] + cos(a) * (s[2] + 40f), s[1] + sin(a) * (s[2] + 40f), rr(16f, 28f), a + PI.toFloat()); startFly(g, rr(50f, 110f))
        g.feast = true; g.cx = s[0]; g.cy = s[1]; g.rad = rr(0.35f, 1f) * s[2]; g.cz = rr(5f, 16f); g.fold = 0f; g.phase = rr(0f, 6f); g.callT = rr(1f, 8f); birds.add(g)
    }
    /** gull calls to play: x, y, strength */
    val calls = ArrayList<FloatArray>()
    private val taken = HashMap<Long, Float>()      // perch spots in use / recently left (key -> time free again)
    private var scanT = 0f; private var clock = 0f
    private val rnd = java.util.Random(11)
    private fun rr(a: Float, b: Float) = a + (b - a) * rnd.nextFloat()

    // ---- GPU
    private val vao: Int; private val vbo: Int; private val ibo: Int
    private val verts: Int
    private val maxN = 96
    private val inst = FloatArray(maxN * 8)
    private val buf = ByteBuffer.allocateDirect(maxN * 32).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private var count = 0

    init {
        // x forward, y left, z up (metres); w = part: 0 body, 1 inner wing, 2 outer wing, 3 bill
        val v = ArrayList<Float>()
        fun t(a: FloatArray, b: FloatArray, c: FloatArray, part: Float) { for (p in arrayOf(a, b, c)) { v.add(p[0]); v.add(p[1]); v.add(p[2]); v.add(part) } }
        fun p(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)
        val nose = p(0.27f, 0f, 0.05f); val tail = p(-0.30f, 0f, 0.01f)
        val top = p(0.02f, 0f, 0.085f); val bot = p(0.0f, 0f, -0.055f)
        val l = p(0.0f, 0.065f, 0.015f); val r = p(0.0f, -0.065f, 0.015f)
        // body: two four-sided pyramids
        t(nose, top, l, 0f); t(nose, r, top, 0f); t(nose, l, bot, 0f); t(nose, bot, r, 0f)
        t(tail, l, top, 0f); t(tail, top, r, 0f); t(tail, bot, l, 0f); t(tail, r, bot, 0f)
        // tail fan
        t(p(-0.20f, 0f, 0.02f), p(-0.36f, 0.075f, 0.005f), p(-0.36f, -0.075f, 0.005f), 0f)
        // bill (yellow)
        t(p(0.36f, 0f, 0.045f), p(0.27f, 0.014f, 0.055f), p(0.27f, -0.014f, 0.055f), 3f)
        t(p(0.36f, 0f, 0.045f), p(0.27f, -0.014f, 0.04f), p(0.27f, 0.014f, 0.04f), 3f)
        for (s in floatArrayOf(1f, -1f)) {
            // inner wing: shoulder to elbow (sweeps back a little)
            val rf = p(0.09f, 0.055f * s, 0.03f); val rb = p(-0.09f, 0.055f * s, 0.03f)
            val ef = p(0.07f, 0.36f * s, 0.035f); val eb = p(-0.10f, 0.36f * s, 0.03f)
            t(rf, ef, rb, 1f); t(rb, ef, eb, 1f)
            // outer wing (hand) to the pointed tip
            val tf = p(-0.02f, 0.60f * s, 0.03f); val tip = p(-0.16f, 0.71f * s, 0.02f)
            t(ef, tf, eb, 2f); t(eb, tf, tip, 2f)
        }
        verts = v.size / 4
        val ids = IntArray(3)
        glGenVertexArrays(1, ids, 0); vao = ids[0]
        glGenBuffers(2, ids, 1); vbo = ids[1]; ibo = ids[2]
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        val vb = ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(v.toFloatArray()); vb.position(0)
        glBufferData(GL_ARRAY_BUFFER, v.size * 4, vb, GL_STATIC_DRAW)
        glEnableVertexAttribArray(0); glVertexAttribPointer(0, 4, GL_FLOAT, false, 16, 0)
        glBindBuffer(GL_ARRAY_BUFFER, ibo)
        glBufferData(GL_ARRAY_BUFFER, maxN * 32, null, GL_DYNAMIC_DRAW)
        glEnableVertexAttribArray(2); glVertexAttribPointer(2, 4, GL_FLOAT, false, 32, 0); glVertexAttribDivisor(2, 1)
        glEnableVertexAttribArray(4); glVertexAttribPointer(4, 4, GL_FLOAT, false, 32, 16); glVertexAttribDivisor(4, 1)
        glBindVertexArray(0)
    }

    private fun key(x: Float, y: Float) = (floor(x * 2f).toLong() shl 32) xor (floor(y * 2f).toLong() and 0xffffffffL)
    private fun hash(x: Float, y: Float): Float {
        var h = (x * 7.31f).toInt() * 374761393 + (y * 3.17f).toInt() * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0xffff) / 65535f
    }
    private fun free(k: Long) = (taken[k] ?: -1f) < clock && birds.none { it.spot == k && it.state != FLY }

    private val posts = ArrayList<FloatArray>()
    /** perch spots near (x, y): bricole in the water and roof corners, a deterministic share of them */
    private fun spots(x: Float, y: Float, out: ArrayList<FloatArray>) {
        out.clear()
        world.posts(x, y, 110f, posts)
        // most of the bricole have one on top (type 1: it watches you)
        for (p in posts) if (hash(p[0], p[1]) < 0.8f) out.add(floatArrayOf(p[0], p[1], 2.35f, 1f))
        // the edge of the fondamenta along the canals, every so often
        var gy = floor((y - 110f) / 9f) * 9f
        while (gy < y + 110f) {
            var gx = floor((x - 110f) / 9f) * 9f
            while (gx < x + 110f) {
                if (hash(gx, gy) < 0.10f && world.solid(gx, gy) > 0.6f) {
                    for (d in 0 until 4) {
                        val ax = if (d == 0) 2.5f else if (d == 1) -2.5f else 0f; val ay = if (d == 2) 2.5f else if (d == 3) -2.5f else 0f
                        if (world.solid(gx + ax, gy + ay) < 0.2f) { out.add(floatArrayOf(gx + ax * 0.3f, gy + ay * 0.3f, Z.GROUND + 1.15f, 0f)); break }
                    }
                }
                gx += 9f
            }
            gy += 9f
        }
        // out on open water (the lagoon, the Bacino): a few resting on the water
        for (k in 0 until 10) {
            val a = hash(x * 0.01f + k, y * 0.01f) * 6.283f; val r = 30f + hash(k * 3.1f, x * 0.02f) * 90f
            val wx = floor((x + cos(a) * r) / 6f) * 6f; val wy = floor((y + sin(a) * r) / 6f) * 6f
            if (world.solid(wx, wy) < 0.02f && world.solid(wx + 12f, wy) < 0.02f && world.solid(wx - 12f, wy) < 0.02f && world.solid(wx, wy + 12f) < 0.02f && world.solid(wx, wy - 12f) < 0.02f)
                out.add(floatArrayOf(wx, wy, 0.05f, 2f))
        }
        val (tx, ty) = world.tileCoords(x, y)
        for (dy in -1..1) for (dx in -1..1) {
            val t = world.tile(tx + dx, ty + dy) ?: continue
            for (b in t.buildings) {
                if (b.ringSizes.isEmpty() || b.height < 6f) continue
                val bx = b.xy[0] + t.ox; val by = b.xy[1] + t.oy
                if (abs(bx - x) > 110f || abs(by - y) > 110f || hash(bx, by) > 0.11f) continue
                out.add(floatArrayOf(bx, by, Z.GROUND + b.height + 0.02f, 0f))
            }
        }
    }

    private val sp = ArrayList<FloatArray>()
    fun update(dt: Float, camX: Float, camY: Float, boatX: Float, boatY: Float, boatSpeed: Float, cityness: Float, windX: Float, windY: Float, boats: List<FloatArray>) {
        if (dt <= 0f) return
        clock += dt
        // gulls are out from first light through the day; at night they roost quietly (DayCycle: sun height)
        val e = if (com.blazebaal.venice.ui.Settings.dayNight == 1) 30f else DayCycle.sunElev
        val active = ((e + 7f) / 11f).coerceIn(0f, 1f)
        val dawn = if (e > -5f && e < 12f) 1f else 0f                       // the dawn racket: more calling
        feast(dt, camX, camY, active)
        // ---- populate: perched birds on the spots around, a few in the air (more over the city)
        scanT -= dt
        if (scanT <= 0f) {
            scanT = 2f
            birds.removeAll { hypot(it.x - camX, it.y - camY) > 190f }
            spots(camX, camY, sp)
            var perched = birds.count { it.state == PERCH }
            // "Semplice": about half the flock (the cap only stops new birds joining, none vanish)
            val perchedCap = if (com.blazebaal.venice.ui.Settings.simple) 18 else 40
            for (s in sp) {
                if (perched >= perchedCap || birds.size >= maxN - 30) break
                val k = key(s[0], s[1])
                if (!free(k) || hypot(s[0] - boatX, s[1] - boatY) < 25f) continue
                birds.add(G(s[0], s[1], s[2], hash(s[1], s[0]) * 6.283f).also { it.spot = k; it.callT = rr(20f, 90f); it.post = s[3] == 1f; it.floating = s[3] == 2f })
                perched++
            }
            val flying = birds.count { it.state != PERCH }
            // more of them about: over the city, and out over the lagoon too
            val want = ((6 + 8 * cityness + 4 * (1f - cityness)) * active * (if (com.blazebaal.venice.ui.Settings.simple) 0.5f else 1f)).toInt()
            if (flying < want && birds.size < maxN - 30) {
                val a = rr(0f, 6.283f); val d = rr(50f, 120f)
                val g = G(camX + cos(a) * d, camY + sin(a) * d, rr(16f, 36f), rr(0f, 6.283f))
                // what this one is doing: circling on the air, flying down a canal low over the water, wandering
                // across the roofs, or tailing a boat for scraps
                val r = rnd.nextFloat()
                when {
                    r < 0.32f -> startFly(g, rr(25f, 60f))
                    r < 0.62f -> { val w = nearestWater(g.x, g.y); g.x = w[0]; g.y = w[1]; g.z = rr(5f, 10f); startCanal(g) }
                    r < 0.88f -> startWander(g)
                    else -> { g.z = rr(7f, 12f); startFollow(g, boats) }
                }
                birds.add(g)
            }
        }
        lastBoats = boats
        // ---- behave
        for (g in birds) {
            g.t += dt
            when (g.state) {
                PERCH -> {
                    g.fold = 1f; g.amp = 0f
                    val near = hypot(g.x - boatX, g.y - boatY)
                    var scare = near < 13f || (near < 26f && boatSpeed > 8f)
                    if (!scare) for (b in boats) {
                        val bdx = b[0] - g.x; val bdy = b[1] - g.y
                        if (abs(bdx) < 14f && abs(bdy) < 14f && bdx * bdx + bdy * bdy < 196f) { scare = true; break }
                    }
                    if (scare || rnd.nextFloat() < dt / 240f * active) takeOff(g, boatX, boatY)
                    // the long call: throws its head back and laughs ("ha-ha-ha-haaa"), more of it at dawn, none at night
                    g.callT -= dt * active * (1f + 2f * dawn)
                    if (g.callT <= 0f && g.notes == 0) {
                        g.callT = rr(20f, 75f)
                        if (rnd.nextFloat() < 0.55f) { g.notes = 4 + rnd.nextInt(5); g.noteT = 0.45f } else calls.add(floatArrayOf(g.x, g.y, 0.6f))
                    }
                    if (g.notes > 0) {
                        g.pose = min(1f, g.pose + dt * 4f)
                        g.noteT -= dt
                        if (g.noteT <= 0f) { calls.add(floatArrayOf(g.x, g.y, if (g.notes == 1) 0.9f else 0.65f)); g.notes--; g.noteT = rr(0.22f, 0.34f) }
                        g.bank = g.pose * (0.85f + 0.15f * sin(g.t * 22f))
                    } else { g.pose = max(0f, g.pose - dt * 2.5f); g.bank = g.pose }
                    if (g.post && near < 70f && g.notes == 0) {
                        // on its bricola it turns to stare at you
                        val want = atan2(boatY - g.y, boatX - g.x); var dh = want - g.h
                        while (dh > PI) dh -= 2 * PI.toFloat(); while (dh < -PI) dh += 2 * PI.toFloat()
                        g.h += dh * min(1f, dt * 1.5f)
                    } else if (rnd.nextFloat() < dt / 6f && g.notes == 0) g.h += rr(-0.6f, 0.6f)          // looks round
                    if (g.floating) { g.z = 0.04f + 0.05f * sin(clock * 1.3f + g.x * 0.3f); g.bank = 0.04f * sin(clock * 0.9f + g.y) }
                }
                TAKEOFF -> {
                    g.fold = max(0f, g.fold - dt * 5f); g.amp = 1.0f
                    g.phase += dt * 2f * PI.toFloat() * 4.2f
                    val sp0 = min(9f, 3f + g.t * 4f)
                    g.vx = cos(g.h) * sp0; g.vy = sin(g.h) * sp0; g.vz = 2.6f
                    g.x += g.vx * dt; g.y += g.vy * dt; g.z += g.vz * dt
                    if (g.t > 2.4f) startFly(g, rr(25f, 70f))
                }
                else -> fly(g, dt, windX, windY)
            }
        }
        birds.removeAll { it.state == LEAVING && hypot(it.x - camX, it.y - camY) > 170f }
        // nightfall: the ones in the air go to roost
        if (active < 0.05f) for (g in birds) if (g.state == FLY || g.state == CANAL || g.state == WANDER || g.state == FOLLOW) { g.state = LEAVING; g.t = 0f }
        swallowsUpdate(dt, camX, camY, active)
        // ---- to the GPU
        var n = 0
        for (g in birds) {
            if (n >= maxN) break
            val o = n * 8
            inst[o] = g.x; inst[o + 1] = g.y; inst[o + 2] = g.z; inst[o + 3] = g.h
            inst[o + 4] = g.phase; inst[o + 5] = g.amp; inst[o + 6] = g.fold; inst[o + 7] = g.bank
            n++
        }
        for (w in swallows) {
            if (n >= maxN) break
            val o = n * 8
            inst[o] = w.x; inst[o + 1] = w.y; inst[o + 2] = w.z; inst[o + 3] = w.h
            inst[o + 4] = w.phase; inst[o + 5] = 1.1f * w.flap; inst[o + 6] = -1f - (1f - w.flap) * 0.6f; inst[o + 7] = w.bank
            n++
        }
        count = n
        if (n > 0) {
            buf.position(0); buf.put(inst, 0, n * 8); buf.position(0)
            glBindBuffer(GL_ARRAY_BUFFER, ibo)
            glBufferData(GL_ARRAY_BUFFER, maxN * 32, null, GL_DYNAMIC_DRAW)
            glBufferSubData(GL_ARRAY_BUFFER, 0, n * 32, buf)
        }
    }

    /** Swallows now and then (by day; most from spring to September, when they're here): a flock of 6-14 high
     *  over the roofs, each darting round the flock's drifting centre - quick wingbeats, short glides, sharp turns,
     *  their twitter now and then - until the flock moves on. */
    private fun swallowsUpdate(dt: Float, camX: Float, camY: Float, active: Float) {
        monthT -= dt
        if (monthT <= 0f) { monthT = 3600f; month = java.util.Calendar.getInstance().get(java.util.Calendar.MONTH) + 1 }
        val season = if (month in 4..9) 1f else 0.35f
        if (swallows.isEmpty()) {
            flockNext -= dt * active * season
            if (flockNext <= 0f && active > 0.5f) {
                flockNext = rr(60f, 180f)
                val a = rr(0f, 6.283f); val d = rr(40f, 110f)
                flockX = camX + cos(a) * d; flockY = camY + sin(a) * d; flockZ = rr(38f, 70f)
                val ma = rr(0f, 6.283f); flockVX = cos(ma) * rr(1f, 3f); flockVY = sin(ma) * rr(1f, 3f)
                flockLife = rr(45f, 100f)
                repeat(6 + rnd.nextInt(9)) { swallows.add(S(flockX + rr(-15f, 15f), flockY + rr(-15f, 15f), flockZ + rr(-6f, 6f)).also { it.reT = 0f; it.phase = rr(0f, 6f) }) }
            }
            return
        }
        flockLife -= dt
        // the flock drifts; when its time is up it moves off fast and is gone out of sight
        val leaving = flockLife <= 0f || active < 0.3f
        val fs = if (leaving) 4f else 1f
        flockX += flockVX * fs * dt; flockY += flockVY * fs * dt
        for (w in swallows) {
            w.reT -= dt
            if (w.reT <= 0f) { w.reT = rr(0.4f, 1.4f); w.ox = rr(-22f, 22f); w.oy = rr(-22f, 22f); w.oz = rr(-8f, 8f) }
            val tx = flockX + w.ox - w.x; val ty = flockY + w.oy - w.y; val tz = flockZ + w.oz - w.z
            val td = max(1f, sqrt(tx * tx + ty * ty + tz * tz))
            val spd = if (leaving) 18f else 13f
            // steer hard toward the moving target point: sharp, swerving turns
            w.vx += (tx / td * spd - w.vx) * min(1f, dt * 3f); w.vy += (ty / td * spd - w.vy) * min(1f, dt * 3f); w.vz += (tz / td * spd * 0.4f - w.vz) * min(1f, dt * 3f)
            val nh = atan2(w.vy, w.vx); var dh = nh - w.h
            while (dh > PI) dh -= 2 * PI.toFloat(); while (dh < -PI) dh += 2 * PI.toFloat()
            w.h += dh; w.bank += ((dh / max(dt, 1e-3f)) * 0.12f - w.bank) * min(1f, dt * 6f)
            w.bank = w.bank.coerceIn(-1.1f, 1.1f)
            w.x += w.vx * dt; w.y += w.vy * dt; w.z += w.vz * dt
            // bursts of quick wingbeats, then a short glide with the wings swept back
            w.flap = if (sin(clock * 1.7f + w.phase * 3f) > -0.3f) 1f else max(0.2f, w.flap - dt * 3f)
            w.phase += dt * 2f * PI.toFloat() * 11f * w.flap
            if (!leaving && rnd.nextFloat() < dt / 9f) calls.add(floatArrayOf(w.x, w.y, 0.7f, 1f))
        }
        if (leaving && swallows.all { hypot(it.x - camX, it.y - camY) > 260f }) swallows.clear()
    }

    private var lastBoats: List<FloatArray> = emptyList()
    private fun startCanal(g: G) {
        g.state = CANAL; g.t = 0f; g.life = rr(25f, 60f); g.cz = rr(5f, 11f); g.speed = rr(9f, 11.5f); g.flapT = rr(1f, 3f)
        g.want = waterHeading(g.x, g.y, g.h); g.h = g.want; g.steerT = 0.7f
    }
    private fun startWander(g: G) {
        g.state = WANDER; g.t = 0f; g.life = rr(40f, 90f); g.speed = rr(8f, 10f); g.flapT = rr(1f, 4f); pickWander(g)
    }
    private fun pickWander(g: G) {
        val a = g.h + rr(-1.4f, 1.4f); val d = rr(40f, 110f)
        g.tx = g.x + cos(a) * d; g.ty = g.y + sin(a) * d; g.tz = rr(18f, 42f)
    }
    private fun startFollow(g: G, boats: List<FloatArray>) {
        var bi = -1; var bd = 200f
        for ((i, b) in boats.withIndex()) { if (b[2] < 2f) continue; val d = hypot(b[0] - g.x, b[1] - g.y); if (d < bd) { bd = d; bi = i } }
        if (bi < 0) { startWander(g); return }
        g.state = FOLLOW; g.t = 0f; g.life = rr(30f, 80f); g.follow = boats[bi][7].toInt(); g.speed = 10f; g.rad = rr(0f, 6f); g.flapT = rr(1f, 3f)
    }
    private fun nearestWater(x: Float, y: Float): FloatArray {
        if (world.solid(x, y) < 0.5f) return floatArrayOf(x, y)
        for (r in 10..150 step 10) for (k in 0 until 12) { val a = k * 0.5236f; val px = x + cos(a) * r; val py = y + sin(a) * r; if (world.solid(px, py) < 0.5f) return floatArrayOf(px, py) }
        return floatArrayOf(x, y)
    }
    /** of the headings within +-70 degrees, the one with the longest run of open water ahead (a canal) */
    private fun waterHeading(x: Float, y: Float, h: Float): Float {
        var best = h; var bs = -1f
        for (k in -4..4) {
            val a = h + k * 0.3f
            var run = 0f
            var d = 6f
            while (d <= 90f) { if (world.solid(x + cos(a) * d, y + sin(a) * d) > 0.5f) break; run = d; d += 6f }
            val score = run - abs(k) * 4f
            if (score > bs) { bs = score; best = a }
        }
        if (bs < 10f) best = h + PI.toFloat() * 0.6f            // dead end: turn away
        return best
    }

    private fun takeOff(g: G, fromX: Float, fromY: Float) {
        g.state = TAKEOFF; g.t = 0f
        taken[g.spot] = clock + 45f
        // away from what scared it, into the wind a little
        g.h = atan2(g.y - fromY, g.x - fromX) + rr(-0.6f, 0.6f)
        if (rnd.nextFloat() < 0.75f) calls.add(floatArrayOf(g.x, g.y, 1f))
    }
    private fun startFly(g: G, life: Float) {
        g.state = FLY; g.t = 0f; g.life = life
        g.rad = rr(22f, 55f); g.dir = if (rnd.nextBoolean()) 1f else -1f
        // circle centred off to the side of where it's heading
        g.cx = g.x + cos(g.h + g.dir * 1.5708f) * g.rad; g.cy = g.y + sin(g.h + g.dir * 1.5708f) * g.rad
        g.cz = rr(14f, 34f); g.speed = rr(8f, 10.5f); g.flapT = rr(1f, 4f)
    }

    private fun fly(g: G, dt: Float, wx: Float, wy: Float) {
        g.fold = max(0f, g.fold - dt * 4f)
        // where to: round the circle (drifting downwind), to a perch, or away
        var tx: Float; var ty: Float; var tz: Float
        when {
            g.state == LAND -> { tx = g.tx; ty = g.ty; tz = g.tz + 0.15f }
            g.state == LEAVING -> { tx = g.x + cos(g.h) * 50f; ty = g.y + sin(g.h) * 50f; tz = g.cz + 10f }
            g.state == CANAL -> {
                // low along the canal: every so often look for the heading with the longest run of open water
                g.steerT -= dt
                if (g.steerT <= 0f) { g.steerT = 0.7f; g.want = waterHeading(g.x, g.y, g.h) }
                tx = g.x + cos(g.want) * 30f; ty = g.y + sin(g.want) * 30f; tz = g.cz
                if (g.t > g.life) { g.state = LEAVING; g.t = 0f; g.cz = rr(20f, 30f) }
            }
            g.state == WANDER -> {
                if (hypot(g.tx - g.x, g.ty - g.y) < 12f || g.t > 25f) { pickWander(g); g.t = 0f; g.life -= 25f }
                tx = g.tx; ty = g.ty; tz = g.tz
                if (g.life < 0f) { g.state = FLY; g.t = 0f; g.life = rr(10f, 30f); g.cx = g.x; g.cy = g.y; g.rad = rr(22f, 45f) }
            }
            g.state == FOLLOW -> {
                val b = lastBoats.firstOrNull { it.size > 7 && it[7].toInt() == g.follow }
                if (b == null || g.t > g.life) { g.state = LEAVING; g.t = 0f; tx = g.x; ty = g.y; tz = g.z }
                else {
                    // hanging in the air behind the stern, weaving a little
                    val bh = b[6]; val side = sin(g.t * 0.6f + g.rad) * 6f
                    tx = b[0] - cos(bh) * 14f - sin(bh) * side; ty = b[1] - sin(bh) * 14f + cos(bh) * side; tz = 9f + 2f * sin(g.t * 0.4f)
                    if (g.speed < b[2] + 2f) g.speed = min(13f, b[2] + 3f)
                }
            }
            else -> {
                g.cx += wx * 0.15f * dt; g.cy += wy * 0.15f * dt
                val a = atan2(g.y - g.cy, g.x - g.cx) + g.dir * 0.5f
                tx = g.cx + cos(a) * g.rad; ty = g.cy + sin(a) * g.rad; tz = g.cz
                if (g.t > g.life) {
                    // land on a free spot nearby, or carry on somewhere else
                    var best: FloatArray? = null; var bd = 90f
                    spots(g.x, g.y, sp)
                    for (s in sp) { val d = hypot(s[0] - g.x, s[1] - g.y); if (d < bd && d > 15f && free(key(s[0], s[1]))) { bd = d; best = s } }
                    if (best != null && rnd.nextFloat() < 0.7f) {
                        g.state = LAND; g.t = 0f; g.tx = best[0]; g.ty = best[1]; g.tz = best[2]; g.spot = key(best[0], best[1]); taken[g.spot] = clock + 1e6f
                    } else { g.state = LEAVING; g.t = 0f }
                }
            }
        }
        val dx = tx - g.x; val dy = ty - g.y; val dist = hypot(dx, dy)
        var spd = g.speed
        if (g.state == LAND) spd = (dist * 0.6f + 1.2f).coerceAtMost(g.speed)
        // turn towards it, banking into the turn
        val want = atan2(dy, dx)
        var dh = want - g.h
        while (dh > PI) dh -= 2f * PI.toFloat(); while (dh < -PI) dh += 2f * PI.toFloat()
        val turn = dh.coerceIn(-1.3f * dt, 1.3f * dt)
        g.h += turn
        g.bank += (-(turn / max(dt, 1e-3f)) * 0.45f - g.bank) * min(1f, dt * 3f)
        g.x += cos(g.h) * spd * dt; g.y += sin(g.h) * spd * dt
        g.z += ((tz - g.z) * 0.6f).coerceIn(-3f, 2.5f) * dt
        // gliding, a burst of flaps now and then (and always when climbing or landing)
        g.flapT -= dt
        if (g.flapT <= 0f) { g.flapOn = rr(0.8f, 1.8f); g.flapT = g.flapOn + rr(2.5f, 7f) }
        if (g.flapOn > 0f) g.flapOn -= dt
        val flapping = g.flapOn > 0f || (tz - g.z) > 2f || (g.state == LAND && dist < 8f)
        g.amp += ((if (flapping) 0.9f else 0.08f) - g.amp) * min(1f, dt * 4f)
        g.phase += dt * 2f * PI.toFloat() * (if (flapping) 3.4f else 0.6f)
        if (g.phase > 1000f) g.phase -= 1000f
        if (g.state != LAND && g.state != LEAVING) { g.callT -= dt; if (g.callT <= 0f) { g.callT = rr(6f, 22f); calls.add(floatArrayOf(g.x, g.y, 0.8f)) } }
        if (g.state == CANAL || g.state == FOLLOW) g.z = max(g.z, 3.5f)
        if (g.state == LAND && dist < 0.5f && abs(g.z - g.tz) < 0.6f) {
            g.x = g.tx; g.y = g.ty; g.z = g.tz; g.state = PERCH; g.t = 0f; g.amp = 0f; g.bank = 0f; g.callT = rr(3f, 30f)
            taken[g.spot] = clock
        }
    }

    fun draw() {
        if (count == 0) return
        glBindVertexArray(vao)
        glDrawArraysInstanced(GL_TRIANGLES, 0, verts, count); com.blazebaal.venice.Bench.draws++
        glBindVertexArray(0)
    }

    companion object { const val PERCH = 0; const val TAKEOFF = 1; const val FLY = 2; const val LAND = 3; const val LEAVING = 4
        const val CANAL = 5; const val WANDER = 6; const val FOLLOW = 7 }
}
