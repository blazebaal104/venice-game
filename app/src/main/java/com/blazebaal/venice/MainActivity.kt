package com.blazebaal.venice

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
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
    private var loading: com.blazebaal.venice.ui.LoadingView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Reports.install(this)          // crashes are saved, shown on the next launch's menu and (if allowed) sent
        MemTrack.start(this)           // what is using memory, every 15 s (for an out-of-memory report)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // the world under the camera's hole too (both rotations); the HUD reads the cutouts and keeps clear of them
        if (android.os.Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.also { it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        Settings.load(this)
        com.blazebaal.venice.jobs.Jobs.load(this)
        try { assets.open("jobs/ambulance/mocap.bin").use { com.blazebaal.venice.core.Mocap.load(it) }; assets.open("jobs/police_mocap.bin").use { com.blazebaal.venice.core.Mocap.load(it) } } catch (e: Exception) { android.util.Log.w("mocap", e) }
        try { assets.open("jobs/fishing_mocap.bin").use { com.blazebaal.venice.core.Mocap.load(it) }; assets.open("jobs/fishing_rod.bin").use { com.blazebaal.venice.core.RodTrack.load(it) } } catch (e: Exception) { android.util.Log.e("Venice", "fishing", e) }
        try { assets.open("jobs/walk.bin").use { com.blazebaal.venice.core.Mocap.load(it) }; assets.open("jobs/people.bin").use { com.blazebaal.venice.core.Mocap.load(it) }; assets.open("jobs/scene.bin").use { com.blazebaal.venice.core.Mocap.load(it) } } catch (e: Exception) { android.util.Log.e("Venice", "walk", e) }
        try { assets.open("jobs/police/mocap.bin").use { com.blazebaal.venice.core.Mocap.load(it) } } catch (e: Exception) { android.util.Log.w("mocap", e) }
        try { assets.open("jobs/police/fight.bin").use { com.blazebaal.venice.core.Mocap.load(it) } } catch (e: Exception) { android.util.Log.w("mocap", e) }
        try { com.blazebaal.venice.core.JobRules.parse(assets.open("jobs/jobs.txt").bufferedReader().readText()) } catch (e: Exception) { android.util.Log.e("Venice", "jobs.txt", e) }
        com.blazebaal.venice.jobs.JobBook.load(this); com.blazebaal.venice.jobs.JobStats.load(this)
        com.blazebaal.venice.jobs.PoliceRun.load(this); com.blazebaal.venice.jobs.PoliceVoice.init(this)
        try { com.blazebaal.venice.core.PatrolLines.parse(assets.open("jobs/police_lines.txt").bufferedReader().readText()) } catch (e: Exception) { android.util.Log.w("Venice", "police lines", e) }
        com.blazebaal.venice.jobs.TraghettoRun.load(this)
        run {
            val prefs = getSharedPreferences("venice", MODE_PRIVATE)
            com.blazebaal.venice.core.BoatGarage.asyncSave = true
            com.blazebaal.venice.core.BoatGarage.load(object : com.blazebaal.venice.core.BoatGarage.Store {
                override fun get(key: String): String? = prefs.getString(key, null)
                override fun put(key: String, value: String) { prefs.edit().putString(key, value).apply() }
            })
        }
        // the workshops' catalogue (engines, options, paint, repairs) and which of each hull's materials get repainted
        try {
            com.blazebaal.venice.core.WorkshopCatalog.load { n -> assets.open("workshop/$n").bufferedReader().readText() }
            com.blazebaal.venice.core.BoatDress.loadRoles(assets.open("workshop/paint_roles.txt").bufferedReader().readText())
        } catch (e: Exception) { android.util.Log.e("Venice", "workshop catalogue", e) }
        // fuel: the numbers, the stations, every boat's tank and the cans (the same save as the garage)
        try {
            com.blazebaal.venice.core.Fuel.loadConfig { n -> assets.open("fuel/$n").bufferedReader().readText() }
            val prefs = getSharedPreferences("venice", MODE_PRIVATE)
            com.blazebaal.venice.core.Fuel.load(object : com.blazebaal.venice.core.BoatGarage.Store {
                override fun get(key: String): String? = prefs.getString(key, null)
                override fun put(key: String, value: String) { prefs.edit().putString(key, value).apply() }
            })
        } catch (e: Exception) { android.util.Log.e("Venice", "fuel", e) }
        Bench.init(this, intent)
        // the self-test's last part (tools/selftest/run.sh): does a crash get reported
        if (intent?.getBooleanExtra("bench_crash", false) == true) throw IllegalStateException("self-test crash, on purpose")
        // scripted runs: stray touches (the phone lies on the desk charging) must not open the map or steer
        if (Bench.active && Bench.drive) window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        Controls.screen = if (GameRenderer.back != null) Screen.PAUSE else Screen.MENU
        if (Settings.liveWeather) Weather.start() else Weather.climateFallback()
        Vaporetti.enabled = Settings.liveVaporetti; Vaporetti.start(this)
        // The renderer may auto-tune after this activity is created.
        Thermal.init(this)
        renderer = GameRenderer(this)
        glView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(3)
            if (com.blazebaal.venice.render.HdrScreen.prepare(this@MainActivity)) { setEGLConfigChooser(com.blazebaal.venice.render.HdrScreen.Chooser); setEGLWindowSurfaceFactory(com.blazebaal.venice.render.HdrScreen.Windows) }
            else setEGLConfigChooser(8, 8, 8, 8, 24, 0)
            setEGLContextFactory(com.blazebaal.venice.render.CleanContext())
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
        StartLog.install(this); loading = com.blazebaal.venice.ui.LoadingView(this); root.addView(screens); root.addView(loading); root.addView(com.blazebaal.venice.ui.KnockView(this))      // last: above everything, and the first to be touched
        setContentView(root)
        hideSystemUi(); keepBarsAway()
        benchPhone = benchLog
        if (!Bench.active && !benchLog) { Updater.check(this); Reports.check(this) }
        // while a page is open and the renderer has frozen on its blurred frame, stop the GL loop entirely (no GPU,
        // no CPU in the background); restart it the moment the page closes
        val h = android.os.Handler(mainLooper)
        var lastOverlay = false
        var lastEdit = false
        var fixedFor = -1L
        var requestedRate = -1
        var benchBootT = 0L; var benchApplied = false
        h.post(object : Runnable {
            override fun run() {
                if (isDestroyed) return           // (it went on for ever behind the next page, and kept this one with its whole city)
                // the game's own window surface at a capped resolution ("Semplice": 720 lines): the final full-screen
                // pass then touches a third of the pixels, and the display hardware scales it up for free (the HUD
                // and menus are separate views and stay sharp)
                val vw = glView.width; val vh = glView.height
                if (vw > 0 && vh > 0) {
                    val rate = Thermal.fps()
                    readDisplay()
                    if (android.os.Build.VERSION.SDK_INT >= 30 && requestedRate != rate && glView.holder.surface.isValid) {
                        try {
                            requestModeFor(rate)
                            glView.holder.surface.setFrameRate(rate.toFloat(), Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
                            requestedRate = rate
                        } catch (_: Exception) { requestedRate = rate }
                    }
                    GameState.viewW = vw; GameState.viewH = vh
                    val maxH = Settings.surfaceShort(min(vw, vh)).coerceAtLeast(240)
                    val key = (vw.toLong() shl 32) or (vh.toLong() shl 16) or maxH.toLong()
                    if (key != fixedFor) {
                        fixedFor = key
                        val k = min(1f, maxH.toFloat() / min(vw, vh))
                        GameState.surfaceK = if (k < 0.99f) k else 1f
                        if (k < 0.99f) glView.holder.setFixedSize((vw * k).toInt(), (vh * k).toInt()) else glView.holder.setSizeFromLayout()
                    }
                }
                val hs = com.blazebaal.venice.render.HdrScreen; hs.tick(this@MainActivity, glView, Controls.screen == Screen.NONE && !Settings.simple)
                if (GameState.booted) { if (GameState.menuFrames > 120) hs.trust(this@MainActivity)
                    // the switch was moved: a new page, from the main menu only (no journey to lose there)
                    if (hs.can && !hs.forced && Settings.hdrScreen != hs.asked && Controls.screen == Screen.MENU && !Bench.active && !SelfTest.on) { Settings.save(this@MainActivity); recreate(); return } }
                if (Bench.active && GameState.booted) {
                    if (benchBootT == 0L) benchBootT = System.currentTimeMillis()
                    if (!benchApplied) { benchApplied = true; Bench.applyMode() }
                    if (Bench.autostart && Controls.screen == Screen.MENU && System.currentTimeMillis() - benchBootT > 4000) { Bench.autostart = false; screens.open(Screen.NONE) }
                }
                // the player's own test started over adb (the emulator check): --ez bench_phone true; the report goes to the log
                if (benchPhone && GameState.booted && Controls.screen == Screen.MENU) { if (benchBootT == 0L) benchBootT = System.currentTimeMillis() else if (System.currentTimeMillis() - benchBootT > 6000) { benchPhone = false; startPhoneTest(false, brief = intent?.getBooleanExtra("bench_brief", false) == true) } }
                // once, on the title screen, when no other dialog is in front: would you run the performance test?
                if (!Bench.active && !benchLog && !inviteChecked && GameState.booted && Controls.screen == Screen.MENU && hasWindowFocus()) { inviteChecked = true; if (!Reports.invited(this@MainActivity)) invite() }
                // the self-test sent to the background comes back to the pause menu: carry on from there
                if (SelfTest.on && Controls.screen == Screen.PAUSE && hasWindowFocus()) screens.open(Screen.NONE)
                // the player's performance test ends as soon as they open a page
                if (Bench.phone && Controls.screen != Screen.NONE) glView.queueEvent { Bench.stopPhone() }
                val overlay = Controls.screen == Screen.PAUSE || Controls.screen == Screen.SETTINGS || Controls.screen == Screen.CREDITS || Controls.screen == Screen.MAP || Controls.screen == Screen.ONLINE || Controls.screen == Screen.RACE || Controls.screen == Screen.HUD
                val edit = Controls.screen == Screen.HUD; if (edit != lastEdit) { lastEdit = edit; hud.invalidate(); glView.requestRender() }      // the frozen picture behind it: sharp, then blurred again
                val want = if (overlay && GameState.frozen) GLSurfaceView.RENDERMODE_WHEN_DIRTY else GLSurfaceView.RENDERMODE_CONTINUOUSLY
                if (overlay != lastOverlay || hud.stale) { lastOverlay = overlay; hud.invalidate() }      // blur / un-blur the HUD
                if (glView.renderMode != want) glView.renderMode = want
                if (Controls.screen == Screen.DEALER || Controls.screen == Screen.WORKSHOP || Controls.screen == Screen.FUEL || Controls.screen == Screen.STATION || Controls.screen == Screen.ARMORY) screens.postInvalidateOnAnimation()     // the showroom page follows the renderer's phases
                h.postDelayed(this, 50)
            }
        })
    }

    /** the display's refresh rates at its current resolution, and the rate it runs at right now (Android 12+ reports
     *  the rate this app is actually given) */
    private var modesAt = 0L
    private fun readDisplay() {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        try {
            val d = display ?: return
            val cur = d.mode
            // read again now and then: Power saving or the motion-smoothness setting change the modes while playing
            val now = android.os.SystemClock.uptimeMillis()
            if (Thermal.modes == null || now - modesAt > 3000L) {
                modesAt = now
                Thermal.modes = d.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
                    .map { it.refreshRate }.distinct().toFloatArray()
            }
            Thermal.displayHz = d.refreshRate
        } catch (_: Exception) { }
    }

    /** Ask for the display mode that shows [rate] evenly: 60 Hz for 60 fps (vsync then paces the frames, and the
     *  panel draws less power), 120 Hz for 120. It used to be always the highest mode, so 60 fps ran on a 120 Hz panel
     *  with a timer in between. */
    private fun requestModeFor(rate: Int) {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        try {
            val d = display ?: return
            val cur = d.mode
            val hz = com.blazebaal.venice.core.FramePace.modeFor(rate, Thermal.modes)
            val m = d.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
                .minByOrNull { if (hz > 0f) kotlin.math.abs(it.refreshRate - hz) else -it.refreshRate } ?: return
            window.attributes = window.attributes.apply { preferredDisplayModeId = m.modeId; preferredRefreshRate = m.refreshRate }
        } catch (_: Exception) { }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (loading?.back() == true) return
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
    override fun askText(title: String, message: String, hint: String, initial: String, done: (String) -> Unit) {
        runOnUiThread {
            // a compact dark card at the top of the screen; the keyboard stays a keyboard (landscape phones otherwise
            // put up the full-screen text editor: a white box and the keys over the whole game)
            val dp = resources.displayMetrics.density
            val input = android.widget.EditText(this).apply {
                this.hint = hint; setSingleLine(); setText(initial); setSelection(text.length)
                setTextColor(android.graphics.Color.WHITE); setHintTextColor(android.graphics.Color.argb(120, 255, 255, 255)); textSize = 18f
                imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI or android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN or android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                background = android.graphics.drawable.GradientDrawable().apply { setColor(android.graphics.Color.argb(255, 28, 34, 44)); cornerRadius = 12 * dp; setStroke((1.5f * dp).toInt(), android.graphics.Color.rgb(255, 199, 44)) }
                setPadding((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
                filters = arrayOf(android.text.InputFilter.LengthFilter(20))
            }
            val box = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.VERTICAL; setPadding((24 * dp).toInt(), (10 * dp).toInt(), (24 * dp).toInt(), 0)
                addView(android.widget.TextView(this@MainActivity).apply { text = message; setTextColor(android.graphics.Color.argb(180, 255, 255, 255)); textSize = 13f; setPadding(0, 0, 0, (10 * dp).toInt()) })
                addView(input)
            }
            val dlg = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title).setView(box)
                .setPositiveButton("OK") { _, _ -> done(input.text.toString()) }
                .setNegativeButton("Annulla", null).create()
            input.setOnEditorActionListener { _, a, _ -> if (a == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) { done(input.text.toString()); dlg.dismiss(); true } else false }
            dlg.window?.let { w ->
                w.setGravity(android.view.Gravity.TOP); w.attributes = w.attributes.apply { y = (12 * dp).toInt() }
                w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
                w.setBackgroundDrawable(android.graphics.drawable.GradientDrawable().apply { setColor(android.graphics.Color.argb(245, 12, 16, 22)); cornerRadius = 16 * dp })
            }
            dlg.show(); input.requestFocus()
        }
    }
    override fun share(text: String) {
        runOnUiThread {
            try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Invita")) } catch (_: Exception) { }
        }
    }

    override fun askAddress() {
        val input = android.widget.EditText(this).apply {
            hint = "Es. Cannaregio 3500 · Campo Santa Margherita"; setSingleLine(); setText(Settings.spawnName)
            setPadding(48, 32, 48, 32)
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Il tuo punto di partenza")
            .setMessage("Scrivi un indirizzo o un posto di Venezia: partirai dal posto barca più vicino.")
            .setView(input)
            .setPositiveButton("Cerca") { _, _ -> findAddress(input.text.toString().trim()) }
            .setNegativeButton("Annulla", null).show()
    }
    /** OpenStreetMap's Nominatim (no key; one request, with the app's name, as its rules ask), limited to the lagoon */
    private fun findAddress(q: String) {
        if (q.isEmpty()) return
        Thread {
            val msg = try {
                val url = java.net.URL("https://nominatim.openstreetmap.org/search?format=json&limit=1&countrycodes=it&bounded=1" +
                    "&viewbox=12.15,45.58,12.55,45.20&q=" + java.net.URLEncoder.encode("$q, Venezia", "UTF-8"))
                val c = url.openConnection() as java.net.HttpURLConnection
                c.setRequestProperty("User-Agent", "GTACTV-Venezia/1.0 (github.com/blazebaal104/venice-game)")
                c.connectTimeout = 8000; c.readTimeout = 8000
                val arr = org.json.JSONArray(c.inputStream.bufferedReader().readText())
                if (arr.length() == 0) "Non ho trovato \"$q\" a Venezia"
                else {
                    val o = arr.getJSONObject(0)
                    val p = com.blazebaal.venice.core.Places.project(o.getString("lat").toDouble(), o.getString("lon").toDouble(), GameState.lat0, GameState.lon0)
                    Controls.setSpawnX = p[0]; Controls.setSpawnY = p[1]; Controls.setSpawnName = q
                    null
                }
            } catch (e: Exception) { "Nessuna connessione: riprova" }
            if (msg != null) runOnUiThread { android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show() }
        }.start()
    }

    override fun phoneTest() {
        if (!renderer.ready || Bench.active) return
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Prova prestazioni")
            .setMessage("Veloce, 2 minuti: la barca va da sola sul Canal Grande, a Santa Lucia, al Ponte della Libertà, a Rialto e a San Marco, di giorno e di notte con la pioggia, con la grafica che usi adesso.\n\nCompleta, 5 minuti: sei posti, poi la barca si ferma e misura quanto costa ogni parte della grafica (lo schermo può sembrare strano: è normale).\n\nPrima: risparmio energetico spento, batteria sopra il 30%, telefono non in carica e non caldo.")
            .setPositiveButton("Veloce") { _, _ -> startPhoneTest(false, brief = true) }
            .setNeutralButton("Completa") { _, _ -> fullTest() }
            .setNegativeButton("Annulla", null).show()
    }
    private fun fullTest() {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Prova completa").setMessage("Con gli FPS che hai scelto nelle impostazioni, o con il limite a 120?")
            .setPositiveButton("I miei FPS") { _, _ -> startPhoneTest(false) }.setNeutralButton("120 FPS") { _, _ -> startPhoneTest(false, 120) }.setNegativeButton("Annulla", null).show()
    }
    private var inviteChecked = false
    private val benchLog by lazy { intent?.getBooleanExtra("bench_phone", false) == true }
    private var benchPhone = false
    /** shown once after the update (or the first install): the test and sending its result, yes or no. Not
     *  answered (the game closed): asked again next time */
    private fun invite() {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Invio dati facoltativo")
            .setMessage("Vuoi fare una prova veloce della grafica? La barca va da sola in cinque posti di Venezia (circa 2 minuti).\n\nI dati sulle prestazioni saranno raccolti e inviati a noi per analizzarli e migliorare il gioco: FPS, scatti, temperatura della batteria, modello del telefono, processore grafico, memoria, versione di Android e del gioco. Niente dati personali.\n\nFacendola ci aiuti a ottimizzare il gioco.")
            .setCancelable(false)
            .setPositiveButton("Sì, fai la prova") { _, _ -> Reports.setInvited(this); startPhoneTest(true, brief = true) }
            .setNegativeButton("No, grazie") { _, _ ->
                Reports.setInvited(this)
                AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Va bene!")
                    .setMessage("Non è stato inviato niente. Se cambi idea, trovi la prova in Impostazioni > Archivio > Prova prestazioni.")
                    .setPositiveButton("OK", null).show()
            }
            .show()
    }
    /** agreed: the player has already said yes to sending the result */
    private fun startPhoneTest(agreed: Boolean, target: Int = 0, brief: Boolean = false) {
        Settings.save(this)
        screens.open(Screen.NONE)
        // the page is closed first (an open page stops the run), then the run starts on the GL thread
        glView.queueEvent { Bench.startPhone(this, target, brief) { r -> runOnUiThread { if (!isFinishing) phoneResult(r, agreed) } } }
    }
    private fun phoneResult(r: JSONObject, agreed: Boolean) {
        val mode = if (Settings.simple) "Semplice" else "Realistica"
        val fps = r.optDouble("fps"); val low = r.optDouble("low1")
        Controls.screen = Screen.PAUSE
        // the GPU's time per part of the picture (phones where it can be measured): the heaviest four
        val gp = r.optJSONObject("gpuPass")
        val gpuLine = if (gp == null || gp.length() == 0) "" else "\nGPU per parte: " + gp.keys().asSequence().map { it to gp.optDouble(it) }.sortedByDescending { it.second }.take(4).joinToString(" · ") { "${it.first} ${it.second} ms" }
        val numbers = "Obiettivo: ${r.optInt("fpsTarget")} FPS · Limite finale ${r.optInt("fpsCap")} FPS\nFrame oltre 20 ms: ${r.optInt("over20ms")}\nP99: ${r.optDouble("p99Ms")} ms · 1% low: $low FPS · 0,1% low: ${r.optDouble("low01")} FPS\nScatti: ${r.optInt("hitches")} (caricamento: ${r.optInt("hitchUpload")}, risoluzione: ${r.optInt("hitchRetarget")})\nBatteria: ${r.optDouble("tempFrom")}° → ${r.optDouble("tempTo")}°$gpuLine"
        if (benchLog) { val t = r.toString(); for (i in t.indices step 3000) android.util.Log.i("VenicePerf", "PHONEREPORT " + t.substring(i, minOf(t.length, i + 3000))) }
        if(android.os.Build.VERSION.SDK_INT>=31) r.put("soc",android.os.Build.SOC_MODEL)
        val report = Reports.base(this, "bench").put("title", "$fps fps, 1% low $low").put("body", r.toString())
        fun dialog(text: String) = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("$fps FPS di media · $mode").setMessage("$numbers\n\n$text")
        fun ask(text: String) {
            dialog(text).setPositiveButton("Invia") { _, _ ->
                Reports.send(report) { ok -> runOnUiThread { android.widget.Toast.makeText(this, if (ok) "Inviato, grazie!" else "Non inviato: riprova con la connessione attiva", android.widget.Toast.LENGTH_LONG).show() } }
            }.setNegativeButton("Chiudi", null).show()
        }
        if (!agreed) ask("Inviando il risultato aiuti a ottimizzare il gioco per il tuo telefono. Si inviano solo le prestazioni, il modello e le versioni.")
        else Reports.send(report) { ok -> runOnUiThread {
            if (isFinishing) return@runOnUiThread
            if (ok) dialog("Risultato inviato. Grazie, ci aiuti a migliorare il gioco!").setPositiveButton("Chiudi", null).show()
            else ask("Il risultato non è partito: controlla la connessione e premi Invia.")
        } }
    }

    /** a swipe or a dialog brought the bars back: away with them again a moment later, wherever one is (they lay over the wall of cameras) */
    private val barsAway = Runnable { hideSystemUi() }
    private fun keepBarsAway() { window.decorView.setOnApplyWindowInsetsListener { v, i ->
        val shown = if (android.os.Build.VERSION.SDK_INT >= 30) i.isVisible(WindowInsets.Type.navigationBars()) || i.isVisible(WindowInsets.Type.statusBars()) else @Suppress("DEPRECATION") (i.systemWindowInsetBottom > 0 || i.systemWindowInsetTop > 0)
        v.removeCallbacks(barsAway); if (shown) v.postDelayed(barsAway, 1200L); v.onApplyWindowInsets(i) } }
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
    override fun onResume() { super.onResume(); glView.onResume(); com.blazebaal.venice.core.net.NetSession.wakeups++; SelfTest.resumes++; if (!Bench.active) Updater.onResume(this); if (Settings.liveWeather) Weather.start(); Vaporetti.start(this); Audio.start(this) }
    override fun onPause() {
        super.onPause(); GameRenderer.fastTrusted(this); com.blazebaal.venice.render.HdrScreen.trust(this); if(Bench.phone) glView.queueEvent { Bench.stopPhone() }; if (SelfTest.on) glView.preserveEGLContextOnPause = !SelfTest.dropGl; glView.onPause(); Settings.save(this); com.blazebaal.venice.core.Fuel.save(); Weather.stop(); Vaporetti.stop(); Audio.stop()
        // leaving the app mid-run opens the pause menu, so you don't come back to a boat already moving
        if (Controls.screen == Screen.NONE) Controls.screen = Screen.PAUSE
    }
    override fun onStop() { super.onStop(); if (SelfTest.on && SelfTest.renew) { SelfTest.renew = false; finish() } }
    override fun onTrimMemory(level: Int) { super.onTrimMemory(level)
        if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) return
        MemTrack.warn(if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE || level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) 1 else 2) }
    override fun onLowMemory() { super.onLowMemory(); MemTrack.warn(2) }
    override fun onDestroy() { com.blazebaal.venice.ui.MapLayer.forget(); renderer.shutdown(); super.onDestroy() }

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
