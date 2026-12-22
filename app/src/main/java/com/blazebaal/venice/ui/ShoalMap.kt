// The shoals on the maps: a wide light-blue circle with a soft edge, as big as it is in the water, a blue fish in its
// middle - an area, never a pin. The same on the minimap and on the big map, where a tap opens its card: what bites
// there, how hard it is, how deep.
package com.blazebaal.venice.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.blazebaal.venice.core.FishData
import com.blazebaal.venice.core.FishZones
import com.blazebaal.venice.jobs.FishingRun
import com.blazebaal.venice.jobs.JobBook
import kotlin.math.*

object ShoalMap {
    private val shoals get() = if (FishingRun.on) JobBook.fishing.zones.list else emptyList()
    /** the circle once and for all: glass inside, a brighter shore, gone at the edge */
    private val disc: Bitmap by lazy {
        val n = 256; val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val p = Paint(Paint.ANTI_ALIAS_FLAG); val h = n / 2f
        p.shader = RadialGradient(h, h, h, intArrayOf(Color.argb(92, 120, 214, 255), Color.argb(104, 104, 206, 255), Color.argb(168, 150, 228, 255), Color.argb(70, 120, 214, 255), Color.argb(0, 120, 214, 255)), floatArrayOf(0f, 0.70f, 0.86f, 0.93f, 1f), Shader.TileMode.CLAMP)
        Canvas(b).drawCircle(h, h, h, p); b
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val box = RectF()
    /** [w], [h] the view's size round the canvas' origin; [icon] the fish's plate, dp; [to] world to canvas */
    fun draw(ink: Ink, s: Float, icon: Float, w: Float, h: Float, pxPerM: Float, chosen: FishZones.Shoal?, to: (Float, Float) -> PointF) {
        val l = shoals; val t = (System.nanoTime() / 1_000_000L % 100_000L) / 1000f
        for (i in l.indices) {
            val z = l[i]; if (z.show <= 0.02f) continue
            val q = to(z.x, z.y); val r = max(z.r * pxPerM * 1.08f, (icon + 7f) * s) * (1f + 0.015f * sin(t * 1.7f + i)); if (abs(q.x) > w / 2 + r || abs(q.y) > h / 2 + r) continue
            paint.alpha = (255 * z.show * (if (z === chosen) 1f else 0.88f)).toInt().coerceIn(0, 255); box.set(q.x - r, q.y - r, q.x + r, q.y + r); ink.c.drawBitmap(disc, null, box, paint)
            if (z === chosen) { ink.stroke.color = Color.argb(230, 255, 255, 255); ink.stroke.strokeWidth = 2 * s; ink.c.drawCircle(q.x, q.y, r * 0.90f, ink.stroke) }
            val a = (255 * z.show).toInt().coerceIn(0, 255); val e = icon * s
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(a * 90 / 255, 4, 30, 60); ink.c.drawCircle(q.x, q.y + 1.2f * s, e, ink.fill); ink.fill.color = Color.argb(a * 235 / 255, 232, 248, 255); ink.c.drawCircle(q.x, q.y, e, ink.fill)
            ink.icon("fish", q.x, q.y, Color.argb(a, 18, 104, 214), icon / 15f)
        }
    }
    /** the shoal a tap at (x, y) in the world is for */
    fun at(x: Float, y: Float): FishZones.Shoal? = shoals.firstOrNull { !it.leaving && hypot(it.x - x, it.y - y) < it.r * 1.05f } ?: shoals.filter { !it.leaving }.minByOrNull { hypot(it.x - x, it.y - y) }?.takeIf { hypot(it.x - x, it.y - y) < 230f }

    private val pics = HashMap<String, Bitmap?>()
    private fun pic(c: Context, id: String) = pics.getOrPut(id) { try { c.assets.open("jobs/fish/${id}_card.webp").use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 }) } } catch (e: Exception) { null } }
    /** its card, over the one that takes you there */
    fun card(ink: Ink, ctx: Context, z: FishZones.Shoal, r: RectF, s: Float) {
        val c = ink.c; val g = z.ground; ink.panel(r, 18 * s, Color.argb(190, 120, 214, 255))
        val x = r.left + 14 * s; ink.label("SPECIE PROBABILI", x, r.top + 17 * s, 9f, Theme.TEXT_DIM, spacing = 0.14f)
        // on the right how hard, how deep, how many are left
        val rx = r.right - 14 * s; val hard = arrayOf(Theme.C_GREEN, Theme.C_GREEN, Theme.C_ORANGE, Theme.C_RED)[g.difficulty]; val word = FishData.DIFFICULTY[g.difficulty].uppercase(); val ww = ink.width(word, 10f, Theme.black) + 16 * s
        ink.fill.style = Paint.Style.FILL; ink.fill.color = hard; c.drawRoundRect(rx - ww, r.top + 6 * s, rx, r.top + 22 * s, 8 * s, 8 * s, ink.fill); ink.label(word, rx - ww / 2, r.top + 17.6f * s, 10f, Color.WHITE, Paint.Align.CENTER, Theme.black)
        ink.label("${String.format(java.util.Locale.ITALY, "%.0f", g.depth)} m d'acqua · ${if (z.stock * 3 > z.full * 2) "banco ricco" else if (z.stock * 3 > z.full) "banco discreto" else "quasi esaurito"}", rx - ww - 8 * s, r.top + 17.5f * s, 10.5f, Theme.TEXT, Paint.Align.RIGHT, Theme.condensed)
        val l = g.likely; val n = min(5, l.size); val w = (r.width() - 28 * s - (n - 1) * 6 * s) / n
        for (i in 0 until n) {
            val sp = l[i]; val q = RectF(x + i * (w + 6 * s), r.top + 26 * s, x + i * (w + 6 * s) + w, r.bottom - 8 * s); ink.fill.color = Color.argb(110, 4, 30, 44); c.drawRoundRect(q, 9 * s, 9 * s, ink.fill)
            pic(ctx, sp.id)?.let { b -> val k = min((w - 6 * s) / b.width, 38 * s / b.height); val cy = q.top + 23 * s; ink.bmp.alpha = 255; c.drawBitmap(b, null, RectF(q.centerX() - b.width * k / 2, cy - b.height * k / 2, q.centerX() + b.width * k / 2, cy + b.height * k / 2), ink.bmp) }
            var f = 10.5f; val t = sp.it.substringBefore(" ("); while (f > 7f && ink.width(t, f, Theme.condensedBold) > w - 6 * s) f -= 0.5f
            ink.label(t, q.centerX(), q.bottom - 7 * s, f, Theme.TEXT, Paint.Align.CENTER, Theme.condensedBold)
        }
    }
}
