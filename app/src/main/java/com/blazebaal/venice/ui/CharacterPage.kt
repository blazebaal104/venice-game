// PERSONAGGIO: the character creator. Pick a ready-made person, then change their face (MetaHumans), skin, hair
// style and colour, beard and moustache, eyes, clothes (garments, style, pattern, colour, shoes) and body; the
// 3D studio (render/Characters.kt) shows it live on the right. Every choice is a picture tile with its name under
// it, like a wardrobe screen: you see what you are about to wear before you tap it.
//
// THUMBNAILS: assets/characters/thumbs/<id>.webp (a .jpg of the same id is accepted too, so the older preset
// portraits keep working). The id of every tile is deterministic:
//   preset / face        the preset id                    mhp_ada.webp, rb_f01.webp
//   garment              the garment id                   fab_hoodie.webp, fab_jeans_slim.webp
//   hair                 hair_<tex stem>                  hair_mhp_ada_hair_s_coil.webp
//   beard                beard_<tex stem>                 beard_mhp_bruce_beard_m_muttonchops.webp
//   moustache            mustache_<tex stem>              mustache_mhp_trey_mustache_s_full.webp
//   procedural style     style_top_<i> / style_bottom_<i> / style_shoes_<i>   (i = index into ClothStyles)
//   pattern              pattern_<i>                      (optional: without a file the pattern is drawn)
//   "Nessuno"            none.webp                        (optional: without a file a ✕ icon is drawn)
//   "Del modello"        no file: the current preset's own portrait is shown
// <tex stem> is the HairPart texture name without ".png" (it already carries the donor, e.g. mhp_ada_hair_s_coil).
// Pictures are centre-cropped into the tile, so any aspect works; square-ish (garments, hair) and 4:5 portrait
// (presets) fit best. A missing file never breaks the page: the tile falls back to initials on a muted colour.
package com.blazebaal.venice.ui

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import com.blazebaal.venice.core.ClothStyles
import com.blazebaal.venice.core.HairCatalogue
import com.blazebaal.venice.core.HairPart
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
    private var panelTop = 0f; private var panelBottom = 0f
    /** decoded thumbnails by id (null = no such file, remembered so we never retry); access-ordered, capped */
    private val thumbs = java.util.LinkedHashMap<String, Bitmap?>(64, 0.75f, true)
    /** new thumbnails decoded per frame: a fresh tab fills in over a few frames instead of hitching once */
    private var decodeLeft = 0
    /** wrapped captions by text+width, so the draw loop never re-wraps */
    private val capCache = HashMap<String, List<String>>()
    // scratch, reused every tile: the draw loop allocates nothing per tile
    private val tileR = RectF(); private val imgR = RectF(); private val srcR = Rect()
    /** the area the person stands in (touches there turn them) */
    private val stage = RectF()
    private var drag = false; private var lastX = 0f; private var lastT = 0L
    private val rnd = java.util.Random()
    // ---- clothing-swap animation (Fortnite skin-switch style): the tapped tile's picture
    // flies to the character, the look changes on arrival under a flash/ring/particle burst.
    // Rapid taps: latest wins, the flight restarts from the new tile, UI never blocks.
    private var flyBmp: Bitmap? = null
    private var flyCaption = ""
    private val flyFrom = RectF()
    private var flyStart = 0L
    private var pendingPick: (() -> Unit)? = null
    private var burstStart = 0L
    private var burstSeed = 0

    /** opening the page: the saved character (or the first preset) */
    fun begin() {
        original = Look.decode(Settings.character)
        Controls.charLook = original
        Controls.charYaw = 0f; Controls.charSpin = 0f
        tab = "MODELLO"; scrollY = 0f; focusTab = ""
        pendingPick = null; flyBmp = null; burstStart = 0L
    }

    private fun look() = Controls.charLook
    private fun set(l: Look) { Controls.charLook = l }

    /** the thumbnail for [id], decoded lazily and downsampled; null while it is still queued or has no file */
    private fun thumb(id: String): Bitmap? {
        if (thumbs.containsKey(id)) return thumbs[id]
        if (decodeLeft <= 0) return null
        decodeLeft--
        var bmp: Bitmap? = null
        for (ext in arrayOf("webp", "jpg")) {
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                ctx.assets.open("characters/thumbs/$id.$ext").use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0) continue
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= 160 && bounds.outHeight / (sample * 2) >= 160) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
                bmp = ctx.assets.open("characters/thumbs/$id.$ext").use { BitmapFactory.decodeStream(it, null, opts) }
                if (bmp != null) break
            } catch (e: Exception) { /* no such file: try the other extension, then the fallback tile */ }
        }
        thumbs[id] = bmp
        // keep the cache bounded; the eldest entries are the ones not drawn for longest (access order)
        if (thumbs.size > 120) { val iter = thumbs.entries.iterator(); repeat(thumbs.size - 110) { if (iter.hasNext()) { iter.next(); iter.remove() } } }
        return bmp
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
    /** each section's icon and colour in the list on the left */
    private val TAB_LOOK = mapOf("MODELLO" to ("person" to Theme.C_BLUE), "VOLTO" to ("person" to Theme.C_PINK), "PELLE" to ("info" to Theme.C_ORANGE),
        "CAPELLI" to ("star" to Theme.C_PURPLE), "BARBA" to ("shield" to Theme.C_GREY), "OCCHI" to ("target" to Theme.C_TEAL), "VESTITI" to ("box" to Theme.C_GREEN), "CORPO" to ("bolt" to Theme.C_GOLD))

    fun draw(c: Canvas, W: Float, H: Float, done: (save: Boolean) -> Unit) {
        decodeLeft = 6
        val m = 20 * dp
        val p = look().p
        val tabs = buildList {
            add("MODELLO"); if (p.canFace) add("VOLTO"); add("PELLE"); if (p.hasHair || p.canHairStyle) add("CAPELLI")
            if (p.canBeard) add("BARBA")
            if (p.canEyes) add("OCCHI"); add("VESTITI"); add("CORPO")  // VESTITI always in the sidebar (Bhoom), even for Classico models
        }
        if (tab !in tabs) tab = "MODELLO"
        if (tab != focusTab) { focusTab = tab; Controls.charFocus = when (tab) { "VOLTO", "OCCHI", "CAPELLI", "BARBA" -> 1f; "PELLE" -> 0.55f; else -> 0f } }

        // a dark band behind the panels on the left, the studio clear on the right
        ink.fill.alpha = 255; ink.fill.shader = LinearGradient(0f, 0f, W * 0.62f, 0f, intArrayOf(Color.argb(170, 5, 8, 13), Color.argb(90, 5, 8, 13), Color.argb(0, 5, 8, 13)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W * 0.62f, H, ink.fill); ink.fill.shader = null

        val x0 = m + 6 * dp
        ink.text.setShadowLayer(6 * dp, 0f, 2 * dp, Color.argb(120, 0, 0, 0))
        ink.label("Personaggio", x0 + 40 * dp, m + 30 * dp, 26f, Theme.TEXT, face = Theme.black)
        ink.text.clearShadowLayer()
        if (required) ink.label("PRIMA DI GIOCARE: CREA IL TUO PERSONAGGIO E SCEGLI IL NOME", x0 + 40 * dp + ink.width("Personaggio", 26f, Theme.black) + 16 * dp, m + 26 * dp, 9f, Theme.YELLOW, face = Theme.condensedBold, spacing = 0.12f)
        if (gui.iconButton(x0 + 14 * dp, m + 22 * dp, 20 * dp, "back")) { set(original); done(false); return }
        val top = m + 54 * dp
        val tabW = min(150 * dp, W * 0.17f)
        val bh = min(46 * dp, (H - top - m) / tabs.size - 6 * dp)
        for ((i, t) in tabs.withIndex()) {
            val r = RectF(x0, top + i * (bh + 6 * dp), x0 + tabW, top + i * (bh + 6 * dp) + bh)
            val (ic, col) = TAB_LOOK[t] ?: ("person" to Theme.C_GREY)
            if (gui.navItem(r, t.lowercase().replaceFirstChar { it.uppercase() }, ic, col, t == tab) && t != tab) { tab = t; scrollY = 0f; gui.stopFling() }
        }
        val panelW = min(356 * dp, W * 0.37f)
        val panel = RectF(x0 + tabW + 12 * dp, top, x0 + tabW + 12 * dp + panelW, H - m)
        ink.panel(panel, 20 * dp, Theme.EDGE, Color.argb(225, 16, 40, 70), Color.argb(225, 10, 27, 50))
        // the person stands in the middle of what's left
        stage.set(panel.right + 8 * dp, 0f, W, H - m - 60 * dp)
        Controls.charCentre = ((panel.right + W) / 2f / W).coerceIn(0.5f, 0.85f)

        // panel content, scrolling
        val d = gui.consumeScroll()
        if (!gui.isDraggingSlider && gui.startedIn(panel)) {
            val lo = min(0f, panel.height() - contentH - 24 * dp)
            scrollY = (scrollY + d).coerceIn(lo, 0f); if (scrollY <= lo || scrollY >= 0f) gui.stopFling()
        }
        panelTop = panel.top; panelBottom = panel.bottom
        val save = c.save(); c.clipRect(panel)
        val px = panel.left + 14 * dp; val pw = panel.width() - 28 * dp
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
        // a slim scrollbar so a long wardrobe reads as scrollable
        if (contentH > panel.height()) {
            val trackH = panel.height() - 24 * dp
            val thumbH = max(36 * dp, trackH * panel.height() / contentH)
            val frac = if (contentH > panel.height()) -scrollY / (contentH - panel.height() + 24 * dp) else 0f
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(70, 255, 255, 255)
            c.drawRoundRect(panel.right - 7 * dp, panel.top + 12 * dp + (trackH - thumbH) * frac.coerceIn(0f, 1f),
                panel.right - 4 * dp, panel.top + 12 * dp + (trackH - thumbH) * frac.coerceIn(0f, 1f) + thumbH, 2 * dp, 2 * dp, ink.fill)
        }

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
        drawSwapFx(c, W, H)
    }

    /** the flying tile picture (400 ms ease-out arc to the character) and the arrival
     *  burst (450 ms: flash, expanding rings, particles, caption pop). Time-based, so it
     *  runs at display rate and never blocks taps. */
    private fun drawSwapFx(c: Canvas, W: Float, H: Float) {
        val now = System.nanoTime()
        val tx = stage.centerX(); val ty = H * 0.44f
        val pending = pendingPick
        if (pending != null) {
            val t = ((now - flyStart) / 400_000_000f).coerceIn(0f, 1f)
            if (t >= 1f) {
                pendingPick = null; pending()
                burstStart = now; burstSeed = flyCaption.hashCode()
            } else {
                val e = 1f - (1f - t) * (1f - t) * (1f - t)   // ease-out cubic
                val x0 = flyFrom.centerX(); val y0 = flyFrom.centerY()
                val cx = (x0 + tx) / 2f; val cy = min(y0, ty) - 90 * dp   // arc apex
                val u = 1f - e
                val x = u * u * x0 + 2f * u * e * cx + e * e * tx
                val y = u * u * y0 + 2f * u * e * cy + e * e * ty
                val size = (flyFrom.width() * (1f - e) + 54 * dp * e) * (1f + 0.18f * sin(t * PI.toFloat()))
                val r = RectF(x - size / 2, y - size / 2, x + size / 2, y + size / 2)
                ink.fill.style = Paint.Style.FILL
                ink.fill.color = Color.argb((70 * (1f - t)).toInt(), 255, 199, 44)
                c.drawCircle(x, y, size * 0.72f, ink.fill)   // glow
                val bmp = flyBmp
                val sv = c.save()
                ink.path.reset(); ink.path.addRoundRect(r, 14 * dp, 14 * dp, Path.Direction.CW); c.clipPath(ink.path)
                if (bmp != null) {
                    val scale = max(r.width() / bmp.width, r.height() / bmp.height)
                    val sw = r.width() / scale; val sh = r.height() / scale
                    srcR.set(((bmp.width - sw) / 2).toInt(), ((bmp.height - sh) / 2).toInt(),
                        ((bmp.width + sw) / 2).toInt(), ((bmp.height + sh) / 2).toInt())
                    c.drawBitmap(bmp, srcR, r, ink.bmp)
                } else {
                    ink.fill.color = Color.argb(235, 24, 32, 46); c.drawRect(r, ink.fill)
                    ink.label(flyCaption.take(2).uppercase(), x, y + 8 * dp, 20f, Theme.YELLOW, Paint.Align.CENTER, Theme.black)
                }
                c.restoreToCount(sv)
                ink.stroke.color = Theme.YELLOW; ink.stroke.strokeWidth = 2.5f * dp
                c.drawRoundRect(r, 14 * dp, 14 * dp, ink.stroke)
            }
        }
        if (burstStart != 0L) {
            val t = (now - burstStart) / 450_000_000f
            if (t >= 1f) { burstStart = 0L; return }
            val e = 1f - (1f - t) * (1f - t)
            ink.fill.style = Paint.Style.FILL
            ink.fill.color = Color.argb((90 * (1f - t) * (1f - t)).toInt(), 255, 240, 200)
            c.drawCircle(tx, ty, (40f + 150f * e) * dp, ink.fill)   // flash
            ink.stroke.color = Color.argb((220 * (1f - t)).toInt(), 255, 199, 44)
            ink.stroke.strokeWidth = (5f * (1f - t) + 1f) * dp
            c.drawCircle(tx, ty, (30f + 190f * e) * dp, ink.stroke)   // main ring
            ink.stroke.color = Color.argb((150 * (1f - t)).toInt(), 255, 255, 255)
            ink.stroke.strokeWidth = 2f * dp
            c.drawCircle(tx, ty, (18f + 130f * e) * dp, ink.stroke)   // inner ring
            // particles: deterministic directions from the caption seed
            val pr = java.util.Random(burstSeed.toLong())
            for (i in 0 until 26) {
                val ang = pr.nextFloat() * 2f * PI.toFloat()
                val spd = (90f + pr.nextFloat() * 170f) * dp
                val px = tx + cos(ang) * spd * e
                val py = ty + sin(ang) * spd * e * 0.82f + 46f * dp * t * t   // slight gravity
                val rad = (2.2f + pr.nextFloat() * 3.4f) * dp * (1f - t * 0.6f)
                ink.fill.color = if (i % 3 == 0) Color.argb((230 * (1f - t)).toInt(), 255, 255, 255)
                    else Color.argb((230 * (1f - t)).toInt(), 255, 199, 44)
                c.drawCircle(px, py, rad, ink.fill)
            }
            // caption pop under the character
            val pop = 1f + 0.25f * (1f - e)
            ink.text.setShadowLayer(8 * dp, 0f, 2 * dp, Color.argb(190, 0, 0, 0))
            ink.label(flyCaption.uppercase(), tx, ty + 205 * dp, 15f * pop, Theme.YELLOW, Paint.Align.CENTER, Theme.black, spacing = 0.08f)
            ink.text.clearShadowLayer()
        }
    }

    fun cancel() { set(original) }
    /** the first time: the game waits for a character (the page says so) */
    @Volatile var required = false

    private fun head(x: Float, y: Float, t: String): Float { ink.label(t, x, y + 22 * dp, 10.5f, Theme.YELLOW, spacing = 0.18f); return y + 34 * dp }
    private fun note(x: Float, y: Float, t: String): Float { ink.label(t, x, y + 14 * dp, 10.5f, Theme.TEXT_DIM, face = Theme.condensed); return y + 22 * dp }

    // ---------------------------------------------------------------- picture tiles
    /** One choosable picture: [thumb] is the thumbnail id (see the mapping at the top of the file), [caption]
     *  the Italian name under it, [sub] a dim second line, [badge] a small tag on the picture ("STILE",
     *  "OUTFIT"). Without a thumbnail file the tile shows [icon], a drawn [pattern], or the caption's initials;
     *  [own] shows the current preset's portrait ("Del modello"). */
    private class Tile(val thumb: String?, val caption: String, val sub: String? = null, val badge: String? = null,
                       val icon: String? = null, val pattern: Int = -1, val own: Boolean = false, val value: Int = 0)

    private fun capLines(text: String, maxW: Float): List<String> {
        val key = text + "|" + (maxW / 4).toInt()
        capCache[key]?.let { return it }
        val words = text.split(' ')
        val lines = ArrayList<String>(2)
        var cur = ""
        for (word in words) {
            val next = if (cur.isEmpty()) word else "$cur $word"
            if (cur.isNotEmpty() && ink.width(next, 10.5f) > maxW) { lines.add(cur); cur = word; if (lines.size == 2) break } else cur = next
        }
        if (lines.size < 2 && cur.isNotEmpty()) lines.add(cur)
        // whatever did not fit (or a single word too wide for the tile) ends in an ellipsis
        val truncated = lines.joinToString(" ").length < text.length
        for (i in lines.indices) {
            var line = lines[i]
            if (ink.width(line, 10.5f) > maxW || (truncated && i == lines.lastIndex)) {
                while (line.length > 1 && ink.width("$line…", 10.5f) > maxW) line = line.dropLast(1)
                lines[i] = "$line…"
            }
        }
        capCache[key] = lines
        return lines
    }

    private val fallbackTones = intArrayOf(
        Color.rgb(38, 52, 66), Color.rgb(52, 44, 62), Color.rgb(34, 58, 54), Color.rgb(62, 48, 38),
        Color.rgb(44, 40, 58), Color.rgb(58, 38, 44), Color.rgb(36, 56, 44), Color.rgb(50, 54, 40))

    /** a grid of picture tiles; [picAspect] is picture height/width, [sel] the chosen index, [tint] colours the
     *  drawn pattern fallback. Returns the y under the grid. */
    private fun tileGrid(c: Canvas, x: Float, y0: Float, w: Float, tiles: List<Tile>, cols: Int, picAspect: Float,
                         sel: Int, tint: Int = 0, pick: (Int) -> Unit): Float {
        val gap = 8 * dp; val capH = 32 * dp
        val tw = (w - gap * (cols - 1)) / cols; val th = tw * picAspect + capH
        for ((i, tile) in tiles.withIndex()) {
            val tx = x + (i % cols) * (tw + gap); val ty = y0 + (i / cols) * (th + gap)
            if (ty + th < panelTop || ty > panelBottom) continue // scrolled out of the panel: no draw, no decode, no tap
            tileR.set(tx, ty, tx + tw, ty + th)
            drawTile(c, tile, i == sel, capH, tint)
            if (gui.tapped(tileR) && i != sel) {
                // The pick applies IMMEDIATELY (build 169: deferring it to the
                // animation's arrival made taps feel lost — a tab switch, a
                // confirm, or a slow model load swallowed the outfit change).
                // The flight/burst is now purely the celebration on top.
                flyBmp = when { tile.own -> thumb(look().preset); tile.thumb != null -> thumb(tile.thumb); else -> null }
                flyCaption = tile.caption
                flyFrom.set(tileR.left, tileR.top, tileR.right, tileR.bottom - capH)
                flyStart = System.nanoTime()
                pendingPick = { }   // flight in progress; pick already applied
                pick(i)
            }
        }
        val rows = (tiles.size + cols - 1) / cols
        return y0 + rows * (th + gap)
    }

    private fun drawTile(c: Canvas, tile: Tile, on: Boolean, capH: Float, tint: Int) {
        val r = tileR; val rad = 12 * dp
        imgR.set(r.left, r.top, r.right, r.bottom - capH)
        val bmp = when {
            tile.own -> thumb(look().preset)
            tile.thumb != null -> thumb(tile.thumb)
            else -> null
        }
        val sv = c.save()
        ink.path.reset(); ink.path.addRoundRect(r, rad, rad, Path.Direction.CW); c.clipPath(ink.path)
        ink.fill.style = Paint.Style.FILL
        when {
            bmp != null -> {
                // centre-crop the picture into the tile
                val scale = max(imgR.width() / bmp.width, imgR.height() / bmp.height)
                val sw = imgR.width() / scale; val sh = imgR.height() / scale
                srcR.set(((bmp.width - sw) / 2).toInt(), ((bmp.height - sh) / 2).toInt(),
                    ((bmp.width + sw) / 2).toInt(), ((bmp.height + sh) / 2).toInt())
                c.drawBitmap(bmp, srcR, imgR, ink.bmp)
            }
            tile.pattern >= 0 -> drawPattern(c, tile.pattern, tint)
            tile.icon != null || tile.own -> {
                ink.fill.color = Color.argb(46, 255, 255, 255); c.drawRect(imgR, ink.fill)
                ink.icon(tile.icon ?: "person", imgR.centerX(), imgR.centerY(), Theme.TEXT_DIM, 1.7f)
            }
            else -> {
                ink.fill.color = fallbackTones[abs(tile.caption.hashCode()) % fallbackTones.size]; c.drawRect(imgR, ink.fill)
                val initials = tile.caption.split(' ').filter { it.isNotEmpty() }.take(2)
                    .joinToString("") { it.first().uppercaseChar().toString() }
                ink.label(initials, imgR.centerX(), imgR.centerY() + 8 * dp, 22f, Color.argb(190, 255, 199, 44), Paint.Align.CENTER, Theme.black)
            }
        }
        // the name bar under the picture
        ink.fill.color = Color.argb(238, 10, 14, 22); c.drawRect(r.left, r.bottom - capH, r.right, r.bottom, ink.fill)
        if (on) { ink.fill.color = Color.argb(46, 255, 199, 44); c.drawRect(r.left, r.bottom - capH, r.right, r.bottom, ink.fill) }
        val lines = capLines(tile.caption, r.width() - 16 * dp)
        val capX = r.left + 8 * dp; val capY = r.bottom - capH
        ink.label(lines[0], capX, capY + 15 * dp, 10.5f, if (on) Theme.YELLOW else Theme.TEXT)
        if (lines.size > 1) ink.label(lines[1], capX, capY + 28 * dp, 10.5f, if (on) Theme.YELLOW else Theme.TEXT)
        else if (tile.sub != null) ink.label(tile.sub, capX, capY + 28 * dp, 9.5f, Theme.TEXT_DIM, face = Theme.condensed)
        // a finger held on the tile lights it up
        if (gui.pressed && r.contains(gui.downX, gui.downY) && r.contains(gui.curX, gui.curY)) {
            ink.fill.color = Color.argb(44, 255, 255, 255); c.drawRect(r, ink.fill)
        }
        c.restoreToCount(sv)
        if (tile.badge != null) {
            val bw = ink.width(tile.badge, 7.5f, spacing = 0.14f) + 12 * dp
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(205, 10, 14, 22)
            c.drawRoundRect(r.left + 6 * dp, r.top + 6 * dp, r.left + 6 * dp + bw, r.top + 21 * dp, 7 * dp, 7 * dp, ink.fill)
            ink.label(tile.badge, r.left + 6 * dp + bw / 2, r.top + 17 * dp, 7.5f, Theme.YELLOW, Paint.Align.CENTER, spacing = 0.14f)
        }
        if (on) {
            ink.stroke.color = Theme.YELLOW; ink.stroke.strokeWidth = 3 * dp
            c.drawRoundRect(r.left + 1.5f * dp, r.top + 1.5f * dp, r.right - 1.5f * dp, r.bottom - 1.5f * dp, rad, rad, ink.stroke)
            // the check badge: worn now
            val cx = r.right - 15 * dp; val cy = r.top + 15 * dp
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.YELLOW; c.drawCircle(cx, cy, 10 * dp, ink.fill)
            ink.stroke.color = Theme.INK; ink.stroke.strokeWidth = 2.4f * dp
            ink.path.reset(); ink.path.moveTo(cx - 4.5f * dp, cy + 0.5f * dp); ink.path.lineTo(cx - 1.2f * dp, cy + 3.8f * dp); ink.path.lineTo(cx + 5 * dp, cy - 3.5f * dp)
            c.drawPath(ink.path, ink.stroke)
        } else {
            ink.stroke.color = Theme.EDGE; ink.stroke.strokeWidth = 1f * dp; c.drawRoundRect(r, rad, rad, ink.stroke)
        }
    }

    /** the pattern fallback, drawn in the cloth colour the player picked: righe, quadri, pois */
    private fun drawPattern(c: Canvas, pattern: Int, tint: Int) {
        val base = if (tint != 0) tint or 0xFF000000.toInt() else Color.rgb(59, 91, 146)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = base; c.drawRect(imgR, ink.fill)
        if (pattern == 0) return
        val lum = (Color.red(base) * 299 + Color.green(base) * 587 + Color.blue(base) * 114) / 1000
        ink.fill.color = if (lum > 150) Color.argb(150, 12, 16, 24) else Color.argb(185, 255, 255, 255)
        when (pattern) {
            1 -> { var yy = imgR.top + 6 * dp; while (yy < imgR.bottom) { c.drawRect(imgR.left, yy, imgR.right, yy + 4 * dp, ink.fill); yy += 11 * dp } }
            2 -> {
                var xx = imgR.left + 7 * dp; while (xx < imgR.right) { c.drawRect(xx, imgR.top, xx + 3 * dp, imgR.bottom, ink.fill); xx += 13 * dp }
                var yy = imgR.top + 7 * dp; while (yy < imgR.bottom) { c.drawRect(imgR.left, yy, imgR.right, yy + 3 * dp, ink.fill); yy += 13 * dp }
            }
            else -> {
                var row = 0; var yy = imgR.top + 8 * dp
                while (yy < imgR.bottom) {
                    var xx = imgR.left + (if (row % 2 == 0) 8 * dp else 15 * dp)
                    while (xx < imgR.right) { c.drawCircle(xx, yy, 3 * dp, ink.fill); xx += 14 * dp }
                    yy += 12 * dp; row++
                }
            }
        }
    }

    // the tile lists are built once: the catalogues never change while the page lives
    private fun presetTile(id: String, name: String, metahuman: Boolean) =
        Tile(id, name.replaceFirstChar { it.uppercaseChar() }, if (metahuman) "MetaHuman" else "Classico")
    private val presetTiles by lazy { Presets.all.map { presetTile(it.id, it.name, it.metahuman) } }
    private val faceTiles by lazy { Presets.faces.map { presetTile(it.id, it.name, true) } }
    private fun partTiles(prefix: String, catalogue: List<HairPart>): List<Tile> =
        listOf(Tile(null, "Del modello", own = true), Tile("none", "Nessuno", icon = "close")) + catalogue.map { part ->
            val bits = part.label.split(" · ")
            Tile(prefix + part.tex.removeSuffix(".png"), bits[0], bits.getOrNull(1))
        }
    private val hairTiles by lazy { partTiles("hair_", HairCatalogue.hair) }
    private val beardTiles by lazy { partTiles("beard_", HairCatalogue.beard) }
    private val mustacheTiles by lazy { partTiles("mustache_", HairCatalogue.mustache) }
    /** one clothing slot: the real garments first (outfits tagged), then the simple recolourable styles */
    // tile value: garment index+1 (hidden garments keep their index, just no tile), or -(style+1)
    // piece by piece: an outfit garment shows in both grids, but each grid's tile
    // is only that slot's piece (jacket in MAGLIA, shorts in PANTALONI), mixable freely
    private fun slotTiles(garments: List<com.blazebaal.venice.core.Garment>, styles: List<String>, stylePrefix: String, piece: String = ""): List<Tile> =
        garments.mapIndexedNotNull { i, g ->
            if (g.hidden) null
            else Tile(g.id, g.label.removeSuffix(" · Fab") + if (g.slot == "outfit") piece else "", value = i + 1)
        } + styles.mapIndexed { i, label -> Tile(stylePrefix + i, label, badge = "STILE", value = -(i + 1)) }
    private val topTiles by lazy { slotTiles(Wardrobe.top, ClothStyles.top, "style_top_", " · giacca") }
    private val bottomTiles by lazy { slotTiles(Wardrobe.bottom, ClothStyles.bottom, "style_bottom_", " · pantaloni") }
    private val shoeTiles by lazy { slotTiles(Wardrobe.shoes, ClothStyles.shoes, "style_shoes_") }
    private val patternTiles by lazy { ClothStyles.pattern.mapIndexed { i, label -> Tile("pattern_$i", label, pattern = i) } }

    // ---------------------------------------------------------------- MODELLO: the ready-made people
    private fun models(c: Canvas, x: Float, y0: Float, w: Float): Float {
        var y = head(x, y0, "SCEGLI UN VOLTO")
        val sel = Presets.all.indexOfFirst { it.id == look().preset }
        y = tileGrid(c, x, y, w, presetTiles, 3, 1.25f, sel) { i ->
            val id = Presets.all[i].id; if (id != look().preset) set(Look.fresh(id))
        }
        return y + 10 * dp
    }

    // ---------------------------------------------------------------- VOLTO: two faces and how much of each
    private fun faces(c: Canvas, x: Float, y0: Float, w: Float): Float {
        val l = look()
        var y = head(x, y0, "PRIMO VOLTO")
        y = tileGrid(c, x, y, w, faceTiles, 3, 1.25f, Presets.faces.indexOfFirst { it.id == l.faceA.ifEmpty { l.preset } }) {
            set(look().copy(faceA = Presets.faces[it].id))
        }
        y = head(x, y, "SECONDO VOLTO")
        y = tileGrid(c, x, y, w, faceTiles, 3, 1.25f, Presets.faces.indexOfFirst { it.id == l.faceB.ifEmpty { l.faceA.ifEmpty { l.preset } } }) {
            set(look().copy(faceB = Presets.faces[it].id))
        }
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
    private fun hairTab(c: Canvas, x: Float, y0: Float, w: Float): Float {
        var y = y0
        if (look().p.canHairStyle) {
            y = head(x, y, "TAGLIO")
            // Look indices -1 (del modello), 0 (nessuno), 1.. (catalogue) are tile indices 0, 1, 2..
            y = tileGrid(c, x, y, w, hairTiles, 3, 1f, look().hairStyle + 1) { set(look().copy(hairStyle = it - 1)) }
        }
        y = head(x, y, "COLORE DEI CAPELLI")
        y = swatchRow(c, x, y, w, LookPalette.hair, look().hair) { set(look().copy(hair = it)) }
        return y + 10 * dp
    }

    private fun beardTab(c: Canvas, x: Float, y0: Float, w: Float): Float {
        var y = head(x, y0, "BARBA")
        y = tileGrid(c, x, y, w, beardTiles, 3, 1f, look().beardStyle + 1) { set(look().copy(beardStyle = it - 1)) }
        y = head(x, y, "BAFFI")
        y = tileGrid(c, x, y, w, mustacheTiles, 3, 1f, look().mustacheStyle + 1) { set(look().copy(mustacheStyle = it - 1)) }
        y = head(x, y, "COLORE DI BARBA E BAFFI")
        y = swatchRow(c, x, y, w, LookPalette.hair, look().beardColour) { set(look().copy(beardColour = it)) }
        y = note(x, y, "Senza scelta seguono il colore dei capelli")
        return y + 10 * dp
    }

    // ---------------------------------------------------------------- VESTITI (MetaHumans)
    /** a clothing slot grid: tapping a garment wears it, tapping a STILE tile goes back to the simple style */
    private fun slotGrid(c: Canvas, x: Float, y: Float, w: Float, tiles: List<Tile>,
                         garment: Int, style: Int, wear: (garment: Int, style: Int) -> Unit): Float {
        val sel = tiles.indexOfFirst { it.value == if (garment > 0) garment else -(style + 1) }
        return tileGrid(c, x, y, w, tiles, 3, 1f, sel) { i ->
            val v = tiles[i].value
            if (v > 0) wear(v, style) else wear(0, -v - 1)
        }
    }

    private fun clothes(c: Canvas, x: Float, y0: Float, w: Float): Float {
        val l = look()
        if (!l.p.canClothes) {
            var y = head(x, y0, "VESTITI")
            y = note(x, y, "I vestiti si cambiano sui modelli MetaHuman.")
            y = note(x, y, "Scegline uno in MODELLO, poi torna qui:")
            y = note(x, y, "maglie, pantaloni, scarpe e colori sono tuoi.")
            return y + 10 * dp
        }
        var y = head(x, y0, "MAGLIA")
        y = slotGrid(c, x, y, w, topTiles, l.topGarment, l.topStyle) { g, s -> set(look().copy(topGarment = g, topStyle = s)) }
        y = note(x, y, "Il colore qui sotto tinge anche i capi Fab")
        // pattern (quadri/righe/pois) is a procedural-style thing: showing it
        // while a Fab garment is worn made squares appear "on the outfit"
        // when switching back, and tapping it changed nothing visible
        if (l.topGarment == 0) {
            y = head(x, y, "FANTASIA MAGLIA")
            y = tileGrid(c, x, y, w, patternTiles, 4, 0.72f, l.topPattern,
                tint = if (l.top >= 0) LookPalette.cloth[l.top] else 0) { set(look().copy(topPattern = it)) }
        }
        y = head(x, y, "COLORE MAGLIA")
        y = swatchRow(c, x, y, w, LookPalette.cloth, l.top) { set(look().copy(top = it)) }
        y = head(x, y, "PANTALONI")
        y = slotGrid(c, x, y, w, bottomTiles, l.bottomGarment, l.bottomStyle) { g, s -> set(look().copy(bottomGarment = g, bottomStyle = s)) }
        if (l.bottomGarment == 0) {
            y = head(x, y, "FANTASIA PANTALONI")
            y = tileGrid(c, x, y, w, patternTiles, 4, 0.72f, l.bottomPattern,
                tint = if (l.bottom >= 0) LookPalette.cloth[l.bottom] else 0) { set(look().copy(bottomPattern = it)) }
        }
        y = head(x, y, "COLORE PANTALONI")
        y = swatchRow(c, x, y, w, LookPalette.cloth, l.bottom) { set(look().copy(bottom = it)) }
        y = head(x, y, "SCARPE")
        y = slotGrid(c, x, y, w, shoeTiles, l.shoeGarment, l.shoeStyle) { g, s -> set(look().copy(shoeGarment = g, shoeStyle = s)) }
        y = head(x, y, "COLORE SCARPE")
        y = swatchRow(c, x, y, w, LookPalette.cloth, l.shoeColour) { set(look().copy(shoeColour = it)) }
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
