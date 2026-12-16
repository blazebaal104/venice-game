// Real ACTV waterbuses from ACTV's open data (Comune di Venezia open data rules; attribution: ACTV S.p.A.):
//  - GTFS-Realtime vehicle positions  https://tpl.actv.it/nav/GTFSRT/vehiclePositions   (polled every 15 s)
//  - GTFS static timetable            https://actv.avmspa.it/.../opendata/navigazione/actv_nav.zip  (cached a week)
// From the timetable we keep line names, destinations, and for every line + direction its stop sequence with
// travel times and the day's departure times: that drives the offline simulation (render/LiveBoats.kt) when the
// live feed is not reachable. The protobuf is decoded by hand (only the fields we need).
package com.blazebaal.venice.live

import android.content.Context
import com.blazebaal.venice.core.GtfsPack
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

object Vaporetti {
    const val POSITIONS_URL = "https://tpl.actv.it/nav/GTFSRT/vehiclePositions"
    const val GTFS_URL = "https://actv.avmspa.it/sites/default/files/attachments/opendata/navigazione/actv_nav.zip"

    /** status: 0 incoming at, 1 stopped at, 2 in transit to (GTFS-RT VehicleStopStatus), -1 unknown */
    class Vessel(
        val id: String, val line: String, val headsign: String,
        val lat: Double, val lon: Double, val bearing: Float, val speed: Float, val time: Long,
        val status: Int, val stopName: String,
        /** the stops of its trip in order (its whole route today, GTFS coordinates), empty if the trip is unknown */
        val tripStops: List<StopRef> = emptyList(),
        /** GTFS coordinates of the stop in `stopName` (each pontoon - Rialto A, B, C... - is its own stop), NaN if none */
        val stopLat: Double = Double.NaN, val stopLon: Double = Double.NaN,
        val tripId: String = "",
    )
    /** one scheduled trip running today: stops with absolute times (seconds since today's midnight) */
    class Sched(val id: String, val line: String, val headsign: String, val stops: List<StopRef>, val arr: IntArray, val dep: IntArray)
    /** today's trips (plus last night's past midnight), from the timetable; refreshed daily */
    @Volatile var today: List<Sched> = emptyList(); private set
    @Volatile var tripById: Map<String, Sched> = emptyMap(); private set
    class StopRef(val name: String, val lat: Double, val lon: Double, val arr: Int, val dep: Int)
    /** one line in one direction: its stops with times relative to the first departure, and the day's departures */
    class Route(val line: String, val headsign: String, val stops: List<StopRef>, val starts: IntArray)

    @Volatile var vessels: List<Vessel> = emptyList(); private set
    @Volatile var updatedAt = 0L; private set
    @Volatile var status = "In attesa di connessione"; private set
    @Volatile var enabled = true
    /** true until the timetable already on the phone has been read (the loading screen waits on it) */
    @Volatile var loading = true
    /** timetable patterns (empty until the GTFS zip has been downloaded once) */
    @Volatile var routes: List<Route> = emptyList(); private set

    private var thread: Thread? = null
    private val routeName = HashMap<String, String>()
    private val tripRoute = HashMap<String, String>()
    private val tripHead = HashMap<String, String>()
    private val tripDir = HashMap<String, String>()
    private val stopInfo = HashMap<String, StopRef>()
    /** trip id -> its stop names in order (shared lists: one per distinct stop pattern) */
    private val tripPattern = java.util.concurrent.ConcurrentHashMap<String, List<StopRef>>()

    /** the game's server (tools/server/worker.js): timetable packs, routes, and the live matching for everyone */
    const val SERVER = "https://venice-fleet.perlospam696.workers.dev"
    /** from the server: trip id -> (delay s, boat number); empty when the server isn't reachable */
    @Volatile var serverLive: Map<String, Pair<Float, String>> = emptyMap(); private set
    @Volatile var serverAt = 0L; private set
    /** server clock minus phone clock (ms), from /live's own timestamp: every phone then sails the fleet on
     *  the same clock, whatever its timezone or clock skew. 0 until the first server answer. */
    @Volatile var clockOffsetMs = 0L; private set
    /** Rome seconds-of-day when the server computed the current /live sample (edge-cached up to 15 s) */
    @Volatile var serverSampleSecs = Float.NaN; private set
    fun syncedNowMs() = System.currentTimeMillis() + clockOffsetMs
    @Volatile private var dayYmd = 0

    fun start(ctx: Context) {
        if (thread != null) return
        val dir = ctx.filesDir
        thread = Thread({
            // today's timetable already on the phone first (the loading screen waits for it), then the network
            try { loadDay(dir, net = false) } catch (_: Throwable) { }
            loading = false
            if (dayYmd != ymdNow()) try { loadDay(dir, net = true) } catch (e: Throwable) { status = "Orari ACTV non disponibili" }
            while (!Thread.currentThread().isInterrupted) {
                if (dayYmd != ymdNow()) try { loadDay(dir, net = true) } catch (_: Throwable) { }        // a new day
                if (enabled) {
                    // the server matches the boats for everyone; ACTV directly (matched on the phone) only without it
                    val ok = try { pollServer() } catch (_: Exception) { false }
                    if (!ok) try { poll() } catch (e: Exception) { status = "Posizioni ACTV non raggiungibili · simulazione orari" }
                }
                try { Thread.sleep(15_000) } catch (_: InterruptedException) { break }
            }
        }, "vaporetti").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }
    fun stop() { thread?.interrupt(); thread = null }
    fun isLive() = enabled && (vessels.isNotEmpty() || serverLive.isNotEmpty()) && System.currentTimeMillis() - updatedAt < 120_000
    fun serverFresh() = enabled && serverLive.isNotEmpty() && System.currentTimeMillis() - serverAt < 120_000

    private fun ymdNow(): Int {
        val c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Europe/Rome"))
        c.timeInMillis = syncedNowMs(); return GtfsPack.ymdOf(c)
    }

    // ---------------------------------------------------------------- the timetable of the day
    /** today's service day: the pack saved on the phone, or from the server, or built here from ACTV's zip */
    private fun loadDay(dir: File, net: Boolean) {
        val ymd = ymdNow()
        val f = File(dir, "day-$ymd.bin")
        var day: GtfsPack.Day? = null
        if (f.exists()) day = try { f.inputStream().use { GtfsPack.read(it) } } catch (_: Throwable) { null }
        if (day == null && net) day = try {
            val c = open("$SERVER/day?d=$ymd")
            try { if (c.responseCode == 200) { val b = c.inputStream.use { it.readBytes() }; GtfsPack.read(b.inputStream())?.also { f.writeBytes(b) } } else null } finally { c.disconnect() }
        } catch (_: Exception) { null }
        if (day == null) {
            // no server: ACTV's whole timetable, as before
            val z = File(dir, "actv_nav.zip")
            if (net && (!z.exists() || System.currentTimeMillis() - z.lastModified() > 20L * 3600 * 1000)) try {
                val c = open(GTFS_URL)
                try { if (c.responseCode == 200) { val tmp = File(dir, "actv_nav.zip.tmp"); c.inputStream.use { i -> tmp.outputStream().use { i.copyTo(it) } }; tmp.renameTo(z) } } finally { c.disconnect() }
            } catch (_: Exception) { }
            if (z.exists()) day = try { z.inputStream().use { GtfsPack.parse(it) }.day(ymd).also { d -> f.outputStream().use { GtfsPack.write(d, it) } } } catch (_: Throwable) { null }
        }
        if (day == null) return
        // old packs of past days
        dir.listFiles()?.forEach { if (it.name.startsWith("day-") && it.name != f.name) it.delete() }
        useDay(day); dayYmd = ymd
    }

    private fun useDay(d: GtfsPack.Day) {
        routeName.clear(); routeName.putAll(d.routes)
        val refs = d.stops.map { StopRef(it.name, it.lat, it.lon, 0, 0) }
        stopInfo.clear(); for ((i, st) in d.stops.withIndex()) stopInfo[st.id] = refs[i]
        val patterns = HashMap<List<Int>, List<StopRef>>()
        val list = ArrayList<Sched>(d.trips.size)
        for (t in d.trips) {
            val pat = patterns.getOrPut(t.stops.toList()) { t.stops.map { refs[it] } }
            tripRoute[t.id] = t.routeId; tripHead[t.id] = t.head; tripPattern[t.id] = pat
            list.add(Sched(t.id, t.line, t.head, pat, t.arr, t.dep))
        }
        today = list; tripById = list.associateBy { it.id }
    }

    /** the server's matching: which trip each boat ACTV reports is sailing, and its delay */
    private fun pollServer(): Boolean {
        val t0 = System.currentTimeMillis()
        val c = open("$SERVER/live")
        try {
            if (c.responseCode != 200) return false
            val o = org.json.JSONObject(c.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8))
            val a = o.optJSONArray("a") ?: return false
            val m = HashMap<String, Pair<Float, String>>()
            for (i in 0 until a.length()) { val r = a.getJSONArray(i); m[r.getString(0)] = Pair(r.getDouble(1).toFloat(), r.optString(2)) }
            val t1 = System.currentTimeMillis()
            // the sample's own server time: offset by the request midpoint (edge cache age is in the sample
            // time itself, so this stays honest), smoothed a little against network jitter
            // Date header = the edge's clock when it served this (the body's own t is when the cached
            // sample was computed, up to 15 s earlier - using it would skew every phone differently)
            val st = c.getHeaderFieldDate("Date", 0L)
            if (st > 0) {
                val off = st - (t0 + t1) / 2
                clockOffsetMs = if (clockOffsetMs == 0L) off else (clockOffsetMs * 3 + off) / 4
            }
            serverSampleSecs = o.optDouble("now", Double.NaN).toFloat()
            serverLive = m; serverAt = t1; updatedAt = serverAt
            vessels = emptyList()
            val n = o.optInt("vessels")
            status = if (n == 0) "Nessun battello in servizio · simulazione orari" else "$n battelli in servizio (dal vivo)"
            return true
        } finally { c.disconnect() }
    }

    private fun secs(s: String?): Int {
        if (s.isNullOrBlank()) return -1
        val p = s.trim().split(':'); if (p.size < 2) return -1
        return (p[0].toIntOrNull() ?: return -1) * 3600 + (p[1].toIntOrNull() ?: 0) * 60 + (p.getOrNull(2)?.toIntOrNull() ?: 0)
    }

    /** Minimal CSV reader (quoted fields, no embedded newlines); does not close the stream. */
    private fun csv(input: InputStream, row: (Map<String, Int>, List<String>) -> Unit) {
        val rd = input.bufferedReader()
        val header = rd.readLine()?.removePrefix("﻿")?.let { split(it) } ?: return
        val h = header.withIndex().associate { it.value.trim() to it.index }
        while (true) { val l = rd.readLine() ?: break; if (l.isNotBlank()) row(h, split(l)) }
    }
    private fun split(l: String): List<String> {
        val out = ArrayList<String>(); val sb = StringBuilder(); var q = false; var i = 0
        while (i < l.length) {
            val ch = l[i]
            when {
                ch == '"' && q && i + 1 < l.length && l[i + 1] == '"' -> { sb.append('"'); i++ }
                ch == '"' -> q = !q
                ch == ',' && !q -> { out.add(sb.toString()); sb.setLength(0) }
                else -> sb.append(ch)
            }
            i++
        }
        out.add(sb.toString()); return out
    }

    // ---------------------------------------------------------------- GTFS-Realtime vehicle positions
    private fun poll() {
        val c = open(POSITIONS_URL)
        try {
            if (c.responseCode != 200) { status = "ACTV: errore ${c.responseCode} · simulazione orari"; return }
            val bytes = c.inputStream.use { it.readBytes() }
            val list = ArrayList<Vessel>()
            val feed = Pb(bytes)
            while (feed.more()) {
                val (f, w) = feed.tag()
                if (f == 2 && w == 2) feed.sub()?.let { ent -> entity(ent)?.let { list.add(it) } } else feed.skip(w)
            }
            vessels = list; updatedAt = System.currentTimeMillis()
            status = if (list.isEmpty()) "Nessun battello in servizio · simulazione orari" else "${list.size} battelli in servizio (dal vivo)"
        } finally { c.disconnect() }
    }

    private fun entity(e: Pb): Vessel? {
        var id = ""; var veh: Pb? = null
        while (e.more()) {
            val (f, w) = e.tag()
            when {
                f == 1 && w == 2 -> id = e.string()
                f == 4 && w == 2 -> veh = e.sub()
                else -> e.skip(w)
            }
        }
        val v = veh ?: return null
        var tripId = ""; var routeId = ""; var lat = Double.NaN; var lon = Double.NaN; var bearing = Float.NaN; var speed = -1f; var time = 0L; var label = ""
        var st = -1; var stopId = ""
        while (v.more()) {
            val (f, w) = v.tag()
            when {
                f == 1 && w == 2 -> v.sub()?.let { t -> while (t.more()) { val (g, x) = t.tag(); when { g == 1 && x == 2 -> tripId = t.string(); g == 5 && x == 2 -> routeId = t.string(); else -> t.skip(x) } } }
                f == 2 && w == 2 -> v.sub()?.let { p ->
                    while (p.more()) { val (g, x) = p.tag(); when { g == 1 && x == 5 -> lat = p.float().toDouble(); g == 2 && x == 5 -> lon = p.float().toDouble(); g == 3 && x == 5 -> bearing = p.float(); g == 5 && x == 5 -> speed = p.float(); else -> p.skip(x) } }
                }
                f == 4 && w == 0 -> st = v.varint().toInt()
                f == 5 && w == 0 -> time = v.varint()
                f == 7 && w == 2 -> stopId = v.string()
                f == 8 && w == 2 -> v.sub()?.let { d -> while (d.more()) { val (g, x) = d.tag(); when { (g == 1 || g == 2) && x == 2 -> { val s = d.string(); if (g == 2 || label.isEmpty()) label = s }; else -> d.skip(x) } } }
                else -> v.skip(w)
            }
        }
        if (lat.isNaN() || lon.isNaN() || lat < 45.0 || lat > 46.0) return null
        val rid = routeId.ifEmpty { tripRoute[tripId] ?: "" }
        val line = routeName[rid] ?: rid.ifEmpty { "?" }
        return Vessel(label.ifEmpty { id }, line, tripHead[tripId] ?: "", lat, lon, bearing, speed,
            if (time > 0) time * 1000 else System.currentTimeMillis(), st, stopInfo[stopId]?.name ?: "", tripPattern[tripId] ?: emptyList(),
            stopInfo[stopId]?.lat ?: Double.NaN, stopInfo[stopId]?.lon ?: Double.NaN, tripId)
    }

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000; readTimeout = 20_000
        setRequestProperty("User-Agent", "GTACTV/1.0 (Android game; ACTV open data)")
    }

    /** Just enough protobuf: tags, varints, fixed32/64, length-delimited sub-messages. */
    private class Pb(val b: ByteArray, var p: Int = 0, val end: Int = b.size) {
        fun more() = p < end
        fun varint(): Long { var r = 0L; var s = 0; while (p < end) { val x = b[p++].toInt() and 0xff; r = r or ((x and 0x7f).toLong() shl s); if (x < 0x80) break; s += 7 }; return r }
        fun tag(): Pair<Int, Int> { val t = varint(); return Pair((t ushr 3).toInt(), (t and 7).toInt()) }
        fun len(): Int { val n = varint().toInt(); return if (n < 0 || p + n > end) end - p else n }
        fun sub(): Pb? { val n = len(); val s = Pb(b, p, p + n); p += n; return s }
        fun string(): String { val n = len(); val s = String(b, p, n, Charsets.UTF_8); p += n; return s }
        fun float(): Float { if (p + 4 > end) { p = end; return 0f }; val v = (b[p].toInt() and 0xff) or ((b[p + 1].toInt() and 0xff) shl 8) or ((b[p + 2].toInt() and 0xff) shl 16) or ((b[p + 3].toInt() and 0xff) shl 24); p += 4; return java.lang.Float.intBitsToFloat(v) }
        fun skip(w: Int) { when (w) { 0 -> varint(); 1 -> p += 8; 2 -> { val n = len(); p += n }; 5 -> p += 4; else -> p = end } }
    }
}
