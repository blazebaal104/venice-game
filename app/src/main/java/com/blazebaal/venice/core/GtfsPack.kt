// ACTV's GTFS timetable boiled down to one service day: the trips that run that day (and the previous night's
// still running past midnight), with absolute times. Built once a day on the build machine (baker) and served by
// the game's server, so the phone neither downloads the whole timetable nor parses it; the phone can still build
// the same thing itself from the zip when the server can't be reached.
package com.blazebaal.venice.core

import java.io.*
import java.util.Calendar
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import java.util.zip.ZipInputStream

object GtfsPack {
    class Stop(val id: String, val name: String, val lat: Double, val lon: Double)
    class Trip(val id: String, val line: String, val head: String, val routeId: String, val stops: IntArray, val arr: IntArray, val dep: IntArray)
    /** date: yyyymmdd; routes: route_id -> line name (what ACTV's live feed reports) */
    class Day(val date: Int, val stops: List<Stop>, val trips: List<Trip>, val routes: Map<String, String>)

    /** the whole timetable, parsed */
    class Gtfs {
        val routeName = HashMap<String, String>(); val tripRoute = HashMap<String, String>(); val tripHead = HashMap<String, String>()
        val tripService = HashMap<String, String>()
        val stopIdx = HashMap<String, Int>(); val stops = ArrayList<Stop>()
        val tripStops = HashMap<String, ArrayList<Int>>(); val tripArr = HashMap<String, ArrayList<Int>>(); val tripDep = HashMap<String, ArrayList<Int>>()
        val weekly = HashMap<String, Triple<BooleanArray, Int, Int>>(); val except = HashMap<Int, HashMap<String, Int>>()

        private fun runs(service: String, ymd: Int, dow: Int): Boolean {
            except[ymd]?.get(service)?.let { return it == 1 }
            val w = weekly[service] ?: return weekly.isEmpty()                  // no calendar at all: every trip runs
            return w.first[dow] && ymd in w.second..w.third
        }

        /** the trips of a service day (yyyymmdd) plus the previous night's past midnight (times shifted by -24 h) */
        fun day(ymd: Int): Day {
            val c = cal(ymd); val y = (c.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
            val dow = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7; val ydow = (y.get(Calendar.DAY_OF_WEEK) + 5) % 7; val yymd = ymdOf(y)
            val out = ArrayList<Trip>()
            for ((t, ids) in tripStops) {
                if (ids.size < 2) continue
                val svc = tripService[t].orEmpty()
                val rid = tripRoute[t] ?: continue
                val line = routeName[rid] ?: continue
                val a = tripArr[t]!!.toIntArray(); val d = tripDep[t]!!.toIntArray()
                val head = tripHead[t] ?: stops[ids.last()].name
                val st = ids.toIntArray()
                if (runs(svc, ymd, dow)) out.add(Trip(t, line, head, rid, st, a, d))
                if (d.last() >= 86400 && runs(svc, yymd, ydow)) out.add(Trip(t, line, head, rid, st, IntArray(a.size) { a[it] - 86400 }, IntArray(d.size) { d[it] - 86400 }))
            }
            out.sortWith(compareBy({ it.dep[0] }, { it.id }))
            return Day(ymd, stops, out, HashMap(routeName))
        }
    }

    fun cal(ymd: Int): Calendar = Calendar.getInstance().apply { clear(); set(ymd / 10000, (ymd / 100) % 100 - 1, ymd % 100, 12, 0, 0) }
    fun ymdOf(c: Calendar) = c.get(Calendar.YEAR) * 10000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)

    fun parse(zip: InputStream): Gtfs {
        val g = Gtfs()
        val tripStopIds = HashMap<String, ArrayList<String>>()
        ZipInputStream(zip.buffered(1 shl 16)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                when (e.name.substringAfterLast('/')) {
                    "routes.txt" -> csv(z) { h, r ->
                        val id = r.getOrNull(h["route_id"] ?: -1) ?: return@csv
                        g.routeName[id] = (r.getOrNull(h["route_short_name"] ?: -1)).orEmpty().ifEmpty { r.getOrNull(h["route_long_name"] ?: -1).orEmpty() }
                    }
                    "trips.txt" -> csv(z) { h, r ->
                        val id = r.getOrNull(h["trip_id"] ?: -1) ?: return@csv
                        r.getOrNull(h["route_id"] ?: -1)?.let { g.tripRoute[id] = it }
                        r.getOrNull(h["trip_headsign"] ?: -1)?.takeIf { it.isNotEmpty() }?.let { g.tripHead[id] = it }
                        r.getOrNull(h["service_id"] ?: -1)?.let { g.tripService[id] = it }
                    }
                    "calendar.txt" -> csv(z) { h, r ->
                        val id = r.getOrNull(h["service_id"] ?: -1) ?: return@csv
                        val days = BooleanArray(7) { d -> r.getOrNull(h[arrayOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")[d]] ?: -1) == "1" }
                        g.weekly[id] = Triple(days, r.getOrNull(h["start_date"] ?: -1)?.toIntOrNull() ?: 0, r.getOrNull(h["end_date"] ?: -1)?.toIntOrNull() ?: 99999999)
                    }
                    "calendar_dates.txt" -> csv(z) { h, r ->
                        val id = r.getOrNull(h["service_id"] ?: -1) ?: return@csv
                        val date = r.getOrNull(h["date"] ?: -1)?.toIntOrNull() ?: return@csv
                        g.except.getOrPut(date) { HashMap() }[id] = r.getOrNull(h["exception_type"] ?: -1)?.toIntOrNull() ?: 0
                    }
                    "stops.txt" -> csv(z) { h, r ->
                        val id = r.getOrNull(h["stop_id"] ?: -1) ?: return@csv
                        val lat = r.getOrNull(h["stop_lat"] ?: -1)?.toDoubleOrNull() ?: return@csv
                        val lon = r.getOrNull(h["stop_lon"] ?: -1)?.toDoubleOrNull() ?: return@csv
                        g.stopIdx[id] = g.stops.size; g.stops.add(Stop(id, r.getOrNull(h["stop_name"] ?: -1).orEmpty(), lat, lon))
                    }
                    "stop_times.txt" -> {
                        // stop ids are resolved after the whole zip is read (stops.txt may come later)
                        csv(z) { h, r ->
                            val t = r.getOrNull(h["trip_id"] ?: -1) ?: return@csv
                            val s = r.getOrNull(h["stop_id"] ?: -1) ?: return@csv
                            val a = secs(r.getOrNull(h["arrival_time"] ?: -1)); val d = secs(r.getOrNull(h["departure_time"] ?: -1))
                            tripStopIds.getOrPut(t) { ArrayList() }.add(s)
                            g.tripArr.getOrPut(t) { ArrayList() }.add(if (a >= 0) a else d)
                            g.tripDep.getOrPut(t) { ArrayList() }.add(if (d >= 0) d else a)
                        }
                    }
                }
            }
        }
        for ((t, ids) in tripStopIds) {
            val idx = ids.map { g.stopIdx[it] ?: -1 }
            if (idx.any { it < 0 }) { g.tripArr.remove(t); g.tripDep.remove(t); continue }     // a stop missing: drop the trip
            g.tripStops[t] = ArrayList(idx)
        }
        return g
    }

    // ---------------------------------------------------------------- the pack: "VDY1", deflated
    fun write(d: Day, out: OutputStream) {
        DataOutputStream(DeflaterOutputStream(out, java.util.zip.Deflater(9)).buffered(1 shl 16)).use { o ->
            o.writeInt(0x56445931); o.writeInt(d.date)
            o.writeInt(d.routes.size); for ((k, v) in d.routes) { o.writeUTF(k); o.writeUTF(v) }
            // only the stops some trip uses, renumbered
            val used = d.trips.flatMap { it.stops.asIterable() }.toSortedSet().toList()
            val remap = HashMap<Int, Int>(); used.forEachIndexed { i, s -> remap[s] = i }
            o.writeInt(used.size); for (s in used) { val st = d.stops[s]; o.writeUTF(st.id); o.writeUTF(st.name); o.writeDouble(st.lat); o.writeDouble(st.lon) }
            o.writeInt(d.trips.size)
            for (t in d.trips) {
                o.writeUTF(t.id); o.writeUTF(t.line); o.writeUTF(t.head); o.writeUTF(t.routeId); o.writeShort(t.stops.size)
                for (i in t.stops.indices) { o.writeShort(remap[t.stops[i]]!!); o.writeInt(t.arr[i]); o.writeInt(t.dep[i]) }
            }
        }
    }
    fun read(input: InputStream): Day? = DataInputStream(InflaterInputStream(input).buffered(1 shl 16)).use { d ->
        if (d.readInt() != 0x56445931) return null
        val date = d.readInt()
        val routes = HashMap<String, String>(); repeat(d.readInt()) { routes[d.readUTF()] = d.readUTF() }
        val stops = ArrayList<Stop>(); repeat(d.readInt()) { stops.add(Stop(d.readUTF(), d.readUTF(), d.readDouble(), d.readDouble())) }
        val trips = ArrayList<Trip>()
        repeat(d.readInt()) {
            val id = d.readUTF(); val line = d.readUTF(); val head = d.readUTF(); val rid = d.readUTF(); val n = d.readShort().toInt()
            val s = IntArray(n); val a = IntArray(n); val p = IntArray(n)
            for (i in 0 until n) { s[i] = d.readShort().toInt() and 0xffff; a[i] = d.readInt(); p[i] = d.readInt() }
            trips.add(Trip(id, line, head, rid, s, a, p))
        }
        Day(date, stops, trips, routes)
    }

    private fun secs(s: String?): Int {
        if (s.isNullOrBlank()) return -1
        val p = s.trim().split(':'); if (p.size < 2) return -1
        return (p[0].toIntOrNull() ?: return -1) * 3600 + (p[1].toIntOrNull() ?: 0) * 60 + (p.getOrNull(2)?.toIntOrNull() ?: 0)
    }
    /** Minimal CSV reader (quoted fields, no embedded newlines); does not close the stream. */
    private fun csv(input: InputStream, row: (Map<String, Int>, List<String>) -> Unit) {
        val rd = BufferedReader(InputStreamReader(input, Charsets.UTF_8), 1 shl 16)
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
}
