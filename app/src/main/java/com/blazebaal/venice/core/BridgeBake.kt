package com.blazebaal.venice.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * What the bridges mean to a boat, worked out when the app is built (baker, packAssets -> bridges/blocks.bin): how much room there is under
 * each, and the boxes where its feet stand in the water. To know that, every bridge has to look at the ground round it, which
 * means the whole city's: nine seconds of the loading screen in the emulator.
 */
object BridgeBake {
    class Baked(val headroom: List<FloatArray>, val blocks: List<FloatArray>)
    /** the ground level the hand-built bridges are stretched about */ const val G = 1.1f
    /** a line of bridges.txt with the map editor's change on it: x y rotation, the three stretches, how much it was lifted */
    class Place(val name: String, val lift: Float, val skew: Float, val at: FloatArray) { val key get() = if (lift != 0f) "$name#hung" else name; val z0 get() = G * (1f - at[5]) + lift }

    /** null: no bridge on this line, or the editor took it away */
    fun place(li: Int, line: String, edits: MapEdits): Place? {
        if (line.isBlank() || line.startsWith("#")) return null
        val p = line.trim().split(Regex("\\s+")); if (p.size < 7) return null
        val ed = edits.adjust("hb:$li", p[1].toFloat(), p[2].toFloat(), Math.toRadians(p[3].toDouble()).toFloat(), p[4].toFloat(), p[5].toFloat(), p[6].toFloat()) ?: return null
        return Place(p[0], p.getOrNull(7)?.toFloatOrNull() ?: 0f, p.getOrNull(8)?.toFloatOrNull() ?: 0f, ed)
    }
    /** one bridge: its headroom (or null) and its boxes. [hull]: its model's outline, without its piles if it hangs */
    fun one(q: Place, hull: FloatArray, world: WorldMap): Pair<FloatArray?, List<FloatArray>> {
        val b = ArrayList<FloatArray>(4); val a = q.at
        val room = BridgeBlocks.headroom(hull, a[0], a[1], a[2], a[3], a[4], a[5], q.z0)
        BridgeBlocks.blocks(hull, a[0], a[1], a[2], a[3], a[4], a[5], q.z0, b, q.skew) { px, py -> world.solid(px, py) < 0.3f }; return room to b
    }
    fun all(lines: List<String>, edits: MapEdits, mesh: (String) -> FloatArray?, world: WorldMap): Baked {
        val room = ArrayList<FloatArray>(); val blocks = ArrayList<FloatArray>(); val hulls = HashMap<String, FloatArray?>()
        for ((li, line) in lines.withIndex()) { val q = place(li, line, edits) ?: continue
            val h = hulls.getOrPut(q.key) { (if (q.name.startsWith("bridge_k_")) mesh(q.name + "_hull") else mesh(q.name))?.let { if (q.lift != 0f) BridgeBlocks.withoutPiles(it) else it } } ?: continue
            val (r, b) = one(q, h, world); r?.let { room.add(it) }; blocks.addAll(b) }
        return Baked(room, blocks)
    }

    fun write(b: Baked, to: OutputStream) = DataOutputStream(to.buffered()).use { d -> for (l in listOf(b.headroom, b.blocks)) { d.writeInt(l.size); for (a in l) { d.writeByte(a.size); for (v in a) d.writeFloat(v) } } }
    fun read(from: InputStream): Baked = DataInputStream(from.buffered(1 shl 16)).use { d -> val h = list(d); Baked(h, list(d)) }
    private fun list(d: DataInputStream) = List(d.readInt()) { FloatArray(d.readByte().toInt()) { d.readFloat() } }
}
