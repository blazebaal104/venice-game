// What hangs in your locker: the weapons you own, what is fitted to each, the one you carry besides the pistol, what is locked and why (core/Weapons has the numbers). Bought with the
// jobs' money once your rank allows it, at the station's armoury or in the Jobs page (ui/ArmoryPage). And the gun in your hand when no robbery is on: drawn, put away, changed, aimed;
// the safety stays on until there is something to shoot at (jobs/RaidRun, jobs/ArmedRun). What you carry is told to the others, so they see it, and the empty place in the rack.
package com.blazebaal.venice.jobs

import android.content.Context
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.ui.Controls
import com.blazebaal.venice.ui.Events

object Armory {
    private val owned = java.util.concurrent.CopyOnWriteArraySet<String>(listOf("pistol")); private val fit = java.util.concurrent.ConcurrentHashMap<String, String>(); private var read = false; private var prefs: android.content.SharedPreferences? = null
    /** the weapon you go out with besides the pistol, null: only that */ @Volatile var long: Arm? = null; private set
    val rank get() = Weapons.rank(RaidRun.arrests); val rankName get() = Weapons.RANKS[rank].first; /** arrests still to the next one, 0: there is none */ val toNext get() = Weapons.RANKS.getOrNull(rank + 1)?.let { it.second - RaidRun.arrests } ?: 0
    fun load(c: Context) { if (read) return; read = true; try { c.assets.open("jobs/gun/weapons.txt").bufferedReader().use { Weapons.read(it.readText()) } } catch (e: java.io.FileNotFoundException) { } catch (e: Exception) { android.util.Log.e("Venice", "weapons", e) }
        val p = c.getSharedPreferences("venice", Context.MODE_PRIVATE); prefs = p; p.getString("arm_owned", "")!!.split(',').filter { it.isNotEmpty() }.let { owned.addAll(it) }; for (q in p.getString("arm_fit", "")!!.split(',')) { val i = q.indexOf(':'); if (i > 0) fit[q.substring(0, i)] = q.substring(i + 1) }; long = Arm.values().firstOrNull { it.id == p.getString("arm_long", "") }?.takeIf { it.long }
        gifts() }
    private fun save() { prefs?.edit()?.putString("arm_owned", owned.joinToString(","))?.putString("arm_fit", fit.entries.joinToString(",") { it.key + ":" + it.value })?.putString("arm_long", long?.id ?: "")?.apply(); told = false }
    /** what used to come with the arrests by itself is still yours without paying */
    fun gifts() { val g = listOf(RaidRun.Part.SCOPE to "optic_scope4", RaidRun.Part.LIGHT to "side_light", RaidRun.Part.MAGAZINE to "mag_ext", RaidRun.Part.GRIP to "under_grip"); var n = false; for ((p, id) in g) if (RaidRun.fitted(p) && Weapons.att(id) != null && owned.add(id)) { n = true; val a = Weapons.att(id)!!; if (Arm.RIFLE in a.on && fit["rifle/${a.slot.id}"] == null) fit["rifle/${a.slot.id}"] = id }; if (n) save() }
    fun has(id: String) = id in owned
    /** the armoury's wall in a station's armoury: x, y (its plan's), which way it faces (rad); null: not in these rooms */
    fun wallOf(plan: String): FloatArray? = when (plan) { "hq-armeria" -> floatArrayOf(27.30f, -6.27f, 0f); "sl-armeria" -> floatArrayOf(15.65f, -4.40f, Math.PI.toFloat() / 2f); else -> null }
    /** why it can't be had yet, "" it can */
    fun locked(rk: Int, price: Int): String = if (rank < rk) "Serve il grado ${Weapons.RANKS[rk].first}" else if (Jobs.cents < price * 100L) "Ti mancano € ${JobStats.euro((price * 100L - Jobs.cents) / 100f)}" else ""
    fun buy(id: String): Boolean { if (has(id)) return true; val w = Weapons.defs.values.firstOrNull { it.arm.id == id }; val a = Weapons.att(id); val p = w?.price ?: a?.price ?: return false; val rk = w?.rank ?: a!!.rank; if (rank < rk || !Jobs.spend(p * 100L)) return false; owned.add(id); if (w != null && w.arm.long) long = w.arm; save(); Audio.event(Audio.EV_GUN, 0.8f, Float.NaN, Float.NaN, 2f); return true }
    fun fittedIn(arm: Arm, s: Weapons.Slot): Weapons.Att? = fit["${arm.id}/${s.id}"]?.let { Weapons.att(it) }?.takeIf { arm in it.on && has(it.id) }
    fun fitted(arm: Arm): List<Weapons.Att> = Weapons.Slot.values().mapNotNull { fittedIn(arm, it) }
    /** on, or off again when it is on already */
    fun toggle(arm: Arm, a: Weapons.Att) { if (!has(a.id) || arm !in a.on) return; val k = "${arm.id}/${a.slot.id}"; if (fit[k] == a.id) fit.remove(k) else fit[k] = a.id; save(); Audio.event(Audio.EV_GUN, 0.7f, Float.NaN, Float.NaN, 2f); if (RaidRun.gun?.arm == arm) RaidRun.refit() }
    fun stats(arm: Arm) = Weapons.stats(arm, fitted(arm))
    fun carry(arm: Arm?) { if (arm != null && (!arm.long || !has(arm.id) && arm != Arm.RIFLE)) return; long = arm; save() }
    /** the long gun at hand now: your own, or aboard a friend's launch the one that stands in the rack for everybody */
    val rack: Arm? get() = long ?: if (CrewRun.riding) Arm.RIFLE else null
    fun zoom(arm: Arm) = stats(arm).zoom
    /** a lens that fills the picture is at the eye: how much nearer it brings things */ val scoped: Boolean get() { val g = RaidRun.gun ?: ArmedRun.gun ?: return false; return Weapons.scoped(g.st.zoom) }
    val light: Boolean get() = RaidRun.gun?.let { g -> g.up > 0.6f && fitted(g.arm).any { it.light } } == true
    val laser: Boolean get() = (RaidRun.gun ?: ArmedRun.gun)?.let { g -> g.up > 0.6f && fitted(g.arm).any { it.laser } } == true

    // ---------------------------------------------------------------- what the others see
    private var told = false; private var tellT = 0f
    /** which long gun a player has with him, what is fitted to his pistol and to it */
    class Kit(val long: Arm?, val pistol: List<Weapons.Att>, val more: List<Weapons.Att>)
    private val kits = java.util.concurrent.ConcurrentHashMap<Int, Pair<ByteArray, Kit>>(); private val NONE = Kit(null, emptyList(), emptyList())
    fun of(who: Int): Kit { val b = Others.all("gun")[who] ?: return NONE; kits[who]?.let { if (it.first === b) return it.second }; val k = try { java.io.DataInputStream(java.io.ByteArrayInputStream(b)).run { val a = readByte().toInt(); Kit(Arm.values().getOrNull(a), Weapons.of(readInt()), Weapons.of(readInt())) } } catch (e: Exception) { NONE }; kits[who] = b to k; return k }
    fun tell(dt: Float) { tellT -= dt; if (tellT > 0f) return; tellT = 0.7f; if (!PoliceRun.on) { if (told) { told = false; Others.keep("gun", null) }; return }; val l = rack; Others.keep("gun", com.blazebaal.venice.core.net.Post.build { writeByte(l?.ordinal ?: -1); writeInt(Weapons.mask(fitted(Arm.PISTOL))); writeInt(if (l == null) 0 else Weapons.mask(fitted(l))) }); told = true }

    // ---------------------------------------------------------------- in the hand, with nothing to shoot at
    /** the other weapon, please */ @Volatile var tapSwap = false; private var next: Arm? = null; private var safeT = 0f; private val gv = ArrayList<Sidearm.Ev>()
    /** put this one away, and draw the other when the hand is free; also in a robbery */
    fun swap(g: Sidearm, ev: MutableList<Sidearm.Ev>) { if (tapSwap) { tapSwap = false; val l = rack; val to = if (g.arm.long) Arm.PISTOL else l; if (to != null && to != g.arm) { if (g.wanted || g.up > 0.05f) { next = to; g.holster(ev) } else RaidRun.arm = to } }
        val n = next ?: return; if (g.arm == n) { next = null; if (!g.wanted) g.draw(ev) } else if (g.up <= 0.03f) RaidRun.arm = n }
    val changing get() = next != null
    /** you may have it out: on your feet or at the wheel, not in a menu, nor sitting beside the driver */
    fun mayHold() = PoliceRun.on && Controls.screen == com.blazebaal.venice.ui.Screen.NONE && !StationVisit.on && CrewRun.walk == null && !CrewRun.seated && (CrewRun.riding || PoliceRun.boarder == 0 && CrewLink.sharing || drawn) && PoliceRun.run?.custody != true && !(PoliceRun.mineToBoard && PoliceRun.run?.phase?.let { it >= Pursuit.Phase.BOARD && it <= Pursuit.Phase.LEAVE } == true)
    /** the test menu's: drawn also alone */ @Volatile var drawn = false
    /** once a frame while no robbery has the gun ([RaidRun.gun] is this one) */
    fun idle(dt: Float, g: Sidearm, boat: Boat) {
        gv.clear(); safeT -= dt; val may = mayHold(); swap(g, gv); if (ArmedRun.tapDraw) { ArmedRun.tapDraw = false; if (may) { g.toggle(gv); if (g.wanted) Controls.cameraMode = 2 } }; if (ArmedRun.tapReload) { ArmedRun.tapReload = false; g.startReload(gv) }; if (!may && g.wanted) g.holster(gv)
        if (ArmedRun.tapFire > 0) { ArmedRun.tapFire = 0; if (g.wanted && safeT <= 0f) { safeT = 2.5f; Events.post("SICURA INSERITA", Events.INFO, "si spara solo se sono armati", cooldownMs = 0); Audio.event(Audio.EV_GUN, 0.6f, Float.NaN, Float.NaN, 13f) } }
        g.eyeK = RaidRun.sight; g.update(dt, (kotlin.math.abs(boat.surge) / 22f + kotlin.math.abs(boat.impact) * 0.05f).coerceIn(0f, 1f), gv); for (e in gv) Audio.event(Audio.EV_GUN, 0.7f, Float.NaN, Float.NaN, when (e) { Sidearm.Ev.DRAWN, Sidearm.Ev.AWAY -> 12f; Sidearm.Ev.CLICK -> 13f; else -> 2f }); ArmedRun.gunOut2.addAll(gv) }
}
