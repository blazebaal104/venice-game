package com.blazebaal.venice

import android.app.Activity
import android.app.AlertDialog
import android.opengl.GLSurfaceView
import android.os.Bundle
import kotlin.math.min
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.live.Vaporetti
import com.blazebaal.venice.live.Weather
import com.blazebaal.venice.render.GameRenderer
import com.blazebaal.venice.ui.Controls
import com.blazebaal.venice.ui.GameActions
import com.blazebaal.venice.ui.GameState
import com.blazebaal.venice.ui.HudView
import com.blazebaal.venice.ui.Screen
import com.blazebaal.venice.ui.ScreenView
import com.blazebaal.venice.ui.Settings
import android.view.Surface
import android.view.SurfaceHolder
import org.json.JSONObject

class MainActivity : Activity(), GameActions {
    private lateinit var glView: GLSurfaceView
    private lateinit var renderer: GameRenderer
    private lateinit var screens: ScreenView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Reports.install(this)          // crashes are saved, shown on the next launch's menu and (if allowed) sent
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Settings.load(this)
        Bench.init(this, intent)
        // the self-test's last part (tools/selftest/run.sh): does a crash get reported, does the performance test finish
        if (intent?.getBooleanExtra("bench_crash", false) == true) throw IllegalStateException("self-test crash, on purpose")
        var phoneAuto = intent?.getBooleanExtra("bench_phone", false) == true
        // scripted runs: stray touches (the phone lies on the desk charging) must not open the map or steer
        if (Bench.active && Bench.drive) window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        Controls.screen = Screen.MENU
        if (Settings.liveWeather) Weather.start() else Weather.climateFallback()
        Vaporetti.enabled = Settings.liveVaporetti; Vaporetti.start(this)
        if (Settings.fpsTarget > 60) requestHighRefreshRate()
        renderer = GameRenderer(this)
        glView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(3)
            setEGLConfigChooser(8, 8, 8, 8, 24, 0)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        // ask the compositor for 120 Hz on this surface (Android 11+), otherwise many phones keep games at 60 Hz
        glView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) {
                if (android.os.Build.VERSION.SDK_INT >= 30) try { h.surface.setFrameRate(Settings.fpsTarget.toFloat(), Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE) } catch (_: Exception) { }
            }
            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}
            override fun surfaceDestroyed(h: SurfaceHolder) {}
        })
        val root = FrameLayout(this)
        root.addView(glView)
        val hud = HudView(this); root.addView(hud)
        screens = ScreenView(this, this)
        root.addView(screens)
        setContentView(root)
        hideSystemUi()
        if (!Bench.active) { Updater.check(this); Reports.check(this) }
        // while a page is open and the renderer has frozen on its blurred frame, stop the GL loop entirely (no GPU,
        // no CPU in the background); restart it the moment the page closes
        val h = android.os.Handler(mainLooper)
        var lastOverlay = false
        var fixedFor = ""
        var benchBootT = 0L; var benchApplied = false
        h.post(object : Runnable {
            override fun run() {
                // the game's own window surface at a capped resolution ("Semplice": 720 lines): the final full-screen
                // pass then touches a third of the pixels, and the display hardware scales it up for free (the HUD
                // and menus are separate views and stay sharp)
                val vw = glView.width; val vh = glView.height
                if (vw > 0 && vh > 0) {
                    GameState.viewW = vw; GameState.viewH = vh
                    val maxH = if (Settings.simple) 720 else 1440
                    val key = "$vw/$vh/$maxH"
                    if (key != fixedFor) {
                        fixedFor = key
                        val k = min(1f, maxH.toFloat() / min(vw, vh))
                        if (k < 0.99f) glView.holder.setFixedSize((vw * k).toInt(), (vh * k).toInt()) else glView.holder.setSizeFromLayout()
                    }
                }
                if (Bench.active && GameState.booted) {
                    if (benchBootT == 0L) benchBootT = System.currentTimeMillis()
                    if (!benchApplied) { benchApplied = true; Bench.applyMode() }
                    if (Bench.autostart && Controls.screen == Screen.MENU && System.currentTimeMillis() - benchBootT > 4000) { Bench.autostart = false; screens.open(Screen.NONE) }
                }
                if (phoneAuto && GameState.booted) { phoneAuto = false; startPhoneTest() }
                // the self-test sent to the background comes back to the pause menu: carry on from there
                if (SelfTest.on && Controls.screen == Screen.PAUSE && hasWindowFocus()) screens.open(Screen.NONE)
                // the player's performance test ends as soon as they open a page
                if (Bench.phone && Controls.screen != Screen.NONE) glView.queueEvent { Bench.stopPhone() }
                val overlay = Controls.screen == Screen.PAUSE || Controls.screen == Screen.SETTINGS || Controls.screen == Screen.CREDITS || Controls.screen == Screen.MAP
                val want = if (overlay && GameState.frozen) GLSurfaceView.RENDERMODE_WHEN_DIRTY else GLSurfaceView.RENDERMODE_CONTINUOUSLY
                if (overlay != lastOverlay) { lastOverlay = overlay; hud.invalidate() }      // blur / un-blur the HUD
                if (glView.renderMode != want) glView.renderMode = want
                h.postDelayed(this, 50)
            }
        })
    }

    /** Pick the display mode with the highest refresh rate at the current resolution. */
    private fun requestHighRefreshRate() {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        try {
            val d = display ?: return
            val cur = d.mode
            val best = d.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
                .maxByOrNull { it.refreshRate } ?: return
            window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId; preferredRefreshRate = best.refreshRate }
        } catch (_: Exception) { }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!screens.back()) { Settings.save(this); @Suppress("DEPRECATION") super.onBackPressed() }
    }

    // ---- GameActions (settings page)
    override fun prebuildCity() {
        if (!renderer.ready) return
        GameState.prebuild = 0f
        renderer.streamer.prebuildAll { p -> GameState.prebuild = p }
    }
    override fun clearCache() { if (renderer.ready) glView.queueEvent { renderer.streamer.clearCache() } }
    override fun cachedTiles() = if (renderer.ready) renderer.streamer.cachedCount() else 0
    override fun totalTiles() = if (renderer.ready) renderer.streamer.totalTiles() else 0
    override fun quit() { finish() }

    /** "Prova prestazioni": the boat drives itself for 70 s, then the result, and a button to send it */
    override fun phoneTest() {
        if (!renderer.ready || Bench.active) return
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Prova prestazioni")
            .setMessage("La barca guida da sola sul Canal Grande per 70 secondi, con la grafica che usi adesso. Non toccare niente fino al risultato.")
            .setPositiveButton("Inizia") { _, _ -> startPhoneTest() }
            .setNegativeButton("Annulla", null).show()
    }
    private fun startPhoneTest() {
        Settings.save(this)
        screens.open(Screen.NONE)
        // the page is closed first (an open page stops the run), then the run starts on the GL thread
        glView.queueEvent { Bench.startPhone(this) { r -> runOnUiThread { if (!isFinishing) phoneResult(r) } } }
    }
    private fun phoneResult(r: JSONObject) {
        val mode = if (Settings.simple) "Semplice" else "Realistica"
        val fps = r.optDouble("fps"); val low = r.optDouble("low1")
        Controls.screen = Screen.PAUSE
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("$fps FPS di media · $mode")
            .setMessage("Nei momenti peggiori: $low FPS\nScatti: ${r.optInt("hitches")}\nBatteria: ${r.optDouble("tempFrom")}° → ${r.optDouble("tempTo")}°\n\nInviando il risultato aiuti a ottimizzare il gioco per il tuo telefono. Si inviano solo questi numeri, il modello e la versione.")
            .setPositiveButton("Invia") { _, _ ->
                val j = Reports.base(this, "bench").put("title", "$fps fps, 1% low $low").put("body", r.toString())
                Reports.send(j) { ok -> runOnUiThread { android.widget.Toast.makeText(this, if (ok) "Inviato, grazie!" else "Non inviato: riprova con la connessione attiva", android.widget.Toast.LENGTH_LONG).show() } }
            }
            .setNegativeButton("Chiudi", null).show()
    }

    private fun hideSystemUi() {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideSystemUi() }
    override fun onResume() { super.onResume(); glView.onResume(); SelfTest.resumes++; if (!Bench.active) Updater.onResume(this); if (Settings.liveWeather) Weather.start(); Vaporetti.start(this); Audio.start(this) }
    override fun onPause() {
        super.onPause(); glView.onPause(); Settings.save(this); Weather.stop(); Vaporetti.stop(); Audio.stop()
        // leaving the app mid-run opens the pause menu, so you don't come back to a boat already moving
        if (Controls.screen == Screen.NONE) Controls.screen = Screen.PAUSE
    }
    override fun onDestroy() { renderer.shutdown(); super.onDestroy() }

    // keyboard (W/A/S/D or arrows) for playing with a keyboard connected to the phone
    private fun key(code: Int, down: Boolean): Boolean {
        when (code) {
            KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_BUTTON_R2 -> Controls.kUp = down
            KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_BUTTON_L2 -> Controls.kDown = down
            KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_DPAD_LEFT -> Controls.kLeft = down
            KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_DPAD_RIGHT -> Controls.kRight = down
            else -> return false
        }
        return true
    }
    override fun onKeyDown(keyCode: Int, event: KeyEvent?) = key(keyCode, true) || super.onKeyDown(keyCode, event)
    override fun onKeyUp(keyCode: Int, event: KeyEvent?) = key(keyCode, false) || super.onKeyUp(keyCode, event)
}
