// The officers' weapons and what can be fitted to them: names, numbers, prices, ranks and the points on the metal, as assets/jobs/gun/weapons.txt says; what it doesn't say (or while there
// is no such file) is here. A weapon's shape is jobs/gun/<id>.mesh, an attachment's att_<id>.mesh; without one core/Guns builds a plain stand-in ([stand]). Pure: jobs/Armory keeps what is yours.
//   weapon <id> "name" mag= every= load= auto= kick= power= sway= price= rank=
//   att <id> <slot> "name" for=pistol,rifle mag=+n kick=*n sway=*n load=*n zoom=n price= rank=
//   anchor <weapon|rack|wall|attachment> <point> x y z
package com.blazebaal.venice.core

object Weapons {
    /** the places something can be fitted to, as the menu goes through them */
    enum class Slot(val title: String) { OPTIC("Ottica"), MUZZLE("Volata"), UNDER("Impugnatura"), MAG("Caricatore"), STOCK("Calcio"), SIDE("Laterale"); val id = name.lowercase() }
    /** what a weapon does in the hand; [zoom] of the sight, 1 the bare eye */
    class Stats(val mag: Int, val every: Float, val load: Float, val auto: Boolean, val kick: Float, val power: Float, val sway: Float, val zoom: Float = 1f, val quiet: Boolean = false)
    class Def(val arm: Arm, val name: String, val base: Stats, val price: Int, val rank: Int)
    class Att(val id: String, val slot: Slot, val name: String, val on: Set<Arm>, val mag: Int, val kick: Float, val sway: Float, val load: Float, val zoom: Float, val price: Int, val rank: Int) { val part get() = "att_$id"; val quiet get() = "suppressor" in id; val laser get() = "laser" in id; val light get() = slot == Slot.SIDE && "light" in id
        /** its lamp: how far it reaches (m), the edge of its cone and the edge of its middle (cosines) */ val beam get() = if ("wide" in id) WIDE else if ("spot" in id) SPOT else LAMP; /** its laser's colour */ val ray get() = if ("green" in id) GREEN else RED }
    private val LAMP = floatArrayOf(60f, 0.90f, 0.975f); private val WIDE = floatArrayOf(34f, 0.76f, 0.93f); private val SPOT = floatArrayOf(125f, 0.965f, 0.993f); private val RED = floatArrayOf(1.7f, 0.05f, 0.04f); private val GREEN = floatArrayOf(0.08f, 1.5f, 0.12f)
    /** the ranks and the arrests they take */
    val RANKS = listOf("Agente" to 0, "Agente scelto" to 2, "Assistente" to 5, "Assistente capo" to 9, "Vice sovrintendente" to 14, "Sovrintendente" to 22, "Sovrintendente capo" to 32, "Ispettore" to 45, "Ispettore capo" to 60, "Commissario" to 80)
    fun rank(arrests: Int) = RANKS.indexOfLast { arrests >= it.second }.coerceAtLeast(0)

    private const val BUILTIN = """
weapon pistol "Pistola d'ordinanza" mag=12 every=0.19 load=1.65 auto=0 kick=1 power=1 sway=1 price=0 rank=0
weapon rifle "Carabina" mag=30 every=0.105 load=2.35 auto=1 kick=0.42 power=0.62 sway=0.62 price=1800 rank=1
weapon sniper "Fucile di precisione" mag=5 every=1.25 load=3.1 auto=0 kick=1.7 power=2.4 sway=0.5 price=5200 rank=4
att optic_reddot optic "Punto rosso" for=pistol,rifle sway=*0.92 zoom=1.2 price=450 rank=1
att optic_holo optic "Olografico" for=rifle sway=*0.9 zoom=1.4 price=900 rank=2
att optic_scope4 optic "Ottica 4x" for=rifle,sniper sway=*0.9 zoom=4 price=1600 rank=3
att optic_scope8 optic "Ottica 8x" for=sniper sway=*0.85 zoom=8 price=3200 rank=5
att mag_ext mag "Caricatore maggiorato" for=pistol,rifle,sniper mag=+8 load=*1.08 price=700 rank=2
att mag_drum mag "Tamburo" for=rifle mag=+30 load=*1.35 sway=*1.08 price=2400 rank=5
att muzzle_suppressor muzzle "Silenziatore" for=pistol,rifle,sniper kick=*0.9 sway=*1.05 price=1500 rank=4
att muzzle_comp muzzle "Compensatore" for=pistol,rifle kick=*0.76 price=1100 rank=3
att under_grip under "Impugnatura verticale" for=rifle kick=*0.8 sway=*0.86 price=600 rank=2
att under_angled under "Impugnatura angolata" for=rifle kick=*0.88 sway=*0.94 load=*0.9 price=850 rank=3
att stock_light stock "Calcio leggero" for=rifle,sniper load=*0.92 sway=*1.05 price=500 rank=1
att stock_heavy stock "Calcio pesante" for=rifle,sniper kick=*0.78 sway=*0.88 load=*1.06 price=1300 rank=3
att side_laser side "Puntatore laser" for=pistol,rifle,sniper sway=*0.9 price=650 rank=2
att side_light side "Torcia" for=pistol,rifle,sniper price=300 rank=1
anchor pistol grip_l 0.022 0.034 -0.04
anchor pistol muzzle 0.14 0 0.0545
anchor pistol sight -0.03 0 0.0718
anchor pistol mag 0 0 0
anchor pistol eject 0.036 -0.014 0.06
anchor pistol optic 0.005 0 0.068
anchor pistol under 0.075 0 0.03
anchor pistol stock -0.03 0 0.03
anchor pistol side 0.075 0 0.03
anchor rifle grip_l 0.225 0 0.048
anchor rifle muzzle 0.47 0 0.083
anchor rifle sight 0 0 0.1355
anchor rifle mag 0 0 0
anchor rifle eject 0.06 -0.02 0.095
anchor rifle optic 0.03 0 0.116
anchor rifle under 0.235 0 0.061
anchor rifle stock -0.165 0 0.082
anchor rifle side 0.27 0.021 0.083
anchor sniper grip_l 0.255 0 0.044
anchor sniper muzzle 0.72 0 0.086
anchor sniper sight 0 0 0.142
anchor sniper mag 0 0 0
anchor sniper eject 0.06 -0.02 0.098
anchor sniper optic 0.03 0 0.118
anchor sniper under 0.27 0 0.058
anchor sniper stock -0.17 0 0.082
anchor sniper side 0.29 0.022 0.083
anchor rack pistol 0.06 0.13 0.36
anchor rack rifle 0.06 0 0.30
anchor rack sniper 0.06 -0.12 0.30
anchor wall pistol 0.09 -0.55 1.60
anchor wall rifle 0.09 -0.20 1.35
anchor wall sniper 0.09 -0.30 1.05
"""
    @Volatile var defs: Map<Arm, Def> = emptyMap(); private set
    /** in the order of the file: their place in it is what the phones tell each other ([mask]) */ @Volatile var atts: List<Att> = emptyList(); private set
    @Volatile private var points: Map<String, FloatArray> = emptyMap()
    init { read("") }
    fun att(id: String) = atts.firstOrNull { it.id == id }
    fun mask(l: Collection<Att>): Int { var m = 0; for (a in l) { val i = atts.indexOf(a); if (i in 0..30) m = m or (1 shl i) }; return m }
    fun of(mask: Int): List<Att> = atts.filterIndexed { i, _ -> i < 31 && mask and (1 shl i) != 0 }
    /** a point on a weapon, the rack, the wall or an attachment, in its own frame */
    fun at(of: String, point: String): FloatArray? = points["$of $point"]

    /** the file over what is built in: a line it has wins, a line it hasn't stays; whatever it doesn't understand is passed over */
    fun read(text: String) {
        val d = LinkedHashMap<Arm, Def>(); val a = LinkedHashMap<String, Att>(); val p = HashMap<String, FloatArray>(); val own = text.isNotBlank()
        for ((n, src) in listOf(BUILTIN, text).withIndex()) for (raw in src.lineSequence()) { val l = raw.trim(); if (l.isEmpty() || l[0] == '#') continue; try { val w = words(l); val kv = HashMap<String, String>(); for (q in w) { val i = q.indexOf('='); if (i > 0) kv[q.substring(0, i)] = q.substring(i + 1) }
            fun num(k: String, was: Float) = kv[k]?.trimStart('*', '+')?.toFloatOrNull()?.takeIf { it.isFinite() } ?: was
            when (w[0]) {
                "weapon" -> Arm.values().firstOrNull { it.id == w[1] }?.let { arm -> val o = d[arm]; val b = o?.base ?: Stats(12, .2f, 1.7f, false, 1f, 1f, 1f); d[arm] = Def(arm, w.getOrNull(2)?.takeIf { '=' !in it } ?: o?.name ?: arm.id, Stats(num("mag", b.mag.toFloat()).toInt().coerceIn(1, 200), num("every", b.every).coerceIn(.04f, 5f), num("load", b.load).coerceIn(.4f, 9f), kv["auto"]?.let { it == "1" || it == "true" } ?: b.auto, num("kick", b.kick).coerceIn(0f, 5f), num("power", b.power).coerceIn(.05f, 9f), num("sway", b.sway).coerceIn(0f, 5f)), num("price", o?.price?.toFloat() ?: 0f).toInt().coerceAtLeast(0), num("rank", o?.rank?.toFloat() ?: 0f).toInt().coerceIn(0, 9)) }
                "att" -> { val o = a[w[1]]; val slot = Slot.values().firstOrNull { it.id == w[2] } ?: continue; val on = kv["for"]?.split(',')?.mapNotNull { q -> Arm.values().firstOrNull { it.id == q.trim() } }?.toSet() ?: o?.on ?: Arm.values().toSet()
                    a[w[1]] = Att(w[1], slot, w.getOrNull(3)?.takeIf { '=' !in it } ?: o?.name ?: w[1], on, num("mag", o?.mag?.toFloat() ?: 0f).toInt(), num("kick", o?.kick ?: 1f), num("sway", o?.sway ?: 1f), num("load", o?.load ?: 1f), num("zoom", o?.zoom ?: 1f).coerceIn(1f, 12f), num("price", o?.price?.toFloat() ?: 0f).toInt().coerceAtLeast(0), num("rank", o?.rank?.toFloat() ?: 0f).toInt().coerceIn(0, 9)) }
                "anchor" -> { val v = FloatArray(3) { w[3 + it].toFloat() }; if (v.all { it.isFinite() }) p[w[1] + " " + w[2]] = v } } } catch (e: RuntimeException) { if (own && n == 1) bad.add(raw) } }
        defs = d; atts = a.values.toList(); points = p
    }
    /** lines of the file that made no sense, for the test */ val bad = ArrayList<String>()
    private fun words(l: String): List<String> { val o = ArrayList<String>(); val b = StringBuilder(); var q = false; for (c in l) if (c == '"') q = !q else if (c.isWhitespace() && !q) { if (b.isNotEmpty()) { o.add(b.toString()); b.setLength(0) } } else b.append(c); if (b.isNotEmpty()) o.add(b.toString()); return o }

    fun stats(arm: Arm, fitted: Collection<Att> = emptyList()): Stats { val b = defs[arm]?.base ?: Stats(arm.mag, arm.every, arm.load, arm.auto, arm.kick, arm.power, arm.sway); var m = b.mag; var k = b.kick; var s = b.sway; var l = b.load; var z = 1f; var q = false
        for (a in fitted) { if (arm !in a.on) continue; m += a.mag; k *= a.kick; s *= a.sway; l *= a.load; z = maxOf(z, a.zoom); q = q || a.quiet }; return Stats(m.coerceAtLeast(1), b.every, l, b.auto, k, b.power, s, z, q) }
    fun point(arm: Arm, p: String): FloatArray = points["${arm.id} $p"] ?: points["rifle $p"] ?: FloatArray(3)
    /** the line of sight over the grip: through what is fitted, or over the iron */
    fun sight(arm: Arm, fitted: Collection<Att>): FloatArray { val o = fitted.firstOrNull { it.slot == Slot.OPTIC && arm in it.on } ?: return point(arm, "sight"); val m = point(arm, "optic"); val s = points["${o.id} sight"] ?: floatArrayOf(0f, 0f, if (arm.long) 0.0415f else 0.020f); return FloatArray(3) { m[it] + s[it] } }
    /** the end of the barrel, with what is screwed on to it */
    fun muzzle(arm: Arm, fitted: Collection<Att>): FloatArray { val m = point(arm, "muzzle").copyOf(); fitted.firstOrNull { it.slot == Slot.MUZZLE }?.let { m[0] += points["${it.id} muzzle"]?.get(0) ?: if (it.quiet) 0.142f else 0.046f }; return m }
    /** glass that fills the picture with black round it (four times and more) */ fun scoped(z: Float) = z >= 3f
}
