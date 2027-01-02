// The workshops' work on the boat you drive, drawn (core/BoatDress builds it): the repaint as a recolour table for the
// hull's shader, the accessories and decals as one extra mesh in the hull's own units, and the decal sheet (the name on
// the transom, the racing number, the graphic, the flag, the engines' labels) painted with Android's Canvas into one
// texture. The engines: the outboard mesh in the brand's colour with its power on the back.
// Used by the city (GameRenderer: the boat you drive) and the workshop (WorkshopScene: the boat on the lift).
package com.blazebaal.venice.render

import android.graphics.*
import android.opengl.GLES30.*
import android.opengl.GLUtils
import com.blazebaal.venice.core.*
import kotlin.math.*

class BoatLook {
    var extras: Mesh? = null; private set
    var labels: Mesh? = null; private set
    var tex = 0; private set
    val recolor = BoatDress.Recolor()
    /** the outboards' recolour (cowl -> the brand's colour, the modelled "115" hidden) */
    val cowlFrom = FloatArray(24); val cowlTo = FloatArray(24); var cowlN = 0; private set
    private var key = ""; private var keyMods = 0L; private var keyHull: Any? = null; private var keyLights = false
    private var shape: BoatDress.Shape? = null; private var shapeOf: Any? = null
    /** the hull's fitted shape (model units), for the workshop's slings */
    val hullShape get() = shape
    /** the trim tabs: fitted on which hull ("" none), and how far down each is (core/TrimTabs; whoever draws the boat says so) */
    var tabsOn = ""; private set; var tabPort = TrimTabs.FLUSH; var tabStar = TrimTabs.FLUSH; private val tabs = TabArt(); private var unitM = 1f
    /** the engines: count, scale, hp label */
    var engineCount = 1; private set
    var engineHpEach = 115; private set
    var inboard = false; private set
    var glassDark = 0f; private set
    var ledSub: FloatArray? = null; private set; /** their colour, burning or not */ var ledColor: FloatArray? = null; private set

    /** rebuilds when the boat or its fitting changed (GL thread; a few ms) */
    /** [lightsOn]: the HUD's switch - lit lenses, the LED glow; off: dark lenses, no glow */
    fun update(boatId: String, mods: BoatMods, hull: FloatArray, unit: Float, lightsOn: Boolean = true) = update(boatId, mods, hull as Any, unit, lightsOn)
    /** the same from a hull measured before: its numbers (25 MB for the starter) needn't stay */
    fun update(boatId: String, mods: BoatMods, hull: BoatDress.Shape, lightsOn: Boolean) = update(boatId, mods, hull as Any, hull.unit, lightsOn)
    private fun update(boatId: String, mods: BoatMods, hull: Any, unit: Float, lightsOn: Boolean) {
        if (!WorkshopCatalog.loaded) return
        // (it was a string with the engine's wear in it, made every frame: besides the garbage, at full throttle the wear
        // moved it every few seconds and the whole look - fittings, decal sheet - was built again each time)
        val k = mods.lookKey()
        if (boatId == key && k == keyMods && hull === keyHull && lightsOn == keyLights) return
        key = boatId; keyMods = k; keyHull = hull; keyLights = lightsOn
        val sh = if (shapeOf === hull && shape != null) shape!! else (hull as? BoatDress.Shape ?: BoatDress.Shape(hull as FloatArray, unit)).also { shape = it; shapeOf = hull }
        BoatDress.recolor(boatId, mods, recolor)
        val m = BoatModels.byId(boatId) ?: BoatModels.STARTER
        val (e, n) = WorkshopCatalog.engineOf(m, mods)
        tabsOn = if (mods.level(TrimTabs.ID) > 0 && TrimTabs.of(m.id) != null) m.id else ""; unitM = unit
        engineCount = n; engineHpEach = e.hp; inboard = e.inboard
        // the cowl: both modelled greys to the brand's colour; the modelled label painted over in it
        cowlN = 0; cowlFrom.fill(0f); cowlTo.fill(0f)
        BoatDress.cowl(mods)?.let { c ->
            fun put(from: FloatArray, to: FloatArray) { val i = cowlN * 4; for (j in 0 until 4) { cowlFrom[i + j] = from[j]; cowlTo[i + j] = to[j] }; cowlN++ }
            put(floatArrayOf(-1.75f, 0.44f, 0.455f, 0.48f), floatArrayOf(-1.8f, c[0], c[1], c[2]))
            put(floatArrayOf(-1.5f, 0.40f, 0.41f, 0.43f), floatArrayOf(-1.7f, c[0] * 0.9f, c[1] * 0.9f, c[2] * 0.9f))
            put(floatArrayOf(-1.7f, 0.95f, 0.95f, 0.94f), floatArrayOf(-1.8f, c[0], c[1], c[2]))
        }
        glassDark = when (mods.level("screen_tint")) { 1 -> 0.45f; 2 -> 0.8f; else -> 0f }
        ledColor = mods.inGroup("led_sub")?.let { BoatDress.parseRgb(WorkshopCatalog.option(it)?.visual?.substringAfter(':')) }
        ledSub = if (!lightsOn) null else mods.inGroup("led_sub")?.let { BoatDress.parseRgb(WorkshopCatalog.option(it)?.visual?.substringAfter(':')) }
        // the decal sheet
        val needSheet = mods.name.isNotBlank() || mods.number >= 0 || mods.inGroup("decal") != null || mods.inGroup("flag") != null || BoatDress.cowl(mods) != null
        val data = BoatDress.build(sh, mods, unit, needSheet, lightsOn)
        extras?.release(); extras = if (data.isNotEmpty()) Mesh(data) else null
        labels?.release(); labels = null
        if (needSheet) {
            paintSheet(mods, e)
            if (!inboard && BoatDress.cowl(mods) != null) labels = Mesh(labelQuad())
        } else if (tex != 0) { glDeleteTextures(1, intArrayOf(tex), 0); tex = 0 }
    }

    /** the engine's label on the back of the cowl, in the outboard mesh's own frame (its back faces -x) */
    private fun labelQuad(): FloatArray {
        val v = BoatDress.rowV(BoatDress.ROW_FLAG); val u0 = 0.5f; val u1 = 0.75f
        val x = -0.825f; val z0 = 0.5f; val z1 = 0.8f; val w = 0.17f
        val p = arrayOf(floatArrayOf(x, w, z0), floatArrayOf(x, -w, z0), floatArrayOf(x, -w, z1), floatArrayOf(x, w, z1))
        val uv = floatArrayOf(u0, v[1], u1, v[1], u1, v[0], u0, v[0])
        val out = FloatArray(6 * 12); var o = 0
        for (k in intArrayOf(0, 1, 2, 0, 2, 3)) {
            out[o++] = p[k][0]; out[o++] = p[k][1]; out[o++] = p[k][2]; out[o++] = -1f; out[o++] = 0f; out[o++] = 0f
            out[o++] = uv[k * 2]; out[o++] = uv[k * 2 + 1]; out[o++] = 250f; out[o++] = 1f; out[o++] = 1f; out[o++] = 1f
        }
        return out
    }

    private fun paintSheet(mods: BoatMods, e: WorkshopCatalog.Engine) {
        val W = 1024; val H = 512; val R = H / 4
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val col = WorkshopCatalog.colors.getOrNull(mods.stripeColor)?.rgb ?: floatArrayOf(0.62f, 0.07f, 0.06f)
        fun argb(f: FloatArray, a: Int = 255) = Color.argb(a, (f[0] * 255).toInt().coerceIn(0, 255), (f[1] * 255).toInt().coerceIn(0, 255), (f[2] * 255).toInt().coerceIn(0, 255))
        val ink = argb(col)
        val light = (col[0] * 0.3f + col[1] * 0.55f + col[2] * 0.15f) > 0.55f
        val edge = if (light) Color.rgb(20, 20, 24) else Color.WHITE
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        fun text(s: String, cx: Float, cy: Float, size: Float, italic: Boolean, maxW: Float) {
            p.typeface = Typeface.create(Typeface.SANS_SERIF, if (italic) Typeface.BOLD_ITALIC else Typeface.BOLD)
            p.textSize = size; while (p.measureText(s) > maxW && p.textSize > 12f) p.textSize -= 2f
            p.textAlign = Paint.Align.CENTER
            val y = cy - (p.descent() + p.ascent()) / 2
            p.style = Paint.Style.STROKE; p.strokeWidth = p.textSize * 0.12f; p.color = edge; c.drawText(s, cx, y, p)
            p.style = Paint.Style.FILL; p.color = ink; c.drawText(s, cx, y, p)
        }
        // row 0: the name, script-ish italic, the whole width
        // row 0: the name, left-aligned in the px the hull strip shows (core/BoatDress.namePx); a name that the filter
        // refuses (an old save, a hand-edited one) is never painted
        if (mods.name.isNotBlank() && com.blazebaal.venice.core.NameFilter.ok(mods.name)) {
            val pw = BoatDress.namePx(mods.name)
            text(mods.name, pw / 2f, R * 0.5f, R * 0.72f, true, pw - BoatDress.NAME_PX_PAD * 0.6f)
        }
        // row 1: the number in a white roundel (u 0..0.25)
        if (mods.number >= 0) {
            p.style = Paint.Style.FILL; p.color = Color.WHITE; c.drawRoundRect(RectF(8f, R + 8f, 248f, 2f * R - 8f), 30f, 30f, p)
            p.color = Color.rgb(20, 20, 24); p.style = Paint.Style.STROKE; p.strokeWidth = 6f; c.drawRoundRect(RectF(8f, R + 8f, 248f, 2f * R - 8f), 30f, 30f, p)
            p.style = Paint.Style.FILL; p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); p.textSize = R * 0.8f; p.textAlign = Paint.Align.CENTER
            p.color = Color.rgb(20, 20, 24); c.drawText("${mods.number}", 128f, R + R * 0.5f - (p.descent() + p.ascent()) / 2, p)
        }
        // row 2: the graphic
        val y0 = 2f * R; val y1 = 3f * R
        when (mods.inGroup("decal")) {
            "decal_flames" -> {
                // tongues of flame from the bow (u = 1) back along the hull, the colour then a yellow core
                for ((k, cc) in listOf(ink to 1f, Color.rgb(255, 196, 40) to 0.6f)) {
                    val path = Path(); path.moveTo(W.toFloat(), y0 + R * 0.15f)
                    val n = 6
                    for (i in 0 until n) {
                        val ty = y0 + R * (0.15f + 0.7f * (i + 0.5f) / n); val tip = W * (0.25f + 0.35f * ((i * 37) % 5) / 5f) * cc + W * (1f - cc)
                        path.lineTo(tip, ty - R * 0.03f); path.lineTo(W * (0.55f + 0.08f * (i % 2)) * cc + W * (1f - cc) * 0.9f, ty + R * 0.06f)
                    }
                    path.lineTo(W.toFloat(), y1 - R * 0.15f); path.close()
                    p.style = Paint.Style.FILL; p.color = k; c.drawPath(path, p)
                }
            }
            "decal_waves" -> {
                p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
                for (j in 0 until 3) {
                    val path = Path(); val yy = y0 + R * (0.3f + j * 0.2f)
                    path.moveTo(0f, yy)
                    var x = 0f; while (x < W) { path.quadTo(x + 40f, yy - R * 0.14f, x + 80f, yy); path.quadTo(x + 120f, yy + R * 0.14f, x + 160f, yy); x += 160f }
                    p.strokeWidth = R * 0.07f; p.color = if (j == 1) Color.WHITE else ink; c.drawPath(path, p)
                }
            }
            "decal_checker" -> {
                p.style = Paint.Style.FILL
                val sq = R / 4f
                for (i in 0 until 10) for (j in 0 until 4) {
                    p.color = if ((i + j) % 2 == 0) Color.rgb(15, 15, 18) else Color.WHITE
                    // only the forward part, fading out in steps
                    if (i < 10 - j) c.drawRect(W - (i + 1) * sq, y0 + j * sq, W - i * sq, y0 + (j + 1) * sq, p)
                }
            }
        }
        // row 3: the flag (u 0..0.25), the engine's label (u 0.5..0.75)
        val fy0 = 3f * R; val fy1 = 4f * R
        when (mods.inGroup("flag")) {
            "flag_italia" -> { p.style = Paint.Style.FILL; for ((i, cc) in listOf(Color.rgb(0, 146, 70), Color.WHITE, Color.rgb(206, 43, 55)).withIndex()) { p.color = cc; c.drawRect(i * 256f / 3, fy0, (i + 1) * 256f / 3, fy1, p) } }
            "flag_regata" -> { p.style = Paint.Style.FILL; val sq = R / 4f; for (i in 0 until 8) for (j in 0 until 4) { p.color = if ((i + j) % 2 == 0) Color.rgb(15, 15, 18) else Color.WHITE; c.drawRect(i * sq, fy0 + j * sq, (i + 1) * sq, fy0 + (j + 1) * sq, p) } }
            "flag_sanmarco" -> {
                p.style = Paint.Style.FILL; p.color = Color.rgb(150, 18, 24); c.drawRect(0f, fy0, 256f, fy1, p)
                // the tails of the gonfalon and a golden emblem (a simple winged shape, not a copy of any drawing)
                p.color = Color.rgb(222, 178, 60)
                val e2 = Path(); e2.moveTo(70f, fy0 + 70f); e2.lineTo(128f, fy0 + 30f); e2.lineTo(186f, fy0 + 70f); e2.lineTo(150f, fy0 + 62f); e2.lineTo(128f, fy0 + 96f); e2.lineTo(106f, fy0 + 62f); e2.close(); c.drawPath(e2, p)
                c.drawCircle(128f, fy0 + 56f, 14f, p)
                p.color = Color.rgb(222, 178, 60); for (i in 0 until 6) c.drawRect(i * 44f + 6f, fy1 - 18f, i * 44f + 30f, fy1, p)
            }
        }
        if (!e.inboard && e.id != "stock") {
            p.style = Paint.Style.FILL; p.textAlign = Paint.Align.CENTER; p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            val dark = (e.cowl[0] + e.cowl[1] + e.cowl[2]) < 1.2f
            p.color = if (dark) Color.WHITE else Color.rgb(25, 25, 28)
            p.textSize = R * 0.55f; c.drawText(e.label, 640f, fy0 + R * 0.55f, p)
            p.textSize = R * 0.2f; c.drawText(e.brand.uppercase(), 640f, fy0 + R * 0.86f, p)
        }
        if (tex == 0) { val t = IntArray(1); glGenTextures(1, t, 0); tex = t[0] }
        glBindTexture(GL_TEXTURE_2D, tex)
        bitmapTex(GL_TEXTURE_2D, 0, bmp, 0); bmp.recycle()
        glGenerateMipmap(GL_TEXTURE_2D)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
    }

    private val prevTex = IntArray(1)
    /** the accessories and decals, with the hull's matrix, the decal sheet on unit [unit] (the program's uAtlas) */
    fun drawExtras(p: Program, model: FloatArray, unit: Int) {
        drawTabs(p, model)
        val m = extras ?: return
        glActiveTexture(GL_TEXTURE0 + unit); glGetIntegerv(GL_TEXTURE_BINDING_2D, prevTex, 0)
        if (tex != 0) glBindTexture(GL_TEXTURE_2D, tex)
        p.mat4("uModel", model); m.draw()
        glBindTexture(GL_TEXTURE_2D, prevTex[0]); glActiveTexture(GL_TEXTURE0)
    }
    fun drawTabs(p: Program, model: FloatArray) { if (tabsOn.isNotEmpty()) tabs.draw(p, tabsOn, model, unitM, tabPort, tabStar) }
    /** the engine labels, with an outboard's own matrix */
    fun drawLabel(p: Program, engineModel: FloatArray, unit: Int) {
        val l = labels ?: return
        glActiveTexture(GL_TEXTURE0 + unit); glGetIntegerv(GL_TEXTURE_BINDING_2D, prevTex, 0)
        glBindTexture(GL_TEXTURE_2D, tex)
        p.mat4("uModel", engineModel); l.draw()
        glBindTexture(GL_TEXTURE_2D, prevTex[0]); glActiveTexture(GL_TEXTURE0)
    }
    /** the outboard's scale for its power (the modelled one is a 115 hp) */
    fun engineScale() = (engineHpEach / 115f).pow(1f / 3f).coerceIn(0.62f, 1.3f)

    fun release() {
        extras?.release(); extras = null; labels?.release(); labels = null
        if (tex != 0) { glDeleteTextures(1, intArrayOf(tex), 0); tex = 0 }
        key = ""; shape = null; shapeOf = null; tabs.release()
    }
    /** the GL context went: forget the names */
    fun lost() { tabs.lost(); extras = null; labels = null; tex = 0; key = ""; shape = null; shapeOf = null }
}
