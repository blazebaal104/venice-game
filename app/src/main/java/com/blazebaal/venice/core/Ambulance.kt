// The water ambulance's shift, as pure logic: the call (its code, the symptoms, the address, the time), the fast way
// there, the mooring, the rescue on foot (core/AmbulanceScene), the careful way to the hospital with the patient's
// condition and heart answering to every knock and hard turn, the hand-over, the marks and the pay.
//   CALL         the card: accepted by a tap, or by itself after a while
//   TO_PATIENT   siren, beacon at a fondamenta wide enough for the stretcher; MOOR_A, RESCUE
//   TO_HOSPITAL  the patient aboard; MOOR_B at the hospital's pontoon, HANDOVER, RESULT
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

/** the colour codes of the Italian emergency service. [drain]: condition lost on a run of normal length, untreated */
enum class TriageCode(val title: String, val color: Int, val slack: Float, val drain: Float, val start: Float, val heart: Float, val siren: Boolean) {
    WHITE("CODICE BIANCO", 0xFFF2F4F5.toInt(), 1.9f, 4f, 95f, 76f, false),
    GREEN("CODICE VERDE", 0xFF4CC97A.toInt(), 1.6f, 9f, 88f, 86f, true),
    YELLOW("CODICE GIALLO", 0xFFFFC83A.toInt(), 1.35f, 18f, 76f, 102f, true),
    RED("CODICE ROSSO", 0xFFFF4B3E.toInt(), 1.2f, 28f, 64f, 120f, true)
}

/** what is taken ashore first: the right one for the symptoms makes the patient better, a wrong one loses time */
enum class AmbKit(val title: String, /** after "serve" */ val say: String) {
    OXYGEN("OSSIGENO", "l'ossigeno"), HEART("MONITOR E DAE", "il monitor"), SPLINT("STECCHE E COLLARE", "il collare con le stecche"), BAG("BORSA MEDICA", "la borsa medica"),
    // for the harder calls: single things, two of them nearly right
    DEFIB("DEFIBRILLATORE", "il defibrillatore"), ECG("ELETTROCARDIOGRAMMA", "l'elettrocardiogramma"), PRESSURE("MISURA PRESSIONE", "il misuratore di pressione"), GLUCOSE("MISURA GLICEMIA", "il misuratore di glicemia"),
    COLLAR("COLLARE CERVICALE", "il collare cervicale"), ARM("STECCA PER BRACCIO", "la stecca per il braccio"), LEG("STECCA PER GAMBA", "la stecca per la gamba"), GAUZE("GARZE STERILI", "le garze sterili"),
    BANDAGE("BENDA COMPRESSIVA", "la benda compressiva"), ICE("GHIACCIO", "il ghiaccio"), PLASTER("CEROTTI", "i cerotti"), THERMO("TERMOMETRO", "il termometro"), BLANKET("COPERTA TERMICA", "la coperta termica");
    companion object { val COMMON = listOf(OXYGEN, HEART, SPLINT, BAG) }
}

class AmbCall(val code: TriageCode, val patient: String, val symptoms: String, val sitting: Boolean, val relatives: Int, val seed: Long, val trip: JobTrip, val kit: AmbKit = AmbKit.BAG, /** the heart has stopped */ val cpr: Boolean = false,
              /** a harder one: the two wrong things, both nearly right */ val near: List<AmbKit> = emptyList(), /** where the right one is not to be again (0..2, -1: anywhere) */ notAt: Int = -1) {
    val hard get() = near.isNotEmpty()
    /** three kits to choose from, the right one among them, anywhere */
    val kits: List<AmbKit> = Random(mix(seed)).let { r -> val l = if (hard) near.toMutableList() else AmbKit.COMMON.filter { it != kit }.toMutableList(); java.util.Collections.shuffle(l, r)
        val at = if (notAt in 0..2) (notAt + 1 + r.nextInt(2)) % 3 else r.nextInt(3); l.take(2).toMutableList().also { it.add(at, kit) } }
    val address get() = trip.a.name
    companion object {
        /** java's Random gives nearly the same first numbers for seeds that are near: they are scattered first */
        private fun mix(s: Long): Long { var z = s + -0x61c8864680b583ebL; z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L; z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L; return z xor (z ushr 31) }
        /** how many calls are harder ones */ const val HARD = 0.35f
        private class S(val code: TriageCode, val text: String, val sitting: Boolean, val kit: AmbKit, val mother: Boolean = false, val cpr: Boolean = false, val near: List<AmbKit> = emptyList())
        private val W = TriageCode.WHITE; private val G = TriageCode.GREEN; private val Y = TriageCode.YELLOW; private val R = TriageCode.RED
        private val OX = AmbKit.OXYGEN; private val DAE = AmbKit.HEART; private val SPL = AmbKit.SPLINT; private val BAG = AmbKit.BAG
        private val ALL = listOf(
            S(W, "Ha una caviglia gonfia, non riesce a camminare", true, SPL), S(W, "Deve fare un controllo in ospedale, cammina a fatica", true, BAG), S(W, "Mal di schiena forte, non riesce ad alzarsi", false, SPL),
            S(W, "Una medusa al Lido, ha il braccio arrossato", true, BAG),
            S(G, "Febbre alta da ieri e molta debolezza", true, BAG), S(G, "È scivolato sui gradini, gli fa male il polso", true, SPL), S(G, "Giramenti di testa, si è dovuto sedere", true, DAE), S(G, "Una caduta in casa, ha male a un'anca", false, SPL),
            S(G, "Una scottatura alla mano in cucina", true, BAG),
            S(Y, "Fa fatica a respirare", true, OX), S(Y, "È svenuto e si è ripreso, è ancora confuso", false, DAE), S(Y, "Una reazione allergica, ha il viso gonfio", true, BAG), S(Y, "Forte dolore alla pancia", false, BAG),
            S(Y, "Una crisi d'asma, lo spray non basta più", true, OX), S(Y, "È finito in acqua dalla riva, l'hanno tirato su: trema dal freddo", false, OX), S(Y, "Sta per nascere un bambino, le doglie sono vicine", false, BAG, true),
            S(R, "Non respira, il cuore si è fermato", false, DAE, cpr = true), S(R, "È caduto a terra all'improvviso, non respira", false, DAE, cpr = true),
            S(R, "Dolore al petto e sudore freddo", true, DAE), S(R, "Non risponde bene, parla a fatica", false, OX), S(R, "Ha perso i sensi, respira", false, DAE),
            S(R, "Il bambino sta nascendo adesso, bisogna correre", false, BAG, true),
            // the harder ones: read what happened, two of the three are close
            S(W, "Ha preso una storta alla mano, è solo un po' gonfia", true, AmbKit.ICE, near = listOf(AmbKit.PLASTER, AmbKit.COLLAR)), S(W, "Ha tremato tutta la notte, la fronte scotta", true, AmbKit.THERMO, near = listOf(AmbKit.GLUCOSE, AmbKit.BLANKET)),
            S(W, "Un graffio sul ginocchio, piccolo ma sanguina ancora un po'", true, AmbKit.PLASTER, near = listOf(AmbKit.LEG, AmbKit.ICE)),
            S(G, "Ha toccato una pentola bollente: la mano è già stata sotto l'acqua, ha una vescica", true, AmbKit.GAUZE, near = listOf(AmbKit.ICE, AmbKit.BANDAGE)), S(G, "È scivolato sul ponte, l'avambraccio è piegato male", true, AmbKit.ARM, near = listOf(AmbKit.COLLAR, AmbKit.BANDAGE)),
            S(G, "Un gradino saltato: la caviglia non regge il peso ed è storta", false, AmbKit.LEG, near = listOf(AmbKit.ARM, AmbKit.PLASTER)),
            S(Y, "È caduto dalle scale: ha male al collo e gli formicolano le mani", false, AmbKit.COLLAR, near = listOf(AmbKit.ARM, AmbKit.ICE)), S(Y, "È diabetico, non ha mangiato: suda, trema e parla confuso", true, AmbKit.GLUCOSE, near = listOf(AmbKit.THERMO, AmbKit.BLANKET)),
            S(Y, "Un taglio profondo al braccio, il sangue non si ferma", true, AmbKit.BANDAGE, near = listOf(AmbKit.PLASTER, AmbKit.ARM)), S(Y, "È rimasto un'ora in acqua fredda: è cosciente e trema forte", false, AmbKit.BLANKET, near = listOf(AmbKit.THERMO, AmbKit.PRESSURE)),
            S(R, "È a terra: non risponde e non respira", false, AmbKit.DEFIB, cpr = true, near = listOf(AmbKit.ECG, AmbKit.PRESSURE)), S(R, "Un peso sul petto che va fino al braccio, è sveglio e respira", true, AmbKit.ECG, near = listOf(AmbKit.DEFIB, AmbKit.ARM)),
            S(R, "Ha respirato il fumo di un incendio: tossisce e ha le labbra blu", true, OX, near = listOf(AmbKit.ECG, AmbKit.GAUZE)))
        private val WHO = listOf("Signore, %d anni", "Signora, %d anni")
        fun make(trip: JobTrip, seed: Long, notAt: Int = -1, /** what was wrong last time */ last: String = ""): AmbCall {
            val r = Random(seed); val u = r.nextFloat()
            // the worst codes are the rarest; a special call is always serious
            val code = if (trip.special) (if (u < 0.5f) Y else R) else if (u < 0.14f) W else if (u < 0.45f) G else if (u < 0.80f) Y else R
            val hard = r.nextFloat() < HARD; val s = ALL.filter { it.code == code && it.near.isNotEmpty() == hard && it.text != last && feminine(it.text) != last }.let { it[r.nextInt(it.size)] }
            val f = r.nextBoolean() || s.mother; val age = if (s.mother) 24 + r.nextInt(15) else 34 + r.nextInt(52)
            return AmbCall(code, WHO[if (f) 1 else 0].format(age), if (f) feminine(s.text) else s.text, s.sitting, 1 + r.nextInt(2), r.nextLong(), trip, s.kit, s.cpr, s.near, notAt).also { it.female = f }
        }
        private fun feminine(t: String) = t.replace("scivolato", "scivolata").replace("È diabetico", "È diabetica").replace("È rimasto", "È rimasta").replace("gli formicolano", "le formicolano").replace("è sveglio", "è sveglia").replace("È caduto", "È caduta").replace("gli fa male", "le fa male").replace("si è dovuto", "si è dovuta").replace("svenuto", "svenuta").replace("si è ripreso", "si è ripresa").replace("confuso", "confusa").replace("finito in acqua", "finita in acqua").replace("l'hanno tirato su", "l'hanno tirata su")
    }
    var female = false; private set
}

/** the patient: a condition 0..100 and a heart. [care] medical ladder 0..5, [soft] suspension ladder 0..5 */
class PatientState(val code: TriageCode, seed: Long, val care: Int, val soft: Int) {
    private val rnd = Random(seed)
    var condition = code.start + rnd.nextFloat() * 5f; private set
    val first = condition
    /** 0 calm .. 1 shaken: falls by itself in a few seconds; the heart, the monitor and the paramedic show it */
    var stress = 0f; private set
    var heart = code.heart; private set
    var oxygen = 98f; private set
    var knocks = 0; private set
    /** how much of the way was smooth, 0..1 */
    val smooth: Float get() = if (total < 1f) 1f else (1f - rough / total).coerceIn(0f, 1f)
    private var total = 0f; private var rough = 0f; private var beat = 0f; private var calm = 0f
    val careK get() = 1f - 0.12f * care
    val softK get() = 1f - 0.10f * soft
    val word get() = if (condition > 70f) "stabile" else if (condition > 40f) "sofferente" else if (condition > 15f) "grave" else "critico"

    /** the right kit was used: better at once, and it goes down more slowly from now on */
    var treated = false; private set
    fun treat() { treated = true; condition = min(98f, condition + 7f); stress *= 0.4f }
    /** the boat braked or jerked: [k] 0..1 this second */
    fun jolt(k: Float, dt: Float) { hurt(1.2f * k * dt * softK); stress = (stress + 0.55f * k * dt * softK).coerceIn(0f, 1f); rough += dt * k; calm = 0f }
    fun hurt(points: Float) { condition = (condition - points).coerceAtLeast(3f) }
    /** [side]: sideways push of the turn (m/s2); [impact]: a knock this frame (m/s); [slam]: a hard landing (0..) */
    fun update(dt: Float, side: Float, impact: Float, slam: Float, par: Float) {
        total += dt
        hurt(code.drain / max(40f, par) * dt * careK * (if (treated) 0.8f else 1f))
        val turn = (abs(side) - 4.5f).coerceAtLeast(0f)
        if (turn > 0f) { hurt(turn * 0.28f * dt * softK); stress += turn * 0.16f * dt * softK; rough += dt }
        if (slam > 0.35f) { hurt(slam * 1.1f * dt * softK); stress += slam * 0.5f * dt * softK; rough += dt * 0.7f }
        if (impact > 1.8f) { hurt(min(18f, impact * 1.9f) * softK); stress += impact * 0.12f * softK; knocks++; rough += 4f; calm = 0f }
        stress = (stress - dt * (0.10f + 0.02f * care)).coerceIn(0f, 1f)
        // a gentle hand on the wheel lets the crew work: the patient picks up, never above how they were found
        calm = if (stress < 0.15f) calm + dt else 0f
        if (calm > 5f && condition < first) condition = min(first, condition + (0.10f + 0.06f * care) * dt)
        val h = code.heart + 34f * stress + (100f - condition) * 0.18f; heart += (h - heart) * min(1f, dt * 0.9f)
        val o = 98.5f - (100f - condition) * 0.09f - 2.5f * stress; oxygen += (o - oxygen) * min(1f, dt * 0.4f)
        beat = (beat + dt * heart / 60f) % 1000f
    }
    val beats get() = beat
    companion object {
        private fun g(x: Float, m: Float, w: Float): Float { val d = (x - m) / w; return exp(-d * d) }
        /** one heartbeat on the monitor: [p] 0..1 through the beat, the usual P, QRS, T */
        fun ecg(p: Float): Float = 0.13f * g(p, 0.18f, 0.028f) - 0.12f * g(p, 0.275f, 0.011f) + 1.0f * g(p, 0.30f, 0.013f) - 0.26f * g(p, 0.328f, 0.013f) + 0.27f * g(p, 0.55f, 0.055f)
    }
}

/** which fondamente the stretcher can be used on, and how the boat lies there */
object AmbPlaces {
    /** the fitted point if the boat can lie there either way round and there is room behind the edge, else null */
    fun fit(p0: CallPoint, world: WorldMap): CallPoint? {
        val p = CallPoint.fit(p0, world); if (p.kind != 0) return null
        val tx = -p.ny; val ty = p.nx
        // the boat's whole length to either side of the patient, open water; the way out too
        for (k in -17..17) for (o in floatArrayOf(1.0f, 1.5f, 2.2f, 3.0f)) if (world.solid(p.x + tx * k * 0.5f + p.nx * o, p.y + ty * k * 0.5f + p.ny * o) > 0.5f) return null
        // the quay: hard ground, clear of houses, as deep as the stretcher and its carriers
        val t = AmbulanceScene.DEPTH
        for (a in floatArrayOf(-2.3f, -1.2f, 0f, 1.2f, 2.3f)) { var d = 0.5f; while (d <= t) { val x = p.x + tx * a - p.nx * d; val y = p.y + ty * a - p.ny * d
            if (world.solid(x, y) < 0.5f || housed(x, y, world)) return null; d += 0.5f } }
        return p
    }
    /** inside a building's outline, or within a hand of its wall */
    fun housed(x: Float, y: Float, world: WorldMap): Boolean {
        val (ti, tj) = world.tileCoords(x, y)
        for (j in tj - 1..tj + 1) for (i in ti - 1..ti + 1) { val t = world.tile(i, j) ?: continue; val lx = x - t.ox; val ly = y - t.oy
            for (b in t.buildings) { val n = b.ringSizes.firstOrNull() ?: continue; val q = b.xy; var x0 = 1e9f; var x1 = -1e9f; var y0 = 1e9f; var y1 = -1e9f
                for (k in 0 until n) { x0 = min(x0, q[k * 2]); x1 = max(x1, q[k * 2]); y0 = min(y0, q[k * 2 + 1]); y1 = max(y1, q[k * 2 + 1]) }
                if (lx < x0 - 0.3f || lx > x1 + 0.3f || ly < y0 - 0.3f || ly > y1 + 0.3f) continue
                var inside = false; var k = 0; var m = n - 1
                while (k < n) { val ax = q[k * 2]; val ay = q[k * 2 + 1]; val bx = q[m * 2]; val by = q[m * 2 + 1]
                    if ((ay > ly) != (by > ly) && lx < (bx - ax) * (ly - ay) / (by - ay) + ax) inside = !inside
                    val l2 = (bx - ax) * (bx - ax) + (by - ay) * (by - ay); val u = if (l2 < 1e-6f) 0f else (((lx - ax) * (bx - ax) + (ly - ay) * (by - ay)) / l2).coerceIn(0f, 1f)
                    if (hypot(ax + (bx - ax) * u - lx, ay + (by - ay) * u - ly) < 0.3f) return true
                    m = k++ }
                if (inside) return true } }
        return false
    }
    /** how the boat lies at [p] when it comes in heading [h]: its middle and heading, which side the quay is on, how far
     *  its edge is and how high */
    class Berth(val x: Float, val y: Float, val h: Float, val side: Float, val edge: Float, val z: Float)
    fun berth(p: CallPoint, h: Float): Berth {
        val tx = -p.ny; val ty = p.nx; val f = if (cos(h) * tx + sin(h) * ty >= 0f) 1f else -1f
        val hx = tx * f; val hy = ty * f; val th = atan2(hy, hx)
        val side = if ((-hy) * (-p.nx) + hx * (-p.ny) > 0f) 1f else -1f
        val ponton = p.kind == 1; val off = if (ponton) 1.25f else AmbBoat.HALF_BEAM + 0.2f
        // the stern gate goes in front of the patient; at the pontoon in front of its gangway
        val along = if (ponton && !p.midX.isNaN()) (p.midX - p.x) * tx + (p.midY - p.y) * ty else 0f
        val gate = AmbBoat.WAY_X + (if (ponton) 0f else AmbulanceScene.PATIENT_DX)
        return Berth(p.x + tx * along + p.nx * off - hx * gate, p.y + ty * along + p.ny * off - hy * gate, th, side, if (ponton) off + 0.35f else off, if (ponton) Ground.DECK else Ground.QUAY)
    }
}

class Ambulance(private val world: WorldMap, seed: Long) {
    enum class Phase { IDLE, CALL, TO_PATIENT, MOOR_A, RESCUE, TO_HOSPITAL, MOOR_B, HANDOVER, RESULT }
    sealed class Ev {
        class Info(val text: String, val sub: String = "", val good: Boolean = true) : Ev()
        class Say(val text: String) : Ev()
        /** the radio: the dispatcher, or [me] answering */
        class Radio(val text: String, val me: Boolean = false) : Ev()
        class Dock(val kind: Int) : Ev()          // 0 alongside, 1 a bump, 2 cast off
        class Paid(val eur: Float, val stars: Int) : Ev()
        object Doors : Ev()
    }
    /** the last call's marks, for the card at the end */
    class Result(val call: AmbCall, val condition: Float, val before: Float, val smooth: Float, val knocks: Int, val seconds: Float, val allowed: Float, val stars: Int, val eur: Float,
        /** the pay, piece by piece: the call, the patient's condition, the smooth ride, on time */
        val base: Float, val forCare: Float, val forRide: Float, val forTime: Float, val response: Float, val kitRight: Boolean)

    private val rnd = Random(seed)
    var phase = Phase.IDLE; private set
    var call: AmbCall? = null; private set
    var state: PatientState? = null; private set
    var result: Result? = null; private set
    var scene: AmbulanceScene? = null; private set
    /** the moored boat's place, NaN while there is none: x, y, heading (the scene's frame) */
    val berth = floatArrayOf(Float.NaN, 0f, 0f)
    var hint = ""; private set
    val auto = FloatArray(3); var held = false; private set
    val lines = FloatArray(6); var lineT = 0f; private set; var linesOn = false; private set; var side = 1f; private set
    /** seconds of this phase; of the drive now on, and what it should take */
    var t = 0f; private set; var clock = 0f; private set; var allowed = 1f; private set
    /** the scene runs faster while this is held */
    var hurry = false
    /** the scene's own clock: people, stretcher, doors and bodies all go by it (render/AmbulanceArt takes the same steps) */
    val pace = SceneClock(3f)
    /** the crew works the switches: the blue lights, the siren (the siren brings the lights on with it) */
    var siren = false; set(v) { field = v; if (v) beacons = true }
    var beacons = false; set(v) { field = v; if (!v) siren = false }
    /** the kit taken ashore, null: none chosen yet */
    var kit: AmbKit? = null; private set
    private var kitAt = -1; private var kitAt1 = -1
    val choosing get() = phase == Phase.RESCUE && kit == null && t in KIT_FROM..KIT_TO
    fun choose(i: Int) { val c = call ?: return; if (!choosing) return; val k = c.kits.getOrNull(i) ?: return; kit = k; if (k == c.kit) state?.treat() else state?.hurt(2f)
        said.add(Ev.Say(if (k == c.kit) "Giusto, è quello che serve" else "Non è questo: serve ${c.kit.say}, vado io")) }
    private val said = ArrayList<Ev>(); private var update1 = -1f; private var slowT = 0f; private var acc = 0f; private var prevV = 0f; private var askedT = 0f; private var response = 0f
    var careLevel = 0; var softLevel = 0; var levels = 0
    var done = 0; private set
    private var time = 0f; private var par = 60f; private var late = false; private var sayT = 0f; private var opened = false
    private var sx = 0f; private var sy = 0f; private var sh = 0f; private var nx = 0f; private var ny = 1f; private var moorDur = 2f
    private var pushT = -1f; private var tied = 0f; private var lastV = 0f; private var tailT = -1f; private val g = FloatArray(3)

    val target: CallPoint? get() = when (phase) { Phase.CALL, Phase.TO_PATIENT, Phase.MOOR_A, Phase.RESCUE -> call?.trip?.a; Phase.TO_HOSPITAL, Phase.MOOR_B, Phase.HANDOVER -> call?.trip?.b; else -> null }
    val driving get() = phase == Phase.TO_PATIENT || phase == Phase.TO_HOSPITAL
    val canMoor get() = driving && hint.isEmpty()
    /** the patient is on the stretcher in the cabin */
    val loaded get() = phase == Phase.TO_HOSPITAL || phase == Phase.MOOR_B
    val sirenOn get() = siren && (driving || phase == Phase.IDLE || phase == Phase.CALL || phase == Phase.RESULT)
    val left get() = allowed - clock

    fun assign(trip: JobTrip) {
        // the right kit is never three times running in the same place, nor the same case twice
        val c = AmbCall.make(trip, rnd.nextLong(), if (kitAt == kitAt1) kitAt else -1, call?.symptoms ?: ""); call = c; kitAt1 = kitAt; kitAt = c.kits.indexOf(c.kit); state = PatientState(c.code, c.seed, careLevel, softLevel)
        clock = 0f; allowed = 25f + JobRules.parSeconds("ambulanza", trip.toA, 0f) * c.code.slack; late = false; kit = null; update1 = allowed * (0.30f + 0.2f * rnd.nextFloat()); slowT = 0f; askedT = 0f; response = 0f
        result = null; go(Phase.CALL); shore(true, trip.a)
        said.add(Ev.Radio("Centrale a idroambulanza: ${c.code.title.lowercase()}. ${c.symptoms}. ${c.address}."))
    }
    fun accept() { if (phase == Phase.CALL) { go(Phase.TO_PATIENT); said.add(Ev.Radio("", true)) } }
    private fun go(p: Phase) { phase = p; t = 0f; hint = if (driving) "Avvicinati al punto" else "" }

    /** the people waiting ashore, in place before the boat is: the berth is worked out for the way it is most likely to lie */
    private fun shore(rescue: Boolean, p: CallPoint, h: Float = atan2(p.nx, -p.ny)) {
        val b = AmbPlaces.berth(p, h); berth[0] = b.x; berth[1] = b.y; berth[2] = b.h; side = b.side; tailT = -1f
        val c = call!!; scene = AmbulanceScene(rescue, b.side, b.edge, b.z, false, c.relatives, careLevel >= 4 || c.code == TriageCode.RED, rescue && c.cpr); scene!!.waiting(0f)
    }

    /** [side]: the sideways push of the turn, m/s2; [slam] a hard landing on the water */
    fun update(dt: Float, x: Float, y: Float, h: Float, v: Float, push: Float, impact: Float, slam: Float): List<Ev> {
        val working = phase == Phase.RESCUE || phase == Phase.HANDOVER; val sec = pace.tick(dt, hurry && working)
        val ev = ArrayList<Ev>(2); time += sec; lastV = v; val s = state; val c = call
        if (said.isNotEmpty()) { ev.addAll(said); said.clear() }
        if (dt > 1e-4f) acc += ((v - prevV) / dt - acc) * min(1f, dt * 5f); prevV = v
        if (pendingDock >= 0) { ev.add(Ev.Dock(pendingDock)); pendingDock = -1 }
        held = false
        if (pushT >= 0f) {
            pushT += dt; val k = (pushT / Mooring.PUSH_S).coerceIn(0f, 1f); val o = Mooring.pushOff(k)
            hold(from[0] + nx * o[0], from[1] + ny * o[0], from[2] - side * o[1]); if (k >= 1f) pushT = -1f
        }
        // the doctors walk off while you are already on your way
        if (tailT >= 0f) { tailT += sec; val sc = scene; if (sc == null || sc.rescue || tailT > sc.tail) tailT = -1f else sc.at(sc.duration + tailT, time) }
        t += if (working) sec else dt
        when (phase) {
            Phase.IDLE -> {}
            Phase.CALL -> { clock += dt; scene?.waiting(time); if (t > CALL_S) accept() }
            Phase.TO_PATIENT -> {
                clock += dt; hint = moorHint(x, y, h, v, c!!.trip.a)
                if (!late && clock > allowed) { late = true; s!!.hurt(6f); ev.add(Ev.Info("Sei in ritardo", "il paziente peggiora", false)) }
                // the siren is the crew's to switch on: a word if it's needed and still off
                if (c!!.code.siren && !siren && askedT >= 0f) { askedT += dt; if (askedT > 5f) { askedT = -1f; ev.add(Ev.Info("Accendi lampeggianti e sirena", "le barche si spostano quando ti sentono")) } }
                if (update1 > 0f && clock > update1) { update1 = -1f
                    if (c.code >= TriageCode.YELLOW && rnd.nextFloat() < 0.5f) { s!!.hurt(4f); ev.add(Ev.Radio("Attenzione, il paziente è peggiorato. Fate presto.")) }
                    else ev.add(Ev.Radio(if (rnd.nextBoolean()) "Vi aspettano sulla fondamenta, vi fanno segno loro." else "I parenti sono con il paziente, condizioni stabili.")) }
                scene?.waiting(time)
            }
            Phase.TO_HOSPITAL -> {
                clock += dt; hint = moorHint(x, y, h, v, c!!.trip.b); val b = s!!.condition
                s.update(dt, push, impact, slam, par); sayT -= dt
                // a hard stop throws the stretcher about; dawdling with a serious patient costs too
                val brake = ((-acc - 4.5f) / 5f).coerceIn(0f, 1f); if (brake > 0f && t > 1f) s.jolt(brake, dt)
                val near = hypot(c.trip.b.cx - x, c.trip.b.cy - y) < 90f
                slowT = if (c.code >= TriageCode.YELLOW && t > 8f && abs(v) < 3f && !near) slowT + dt else 0f; if (slowT > 5f) s.hurt(0.4f * dt)
                if (sayT <= 0f) {
                    val w = if (impact > 1.8f) "Piano! Il paziente ha sentito il colpo" else if (abs(push) > 6.5f) "Più dolce in curva, per favore" else if (b > 40f && s.condition <= 40f) "Sta peggiorando, dobbiamo arrivare" else if (slam > 0.8f) "Prendila più piano sull'onda" else if (brake > 0.5f) "Frena più dolce, la barella si muove" else if (slowT > 6f) "Non possiamo andare così piano, muoviamoci" else null
                    if (w != null) { ev.add(Ev.Say(w)); sayT = 9f }
                }
                if (hospT > 0f) { hospT -= dt; if (hospT <= 0f) ev.add(Ev.Radio("Ricevuto. Il pronto soccorso è avvisato, vi aspettano al pontile.")) }
                if (tailT < 0f) scene?.underWay(true, s.stress, time)
            }
            Phase.MOOR_A, Phase.MOOR_B -> {
                val k = (t / moorDur).coerceIn(0f, 1f); Mooring.glide(k, sx, sy, sh, berth[0], berth[1], berth[2], nx, ny, g); hold(g[0], g[1], g[2])
                lineT = ((k - 0.5f) * 2f).coerceIn(0f, 1f); scene?.waiting(time)
                if (phase == Phase.MOOR_B) s!!.update(dt, 0f, 0f, 0f, par)
                if (k >= 1f) { tied = 0f; opened = false; go(if (phase == Phase.MOOR_A) Phase.RESCUE else Phase.HANDOVER) }
            }
            Phase.RESCUE, Phase.HANDOVER -> {
                tied += dt; val w = Mooring.sway(tied); hold(berth[0] + nx * w[0], berth[1] + ny * w[0], berth[2] + w[1] * side)
                val sc = scene!!; sc.at(min(t, sc.duration), time)
                if (!opened && sc.doors > 0.02f) { opened = true; ev.add(Ev.Doors) } else if (opened && sc.doors < 0.02f) { opened = false; ev.add(Ev.Doors) }
                if (t >= sc.duration) {
                    linesOn = false; lineT = 0f; berth.copyInto(from); pushT = 0f; ev.add(Ev.Dock(2))
                    if (phase == Phase.RESCUE) {
                        ev.add(Ev.Radio(ABOARD[rnd.nextInt(ABOARD.size)]))
                        clock = 0f; par = JobRules.parSeconds("ambulanza", c!!.trip.run, 0f); allowed = 25f + par * c.code.slack; go(Phase.TO_HOSPITAL); shoreLater = true
                        ev.add(Ev.Info("Paziente a bordo", "all'Ospedale Civile, senza scossoni")); hospT = 7f
                    } else { tailT = 0f; ev.add(pay()); go(Phase.RESULT) }
                }
            }
            Phase.RESULT -> if (t > RESULT_S) close()
        }
        return ev
    }
    private var hospT = 0f
    private val from = FloatArray(3); private var pendingDock = -1; private var shoreLater = false
    private fun hold(x: Float, y: Float, h: Float) { auto[0] = x; auto[1] = y; auto[2] = h; held = true }
    /** the result has been read */
    fun close() { if (phase == Phase.RESULT && pushT < 0f) { phase = Phase.IDLE; t = 0f } }

    /** near the hospital the doctors come out: their scene replaces the empty quay behind (the crew's seats stay the same) */
    fun hospitalNear(): Boolean { if (!shoreLater || phase != Phase.TO_HOSPITAL) return false; shoreLater = false; shore(false, call!!.trip.b); return true }

    /** what the call pays: its normal time at the job's hourly rate, 0.8 .. 1.2 for how it went */
    private fun pay(): Ev {
        val c = call!!; val s = state!!; val onTime = !late && clock <= allowed; val kept = (s.condition / s.first).coerceIn(0f, 1f)
        val mark = 0.55f * kept + 0.25f * s.smooth + 0.20f * (if (onTime) 1f else 0f)
        val skill = if (s.condition < 15f) 0.6f else 0.8f + 0.4f * mark
        val work = 36f + AmbulanceScene(true, 1f, 1.5f, 1.1f, false, 1, false).duration + scene!!.duration
        var eur = JobRules.pay("ambulanza", c.trip.toA + c.trip.run, work, skill) * (1f + 0.03f * levels)
        if (c.trip.special) eur *= JobRules.ranges["ambulanza"]?.specialPay ?: 1f
        val stars = if (s.condition < 15f) 1 else (1 + (mark * 4.4f).toInt()).coerceIn(1, 5)
        val one = eur / skill; val low = s.condition < 15f; fun part(k: Float) = if (low) 0f else one * 0.4f * k
        done++; result = Result(c, s.condition, s.first, s.smooth, s.knocks, clock, allowed, stars, eur, if (low) eur else one * 0.8f, part(0.55f * kept), part(0.25f * s.smooth), part(if (onTime) 0.20f else 0f), response, kit == c.kit)
        said.add(Ev.Radio(if (stars >= 4) "Ottimo lavoro, equipaggio. Tornate disponibili." else if (stars >= 2) "Ricevuto, paziente consegnato. Restate in ascolto." else "Il paziente è arrivato molto grave. Ne parliamo in base."))
        return Ev.Paid(eur, stars)
    }

    private fun verdict(h: Float, v: Float, p: CallPoint) = if (hypot(p.nx, p.ny) < 0.5f) (if (abs(v) > Mooring.SLOPPY_SPEED) Mooring.Verdict.TOO_FAST else Mooring.Verdict.CLEAN) else Mooring.judge(h, v, p.nx, p.ny)
    private fun moorHint(x: Float, y: Float, h: Float, v: Float, p: CallPoint): String {
        // the one rule of every job: alongside, slow and close (Mooring.missing)
        return Mooring.missing(p.x, p.y, p.nx, p.ny, x, y, h, v, "Avvicinati al punto")
    }
    /** the player pressed ORMEGGIA */
    fun moor(x: Float, y: Float, h: Float): Boolean {
        val p = target ?: return false; if (!canMoor) return false
        // asked again with the boat as it is now: the button was drawn a moment ago
        hint = moorHint(x, y, h, lastV, p); if (hint.isNotEmpty()) return false
        val vd = verdict(h, lastV, p); shore(phase == Phase.TO_PATIENT, p, h); shoreLater = false
        sx = x; sy = y; sh = h; nx = p.nx; ny = p.ny; moorDur = Mooring.glideTime(x, y, berth[0], berth[1], lastV); pushT = -1f
        val hx = cos(berth[2]); val hy = sin(berth[2]); val posts = ArrayList<FloatArray>(); world.posts(p.x, p.y, 14f, posts)
        val e = AmbPlaces.berth(p, h)
        Mooring.lines(berth[0] + hx * 3.6f, berth[1] + hy * 3.6f, berth[0] - hx * 3.1f, berth[1] - hy * 3.1f, p.x, p.y, p.nx, p.ny, e.z, posts).copyInto(lines); linesOn = true; lineT = 0f
        pendingDock = if (vd == Mooring.Verdict.SLOPPY) 1 else 0
        if (vd == Mooring.Verdict.SLOPPY && loaded) state?.hurt(4f); if (phase == Phase.TO_PATIENT) response = clock
        go(if (phase == Phase.TO_PATIENT) Phase.MOOR_A else Phase.MOOR_B); return true
    }
    fun stop() { pace.reset(); siren = false; beacons = false; said.clear(); phase = Phase.IDLE; held = false; linesOn = false; pushT = -1f; scene = null; call = null; state = null }

    companion object { const val CALL_S = 12f; const val RESULT_S = 12f; const val KIT_FROM = 0.6f; const val KIT_TO = 15f
        /** the dispatcher knows you have them aboard: you never speak */
        private val ABOARD = listOf("Ok, confermato, paziente preso in carico. Dirigetevi verso l'Ospedale Civile.", "Perfetto, paziente a bordo. Al Civile vi aspettano.", "Vi vediamo in movimento: paziente in custodia, andate al pronto soccorso.",
            "Confermato, il paziente è con voi. Rotta sull'Ospedale Civile.", "Bene così, paziente dentro. Portatelo al Civile senza scossoni.", "Ricevuta la posizione, paziente imbarcato. Il pronto soccorso è avvisato.") }
}
