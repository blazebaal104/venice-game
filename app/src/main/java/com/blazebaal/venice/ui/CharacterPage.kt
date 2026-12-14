// PERSONAGGIO: the character creator. Pick a ready-made person, then change their face (MetaHumans), skin, hair
// style and colour, beard and moustache, eyes, clothes (style, pattern, colour, shoes) and body; the 3D studio
// (render/Characters.kt) shows it live on the right.
package com.blazebaal.venice.ui

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import com.blazebaal.venice.core.ClothStyles
import com.blazebaal.venice.core.HairCatalogue
import com.blazebaal.venice.core.Look
import com.blazebaal.venice.core.LookPalette
import com.blazebaal.venice.core.Presets
import com.blazebaal.venice.core.Wardrobe
import kotlin.math.*

class CharacterPage(private val ctx: Context, private val ink: Ink, private val gui: Gui) {
    private val dp = ink.baseDp
    private var tab = "MODELLO"
    private var focusTab = ""
    private var original = Look()
    private var scrollY = 0f; private var contentH = 0f
    private val thumbs = HashMap<String, Bitmap?>()
    /** the area the person stands in (touches there turn them) */
    private val stage = RectF()
    private var drag = false; private var lastX = 0f; private var lastT = 0L
    private val rnd = java.util.Random()

    /** opening the page: the saved character (or the first preset) */
    fun begin() {
        original = Look.decode(Settings.character)
        Controls.charLook = original
        Controls.charYaw = 0f; Controls.charSpin = 0f
        tab = "MODELLO"; scrollY = 0f; focusTab = ""
    }

    private fun look() = Controls.charLook
    private fun set(l: Look) { Controls.charLook = l }

    private fun thumb(id: String): Bitmap? = thumbs.getOrPut(id) {
        try { ctx.assets.open("characters/thumbs/$id.jpg").use { BitmapFactory.decodeStream(it) } } catch (e: Exception) { null }
    }

    /** turning the person with a finger (before the widget kit sees the touch) */
    fun touch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (stage.contains(e.x, e.y)) { drag = true; lastX = e.x; lastT = e.eventTime; Controls.charDragging = true; return true }
            MotionEvent.ACTION_MOVE -> if (drag) {
                val dt = max(8L, e.eventTime - lastT) / 1000f
                val w = ((e.x - lastX) / dp * 0.008f / dt).coerceIn(-7f, 7f)
                Controls.charSpin = Controls.charSpin * 0.6f + w * 0.4f
                Controls.charTouchT = System.nanoTime()
                lastX = e.x; lastT = e.eventTime; return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (drag) { drag = false; Controls.charDragging = false; return true }
        }
        return drag
    }

    /** true when the page wants to close: done (saved) or cancelled */
    fun draw(c: Canvas, W: Float, H: Float, done: (save: Boolean) -> Unit) {
        val m = 20 * dp
        val p = look().p
        val tabs = buildList {
            add("MODELLO"); if (p.canFace) add("VOLTO"); add("PELLE"); if (p.hasHair || p.canHairStyle) add("CAPELLI")
            if (p.canBeard) add("BARBA")
            if (p.canEyes) add("OCCHI"); if (p.canClothes) add("VESTITI"); add("CORPO")
        }
        if (tab !in tabs) tab = "MODELLO"
        if (tab != focusTab) { focusTab = tab; Controls.charFocus = when (tab) { "VOLTO", "OCCHI", "CAPELLI", "BARBA" -> 1f; "PELLE" -> 0.55f; else -> 0f } }

        // a dark band behind the panels on the left, the studio clear on the right
        ink.fill.shader = LinearGradient(0f, 0f, W * 0.62f, 0f, intArrayOf(Color.argb(170, 5, 8, 13), Color.argb(90, 5, 8, 13), Color.argb(0, 5, 8, 13)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W * 0.62f, H, ink.fill); ink.fill.shader = null

        val x0 = m + 6 * dp
        ink.label("PERSONAGGIO", x0 + 40 * dp, m + 30 * dp, 24f, Theme.TEXT, face = Theme.black)
        if (required) ink.label("PRIMA DI GIOCARE: CREA IL TUO PERSONAGGIO E SCEGLI IL NOME", x0 + 40 * dp + ink.width("PERSONAGGIO", 24f, Theme.black) + 16 * dp, m + 26 * dp, 9f, Theme.YELLOW, face = Theme.condensedBold, spacing = 0.12f)
        if (gui.iconButton(x0 + 14 * dp, m + 22 * dp, 20 * dp, "back")) { set(original); done(false); return }
        val top = m + 54 * dp
        val tabW = min(128 * dp, W * 0.15f)
        val bh = min(44 * dp, (H - top - m) / tabs.size - 7 * dp)
        for ((i, t) in tabs.withIndex()) {
            val r = RectF(x0, top + i * (bh + 7 * dp), x0 + tabW, top + i * (bh + 7 * dp) + bh)
            if (gui.button(r, t, if (t == tab) 1 else 0) && t != tab) { tab = t; scrollY = 0f; gui.stopFling() }
        }
        val panelW = min(330 * dp, W * 0.34f)
        val panel = RectF(x0 + tabW + 12 * dp, top, x0 + tabW + 12 * dp + panelW, H - m)
        ink.glass(panel, 16 * dp)
        // the person stands in the middle of what's left
        stage.set(panel.right + 8 * dp, 0f, W, H - m - 60 * dp)
        Controls.charCentre = ((panel.right + W) / 2f / W).coerceIn(0.5f, 0.85f)

        // panel content, scrolling
        val d = gui.consumeScroll()
        if (!gui.isDraggingSlider) {
            val lo = min(0f, panel.height() - contentH - 24 * dp)
            scrollY = (scrollY + d).coerceIn(lo, 0f); if (scrollY <= lo || scrollY >= 0f) gui.stopFling()
        }
        val save = c.save(); c.clipRect(panel)
        val px = panel.left + 18 * dp; val pw = panel.width() - 36 * dp
        var y = panel.top + 14 * dp + scrollY; val start = y
        y = when (tab) {
            "MODELLO" -> models(c, px, y, pw)
            "VOLTO" -> faces(c, px, y, pw)
            "PELLE" -> skin(c, px, y, pw)
            "CAPELLI" -> hairTab(c, px, y, pw)
            "BARBA" -> beardTab(c, px, y, pw)
            "OCCHI" -> { y = head(px, y, "COLORE DEGLI OCCHI"); swatchRow(c, px, y, pw, LookPalette.eyes, look().eyes) { set(look().copy(eyes = it)) } }
            "VESTITI" -> clothes(c, px, y, pw)
            else -> body(c, px, y, pw)
        }
        contentH = y - start
        c.restoreToCount(save)

        // the name, a hint, and the two actions under the person
        val sx = stage.centerX()
        ink.text.setShadowLayer(8 * dp, 0f, 2 * dp, Color.argb(170, 0, 0, 0))
        if (GameState.studioError.isNotEmpty()) ink.label("IL MODELLO 3D NON PARTE SU QUESTO TELEFONO", sx, H / 2f, 11f, Theme.RED, Paint.Align.CENTER, spacing = 0.1f)
        ink.label(if (Controls.charLoading) "ARRIVA..." else "TRASCINA PER RUOTARE", sx, H - m - 70 * dp, 8f, Color.argb(130, 255, 255, 255), Paint.Align.CENTER, Theme.condensed, spacing = 0.2f)
        ink.text.clearShadowLayer()
        val bw = min(170 * dp, (W - panel.right - 3 * m) / 2f); val bY = H - m - 50 * dp
        if (gui.button(RectF(sx - bw - 5 * dp, bY, sx - 5 * dp, bY + 50 * dp), "CASUALE")) set(Look.random(rnd))
        if (gui.button(RectF(sx + 5 * dp, bY, sx + bw + 5 * dp, bY + 50 * dp), if (required) "AVANTI" else "CONFERMA", 1)) {
            Settings.character = look().encode(); Settings.save(ctx); done(true)
        }
    }

    fun cancel() { set(original) }
    /** the first time: the game waits for a character (the page says so) */
    @Volatile var required = false

    private fun head(x: Float, y: Float, t: String): Float { ink.label(t, x, y + 22 * dp, 10.5f, Theme.YELLOW, spacing = 0.18f); return y + 34 * dp }
    private fun note(x: Float, y: Float, t: String): Float { ink.label(t, x, y + 14 * dp, 10.5f, Theme.TEXT_DIM, face = Theme.condensed); return y + 22 * dp }

    // ---------------------------------------------------------------- MODELLO: the ready-made people
    private fun models(c: Canvas, x: Float, y0: Float, w: Float): Float {
        var y = head(x, y0, "SCEGLI UN VOLTO")
        y = grid(c, x, y, w, Presets.all.map { it.id }) { id -> if (id != look().preset) set(Look.fresh(id)) }
        return y + 10 * dp
    }

    /** cards with the person's portrait and name; the selected one framed in yellow */
    private fun grid(c: Canvas, x: Float, y0: Float, w: Float, ids: List<String>, selected: String = look().preset, pick: (String) -> Unit): Float {
        val cols = 3; val gap = 8 * dp; val cw = (w - gap * (cols - 1)) / cols; val ch = cw * 1.25f
        var y = y0
        for ((i, id) in ids.withIndex()) {
            val cx = x + (i % cols) * (cw + gap); val cy = y0 + (i / cols) * (ch + gap)
            val r = RectF(cx, cy, cx + cw, cy + ch)
            val img = RectF(cx, cy, cx + cw, cy + cw * 1.25f)
            val bmp = thumb(id)
            val sv = c.save()
            val path = Path().apply { addRoundRect(img, 10 * dp, 10 * dp, Path.Direction.CW) }
            c.clipPath(path)
            if (bmp != null) c.drawBitmap(bmp, null, img, ink.bmp) else { ink.fill.color = Color.argb(60, 255, 255, 255); c.drawRect(img, ink.fill) }
            c.restoreToCount(sv)
            val on = id == selected
            if (on) { ink.stroke.color = Theme.YELLOW; ink.stroke.strokeWidth = 3 * dp; c.drawRoundRect(img, 10 * dp, 10 * dp, ink.stroke) }
            if (gui.tapped(r)) pick(id)
            y = max(y, r.bottom + gap)
        }
        return y
    }

    // ---------------------------------------------------------------- VOLTO: two faces and how much of each
    private fun faces(c: Canvas, x: Float, y0: Float, w: Float): Float {
        val l = look(); val ids = Presets.faces.map { it.id }
        var y = head(x, y0, "PRIMO VOLTO")
        y = grid(c, x, y, w, ids, l.faceA.ifEmpty { l.preset }) { set(look().copy(faceA = it)) }
        y = head(x, y, "SECONDO VOLTO")
        y = grid(c, x, y, w, ids, l.faceB.ifEmpty { l.faceA.ifEmpty { l.preset } }) { set(look().copy(faceB = it)) }
        y = head(x, y, "SOMIGLIANZA")
        val v = gui.slider("fmix", RectF(x, y, x + w, y + 40 * dp), l.faceMix, 0f, 1f)
        if (v != l.faceMix) set(look().copy(faceMix = v))
        y += 40 * dp
        y = note(x, y, "Primo ${((1f - v) * 100).roundToInt()}%  ·  secondo ${(v * 100).roundToInt()}%")
        return y + 10 * dp
    }

    // ---------------------------------------------------------------- PELLE
    private fun skin(c: Canvas, x: Float, y0: Float, w: Float): Float {
        val l = look()
        var y = head(x, y0, "CARNAGIONE")
        y = swatchRow(c, x, y, w, LookPalette.skin, if (l.skin < 0f) -1 else (l.skin * (LookPalette.skin.size - 1)).roundToInt().takeIf { abs(l.skin * (LookPalette.skin.size - 1) - it) < 0.02f } ?: -2) {
            set(look().copy(skin = if (it < 0) -1f else it / (LookPalette.skin.size - 1f)))
        }
        y = head(x, y, "TONALITÀ")
        val v = gui.slider("skin", RectF(x, y, x + w, y + 40 * dp), if (l.skin < 0f) 0.35f else l.skin, 0f, 1f)
        if (l.skin >= 0f && v != l.skin || l.skin < 0f && v != 0.35f) set(look().copy(skin = v))
        y += 40 * dp
        y = note(x, y, if (l.skin < 0f) "Originale del modello" else "Dalla più chiara alla più scura")
        return y + 10 * dp
    }

    // ---------------------------------------------------------------- CAPELLI / BARBA
    /** style chips two to a row; [sel] is the chosen index, labels carry their own meaning */
    private fun chips(c: Canvas, x: Float, y0: Float, w: Float, labels: List<String>, sel: Int, pick: (Int) -> Unit): Float {
        val gap = 8 * dp; val cw = (w - gap) / 2; val ch = 38 * dp
        var y = y0
        for ((i, label) in labels.withIndex()) {
            val r = RectF(x + (i % 2) * (cw + gap), y0 + (i / 2) * (ch + gap), x + (i % 2) * (cw + gap) + cw, y0 + (i / 2) * (ch + gap) + ch)
            if (gui.button(r, label, if (i == sel) 1 else 0) && i != sel) pick(i)
            y = max(y, r.bottom + gap)
        }
        return y + 4 * dp
    }
    /** a borrowed-part picker: del modello / nessuno / every catalogue style (Look indices -1, 0, 1..) */
    private fun styleChips(c: Canvas, x: Float, y: Float, w: Float, catalogue: List<com.blazebaal.venice.core.HairPart>, sel: Int, pick: (Int) -> Unit): Float {
        val labels = listOf("Del modello", "Nessuno") + catalogue.map { it.label }
        return chips(c, x, y, w, labels, sel + 1) { pick(it - 1) }
    }

    private fun hairTab(c: Canvas, x: Float, y0: Float, w: Float): Float {
        var y = y0
        if (look().p.canHairStyle) {
            y = head(x, y, "TAGLIO")
            y = styleChips(c, x, y, w, HairCatalogue.hair, look().hairStyle) { set(look().copy(hairStyle = it)) }
        }
        y = head(x, y, "COLORE DEI CAPELLI")
        y = swatchRow(c, x, y, w, LookPalette.hair, look().hair) { set(look().copy(hair = it)) }
        return y + 10 * dp
    }

    private fun beardTab(c: Canvas, x: Float, y0: Float, w: Float): Float {
        var y = head(x, y0, "BARBA")
        y = styleChips(c, x, y, w, HairCatalogue.beard, look().beardStyle) { set(look().copy(beardStyle = it)) }
        y = head(x, y, "BAFFI")
        y = styleChips(c, x, y, w, HairCatalogue.mustache, look().mustacheStyle) { set(look().copy(mustacheStyle = it)) }
        y = head(x, y, "COLORE DI BARBA E BAFFI")
        y = swatchRow(c, x, y, w, LookPalette.hair, look().beardColour) { set(look().copy(beardColour = it)) }
        y = note(x, y, "Senza scelta seguono il colore dei capelli")
        return y + 10 * dp
    }

    // ---------------------------------------------------------------- VESTITI (MetaHumans)
    private fun clothes(c: Canvas, x: Float, y0: Float, w: Float): Float {
        var y = head(x, y0, "MAGLIA")
        if (Wardrobe.top.isNotEmpty()) {
            y = chips(c, x, y, w, listOf("Stile qui sotto") + Wardrobe.top.map { it.label }, look().topGarment) { set(look().copy(topGarment = it)) }
        }
        y = chips(c, x, y, w, ClothStyles.top, look().topStyle) { set(look().copy(topStyle = it, topGarment = 0)) }
        y = head(x, y, "FANTASIA MAGLIA")
        y = chips(c, x, y, w, ClothStyles.pattern, look().topPattern) { set(look().copy(topPattern = it)) }
        y = head(x, y, "COLORE MAGLIA")
        y = swatchRow(c, x, y, w, LookPalette.cloth, look().top) { set(look().copy(top = it)) }
        y = head(x, y, "PANTALONI")
        if (Wardrobe.bottom.isNotEmpty()) {
            y = chips(c, x, y, w, listOf("Stile qui sotto") + Wardrobe.bottom.map { it.label }, look().bottomGarment) { set(look().copy(bottomGarment = it)) }
        }
        y = chips(c, x, y, w, ClothStyles.bottom, look().bottomStyle) { set(look().copy(bottomStyle = it, bottomGarment = 0)) }
        y = head(x, y, "FANTASIA PANTALONI")
        y = chips(c, x, y, w, ClothStyles.pattern, look().bottomPattern) { set(look().copy(bottomPattern = it)) }
        y = head(x, y, "COLORE PANTALONI")
        y = swatchRow(c, x, y, w, LookPalette.cloth, look().bottom) { set(look().copy(bottom = it)) }
        y = head(x, y, "SCARPE")
        if (Wardrobe.shoes.isNotEmpty()) {
            y = chips(c, x, y, w, listOf("Stile qui sotto") + Wardrobe.shoes.map { it.label }, look().shoeGarment) { set(look().copy(shoeGarment = it)) }
        }
        y = chips(c, x, y, w, ClothStyles.shoes, look().shoeStyle) { set(look().copy(shoeStyle = it, shoeGarment = 0)) }
        y = head(x, y, "COLORE SCARPE")
        y = swatchRow(c, x, y, w, LookPalette.cloth, look().shoeColour) { set(look().copy(shoeColour = it)) }
        return y + 10 * dp
    }

    // ---------------------------------------------------------------- CORPO
    private fun body(c: Canvas, x: Float, y0: Float, w: Float): Float {
        val l = look()
        var y = head(x, y0, "ALTEZZA")
        val h = gui.slider("h", RectF(x, y, x + w, y + 40 * dp), l.height, 0.92f, 1.08f)
        if (h != l.height) set(look().copy(height = h))
        y += 40 * dp
        val pct = ((h - 1f) * 100f).roundToInt()
        y = note(x, y, if (pct == 0) "Come il modello" else (if (pct > 0) "+$pct%" else "$pct%") + " rispetto al modello")
        y = head(x, y, "CORPORATURA")
        val b = gui.slider("b", RectF(x, y, x + w, y + 40 * dp), l.build, -1f, 1f)
        if (b != l.build) set(look().copy(build = b))
        y += 40 * dp
        y = note(x, y, when { b < -0.5f -> "Magra"; b < -0.15f -> "Snella"; b < 0.2f -> "Normale"; b < 0.6f -> "Robusta"; else -> "Massiccia" })
        return y + 10 * dp
    }

    /** colour swatches (the first one, crossed, is "as the model was made"); returns the y under them */
    private fun swatchRow(c: Canvas, x: Float, y0: Float, w: Float, colors: IntArray, sel: Int, pick: (Int) -> Unit): Float {
        val d = 34 * dp; val gap = 9 * dp
        val perRow = max(1, ((w + gap) / (d + gap)).toInt())
        var y = y0
        for (i in -1 until colors.size) {
            val k = i + 1
            val cx = x + (k % perRow) * (d + gap) + d / 2; val cy = y0 + (k / perRow) * (d + gap) + d / 2
            ink.fill.style = Paint.Style.FILL
            if (i < 0) {
                ink.fill.color = Color.argb(50, 255, 255, 255); c.drawCircle(cx, cy, d / 2, ink.fill)
                ink.stroke.color = Theme.TEXT; ink.stroke.strokeWidth = 1.6f * dp
                c.drawLine(cx - d * 0.25f, cy + d * 0.25f, cx + d * 0.25f, cy - d * 0.25f, ink.stroke)
            } else { ink.fill.color = colors[i] or 0xFF000000.toInt(); c.drawCircle(cx, cy, d / 2, ink.fill) }
            if (i == sel) { ink.stroke.color = Theme.YELLOW; ink.stroke.strokeWidth = 3 * dp; c.drawCircle(cx, cy, d / 2 + 3 * dp, ink.stroke) }
            if (gui.tapped(RectF(cx - d / 2 - 3 * dp, cy - d / 2 - 3 * dp, cx + d / 2 + 3 * dp, cy + d / 2 + 3 * dp)) && i != sel) pick(i)
            y = max(y, cy + d / 2 + gap)
        }
        return y + 6 * dp
    }
}
