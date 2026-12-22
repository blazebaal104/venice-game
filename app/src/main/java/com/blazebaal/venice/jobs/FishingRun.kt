// The fisherman's shift in the running game: starts and ends it, feeds core/Fishing the boat, the water and the real
// clock, passes on what the player does, turns its events into notices, sounds and money. What it looks like is
// render/FishingScene. The HUD calls the functions under "what the player does" from its own thread.
package com.blazebaal.venice.jobs

import android.content.res.AssetManager
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.Boat
import com.blazebaal.venice.core.FishData
import com.blazebaal.venice.core.Fishing
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.GameState
import java.util.Calendar
import kotlin.math.abs

object FishingRun {
    val on get() = JobBook.active == JobBook.FISHER.id
    /** you are away from the wheel: no driving control works, the boat lies where it is and sways */
    val away get() = on && f.away
    private val f get() = JobBook.fishing
    private var saveT = 0f; private var clickT = 0f; private var clockT = 0f; private var hour = 12; private var month = 6; private var dow = 1
    /** the catch card: what was just landed and whether it is a record (shown while the phase is CARD) */
    @Volatile var card: Fishing.Catch? = null; @Volatile var cardRecord = false; @Volatile var cardFirst = false; @Volatile var cardAt = 0L
    /** the card's window for the fish (left, top, right, bottom as parts of the screen; null: no card), how the player turned
     *  it (rad) and how near; [cardDrawn]: the renderer has the real fish in it (else the HUD shows its picture) */
    @Volatile var cardPic: FloatArray? = null; @Volatile var cardYaw = 0f; @Volatile var cardPitch = 0f; @Volatile var cardZoom = 1f; @Volatile var cardDrawn = false
    /** the last thing heard and felt, and how many there have been: the HUD vibrates when [cueN] goes up */
    @Volatile var cueLast: Fishing.What? = null; private set
    @Volatile var cueN = 0; private set
    private var cues = 0
    /** for the scene: a bit for each Fishing.What since it last asked (GL thread) */
    fun takeCues(): Int { val c = cues; cues = 0; return c }

    // ---- what the player does (any thread)
    private enum class Ask { PREPARE, TAP, CHARGE, RELEASE, STRIKE, RETRIEVE, STOP, KEEP, FREE, SELL }
    private val asks = java.util.concurrent.ConcurrentLinkedQueue<Ask>()
    private fun ask(a: Ask) { if (on) asks.add(a) }
    /** "Prepara la canna" */
    fun prepare() = ask(Ask.PREPARE)
    /** a tap anywhere while you move: it hurries */
    fun tap() = ask(Ask.TAP)
    /** the finger down in STANCE; then [aim] with the drag; the finger up */
    fun charge() { aim = 0f; ask(Ask.CHARGE) }
    /** sideways, rad, + to the left, up to Fishing.AIM */
    @Volatile var aim = 0f
    fun release() = ask(Ask.RELEASE)
    /** the swipe up */
    fun strike() = ask(Ask.STRIKE)
    /** the bait back in for another cast */
    fun retrieve() = ask(Ask.RETRIEVE)
    /** the fight: REEL held; the rod left (+1) .. right (-1) */
    fun reel(held: Boolean) { f.reeling = held }
    fun rod(k: Float) { f.rodWant = k.coerceIn(-1f, 1f) }
    /** "Smetti di pescare" */
    fun quit() = ask(Ask.STOP)
    /** the card: "Tieni", "Rilascia" */
    fun keep() = ask(Ask.KEEP)
    fun letGo() = ask(Ask.FREE)
    fun sell() = ask(Ask.SELL)

    private val ev = ArrayList<Fishing.Ev>()
    /** once a frame on the GL thread; [t], [amp]: the water's time and height */
    fun tick(dt: Float, x: Float, y: Float, h: Float, v: Float, t: Float, amp: Float, ctx: android.content.Context) {
        if (!on) { GameState.fishPhase = -1; asks.clear(); return }
        clockT -= dt
        if (clockT <= 0f) { clockT = 5f; val c = Calendar.getInstance(); hour = c.get(Calendar.HOUR_OF_DAY); month = c.get(Calendar.MONTH) + 1; dow = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1 }          // 1 Monday .. 7 Sunday
        ev.clear()
        val m = FishData.marketAt(x, y)
        while (true) when (asks.poll() ?: break) {
            Ask.PREPARE -> f.prepare(ev); Ask.TAP -> f.hasten(); Ask.CHARGE -> f.charge(); Ask.RELEASE -> { f.aim = aim; f.release(h, ev) }; Ask.STRIKE -> f.strike(ev)
            Ask.RETRIEVE -> f.retrieve(); Ask.STOP -> f.stop(ev); Ask.KEEP -> if (f.keep(ev)) Events.post("IN GHIACCIAIA", Events.GOOD, "${kg(f.holdKg)} / ${f.holdCap.toInt()} kg", cooldownMs = 0)
            Ask.FREE -> f.letGo()
            Ask.SELL -> if (m != null && !f.away) {
                if (abs(v) > 1.2f) Events.post("FERMA LA BARCA AL MOLO PER VENDERE", Events.WARN, cooldownMs = 0)
                else { val eur = f.sell(m, dow, hour, System.currentTimeMillis(), ev); if (eur > 0f) { Jobs.credit(eur); JobStats.task("pesca", eur) } }
            }
        }
        if (f.phase == Fishing.Phase.CHARGE) f.aim = aim.coerceIn(-Fishing.AIM, Fishing.AIM)
        f.update(dt, x, y, h, v, hour, month, ev, t, amp)
        GameState.fishMarket = m?.name ?: ""; GameState.fishMarketOpen = m?.isOpen(dow, hour) == true
        // the ratchet while winding in, the drag's faster clicks when the fish takes line
        if (f.phase == Fishing.Phase.FIGHT && (f.reeling || f.fight.drag)) { clickT -= dt; if (clickT <= 0f) { clickT = if (f.reeling) 0.11f else 0.055f; Audio.event(Audio.EV_REEL, 0.6f + 0.4f * f.fight.gauge.coerceIn(0f, 1f), x, y) } }
        GameState.fishPhase = f.phase.ordinal
        GameState.fishZone = f.zone?.ground?.name ?: ""
        for (i in ev.indices) when (val e = ev[i]) {
            is Fishing.Ev.Info -> Events.post(e.text.uppercase(), if (e.good) Events.GOOD else Events.WARN, cooldownMs = 0)
            is Fishing.Ev.Lost -> Events.post("PERSO!", Events.WARN, e.why, cooldownMs = 0)
            is Fishing.Ev.Landed -> { card = e.c; cardRecord = e.record; cardFirst = e.first; cardAt = System.currentTimeMillis(); save() }
            is Fishing.Ev.Moved -> if (!f.away && f.zone == null) goto(x, y)
            is Fishing.Ev.Sold -> { Events.post("VENDUTO: € ${String.format("%.2f", e.eur).replace('.', ',')}", Events.GOOD, "${e.n} pesci a ${e.market}", cooldownMs = 0); save() }
            is Fishing.Ev.Cue -> {
                cues = cues or (1 shl e.kind.ordinal); cueLast = e.kind; cueN++
                when (e.kind) {
                    Fishing.What.WHIP -> Audio.event(Audio.EV_ROPE, 0.7f, x, y)
                    Fishing.What.PLOP -> Audio.event(Audio.EV_SPLASH, 0.25f, f.floatX, f.floatY)
                    Fishing.What.BITE -> Audio.event(Audio.EV_SPLASH, 0.45f, f.floatX, f.floatY)
                    Fishing.What.SPLASH -> Audio.event(Audio.EV_SLAP, 0.6f, f.floatX, f.floatY)
                    Fishing.What.SNAP -> Audio.event(Audio.EV_SCRAPE, 0.8f, x, y)
                    Fishing.What.GRIP -> Audio.event(Audio.EV_GRIP, 0.8f, x, y)
                    Fishing.What.BAIL -> Audio.event(Audio.EV_BAIL, 0.8f, x, y)
                    Fishing.What.ICE -> Audio.event(Audio.EV_ICE, 1f, x, y)
                    Fishing.What.RELEASE -> Audio.event(Audio.EV_SPLASH, 0.5f, x, y)
                    Fishing.What.NET -> Audio.event(Audio.EV_SPLASH, 0.6f, x, y)
                    else -> {}
                }
            }
        }
        saveT -= dt; if (saveT <= 0f) { saveT = 20f; save() }
    }
    private fun kg(k: Float) = String.format(java.util.Locale.ITALY, "%.1f", k)
    private var held = false; private var hx = 0f; private var hy = 0f; private var hh = 0f
    /** the boat stays where you got up, and still rises and rolls with the waves */
    fun hold(b: Boat) {
        if (!away) { held = false; return }
        if (!held) { held = true; hx = b.x; hy = b.y; hh = b.heading }
        b.x = hx; b.y = hy; b.heading = hh; b.surge = 0f; b.sway = 0f; b.yawRate = 0f
    }
    private fun goto(x: Float, y: Float) { f.zones.nearest(x, y)?.let { GameState.jobWaypoint(it.x, it.y, it.ground.name) } }

    /** the fish, the zones, your records: read once when the game opens (the diary can be read before any shift) */
    @Synchronized fun load(assets: AssetManager, lat0: Double, lon0: Double, ctx: android.content.Context) {
        if (FishData.loaded) return
        FishData.parse(assets.open("jobs/fishing.txt").bufferedReader().readText(), lat0, lon0)
        JobBook.loadFishing(ctx)
    }
    fun start(assets: AssetManager, lat0: Double, lon0: Double, x: Float, y: Float, ctx: android.content.Context) {
        load(assets, lat0, lon0, ctx)
        asks.clear(); cues = 0; held = false; f.zones.open(x, y)
        JobBook.active = JobBook.FISHER.id
        goto(x, y)
        Events.post("TURNO DI PESCA INIZIATO", Events.GOOD, f.zones.nearest(x, y)?.let { "zona più vicina: ${it.ground.name}" } ?: "", cooldownMs = 0)
    }
    fun stop(ctx: android.content.Context) {
        if (!on) return
        f.abort(); JobBook.active = null; GameState.fishPhase = -1; card = null; held = false
        save(); GameState.clearWaypoint()
    }
    private fun save() { JobBook.save() }
}
