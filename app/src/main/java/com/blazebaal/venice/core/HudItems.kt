// Everything the HUD puts on the screen, once each: its name, the layouts and the jobs it belongs to, and where it stands when
// nobody has moved it. "Personalizza HUD" (ui/HudEditor) and the drawing (ui/Hud) both read this list, so a new button needs three
// lines and nothing else:
//   1. here:            HudItem("mira", "Mira", GUNS, POLICE) { corner(118f, 137f, 84f, 36f) }
//   2. to draw it:      Hud.at("mira") { r -> key(r, "MIRA") }          // r: its box, in the canvas's own coordinates
//   3. to touch it:     if (Hud.hit("mira", x, y)) ...
// Moving, size, opacity, hiding, left-handed and the separate layouts then work by themselves; layouts saved before the button
// existed give it its place here, or the nearest free one if the player has put something else there.
// Pure maths: the logic tests try every layout on every screen.
package com.blazebaal.venice.core

import kotlin.math.max
import kotlin.math.min

/** The four layouts. The game picks one by itself (ui/Hud.mode) */
enum class HudMode(val label: String, val short: String, val key: Char) { DRIVE("Alla guida", "GUIDA", 'D'), RIDE("Passeggero", "PASSEGGERO", 'R'), GUNS("Con le armi", "ARMI", 'G'), FOOT("A piedi", "A PIEDI", 'F'); val bit get() = 1 shl ordinal }

/** One thing on the HUD. [modes], [jobs]: bits; two things can only cover each other when they share a job. [home]: its box in px (l t r b), null: not in that layout by default (it can be added back) */
class HudItem(val id: String, val name: String, val modes: Int, val jobs: Int, /** the way back to the menus: never hidden, never faint, never out of reach */ val locked: Boolean = false,
              /** words and arrows over the picture, with nothing to press: they may lie over other things */ val loose: Boolean = false, /** a card many times a button's size: not made bigger than this */ val maxK: Float = 2f,
              /** ids of what is never on the screen together with it, by the rules of the game */ val never: String = "", val home: HudSpot.() -> FloatArray?)

/** What a home is worked out from: the screen, the layout, and how one steers (0 slider, 1 arrows, 2 wheel) */
class HudSpot(val lay: HudSafe.Layout, val mode: HudMode, val steer: Int) {
    val s get() = lay.s; val m get() = lay.margin; val w get() = lay.w; val h get() = lay.h; val police by lazy(LazyThreadSafetyMode.NONE) { PoliceBoxes(lay) }
    /** a box [bw] x [bh] dp whose middle is [x], [y] dp in from the bottom right corner (inside the margin): the right thumb's side */
    fun corner(x: Float, y: Float, bw: Float, bh: Float) = floatArrayOf(w - m - (x + bw / 2) * s, h - m - (y + bh / 2) * s, w - m - (x - bw / 2) * s, h - m - (y - bh / 2) * s)
    /** the same from the bottom left corner */
    fun left(x: Float, y: Float, bw: Float, bh: Float) = floatArrayOf(m + (x - bw / 2) * s, h - m - (y + bh / 2) * s, m + (x + bw / 2) * s, h - m - (y - bh / 2) * s)
    /** a key under the row of the police keys, [x] dp in from its end; the two that stand there go round the camera's hole together */
    fun under(x: Float): FloatArray { val t = police.siren[3] + 20 * s; val b = t + 32 * s; val e = w - m; val dx = HudSafe.shiftX(e - 78 * s, t, e, b, lay.cuts.filter { it[1] > 0f }, w, 4 * s); return floatArrayOf(e - (x + 78f) * s + dx, t, e - x * s + dx, b) }
    fun round(x: Float, y: Float, r: Float) = floatArrayOf(x - r * s, y - r * s, x + r * s, y + r * s)
}

object HudItems {
    const val DRIVE = 1; const val RIDE = 2; const val GUNS = 4; const val FOOT = 8; const val ANY = 15
    // when a thing can be on the screen
    const val POLICE = 1; const val AMBULANCE = 2; const val CARGO = 4; const val FISHING = 8; const val GONDOLA = 16; const val FREE = 32; const val ALL = 63
    /** A moment of the game, for the editor: what can be on the screen together then ([jobs], but for [without]) */
    class Scene(val label: String, val jobs: Int, without: String = "") { private val out = without.split(' ').toSet(); fun has(i: HudItem) = i.jobs and jobs != 0 && i.id !in out }
    private const val HELM = "leva timone motore trim lift luci"
    fun scenes(mode: HudMode) = when (mode) {
        HudMode.DRIVE -> drive; HudMode.RIDE -> ride; HudMode.GUNS -> guns; HudMode.FOOT -> foot }
    private val drive = listOf(Scene("Navigazione", FREE, "striscione"), Scene("Polizia", POLICE, "fuoco arresta freccia"), Scene("Rapina", POLICE, "azione freccia"), Scene("Ambulanza", AMBULANCE, "freccia"), Scene("Merci", CARGO, "freccia"), Scene("Pesca", FISHING, "striscione freccia"), Scene("Gondola", GONDOLA, "freccia"))
    private val ride = listOf(Scene("In barca con un amico", POLICE, "freccia"))
    private val guns = listOf(Scene("Al timone", POLICE, "arma esiti passi cabina lato entra freccia"), Scene("In barca con un amico", POLICE, "$HELM freccia"))
    private val foot = listOf(Scene("Sul ponte", POLICE, "azione nuota risali freccia"), Scene("Sul molo", POLICE, "faromano voce lato entra fuoco arresta passi cabina scendi nuota risali freccia"), Scene("In acqua", POLICE, "faromano voce lato entra azione fuoco arresta passi cabina scendi pausa camera lavori soldi tachimetro mappa danni striscione avvisi freccia sirena faro laser parla"), Scene("Pesca", FISHING, "tachimetro mappa danni carburante avvisi freccia"))

    private val list = ArrayList<HudItem>(); private val byId = HashMap<String, HudItem>()
    val all: List<HudItem> get() = list
    fun add(i: HudItem) { require(byId.put(i.id, i) == null) { "two HUD things are called ${i.id}" }; require(i.id.all { it.isLetterOrDigit() || it == '-' }) { "${i.id}: letters, figures and - only" }; list.add(i) }
    operator fun get(id: String) = byId[id]

    private const val MOTOR = ALL and GONDOLA.inv()
    init {
        // ---- always there
        add(HudItem("pausa", "Pausa e menu", ANY, ALL, locked = true) { round(w - m - 23 * s, m + 23 * s, 23f) })
        add(HudItem("camera", "Visuale", ANY, ALL) { round(w - m - 77 * s, m + 23 * s, 23f) })
        add(HudItem("lavori", "Lavori", ANY, ALL) { round(w - m - 131 * s, m + 23 * s, 23f) })
        // (with the job's banner up only the money is left of it, clear of the banner)
        add(HudItem("soldi", "Meteo, soldi, online", ANY, ALL, maxK = 1.5f, never = "striscione") { floatArrayOf(w - m - 212 * s, m + 54 * s, w - m, m + 82 * s) })
        add(HudItem("tachimetro", "Velocità", ANY, MOTOR) { floatArrayOf(m, m, m + 96 * s, m + 96 * s) })
        add(HudItem("mappa", "Minimappa", ANY, ALL) { floatArrayOf(m + 104 * s, m, m + 216 * s, m + 112 * s) })
        add(HudItem("carburante", "Carburante", DRIVE, FREE or FISHING) { lay.fuelPill() })
        add(HudItem("danni", "Danni", ANY, MOTOR) { lay.damage() })
        add(HudItem("taniche", "Taniche", DRIVE, FREE or FISHING) { lay.can() })
        add(HudItem("elica", "Elica fuori dall'acqua", DRIVE, FREE or FISHING) { lay.propOut() })
        add(HudItem("striscione", "Striscione del lavoro", ANY, ALL, maxK = 1.4f) { lay.banner(true, true, true).box })
        // (all the room it may take: a card hangs from its top, a line stands on its foot, for a moment; the small things beside the gauges live with that)
        add(HudItem("avvisi", "Radio e avvisi", ANY, MOTOR, maxK = 1.4f, never = "taniche elica paziente") { police.slot })
        add(HudItem("messaggi", "Messaggi", ANY, ALL, loose = true, maxK = 1.6f) { floatArrayOf(w / 2 - 110 * s, m + 88 * s, w / 2 + 110 * s, m + 110 * s) })
        add(HudItem("freccia", "Freccia del navigatore", DRIVE, ALL, loose = true, maxK = 1.8f) { floatArrayOf(w / 2 - 22 * s, m + 6 * s, w / 2 + 22 * s, m + 68 * s) })

        // ---- at the wheel. With the guns out the right thumb shoots: the throttle stays where it is, what it would have to reach over goes (it can be put back)
        val wheel = DRIVE or GUNS
        add(HudItem("leva", "Manetta", wheel, MOTOR) { floatArrayOf(w - m - 59 * s, h * 0.40f, w - m + 4 * s, h - m - 6 * s) })
        add(HudItem("timone", "Timone", wheel, MOTOR) { when (steer) { 0 -> floatArrayOf(m, h - m - 86 * s, m + 250 * s, h - m); 1 -> floatArrayOf(m + 4 * s, h - m - 72 * s, m + 160 * s, h - m); else -> floatArrayOf(m + 6 * s, h - m - 156 * s, m + 158 * s, h - m - 4 * s) } })
        add(HudItem("motore", "Motore", wheel, MOTOR) { if (mode == HudMode.GUNS) null else round(lay.engineC[0], lay.engineC[1], 22f) })
        add(HudItem("trim", "Trim", wheel, MOTOR) { if (mode == HudMode.GUNS) null else floatArrayOf(lay.trimUpC[0] - 23 * s, lay.trimUpC[1] - 21 * s, lay.trimUpC[0] + 23 * s, lay.trimDownC[1] + 21 * s) })
        add(HudItem("lift", "Power lift", wheel, MOTOR, never = "lampeggianti") { if (mode == HudMode.GUNS) null else floatArrayOf(lay.jackX - 23 * s, lay.trimUpC[1] - 21 * s, lay.jackX + 23 * s, lay.trimDownC[1] + 21 * s) })
        add(HudItem("luci", "Luci della barca", wheel, MOTOR) { if (mode == HudMode.GUNS) null else round(lay.jackX, lay.engineC[1], 20f) })
        add(HudItem("lavoro", "Ormeggia e benzina", DRIVE, MOTOR and POLICE.inv()) { val a = HudSafe.lane(lay); val c = (a[0] + a[1]) / 2; floatArrayOf(max(a[0], c - 96 * s), h - m - 88 * s, min(a[1], c + 96 * s), h - m) })

        // ---- police
        add(HudItem("azione", "Accosta, ferma, entra", DRIVE or RIDE or FOOT, POLICE, never = "fuoco arresta risali nuota") { val a = police.main; floatArrayOf(a[0], h - m - 134 * s, a[2], a[3]) })
        add(HudItem("sirena", "Sirena", ANY, POLICE) { police.siren })
        add(HudItem("faro", "Radio e faro", ANY, POLICE) { police.lamp })
        add(HudItem("laser", "Laser, lascia", ANY, POLICE) { police.scan })
        add(HudItem("parla", "Parla ai colleghi", ANY, POLICE) { police.talk })
        // the guns. Out: under the right thumb, on an arc round the corner it turns about, all of it lower and farther right than anything one shoots at. Not yet
        // out: one key, left of the trim
        add(HudItem("fuoco", "Fuoco (e estrai)", ANY, POLICE, never = "nuota risali") { if (mode == HudMode.GUNS) corner(118f, 60f, 100f, 100f) else if (mode == HudMode.DRIVE) corner(222f, 52f, 100f, 100f) else corner(76f, 60f, 100f, 100f) })
        add(HudItem("mira", "Mira", GUNS, POLICE) { corner(114f, 133f, 88f, 38f) })
        add(HudItem("ricarica", "Ricarica", GUNS, POLICE) { corner(202f, 26f, 58f, 44f) })
        add(HudItem("riponi", "Riponi l'arma", GUNS, POLICE) { corner(202f, 74f, 58f, 38f) })
        // what is fitted to it, two keys at a time: the lamp and the laser with the gun before you, the sight's mark and its nearer step with your eye at it
        add(HudItem("arma-light", "Torcia dell'arma", GUNS, POLICE, never = "timone leva motore trim lift luci arma-reticle arma-zoom") { corner(254f, 109f, 32f, 32f) }); add(HudItem("arma-laser", "Laser dell'arma", GUNS, POLICE, never = "timone leva motore trim lift luci arma-reticle arma-zoom") { corner(218f, 160f, 36f, 36f) })
        add(HudItem("arma-reticle", "Reticolo", GUNS, POLICE, never = "timone leva motore trim lift luci") { corner(254f, 109f, 32f, 32f) }); add(HudItem("arma-zoom", "Ingrandimento", GUNS, POLICE, never = "timone leva motore trim lift luci") { corner(218f, 160f, 36f, 36f) })
        add(HudItem("rastrelliera", "Armeria di bordo", DRIVE or RIDE or FOOT, POLICE, never = "nuota risali arresta") { if (mode == HudMode.DRIVE) left(290f, 24f, 80f, 38f) else if (mode == HudMode.FOOT) left(264f, 64f, 72f, 42f) else corner(236f, 154f, 84f, 34f) })
        add(HudItem("arma", "Cambia arma", GUNS, POLICE, never = "timone leva motore trim lift luci") { corner(202f, 120f, 72f, 38f) })
        add(HudItem("arresta", "Arresta, rianima", ANY, POLICE, never = "nuota risali") { if (mode == HudMode.DRIVE) (if (h < 340 * s) corner(333f, 48f, 110f, 92f) else corner(227f, 152f, 120f, 92f)) else corner(298f, 48f, 124f, 92f) })
        add(HudItem("estrai", "Prendi l'arma", DRIVE or RIDE or FOOT, POLICE, never = "nuota risali") { police.arm })
        // carried, and on your feet
        add(HudItem("entra", "Entra ed esci dalla cabina", RIDE or FOOT or GUNS, POLICE, never = "timone leva motore trim lift luci") { if (mode == HudMode.RIDE) left(34f, 74f, 68f, 36f) else left(196f, 64f, 56f, 42f) })
        add(HudItem("lato", "Cambia lato", RIDE or FOOT or GUNS, POLICE, never = "timone leva motore trim lift luci") { if (mode == HudMode.RIDE) left(108f, 74f, 68f, 36f) else left(196f, 20f, 56f, 40f) })
        add(HudItem("faromano", "Faro a mano", RIDE or FOOT, POLICE) { under(0f) })
        add(HudItem("esiti", "Leggi il controllo (chi copre)", GUNS, POLICE, never = "timone leva motore trim lift luci") { left(136f, 20f, 56f, 40f) })
        add(HudItem("voce", "Altoparlante", RIDE or FOOT, POLICE) { under(84f) })
        add(HudItem("bordo", "A bordo con…, scendi", RIDE, POLICE) { floatArrayOf(m, h - m - 50 * s, m + 214 * s, h - m) })
        add(HudItem("cabina", "Siediti, appoggiati, alzati", RIDE or FOOT or GUNS, POLICE, never = "timone leva motore trim lift luci") { if (mode == HudMode.RIDE) { if (w < 780 * s) left(182f, 69f, 68f, 34f) else left(260f, 25f, 80f, 46f) } else left(136f, 64f, 56f, 42f) })
        add(HudItem("scendi", "Scendi", FOOT, POLICE) { left(136f, 20f, 56f, 40f) })
        add(HudItem("passi", "Levetta per camminare", FOOT or GUNS, POLICE, never = "timone leva motore trim lift luci") { left(52f, 52f, 104f, 104f) })
        add(HudItem("nuota", "Nuota", FOOT, POLICE) { SwimBoxes(lay).pull })
        add(HudItem("risali", "Risali a bordo", FOOT, POLICE) { SwimBoxes(lay).out })

        // ---- the other jobs
        add(HudItem("lampeggianti", "Sirena dell'ambulanza", DRIVE, AMBULANCE) { if (mode == HudMode.DRIVE) HudSafe.siren(lay) else null })
        add(HudItem("paziente", "Il paziente", DRIVE, AMBULANCE, maxK = 1.5f) { HudSafe.vitals(lay, true) })
        add(HudItem("mulinello", "Mulinello", FOOT, FISHING) { FishBoxes(lay).reel })
        add(HudItem("canna", "Canna", FOOT, FISHING) { FishBoxes(lay).rod })
        add(HudItem("remo", "Remo", DRIVE, GONDOLA) { val t = min(120 * s, h * 0.34f); val x = w - m - 104 * s; val y = h - m - 54 * s - t; floatArrayOf(x - 62 * s, y - 38 * s, x + 62 * s, y + t + 42 * s) })
        add(HudItem("equilibrio", "Equilibrio", DRIVE, GONDOLA) { left(50f, 40f, 78f, 78f) })
        add(HudItem("approda", "Approda", DRIVE, GONDOLA) { floatArrayOf(w / 2 - 78 * s, h - m - 58 * s, w / 2 + 78 * s, h - m - 14 * s) })
    }
}
