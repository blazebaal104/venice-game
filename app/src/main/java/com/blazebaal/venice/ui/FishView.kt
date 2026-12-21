// A fish in 3D on a Canvas: the same parametric mesh the world uses (core/FishMesh), turned, lit and drawn back to
// front with flat-shaded triangles. For the catch card and the fish log - no GL, so it can sit on any 2D page.
package com.blazebaal.venice.ui

import android.graphics.*
import com.blazebaal.venice.core.FishData
import com.blazebaal.venice.core.FishMesh
import kotlin.math.*

object FishView {
    private val cache = HashMap<String, FloatArray>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()
    private var order = IntArray(0); private var depth = FloatArray(0); private var proj = FloatArray(0)

    private fun mesh(s: FishData.Species, lod: Int) = cache.getOrPut(s.id + lod) { FishMesh.build(s, lod) }

    /** the species in [r], turned [yaw] about the vertical and tipped [pitch] towards the viewer */
    fun draw(c: Canvas, s: FishData.Species, r: RectF, yaw: Float, pitch: Float = 0.35f, lod: Int = 0) {
        val m = mesh(s, lod)
        val n = m.size / 12
        if (proj.size < n * 3) { proj = FloatArray(n * 3) }
        val tris = n / 3
        if (order.size < tris) { order = IntArray(tris); depth = FloatArray(tris) }
        // bounds, to centre and scale it
        var x0 = 9f; var x1 = -9f; var z0 = 9f; var z1 = -9f
        for (i in 0 until n) { val x = m[i * 12]; val z = m[i * 12 + 2]; x0 = min(x0, x); x1 = max(x1, x); z0 = min(z0, z); z1 = max(z1, z) }
        val cx = (x0 + x1) / 2; val cz = (z0 + z1) / 2
        val sc = min(r.width() / ((x1 - x0) * 1.15f), r.height() / ((z1 - z0 + 0.25f) * 1.6f))
        val cy = cos(yaw); val sy = sin(yaw); val cp = cos(pitch); val sp = sin(pitch)
        for (i in 0 until n) {
            val x = m[i * 12] - cx; val y = m[i * 12 + 1]; val z = m[i * 12 + 2] - cz
            // yaw about z, then pitch about the screen's x: screen x = rx, screen y = -(z'), depth = y'
            val rx = x * cy - y * sy; val ry = x * sy + y * cy
            val dz = z * cp - ry * sp; val dd = ry * cp + z * sp
            proj[i * 3] = r.centerX() + rx * sc; proj[i * 3 + 1] = r.centerY() - dz * sc; proj[i * 3 + 2] = dd
        }
        for (t in 0 until tris) { order[t] = t; depth[t] = proj[t * 9 + 2] + proj[t * 9 + 5] + proj[t * 9 + 8] }
        // back to front (the far side has the larger depth here: the viewer looks along -depth)
        val idx = (0 until tris).sortedByDescending { depth[it] }
        val lx = 0.35f; val ly = -0.55f; val lz = 0.75f
        for (t in idx) {
            val a = t * 3; val b = a + 1; val cc = a + 2
            val ax = proj[a * 3]; val ay = proj[a * 3 + 1]; val bx = proj[b * 3]; val by = proj[b * 3 + 1]; val qx = proj[cc * 3]; val qy = proj[cc * 3 + 1]
            // the normal, turned like the points
            val nx0 = m[a * 12 + 3]; val ny0 = m[a * 12 + 4]; val nz0 = m[a * 12 + 5]
            val nrx = nx0 * cy - ny0 * sy; val nry = nx0 * sy + ny0 * cy
            val nz = nz0 * cp - nry * sp; val nd = nry * cp + nz0 * sp
            if (nd > 0.05f) continue                       // facing away
            val lam = (nrx * lx + nz * lz - nd * 0.6f).coerceIn(0f, 1f)
            val k = 0.35f + 0.75f * lam
            fun ch(i: Int) = (m[a * 12 + i].coerceIn(0f, 1f).pow(1f / 2.2f) * 255f * k).toInt().coerceIn(0, 255)
            paint.color = Color.rgb(ch(9), ch(10), ch(11))
            path.reset(); path.moveTo(ax, ay); path.lineTo(bx, by); path.lineTo(qx, qy); path.close()
            c.drawPath(path, paint)
        }
    }
}
