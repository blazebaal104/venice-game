// The police helicopter in the running game: when the room sends it, what it says on the radio, when it goes home. How it flies is
// core/Heli, how it looks render/HeliScene. Only the GL thread writes here.
package com.blazebaal.venice.jobs

import com.blazebaal.venice.core.*
import com.blazebaal.venice.render.DayCycle
import kotlin.math.*
import com.blazebaal.venice.core.hypot

object HeliOps {
    @Volatile var heli: Heli? = null; private set
    private var sky: Skyline? = null; private var skyOf: WorldMap? = null
    private var asked: Pursuit? = null; private var due = -1f; private var calm = 0f; private var fleeT = 0f; private val says = ArrayList<Heli.Say>(); private val r = java.util.Random(); private var rest = 0f; private val w = FloatArray(2)
    /** asked for from the test menu: now, whatever the weather */
    @Volatile var force = false; /** it has the boat in its light, or under it by day */ @Volatile var overIt = false; private set
    const val NAME = "Falco uno"
    private val lines = mapOf(
        Heli.Say.COMING to listOf("Falco uno in volo, arrivo sopra di voi.", "Falco uno, vi raggiungo. Tenetelo d'occhio."),
        Heli.Say.SEEN to listOf("L'ho preso nel faro. Lo seguo.", "Ce l'ho. Non scappa.", "Visto. Resto sopra di lui."),
        Heli.Say.LEFT to listOf("Gira a sinistra.", "Sinistra, sinistra!", "Prende a sinistra."),
        Heli.Say.RIGHT to listOf("Gira a destra.", "Destra, destra!", "Prende a destra."),
        Heli.Say.BRIDGE to listOf("È sotto il ponte, non lo vedo.", "L'ho perso sotto il ponte."),
        Heli.Say.HOUSES to listOf("Le case me lo coprono. Mi sposto.", "Non lo vedo, mi alzo sopra i tetti."),
        Heli.Say.AGAIN to listOf("Eccolo, l'ho ripreso.", "Di nuovo nel faro."),
        Heli.Say.FUEL to listOf("Ho carburante per poco ancora."),
        Heli.Say.LEAVING to listOf("Falco uno rientra. Buona fortuna.", "Falco uno, devo rientrare."),
        Heli.Say.STOPPED to listOf("Si è fermato. Vi faccio luce.", "È fermo. Resto finché salite."))
    /** the same ones the other way round: what it says by day, without the lamp */
    private val day = mapOf(Heli.Say.SEEN to listOf("Ce l'ho in vista. Lo seguo.", "Visto. Resto sopra di lui."), Heli.Say.AGAIN to listOf("Eccolo, l'ho ripreso.", "Lo vedo di nuovo."), Heli.Say.STOPPED to listOf("Si è fermato. Resto finché salite.", "È fermo. Tutto vostro."))
    private var lastSaid = ""
    /** the self-test's: a boat that isn't there (x, y, heading, speed) for it to follow, and a camera of its own (eye, look at) */
    @Volatile var bait: FloatArray? = null; @Volatile var view = 0; private val eye = FloatArray(6)
    fun camera(): FloatArray? {
        val h = heli ?: return null; if (view == 0) return null; val c = cos(h.yaw); val s = sin(h.yaw)
        fun at(f: Float, l: Float, u: Float, tf: Float = 0f, tu: Float = 1f) { eye[0] = h.x + c * f - s * l; eye[1] = h.y + s * f + c * l; eye[2] = h.z + u; eye[3] = h.x + c * tf; eye[4] = h.y + s * tf; eye[5] = h.z + tu }
        when (view) { 1 -> at(17f, 11f, 2.5f); 2 -> at(-15f, -9f, 4f); 3 -> at(9f, 6f, -5f, 1f, 0f); 4 -> { val b = bait; eye[0] = (b?.get(0) ?: tx) + c * 14f - s * 10f; eye[1] = (b?.get(1) ?: ty) + s * 14f + c * 10f; eye[2] = 2.4f; eye[3] = h.x; eye[4] = h.y; eye[5] = h.z * 0.62f }
            else -> { eye[0] = h.x - c * 75f - s * 45f; eye[1] = h.y - s * 75f + c * 45f; eye[2] = h.z + 6f; eye[3] = h.x + c * 10f; eye[4] = h.y + s * 10f; eye[5] = h.z * 0.5f } }
        return eye
    }

    /** [p]: the boat it would be after; [x], [y]: the player's */
    fun update(dt: Float, p: Pursuit?, x: Float, y: Float, world: WorldMap, radio: (String, String) -> Unit) {
        if (skyOf !== world) { skyOf = world; sky = Skyline(world) }
        if (HeliLink.remote) return      // it is flown on another phone (jobs/HeliLink)
        if (HeliLink.mine) { val q = heli ?: return; val s = HeliLink.stick; com.blazebaal.venice.live.Weather.windVecInto(w); q.windX = w[0].coerceIn(-14f, 14f); q.windY = w[1].coerceIn(-14f, 14f); says.clear(); q.hands = s; val t = RaidRun.prey; q.update(dt, s.aimX, s.aimY, 0f, 0f, false, DayCycle.night > 0.35f, says); overIt = t != null && q.lit && hypot(s.aimX - t.x, s.aimY - t.y) < 11f; return }
        val dark = DayCycle.night > 0.35f; val rb = if (p == null) RaidRun.prey else null; val live = p != null && !p.over || rb != null; val tb = p?.boat ?: rb; val halted = if (p != null) p.phase >= Pursuit.Phase.STOPPED else RaidRun.preyStill; rest -= dt
        val h = heli
        bait?.let { b -> b[0] += cos(b[2]) * b[3] * dt; b[1] += sin(b[2]) * b[3] * dt
            val q = h ?: Heli(sky!!, 4L, b[0] - 90f, b[1] - 60f, b[0], b[1]).also { it.z = 55f; it.vx = 12f; it.vy = 8f; heli = it }
            tx = b[0]; ty = b[1]; says.clear(); q.update(dt, tx, ty, cos(b[2]) * b[3], sin(b[2]) * b[3], false, dark, says); return }
        if (h == null) {
            if (p !== asked) { asked = p; due = -1f; fleeT = 0f }
            if (!live) { force = false; return }
            if (p?.phase == Pursuit.Phase.FLEE) fleeT += dt
            if (force) { force = false; due = 0.5f }
            // a chase that drags on; by night more readily; not twice in a short while, and never in weather it can't fly in
            else if (p != null && due < 0f && fleeT > (if (dark) 16f else 26f) && rest <= 0f) {
                fleeT = -1e9f; com.blazebaal.venice.live.Weather.windVecInto(w)
                val often = (if (dark) 0.62f else 0.3f) + (if (p.call.skill == PoliceCall.Skill.EXPERT) 0.25f else 0f)
                if (r.nextFloat() < often) { if (Heli.canFly(hypot(w[0], w[1]), DayFog.of(), 0f)) { due = 9f + 6f * r.nextFloat(); radio(PatrolRadio.ROOM, "Centrale a pattuglia uno: vi mando l'elicottero.") } else radio(PatrolRadio.ROOM, "Centrale a pattuglia uno: con questo tempo l'elicottero resta a terra.") }
            }
            if (due > 0f) { due -= dt; if (due <= 0f) {
                // over the roofs from the airport's side: heard before it is seen, over them within half a minute. (From 1250 m it came when everything was over)
                val a = 0.75f + 0.5f * (r.nextFloat() - 0.5f); val d = 620f; due = -1f; calm = 0f; heli = Heli(sky!!, r.nextLong(), tb!!.x + cos(a) * d, tb.y + sin(a) * d, tb.x, tb.y)
            } }
            return
        }
        com.blazebaal.venice.live.Weather.windVecInto(w); h.windX = w[0].coerceIn(-14f, 14f); h.windY = w[1].coerceIn(-14f, 14f)
        val still = !live || halted; if (still) { calm += dt; if (calm > (if (live) 38f else 6f)) { if (h.phase == Heli.Phase.ON) radio(NAME, lines.getValue(Heli.Say.LEAVING).random()); h.leave() } }
        val t = tb; if (t != null) { tx = t.x; ty = t.y; tvx = cos(t.heading) * t.surge; tvy = sin(t.heading) * t.surge } else { tvx = 0f; tvy = 0f }
        says.clear(); h.update(dt, tx, ty, tvx, tvy, live && halted, dark, says)
        overIt = h.phase == Heli.Phase.ON && (if (dark) h.locked else hypot(h.x - tx, h.y - ty) < 90f); p?.skyLit = h.phase == Heli.Phase.ON && (if (dark) h.locked else hypot(h.x - tx, h.y - ty) < 90f)
        for (s in says) { val l = (if (dark) null else day[s]) ?: lines[s] ?: continue; var q = l.random(); if (q == lastSaid) q = l.random(); lastSaid = q; radio(NAME, q) }
        if (h.phase == Heli.Phase.GONE) { heli = null; rest = 240f; p?.skyLit = false }
    }
    private var tx = 0f; private var ty = 0f; private var tvx = 0f; private var tvy = 0f
    /** the control room's: one in the air near (x, y), for whoever has taken the stick */
    fun scramble(x: Float, y: Float) { val s = sky ?: return; if (heli == null) heli = Heli(s, r.nextLong(), x - 260f, y - 120f, x, y) }
    /** the one another phone flies */
    fun remote(s: FloatArray): Heli? { val k = sky ?: return null; return heli ?: Heli(k, 5L, s[0], s[1], s[0] + 1f, s[1]).also { heli = it } }
    /** the roofs it flies over; the control room calls it too */ fun ready(world: WorldMap) { if (skyOf !== world) { skyOf = world; sky = Skyline(world) } }
    /** the control room's own frame, when nobody here is on patrol */ fun fly(dt: Float, world: WorldMap) = update(dt, null, 0f, 0f, world) { who, text -> if (!HeliLink.mine) PoliceRun.onAir(who, text) }
    /** one flown on this phone is in the air, or about to be */ val mine: Boolean get() = !HeliLink.remote && (heli != null || due > 0f || force)
    fun stop() { heli = null; bait = null; view = 0; asked = null; due = -1f; force = false }
}

/** the fog as the renderer has it, 0..1 */
object DayFog { @Volatile var now = 0f; fun of() = now }
