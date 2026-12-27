// What the sound engine has to know of the place and of the boats, worked out for it a few times a second: which motor you are on and
// what has been done to it, how far the walls of the canal are, whether there is a vault over you, and which motor each boat near has.
// Reads the game, changes nothing in it.
package com.blazebaal.venice.render

import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import kotlin.math.*

class Ears(private val world: WorldMap) {
    private val sky = Skyline(world); private var at = 0f; private var side = 1f; private var hurt = 0f
    /** the covered passages the map has only as houses: Rio de le Burchielle at Piazzale Roma, the dock of Santa Marta. x, y, half its length */
    private val vaults = arrayOf(floatArrayOf(-1757f, 267.3f, 10f), floatArrayOf(-1815f, 322f, 9f))

    /** your boat: [service] the job's vessel (null: none), [taxi] on a taxi shift, else your own */
    fun mine(service: String?, taxi: Boolean, police: Boolean, topMs: Float, hits: Int) {
        Audio.motorTop = topMs; hurt = (hits / 5f).coerceIn(0f, 1f)
        if (service != null) { set(when { police || PoliceFleet.isPolice(service) -> Motors.POLICE; "ambulanza" in service -> Motors.AMBULANCE; "trasporti" in service || "topo" in service || "barge" in service -> Motors.BARGE; "taxi" in service -> Motors.TAXI; else -> Motors.TAXI }, police); return }
        if (police) { set(Motors.POLICE, true); return }; if (taxi) { set(Motors.TAXI, false); return }
        if (!WorkshopCatalog.loaded) { set(Motors.MID, false); return }
        val m = BoatGarage.activeModel(); val mods = BoatGarage.modsOf(m.id); val (e, n) = WorkshopCatalog.engineOf(m, mods)
        set(Motors.of(e.hp, e.inboard), n > 1, mods.engineWear / 100f, (mods.level("ecu") * 0.17f + mods.level("exhaust") * 0.5f + (if (e.id == "mer_450r" || e.id.startsWith("mer_pro")) 0.15f else 0f)))
    }
    private fun set(k: Int, twin: Boolean, worn: Float = 0f, tuned: Float = 0f) { Audio.motor = k; Audio.motorTwin = twin; Audio.worn = max(worn * 0.8f, hurt * 0.75f).coerceIn(0f, 1f); Audio.tuned = tuned.coerceIn(0f, 1f) }

    /** the walls on either side of a boat that points along [h], the vault over her */
    fun place(dt: Float, x: Float, y: Float, h: Float) {
        at -= dt; if (at > 0f) return; at = 0.06f; side = -side
        val dx = -sin(h) * side; val dy = cos(h) * side; var d = 1.5f; while (d < 46f) { if (world.solid(x + dx * d, y + dy * d) > 0.5f) break; d += if (d < 12f) 0.75f else 1.5f }
        if (side > 0f) Audio.wallL = d else Audio.wallR = d
        if (side > 0f) { var v = 0f; for (k in -1..1) if (over(x + cos(h) * 2.2f * k, y + sin(h) * 2.2f * k)) v += 1f / 3f; Audio.vault = v }
    }
    private fun over(x: Float, y: Float): Boolean { for (q in vaults) if (hypot(x - q[0], y - q[1]) < q[2]) return true; return sky.covered(x, y) }

    private val made = ArrayList<FloatArray>(); private val pool = HashMap<Int, FloatArray>(); private var tick = 0
    /** the ACTV's boats ([actv], as render/LiveBoats lists them) and all the others that have a motor and are near enough to be heard */
    fun boats(actv: List<FloatArray>, poses: List<FloatArray>, ids: List<Int>, variants: List<BoatCatalog.Variant>?, remotes: List<Pair<Int, FloatArray>>, gone: Set<Int>, hull: (Int) -> String, officer: (Int) -> Boolean): List<FloatArray> {
        made.clear(); tick++
        fun put(id: Int, x: Float, y: Float, v: Float, h: Float, motor: Int, top: Float, lever: Float) {
            if (motor < 0 || hypot(x - Audio.lx, y - Audio.ly) > 170f) return
            val e = pool.getOrPut(id) { FloatArray(11) }; e[0] = x; e[1] = y; e[2] = v; e[3] = 9f; e[4] = 0f; e[5] = max(0.12f, max(0.12f + 0.88f * (abs(v) / top).coerceIn(0f, 1f), abs(lever) * 0.6f)); e[6] = h; e[7] = id.toFloat(); e[8] = lever; e[9] = motor.toFloat(); e[10] = tick.toFloat(); made.add(e)
        }
        if (variants != null) for (i in poses.indices) { val p = poses[i]; if (p.size < 5) continue; val v = variants.getOrNull(p[3].toInt()) ?: continue; val id = ids[i]; if (id >= 900000) continue
            val m = Motors.ofBoat(v.base, v.propulsion, v.hp, PoliceFleet.isPolice(v.model)); put(700000 + (id and 0xFFFF), p[0], p[1], p[4], p[2], m, (4f + sqrt(max(4f, v.hp)) * 1.25f).coerceAtMost(24f), 0f) }
        for ((id, s) in remotes) { if (id in gone || s[9] > 0.5f) continue
            val taxi = s[9] < -0.5f; val m = if (taxi) Motors.TAXI else if (officer(id)) Motors.POLICE else BoatModels.byId(hull(id))?.let { b -> if (WorkshopCatalog.loaded) WorkshopCatalog.stockEngine(b).let { e -> Motors.of(e.hp, e.inboard) } else null } ?: Motors.MID
            put(800000 + id, s[0], s[1], s[6], s[3], m, if (taxi) 15f else 24f, s[8].coerceIn(-1f, 1f)) }
        if (tick % 600 == 0) pool.values.removeAll { it[10] < tick - 600 }
        return if (made.isEmpty()) actv else ArrayList<FloatArray>(actv.size + made.size).also { it.addAll(actv); it.addAll(made) }
    }
}
