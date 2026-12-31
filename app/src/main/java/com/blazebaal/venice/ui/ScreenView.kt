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
import com.blazebaal.venice.core.MapDeclutter
import com.blazebaal.venice.core.MapPalette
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
    private val dealerPage by lazy { DealerPage(ink, gui) }
    private val workshopPage by lazy { WorkshopPage(ink, gui, this) }
    private val fuelPage by lazy { FuelPage(ink, gui) }
    private val stationPage by lazy { StationPage(context, ink, gui, this) }

    // map state
    private var mapCx = 0f; private var mapCy = 0f; private var mapScale = 0.4f    // screen px per metre
    private var selX = Float.NaN; private var selY = Float.NaN; private var selName = ""
    private var lastPx = 0f; private var lastPy = 0f; private var mapGesture = false
    private var focusX = 0f; private var focusY = 0f
    private var swallow = false; private val inviteCard = RaceInviteCard(ink); private var inviteSeen = false
    private val scaleDet = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
            focusX=d.focusX; focusY=d.focusY; return true
        }
        override fun onScale(d: ScaleGestureDetector): Boolean {
            mapCx -= (d.focusX-focusX)/mapScale; mapCy += (d.focusY-focusY)/mapScale
            zoomAt(d.scaleFactor,d.focusX,d.focusY)
            focusX=d.focusX; focusY=d.focusY; return true
        }
    }).apply { isQuickScaleEnabled=false }

    init {
        gui.onFeedback = { if (Settings.vibration) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); com.blazebaal.venice.audio.Audio.ui() }
        // 60 fps while a page scrolls, glides or a finger is down (the GL view is frozen
        // meanwhile, so this is the only work), 30 otherwise. A static settings page used
        // to redraw its whole text layout at 60 fps forever: 4 fps there is plenty for the
        // progress/status lines, and touch invalidates immediately anyway.
        val tick = object : Runnable { override fun run() {
            // (also once when a page was closed from elsewhere, so it doesn't stay painted over the game)
            if (Controls.screen != Screen.NONE || tickScreen != Screen.NONE || inviteCard.on || inviteSeen) invalidate(); inviteSeen = inviteCard.on
            tickScreen = Controls.screen
            postDelayed(this, when {
                gui.gliding || gui.pressed || pageK() < 1f || gui.moneyRolling -> 16L
                Controls.screen == Screen.JOBS || Controls.screen == Screen.PAUSE -> 33L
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
            Screen.SETTINGS -> { settingsReturn = if (from == Screen.SETTINGS || from == Screen.HUD) settingsReturn else from; scrollY = 0f }
            Screen.CREDITS -> creditsReturn = if (from == Screen.CREDITS) creditsReturn else from
            Screen.ONLINE -> onlineReturn = if (from == Screen.ONLINE) onlineReturn else from
            Screen.MAP -> { mapReturn = if (from == Screen.MAP) mapReturn else from; centreMapOnBoat(); selX = Float.NaN }
            Screen.CHARACTER -> if (from != Screen.CHARACTER) charPage.begin()
            Screen.ARMORY -> { armoryReturn = if (from == Screen.ARMORY) armoryReturn else from; com.blazebaal.venice.jobs.Armory.load(context); if (from != Screen.ARMORY) ArmoryView.aboard = false; if (from != Screen.ARMORY) ArmoryView.show(com.blazebaal.venice.jobs.Armory.long ?: com.blazebaal.venice.core.Arm.PISTOL) }
            else -> {}
        }
        if (s != Screen.MAP) MapLayer.dropRegion()
        if (s == Screen.MENU) { Controls.menuContext = true; if (com.blazebaal.venice.jobs.RaceRun.apart) com.blazebaal.venice.jobs.RaceRun.leave() }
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
            Screen.JOBS -> if (jobView == 0 && jobsPage.back()) {} else if (jobView != 0) { jobView = 0; upDef = null; pageT0 = System.nanoTime() } else open(Screen.NONE)
            Screen.DEALER -> dealerPage.back()
            Screen.WORKSHOP -> workshopPage.back()
            Screen.FUEL -> fuelPage.back()
            Screen.STATION -> stationPage.back()
            Screen.ARMORY -> if (!armoryPage.back()) open(armoryReturn)
            Screen.RACE -> if (!racePage.back()) open(Screen.NONE)
            Screen.HUD -> Hud.leaveEditor?.invoke() ?: open(Screen.SETTINGS)
        }
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!GameState.booted) return true
        if (e.actionMasked == MotionEvent.ACTION_DOWN && inviteCard.on) { val k = inviteCard.down(e.x, e.y); if (k > 0) { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); if (k == 2) { jobsPage.leaveLive(); open(Screen.RACE) }; swallow = true; invalidate(); return true } }
        if (swallow) { if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL || e.actionMasked == MotionEvent.ACTION_DOWN) swallow = false; if (e.actionMasked != MotionEvent.ACTION_DOWN) return true }
        if (Controls.screen == Screen.NONE || Controls.screen == Screen.HUD) return false
        if (Controls.screen == Screen.RACE) { if (!racePage.touch(e)) gui.touch(e); invalidate(); return true }
        if (Controls.screen == Screen.MAP) {
            fun ownGesture() {
                if (mapGesture) return
                mapGesture=true
                val cancel=MotionEvent.obtain(e)
                cancel.action=MotionEvent.ACTION_CANCEL
                gui.touch(cancel); cancel.recycle()
                gui.endFrame(); gui.stopFling()
            }
            scaleDet.onTouchEvent(e)
            when(e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastPx=e.x; lastPy=e.y; mapGesture=false; gui.touch(e) }
                MotionEvent.ACTION_POINTER_DOWN -> ownGesture()
                MotionEvent.ACTION_MOVE -> if (e.pointerCount==1 && !scaleDet.isInProgress) {
                    if (mapGesture || hypot(e.x-lastPx,e.y-lastPy)>9*dp) {
                        ownGesture()
                        mapCx-=(e.x-lastPx)/mapScale; mapCy+=(e.y-lastPy)/mapScale
                        lastPx=e.x; lastPy=e.y; clampMap()
                    } else gui.touch(e)
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    ownGesture()
                    val i=if(e.actionIndex==0) 1 else 0
                    lastPx=e.getX(i); lastPy=e.getY(i)
                }
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                    if (!mapGesture) gui.touch(e)
                    mapGesture=false
                }
            }
            invalidate()
            return true
        }
        if (Controls.screen == Screen.JOBS && Controls.menuTaxi && listTouch(e)) { invalidate(); return true }
        if (Controls.screen == Screen.MENU && menuTouch(e)) { invalidate(); return true }
        if (Controls.screen == Screen.CHARACTER && charPage.touch(e)) { invalidate(); return true }
        if (Controls.screen == Screen.DEALER && dealerPage.touch(e)) { invalidate(); return true }
        if (Controls.screen == Screen.WORKSHOP && workshopPage.touch(e)) { invalidate(); return true }
        if (Controls.screen == Screen.ARMORY) { armoryPage.touch(e); invalidate(); return true }
        if (Controls.screen == Screen.STATION) { stationPage.touch(e); invalidate(); return true }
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
            if (sc == Screen.ARMORY && lastScreen == Screen.NONE) armoryReturn = Screen.NONE       // (the rack in the cabin)
            if (sc == Screen.NONE) ArmoryView.aboard = false
            if (sc == Screen.PAUSE) teleportOpen = false
            if (sc == Screen.DEALER) dealerPage.opened()
            if (sc == Screen.WORKSHOP) workshopPage.opened()
            if (sc == Screen.FUEL) fuelPage.opened()
            if (sc == Screen.STATION) stationPage.opened()
            if (sc == Screen.RACE) { racePage.reset(); val q = HudView.raceOpen; if (q.isNotEmpty()) { racePage.openOn(q); HudView.raceOpen = "" } }
            gui.consumeScroll(); lastScreen = sc
            pageT0 = System.nanoTime(); leftScroll = 0f; rightScroll = 0f; upScroll = 0f; if (sc == Screen.JOBS) { jobView = 0; jobsPage.reset() }
        }
        if (sc == Screen.HUD) return; if (sc == Screen.NONE) { if (inviteCard.on) { c = canvas; ink.c = canvas; inviteCard.draw(W, H, dp) }; return }
        c = canvas; ink.c = canvas
        when (sc) {
            Screen.MENU -> drawMenu()
            Screen.PAUSE -> drawPause()
            Screen.SETTINGS -> drawSettings()
            Screen.CREDITS -> drawCredits()
            Screen.MAP -> drawMap()
            Screen.ONLINE -> drawOnline()
            Screen.JOBS -> drawJobs()
            Screen.DEALER -> { dealerPage.draw(c, W, H); postInvalidateOnAnimation() }
            Screen.WORKSHOP -> { workshopPage.draw(c, W, H); postInvalidateOnAnimation() }
            Screen.FUEL -> { fuelPage.draw(c, W, H); postInvalidateOnAnimation() }
            Screen.STATION -> if (ArmoryView.ask) { ArmoryView.ask = false; open(Screen.ARMORY) } else { stationPage.draw(c, W, H); postInvalidateOnAnimation() }
            Screen.ARMORY -> { armoryPage.draw(W, H, m); postInvalidateOnAnimation() }
            Screen.RACE -> { Controls.menuContext = false; racePage.draw(W, H, m, pageK()); if (Controls.screen == Screen.RACE) postInvalidateOnAnimation() }
            Screen.CHARACTER -> charPage.draw(c, W, H) { saved ->
                if (!saved) { afterCharacter = null; open(Screen.MENU) }
                // a name too, the first time (it goes over your boat online); then on to what you were doing
                else if (!Settings.nameChosen) askName { post { if (Settings.nameChosen) finishCharacter() } }
                else finishCharacter()
            }
            else -> {}
        }
        inviteCard.draw(W, H, dp); gui.endFrame()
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
        ink.fill.alpha = 255; ink.fill.shader = LinearGradient(0f, 0f, W * 0.62f, 0f, intArrayOf(Color.argb(205, 5, 8, 13), Color.argb(120, 5, 8, 13), Color.argb(0, 5, 8, 13)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W * 0.62f, H, ink.fill)
        ink.fill.alpha = 255; ink.fill.shader = LinearGradient(0f, H * 0.72f, 0f, H, Color.argb(0, 5, 8, 13), Color.argb(150, 5, 8, 13), Shader.TileMode.CLAMP)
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
        ink.panel(panel, 18 * dp, Theme.EDGE, Color.argb(215, 16, 40, 70), Color.argb(215, 10, 27, 50))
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
        ink.label("Lampo 4.3", cx0 - 1 * dp, m + 38 * dp, 26f, Theme.TEXT, face = Theme.black, spacing = 0.01f)
        // the wallet, top right: what the taxi has earned
        ink.coinPill(cx0 + colW, m + 6 * dp, 32 * dp, gui.rollingMoney(Jobs.cents))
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
            else { com.blazebaal.venice.jobs.StationVisit.wantBack = true; open(Screen.NONE) }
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
    private var listDown = 0; private var listX = 0f; private var listY = 0f
    /** the jobs list: a finger moving sideways on the taxi turns it, up or down it scrolls the page */
    private fun listTouch(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { listDown = if (boatWin.contains(e.x, e.y)) 1 else 0; listX = e.x; listY = e.y; return false }
        if (listDown == 1 && e.actionMasked == MotionEvent.ACTION_MOVE) {
            val ax = abs(e.x - listX); val ay = abs(e.y - listY)
            if (max(ax, ay) > 8 * dp) { listDown = if (ax > ay) 2 else 0
                if (listDown == 2) { val q = MotionEvent.obtain(e); q.action = MotionEvent.ACTION_CANCEL; gui.touch(q); q.recycle(); boatDrag = true; boatLastX = e.x; boatLastT = e.eventTime; Controls.menuBoatDragging = true } }
        }
        return listDown == 2 && menuTouch(e)
    }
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

    // ================================================================ PAGE LAYOUT (every menu page)
    // The same frame everywhere: night-navy backdrop, the title on the left of the top bar with the wallet and a cyan
    // "Fine" on the right; a column of categories on the left (each its own colour), the open one's page on the right
    // under a big coloured banner. Each column scrolls on its own, only under the finger that started on it.
    private val colL = RectF(); private val colR = RectF()
    private var leftScroll = 0f; private var leftH = 0f
    private var pageT0 = 0L
    /** 0..1 since the page opened: banners and cards slide in with it */
    private fun pageK(): Float = ((System.nanoTime() - pageT0) / 1e6f / 320f).coerceIn(0f, 1f)

    /** draws the frame; false when "Fine" was tapped (the page should return at once) */
    private fun frame(title: String, done: String = "Fine", wallet: Boolean = true, backdropAlpha: Int = 245, onDone: () -> Unit): Boolean {
        ink.backdrop(W, H, backdropAlpha)
        if (gui.topBar(title, W, m, done, wallet)) { onDone(); return false }
        val top = m + 50 * dp
        val lw = min(250 * dp, W * 0.30f)
        colL.set(m, top, m + lw, H - m); colR.set(m + lw + 14 * dp, top, W - m, H - m)
        return true
    }

    /** the left column: [n] rows of [rowH], scrolled on its own; calls [row] with each row's rect */
    private fun leftList(n: Int, rowH: Float, d: Float, row: (Int, RectF) -> Unit) {
        val gap = 8 * dp
        leftH = n * (rowH + gap) - gap
        if (gui.startedIn(colL)) leftScroll = (leftScroll + d).coerceIn(min(0f, colL.height() - leftH), 0f)
        else if (leftH <= colL.height()) leftScroll = 0f
        val sv = c.save(); c.clipRect(colL.left - 4 * dp, colL.top - 4 * dp, colL.right + 4 * dp, colL.bottom + 4 * dp)
        for (i in 0 until n) {
            val y = colL.top + leftScroll + i * (rowH + gap)
            if (y + rowH < colL.top - 4 * dp || y > colL.bottom) continue
            // each row slides in a moment after the one above it
            val k = ((pageK() * 1.6f - i * 0.08f)).coerceIn(0f, 1f); val e = 1f - (1f - k) * (1f - k)
            row(i, RectF(colL.left - (1f - e) * 18 * dp, y, colL.right - (1f - e) * 18 * dp, y + rowH))
        }
        c.restoreToCount(sv)
    }

    /** text that always fits: shrunk down to a floor, then cut with an ellipsis, never into the next thing */
    private fun fitLabel(t: String, x: Float, y: Float, maxW: Float, size: Float, color: Int, face: android.graphics.Typeface = Theme.condensed, spacing: Float = 0f) {
        var sz = size
        while (sz > 9.5f && ink.width(t, sz, face, spacing) > maxW) sz -= 0.5f
        while (sz > 6.5f && ink.width(t, sz, face, spacing) > maxW) sz -= 0.25f
        // still too long: narrower letters, never a cut word
        ink.text.textScaleX = min(1f, maxW / max(1f, ink.width(t, sz, face, spacing)))
        ink.label(t, x, y, sz, color, face = face, spacing = spacing); ink.text.textScaleX = 1f
    }

    // ================================================================ JOBS
    // A list of jobs as big coloured cards across the whole screen (three fit; one job for now: the taxi, in taxi
    // yellow), each with its own vehicle live in 3D on the left - your taxi as it is, fit-out, colours, you at the
    // wheel - and its upgrades on the right. Tap the card: the upgrades page, a ladder per part with the pictures.
    private fun stars(v: Float) = if (Jobs.rides == 0) "—" else String.format("%.1f", v).replace('.', ',')
    private var jobView = 0          // 0 the list of jobs, 1 the upgrades (the taxi's, or upDef's), 3 the fish log
    /** the job whose upgrades are open (null: the taxi) */
    private var upDef: com.blazebaal.venice.jobs.JobBook.Def? = null
    private var logScroll = 0f
    private var upTrack = 0
    private var upScroll = 0f
    private var bought = -1; private var boughtT = 0L
    private val holePath = Path()
    private val upImages = HashMap<String, Bitmap?>()
    private fun upImage(name: String): Bitmap? = upImages.getOrPut(name) {
        try { context.assets.open("upgrades/$name.jpg").use { BitmapFactory.decodeStream(it) } } catch (e: Exception) { null }
    }
    private val trackCols = intArrayOf(Theme.C_ORANGE, Theme.C_PURPLE, Theme.C_BLUE, Theme.C_TEAL)
    private val trackIcons = arrayOf("engine", "seat", "shield")

    private var armoryReturn = Screen.JOBS; private val armoryPage by lazy { ArmoryPage(ink, gui).also { p -> p.onClose = { open(armoryReturn) } } }
    private val racePage by lazy { RacePage(context, ink, gui).also { p -> p.onClose = { open(Screen.NONE) }; p.onJobs = { open(Screen.JOBS) }; p.redraw = { postInvalidateOnAnimation() }
        p.onOnline = { com.blazebaal.venice.online.Lobby.publicRoom { r -> if (r != null) post { joinRoom(r); if (!needsCharacter()) open(Screen.RACE) } } } } }
    private val jobsPage by lazy { JobsPage(context, ink, gui).also { p ->
        p.onClose = { Controls.menuBoatRect = IntArray(4); Controls.menuTaxi = false; open(Screen.NONE) }
        p.onUpgrades = { d, t -> upDef = d; jobView = 1; upTrack = t; upScroll = 0f; gui.stopFling(); pageT0 = System.nanoTime() }
        p.onRaces = { p.leaveLive(); if (needsCharacter()) { afterCharacter = { open(Screen.RACE) }; charPage.required = true; open(Screen.CHARACTER) } else open(Screen.RACE) }
        p.onProfile = { Controls.menuBoatRect = IntArray(4); Controls.menuTaxi = false; jobView = 4; logScroll = 0f; gui.stopFling(); pageT0 = System.nanoTime() }
        p.onArmory = { p.leaveLive(); open(Screen.ARMORY) }
        p.onDiary = { jobView = 3; logScroll = 0f; gui.stopFling(); pageT0 = System.nanoTime() } } }
    private fun drawJobs() {
        // the 3D window is set once a frame, never cleared in between (the GL thread read the empty rect now and then:
        // the flicker of the taxi)
        com.blazebaal.venice.SelfTest.jobsCard?.let { jobView = 0; jobsPage.show(it); com.blazebaal.venice.SelfTest.jobsCard = null }
        com.blazebaal.venice.SelfTest.jobsUp?.let { (id, t) -> upDef = com.blazebaal.venice.jobs.JobBook.ALL.firstOrNull { it.id == id }; upTrack = t; jobView = 1; upScroll = 0f; com.blazebaal.venice.SelfTest.jobsUp = null }
        com.blazebaal.venice.SelfTest.jobsAsk?.let { jobsPage.askFor(it); com.blazebaal.venice.SelfTest.jobsAsk = null }
        if (jobView == 1) { Controls.menuBoatRect = IntArray(4); Controls.menuTaxi = false; GameState.jobPeek = upDef?.id ?: "taxi"; drawUpgrades(); return }
        if (jobView == 3) { Controls.menuBoatRect = IntArray(4); Controls.menuTaxi = false; drawFishLog(); return }
        if (jobView == 4) { Controls.menuBoatRect = IntArray(4); Controls.menuTaxi = false; drawProfile(); return }
        // waiting for a race: that is what this button is about now
        if (com.blazebaal.venice.jobs.RaceRun.view.step != com.blazebaal.venice.jobs.RaceRun.Step.NONE) { jobsPage.leaveLive(); open(Screen.RACE); return }
        jobsPage.draw(W, H, m, pageK())
        if (Controls.screen != Screen.JOBS || jobView != 0) return
        val w = jobsPage.live; boatWin.set(w)
        if (w.isEmpty) { Controls.menuBoatRect = IntArray(4); Controls.menuTaxi = false }
        else { Controls.menuBoatRect = intArrayOf(w.left.toInt(), w.top.toInt(), w.right.toInt(), w.bottom.toInt()); Controls.menuTaxi = true }
    }

    /** the profile: the player, every job's numbers and records, the achievements with their progress */
    private fun drawProfile() {
        ink.backdrop(W, H, 245)
        if (gui.topBar("Profilo", W, m, "Indietro")) { jobView = 0; pageT0 = System.nanoTime(); return }
        val P = com.blazebaal.venice.jobs.Profile; val A = com.blazebaal.venice.core.Achievements
        val sn = P.snapshot()
        val area = RectF(m, m + 50 * dp, W - m, H - m)
        val colW = (area.width() - 16 * dp) / 2
        // left: the numbers
        val left = RectF(area.left, area.top, area.left + colW, area.bottom)
        ink.panel(left, 18 * dp)
        var y = left.top + 30 * dp; val x = left.left + 18 * dp; val lw = left.width() - 36 * dp
        ink.label(Settings.playerName.ifEmpty { "Marinaio" }.uppercase(), x, y, 18f, Theme.TEXT, face = Theme.black); y += 22 * dp
        ink.label("Portafoglio: ${Jobs.money()}  ·  barche: ${sn.boats}  ·  assicurazione: ${com.blazebaal.venice.core.Insurance.PLANS[com.blazebaal.venice.core.Insurance.level].name}", x, y, 11f, Theme.TEXT_DIM, face = Theme.condensed); y += 26 * dp
        fun line(a: String, b: String) { fitLabel(a, x, y, lw * 0.62f, 12.5f, Theme.TEXT, Theme.condensedBold); ink.label(b, x + lw, y, 12.5f, Theme.YELLOW, Paint.Align.RIGHT, Theme.black); y += 19 * dp }
        line("Taxi: corse", "${sn.taxiRides} · ${stars(Jobs.averageStars())} ★")
        line("Pesca: pesci · specie", "${sn.fish} · ${sn.species}/${sn.speciesTotal}")
        line("Merci: consegne", "${sn.cargo}")
        line("Idroambulanza: pazienti", "${sn.ambulance}")
        line("Polizia: arresti", "${sn.arrests}")
        line("Traghetto: traversate", "${sn.crossings}")
        y += 6 * dp
        ink.label("GUADAGNI PER LAVORO", x, y, 9f, Theme.TEXT_FAINT, spacing = 0.14f); y += 16 * dp
        for ((n, e) in P.earnings()) line(n, "€ ${String.format(java.util.Locale.ITALY, "%,d", e.roundToInt())}")
        y += 6 * dp
        ink.label("RECORD", x, y, 9f, Theme.TEXT_FAINT, spacing = 0.14f); y += 16 * dp
        val f = com.blazebaal.venice.jobs.JobBook.fishing
        val big = f.best.maxByOrNull { (id, cm) -> if (com.blazebaal.venice.core.FishData.loaded) com.blazebaal.venice.core.FishData.sp(id).grams(cm) else cm }
        line("Pesce più grosso", big?.let { (id, cm) -> "${if (com.blazebaal.venice.core.FishData.loaded) com.blazebaal.venice.core.FishData.sp(id).it else id} ${String.format(java.util.Locale.ITALY, "%.1f", cm)} cm" } ?: "—")
        val bc = com.blazebaal.venice.jobs.TraghettoRun.bestCross
        line("Traversata più rapida", if (bc < 1e6f) "${bc.roundToInt()} s" else "—")
        // right: the achievements
        val right = RectF(area.left + colW + 16 * dp, area.top, area.right, area.bottom)
        val rowH = 56 * dp; val total = A.GOALS.size * (rowH + 8 * dp)
        val d = gui.consumeScroll(); if (gui.startedIn(right)) logScroll = (logScroll + d).coerceIn(min(0f, right.height() - total), 0f)
        val sv = c.save(); c.clipRect(right)
        for ((i, g) in A.GOALS.withIndex()) {
            val r = RectF(right.left, right.top + logScroll + i * (rowH + 8 * dp), right.right, right.top + logScroll + i * (rowH + 8 * dp) + rowH)
            if (r.bottom < right.top || r.top > right.bottom) continue
            val got = g.id in A.unlocked
            ink.panel(r, 16 * dp, if (got) Color.argb(200, 255, 214, 90) else Theme.EDGE)
            ink.ringBadge(r.left + 30 * dp, r.centerY(), 18 * dp, if (got) Theme.C_GOLD else Theme.C_GREY, g.icon)
            fitLabel(g.title, r.left + 58 * dp, r.top + 22 * dp, r.width() - 70 * dp, 14f, if (got) Theme.TEXT else Theme.TEXT_DIM, Theme.black)
            fitLabel(g.text, r.left + 58 * dp, r.top + 38 * dp, r.width() - 70 * dp, 10.5f, Theme.TEXT_DIM, Theme.condensed)
            if (!got) {
                val pg = g.progress(sn)
                val bar = RectF(r.left + 58 * dp, r.bottom - 11 * dp, r.right - 14 * dp, r.bottom - 7 * dp)
                ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(60, 255, 255, 255); c.drawRoundRect(bar, 2 * dp, 2 * dp, ink.fill)
                ink.fill.color = Theme.YELLOW; c.drawRoundRect(RectF(bar.left, bar.top, bar.left + bar.width() * pg, bar.bottom), 2 * dp, 2 * dp, ink.fill)
            }
        }
        c.restoreToCount(sv)
    }

    private val fishCards = HashMap<String, Bitmap?>()
    /** a species from the side, drawn from its model (tools/blender/jobs/fish_cards.py) */
    private fun fishCard(id: String): Bitmap? = fishCards.getOrPut(id) { try { context.assets.open("jobs/fish/${id}_card.webp").use { BitmapFactory.decodeStream(it) } } catch (e: Exception) { null } }
    /** the fish log: every lagoon species, its three names, how many you landed and your record */
    private fun drawFishLog() {
        ink.backdrop(W, H, 245)
        if (gui.topBar("Diario dei pesci", W, m, "Indietro")) { jobView = 0; pageT0 = System.nanoTime(); return }
        val FD = com.blazebaal.venice.core.FishData
        val f = com.blazebaal.venice.jobs.JobBook.fishing
        if (!FD.loaded) { ink.label("Sto aprendo il diario…", W / 2, H / 2, 15f, Theme.TEXT_DIM, Paint.Align.CENTER); return }
        val area = RectF(m, m + 50 * dp, W - m, H - m)
        val cols = if (W > 900 * dp) 3 else 2
        val gap = 10 * dp; val cw = (area.width() - gap * (cols - 1)) / cols; val ch = 118 * dp
        val rows = (FD.species.size + cols - 1) / cols
        val total = rows * (ch + gap)
        val d = gui.consumeScroll(); if (gui.startedIn(area)) logScroll = (logScroll + d).coerceIn(min(0f, area.height() - total), 0f)
        val sv = c.save(); c.clipRect(area)
        val t = (System.nanoTime() / 1e6 % 1e7).toFloat()
        for ((i, sp) in FD.species.withIndex()) {
            val x = area.left + (i % cols) * (cw + gap); val y = area.top + logScroll + (i / cols) * (ch + gap)
            if (y + ch < area.top || y > area.bottom) continue
            val r = RectF(x, y, x + cw, y + ch)
            val got = (f.count[sp.id] ?: 0) > 0
            ink.panel(r, 18 * dp)
            val win = RectF(r.left + 8 * dp, r.top + 8 * dp, r.left + 8 * dp + ch * 1.2f, r.bottom - 8 * dp)
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(110, 4, 30, 44); c.drawRoundRect(win, 12 * dp, 12 * dp, ink.fill)
            if (got) fishCard(sp.id)?.let { b -> val k = min(win.width() * 0.94f / b.width, win.height() * 0.94f / b.height); val dy = 2 * dp * sin(t / 900f + i)
                ink.fill.alpha = 255; ink.fill.shader = null; ink.fill.isFilterBitmap = true
                c.drawBitmap(b, null, RectF(win.centerX() - b.width * k / 2, win.centerY() - b.height * k / 2 + dy, win.centerX() + b.width * k / 2, win.centerY() + b.height * k / 2 + dy), ink.fill) }
            else { ink.label("?", win.centerX(), win.centerY() + 10 * dp, 30f, Color.argb(90, 255, 255, 255), Paint.Align.CENTER, Theme.black) }
            val lx = win.right + 12 * dp; val lw = r.right - 10 * dp - lx
            fitLabel(if (got) sp.it else "Specie da scoprire", lx, r.top + 26 * dp, lw, 15f, Theme.TEXT, Theme.black)
            fitLabel("${sp.sci}  ·  venez. «${sp.ven}»", lx, r.top + 43 * dp, lw, 10.5f, Theme.TEXT_DIM, Theme.condensed)
            val n = f.count[sp.id] ?: 0; val b = f.best[sp.id]
            fitLabel(if (got) "Pescati: $n   ·   record ${String.format(java.util.Locale.ITALY, "%.1f", b ?: 0f)} cm (${String.format(java.util.Locale.ITALY, "%.2f", sp.grams(b ?: 0f) / 1000f)} kg)" else "Taglia ${sp.minCm.roundToInt()}–${sp.maxCm.roundToInt()} cm",
                lx, r.top + 66 * dp, lw, 11.5f, Theme.YELLOW, Theme.condensedBold)
            val zs = FD.zones.filter { z -> z.weights.any { it.first == sp.id } }.joinToString(", ") { it.name }
            fitLabel("Dove: $zs", lx, r.top + 84 * dp, lw, 10f, Theme.TEXT_DIM, Theme.condensed)
            val rule = if (sp.guarded) "protetta, si ributta sempre" else (if (sp.legal > 0f) "minimo ${sp.legal.roundToInt()} cm · " else "") + "oggi € ${String.format(java.util.Locale.ITALY, "%.1f", sp.eurKg * FD.today(sp, System.currentTimeMillis() / 86_400_000L))}/kg"
            val spot = f.where[sp.id]?.let { id -> FD.zones.firstOrNull { it.id == id }?.name }
            fitLabel(rule + (if (got && spot != null) " · il più pesante: $spot" else ""), lx, r.top + 100 * dp, lw, 10f, if (sp.guarded) Theme.TEAL else Theme.TEXT_FAINT, Theme.condensed)
        }
        c.restoreToCount(sv)
    }

    private fun padlock(cx: Float, cy: Float, r: Float) {
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(70, 255, 255, 255); c.drawCircle(cx, cy, r, ink.fill)
        ink.stroke.color = Color.argb(200, 230, 240, 250); ink.stroke.strokeWidth = r * 0.12f
        val b = RectF(cx - r * 0.42f, cy - r * 0.05f, cx + r * 0.42f, cy + r * 0.5f)
        ink.fill.color = Color.argb(200, 230, 240, 250); c.drawRoundRect(b, r * 0.08f, r * 0.08f, ink.fill)
        c.drawArc(RectF(cx - r * 0.28f, cy - r * 0.48f, cx + r * 0.28f, cy + r * 0.12f), 180f, 180f, false, ink.stroke)
        ink.fill.color = Color.argb(160, 16, 40, 70); c.drawCircle(cx, cy + r * 0.2f, r * 0.08f, ink.fill)
    }

    /** the upgrades: the three parts as tabs, and the chosen part's ladder - a picture of each thing, what it is,
     *  what it gives you, and the button for the next one */
    private fun drawUpgrades() {
        ink.backdrop(W, H, 245)
        val JB = com.blazebaal.venice.jobs.JobBook
        val jd = upDef
        // the taxi's ladders or another job's: the same page
        val tracks = jd?.tracks ?: Jobs.TAXI
        fun lvOf(i: Int) = if (jd != null) JB.lv(jd, i) else Jobs.level(i)
        fun itemOf(i: Int) = tracks[i].items[lvOf(i)]
        fun canBuyOf(i: Int) = if (jd != null) JB.canBuy(jd, i) else Jobs.canBuy(i)
        fun buyOf(i: Int) = if (jd != null) JB.buy(jd, i) else Jobs.buy(i)
        val icons = jd?.icons?.toTypedArray() ?: trackIcons
        if (gui.topBar(jd?.title ?: "Taxi d'acqua", W, m, "Indietro")) { jobView = 0; upDef = null; pageT0 = System.nanoTime(); return }
        val k = pageK()
        val top = m + 50 * dp
        // the tabs: one per part, its colour when open
        val tabH = 54 * dp; val gap = 10 * dp
        val tw = (W - 2 * m - (tracks.size - 1) * gap) / tracks.size
        if (upTrack >= tracks.size) upTrack = 0
        for (i in tracks.indices) {
            val r = RectF(m + i * (tw + gap), top, m + i * (tw + gap) + tw, top + tabH)
            val sel = i == upTrack
            if (sel) {
                ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(80, Color.red(trackCols[i]), Color.green(trackCols[i]), Color.blue(trackCols[i]))
                c.drawRoundRect(RectF(r.left - 2 * dp, r.top - 1 * dp, r.right + 2 * dp, r.bottom + 4 * dp), 20 * dp, 20 * dp, ink.fill)
                ink.fill.alpha = 255; ink.fill.shader = LinearGradient(r.left, r.top, r.right, r.bottom, Color.rgb(min(255, Color.red(trackCols[i]) + 40), min(255, Color.green(trackCols[i]) + 40), min(255, Color.blue(trackCols[i]) + 40)),
                    Color.rgb(Color.red(trackCols[i]) * 2 / 3, Color.green(trackCols[i]) * 2 / 3, Color.blue(trackCols[i]) * 2 / 3), Shader.TileMode.CLAMP)
                c.drawRoundRect(r, 18 * dp, 18 * dp, ink.fill); ink.fill.shader = null
                ink.stroke.color = Color.argb(160, 255, 255, 255); ink.stroke.strokeWidth = 1.4f * dp; c.drawRoundRect(r, 18 * dp, 18 * dp, ink.stroke)
            } else ink.panel(r, 18 * dp)
            ink.ringBadge(r.left + 12 * dp + 17 * dp, r.centerY(), 17 * dp, trackCols[i], icons[i])
            val lx = r.left + 56 * dp; val lw = r.right - 12 * dp - lx - 36 * dp
            fitLabel(tracks[i].name, lx, r.centerY() - 1 * dp, lw, 15f, Color.WHITE, Theme.black)
            fitLabel(itemOf(i).name, lx, r.centerY() + 15 * dp, lw, 10.5f, if (sel) Color.argb(230, 255, 255, 255) else Theme.TEXT_DIM, Theme.condensedBold)
            ink.label("${lvOf(i)}/${tracks[i].items.size - 1}", r.right - 14 * dp, r.centerY() + 5 * dp, 13f, Color.WHITE, Paint.Align.RIGHT, Theme.black)
            if (gui.tapped(r) && !sel) { upTrack = i; upScroll = 0f; gui.stopFling(); pageT0 = System.nanoTime() - 100_000_000L }
        }
        // the ladder
        val area = RectF(m, top + tabH + 14 * dp, W - m, H - m)
        val tr = tracks[upTrack]
        val rowH = min(116 * dp, max(100 * dp, area.height() / 2.4f)); val rg = 10 * dp
        val total = tr.items.size * (rowH + rg) - rg
        val d = gui.consumeScroll()
        if (gui.startedIn(area)) upScroll = (upScroll + d).coerceIn(min(0f, area.height() - total), 0f)
        val sv = c.save(); c.clipRect(area.left - 4 * dp, area.top, area.right + 4 * dp, area.bottom + 4 * dp)
        val have = lvOf(upTrack)
        for ((i, it) in tr.items.withIndex()) {
            val e = ((k * 1.7f - i * 0.12f).coerceIn(0f, 1f)).let { 1f - (1f - it) * (1f - it) }
            val y = area.top + upScroll + i * (rowH + rg) + (1f - e) * 26 * dp
            if (y + rowH < area.top || y > area.bottom) continue
            val r = RectF(area.left, y, area.right, y + rowH)
            val fitted = i <= have; val nextOne = i == have + 1; val current = i == have
            val col = trackCols[upTrack]
            ink.panel(r, 20 * dp, if (current) Color.argb(200, Color.red(col), Color.green(col), Color.blue(col)) else if (nextOne) Color.argb(140, 255, 214, 90) else Theme.EDGE)
            // the picture
            val iw = rowH * 1.33f - 20 * dp
            val ir = RectF(r.left + 10 * dp, r.top + 10 * dp, r.left + 10 * dp + iw, r.bottom - 10 * dp)
            val bmp = upImage(it.image)
            val s2 = c.save(); ink.path.reset(); ink.path.addRoundRect(ir, 14 * dp, 14 * dp, Path.Direction.CW); c.clipPath(ink.path)
            if (bmp != null) {
                val sa = bmp.width.toFloat() / bmp.height; val da = ir.width() / ir.height()
                val src = if (sa > da) { val w2 = (bmp.height * da).toInt(); Rect((bmp.width - w2) / 2, 0, (bmp.width + w2) / 2, bmp.height) } else { val h2 = (bmp.width / da).toInt(); Rect(0, (bmp.height - h2) / 2, bmp.width, (bmp.height + h2) / 2) }
                c.drawBitmap(bmp, src, ir, ink.bmp)
            } else {
                ink.fill.style = Paint.Style.FILL; ink.fill.alpha = 255; ink.fill.shader = LinearGradient(0f, ir.top, 0f, ir.bottom, Color.rgb(24, 52, 90), Color.rgb(8, 20, 40), Shader.TileMode.CLAMP); c.drawRect(ir, ink.fill); ink.fill.shader = null
                ink.ringBadge(ir.centerX(), ir.centerY(), ir.height() * 0.28f, col, icons[upTrack])
            }
            if (!fitted && !nextOne) { ink.fill.color = Color.argb(120, 6, 14, 28); c.drawRect(ir, ink.fill) }
            c.restoreToCount(s2)
            ink.stroke.color = Color.argb(60, 255, 255, 255); ink.stroke.strokeWidth = 1 * dp; c.drawRoundRect(ir, 14 * dp, 14 * dp, ink.stroke)
            // the words
            val bw = 150 * dp
            val tx = ir.right + 16 * dp; val tw2 = r.right - 14 * dp - bw - 12 * dp - tx
            fitLabel(it.name, tx, r.top + 24 * dp, tw2, 17f, Theme.TEXT, Theme.black)
            fitLabel(it.maker + "  ·  " + it.desc, tx, r.top + 40 * dp, tw2, 11.5f, Theme.TEXT_DIM, Theme.condensed)
            // what it gives, against what is fitted now: a bar per figure, the gain in green (a loss of something bad too)
            val gs = com.blazebaal.venice.jobs.JobGains.of(jd?.id ?: "taxi", upTrack).take(((r.bottom - r.top - 54 * dp) / (13 * dp)).toInt().coerceIn(1, 4))
            for ((q, g) in gs.withIndex()) {
                val gy = r.bottom - 11 * dp - (gs.size - 1 - q) * 13 * dp
                val lw = min(118 * dp, tw2 * 0.36f); fitLabel(g.label, tx, gy, lw - 6 * dp, 10.5f, Theme.TEXT_DIM, Theme.condensedBold)
                val txt = if (fitted) g.text(i) else "${g.text(have)} → ${g.text(i)}"; val vw = tw2 * 0.34f
                val b = RectF(tx + lw, gy - 7 * dp, tx + tw2 - vw - 8 * dp, gy - 1 * dp)
                ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(50, 255, 255, 255); c.drawRoundRect(b, 3 * dp, 3 * dp, ink.fill)
                val was = g.bar(have).coerceIn(0.02f, 1f); val now = g.bar(i).coerceIn(0.02f, 1f)
                if (!fitted) { ink.fill.color = Color.rgb(80, 220, 140); c.drawRoundRect(RectF(b.left, b.top, b.left + b.width() * max(was, now), b.bottom), 3 * dp, 3 * dp, ink.fill) }
                ink.fill.color = if (fitted) col else Color.rgb(226, 234, 244); c.drawRoundRect(RectF(b.left, b.top, b.left + b.width() * (if (fitted) now else min(was, now)), b.bottom), 3 * dp, 3 * dp, ink.fill)
                fitLabel(txt, b.right + 8 * dp, gy, vw, 11f, if (fitted) Theme.TEXT else Color.rgb(150, 240, 185), Theme.condensedBold)
            }
            // the button: fitted / buy the next one / locked behind the one before
            val br = RectF(r.right - 14 * dp - bw, r.centerY() - 23 * dp, r.right - 14 * dp, r.centerY() + 23 * dp)
            when {
                current -> {
                    ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(60, 48, 178, 118); c.drawRoundRect(br, 24 * dp, 24 * dp, ink.fill)
                    ink.stroke.color = Color.rgb(80, 210, 150); ink.stroke.strokeWidth = 1.4f * dp; c.drawRoundRect(br, 24 * dp, 24 * dp, ink.stroke)
                    ink.label("✓  MONTATO", br.centerX(), br.centerY() + 4.5f * dp, 12f, Color.rgb(120, 230, 170), Paint.Align.CENTER, Theme.black, 0.04f)
                }
                fitted -> ink.label("SUPERATO", br.centerX(), br.centerY() + 4 * dp, 10.5f, Theme.TEXT_FAINT, Paint.Align.CENTER, spacing = 0.12f)
                nextOne -> {
                    val can = canBuyOf(upTrack)
                    val tapped = gui.button(br, "", if (can) 1 else 0)
                    val pt = String.format(java.util.Locale.ITALY, "%,d", it.price)
                    val pw = ink.width(pt, 17f, Theme.black)
                    val cx0 = br.centerX() - (pw + 24 * dp) / 2
                    ink.coin(cx0 + 9 * dp, br.centerY() - 6 * dp, 9 * dp)
                    ink.label(pt, cx0 + 24 * dp, br.centerY(), 17f, if (can) Theme.INK else Theme.TEXT_DIM, face = Theme.black)
                    ink.label(if (can) "COMPRA" else "SERVONO SOLDI", br.centerX(), br.bottom - 9 * dp, 8.5f, if (can) Color.argb(180, 12, 16, 24) else Theme.TEXT_FAINT, Paint.Align.CENTER, spacing = 0.1f)
                    if (tapped && can) { buyOf(upTrack); com.blazebaal.venice.audio.Audio.ui(); bought = i; boughtT = System.nanoTime() }
                    else if (tapped) Events.post("SERVONO ALTRI € ${String.format(java.util.Locale.ITALY, "%,d", it.price - (Jobs.cents / 100).toInt())}", Events.WARN)
                }
                else -> {
                    ink.panel(br, 24 * dp, Color.argb(40, 255, 255, 255), Color.argb(120, 16, 40, 70), Color.argb(120, 10, 27, 50))
                    padlock(br.left + 22 * dp, br.centerY(), 12 * dp)
                    val pt = String.format(java.util.Locale.ITALY, "%,d", it.price)
                    ink.coin(br.left + 46 * dp, br.centerY(), 7 * dp)
                    ink.label(pt, br.left + 58 * dp, br.centerY() + 5 * dp, 13f, Theme.TEXT_FAINT, face = Theme.black)
                }
            }
            // just bought: sparks round the picture and a flash
            if (bought == i) {
                val bt = (System.nanoTime() - boughtT) / 1e9f
                if (bt < 1.0f) {
                    ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(((1f - bt) * 120).toInt(), 255, 236, 160); c.drawRoundRect(r, 20 * dp, 20 * dp, ink.fill)
                    for (q in 0 until 16) {
                        val a = q * PI.toFloat() / 8f + 0.2f; val rr = (30 + 90 * bt) * dp
                        ink.fill.color = Color.argb(((1f - bt) * 255).toInt(), 255, 214, 90)
                        c.drawCircle(ir.centerX() + cos(a) * rr, ir.centerY() + sin(a) * rr * 0.6f, (3.6f - 2.4f * bt) * dp, ink.fill)
                    }
                } else bought = -1
            }
        }
        c.restoreToCount(sv)
    }

    // ================================================================ PAUSE
    private var pauseSel = -1
    private fun drawPause() {
        if (!frame("Pausa", "Riprendi", backdropAlpha = 215) { open(Screen.NONE) }) return
        val d = gui.consumeScroll()
        class Item(val label: String, val sub: String, val icon: String, val color: Int)
        val taxi = GameState.taxiOn || com.blazebaal.venice.jobs.JobBook.active != null
        val racing = com.blazebaal.venice.jobs.RaceRun.let { it.view.step == com.blazebaal.venice.jobs.RaceRun.Step.RACE || it.view.step == com.blazebaal.venice.jobs.RaceRun.Step.COUNT }
        val items = listOf(
            Item("Mappa", "Scegli dove andare", "map", Theme.C_GREEN),
            Item(if (com.blazebaal.venice.jobs.RaceRun.view.step == com.blazebaal.venice.jobs.RaceRun.Step.NONE) "Lavori e gare" else "La tua gara", com.blazebaal.venice.jobs.JobBook.active?.let { a -> "In servizio: " + (com.blazebaal.venice.jobs.JobBook.ALL.firstOrNull { it.id == a }?.title ?: "Taxi d'acqua") } ?: "Sei lavori, sei barche", "jobs", Theme.C_GOLD),
            Item("Riporta in acqua", "Se ti sei incastrato", "water", Theme.C_TEAL),
            if (racing) Item("Abbandona la gara", "Torni in laguna, dov'eri prima", "exit", Theme.C_PURPLE) else Item("Teletrasporto", if (taxi) "Non durante il turno" else "In un attimo altrove", "teleport", Theme.C_PURPLE),
            Item("Impostazioni", "Grafica, comandi, audio", "cog", Theme.C_BLUE),
            Item(if (Settings.online) "Online · invita" else "Gioca online", "Laguna pubblica e amici", "globe", Theme.C_PINK),
            Item("Crediti", "Chi ha fatto il gioco", "star", Theme.C_ORANGE),
            Item("Menu principale", "Esci dal giro", "exit", Theme.C_GREY))
        leftList(items.size, 54 * dp, d) { i, r ->
            val it = items[i]
            if (gui.navItem(r, it.label, it.icon, it.color, pauseSel == i || (i == 3 && teleportOpen), it.sub)) when (i) {
                0 -> open(Screen.MAP)
                1 -> open(Screen.JOBS)
                2 -> { Controls.requestRespawn = true; open(Screen.NONE) }
                3 -> if (racing) { teleportOpen = false; com.blazebaal.venice.jobs.RaceRun.leave(); open(Screen.NONE) } else if (taxi) Events.post("NIENTE TELETRASPORTO IN TURNO", Events.WARN) else { teleportOpen = !teleportOpen; rightScroll = 0f }
                4 -> open(Screen.SETTINGS)
                5 -> { scrollY = 0f; open(Screen.ONLINE) }
                6 -> open(Screen.CREDITS)
                7 -> open(Screen.MENU)
            }
        }
        if (teleportOpen) drawTeleport(colR, d) else drawTripCard(colR)
    }
    private var rightScroll = 0f

    private fun drawTripCard(r: RectF) {
        val k = pageK()
        val bh = min(124 * dp, r.height() * 0.4f)
        val dd = GameState.distanceM
        ink.banner(RectF(r.left, r.top, r.right, r.top + bh), Theme.C_TEAL, "Il tuo giro", Places.nameAt(GameState.x, GameState.y, GameState.lat0, GameState.lon0),
            if (GameState.taxiOn) "Turno taxi: ${GameState.taxiRides} corse, € ${String.format("%.2f", GameState.taxiEarned).replace('.', ',')}" else "Venezia, in scala 1:1",
            listOf(Triple("water", if (dd < 1000f) "${dd.roundToInt()} m" else String.format("%.1f km", dd / 1000f).replace('.', ','), "distanza"),
                Triple("bolt", "${Settings.speed(GameState.topSpeedKmh).roundToInt()} ${Settings.speedLabel().lowercase()}", "vel. max"),
                Triple("play", String.format("%d:%02d", (GameState.tripSeconds / 60).toInt(), (GameState.tripSeconds % 60).toInt()), "tempo")), "boat", k)
        var y = r.top + bh + 12 * dp
        // the weather, now, in Venice
        val wc = RectF(r.left, y, r.right, y + 66 * dp)
        if (wc.bottom <= r.bottom) {
            ink.panel(wc, 18 * dp)
            ink.ringBadge(wc.left + 34 * dp, wc.centerY(), 20 * dp, Theme.C_BLUE, "cloud")
            ink.label("${Weather.temperature.roundToInt()}° · ${Weather.label()}", wc.left + 64 * dp, wc.top + 30 * dp, 16f, Theme.TEXT, face = Theme.black)
            fitLabel(if (Weather.live) "Meteo reale · vento ${Weather.windKmh.roundToInt()} km/h da ${compass(Weather.windDirDeg)}" else "Meteo reale: in attesa di connessione",
                wc.left + 64 * dp, wc.top + 50 * dp, wc.width() - 80 * dp, 11f, Theme.TEXT_DIM)
            y = wc.bottom + 10 * dp
        }
        val tip = RectF(r.left, y, r.right, y + 66 * dp)
        if (tip.bottom <= r.bottom) {
            ink.panel(tip, 18 * dp)
            ink.ringBadge(tip.left + 34 * dp, tip.centerY(), 20 * dp, Theme.C_GREEN, "info")
            ink.label("Trim", tip.left + 64 * dp, tip.top + 28 * dp, 15f, Theme.TEXT, face = Theme.black)
            fitLabel("Giù per partire e virare stretto, poi alzalo fino alla banda verde: massima velocità.", tip.left + 64 * dp, tip.top + 48 * dp, tip.width() - 80 * dp, 11f, Theme.TEXT_DIM)
        }
    }

    private fun drawTeleport(r: RectF, d: Float) {
        val bh = min(96 * dp, r.height() * 0.3f)
        ink.banner(RectF(r.left, r.top, r.right, r.top + bh), Theme.C_PURPLE, "Teletrasporto", "Dove vuoi andare?", "La barca riparte in acqua accanto al luogo scelto.", emptyList(), "teleport", pageK())
        val area = RectF(r.left, r.top + bh + 12 * dp, r.right, r.bottom)
        val list = MapLayer.named().filter { it.kind == 1 }
        val cols = 2; val gap = 8 * dp
        val bw = (area.width() - gap) / cols; val rowH = 44 * dp
        val total = ((list.size + 1) / 2) * (rowH + gap)
        if (gui.startedIn(area)) rightScroll = (rightScroll + d).coerceIn(min(0f, area.height() - total), 0f)
        val sv = c.save(); c.clipRect(area)
        for ((i, p) in list.withIndex()) {
            val x = area.left + (i % cols) * (bw + gap); val y = area.top + rightScroll + (i / cols) * (rowH + gap)
            if (y + rowH < area.top || y > area.bottom) continue
            if (gui.button(RectF(x, y, x + bw, y + rowH), p.name.uppercase(), 0, "pin")) { Controls.teleportName = p.name; Controls.teleportX = p.x; Controls.teleportY = p.y; open(Screen.NONE) }
        }
        c.restoreToCount(sv)
    }

    // ================================================================ SETTINGS
    private val tabs = listOf("Grafica", "Controlli", "Audio", "HUD e mappa", "Meteo e mondo", "Archivio", "Info")
    private val tabSubs = listOf("Qualità, distanza, risoluzione", "Timone, camera, tasti", "Volumi e suoni", "Cosa vedi mentre guidi", "Meteo reale, ora, vaporetti", "Città salvata sul telefono", "Versione e crediti")
    private val tabIcons = listOf("camera", "boat", "sound", "map", "cloud", "box", "info")
    private val tabCols = listOf(Theme.C_BLUE, Theme.C_ORANGE, Theme.C_PURPLE, Theme.C_GREEN, Theme.C_TEAL, Theme.C_GOLD, Theme.C_GREY)

    private fun drawSettings() {
        if (!frame("Impostazioni", wallet = false, backdropAlpha = if (settingsReturn == Screen.MENU) 235 else 215) { Settings.save(context); open(settingsReturn) }) return
        val dsc = gui.consumeScroll()
        leftList(tabs.size, 54 * dp, dsc) { i, r ->
            if (gui.navItem(r, tabs[i], tabIcons[i], tabCols[i], i == tab, tabSubs[i]) && i != tab) { tab = i; scrollY = 0f; gui.stopFling(); pageT0 = System.nanoTime() - 120_000_000L }
        }
        // the open section: its banner, then the options in a card that scrolls by itself
        val bh = min(86 * dp, colR.height() * 0.26f)
        ink.banner(RectF(colR.left, colR.top, colR.right, colR.top + bh), tabCols[tab], "Impostazioni", tabs[tab], tabSubs[tab], emptyList(), tabIcons[tab], pageK())
        val panel = RectF(colR.left, colR.top + bh + 12 * dp, colR.right, colR.bottom)
        ink.panel(panel, 20 * dp)
        if (!gui.isDraggingSlider && gui.startedIn(panel)) {
            val lo = min(0f, panel.height() - contentH - 24 * dp)
            scrollY = (scrollY + dsc).coerceIn(lo, 0f)
            if (scrollY <= lo || scrollY >= 0f) gui.stopFling()
        }
        val save = c.save(); c.clipRect(panel)
        var y = panel.top + 6 * dp + scrollY
        val x = panel.left + 20 * dp; val w = panel.width() - 40 * dp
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
    private fun section(x: Float, y: Float, t: String): Float {
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.ACCENT; c.drawRoundRect(RectF(x, y + 21 * dp, x + 3 * dp, y + 32 * dp), 1.5f * dp, 1.5f * dp, ink.fill)
        ink.label(t, x + 10 * dp, y + 31 * dp, 10.5f, Theme.ACCENT, spacing = 0.18f); return y + 40 * dp
    }

    private fun graphics(x: Float, y0: Float, w: Float): Float {
        var y = section(x, y0, "QUALITÀ")
        val mode = gui.segmented(row(x, y, w, "Grafica", if (Settings.simple) "Semplice: acqua leggera, niente riflessi calcolati, niente ombre: per telefoni meno potenti" else "Realistica: acqua simulata, riflessi, ombre, luci HDR"),
            listOf("Realistica", "Semplice"), if (Settings.simple) 1 else 0)
        if ((mode == 1) != Settings.simple) Settings.applyMode(mode == 1)
        y += ROW
        val q = gui.segmented(row(x, y, w, "Preimpostazione", "Imposta tutto il resto in un colpo"), listOf("Prestazioni", "Bilanciata", "Qualità", "Ultra"), Settings.quality)
        if (q != Settings.quality) Settings.applyPreset(q)
        y += ROW
        val costs=com.blazebaal.venice.Bench.localCosts
        if (costs.isNotEmpty()) {
            y=section(x,y,"ULTIMO TEST · TEMPI CPU DEL RENDERER")
            for (line in costs) {
                ink.label(line,x+10*dp,y+14*dp,11f,Theme.TEXT)
                y+=20*dp
            }
        }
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
        val ri = gui.segmented(row(x, y, w, "Risoluzione", if (Settings.resolution == 0) "Automatica: la più adatta a questo telefono, scende solo se servono FPS" else if (Settings.simple) "Sempre al ${Settings.resolution}%, non scende mai" else "Al massimo ${Settings.resolution}%: scende fino al ${(Settings.minScale() * 100).roundToInt()}% se servono FPS"),
            listOf("Auto", "70%", "85%", "100%"), resOpts.indexOf(Settings.resolution).coerceAtLeast(0))
        Settings.resolution = resOpts[ri]
        y += ROW
        val fpsOpts = listOf(30, 60, 90, 120)
        Settings.fpsTarget = fpsOpts[gui.segmented(row(x, y, w, "Fotogrammi al secondo", "Più alto = meno risoluzione dinamica"), fpsOpts.map { "$it" }, fpsOpts.indexOf(Settings.fpsTarget).let { if (it < 0) 1 else it })]
        y += ROW
        Settings.sharpen = gui.slider("sh", row(x, y, w, "Nitidezza", "${(Settings.sharpen * 100).roundToInt()}%"), Settings.sharpen, 0f, 1f, 0.05f)
        y += ROW
        Settings.shadows = gui.toggle(row(x, y, w, "Ombre della città", "Ombre del sole su case e canali"), Settings.shadows); y += ROW
        Settings.reflections = gui.toggle(row(x, y, w, "Riflessi sull'acqua", "Palazzi riflessi nei canali"), Settings.reflections); y += ROW
        Settings.bloom = gui.toggle(row(x, y, w, "Bagliore (bloom)", "Riflessi del sole che brillano"), Settings.bloom); y += ROW
        Settings.colorGrade = gui.toggle(row(x, y, w, "Colori dell'ora del giorno", "Caldo al tramonto, blu all'imbrunire, più grigio con la pioggia · nessun costo"), Settings.colorGrade); y += ROW
        Settings.wetStone = gui.toggle(row(x, y, w, "Pietra bagnata", "Con la pioggia la pietra diventa scura e lucida, e i lampioni ci si specchiano"), Settings.wetStone); y += ROW
        Settings.wetWater = gui.toggle(row(x, y, w, "Pioggia sull'acqua", if (Settings.simple) "Con la pioggia i riflessi nei canali si sfocano" else "Cerchi delle gocce vicino alla barca, riflessi sfocati più lontano"), Settings.wetWater); y += ROW
        Settings.dither = gui.toggle(row(x, y, w, "Sfumature senza gradini", "Una grana invisibile che toglie le bande dal cielo scuro e dalla nebbia"), Settings.dither); y += ROW
        if (!Settings.simple) {
            Settings.canalLight = gui.toggle(row(x, y, w, "Luce dei canali", "Il sole riflesso dall'acqua che balla sui muri e sotto i ponti, le ombre delle nuvole sulla città"), Settings.canalLight); y += ROW
            Settings.eye = gui.toggle(row(x, y, w, "L'occhio si abitua alla luce", "Sotto un ponte l'immagine si schiarisce; uscendo al sole abbaglia un attimo"), Settings.eye); y += ROW
            val hs = com.blazebaal.venice.render.HdrScreen
            val hdr = gui.toggle(row(x, y, w, "Schermo HDR (prova)", if (!hs.can) "Questo telefono non può: serve uno schermo HDR e Android 15"
                else if (Settings.hdrScreen != hs.asked) "Cambia appena torni al menu principale" else if (hs.failed && !Settings.hdrScreen) "Su questo telefono non è partito: l'ho spento"
                else if (hs.asked && !hs.live) "Questo telefono non lo permette ai giochi" else "Sole, riflessi e lampioni più luminosi del bianco · consuma di più"), Settings.hdrScreen)
            if (hs.can) Settings.hdrScreen = hdr; y += ROW
        }
        Settings.showFps = gui.toggle(row(x, y, w, "Mostra FPS", "Contatore in alto a sinistra"), Settings.showFps); y += ROW
        y = section(x, y, "DENTRO LE STAZIONI"); run { val g0 = 8 * dp; val b0 = (w - g0) / 2f; for ((i, st) in com.blazebaal.venice.core.Station.sites.withIndex()) if (gui.button(RectF(x + i * (b0 + g0), y, x + i * (b0 + g0) + b0, y + 44 * dp), if (i == 0) "Comando (Tronchetto)" else "Commissariato San Marco")) { com.blazebaal.venice.jobs.StationVisit.wantTest = st; open(Screen.NONE) }; y += 58 * dp }
        if (com.blazebaal.venice.jobs.PoliceRun.on) {
            // on a police shift: each thing by itself, at once, to look at it on this phone
            y = section(x, y, "PROVE POLIZIA"); val ts = com.blazebaal.venice.jobs.PoliceRun.TESTS; val g = 8 * dp; val bw = (w - g) / 2f; val bh = 44 * dp
            for ((i, t) in ts.withIndex()) { val r = RectF(x + (i % 2) * (bw + g), y + (i / 2) * (bh + g), x + (i % 2) * (bw + g) + bw, y + (i / 2) * (bh + g) + bh); if (gui.button(r, t.second.uppercase(), if (t.first == "ferma") 0 else 1)) { com.blazebaal.venice.jobs.PoliceRun.test = t.first; Settings.showFps = true; open(Screen.NONE) } }
            y += (ts.size + 1) / 2 * (bh + g) + 6 * dp
        }
        return y
    }

    private fun controls(x: Float, y0: Float, w: Float): Float {
        var y = section(x, y0, "GUIDA")
        Settings.steerMode = gui.segmented(row(x, y, w, "Sterzo", when (Settings.steerMode) { 0 -> "Trascina il timone: sterzata progressiva"; 1 -> "Due frecce: tutto a destra o a sinistra"; else -> "Volante: giralo, si ferma a 90° per lato" }), listOf("Timone", "Frecce", "Volante"), Settings.steerMode)
        Settings.analogSteering = Settings.steerMode != 1
        y += ROW
        Settings.steerSensitivity = gui.slider("ss", row(x, y, w, "Sensibilità sterzo", "${(Settings.steerSensitivity * 100).roundToInt()}%"), Settings.steerSensitivity, 0.5f, 1.5f, 0.05f); y += ROW
        Settings.cameraSensitivity = gui.slider("cs", row(x, y, w, "Sensibilità telecamera", "${(Settings.cameraSensitivity * 100).roundToInt()}%"), Settings.cameraSensitivity, 0.4f, 2f, 0.1f); y += ROW
        Settings.shake = gui.slider("shk", row(x, y, w, "Scosse della visuale", "Onde, urti, rinculo · ${(Settings.shake * 100).roundToInt()}%"), Settings.shake, 0f, 1f, 0.1f); y += ROW
        Settings.flashes = gui.slider("fls", row(x, y, w, "Lampi", "Spari ed esplosioni · ${(Settings.flashes * 100).roundToInt()}%"), Settings.flashes, 0f, 1f, 0.1f); y += ROW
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
        Settings.volEngine = gui.slider("ve", row(x, y, w, "Motori", "Il tuo, e quelli delle altre barche · ${(Settings.volEngine * 100).roundToInt()}%"), Settings.volEngine, 0f, 1f, 0.05f); y += ROW
        Settings.volVoice = gui.slider("vr", row(x, y, w, "Voci e radio", "Centrale, collega, chi incontri · ${(Settings.volVoice * 100).roundToInt()}%"), Settings.volVoice, 0f, 1f, 0.05f); y += ROW
        Settings.volSfx = gui.slider("vx", row(x, y, w, "Effetti", "Urti, ormeggio, cime, armi, pesca, elicottero · ${(Settings.volSfx * 100).roundToInt()}%"), Settings.volSfx, 0f, 1f, 0.05f); y += ROW
        Settings.volAmbience = gui.slider("va", row(x, y, w, "Ambiente", "Città, gente, gabbiani, campane, pioggia · ${(Settings.volAmbience * 100).roundToInt()}%"), Settings.volAmbience, 0f, 1f, 0.05f); y += ROW
        Settings.volWater = gui.slider("vw", row(x, y, w, "Acqua", "Onde e schizzi contro la barca · ${(Settings.volWater * 100).roundToInt()}%"), Settings.volWater, 0f, 1f, 0.05f); y += ROW
        Settings.volMusic = gui.slider("vm2", row(x, y, w, "Musica", "Ancora nessuna: il canale è pronto · ${(Settings.volMusic * 100).roundToInt()}%"), Settings.volMusic, 0f, 1f, 0.05f); y += ROW
        y = section(x, y, "NEI DETTAGLI")
        Settings.volSiren = gui.slider("vsi", row(x, y, w, "Sirene", "Polizia e soccorsi · ${(Settings.volSiren * 100).roundToInt()}%"), Settings.volSiren, 0f, 1f, 0.05f); y += ROW
        Settings.volTraffic = gui.slider("vt", row(x, y, w, "Altre barche", "Vaporetti, barche, trombe · ${(Settings.volTraffic * 100).roundToInt()}%"), Settings.volTraffic, 0f, 1f, 0.05f); y += ROW
        y = section(x, y, "MENU")
        val prevClick = Settings.clickSound
        Settings.clickSound = gui.stepper(row(x, y, w, "Suono dei tasti", "Il clic dei pulsanti nei menu"), listOf("Nessuno", "Tic", "Pop", "Campanella", "Legno", "Goccia"), Settings.clickSound); y += ROW
        if (Settings.clickSound != prevClick) com.blazebaal.venice.audio.Audio.ui()          // hear it right away
        Settings.volUi = gui.slider("vu", row(x, y, w, "Volume dei tasti", "${(Settings.volUi * 100).roundToInt()}%"), Settings.volUi, 0f, 1f, 0.05f); y += ROW
        ink.label("Registrazioni vere, mescolate in tempo reale: nove motori, l'acqua, la città. Autori e licenze nei crediti.", x, y + 22 * dp, 11.5f, Theme.TEXT_DIM, face = Theme.condensed)
        return y + 34 * dp
    }

    private fun hud(x: Float, y0: Float, w: Float): Float {
        var y = section(x, y0, "HUD")
        if (gui.button(row(x, y, w, "Personalizza HUD", (if (Hud.layout.touched) "La tua disposizione" else Hud.layout.preset.label) + (if (Hud.layout.left) " · mancino" else "") + ": sposta, ingrandisci, nascondi ogni comando"), "APRI", 1)) { Settings.save(context); open(Screen.HUD); return y + ROW }; y += ROW
        Settings.speedUnit = gui.segmented(row(x, y, w, "Unità di velocità"), listOf("km/h", "nodi", "mph"), Settings.speedUnit); y += ROW
        Settings.hudScale = gui.slider("hs", row(x, y, w, "Dimensione HUD", "${(Settings.hudScale * 100).roundToInt()}%"), Settings.hudScale, 0.8f, 1.25f, 0.05f); y += ROW
        y = section(x, y, "MINIMAPPA")
        Settings.minimapNorthUp = gui.segmented(row(x, y, w, "Orientamento"), listOf("Ruota con la barca", "Nord in alto"), if (Settings.minimapNorthUp) 1 else 0) == 1; y += ROW
        Settings.mapSatellite = gui.toggle(row(x, y, w, "Satellite sulla mappa", "Foto aeree online; se una tessera manca resta visibile la mappa offline"), Settings.mapSatellite); y += ROW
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
        run {
            val IN = com.blazebaal.venice.core.Insurance
            val plans = IN.PLANS
            val pick = gui.segmented(row(x, y, w, "Assicurazione della barca", plans[IN.level].blurb + (if (IN.level < 2) " · prossima: € ${String.format(java.util.Locale.ITALY, "%,d", plans[IN.level + 1].price)}" else "")),
                listOf("Nessuna", "RC e recupero", "Kasko"), IN.level)
            if (pick != IN.level) {
                if (pick < IN.level) { IN.level = pick; Settings.save(context) }
                else if (Jobs.spend(plans[pick].price * 100L)) { IN.level = pick; Settings.save(context); Events.post("ASSICURAZIONE: ${plans[pick].name.uppercase()}", Events.GOOD, "pagati € ${plans[pick].price}", cooldownMs = 0) }
                else Events.post("SERVONO € ${String.format(java.util.Locale.ITALY, "%,d", plans[pick].price)}", Events.WARN, cooldownMs = 0)
            }
            y += ROW
        }
        Settings.tutorial = gui.toggle(row(x, y, w, "Tutorial e suggerimenti", "I primi passi e un consiglio la prima volta che serve"), Settings.tutorial); y += ROW
        if (gui.button(RectF(x, y + 6 * dp, x + 220 * dp, y + 42 * dp), "Rivedi il tutorial", 0)) {
            com.blazebaal.venice.core.Tutorial.restart(); Settings.tutorial = true
            context.getSharedPreferences("venice", android.content.Context.MODE_PRIVATE).edit().putString("tutorialSteps", "").apply(); Settings.save(context)
            Events.post("TUTORIAL DA CAPO", Events.GOOD, cooldownMs = 0)
        }
        y += ROW
        Settings.easyMoor = gui.toggle(row(x, y, w, "Ormeggio facile", "Perdona la velocità e i piccoli urti. La barca va comunque messa parallela alla riva"), Settings.easyMoor); com.blazebaal.venice.core.Mooring.easy = Settings.easyMoor; y += ROW
        run { val F = com.blazebaal.venice.core.Fuel; val on = gui.toggle(row(x, y, w, "Suggerimenti carburante", "Con la riserva: freccia e segnale sul distributore più vicino"), F.hints); if (on != F.hints) F.hintsOn(on) }; y += ROW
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
        if (gui.button(row(x, y, w, "Prova prestazioni", "Due minuti: la barca va da sola nei posti più pesanti. C'è anche quella completa"), "INIZIA", 1)) actions.phoneTest()
        y += ROW
        Settings.reports = gui.segmented(row(x, y, w, "Invia gli errori", "Se il gioco si chiude male: errore, modello e versione. Niente dati personali"), listOf("Chiedi", "Sempre", "Mai"), Settings.reports); y += ROW
        return y
    }

    private val creditLines = listOf(
        "GTACTV" to 0,
        "Un gioco di barche in una Venezia 1:1, scritto da zero in Kotlin su OpenGL ES." to 2,
        "DATI DELLA MAPPA" to 1,
        "© OpenStreetMap contributors · Open Database License (ODbL). Il database derivato venice.map è disponibile sotto ODbL." to 2,
        "Mappa vettoriale: estratto OpenStreetMap di Venezia incluso nel gioco (strade, ferrovie, edifici, uso del suolo), disegnato a ogni zoom, offline." to 2,
        "Satellite (opzionale, online): Powered by Esri — Source: Esri, Maxar, Earthstar Geographics, and the GIS User Community." to 2,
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
        "LE STAZIONI DI POLIZIA" to 1,
        "Mosè il gatto: \"Cat\" di Vr-cvantorium; la sua foto: scansione di Alben Tan. Motore fuoribordo Archimedes: Trafiikki-museot. Macchina da scrivere: Kuba Wójcik. Lavabi: Ren Viro Store, Odlab. Asciugamani: SusanKing, Agustín Hönnun. Giacche: Jonathan Millhauser, brand_onart. Chiavi: brendan wood. Da Sketchfab, licenza CC BY 4.0, adattati per il gioco." to 2,
        "Piante, scatole, reperti, veliero e cornici: Poly Haven (CC0)." to 2,
        "SUONI" to 1,
        "Registrazioni vere da freesound.org, tagliate e lavorate per il gioco. La maggior parte è di pubblico dominio (CC0): grazie a chi le ha donate." to 2,
        "Con licenza CC BY 4.0: «Boot - Motorboot, offen, volle Fahrt» di BockelSound; «Boat Slowing and and Stopping» di bone666138; «Skin rub (4)» di chemicalcrux; «20160818 alpine.swift.03» di dobroide; «Opening Garage Door Handle 9» di F.M.Audio; «Wood Colliding - Simulated Tall Ship Crashing - V2» di Jagadamba; «Timer alarm detector bleeping beeping» di syntheffects; «rowing boat» di WIM; «Haarapääsky, laulu, kesä / A swallow, barn swallow singing o» di YleArkisto." to 2,
        "Con licenza CC BY 3.0: «Mercedes 180D 636 accelerate up down rpm» di hantorio; «Mercedes 180D 636 engine failure» di hantorio; «Mercedes 180D 636 Start rpm» di hantorio; «Diesel engine boat 100214» di LG; «chaise glisse5» di MaxDemianAGL; «Gas Station Pump Filling» di nebyoolae; «hydraulic lifter down» di Pachoba; «boat Arvor 215 engine propellers low rpm splashes stereo ORT» di Soundholder; «IMMERSION HEATER SWITCH» di StevenBrown." to 2,
        "Quadri di Guardi, Marieschi, Monet e Rico: Art Institute of Chicago, pubblico dominio." to 2,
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
        if (!frame("Crediti", wallet = false) { open(creditsReturn) }) return
        val panel = RectF(m, colL.top, W - m, H - m)
        ink.panel(panel, 20 * dp)
        scrollY = (scrollY + gui.consumeScrollIn(panel)).coerceIn(min(0f, panel.height() - contentH - 20 * dp), 0f)
        val save = c.save(); c.clipRect(panel)
        val start = panel.top + 10 * dp + scrollY
        contentH = info(panel.left + 24 * dp, start, panel.width() - 48 * dp) - start
        c.restoreToCount(save)
    }

    // ================================================================ GIOCA ONLINE
    private fun drawOnline() {
        if (!frame("Gioca online", wallet = false) { open(onlineReturn) }) return
        val O = com.blazebaal.venice.core.net.Online
        val here = O.room.isNotEmpty() && Settings.online
        val bh = 92 * dp
        ink.banner(RectF(m, colL.top, W - m, colL.top + bh), Theme.C_PINK, if (here) "Sei online" else "Multigiocatore", if (here) O.label() else "Venezia con gli amici",
            if (here) O.status else "Laguna pubblica fino a 16 barche, o una stanza privata con un codice.",
            listOf(Triple("person", if (Settings.nameChosen) Settings.playerName else "—", "nome"), Triple("globe", "${GameState.players.size + (if (here) 1 else 0)}", "in laguna"), Triple("star", Settings.friendCode, "codice amico")), "globe", pageK())
        val panel = RectF(m, colL.top + bh + 12 * dp, W - m, H - m)
        ink.panel(panel, 20 * dp)
        scrollY = (scrollY + gui.consumeScrollIn(panel)).coerceIn(min(0f, panel.height() - contentH - 20 * dp), 0f)
        val save = c.save(); c.clipRect(panel)
        val start = panel.top + 4 * dp + scrollY
        contentH = online(panel.left + 22 * dp, start, panel.width() - 44 * dp) - start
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

    private fun clampMap() {
        val p=MapLayer.clampCenter(mapCx,mapCy); mapCx=p.first; mapCy=p.second
    }

    private fun zoomAt(f: Float, fx: Float, fy: Float) {
        if (!f.isFinite() || f<=0f) return
        val old = mapScale
        mapScale = (mapScale * f).coerceIn(0.03f * dp, 8f * dp)   // vector: zooming in adds detail, never blur
        // keep the point under the fingers fixed
        val wx = mapCx + (fx - W / 2) / old; val wy = mapCy - (fy - H / 2) / old
        mapCx = wx - (fx - W / 2) / mapScale; mapCy = wy + (fy - H / 2) / mapScale; clampMap()
    }

    private fun drawMap() {
        ink.fill.style = Paint.Style.FILL; ink.fill.color = MapPalette.WATER; c.drawRect(0f, 0f, W, H, ink.fill)
        val halfW = W / 2 / mapScale; val halfH = H / 2 / mapScale
        val save = c.save(); c.translate(W / 2, H / 2)
        val backdrop = MapLayer.draw(ink, mapCx, mapCy, mapScale, 0f, halfW, halfH) { postInvalidateOnAnimation() }
        fun sp(x: Float, y: Float) = MapLayer.toScreen(x, y, mapCx, mapCy, mapScale, 0f)
        val z = mapScale / dp   // dp per metre: whole Venice ~0.1, sestiere ~0.45, calle ~2
        val sat = backdrop.satellite
        // ---- labels, decluttered: zoom-gated with fades (core/MapDeclutter) and collision-free.
        // District names own the mid zoom, landmarks/water/stops take over close in; nothing is
        // drawn at every zoom and no two labels overlap. Dark text + pale halo on the light map
        // (white + dark halo over satellite).
        fun haloFor(col: Int): Int {   // halo fades with the label, never a white ghost of it
            val a = (Color.alpha(col) * 0.85f).toInt()
            return if (sat) Color.argb(a, 0, 0, 0) else Color.argb(a, 255, 255, 255)
        }
        fun lab(txt: String, x: Float, y: Float, size: Float, col: Int, align: Paint.Align = Paint.Align.CENTER,
                face: Typeface = Theme.condensedBold, spacing: Float = 0f) {
            ink.text.setShadowLayer(3 * dp, 0f, 0f, haloFor(col))
            ink.label(txt, x, y, size, col, align, face, spacing)
            ink.text.clearShadowLayer()
        }
        fun alphaCol(base: Int, a: Float) = Color.argb((255 * a).toInt().coerceIn(0, 255),
            Color.red(base), Color.green(base), Color.blue(base))
        val inkCol = if (sat) Color.WHITE else Color.rgb(60, 64, 67)
        class Lab(val txt: String, val x: Float, val y: Float, val size: Float, val col: Int,
                  val align: Paint.Align, val face: Typeface, val spacing: Float, val dot: Boolean)
        val labs = ArrayList<Lab>(); val cands = ArrayList<MapDeclutter.Cand>()
        fun addLab(txt: String, x: Float, y: Float, size: Float, col: Int, prio: Int,
                   align: Paint.Align = Paint.Align.CENTER, face: Typeface = Theme.condensedBold,
                   spacing: Float = 0f, dot: Boolean = false) {
            if (abs(x) > W / 2 + 90 * dp || abs(y) > H / 2 + 30 * dp) return
            val w = ink.width(txt, size, face, spacing)
            val cxr = if (align == Paint.Align.CENTER) x else x + w / 2
            labs.add(Lab(txt, x, y, size, col, align, face, spacing, dot))
            cands.add(MapDeclutter.Cand(labs.size - 1, cxr, y - size * dp * 0.35f, w, size * dp * 1.25f, prio))
        }
        val dA = MapDeclutter.districtAlpha(z); val wA = MapDeclutter.waterAlpha(z); val lA = MapDeclutter.landmarkAlpha(z)
        for (p in MapLayer.named()) {
            val q = sp(p.x, p.y)
            when (p.kind) {
                0 -> if (dA > 0.02f) addLab(p.name, q.x, q.y, MapDeclutter.districtSize(z),
                    alphaCol(inkCol, 0.92f * dA), 90, spacing = 0.18f)
                2 -> if (wA > 0.02f) addLab(p.name, q.x, q.y, 11.5f,
                    alphaCol(if (sat) Color.rgb(170, 225, 245) else Color.rgb(43, 108, 140), wA), 70,
                    face = Theme.condensed, spacing = 0.12f)
                1 -> if (lA > 0.02f) addLab(p.name, q.x + 7 * dp, q.y + 4 * dp, 11.5f,
                    alphaCol(inkCol, lA), 60, Paint.Align.LEFT, dot = true)
            }
        }
        val sA = MapDeclutter.stopAlpha(z); val snA = MapDeclutter.stopNameAlpha(z)
        if (sA > 0.02f) for (st in MapLayer.stops) {
            val q = sp(st.x, st.y)
            if (abs(q.x) > W / 2 + 40 * dp || abs(q.y) > H / 2 + 20 * dp) continue
            ink.fill.style = Paint.Style.FILL
            ink.fill.color = alphaCol(Theme.YELLOW, sA)
            c.drawRoundRect(q.x - 3.5f * dp, q.y - 3.5f * dp, q.x + 3.5f * dp, q.y + 3.5f * dp, 1 * dp, 1 * dp, ink.fill)
            ink.stroke.color = alphaCol(Theme.INK, sA); ink.stroke.strokeWidth = 1f * dp
            c.drawRoundRect(q.x - 3.5f * dp, q.y - 3.5f * dp, q.x + 3.5f * dp, q.y + 3.5f * dp, 1 * dp, 1 * dp, ink.stroke)
            if (snA > 0.02f) addLab(st.name, q.x + 7 * dp, q.y - 3 * dp, 10.5f,
                alphaCol(if (sat) Theme.YELLOW else Color.rgb(146, 96, 0), snA), 40, Paint.Align.LEFT, Theme.condensed)
        }
        val kept = MapDeclutter.place(cands, 5 * dp)
        for (i in labs.indices) {
            if (i !in kept) continue
            val l = labs[i]
            if (l.dot) {
                ink.fill.style = Paint.Style.FILL; ink.fill.color = l.col
                c.drawCircle(l.x - 7 * dp, l.y - 4 * dp, 3 * dp, ink.fill)
            }
            lab(l.txt, l.x, l.y, l.size, l.col, l.align, l.face, l.spacing)
        }
        // the boat workshops: an orange boathouse badge at the door, the name under it; the dealer a teal price tag.
        // (the canvas origin is the screen centre here: the cull is against +-W/2, +-H/2)
        fun poi(x: Float, y: Float, col: Int, icon: String, name: String) {
            val q = sp(x, y)
            if (abs(q.x) > W / 2 + 60 * dp || abs(q.y) > H / 2 + 60 * dp) return
            ink.ringBadge(q.x, q.y, 13 * dp, col, icon)
            if (z > 0.18f) {
                ink.text.setShadowLayer(3 * dp, 0f, 1 * dp, Color.BLACK)
                ink.label(name.uppercase(), q.x, q.y + 27 * dp, 9.5f, Color.WHITE, Paint.Align.CENTER, Theme.condensedBold, 0.1f)
                ink.text.clearShadowLayer()
            }
        }
        ShoalMap.draw(ink, dp, 17f, W, H, mapScale, selShoal) { x, y -> sp(x, y) }
        for (st in com.blazebaal.venice.core.Workshop.SITES) poi(st.beaconX, st.beaconY, Theme.C_ORANGE, "garage", st.name)
        poi(com.blazebaal.venice.core.Dealer.markerX, com.blazebaal.venice.core.Dealer.markerY, Color.rgb(20, 170, 160), "tag", "Concessionaria")
        for (st in com.blazebaal.venice.core.Fuel.stations) poi(st.berthX, st.berthYw, Theme.C_GREEN, "pump", st.name)
        for (st in com.blazebaal.venice.core.Station.sites) poi(st.x, st.y, Theme.C_BLUE, "shield", st.name)
        // where one signs up for a race: a flag close in, a dot from far; the course of the one I am in
        com.blazebaal.venice.jobs.RaceRun.view.let { v -> v.race?.takeIf { it.live }?.route?.let { r -> RaceMap.draw(ink, r, dp, v.me?.done ?: 0, false) { x, y -> sp(x, y) } } }
        for (r in RaceMap.marks()) if (z > 0.16f) poi(r.mark[0], r.mark[1], if (r.night) RaceMap.NIGHT else Color.rgb(196, 140, 20), "flag", r.name) else { val q = sp(r.mark[0], r.mark[1]); ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(200, 8, 22, 40); c.drawCircle(q.x, q.y, 4.4f * dp, ink.fill); ink.fill.color = RaceMap.colour(r); c.drawCircle(q.x, q.y, 3f * dp, ink.fill) }
        // live vaporetti, decluttered by zoom: cluster badges zoomed out (count, no numbers),
        // small dots mid zoom, numbered chips close in. Boats on top of each other merge.
        val fleetNow = if (Settings.liveVaporetti) com.blazebaal.venice.render.LiveBoats.mapMarkers() else emptyList()
        val style = MapDeclutter.markerStyle(z)
        val marks = ArrayList<MapDeclutter.Mark>()
        for ((i, v) in fleetNow.withIndex()) {
            val q = sp(v.x, v.y)
            if (abs(q.x) > W / 2 + 30 * dp || abs(q.y) > H / 2 + 30 * dp) continue
            marks.add(MapDeclutter.Mark(i, q.x, q.y))
        }
        for (g in MapDeclutter.cluster(marks, MapDeclutter.markerCellDp(z) * dp)) {
            val v = fleetNow[g.firstId]
            when {
                g.count > 1 -> {
                    ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.YELLOW
                    c.drawCircle(g.x, g.y, 11 * dp, ink.fill)
                    ink.stroke.color = Theme.INK; ink.stroke.strokeWidth = 1.5f * dp
                    c.drawCircle(g.x, g.y, 11 * dp, ink.stroke)
                    ink.label("${g.count}", g.x, g.y + 4 * dp, 10f, Theme.INK, Paint.Align.CENTER, Theme.black)
                }
                style == 1 -> {
                    ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.YELLOW
                    c.drawCircle(g.x, g.y, 4.5f * dp, ink.fill)
                    ink.stroke.color = Theme.INK; ink.stroke.strokeWidth = 1.2f * dp
                    c.drawCircle(g.x, g.y, 4.5f * dp, ink.stroke)
                }
                else -> vaporettoMark(g.x, g.y, v.h, v.line, true)
            }
        }
        // ambulance / police / fire boats: round service badges
        for (e in GameState.emergency) {
            val q = sp(e.x, e.y)
            if (abs(q.x) > W / 2 + 30 * dp || abs(q.y) > H / 2 + 30 * dp) continue
            MapIcons.emergency(ink, q.x, q.y, e.kind, 10 * dp, -Math.toDegrees(e.h.toDouble()).toFloat() + 90f)
        }
        // the other players online: a cyan arrow and their name
        for (p in GameState.players) {
            val q = sp(p.x, p.y)
            if (abs(q.x) > W / 2 + 30 * dp || abs(q.y) > H / 2 + 30 * dp) continue
            if (p.inside.isNotEmpty()) {     // in a building: a dot in a frame at its door, and which one
                val col = Color.rgb(64, 214, 255); ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(200, 8, 22, 38); c.drawRoundRect(q.x - 10 * dp, q.y - 10 * dp, q.x + 10 * dp, q.y + 10 * dp, 4 * dp, 4 * dp, ink.fill)
                ink.stroke.color = col; ink.stroke.strokeWidth = 2 * dp; c.drawRoundRect(q.x - 10 * dp, q.y - 10 * dp, q.x + 10 * dp, q.y + 10 * dp, 4 * dp, 4 * dp, ink.stroke); ink.fill.color = col; c.drawCircle(q.x, q.y, 4 * dp, ink.fill)
                ink.text.setShadowLayer(3 * dp, 0f, 1 * dp, Color.BLACK); ink.label(p.name, q.x + 14 * dp, q.y + 1 * dp, 11f, col, face = Theme.condensedBold); ink.label("dentro · ${p.inside}", q.x + 14 * dp, q.y + 13 * dp, 9.5f, Color.WHITE); ink.text.clearShadowLayer(); continue
            }
            val sv0 = c.save(); c.translate(q.x, q.y); c.rotate(-Math.toDegrees(p.h.toDouble()).toFloat() + 90f)
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.rgb(64, 214, 255)
            ink.path.reset(); ink.path.moveTo(0f, -10 * dp); ink.path.lineTo(7 * dp, 8 * dp); ink.path.lineTo(0f, 3 * dp); ink.path.lineTo(-7 * dp, 8 * dp); ink.path.close()
            c.drawPath(ink.path, ink.fill); c.restoreToCount(sv0)
            ink.text.setShadowLayer(3 * dp, 0f, 1 * dp, Color.BLACK)
            ink.label(p.name, q.x + 11 * dp, q.y + 4 * dp, 11f, Color.rgb(64, 214, 255), face = Theme.condensedBold)
            ink.text.clearShadowLayer()
        }
        // canal names, only in their zoom band
        if (MapDeclutter.canalAlpha(z) > 0.02f) Canals.draw(ink, 11f, 0f, 200 * dp, { x, y -> sp(x, y) }, { q -> abs(q.x) < W / 2 + 60 * dp && abs(q.y) < H / 2 + 30 * dp }, satellite = sat)
        // waypoint + the navigator's route along the canals
        if (GameState.hasWaypoint()) {
            val w = sp(GameState.wpX, GameState.wpY)
            GameState.routeDraw?.let { rt ->
                ink.path.reset()
                for (i in 0 until rt.size / 2) { val q = if (i == 0) sp(GameState.x, GameState.y) else sp(rt[i * 2], rt[i * 2 + 1]); if (i == 0) ink.path.moveTo(q.x, q.y) else ink.path.lineTo(q.x, q.y) }
                ink.stroke.strokeJoin = Paint.Join.ROUND; ink.stroke.strokeCap = Paint.Cap.ROUND
                // dashed = no route through the water was found, only the direction of the pin (may cross land)
                if (GameState.routeDashed) ink.stroke.pathEffect = DashPathEffect(floatArrayOf(9 * dp, 8 * dp), 0f)
                ink.stroke.color = Color.argb(200, 10, 30, 50); ink.stroke.strokeWidth = 7 * dp; c.drawPath(ink.path, ink.stroke)
                ink.stroke.color = Theme.YELLOW; ink.stroke.strokeWidth = 4 * dp; c.drawPath(ink.path, ink.stroke); ink.stroke.pathEffect = null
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
        // a compact bar: back, the title pill, the live-vaporetti chip - each measured, side by side, nothing on top of
        // anything (the place names under them stay readable)
        if (gui.iconButton(m + 20 * dp, m + 20 * dp, 20 * dp, "back")) { pickingSpawn = false; open(mapReturn); return }
        val tt = if (pickingSpawn) "Scegli la partenza" else "Mappa di Venezia"
        val tw = ink.width(tt, 15f, Theme.black) + 28 * dp
        val tp = RectF(m + 48 * dp, m, m + 48 * dp + tw, m + 40 * dp)
        ink.panel(tp, 20 * dp, Theme.EDGE, Color.argb(235, 16, 40, 70), Color.argb(235, 10, 27, 50))
        ink.label(tt, tp.left + 14 * dp, tp.centerY() + 5.5f * dp, 15f, Theme.TEXT, face = Theme.black)
        if (Settings.liveVaporetti) {
            val vt = "${fleetNow.size} vaporetti"; val vw = ink.width(vt, 12f, Theme.black) + 42 * dp
            val vp = RectF(tp.right + 8 * dp, m + 4 * dp, tp.right + 8 * dp + vw, m + 36 * dp)
            if (vp.right < W - m - 60 * dp) {
                ink.panel(vp, 16 * dp, Color.argb(120, 255, 199, 44), Color.argb(235, 16, 40, 70), Color.argb(235, 10, 27, 50))
                val live = com.blazebaal.venice.live.Vaporetti.isLive()
                val pulse = if (live) 0.5f + 0.5f * sin(System.nanoTime() / 3e8).toFloat() else 1f
                ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb((120 + 135 * pulse).toInt(), 255, 199, 44); c.drawCircle(vp.left + 16 * dp, vp.centerY(), 5 * dp, ink.fill)
                ink.label(vt, vp.left + 28 * dp, vp.centerY() + 4.5f * dp, 12f, Theme.TEXT, face = Theme.black)
            }
        }
        val bx = W - m - 22 * dp
        if (gui.iconButton(bx, H / 2 - 56 * dp, 22 * dp, "plus")) zoomAt(1.6f, W / 2, H / 2)
        if (gui.iconButton(bx, H / 2, 22 * dp, "minus")) zoomAt(1 / 1.6f, W / 2, H / 2)
        if (gui.iconButton(bx, H / 2 + 56 * dp, 22 * dp, "target")) { mapCx = GameState.x; mapCy = GameState.y }
        // vector map (bundled OSM, offline) <-> satellite underlay (online Esri tiles)
        val satLabel = if (Settings.mapSatellite) "MAPPA" else "SATELLITE"
        val satW = ink.width(satLabel, 11f, Theme.black) + 26 * dp
        if (gui.button(RectF(bx - satW + 22 * dp, H / 2 + 88 * dp, bx + 22 * dp, H / 2 + 122 * dp), satLabel, if (Settings.mapSatellite) 1 else 0)) {
            Settings.mapSatellite = !Settings.mapSatellite; Settings.save(context)
        }
        // Credit the imagery actually in view, including the fallback provider.
        if (backdrop.sources != 0) {
            ink.text.setShadowLayer(3 * dp, 0f, 1 * dp, Color.BLACK)
            ink.label(backdrop.credit(), W - m, H - m - 68 * dp, 8f, Color.WHITE, Paint.Align.RIGHT)
            ink.text.clearShadowLayer()
        }
        // scale bar
        val metres = listOf(2f, 5f, 10f, 20f, 50f, 100f, 200f, 500f, 1000f, 2000f, 5000f).lastOrNull { it * mapScale < 120 * dp } ?: 2f
        val sx = m; val sy = H - m - 6 * dp
        val scaleCol = if (sat) Theme.TEXT else Color.rgb(60, 64, 67)
        ink.stroke.color = scaleCol; ink.stroke.strokeWidth = 2 * dp
        c.drawLine(sx, sy, sx + metres * mapScale, sy, ink.stroke); c.drawLine(sx, sy - 5 * dp, sx, sy, ink.stroke); c.drawLine(sx + metres * mapScale, sy - 5 * dp, sx + metres * mapScale, sy, ink.stroke)
        ink.text.setShadowLayer(3 * dp, 0f, 1 * dp, if (sat) Color.BLACK else Color.argb(210, 255, 255, 255))
        ink.label(if (metres >= 1000f) "${(metres / 1000).roundToInt()} km" else "${metres.roundToInt()} m", sx, sy - 9 * dp, 11f, scaleCol)
        ink.text.clearShadowLayer()

        // ---- selection / waypoint card: the text gets the room left of the buttons, fitted, never under them
        val cardW = min(440 * dp, W - 2 * m - 130 * dp)
        val card = RectF(W / 2 - cardW / 2, H - m - 60 * dp, W / 2 + cardW / 2, H - m)
        if (selX.isNaN()) selShoal = null
        selShoal?.let { ShoalMap.card(ink, context, it, RectF(card.left, card.top - 104 * dp, card.right, card.top - 8 * dp), dp) }
        if (!selX.isNaN()) {
            ink.panel(card, 20 * dp)
            val d = hypot(selX - GameState.x, selY - GameState.y)
            val btns = if (pickingSpawn) 150 * dp else 212 * dp
            val textW = card.width() - btns - 30 * dp
            ink.ringBadge(card.left + 28 * dp, card.centerY(), 16 * dp, Theme.C_GREEN, "pin")
            fitLabel(selName, card.left + 52 * dp, card.top + 27 * dp, textW - 36 * dp, 14f, Theme.TEXT, Theme.black)
            ink.label(if (d < 1000f) "${d.roundToInt()} m da te" else String.format("%.1f km da te", d / 1000f).replace('.', ','), card.left + 52 * dp, card.top + 45 * dp, 11f, Theme.TEXT_DIM, face = Theme.condensed)
            if (pickingSpawn) {
                val bp = RectF(card.right - btns, card.top + 10 * dp, card.right - 10 * dp, card.bottom - 10 * dp)
                if (gui.button(bp, "PARTENZA QUI", 1)) { Controls.setSpawnX = selX; Controls.setSpawnY = selY; Controls.setSpawnName = selName; selX = Float.NaN; pickingSpawn = false; open(mapReturn); return }
            } else {
                val b1 = RectF(card.right - btns, card.top + 10 * dp, card.right - btns + 96 * dp, card.bottom - 10 * dp)
                val b2 = RectF(card.right - btns + 104 * dp, card.top + 10 * dp, card.right - 10 * dp, card.bottom - 10 * dp)
                if (gui.button(b1, "VAI QUI", 0)) {
                    if (GameState.taxiOn) Events.post("NIENTE TELETRASPORTO IN TURNO", Events.WARN)
                    else { Controls.teleportName = selName.ifEmpty { "Punto sulla mappa" }; Controls.teleportX = selX; Controls.teleportY = selY; selX = Float.NaN; open(Screen.NONE); return }
                }
                if (gui.button(b2, "NAVIGA", 1)) { GameState.wpJob = selShoal != null; GameState.wpX = selX; GameState.wpY = selY; GameState.wpName = selName; GameState.planHook?.invoke(selX, selY); selX = Float.NaN }
            }
        } else if (GameState.hasWaypoint()) {
            ink.panel(card, 20 * dp)
            val bw = 112 * dp
            ink.ringBadge(card.left + 28 * dp, card.centerY(), 16 * dp, Theme.C_GOLD, "flag")
            ink.label("DESTINAZIONE", card.left + 52 * dp, card.top + 22 * dp, 8.5f, Theme.YELLOW, spacing = 0.18f)
            val d = GameState.waypointDistance()
            fitLabel(GameState.wpName + "  ·  " + (if (d < 1000f) "${d.roundToInt()} m" else String.format("%.1f km", d / 1000f).replace('.', ',')),
                card.left + 52 * dp, card.top + 43 * dp, card.width() - 52 * dp - bw - 24 * dp, 14f, Theme.TEXT, Theme.black)
            if (gui.button(RectF(card.right - bw - 10 * dp, card.top + 10 * dp, card.right - 10 * dp, card.bottom - 10 * dp), "RIMUOVI", 2)) GameState.clearWaypoint()
        }
        // a tap that no button took selects a point on the map
        gui.tappedAnywhere()?.let { p ->
            selX = mapCx + (p.x - W / 2) / mapScale; selY = mapCy - (p.y - H / 2) / mapScale
            selName = nearestName(selX, selY)
            // a shoal: the whole circle is its button
            selShoal = if (pickingSpawn) null else ShoalMap.at(selX, selY)
            selShoal?.let { selX = it.x; selY = it.y; selName = it.ground.name }
        }
    }
    private var selShoal: com.blazebaal.venice.core.FishZones.Shoal? = null

    /** Yellow ACTV chip with the line number and a small heading arrow. */
    /** A live vaporetto on the map: a small ACTV-style badge (boat glyph + line number) on a dark rounded
     *  plate with a yellow rim, same language as the menu buttons; a heading tick shows where it is going. */
    private fun vaporettoMark(x: Float, y: Float, h: Float, line: String, label: Boolean) {
        if (!label) {
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.YELLOW; c.drawCircle(x, y, 5 * dp, ink.fill)
            ink.stroke.color = Theme.INK; ink.stroke.strokeWidth = 1.5f * dp; c.drawCircle(x, y, 5 * dp, ink.stroke)
            return
        }
        // heading tick behind the badge
        val sv = c.save(); c.translate(x, y); c.rotate(-Math.toDegrees(h.toDouble()).toFloat() + 90f)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.YELLOW
        ink.path.reset(); ink.path.moveTo(0f, -17 * dp); ink.path.lineTo(5 * dp, -9 * dp); ink.path.lineTo(-5 * dp, -9 * dp); ink.path.close()
        c.drawPath(ink.path, ink.fill)
        c.restoreToCount(sv)
        val txt = if (line.length > 4) line.take(4) else line
        val tw = ink.width(txt, 10f, Theme.black)
        val gw = 13 * dp                                   // boat glyph
        val w = gw + tw + 13 * dp; val hh = 18 * dp
        val r = RectF(x - w / 2, y - hh / 2, x + w / 2, y + hh / 2)
        ink.fill.color = Theme.INK; c.drawRoundRect(r, 9 * dp, 9 * dp, ink.fill)
        ink.stroke.color = Theme.YELLOW; ink.stroke.strokeWidth = 1.6f * dp; c.drawRoundRect(r, 9 * dp, 9 * dp, ink.stroke)
        // little vaporetto side view: hull, cabin with windows, funnel
        val gx = r.left + 7 * dp; val gy = y + 1 * dp
        ink.fill.color = Theme.YELLOW
        ink.path.reset()
        ink.path.moveTo(gx - 5 * dp, gy + 0.5f * dp); ink.path.lineTo(gx + 5.5f * dp, gy + 0.5f * dp)
        ink.path.lineTo(gx + 3.5f * dp, gy + 3.5f * dp); ink.path.lineTo(gx - 3.5f * dp, gy + 3.5f * dp); ink.path.close()
        c.drawPath(ink.path, ink.fill)
        c.drawRect(gx - 3.5f * dp, gy - 3 * dp, gx + 3.5f * dp, gy - 0.5f * dp, ink.fill)
        c.drawRect(gx - 0.8f * dp, gy - 5 * dp, gx + 1.2f * dp, gy - 3 * dp, ink.fill)
        ink.fill.color = Theme.INK
        c.drawRect(gx - 2.6f * dp, gy - 2.3f * dp, gx - 1.2f * dp, gy - 1f * dp, ink.fill)
        c.drawRect(gx - 0.4f * dp, gy - 2.3f * dp, gx + 1f * dp, gy - 1f * dp, ink.fill)
        c.drawRect(gx + 1.8f * dp, gy - 2.3f * dp, gx + 3.1f * dp, gy - 1f * dp, ink.fill)
        ink.label(txt, r.right - 6 * dp - tw / 2, y + 3.6f * dp, 10f, Theme.TEXT, Paint.Align.CENTER, Theme.black)
    }

    private fun nearestName(x: Float, y: Float): String {
        val st = MapLayer.stops.minByOrNull { hypot(it.x - x, it.y - y) }
        if (st != null && hypot(st.x - x, st.y - y) < 60f) return "Fermata ${st.name}"
        return Places.nameAt(x, y, GameState.lat0, GameState.lon0)
    }
}
