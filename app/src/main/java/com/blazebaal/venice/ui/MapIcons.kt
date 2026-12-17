// Map badges for the emergency boats (ambulance, police, fire brigade): a round plate in the service's colour with a
// white (or red) glyph and the same dark outline as the vaporetto badges and the menu buttons.
package com.blazebaal.venice.ui

import android.graphics.Color
import android.graphics.Paint

object MapIcons {
    const val AMBULANCE = 0; const val POLICE = 1; const val FIRE = 2

    /** kind of service a boat model belongs to (-1: not an emergency boat) */
    fun kindOf(model: String): Int = when {
        model.contains("ambulanza") -> AMBULANCE
        model.contains("vigili_fuoco") -> FIRE
        model.contains("polizia") || model.contains("carabinieri") || model.contains("guardia_") -> POLICE
        else -> -1
    }

    /** [r] is the plate radius in pixels */
    fun emergency(ink: Ink, x: Float, y: Float, kind: Int, r: Float, headingDeg: Float = Float.NaN) {
        val c = ink.c
        val back = when (kind) { AMBULANCE -> Color.WHITE; POLICE -> Color.rgb(28, 84, 190); else -> Color.rgb(205, 40, 36) }
        if (!headingDeg.isNaN()) {
            val sv = c.save(); c.translate(x, y); c.rotate(headingDeg)
            ink.fill.style = Paint.Style.FILL; ink.fill.color = back
            ink.path.reset(); ink.path.moveTo(0f, -r * 1.7f); ink.path.lineTo(r * 0.55f, -r * 1.0f); ink.path.lineTo(-r * 0.55f, -r * 1.0f); ink.path.close()
            c.drawPath(ink.path, ink.fill)
            ink.stroke.color = Theme.INK; ink.stroke.strokeWidth = r * 0.12f; c.drawPath(ink.path, ink.stroke)
            c.restoreToCount(sv)
        }
        ink.fill.style = Paint.Style.FILL; ink.fill.color = back; c.drawCircle(x, y, r, ink.fill)
        ink.stroke.color = Theme.INK; ink.stroke.strokeWidth = r * 0.16f; c.drawCircle(x, y, r, ink.stroke)
        when (kind) {
            AMBULANCE -> {                       // red cross
                ink.fill.color = Color.rgb(214, 38, 38)
                val a = r * 0.58f; val b = r * 0.2f
                c.drawRect(x - a, y - b, x + a, y + b, ink.fill)
                c.drawRect(x - b, y - a, x + b, y + a, ink.fill)
            }
            POLICE -> {                          // white shield with a blue star
                ink.fill.color = Color.WHITE
                val p = ink.path; p.reset()
                p.moveTo(x - r * 0.52f, y - r * 0.55f); p.lineTo(x + r * 0.52f, y - r * 0.55f)
                p.lineTo(x + r * 0.52f, y + r * 0.05f); p.quadTo(x + r * 0.45f, y + r * 0.55f, x, y + r * 0.72f)
                p.quadTo(x - r * 0.45f, y + r * 0.55f, x - r * 0.52f, y + r * 0.05f); p.close()
                c.drawPath(p, ink.fill)
                ink.fill.color = Color.rgb(28, 84, 190)
                p.reset()
                for (i in 0 until 10) {
                    val a = Math.PI * i / 5.0 - Math.PI / 2
                    val rr = if (i % 2 == 0) r * 0.3f else r * 0.12f
                    val px = x + (Math.cos(a) * rr).toFloat(); val py = y - r * 0.08f + (Math.sin(a) * rr).toFloat()
                    if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
                }
                p.close(); c.drawPath(p, ink.fill)
            }
            else -> {                            // white flame
                ink.fill.color = Color.WHITE
                val p = ink.path; p.reset()
                p.moveTo(x, y - r * 0.7f)
                p.cubicTo(x + r * 0.15f, y - r * 0.3f, x + r * 0.55f, y - r * 0.15f, x + r * 0.45f, y + r * 0.3f)
                p.cubicTo(x + r * 0.4f, y + r * 0.65f, x - r * 0.4f, y + r * 0.65f, x - r * 0.45f, y + r * 0.3f)
                p.cubicTo(x - r * 0.5f, y, x - r * 0.15f, y - r * 0.1f, x, y - r * 0.7f)
                p.close(); c.drawPath(p, ink.fill)
                ink.fill.color = Color.rgb(205, 40, 36)
                c.drawCircle(x, y + r * 0.3f, r * 0.2f, ink.fill)
            }
        }
    }
}
