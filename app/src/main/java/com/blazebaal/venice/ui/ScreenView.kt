// Full-screen pages over the game: title screen, pause menu, settings, credits and the full-screen map.
// Transparent and touch-through while playing (Screen.NONE).
package com.blazebaal.venice.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import com.blazebaal.venice.core.Boat
import com.blazebaal.venice.jobs.Jobs
import com.blazebaal.venice.core.Places
import com.blazebaal.venice.live.Weather
import java.util.Calendar
import kotlin.math.*

/** What the pages need from the game (implemented by MainActivity). */
interface GameActions {
    fun prebuildCity()
    fun clearCache()
    fun cachedTiles(): Int
    fun totalTiles(): Int
    fun quit()
    fun phoneTest()
    /** ask for an address, find it and make the nearest berth the start point */
    fun askAddress()
    /** a one-line text box in a dialog; done() runs on the UI thread with what was typed */
    fun askText(title: String, message: String, hint: String, initial: String, done: (String) -> Unit)
    /** the system share sheet (WhatsApp, messages...) with this text */
    fun share(text: String)
}

class ScreenView(ctx: Context, private val actions: GameActions) : View(ctx) {
    private val ink = Ink(ctx)
    private val gui = Gui(ink)
    private val dp = ink.baseDp
    private lateinit var c: Canvas
    private var t0 = System.nanoTime()
    private var settingsReturn = Screen.MENU
    private var creditsReturn = Screen.MENU
    private var mapReturn = Screen.NONE
    private var tab = 0
    private var scrollY = 0f; private var contentH = 0f
    private var teleportOpen = false
    private var jobOpen = -1
    private var lastScreen = Screen.MENU
    private var tickScreen = Screen.MENU
    private val charPage by lazy { CharacterPage(context, ink, gui) }

    // map state
    private var mapCx = 0f; private var mapCy = 0f; private var mapScale = 0.4f    // screen px per metre
    private var selX = Float.NaN; private var selY = Float.NaN; private var selName = ""
    private var lastPx = 0f; private var lastPy = 0f; private var scaling = false
    private val scaleDet = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean { scaling = true; return true }
        override fun onScale(d: ScaleGestureDetector): Boolean { zoomAt(d.scaleFactor, d.focusX, d.focusY); return true }
    })

    init {
        gui.onFeedback = { if (Settings.vibration) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); com.blazebaal.venice.audio.Audio.ui() }
        // 60 fps while a page scrolls, glides or a finger is down (the GL view is frozen
        // meanwhile, so this is the only work), 30 otherwise. A static settings page used
        // to redraw its whole text layout at 60 fps forever: 4 fps there is plenty for the
        // progress/status lines, and touch invalidates immediately anyway.
        val tick = object : Runnable { override fun run() {
            // (also once when a page was closed from elsewhere, so it doesn't stay painted over the game)
            if (Controls.screen != Screen.NONE || tickScreen != Screen.NONE) invalidate()
            tickScreen = Controls.screen
            postDelayed(this, when {
                gui.gliding || gui.pressed -> 16L
                Controls.screen == Screen.SETTINGS -> 250L
                else -> 33L
            })
        } }
        post(tick)
    }

    // ---------------------------------------------------------------- navigation
    fun open(s: Screen) {
        val from = Controls.screen
        when (s) {
            Screen.SETTINGS -> { settingsReturn = if (from == Screen.SETTINGS) settingsReturn else from; scrollY = 0f }
            Screen.CREDITS -> creditsReturn = if (from == Screen.CREDITS) creditsReturn else from
            Screen.ONLINE -> onlineReturn = if (from == Screen.ONLINE) onlineReturn else from
            Screen.MAP -> { mapReturn = if (from == Screen.MAP) mapReturn else from; centreMapOnBoat(); selX = Float.NaN }
            Screen.CHARACTER -> if (from != Screen.CHARACTER) charPage.begin()
            else -> {}
        }
        if (s != Screen.MAP) MapLayer.dropRegion()
        if (s == Screen.MENU) Controls.menuContext = true
        if (s == Screen.NONE) Controls.menuContext = false
        if (s != Screen.MENU && s != Screen.JOBS) Controls.menuBoatRect = IntArray(4)
        teleportOpen = false
        gui.consumeScroll()
        Controls.screen = s
        invalidate()
    }

    /** Android back button. Returns false when the app should close. */
    fun back(): Boolean {
        when (Controls.screen) {
            Screen.MENU -> return false
            Screen.NONE -> open(Screen.PAUSE)
            Screen.PAUSE -> if (teleportOpen) teleportOpen = false else open(Screen.NONE)
            Screen.SETTINGS -> { Settings.save(context); open(settingsReturn) }
            Screen.CREDITS -> open(creditsReturn)
            Screen.MAP -> { pickingSpawn = false; open(mapReturn) }
            Screen.ONLINE -> open(onlineReturn)
            Screen.CHARACTER -> { charPage.cancel(); open(Screen.MENU) }
            Screen.JOBS -> if (jobOpen >= 0) jobOpen = -1 else open(Screen.NONE)
        }
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!GameState.booted) return true
        if (Controls.screen == Screen.NONE) return false
        if (Controls.screen == Screen.MAP) {
            scaleDet.onTouchEvent(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastPx = e.x; lastPy = e.y; scaling = false }
                MotionEvent.ACTION_MOVE -> if (!scaling && e.pointerCount == 1) {
                    mapCx -= (e.x - lastPx) / mapScale; mapCy += (e.y - lastPy) / mapScale
                    lastPx = e.x; lastPy = e.y
                }
                MotionEvent.ACTION_POINTER_UP -> { scaling = true }
            }
        }
        if ((Controls.screen == Screen.MENU || (Controls.screen == Screen.JOBS && Controls.menuTaxi)) && menuTouch(e)) { invalidate(); return true }
        if (Controls.screen == Screen.CHARACTER && charPage.touch(e)) { invalidate(); return true }
        gui.touch(e)
        invalidate()
        return true
    }

    // ---------------------------------------------------------------- drawing
    private val loadingScreen by lazy { LoadingScreen(dp, context) }
    private var loadLastNs = 0L; private var loadFade = 0f; private var loadShown = 0f; private var loadPhase = 0

    override fun onDraw(canvas: Canvas) {
        if (!GameState.booted) {
            // the animated loading screen over everything; the menu fades in underneath once Venice is ready
            val now = System.nanoTime(); val dt = if (loadLastNs == 0L) 0.016f else ((now - loadLastNs) / 1e9f).coerceIn(0f, 0.1f); loadLastNs = now
            loadShown += dt
            c = canvas; ink.c = canvas
            val glReady = GameState.bootProgress >= 1f
            if (!glReady && loadPhase > 0) { loadPhase = 0; loadFade = 0f; loadShown = 0f }      // GL context rebuilt after a resume: show it again
            val tiles = if (glReady) (GameState.tilesLoaded.toFloat() / max(1, min(4, GameState.tilesWanted))).coerceIn(0f, 1f) else 0f
            val p = 0.85f * GameState.bootProgress + 0.15f * tiles
            // the transition, in three clean steps - nothing of the menu shows until the loading screen is gone:
            //  1. the loading picture fades to black (0.7 s)
            //  2. black, until the 3D title screen behind has drawn a good number of frames (and at least 0.35 s)
            //  3. the menu comes up out of the black (0.8 s)
            val stage = if (glReady) (if (GameState.loading) "Costruisco i quartieri intorno a te" else "Venezia è pronta") else GameState.bootStage
            ink.fill.style = Paint.Style.FILL
            fun ease(x: Float): Float { val t = x.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }
            when {
                loadPhase == 0 -> {
                    if (glReady && !GameState.loading && loadShown > 2.2f) { loadPhase = 1; loadFade = 0f }
                    loadingScreen.draw(canvas, W, H, dt, p, stage, 1f, GameState.bootError)
                }
                loadPhase == 1 -> {
                    loadFade += dt
                    ink.fill.color = Color.BLACK; c.drawRect(0f, 0f, W, H, ink.fill)
                    loadingScreen.draw(canvas, W, H, dt, p, stage, 1f - ease(loadFade / 0.7f), GameState.bootError)
                    if (loadFade >= 0.7f) { loadPhase = 2; loadFade = 0f; GameState.menuFrames = 0 }
                }
                loadPhase == 2 -> {
                    loadFade += dt
                    ink.fill.color = Color.BLACK; c.drawRect(0f, 0f, W, H, ink.fill)
                    if (loadFade >= 0.35f && GameState.menuFrames >= 12) { loadPhase = 3; loadFade = 0f }
                    if (loadFade > 4f) { loadPhase = 3; loadFade = 0f }            // never stuck on black
                }
                else -> {
                    loadFade += dt
                    drawMenu(); gui.endFrame()
                    ink.fill.color = Color.argb(((1f - ease(loadFade / 0.8f)) * 255).toInt(), 0, 0, 0)
                    c.drawRect(0f, 0f, W, H, ink.fill)
                    if (loadFade >= 0.8f) GameState.booted = true
                }
            }
            postInvalidateOnAnimation()
            return
        }
        val sc = Controls.screen
        if (sc != lastScreen) {
            // pages opened straight from the HUD (minimap tap, pause button) return to the game
            if (sc == Screen.MAP) { if (lastScreen == Screen.NONE) mapReturn = Screen.NONE; centreMapOnBoat(); selX = Float.NaN }
            if (sc == Screen.PAUSE) teleportOpen = false
            gui.consumeScroll(); lastScreen = sc
        }
        if (sc == Screen.NONE) return
        c = canvas; ink.c = canvas
        when (sc) {
            Screen.MENU -> drawMenu()
            Screen.PAUSE -> drawPause()
            Screen.SETTINGS -> drawSettings()
            Screen.CREDITS -> drawCredits()
            Screen.MAP -> drawMap()
            Screen.ONLINE -> drawOnline()
            Screen.JOBS -> drawJobs()
            Screen.CHARACTER -> charPage.draw(c, W, H) { saved ->
                if (!saved) { afterCharacter = null; open(Screen.MENU) }
                // a name too, the first time (it goes over your boat online); then on to what you were doing
                else if (!Settings.nameChosen) askName { post { if (Settings.nameChosen) finishCharacter() } }
                else finishCharacter()
            }
            else -> {}
        }
        gui.endFrame()
    }

    private val W get() = width.toFloat()
    private val H get() = height.toFloat()
    private val m get() = 20 * dp

    private fun dim(a: Int) { ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(a, 6, 9, 14); c.drawRect(0f, 0f, W, H, ink.fill) }

    private fun title(text: String, x: Float, y: Float, size: Float = 26f) {
        ink.stripes(RectF(x, y - size * dp * 0.78f, x + 8 * dp, y), 6f)
        ink.label(text, x + 16 * dp, y, size, Theme.TEXT, face = Theme.black, spacing = 0.02f)
    }

    // ================================================================ TITLE SCREEN
    // The 3D flyover of Venice and the turning boat are drawn by the GL renderer underneath; this page only draws
    // the panels, text and buttons, and leaves the boat's window transparent.
    private var boatDrag = false; private var boatLastX = 0f
    private val boatWin = RectF()
    private val cardPath = Path()

    private val version: String by lazy { try { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?" } catch (_: Exception) { "?" } }
    private val tips = arrayOf(
        "TRIM 40–60: la barca va più veloce. Sopra 85 comincia a saltare sull'acqua.",
        "Vaporetti e taxi hanno la precedenza: nei canali stretti rallenta.",
        "Sotto i 5 km/h in fondamenta non fai onde: i residenti ringraziano.",
        "Di notte ogni barca accende le sue luci: rosso a sinistra, verde a destra.",
        "A trim alto il motore alza una colonna d'acqua. Più sali, più la colonna cresce.",
        "Dalla pausa puoi teletrasportarti dove vuoi e riportare la barca in acqua.",
        "Fuori dai canali la laguna è mossa: più vento, più onde.",
    )
    private fun drawMenu() {
        // darkness behind the text on the left, a little at the bottom; the city stays clear on the right
        ink.fill.shader = LinearGradient(0f, 0f, W * 0.62f, 0f, intArrayOf(Color.argb(205, 5, 8, 13), Color.argb(120, 5, 8, 13), Color.argb(0, 5, 8, 13)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W * 0.62f, H, ink.fill)
        ink.fill.shader = LinearGradient(0f, H * 0.72f, 0f, H, Color.argb(0, 5, 8, 13), Color.argb(150, 5, 8, 13), Shader.TileMode.CLAMP)
        c.drawRect(0f, H * 0.72f, W, H, ink.fill); ink.fill.shader = null

        val colW = min(330 * dp, W * 0.36f)
        val cx0 = W - m - colW

        // ================= left: the name, the water outside right now, a hint
        val lx = m + 6 * dp
        val titleSize = min(84f, H / dp * 0.2f)
        var y = max(m + 18 * dp, H * 0.2f) + titleSize * dp * 0.72f
        // the line badge ("1") and the stripe: the pontoon sign
        ink.stripes(RectF(lx, y - titleSize * dp * 0.72f - 22 * dp, lx + 96 * dp, y - titleSize * dp * 0.72f - 12 * dp), 7f)
        ink.text.setShadowLayer(10 * dp, 0f, 3 * dp, Color.argb(190, 0, 0, 0))
        ink.label("GTACTV", lx - 3 * dp, y, titleSize, Theme.TEXT, face = Theme.black, spacing = -0.02f)
        ink.text.clearShadowLayer()
        y += 26 * dp
        ink.label("VENEZIA  ·  LAGUNA  ·  SCALA 1:1", lx, y, 11f, Theme.YELLOW, spacing = 0.24f)
        // loading bar (only while the city is coming in)
        val loaded = !GameState.loading
        if (!loaded) {
            val pct = (GameState.tilesLoaded.toFloat() / max(1, min(4, GameState.tilesWanted))).coerceIn(0f, 1f)
            val bw = min(300 * dp, W * 0.4f)
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(50, 255, 255, 255)
            c.drawRoundRect(RectF(lx, y + 14 * dp, lx + bw, y + 18 * dp), 2 * dp, 2 * dp, ink.fill)
            ink.fill.color = Theme.YELLOW
            c.drawRoundRect(RectF(lx, y + 14 * dp, lx + bw * pct, y + 18 * dp), 2 * dp, 2 * dp, ink.fill)
            ink.label("Carico Venezia ${(pct * 100f).roundToInt().coerceAtMost(99)}%", lx, y + 34 * dp, 10f, Theme.TEXT_DIM, face = Theme.condensed, spacing = 0.06f)
        }

        // the water right now, from the real weather: time, temperature, sky, wind, how the lagoon looks
        val panelW = min(400 * dp, cx0 - lx - 24 * dp)
        val panelH = 74 * dp
        val py = max(y + 56 * dp, H - m - panelH - 56 * dp)
        val panel = RectF(lx, py, lx + panelW, py + panelH)
        ink.glass(panel, 14 * dp, Theme.GLASS)
        val cal = Calendar.getInstance(java.util.TimeZone.getTimeZone("Europe/Rome"))
        val hhmm = "%02d:%02d".format(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
        ink.label("VENEZIA ADESSO", panel.left + 16 * dp, panel.top + 20 * dp, 9f, Theme.YELLOW, spacing = 0.22f)
        ink.label(hhmm, panel.left + 16 * dp, panel.bottom - 14 * dp, 34f, Theme.TEXT, face = Theme.black)
        val tx = panel.left + 16 * dp + ink.width(hhmm, 34f, Theme.black) + 22 * dp
        val wk = Weather.windKmh
        val sea = when { wk < 10f -> "LAGUNA CALMA"; wk < 22f -> "LAGUNA MOSSA"; else -> "LAGUNA AGITATA" }
        ink.weatherIcon(Weather.icon(), tx + 8 * dp, panel.top + 44 * dp, Theme.TEXT, 0.9f)
        ink.label("${Weather.temperature.roundToInt()}°  ${Weather.label().uppercase()}", tx + 26 * dp, panel.top + 48 * dp, 15f, Theme.TEXT, spacing = 0.04f)
        ink.label("VENTO ${wk.roundToInt()} KM/H ${compass(Weather.windDirDeg)}  ·  $sea" + (if (Weather.live) "" else "  ·  METEO NON AGGIORNATO"), tx, panel.bottom - 14 * dp, 9f, Theme.TEXT_DIM, face = Theme.condensed, spacing = 0.1f)

        // a hint, changing every few seconds
        val slot = 6500L; val now = System.currentTimeMillis()
        val ph = (now % slot).toFloat() / slot
        val al = (min(1f, min(ph * 6f, (1f - ph) * 6f)) * 255f).toInt().coerceIn(0, 255)
        val tip = tips[((now / slot) % tips.size).toInt()]
        ink.label("CONSIGLIO", lx, H - m - 16 * dp, 8.5f, Theme.YELLOW, spacing = 0.24f)
        var ts = 11.5f; while (ts > 8f && ink.width(tip, ts, Theme.condensed, 0.03f) > cx0 - lx - 24 * dp) ts -= 0.5f
        ink.label(tip, lx, H - m + 2 * dp, ts, Color.argb(al, 242, 244, 247), face = Theme.condensed, spacing = 0.03f)

        // ================= right: the boat on a display, then play
        val bh = min(54 * dp, (H - 2 * m) / 6.5f)
        val tileH = min(70 * dp, bh * 1.3f)
        val buttons = bh + 10 * dp + tileH
        val headH = 46 * dp
        val winTop = m + headH
        val winBottom = H - m - buttons - 14 * dp
        boatWin.set(cx0, winTop, cx0 + colW, winBottom)
        Controls.menuBoatRect = if (boatWin.height() > 60 * dp) intArrayOf(boatWin.left.toInt(), boatWin.top.toInt(), boatWin.right.toInt(), boatWin.bottom.toInt()) else IntArray(4)
        // header: the boat's name and the three numbers that matter in play
        ink.label("LA TUA BARCA", cx0, m + 12 * dp, 8.5f, Theme.YELLOW, spacing = 0.24f)
        ink.label("LAMPO 4.3", cx0 - 1 * dp, m + 38 * dp, 26f, Theme.TEXT, face = Theme.black, spacing = 0.01f)
        val spec = "YAMAHA F115  ·  140 KM/H"
        ink.label(spec, cx0 + colW, m + 38 * dp, 11f, Theme.TEXT_DIM, Paint.Align.RIGHT, Theme.condensedBold, spacing = 0.08f)
        if (boatWin.height() > 60 * dp) {
            ink.stroke.color = Color.argb(110, 255, 199, 44); ink.stroke.strokeWidth = 1.4f * dp
            val tk = 14 * dp; val wi = RectF(boatWin)
            for (q in arrayOf(floatArrayOf(wi.left, wi.top, 1f, 1f), floatArrayOf(wi.right, wi.top, -1f, 1f), floatArrayOf(wi.left, wi.bottom, 1f, -1f), floatArrayOf(wi.right, wi.bottom, -1f, -1f))) {
                c.drawLine(q[0], q[1], q[0] + q[2] * tk, q[1], ink.stroke); c.drawLine(q[0], q[1], q[0], q[1] + q[3] * tk, ink.stroke)
            }
            ink.label("TRASCINA PER RUOTARE", wi.centerX(), wi.bottom - 6 * dp, 8f, Color.argb(120, 255, 255, 255), Paint.Align.CENTER, Theme.condensed, spacing = 0.2f)
        }
        var by = H - m - buttons
        ink.text.setShadowLayer(8 * dp, 0f, 2 * dp, Color.argb(160, 0, 0, 0))
        ink.label("versione $version", W - m - 2 * dp, H - 4 * dp, 8.5f, Theme.TEXT_FAINT, Paint.Align.RIGHT, spacing = 0.1f)
        ink.text.clearShadowLayer()
        // GIOCA (on your own) and, smaller, GIOCA ONLINE (public lagoon, private rooms, friends)
        val playW = colW * 0.62f
        if (gui.button(RectF(cx0, by, cx0 + playW, by + bh), "GIOCA", 1, "play", if (loaded) "Venezia è pronta" else null)) {
            if (Settings.online) leaveRoom()
            if (needsCharacter()) { afterCharacter = { open(Screen.NONE) }; charPage.required = true; open(Screen.CHARACTER) }
            else open(Screen.NONE)
        }
        val onl = com.blazebaal.venice.core.net.Online
        if (gui.button(RectF(cx0 + playW + 10 * dp, by, cx0 + colW, by + bh), "ONLINE", 0, "globe", if (Settings.online && onl.room.isNotEmpty()) onl.label() else "Amici")) { scrollY = 0f; open(Screen.ONLINE) }
        by += bh + 10 * dp
        // three tiles: your character (its portrait once made), settings, credits
        val third = (colW - 20 * dp) / 3
        val made = Settings.character.isNotEmpty()
        if (gui.tile(RectF(cx0, by, cx0 + third, by + tileH), "PERSONAGGIO", "person", if (made) myPortrait() else null, if (made) null else "NUOVO")) open(Screen.CHARACTER)
        if (gui.tile(RectF(cx0 + third + 10 * dp, by, cx0 + 2 * third + 10 * dp, by + tileH), "IMPOSTAZIONI", "cog")) open(Screen.SETTINGS)
        if (gui.tile(RectF(cx0 + 2 * third + 20 * dp, by, cx0 + colW, by + tileH), "CREDITI", "star")) open(Screen.CREDITS)

        // ---- the previous session crashed: show what happened, once, so it can be reported (screenshot)
        if (GameState.lastCrash.isNotEmpty()) {
            val msg = "ULTIMO CRASH · " + GameState.lastCrash
            val cs = 8f
            ink.text.setShadowLayer(4 * dp, 0f, 1 * dp, Color.BLACK)
            val words = msg.split(' '); var line = ""; var ly = m + 12 * dp; var lines = 0
            val maxW = cx0 - lx - 30 * dp
            val cx = lx
            for (w in words) {
                val t = if (line.isEmpty()) w else "$line $w"
                if (ink.width(t, cs, Theme.condensed) > maxW && line.isNotEmpty()) { ink.label(line, cx, ly, cs, Theme.RED, Paint.Align.LEFT, Theme.condensed); line = w; ly += 12 * dp; if (++lines >= 3) break } else line = t
            }
            if (lines < 3 && line.isNotEmpty()) ink.label(line, cx, ly, cs, Theme.RED, Paint.Align.LEFT, Theme.condensed)
            ink.text.clearShadowLayer()
        }
    }

    /** drag on the boat window spins the boat: the finger sets its angular speed (gently), released it keeps turning
     *  and slows to a stop (handled before the widget kit; the renderer integrates the spin) */
    private var boatLastT = 0L
    private fun menuTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (boatWin.contains(e.x, e.y)) { boatDrag = true; boatLastX = e.x; boatLastT = e.eventTime; Controls.menuBoatDragging = true; return true }
            MotionEvent.ACTION_MOVE -> if (boatDrag) {
                val dt = max(8L, e.eventTime - boatLastT) / 1000f
                val w = ((e.x - boatLastX) / dp * 0.006f / dt).coerceIn(-5f, 5f)
                Controls.menuBoatSpin = Controls.menuBoatSpin * 0.65f + w * 0.35f
                Controls.menuBoatTouchT = System.nanoTime()
                boatLastX = e.x; boatLastT = e.eventTime; return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (boatDrag) { boatDrag = false; Controls.menuBoatDragging = false; return true }
        }
        return boatDrag
    }

    private fun compass(deg: Float): String = arrayOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")[(((deg % 360f) + 360f + 22.5f) / 45f).toInt() % 8]

    // ================================================================ JOBS
    /** the taxi's badge: a yellow disc with the roof sign, the logo of the job */
    private fun taxiLogo(cx: Float, cy: Float, r: Float) {
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.YELLOW; c.drawCircle(cx, cy, r, ink.fill)
        ink.fill.color = Theme.INK
        c.drawRoundRect(RectF(cx - r * 0.52f, cy - r * 0.52f, cx + r * 0.52f, cy - r * 0.12f), r * 0.1f, r * 0.1f, ink.fill)
        ink.label("TAXI", cx, cy - r * 0.2f, r / dp * 0.3f, Theme.YELLOW, Paint.Align.CENTER, face = Theme.black)
        c.drawRoundRect(RectF(cx - r * 0.62f, cy + r * 0.05f, cx + r * 0.62f, cy + r * 0.38f), r * 0.14f, r * 0.14f, ink.fill)
        c.drawRect(cx - r * 0.12f, cy - r * 0.06f, cx + r * 0.12f, cy + r * 0.05f, ink.fill)
        for (k in 0 until 6) { ink.fill.color = if (k % 2 == 0) Theme.YELLOW else Theme.INK; c.drawRect(cx - r * 0.6f + k * r * 0.2f, cy + r * 0.52f, cx - r * 0.4f + k * r * 0.2f, cy + r * 0.62f, ink.fill) }
    }

    /** text that always fits: shrunk down to a floor, then cut with an ellipsis, never into the next thing */
    private fun fitLabel(t: String, x: Float, y: Float, maxW: Float, size: Float, color: Int, face: android.graphics.Typeface = Theme.condensed, spacing: Float = 0f) {
        var sz = size
        while (sz > 9.5f && ink.width(t, sz, face, spacing) > maxW) sz -= 0.5f
        var s2 = t
        while (s2.length > 3 && ink.width(s2, sz, face, spacing) > maxW) s2 = s2.dropLast(2).trimEnd() + "…"
        ink.label(s2, x, y, sz, color, face = face, spacing = spacing)
    }

    private fun drawJobs() {
        dim(60)
        if (gui.iconButton(m + 26 * dp, m + 26 * dp, 24 * dp, "back")) { if (jobOpen >= 0) jobOpen = -1 else open(Screen.NONE); return }
        title("LAVORI", m + 66 * dp, m + 38 * dp, 30f)
        // the wallet: a coin and the money, top right
        val wr = RectF(W - m - 230 * dp, m + 2 * dp, W - m, m + 50 * dp)
        ink.glass(wr, 24 * dp)
        ink.coin(wr.left + 26 * dp, wr.centerY(), 15 * dp)
        ink.label("SALDO", wr.left + 52 * dp, wr.top + 19 * dp, 9f, Theme.TEXT_DIM, spacing = 0.14f)
        ink.label(Jobs.money(), wr.left + 52 * dp, wr.top + 39 * dp, 20f, Theme.YELLOW, face = Theme.black)
        val top = m + 70 * dp
        Controls.menuBoatRect = IntArray(4); Controls.menuTaxi = false
        if (jobOpen < 0) {
            for ((i, j) in Jobs.JOBS.withIndex()) {
                val r = RectF(m, top + i * 132 * dp, W - m, top + i * 132 * dp + 120 * dp)
                if (gui.button(r, "", 0)) jobOpen = i
                taxiLogo(r.left + 66 * dp, r.centerY(), 40 * dp)
                ink.label(j.name, r.left + 130 * dp, r.top + 46 * dp, 30f, j.color, face = Theme.black, spacing = 0.04f)
                fitLabel(j.blurb, r.left + 130 * dp, r.top + 72 * dp, r.width() - 260 * dp, 13f, Theme.TEXT_DIM)
                val st = if (Jobs.rides == 0) "Nessuna corsa ancora" else "${Jobs.rides} corse · voto ${String.format("%.1f", Jobs.averageStars()).replace('.', ',')} ★"
                ink.label(st, r.left + 130 * dp, r.top + 98 * dp, 12f, Theme.TEXT_FAINT, face = Theme.condensed)
                ink.label("LIV. ${Jobs.totalLevels()}/${Jobs.MAX_LEVEL * Jobs.TAXI.size}", r.right - 28 * dp, r.top + 46 * dp, 13f, Theme.YELLOW, Paint.Align.RIGHT, spacing = 0.1f)
                ink.icon("next", r.right - 40 * dp, r.top + 82 * dp, Theme.YELLOW, 1.3f)
            }
            ink.label("Altri lavori arriveranno presto.", m + 6 * dp, H - m - 6 * dp, 11.5f, Theme.TEXT_FAINT, face = Theme.condensed)
            return
        }
        // ---- the taxi's page. Left: your taxi, turning, with you at the helm; a few numbers; the shift button.
        val lw = min(380 * dp, W * 0.40f)
        val ph = (H - m - top) * 0.50f
        boatWin.set(m, top, m + lw, top + ph)
        Controls.menuBoatRect = intArrayOf(boatWin.left.toInt(), boatWin.top.toInt(), boatWin.right.toInt(), boatWin.bottom.toInt()); Controls.menuTaxi = true
        ink.stroke.color = Color.argb(110, 255, 199, 44); ink.stroke.strokeWidth = 1.4f * dp; c.drawRoundRect(boatWin, 18 * dp, 18 * dp, ink.stroke)
        ink.label("IL TUO TAXI", boatWin.left + 16 * dp, boatWin.top + 26 * dp, 14f, Theme.YELLOW, face = Theme.black, spacing = 0.08f)
        val card = RectF(m, boatWin.bottom + 10 * dp, m + lw, H - m)
        ink.glass(card, 20 * dp)
        // three numbers, side by side
        val chips = listOf("VELOCITÀ" to "${Settings.speed(Jobs.topSpeedKmh()).roundToInt()}", "PAGA" to "+${Jobs.totalLevels() * 2}%", "VOTO" to (if (Jobs.rides == 0) "—" else String.format("%.1f", Jobs.averageStars()).replace('.', ',')))
        val cw = (card.width() - 32 * dp) / 3
        for ((i, ch) in chips.withIndex()) {
            val cx = card.left + 16 * dp + i * cw + cw / 2
            ink.label(ch.second, cx, card.top + 40 * dp, 24f, Theme.TEXT, Paint.Align.CENTER, Theme.black)
            ink.label(ch.first, cx, card.top + 58 * dp, 9f, Theme.TEXT_DIM, Paint.Align.CENTER, spacing = 0.12f)
        }
        fitLabel("Allestimento: " + (if (Jobs.lookStage() == 0) "base" else Jobs.LOOK[Jobs.lookStage() - 1]), card.left + 18 * dp, card.top + 86 * dp, card.width() - 36 * dp, 12f, Theme.TEXT_DIM)
        val sb = RectF(card.left + 14 * dp, card.bottom - 66 * dp, card.right - 14 * dp, card.bottom - 14 * dp)
        if (!GameState.taxiOn) { if (gui.button(sb, "INIZIA TURNO", 1, "play", "Il taxi ti chiama")) { GameState.taxiRequest = 1; open(Screen.NONE) } }
        else if (gui.button(sb, "FINISCI TURNO", 2, null, "${GameState.taxiRides} corse · € ${String.format("%.2f", GameState.taxiEarned).replace('.', ',')}")) { GameState.taxiRequest = 2; open(Screen.NONE) }
        // ---- right: the three upgrades, each its own roomy card
        val ux = m + lw + 18 * dp
        ink.label("MIGLIORIE", ux + 4 * dp, top + 12 * dp, 12f, Theme.YELLOW, spacing = 0.18f)
        val gap = 12 * dp
        val avail = H - m - top - 28 * dp
        val uh = ((avail - gap * 2) / 3).coerceAtLeast(88 * dp)
        val cols = intArrayOf(Color.rgb(232, 120, 36), Color.rgb(146, 84, 214), Color.rgb(64, 150, 230))
        val icons = arrayOf("engine", "seat", "shield")
        for ((i, t) in Jobs.TAXI.withIndex()) {
            val r = RectF(ux, top + 28 * dp + i * (uh + gap), W - m, top + 28 * dp + i * (uh + gap) + uh)
            ink.glass(r, 20 * dp)
            val lv = Jobs.level(i)
            ink.badge(r.left + 38 * dp, r.top + 38 * dp, 24 * dp, cols[i], icons[i])
            val btnW = 170 * dp
            val tx = r.left + 76 * dp; val tw = r.width() - 76 * dp - btnW - 30 * dp
            ink.label(t.name, tx, r.top + 34 * dp, 20f, Theme.TEXT, face = Theme.black, spacing = 0.05f)
            val now = when (i) {
                0 -> "${Settings.speed(Jobs.topSpeedKmh()).roundToInt()} → ${Settings.speed(Jobs.topSpeedKmh() + (if (lv < Jobs.MAX_LEVEL) 1f else 0f)).roundToInt()} ${Settings.speedLabel().lowercase()}"
                1 -> if (lv >= Jobs.MAX_LEVEL) "Tutto montato" else "Prossimo: ${Jobs.LOOK[lv / 3]}"
                else -> "Danni -${lv * 6}% → -${min(lv + 1, Jobs.MAX_LEVEL) * 6}%"
            }
            fitLabel(now, tx, r.top + 58 * dp, tw, 13.5f, Theme.YELLOW, Theme.condensedBold)
            // twelve segments along the bottom
            val sx0 = r.left + 24 * dp; val sw = (r.width() - 48 * dp - btnW - 20 * dp - 11 * 3 * dp) / 12
            for (k in 0 until Jobs.MAX_LEVEL) {
                val sx = sx0 + k * (sw + 3 * dp)
                ink.fill.style = Paint.Style.FILL; ink.fill.color = if (k < lv) Theme.YELLOW else Color.argb(46, 255, 255, 255)
                c.drawRoundRect(RectF(sx, r.bottom - 26 * dp, sx + sw, r.bottom - 14 * dp), 4 * dp, 4 * dp, ink.fill)
            }
            ink.label("LIV. $lv/${Jobs.MAX_LEVEL}", tx, r.bottom - 36 * dp, 10f, Theme.TEXT_DIM, spacing = 0.12f)
            val price = Jobs.price(i)
            val br = RectF(r.right - btnW - 16 * dp, r.centerY() - 28 * dp, r.right - 16 * dp, r.centerY() + 28 * dp)
            if (price == null) { ink.glass(br, 16 * dp); ink.label("AL MASSIMO", br.centerX(), br.centerY() + 5 * dp, 13f, Theme.YELLOW, Paint.Align.CENTER, spacing = 0.08f) }
            else {
                val can = Jobs.canBuy(i)
                val tapped = gui.button(br, "", if (can) 1 else 0)
                val fg = if (can) Theme.INK else Theme.TEXT
                ink.coin(br.left + 26 * dp, br.centerY() - 8 * dp, 11 * dp)
                ink.label("$price", br.left + 46 * dp, br.centerY() - 2 * dp, 20f, fg, face = Theme.black)
                ink.label(if (can) "MIGLIORA" else "SERVONO SOLDI", br.centerX(), br.bottom - 9 * dp, 9.5f, if (can) Color.argb(180, 12, 16, 24) else Theme.TEXT_DIM, Paint.Align.CENTER, spacing = 0.1f)
                if (tapped && can) { Jobs.buy(i); com.blazebaal.venice.audio.Audio.ui() }
            }
        }
    }

    // ================================================================ PAUSE
    private fun drawPause() {
        dim(80)
        val colW = min(300 * dp, W * 0.36f)
        val x0 = m + 10 * dp
        title("PAUSA", x0, m + 34 * dp, 28f)
        val items = listOf("RIPRENDI" to "play", "MAPPA" to "map", "IMPOSTAZIONI" to "gear", "RIPORTA IN ACQUA" to "water", "TELETRASPORTO" to "teleport",
            (if (Settings.online) "ONLINE · INVITA" else "GIOCA ONLINE") to "info", "MENU PRINCIPALE" to "home")
        val top = m + 54 * dp; val avail = H - top - m
        val bh = min(48 * dp, avail / items.size - 8 * dp)
        for ((i, it) in items.withIndex()) {
            val r = RectF(x0, top + i * (bh + 8 * dp), x0 + colW, top + i * (bh + 8 * dp) + bh)
            if (gui.button(r, it.first, if (i == 0) 1 else 0, it.second)) when (i) {
                0 -> open(Screen.NONE)
                1 -> open(Screen.MAP)
                2 -> open(Screen.SETTINGS)
                3 -> { Controls.requestRespawn = true; open(Screen.NONE) }
                4 -> if (GameState.taxiOn) Events.post("NIENTE TELETRASPORTO IN TURNO", Events.WARN) else teleportOpen = !teleportOpen
                5 -> { scrollY = 0f; open(Screen.ONLINE) }
                6 -> open(Screen.MENU)
            }
        }
        val rx = x0 + colW + 20 * dp; val rw = W - rx - m
        if (teleportOpen) drawTeleport(RectF(rx, top, rx + rw, H - m)) else drawTripCard(RectF(rx, top, rx + rw, H - m))
    }

    private fun drawTripCard(r: RectF) {
        val card = RectF(r.left, r.top, r.right, min(r.bottom, r.top + 220 * dp))
        ink.glass(card, 16 * dp)
        ink.label("IL TUO GIRO", card.left + 18 * dp, card.top + 26 * dp, 11f, Theme.YELLOW, spacing = 0.15f)
        ink.label(Places.nameAt(GameState.x, GameState.y, GameState.lat0, GameState.lon0), card.left + 18 * dp, card.top + 52 * dp, 20f, Theme.TEXT, face = Theme.black)
        val d = GameState.distanceM
        val st = listOf(
            "DISTANZA" to (if (d < 1000f) "${d.roundToInt()} m" else String.format("%.1f km", d / 1000f)),
            "VELOCITÀ MAX" to "${Settings.speed(GameState.topSpeedKmh).roundToInt()} ${Settings.speedLabel().lowercase()}",
            "TEMPO" to String.format("%d:%02d", (GameState.tripSeconds / 60).toInt(), (GameState.tripSeconds % 60).toInt()),
        )
        val cw = (card.width() - 36 * dp) / 3
        for ((i, s) in st.withIndex()) {
            val x = card.left + 18 * dp + i * cw
            ink.label(s.first, x, card.top + 86 * dp, 9.5f, Theme.TEXT_DIM, spacing = 0.12f)
            ink.label(s.second, x, card.top + 110 * dp, 20f, Theme.TEXT, face = Theme.black)
        }
        ink.stroke.color = Theme.EDGE; ink.stroke.strokeWidth = 1 * dp; c.drawLine(card.left + 18 * dp, card.top + 130 * dp, card.right - 18 * dp, card.top + 130 * dp, ink.stroke)
        ink.weatherIcon(Weather.icon(), card.left + 30 * dp, card.top + 160 * dp, Theme.TEXT, 1.1f)
        ink.label("${Weather.temperature.roundToInt()}° · ${Weather.label()}", card.left + 52 * dp, card.top + 158 * dp, 14f, Theme.TEXT)
        ink.label(if (Weather.live) "Meteo reale di Venezia · vento ${Weather.windKmh.roundToInt()} km/h da ${compass(Weather.windDirDeg)}" else "Meteo reale: in attesa di connessione",
            card.left + 52 * dp, card.top + 176 * dp, 10.5f, Theme.TEXT_DIM, face = Theme.condensed)
        // trim tip
        if (r.bottom - card.bottom > 70 * dp) {
            val tip = RectF(r.left, card.bottom + 12 * dp, r.right, card.bottom + 76 * dp)
            ink.glass(tip, 14 * dp)
            ink.label("CONSIGLIO · TRIM", tip.left + 16 * dp, tip.top + 22 * dp, 10f, Theme.TEAL, spacing = 0.12f)
            ink.label("Trim giù per partire e virare stretto, poi alzalo fino alla banda verde per la massima velocità.", tip.left + 16 * dp, tip.top + 42 * dp, 11f, Theme.TEXT_DIM, face = Theme.condensed)
            ink.label("Troppo alto e la prua inizia a saltellare (porpoising).", tip.left + 16 * dp, tip.top + 57 * dp, 11f, Theme.TEXT_DIM, face = Theme.condensed)
        }
    }

    private fun drawTeleport(r: RectF) {
        ink.glass(r, 16 * dp)
        ink.label("TELETRASPORTO", r.left + 18 * dp, r.top + 26 * dp, 11f, Theme.YELLOW, spacing = 0.15f)
        val list = MapLayer.named().filter { it.kind == 1 }
        val cols = 2; val gap = 8 * dp
        val bw = (r.width() - 36 * dp - gap) / cols; val bh = 34 * dp
        val rows = (list.size + 1) / 2
        val maxRows = ((r.height() - 46 * dp) / (bh + gap)).toInt().coerceAtLeast(1)
        for ((i, p) in list.withIndex()) {
            val row = i / cols; if (row >= maxRows) break
            val x = r.left + 18 * dp + (i % cols) * (bw + gap); val y = r.top + 40 * dp + row * (bh + gap)
            if (gui.button(RectF(x, y, x + bw, y + bh), p.name.uppercase())) {
                Controls.teleportX = p.x; Controls.teleportY = p.y; open(Screen.NONE)
            }
        }
        if (rows > maxRows) ink.label("…", r.right - 18 * dp, r.bottom - 10 * dp, 14f, Theme.TEXT_DIM, Paint.Align.RIGHT)
    }

    // ================================================================ SETTINGS
    private val tabs = listOf("GRAFICA", "CONTROLLI", "AUDIO", "HUD E MAPPA", "METEO E MONDO", "ARCHIVIO", "INFO")

    private fun drawSettings() {
        if (settingsReturn == Screen.MENU) { drawMenuBackdrop() } else dim(70)
        // same layout as the pause page: title, a column of compact buttons (the sections), a glass panel on the right
        val colW = min(300 * dp, W * 0.36f)
        val x0 = m + 10 * dp
        title("IMPOSTAZIONI", x0, m + 34 * dp, 28f)
        if (gui.iconButton(x0 + colW - 20 * dp, m + 22 * dp, 20 * dp, "back")) { Settings.save(context); open(settingsReturn); return }
        val top = m + 54 * dp; val avail = H - top - m
        val bh = min(54 * dp, avail / tabs.size - 8 * dp)
        val tabIcons = listOf("camera", "boat", "sound", "map", "cloud", "box", "info")
        val tabCols = listOf(Color.rgb(58, 120, 220), Color.rgb(232, 120, 36), Color.rgb(146, 84, 214), Color.rgb(40, 160, 150), Color.rgb(64, 150, 230), Color.rgb(96, 168, 70), Color.rgb(120, 128, 148))
        for ((i, t) in tabs.withIndex()) {
            val r = RectF(x0, top + i * (bh + 8 * dp), x0 + colW, top + i * (bh + 8 * dp) + bh)
            if (gui.navItem(r, t, tabIcons[i], tabCols[i], i == tab) && i != tab) { tab = i; scrollY = 0f; gui.stopFling() }
        }
        val panel = RectF(x0 + colW + 20 * dp, top, W - m, H - m)
        ink.glass(panel, 20 * dp)
        val d = gui.consumeScrollIn(panel)
        if (!gui.isDraggingSlider) {
            val lo = min(0f, panel.height() - contentH - 24 * dp)
            scrollY = (scrollY + d).coerceIn(lo, 0f)
            if (scrollY <= lo || scrollY >= 0f) gui.stopFling()
        }
        val save = c.save(); c.clipRect(panel)
        var y = panel.top + 18 * dp + scrollY
        val x = panel.left + 22 * dp; val w = panel.width() - 44 * dp
        val start = y
        y = when (tab) {
            0 -> graphics(x, y, w)
            1 -> controls(x, y, w)
            2 -> audio(x, y, w)
            3 -> hud(x, y, w)
            4 -> world(x, y, w)
            5 -> storage(x, y, w)
            else -> info(x, y, w)
        }
        contentH = y - start
        c.restoreToCount(save)
    }

    private fun drawMenuBackdrop() { dim(60) }

    /** the saved character's portrait, for the menu tile (loaded once per change) */
    private var portraitId = ""; private var portrait: android.graphics.Bitmap? = null
    private fun myPortrait(): android.graphics.Bitmap? {
        val id = com.blazebaal.venice.core.Look.decode(Settings.character).preset
        if (id != portraitId) {
            portraitId = id
            portrait = try { context.assets.open("characters/thumbs/$id.jpg").use { android.graphics.BitmapFactory.decodeStream(it) } } catch (e: Exception) { null }
        }
        return portrait
    }

    private val ROW get() = 68 * dp
    private var tabScroll = 0f
    /** One settings row: label + wrapped description on the left, the control's rect on the right (never overlapping). */
    private fun row(x: Float, y: Float, w: Float, label: String, desc: String? = null, h: Float = 68f): RectF {
        val cw = min(w * 0.46f, 330 * dp)
        val textW = w - cw - 20 * dp
        var ls = 15f; while (ls > 11f && ink.width(label, ls) > textW) ls -= 0.5f
        ink.label(label, x, y + (if (desc == null) 39f else 27f) * dp, ls, Theme.TEXT)
        if (desc != null) {
            // wrap to at most two lines in the label column
            val words = desc.split(' '); var line = ""; var ly = y + 45 * dp; var lines = 0
            for (wd in words) {
                val t = if (line.isEmpty()) wd else "$line $wd"
                if (ink.width(t, 11f, Theme.condensed) > textW && line.isNotEmpty()) {
                    ink.label(if (lines == 1) "$line…" else line, x, ly, 11f, Theme.TEXT_DIM, face = Theme.condensed)
                    lines++; ly += 14 * dp; line = wd
                    if (lines >= 2) { line = ""; break }
                } else line = t
            }
            if (line.isNotEmpty() && lines < 2) ink.label(line, x, ly, 11f, Theme.TEXT_DIM, face = Theme.condensed)
        }
        ink.stroke.color = Theme.EDGE; ink.stroke.strokeWidth = 1 * dp; c.drawLine(x, y + h * dp, x + w, y + h * dp, ink.stroke)
        return RectF(x + w - cw, y + (h * dp - 40 * dp) / 2, x + w, y + (h * dp + 40 * dp) / 2)
    }
    private fun section(x: Float, y: Float, t: String): Float { ink.label(t, x, y + 30 * dp, 10.5f, Theme.YELLOW, spacing = 0.18f); return y + 40 * dp }

    private fun graphics(x: Float, y0: Float, w: Float): Float {
        var y = section(x, y0, "QUALITÀ")
        val mode = gui.segmented(row(x, y, w, "Grafica", if (Settings.simple) "Semplice: acqua leggera, niente riflessi calcolati, niente ombre: per telefoni meno potenti" else "Realistica: acqua simulata, riflessi, ombre, luci HDR"),
            listOf("Realistica", "Semplice"), if (Settings.simple) 1 else 0)
        if ((mode == 1) != Settings.simple) Settings.applyMode(mode == 1)
        y += ROW
        val q = gui.segmented(row(x, y, w, "Preimpostazione", "Imposta tutto il resto in un colpo"), listOf("Prestazioni", "Bilanciata", "Qualità", "Ultra"), Settings.quality)
        if (q != Settings.quality) Settings.applyPreset(q)
        y += ROW
        y = section(x, y, "DISTANZE (1 CHUNK = 256 m)")
        Settings.renderDistance = gui.slider("rd", row(x, y, w, "Distanza visiva", String.format("%.1f chunk · %d m · città completa entro %d m, oltre la versione leggera", Settings.chunks(), Settings.renderDistance.roundToInt(), Settings.detailRadius().roundToInt()).replace('.', ',')), Settings.renderDistance, 256f, 1024f, 32f)
        y += ROW
        Settings.vegetationDistance = gui.slider("vd", row(x, y, w, "Distanza vegetazione", "${Settings.vegetationDistance.roundToInt()} m · alberi e giardini"), Settings.vegetationDistance, 60f, 400f, 10f)
        y += ROW
        Settings.detailDistance = gui.slider("dd", row(x, y, w, "Distanza dettagli", "${Settings.detailDistance.roundToInt()} m · balconi, persiane, comignoli"), Settings.detailDistance, 100f, 450f, 10f)
        y += ROW
        Settings.texQuality = gui.segmented(row(x, y, w, "Qualità delle texture", "Bassa: metà risoluzione, per telefoni meno potenti · al prossimo avvio"), listOf("Bassa", "Alta"), Settings.texQuality); y += ROW
        Settings.fogDensity = gui.segmented(row(x, y, w, "Nebbia", "Quanto presto la nebbia copre l'orizzonte"), listOf("Leggera", "Normale", "Fitta"), Settings.fogDensity)
        y += ROW
        y = section(x, y, "IMMAGINE")
        val resOpts = listOf(0, 70, 85, 100)
        val ri = gui.segmented(row(x, y, w, "Risoluzione", if (Settings.resolution == 0) "Dinamica: scende (mai sotto il ${(Settings.minScale() * 100).roundToInt()}%) solo se servono FPS" else "Fissa al ${Settings.resolution}%"),
            listOf("Dinamica", "70%", "85%", "100%"), resOpts.indexOf(Settings.resolution).coerceAtLeast(0))
        Settings.resolution = resOpts[ri]
        y += ROW
        val fpsOpts = listOf(30, 60, 90, 120)
        Settings.fpsTarget = fpsOpts[gui.segmented(row(x, y, w, "Fotogrammi al secondo", "Più alto = meno risoluzione dinamica"), fpsOpts.map { "$it" }, fpsOpts.indexOf(Settings.fpsTarget).coerceAtLeast(1))]
        y += ROW
        Settings.sharpen = gui.slider("sh", row(x, y, w, "Nitidezza", "${(Settings.sharpen * 100).roundToInt()}%"), Settings.sharpen, 0f, 1f, 0.05f)
        y += ROW
        Settings.shadows = gui.toggle(row(x, y, w, "Ombre della città", "Ombre del sole su case e canali"), Settings.shadows); y += ROW
        Settings.reflections = gui.toggle(row(x, y, w, "Riflessi sull'acqua", "Palazzi riflessi nei canali"), Settings.reflections); y += ROW
        Settings.bloom = gui.toggle(row(x, y, w, "Bagliore (bloom)", "Riflessi del sole che brillano"), Settings.bloom); y += ROW
        Settings.showFps = gui.toggle(row(x, y, w, "Mostra FPS", "Contatore in alto a sinistra"), Settings.showFps); y += ROW
        return y
    }

    private fun controls(x: Float, y0: Float, w: Float): Float {
        var y = section(x, y0, "GUIDA")
        Settings.steerMode = gui.segmented(row(x, y, w, "Sterzo", when (Settings.steerMode) { 0 -> "Trascina il timone: sterzata progressiva"; 1 -> "Due frecce: tutto a destra o a sinistra"; else -> "Volante: giralo, si ferma a 90° per lato" }), listOf("Timone", "Frecce", "Volante"), Settings.steerMode)
        Settings.analogSteering = Settings.steerMode != 1
        y += ROW
        Settings.steerSensitivity = gui.slider("ss", row(x, y, w, "Sensibilità sterzo", "${(Settings.steerSensitivity * 100).roundToInt()}%"), Settings.steerSensitivity, 0.5f, 1.5f, 0.05f); y += ROW
        Settings.cameraSensitivity = gui.slider("cs", row(x, y, w, "Sensibilità telecamera", "${(Settings.cameraSensitivity * 100).roundToInt()}%"), Settings.cameraSensitivity, 0.4f, 2f, 0.1f); y += ROW
        Settings.vibration = gui.toggle(row(x, y, w, "Vibrazione", "Scatti della manetta e dei pulsanti"), Settings.vibration); y += ROW
        y = section(x, y, "COMANDI")
        for (l in listOf("Manetta: trascina su e giù · doppio tocco = folle", "Trim + / −: assetto del fuoribordo (banda verde = massima velocità)", "Trascina sullo schermo: ruota la telecamera", "Tastiera: W/S gas e retro, A/D sterzo")) {
            ink.label("·  $l", x, y + 18 * dp, 12f, Theme.TEXT_DIM, face = Theme.condensed); y += 24 * dp
        }
        return y
    }

    private fun audio(x: Float, y0: Float, w: Float): Float {
        var y = section(x, y0, "VOLUME")
        Settings.volMaster = gui.slider("vm", row(x, y, w, "Generale", "${(Settings.volMaster * 100).roundToInt()}%"), Settings.volMaster, 0f, 1f, 0.05f); y += ROW
        Settings.volEngine = gui.slider("ve", row(x, y, w, "Motore", "${(Settings.volEngine * 100).roundToInt()}%"), Settings.volEngine, 0f, 1f, 0.05f); y += ROW
        Settings.volAmbience = gui.slider("va", row(x, y, w, "Ambiente", "Acqua, gabbiani, campane · ${(Settings.volAmbience * 100).roundToInt()}%"), Settings.volAmbience, 0f, 1f, 0.05f); y += ROW
        y = section(x, y, "MENU")
        val prevClick = Settings.clickSound
        Settings.clickSound = gui.stepper(row(x, y, w, "Suono dei tasti", "Il clic dei pulsanti nei menu"), listOf("Nessuno", "Tic", "Pop", "Campanella", "Legno", "Goccia"), Settings.clickSound); y += ROW
        if (Settings.clickSound != prevClick) com.blazebaal.venice.audio.Audio.ui()          // hear it right away
        Settings.volUi = gui.slider("vu", row(x, y, w, "Volume dei tasti", "${(Settings.volUi * 100).roundToInt()}%"), Settings.volUi, 0f, 1f, 0.05f); y += ROW
        ink.label("Tutti i suoni sono generati in tempo reale: motore, acqua, vaporetti, gabbiani, campane, pioggia.", x, y + 22 * dp, 11.5f, Theme.TEXT_DIM, face = Theme.condensed)
        return y + 34 * dp
    }

    private fun hud(x: Float, y0: Float, w: Float): Float {
        var y = section(x, y0, "HUD")
        Settings.speedUnit = gui.segmented(row(x, y, w, "Unità di velocità"), listOf("km/h", "nodi", "mph"), Settings.speedUnit); y += ROW
        Settings.hudScale = gui.slider("hs", row(x, y, w, "Dimensione HUD", "${(Settings.hudScale * 100).roundToInt()}%"), Settings.hudScale, 0.8f, 1.25f, 0.05f); y += ROW
        y = section(x, y, "MINIMAPPA")
        Settings.minimapNorthUp = gui.segmented(row(x, y, w, "Orientamento"), listOf("Ruota con la barca", "Nord in alto"), if (Settings.minimapNorthUp) 1 else 0) == 1; y += ROW
        return y
    }

    private fun world(x: Float, y0: Float, w: Float): Float {
        var y = section(x, y0, "GIORNO E NOTTE")
        Settings.dayNight = gui.segmented(row(x, y, w, "Ora del giorno", "Il sole, la luna e il buio di Venezia adesso, o sempre pomeriggio"), listOf("Ora reale", "Sempre giorno"), Settings.dayNight); y += ROW
        y = section(x, y, "PUNTO DI PARTENZA")
        val spawnDesc = if (Settings.spawnName.isNotEmpty()) "Il tuo posto: ${Settings.spawnName}" else "Scegli un posto sulla mappa o scrivi un indirizzo"
        val sp = gui.segmented(row(x, y, w, "Dove parti", spawnDesc), listOf("Rialto", "Il mio posto"), if (Settings.spawnCustom) 1 else 0); y += ROW
        if (sp == 1 && !Settings.spawnCustom && Settings.spawnName.isEmpty()) actions.askAddress() else Settings.spawnCustom = sp == 1
        if (gui.button(row(x, y, w, "Indirizzo", "Es. Cannaregio 3500, o Campo Santa Margherita: parti nel posto barca più vicino"), "SCRIVI", 1)) actions.askAddress(); y += ROW
        if (gui.button(row(x, y, w, "Sulla mappa", "Tocca un punto della mappa e premi PARTENZA"), "MAPPA", 1)) { pickingSpawn = true; open(Screen.MAP); return y }
        y += ROW                                               // (this row had no step down: the next one drew over it)
        y = section(x, y, "LUCI")
        Settings.navLights = gui.toggle(row(x, y, w, "Luci di navigazione", "Di notte: rossa a sinistra e verde a destra, su tutte le barche"), Settings.navLights); y += ROW
        y = section(x, y, "METEO REALE")
        Settings.liveWeather = gui.toggle(row(x, y, w, "Meteo reale di Venezia", "Nuvole, pioggia, nebbia, vento e onde come fuori dalla finestra"), Settings.liveWeather); y += ROW
        Weather.override = gui.stepper(row(x, y, w, "Anteprima meteo", "Prova un tempo diverso da quello reale (solo per vederlo)"), listOf("Reale", "Sereno", "Nuvoloso", "Pioggia", "Temporale", "Nebbia"), Weather.override); y += ROW
        val st = if (!Weather.live) "In attesa di connessione · uso il clima medio del mese (${Weather.temperature.roundToInt()}°)"
        else { val cal = Calendar.getInstance().apply { timeInMillis = Weather.updatedAt }
            String.format("Aggiornato alle %02d:%02d · %d° · %s · vento %d km/h da %s · visibilità %s", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), Weather.temperature.roundToInt(), Weather.label().lowercase(), Weather.windKmh.roundToInt(), compass(Weather.windDirDeg), if (Weather.visibilityM >= 10000f) "oltre 10 km" else "${(Weather.visibilityM / 1000f).roundToInt()} km") }
        ink.label(st, x, y + 18 * dp, 11.5f, Theme.TEXT_DIM, face = Theme.condensed); y += 30 * dp
        y = section(x, y, "DANNI · SPERIMENTALE")
        Settings.damage = gui.toggle(row(x, y, w, "Danni alla barca ed esplosione", "Salute dello scafo, fumo, parabrezza rotto, esplosione e WASTED"), Settings.damage); y += ROW
        ink.label("Dati: Open-Meteo.com (CC BY 4.0), aggiornati ogni 10 minuti. Pioggia e vento sulle onde: in arrivo.", x, y + 18 * dp, 11.5f, Theme.TEXT_FAINT, face = Theme.condensed); y += 36 * dp
        y = section(x, y, "VAPORETTI DAL VIVO")
        Settings.liveVaporetti = gui.toggle(row(x, y, w, "Vaporetti ACTV in tempo reale", "I battelli veri, sulla loro linea, dove sono adesso"), Settings.liveVaporetti); y += ROW
        com.blazebaal.venice.live.Vaporetti.enabled = Settings.liveVaporetti
        ink.label(com.blazebaal.venice.live.Vaporetti.status, x, y + 18 * dp, 11.5f, Theme.TEXT_DIM, face = Theme.condensed); y += 26 * dp
        ink.label("Dati: ACTV S.p.A., open data GTFS / GTFS-Realtime (Comune di Venezia), aggiornati ogni 15 secondi.", x, y + 18 * dp, 11.5f, Theme.TEXT_FAINT, face = Theme.condensed)
        y += 34 * dp
        y = section(x, y, "ONLINE · IN PROVA")
        if (gui.button(row(x, y, w, "Gioca online", "Laguna pubblica, stanze private con codice, amici"), if (Settings.online) "GESTISCI" else "APRI", 1)) { scrollY = 0f; open(Screen.ONLINE); return y }; y += ROW
        ink.label(com.blazebaal.venice.core.net.Online.status, x, y + 18 * dp, 11.5f, Theme.TEXT_DIM, face = Theme.condensed); y += 26 * dp
        return y + 34 * dp
    }

    private fun storage(x: Float, y0: Float, w: Float): Float {
        var y = section(x, y0, "VENEZIA OFFLINE")
        val cached = actions.cachedTiles(); val total = actions.totalTiles()
        val pb = GameState.prebuild
        val desc = if (pb >= 0f) "Preparazione… ${(pb * 100).roundToInt()}%" else "$cached di $total chunk già pronti in memoria"
        val r = row(x, y, w, "Prepara tutta Venezia", desc)
        if (pb < 0f && gui.button(r, if (cached >= total) "PRONTA" else "PREPARA", 1)) actions.prebuildCity()
        if (pb >= 0f) { ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(60, 255, 255, 255); c.drawRoundRect(r, 10 * dp, 10 * dp, ink.fill); ink.stripes(RectF(r.left, r.top, r.left + r.width() * pb, r.bottom), 8f) }
        y += ROW
        ink.label("Costruisce una volta sola tutti i palazzi e li salva sul telefono: poi la città si carica", x, y + 16 * dp, 11.5f, Theme.TEXT_DIM, face = Theme.condensed)
        ink.label("dalla memoria invece di essere ricostruita mentre guidi (meno scatti a tutta velocità).", x, y + 32 * dp, 11.5f, Theme.TEXT_DIM, face = Theme.condensed)
        y += 48 * dp
        val r2 = row(x, y, w, "Svuota la cache", "Libera spazio; i chunk verranno ricostruiti")
        if (gui.button(r2, "SVUOTA", 2)) actions.clearCache()
        y += ROW
        y = section(x, y, "PROVE ED ERRORI")
        if (gui.button(row(x, y, w, "Prova prestazioni", "La barca guida da sola per 70 secondi e misura gli FPS del tuo telefono"), "INIZIA", 1)) actions.phoneTest()
        y += ROW
        Settings.reports = gui.segmented(row(x, y, w, "Invia gli errori", "Se il gioco si chiude male: errore, modello e versione. Niente dati personali"), listOf("Chiedi", "Sempre", "Mai"), Settings.reports); y += ROW
        return y
    }

    private val creditLines = listOf(
        "GTACTV" to 0,
        "Un gioco di barche in una Venezia 1:1, scritto da zero in Kotlin su OpenGL ES." to 2,
        "DATI DELLA MAPPA" to 1,
        "© OpenStreetMap contributors · Open Database License (ODbL). Il database derivato venice.map è disponibile sotto ODbL." to 2,
        "Edifici: Regione del Veneto – L.R. n. 28/76 – Formazione della Carta Tecnica Regionale · IODL 2.0" to 2,
        "Altezze: Copernicus Land Monitoring Service, Urban Atlas Building Block Height 2021 (Unione Europea)" to 2,
        "METEO" to 1,
        "Meteo in tempo reale: Open-Meteo.com · CC BY 4.0" to 2,
        "VAPORETTI" to 1,
        "Posizioni e orari dei vaporetti: ACTV S.p.A., open data (GTFS e GTFS-Realtime) secondo le regole open data del Comune di Venezia." to 2,
        "MODELLI" to 1,
        "Barca, ponti, pontili ACTV e monumenti modellati in Blender via script." to 2,
        "PERSONAGGI" to 1,
        "Persone MetaHuman create in Unreal Engine (Epic Games), usate secondo la licenza MetaHuman." to 2,
        "Microsoft Rocketbox Avatar Library · © Microsoft Corporation · licenza MIT." to 2,
        "Animazioni di attesa: Mixamo (Adobe) e Microsoft Rocketbox." to 2,
    )
    private fun info(x: Float, y0: Float, w: Float): Float {
        var y = y0
        for ((t, k) in creditLines) {
            when (k) {
                0 -> { ink.label(t, x, y + 30 * dp, 28f, Theme.TEXT, face = Theme.black); y += 40 * dp }
                1 -> { y += 8 * dp; ink.label(t, x, y + 18 * dp, 10f, Theme.YELLOW, spacing = 0.18f); y += 26 * dp }
                else -> { y = wrap(t, x, y, w, 12f); y += 4 * dp }
            }
        }
        return y + 10 * dp
    }
    private fun wrap(t: String, x: Float, y0: Float, w: Float, size: Float): Float {
        var y = y0; var line = ""
        for (word in t.split(' ')) {
            val tryL = if (line.isEmpty()) word else "$line $word"
            if (ink.width(tryL, size, Theme.condensed) > w && line.isNotEmpty()) { ink.label(line, x, y + 16 * dp, size, Theme.TEXT_DIM, face = Theme.condensed); y += 18 * dp; line = word } else line = tryL
        }
        if (line.isNotEmpty()) { ink.label(line, x, y + 16 * dp, size, Theme.TEXT_DIM, face = Theme.condensed); y += 18 * dp }
        return y
    }

    // ================================================================ CREDITS (full page)
    private fun drawCredits() {
        drawMenuBackdrop()
        if (gui.iconButton(m + 22 * dp, m + 22 * dp, 22 * dp, "back")) { open(creditsReturn); return }
        title("CREDITI", m + 58 * dp, m + 32 * dp, 24f)
        val panel = RectF(m, m + 60 * dp, W - m, H - m)
        ink.glass(panel, 16 * dp)
        scrollY = (scrollY + gui.consumeScrollIn(panel)).coerceIn(min(0f, panel.height() - contentH - 20 * dp), 0f)
        val save = c.save(); c.clipRect(panel)
        val start = panel.top + 10 * dp + scrollY
        contentH = info(panel.left + 24 * dp, start, panel.width() - 48 * dp) - start
        c.restoreToCount(save)
    }


    // ================================================================ GIOCA ONLINE
    private fun drawOnline() {
        drawMenuBackdrop()
        if (gui.iconButton(m + 22 * dp, m + 22 * dp, 22 * dp, "back")) { open(onlineReturn); return }
        title("GIOCA ONLINE", m + 58 * dp, m + 32 * dp, 24f)
        val panel = RectF(m, m + 60 * dp, W - m, H - m)
        ink.glass(panel, 16 * dp)
        scrollY = (scrollY + gui.consumeScrollIn(panel)).coerceIn(min(0f, panel.height() - contentH - 20 * dp), 0f)
        val save = c.save(); c.clipRect(panel)
        val start = panel.top + 10 * dp + scrollY
        contentH = online(panel.left + 24 * dp, start, panel.width() - 48 * dp) - start
        c.restoreToCount(save)
    }

    private var friendsAsked = 0L
    /** the map was opened to pick the start point (Impostazioni > Sulla mappa) */
    private var pickingSpawn = false
    private var onlineReturn = Screen.MENU
    private var nameAsked = false
    /** nobody plays without a character and a name: made the first time, before the game (or the room) starts */
    private fun needsCharacter() = Settings.character.isEmpty() || !Settings.nameChosen
    private var afterCharacter: (() -> Unit)? = null
    private fun finishCharacter() {
        charPage.required = false
        val a = afterCharacter; afterCharacter = null
        if (a != null) a() else open(Screen.MENU)
    }
    private fun friendCodes() = Settings.friends.split(';').mapNotNull { it.substringBefore('=').takeIf { c -> com.blazebaal.venice.online.Lobby.validCode(c) } }
    private fun friendName(code: String) = Settings.friends.split(';').firstOrNull { it.startsWith("$code=") }?.substringAfter('=') ?: ""
    private fun setFriends(list: List<Pair<String, String>>) { Settings.friends = list.joinToString(";") { "${it.first}=${it.second.replace(";", "").replace("=", "")}" }; Settings.save(context) }

    /** into a room: the game connects on its next frame, friends see you there */
    private fun askName(then: (() -> Unit)? = null) =
        actions.askText("Il tuo nome", "Il nome che gli altri giocatori vedono sopra la tua barca", "Nome",
            if (Settings.nameChosen) Settings.playerName else "") { t ->
            val n = t.trim().take(20)
            if (n.isNotEmpty()) { Settings.playerName = n; Settings.nameChosen = true; Settings.save(context) }
            then?.invoke()
        }
    private fun joinRoom(room: String) {
        // the first time: your character and your name first, then into the room
        if (needsCharacter()) { afterCharacter = { joinRoom(room) }; charPage.required = true; open(Screen.CHARACTER); return }
        val L = com.blazebaal.venice.online.Lobby; val O = com.blazebaal.venice.core.net.Online
        O.room = room; Settings.online = true
        L.heartbeat({ Settings.friendCode }, { Settings.playerName.ifBlank { "Marinaio" } }, { if (Settings.online) O.room else "" })
        open(Screen.NONE)
    }
    private fun leaveRoom() {
        val O = com.blazebaal.venice.core.net.Online
        if (O.room.isNotEmpty()) com.blazebaal.venice.online.Lobby.leaving(Settings.friendCode)
        O.room = ""; Settings.online = false
    }
    private fun invite(code: String) = actions.share("Vieni a giocare con me a GTACTV, nella Venezia vera! Apri GIOCA ONLINE › ENTRA CON UN CODICE e scrivi: $code")

    private fun online(x: Float, y0: Float, w: Float): Float {
        val L = com.blazebaal.venice.online.Lobby; val O = com.blazebaal.venice.core.net.Online
        val now = System.currentTimeMillis()
        if (now - friendsAsked > 10_000L) { friendsAsked = now; L.refreshFriends(friendCodes()) }
        if (!Settings.nameChosen && !nameAsked) { nameAsked = true; askName() }
        var y = y0
        if (O.room.isNotEmpty() && Settings.online) {
            y = section(x, y, "SEI ONLINE")
            if (gui.button(row(x, y, w, O.label(), O.status), "ESCI", 0)) leaveRoom(); y += ROW
            if (O.isPrivate) { if (gui.button(row(x, y, w, "Codice della stanza: ${L.codeOf(O.room)}", "Mandalo a chi vuoi far entrare"), "INVITA", 1)) invite(L.codeOf(O.room)); y += ROW }
            if (gui.button(row(x, y, w, "Torna a giocare", null), "GIOCA", 1)) { open(Screen.NONE); return y }; y += ROW
        }
        y = section(x, y, "IL TUO NOME")
        if (gui.button(row(x, y, w, if (Settings.nameChosen) Settings.playerName else "Scegli il tuo nome", "Così ti vedono gli altri, sopra la tua barca"), if (Settings.nameChosen) "CAMBIA" else "SCRIVI", 1))
            askName()
        y += ROW
        y = section(x, y, "LAGUNA PUBBLICA")
        if (gui.button(row(x, y, w, "Entra nella laguna pubblica", "Tutti nella stessa Venezia, fino a 16 per laguna: ti metto in quella con più gente"), "ENTRA", 1))
            L.publicRoom { r -> if (r != null) post { joinRoom(r) } }
        y += ROW
        y = section(x, y, "STANZA PRIVATA")
        if (gui.button(row(x, y, w, "Crea una stanza", "Solo chi ha il codice di 6 lettere può entrare: te lo faccio mandare agli amici"), "CREA", 1))
            L.createRoom { code -> if (code != null) post { joinRoom(L.roomOf(code)); invite(code) } }
        y += ROW
        if (gui.button(row(x, y, w, "Entra con un codice", "Il codice che ti ha mandato un amico"), "CODICE", 0))
            actions.askText("Codice della stanza", "Le 6 lettere che ti hanno mandato", "ABC123", "") { t ->
                val code = t.trim().uppercase().replace(" ", "")
                if (L.validCode(code)) joinRoom(L.roomOf(code)) else L.note = "\"$t\" non è un codice valido (6 lettere e numeri)"
            }
        y += ROW
        y = section(x, y, "AMICI")
        if (gui.button(row(x, y, w, "Il tuo codice amico: ${Settings.friendCode}", "Dallo agli amici: ti vedono online e ti raggiungono"), "CONDIVIDI", 0))
            actions.share("Aggiungimi come amico su GTACTV: il mio codice è ${Settings.friendCode}")
        y += ROW
        if (gui.button(row(x, y, w, "Aggiungi un amico", "Scrivi il suo codice amico"), "AGGIUNGI", 0))
            actions.askText("Codice amico", "Il codice amico di 6 lettere", "ABC123", "") { t ->
                val code = t.trim().uppercase().replace(" ", "")
                if (!L.validCode(code) || code == Settings.friendCode) L.note = "\"$t\" non è un codice amico valido"
                else if (code !in friendCodes()) { setFriends(friendCodes().map { it to friendName(it) } + (code to "")); friendsAsked = 0L }
            }
        y += ROW
        val seen = L.friends.associateBy { it.code }
        for (code in friendCodes()) {
            val f = seen[code]
            val name = f?.name?.takeIf { it.isNotBlank() } ?: friendName(code).ifBlank { code }
            if (f != null && f.name.isNotBlank() && f.name != friendName(code)) setFriends(friendCodes().map { it to (if (it == code) f.name else friendName(it)) })
            val where = when {
                f == null -> "…"
                !f.online -> "Offline"
                f.room.isEmpty() -> "Online, non in una stanza"
                f.room.startsWith("p-") -> "In una stanza privata"
                else -> "Nella laguna pubblica " + f.room.removePrefix("laguna-")
            }
            val r = row(x, y, w, name, "$where · $code")
            if (f != null && f.online && f.room.isNotEmpty()) { if (gui.button(r, "RAGGIUNGI", 1)) joinRoom(f.room) }
            else if (gui.button(r, "RIMUOVI", 0)) setFriends(friendCodes().filter { it != code }.map { it to friendName(it) })
            y += ROW
        }
        if (friendCodes().isEmpty()) { ink.label("Nessun amico ancora: aggiungi il loro codice amico.", x, y + 18 * dp, 11.5f, Theme.TEXT_FAINT, face = Theme.condensed); y += 30 * dp }
        if (L.note.isNotEmpty()) { ink.label(L.note, x, y + 18 * dp, 12f, Theme.YELLOW, face = Theme.condensed); y += 30 * dp }
        return y + 20 * dp
    }

    // ================================================================ FULL-SCREEN MAP
    private fun centreMapOnBoat() { mapCx = GameState.x; mapCy = GameState.y; mapScale = 0.45f * dp }

    private fun zoomAt(f: Float, fx: Float, fy: Float) {
        val old = mapScale
        mapScale = (mapScale * f).coerceIn(0.03f * dp, 3f * dp)
        // keep the point under the fingers fixed
        val wx = mapCx + (fx - W / 2) / old; val wy = mapCy - (fy - H / 2) / old
        mapCx = wx - (fx - W / 2) / mapScale; mapCy = wy + (fy - H / 2) / mapScale
    }

    private fun drawMap() {
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.rgb(29, 78, 86); c.drawRect(0f, 0f, W, H, ink.fill)
        // sharp tiles when zoomed in past the half-resolution copy (6 m/px)
        val sharp = mapScale * 6f > 1.05f
        if (sharp) {
            val halfW = W / 2 / mapScale; val halfH = H / 2 / mapScale
            val want = Rect(MapLayer.px(mapCx - halfW).toInt(), MapLayer.py(mapCy + halfH).toInt(), MapLayer.px(mapCx + halfW).toInt(), MapLayer.py(mapCy - halfH).toInt())
            MapLayer.requestRegion(want) { postInvalidate() }
        }
        val save = c.save(); c.translate(W / 2, H / 2)
        MapLayer.draw(ink, mapCx, mapCy, mapScale, 0f, sharp)
        fun sp(x: Float, y: Float) = MapLayer.toScreen(x, y, mapCx, mapCy, mapScale, 0f)
        // labels
        val z = mapScale / dp
        for (p in MapLayer.named()) {
            val q = sp(p.x, p.y)
            if (abs(q.x) > W / 2 + 100 * dp || abs(q.y) > H / 2 + 40 * dp) continue
            when {
                p.kind == 0 && z < 0.9f -> { ink.text.setShadowLayer(4 * dp, 0f, 1 * dp, Color.BLACK); ink.label(p.name, q.x, q.y, if (z < 0.25f) 12f else 15f, Color.argb(220, 255, 255, 255), Paint.Align.CENTER, spacing = 0.2f); ink.text.clearShadowLayer() }
                p.kind == 1 && z > 0.18f -> { ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.TEXT; c.drawCircle(q.x, q.y, 3 * dp, ink.fill); ink.text.setShadowLayer(3 * dp, 0f, 1 * dp, Color.BLACK); ink.label(p.name, q.x + 6 * dp, q.y + 4 * dp, 11f, Theme.TEXT); ink.text.clearShadowLayer() }
                p.kind == 2 && z > 0.3f && z < 1.6f -> { ink.text.setShadowLayer(3 * dp, 0f, 1 * dp, Color.BLACK); ink.label(p.name, q.x, q.y, 11f, Color.argb(200, 160, 230, 240), Paint.Align.CENTER, Theme.condensed, 0.15f); ink.text.clearShadowLayer() }
            }
        }
        if (z > 0.55f) for (st in MapLayer.stops) {
            val q = sp(st.x, st.y)
            if (abs(q.x) > W / 2 + 60 * dp || abs(q.y) > H / 2 + 20 * dp) continue
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.YELLOW; c.drawRoundRect(q.x - 3.5f * dp, q.y - 3.5f * dp, q.x + 3.5f * dp, q.y + 3.5f * dp, 1 * dp, 1 * dp, ink.fill)
            if (z > 1.1f) { ink.text.setShadowLayer(3 * dp, 0f, 1 * dp, Color.BLACK); ink.label(st.name, q.x + 6 * dp, q.y - 4 * dp, 10f, Theme.YELLOW, face = Theme.condensed); ink.text.clearShadowLayer() }
        }
        // live vaporetti: arrow + line number
        // (every trip on its planned route, moving in real time even though the game is frozen behind the map)
        val fleetNow = if (Settings.liveVaporetti) com.blazebaal.venice.render.LiveBoats.mapMarkers() else emptyList()
        for (v in fleetNow) {
            val q = sp(v.x, v.y)
            if (abs(q.x) > W / 2 + 30 * dp || abs(q.y) > H / 2 + 30 * dp) continue
            vaporettoMark(q.x, q.y, v.h, v.line, true)
        }
        // the other players online: a cyan arrow and their name
        for (p in GameState.players) {
            val q = sp(p.x, p.y)
            if (abs(q.x) > W / 2 + 30 * dp || abs(q.y) > H / 2 + 30 * dp) continue
            val sv0 = c.save(); c.translate(q.x, q.y); c.rotate(-Math.toDegrees(p.h.toDouble()).toFloat() + 90f)
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.rgb(64, 214, 255)
            ink.path.reset(); ink.path.moveTo(0f, -10 * dp); ink.path.lineTo(7 * dp, 8 * dp); ink.path.lineTo(0f, 3 * dp); ink.path.lineTo(-7 * dp, 8 * dp); ink.path.close()
            c.drawPath(ink.path, ink.fill); c.restoreToCount(sv0)
            ink.text.setShadowLayer(3 * dp, 0f, 1 * dp, Color.BLACK)
            ink.label(p.name, q.x + 11 * dp, q.y + 4 * dp, 11f, Color.rgb(64, 214, 255), face = Theme.condensedBold)
            ink.text.clearShadowLayer()
        }
        // canal names
        Canals.draw(ink, 11f, 0f, 160 * dp, { x, y -> sp(x, y) }, { q -> abs(q.x) < W / 2 + 60 * dp && abs(q.y) < H / 2 + 30 * dp })
        // waypoint + the navigator's route along the canals
        if (GameState.hasWaypoint()) {
            val w = sp(GameState.wpX, GameState.wpY)
            GameState.routeDraw?.let { rt ->
                ink.path.reset()
                for (i in 0 until rt.size / 2) { val q = if (i == 0) sp(GameState.x, GameState.y) else sp(rt[i * 2], rt[i * 2 + 1]); if (i == 0) ink.path.moveTo(q.x, q.y) else ink.path.lineTo(q.x, q.y) }
                ink.stroke.strokeJoin = Paint.Join.ROUND; ink.stroke.strokeCap = Paint.Cap.ROUND
                ink.stroke.color = Color.argb(200, 10, 30, 50); ink.stroke.strokeWidth = 7 * dp; c.drawPath(ink.path, ink.stroke)
                ink.stroke.color = Theme.YELLOW; ink.stroke.strokeWidth = 4 * dp; c.drawPath(ink.path, ink.stroke)
            }
            ink.icon("pin", w.x, w.y - 10 * dp, Theme.YELLOW, 1.4f)
        }
        // selection
        if (!selX.isNaN()) { val q = sp(selX, selY); ink.icon("pin", q.x, q.y - 10 * dp, Theme.TEXT, 1.4f) }
        // boat
        val b = sp(GameState.x, GameState.y)
        val sv = c.save(); c.translate(b.x, b.y); c.rotate(-Math.toDegrees(GameState.heading.toDouble()).toFloat() + 90f)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.YELLOW
        ink.path.reset(); ink.path.moveTo(0f, -12 * dp); ink.path.lineTo(8 * dp, 9 * dp); ink.path.lineTo(0f, 4 * dp); ink.path.lineTo(-8 * dp, 9 * dp); ink.path.close()
        c.drawPath(ink.path, ink.fill); ink.stroke.color = Theme.INK; ink.stroke.strokeWidth = 1.5f * dp; c.drawPath(ink.path, ink.stroke)
        c.restoreToCount(sv)
        c.restoreToCount(save)

        // ---- chrome
        if (gui.iconButton(m + 22 * dp, m + 22 * dp, 22 * dp, "back")) { pickingSpawn = false; open(mapReturn); return }
        ink.glass(RectF(m + 54 * dp, m, m + 260 * dp, m + 44 * dp), 14 * dp)
        ink.label("MAPPA DI VENEZIA", m + 70 * dp, m + 20 * dp, 12f, Theme.YELLOW, spacing = 0.12f)
        ink.label("Tocca per scegliere una destinazione", m + 70 * dp, m + 36 * dp, 10.5f, Theme.TEXT_DIM, face = Theme.condensed)
        if (Settings.liveVaporetti) {
            ink.glass(RectF(m + 268 * dp, m, m + 430 * dp, m + 44 * dp), 14 * dp)
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.YELLOW; c.drawCircle(m + 286 * dp, m + 22 * dp, 6 * dp, ink.fill)
            ink.label("${fleetNow.size} VAPORETTI", m + 300 * dp, m + 20 * dp, 12f, Theme.TEXT, spacing = 0.1f)
            ink.label(if (com.blazebaal.venice.live.Vaporetti.isLive()) "posizioni ACTV dal vivo" else "secondo l'orario ACTV", m + 300 * dp, m + 36 * dp, 10.5f, Theme.TEXT_DIM, face = Theme.condensed)
        }
        val bx = W - m - 22 * dp
        if (gui.iconButton(bx, H / 2 - 56 * dp, 22 * dp, "plus")) zoomAt(1.6f, W / 2, H / 2)
        if (gui.iconButton(bx, H / 2, 22 * dp, "minus")) zoomAt(1 / 1.6f, W / 2, H / 2)
        if (gui.iconButton(bx, H / 2 + 56 * dp, 22 * dp, "target")) { mapCx = GameState.x; mapCy = GameState.y }
        // scale bar
        val metres = listOf(50f, 100f, 200f, 500f, 1000f, 2000f, 5000f).lastOrNull { it * mapScale < 120 * dp } ?: 50f
        val sx = m; val sy = H - m - 6 * dp
        ink.stroke.color = Theme.TEXT; ink.stroke.strokeWidth = 2 * dp
        c.drawLine(sx, sy, sx + metres * mapScale, sy, ink.stroke); c.drawLine(sx, sy - 5 * dp, sx, sy, ink.stroke); c.drawLine(sx + metres * mapScale, sy - 5 * dp, sx + metres * mapScale, sy, ink.stroke)
        ink.text.setShadowLayer(3 * dp, 0f, 1 * dp, Color.BLACK)
        ink.label(if (metres >= 1000f) "${(metres / 1000).roundToInt()} km" else "${metres.roundToInt()} m", sx, sy - 9 * dp, 11f, Theme.TEXT)
        ink.text.clearShadowLayer()

        // ---- selection / waypoint card
        val cardW = min(360 * dp, W - 2 * m - 300 * dp).coerceAtLeast(260 * dp)
        val card = RectF(W / 2 - cardW / 2, H - m - 64 * dp, W / 2 + cardW / 2, H - m)
        if (!selX.isNaN()) {
            ink.glass(card, 16 * dp)
            val d = hypot(selX - GameState.x, selY - GameState.y)
            ink.label(selName.uppercase(), card.left + 16 * dp, card.top + 26 * dp, 12f, Theme.YELLOW, spacing = 0.08f)
            ink.label(if (d < 1000f) "${d.roundToInt()} m da te" else String.format("%.1f km da te", d / 1000f).replace('.', ','), card.left + 16 * dp, card.top + 46 * dp, 12f, Theme.TEXT_DIM, face = Theme.condensed)
            val b1 = RectF(card.right - 236 * dp, card.top + 12 * dp, card.right - 126 * dp, card.bottom - 12 * dp)
            if (pickingSpawn) {
                // opened from Impostazioni > Sulla mappa: the one button is "start here"
                val bp = RectF(card.right - 236 * dp, card.top + 12 * dp, card.right - 12 * dp, card.bottom - 12 * dp)
                if (gui.button(bp, "PARTENZA QUI", 1)) { Controls.setSpawnX = selX; Controls.setSpawnY = selY; Controls.setSpawnName = selName; selX = Float.NaN; pickingSpawn = false; open(mapReturn); return }
            } else {
                val b2 = RectF(card.right - 118 * dp, card.top + 12 * dp, card.right - 12 * dp, card.bottom - 12 * dp)
                if (gui.button(b1, "VAI QUI", 0)) { Controls.teleportX = selX; Controls.teleportY = selY; selX = Float.NaN; open(Screen.NONE); return }
                if (gui.button(b2, "NAVIGA", 1)) { GameState.wpX = selX; GameState.wpY = selY; GameState.wpName = selName; GameState.planHook?.invoke(selX, selY); selX = Float.NaN }
            }
        } else if (GameState.hasWaypoint()) {
            ink.glass(card, 16 * dp)
            ink.label("DESTINAZIONE · ${GameState.wpName.uppercase()}", card.left + 16 * dp, card.top + 26 * dp, 12f, Theme.YELLOW, spacing = 0.08f)
            val d = GameState.waypointDistance()
            ink.label(if (d < 1000f) "${d.roundToInt()} m" else String.format("%.1f km", d / 1000f).replace('.', ','), card.left + 16 * dp, card.top + 46 * dp, 12f, Theme.TEXT_DIM, face = Theme.condensed)
            if (gui.button(RectF(card.right - 130 * dp, card.top + 12 * dp, card.right - 12 * dp, card.bottom - 12 * dp), "RIMUOVI", 2)) GameState.clearWaypoint()
        }
        // a tap that no button took selects a point on the map
        gui.tappedAnywhere()?.let { p ->
            selX = mapCx + (p.x - W / 2) / mapScale; selY = mapCy - (p.y - H / 2) / mapScale
            selName = nearestName(selX, selY)
        }
    }

    /** Yellow ACTV chip with the line number and a small heading arrow. */
    private fun vaporettoMark(x: Float, y: Float, h: Float, line: String, label: Boolean) {
        val sv = c.save(); c.translate(x, y); c.rotate(-Math.toDegrees(h.toDouble()).toFloat() + 90f)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.INK
        ink.path.reset(); ink.path.moveTo(0f, -11 * dp); ink.path.lineTo(5 * dp, -4 * dp); ink.path.lineTo(-5 * dp, -4 * dp); ink.path.close(); c.drawPath(ink.path, ink.fill)
        c.restoreToCount(sv)
        val r = if (label) 9 * dp else 5 * dp
        ink.fill.color = Theme.YELLOW; c.drawCircle(x, y, r, ink.fill)
        ink.stroke.color = Theme.INK; ink.stroke.strokeWidth = 1.5f * dp; c.drawCircle(x, y, r, ink.stroke)
        if (label) ink.label(line, x, y + 3.5f * dp, if (line.length > 2) 8f else 10f, Theme.INK, Paint.Align.CENTER)
    }

    private fun nearestName(x: Float, y: Float): String {
        val st = MapLayer.stops.minByOrNull { hypot(it.x - x, it.y - y) }
        if (st != null && hypot(st.x - x, st.y - y) < 60f) return "Fermata ${st.name}"
        return Places.nameAt(x, y, GameState.lat0, GameState.lon0)
    }
}
