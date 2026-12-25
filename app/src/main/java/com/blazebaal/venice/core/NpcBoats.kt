// Boats driven by NPCs: people going about their day on the boats you really see in Venice (the mototopo delivering goods,
// the varnished taxi, the barchino and the sandolo with an outboard, the topa, the gondola). What they are, how fast they go
// and who sits where; where they are and who runs them is core/NpcRunner, how they steer core/NpcHelm.
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

object NpcBoats {
    /** someone aboard: stand (true) or sit, position and heading in the boat's frame, who (for the colours) */
    class Rider(val stand: Boolean, val x: Float, val y: Float, val z: Float, val yaw: Float, val type: NpcCatalog.Type)

    /** speed by where they are (m/s): in a rio (careful), in a canal like the Canal Grande (calm), flat out in the
     *  open lagoon. A taxi opens up to ~60 km/h out there; the work boats can't go much faster than in town */
    class Speeds(val rio: Float, val canal: Float, val lagoon: Float)
    val SPEED = mapOf(
        "taxi" to Speeds(1.8f, 3.6f, 17f), "lancia" to Speeds(1.8f, 3.5f, 12.5f),
        "barchino" to Speeds(1.6f, 3.2f, 9.7f), "mototopo" to Speeds(1.5f, 2.8f, 4.2f), "barge" to Speeds(1.4f, 2.6f, 3.6f),
        "topa" to Speeds(1.5f, 2.8f, 5.5f), "sandolo" to Speeds(1.4f, 2.4f, 5.5f), "sciopon" to Speeds(1.4f, 2.4f, 5f),
        "gondola" to Speeds(1.2f, 1.3f, 1.3f))
    /** top speed of a hull under way (for how far its bow lifts), m/s */
    fun top(base: String) = SPEED[base]?.lagoon ?: 5f
    /** the fleet you see on the water: how common each kind of boat is, whoever drives it */
    val MIX = mapOf("taxi" to 0.22f, "mototopo" to 0.2f, "barchino" to 0.2f, "sandolo" to 0.13f, "lancia" to 0.1f, "topa" to 0.08f,
        "barge" to 0.03f, "sciopon" to 0.02f, "gondola" to 0.02f)
    /** what the pose array of a boat holds: x, y, heading, variant, speed, rider count, then for each rider these floats: stand, x, y, z, yaw, shirt, trousers, skin, hair */
    const val RIDER_F = 9

    /** where the company sits in the classic boats (x, y, height of the seat; two places), as tools/procedural/classic.py models them */
    private val SEATS = mapOf(
        "gondola" to floatArrayOf(-0.9f, 0.05f, 0.36f, 0.28f, 0.31f, 0.31f), "sandolo" to floatArrayOf(-0.17f, 0.2f, 0.26f, 1.13f, 0f, 0.26f),
        "sciopon" to floatArrayOf(0.81f, 0f, 0.21f, 0.81f, 0f, 0.21f), "puparin" to floatArrayOf(-0.21f, 0.2f, 0.26f, 1.5f, 0f, 0.26f),
        "caorlina" to floatArrayOf(-0.24f, 0.3f, 0.34f, 1.7f, -0.3f, 0.34f), "topa" to floatArrayOf(1.14f, 0.4f, 0.43f, 1.14f, -0.4f, 0.43f),
        "barchino" to floatArrayOf(-2.12f, 0.3f, 0.53f, -2.12f, -0.3f, 0.53f), "lancia" to floatArrayOf(-2.33f, 0.35f, 0.53f, -2.33f, -0.35f, 0.53f),
        "rib" to floatArrayOf(-1.76f, 0.3f, 0.53f, -1.76f, -0.3f, 0.53f), "cruiser" to floatArrayOf(-1.3f, 0.52f, 0.93f, -2.83f, 0f, 0.53f),
        "motoscafo" to floatArrayOf(-4.15f, 0.35f, 0.84f, -4.15f, -0.35f, 0.84f), "bragozzo" to floatArrayOf(0.1f, 0.25f, 0.35f, 0.1f, -0.25f, 0.35f))

    /** there is something to steer it with that a driver can hold: a boat with a big outboard and neither wheel nor console stays at its mooring */
    fun steers(v: BoatCatalog.Variant, l: BoatLayout): Boolean { val r = HelmRig(v, l); return r.rowed && l.row != null || v.hp > 0f && (r.wheel != null || r.byHand || l.tiller != null) }
    /** the most people the traffic has on one boat */ const val MOST = 8
    /** how many are aboard of a boat with those places: one at least, never more than it holds; families and friends in company, most others alone or two */
    fun many(b: BoatLayout, t: NpcCatalog.Type, rnd: Random): Int { val m = min(b.max, MOST); val k = when (t.role.id) { "famiglia", "amici" -> 0.45f + 0.55f * rnd.nextFloat(); "luna_di_miele", "sposa" -> 0f; else -> rnd.nextFloat().pow(2.6f) }; val n = if (t.role.id == "luna_di_miele" || t.role.id == "sposa") 2 else 1 + ((m - 1) * k).roundToInt(); return n.coerceIn(1, m) }
    /** [n] people at their places: the first at the helm */
    fun places(v: BoatCatalog.Variant, b: BoatLayout, who: List<NpcCatalog.Type>, n: Int, rnd: Random): List<Rider> { val f = AboardFolk(v, b); return List(min(n, f.count)) { i -> val s = f.spot(i); Rider(s.stand, s.x, s.y, s.z, s.yaw, if (i == 0) who[0] else who[rnd.nextInt(who.size)]) } }
    /** who is aboard of [v] and where: the driver [t] at the helm of that kind of boat, and the company some people keep */
    fun seat(v: BoatCatalog.Variant, t: NpcCatalog.Type, rnd: Random): List<Rider> {
        BoatLayout.of(v.model)?.let { b -> return places(v, b, listOf(t) + (NpcCatalog.byRole[t.role.id] ?: emptyList()), many(b, t, rnd), rnd) }
        val l = seat0(v, t, rnd); val a = NpcSeats.AT[v.model] ?: return l
        return l.take(a.size / 4).mapIndexed { i, q -> val o = i * 4; Rider(a[o] > 0.5f, a[o + 1], a[o + 2], a[o + 3], q.yaw, q.type) }
    }
    /** by the kind of boat: where the table has nothing */
    fun seat0(v: BoatCatalog.Variant, t: NpcCatalog.Type, rnd: Random): List<Rider> {
        val out = ArrayList<Rider>(); val L2 = v.len / 2; val rowing = v.propulsion == "row" && v.hp <= 0f && v.base != "gondola"
        val console = v.parts.firstOrNull { it.name == "console" }
        when (v.base) {
            "gondola" -> out.add(Rider(true, -L2 * 0.6f, 0.02f, 0.67f, 0f, t))   // on the stern deck, his foot on its rest
            "mototopo" -> out.add(Rider(true, -4.3f, 0.72f, 0.92f, 0f, t))   // standing behind the console on the aft deck (Blender model)
            "barge" -> out.add(Rider(true, -3.9f, 0f, 0.8f, 0f, t))
            "taxi" -> out.add(Rider(true, 1.3f, -0.45f, 0.57f, 0f, t))   // at the helm (the model at 0.95 scale)
            "topa" -> out.add(Rider(true, -L2 + 0.9f, 0f, 0.07f, 0f, t))
            "cruiser" -> if (v.model == v.base) out.add(Rider(false, -1.3f, -0.52f, 0.93f, 0f, t)) else out.add(Rider(false, -L2 + 0.75f, 0.15f, 0.25f, 0f, t))   // at the wheel
            "bragozzo" -> out.add(Rider(true, -3.25f, 0.12f, 0.31f, 0f, t))   // at the tiller
            else -> when {
                console != null -> out.add(Rider(true, console.x - 0.55f, 0f, console.z, 0f, t))
                rowing -> out.add(Rider(true, -L2 * 0.62f, -0.15f, 0.0f, 0f, t))
                else -> out.add(Rider(false, -L2 + 0.75f, 0.15f, 0.25f, 0f, t))
            }
        }
        // company: couples and families travel together (on the boats that have room)
        val extra = when (t.role.id) { "famiglia" -> 2; "amici" -> 2; "luna_di_miele", "sposa" -> 1; else -> if (rnd.nextFloat() < 0.25f) 1 else 0 }
        val room = v.len > 5f && v.base != "barge" && v.base != "taxi" && v.base != "mototopo"
        for (k in 0 until if (room) extra else 0) {
            val mate = NpcCatalog.byRole[t.role.id]!!.let { it[rnd.nextInt(it.size)] }
            val q = if (v.model == v.base) SEATS[v.base] else null
            if (q != null) { out.add(Rider(false, q[k * 3], q[k * 3 + 1], q[k * 3 + 2], if (v.base == "gondola" && k > 0) PI.toFloat() else 0f, mate)); continue }
            val x = if (v.base == "gondola") -0.85f + k * 1.0f else (-0.1f + k * 0.8f) * L2 * 0.5f
            val z = when (v.base) { "gondola" -> 0.32f; "mototopo" -> 0.72f; "motoscafo" -> 0.75f; "lancia", "barchino" -> 0.5f; else -> 0.35f }
            out.add(Rider(false, x, if (k % 2 == 0) 0.3f else -0.3f, z, if (v.base == "gondola") PI.toFloat() else 0f, mate))
        }
        return out
    }
}

/** Places people go: the landmarks of core/Places and the ACTV stops (assets/landmarks/actv.txt), with their kind. */
object Destinations {
    class Place(val name: String, val x: Float, val y: Float, val kind: Int)

    private val stationWords = listOf("Ferrovia", "Piazzale Roma", "Tronchetto", "Stazione Marittima", "Terminal", "Santa Lucia")
    private val islandWords = listOf("Murano", "Burano", "Lido", "Certosa", "Clemente", "Lazzaretto", "San Michele", "Cimitero", "Giudecca",
        "Punta Sabbioni", "San Francesco", "Torcello", "Sant'Elena", "Mazzorbo", "Redentore", "Zitelle", "Palanca", "San Giorgio")

    fun kindOf(name: String, landmark: Boolean): Int = when {
        stationWords.any { name.contains(it, ignoreCase = true) } -> NpcCatalog.DEST_STATION
        islandWords.any { name.contains(it, ignoreCase = true) } -> NpcCatalog.DEST_ISLAND
        landmark -> NpcCatalog.DEST_MONUMENT
        else -> NpcCatalog.DEST_STOP
    }

    /** landmarks (Places.named, kind 1) + ACTV stop lines `name<TAB>x<TAB>y...` */
    fun build(landmarks: List<Places.World>, actvLines: List<String>): List<Place> {
        val out = ArrayList<Place>()
        for (l in landmarks) if (l.kind == 1) out.add(Place(l.name, l.x, l.y, kindOf(l.name, true)))
        for (line in actvLines) {
            val p = line.split('\t'); if (p.size < 3) continue
            val x = p[1].toFloatOrNull() ?: continue; val y = p[2].toFloatOrNull() ?: continue
            val name = p[0].replace(Regex("\\s*\"[^\"]*\"\\s*$"), "").trim()
            out.add(Place(name, x, y, kindOf(name, false)))
        }
        return out
    }

    /** a destination from (x, y) between minD and maxD away, by kind weights; nearer ones a little likelier */
    fun choose(places: List<Place>, x: Float, y: Float, minD: Float, maxD: Float, kindW: FloatArray, rnd: Random): Place? {
        var tot = 0.0
        val w = DoubleArray(places.size)
        val mid = (minD + maxD) / 2; val spread = (maxD - minD) / 2 + 1f
        for ((i, p) in places.withIndex()) {
            val d = hypot(p.x - x, p.y - y)
            if (d < minD || d > maxD * 1.3f) continue
            val k = kindW[p.kind].toDouble() + 0.02
            val g = exp(-((d - mid) / spread).toDouble().pow(2.0))
            w[i] = k * (0.3 + g); tot += w[i]
        }
        if (tot <= 0.0) return null
        var r = rnd.nextDouble() * tot
        for ((i, p) in places.withIndex()) { if (r < w[i]) return p; r -= w[i] }
        return null
    }
}
