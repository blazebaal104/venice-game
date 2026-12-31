// The Lavori page: one wide card a row, two whole ones on the screen, scrolling with the finger - the boat of the job on the
// left; its name, what you did so far and the shift button on the right, the three upgrade ladders under them. Each job has its own colours and its own pattern on the card. The taxi's boat is live 3D (the GL view shows
// through a hole); the others are pictures rendered from the very boats you drive (tools/blender/jobs/render_cards.py).
// Texts wrap and shrink to their boxes (WordFit): nothing is ever cut.
package com.blazebaal.venice.ui

import android.content.Context
import android.graphics.*
import com.blazebaal.venice.core.WordFit
import com.blazebaal.venice.jobs.JobBook
import com.blazebaal.venice.jobs.JobStats
import com.blazebaal.venice.jobs.Jobs
import kotlin.math.*

class JobsPage(private val ctx: Context, private val ink: Ink, private val gui: Gui) {
    /** a job's colours: the card from its bright corner to its deep one, the title, the lines under it, the button's words */
    class Style(val hi: Int, val mid: Int, val lo: Int, val title: Int, val sub: Int, val accent: Int, val rim: Int)
    class Card(val id: String, val title: String, val blurb: String, val tracks: List<Jobs.Track>, val icons: List<String>, val def: JobBook.Def?)

    private fun rgb(h: Int) = h or 0xFF000000.toInt()
    private val styles get() = Companion.styles
    companion object { private fun rgb(h: Int) = h or 0xFF000000.toInt()
    val styles = mapOf(
        "taxi" to Style(rgb(0xFFDE5C), rgb(0xFAB61E), rgb(0xDE7808), rgb(0x2E1A02), rgb(0x5A3404), rgb(0xFFC72C), rgb(0xFFF8D7)),
        "pesca" to Style(rgb(0x4FE0E4), rgb(0x159AB2), rgb(0x07506E), rgb(0xFFFFFF), rgb(0xE2FBFF), rgb(0x7DF0FF), rgb(0xD9FCFF)),
        "traghetto" to Style(rgb(0x5B4A46), rgb(0x241A1C), rgb(0x0C0709), rgb(0xF7E3AE), rgb(0xE9D9BC), rgb(0xF0CE78), rgb(0xD9B25E)),
        "polizia" to Style(rgb(0x6EA8FF), rgb(0x2458C8), rgb(0x0B2468), rgb(0xFFFFFF), rgb(0xDFEAFF), rgb(0xA9CBFF), rgb(0xD6E5FF)),
        "ambulanza" to Style(rgb(0xFFB070), rgb(0xF0572E), rgb(0xA31B12), rgb(0xFFFFFF), rgb(0xFFEBDD), rgb(0xFFC29A), rgb(0xFFE7D6)),
        "merci" to Style(rgb(0xB7C487), rgb(0x66803C), rgb(0x2C3F1A), rgb(0xFFFFFF), rgb(0xF1F7DE), rgb(0xD6EC9A), rgb(0xECF6CF))) }
    val cards: List<Card> by lazy {
        fun of(d: JobBook.Def) = Card(d.id, d.title, d.blurb, d.tracks, d.icons, d)
        listOf(Card("taxi", "Taxi d'acqua", "Porta i passeggeri dove devono andare: guida morbida, stelle e mance.", Jobs.TAXI, listOf("engine", "seat", "shield"), null)) +
            listOf("pesca", "traghetto", "polizia", "ambulanza", "merci").mapNotNull { id -> JobBook.ALL.firstOrNull { it.id == id }?.let { of(it) } }
    }
    private fun lv(k: Card, i: Int) = if (k.def == null) Jobs.level(i) else JobBook.lv(k.def, i)

    /** the taxi's window as it is on the screen now (empty: scrolled away) */
    val live = RectF()
    private var scroll = 0f
    /** the job you asked for while another shift is on: the question over the page */
    private var ask: Card? = null
    private val hole = Path()
    private val pics = HashMap<String, Bitmap?>()
    private fun pic(id: String) = pics.getOrPut(id) { try { ctx.assets.open("jobs/cards/$id.webp").use { BitmapFactory.decodeStream(it) } } catch (e: Exception) { null } }
    private val dp get() = ink.dp
    private val c get() = ink.c
    private var taps = true
    private fun tap(r: RectF) = taps && gui.tapped(r)
    private var peekId = ""; private var peekOff = Float.MAX_VALUE
    fun reset() { ask = null; friends = false }
    /** back closes the question first */
    fun back(): Boolean { if (friends) { friends = false; return true }; if (ask == null) return false; ask = null; return true }
    /** for the self test: bring a job's card to the top */
    fun show(id: String) { showId = id }
    private var showId = ""
    fun askFor(id: String) { ask = cards.firstOrNull { it.id == id } }

    /** what the page asks its screen to do */
    var onRaces: () -> Unit = {}; /** the taxi's window shut: another page comes */ fun leaveLive() { live.setEmpty(); Controls.menuBoatRect = IntArray(4); Controls.menuTaxi = false }
    var onClose: () -> Unit = {}; var onUpgrades: (JobBook.Def?, Int) -> Unit = { _, _ -> }; var onDiary: () -> Unit = {}; var onArmory: () -> Unit = {}; var onProfile: () -> Unit = {}

    // ---------------------------------------------------------------- words
    /** [t] in the box [w] wide and [h] high from the top [y]: on as many lines as fit, smaller if it must; returns the height used */
    private fun words(t: String, x: Float, y: Float, w: Float, h: Float, size: Float, least: Float, col: Int, face: Typeface, center: Boolean = false): Float {
        val f = WordFit.fit(t, w, h / dp, size, least) { s, z -> ink.width(s, z, face) }
        for ((i, l) in f.lines.withIndex()) ink.label(l, if (center) x + w / 2 else x, y + (f.size * 0.86f + i * f.size * WordFit.LEAD) * dp, f.size, col, if (center) Paint.Align.CENTER else Paint.Align.LEFT, face)
        return f.lines.size * f.size * WordFit.LEAD * dp
    }

    // ---------------------------------------------------------------- the page
    fun draw(W: Float, H: Float, m: Float, k: Float) {
        GameState.jobPeek = peekId; peekOff = Float.MAX_VALUE
        taps = ask == null && !friends
        val area = RectF(m, m + 46 * dp, W - m, H)
        val gap = 11 * dp
        // two whole cards on a phone lying down, the others a flick away
        val ch = ((area.height() - gap - 14 * dp) / 2).coerceIn(136 * dp, 166 * dp)
        val total = cards.size * (ch + gap) - gap + 12 * dp + m
        if (showId.isNotEmpty()) { val i = cards.indexOfFirst { it.id == showId }; if (i >= 0) scroll = -i * (ch + gap); showId = "" }
        if (taps) { val d = gui.consumeScrollIn(area); scroll += d } else { gui.consumeScroll(); gui.stopFling() }
        val least = min(0f, area.height() - total)
        if (scroll < least || scroll > 0f) { scroll = scroll.coerceIn(least, 0f); if (!gui.pressed) gui.stopFling() }
        // the hole for the taxi's 3D, before the backdrop
        val ty = area.top + 6 * dp + scroll; val tr = RectF(area.left, ty, area.right, ty + ch); val win = window(tr)
        val seen = RectF(win); val vis = seen.intersect(area.left, area.top, area.right, area.bottom) && seen.height() > 4 * dp
        val sv0 = c.save()
        if (vis) { hole.reset(); hole.addRoundRect(win, 13 * dp, 13 * dp, Path.Direction.CW); val q = Path(); q.addRect(area, Path.Direction.CW); hole.op(q, Path.Op.INTERSECT); c.clipOutPath(hole); live.set(win) } else live.setEmpty()
        ink.backdrop(W, H, 245)
        if (gui.topBar("Lavori", W, m) && taps) { c.restoreToCount(sv0); onClose(); return }
        // the profile (jobs/Profile): every job's numbers, the records, the achievements
        run {
            val A = com.blazebaal.venice.core.Achievements; val t = "Profilo  ${A.unlocked.size}/${A.GOALS.size}"
            val x = m + 4 * dp + ink.width("Lavori", 26f, Theme.black) + 20 * dp; val pr = RectF(x, m + 2 * dp, x + ink.width(t, 12f, Theme.black) + 50 * dp, m + 34 * dp)
            ink.panel(pr, pr.height() / 2, Color.argb(160, 255, 214, 90)); ink.icon("trophy", pr.left + 18 * dp, pr.centerY(), Theme.YELLOW, 0.65f)
            ink.label(t, pr.left + 34 * dp, pr.centerY() + 4.3f * dp, 12f, Theme.TEXT, face = Theme.black)
            if (tap(pr)) { c.restoreToCount(sv0); onProfile(); return }
            // the armoury (ui/ArmoryPage)
            val at = "Armeria"; val aw = ink.width(at, 12f, Theme.black); val ar = RectF(pr.right + 8 * dp + ink.width("Gare", 12f, Theme.black) + 76 * dp, pr.top, pr.right + 8 * dp + ink.width("Gare", 12f, Theme.black) + 76 * dp + aw + 50 * dp, pr.bottom); ink.panel(ar, ar.height() / 2, Color.argb(200, 110, 168, 255)); ink.icon("target", ar.left + 18 * dp, ar.centerY(), Color.rgb(150, 190, 255), 0.65f); ink.label(at, ar.left + 33 * dp, ar.centerY() + 4.3f * dp, 12f, Theme.TEXT, face = Theme.black)
            if (tap(ar)) { c.restoreToCount(sv0); onArmory(); return }
            // the races (ui/RacePage)
            val gt = "Gare"; val go = run { com.blazebaal.venice.jobs.RaceRun.look(); com.blazebaal.venice.jobs.RaceRun.open.count { it.lobby && !it.private } }; val gw = ink.width(gt, 12f, Theme.black); val gr = RectF(pr.right + 8 * dp, pr.top, pr.right + 8 * dp + gw + (if (go > 0) 66 else 48) * dp, pr.bottom)
            ink.panel(gr, gr.height() / 2, Color.argb(220, 255, 214, 60), Color.rgb(74, 58, 12), Color.rgb(44, 32, 6)); ink.icon("flag", gr.left + 18 * dp, gr.centerY(), Theme.YELLOW, 0.65f); ink.label(gt, gr.left + 33 * dp, gr.centerY() + 4.3f * dp, 12f, Theme.YELLOW, face = Theme.black)
            if (go > 0) { ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.YELLOW; c.drawCircle(gr.right - 16 * dp, gr.centerY(), 8 * dp, ink.fill); ink.label("$go", gr.right - 16 * dp, gr.centerY() + 3.6f * dp, 10f, Theme.INK, Paint.Align.CENTER, Theme.black) }
            if (tap(gr)) { c.restoreToCount(sv0); onRaces(); return }
        }
        val sv = c.save(); c.clipRect(0f, area.top, W, area.bottom)
        for ((i, card) in cards.withIndex()) {
            val e = ((k * 1.7f - i * 0.18f).coerceIn(0f, 1f)).let { 1f - (1f - it) * (1f - it) }
            val y = area.top + 6 * dp + scroll + i * (ch + gap)
            if (y + ch + 8 * dp < area.top || y > area.bottom) continue
            card(RectF(area.left, y, area.right, y + ch), card, area, if (card.id == "taxi") 1f else e)
        }
        c.restoreToCount(sv); c.restoreToCount(sv0)
        // the cards fade out under the top bar's line; how far down the list you are
        val bh = area.height() * area.height() / total; val by = area.top + (area.height() - bh) * (if (least < 0f) scroll / least else 0f)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(if (gui.pressed || gui.gliding) 150 else 60, 200, 226, 255)
        c.drawRoundRect(RectF(W - m * 0.55f, by + 4 * dp, W - m * 0.55f + 3 * dp, by + bh - 4 * dp), 1.5f * dp, 1.5f * dp, ink.fill)
        ask?.let { question(W, H, it) }; if (friends) friendList(W, H)
    }
    private fun window(r: RectF) = RectF(r.left + 9 * dp, r.top + 9 * dp, r.left + 9 * dp + min(r.width() * 0.34f, r.height() * 1.55f), r.bottom - 9 * dp)

    private fun card(r: RectF, k: Card, area: RectF, e: Float) {
        val st = styles.getValue(k.id); val rad = 19 * dp; val t = (System.nanoTime() / 1e6 % 1e7).toFloat()
        // the card nearest the middle of the page is the one you are looking at: its pontoon is read already (render/GameRenderer.peekTick)
        val off = abs(r.centerY() - area.centerY()); if (ask?.let { it === k } ?: (off < peekOff)) { peekOff = if (ask != null) -1f else off; peekId = k.id }
        val active = JobBook.active == k.id || (k.id == "taxi" && GameState.taxiOn)
        val sv = c.save(); c.translate(0f, (1f - e) * 26 * dp)
        // the glow under it, then the colour: bright at the top left, deep at the bottom right
        ink.fill.style = Paint.Style.FILL
        val pulse = 0.5f + 0.5f * sin(t / 420f)
        ink.fill.color = Color.argb(if (active) (110 + 70 * pulse).toInt() else 60, Color.red(st.hi), Color.green(st.hi), Color.blue(st.hi))
        val g = if (active) 5 * dp else 3 * dp; c.drawRoundRect(RectF(r.left - g, r.top - (if (active) g else 0f), r.right + g, r.bottom + g + 3 * dp), rad + g, rad + g, ink.fill)
        ink.fill.alpha = 255; ink.fill.shader = LinearGradient(r.left, r.top, r.right, r.bottom, intArrayOf(st.hi, st.mid, st.lo), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRoundRect(r, rad, rad, ink.fill); ink.fill.shader = null
        val clip = c.save(); ink.path.reset(); ink.path.addRoundRect(r, rad, rad, Path.Direction.CW); c.clipPath(ink.path)
        ink.fill.alpha = 255; ink.fill.shader = RadialGradient(r.left + r.width() * 0.34f, r.top, r.width() * 0.6f, Color.argb(if (k.id == "traghetto") 60 else 105, 255, 255, 235), Color.argb(0, 255, 255, 235), Shader.TileMode.CLAMP)
        c.drawRect(r, ink.fill); ink.fill.shader = null
        pattern(r, k.id, t)
        sweep(r, t + k.id.hashCode() % 4000)
        ink.icon(com.blazebaal.venice.jobs.Banners.icons.getValue(k.id), r.right - r.height() * 0.3f, r.top + r.height() * 0.36f, Color.argb(28, Color.red(st.title), Color.green(st.title), Color.blue(st.title)), r.height() / (24 * dp) * 0.75f)
        c.restoreToCount(clip)
        ink.stroke.color = if (active) Color.WHITE else Color.argb(150, Color.red(st.rim), Color.green(st.rim), Color.blue(st.rim)); ink.stroke.strokeWidth = (if (active) 2.6f else 1.5f) * dp; c.drawRoundRect(r, rad, rad, ink.stroke)

        val win = window(r)
        if (k.id == "taxi") { } else scene(win, k, st, t)
        ink.stroke.color = Color.argb(200, Color.red(st.rim), Color.green(st.rim), Color.blue(st.rim)); ink.stroke.strokeWidth = 2 * dp; c.drawRoundRect(win, 13 * dp, 13 * dp, ink.stroke)
        if (active) {
            val s = "IN SERVIZIO"; val tw = ink.width(s, 8f, Theme.black, 0.06f)
            val p = RectF(win.left + 6 * dp, win.top + 6 * dp, win.left + 6 * dp + tw + 22 * dp, win.top + 23 * dp)
            ink.fill.color = Color.argb(215, 6, 14, 24); c.drawRoundRect(p, p.height() / 2, p.height() / 2, ink.fill)
            ink.fill.color = Color.argb((140 + 115 * pulse).toInt(), 90, 240, 150); c.drawCircle(p.left + 9 * dp, p.centerY(), 3.2f * dp, ink.fill)
            ink.label(s, p.left + 16 * dp, p.centerY() + 2.9f * dp, 8f, Color.WHITE, face = Theme.black, spacing = 0.06f)
        }

        // ---- the name, what you did so far, the button at the right
        val x0 = win.right + 15 * dp; val x1 = r.right - 12 * dp
        val bh = 37 * dp; val sb = RectF(x1 - 148 * dp, r.top + 11 * dp, x1, r.top + 11 * dp + bh)
        // the fish diary has its own button, beside the shift's
        val q0 = if (k.id == "polizia" && Settings.online) RectF(sb.left - 8 * dp - 104 * dp, sb.top, sb.left - 8 * dp, sb.bottom) else if (k.id == "pesca") RectF(sb.left - 8 * dp - 82 * dp, sb.top, sb.left - 8 * dp, sb.bottom) else null
        val tw = (q0 ?: sb).left - 12 * dp - x0
        val bot = r.bottom - 10 * dp; val top = max(sb.bottom + 9 * dp, bot - 76 * dp)
        val ty = r.top + 9 * dp
        val used = words(k.title, x0, ty, tw, 26 * dp, 22f, 14f, st.title, Theme.black)
        val line = JobStats.line(k.id); val ly = ty + used
        words(if (active) "In corso: € ${JobStats.euro(JobStats.shiftEarned)} in questo turno${if (line.isEmpty()) "" else " · $line"}" else line.ifEmpty { k.blurb }, x0, ly, tw, top - 3 * dp - ly, 12f, 8.5f, st.sub, Theme.condensedBold)
        val held = taps && gui.pressed && !gui.gliding && sb.contains(gui.downX, gui.downY)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(60, 0, 0, 0); c.drawRoundRect(RectF(sb.left, sb.top + 2 * dp, sb.right, sb.bottom + 3 * dp), bh / 2, bh / 2, ink.fill)
        ink.fill.color = if (active) (if (held) rgb(0xD8E2EA) else Color.WHITE) else if (held) rgb(0x05080C) else rgb(0x141A22); c.drawRoundRect(sb, bh / 2, bh / 2, ink.fill)
        val bc = if (active) rgb(0xB3231C) else st.accent
        val coming = GameState.jobRequest == k.id || com.blazebaal.venice.core.StartLoad.it.let { it.busy && it.key == k.id }
        val bt = if (coming) "CARICO…" else if (active) "FINISCI TURNO" else "INIZIA TURNO"
        val bx = sb.centerX() - (ink.width(bt, 12f, Theme.black, 0.03f) + 21 * dp) / 2
        ink.icon(if (active) "close" else "play", bx + 7 * dp, sb.centerY(), bc, 0.66f)
        ink.label(bt, bx + 21 * dp, sb.centerY() + 4.3f * dp, 12f, bc, face = Theme.black, spacing = 0.03f)
        if (q0 != null) {
            ink.fill.color = Color.argb(80, 0, 26, 40); c.drawRoundRect(q0, bh / 2, bh / 2, ink.fill)
            ink.stroke.color = Color.argb(200, 217, 252, 255); ink.stroke.strokeWidth = 1.3f * dp; c.drawRoundRect(q0, bh / 2, bh / 2, ink.stroke)
            val qx = q0.centerX() - (ink.width(if (k.id == "polizia") "Con un amico" else "Diario", 12f, Theme.black) + 20 * dp) / 2
            ink.icon(if (k.id == "polizia") "person" else "fish", qx + 8 * dp, q0.centerY(), Color.WHITE, 0.58f); ink.label(if (k.id == "polizia") "Con un amico" else "Diario", qx + 20 * dp, q0.centerY() + 4.3f * dp, 12f, Color.WHITE, face = Theme.black)
            if (visible(q0, area) && tap(q0)) { if (k.id == "polizia") friends = true else onDiary(); c.restoreToCount(sv); return }
        }

        // ---- the ladders: what is fitted now, how far up
        val nt = k.tracks.size; val tg = (if (nt > 3) 6 else 8) * dp; val w3 = (x1 - x0 - (nt - 1) * tg) / nt
        for (i in 0 until nt) {
            val q = RectF(x0 + i * (w3 + tg), top, x0 + i * (w3 + tg) + w3, bot)
            tile(q, k, i, st)
            if (visible(q, area) && tap(q)) { onUpgrades(k.def, i); c.restoreToCount(sv); return }
        }
        c.restoreToCount(sv)
        if (visible(sb, area) && tap(sb)) { press(k, active); return }
        if (visible(r, area) && r.contains(gui.downX, gui.downY) && tap(RectF(r.left, max(r.top, area.top), r.right, r.bottom))) onUpgrades(k.def, 0)
    }
    /** a button half under the top bar isn't there to be tapped */
    private fun visible(q: RectF, area: RectF) = q.centerY() > area.top

    private fun press(k: Card, active: Boolean) {
        if (com.blazebaal.venice.core.StartLoad.it.busy || GameState.jobRequest != null) return           // one is on its way
        if (active) { GameState.jobRequest = "-"; onClose(); return }
        if (JobBook.active != null || GameState.taxiOn) { ask = k; return }
        GameState.jobRequest = k.id; onClose()
    }

    private fun tile(q: RectF, k: Card, i: Int, st: Style) {
        val tr = k.tracks[i]; val l = lv(k, i); val n = tr.items.size - 1
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(118, 8, 10, 16); c.drawRoundRect(q, 13 * dp, 13 * dp, ink.fill)
        ink.stroke.color = Color.argb(80, 255, 255, 240); ink.stroke.strokeWidth = 1 * dp; c.drawRoundRect(q, 13 * dp, 13 * dp, ink.stroke)
        // along the foot a bar of as many steps as there are parts to fit
        val pad = 9 * dp; val dy = q.bottom - 12 * dp; val step = (q.width() - 2 * pad - (n - 1) * 3 * dp) / n
        for (d in 0 until n) { ink.fill.color = if (d < l) st.accent else Color.argb(70, 255, 255, 255); val a = q.left + pad + d * (step + 3 * dp); c.drawRoundRect(RectF(a, dy, a + step, dy + 4.5f * dp), 2.2f * dp, 2.2f * dp, ink.fill) }
        // over it the badge; beside it the ladder's name with the step, and what is fitted
        val br = (if (k.tracks.size > 3) 11 else 14) * dp; val cy = (q.top + dy) / 2 + 1 * dp
        ink.ringBadge(q.left + pad + br, cy, br, cols[i], k.icons[i])
        val nx = q.left + pad + br * 2 + 7 * dp; val nw = q.right - pad - nx
        val lv = if (l == n) "MAX" else "$l/$n"; val lw = ink.width(lv, 10f, Theme.black)
        ink.label(lv, q.right - pad, cy - 5 * dp, 10f, Color.argb(210, 235, 240, 245), Paint.Align.RIGHT, Theme.black)
        words(tr.name, nx, cy - 17 * dp, nw - lw - 5 * dp, 16 * dp, 13f, 8.5f, Color.WHITE, Theme.black)
        words(tr.items[l].name, nx, cy + 1 * dp, nw, dy - 1 * dp - (cy + 1 * dp), 11f, 8f, st.accent, Theme.condensedBold)
    }
    private val cols = intArrayOf(Theme.C_ORANGE, Theme.C_PURPLE, Theme.C_BLUE, Theme.C_TEAL)

    // ---------------------------------------------------------------- the pictures
    /** the job's boat on a stage of its own colour: a glow behind, the water with its glints, the boat rocking on it */
    private fun scene(w: RectF, k: Card, st: Style, t: Float) {
        val sv = c.save(); ink.path.reset(); ink.path.addRoundRect(w, 13 * dp, 13 * dp, Path.Direction.CW); c.clipPath(ink.path)
        fun mix(a: Int, b: Int, f: Float) = Color.rgb((Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(), (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(), (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt())
        val night = rgb(0x050B16); val tint = if (k.id == "traghetto") rgb(0x8A6A3A) else st.mid
        ink.fill.style = Paint.Style.FILL; ink.fill.alpha = 255
        ink.fill.shader = LinearGradient(0f, w.top, 0f, w.bottom, mix(tint, night, 0.62f), mix(tint, night, 0.88f), Shader.TileMode.CLAMP); c.drawRect(w, ink.fill)
        val hy = w.top + w.height() * 0.56f
        ink.fill.shader = RadialGradient(w.centerX(), hy, w.width() * 0.62f, Color.argb(150, Color.red(tint), Color.green(tint), Color.blue(tint)), Color.argb(0, Color.red(tint), Color.green(tint), Color.blue(tint)), Shader.TileMode.CLAMP); c.drawRect(w, ink.fill); ink.fill.shader = null
        // light lying on the water, drifting
        for (q in 0 until 9) {
            val yy = hy + w.height() * (0.08f + 0.045f * q); val len = w.width() * (0.10f + 0.07f * ((q * 0.618f) % 1f)); val a = 0.5f + 0.5f * sin(t / 700f + q * 1.7f)
            val xx = w.left + w.width() * ((q * 0.382f + 0.13f) % 1f) + 8 * dp * sin(t / 1300f + q)
            ink.stroke.color = Color.argb((20 + 50 * a).toInt(), 255, 255, 255); ink.stroke.strokeWidth = 1.4f * dp; c.drawLine(xx - len / 2, yy, xx + len / 2, yy, ink.stroke)
        }
        pic(k.id)?.let { b ->
            val f = min(w.width() * 0.98f / b.width, w.height() * 0.92f / b.height); val bw = b.width * f; val bh = b.height * f
            val s2 = c.save(); c.translate(w.centerX(), w.centerY() + 2 * dp * sin(t / 800f)); c.rotate(0.9f * sin(t / 1100f))
            c.drawBitmap(b, null, RectF(-bw / 2, -bh / 2, bw / 2, bh / 2), ink.bmp); c.restoreToCount(s2)
        }
        c.restoreToCount(sv)
    }

    /** a quiet pattern of the job's own across the card */
    private fun pattern(r: RectF, id: String, t: Float) {
        val h = r.height()
        fun diagonals(col: Int, wide: Float, every: Float) { ink.stroke.color = col; ink.stroke.strokeWidth = wide * dp; var x = r.left - h; while (x < r.right) { c.drawLine(x, r.bottom, x + h, r.top, ink.stroke); x += every * dp } }
        when (id) {
            "taxi" -> diagonals(Color.argb(22, 120, 60, 0), 6f, 22f)
            "merci" -> diagonals(Color.argb(20, 10, 20, 0), 20f, 58f)
            "pesca" -> { ink.stroke.color = Color.argb(34, 255, 255, 255); ink.stroke.strokeWidth = 2 * dp
                for (q in 0 until 6) { val y0 = r.top + h * (0.14f + q * 0.16f); ink.path.reset(); ink.path.moveTo(r.left, y0); var x = r.left
                    while (x < r.right) { x += 10 * dp; ink.path.lineTo(x, y0 + sin(x / (34 * dp) + t / 1100f + q) * 5 * dp) }; c.drawPath(ink.path, ink.stroke) } }
            "polizia" -> { // the chequered band
                val s = 9 * dp; ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(24, 255, 255, 255)
                for (row in 0..1) { var x = r.left + row * s; while (x < r.right) { c.drawRect(x, r.bottom - 26 * dp + row * s, x + s, r.bottom - 26 * dp + (row + 1) * s, ink.fill); x += 2 * s } } }
            "ambulanza" -> { // a heartbeat running across
                ink.stroke.color = Color.argb(48, 255, 255, 255); ink.stroke.strokeWidth = 2.4f * dp; val y = r.top + h * 0.34f; val p = 150 * dp; ink.path.reset(); var x = r.left - (1f - (t / 5200f) % 1f) * p; ink.path.moveTo(x, y)
                while (x < r.right) { ink.path.lineTo(x + p * 0.5f, y); ink.path.lineTo(x + p * 0.55f, y - h * 0.05f); ink.path.lineTo(x + p * 0.6f, y); ink.path.lineTo(x + p * 0.66f, y - h * 0.17f); ink.path.lineTo(x + p * 0.72f, y + h * 0.1f); ink.path.lineTo(x + p * 0.77f, y); ink.path.lineTo(x + p, y); x += p }
                c.drawPath(ink.path, ink.stroke) }
            "traghetto" -> { // red and gold, as on a mooring pole
                diagonals(Color.argb(60, 150, 26, 26), 11f, 44f); ink.stroke.color = Color.argb(120, 217, 178, 94); ink.stroke.strokeWidth = 1 * dp
                c.drawRoundRect(RectF(r.left + 5 * dp, r.top + 5 * dp, r.right - 5 * dp, r.bottom - 5 * dp), 15 * dp, 15 * dp, ink.stroke) }
        }
    }
    /** a beam of light crossing the card every few seconds */
    private fun sweep(r: RectF, t: Float) {
        val ph = ((t % 5200f) + 5200f) % 5200f / 5200f; if (ph >= 0.4f) return
        val bx = r.left - r.height() + (r.width() + 2 * r.height()) * (ph / 0.4f)
        ink.fill.style = Paint.Style.FILL; ink.fill.alpha = 255; ink.fill.shader = LinearGradient(bx - 60 * dp, 0f, bx + 60 * dp, 0f, intArrayOf(Color.argb(0, 255, 255, 255), Color.argb(80, 255, 255, 255), Color.argb(0, 255, 255, 255)), null, Shader.TileMode.CLAMP)
        val k = r.height() * 0.5f
        ink.path.reset(); ink.path.moveTo(bx - 60 * dp, r.bottom); ink.path.lineTo(bx + 60 * dp, r.bottom); ink.path.lineTo(bx + 60 * dp + k, r.top); ink.path.lineTo(bx - 60 * dp + k, r.top); ink.path.close()
        c.drawPath(ink.path, ink.fill); ink.fill.shader = null
    }

    // ---------------------------------------------------------------- "finish the shift you are on first"
    private var friends = false
    /** whoever is on duty in the room: a tap asks to go out with them */
    private fun friendList(W: Float, H: Float) {
        val R = com.blazebaal.venice.jobs.CrewRun; ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(190, 2, 8, 16); c.drawRect(0f, 0f, W, H, ink.fill); val l = R.mates; val n = min(4, max(1, l.size)); val w = min(W - 60 * dp, 470 * dp); val h = 92 * dp + n * 52 * dp; val r = RectF(W / 2 - w / 2, H / 2 - h / 2, W / 2 + w / 2, H / 2 + h / 2)
        ink.panel(r, 24 * dp, Color.argb(200, 110, 168, 255)); val x = r.left + 22 * dp; val iw = r.width() - 44 * dp; words("Unisciti a un amico", x, r.top + 16 * dp, iw, 26 * dp, 20f, 14f, Theme.TEXT, Theme.black); words(if (R.asking.isNotEmpty()) "Aspetto la risposta di ${R.asking}..." else "Chi è in servizio adesso. Sali sulla sua lancia come tiratore o al radar.", x, r.top + 42 * dp, iw, 18 * dp, 12f, 9f, Theme.TEXT_DIM, Theme.condensedBold)
        if (l.isEmpty()) words("Nessun altro è in servizio nella tua stanza. Chiedi a un amico di iniziare il turno di polizia.", x, r.top + 74 * dp, iw, 40 * dp, 13f, 10f, Theme.TEXT, Theme.condensedBold)
        for (i in 0 until min(4, l.size)) { val m = l[i]; val y = r.top + 68 * dp + i * 52 * dp; val q = RectF(x, y, r.right - 22 * dp, y + 45 * dp); ink.glass(q, 13 * dp, Color.argb(150, 24, 40, 66)); words(m.name, q.left + 13 * dp, q.top + 6 * dp, iw * 0.5f, 18 * dp, 14f, 10f, Theme.TEXT, Theme.black)
            words(m.what + (if (m.dist >= 0f) " · a " + com.blazebaal.venice.jobs.RaidRun.meters(m.dist) else "") + (if (m.free <= 0) " · al completo" else if (m.free == 1) " · 1 posto" else " · ${m.free} posti"), q.left + 13 * dp, q.top + 24 * dp, iw * 0.58f, 16 * dp, 10.5f, 8f, Theme.TEXT_DIM, Theme.condensedBold)
            val b = RectF(q.right - 128 * dp, q.top + 5 * dp, q.right - 6 * dp, q.bottom - 5 * dp); if (m.free > 0 && R.asking.isEmpty() && !R.riding) { if (gui.button(b, "CHIEDI", 1)) { R.tapAsk = m.who; friends = false; onClose(); return } } }
        val out = gui.tappedAnywhere(); if (out != null && !r.contains(out.x, out.y)) friends = false
    }
    private fun question(W: Float, H: Float, k: Card) {
        val now = cards.firstOrNull { it.id == (JobBook.active ?: if (GameState.taxiOn) "taxi" else "") } ?: run { ask = null; return }
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(190, 2, 8, 16); c.drawRect(0f, 0f, W, H, ink.fill)
        val w = min(W - 60 * dp, 430 * dp); val h = 190 * dp; val r = RectF(W / 2 - w / 2, H / 2 - h / 2, W / 2 + w / 2, H / 2 + h / 2)
        ink.panel(r, 24 * dp, Color.argb(200, 255, 214, 90))
        val x = r.left + 24 * dp; val iw = r.width() - 48 * dp
        words("Prima finisci il turno", x, r.top + 20 * dp, iw, 26 * dp, 21f, 14f, Theme.TEXT, Theme.black)
        words("Sei in servizio come ${now.title}, con € ${JobStats.euro(JobStats.shiftEarned)} guadagnati in questo turno. Vuoi finirlo e iniziare ${k.title}? Quello che hai guadagnato resta tuo, l'incarico in corso va perso.",
            x, r.top + 52 * dp, iw, 66 * dp, 13f, 10f, Theme.TEXT_DIM, Theme.condensedBold)
        val bh = 46 * dp; val by = r.bottom - 20 * dp - bh; val g = 12 * dp; val bw = (iw - g) / 2
        val stay = gui.button(RectF(x, by, x + bw, by + bh), "CONTINUA IL TURNO")
        val go = gui.button(RectF(x + bw + g, by, x + iw, by + bh), "CAMBIA LAVORO", 1)
        if (go) { ask = null; if (!com.blazebaal.venice.core.StartLoad.it.busy) GameState.jobRequest = k.id; onClose() } else if (stay || (gui.tappedAnywhere()?.let { !r.contains(it.x, it.y) } == true)) ask = null
    }
}
