// The trim tabs drawn (core/TrimTabs has the parts and where each one is): the strip, brackets and hoses in one piece, and for each side the plate on its hinge, the ram's
// body and its rod. For the boat you drive, the workshop, the boats you stop, and the other players' (TabNet: theirs come over the room's post).
package com.blazebaal.venice.render

import com.blazebaal.venice.core.*
import kotlin.math.*

class TabArt {
    private class Kit(val fit: TrimTabs.Fit) { val still = Mesh(TrimTabs.still(fit, 1f)); val plate = Mesh(TrimTabs.plateMesh(fit)); val rod = Mesh(TrimTabs.rodMesh(fit)); val barrel = Mesh(TrimTabs.barrelMesh())
        fun release() { still.release(); plate.release(); rod.release(); barrel.release() } }
    private val kits = HashMap<String, Kit?>(); private val m = FloatArray(16); private val a = FloatArray(16); private val o = FloatArray(16)
    /** the kit of hull [boat] with the hull's matrix [model] ([unit] metres in one of its units); [port], [star]: the travel, 0..1 */
    fun draw(p: Program, boat: String, model: FloatArray, unit: Float, port: Float, star: Float) {
        val k = kits.getOrPut(boat) { TrimTabs.of(boat)?.let { Kit(it) } } ?: return; val s = 1f / unit; val f = k.fit
        for (i in 0..11) a[i] = model[i] * s; for (i in 12..15) a[i] = model[i]
        p.mat4("uModel", a); k.still.draw()
        for (i in 0..1) { val side = if (i == 0) 1f else -1f; val t = if (i == 0) port else star
            TrimTabs.plate(f, side, t, m); p.mat4("uModel", Mat4.mul(a, m, o)); k.plate.draw(); TrimTabs.barrel(f, side, t, m); p.mat4("uModel", Mat4.mul(a, m, o)); k.barrel.draw(); TrimTabs.rod(f, side, t, m); p.mat4("uModel", Mat4.mul(a, m, o)); k.rod.draw() }
        p.mat4("uModel", model)
    }
    fun release() { kits.values.forEach { it?.release() }; kits.clear() }
    fun lost() { kits.clear() }
}

/** the tabs of the players in the room: who has them (kept on the shelf) and where they are (sent when they move, ten times a second at most); here each goes there as softly as on his own phone */
object TabNet {
    private class Of(var boat: String) { val want = floatArrayOf(TrimTabs.FLUSH, TrimTabs.FLUSH); val at = floatArrayOf(TrimTabs.FLUSH, 0f, TrimTabs.FLUSH, 0f) }
    private val who = HashMap<Int, Of>(); private var wired = false; private val told = ByteArray(2); private var sentNs = 0L; private var again = -1; private var lastNs = 0L
    /** GL thread, once a frame: [boat] the hull I drive and its rams, or null without tabs */
    fun frame(boat: String?, tab: FloatArray) {
        val ns = System.nanoTime(); val dt = ((ns - lastNs) / 1e9f).coerceIn(0f, 0.1f); lastNs = ns
        if (!wired) { wired = true; Others.on("tabs") { from, b -> if (b.size == 2) who[from]?.let { q -> for (i in 0..1) q.want[i] = (b[i].toInt() and 255) / 255f } }; Others.left { who.remove(it) } }
        Others.keep("tabkit", boat?.toByteArray())
        val a = ((tab[0].coerceIn(0f, 1f)) * 255f).roundToInt().toByte(); val b = (tab[2].coerceIn(0f, 1f) * 255f).roundToInt().toByte(); val now = ns
        if (boat != null && Others.together) { val moved = abs((a.toInt() and 255) - (told[0].toInt() and 255)) + abs((b.toInt() and 255) - (told[1].toInt() and 255)) >= 4 || Others.again != again
            // (said again now and then: it can be lost, and somebody may have just come)
            if (moved && now - sentNs > 100_000_000L || now - sentNs > 2_000_000_000L) { sentNs = now; again = Others.again; told[0] = a; told[1] = b; Others.cast("tabs", byteArrayOf(a, b)) } }
        val kits = Others.all("tabkit"); if (kits.isEmpty()) { who.clear(); return }
        who.keys.retainAll(kits.keys); for ((id, k) in kits) { val n = String(k); val q = who.getOrPut(id) { Of(n) }; q.boat = n; TrimTabs.ram(q.at, 0, q.want[0], dt); TrimTabs.ram(q.at, 2, q.want[1], dt) }
    }
    /** the rams of player [id] if the boat he is in, [boat], has them */ fun of(id: Int, boat: String): FloatArray? = who[id]?.takeIf { it.boat == boat }?.at
}
