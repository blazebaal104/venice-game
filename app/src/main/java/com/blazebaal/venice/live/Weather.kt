// Real Venice weather: what the weather station at Venice airport (LIPZ, 8 km north of Rialto) REPORTS, from its
// half-hourly METAR (aviationweather.gov, free, no key) - fog, mist, rain, thunder, visibility and cloud as observed -
// with Open-Meteo (https://open-meteo.com, CC BY 4.0) for the temperature, wind and when the station is silent.
// The forecast models alone often put fog over the lagoon on a sunny winter day: the observation wins.
// Changes are never sudden: rain, cloud and fog drift to the new state over minutes (from the first drops to a
// downpour in ~6 minutes, a storm on top of that; clearing the same way back).
// Polled every 10 minutes on a background thread; the renderer and HUD read the @Volatile fields.
// What it drives today: HUD temperature + icon, cloud cover in the sky shader, fog density (fog/mist codes and
// visibility), the wind direction the clouds drift with and wave choppiness. Rain/snow particles are the next step.
package com.blazebaal.venice.live

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import kotlin.math.*

object Weather {
    const val LAT = 45.4371; const val LON = 12.3326      // Rialto

    @Volatile var live = false               // true once a real reading arrived
    @Volatile var temperature = 12f          // °C
    @Volatile var code = 1                   // WMO weather code
    @Volatile var cloudCover = 0.45f         // 0..1
    @Volatile var windKmh = 8f
    @Volatile var windDirDeg = 60f           // where the wind comes FROM (bora ~ 60°, scirocco ~ 135°)
    @Volatile var gustKmh = 12f
    @Volatile var precipitationMm = 0f
    @Volatile var visibilityM = 20000f
    @Volatile var isDay = true
    @Volatile var updatedAt = 0L
    /** the station's report: when, and what it said (null = none recent) */
    @Volatile var metarAt = 0L
    @Volatile var metarWx = ""
    @Volatile private var metarVisM = -1f
    @Volatile private var metarCloud = -1f
    @Volatile private var metarTemp = Float.NaN
    // the smoothed state the game shows (moves towards the targets a little every call)
    @Volatile private var snap = true
    private var sRain = 0f; private var sCloud = 0.45f; private var sFog = 0f; private var sStorm = 0f; private var sLast = 0L
    /** settings override to preview weather: 0 real, 1 sereno, 2 nuvoloso, 3 pioggia, 4 temporale, 5 nebbia */
    @Volatile var override = 0

    private var thread: Thread? = null

    /** Typical afternoon temperature in Venice for the month, used until (or if) the network answers. */
    fun climateFallback() {
        val m = Calendar.getInstance().get(Calendar.MONTH)
        temperature = intArrayOf(7, 9, 13, 17, 22, 26, 28, 28, 24, 18, 12, 8)[m].toFloat()
    }

    fun start() {
        if (thread != null) return
        climateFallback()
        thread = Thread({
            while (!Thread.currentThread().isInterrupted) {
                try { fetch() } catch (_: Exception) { }
                try { Thread.sleep(if (live) 10 * 60_000L else 60_000L) } catch (_: InterruptedException) { break }
            }
        }, "weather").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    fun stop() { thread?.interrupt(); thread = null }

    /** the airport's METAR: visibility (statute miles, or "10+"), weather string (FG, BR, -RA, TSRA...), cloud layers */
    private fun fetchMetar() {
        val c = URL("https://aviationweather.gov/api/data/metar?ids=LIPZ&format=json").openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "GTACTV/1.0 (Android game)")
        try {
            if (c.responseCode != 200) return
            readMetar(org.json.JSONArray(c.inputStream.bufferedReader().readText()))
        } finally { c.disconnect() }
    }
    private fun readMetar(arr: org.json.JSONArray) {
        run {
            if (arr.length() == 0) return
            val m = arr.getJSONObject(0)
            val obs = m.optLong("obsTime", 0L) * 1000L
            if (System.currentTimeMillis() - obs > 2 * 3600_000L) return              // too old: ignore it
            val vis = m.opt("visib")
            metarVisM = when (vis) { is Number -> vis.toFloat() * 1609f; is String -> if (vis.startsWith("10")) 16000f else (vis.toFloatOrNull() ?: 10f) * 1609f; else -> -1f }
            metarWx = m.optString("wxString", "")
            val clouds = m.optJSONArray("clouds")
            var cov = 0f
            if (clouds != null) for (i in 0 until clouds.length()) cov = max(cov, when (clouds.getJSONObject(i).optString("cover")) {
                "FEW" -> 0.2f; "SCT" -> 0.45f; "BKN" -> 0.75f; "OVC", "OVX" -> 1f; else -> 0f })
            metarCloud = cov
            metarTemp = if (m.has("temp")) m.optDouble("temp").toFloat() else Float.NaN
            metarAt = obs
        }
    }
    /** The game server's /weather: the same two reports fetched once every 10 minutes for every player (so everyone
     *  in a room has the same sky, and the weather services see one request instead of one per phone).
     *  False when the server can't be reached: then the phone asks the services itself. */
    private fun fetchShared(): Boolean {
        val c = URL(com.blazebaal.venice.live.Vaporetti.SERVER + "/weather").openConnection() as HttpURLConnection
        c.connectTimeout = 6000; c.readTimeout = 6000
        try {
            if (c.responseCode != 200) return false
            val o = JSONObject(c.inputStream.bufferedReader().readText())
            o.optJSONArray("metar")?.let { try { readMetar(it) } catch (_: Exception) { } }
            val cur = o.optJSONObject("om")?.optJSONObject("current") ?: return false
            readCurrent(cur)
            return true
        } catch (_: Exception) { return false } finally { c.disconnect() }
    }
    private fun metarFresh() = System.currentTimeMillis() - metarAt < 2 * 3600_000L

    private fun fetch() {
        val wasLive = live
        try { fetchMain() } finally { if (!wasLive && live) snap = true }
    }
    private fun fetchMain() {
        if (!fetchShared()) fetchDirect()
        stationOverrides()
    }
    private fun fetchDirect() {
        try { fetchMetar() } catch (_: Exception) { }
        val url = URL("https://api.open-meteo.com/v1/forecast?latitude=$LAT&longitude=$LON" +
            "&current=temperature_2m,weather_code,cloud_cover,wind_speed_10m,wind_direction_10m,wind_gusts_10m,precipitation,visibility,is_day" +
            "&timezone=Europe%2FRome")
        val c = url.openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "GTACTV/1.0 (Android game)")
        try {
            if (c.responseCode != 200) return
            readCurrent(JSONObject(c.inputStream.bufferedReader().readText()).getJSONObject("current"))
        } finally { c.disconnect() }
    }
    private fun readCurrent(cur: JSONObject) {
        run {
            temperature = cur.optDouble("temperature_2m", temperature.toDouble()).toFloat()
            code = cur.optInt("weather_code", code)
            cloudCover = (cur.optDouble("cloud_cover", cloudCover * 100.0) / 100.0).toFloat().coerceIn(0f, 1f)
            windKmh = cur.optDouble("wind_speed_10m", windKmh.toDouble()).toFloat()
            windDirDeg = cur.optDouble("wind_direction_10m", windDirDeg.toDouble()).toFloat()
            gustKmh = cur.optDouble("wind_gusts_10m", gustKmh.toDouble()).toFloat()
            precipitationMm = cur.optDouble("precipitation", 0.0).toFloat()
            visibilityM = cur.optDouble("visibility", visibilityM.toDouble()).toFloat()
            isDay = cur.optInt("is_day", 1) == 1
            updatedAt = System.currentTimeMillis()
            live = true
        }
    }
    private fun stationOverrides() {
        // the station overrides the model on what it can see
        if (metarFresh()) {
            if (metarVisM > 0f) visibilityM = metarVisM
            if (metarCloud >= 0f) cloudCover = max(metarCloud, if (metarWx.contains("RA") || metarWx.contains("TS")) 0.85f else 0f)
            val wx = metarWx
            code = when {
                wx.contains("TS") -> 95
                wx.contains("SN") -> 73
                wx.contains("+RA") || wx.contains("SHRA") -> 63
                wx.contains("RA") -> 61
                wx.contains("DZ") -> 53
                wx.contains("FG") -> 45
                metarCloud >= 0.9f -> 3
                metarCloud >= 0.3f -> 2
                metarCloud > 0f -> 1
                else -> 0
            }
            if (!wx.contains("RA") && !wx.contains("DZ") && !wx.contains("TS")) precipitationMm = 0f
            if (!metarTemp.isNaN() && !live) temperature = metarTemp
        }
    }

    // ---- what the game does with it
    /** fog: the station reports FG, or visibility under 1 km (mist, BR, only thickens the haze a little) */
    private fun fogTarget() = if (override > 0) (if (override == 5) 1f else 0f) else if (code == 45 || code == 48 || visibilityM < 1000f) 1f else if (metarFresh() && metarWx.contains("BR")) 0.3f else 0f
    fun isFog() = smoothed().let { sFog > 0.5f }
    fun isRain() = if (override > 0) override == 3 || override == 4 else rainIntensity() > 0.05f
    fun isSnow() = override == 0 && (code in 71..77 || code in 85..86)
    fun isStorm() = if (override > 0) override == 4 else { smoothed(); sStorm > 0.5f }
    /** how hard it rains, for a picture (SelfTest); NaN: the weather's own */
    @Volatile var rainTest = Float.NaN
    private fun rainTarget(): Float = when {
        !rainTest.isNaN() -> rainTest
        override == 3 -> 0.55f; override == 4 -> 1f; override > 0 -> 0f
        !live || !(code in 51..67 || code in 80..82 || code in 95..99 || precipitationMm > 0.1f) -> 0f
        else -> (0.3f + precipitationMm / 4f + (if (code in 95..99) 0.4f else 0f)).coerceIn(0.2f, 1f)
    }
    /** move the shown weather towards the real one: rain ~6 min from nothing to a downpour (a little slower to stop),
     *  cloud and fog over ~5 min, a storm builds over ~3 min on top of the rain. Cheap: called by the getters. */
    @Synchronized private fun smoothed() {
        val now = System.nanoTime()
        val dt = if (sLast == 0L) 1e6f else ((now - sLast) / 1e9f).coerceIn(0f, 30f)
        sLast = now
        // a preview, the first reading of the session: shown as it is, no drift
        if (override > 0 || snap) { snap = false; sRain = rainTarget(); sCloud = cloudsTarget(); sFog = fogTarget(); sStorm = if (override == 4 || (code in 95..99 && sRain > 0.4f)) 1f else 0f; return }
        fun toward(v: Float, t: Float, upPerSec: Float, downPerSec: Float) = if (t > v) min(t, v + upPerSec * dt) else max(t, v - downPerSec * dt)
        sRain = toward(sRain, rainTarget(), 1f / 360f, 1f / 480f)
        sCloud = toward(sCloud, cloudsTarget(), 1f / 300f, 1f / 300f)
        sFog = toward(sFog, fogTarget(), 1f / 300f, 1f / 240f)
        // thunder only once the rain is well established
        sStorm = toward(sStorm, if (code in 95..99 && sRain > 0.4f) 1f else 0f, 1f / 180f, 1f / 240f)
    }
    /** 0..1 how hard it is raining (drifting with the real weather) */
    fun rainIntensity(): Float { smoothed(); return sRain }
    /** wind in m/s blowing TO (x east, y north) */
    fun windVec(): FloatArray = windVecInto(FloatArray(2))

    /** windVec into a caller-owned scratch array: the renderer asks up to 6x a frame */
    fun windVecInto(out: FloatArray): FloatArray {
        val kmh = when (override) { 3 -> 18f; 4 -> 38f; 1, 2, 5 -> 6f; else -> if (live) windKmh else 8f }
        val dir = if (override > 0) 60f else windDirDeg
        val a = Math.toRadians(dir.toDouble())
        out[0] = (-sin(a) * kmh / 3.6).toFloat(); out[1] = (-cos(a) * kmh / 3.6).toFloat()
        return out
    }
    /** a cap on the render distance in bad weather: nothing past the fog anyway, and it keeps the FPS steady */
    fun renderCap(): Float = when { isFog() -> 260f; isStorm() -> 300f; isRain() -> 360f; else -> 1e9f }

    /** Extra fog multiplier for the renderer: 1 = clear, up to ~3 in thick lagoon fog. */
    fun fogFactor(): Float {
        when (override) { 1 -> return 1f; 2 -> return 1.25f; 3 -> return 2.1f; 4 -> return 2.6f; 5 -> return 3.2f }
        if (!live) return 1f
        smoothed()
        // haze by visibility only below 5 km (it used to turn a sunny winter day misty), the fog as it drifts in
        val vis = visibilityM.coerceIn(150f, 30000f)
        val byVis = ((5000f / vis) - 1f).coerceIn(0f, 2.2f)
        return 1f + max(byVis * sFog.coerceAtLeast(0.35f), sFog * 1.6f) + sRain * 0.35f
    }
    /** Cloud cover for the sky shader. */
    private fun cloudsTarget() = when (override) { 1 -> 0.15f; 2 -> 0.85f; 3 -> 1f; 4 -> 1f; 5 -> 0.7f
        else -> if (live) (cloudCover * 0.95f + (if (rainTarget() > 0f) 0.15f else 0f)).coerceIn(0.05f, 1f) else 0.55f }
    fun clouds(): Float { smoothed(); return sCloud }
    /** 0 clear .. 1 dark storm: greys the fog/sky and darkens the light */
    fun gloom(): Float = when (override) { 1 -> 0f; 2 -> 0.55f; 3 -> 0.8f; 4 -> 1f; 5 -> 0.7f
        else -> if (!live) 0f else { smoothed(); (sCloud * 0.6f + sRain * 0.3f + sStorm * 0.3f + sFog * 0.3f).coerceIn(0f, 1f) } }
    /** Choppiness multiplier for open-water waves: calm at 5 km/h, rough in a 50 km/h bora. */
    fun waveFactor() = when (override) { 3 -> 1.4f; 4 -> 2.1f; 1, 2, 5 -> 0.9f; else -> if (live) (0.75f + windKmh / 40f).coerceIn(0.7f, 2.2f) else 1f }
    /** Wind vector (where it blows TO), unit-ish, for cloud drift. */
    fun windX() = -sin(Math.toRadians(windDirDeg.toDouble())).toFloat() * (windKmh / 20f).coerceIn(0.2f, 3f)
    fun windY() = -cos(Math.toRadians(windDirDeg.toDouble())).toFloat() * (windKmh / 20f).coerceIn(0.2f, 3f)

    fun label(): String = when {
        override == 1 -> "SERENO"; override == 2 -> "COPERTO"
        isStorm() -> "TEMPORALE"; isSnow() -> "NEVE"; isRain() -> "PIOGGIA"; isFog() -> "NEBBIA"
        code == 0 -> if (isDay) "SERENO" else "NOTTE SERENA"
        code in 1..2 -> "POCO NUVOLOSO"; code == 3 -> "COPERTO"
        else -> "VARIABILE"
    }
    /** 0 sun, 1 sun+cloud, 2 cloud, 3 rain, 4 fog, 5 storm, 6 snow, 7 moon */
    fun icon(): Int = when {
        override == 1 -> 0; override == 2 -> 2
        isStorm() -> 5; isSnow() -> 6; isRain() -> 3; isFog() -> 4
        code == 3 -> 2; code in 1..2 -> if (isDay) 1 else 7
        else -> if (isDay) 0 else 7
    }
}
