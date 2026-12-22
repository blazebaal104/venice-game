// The big ones: now and then the control room has something that is not a boat to stop but a small story, in steps - people in
// the water beside a boat that burns, a jeweller's robbed, an organ to be raced to the hospital, tourists lost in the lagoon
// at night, a wartime bomb to keep everybody away from, a guest to be seen safely home, smugglers to lie in wait for, boys
// racing in the dark. Each can go well, half well or badly, and nothing is scripted but the steps: the people drift, the boats
// sail, the clock runs. Pure logic: jobs/PoliceRun runs it, render/PoliceFolk draws its people, ui/MissionHud its card.
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

class PoliceMission(val kind: Kind, private val world: WorldMap, private val places: List<CallPoint>, private val seed: Long, /** where you are */ sx: Float, sy: Float, private val night: Boolean, /** km/h, your boat's top */ private val top: Float = 110f) {
    enum class Kind(val title: String, /** 0: any time, 1: only after dark */ val dark: Int, /** euros over the usual hour's worth */ val worth: Float, val call: String) {
        FIRE("Barca in fiamme", 0, 1.25f, "Incendio su una barca davanti a %s, ci sono persone in acqua!"),
        ROBBERY("Rapina in gioielleria", 0, 1.35f, "Rapina in gioielleria vicino a %s: scappano in barca con i sacchi!"),
        ORGAN("Corsa per la vita", 0, 0.95f, "Un organo per un trapianto è pronto a %s. In ospedale lo aspettano: ogni minuto conta."),
        LOST("Dispersi in laguna", 1, 1.3f, "Turisti dispersi in laguna, ultimo segnale vicino a %s. È buio e l'acqua è fredda."),
        BOMB("Ordigno di guerra", 0, 1.2f, "Trovata una bomba della guerra sul fondo, davanti a %s. Tenete lontane tutte le barche."),
        ESCORT("Ospite sotto scorta", 0, 1.7f, "Un ospite importante sale in taxi a %s. Scortatelo: i fotografi lo seguono ovunque."),
        STAKEOUT("Appostamento", 1, 1.3f, "Una soffiata: contrabbandieri attesi a %s. Aspettateli al buio, senza farvi vedere."),
        RACE("Corsa clandestina", 1, 1.25f, "Barchini che corrono a luci spente vicino a %s. Prendete almeno chi li guida.") }
    enum class Step { GO, RESCUE, SEARCH, BRING, GUARD, SAIL, HIDE, CHASE, WON, FAILED }
    sealed class Ev { class Say(val who: String, val text: String) : Ev(); class Info(val text: String, val sub: String, val good: Boolean = true) : Ev(); class Splash(val x: Float, val y: Float) : Ev(); /** a chase begins at (x, y) */ class Chase(val call: PoliceCall.Kind, val x: Float, val y: Float, val pro: Boolean) : Ev(); class Shout(val x: Float, val y: Float) : Ev() }
    /** somebody in the water: [up] 0 swimming .. 1 on your deck */
    class Swimmer(var x: Float, var y: Float, val n: Int, val seed: Long) { var up = 0f; var hold = 0f; var strength = 1f; val aboard get() = up >= 1f; var yaw = 0f; internal var vx = 0f; internal var vy = 0f }
    /** a boat of the story. [hot]: one that must be kept away */
    class Sailor(val id: Int, val base: String, var x: Float, var y: Float, var h: Float, val hot: Boolean) { var v = 0f; @Volatile var route: FloatArray? = null; internal var seg = 0; var gone = false; /** sent away */ var turned = false; internal var asked = false; internal var t = 0f; internal var warned = 0f; val people = if (hot) 1 else 2 }

    private val r = Random(seed * 31L + kind.ordinal); var step = Step.GO; private set; var stepT = 0f; private set; var clock = 0f; private set
    val swimmers = ArrayList<Swimmer>(); val boats = ArrayList<Sailor>()
    /** seconds left, NaN: no hurry; the bar under it 0..1 (NaN: none) and what it measures */
    var left = Float.NaN; private set; var bar = Float.NaN; private set; var barName = ""; private set
    /** what to do now, in a line */ var todo = ""; private set
    /** where to: the pin (NaN: nowhere in particular); [area]: only roughly, within so many metres */
    var tx = 0f; private set; var ty = 0f; private set; var area = 0f; private set; var toName = ""; private set
    val from: CallPoint; private var to: CallPoint? = null
    /** 0..1, how well it is going */ var score = 1f; private set
    var end = ""; private set; val over get() = step == Step.WON || step == Step.FAILED
    var metres = 0f; private set
    /** ways wanted, planned elsewhere; answer the first with [route] */
    val wants = ArrayDeque<Pair<Sailor, FloatArray>>()
    /** smoke and flames, when something burns */ var fire: FloatArray? = null; private set
    private var talk = 0f; private var lines = 0; private var dt0 = 0f; private var shy = 0; private var wave = 0f; private var nearT = 0f; private var hits = 0

    init {
        fun d(p: CallPoint) = hypot(p.cx - sx, p.cy - sy)
        fun wide(p: CallPoint, m: Float) = Waterways.across(world, p.cx + p.nx * 10f, p.cy + p.ny * 10f) >= m
        val near = places.filter { it.name.isNotBlank() && d(it) in 180f..1500f }.shuffled(r).ifEmpty { places }
        from = when (kind) { Kind.BOMB, Kind.LOST -> near.take(60).firstOrNull { wide(it, 118f) } ?: near.first { true }; Kind.FIRE -> near.take(60).firstOrNull { wide(it, 40f) } ?: near[0]; Kind.STAKEOUT, Kind.RACE -> near.take(60).firstOrNull { wide(it, 60f) } ?: near[0]
            Kind.ESCORT -> near.firstOrNull { it.kind == 0 } ?: near[0]; else -> near[0] }
        tx = from.cx; ty = from.cy; toName = from.name; metres = d(from) * 1.35f
        to = when (kind) { Kind.ORGAN -> places.firstOrNull { "Ospedale" in it.name && hypot(it.cx - from.cx, it.cy - from.cy) > 500f } ?: far(600f, 2200f); Kind.ESCORT -> far(500f, 1300f); Kind.FIRE, Kind.LOST -> places.filter { it.name.isNotBlank() && hypot(it.cx - from.cx, it.cy - from.cy) in 120f..1500f }.minByOrNull { hypot(it.cx - from.cx, it.cy - from.cy) } ?: far(150f, 1500f); else -> null }
        todo = when (kind) { Kind.FIRE -> "Corri a ${from.name}: gente in acqua"; Kind.ROBBERY -> "Raggiungi ${from.name}"; Kind.ORGAN -> "Ritira la borsa termica a ${from.name}"; Kind.LOST -> "Vai verso ${from.name}"; Kind.BOMB -> "Raggiungi ${from.name}"; Kind.ESCORT -> "Raggiungi il taxi a ${from.name}"; Kind.STAKEOUT -> "Vai a ${from.name}, sirena spenta"; Kind.RACE -> "Raggiungi ${from.name}" }
        if (kind == Kind.FIRE) { val o = open(from, 16f, 34f); fire = floatArrayOf(o[0], o[1], r.nextFloat() * 6.28f); tx = o[0]; ty = o[1]; people(o[0], o[1], 3 + r.nextInt(2), 5f, 13f); left = 55f + metres / (top / 3.6f * 0.42f) }
        if (kind == Kind.ESCORT) { val t = to!!; boats.add(Sailor(990020, "taxi", from.cx, from.cy, atan2(from.nx, -from.ny), false).also { wants.addLast(it to floatArrayOf(from.cx, from.cy, t.cx, t.cy)) }) }
        if (kind == Kind.RACE) for (i in 0..2) { val o = open(from, 6f + i * 7f, 20f + i * 9f); boats.add(Sailor(990020 + i, "barchino", o[0], o[1], r.nextFloat() * 6.28f, true)) }
    }
    private fun far(a: Float, b: Float): CallPoint { val l = places.filter { it.name.isNotBlank() && hypot(it.cx - from.cx, it.cy - from.cy) in a..b }.ifEmpty { places }; return l[r.nextInt(l.size)] }
    /** open water by [p], [a] to [b] m off it */
    private fun open(p: CallPoint, a: Float, b: Float): FloatArray { for (k in 0 until 80) { val q = atan2(p.ny, p.nx) + (r.nextFloat() - 0.5f) * (1f + k * 0.07f); val d = a + (b - a) * r.nextFloat(); val x = p.cx + cos(q) * d; val y = p.cy + sin(q) * d; if (clear(x, y, 5f)) return floatArrayOf(x, y) }; return floatArrayOf(p.cx, p.cy) }
    private fun clear(x: Float, y: Float, m: Float): Boolean { if (world.solid(x, y) > 0.2f || world.marsh(x, y) > 0.3f) return false; for (k in 0 until 8) { val a = k * PI.toFloat() / 4f; if (world.solid(x + cos(a) * m, y + sin(a) * m) > 0.3f) return false }; return true }
    private fun people(x: Float, y: Float, n: Int, a: Float, b: Float) { for (i in 0 until n) { var px = x; var py = y; for (k in 0 until 40) { val q = i * 6.283f / n + (r.nextFloat() - 0.5f) * 1.4f; val d = a + (b - a) * r.nextFloat(); px = x + cos(q) * d; py = y + sin(q) * d; if (clear(px, py, 2.4f)) break }
        swimmers.add(Swimmer(px, py, i, seed * 7L + i).also { val q = r.nextFloat() * 6.283f; it.vx = cos(q) * 0.10f; it.vy = sin(q) * 0.10f; it.yaw = q; it.strength = 0.85f + 0.3f * r.nextFloat() }) } }
    fun route(w: FloatArray?) { val (b, _) = wants.removeFirstOrNull() ?: return; b.asked = false; if (w == null || w.size < 4) { if (b.hot) b.gone = true else if (step == Step.GO) { val t = far(400f, 1500f); to = t; wants.addLast(b to floatArrayOf(b.x, b.y, t.cx, t.cy)) } } else { b.route = w; b.seg = 0 } }
    private fun go(s: Step) { step = s; stepT = 0f; lines = 0; talk = 0f }
    private fun win(t: String) { end = t; bar = Float.NaN; left = Float.NaN; go(Step.WON) }
    private fun fail(t: String) { end = t; bar = Float.NaN; left = Float.NaN; go(Step.FAILED) }
    /** how long the way there, or on to the end, really is by water: the clock is set by it, so that a hurry can be made */
    fun way(len: Float) { if (kind == Kind.FIRE && step == Step.GO) { metres = max(metres, len); left = max(left, 45f + len / (top / 3.6f * 0.40f)) } else if (kind == Kind.ORGAN && step == Step.BRING && stepT < 6f) { left = max(left, 24f + len / (top / 3.6f * 0.48f)) } }
    /** the boat hit something, m/s */
    fun bump(v: Float) { if (over || v < 2f) return; hits++; if (kind == Kind.ORGAN && step == Step.BRING || step == Step.BRING) score -= min(0.2f, v * 0.02f) }
    /** the chase this led to is over */
    fun chased(caught: Boolean, bags: Int, of: Int) { if (step != Step.CHASE) return
        if (!caught) { if (kind == Kind.RACE || kind == Kind.ROBBERY || kind == Kind.STAKEOUT) fail("Ti sono scappati") }
        else { if (of > 0) score -= 0.3f * (of - bags) / of; win(when (kind) { Kind.ROBBERY -> "Rapinatori presi, sacchi recuperati: $bags su $of"; Kind.STAKEOUT -> "Contrabbandieri presi con il carico"; else -> "Corsa finita: pilota fermato" }) } }
    val saved get() = swimmers.count { it.aboard }

    /** ([px], [py]) your boat, [pv] m/s; [loud]: lamps and siren on; [beam]: the searchlight is on */
    fun update(dt: Float, px: Float, py: Float, ph: Float, pv: Float, loud: Boolean, beam: Boolean, ev: MutableList<Ev>) {
        if (dt <= 0f || over) return
        dt0 = dt; clock += dt; stepT += dt; talk -= dt; val v = abs(pv); val d = hypot(tx - px, ty - py)
        if (!left.isNaN()) { left -= dt }
        for (b in boats) sail(b, dt)
        swim(dt, px, py, ph, v, ev)
        when (step) {
            Step.GO -> { goes(d, v, loud, px, py, ev); if (step == Step.GO && stepT > 90f + metres / 4f) fail("Ci è andata un'altra pattuglia") }
            Step.RESCUE -> {
                val out = swimmers.count { !it.aboard }; todo = "Raccogli chi è in acqua: ${saved} su ${swimmers.size}"; bar = saved / swimmers.size.toFloat(); barName = "In salvo"
                swimmers.filter { !it.aboard }.minByOrNull { hypot(it.x - px, it.y - py) }?.let { tx = it.x; ty = it.y; toName = "Persona in acqua" }
                if (out > 0 && talk <= 0f) { talk = 7f + 4f * r.nextFloat(); val w = swimmers.first { !it.aboard }; ev.add(Ev.Shout(w.x, w.y)); ev.add(Ev.Say(if (r.nextBoolean()) "In acqua" else "Naufrago", HELP[r.nextInt(HELP.size)])) }
                if (out == 0) bring(ev) else if (left <= 0f) { score -= 0.35f * out / swimmers.size + 0.15f; if (saved == 0) fail("I vigili del fuoco sono arrivati prima di te") else { ev.add(Ev.Info("AGLI ALTRI PENSANO I VIGILI DEL FUOCO", "porta a riva chi hai a bordo")); swimmers.removeAll { !it.aboard }; bring(ev) } }
            }
            Step.SEARCH -> {
                val w = swimmers.first(); val e = hypot(w.x - px, w.y - py); todo = "Cerca: vai piano, ascolta le voci" + (if (night) ", usa il faro" else ""); toName = "Zona di ricerca"
                if (talk <= 0f && e < 210f) { talk = if (e < 90f) 5f else 9f; ev.add(Ev.Shout(w.x, w.y)); ev.add(Ev.Say("Voci lontane", if (e < 60f) "Siamo qui! Qui! Ci vedete?" else if (e < 120f) "Aiuto! Da questa parte!" else "...aiuto... qualcuno...")) }
                else if (talk <= 0f && stepT > 12f) { talk = 16f; val a = Pilot.wrap(atan2(w.y - py, w.x - px) - ph); ev.add(Ev.Say("Collega", if (lines++ % 2 == 0) "Mi sembra di sentire qualcosa ${side(a)}." else "Spegni un attimo il motore, che ascolto.")) }
                if (Pilot.sees(world, px, py, w.x, w.y) && e < (if (night) (if (beam) 48f else 22f) else 60f)) { ev.add(Ev.Info("TROVATI!", "avvicinati piano")); area = 0f; go(Step.RESCUE); left = Float.NaN }
                else if (left <= 0f) fail("Li ha trovati l'elicottero dei vigili del fuoco")
            }
            Step.BRING -> {
                val t = to!!; todo = if (kind == Kind.ORGAN) "In ospedale, il più veloce possibile" else "Porta tutti a ${t.name}, senza scossoni"; tx = t.cx; ty = t.cy; toName = t.name
                if (kind == Kind.ORGAN) { bar = score.coerceIn(0f, 1f); barName = "Integrità"; if (left <= 0f) { fail("Troppo tardi: hanno dovuto mandare un elicottero"); return }
                    if (talk <= 0f && stepT > 15f) { talk = 26f; ev.add(Ev.Say("Medico", if (left < 40f) "Presto, siamo al limite!" else if (hits > 0) "Piano con gli urti, la borsa balla!" else "Benissimo, continuate così.")) } }
                else if (v > 13f) { nearT += dt; if (nearT > 4f) { nearT = -12f; score -= 0.05f; ev.add(Ev.Say("Naufrago", "Ho freddo... potete andare più piano? Ci bagniamo!")) } }
                if (d < 15f && v < 1.8f) win(if (kind == Kind.ORGAN) "Consegnato con ${left.roundToInt()} secondi di margine" else if (score > 0.85f) "Tutti in salvo: $saved" else "In salvo: $saved")
            }
            Step.GUARD -> guard(px, py, v, loud, ev)
            Step.SAIL -> escort(px, py, v, loud, ev)
            Step.HIDE -> {
                todo = if (loud) "Spegni la sirena!" else if (v > 0.8f) "Fermati e aspetta" else "Fermi e zitti. Arrivano..."; bar = 1f - shy / 100f; barName = "Nascosti"
                if (loud || v > 2.2f) { shy += if (dt * 60f > r.nextFloat() * 2f) 1 else 0; if (talk <= 0f) { talk = 6f; ev.add(Ev.Say("Collega", if (loud) "I lampeggianti! Ci vedono da Chioggia!" else "Fermo, fermo. Fai troppa onda.")) } }
                if (shy >= 100) { fail("Vi hanno visti: hanno cambiato strada"); return }
                if (hypot(from.cx - px, from.cy - py) > 130f && stepT > 5f) { shy += if (r.nextFloat() < dt * 20f) 1 else 0; todo = "Torna verso ${from.name}" }
                if (lines == 0 && stepT > 5f) { lines = 1; ev.add(Ev.Say("Collega", "Se arrivano, li lasciamo caricare. Poi si va.")) }
                if (lines == 1 && stepT > 16f) { lines = 2; ev.add(Ev.Say("Collega", if (r.nextBoolean()) "Senti? Un motore al minimo..." else "Guarda là. Senza luci.")); }
                if (stepT > 21f + (seed % 7L)) { val o = open(from, 30f, 75f); ev.add(Ev.Info("ECCOLI", "adesso!")); ev.add(Ev.Say("Collega", "Sono loro! Vai, vai!")); chase(PoliceCall.Kind.SMUGGLE, o[0], o[1], ev) }
            }
            Step.CHASE -> { todo = "Prendili"; bar = Float.NaN; tx = Float.NaN; for (b in boats) if (b.hot && !b.gone && hypot(b.x - px, b.y - py) > 340f) b.gone = true }
            else -> { }
        }
    }
    private fun side(a: Float) = when { abs(a) < 0.6f -> "davanti a noi"; abs(a) > 2.5f -> "dietro di noi"; a > 0f -> "a sinistra"; else -> "a destra" }
    private fun chase(k: PoliceCall.Kind, x: Float, y: Float, ev: MutableList<Ev>) { ev.add(Ev.Chase(k, x, y, kind == Kind.ROBBERY)); left = Float.NaN; go(Step.CHASE) }
    private fun bring(ev: MutableList<Ev>) { left = Float.NaN; bar = Float.NaN; go(Step.BRING); ev.add(Ev.Say("Collega", "Li ho tutti, coperte per tutti. Andiamo a ${to!!.name}.")); ev.add(Ev.Say(PatrolRadio.ROOM, "Ricevuto, l'idroambulanza vi aspetta a ${to!!.name}.")) }

    private fun goes(d: Float, v: Float, loud: Boolean, px: Float, py: Float, ev: MutableList<Ev>) {
        when (kind) {
            Kind.FIRE -> { if (talk <= 0f && stepT > 6f && d > 120f) { talk = 22f; ev.add(Ev.Say(PatrolRadio.ROOM, if (lines++ == 0) "I vigili del fuoco stanno arrivando, ma voi siete più vicini." else "Un testimone conta ${swimmers.size} persone in acqua.")) }; if (d < 45f) { ev.add(Ev.Say("Collega", "Eccoli! Piano adesso, spegni l'elica vicino a loro!")); left = 95f; go(Step.RESCUE) } else if (left <= 0f) fail("I vigili del fuoco sono arrivati prima di te") }
            Kind.ROBBERY -> if (d < 42f) { nearT += dt0; if (lines == 0) { lines = 1; ev.add(Ev.Say("Gioielliere", listOf("Di là! Due con il casco, hanno preso tutto!", "Sono scappati con un barchino, tre sacchi pieni!", "Mi hanno puntato una pistola! Sono andati di là!")[r.nextInt(3)])) }; if (nearT > 3.2f) { val o = open(from, 45f, 95f); ev.add(Ev.Say("Collega", "Li vedo! Attento, potrebbero essere armati.")); chase(PoliceCall.Kind.SMUGGLE, o[0], o[1], ev) } }
            Kind.ORGAN -> if (d < 15f && v < 1.6f) { nearT += dt0; todo = "Fermo, stanno caricando"; if (lines == 0) { lines = 1; ev.add(Ev.Say("Medico", "Ecco la borsa. È un cuore: tenetela dritta e correte!")) }; if (nearT > 3f) { val t = to!!; val m = hypot(t.cx - from.cx, t.cy - from.cy) * 1.45f; metres += m; left = 26f + m / (top / 3.6f * 0.50f); go(Step.BRING); ev.add(Ev.Info("PARTI!", "${left.roundToInt()} secondi, evita gli urti")) } } else todo = if (d < 40f) "Accosta e fermati" else "Ritira la borsa termica a ${from.name}"
            Kind.LOST -> if (d < 170f) { val c = open(from, 60f, 190f); people(c[0], c[1], 2 + r.nextInt(2), 1.5f, 4f); val q = r.nextFloat() * 6.28f; tx = c[0] + cos(q) * 70f; ty = c[1] + sin(q) * 70f; area = 190f; left = 190f; go(Step.SEARCH); ev.add(Ev.Say(PatrolRadio.ROOM, "Il telefono si è spento. Sono da qualche parte in quella zona: attaccati a una bricola, pare.")) }
            Kind.BOMB -> if (d < 75f) { val o = open(from, 25f, 60f); tx = o[0]; ty = o[1]; toName = "Ordigno"; left = 100f; go(Step.GUARD); ev.add(Ev.Say(PatrolRadio.ROOM, "Gli artificieri della Marina si immergono adesso. Nessuno deve entrare nei cento metri.")) }
            Kind.ESCORT -> if (d < 38f) { nearT += dt0; if (lines == 0) { lines = 1; ev.add(Ev.Say("Tassista", "Buongiorno! L'ospite è a bordo. Quando volete partiamo.")) }; if (nearT > 3f && boats[0].route != null) { bar = 1f; metres += RoutePlanner.length(boats[0].route!!); go(Step.SAIL); ev.add(Ev.Info("SCORTA PARTITA", "resta vicino al taxi")) } }
            Kind.STAKEOUT -> if (d < 90f) { if (loud) { todo = "Spegni la sirena, ti sentono"; if (talk <= 0f) { talk = 8f; ev.add(Ev.Say("Collega", "Spegni tutto, o ci sentono arrivare.")) } } else if (v < 3f) go(Step.HIDE) else todo = "Rallenta, senza far rumore" }
            Kind.RACE -> if (d < 120f) { val b = boats.first(); ev.add(Ev.Say("Collega", "Eccoli! Tre barchini, luci spente. Scappano!")); val o = floatArrayOf(b.x, b.y); b.gone = true; for (q in boats) if (!q.gone) flee(q, px, py); chase(PoliceCall.Kind.LIGHTS, o[0], o[1], ev) }
        }
    }
    /** anywhere away from (px, py) */
    private fun flee(b: Sailor, px: Float, py: Float) { val a = atan2(b.y - py, b.x - px); val l = places.filter { hypot(it.cx - b.x, it.cy - b.y) in 250f..1100f }.sortedBy { abs(Pilot.wrap(atan2(it.cy - b.y, it.cx - b.x) - a)) }; val q = l.getOrNull(r.nextInt(max(1, min(6, l.size)))) ?: return; b.turned = true; b.route = null; b.asked = true; wants.addLast(b to floatArrayOf(b.x, b.y, q.cx, q.cy)) }

    // ---------------------------------------------------------------- keeping boats away
    private var spawnT = 4f; private var next = 0
    private fun intruder(cx: Float, cy: Float, base: String) {
        for (k in 0 until 40) { val a = r.nextFloat() * 6.283f; val d = 170f + 90f * r.nextFloat(); val x = cx + cos(a) * d; val y = cy + sin(a) * d; if (!clear(x, y, 6f)) continue
            val b = Sailor(990021 + (next++ % 8), base, x, y, a + PI.toFloat(), true); b.asked = true; boats.removeAll { it.id == b.id }; boats.add(b); wants.addLast(b to floatArrayOf(x, y, cx, cy)); return }
    }
    /** seen off: you are close, or close enough with the lamps on */
    private fun seen(b: Sailor, px: Float, py: Float, loud: Boolean, ev: MutableList<Ev>): Boolean {
        val e = hypot(b.x - px, b.y - py); if (b.turned || b.gone || e > (if (loud) 34f else 17f)) { return false }
        b.warned += dt0; if (b.warned < (if (loud) 0.7f else 1.3f)) return false
        ev.add(Ev.Say("Tu", listOf("Polizia! Tornate indietro!", "Qui non si passa, girate!", "Allontanatevi subito!")[r.nextInt(3)])); ev.add(Ev.Say(if (kind == Kind.ESCORT) "Fotografo" else "Barca", (if (kind == Kind.ESCORT) PAPS else BACK).let { it[r.nextInt(it.size)] })); flee(b, px, py); return true
    }
    private fun guard(px: Float, py: Float, v: Float, loud: Boolean, ev: MutableList<Ev>) {
        todo = "Ferma chi si avvicina" + (if (!loud) " (la sirena aiuta)" else ""); bar = (1f - left / 100f).coerceIn(0f, 1f); barName = "Artificieri"; spawnT -= dt0
        if (spawnT <= 0f && left > 14f && boats.count { it.hot && !it.turned && !it.gone } < 3) { spawnT = 11f + 8f * r.nextFloat(); intruder(tx, ty, listOf("topa", "barchino", "lancia", "taxi")[r.nextInt(4)]) }
        for (b in boats) { seen(b, px, py, loud, ev); if (b.hot && !b.turned && !b.gone && hypot(b.x - tx, b.y - ty) < 24f) { score -= 0.28f; ev.add(Ev.Info("UNA BARCA È ENTRATA", "gli artificieri devono risalire", false)); left += 10f; flee(b, tx, ty) } }
        if (score < 0.25f) { fail("Troppe barche nella zona: operazione rinviata"); return }
        if (talk <= 0f && stepT > 20f) { talk = 30f; ev.add(Ev.Say(PatrolRadio.ROOM, if (left > 45f) "Gli artificieri sono sul fondo. Tenete duro." else "L'ordigno è imbragato, manca poco.")) }
        if (left <= 0f) { ev.add(Ev.Say(PatrolRadio.ROOM, "Ordigno in sicurezza, lo portano al largo. Ottimo lavoro.")); win(if (score > 0.99f) "Nessuna barca è passata" else "Ordigno rimosso") }
    }
    private fun escort(px: Float, py: Float, v: Float, loud: Boolean, ev: MutableList<Ev>) {
        val t = boats[0]; val e = hypot(t.x - px, t.y - py); tx = t.x; ty = t.y; toName = "Taxi scortato"; todo = if (e > 70f) "Torna vicino al taxi" else "Tieni lontani i fotografi"; barName = "Sicurezza"
        bar = (bar + (if (e > 70f) -0.032f else 0.012f) * dt0).coerceIn(0f, 1f); spawnT -= dt0
        if (spawnT <= 0f && boats.count { it.hot && !it.turned && !it.gone } < 2) { spawnT = 13f + 9f * r.nextFloat(); intruder(t.x, t.y, if (r.nextBoolean()) "barchino" else "lancia") }
        for (b in boats) if (b.hot && !b.turned && !b.gone) { seen(b, px, py, loud, ev); val g = hypot(b.x - t.x, b.y - t.y); b.t += dt0
            if (b.t > 6f && !b.asked && !b.turned && wants.isEmpty()) { b.t = 0f; b.asked = true; wants.addLast(b to floatArrayOf(b.x, b.y, t.x, t.y)) }     // they follow
            if (g < 15f && !b.turned) { bar -= 0.07f * dt0; if (talk <= 0f) { talk = 6f; ev.add(Ev.Say("Tassista", "Ci sono addosso! Toglietemeli di torno!")) } } }
        if (bar <= 0f) { fail("L'ospite ha annullato il viaggio"); return }
        val q = to!!; if (hypot(t.x - q.cx, t.y - q.cy) < 14f || t.route == null && stepT > 6f && !t.asked && t.gone) { score = 0.4f + 0.6f * bar; ev.add(Ev.Say("Ospite", listOf("Grazie mille! Il viaggio più tranquillo da mesi.", "Bravissimi. Il mio agente vi manda i biglietti!", "Thank you, officers. Very professional!")[r.nextInt(3)])); win("Ospite arrivato a ${q.name}") }
    }
    private fun swim(dt: Float, px: Float, py: Float, ph: Float, v: Float, ev: MutableList<Ev>) {
        if (step != Step.RESCUE) { for (s in swimmers) if (!s.aboard && step != Step.BRING) drift(s, dt, px, py); return }
        for (s in swimmers) { if (s.aboard) continue
            // alongside: within reach of either side of your boat, and slow
            val dx = s.x - px; val dy = s.y - py; val c = cos(ph); val q = sin(ph); val lx = c * dx + q * dy; val ly = -q * dx + c * dy; val by = abs(lx) < 5.2f && abs(ly) < 3.6f
            if (by && v < 1.7f || s.up > 0f) { s.hold += dt; if (s.hold > 0.7f) { if (s.up == 0f) ev.add(Ev.Splash(s.x, s.y)); s.up = min(1f, s.up + dt / 1.5f); if (s.aboard) { ev.add(Ev.Info("A BORDO", "$saved su ${swimmers.size}")); ev.add(Ev.Say("Naufrago", SAFE[r.nextInt(SAFE.size)])) } } }
            else { s.hold = max(0f, s.hold - dt); if (by && v > 4f && s.hold == 0f) { s.hold = -6f; score -= 0.15f; ev.add(Ev.Info("ATTENTO ALL'ELICA", "c'è gente in acqua!", false)) }; drift(s, dt, px, py) } }
    }
    private fun drift(s: Swimmer, dt: Float, px: Float, py: Float) { val nx = s.x + s.vx * dt; val ny = s.y + s.vy * dt; if (world.solid(nx, ny) > 0.3f) { s.vx = -s.vx; s.vy = -s.vy } else { s.x = nx; s.y = ny }; s.yaw += Pilot.wrap(atan2(py - s.y, px - s.x) - s.yaw) * min(1f, dt * 1.2f) }
    private fun sail(b: Sailor, dt: Float) {
        val w = b.route; if (b.gone) return
        if (w == null) { b.v = max(0f, b.v - 2.5f * dt); return }
        if (!b.hot && step != Step.SAIL) return
        val n = w.size / 2; val top = if (!b.hot) 4.6f else if (b.turned) 7f else if (kind == Kind.ESCORT) 7.5f else 5f
        while (b.seg < n - 2 && hypot(w[b.seg * 2 + 2] - b.x, w[b.seg * 2 + 3] - b.y) < 1.2f + b.v * 0.12f) b.seg++
        val gx = w[b.seg * 2 + 2]; val gy = w[b.seg * 2 + 3]; val d = hypot(gx - b.x, gy - b.y); val e = Pilot.wrap(atan2(gy - b.y, gx - b.x) - b.h); val rest = hypot(w[n * 2 - 2] - b.x, w[n * 2 - 1] - b.y)
        val goal = min(top, 1f + rest * 0.25f) * (1f - 0.7f * min(1f, abs(e) / 0.9f)); b.v += (goal - b.v).coerceIn(-4f * dt, 2.2f * dt); b.h += e * min(1f, dt * 2.8f); val m = min(b.v * dt, d); if (d > 1e-3f) { b.x += (gx - b.x) / d * m; b.y += (gy - b.y) / d * m }
        if (rest < 3f && b.seg >= n - 2) { b.route = null; if (b.turned || !b.hot) b.gone = b.turned || !b.hot && step == Step.SAIL }
    }
    val stars get() = if (step != Step.WON) 1 else (2.4f + 2.6f * score.coerceIn(0f, 1f)).roundToInt().coerceIn(2, 5)
    fun pay(levels: Int) = if (step != Step.WON) 0f else JobRules.eurHour / 3600f * (JobRules.parSeconds("polizia", metres, 0f) + HANDLING.getValue(kind)) * kind.worth * (0.6f + 0.5f * score.coerceIn(0f, 1f)) * (1f + 0.03f * levels)

    companion object {
        private val HANDLING = mapOf(Kind.FIRE to 80f, Kind.ROBBERY to 40f, Kind.ORGAN to 20f, Kind.LOST to 130f, Kind.BOMB to 110f, Kind.ESCORT to 60f, Kind.STAKEOUT to 60f, Kind.RACE to 30f)
        private val HELP = listOf("Aiuto! Qui!", "Non so nuotare bene!", "Fate presto, è gelata!", "C'è ancora qualcuno, guardate!", "Mi sentite? Aiuto!", "Non ce la faccio più!")
        private val SAFE = listOf("Grazie... grazie...", "È esploso il serbatoio, non ho capito niente.", "Avete visto mio fratello?", "Pensavo di non farcela.", "Mai stato così felice di vedere la polizia.")
        private val BACK = listOf("Ma io devo passare!", "Una bomba?! Giro, giro!", "Non lo sapevo, scusate!", "E adesso da dove passo?", "Va bene, va bene, torno indietro.")
        private val PAPS = listOf("Una foto sola!", "È il mio lavoro!", "Dai, solo il profilo!", "Va bene, ma l'ho già fotografato!")
        /** the next one: never the same twice running */
        fun pick(r: Random, night: Boolean, last: Kind?): Kind { val l = Kind.values().filter { it != last && (night || it.dark == 0) }; val d = l.filter { it.dark == 1 }; return if (d.isNotEmpty() && r.nextFloat() < 0.5f) d[r.nextInt(d.size)] else l[r.nextInt(l.size)] }
    }
}
