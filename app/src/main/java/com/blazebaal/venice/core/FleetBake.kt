// Everything needed to plan the vaporetto routes, shared by the game and the build machine (baker/): the berths
// beside the pontoons, the obstacles (pontoons, bridge abutments, moored boats) and which berth pairs ACTV's
// timetable sails between. The build plans every leg of the whole timetable and ships it in the APK
// (assets/fleet/legs.bin); the phone only plans what a newer timetable adds, in the loading screen.
package com.blazebaal.venice.core

import java.io.DataInputStream
import java.io.InputStream
import java.util.zip.InflaterInputStream
import java.util.zip.ZipInputStream
import kotlin.math.*

object FleetBake {
    const val ASSET = "fleet/legs.bin"

    fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "").replace(Regex("\\(.*?\\)|\".*?\""), "").replace(Regex("[^a-z0-9]"), "")

    /** berth: alongside the pontoon on the side that faces open water (tested on the map, both sides) */
    fun berths(stops: List<StopLayout.Stop>, world: WorldMap): List<Berth> = stops.map { st ->
        var nx = sin(st.rot); var ny = -cos(st.rot)
        fun water(sx: Float, sy: Float): Int { var n = 0; for (d in floatArrayOf(5f, 8f, 12f, 16f)) if (world.solid(st.x + sx * d, st.y + sy * d) < 0.5f) n++; return n }
        if (water(-nx, -ny) > water(nx, ny)) { nx = -nx; ny = -ny }
        val off = 2.75f + 2.1f
        Berth(st.x + nx * off, st.y + ny * off, st.rot, st.name, norm(st.name), nx, ny)
    }

    /** the berth of a GTFS stop: the pontoon nearest to the stop's own coordinates, within 75 m, or -1 */
    fun berthNear(berths: List<Berth>, x: Float, y: Float): Int {
        var best = -1; var bd = 75f
        for ((i, be) in berths.withIndex()) { val d = hypot(be.x - x, be.y - y); if (d < bd) { bd = d; best = i } }
        return best
    }

    /** the moored boats of a tile as boxes (x, y, rotation, half length, half beam) */
    fun moored(cat: BoatCatalog): (TileData) -> List<FloatArray> = { t ->
        try { Moorings.place(t, cat).mapNotNull { b -> cat.variants.getOrNull(b[3].toInt())?.let { v -> floatArrayOf(b[0], b[1], b[2], v.len * 0.5f, v.beam * 0.5f) } } } catch (e: Throwable) { emptyList() }
    }

    /** a model file (deflated: vertex count, then STRIDE big-endian floats per vertex) */
    fun readMesh(input: InputStream): FloatArray {
        // in the APK they are packed (MeshPack); a plain one starts with zlib's own mark, never with a 'V'
        val head = java.io.PushbackInputStream(input, 4); val m = ByteArray(4); var got = 0
        while (got < 4) { val k = head.read(m, got, 4 - got); if (k < 0) break; got += k }
        if (got == 4 && m.contentEquals(MeshPack.MAGIC)) return inflating(head) { MeshPack.read(it) }
        if (got > 0) head.unread(m, 0, got)
        return inflating(head) { readPlain(it) }
    }
    private inline fun inflating(input: InputStream, read: (InputStream) -> FloatArray): FloatArray {
        val z = java.util.zip.Inflater()        // ours to end: the stream only ends the ones it made itself
        try { return InflaterInputStream(input, z, 1 shl 16).use { read(it) } } finally { z.end() }
    }

    private fun readPlain(inp: InputStream): FloatArray {
        // 64 KB at a time through a byte buffer (one readFloat() call per float was most of the loading time of
        // a 25 MB model)
        val chunk = ByteArray(1 shl 16)
        fun fill(n: Int) { var o = 0; while (o < n) { val k = inp.read(chunk, o, n - o); if (k < 0) throw java.io.EOFException(); o += k } }
        fill(4)
        val n = java.nio.ByteBuffer.wrap(chunk, 0, 4).int
        val out = FloatArray(n * STRIDE)
        var done = 0
        while (done < out.size) {
            val k = minOf(chunk.size / 4, out.size - done)
            fill(k * 4)
            java.nio.ByteBuffer.wrap(chunk, 0, k * 4).asFloatBuffer().get(out, done, k)    // big-endian, as written
            done += k
        }
        return out
    }

    /** the bridges' blocks, as GameRenderer places the bridges (bridges/bridges.txt: mesh x y rotDeg sx sy sz) */
    fun bridgeBlocks(lines: List<String>, mesh: (String) -> FloatArray?, world: WorldMap): List<FloatArray> {
        val room = ArrayList<FloatArray>()
        val out = ArrayList<FloatArray>(); val cache = HashMap<String, FloatArray?>(); val g = 1.1f
        for (line in lines) {
            if (line.isBlank() || line.startsWith("#")) continue
            val p = line.trim().split(Regex("\\s+")); if (p.size < 7) continue
            val lift = p.getOrNull(7)?.toFloatOrNull() ?: 0f
            val d = cache.getOrPut(if (lift != 0f) p[0] + "#hung" else p[0]) { (mesh(p[0] + "_hull") ?: mesh(p[0]))?.let { if (lift != 0f) BridgeBlocks.withoutPiles(it) else it } } ?: continue
            val sz = p[6].toFloat()
            BridgeBlocks.headroom(d, p[1].toFloat(), p[2].toFloat(), Math.toRadians(p[3].toDouble()).toFloat(), p[4].toFloat(), p[5].toFloat(), sz, g * (1f - sz) + lift)?.let { room.add(it) }
            BridgeBlocks.blocks(d, p[1].toFloat(), p[2].toFloat(), Math.toRadians(p[3].toDouble()).toFloat(), p[4].toFloat(), p[5].toFloat(), sz, g * (1f - sz) + lift, out, p.getOrNull(8)?.toFloatOrNull() ?: 0f) { px, py -> world.solid(px, py) < 0.3f }
        }
        Obstacles.headroom = room
        return out
    }

    /** the landmarks that are bridges (assets/landmarks/landmarks.txt: name x y rotDeg ...), at scale 1 */
    val LANDMARK_BRIDGES = setOf("rialto")
    fun landmarkBridgeBlocks(lines: List<String>, mesh: (String) -> FloatArray?, world: WorldMap): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        for (line in lines) {
            if (line.isBlank() || line.startsWith("#")) continue
            val p = line.trim().split(Regex("\\s+")); if (p.size < 4 || p[0] !in LANDMARK_BRIDGES) continue
            val d = mesh(p[0]) ?: continue
            BridgeBlocks.blocks(d, p[1].toFloat(), p[2].toFloat(), Math.toRadians(p[3].toDouble()).toFloat(), 1f, 1f, 1f, 0f, out) { px, py -> world.solid(px, py) < 0.3f }
        }
        return out
    }

    /** the west hero structures' collision boxes (assets/landmarks/west_blocks.txt, written by
     *  tools/procedural/west_hero.py): piers, abutments and pylons in the water, as oriented boxes.
     *  The decks themselves clear the boats (clearance is the file's 6th field), so only the
     *  supports block a route. Lines: x y rotDeg halfLen halfWidth clearance. */
    fun westHeroBlocks(lines: List<String>): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        for (line in lines) {
            if (line.isBlank() || line.startsWith("#")) continue
            val p = line.trim().split(Regex("\\s+")); if (p.size < 5) continue
            out.add(floatArrayOf(p[0].toFloat(), p[1].toFloat(), Math.toRadians(p[2].toDouble()).toFloat(), p[3].toFloat(), p[4].toFloat()))
        }
        return out
    }

    /** every leg (berth pair, as FleetPlan.key) that some trip of the GTFS timetable sails */
    fun legsOf(gtfsZip: InputStream, berths: List<Berth>, lat0: Double, lon0: Double): Set<Long> {
        val stopXY = HashMap<String, Int>()
        val seqs = HashMap<String, ArrayList<Pair<Int, String>>>()
        ZipInputStream(gtfsZip.buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val name = e.name.substringAfterLast('/')
                if (name != "stops.txt" && name != "stop_times.txt") continue
                val r = z.bufferedReader()
                val head = split(r.readLine() ?: continue).withIndex().associate { it.value.trim().removePrefix("﻿") to it.index }
                while (true) {
                    val l = r.readLine() ?: break
                    val c = split(l)
                    if (name == "stops.txt") {
                        val id = c.getOrNull(head["stop_id"] ?: -1) ?: continue
                        val lat = c.getOrNull(head["stop_lat"] ?: -1)?.toDoubleOrNull() ?: continue
                        val lon = c.getOrNull(head["stop_lon"] ?: -1)?.toDoubleOrNull() ?: continue
                        val q = Places.project(lat, lon, lat0, lon0)
                        stopXY[id] = berthNear(berths, q[0], q[1])
                    } else {
                        val t = c.getOrNull(head["trip_id"] ?: -1) ?: continue
                        val s = c.getOrNull(head["stop_id"] ?: -1) ?: continue
                        val seq = c.getOrNull(head["stop_sequence"] ?: -1)?.toIntOrNull() ?: 0
                        seqs.getOrPut(t) { ArrayList() }.add(seq to s)
                    }
                }
            }
        }
        val out = HashSet<Long>()
        for (list in seqs.values) {
            list.sortBy { it.first }
            var prev = -1
            for ((_, s) in list) {
                val b = stopXY[s] ?: -1; if (b < 0) continue
                if (prev >= 0 && b != prev) out.add(FleetPlan.key(prev, b))
                prev = b
            }
        }
        return out
    }
    private fun split(l: String): List<String> {
        val out = ArrayList<String>(); val sb = StringBuilder(); var q = false
        for (ch in l) { when { ch == '"' -> q = !q; ch == ',' && !q -> { out.add(sb.toString()); sb.setLength(0) } else -> sb.append(ch) } }
        out.add(sb.toString()); return out
    }
}
