// "Personalizza HUD": the player's own screen, with everything the HUD can show on it, to drag about, make bigger or smaller, fade, hide
// and put back. It works on core/HudLayout only (what stands where) and is drawn by HudView over the frozen game, with the HUD's own
// drawing. A small panel in the middle, where the HUD has nothing, holds the choices; it can be dragged away and fades under a moving thing.
package com.blazebaal.venice.ui

import android.graphics.*
import android.view.MotionEvent
import com.blazebaal.venice.core.HudItems
import com.blazebaal.venice.core.HudLayout
import com.blazebaal.venice.core.HudMode
import com.blazebaal.venice.core.HudPlace
import com.blazebaal.venice.core.HudPlaces
import com.blazebaal.venice.core.HudSafe
import kotlin.math.*

class HudEditor(private val ink: Ink, private val tick: () -> Unit, private val close: (HudLayout) -> Unit) {
    var mode = HudMode.DRIVE; private set
    private var scene = HudItems.scenes(HudMode.DRIVE)[0]; /** put away: only its handle is left */ private var small = false; private var sel = ""; private var page = 0      // 0 the thing touched, 1 all of them, 2 the ready-made ones
    private val back = ArrayList<HudLayout>(); private val ahead = ArrayList<HudLayout>(); private var opened = false
    private val dp get() = ink.baseDp
    private class Key(val r: RectF, val f: () -> Unit)
    private val keys = ArrayList<Key>(); private val panel = RectF(); private var px = Float.NaN; private var py = Float.NaN
    private var w = 0f; private var h = 0f

    fun open(m: HudMode, jobs: Int) { mode = m; scene = HudItems.scenes(m).let { l -> l.firstOrNull { it.jobs and jobs != 0 } ?: l[0] }; small = false; sel = ""; page = 0; back.clear(); ahead.clear(); px = Float.NaN; finger = -1; opened = true; Hud.editing = m }
    fun finish() { if (!opened) return; opened = false; Hud.editing = null; val l = Hud.layout; val done = if (l.touched) l.copy(known = HudItems.all.map { it.id }.toSet() + l.known) else l.copy(known = emptySet()); Hud.use(done); close(done) }
    val isOpen get() = opened

    private fun change(l: HudLayout, one: Boolean = false) { if (!one) { back.add(Hud.layout); if (back.size > 60) back.removeAt(0); ahead.clear() }; Hud.use(l) }
    private fun turn(m: HudMode) { mode = m; Hud.editing = m; scene = HudItems.scenes(m).let { l -> l.firstOrNull { it.jobs == scene.jobs } ?: l[0] }; sel = "" }
    /** what is on the screen now, the way it is being looked at */
    fun visible(p: HudPlace) = p.shown && scene.has(p.item)

    // ---------------------------------------------------------------- drawing
    private val dash = DashPathEffect(floatArrayOf(10f, 8f), 0f); private val rr = RectF()
    private var gx = Float.NaN; private var gy = Float.NaN
    /** [sample]: draws one thing as it looks in the game, in the box it is given */
    fun draw(lay: HudSafe.Layout, sample: (HudPlace, RectF) -> Unit) {
        w = lay.w; h = lay.h; val c = ink.c; val pl = Hud.places; val bad = HashSet<String>(); for ((a, b) in pl.clashes { scene.has(it) }) { bad.add(a); bad.add(b) }
        // the camera's hole
        ink.fill.shader = null; ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(200, 0, 0, 0); for (q in lay.cuts) { rr.set(q[0], q[1], q[2], q[3]); val z = min(rr.width(), rr.height()) / 2; c.drawRoundRect(rr, z, z, ink.fill) }
        if (mode == HudMode.GUNS) pl.target.let { rr.set(it[0], it[1], it[2], it[3]); ink.stroke.pathEffect = dash; ink.stroke.color = Color.argb(120, 255, 255, 255); ink.stroke.strokeWidth = 1.2f * dp; c.drawRoundRect(rr, 12 * dp, 12 * dp, ink.stroke); ink.stroke.pathEffect = null; ink.label("QUI SI MIRA", rr.centerX(), rr.top - 5 * dp, 8.5f, Color.argb(170, 255, 255, 255), Paint.Align.CENTER, Theme.black, 0.1f) }
        for (p in pl.all) if (visible(p) && p.item.id != sel) one(p, sample, p.item.id in bad)
        pl[sel]?.takeIf { visible(it) }?.let { one(it, sample, sel in bad) }
        // the guides
        ink.stroke.strokeWidth = 1.4f * dp; ink.stroke.color = Color.rgb(90, 220, 255); if (!gx.isNaN()) c.drawLine(gx, 0f, gx, h, ink.stroke); if (!gy.isNaN()) c.drawLine(0f, gy, w, gy, ink.stroke)
        val busy = finger >= 0 && drag != 0; if (busy) { val n = c.saveLayerAlpha(panel.left - 4 * dp, panel.top - 4 * dp, panel.right + 4 * dp, panel.bottom + 4 * dp, 46); board(lay, bad); c.restoreToCount(n) } else board(lay, bad)
    }
    private fun one(p: HudPlace, sample: (HudPlace, RectF) -> Unit, bad: Boolean) {
        val c = ink.c; Hud.at(p.item.id) { sample(p, it) }
        val on = p.item.id == sel; rr.set(p.box[0], p.box[1], p.box[2], p.box[3]); rr.inset(-2 * dp, -2 * dp); val q = min(min(rr.width(), rr.height()) / 2, 10 * dp)
        ink.stroke.strokeWidth = (if (on) 2.4f else if (bad) 2f else 1f) * dp; ink.stroke.color = if (bad) Color.rgb(255, 92, 80) else if (on) Theme.YELLOW else Color.argb(95, 255, 255, 255); if (!on) ink.stroke.pathEffect = dash; c.drawRoundRect(rr, q, q, ink.stroke); ink.stroke.pathEffect = null
        if (on) { val (x, y) = grip(p); ink.fill.shader = null; ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.YELLOW; c.drawCircle(x, y, 9 * dp, ink.fill); ink.stroke.color = Theme.INK; ink.stroke.strokeWidth = 1.8f * dp; c.drawLine(x - 3.5f * dp, y - 3.5f * dp, x + 3.5f * dp, y + 3.5f * dp, ink.stroke); c.drawLine(x + 3.5f * dp, y + 3.5f * dp, x + 3.5f * dp, y - 0.5f * dp, ink.stroke); c.drawLine(x + 3.5f * dp, y + 3.5f * dp, x - 0.5f * dp, y + 3.5f * dp, ink.stroke) }
    }
    /** the handle that sizes it: its corner towards the middle of the screen */
    private fun grip(p: HudPlace) = Pair(if (p.cx < w / 2) p.box[2] + 2 * dp else p.box[0] - 2 * dp, if (p.cy < h / 2) p.box[3] + 2 * dp else p.box[1] - 2 * dp)

    private fun fit(t: String, x: Float, y: Float, wide: Float, z0: Float, col: Int, al: Paint.Align = Paint.Align.LEFT, face: Typeface = Theme.black) { var z = z0; while (z > z0 * 0.7f && ink.width(t, z, face) > wide) z -= 0.25f; val k = min(1f, wide / max(1f, ink.width(t, z, face))); if (k < 1f) ink.text.textScaleX = k; ink.label(t, x, y, z, col, al, face); ink.text.textScaleX = 1f }
    private fun key(l: Float, t: Float, r: Float, b: Float, text: String, on: Boolean = false, live: Boolean = true, z: Float = 10.5f, col: Int = Theme.YELLOW, f: () -> Unit) {
        val q = RectF(l, t, r, b); val c = ink.c; ink.fill.shader = null; ink.fill.style = Paint.Style.FILL; ink.fill.color = if (on) col else Color.argb(if (live) 44 else 16, 255, 255, 255); c.drawRoundRect(q, 9 * dp, 9 * dp, ink.fill)
        fit(text, q.centerX(), q.centerY() + z * 0.36f * dp, q.width() - 8 * dp, z, if (on) Theme.INK else if (live) Theme.TEXT else Theme.TEXT_FAINT, Paint.Align.CENTER); if (live) keys.add(Key(q, f))
    }
    private var bar: RectF? = null
    private fun list() = Hud.places.all.filter { scene.has(it.item) }
    private fun board(lay: HudSafe.Layout, bad: Set<String>) {
        keys.clear(); bar = null; val c = ink.c; val pw = min(404 * dp, w - 16 * dp); val g = 5 * dp; val jobs = HudItems.scenes(mode); val rows = list(); val lines = (rows.size + 3) / 4
        val body = when (page) { 1 -> lines * 27 * dp; 2 -> 2 * 43 * dp + 34 * dp; else -> if (Hud.places[sel]?.let { visible(it) } == true) 74 * dp else 50 * dp }
        val ph = 20 * dp + 30 * dp + g + (if (jobs.size > 1) 26 * dp + g else 0f) + body + g + 34 * dp + 8 * dp
        if (px.isNaN()) { px = w / 2; py = h / 2 + 14 * dp }; px = px.coerceIn(pw / 2 + 4 * dp, max(pw / 2 + 4 * dp, w - pw / 2 - 4 * dp)); py = py.coerceIn(min(h / 2, ph / 2 + 4 * dp), max(h / 2, h - ph / 2 - 4 * dp))
        panel.set(px - pw / 2, py - ph / 2, px + pw / 2, py + ph / 2); val sc = ink.dp; ink.dp = dp
        if (small) { panel.set(px - 74 * dp, py - 17 * dp, px + 74 * dp, py + 17 * dp); ink.glass(panel, 16 * dp, Color.argb(238, 10, 24, 44)); fit("APRI I COMANDI", px, py + 4 * dp, 130 * dp, 11f, Theme.YELLOW, Paint.Align.CENTER); ink.dp = sc; return }
        ink.glass(panel, 16 * dp, Color.argb(238, 10, 24, 44)); ink.fill.shader = null; ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(120, 255, 255, 255); c.drawRoundRect(RectF(px - 20 * dp, panel.top + 8 * dp, px + 20 * dp, panel.top + 12 * dp), 2 * dp, 2 * dp, ink.fill); fit("tocca per ridurre", panel.right - 12 * dp, panel.top + 13 * dp, 90 * dp, 8.5f, Theme.TEXT_DIM, Paint.Align.RIGHT, Theme.condensedBold)
        val x0 = panel.left + 10 * dp; val x1 = panel.right - 10 * dp; val wide = x1 - x0; var y = panel.top + 18 * dp
        // which layout, and with which job's things on it
        val ms = HudMode.values(); val mw = (wide - g * (ms.size - 1)) / ms.size; for ((i, m) in ms.withIndex()) key(x0 + i * (mw + g), y, x0 + i * (mw + g) + mw, y + 30 * dp, m.short, m == mode) { turn(m) }; y += 30 * dp + g
        if (jobs.size > 1) { val jw = (wide - 4 * dp * (jobs.size - 1)) / jobs.size; for ((i, q) in jobs.withIndex()) key(x0 + i * (jw + 4 * dp), y, x0 + i * (jw + 4 * dp) + jw, y + 26 * dp, q.label, q === scene, z = 9.5f, col = Theme.TEAL) { scene = q; if (Hud.places[sel]?.let { visible(it) } != true) sel = "" }; y += 26 * dp + g }
        val l = Hud.layout; val p = Hud.places[sel]?.takeIf { visible(it) }
        when (page) {
            1 -> { val cw = (wide - 3 * 4 * dp) / 4; for ((i, q) in rows.withIndex()) { val kx = x0 + (i % 4) * (cw + 4 * dp); val ky = y + (i / 4) * 27 * dp; key(kx, ky, kx + cw, ky + 23 * dp, if (q.item.locked) "${q.item.name} · fisso" else q.item.name, q.shown, !q.item.locked, 9f, Color.rgb(150, 214, 170)) { show(q, !q.shown) } } }
            2 -> { val cw = (wide - g) / 2; for ((i, q) in HudLayout.Preset.values().withIndex()) { val kx = x0 + (i % 2) * (cw + g); val ky = y + (i / 2) * 43 * dp; val on = q == l.preset; key(kx, ky, kx + cw, ky + 39 * dp, "", on) { change(HudLayout(q, l.left)); sel = "" }
                    fit(q.label.uppercase(), kx + 10 * dp, ky + 16 * dp, cw - 20 * dp, 11f, if (on) Theme.INK else Theme.TEXT); fit(q.about, kx + 10 * dp, ky + 30 * dp, cw - 20 * dp, 9.5f, if (on) Theme.INK else Theme.TEXT_DIM, face = Theme.condensed) }
                val ky = y + 2 * 43 * dp; key(x0, ky, x0 + cw, ky + 30 * dp, "RIMETTI A POSTO “${mode.label.uppercase()}”", false, l.pins[mode]?.isNotEmpty() == true) { change(l.copy(pins = l.pins - mode)); sel = "" }; key(x0 + cw + g, ky, x1, ky + 30 * dp, "RIMETTI A POSTO TUTTO", false, l != HudLayout()) { change(HudLayout()); sel = "" } }
            else -> if (p == null) {
                fit("Tocca un elemento e trascinalo dove vuoi.", px, y + 13 * dp, wide, 12.5f, Theme.TEXT, Paint.Align.CENTER); fit("Con due dita, o con il cerchio giallo, cambi la grandezza. Le quattro schermate sono separate.", px, y + 28 * dp, wide, 10.5f, Theme.TEXT_DIM, Paint.Align.CENTER, Theme.condensed)
                if (bad.isNotEmpty()) fit("In rosso: elementi uno sopra l'altro", px, y + 43 * dp, wide, 10.5f, Color.rgb(255, 120, 108), Paint.Align.CENTER, Theme.condensedBold)
            } else {
                val over = Hud.places.clashes { scene.has(it) }.firstOrNull { it.first == sel || it.second == sel }?.let { HudItems[if (it.first == sel) it.second else it.first]?.name }; val aim = mode == HudMode.GUNS && !p.item.loose && HudPlaces.cover(p.box, Hud.places.target) > 0.02f
                val fixed = p.item.locked; fit(p.item.name, x0 + 2 * dp, y + 13 * dp, wide * 0.5f, 12.5f, Theme.YELLOW); val note = if (over != null) "Sopra: $over" else if (aim) "Copre il punto dove si mira" else if (fixed) "Resta sempre: porta ai menu" else ""; fit(note, x1 - 2 * dp, y + 13 * dp, wide * 0.48f, 10.5f, if (over != null || aim) Color.rgb(255, 120, 108) else Theme.TEXT_DIM, Paint.Align.RIGHT, Theme.condensedBold)
                val a = y + 19 * dp; val b = a + 24 * dp; key(x0, a, x0 + 34 * dp, b, "−", z = 15f) { size(p, p.k - 0.1f) }; fit("${(p.k * 100).roundToInt()}%", x0 + 58 * dp, b - 8 * dp, 42 * dp, 11.5f, Theme.TEXT, Paint.Align.CENTER); key(x0 + 82 * dp, a, x0 + 116 * dp, b, "+", z = 15f) { size(p, p.k + 0.1f) }
                fit("Opacità", x0 + 128 * dp, b - 8 * dp, 42 * dp, 10f, Theme.TEXT_DIM, face = Theme.condensedBold); val sl = RectF(x0 + 174 * dp, a, x1 - 42 * dp, b); bar = sl; val cy = sl.centerY(); val k = ((p.a - HudPlaces.MIN_A) / (1f - HudPlaces.MIN_A)).coerceIn(0f, 1f)
                ink.fill.color = Color.argb(70, 255, 255, 255); c.drawRoundRect(RectF(sl.left, cy - 2.5f * dp, sl.right, cy + 2.5f * dp), 2.5f * dp, 2.5f * dp, ink.fill); ink.fill.color = Theme.YELLOW; c.drawRoundRect(RectF(sl.left, cy - 2.5f * dp, sl.left + sl.width() * k, cy + 2.5f * dp), 2.5f * dp, 2.5f * dp, ink.fill); c.drawCircle(sl.left + sl.width() * k, cy, 8 * dp, ink.fill); fit("${(p.a * 100).roundToInt()}%", x1 - 2 * dp, b - 8 * dp, 34 * dp, 10.5f, Theme.TEXT, Paint.Align.RIGHT)
                val t = b + 5 * dp; val u = t + 25 * dp; val tw = (wide - 2 * g) / 3; val others = HudMode.values().filter { it != mode && p.item.modes and it.bit != 0 }
                key(x0, t, x0 + tw, u, "NASCONDI", false, !fixed, 10f) { show(p, false) }; key(x0 + tw + g, t, x0 + 2 * tw + g, u, "AL SUO POSTO", false, l.pin(mode, sel) != null, 10f) { change(l.with(mode, sel, null)) }
                key(x0 + 2 * (tw + g), t, x1, u, "COSÌ IN TUTTE", false, others.isNotEmpty() && l.pin(mode, sel) != null, 10f) { var n = l; val q = l.pin(mode, sel)!!; for (m in others) n = n.with(m, sel, q); change(n) }
            }
        }
        y += body + g; val b = y + 34 * dp; val n = 6; val kw = (wide - g * (n - 1)) / n; fun at(i: Int) = x0 + i * (kw + g)
        key(at(0), y, at(0) + kw, b, "ANNULLA", false, back.isNotEmpty(), 9.5f) { ahead.add(Hud.layout); Hud.use(back.removeAt(back.size - 1)) }; key(at(1), y, at(1) + kw, b, "RIFAI", false, ahead.isNotEmpty(), 9.5f) { back.add(Hud.layout); Hud.use(ahead.removeAt(ahead.size - 1)) }
        key(at(2), y, at(2) + kw, b, "ELEMENTI", page == 1, z = 9.5f, col = Color.WHITE) { page = if (page == 1) 0 else 1 }; key(at(3), y, at(3) + kw, b, "PRONTI", page == 2, z = 9.5f, col = Color.WHITE) { page = if (page == 2) 0 else 2 }
        key(at(4), y, at(4) + kw, b, "MANCINO", l.left, z = 9.5f, col = Theme.TEAL) { change(l.copy(left = !l.left)); sel = "" }; key(at(5), y, x1, b, "FINE", true, z = 11.5f) { finish() }; ink.dp = sc
    }

    // ---------------------------------------------------------------- the changes
    private fun set(p: HudPlace, x: Float, y: Float, k: Float, a: Float, off: Boolean, one: Boolean = false) = change(Hud.layout.with(mode, p.item.id, Hud.places.pin(x, y, k, a, off)), one)
    private fun size(p: HudPlace, k: Float, one: Boolean = false) = set(p, p.cx, p.cy, ((k * 20).roundToInt() / 20f).coerceIn(Hud.places.minK(p.item), Hud.places.maxK(p.item)), p.a, false, one)
    private fun show(p: HudPlace, on: Boolean) { if (p.item.locked) return; set(p, p.cx, p.cy, p.k, p.a, !on); if (on) sel = p.item.id else if (sel == p.item.id) sel = "" }

    // ---------------------------------------------------------------- the fingers
    private var finger = -1; private var second = -1; /** 0 nothing yet, 1 moving it, 2 sizing it, 3 the panel, 4 the opacity */ private var drag = 0
    private var held = ""; private var x0 = 0f; private var y0 = 0f; private var cx0 = 0f; private var cy0 = 0f; private var k0 = 1f; private var d0 = 1f; private var before: HudLayout? = null; private var snapped = false
    private fun begun() { if (before == null) before = Hud.layout }
    private fun pick(x: Float, y: Float): HudPlace? { val e = 6 * dp; val l = Hud.places.all.filter { visible(it) && x > it.box[0] - e && x < it.box[2] + e && y > it.box[1] - e && y < it.box[3] + e }; return l.firstOrNull { it.item.id == sel } ?: l.minByOrNull { it.w * it.h } }
    fun touch(e: MotionEvent) {
        val i = e.actionIndex; val id = e.getPointerId(i); val x = e.getX(i); val y = e.getY(i)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (finger >= 0) { val p = Hud.places[held]; if (second < 0 && p != null && (drag == 0 || drag == 1)) { second = id; begun(); drag = 2; val o = e.findPointerIndex(finger); d0 = max(20 * dp, hypot(x - e.getX(o), y - e.getY(o))); k0 = p.k; gx = Float.NaN; gy = Float.NaN }; return }
                finger = id; x0 = x; y0 = y; drag = 0; held = ""; before = null
                val p = Hud.places[sel]?.takeIf { visible(it) }
                if (p != null) { val (a, b) = grip(p); if (hypot(x - a, y - b) < 20 * dp && !panel.contains(x, y)) { held = sel; drag = 2; begun(); d0 = max(12 * dp, hypot(x - p.cx, y - p.cy)); k0 = p.k; return } }
                if (panel.contains(x, y)) { bar?.let { if (RectF(it.left - 10 * dp, it.top - 4 * dp, it.right + 10 * dp, it.bottom + 4 * dp).contains(x, y)) { held = sel; drag = 4; begun(); fade(x); return } }
                    val k = keys.lastOrNull { it.r.contains(x, y) }; if (k != null) { tick(); k.f() } else { drag = 3; cx0 = px; cy0 = py }; return }
                val q = pick(x, y); if (q == null) { sel = ""; return }; if (q.item.id != sel) { sel = q.item.id; page = 0; tick() }; held = sel; cx0 = q.cx; cy0 = q.cy
            }
            MotionEvent.ACTION_MOVE -> {
                val a = e.findPointerIndex(finger); if (finger < 0 || a < 0) return; val mx = e.getX(a); val my = e.getY(a)
                when (drag) {
                    0 -> if (held.isNotEmpty() && hypot(mx - x0, my - y0) > 7 * dp) { drag = 1; begun(); move(mx, my) }
                    1 -> move(mx, my)
                    2 -> { val p = Hud.places[held] ?: return; val b = e.findPointerIndex(second); val d = if (second >= 0 && b >= 0) hypot(e.getX(b) - mx, e.getY(b) - my) else hypot(mx - p.cx, my - p.cy); size(p, k0 * d / d0, true) }
                    3 -> { px = cx0 + mx - x0; py = cy0 + my - y0 }
                    4 -> fade(mx)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                if (id == second) { second = -1; drag = 5; return }; if (id != finger && e.actionMasked != MotionEvent.ACTION_CANCEL) return
                val b = before; if (b != null && b != Hud.layout) { back.add(b); if (back.size > 60) back.removeAt(0); ahead.clear() }
                if (drag == 3 && hypot(x - x0, y - y0) < 8 * dp) { small = !small; tick() }
                // where it really came to stand (pushed in from the edge, off the pause key) is what is kept
                if (drag == 1) Hud.places[held]?.let { set(it, it.cx, it.cy, it.k, it.a, false, true) }
                finger = -1; second = -1; drag = 0; held = ""; before = null; gx = Float.NaN; gy = Float.NaN; snapped = false
            }
        }
    }
    private fun fade(x: Float) { val r = bar ?: return; val p = Hud.places[held] ?: return; val a = HudPlaces.MIN_A + (1f - HudPlaces.MIN_A) * ((x - r.left) / r.width()).coerceIn(0f, 1f); set(p, p.cx, p.cy, p.k, max((a * 20).roundToInt() / 20f, if (p.item.locked) HudPlaces.LOCK_A else 0f), false, true) }
    private fun move(mx: Float, my: Float) {
        val p = Hud.places[held] ?: return; var x = cx0 + mx - x0; var y = cy0 + my - y0; val a = p.w / 2; val b = p.h / 2; val tol = 5 * dp; val m = Hud.places.lay.margin; gx = Float.NaN; gy = Float.NaN
        // the guides: the middle of the screen, its margins, the edges and the middles of what stands about
        var best = tol; fun tryX(line: Float, at: Float) { val d = abs(x - at); if (d < best) { best = d; gx = line; sx = at } }; sx = x
        tryX(w / 2, w / 2); tryX(m, m + a); tryX(w - m, w - m - a); val near = Hud.places.all.filter { visible(it) && it.item.id != held }
        for (q in near) { tryX(q.cx, q.cx); tryX(q.box[0], q.box[0] + a); tryX(q.box[2], q.box[2] - a) }
        best = tol; sy = y; fun tryY(line: Float, at: Float) { val d = abs(y - at); if (d < best) { best = d; gy = line; sy = at } }
        tryY(h / 2, h / 2); tryY(m, m + b); tryY(h - m, h - m - b); for (q in near) { tryY(q.cy, q.cy); tryY(q.box[1], q.box[1] + b); tryY(q.box[3], q.box[3] - b) }
        x = sx; y = sy; val on = !gx.isNaN() || !gy.isNaN(); if (on && !snapped) tick(); snapped = on; set(p, x, y, p.k, p.a, false, true)
    }
    private var sx = 0f; private var sy = 0f
}
