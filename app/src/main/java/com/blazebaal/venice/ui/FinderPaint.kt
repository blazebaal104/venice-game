// The fish finder's screen (core/Sounder), drawn the same on the dash (render/FishingScene) and in the HUD: the water in
// blue, the bottom in its hot colours scrolling by, the fish as arches with their depth, the depth under the boat large.
package com.blazebaal.venice.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.blazebaal.venice.core.Sounder
import kotlin.math.min

class FinderPaint {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG); private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD) }
    private val path = Path(); private val r = RectF(); private var said = Float.NaN; private var word = ""
    fun draw(c: Canvas, x: Float, y: Float, w: Float, h: Float, s: Sounder, level: Int) {
        val colour = level >= 2; val n = Sounder.N; val k = h / s.range; val dx = w / (n - 1); val head = s.head
        fill.style = Paint.Style.FILL; fill.color = if (colour) Color.rgb(4, 22, 58) else Color.rgb(24, 34, 32); c.drawRect(x, y, x + w, y + h, fill)
        line.strokeWidth = h * 0.006f; line.color = Color.argb(46, 200, 230, 255); for (i in 1..3) c.drawLine(x, y + h * i / 4f, x + w, y + h * i / 4f, line)
        fun at(i: Int) = (head + 1 + i) % n
        for (b in 0..2) {
            // the bottom in three layers, the hardest echo on top
            path.reset(); path.moveTo(x, y + h); for (i in 0 until n) path.lineTo(x + i * dx, min(y + h, y + s.depth[at(i)] * k + h * 0.045f * b)); path.lineTo(x + w, y + h); path.close()
            fill.color = if (colour) (when (b) { 0 -> Color.rgb(238, 74, 34); 1 -> Color.rgb(226, 158, 40); else -> Color.rgb(84, 58, 34) }) else (when (b) { 0 -> Color.rgb(206, 214, 206); 1 -> Color.rgb(140, 150, 142); else -> Color.rgb(78, 86, 80) }); c.drawPath(path, fill)
        }
        for (i in 0 until n) { val q = at(i); val f = s.fishK[q]; if (f <= 0f) continue
            val fx = x + i * dx; val fy = y + s.fishZ[q] * k; val a = h * (0.05f + 0.05f * f); r.set(fx - a * 1.5f, fy - a * 0.5f, fx + a * 1.5f, fy + a * 1.3f)
            line.strokeWidth = h * (0.018f + 0.022f * f); line.color = if (!colour) Color.rgb(222, 230, 222) else if (f > 0.7f) Color.rgb(255, 92, 40) else Color.rgb(255, 206, 60); c.drawArc(r, 200f, 140f, false, line) }
        // the numbers: a dark hem, never lost on the bottom
        if (said != s.now) { said = s.now; word = String.format(java.util.Locale.ITALY, "%.1f m", s.now) }
        text.textSize = h * 0.27f; text.color = Color.WHITE; text.setShadowLayer(h * 0.03f, 0f, 0f, Color.BLACK); c.drawText(word, x + w * 0.04f, y + h * 0.27f, text)
        text.textSize = h * 0.14f; val t = if (s.seen == 0) "nessun pesce" else if (s.name.isNotEmpty()) s.name else if (s.seen == 1) "1 pesce" else "${s.seen} pesci"; text.color = if (s.seen == 0) Color.rgb(170, 190, 205) else Color.rgb(255, 224, 120); c.drawText(t, x + w * 0.04f, y + h * 0.43f, text); text.clearShadowLayer()
    }
}
