// One player's link to a multiplayer room (tools/play/worker.js): connects and reconnects, keeps a clock in step with
// the server, sends this player's boat 30 times a second (and, when this phone is the host, the NPC boats 10 times a
// second), and keeps what the others send in interpolation buffers. The others are drawn only a little in the past
// (renderTime) and dead-reckoned forward from their last samples to there, so a friend is where he is now, not where
// he was 200 ms ago. Its own thread; the render thread calls state() / npcs() / remote() / sample().
package com.blazebaal.venice.core.net

import kotlin.math.*

class NetSession(private val url: String, @Volatile var name: String) {
    companion object {
        const val SEND_HZ = 30; const val NPC_HZ = 10
        /** how far in the past the others are drawn (ms) to begin with; then it follows the measured jitter (renderTime) */
        const val INTERP_MS = 55.0
        /** a link that has heard nothing for this long is dead (the phone slept, the network changed): drop it and dial
         *  again at once, instead of waiting minutes for the system to notice */
        const val SILENT_MS = 4000L
        /** bumped by the app when it comes back to the foreground: every session reconnects straight away */
        @Volatile var wakeups = 0
    }

    @Volatile var status = "offline"; private set
    @Volatile var myId = -1; private set
    @Volatile var hostId = -1; private set
    val isHost get() = myId >= 0 && myId == hostId
    val online get() = myId >= 0 && ws?.open == true
    @Volatile var names: Map<Int, String> = emptyMap(); private set
    /** the players' characters (core/Look codes), by id, for those who made one */
    @Volatile var looks: Map<Int, String> = emptyMap(); private set
    /** round trip to the server (ms), and server clock = local clock + offset */
    @Volatile var rttMs = 0.0; private set
    @Volatile private var offsetMs = 0.0
    private var offsetN = 0
    private var minRtt = 0.0

    /** who of the others is inside a building, and which: no boat, no name, nothing to bump into, only a mark on the map */
    @Volatile var indoors: Map<Int, Protocol.Indoors> = emptyMap(); private set
    /** the building this player is inside of, null: out on the water. Said again after every new connection */
    @Volatile var inside: Protocol.Indoors? = null

    @Volatile private var ws: WsClient? = null
    @Volatile private var running = false
    private val myState = FloatArray(Protocol.STATE_F)
    @Volatile private var myStateSet = false
    private var myStamp = 0.0
    @Volatile private var npcOut: Pair<List<Int>, List<FloatArray>>? = null

    val players = Interp(Protocol.STATE_F).apply { extrapolate = true }
    val npcs = Interp(0).apply { angleAt = 2; speedAt = 4; extrapolate = true; staleMs = 3000.0; smooth = false }   // dead-reckoned like the players, held through a hiccup
    /** the NPC boats travel on their own connection and room ("<room>-n"): one host's big NPC messages never queue in
     *  front of the players' small ones on a phone link (that was a cause of the others' hiccups) */
    private val npcUrl = url.replaceFirst(Regex("/room/([^/]+)/ws$"), "/room/$1-n/ws")
    @Volatile private var npcWs: WsClient? = null
    /** how late the others' positions arrive (ms, mean and spread), and how far in the past they are drawn */
    @Volatile private var lagMean = 80.0; @Volatile private var lagDev = 20.0
    private var delayMs = INTERP_MS

    fun start() {
        if (running) return
        running = true
        Thread({ npcLoop() }, "net-npc").apply { isDaemon = true; start() }
        Thread({ loop() }, "net-session").apply { isDaemon = true; start() }
    }
    fun stop() { running = false; ws?.close(); ws = null; npcWs?.close(); npcWs = null; myId = -1; indoors = emptyMap(); status = "offline" }

    /** the NPC channel: the host sends its NPC boats, the others receive them; reconnects like the main one */
    private fun npcLoop() {
        var backoff = 1000L
        while (running) {
            try {
                val c = WsClient(npcUrl, ::onNpcMessage) { }
                c.connect(); npcWs = c
                c.send(Protocol.hello(name)); backoff = 1000L
                var next = 0L; var nextPing = 0L
                val wake0 = wakeups
                while (running && c.open) {
                    val now = System.nanoTime()
                    if (isHost && now >= next) {
                        next = if (now - next > 200_000_000L) now + 1_000_000_000L / NPC_HZ else next + 1_000_000_000L / NPC_HZ
                        npcOut?.let { (ids, ps) -> c.send(Protocol.npcs(ids, ps, npcStamp)) }
                    }
                    if (now >= nextPing) { nextPing = now + 1_500_000_000L; c.send(Protocol.ping(now / 1e6)) }
                    // silence ends it for the host too: its socket could die open and it sent the NPCs into the
                    // void for ever while everyone else saw an empty lagoon (the pongs prove the channel)
                    if (wakeups != wake0 || now - c.lastRx > SILENT_MS * 2_000_000L) break
                    Thread.sleep(5)
                }
            } catch (e: InterruptedException) { break } catch (_: Exception) { }
            npcWs?.close(); npcWs = null
            if (!running) break
            try { Thread.sleep(backoff) } catch (_: InterruptedException) { break }
            backoff = min(backoff * 2, 5_000L)
        }
    }
    private fun onNpcMessage(b: ByteArray) {
        val m = Protocol.read(b)
        if (m is Protocol.Msg.Npcs && !isHost) { for (i in m.ids.indices) npcs.push(m.ids[i], m.serverMs, m.poses[i]); npcs.keepOnly(m.ids.toSet(), m.serverMs, 3000.0) }
    }

    /** the server's clock now (ms) */
    fun serverNow(): Double = System.nanoTime() / 1e6 + offsetMs

    /** this player's boat, from the render thread every frame */
    fun state(x: Float, y: Float, z: Float, heading: Float, pitch: Float, roll: Float, speed: Float, trim: Float, throttle: Float, flags: Int) {
        synchronized(myState) {
            myState[0] = x; myState[1] = y; myState[2] = z; myState[3] = heading; myState[4] = pitch; myState[5] = roll
            myState[6] = speed; myState[7] = trim; myState[8] = throttle; myState[9] = flags.toFloat()
            myStamp = serverNow()                       // when the boat was here, on the room's clock
        }
        myStateSet = true
    }

    /** the host's NPC boats (ids and NpcBoats poses), from the render thread */
    fun npcsOut(ids: List<Int>, poses: List<FloatArray>) { npcOut = ArrayList(ids) to poses.map { it.copyOf() }; npcStamp = serverNow() }
    @Volatile private var npcStamp = 0.0

    private fun loop() {
        var backoff = 1000L
        while (running) {
            try {
                status = "connecting"
                val c = WsClient(url, ::onMessage) { why -> status = "offline: $why"; myId = -1 }
                c.connect()
                ws = c
                c.send(Protocol.hello(name))
                backoff = 1000L
                var nextState = 0L; var nextNpc = 0L; var nextPing = 0L; var sentName = name; var said: Protocol.Indoors? = null
                val wake0 = wakeups
                while (running && c.open) {
                    // dead link (pongs come every 1.5 s) or back from the background: dial again now
                    if (wakeups != wake0 || System.nanoTime() - c.lastRx > SILENT_MS * 1_000_000L) { status = "offline: riconnessione"; break }
                    val now = System.nanoTime()
                    if (now >= nextPing) { nextPing = now + (if (offsetN < 8) 250_000_000L else 1_500_000_000L); c.send(Protocol.ping(now / 1e6)) }
                    // in or out of a building: told once, and no boat is sent from in there. Coming out, the first boat sent is a new one
                    val at = inside
                    if (myId >= 0 && at !== said) { c.send(if (at != null) Protocol.inside(at.kind, at.x, at.y, at.name) else Protocol.inside(0, 0f, 0f, "")); said = at; if (at == null) myStateSet = false }
                    if (myId >= 0 && at == null && myStateSet && now >= nextState) {
                        // on a steady beat (not "66 ms after whenever the last one went": that drifted with the sleeps)
                        nextState = if (now - nextState > 200_000_000L) now + 1_000_000_000L / SEND_HZ else nextState + 1_000_000_000L / SEND_HZ
                        var st = 0.0
                        val s = synchronized(myState) { st = myStamp; myState.copyOf() }
                        c.send(Protocol.state(s, st))
                    }
                    if (name != sentName) { sentName = name; c.send(Protocol.name(name)) }
                    Thread.sleep(3)
                }
            } catch (e: InterruptedException) { break } catch (e: Exception) { status = "offline: ${e.message}" }
            myId = -1; ws?.close(); ws = null
            if (!running) break
            // wait before the next try, but wake at once if the app comes back (it was the 30 s cap plus a dead socket
            // that took minutes to notice: coming back to the game took ~5 minutes)
            val w0 = wakeups; val until = System.nanoTime() + backoff * 1_000_000L
            try { while (System.nanoTime() < until && wakeups == w0 && running) Thread.sleep(50) } catch (_: InterruptedException) { break }
            backoff = if (wakeups != w0) 250L else min(backoff * 2, 5_000L)
        }
    }

    private fun onMessage(b: ByteArray) {
        when (val m = Protocol.read(b)) {
            is Protocol.Msg.Welcome -> { myId = m.id; hostId = m.host; status = "online"; players.clear(); npcs.clear(); indoors = emptyMap(); adjustClock(m.serverMs, 0.0) }
            is Protocol.Msg.Pong -> {
                val now = System.nanoTime() / 1e6
                val rtt = now - m.clientMs
                rttMs = if (rttMs == 0.0) rtt else rttMs * 0.8 + rtt * 0.2
                // only the quick round trips set the clock (a slow one's half-way guess is off by its delay, and every
                // shift of the clock makes the other boats speed up or slow down for a moment)
                minRtt = if (minRtt <= 0.0) rtt else min(minRtt * 1.002 + 0.05, rtt)
                if (rtt <= minRtt * 1.25 + 4.0 || offsetN < 3) adjustClock(m.serverMs + rtt / 2, now)
            }
            is Protocol.Msg.Snap -> {
                // each boat at the time it was there (its own stamp), not when the room happened to send it on
                val sn = serverNow()
                for (i in m.ids.indices) if (m.ids[i] != myId && m.ids[i] !in indoors) {
                    players.push(m.ids[i], m.stamps[i], m.states[i], sn)
                    // how late it got here: the drawing delay follows this (mean + 3 x spread + one send interval)
                    val lag = sn - m.stamps[i]
                    if (lag > -500.0 && lag < 3000.0) { lagMean += (lag - lagMean) * 0.05; lagDev += (abs(lag - lagMean) - lagDev) * 0.05 }
                }
                players.keepOnly(emptySet(), m.serverMs)
            }
            // a new host: keep the boats on screen (the new host adopts them, same ids; clearing here made the
            // whole traffic vanish for everyone on every host change, public lagoon included)
            is Protocol.Msg.Host -> { hostId = m.id }
            is Protocol.Msg.Left -> { players.remove(m.id); if (m.id in indoors) indoors = indoors - m.id }
            // whoever went in has no boat from this moment, and whoever comes out starts a new one at the door
            is Protocol.Msg.Inside -> { val now = m.who - myId; for (id in now.keys + indoors.keys) if ((id in now) != (id in indoors)) players.remove(id); indoors = now }
            is Protocol.Msg.Names -> {
                looks = m.names.filterValues { Protocol.LOOK_SEP in it }.mapValues { it.value.substringAfter(Protocol.LOOK_SEP) }
                names = m.names.mapValues { it.value.substringBefore(Protocol.LOOK_SEP) }
            }
            Protocol.Msg.Full -> { status = "room full"; ws?.close() }
            else -> {}   // NPCS come on their own channel (npcLoop)
        }
    }

    /** server time `serverMs` happened at local `localMs` (0 = now): smooth the offset, the first few samples count more */
    private fun adjustClock(serverMs: Double, localMs: Double) {
        val local = if (localMs == 0.0) System.nanoTime() / 1e6 else localMs
        val off = serverMs - local
        offsetN++
        offsetMs = if (offsetN <= 1) off else offsetMs + (off - offsetMs) * (if (offsetN < 6) 0.5 else 0.05)
    }

    /** where the NPCs are to be drawn now (the players carry their own per-peer delay inside Interp and are
     *  sampled at serverNow: a friend on a slow phone is drawn a little further in the past than a smooth one,
     *  instead of everyone sharing one delay that is too small for him and he teleports) */
    fun renderTime(): Double {
        // Drawn close to now and dead-reckoned forward to here (Interp extrapolates with velocity, turn rate and
        // acceleration), instead of the old lagMean + 3*dev + one send interval behind a snapshot on either side:
        // that stacked the uplink, the room's tick and the downlink into ~190 ms of visible delay on a good link,
        // so a friend who had already passed you still looked in front of you. Now the delay is a fraction of the
        // measured lag (good link ~25-50 ms, a jittery one more, capped), and prediction covers the rest; the
        // correction smoothing in Interp keeps a wrong guess from snapping. Moved slowly so the others never
        // visibly speed up or slow down when it changes.
        val target = (lagMean * 0.35 + lagDev * 1.2).coerceIn(25.0, 85.0)
        delayMs += (target - delayMs) * (if (target > delayMs) 0.05 else 0.01)
        return serverNow() - delayMs
    }
}

/** Snapshot interpolation: per entity id, the last few timed samples; sample(t) blends the two around t (angles at
 *  index 2 or 3, see angleAt, the short way round), holds the newest a little past it, then drops stale ones. */
class Interp(private val fixedLen: Int) {
    private class E {
        val t = DoubleArray(8); val v = arrayOfNulls<FloatArray>(8); var n = 0; var head = 0; var lastSeen = 0.0
        // how this peer actually sends: stamp interval and arrival lag, mean and spread (players only)
        var intMean = 33.0; var intDev = 4.0; var lagMean = 60.0; var lagDev = 8.0; var statsN = 0
        /** how far in the past this peer is drawn (ms): follows his own send rhythm, see sample() */
        var delayMs = 55.0
        // where this entity was last drawn and how fast that drawing was moving, for correction smoothing
        var dx = 0f; var dy = 0f; var dh = 0f; var dvx = 0f; var dvy = 0f; var dYaw = 0f; var dAt = 0.0; var drawn = false
    }
    private val ents = HashMap<Int, E>()
    /** which float of a sample is a heading (blended the short way round) */
    var angleAt = 3
    /** carry the last sample on along its heading at its speed when nothing newer has come yet */
    var extrapolate = false
    /** which float is the speed (players 6, NPC poses 4) */
    var speedAt = 6
    /** gone after this much silence (NPCs held longer: vanishing mid-hiccup while the host still collides
     *  with them is a friend crashing into air) */
    var staleMs = 1000.0
    /** per-peer adaptive delay + Hermite + spring correction (the players; NPCs are slow and dense, raw
     *  truth at the shared renderTime reads better). With smooth on, sample(t) takes t = serverNow and each
     *  peer is drawn at t - his own delay; with it off, t is the exact time to draw. */
    var smooth = true

    @Synchronized fun push(id: Int, t: Double, v: FloatArray, arrival: Double = t) {
        val e = ents.getOrPut(id) { E() }
        if (e.n > 0 && t <= e.t[(e.head + 7) % 8]) return             // late or repeated
        if (e.n > 0) {
            val p = e.v[(e.head + 7) % 8]!!; val dtMs = t - e.t[(e.head + 7) % 8]
            if (extrapolate && v.size > 1) {
                // a jump no boat can make (a teleport, a respawn, a wreck reset): start over from here, never glide across
                if (hypot((v[0] - p[0]).toDouble(), (v[1] - p[1]).toDouble()) > 40.0 + 45.0 * dtMs / 1000.0) { e.n = 0; e.head = 0; e.drawn = false }
            }
            if (smooth && dtMs in 1.0..1000.0) {
                // this peer's rhythm: a Galaxy A17 at 15 fps sends every ~66 ms and in bursts when a frame
                // hitches, so his samples land irregularly however good the network is. The drawing delay has
                // to cover HIS interval plus the jitter, or we spend our life extrapolating past the newest
                // sample and snapping back when the next burst lands (the zigzag/teleport look).
                val a = if (e.statsN < 12) 0.25 else 0.08
                e.intDev += (abs(dtMs - e.intMean) - e.intDev) * a; e.intMean += (dtMs - e.intMean) * a
                val lag = arrival - t
                if (lag > -500.0 && lag < 3000.0) { e.lagDev += (abs(lag - e.lagMean) - e.lagDev) * a; e.lagMean += (lag - e.lagMean) * a }
                e.statsN++
            }
        }
        e.t[e.head] = t; e.v[e.head] = v; e.head = (e.head + 1) % 8; e.n = min(8, e.n + 1); e.lastSeen = t
    }
    @Synchronized fun remove(id: Int) { ents.remove(id) }
    @Synchronized fun clear() { ents.clear() }
    @Synchronized fun keepOnly(ids: Set<Int>, t: Double, retainMs: Double = 1500.0) { ents.keys.retainAll { it in ids || t - (ents[it]?.lastSeen ?: 0.0) < retainMs } }
    /** how far in the past a peer is currently drawn (ms), for tests and the settings readout */
    @Synchronized fun delayOf(id: Int): Double = ents[id]?.delayMs ?: 0.0

    private fun wrap(d: Float): Float { var x = d; while (x > PI) x -= (2 * PI).toFloat(); while (x < -PI) x += (2 * PI).toFloat(); return x }
    /** velocity of the segment ending at ring index i (from the sample before it), or speed-along-heading */
    private fun segVel(e: E, i: Int, out: FloatArray) {
        val v = e.v[i]!!
        // find i's position in age order to know whether a predecessor exists
        var age = -1; for (k in 0 until e.n) if ((e.head - 1 - k + 16) % 8 == i) { age = k; break }
        if (age in 0 until e.n - 1) {
            val pi = (i + 7) % 8; val pv = e.v[pi]!!
            val sdt = ((e.t[i] - e.t[pi]) / 1000.0).toFloat().coerceIn(0.02f, 0.5f)
            out[0] = (v[0] - pv[0]) / sdt; out[1] = (v[1] - pv[1]) / sdt
        } else if (v.size > speedAt) { out[0] = cos(v[angleAt]) * v[speedAt]; out[1] = sin(v[angleAt]) * v[speedAt] }
        else { out[0] = 0f; out[1] = 0f }
        val sp = hypot(out[0], out[1]); if (sp > 45f) { out[0] *= 45f / sp; out[1] *= 45f / sp }
    }

    /** every entity as it was at time t: out gets (id, values). With smooth on, t is serverNow and each
     *  peer is drawn at t minus his own adaptive delay. */
    @Synchronized fun sample(t: Double, out: MutableList<Pair<Int, FloatArray>>) {
        out.clear()
        val va = FloatArray(2); val vb = FloatArray(2)
        for ((id, e) in ents) {
            if (e.n == 0) continue
            var te = t
            if (smooth) {
                // cover his send interval + spread + arrival jitter, so a newer sample almost always exists
                // and we interpolate instead of guessing. A smooth 30 Hz peer stays ~45-60 ms back; a bursty
                // 15 fps peer goes 150-280 ms back and moves constantly instead of teleporting. The delay
                // itself slews (fast up, slow down) so changing it never visibly speeds him up or slows him.
                val target = (e.intMean + e.intDev * 1.2 + e.lagDev * 1.5 + 10.0).coerceIn(40.0, 300.0)
                val frameMs = if (e.dAt > 0.0) (t - e.dAt).coerceIn(0.0, 100.0) else 16.0
                e.delayMs += (target - e.delayMs).coerceIn(-frameMs * 0.03, frameMs * 0.35)
                te = t - e.delayMs
            }
            // newest sample at or before te, and the one after
            var a = -1; var b = -1
            for (k in 0 until e.n) {
                val i = (e.head - 1 - k + 16) % 8
                if (e.t[i] <= te) { a = i; b = if (k > 0) (e.head - k + 16) % 8 else -1; break }
            }
            val r: FloatArray = when {
                a < 0 -> e.v[(e.head - e.n + 16) % 8]!!.copyOf()                       // all newer than te: the oldest
                b < 0 -> {
                    // nothing newer yet (a hiccup longer than the delay): dead-reckon, but gently. Velocity is
                    // the weighted mean of the last segments (one bursty segment is mostly noise), the guess
                    // decays instead of sailing on at full speed, and it stops growing at 150 ms for players.
                    val age = te - e.t[a]
                    if (age > staleMs) continue
                    val v = e.v[a]!!.copyOf()
                    if (extrapolate && v.size > speedAt && e.n > 1) {
                        var vx = 0f; var vy = 0f; var wsum = 0f; var yaw = 0f
                        var w = 0.55f
                        for (k in 0 until min(3, e.n - 1)) {
                            val i = (e.head - 1 - k + 16) % 8; val pi = (i + 7) % 8; val pv = e.v[pi]!!
                            val sdt = ((e.t[i] - e.t[pi]) / 1000.0).toFloat().coerceIn(0.02f, 0.5f)
                            vx += (e.v[i]!![0] - pv[0]) / sdt * w; vy += (e.v[i]!![1] - pv[1]) / sdt * w
                            yaw += (wrap(e.v[i]!![angleAt] - pv[angleAt]) / sdt).coerceIn(-1.0f, 1.0f) * w
                            wsum += w; w *= 0.55f
                        }
                        vx /= wsum; vy /= wsum; yaw = (yaw / wsum).coerceIn(-0.9f, 0.9f)
                        val sp = hypot(vx, vy); if (sp > 45f) { vx *= 45f / sp; vy *= 45f / sp }
                        val cap = if (smooth) 150.0 else 300.0
                        val dt = (min(age, cap) / 1000.0).toFloat()
                        // decayed travel: full speed now, easing off, so a late sample finds us close, not past him
                        val tau = 0.35f; val travel = tau * (1f - exp(-dt / tau))
                        val turn = yaw * travel; val ct = cos(turn * 0.5f); val st = sin(turn * 0.5f)
                        v[0] += (vx * ct - vy * st) * travel; v[1] += (vx * st + vy * ct) * travel
                        v[angleAt] += yaw * dt * exp(-dt / tau)
                        v[speedAt] = v[speedAt] * exp(-dt / tau)
                        if (speedAt == 6) { val settle = exp(-dt * 3f); v[4] *= settle; v[5] *= settle }
                    } else if (extrapolate && v.size > speedAt) {
                        val dt = (min(age, 300.0) / 1000.0).toFloat()
                        v[0] += cos(v[angleAt]) * v[speedAt] * dt; v[1] += sin(v[angleAt]) * v[speedAt] * dt
                    }
                    v
                }
                else -> {
                    val sa = e.v[a]!!; val sb = e.v[b]!!
                    val span = max(e.t[b] - e.t[a], 1e-3)
                    val f = ((te - e.t[a]) / span).toFloat().coerceIn(0f, 1f)
                    if (sa.size != sb.size) sb.copyOf() else {
                        val r = FloatArray(sa.size) { k ->
                            if (k == angleAt) sa[k] + wrap(sb[k] - sa[k]) * f else sa[k] + (sb[k] - sa[k]) * f
                        }
                        if (smooth && sa.size > 6) {
                            // Hermite on x/y with the endpoint velocities: linear blending changes velocity in
                            // one frame at every sample boundary, which at a bursty 15 fps reads as zigzag.
                            // Tangents are clamped near the segment's own speed so a noisy segment can't loop.
                            segVel(e, a, va); segVel(e, b, vb)
                            val h = (span / 1000.0).toFloat()
                            val segSp = hypot(sb[0] - sa[0], sb[1] - sa[1]) / max(h, 0.02f)
                            val cap = segSp * 1.6f + 2f
                            for (arr in arrayOf(va, vb)) { val s = hypot(arr[0], arr[1]); if (s > cap) { arr[0] *= cap / s; arr[1] *= cap / s } }
                            val f2 = f * f; val f3 = f2 * f
                            val h00 = 2 * f3 - 3 * f2 + 1; val h10 = f3 - 2 * f2 + f; val h01 = -2 * f3 + 3 * f2; val h11 = f3 - f2
                            r[0] = h00 * sa[0] + h10 * h * va[0] + h01 * sb[0] + h11 * h * vb[0]
                            r[1] = h00 * sa[1] + h10 * h * va[1] + h01 * sb[1] + h11 * h * vb[1]
                            // heading: smoothstep the turn instead of a constant-rate swing with hard ends
                            r[angleAt] = sa[angleAt] + wrap(sb[angleAt] - sa[angleAt]) * (f * f * (3f - 2f * f))
                        }
                        r
                    }
                }
            }
            // Correction spring (players only): whatever error is left (he turned, hit something, a burst landed
            // late) is taken up by a critically damped spring on the drawn position AND heading, with the
            // drawn velocity capped at what a boat can do. No overshoot, no one-frame lateral jump, no heading
            // flip: the drawn boat can only ever move like a boat. A true teleport still lands at once.
            if (smooth && extrapolate && r.size > 6) {
                val frameDt = ((t - e.dAt) / 1000.0).toFloat()
                if (!e.drawn || frameDt <= 0f || frameDt > 0.25f || hypot(r[0] - e.dx, r[1] - e.dy) > 25f) {
                    e.dx = r[0]; e.dy = r[1]; e.dh = r[3]
                    e.dvx = cos(r[3]) * r[6]; e.dvy = sin(r[3]) * r[6]; e.dYaw = 0f
                } else {
                    val omega = 15f
                    var left = frameDt
                    while (left > 0f) {
                        val h = min(left, 1f / 120f); left -= h
                        val ax = omega * omega * (r[0] - e.dx) - 2f * omega * (e.dvx - cos(r[3]) * r[6])
                        val ay = omega * omega * (r[1] - e.dy) - 2f * omega * (e.dvy - sin(r[3]) * r[6])
                        e.dvx += ax * h; e.dvy += ay * h
                        val dsp = hypot(e.dvx, e.dvy); val cap = max(abs(r[6]) * 1.35f, abs(r[6]) + 6f).coerceAtMost(46f)
                        if (dsp > cap) { e.dvx *= cap / dsp; e.dvy *= cap / dsp }
                        e.dx += e.dvx * h; e.dy += e.dvy * h
                        val dh = wrap(r[3] - e.dh)
                        e.dYaw += (omega * omega * dh - 2f * omega * e.dYaw) * h
                        e.dYaw = e.dYaw.coerceIn(-1.2f, 1.2f)          // a hull cannot yaw faster than this
                        e.dh += e.dYaw * h
                    }
                    r[0] = e.dx; r[1] = e.dy; r[3] = e.dh
                    // collision/wake read speed from the drawn motion, not the raw sample, so the shove and
                    // the wake stay attached to the hull you see
                    r[6] = (e.dvx * cos(e.dh) + e.dvy * sin(e.dh)).coerceIn(-8f, 45f)
                }
                e.dAt = t; e.drawn = true
            }
            out.add(id to r)
        }
    }
}
/** what the settings page shows about the multiplayer link */
object Online {
    @Volatile var status = "Spento"
    /** the room you play in: laguna-N (public), p-<code> (private), "" offline */
    @Volatile var room = ""
    /** how many are in the room with you (names known to the room), for the menus */
    @Volatile var players = 0
    val isPrivate get() = room.startsWith("p-")
    fun label() = when { room.isEmpty() -> "Offline"; isPrivate -> "Stanza " + room.removePrefix("p-").uppercase(); else -> "Laguna pubblica " + room.removePrefix("laguna-") }
}
