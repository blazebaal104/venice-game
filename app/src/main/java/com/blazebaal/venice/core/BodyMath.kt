// The small maths of a posed body (core/BodyRig, core/BodyPose): 3x3 turns stored row by row inside bigger arrays,
// written into arrays the caller owns, so that posing six people every frame makes no garbage.
package com.blazebaal.venice.core

import kotlin.math.*

object BodyMath {
    fun id(o: FloatArray, oo: Int) { for (i in 0..8) o[oo + i] = 0f; o[oo] = 1f; o[oo + 4] = 1f; o[oo + 8] = 1f }
    fun copy(a: FloatArray, ao: Int, o: FloatArray, oo: Int) { System.arraycopy(a, ao, o, oo, 9) }
    /** o = a b (o may be a or b) */
    fun mul(a: FloatArray, ao: Int, b: FloatArray, bo: Int, o: FloatArray, oo: Int) {
        val a0 = a[ao]; val a1 = a[ao + 1]; val a2 = a[ao + 2]; val a3 = a[ao + 3]; val a4 = a[ao + 4]; val a5 = a[ao + 5]; val a6 = a[ao + 6]; val a7 = a[ao + 7]; val a8 = a[ao + 8]
        val b0 = b[bo]; val b1 = b[bo + 1]; val b2 = b[bo + 2]; val b3 = b[bo + 3]; val b4 = b[bo + 4]; val b5 = b[bo + 5]; val b6 = b[bo + 6]; val b7 = b[bo + 7]; val b8 = b[bo + 8]
        o[oo] = a0 * b0 + a1 * b3 + a2 * b6; o[oo + 1] = a0 * b1 + a1 * b4 + a2 * b7; o[oo + 2] = a0 * b2 + a1 * b5 + a2 * b8
        o[oo + 3] = a3 * b0 + a4 * b3 + a5 * b6; o[oo + 4] = a3 * b1 + a4 * b4 + a5 * b7; o[oo + 5] = a3 * b2 + a4 * b5 + a5 * b8
        o[oo + 6] = a6 * b0 + a7 * b3 + a8 * b6; o[oo + 7] = a6 * b1 + a7 * b4 + a8 * b7; o[oo + 8] = a6 * b2 + a7 * b5 + a8 * b8
    }
    /** o = transpose(a) b */
    fun tmul(a: FloatArray, ao: Int, b: FloatArray, bo: Int, o: FloatArray, oo: Int) {
        val a0 = a[ao]; val a1 = a[ao + 3]; val a2 = a[ao + 6]; val a3 = a[ao + 1]; val a4 = a[ao + 4]; val a5 = a[ao + 7]; val a6 = a[ao + 2]; val a7 = a[ao + 5]; val a8 = a[ao + 8]
        val b0 = b[bo]; val b1 = b[bo + 1]; val b2 = b[bo + 2]; val b3 = b[bo + 3]; val b4 = b[bo + 4]; val b5 = b[bo + 5]; val b6 = b[bo + 6]; val b7 = b[bo + 7]; val b8 = b[bo + 8]
        o[oo] = a0 * b0 + a1 * b3 + a2 * b6; o[oo + 1] = a0 * b1 + a1 * b4 + a2 * b7; o[oo + 2] = a0 * b2 + a1 * b5 + a2 * b8
        o[oo + 3] = a3 * b0 + a4 * b3 + a5 * b6; o[oo + 4] = a3 * b1 + a4 * b4 + a5 * b7; o[oo + 5] = a3 * b2 + a4 * b5 + a5 * b8
        o[oo + 6] = a6 * b0 + a7 * b3 + a8 * b6; o[oo + 7] = a6 * b1 + a7 * b4 + a8 * b7; o[oo + 8] = a6 * b2 + a7 * b5 + a8 * b8
    }
    fun apply(m: FloatArray, mo: Int, x: Float, y: Float, z: Float, o: FloatArray, oo: Int) {
        o[oo] = m[mo] * x + m[mo + 1] * y + m[mo + 2] * z; o[oo + 1] = m[mo + 3] * x + m[mo + 4] * y + m[mo + 5] * z; o[oo + 2] = m[mo + 6] * x + m[mo + 7] * y + m[mo + 8] * z
    }
    /** transpose(m) v */
    fun unapply(m: FloatArray, mo: Int, x: Float, y: Float, z: Float, o: FloatArray, oo: Int) {
        o[oo] = m[mo] * x + m[mo + 3] * y + m[mo + 6] * z; o[oo + 1] = m[mo + 1] * x + m[mo + 4] * y + m[mo + 7] * z; o[oo + 2] = m[mo + 2] * x + m[mo + 5] * y + m[mo + 8] * z
    }
    /** a turn by |v| about v */
    fun turn(x: Float, y: Float, z: Float, o: FloatArray, oo: Int) {
        val a = sqrt(x * x + y * y + z * z)
        if (a < 1e-7f) { id(o, oo); return }
        axis(x / a, y / a, z / a, a, o, oo)
    }
    fun axis(x: Float, y: Float, z: Float, a: Float, o: FloatArray, oo: Int) {
        val c = cos(a); val s = sin(a); val t = 1f - c
        o[oo] = t * x * x + c; o[oo + 1] = t * x * y - s * z; o[oo + 2] = t * x * z + s * y
        o[oo + 3] = t * x * y + s * z; o[oo + 4] = t * y * y + c; o[oo + 5] = t * y * z - s * x
        o[oo + 6] = t * x * z - s * y; o[oo + 7] = t * y * z + s * x; o[oo + 8] = t * z * z + c
    }
    /** the turn m as a vector (its axis times its angle, at most half a turn) */
    fun log(m: FloatArray, mo: Int, o: FloatArray, oo: Int) {
        val x = m[mo + 7] - m[mo + 5]; val y = m[mo + 2] - m[mo + 6]; val z = m[mo + 3] - m[mo + 1]
        val s = sqrt(x * x + y * y + z * z) * 0.5f; val c = (m[mo] + m[mo + 4] + m[mo + 8] - 1f) * 0.5f
        val a = atan2(s, c)
        if (s > 1e-3f) { val k = a / (2f * s); o[oo] = x * k; o[oo + 1] = y * k; o[oo + 2] = z * k; return }
        if (c > 0f) { o[oo] = x * 0.5f; o[oo + 1] = y * 0.5f; o[oo + 2] = z * 0.5f; return }
        // half a turn: the axis from the diagonal, its signs from the biggest part
        val ax = sqrt(max(0f, (m[mo] + 1f) * 0.5f)); val ay = sqrt(max(0f, (m[mo + 4] + 1f) * 0.5f)); val az = sqrt(max(0f, (m[mo + 8] + 1f) * 0.5f))
        val pi = PI.toFloat()
        if (ax >= ay && ax >= az) { o[oo] = ax * pi; o[oo + 1] = (if (m[mo + 1] < 0f) -ay else ay) * pi; o[oo + 2] = (if (m[mo + 2] < 0f) -az else az) * pi }
        else if (ay >= az) { o[oo] = (if (m[mo + 1] < 0f) -ax else ax) * pi; o[oo + 1] = ay * pi; o[oo + 2] = (if (m[mo + 5] < 0f) -az else az) * pi }
        else { o[oo] = (if (m[mo + 2] < 0f) -ax else ax) * pi; o[oo + 1] = (if (m[mo + 5] < 0f) -ay else ay) * pi; o[oo + 2] = az * pi }
    }
    /** the frame whose first row is u and whose second is n made square to it (rows: so frame(b)^T frame(a) turns a onto b) */
    fun frame(ux: Float, uy: Float, uz: Float, nx: Float, ny: Float, nz: Float, o: FloatArray, oo: Int) {
        val ul = 1f / max(1e-7f, sqrt(ux * ux + uy * uy + uz * uz)); val x = ux * ul; val y = uy * ul; val z = uz * ul
        var d = nx * x + ny * y + nz * z
        var a = nx - d * x; var b = ny - d * y; var c = nz - d * z
        var l = sqrt(a * a + b * b + c * c)
        if (l < 1e-5f) { // n along u: any square direction does
            if (abs(x) < 0.7f) { a = 1f; b = 0f; c = 0f } else { a = 0f; b = 1f; c = 0f }
            d = a * x + b * y + c * z; a -= d * x; b -= d * y; c -= d * z; l = sqrt(a * a + b * b + c * c)
        }
        a /= l; b /= l; c /= l
        o[oo] = x; o[oo + 1] = y; o[oo + 2] = z; o[oo + 3] = a; o[oo + 4] = b; o[oo + 5] = c
        o[oo + 6] = y * c - z * b; o[oo + 7] = z * a - x * c; o[oo + 8] = x * b - y * a
    }
    fun smooth(t: Float): Float { val c = t.coerceIn(0f, 1f); return c * c * (3f - 2f * c) }
    /** starts and ends still (a hand's reach) */
    fun jerk(t: Float): Float { val c = t.coerceIn(0f, 1f); return c * c * c * (10f + c * (-15f + 6f * c)) }
    /** the smaller of two, without a corner where they cross */
    fun softMin(a: Float, b: Float, k: Float): Float { val h = max(k - abs(a - b), 0f) / k; return min(a, b) - h * h * k * 0.25f }
    fun wrap(a: Float): Float { var x = a; val p = PI.toFloat(); while (x > p) x -= 2f * p; while (x < -p) x += 2f * p; return x }
    /** distance between the pieces p0-p1 and q0-q1 */
    fun segSeg(p: FloatArray, p0: Int, p1: Int, q0x: Float, q0y: Float, q0z: Float, q1x: Float, q1y: Float, q1z: Float): Float {
        val ux = p[p1] - p[p0]; val uy = p[p1 + 1] - p[p0 + 1]; val uz = p[p1 + 2] - p[p0 + 2]
        val vx = q1x - q0x; val vy = q1y - q0y; val vz = q1z - q0z
        val wx = p[p0] - q0x; val wy = p[p0 + 1] - q0y; val wz = p[p0 + 2] - q0z
        val a = ux * ux + uy * uy + uz * uz; val b = ux * vx + uy * vy + uz * vz; val c = vx * vx + vy * vy + vz * vz
        val d = ux * wx + uy * wy + uz * wz; val e = vx * wx + vy * wy + vz * wz; val den = a * c - b * b
        var s = if (den > 1e-12f) ((b * e - c * d) / den).coerceIn(0f, 1f) else 0f
        val t = if (c > 1e-12f) ((b * s + e) / c).coerceIn(0f, 1f) else 0f
        s = if (a > 1e-12f) ((b * t - d) / a).coerceIn(0f, 1f) else 0f
        val x = wx + s * ux - t * vx; val y = wy + s * uy - t * vy; val z = wz + s * uz - t * vz
        return sqrt(x * x + y * y + z * z)
    }
}
