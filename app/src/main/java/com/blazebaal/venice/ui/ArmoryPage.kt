// The armoury (from the station's armoury room, or the police card of the Jobs page): the weapon turns in the middle under your finger (render/GameRenderer.drawArmory), round it the
// places where something can be fitted, below what there is for the one you touched, at the side what changes: every number against what is on it now. Locked things say what they want.
// jobs/Armory keeps, buys and fits; this only shows and asks.
package com.blazebaal.venice.ui

import android.graphics.*
import android.view.MotionEvent
import com.blazebaal.venice.core.Arm
import com.blazebaal.venice.core.GunLook
import com.blazebaal.venice.core.Weapons
import com.blazebaal.venice.jobs.Armory
import com.blazebaal.venice.jobs.JobStats
import com.blazebaal.venice.jobs.Jobs
import kotlin.math.*

/** what the page and the picture behind it share */
object ArmoryView {
    /** opened from the station's armoury: the page's own screen takes it up */ @Volatile var ask = false
    @Volatile var arm = Arm.PISTOL; @Volatile var slot: Weapons.Slot? = null; /** looked at, not fitted yet */ @Volatile var preview: Weapons.Att? = null
    @Volatile var yaw = 0.35f; @Volatile var pitch = 0.12f; @Volatile var zoom = 1f; @Volatile var spin = 0f; /** the finger is on it */ @Volatile var held = false
    /** where each slot is in the picture, 0..1 (x, y), by its number; NaN: not on this weapon */ val at = Array(Weapons.Slot.values().size) { floatArrayOf(Float.NaN, 0f) }
    /** the part of the picture that is free for it, 0..1: left, top, right, bottom - between the lists, over the cards, with room for the labels */ val room = floatArrayOf(0.27f, 0.25f, 0.70f, 0.66f)
    /** what it wears in the picture: what is fitted, with the one looked at in its place */
    fun worn(): List<Weapons.Att> { val f = Armory.fitted(arm); val p = preview ?: return f; return f.filter { it.slot != p.slot } + p }
    /** over the rack in the cabin: what is yours can be taken and changed, nothing is sold */ @Volatile var aboard = false
    /** the row of finishes is open; the one looked at, null: the one it has */ @Volatile var skins = false; @Volatile var look: GunLook.Skin? = null
    /** the finish it has in the picture */ fun finish(): String = look?.id ?: Armory.skin(arm)
    fun show(a: Arm) { skins = false; look = null; arm = a; slot = null; preview = null; zoom = 1f; yaw = 0.35f; pitch = 0.12f }
}

class ArmoryPage(private val ink: Ink, private val gui: Gui) {
    var onClose: () -> Unit = {}
    private val blue = Color.rgb(76, 141, 255); private val green = Color.rgb(96, 214, 134); private val red = Color.rgb(255, 92, 78); private val gold = Color.rgb(255, 199, 44); private val dp get() = ink.dp; private val c get() = ink.c
    private val free = RectF(); private var lx = 0f; private var ly = 0f; private var gap = 0f; private var turning = false; private var scroll = 0f; private var row = RectF(); private var rowW = 0f; private var sliding = false; private var moved = 0f
    private fun fit(t: String, x: Float, y: Float, w: Float, z0: Float, col: Int, face: Typeface = Theme.condensedBold, al: Paint.Align = Paint.Align.LEFT) { var z = z0; while (z > z0 * 0.7f && ink.width(t, z, face) > w) z -= 0.25f; val k = min(1f, w / max(1f, ink.width(t, z, face))); if (k < 1f) ink.text.textScaleX = k; ink.label(t, x, y, z, col, al, face); ink.text.textScaleX = 1f }
    private fun box(r: RectF, col: Int, rad: Float = 11f) { ink.fill.style = Paint.Style.FILL; ink.fill.shader = null; ink.fill.color = col; c.drawRoundRect(r, rad * dp, rad * dp, ink.fill) }
    private fun rim(r: RectF, col: Int, w: Float = 1.6f, rad: Float = 11f) { ink.stroke.color = col; ink.stroke.strokeWidth = w * dp; c.drawRoundRect(r, rad * dp, rad * dp, ink.stroke) }

    /** true: the finger turns the weapon, pinches it nearer, or slides the row; the buttons get the rest */
    fun touch(e: MotionEvent): Boolean {
        val V = ArmoryView; when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lx = e.x; ly = e.y; moved = 0f; sliding = row.contains(e.x, e.y) && rowW > row.width(); turning = !sliding && free.contains(e.x, e.y); V.held = turning; V.spin = 0f }
            MotionEvent.ACTION_POINTER_DOWN -> gap = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
            MotionEvent.ACTION_MOVE -> if (e.pointerCount > 1 && turning) { val g = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)); if (gap > 1f) V.zoom = (V.zoom * g / gap).coerceIn(0.7f, 4f); gap = g } else { val dx = e.x - lx; val dy = e.y - ly; moved += abs(dx) + abs(dy); lx = e.x; ly = e.y
                if (turning) { V.yaw += dx / dp * 0.008f; V.pitch = (V.pitch + dy / dp * 0.006f).coerceIn(-1.1f, 1.1f); V.spin = dx / dp * 0.2f } else if (sliding) scroll = (scroll - dx).coerceIn(0f, max(0f, rowW - row.width())) }
            MotionEvent.ACTION_POINTER_UP -> { val i = if (e.actionIndex == 0) 1 else 0; lx = e.getX(i); ly = e.getY(i) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { V.held = false; turning = false; sliding = false } }
        if (moved > 9 * dp) { if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_MOVE) { val q = MotionEvent.obtain(e); q.action = MotionEvent.ACTION_CANCEL; gui.touch(q); q.recycle(); return true } }
        gui.touch(e); return true
    }
    fun back(): Boolean { val V = ArmoryView; if (V.slot != null || V.skins) { V.slot = null; V.preview = null; V.skins = false; V.look = null; return true }; return false }

    private fun key(r: RectF, t: String, col: Int, on: Boolean = true, z: Float = 12f): Boolean { box(r, if (on) col else Color.argb(70, 255, 255, 255)); val lum = Color.red(col) * 0.3f + Color.green(col) * 0.59f + Color.blue(col) * 0.11f; fit(t, r.centerX(), r.centerY() + z * 0.36f * dp, r.width() - 10 * dp, z, if (on && lum > 130f) Color.rgb(8, 16, 30) else Color.WHITE, Theme.black, Paint.Align.CENTER); return gui.tapped(r) }
    /** one number of the weapon: how long its bar is, and how much longer or shorter with what is looked at */
    private fun stat(x: Float, y: Float, w: Float, name: String, now: Float, then: Float, word: String) {
        fit(name, x, y, w * 0.62f, 10f, Theme.TEXT_DIM); fit(word, x + w, y, w * 0.4f, 10f, if (abs(then - now) < 0.004f) Theme.TEXT else if (then > now) green else red, Theme.black, Paint.Align.RIGHT)
        val b = RectF(x, y + 4 * dp, x + w, y + 9 * dp); box(b, Color.argb(60, 255, 255, 255), 2.5f); val a = now.coerceIn(0.02f, 1f); val z = then.coerceIn(0.02f, 1f); box(RectF(x, b.top, x + w * min(a, z), b.bottom), Color.rgb(214, 226, 244), 2.5f); if (abs(a - z) > 0.004f) box(RectF(x + w * min(a, z), b.top, x + w * max(a, z), b.bottom), if (z > a) green else red, 2.5f) }

    fun draw(W: Float, H: Float, m: Float) {
        val V = ArmoryView; val top = m + 46 * dp; ink.fill.shader = LinearGradient(0f, 0f, 0f, top + 14 * dp, Color.argb(200, 4, 8, 16), Color.argb(0, 4, 8, 16), Shader.TileMode.CLAMP); ink.fill.style = Paint.Style.FILL; c.drawRect(0f, 0f, W, top + 14 * dp, ink.fill); ink.fill.shader = null
        val title = if (V.aboard) "Armeria di bordo" else "Armeria"; if (gui.topBar(title, W, m)) { onClose(); return }
        // who you are, what you have
        val rk = "${Armory.rankName}" + (if (Armory.toNext > 0) " · ${Armory.toNext} arresti al prossimo grado" else ""); val x0 = m + 4 * dp + ink.width(title, 26f, Theme.black) + 20 * dp; fit(rk, x0, m + 15 * dp, W * 0.4f, 12f, blue, Theme.black); fit("€ ${JobStats.euro(Jobs.cents / 100f)}", x0, m + 30 * dp, W * 0.3f, 12f, gold, Theme.black)
        // ---- the weapons, on the left
        val lw = min(168 * dp, W * 0.23f); var y = top + 4 * dp; val ch = min(66 * dp, (H - top - m - 18 * dp) / 4.2f)
        for (d in Weapons.defs.values) { val r = RectF(m, y, m + lw, y + ch); y += ch + 8 * dp; val on = V.arm == d.arm; val own = Armory.has(d.arm.id) || V.aboard && Armory.lent(d.arm); if (V.aboard && !own) { y -= ch + 8 * dp; continue }; box(r, if (on) Color.argb(235, 30, 62, 124) else Color.argb(190, 12, 20, 34)); rim(r, if (on) Color.rgb(140, 184, 255) else Color.argb(70, 200, 220, 255))
            fit(d.name.uppercase(), r.left + 11 * dp, r.top + 19 * dp, r.width() - 20 * dp, 12.5f, Theme.TEXT, Theme.black)
            val carried = !d.arm.long || Armory.long == d.arm; val s = if (own) (if (carried) "In dotazione" else "Nell'armadio") else if (Armory.rank < d.rank) "Grado: ${Weapons.RANKS[d.rank].first}" else "€ ${JobStats.euro(d.price.toFloat())}"; if (!own) lock(r.right - 16 * dp, r.top + 17 * dp); fit(s, r.left + 11 * dp, r.top + 35 * dp, r.width() - 20 * dp, 10f, if (own) (if (carried) green else Theme.TEXT_DIM) else gold)
            if (r.height() > 52 * dp) fit("${Armory.fitted(d.arm).size} accessori montati", r.left + 11 * dp, r.top + 50 * dp, r.width() - 20 * dp, 9.5f, Theme.TEXT_DIM); if (gui.tapped(r)) { V.show(d.arm); scroll = 0f; com.blazebaal.venice.audio.Audio.ui() } }
        val def = Weapons.defs[V.arm] ?: return; val own = Armory.has(def.arm.id) || V.aboard && Armory.lent(def.arm)
        // ---- the numbers, on the right
        val rw = min(196 * dp, W * 0.26f); val rx = W - m - rw; val pr = RectF(rx - 12 * dp, top + 4 * dp, W - m, top + 4 * dp + 190 * dp); box(pr, Color.argb(178, 10, 16, 28), 14f); fit(def.name.uppercase(), rx, pr.top + 18 * dp, rw - 12 * dp, 13f, Theme.TEXT, Theme.black)
        val a = Armory.stats(V.arm); val b = Weapons.stats(V.arm, V.worn()); val sw = rw - 12 * dp; var sy = pr.top + 37 * dp; val st = (pr.height() - 46 * dp) / 6f
        stat(rx, sy, sw, "Danno", a.power / 2.6f, b.power / 2.6f, "${(b.power * 34).roundToInt()}"); sy += st
        stat(rx, sy, sw, "Cadenza", min(1f, 0.09f / a.every), min(1f, 0.09f / b.every), "${(60f / b.every).roundToInt()}/min"); sy += st
        stat(rx, sy, sw, "Stabilità", 1f - a.sway * 0.7f, 1f - b.sway * 0.7f, "${((1f - b.sway * 0.7f) * 100).roundToInt()}"); sy += st
        stat(rx, sy, sw, "Controllo rinculo", 1f - a.kick / 3f, 1f - b.kick / 3f, "${((1f - b.kick / 3f) * 100).roundToInt()}"); sy += st
        stat(rx, sy, sw, "Caricatore", a.mag / 62f, b.mag / 62f, "${b.mag} colpi"); sy += st
        stat(rx, sy, sw, "Ricarica", 1f - a.load / 4.6f, 1f - b.load / 4.6f, String.format(java.util.Locale.ITALY, "%.1f s", b.load))
        if (b.zoom > 1.01f) fit("Ingrandimento ${String.format(java.util.Locale.ITALY, "%.1f", b.zoom)}x" + (if (b.quiet) " · silenziata" else ""), rx, pr.bottom + 13 * dp, rw, 10f, blue) else if (b.quiet) fit("Silenziata", rx, pr.bottom + 13 * dp, rw, 10f, blue)
        if (V.aboard) gear(m, lw, y + 4 * dp)
        // ---- the bottom: what there is for the place touched, or the weapon itself
        val bh = 74 * dp; val bx = m + lw + 14 * dp; row = RectF(bx, H - m - bh, W - m, H - m); free.set(bx, top, pr.left - 6 * dp, row.top - 6 * dp); V.room.let { it[0] = (free.left + 10 * dp) / W; it[1] = (free.top + 30 * dp) / H; it[2] = (free.right - 10 * dp) / W; it[3] = (free.bottom - 24 * dp) / H }; val sl = V.slot
        if (V.skins) finishes(def) else if (sl == null) { rowW = 0f; val fr = RectF(row.left, row.bottom - 90 * dp, row.left + 210 * dp, row.bottom - 50 * dp); val now = GunLook.skin(Armory.skin(V.arm)); if (own && GunLook.skins.size > 1 && key(fr, "FINITURA · ${now.name.uppercase()}", Color.rgb(70, 96, 150), true, 11f)) { V.skins = true; V.look = null; scroll = 0f; com.blazebaal.venice.audio.Audio.ui() }; val r = RectF(row.left, row.bottom - 44 * dp, row.left + 210 * dp, row.bottom)
            if (!own) { val why = Armory.locked(def.rank, def.price); if (key(r, if (why.isEmpty()) "ACQUISTA · € ${JobStats.euro(def.price.toFloat())}" else why.uppercase(), gold, why.isEmpty())) if (why.isEmpty()) Armory.buy(def.arm.id) }
            else if (def.arm.long) { val on = Armory.long == def.arm; if (key(r, if (V.aboard) (if (on) "RIMETTI A POSTO" else "PRENDI") else if (on) "RIPONI NELL'ARMADIO" else "PORTA CON TE", if (on) Color.rgb(74, 88, 112) else green)) { Armory.carry(if (on) null else def.arm); if (V.aboard) com.blazebaal.venice.jobs.RaidRun.arm = if (on) Arm.PISTOL else def.arm } }
            fit(if (own) "Tocca un punto dell'arma per montare un accessorio · trascina per girarla, due dita per ingrandirla" else "Puoi guardarla e provare gli accessori anche prima di averla", r.right + 14 * dp, r.centerY() + 4 * dp, row.right - r.right - 14 * dp, 10.5f, Theme.TEXT_DIM) }
        else { val l = Weapons.atts.filter { it.slot == sl && V.arm in it.on && (!V.aboard || Armory.has(it.id)) }; val cw = 152 * dp; rowW = l.size * (cw + 8 * dp) - 8 * dp; scroll = scroll.coerceIn(0f, max(0f, rowW - row.width())); val sv = c.save(); c.clipRect(row.left, row.top - 4 * dp, row.right, row.bottom + 4 * dp)
            if (l.isEmpty()) fit(if (V.aboard) "Non hai ancora niente per questo punto: si compra in armeria, alla stazione" else "Niente da montare qui su quest'arma", row.left, row.centerY(), row.width(), 12f, Theme.TEXT_DIM)
            for ((i, q) in l.withIndex()) { val r = RectF(row.left + i * (cw + 8 * dp) - scroll, row.top, row.left + i * (cw + 8 * dp) - scroll + cw, row.bottom); if (r.right < row.left || r.left > row.right) continue; val on = Armory.fittedIn(V.arm, sl) === q; val has = Armory.has(q.id); val sel = V.preview === q; box(r, if (on) Color.argb(235, 26, 84, 52) else if (sel) Color.argb(235, 30, 62, 124) else Color.argb(205, 12, 20, 34)); rim(r, if (sel) Color.rgb(140, 184, 255) else if (on) green else Color.argb(70, 200, 220, 255))
                fit(q.name.uppercase(), r.left + 10 * dp, r.top + 17 * dp, cw - 20 * dp, 11.5f, Theme.TEXT, Theme.black); fit(says(q), r.left + 10 * dp, r.top + 31 * dp, cw - 20 * dp, 9.5f, Theme.TEXT_DIM); val why = if (has) "" else Armory.locked(q.rank, q.price); val kr = RectF(r.left + 8 * dp, r.bottom - 33 * dp, r.right - 8 * dp, r.bottom - 7 * dp)
                if (!has && why.isNotEmpty()) { lock(r.right - 14 * dp, r.top + 13 * dp) }
                val hit = key(kr, if (on) "TOGLI" else if (has) "MONTA" else if (why.isNotEmpty()) why else "€ ${JobStats.euro(q.price.toFloat())}", if (on) Color.rgb(74, 88, 112) else if (has) green else gold, why.isEmpty(), 10.5f)
                if (hit && why.isEmpty()) { if (!has) Armory.buy(q.id); if (Armory.has(q.id)) { if (!on || has) Armory.toggle(V.arm, q); V.preview = null } } else if (hit || gui.tapped(r)) { V.preview = if (V.preview === q) null else q; com.blazebaal.venice.audio.Audio.ui() } }
            c.restoreToCount(sv) }
        // ---- the places on it: no label over another
        val put = ArrayList<RectF>()
        if (!V.skins) for (q in Weapons.Slot.values()) { val p = V.at[q.ordinal]; if (p[0].isNaN()) continue; val px = p[0] * W; val py = p[1] * H; val f = Armory.fittedIn(V.arm, q); val up = q == Weapons.Slot.OPTIC || q == Weapons.Slot.STOCK || q == Weapons.Slot.SIDE; val w = max(ink.width(q.title, 10f, Theme.black), ink.width(f?.name ?: "vuoto", 9f)) + 20 * dp
            val dx = when (q) { Weapons.Slot.MUZZLE -> 26f; Weapons.Slot.STOCK -> -30f; Weapons.Slot.SIDE -> 44f; Weapons.Slot.UNDER -> 34f; Weapons.Slot.MAG -> -34f; else -> 0f } * dp; val cx = (px + dx).coerceIn(free.left + w / 2, max(free.left + w / 2, free.right - w / 2)); val cy = (py + (if (up) -58 else 58) * dp).coerceIn(free.top + 17 * dp, max(free.top + 17 * dp, free.bottom - 17 * dp)); val r = RectF(cx - w / 2, cy - 16 * dp, cx + w / 2, cy + 16 * dp); for (k in 0..5) { val o = put.firstOrNull { RectF.intersects(it, r) } ?: break; val left = o.left - 5 * dp - w; if (left >= free.left && k < 3) r.offsetTo(left, r.top) else r.offsetTo(r.left, if (up) o.bottom + 5 * dp else o.top - 5 * dp - 32 * dp) }; put.add(RectF(r))
            ink.stroke.color = Color.argb(150, 190, 214, 255); ink.stroke.strokeWidth = 1.2f * dp; c.drawLine(px, py, r.centerX(), if (up) r.bottom else r.top, ink.stroke); ink.fill.style = Paint.Style.FILL; ink.fill.color = if (V.slot == q) gold else Color.WHITE; c.drawCircle(px, py, 3.4f * dp, ink.fill)
            box(r, if (V.slot == q) Color.argb(240, 30, 62, 124) else Color.argb(205, 12, 20, 34), 9f); rim(r, if (V.slot == q) gold else Color.argb(90, 200, 220, 255), 1.3f, 9f); ink.label(q.title, r.centerX(), r.top + 13 * dp, 10f, Theme.TEXT, Paint.Align.CENTER, Theme.black); ink.label(f?.name ?: "vuoto", r.centerX(), r.top + 25 * dp, 9f, if (f != null) green else Theme.TEXT_DIM, Paint.Align.CENTER)
            if (gui.tapped(r)) { V.slot = if (V.slot == q) null else q; V.preview = null; scroll = 0f; com.blazebaal.venice.audio.Audio.ui() } }
    }
    /** the finishes: each with a sample of itself; the one touched is tried on in the picture */
    private fun finishes(def: Weapons.Def) {
        val V = ArmoryView; val l = GunLook.skins.filter { !V.aboard || Armory.has(it.own) }; val cw = 132 * dp; rowW = l.size * (cw + 8 * dp) - 8 * dp; scroll = scroll.coerceIn(0f, max(0f, rowW - row.width())); val sv = c.save(); c.clipRect(row.left, row.top - 30 * dp, row.right, row.bottom + 4 * dp)
        fit("FINITURE · ${def.name}", row.left, row.top - 9 * dp, row.width() * 0.6f, 11f, Theme.TEXT, Theme.black); val now = GunLook.skin(Armory.skin(V.arm))
        for ((i, q) in l.withIndex()) { val r = RectF(row.left + i * (cw + 8 * dp) - scroll, row.top, row.left + i * (cw + 8 * dp) - scroll + cw, row.bottom); if (r.right < row.left || r.left > row.right) continue; val on = now === q; val has = Armory.has(q.own); val sel = V.look === q; box(r, if (on) Color.argb(235, 26, 84, 52) else if (sel) Color.argb(235, 30, 62, 124) else Color.argb(205, 12, 20, 34)); rim(r, if (sel) Color.rgb(140, 184, 255) else if (on) green else Color.argb(70, 200, 220, 255))
            val t = RectF(r.left + 8 * dp, r.top + 7 * dp, r.left + 38 * dp, r.top + 37 * dp); GunPics.of(q.file, true)?.let { b -> val k = c.save(); ink.path.reset(); ink.path.addRoundRect(t, 6 * dp, 6 * dp, Path.Direction.CW); c.clipPath(ink.path); ink.fill.color = Color.WHITE; ink.fill.isFilterBitmap = true; c.drawBitmap(b, null, t, ink.fill); c.restoreToCount(k) } ?: box(t, Color.rgb(58, 62, 70), 6f)
            fit(q.name.uppercase(), t.right + 8 * dp, r.top + 19 * dp, r.right - t.right - 14 * dp, 11f, Theme.TEXT, Theme.black); fit(if (has) (if (on) "Sull'arma" else "Tua") else "€ ${JobStats.euro(q.price.toFloat())}", t.right + 8 * dp, r.top + 33 * dp, r.right - t.right - 14 * dp, 9.5f, if (has) green else gold)
            val why = if (has) "" else Armory.locked(q.rank, q.price); val hit = key(RectF(r.left + 8 * dp, r.bottom - 31 * dp, r.right - 8 * dp, r.bottom - 7 * dp), if (on) "MONTATA" else if (has) "APPLICA" else if (why.isNotEmpty()) why else "ACQUISTA", if (on) Color.rgb(74, 88, 112) else if (has) green else gold, why.isEmpty(), 10f)
            if (hit && why.isEmpty()) { if (!has) Armory.buy(q.own); if (Armory.has(q.own)) { Armory.paint(V.arm, q); V.look = null } } else if (hit || gui.tapped(r)) { V.look = if (V.look === q) null else q; com.blazebaal.venice.audio.Audio.ui() } }
        c.restoreToCount(sv)
    }
    /** what hangs beside the rack: the helmet and the vest, on you or on their hooks */
    private fun gear(x: Float, w: Float, y0: Float) {
        var y = y0; fit("ADDOSSO · ${Armory.points} PUNTI VITA", x, y + 10 * dp, w, 10.5f, if (Armory.points > 100) green else Theme.TEXT_DIM, Theme.black); y += 16 * dp
        for (k in 0..1) { val on = if (k == 0) Armory.helmet else Armory.vest; val h = (w - 6 * dp) / 2; val r = RectF(x + k * (h + 6 * dp), y, x + k * (h + 6 * dp) + h, y + 34 * dp); if (key(r, if (k == 0) "CASCO" else "GIUBBOTTO", if (on) green else Color.rgb(74, 88, 112), true, 11f)) { if (k == 0) Armory.helmet = !on else Armory.vest = !on; com.blazebaal.venice.audio.Audio.event(com.blazebaal.venice.audio.Audio.EV_GUN, 0.7f, Float.NaN, Float.NaN, 12f) } }
    }
    /** what it changes, in a few words */
    private fun says(a: Weapons.Att): String { val l = ArrayList<String>(); if (a.mag != 0) l.add("${if (a.mag > 0) "+" else ""}${a.mag} colpi"); fun pc(k: Float, w: String) { if (abs(k - 1f) > 0.005f) l.add("${if (k < 1f) "-" else "+"}${(abs(k - 1f) * 100).roundToInt()}% $w") }; if (a.zoom > 1.01f) l.add(String.format(java.util.Locale.ITALY, "%.1fx", a.zoom)); pc(a.kick, "rinculo"); pc(a.sway, "oscillazione"); pc(a.load, "ricarica"); if (a.quiet) l.add("sparo attutito"); if (a.light) l.add("illumina dove miri"); if (a.laser) l.add(if ("green" in a.id) "punto verde" else "punto rosso"); return l.joinToString(" · ") }
    private fun lock(x: Float, y: Float) { ink.stroke.color = gold; ink.stroke.strokeWidth = 1.6f * dp; c.drawArc(RectF(x - 3.4f * dp, y - 8 * dp, x + 3.4f * dp, y - 1 * dp), 180f, 180f, false, ink.stroke); box(RectF(x - 5 * dp, y - 4.5f * dp, x + 5 * dp, y + 3.5f * dp), gold, 1.6f) }
}
