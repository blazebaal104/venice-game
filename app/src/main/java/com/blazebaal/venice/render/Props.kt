// Small solid-colour props built from boxes, in the generic shader's vertex format (position, normal, uv, A with
// A.x < 0 = a plain colour): the pram, the shopping cart, the camera, a bag - and the visible upgrades of the taxi
// (leather seats, tinted glass, brass rails, the roof sign, the canopy). Everything in metres, x forward, z up.
package com.blazebaal.venice.render

import com.blazebaal.venice.jobs.Jobs
import kotlin.math.*

class Boxes {
    val d = ArrayList<Float>()
    private fun lin(c: Float) = c.pow(2.2f)
    /** an axis-aligned box centred (cx, cy, cz), sizes (sx, sy, sz), sRGB colour */
    fun box(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float, r: Float, g: Float, b: Float): Boxes {
        val hx = sx / 2; val hy = sy / 2; val hz = sz / 2
        val lr = lin(r); val lg = lin(g); val lb = lin(b)
        fun face(nx: Float, ny: Float, nz: Float, ux: Float, uy: Float, uz: Float, vx: Float, vy: Float, vz: Float) {
            // centre of the face, then its two half-axes u and v
            val fx = cx + nx * hx; val fy = cy + ny * hy; val fz = cz + nz * hz
            val ax = ux * hx; val ay = uy * hy; val az = uz * hz; val bx = vx * hx; val by = vy * hy; val bz = vz * hz
            val pts = arrayOf(floatArrayOf(-1f, -1f), floatArrayOf(1f, -1f), floatArrayOf(1f, 1f), floatArrayOf(-1f, -1f), floatArrayOf(1f, 1f), floatArrayOf(-1f, 1f))
            for (q in pts) {
                d.add(fx + ax * q[0] + bx * q[1]); d.add(fy + ay * q[0] + by * q[1]); d.add(fz + az * q[0] + bz * q[1])
                d.add(nx); d.add(ny); d.add(nz); d.add((q[0] + 1) / 2); d.add((q[1] + 1) / 2)
                d.add(-1f); d.add(lr); d.add(lg); d.add(lb)
            }
        }
        face(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f); face(-1f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 0f)
        face(0f, 1f, 0f, 0f, 0f, 1f, 1f, 0f, 0f); face(0f, -1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
        face(0f, 0f, 1f, 1f, 0f, 0f, 0f, 1f, 0f); face(0f, 0f, -1f, 0f, 1f, 0f, 1f, 0f, 0f)
        return this
    }
    fun mesh() = Mesh(d.toFloatArray())
}

/** the props people carry, each in its own frame: origin on the ground under it, +X the way it faces/rolls */
class Props {
    val pram: Mesh by lazy {
        val b = Boxes()
        b.box(0f, 0f, 0.46f, 0.80f, 0.46f, 0.10f, 0.18f, 0.2f, 0.28f)          // the bed
        b.box(-0.22f, 0f, 0.74f, 0.42f, 0.48f, 0.42f, 0.28f, 0.42f, 0.55f)     // the hood
        b.box(-0.38f, 0f, 0.80f, 0.06f, 0.5f, 0.5f, 0.2f, 0.3f, 0.42f)
        b.box(0.05f, 0f, 0.58f, 0.5f, 0.3f, 0.14f, 0.9f, 0.82f, 0.7f)          // the baby's blanket
        b.box(-0.5f, 0f, 1.0f, 0.06f, 0.5f, 0.05f, 0.1f, 0.1f, 0.1f)           // the handle
        for (sx in arrayOf(-0.32f, 0.32f)) for (sy in arrayOf(-0.24f, 0.24f)) b.box(sx, sy, 0.1f, 0.2f, 0.05f, 0.2f, 0.05f, 0.05f, 0.05f)
        b.box(0f, 0f, 0.3f, 0.5f, 0.04f, 0.04f, 0.1f, 0.1f, 0.1f)
        b.mesh()
    }
    val cart: Mesh by lazy {
        val b = Boxes()
        b.box(0f, 0f, 0.5f, 0.42f, 0.38f, 0.5f, 0.55f, 0.18f, 0.16f)           // the bag on its frame
        b.box(0f, 0f, 0.28f, 0.44f, 0.4f, 0.04f, 0.15f, 0.15f, 0.15f)
        b.box(-0.24f, 0f, 0.62f, 0.04f, 0.04f, 0.7f, 0.1f, 0.1f, 0.1f)
        b.box(-0.26f, 0f, 1.0f, 0.1f, 0.34f, 0.04f, 0.1f, 0.1f, 0.1f)          // the handle
        for (sy in arrayOf(-0.2f, 0.2f)) b.box(0.1f, sy, 0.08f, 0.16f, 0.04f, 0.16f, 0.05f, 0.05f, 0.05f)
        b.box(0.05f, 0.05f, 0.82f, 0.18f, 0.12f, 0.2f, 0.45f, 0.62f, 0.25f)    // vegetables on top
        b.mesh()
    }
    val camera: Mesh by lazy { Boxes().box(0f, 0f, 0f, 0.12f, 0.07f, 0.08f, 0.04f, 0.04f, 0.05f).box(0.07f, 0f, 0f, 0.04f, 0.04f, 0.04f, 0.1f, 0.1f, 0.12f).mesh() }
    val bag: Mesh by lazy { Boxes().box(0f, 0f, -0.14f, 0.12f, 0.3f, 0.26f, 0.35f, 0.22f, 0.15f).box(0f, 0f, 0.0f, 0.02f, 0.2f, 0.03f, 0.1f, 0.1f, 0.1f).mesh() }
}

/** The taxi's visible upgrades, in the boat's frame. Four stages (every three levels of the fit-out). */
object TaxiRig {
    // taxi yellow, as the Jobs page and the beacon
    private const val YR = 1f; private const val YG = 0.78f; private const val YB = 0.17f
    private var cache: Array<Mesh?> = arrayOfNulls(5)
    private var tint: Mesh? = null
    private var sign: Mesh? = null

    /** what stage s adds, all in one mesh built once per stage (stage k includes everything below) */
    fun stage(s: Int): Mesh {
        cache[s]?.let { return it }
        val b = Boxes()
        // the benches along both sides of the cabin, with backs: grey cloth, and from the first fit-out stage leather
        val lea = s >= 1
        // (the varnished panel that covered the hull's own aft doors is gone: it stood off the cabin and looked like a
        // second pair of doors floating behind the real ones)
        for (side in arrayOf(1f, -1f)) {
            // grey cloth-look vinyl; then white leather with tan piping (the Comfort ladder's "Sedili in pelle")
            // The plinth meets the sole. Six separate cushions share the actual seat anchors.
            b.box(-1.7f, side * 0.66f, 0.37f, 3f, 0.42f, 0.24f, 0.35f, 0.19f, 0.10f)
            for (seat in com.blazebaal.venice.core.TaxiShift.SEATS) {
                if (seat[1] * side < 0f) continue
                b.box(seat[0], side * 0.66f, 0.54f, 0.985f, 0.46f, 0.10f,
                    if (lea) 0.86f else 0.30f, if (lea) 0.83f else 0.33f, if (lea) 0.76f else 0.38f)
                b.box(seat[0], side * 0.92f, 0.81f, 0.985f, 0.07f, 0.48f,
                    if (lea) 0.80f else 0.26f, if (lea) 0.77f else 0.29f, if (lea) 0.70f else 0.34f)
                if (lea) b.box(seat[0], side * 0.426f, 0.57f, 0.98f, 0.012f, 0.015f, 0.62f, 0.44f, 0.24f)
            }
        }
        if (s >= 2) {
            // 2: warm lamps in the headlining (and the glow, see lamps()) + a wood-and-brass hand rail
            for (k in 0..2) b.box(-2.6f + k * 1.1f, 0f, 1.55f, 0.18f, 0.18f, 0.04f, 1f, 0.82f, 0.5f)
        }
        if (s >= 4) {
            // 4: brass rails along the roof edge, a canopy at the stern on four posts, a curtain at the cabin door
            for (side in arrayOf(1f, -1f)) b.box(-1.5f, side * 1.07f, 1.68f, 3.9f, 0.03f, 0.03f, 0.85f, 0.65f, 0.25f)
            for (side in arrayOf(1f, -1f)) for (x in arrayOf(-4.65f, -3.45f)) b.box(x, side * 1.05f, 1.2f, 0.035f, 0.035f, 0.8f, 0.85f, 0.65f, 0.25f)
            b.box(-4.05f, 0f, 1.62f, 1.4f, 2.3f, 0.04f, 0.62f, 0.1f, 0.1f)
            b.box(-4.05f, 0f, 1.58f, 1.4f, 2.3f, 0.03f, 0.85f, 0.65f, 0.25f)
            for (side in arrayOf(1f, -1f)) b.box(-3.4f, side * 0.55f, 1.15f, 0.04f, 0.5f, 0.9f, 0.55f, 0.08f, 0.1f)
        }
        return b.mesh().also { cache[s] = it }
    }
    /** the tinted glass of stage 3: panels in the window openings of both sides (drawn blended) */
    /** the cabin's side windows as glass panes (the hull's own window material is cut away on the player's taxi): clear
     *  enough to see the people sitting inside, mirror-dark with the "Vetri oscurati" upgrade */
    fun glass(): Mesh = tint ?: Boxes().also { b ->
        // the window strip on each side (hull_taxi: x -2.99 .. 0.04, z 1.05 .. 1.34, the cabin side at |y| 1.0)
        for (side in arrayOf(1f, -1f)) b.box(-1.475f, side * 1.03f, 1.195f, 2.95f, 0.012f, 0.27f, 0.02f, 0.025f, 0.03f)
    }.mesh().also { tint = it }
    private var wheelMesh: Mesh? = null
    /** the steering wheel, built round its own centre; the plane and tilt are those of the helm (render/Driver) */
    fun wheel(): Mesh = wheelMesh ?: Boxes().also { b ->
        val r = Driver.TAXI_WHEEL[3]
        for (k in 0 until 24) { val a = k * 2f * PI.toFloat() / 24f; b.box(r * cos(a) * Driver.DASH_X, r * sin(a), r * cos(a) * Driver.DASH_Z, 0.045f, 0.045f, 0.045f, 0.07f, 0.07f, 0.08f) }
        b.box(0f, 0f, 0f, 0.08f, 0.08f, 0.08f, 0.05f, 0.05f, 0.06f)
        for (k in 0 until 3) { val a = k * 2f * PI.toFloat() / 3f; for (q in 1..3) { val rr = r * q / 4.4f; b.box(rr * cos(a) * Driver.DASH_X, rr * sin(a), rr * cos(a) * Driver.DASH_Z, 0.03f, 0.03f, 0.03f, 0.07f, 0.07f, 0.08f) } }
    }.mesh().also { wheelMesh = it }
    /** the model matrix of the wheel, turned by [ang] about its shaft */
    fun wheelModel(bm: FloatArray, ang: Float, out: FloatArray = FloatArray(16)): FloatArray {
        val c = Driver.TAXI_WHEEL
        val ax = Driver.NX; val az = Driver.NZ; val cs = cos(ang); val sn = sin(ang); val t = 1f - cs
        val m3 = floatArrayOf(t * ax * ax + cs, az * sn, t * ax * az, -az * sn, cs, ax * sn, t * ax * az, -ax * sn, t * az * az + cs)
        val r = com.blazebaal.venice.core.Mat4.identity()
        for (col in 0..2) for (row in 0..2) r[col * 4 + row] = m3[col * 3 + row]
        return com.blazebaal.venice.core.Mat4.mul(com.blazebaal.venice.core.Mat4.mul(bm, com.blazebaal.venice.core.Mat4.translation(c[0], c[1], c[2])), r, out)
    }
    /** the roof sign every taxi of ours carries: yellow, and lit */
    fun roofSign(): Mesh = sign ?: Boxes().box(-1.3f, 0f, 1.7f, 0.5f, 0.2f, 0.12f, YR, YG, YB).box(-1.3f, 0f, 1.62f, 0.14f, 0.1f, 0.06f, 0.1f, 0.1f, 0.1f).mesh().also { sign = it }
    /** warm lamp positions inside, boat frame, for the glow sprites */
    val lamps = arrayOf(floatArrayOf(-2.6f, 0f, 1.5f), floatArrayOf(-1.5f, 0f, 1.5f), floatArrayOf(-0.4f, 0f, 1.5f))
    fun stageOf(): Int = min(4, Jobs.lookStage())
}
