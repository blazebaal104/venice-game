// The loading screen (core/StartLoad): a layer of its own above the HUD and the pages, drawn by the page's own thread, so it goes on moving while the game's is busy
// putting a city on the GPU. While it is up every touch ends here: nothing under it can be tapped a second time. Only a question from a colleague (KnockView) comes above.
package com.blazebaal.venice.ui

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.StartLoad
import com.blazebaal.venice.core.WordFit
import kotlin.math.*

class LoadingView(ctx: Context) : View(ctx) {
    private val load get() = StartLoad.it
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val text = Paint(Paint.ANTI_ALIAS_FLAG); private val pic = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val r = RectF(); private val clip = Path()
    private val no = RectF(); private val again = RectF(); private var held = 0; private var shown = 0f; private var last = 0L; private var turn = -1; private var since = 0L; private var spin = 0f
    private var picOf = ""; private var bitmap: Bitmap? = null
    private val look = object : Runnable { override fun run() { frame(); if (load.phase != StartLoad.Phase.IDLE || shown > 0f) postOnAnimation(this) else postDelayed(this, 60) } }
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES; elevation = 900f; outlineProvider = null }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); post(look) }
    override fun onDetachedFromWindow() { removeCallbacks(look); super.onDetachedFromWindow() }

    private fun frame() {
        val t = System.nanoTime(); val dt = if (last == 0L) 0.016f else ((t - last) / 1e9f).coerceIn(0f, 0.1f); last = t; val l = load
        if (l.turn != turn) { turn = l.turn; since = 0L; held = 0 }
        // what is over in a moment needs no screen of its own; once it is up it stays long enough to be read as one
        val want = l.busy && (l.fromBlack || l.age() > WAIT || shown > 0f) || l.phase == StartLoad.Phase.OPENING && since != 0L && (t - since) / 1e9f < LEAST
        val was = shown; shown = (shown + (if (want) dt / IN else -dt / OUT)).coerceIn(0f, 1f); if (was == 0f && shown > 0f) { since = t; announceForAccessibility("${l.title}. Caricamento") }
        up = shown >= 1f; spin += dt; if (shown > 0f || was > 0f) invalidate(); if (shown == 0f && l.phase == StartLoad.Phase.IDLE && bitmap != null) { bitmap = null; picOf = "" }
    }

    private fun words(c: Canvas, t: String, x: Float, top: Float, w: Float, h: Float, most: Float, least: Float, col: Int, face: Typeface): Float {
        if (t.isEmpty()) return 0f; text.typeface = face; text.color = col; text.textAlign = Paint.Align.LEFT
        val f = WordFit.fit(t, w, h, most, least) { s, z -> text.textSize = z; text.measureText(s) }; text.textSize = f.size; var y = top + f.size * 0.86f; for (q in f.lines) { c.drawText(q, x, y, text); y += f.size * WordFit.LEAD }; return f.lines.size * f.size * WordFit.LEAD }
    override fun onDraw(c: Canvas) {
        if (shown <= 0f || width == 0) return; val l = load; val a = shown * shown * (3f - 2f * shown); val wide = width.toFloat(); val high = height.toFloat(); val s = min(high / 390f, wide / 700f)
        var left = 28 * s; var right = wide - 28 * s; val i = rootWindowInsets; if (i != null && android.os.Build.VERSION.SDK_INT >= 28) i.displayCutout?.let { left = max(left, it.safeInsetLeft + 14 * s); right = min(right, wide - it.safeInsetRight - 14 * s) }
        val sv = if (a < 1f) c.saveLayerAlpha(0f, 0f, wide, high, (255 * a).toInt()) else c.save()
        val st = JobsPage.styles[l.key]; val lo = st?.lo ?: Color.rgb(10, 22, 40); val hi = st?.mid ?: Color.rgb(24, 78, 130); val accent = st?.accent ?: Color.rgb(120, 200, 255)
        fun mix(q: Int, k: Float) = Color.rgb((Color.red(q) * k).toInt(), (Color.green(q) * k).toInt(), (Color.blue(q) * k).toInt())
        p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, 0f, wide, high, mix(hi, 0.42f), mix(lo, 0.28f), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, wide, high, p); p.shader = null
        // ---- the picture
        if (picOf != l.key) { picOf = l.key; bitmap = if (l.key.isEmpty() || l.key == "-") null else try { context.assets.open("jobs/cards/${l.key}.webp").use { BitmapFactory.decodeStream(it) } } catch (e: Exception) { null } }
        val b = bitmap; val pw = (right - left) * 0.42f; val ph = high - 120 * s; r.set(left, 60 * s, left + pw, 60 * s + ph); var x = left
        if (b != null) {
            p.shader = LinearGradient(r.left, r.top, r.right, r.bottom, hi, lo, Shader.TileMode.CLAMP); c.drawRoundRect(r, 24 * s, 24 * s, p); p.shader = null
            val sc = c.save(); clip.reset(); clip.addRoundRect(r, 24 * s, 24 * s, Path.Direction.CW); c.clipPath(clip); val k = min(r.width() / b.width, r.height() / b.height) * 1.04f; val bw = b.width * k; val bh = b.height * k; val sway = sin(spin * 0.9f) * 3 * s
            c.drawBitmap(b, null, RectF(r.centerX() - bw / 2f, r.centerY() - bh / 2f + sway, r.centerX() + bw / 2f, r.centerY() + bh / 2f + sway), pic); c.restoreToCount(sc)
            p.style = Paint.Style.STROKE; p.strokeWidth = 2 * s; p.color = Color.argb(120, 255, 255, 255); c.drawRoundRect(r, 24 * s, 24 * s, p); p.style = Paint.Style.FILL; x = r.right + 32 * s
        }
        // ---- the words
        val w = right - x; val fail = l.phase == StartLoad.Phase.FAILED || stuck()
        words(c, l.title.uppercase(), x, 74 * s, w, 76 * s, 34 * s, 18 * s, Color.WHITE, Theme.black)
        words(c, if (fail) "Il caricamento si è fermato" else l.says(), x, 158 * s, w, 22 * s, 16 * s, 11 * s, if (fail) Color.rgb(255, 170, 120) else accent, Theme.condensedBold)
        val v = l.bar(); val bh = 12 * s; val by = 188 * s; r.set(x, by, right, by + bh); p.color = Color.argb(70, 255, 255, 255); c.drawRoundRect(r, bh / 2, bh / 2, p)
        val bx = x + max(bh, (w) * v); r.set(x, by, bx, by + bh); p.color = if (fail) Color.rgb(200, 110, 70) else accent; c.drawRoundRect(r, bh / 2, bh / 2, p)
        if (!fail) { val sc = c.save(); clip.reset(); clip.addRoundRect(r, bh / 2, bh / 2, Path.Direction.CW); c.clipPath(clip); val gx = x + ((spin * 0.55f) % 1f) * (w + 90 * s) - 90 * s
            p.shader = LinearGradient(gx, 0f, gx + 90 * s, 0f, intArrayOf(0x00FFFFFF, 0x90FFFFFF.toInt(), 0x00FFFFFF), null, Shader.TileMode.CLAMP); c.drawRect(r, p); p.shader = null; c.restoreToCount(sc) }
        val tip = if (fail) "Puoi riprovare o tornare dov'eri. Abbiamo preso nota del problema." else l.tip
        words(c, tip, x, 220 * s, w, 60 * s, 14.5f * s, 10 * s, Color.argb(225, 255, 255, 255), Theme.condensedBold)
        no.setEmpty(); again.setEmpty(); val ky = high - 78 * s; val kh = 50 * s
        if (l.cancellable && l.busy) { no.set(x, ky, x + min(150 * s, w * 0.46f), ky + kh); key(c, no, "ANNULLA", if (held == 1) Color.rgb(70, 78, 92) else Color.argb(200, 86, 96, 112), Color.WHITE, s) }
        if (l.phase == StartLoad.Phase.FAILED) { val x0 = if (no.isEmpty) x else no.right + 14 * s; again.set(x0, ky, x0 + min(170 * s, w * 0.5f), ky + kh); key(c, again, "RIPROVA", if (held == 2) Color.rgb(200, 200, 200) else Color.WHITE, Color.rgb(20, 26, 36), s) }
        c.restoreToCount(sv)
    }
    /** the game's thread has not come by for long: say so, whatever it is doing */
    private fun stuck(): Boolean = load.busy && load.quiet() > 15f
    private fun key(c: Canvas, q: RectF, t: String, col: Int, ink: Int, s: Float) { p.color = col; c.drawRoundRect(q, 16 * s, 16 * s, p); text.typeface = Theme.black; text.color = ink; text.textAlign = Paint.Align.CENTER; text.textSize = 17 * s; val m = text.measureText(t); if (m > q.width() - 18 * s) text.textSize *= (q.width() - 18 * s) / m; c.drawText(t, q.centerX(), q.centerY() + text.textSize * 0.36f, text) }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val i = ev.actionIndex; val x = ev.getX(i); val y = ev.getY(i)
        // from the first moment, before the screen is seen: the tap that began it is over, another one means nothing
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) { if (!load.busy && shown < 0.5f) return false; held = if (shown < 0.6f) 0 else if (no.contains(x, y)) 1 else if (again.contains(x, y)) 2 else 0; return true }
        if (ev.actionMasked == MotionEvent.ACTION_UP) { val h = held; held = 0; if (h == 1 && no.contains(x, y)) { Audio.ui(); load.askCancel() } else if (h == 2 && again.contains(x, y)) { Audio.ui(); load.askRetry() } }
        if (ev.actionMasked == MotionEvent.ACTION_CANCEL) held = 0
        return true
    }
    /** Android's back button while it is up. True: taken */
    fun back(): Boolean { if (!load.busy) return false; load.askCancel(); return true }
    companion object {
        /** the whole picture is covered */ @Volatile var up = false; private set
        const val WAIT = 0.28f; const val IN = 0.14f; const val OUT = 0.35f; const val LEAST = 0.7f
    }
}
