// Tile selection shared by the Android map and the JVM regression tests.
// Tile Y increases southward, just like Canvas and Web Mercator.
package com.blazebaal.venice.core

import kotlin.math.*

object MapTiles {
    const val PIXELS = 256
    const val MIN_LEVEL = -5
    const val MAX_LEVEL = 5

    data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val cx get() = (left + right) * 0.5f
        val cy get() = (top + bottom) * 0.5f
        fun expand(n: Float) = Bounds(left - n, top - n, right + n, bottom + n)
        fun intersects(b: Bounds) = left < b.right && right > b.left && top < b.bottom && bottom > b.top
    }

    /** Larger levels have smaller world tiles; negative indices use floor division. */
    data class Key(val level: Int, val x: Int, val y: Int) {
        val span get() = PIXELS * 2.0.pow(-level).toFloat()
        fun bounds() = Bounds(x * span, y * span, (x + 1) * span, (y + 1) * span)
        fun parent() = Key(level - 1, Math.floorDiv(x, 2), Math.floorDiv(y, 2))
        fun child(dx: Int, dy: Int) = Key(level + 1, x * 2 + dx, y * 2 + dy)
    }

    fun viewport(x: Float, y: Float, halfW: Float, halfH: Float, degrees: Float): Bounds {
        val a = Math.toRadians(degrees.toDouble())
        val c = abs(cos(a)).toFloat(); val s = abs(sin(a)).toFloat()
        val w = halfW * c + halfH * s; val h = halfW * s + halfH * c
        return Bounds(x - w, -y - h, x + w, -y + h)
    }

    // Hysteresis prevents a continuously auto-zooming minimap from toggling between two LODs.
    fun offlineLevel(pxPerM: Float, previous: Int?): Int {
        if (previous != null) {
            val ratio = pxPerM / 2.0.pow(previous).toFloat()
            if (ratio in 0.56f..1.35f) return previous
        }
        return ceil(log2(pxPerM.coerceAtLeast(0.001f))).toInt().coerceIn(MIN_LEVEL, MAX_LEVEL)
    }

    fun keys(b: Bounds, level: Int): List<Key> {
        val size = Key(level, 0, 0).span
        val x0 = floor(b.left / size).toInt(); val x1 = ceil(b.right / size).toInt() - 1
        val y0 = floor(b.top / size).toInt(); val y1 = ceil(b.bottom / size).toInt() - 1
        if (x1 < x0 || y1 < y0 || (x1 - x0 + 1L) * (y1 - y0 + 1L) > 1024L) return emptyList()
        return buildList {
            for (y in y0..y1) for (x in x0..x1) add(Key(level, x, y))
        }.sortedBy { k -> val dx = (k.x + 0.5f) * size - b.cx; val dy = (k.y + 0.5f) * size - b.cy; dx * dx + dy * dy }
    }

    /** Source and destination coordinates for cropping a coarse tile; Y is southward. */
    data class Crop(val x: Int, val y: Int, val size: Int)
    fun crop(x: Int, y: Int, levels: Int, pixels: Int): Crop {
        require(levels in 0..15)
        val div = 1 shl levels
        return Crop(Math.floorMod(x, div) * pixels / div, Math.floorMod(y, div) * pixels / div, pixels / div)
    }

    data class SatKey(val z: Int, val x: Int, val y: Int) {
        fun parent() = SatKey(z - 1, x shr 1, y shr 1)
        fun child(dx: Int, dy: Int) = SatKey(z + 1, x * 2 + dx, y * 2 + dy)
    }

    /** Exact inverse of Places.project, anchored to the map header rather than UI startup state. */
    class Mercator(val lat0: Double, val lon0: Double) {
        private val phi = Math.toRadians(lat0)
        private val mLat = 111132.954 - 559.822 * cos(2 * phi) + 1.175 * cos(4 * phi)
        private val mLon = 111412.84 * cos(phi) - 93.5 * cos(3 * phi) + 0.118 * cos(5 * phi)
        private fun tx(x: Float, n: Double) = ((lon0 + x / mLon + 180.0) / 360.0 * n)
        private fun ty(y: Float, n: Double): Double {
            val r = Math.toRadians((lat0 - y / mLat).coerceIn(-85.05112878, 85.05112878))
            return (1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * n
        }
        fun keys(b: Bounds, z: Int): List<SatKey> {
            val n = 1 shl z
            val l = floor(tx(b.left, n.toDouble())).toInt().coerceIn(0, n - 1)
            val r = (ceil(tx(b.right, n.toDouble())).toInt() - 1).coerceIn(l, n - 1)
            val t = floor(ty(b.top, n.toDouble())).toInt().coerceIn(0, n - 1)
            val bot = (ceil(ty(b.bottom, n.toDouble())).toInt() - 1).coerceIn(t, n - 1)
            if ((r - l + 1L) * (bot - t + 1L) > 1024L) return emptyList()
            val cx = tx(b.cx, n.toDouble()); val cy = ty(b.cy, n.toDouble())
            return buildList {
                for (y in t..bot) for (x in l..r) add(SatKey(z, x, y))
            }.sortedBy { k -> (k.x + 0.5 - cx).pow(2) + (k.y + 0.5 - cy).pow(2) }
        }
        fun bounds(k: SatKey): Bounds {
            val n = (1 shl k.z).toDouble()
            fun lon(t: Int) = t / n * 360.0 - 180.0
            fun lat(t: Int) = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * t / n))))
            return Bounds(((lon(k.x) - lon0) * mLon).toFloat(), (-(lat(k.y) - lat0) * mLat).toFloat(),
                ((lon(k.x + 1) - lon0) * mLon).toFloat(), (-(lat(k.y + 1) - lat0) * mLat).toFloat())
        }
        fun zoom(b: Bounds, pxPerM: Float, previous: Int?, budget: Int): Int {
            val target = pxPerM * (360.0 * mLon / PIXELS)
            var z = if (previous != null && target / 2.0.pow(previous) in 0.62..1.55)
                previous else log2(target.coerceAtLeast(1.0)).roundToInt().coerceIn(10, 19)
            while (z > 10) {
                val count = keys(b, z).size
                if (count in 1..budget) break
                z--
            }
            return z
        }
    }

    /** The interactive map never pans to unbounded coordinates or falls into an overflow loop. */
    fun clampCenter(x: Float, y: Float, minX: Float, minY: Float, maxX: Float, maxY: Float): Pair<Float, Float> =
        (if (x.isFinite()) x.coerceIn(minX, maxX) else (minX + maxX) * 0.5f) to
            (if (y.isFinite()) y.coerceIn(minY, maxY) else (minY + maxY) * 0.5f)
}
