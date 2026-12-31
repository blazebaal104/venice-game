// Shared input + game state between the UI thread (touch/keys/HUD) and the GL thread.
package com.blazebaal.venice.ui

import android.content.Context
import kotlin.math.*

/** Which full-screen page is showing over the game (NONE = playing). */
enum class Screen { MENU, NONE, PAUSE, SETTINGS, MAP, CREDITS, ONLINE, CHARACTER, JOBS, DEALER, WORKSHOP, FUEL, STATION, RACE, ARMORY, /** the HUD being arranged (ui/HudEditor) */ HUD }

object Controls {
    // touch: throttle lever (stays where you leave it, like a real one: -1 full reverse .. 0 neutral .. 1 full ahead)
    @Volatile var lever = 0f
    @Volatile var leftHeld = false
    @Volatile var rightHeld = false
    /** analog steering pad: -1 (left) .. 1 (right), NaN when the pad is not touched */
    @Volatile var steerAnalog = Float.NaN
    @Volatile var engineOn = true
    /** outboard trim as the player sees it: 0 = fully in (bow down) .. 100 = fully out (bow up). Starts at 30. */
    @Volatile var trimPct = 30
    /** the power tilt past the end of the trim, 0..100, on an outboard ([hasTilt]) */ @Volatile var tiltPct = 0; @Volatile var hasTilt = false
    /** the power lift (a workshop extra): 0..100 %, its two arrows on the HUD only when it is fitted (hasJack) */
    @Volatile var jackPct = 0
    @Volatile var hasJack = false
    /** the boat's lights (nav lights, spot bar, LEDs, deck lights): one switch on the HUD, shown when any are fitted */
    @Volatile var lightsOn = false
    // fuel (core/Fuel): the HUD's requests, done by the renderer on its thread
    /** the ignition key was turned on the dash (the renderer plays the hand and starts or stops the engine) */
    @Volatile var keyRequest = false
    /** a tap on the dash in the helm view (0..1 of the screen; NaN none): the renderer finds the switch under it */
    @Volatile var dashTapX = Float.NaN; @Volatile var dashTapY = Float.NaN
    @Volatile var fuelDock = false; @Volatile var repairTow = false
    @Volatile var fuelTow = false; @Volatile var fuelPour = false; @Volatile var fuelLeave = false
    @Volatile var hasLights = false
    /** the same for the physics: -1 .. +1 */
    val trim get() = trimPct / 50f - 1f
    @Volatile var cameraMode = 0         // 0 chase, 1 high chase, 2 helm
    @Volatile var camYawDelta = 0f       // accumulated drag, consumed by the renderer
    @Volatile var camPitchDelta = 0f
    @Volatile var camHeld = false        // a finger is on the camera drag (keeps a looked-round view)
    // keyboard / gamepad
    @Volatile var kLeft = false; @Volatile var kRight = false; @Volatile var kUp = false; @Volatile var kDown = false
    /** one-shot requests from the UI to the GL thread */
    @Volatile var requestRespawn = false
    @Volatile var teleportX = Float.NaN; @Volatile var teleportY = Float.NaN; /** asked for on a page: the place's name, for the loading screen */ @Volatile var teleportName: String? = null
    /** a start point to snap to the nearest water and save (set from the map; the renderer does it, it knows the water) */
    @Volatile var setSpawnX = Float.NaN; @Volatile var setSpawnY = Float.NaN; @Volatile var setSpawnName = ""

    @Volatile var screen = Screen.MENU
    /** title screen: where the boat preview is drawn (screen px: left, top, right, bottom) and how it is turned */
    @Volatile var menuBoatRect = IntArray(4)
    /** the menu boat starts nearly bow-on to the camera, turned a little to show its side (then turns slowly) */
    @Volatile var menuBoatYaw = 2.55f
    /** rad/s, set by the finger, integrated and damped by the renderer */
    @Volatile var menuBoatSpin = 0f
    // ---- the character creator: the person being made (shown live), where to stand them, the camera, the turn
    @Volatile var charLook = com.blazebaal.venice.core.Look()
    /** 0..1 across the screen: where the person stands (the panels take the rest) */
    @Volatile var charCentre = 0.7f
    /** 0 whole body, 1 close on the face */
    @Volatile var charFocus = 0f
    @Volatile var charYaw = 0f
    @Volatile var charSpin = 0f
    @Volatile var charDragging = false
    @Volatile var charTouchT = 0L
    /** a person is still coming in (the page shows it) */
    @Volatile var charLoading = false
    // ---- the boat dealer's showroom (ui/DealerPage -> render/DealerScene): the boat looked at (0 yours at the dock,
    // 1.. BoatModels.FOR_SALE), the orbit about it, the zoom, where on screen it sits (NDC shift left of the panel)
    @Volatile var dealerSel = 0
    @Volatile var dealerYaw = 0f; @Volatile var dealerPitch = 0.28f; @Volatile var dealerZoom = 1f
    @Volatile var dealerSpin = 0f; @Volatile var dealerDragging = false
    @Volatile var dealerShift = 0f
    // ---- the workshops (ui/WorkshopPage -> render/WorkshopScene): the orbit is the dealer's (one page at a time); the
    // part of the boat the camera looks at for the category open, and the fitting previewed (null = as it is)
    /** the workshop menu's stage: its vertical offset (NDC) and its share of the screen width */
    @Volatile var wsShiftY = 0f
    @Volatile var wsStageK = 1f
    @Volatile var wsPart = "hull"
    @Volatile var wsPreview: com.blazebaal.venice.core.BoatMods? = null
    /** true while the player is in the title-screen flow (menu, and settings/credits opened from it) */
    @Volatile var menuContext = true
    /** the preview window shows the taxi (Lavori page) instead of the runabout */
    @Volatile var menuTaxi = false
    @Volatile var menuBoatTouchT = 0L
    @Volatile var menuBoatDragging = false
    /** the world stands still under a page; not under the workshop's or the dealer's menu (you are in the hall, in the city: its water, its
     *  traffic and its time go on)
     */
    val paused get() = screen != Screen.NONE && screen != Screen.WORKSHOP && screen != Screen.DEALER && screen != Screen.FUEL && screen != Screen.STATION

    fun steer(): Float {
        if (com.blazebaal.venice.Bench.drive && screen == Screen.NONE) return com.blazebaal.venice.Bench.steer
        val a = steerAnalog
        if (!a.isNaN()) {
            // response curve: fine control around the centre, full lock at the edges
            val s = sign(a) * abs(a).pow(1.35f) * Settings.steerSensitivity
            return (-s).coerceIn(-1f, 1f)
        }
        var s = 0f
        if (leftHeld || kLeft) s += 1f
        if (rightHeld || kRight) s -= 1f
        return s.coerceIn(-1f, 1f)
    }
    fun throttle(): Float {
        if (com.blazebaal.venice.Bench.drive && screen == Screen.NONE) return com.blazebaal.venice.Bench.thr
        if (kUp) return 1f
        if (kDown) return -1f
        return lever.coerceIn(-1f, 1f)
    }
}

object GameState {
    /** the power lift: how much the prop is ventilating (0 biting .. 1 out of the water), for the HUD */
    @Volatile var propVent = 0f
    /** the propeller is turning in the air: the plate beside the gauges */ @Volatile var propOut = false
    // fuel for the HUD: the tank (0..1, litres, capacity), the fuel's name, dry / coughing, the cans, the pour, the
    // station on offer (its name, "" = none), the nearest station (bearing from the bow, rad; distance m; name), the tow
    @Volatile var fuelBoatId = "starter"
    // the dashboard: this boat's top speed (the dial's scale), the revs and their limit, the engine's temperature, the
    // oil lamp; the ignition key's turn (-1 none, else seconds since it was turned) and which way
    @Volatile var topKmh = 140f; @Volatile var rpm = 0f; @Volatile var rpmMax = 6000f; @Volatile var engineTemp = 20f; @Volatile var oilWarn = false
    @Volatile var keyT = -1f; @Volatile var keyOn = true
    @Volatile var fuelFrac = 1f; @Volatile var fuelL = 0f; @Volatile var fuelCap = 0f; @Volatile var fuelName = "Benzina"
    @Volatile var fuelDry = false; @Volatile var fuelCough = false; @Volatile var fuelCans = 0; @Volatile var fuelCanL = 0
    @Volatile var fuelPourK = 0f; @Volatile var fuelOffer = ""; @Volatile var fuelNearBearing = 0f; @Volatile var fuelNearDist = 0f
    @Volatile var fuelNearName = ""; @Volatile var fuelTowFee = 0L; @Volatile var fuelTowFree = false; @Volatile var fuelBlack = 0f
    /** the character studio could not start on this phone (shown on the PERSONAGGIO page) */
    @Volatile var studioError = ""
    /** the other players' names on the screen this frame (x, y as 0..1 of the view), drawn by the HUD */
    
    class Tag(val x: Float, val y: Float, val name: String, val dist: Float, val wrecked: Boolean, /** in my race: his place, 0 not in it */ val place: Int = 0, /** one goes through him just now */ val ghost: Boolean = false)
    @Volatile var tags: List<Tag> = emptyList()
    /** the other players for the minimap and the map: x, y, heading, name */
    class Player(val x: Float, val y: Float, val h: Float, val name: String, /** the building they are inside of, "": out on the water */ val inside: String = "")
    @Volatile var players: List<Player> = emptyList()
    /** the emergency boats on the water for the map: x, y, heading (rad), kind (MapIcons.AMBULANCE/POLICE/FIRE) */
    class Emerg(val x: Float, val y: Float, val h: Float, val kind: Int)
    @Volatile var emergency: List<Emerg> = emptyList()
    /** testing: show this local hour instead of the clock (NaN: real time) */
    @Volatile var hourOverride = Float.NaN
    /** the previous session's crash, shown once on the menu (empty: none) */
    @Volatile var lastCrash = ""
    // boot: the loading screen shows these until everything is ready
    @Volatile var bootProgress = 0f
    @Volatile var bootStage = ""
    @Volatile var bootError = ""
    @Volatile var booted = false
    /** frames of the 3D title screen drawn so far (the loading screen only lifts once the menu behind it is settled) */
    @Volatile var menuFrames = 0
    /** the game view's size in screen pixels (its GL surface may be rendered smaller and scaled up) */
    @Volatile var viewW = 0; @Volatile var viewH = 0
    /** a page is open over the game and the renderer has frozen on a blurred frame (no GPU work until it closes) */
    @Volatile var frozen = false
    @Volatile var x = 0f
    @Volatile var y = 0f
    @Volatile var heading = 0f
    @Volatile var speedKmh = 0f
    @Volatile var topSpeedKmh = 0f
    @Volatile var tripSeconds = 0f
    @Volatile var fps = 0f
    @Volatile var diag2 = ""
    @Volatile var renderScale = 1f
    /** the game's window surface as a share of the screen (1 = native; smaller: the display hardware scales it up) */
    @Volatile var surfaceK = 1f
    @Volatile var tilesLoaded = 0
    @Volatile var tilesWanted = 1
    @Volatile var loading = true
    @Volatile var minX = 0f
    @Volatile var minY = 0f
    @Volatile var distanceM = 0f
    @Volatile var boatPitch = 0f
    @Volatile var porpoising = 0f
    /** map-metre projection origin (Campanile di San Marco), set once the map is read */
    @Volatile var lat0 = 45.4340; @Volatile var lon0 = 12.3389
    /** waypoint in world metres, NaN when none */
    @Volatile var wpX = Float.NaN; @Volatile var wpY = Float.NaN
    @Volatile var wpName = ""
    fun hasWaypoint() = !wpX.isNaN()
    /** the pin belongs to a job: its route is made for the job's boat, and the job's banner shows the way (no loose arrow) */
    @Volatile var wpJob = false
    fun jobWaypoint(x: Float, y: Float, name: String) { wpX = x; wpY = y; wpName = name; wpJob = true }
    /** a job's own vessel (police, ambulance, cargo, gondola): no fuel of yours; [noMotor]: rowed, no engine controls at all */
    @Volatile var serviceBoat = false; @Volatile var noMotor = false
    /** set by the renderer: plans the route to a pin right now, even while the game is frozen behind a page (the map) */
    @Volatile var planHook: ((Float, Float) -> Unit)? = null
    // ---- the taxi shift (render/GameRenderer.taxiTick writes, the HUD and the Lavori page read / ask)
    /** the page asks: 1 = start the shift, 2 = end it */
    @Volatile var taxiRequest = 0
    /** another job's shift: a job id to start it, "-" to end the one running (GL thread clears it) */
    @Volatile var jobRequest: String? = null
    /** the job whose card is on the screen ("" none): the renderer gets its pontoon ready */
    @Volatile var jobPeek = ""
    /** the last starts and how long they took (StartLog), for the performance test's report */ @Volatile var starts: () -> List<String> = { emptyList() }
    /** the fisherman's HUD: what the GL thread knows (phase ordinal of core.Fishing.Phase, -1 off) and the buttons' taps */
    @Volatile var fishPhase = -1
    @Volatile var fishZone = ""
    @Volatile var fishMarket = ""       // the market whose dock the boat is at ("" none)
    @Volatile var fishMarketOpen = false
    /** the hull's zones (core/HullZones: bow, port, starboard, stern), for the HUD */
    @Volatile var zones = floatArrayOf(100f, 100f, 100f, 100f)
    /** the tow to a workshop: its fee in euro (0 free with insurance, -1 not offered) */
    @Volatile var repairTowFee = -1
    /** the traghetto's mooring: ready, what is missing, the tap */
    @Volatile var errandCan = false
    @Volatile var errandHint = ""
    @Volatile var errandMoor = false
    /** the police call's phase (core.Pursuit.Phase ordinal, -1 off) */
    @Volatile var policePhase = -1
    /** the traghetto's phase (core.Traghetto.Phase ordinal, -1 off); the oar itself is in jobs/TraghettoRun */
    @Volatile var traghettoPhase = -1
    @Volatile var taxiOn = false
    /** 0 off, 1 going to the call, 2 mooring in, 3 boarding, 4 riding, 5 mooring out, 6 getting off, 7 paid */
    @Volatile var taxiPhase = 0
    @Volatile var moorRequest = false
    @Volatile var moorCan = false
    @Volatile var moorHint = ""
    @Volatile var taxiStars = 5f
    @Volatile var taxiDest = ""
    @Volatile var taxiSay = ""; @Volatile var taxiSayWho = ""; @Volatile var taxiSayAt = 0L
    @Volatile var taxiEarned = 0f; @Volatile var taxiRides = 0
    /** the last fare, shown on the result card: fare, tip, stars, method, comment; the time it came */
    @Volatile var taxiResult: String = ""; @Volatile var taxiResultAt = 0L
    @Volatile var taxiPlayerPreset = ""
    /** somewhere the player asked to be taken to */ fun setWaypoint(x: Float, y: Float, name: String) { wpJob = false; wpX = x; wpY = y; wpName = name; planHook?.invoke(x, y) }
    fun clearWaypoint() { wpJob = false; wpX = Float.NaN; wpY = Float.NaN; wpName = ""; route = null; routeDraw = null; routeDashed = false }
    /** the navigator's route along the canals (x0, y0, x1, y1...), where to steer now, and the distance left on it */
    @Volatile var route: FloatArray? = null
    /** true when no route through the water was found and [route] is only the straight line to the pin: the maps
     *  draw it dashed, so it reads as a direction, never as a course through the canals (it may cross land) */
    @Volatile var routeDashed = false
    /** what the maps draw: from the boat itself, a smooth curve from its bow into the route ahead, then the rest of
     *  the route; the part already sailed is gone (rebuilt every frame) */
    @Volatile var routeDraw: FloatArray? = null
    /** major crashes counted (0..5, the boat blows up at 5), a flash 0..1 when one counts; the WASTED text 0..1 and the fade to black 0..1 */
    @Volatile var hits = 0
    @Volatile var healthFlash = 0f
    @Volatile var wasted = 0f
    /** Whoever darkens the picture says so again every frame ([blackAt]); nobody for a moment, and it comes back by itself (GameRenderer.lightAgain). It used to stay for ever when
     *  whoever had asked for it was gone: a prisoner handed in from another berth, SALTA on the way back aboard - the loading screen that never ended */
    var black: Float get() = dark; set(v) { dark = v; blackAt = System.nanoTime() }
    @Volatile private var dark = 0f; @Volatile private var blackAt = 0L
    /** nobody has asked for it lately: light again, a little every frame */ fun lighten(dt: Float) { if (dark > 0f && System.nanoTime() - blackAt > 400_000_000L) dark = (dark - dt * 2.2f).coerceAtLeast(0f) }
    /** the fade out before a shift starts or ends */
    @Volatile var jobBlack = 0f
    @Volatile var wrecked = false
    /** the fire inside the boat, seen from in it, 0..1 */ @Volatile var fire = 0f; /** render/InFire has drawn it: the HUD needn't */ @Volatile var fireSeen = false
    @Volatile var aimX = Float.NaN; @Volatile var aimY = Float.NaN
    @Volatile var routeLeft = 0f
    fun waypointDistance() = if (!hasWaypoint()) 0f else if (route != null) routeLeft else hypot(wpX - x, wpY - y)
    /** width of the water across the boat (m), for the minimap zoom */
    @Volatile var canalWidth = 120f
    /** cache pre-build progress (0..1), -1 when idle */
    @Volatile var prebuild = -1f
}

/** Everything the player can change, saved between sessions. */
object Settings {
    const val PERFORMANCE = 0; const val BALANCED = 1; const val QUALITY = 2; const val ULTRA = 3

    // ---- graphics
    @Volatile var quality = BALANCED
    /** "Semplice" graphics for low-end phones: simple water, no planar reflection, no wake simulation, no HDR/bloom/shadows */
    @Volatile var simple = false
    /** radius (m) of the loaded world: everything past it is unloaded and hidden in the fog. 256 m = one chunk (map tile). */
    @Volatile var renderDistance = 512f
    @Volatile var vegetationDistance = 180f
    @Volatile var detailDistance = 240f
    /** 0 = dynamic resolution, otherwise a fixed internal resolution in percent */
    @Volatile var resolution = 0
    @Volatile var fpsTarget = 60
    @Volatile var shadows = true
    @Volatile var reflections = true
    @Volatile var bloom = true
    @Volatile var sharpen = 0.5f
    /** 0 light .. 1 normal .. 2 thick: how far before the render-distance edge the fog builds up */
    @Volatile var fogDensity = 1
    @Volatile var showFps = false
    // ---- controls
    @Volatile var analogSteering = true
    /** 0 timone (slider), 1 frecce, 2 volante (wheel, stops at ±90°) */
    @Volatile var steerMode = 0
    @Volatile var steerSensitivity = 1f
    @Volatile var cameraSensitivity = 1f
    /** how much the view is shaken (speed, knocks, the pistol), and how bright flashes are: 0 none .. 1 all */
    @Volatile var shake = 1f; @Volatile var flashes = 1f
    @Volatile var vibration = true
    @Volatile var speedUnit = 0          // 0 km/h, 1 knots, 2 mph
    @Volatile var hudScale = 1f
    @Volatile var minimapNorthUp = false
    /** satellite underlay on the map/minimap (online Esri tiles; off = bundled vector map only) */
    @Volatile var mapSatellite = true
    // ---- audio (the mixer's levels: audio/Audio, docs/sound.md)
    @Volatile var volMaster = 0.8f
    @Volatile var volEngine = 0.8f
    @Volatile var volAmbience = 0.6f
    @Volatile var volSfx = 0.8f
    /** the police radio and everybody who speaks; the sirens */
    @Volatile var volVoice = 0.9f
    @Volatile var volSiren = 0.8f
    @Volatile var volTraffic = 0.8f
    /** the water, 0.8: as it has always been. Its three parts used to follow the engine's, the ambience's and the effects' sliders: they stay for
     *  good where those stood for this player the first time the game ran with a slider of its own for the water */
    @Volatile var volWater = 0.8f; @Volatile var waterBow = 0.8f; @Volatile var waterLap = 0.6f; @Volatile var waterFx = 0.8f
    /** the music (audio/Music): nothing plays in it yet */ @Volatile var volMusic = 0.7f
    /** menu click: 0 off, 1 tick, 2 pop, 3 bell, 4 wood, 5 drop */
    @Volatile var clickSound = 2
    @Volatile var volUi = 0.8f
    // ---- world
    @Volatile var liveWeather = true
    /** boat damage, smoke, explosion and WASTED (experimental: can be turned off) */
    @Volatile var damage = true
    /** forgiving mooring: any angle, faster (off: come in parallel and slow, like a real helmsman) */
    @Volatile var easyMoor = false
    /** the tutorial's cards and the contextual hints (core/Tutorial) */
    @Volatile var tutorial = true
    /** the colour grade by time of day and weather in the final pass (free: same pixel, no texture) */
    @Volatile var colorGrade = true
    /** rain: stone turns dark and glossy ; rings on the canals and softer reflections ; the finest grain, against bands in dark skies and fog */
    @Volatile var wetStone = true; @Volatile var wetWater = true; @Volatile var canalLight = true; @Volatile var dither = true
    /** Realistica: the eye gets used to the light (core/EyeAdapt) */ @Volatile var eye = true; /** the HDR window (render/HdrScreen), from the next page on */ @Volatile var hdrScreen = false
    @Volatile var liveVaporetti = true
    /** the boats' navigation lights after dark */
    @Volatile var navLights = true
    /** where you start and come back after a wreck: false the Rialto, true the place picked on the map or by address */
    @Volatile var spawnCustom = false
    @Volatile var spawnX = -330f; @Volatile var spawnY = 380f; @Volatile var spawnH = 0.72f
    @Volatile var spawnName = ""
    /** multiplayer (test): play in the shared room, see the others, the NPC boats from the room's host */
    @Volatile var online = false
    @Volatile var playerName = ""
    /** the player's character (core/Look code); empty until one is made in PERSONAGGIO */
    @Volatile var character = ""
    /** the player has typed a name (else it's the made-up "Giocatore 123" and we ask before going online) */
    @Volatile var nameChosen = false
    /** your own friend code (made once on this phone) and your friends: "CODE=Name;CODE=Name" */
    @Volatile var friendCode = ""
    @Volatile var friends = ""
    /** send errors to the game's makers (Reports): 0 ask, 1 always, 2 never */
    @Volatile var reports = 0
    @Volatile var language = 0           // 0 italiano, 1 english
    /** 0 the real time of day in Venice (sun, moon, night), 1 always afternoon */
    @Volatile var dayNight = 0
    /** settings from before the far-city update (or none): tune them to the phone once */
    @Volatile var needsTune = true
    /** settings from before build 9: a 60 saved by the old defaults on a phone that can do more (the S26 played at 60) */
    @Volatile var needsFpsRetune = false

    /** highest internal resolution (fraction of the screen) the dynamic scaler may use */
    fun maxScale() = if (resolution > 0) resolution / 100f else if (simple) 0.7f else when (quality) { PERFORMANCE -> 0.8f; else -> 1.0f }
    /** the internal resolution's short side, at most (pixels): a 1080p or 1440p screen no longer means rendering
     *  the whole HDR scene at 1080p+ - the sharpening in the final pass makes up for it */
    fun maxShortPx() = if (resolution > 0) 4096 else if (simple) 600 else when (quality) { PERFORMANCE -> 640; BALANCED -> 720; QUALITY -> 864; else -> 1080 }
    /** the short side (pixels) of the game's window surface on a screen whose short side is [nativeShort]: exactly the
     *  largest internal resolution the preset may render. The final pass then draws 1:1 and the display hardware does
     *  the upscale for free (it used to be drawn at up to 1440 lines). The HUD and menus are separate views: sharp. */
    fun surfaceShort(nativeShort: Int): Int =
        if (resolution > 0) (nativeShort * resolution / 100f).toInt()
        else minOf(maxShortPx(), (nativeShort * maxScale()).toInt())
    /** the dynamic resolution's floor, as a share of [surfaceShort] */
    fun minShare(): Float = if (resolution > 0) (if (simple) 1f else 0.75f) else minScale() / maxScale()
    /** Realistica: how many frames the water's mirror image may be reused while the camera moves (0 = redrawn every frame) */
    fun reflectionReuse() = when (quality) { PERFORMANCE -> 2; BALANCED, QUALITY -> 1; else -> 0 }
    /** Realistica: how far (m) the mirror image draws the city */
    fun reflectionDistance() = when (quality) { PERFORMANCE -> 140f; BALANCED -> 180f; QUALITY -> 220f; else -> 260f }
    /** texture detail: 0 low (half-size textures, for weak GPUs), 1 full. Applied at the next start. */
    @Volatile var texQuality = 1
    /** radius (m) of the fully detailed city around you; past it, out to the render distance, the light far version */
    // (Ultra used to keep the full city out to 700 m: that much detailed geometry ran every phone out of memory)
    fun detailRadius() = (if (simple) 256f else when (quality) { PERFORMANCE -> 300f; BALANCED -> 420f; QUALITY -> 500f; else -> 560f }).coerceAtMost(renderDistance)
    /** a phone whose GPU or memory can't carry the realistic look: entry-level and mid-range Mali, PowerVR, older Adreno */
    fun lowEnd(gpu: String, ramMb: Long): Boolean = tier(gpu, ramMb) <= 1

    const val TIER_LOW = 0; const val TIER_MID = 1; const val TIER_HIGH = 2; const val TIER_FLAGSHIP = 3
    /** what the phone can carry, from its GPU name (GL_RENDERER + vendor) and memory (MB, 0 unknown):
     *  low (Galaxy A15, Tab S6 Lite), mid (Galaxy A55), high, flagship (Galaxy S26). Unknown GPUs count as mid. */
    fun tier(gpu: String, ramMb: Long): Int {
        val g = gpu.lowercase()
        var t = TIER_MID
        val adreno = Regex("adreno[^0-9]*(\\d{3})").find(g)?.groupValues?.get(1)?.toIntOrNull()
        val xclipse = Regex("xclipse[^0-9]*(\\d{3})").find(g)?.groupValues?.get(1)?.toIntOrNull()
        val mali = Regex("mali-g(\\d{2,3})").find(g)?.groupValues?.get(1)?.toIntOrNull()
        when {
            adreno != null -> t = when { adreno < 620 -> TIER_LOW; adreno < 650 -> TIER_MID; adreno < 740 -> TIER_HIGH; else -> TIER_FLAGSHIP }
            xclipse != null -> t = when { xclipse < 900 -> TIER_MID; xclipse < 940 -> TIER_HIGH; else -> TIER_FLAGSHIP }
            "immortalis" in g -> t = TIER_FLAGSHIP
            mali != null -> t = when {
                mali < 57 -> TIER_LOW                                    // G31, G51, G52
                mali < 70 -> if (mali == 57 && "mc2" in g) TIER_LOW else TIER_MID     // G57 MC2 (A15) / G68 (A55)
                mali < 100 -> TIER_HIGH                                  // G76, G77, G78
                mali < 700 -> TIER_MID                                   // G610 / G615 (mid-range of the new naming)
                else -> if (Regex("mc(\\d+)").find(g)?.groupValues?.get(1)?.toIntOrNull()?.let { it >= 10 } == true) TIER_FLAGSHIP else TIER_HIGH  // G710/G715/G720
            }
            "mali-t" in g || "powervr" in g || "ge8" in g -> t = TIER_LOW
            "bxm" in g -> t = TIER_MID
        }
        // memory caps it: 4 GB phones were killed for memory on anything heavier
        if (ramMb in 1..4500) t = TIER_LOW
        else if (ramMb in 4501..6500 && t > TIER_MID) t = TIER_MID
        else if (ramMb in 6501..9000 && t > TIER_HIGH) t = TIER_HIGH
        return t
    }
    /** first start (or an update that re-tunes): the look, distance and frame rate the phone can carry */
    fun autoTune(gpu: String, ramMb: Long) {
        when (tier(gpu, ramMb)) {
            TIER_LOW -> { applyMode(true); texQuality = 0; renderDistance = 384f; fpsTarget = 60 }
            TIER_MID -> { applyMode(true); texQuality = 1; renderDistance = 512f; fpsTarget = 60 }
            // S20-S23 class: as fast as the panel and the GPU go (the dynamic resolution takes the load; Thermal.fps never
            // asks for more than the display can show). A 60 cap here kept 120 Hz phones at 60.
            TIER_HIGH -> { applyMode(false); texQuality = 1; applyPreset(BALANCED); fpsTarget = 120 }
            else -> { applyMode(false); texQuality = 1; applyPreset(BALANCED); fpsTarget = 120 }   // steps down to 60 by itself (Thermal.load) if the GPU can't hold it
        }
        resolution = 0
    }
    /** Realistica: the distance (m) within which walls get the full procedural facade shader (beyond, the light one) */
    fun facadeDetailM() = when (quality) { PERFORMANCE -> 40f; BALANCED -> 60f; QUALITY -> 75f; else -> 95f }
    /** Realistica: the water's mirror image, as a share of the screen's resolution */
    fun reflectionScale() = when (quality) { PERFORMANCE -> 0.33f; BALANCED -> 0.40f; QUALITY -> 0.46f; else -> 0.5f }
    /** lowest it may drop to: never below 70 % any more, that is what made the city look like 144p */
    // Realistica: the dynamic resolution may go down to 75 % of the chosen one to hold the frame rate (a fixed
    // "Risoluzione" used to pin it: on an S21 Ultra that meant 100 % at 15-20 fps)
    fun minScale(): Float = if (resolution > 0) resolution / 100f * minShare() else if (simple) 0.5f else when (quality) { PERFORMANCE -> 0.65f; BALANCED -> 0.75f; else -> 0.75f }
    /** the two looks: realistic (everything) or simple (playable on an A15) */
    fun applyMode(simpleMode: Boolean) {
        simple = simpleMode
        if (simpleMode) { applyPreset(PERFORMANCE); renderDistance = 384f; vegetationDistance = 80f; detailDistance = 120f; shadows = false; reflections = false; bloom = false; sharpen = 0.3f }
        else { applyPreset(BALANCED); sharpen = 0.5f }
    }

    /** a step down after the phone ran out of memory; false when it has plenty or is down there already */
    fun lighter(ramMb: Long): Boolean {
        if (ramMb !in 1..6500 || simple && texQuality == 0 && renderDistance <= 384f) return false
        if (!simple) applyMode(true)
        texQuality = 0; renderDistance = min(renderDistance, 384f); return true
    }

    /** Quality presets set the distances too; the player can still fine-tune them afterwards. */
    fun applyPreset(q: Int) {
        quality = q
        when (q) {
            PERFORMANCE -> { renderDistance = 384f; vegetationDistance = 110f; detailDistance = 160f; shadows = false; reflections = true; bloom = false }
            BALANCED -> { renderDistance = 512f; vegetationDistance = 180f; detailDistance = 240f; shadows = true; reflections = true; bloom = true }
            QUALITY -> { renderDistance = 768f; vegetationDistance = 260f; detailDistance = 330f; shadows = true; reflections = true; bloom = true }
            else -> { renderDistance = 896f; vegetationDistance = 300f; detailDistance = 380f; shadows = true; reflections = true; bloom = true }
        }
    }

    fun chunks() = renderDistance / 256f

    fun speed(kmh: Float) = when (speedUnit) { 1 -> kmh / 1.852f; 2 -> kmh / 1.609f; else -> kmh }
    fun speedLabel() = when (speedUnit) { 1 -> "NODI"; 2 -> "MPH"; else -> "KM/H" }

    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences("venice", Context.MODE_PRIVATE)
        quality = p.getInt("quality", BALANCED)
        renderDistance = p.getFloat("renderDistance", 512f).coerceAtMost(1024f); vegetationDistance = p.getFloat("vegDistance", 180f); detailDistance = p.getFloat("detailDistance", 240f)
        resolution = p.getInt("resolution", 0)
        // the old default of 120 FPS pushed the dynamic resolution down to 50 % on most phones
        fpsTarget = if (p.getInt("settingsVersion", 1) < 2) 60 else p.getInt("fps", 60)
        shadows = p.getBoolean("shadows", true); reflections = p.getBoolean("reflections", true); bloom = p.getBoolean("bloom", true)
        sharpen = if (p.getInt("settingsVersion", 1) < 3) 0.5f else p.getFloat("sharpen", 0.5f); fogDensity = p.getInt("fog", 1)
        showFps = if (p.getInt("settingsVersion", 1) < 4) false else p.getBoolean("showFps", false)
        analogSteering = p.getBoolean("analog", true); steerMode = p.getInt("steerMode", if (analogSteering) 0 else 1); steerSensitivity = p.getFloat("steerSens", 1f); cameraSensitivity = p.getFloat("camSens", 1f); shake = p.getFloat("shake", 1f); flashes = p.getFloat("flashes", 1f)
        vibration = p.getBoolean("vibration", true); speedUnit = p.getInt("speedUnit", 0); hudScale = p.getFloat("hudScale", 1f); Hud.text = p.getString("hudLayout", "") ?: ""
        minimapNorthUp = p.getBoolean("northUp", false); mapSatellite = p.getBoolean("mapSatellite", true)
        volMaster = p.getFloat("volMaster", 0.8f); volEngine = p.getFloat("volEngine", 0.8f); volAmbience = p.getFloat("volAmbience", 0.6f)
        liveWeather = p.getBoolean("liveWeather", true); damage = p.getBoolean("damage", true); easyMoor = p.getBoolean("easyMoor", false); tutorial = p.all["tutorial"] as? Boolean ?: true; colorGrade = p.getBoolean("colorGrade", true); wetStone = p.getBoolean("wetStone", true); wetWater = p.getBoolean("wetWater", true); canalLight = p.getBoolean("canalLight", true); dither = p.getBoolean("dither", true); eye = p.getBoolean("eye", true); hdrScreen = p.getBoolean("hdrScreen", false); com.blazebaal.venice.core.Insurance.level = p.getInt("insurance", 0); com.blazebaal.venice.core.Mooring.easy = easyMoor; language = p.getInt("language", 0)
        liveVaporetti = p.getBoolean("liveVaporetti", true); reports = p.getInt("reports", 0); navLights = p.getBoolean("navLights", true)
        spawnCustom = p.getBoolean("spawnCustom", false); spawnX = p.getFloat("spawnX", -330f); spawnY = p.getFloat("spawnY", 380f); spawnH = p.getFloat("spawnH", 0.72f); spawnName = p.getString("spawnName", null) ?: ""
        online = false                              // you go online from the menu each time (GIOCA ONLINE)
        friendCode = p.getString("friendCode", null) ?: ""
        if (!com.blazebaal.venice.online.Lobby.validCode(friendCode)) { friendCode = com.blazebaal.venice.online.Lobby.newCode(); p.edit().putString("friendCode", friendCode).apply() }
        friends = p.getString("friends", null) ?: ""
        playerName = p.getString("playerName", null) ?: ("Giocatore " + (100 + java.util.Random().nextInt(900)))
        character = p.getString("character", null) ?: ""
        nameChosen = p.getBoolean("nameChosen", false)
        simple = p.getBoolean("simple", false)
        dayNight = p.getInt("dayNight", 0)
        texQuality = p.getInt("texQuality", 1)
        // 6: the re-tuned presets and GPU tiers (once on every phone: some 4 GB phones were on settings that killed them)
        // 7: lighter flagship default (Quality@120 ran no faster than before) and the resolution caps
        needsTune = p.getInt("settingsVersion", 1) < 7
        // 9: the old defaults saved 60 fps on every phone above the low tier (and the S26 ran its benchmark at 120 but
        // played at 60): a high-end phone still on 60 goes to 120 once (GameRenderer, where the GPU is known)
        needsFpsRetune = p.getInt("settingsVersion", 1) < 9
        // 8: 90 fps only plays evenly on a 90 Hz panel (it alternates 8 and 17 ms frames on a 60/120 Hz one): a 90
        // setting becomes 120, which FramePace brings down to what the display shows evenly. Nothing else is reset.
        if (p.getInt("settingsVersion", 1) < 8 && fpsTarget == 90) fpsTarget = 120
        // and the low tier's automatic 30 (build 333) becomes 60: it now falls back to a steady 30 by itself
        if (p.getInt("settingsVersion", 1) < 8 && fpsTarget == 30 && p.getBoolean("simple", false) && p.getInt("texQuality", 1) == 0) fpsTarget = 60
        clickSound = p.getInt("clickSound", 2); volUi = p.getFloat("volUi", 0.8f); volSfx = p.getFloat("volSfx", 0.8f); volVoice = p.getFloat("volVoice", 0.9f); volSiren = p.getFloat("volSiren", 0.8f); volTraffic = p.getFloat("volTraffic", 0.8f)
        fun was(v: Float, d: Float) = if (v < 0.05f) d else v
        volWater = p.getFloat("volWater", 0.8f); waterBow = p.getFloat("waterBow", was(volEngine, 0.8f)); waterLap = p.getFloat("waterLap", was(volAmbience, 0.6f)); waterFx = p.getFloat("waterFx", was(volSfx, 0.8f)); volMusic = p.getFloat("volMusic", 0.7f)
    }
    fun save(ctx: Context) {
        com.blazebaal.venice.Bench.beforeSave()
        ctx.getSharedPreferences("venice", Context.MODE_PRIVATE).edit()
            .putInt("settingsVersion", 9).putInt("texQuality", texQuality)
            .putInt("quality", quality).putFloat("renderDistance", renderDistance).putFloat("vegDistance", vegetationDistance).putFloat("detailDistance", detailDistance)
            .putInt("resolution", resolution).putInt("fps", fpsTarget)
            .putBoolean("shadows", shadows).putBoolean("reflections", reflections).putBoolean("bloom", bloom)
            .putFloat("sharpen", sharpen).putInt("fog", fogDensity).putBoolean("showFps", showFps)
            .putBoolean("analog", analogSteering).putInt("steerMode", steerMode).putFloat("steerSens", steerSensitivity).putFloat("camSens", cameraSensitivity).putFloat("shake", shake).putFloat("flashes", flashes)
            .putBoolean("vibration", vibration).putInt("speedUnit", speedUnit).putFloat("hudScale", hudScale).putString("hudLayout", Hud.text).putBoolean("northUp", minimapNorthUp).putBoolean("mapSatellite", mapSatellite)
            .putFloat("volMaster", volMaster).putFloat("volEngine", volEngine).putFloat("volAmbience", volAmbience)
            .putBoolean("liveWeather", liveWeather).putBoolean("damage", damage).putBoolean("easyMoor", easyMoor).putBoolean("tutorial", tutorial).putBoolean("colorGrade", colorGrade).putBoolean("wetStone", wetStone).putBoolean("wetWater", wetWater).putBoolean("canalLight", canalLight).putBoolean("dither", dither).putBoolean("eye", eye).putBoolean("hdrScreen", hdrScreen).putInt("insurance", com.blazebaal.venice.core.Insurance.level).putBoolean("liveVaporetti", liveVaporetti).putBoolean("navLights", navLights).putBoolean("spawnCustom", spawnCustom).putFloat("spawnX", spawnX).putFloat("spawnY", spawnY).putFloat("spawnH", spawnH).putString("spawnName", spawnName).putBoolean("online", online).putString("friendCode", friendCode).putString("friends", friends).putBoolean("nameChosen", nameChosen).putString("playerName", playerName).putString("character", character).putInt("reports", reports).putInt("language", language)
            .putBoolean("simple", simple).putInt("dayNight", dayNight).putInt("clickSound", clickSound).putFloat("volUi", volUi).putFloat("volSfx", volSfx).putFloat("volVoice", volVoice).putFloat("volSiren", volSiren).putFloat("volTraffic", volTraffic)
            .putFloat("volWater", volWater).putFloat("waterBow", waterBow).putFloat("waterLap", waterLap).putFloat("waterFx", waterFx).putFloat("volMusic", volMusic).apply()
        com.blazebaal.venice.Bench.afterSave()
    }
}
