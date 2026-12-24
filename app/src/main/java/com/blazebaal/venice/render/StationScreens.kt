// The two walls of screens in the control rooms: the lagoon with the patrols, the helicopter and the calls where they are now (jobs/StationWatch), and the city's
// cameras (what is written over them: their pictures are the live city, render/CityCams). Painted on a thread of its own, given to the GL a picture at a time.
package com.blazebaal.venice.render

import android.content.Context
import android.graphics.*
import com.blazebaal.venice.core.Doing
import com.blazebaal.venice.core.Station
import com.blazebaal.venice.core.StationMap
import com.blazebaal.venice.jobs.StationVisit
import com.blazebaal.venice.jobs.StationWatch.Call
import com.blazebaal.venice.jobs.StationWatch.Dot
import com.blazebaal.venice.jobs.StationWatch.What
import kotlin.math.*

class StationScreens(private val ctx: Context, private val feed: Feed, /** San Lorenzo's: the lagoon on old paper, with pins for the patrols */ val paper: Boolean = false) {
    /** what the painter needs to know, so that it can be shown on a desk too */
    interface Feed { val dots: List<Dot>; val calls: List<Call>; val said: List<String>; val hour: Float; val night: Float }
    companion object { const val W = StationMap.W; const val H = StationMap.H;
        /** the pictures as they are now, for the page that shows them large */ @Volatile var map: Bitmap? = null
        fun key(d: Dot) = "${d.what}${d.id}"; fun key(q: Call) = "c${q.label}${q.place}"
        /** what lies under a finger at [x], [y] of the picture: its key, "" nothing */
        fun hit(x: Float, y: Float): String { var b = ""; var m = 34f; for (d in com.blazebaal.venice.jobs.StationWatch.dots) { val q = hypot(px(d) - x, py(d) - y); if (q < m) { m = q; b = key(d) } }; for (k in com.blazebaal.venice.jobs.StationWatch.calls) { val q = hypot(StationMap.px(k.x) - x, StationMap.py(k.y) - y) + 6f; if (q < m) { m = q; b = key(k) } }; return b }
        private fun px(d: Dot) = StationMap.px(d.x).coerceIn(16f, W - 16f); private fun py(d: Dot) = StationMap.py(d.y).coerceIn(46f, H - 98f)
        /** the colour of what somebody does */
        fun tint(d: Dot) = if (d.what == What.HELI) Color.rgb(120, 255, 170) else if (d.what == What.PATROL) Color.rgb(90, 160, 220) else when (d.doing) { Doing.What.POLICE -> Color.rgb(70, 170, 255); Doing.What.TAXI -> Color.rgb(255, 199, 44); Doing.What.CARGO -> Color.rgb(224, 140, 70); Doing.What.AMBULANCE -> Color.rgb(255, 96, 84); Doing.What.FISHING -> Color.rgb(60, 214, 190); Doing.What.FERRY -> Color.rgb(206, 160, 255); Doing.What.FREE -> Color.rgb(226, 234, 244) } }
    private val front = arrayOfNulls<Bitmap>(2); private val back = arrayOfNulls<Bitmap>(2); private val fresh = BooleanArray(2); private val lock = Any(); @Volatile private var run = false; private var thread: Thread? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD) }; private val im = Paint(Paint.FILTER_BITMAP_FLAG); private val path = Path()
    private var base: Bitmap? = null; private var clock = 0f

    fun start() {
        if (run) return; run = true
        thread = Thread {
            try { load(); var n = 0; while (run) { val t0 = System.nanoTime(); paint(n % 2, n * 0.25f); n++; val ms = 250L - (System.nanoTime() - t0) / 1_000_000L; if (ms > 0) Thread.sleep(ms) } } catch (e: InterruptedException) {} catch (e: Throwable) { android.util.Log.e("Venice", "station screens", e) }
        }.apply { name = "station-screens"; isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }
    fun stop() { run = false; thread?.interrupt(); thread = null; map = null }
    fun load() { if (base == null) { base = ctx.assets.open("jobs/station/laguna.jpg").use { BitmapFactory.decodeStream(it) } } }
    /** paints picture [k] (0 the map, 1 the cameras) at [time] seconds */
    fun paint(k: Int, time: Float): Bitmap {
        clock = time; val b = back[k] ?: Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888); val c = Canvas(b); if (k == 0) lagoon(c) else over(c)
        synchronized(lock) { back[k] = front[k]; front[k] = b; fresh[k] = true; if (k == 1) laidUp = laid }; if (k == 0) map = b; return b
    }
    /** GL thread: one new picture at most goes up */
    fun give(r: StationRoomScene) { if (fresh[0]) synchronized(lock) { fresh[0] = false; front[0]?.let { r.show(2, it) } } }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, col: Int, a: Paint.Align = Paint.Align.LEFT) { t.textSize = size; t.color = col; t.textAlign = a; c.drawText(s, x, y, t) }
    private fun time(): String { val h = feed.hour; return "%02d:%02d".format(h.toInt() % 24, ((h % 1f) * 60f).toInt()) }
    private fun lagoon(c: Canvas) {
        if (paper) { chart(c); return }
        c.drawBitmap(base!!, null, RectF(0f, 0f, W.toFloat(), H.toFloat()), im); p.style = Paint.Style.FILL; val pulse = (clock * 0.9f) % 1f
        for (s in Station.sites) { val x = StationMap.px(s.x); val y = StationMap.py(s.y); p.color = Color.rgb(240, 246, 252); c.drawRect(x - 4f, y - 4f, x + 4f, y + 4f, p) }
        // the calls, by how far they are
        val calls = feed.calls; val dots = feed.dots; val sel = StationVisit.picked
        for (q in calls) { val x = StationMap.px(q.x); val y = StationMap.py(q.y); if (!StationMap.on(q.x, q.y)) continue; val col = state(q.state); p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f; p.color = col; c.drawCircle(x, y, 9f, p)
            if (q.state < 2) { p.color = Color.argb((200 * (1f - pulse)).toInt(), Color.red(col), Color.green(col), Color.blue(col)); c.drawCircle(x, y, 9f + 20f * pulse, p) }; p.style = Paint.Style.FILL; p.color = col; c.drawCircle(x, y, 3.5f, p); text(c, q.label.uppercase(), x + 14f, y - 6f, 14f, col); if (key(q) == sel) ring(c, x, y, 24f) }
        // nobody hides another: the players last, you over all
        for (d in dots.sortedBy { when (it.what) { What.PATROL -> 0; What.HELI -> 1; What.PLAYER -> 2; else -> 3 } }) { val x = px(d); val y = py(d); val hot = d.hot; val on = (clock * 2f).toInt() % 2 == 0; val col = if (hot && on && d.what != What.HELI) Color.rgb(255, 80, 70) else tint(d)
            if (d.what == What.HELI) { p.color = col; p.style = Paint.Style.STROKE; p.strokeWidth = 2.4f; c.drawCircle(x, y, 7f, p); val a = clock * 5f; for (k in 0..1) { val b = a + k * 1.57f; c.drawLine(x - cos(b) * 12f, y - sin(b) * 12f, x + cos(b) * 12f, y + sin(b) * 12f, p) }; p.style = Paint.Style.FILL }
            else if (d.what == What.PATROL) arrow(c, x, y, d.h, 1f, col) else badge(c, x, y, d, col)
            if (key(d) == sel) ring(c, x, y, 21f); val left = x > W - 150f; val off = if (d.what == What.PATROL) 14f else 19f; text(c, d.label.take(16), if (left) x - off else x + off, y + 6f, if (d.what == What.PATROL) 14f else 17f, col, if (left) Paint.Align.RIGHT else Paint.Align.LEFT) }
        // the head and the foot: what is going on, in words
        p.color = Color.argb(225, 10, 24, 44); c.drawRect(0f, 0f, W.toFloat(), 30f, p); val pl = dots.count { it.what == What.PLAYER || it.what == What.YOU }; val pt = dots.count { it.what == What.PATROL }; text(c, "LAGUNA  ·  " + (if (pl == 1) "1 GIOCATORE" else "$pl GIOCATORI") + (if (pt > 0) "  ·  $pt PATTUGLIE DEL TURNO" else ""), 14f, 21f, 17f, Color.rgb(170, 205, 235)); text(c, time(), W - 14f, 22f, 20f, Color.WHITE, Paint.Align.RIGHT)
        p.color = Color.argb(228, 10, 24, 44); c.drawRect(0f, H - 82f, W.toFloat(), H.toFloat(), p)
        for (i in 0 until min(3, calls.size)) { val q = calls[i]; val y = H - 60f + i * 25f; val col = state(q.state); p.color = col; c.drawCircle(20f, y - 6f, 6f, p); text(c, "${q.label} · ${q.place}", 36f, y, 17f, Color.WHITE); text(c, STATE[q.state] + (if (q.by.isEmpty()) "" else "  ${q.by}"), 500f, y, 16f, col, Paint.Align.RIGHT) }
        if (calls.isEmpty()) text(c, if (com.blazebaal.venice.jobs.PoliceRun.on) "Nessuna chiamata in corso" else "Nessun turno di polizia aperto: la sala è in ascolto", 20f, H - 36f, 17f, Color.rgb(140, 170, 200))
        val l = feed.said.takeLast(3); for ((i, s) in l.withIndex()) { var q = s; t.textSize = 14f; while (q.length > 8 && t.measureText(q) > 480f) q = q.dropLast(2); text(c, if (q == s) q else q.trimEnd() + "…", 528f, H - 60f + i * 25f, 14f, if (i == l.size - 1) Color.rgb(214, 228, 244) else Color.rgb(130, 154, 180)) }
    }
    private fun ring(c: Canvas, x: Float, y: Float, r: Float) { p.style = Paint.Style.STROKE; p.strokeWidth = 2.6f; p.color = Color.WHITE; c.drawCircle(x, y, r + 2f * sin(clock * 6f), p); p.style = Paint.Style.FILL }
    private fun arrow(c: Canvas, x: Float, y: Float, a: Float, k: Float, col: Int) { p.style = Paint.Style.FILL; p.color = col; val ca = cos(a) * k; val sa = -sin(a) * k; path.reset(); path.moveTo(x + ca * 11f, y + sa * 11f); path.lineTo(x - ca * 7f - sa * 6f, y - sa * 7f + ca * 6f); path.lineTo(x - ca * 4f, y - sa * 4f); path.lineTo(x - ca * 7f + sa * 6f, y - sa * 7f - ca * 6f); path.close(); c.drawPath(path, p) }
    /** a player: a round plate with what he does on it, a beak the way he goes; a house round it while he is indoors */
    private fun badge(c: Canvas, x: Float, y: Float, d: Dot, col: Int) {
        if (d.inside) { p.style = Paint.Style.STROKE; p.strokeWidth = 2.4f; p.color = col; path.reset(); path.moveTo(x - 16f, y + 15f); path.lineTo(x - 16f, y - 8f); path.lineTo(x, y - 20f); path.lineTo(x + 16f, y - 8f); path.lineTo(x + 16f, y + 15f); path.close(); c.drawPath(path, p) }
        else { p.style = Paint.Style.FILL; p.color = col; val ca = cos(d.h); val sa = -sin(d.h); path.reset(); path.moveTo(x + ca * 20f, y + sa * 20f); path.lineTo(x + ca * 9f - sa * 8f, y + sa * 9f + ca * 8f); path.lineTo(x + ca * 9f + sa * 8f, y + sa * 9f - ca * 8f); path.close(); c.drawPath(path, p) }
        p.style = Paint.Style.FILL; p.color = Color.rgb(8, 18, 34); c.drawCircle(x, y, 13f, p); p.color = col; c.drawCircle(x, y, 11.5f, p); glyph(c, x, y, d.doing)
    }
    /** what is on the plate, in the ink of the night sea */
    private fun glyph(c: Canvas, x: Float, y: Float, w: Doing.What) {
        p.color = Color.rgb(8, 18, 34); p.style = Paint.Style.FILL; path.reset()
        when (w) {
            Doing.What.POLICE -> { path.moveTo(x - 6f, y - 6f); path.lineTo(x, y - 8f); path.lineTo(x + 6f, y - 6f); path.quadTo(x + 6f, y + 4f, x, y + 8f); path.quadTo(x - 6f, y + 4f, x - 6f, y - 6f); c.drawPath(path, p) }
            Doing.What.TAXI -> { c.drawRect(x - 6f, y - 6.5f, x + 6f, y - 3f, p); c.drawRect(x - 1.8f, y - 6.5f, x + 1.8f, y + 7f, p) }
            Doing.What.CARGO -> { c.drawRect(x - 6.5f, y - 1f, x - 0.6f, y + 6f, p); c.drawRect(x + 0.6f, y - 1f, x + 6.5f, y + 6f, p); c.drawRect(x - 3f, y - 7f, x + 3f, y - 2f, p) }
            Doing.What.AMBULANCE -> { c.drawRect(x - 2.2f, y - 7f, x + 2.2f, y + 7f, p); c.drawRect(x - 7f, y - 2.2f, x + 7f, y + 2.2f, p) }
            Doing.What.FISHING -> { c.drawOval(x - 5f, y - 4f, x + 7.5f, y + 4f, p); path.moveTo(x - 3f, y); path.lineTo(x - 8.5f, y - 4.5f); path.lineTo(x - 8.5f, y + 4.5f); path.close(); c.drawPath(path, p) }
            Doing.What.FERRY -> { path.moveTo(x - 8f, y - 1f); path.quadTo(x, y + 8f, x + 8f, y - 3f); path.quadTo(x, y + 3f, x - 8f, y - 1f); c.drawPath(path, p); c.drawRect(x - 0.9f, y - 7f, x + 0.9f, y + 3f, p) }
            Doing.What.FREE -> { path.moveTo(x - 7f, y + 1f); path.lineTo(x + 7f, y + 1f); path.lineTo(x + 4f, y + 6f); path.lineTo(x - 4f, y + 6f); path.close(); c.drawPath(path, p); path.reset(); path.moveTo(x - 0.5f, y - 7.5f); path.lineTo(x + 5f, y - 0.5f); path.lineTo(x - 0.5f, y - 0.5f); path.close(); c.drawPath(path, p) }
        }
    }
    private var old: Bitmap? = null
    /** the same land and water in the inks of a chart */
    private fun oldPaper(): Bitmap = old ?: run {
        val b = base!!; val w = b.width; val h = b.height; val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) { val v = px[i] shr 8 and 255; val n = ((i * 7919) xor (i shr 5)) and 7; px[i] = when { v < 34 -> Color.rgb(196 + n, 208 + n, 196 + n); v < 78 -> Color.rgb(228 + n, 208 + n, 164 + n); else -> Color.rgb(186 + n, 136 + n, 92 + n) } }
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.setPixels(px, 0, w, 0, 0, w, h); old = it }
    }
    private fun pin(c: Canvas, x: Float, y: Float, col: Int, s: String, left: Boolean) {
        p.style = Paint.Style.FILL; p.color = Color.argb(70, 40, 24, 10); c.drawCircle(x + 7f, y + 8f, 8f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = Color.rgb(90, 90, 90); c.drawLine(x, y, x + 3f, y + 7f, p); p.style = Paint.Style.FILL; p.color = col; c.drawCircle(x, y - 3f, 9f, p); p.color = Color.argb(150, 255, 255, 255); c.drawCircle(x - 3f, y - 6f, 2.6f, p)
        t.textSize = 16f; val w = t.measureText(s) + 12f; val a = if (left) x - 16f - w else x + 15f; p.color = Color.rgb(250, 246, 232); c.drawRect(a, y - 14f, a + w, y + 8f, p); text(c, s, a + 6f, y + 3f, 16f, Color.rgb(52, 36, 24))
    }
    private fun chart(c: Canvas) {
        c.drawBitmap(oldPaper(), null, RectF(0f, 0f, W.toFloat(), H.toFloat()), im); p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f; p.color = Color.argb(60, 96, 66, 40); for (i in 0..8) c.drawLine(i * 128f, 0f, i * 128f, H.toFloat(), p); for (i in 0..4) c.drawLine(0f, i * 144f, W.toFloat(), i * 144f, p)
        text(c, "LAGUNA DI VENEZIA", 20f, 36f, 26f, Color.rgb(92, 58, 34)); text(c, "canali, rii e fondamente", 22f, 56f, 14f, Color.rgb(128, 92, 62)); p.strokeWidth = 3f; p.color = Color.rgb(120, 84, 54); c.drawRect(6f, 6f, W - 6f, H - 6f, p)
        // red thread round what is going on, a pin for whoever is out there
        val sel = StationVisit.picked; for (q in feed.calls) { if (!StationMap.on(q.x, q.y, 20f)) continue; val x = StationMap.px(q.x); val y = StationMap.py(q.y); p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = Color.rgb(184, 40, 32); c.drawCircle(x, y, 17f, p); text(c, q.label, x + 22f, y + 20f, 15f, Color.rgb(160, 30, 24)); if (key(q) == sel) { p.style = Paint.Style.STROKE; p.color = Color.rgb(184, 40, 32); c.drawCircle(x, y, 26f, p) } }
        for (d in feed.dots) { val x = px(d); val y = py(d); val col = when (d.what) { What.HELI -> Color.rgb(48, 120, 70); What.PATROL -> Color.rgb(98, 120, 150); else -> when (d.doing) { Doing.What.POLICE -> Color.rgb(38, 84, 160); Doing.What.TAXI -> Color.rgb(212, 152, 20); Doing.What.CARGO -> Color.rgb(150, 84, 36); Doing.What.AMBULANCE -> Color.rgb(196, 44, 36); Doing.What.FISHING -> Color.rgb(20, 130, 116); Doing.What.FERRY -> Color.rgb(120, 70, 160); else -> Color.rgb(70, 62, 54) } }; pin(c, x, y, col, d.label.take(16), x > W - 170f); if (key(d) == sel) { p.style = Paint.Style.STROKE; p.strokeWidth = 2.4f; p.color = Color.rgb(184, 40, 32); c.drawCircle(x, y - 3f, 16f, p) } }
        val l = feed.said.takeLast(1); if (l.isNotEmpty()) { p.style = Paint.Style.FILL; p.color = Color.rgb(250, 246, 232); c.drawRect(18f, H - 46f, 660f, H - 16f, p); var q = l[0]; t.textSize = 15f; while (q.length > 8 && t.measureText(q) > 620f) q = q.dropLast(2); text(c, q, 28f, H - 26f, 15f, Color.rgb(52, 36, 24)) }
    }
    private val STATE = listOf("IN ATTESA", "IN ARRIVO", "SUL POSTO", "TUA")
    private fun state(s: Int) = when (s) { 0 -> Color.rgb(255, 84, 70); 1 -> Color.rgb(255, 184, 60); 2 -> Color.rgb(90, 220, 130); else -> Color.rgb(255, 214, 90) }

    /** what is written over the cameras' pictures (render/CityCams draws those): which one, the time, the red dot. The rest is clear */
    private fun over(c: Canvas) {
        c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR); laid = CityCams.big; val dot = (clock * 1.2f).toInt() % 2 == 0
        for (i in 0..5) { val q = CityCams.cell(i, laid); val r = RectF(q[0], q[1], q[2], q[3]); val f = if (i == laid) 19f else 12.5f; stamp(c, i, r, f, time() + ":%02d".format(System.currentTimeMillis() / 1000L % 60L), dot) }
    }
    /** which camera was the large one when that was written */ private var laid = 0; private var laidUp = 0
    private fun stamp(c: Canvas, i: Int, r: RectF, f: Float, at: String, dot: Boolean) {
        p.style = Paint.Style.FILL; p.color = Color.argb(110, 0, 0, 0); c.drawRect(r.left + 5f, r.top + 5f, r.right - 5f, r.top + f * 1.75f, p); text(c, "CAM ${i + 1}  ${CityCams.ALL[i].name}", r.left + 11f, r.top + f * 1.38f, f, Color.rgb(236, 244, 238)); text(c, at, r.right - 11f, r.top + f * 1.38f, f, Color.rgb(236, 244, 238), Paint.Align.RIGHT)
        if (!CityCams.live[i]) text(c, "collegamento in corso…", r.centerX(), r.centerY() + f * 0.4f, f, Color.rgb(150, 170, 192), Paint.Align.CENTER)
        if (dot) { p.color = Color.rgb(240, 50, 44); c.drawCircle(r.left + f * 1.2f, r.bottom - f * 1.0f, f * 0.36f, p) }; text(c, "REC", r.left + f * 1.8f, r.bottom - f * 0.65f, f * 0.9f, Color.rgb(236, 244, 238))
    }
    /** GL thread: the writing when it is new: the picture, and which camera it takes for the large one */
    fun ink(f: (Bitmap, Int) -> Unit) { if (fresh[1]) synchronized(lock) { fresh[1] = false; front[1]?.let { f(it, laidUp) } } }
}
