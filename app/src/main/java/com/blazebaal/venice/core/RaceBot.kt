// A racer made of nothing but a link and a course: he joins, gets ready, holds his slot, goes when it is time and follows the course at his own pace. For the tests
// against the rooms' own code (tools/play/race/RaceLive.kt) and the filmed ones on the phone (SelfTest); the game itself never makes one.
package com.blazebaal.venice.core

import com.blazebaal.venice.core.net.NetSession
import kotlin.math.*

class RaceBot(val name: String, private val url: String, val key: String, val boat: String, /** m/s */ val pace: Float, private val top: Int = 210, private val room: String = "g-prova") {
    var cents = 5_000_000L; private val wallet = object : RaceLedger.Wallet { override fun cents() = cents; override fun take(c: Long): Boolean { if (cents < c) return false; cents -= c; return true }; override fun give(c: Long) { cents += c }; override fun fine(c: Long) { cents -= min(c, cents) } }
    val ledger = RaceLedger(null, wallet) { }; private val said = java.util.concurrent.ConcurrentLinkedQueue<String>(); var net = make(); private set; val client = RaceClient(key, ledger) { net.race(it) }
    var x = 0f; var y = 0f; var h = 0f; var v = 0f; private var s = 0f; private var side = 0f; private var greeted = ""; private var last = 0.0; private var on = ""; /** never gives full throttle before the start */ var lazy = false; private var gave = ""; /** stands still */ var still = false; /** leaves this gate out */ var skip = -1; var missed = 0; val results = ArrayList<RaceResult>()
    private fun make() = NetSession(url, name).also { it.onRace = { t -> said.add(t) }; it.start() }
    fun drop() { net.stop(); client.lost() }; fun again() { net = make() }
    val ready get() = client.ready
    fun place(px: Float, py: Float, ph: Float) { x = px; y = py; h = ph; v = 0f }
    /** as often as one likes; [dt] s */
    fun frame(dt: Float) {
        val link = "${System.identityHashCode(net)}/${net.links}"; if (net.online && greeted != link) { greeted = link; client.hello(room, "", name, boat, 1.7f, top) }; while (true) client.hear(said.poll() ?: break); client.passed.clear(); client.news.clear(); while (client.results.isNotEmpty()) results.add(client.results.removeFirst()); if (client.missed > 0) { client.missed = 0; missed++ }
        val r = client.race; val me = client.me; val q = r?.route; val now = net.serverNow()
        if (r != null && me != null && q != null && r.live && me.slot >= 0) {
            val g = q.grid[min(me.slot, q.grid.size - 1)]; val a = q.start
            if (on != r.id && r.showAt > 0.0) { on = r.id; place(g[0], g[1], g[2]); s = (g[0] - a[0]) * cos(a[2]) + (g[1] - a[1]) * sin(a[2]); side = -(g[0] - a[0]) * sin(a[2]) + (g[1] - a[1]) * cos(a[2]) }
            if (!lazy && gave != r.id && r.showAt > 0.0 && now > r.showAt + SoloReferee.SHOW_MS + 400) { gave = r.id; client.gas() }
            client.placeAt?.let { p -> client.placeAt = null; place(p[0], p[1], p[2]); val o = q.along(x, y, if (me.done == 0) 0f else Float.NaN, FloatArray(2)); s = if (me.done == 0) (x - a[0]) * cos(a[2]) + (y - a[1]) * sin(a[2]) else (if (q.loop) me.done / q.gates.size * q.lap else 0f) + o[0]; side = 0f }
            if (on == r.id && !still && me.racing && r.startAt > 0.0 && now > r.startAt) { v = min(pace, v + 9f * dt); s += v * dt; side *= exp(-dt * 0.35f); run(q, me) } else { v = 0f }
        } else v *= exp(-dt)
        net.state(x, y, 0f, h, 0f, 0f, v, 0.2f, if (v > 0f) 0.8f else 0f, 0)
    }
    private val o = FloatArray(3)
    private fun run(q: RaceRoute, me: Racer) {
        if (!q.loop && s > q.lap + 60f) { v = 0f; s = q.lap + 60f }; val a = q.start
        if (s < 0f) { x = a[0] + cos(a[2]) * s - sin(a[2]) * side; y = a[1] + sin(a[2]) * s + cos(a[2]) * side; h = a[2] }
        else if (!q.loop && s > q.lap) { val d = s - q.lap; q.point(q.lap, o); x = o[0] + cos(o[2]) * d - sin(o[2]) * side; y = o[1] + sin(o[2]) * d + cos(o[2]) * side; h = o[2] }
        else { q.point(s, o); val w = side.coerceIn(-6f, 6f); var out = 0f; if (skip >= 0 && me.done == skip) { val g = q.gate(skip); if (hypot(g[0] - o[0], g[1] - o[1]) < 60f) out = g[3] + 14f }; x = o[0] - sin(o[2]) * (w + out); y = o[1] + cos(o[2]) * (w + out); h = o[2] }
    }
}
