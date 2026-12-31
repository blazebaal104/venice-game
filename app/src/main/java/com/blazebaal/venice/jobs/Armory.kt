// What hangs in your locker: the weapons you own, what is fitted to each, the one you carry besides the pistol, what is locked and why (core/Weapons has the numbers). Bought with the
// jobs' money once your rank allows it, at the station's armoury or in the Jobs page (ui/ArmoryPage). And the gun in your hand when no robbery is on: drawn, put away, changed, aimed;
// the safety stays on until there is something to shoot at (jobs/RaidRun, jobs/ArmedRun). What you carry is told to the others, so they see it, and the empty place in the rack.
package com.blazebaal.venice.jobs

import android.content.Context
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.ui.Controls
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.GameState

object Armory {
    private val owned = java.util.concurrent.CopyOnWriteArraySet<String>(listOf("pistol")); private val fit = java.util.concurrent.ConcurrentHashMap<String, String>(); private var read = false; private var prefs: android.content.SharedPreferences? = null
    /** the weapon you go out with besides the pistol, null: only that */ @Volatile var long: Arm? = null; private set
    val rank get() = Weapons.rank(RaidRun.arrests); val rankName get() = Weapons.RANKS[rank].first; /** arrests still to the next one, 0: there is none */ val toNext get() = Weapons.RANKS.getOrNull(rank + 1)?.let { it.second - RaidRun.arrests } ?: 0
    fun load(c: Context) { if (read) return; read = true; try { c.assets.open("jobs/gun/weapons.txt").bufferedReader().use { Weapons.read(it.readText()) } } catch (e: java.io.FileNotFoundException) { } catch (e: Exception) { android.util.Log.e("Venice", "weapons", e) }; try { c.assets.open("jobs/gun/custom.json").bufferedReader().use { GunLook.read(it.readText()) } } catch (e: Exception) { android.util.Log.e("Venice", "finishes", e) }; app = c.applicationContext
        val p = c.getSharedPreferences("venice", Context.MODE_PRIVATE); prefs = p; p.getString("arm_owned", "")!!.split(',').filter { it.isNotEmpty() }.let { owned.addAll(it) }; for (q in p.getString("arm_fit", "")!!.split(',')) { val i = q.indexOf(':'); if (i > 0) fit[q.substring(0, i)] = q.substring(i + 1) }; long = Arm.values().firstOrNull { it.id == p.getString("arm_long", "") }?.takeIf { it.long }
        gifts() }
    private fun save() { prefs?.edit()?.putString("arm_owned", owned.joinToString(","))?.putString("arm_fit", fit.entries.joinToString(",") { it.key + ":" + it.value })?.putString("arm_long", long?.id ?: "")?.apply(); told = false }
    /** what used to come with the arrests by itself is still yours without paying */
    fun gifts() { val g = listOf(RaidRun.Part.SCOPE to "optic_scope4", RaidRun.Part.LIGHT to "side_light", RaidRun.Part.MAGAZINE to "mag_ext", RaidRun.Part.GRIP to "under_grip"); var n = false; for ((p, id) in g) if (RaidRun.fitted(p) && Weapons.att(id) != null && owned.add(id)) { n = true; val a = Weapons.att(id)!!; if (Arm.RIFLE in a.on && fit["rifle/${a.slot.id}"] == null) fit["rifle/${a.slot.id}"] = id }; if (n) save() }
    /** what comes with the job and hasn't to be paid for */ fun has(id: String) = id in owned || id == GunLook.FACTORY.own
    private var app: Context? = null; /** for the pictures of the sights and of the keys (ui/GunPics) */ val context get() = app
    // ---- the finish of each weapon (core/GunLook)
    fun skin(arm: Arm): String = fit["${arm.id}/skin"]?.takeIf { has("skin_$it") } ?: ""
    fun paint(arm: Arm, s: GunLook.Skin) { if (!has(s.own)) return; if (s === GunLook.skins[0]) fit.remove("${arm.id}/skin") else fit["${arm.id}/skin"] = s.id; save(); Audio.event(Audio.EV_GUN, 0.7f, Float.NaN, Float.NaN, 2f) }
    // ---- what is fitted, at work: its lamp and its laser each with their own switch, what one sees through the sight, how near it brings things
    @Volatile var lightOn = true; @Volatile var laserOn = true; @Volatile var reticleOn = true; private val steps = java.util.concurrent.ConcurrentHashMap<String, Int>()
    /** the sight in front of the eye, null: the iron ones it came with */ fun sightOf(arm: Arm): GunLook.Sight? = fittedIn(arm, Weapons.Slot.OPTIC)?.let { GunLook.sights[it.id] }
    fun zoomNow(g: Sidearm): Float { val s = sightOf(g.arm) ?: return g.st.zoom; return s.steps[(steps[s.id] ?: (s.steps.size - 1)).coerceIn(0, s.steps.size - 1)] }
    /** seconds until it is at the eye */ fun toEye(arm: Arm) = (sightOf(arm)?.ads ?: 140) / 1000f
    /** the keys that go with what is on [arm] now */ fun keys(arm: Arm): List<GunLook.Key> { val f = fitted(arm); return GunLook.keys.filter { k -> f.any { it.id in k.on } } }
    fun lit(k: GunLook.Key, arm: Arm) = when (k.action) { "light" -> lightOn; "laser" -> laserOn; "reticle" -> reticleOn; else -> sightOf(arm)?.let { (steps[it.id] ?: (it.steps.size - 1)) == it.steps.size - 1 } == true }
    fun press(k: GunLook.Key, arm: Arm) { when (k.action) { "light" -> lightOn = !lightOn; "laser" -> laserOn = !laserOn; "reticle" -> reticleOn = !reticleOn; "zoom" -> sightOf(arm)?.let { steps[it.id] = ((steps[it.id] ?: (it.steps.size - 1)) + 1) % it.steps.size } }; Audio.event(Audio.EV_GUN, 0.35f, Float.NaN, Float.NaN, 13f) }
    /** the armoury's wall in a station's armoury: x, y (its plan's), which way it faces (rad); null: not in these rooms */
    fun wallOf(plan: String): FloatArray? = when (plan) { "hq" -> floatArrayOf(27.30f, -6.27f, 0f); "sl" -> floatArrayOf(15.65f, -4.40f, Math.PI.toFloat() / 2f); else -> null }
    /** why it can't be had yet, "" it can */
    fun locked(rk: Int, price: Int): String = if (rank < rk) "Serve il grado ${Weapons.RANKS[rk].first}" else if (Jobs.cents < price * 100L) "Ti mancano € ${JobStats.euro((price * 100L - Jobs.cents) / 100f)}" else ""
    fun buy(id: String): Boolean { if (has(id)) return true; val w = Weapons.defs.values.firstOrNull { it.arm.id == id }; val a = Weapons.att(id); val k = GunLook.skins.firstOrNull { it.own == id }; val p = w?.price ?: a?.price ?: k?.price ?: return false; val rk = w?.rank ?: a?.rank ?: k!!.rank; if (rank < rk || !Jobs.spend(p * 100L)) return false; owned.add(id); if (w != null && w.arm.long) long = w.arm; save(); Audio.event(Audio.EV_GUN, 0.8f, Float.NaN, Float.NaN, 2f); return true }
    fun fittedIn(arm: Arm, s: Weapons.Slot): Weapons.Att? = fit["${arm.id}/${s.id}"]?.let { Weapons.att(it) }?.takeIf { arm in it.on && has(it.id) }
    fun fitted(arm: Arm): List<Weapons.Att> = Weapons.Slot.values().mapNotNull { fittedIn(arm, it) }
    /** on, or off again when it is on already */
    fun toggle(arm: Arm, a: Weapons.Att) { if (!has(a.id) || arm !in a.on) return; val k = "${arm.id}/${a.slot.id}"; if (fit[k] == a.id) fit.remove(k) else fit[k] = a.id; save(); Audio.event(Audio.EV_GUN, 0.7f, Float.NaN, Float.NaN, 2f); if (RaidRun.gun?.arm == arm) RaidRun.refit() }
    fun stats(arm: Arm) = Weapons.stats(arm, fitted(arm))
    fun carry(arm: Arm?) { if (arm != null && (!arm.long || !has(arm.id) && arm != Arm.RIFLE)) return; long = arm; save() }
    /** aboard: the service carbine stands in the rack for whoever hasn't one of his own */ fun lent(arm: Arm) = arm == Arm.RIFLE && !has(arm.id)
    /** the long gun at hand now: your own, or aboard a friend's launch the one that stands in the rack for everybody */
    val rack: Arm? get() = long ?: if (CrewRun.riding) Arm.RIFLE else null
    fun zoom(arm: Arm) = stats(arm).zoom
    /** a lens that fills the picture is at the eye: how much nearer it brings things */ val scoped: Boolean get() { val g = RaidRun.gun ?: ArmedRun.gun ?: return false; return Weapons.scoped(g.st.zoom) }
    /** the lamp that is lit under your barrel, null: none */ val light: Weapons.Att? get() = if (!lightOn) null else (RaidRun.gun ?: ArmedRun.gun)?.let { g -> if (g.up > 0.6f) fitted(g.arm).firstOrNull { it.light } else null }
    val laser: Weapons.Att? get() = if (!laserOn) null else (RaidRun.gun ?: ArmedRun.gun)?.let { g -> if (g.up > 0.6f) fitted(g.arm).firstOrNull { it.laser } else null }
    // ---- the helmet and the vest that hang in the cabin: on you until you hang them up again, and everybody sees them on you
    @Volatile var helmet = false; @Volatile var vest = false; /** how much of a hit gets through to you */ val guard get() = 1f / (1f + (if (vest) 0.6f else 0f) + (if (helmet) 0.25f else 0f)); /** hit points, 100 as you are */ val points get() = (100 / guard).let { Math.round(it) }
    /** the same as core/net/MateBody says it */ val gear get() = (if (helmet) com.blazebaal.venice.core.net.MateBody.HELMET else 0) or (if (vest) com.blazebaal.venice.core.net.MateBody.ARMOUR else 0)
    /** near enough to the rack in the cabin for its key */ val atRack: Boolean get() = PoliceRun.on && !RaidRun.canCuff && RaidRun.canHelp.isEmpty() && !RaidRun.down && !RaidRun.taking && Controls.screen == com.blazebaal.venice.ui.Screen.NONE && !StationVisit.on && CrewRun.walk == null && SceneRun.land == null && (if (CrewRun.riding) CrewRun.deck?.let { Aboard.inCabin(it.x, it.y) && !it.going && kotlin.math.hypot(it.x + 0.55f, it.y + 0.30f) < 0.75f } == true else kotlin.math.abs(GameState.speedKmh) < 4f && PoliceRun.boarder == 0 && !PoliceRun.busyBoarding)
    /** the armoury's page over the rack aboard: what you have can be taken and changed, nothing is sold here */ fun openRack() { com.blazebaal.venice.ui.ArmoryView.let { it.show(rack ?: Arm.PISTOL); it.aboard = true }; Controls.screen = com.blazebaal.venice.ui.Screen.ARMORY; Audio.ui() }

    // ---------------------------------------------------------------- what the others see
    private var told = false; private var tellT = 0f
    /** which long gun a player has with him, what is fitted to his pistol and to it */
    class Kit(val long: Arm?, val pistol: List<Weapons.Att>, val more: List<Weapons.Att>, /** the finishes */ val skin: String = "", val skin2: String = "") { fun skinOf(a: Arm) = if (a.long) skin2 else skin }
    private val kits = java.util.concurrent.ConcurrentHashMap<Int, Pair<ByteArray, Kit>>(); private val NONE = Kit(null, emptyList(), emptyList())
    fun of(who: Int): Kit { val b = Others.all("gun")[who] ?: return NONE; kits[who]?.let { if (it.first === b) return it.second }; val k = try { java.io.DataInputStream(java.io.ByteArrayInputStream(b)).run { val a = readByte().toInt(); Kit(Arm.values().getOrNull(a), Weapons.of(readInt()), Weapons.of(readInt()), if (available() > 0) GunLook.skins.getOrNull(readUnsignedByte())?.id ?: "" else "", if (available() > 0) GunLook.skins.getOrNull(readUnsignedByte())?.id ?: "" else "") } } catch (e: Exception) { NONE }; kits[who] = b to k; return k }
    private fun place(a: Arm?) = if (a == null) 0 else GunLook.skins.indexOf(GunLook.skin(skin(a))).coerceAtLeast(0)
    fun tell(dt: Float) { tellT -= dt; if (tellT > 0f) return; tellT = 0.7f; if (!PoliceRun.on) { if (told) { told = false; Others.keep("gun", null) }; return }; val l = rack; Others.keep("gun", com.blazebaal.venice.core.net.Post.build { writeByte(l?.ordinal ?: -1); writeInt(Weapons.mask(fitted(Arm.PISTOL))); writeInt(if (l == null) 0 else Weapons.mask(fitted(l))); writeByte(place(Arm.PISTOL)); writeByte(place(l)) }); told = true }

    // ---------------------------------------------------------------- in the hand, with nothing to shoot at
    /** the other weapon, please */ @Volatile var tapSwap = false; private var next: Arm? = null; private var safeT = 0f; private val gv = ArrayList<Sidearm.Ev>()
    /** put this one away, and draw the other when the hand is free; also in a robbery */
    fun swap(g: Sidearm, ev: MutableList<Sidearm.Ev>) { if (tapSwap) { tapSwap = false; val l = rack; val to = if (g.arm.long) Arm.PISTOL else l; if (to != null && to != g.arm) { if (g.wanted || g.up > 0.05f) { next = to; g.holster(ev) } else RaidRun.arm = to } }
        val n = next ?: return; if (g.arm == n) { next = null; if (!g.wanted) g.draw(ev) } else if (g.up <= 0.03f) RaidRun.arm = n }
    val changing get() = next != null
    /** you may have it out where nobody has shot at you: never, but for the test */
    fun mayHold() = drawn && PoliceRun.on && Controls.screen == com.blazebaal.venice.ui.Screen.NONE && !StationVisit.on && CrewRun.walk == null && SceneRun.land == null && PoliceRun.run?.custody != true && !(PoliceRun.mineToBoard && PoliceRun.run?.phase?.let { it >= Pursuit.Phase.BOARD && it <= Pursuit.Phase.LEAVE } == true)
    /** the test menu's: drawn also alone */ @Volatile var drawn = false
    /** once a frame while no robbery has the gun ([RaidRun.gun] is this one) */
    fun idle(dt: Float, g: Sidearm, boat: Boat) {
        gv.clear(); safeT -= dt; val may = mayHold(); swap(g, gv); if (ArmedRun.tapDraw) { ArmedRun.tapDraw = false; if (may) { g.toggle(gv); if (g.wanted) Controls.cameraMode = 2 } }; if (ArmedRun.tapReload) { ArmedRun.tapReload = false; g.startReload(gv) }; if (!may && g.wanted) g.holster(gv)
        if (ArmedRun.tapFire > 0) { ArmedRun.tapFire = 0; if (g.wanted && safeT <= 0f) { safeT = 2.5f; Events.post("SICURA INSERITA", Events.INFO, "si spara solo se sono armati", cooldownMs = 0); Audio.event(Audio.EV_GUN, 0.6f, Float.NaN, Float.NaN, 13f) } }
        g.eyeK = RaidRun.sight; g.update(dt, (kotlin.math.abs(boat.surge) / 22f + kotlin.math.abs(boat.impact) * 0.05f).coerceIn(0f, 1f), gv); for (e in gv) Audio.event(Audio.EV_GUN, 0.7f, Float.NaN, Float.NaN, when (e) { Sidearm.Ev.DRAWN, Sidearm.Ev.AWAY -> 12f; Sidearm.Ev.CLICK -> 13f; else -> 2f }); ArmedRun.gunOut2.addAll(gv) }
}
