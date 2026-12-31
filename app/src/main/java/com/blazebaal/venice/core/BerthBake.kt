// The berths every job uses (assets/taxi_points.txt put on the real quays and pontoons, only those a boat can lie at), worked out when the app is built
// (baker, packAssets -> jobs/berths.bin). To know them one has to look at the ground of the whole city, 927 tiles: on a phone, on the slowest thread it has, that was the
// twenty seconds of black before the first job of the day.
package com.blazebaal.venice.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

object BerthBake {
    /** the heights of the hand-built landmarks nobody moors in: as the game reads them (render/GameRenderer.loadLandmarks). [mesh]: a model by its name in landmarks/ */
    fun heights(lines: List<String>, edits: MapEdits, mesh: (String) -> FloatArray?): List<LmGrid> {
        val out = ArrayList<LmGrid>()
        for ((li, line) in lines.withIndex()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val p = line.trim().split(Regex("\\s+"))
            val ed = edits.adjust("lm:$li", p[1].toFloat(), p[2].toFloat(), Math.toRadians(p[3].toDouble()).toFloat()) ?: continue
            if (p[0].startsWith("z_") || p[0].startsWith("west_") || p[0] in FleetBake.LANDMARK_BRIDGES) continue
            out.add(LmGrid.of(mesh(p[0]) ?: continue, ed[0], ed[1], ed[2]))
        }
        return out
    }
    fun all(points: List<String>, stops: List<StopLayout.Stop>, world: WorldMap, heights: List<LmGrid>): List<CallPoint> {
        val built: (Float, Float) -> Boolean = { x, y -> heights.any { it.top(x, y) > 1.6f } }
        return CallPoint.onStops(CallPoint.parse(points), stops, world).filter { p -> CallPoint.usable(p, world, built) && CallPoint.usable(if (p.kind == 0) CallPoint.fit(p, world) else p, world, built) }
    }
    fun write(l: List<CallPoint>, to: OutputStream) = DataOutputStream(to.buffered()).use { d ->
        d.writeInt(MAGIC); d.writeInt(l.size)
        for (p in l) { for (v in floatArrayOf(p.x, p.y, p.nx, p.ny, p.half, p.exitX, p.exitY, p.midX, p.midY)) d.writeFloat(v); d.writeByte(p.kind); d.writeUTF(p.name) }
    }
    fun read(from: InputStream): List<CallPoint> = DataInputStream(from.buffered(1 shl 15)).use { d ->
        check(d.readInt() == MAGIC) { "berths: another format" }
        List(d.readInt()) { val v = FloatArray(9) { d.readFloat() }; val k = d.readByte().toInt(); CallPoint(v[0], v[1], v[2], v[3], k, d.readUTF(), v[4], v[5], v[6], v[7], v[8]) }
    }
    private const val MAGIC = 0x42455231
}
