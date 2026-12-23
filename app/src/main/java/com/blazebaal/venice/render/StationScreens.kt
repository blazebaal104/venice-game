// The two walls of screens in the control rooms: the lagoon with the patrols, the helicopter and the calls where they are now (jobs/StationWatch), and the city's
// cameras (assets/jobs/station/cams.jpg: six places of the game's own Venice by day and by night). Painted on a thread of its own, given to the GL a picture at a time.
package com.blazebaal.venice.render

import android.content.Context
import android.graphics.*
import com.blazebaal.venice.core.Station
import com.blazebaal.venice.core.StationMap
import kotlin.math.*

class StationScreens(private val ctx: Context, private val feed: Feed, /** San Lorenzo's: the lagoon on old paper, with pins for the patrols */ val paper: Boolean = false) {
    /** what the painter needs to know, so that it can be shown on a desk too */
    interface Feed { val dots: List<FloatArray>; val names: List<String>; val calls: List<Array<String>>; val at: List<FloatArray>; val said: List<String>; val hour: Float; val night: Float }
    companion object { const val W = StationMap.W; const val H = StationMap.H; val CAMS = listOf("CANAL GRANDE · RIALTO", "ACCADEMIA", "SAN MARCO", "CANNAREGIO · GUGLIE", "SCALZI", "RIO DI SAN LORENZO")
        /** the pictures as they are now, for the page that shows them large */ @Volatile var map: Bitmap? = null; @Volatile var cams: Bitmap? = null; /** the camera you asked for, -1: they take turns */ @Volatile var pick = -1 }
    private val front = arrayOfNulls<Bitmap>(2); private val back = arrayOfNulls<Bitmap>(2); private val fresh = BooleanArray(2); private val lock = Any(); @Volatile private var run = false; private var thread: Thread? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD) }; private val im = Paint(Paint.FILTER_BITMAP_FLAG); private val path = Path()
    private var base: Bitmap? = null; private var shots: Bitmap? = null; private var clock = 0f

    fun start() {
        if (run) return; run = true
        thread = Thread {
            try { load(); var n = 0; while (run) { val t0 = System.nanoTime(); paint(n % 2, n * 0.25f); n++; val ms = 250L - (System.nanoTime() - t0) / 1_000_000L; if (ms > 0) Thread.sleep(ms) } } catch (e: InterruptedException) {} catch (e: Throwable) { android.util.Log.e("Venice", "station screens", e) }
        }.apply { name = "station-screens"; isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }
    fun stop() { run = false; thread?.interrupt(); thread = null; map = null; cams = null }
    fun load() { if (base == null) { base = ctx.assets.open("jobs/station/laguna.jpg").use { BitmapFactory.decodeStream(it) }; shots = ctx.assets.open("jobs/station/cams.jpg").use { BitmapFactory.decodeStream(it) } } }
    /** paints picture [k] (0 the map, 1 the cameras) at [time] seconds */
    fun paint(k: Int, time: Float): Bitmap {
        clock = time; val b = back[k] ?: Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888); val c = Canvas(b); if (k == 0) lagoon(c) else cameras(c)
        synchronized(lock) { back[k] = front[k]; front[k] = b; fresh[k] = true }; if (k == 0) map = b else cams = b; return b
    }
    /** GL thread: one new picture at most goes up */
    fun give(r: StationRoomScene) { for (k in 0..1) if (fresh[k]) synchronized(lock) { fresh[k] = false; front[k]?.let { r.show(2 + k, it) }; return } }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, col: Int, a: Paint.Align = Paint.Align.LEFT) { t.textSize = size; t.color = col; t.textAlign = a; c.drawText(s, x, y, t) }
    private fun time(): String { val h = feed.hour; return "%02d:%02d".format(h.toInt() % 24, ((h % 1f) * 60f).toInt()) }
    private fun lagoon(c: Canvas) {
        if (paper) { chart(c); return }
        c.drawBitmap(base!!, null, RectF(0f, 0f, W.toFloat(), H.toFloat()), im); p.style = Paint.Style.FILL; val pulse = (clock * 0.9f) % 1f
        for (s in Station.sites) { val x = StationMap.px(s.x); val y = StationMap.py(s.y); p.color = Color.rgb(240, 246, 252); c.drawRect(x - 4f, y - 4f, x + 4f, y + 4f, p) }
        // the calls, by how far they are
        val at = feed.at; val calls = feed.calls
        for ((i, a) in at.withIndex()) { val x = StationMap.px(a[0]); val y = StationMap.py(a[1]); if (!StationMap.on(a[0], a[1])) continue; val col = state(a[2].toInt()); p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f; p.color = col; c.drawCircle(x, y, 9f, p)
            if (a[2] < 2f) { p.color = Color.argb((200 * (1f - pulse)).toInt(), Color.red(col), Color.green(col), Color.blue(col)); c.drawCircle(x, y, 9f + 20f * pulse, p) }; p.style = Paint.Style.FILL; p.color = col; c.drawCircle(x, y, 3.5f, p); calls.getOrNull(i)?.let { text(c, it[0].uppercase(), x + 14f, y - 6f, 14f, col) } }
        val names = feed.names
        for ((i, d) in feed.dots.withIndex()) { val x = StationMap.px(d[0]).coerceIn(12f, W - 12f); val y = StationMap.py(d[1]).coerceIn(34f, H - 86f); val hot = d[4] > 0.5f; val kind = d[3].toInt(); val on = (clock * 2f).toInt() % 2 == 0
            val col = when (kind) { 1 -> Color.rgb(255, 199, 44); 2 -> Color.rgb(120, 255, 170); else -> if (hot && on) Color.rgb(255, 80, 70) else Color.rgb(90, 200, 255) }; p.color = col; p.style = Paint.Style.FILL
            if (kind == 2) { p.style = Paint.Style.STROKE; p.strokeWidth = 2.4f; c.drawCircle(x, y, 7f, p); val a = clock * (if (hot) 5f else 0f); for (k in 0..1) { val b = a + k * 1.57f; c.drawLine(x - cos(b) * 12f, y - sin(b) * 12f, x + cos(b) * 12f, y + sin(b) * 12f, p) }; p.style = Paint.Style.FILL }
            else { val a = d[2]; val ca = cos(a); val sa = -sin(a); path.reset(); path.moveTo(x + ca * 11f, y + sa * 11f); path.lineTo(x - ca * 7f - sa * 6f, y - sa * 7f + ca * 6f); path.lineTo(x - ca * 4f, y - sa * 4f); path.lineTo(x - ca * 7f + sa * 6f, y - sa * 7f - ca * 6f); path.close(); c.drawPath(path, p) }
            val left = x > W - 130f; text(c, names.getOrElse(i) { "" }, if (left) x - 15f else x + 15f, y + 6f, 17f, col, if (left) Paint.Align.RIGHT else Paint.Align.LEFT) }
        // the head and the foot: what is going on, in words
        p.color = Color.argb(225, 10, 24, 44); c.drawRect(0f, 0f, W.toFloat(), 30f, p); text(c, "LAGUNA  ·  PATTUGLIE IN SERVIZIO", 14f, 21f, 17f, Color.rgb(170, 205, 235)); text(c, time(), W - 14f, 22f, 20f, Color.WHITE, Paint.Align.RIGHT)
        p.color = Color.argb(228, 10, 24, 44); c.drawRect(0f, H - 82f, W.toFloat(), H.toFloat(), p)
        for (i in 0 until min(3, calls.size)) { val q = calls[i]; val y = H - 60f + i * 25f; val col = state(q[3].toInt()); p.color = col; c.drawCircle(20f, y - 6f, 6f, p); text(c, "${q[0]} · ${q[1]}", 36f, y, 17f, Color.WHITE); text(c, STATE[q[3].toInt()] + (if (q[2].isEmpty()) "" else "  ${q[2]}"), 500f, y, 16f, col, Paint.Align.RIGHT) }
        if (calls.isEmpty()) text(c, "Nessuna chiamata in corso", 20f, H - 36f, 17f, Color.rgb(140, 170, 200))
        val l = feed.said.takeLast(3); for ((i, s) in l.withIndex()) { var q = s; t.textSize = 14f; while (q.length > 8 && t.measureText(q) > 480f) q = q.dropLast(2); text(c, if (q == s) q else q.trimEnd() + "…", 528f, H - 60f + i * 25f, 14f, if (i == l.size - 1) Color.rgb(214, 228, 244) else Color.rgb(130, 154, 180)) }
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
        val calls = feed.calls; for ((i, a) in feed.at.withIndex()) { if (!StationMap.on(a[0], a[1], 20f)) continue; val x = StationMap.px(a[0]); val y = StationMap.py(a[1]); p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = Color.rgb(184, 40, 32); c.drawCircle(x, y, 17f, p); calls.getOrNull(i)?.let { text(c, it[0], x + 22f, y + 20f, 15f, Color.rgb(160, 30, 24)) } }
        val names = feed.names; for ((i, d) in feed.dots.withIndex()) { val x = StationMap.px(d[0]).coerceIn(24f, W - 24f); val y = StationMap.py(d[1]).coerceIn(24f, H - 24f); val col = when (d[3].toInt()) { 1 -> Color.rgb(222, 164, 30); 2 -> Color.rgb(48, 120, 70); else -> Color.rgb(38, 84, 160) }; pin(c, x, y, col, names.getOrElse(i) { "" }, x > W - 170f) }
        val l = feed.said.takeLast(1); if (l.isNotEmpty()) { p.style = Paint.Style.FILL; p.color = Color.rgb(250, 246, 232); c.drawRect(18f, H - 46f, 660f, H - 16f, p); var q = l[0]; t.textSize = 15f; while (q.length > 8 && t.measureText(q) > 620f) q = q.dropLast(2); text(c, q, 28f, H - 26f, 15f, Color.rgb(52, 36, 24)) }
    }
    private val STATE = listOf("IN ATTESA", "IN ARRIVO", "SUL POSTO", "TUA")
    private fun state(s: Int) = when (s) { 0 -> Color.rgb(255, 84, 70); 1 -> Color.rgb(255, 184, 60); 2 -> Color.rgb(90, 220, 130); else -> Color.rgb(255, 214, 90) }

    // a boat goes by in each: from, to (in the picture, 0..1), how big at the two ends
    private val lanes = arrayOf(floatArrayOf(.50f, .42f, .22f, .98f, .05f, .50f), floatArrayOf(.72f, .44f, .45f, 1.0f, .05f, .42f), floatArrayOf(-.1f, .72f, 1.1f, .66f, .16f, .15f), floatArrayOf(.43f, .40f, .30f, 1.0f, .04f, .40f), floatArrayOf(1.05f, .66f, -.1f, .74f, .20f, .26f), floatArrayOf(.80f, .52f, .10f, .98f, .06f, .40f))
    private fun cameras(c: Canvas) {
        c.drawColor(Color.rgb(4, 6, 9)); val big = pick.takeIf { it in 0..5 } ?: ((clock / 9f).toInt() % 6); cam(c, big, RectF(2f, 2f, 680f, 382f), true); var k = 0
        for (i in 0..5) { if (i == big) continue; val r = if (k < 3) RectF(684f, 2f + k * 192f, 1022f, 190f + k * 192f) else RectF(2f + (k - 3) * 341f, 386f, 339f + (k - 3) * 341f, 574f); cam(c, i, r, false); k++ }
    }
    private fun cam(c: Canvas, i: Int, r: RectF, big: Boolean) {
        val b = shots!!; val w = b.width / 3; val h = b.height / 4; val sx = i % 3 * w; val sy = i / 3 * h; val n = feed.night.coerceIn(0f, 1f); val z = 0.90f; val ox = ((0.5f + 0.5f * sin(clock * 0.13f + i * 1.7f)) * w * (1f - z)).toInt(); val oy = ((1f - z) * h * 0.5f).toInt(); val ww = (w * z).toInt(); val hh = (h * z).toInt()
        fun src(o: Int) = Rect(sx + ox, sy + o + oy, sx + ox + ww, sy + o + oy + hh)
        im.alpha = 255; if (n < 0.99f) c.drawBitmap(b, src(0), r, im); if (n > 0.01f) { im.alpha = (255 * n).toInt(); c.drawBitmap(b, src(2 * h), r, im) }; im.alpha = 255
        c.save(); c.clipRect(r); val l = lanes[i]; val per = 26f + i * 5f; val q = ((clock + i * 11f) % (per * 1.6f)) / per
        if (q < 1f) { val e = q; val x = r.left + (l[0] + (l[2] - l[0]) * e) * r.width(); val y = r.top + (l[1] + (l[3] - l[1]) * e * e) * r.height(); val s = (l[4] + (l[5] - l[4]) * e * e) * r.width() * 0.5f; val dir = if (l[2] < l[0]) -1f else 1f; val lum = 1f - 0.72f * n; fun col(v: Int) = Color.rgb((v * lum).toInt(), (v * lum).toInt(), (min(255, v + 6) * lum).toInt())
            p.style = Paint.Style.FILL; p.color = Color.argb((90 * (1f - 0.5f * n)).toInt(), 235, 244, 246); path.reset(); path.moveTo(x - dir * s * 0.4f, y); path.lineTo(x - dir * s * 1.5f, y - s * 0.10f); path.lineTo(x - dir * s * 1.5f, y + s * 0.18f); path.close(); c.drawPath(path, p)
            p.color = col(232); path.reset(); path.moveTo(x - dir * s * 0.5f, y - s * 0.16f); path.lineTo(x + dir * s * 0.62f, y - s * 0.20f); path.lineTo(x + dir * s * 0.42f, y + s * 0.03f); path.lineTo(x - dir * s * 0.48f, y + s * 0.03f); path.close(); c.drawPath(path, p)
            p.color = col(if (i % 2 == 0) 120 else 70); c.drawRect(min(x - dir * s * 0.28f, x + dir * s * 0.16f), y - s * 0.34f, max(x - dir * s * 0.28f, x + dir * s * 0.16f), y - s * 0.16f, p); if (n > 0.4f) { p.color = Color.argb(230, 255, 240, 190); c.drawCircle(x + dir * s * 0.55f, y - s * 0.2f, max(1.2f, s * 0.05f), p) } }
        // the line that crawls down an old camera's picture, and its writing
        p.color = Color.argb(16, 255, 255, 255); val ly = r.top + ((clock * 0.21f + i * 0.37f) % 1f) * r.height(); c.drawRect(r.left, ly, r.right, ly + r.height() * 0.05f, p); val f = if (big) 19f else 12.5f
        p.color = Color.argb(120, 0, 0, 0); c.drawRect(r.left, r.top, r.right, r.top + f * 1.55f, p); text(c, "CAM ${i + 1}  ${CAMS[i]}", r.left + 8f, r.top + f * 1.15f, f, Color.WHITE); text(c, time() + ":%02d".format((clock.toInt()) % 60), r.right - 8f, r.top + f * 1.15f, f, Color.WHITE, Paint.Align.RIGHT)
        if ((clock * 1.2f).toInt() % 2 == 0) { p.color = Color.rgb(240, 50, 44); c.drawCircle(r.right - f * 0.9f, r.bottom - f * 0.9f, f * 0.36f, p) }; c.restore()
    }
}
