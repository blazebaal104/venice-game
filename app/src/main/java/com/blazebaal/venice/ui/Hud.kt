// The one call through which everything on the HUD is drawn and touched, so that it stands where the player has put it ("Personalizza
// HUD"). The drawing code goes on drawing at its own coordinates: here the canvas is moved, sized and faded under it, and a finger's
// place is brought back the same way. Untouched, it costs one look in a table. How to add a button: core/HudItems.
package com.blazebaal.venice.ui

import android.graphics.Canvas
import android.graphics.RectF
import com.blazebaal.venice.core.*
import com.blazebaal.venice.jobs.ArmedRun
import com.blazebaal.venice.jobs.CrewRun
import com.blazebaal.venice.jobs.FishingRun
import com.blazebaal.venice.jobs.PoliceRun

object Hud {
    /** the player's layout; [text] is how Settings keeps it */
    @Volatile var layout = HudLayout(); private set
    var text: String get() = layout.text(); set(v) { layout = HudLayout.of(v) }
    fun use(l: HudLayout) { layout = l; if (::places.isInitialized) begin(null, places.lay) }

    /** the layout of what you are doing now */
    fun mode(): HudMode = editing ?: when {
        ArmedRun.may && ArmedRun.gun?.wanted == true -> HudMode.GUNS
        CrewRun.deck != null || FishingRun.away || PoliceRun.run?.overboard == true || com.blazebaal.venice.jobs.SceneRun.land != null -> HudMode.FOOT
        CrewRun.riding -> HudMode.RIDE
        else -> HudMode.DRIVE
    }
    /** the way out of the editor (the phone's own back key) */ @Volatile var leaveEditor: (() -> Unit)? = null
    /** the editor is open on this layout */
    @Volatile var editing: HudMode? = null

    private val kept = arrayOfNulls<HudPlaces>(HudMode.values().size); private val aside = FloatArray(HudMode.values().size)
    lateinit var places: HudPlaces; private set
    private lateinit var canvas: Canvas
    /** at the start of every picture and every touch */
    fun begin(c: Canvas?, lay: HudSafe.Layout) {
        if (c != null) canvas = c; val m = mode(); val i = m.ordinal; val q = kept[i]; val a = PoliceBoxes.aside
        if (q == null || q.lay !== lay || q.layout !== layout || q.steer != Settings.steerMode || aside[i] != a) { places = HudPlaces(lay, m, Settings.steerMode, layout); kept[i] = places; aside[i] = a; from.clear() } else places = q
    }
    fun shown(id: String) = places[id]?.shown != false
    /** where it stands now, px */
    fun box(id: String): RectF? = places[id]?.takeIf { it.shown }?.box?.let { RectF(it[0], it[1], it[2], it[3]) }

    /** where the drawing code last drew it, its middle (when that is not its home) */
    private val from = HashMap<String, FloatArray>()
    private fun fx(p: HudPlace) = from[p.item.id]?.get(0) ?: ((p.home[0] + p.home[2]) / 2); private fun fy(p: HudPlace) = from[p.item.id]?.get(1) ?: ((p.home[1] + p.home[3]) / 2)

    /**
     * Draws [id] where the player wants it: [draw] gets its box in the coordinates to draw in. [native]: the drawing code has a place of its own for it (else it is at
     * home). The box is only to be read there and then; one inside another does not work. Nothing is drawn when it is hidden or has no part in this layout.
     */
    inline fun at(id: String, native: RectF? = null, draw: (RectF) -> Unit) { val n = enter(id, native); if (n < 0) return; try { draw(home) } finally { leave(n) } }
    @PublishedApi internal val home = RectF()
    private val lift = 16f
    @PublishedApi internal fun enter(id: String, native: RectF?): Int {
        val p = places[id]; if (p == null) { if (native != null) home.set(native); return 0 }                // not on the list for this layout: as it comes
        if (native != null) { val q = from.getOrPut(id) { FloatArray(2) }; q[0] = native.centerX(); q[1] = native.centerY(); home.set(native) } else { from.remove(id); home.set(p.home[0], p.home[1], p.home[2], p.home[3]) }
        if (!p.shown) return -1; if (p.plain && (native == null || kotlin.math.abs(native.centerX() - p.cx) < 0.5f && kotlin.math.abs(native.centerY() - p.cy) < 0.5f)) return 0
        val n = canvas.save(); canvas.translate(p.cx, p.cy); canvas.scale(p.k, p.k); canvas.translate(-home.centerX(), -home.centerY())
        if (p.a < 0.995f) { val e = lift * places.lay.s; canvas.saveLayerAlpha(home.left - e, home.top - e, home.right + e, home.bottom + e, (p.a * 255).toInt()) }
        return n
    }
    @PublishedApi internal fun leave(n: Int) { if (n > 0) canvas.restoreToCount(n) }

    /** a finger at [x] as the drawing code of [id] would see it */
    fun x(id: String, x: Float): Float { val p = places[id] ?: return x; return (x - p.cx) / p.k + fx(p) }
    fun y(id: String, y: Float): Float { val p = places[id] ?: return y; return (y - p.cy) / p.k + fy(p) }
    /** a finger on [r], a part of [id] in the drawing code's coordinates */
    fun hit(id: String, r: RectF, x: Float, y: Float) = shown(id) && r.contains(x(id, x), y(id, y))
    /** the same with some room round it, in px */
    fun near(id: String, x: Float, y: Float, room: Float): Boolean { val p = places[id] ?: return false; return p.shown && x >= p.box[0] - room && x <= p.box[2] + room && y >= p.box[1] - room && y <= p.box[3] + room }
    /** a finger on the whole of it */
    fun hit(id: String, x: Float, y: Float): Boolean { val p = places[id] ?: return false; return p.shown && x >= p.box[0] && x <= p.box[2] && y >= p.box[1] && y <= p.box[3] }
}
