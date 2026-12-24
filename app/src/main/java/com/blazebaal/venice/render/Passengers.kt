// The people of a taxi call, on foot and aboard, and the things they bring. They are the same people as everywhere else (render/Actor): core/TaxiFolk says
// what each one does - walking over the quay, stepping down into the cockpit, stooping under the canvas, sitting down - and core/BodyPose moves them.
package com.blazebaal.venice.render

import android.content.Context
import com.blazebaal.venice.core.*
import kotlin.math.*

class Passengers(private val ctx: Context) {
    private class One(ctx: Context, val m: TaxiShift.Member) { val folk = TaxiFolk(m); val body = Actor(ctx) }
    private val people = ArrayList<One>()
    val props = Props()
    private var broken = false
    private val ident = FloatArray(16).also { for (i in 0..3) it[i * 5] = 1f }

    /** a prop to draw this frame: mesh and its model matrix */
    class Item(val mesh: Mesh, val model: FloatArray, val aboard: Boolean)
    val items = ArrayList<Item>()
    private val pool = ArrayList<FloatArray>()
    private fun mat(): FloatArray = if (pool.isEmpty()) FloatArray(16) else pool.removeAt(pool.size - 1)
    private fun clearItems() { for (item in items) pool.add(item.model); items.clear() }

    fun clear() { for (a in people) a.body.release(); people.clear(); clearItems() }

    // Walking logic knows yaw and horizontal position. Apply the hull's remaining
    // pitch, roll and heave at draw time, without compounding transforms on pause.
    private val frame = FloatArray(16); private val hullM = FloatArray(16)
    private val drawModel = FloatArray(16)
    private var originX = 0f; private var originY = 0f
    fun hullFrame(hull: FloatArray, x: Float, y: Float, heading: Float) {
        hull.copyInto(hullM); originX = x; originY = y
        val c = cos(heading); val s = sin(heading)
        for (i in 0..2) {
            frame[i] = hull[i]*c - hull[4+i]*s
            frame[4+i] = hull[i]*s + hull[4+i]*c
            frame[8+i] = hull[8+i]
            frame[12+i] = hull[12+i]
        }
        frame[15] = hull[15]
    }

    fun modelFor(src: FloatArray, aboard: Boolean): FloatArray {
        if (!aboard || frame[15] == 0f) return src
        for (j in 0..12 step 4) {
            val x = if (j == 12) src[j]-originX else src[j]
            val y = if (j == 12) src[j+1]-originY else src[j+1]
            for (i in 0..2) drawModel[j+i] = frame[i]*x + frame[4+i]*y + frame[8+i]*src[j+2] +
                (if (j == 12) frame[12+i] else 0f)
        }
        drawModel[15] = 1f
        return drawModel
    }
    fun release() { clear(); items.clear() }
    fun dropContext() { for (a in people) a.body.dropContext(); people.clear() }

    /** the boat's frame with no waves in it yet (before its first drawing) */
    private fun level(x: Float, y: Float, h: Float) { hullM.fill(0f); hullM[0] = cos(h); hullM[1] = sin(h); hullM[4] = -hullM[1]; hullM[5] = hullM[0]; hullM[10] = 1f; hullM[15] = 1f; hullM[12] = x; hullM[13] = y }

    /** where the group is now; [bx], [by], [bh]: the boat they walk on */
    fun update(shift: TaxiShift, dt: Float, bx: Float, by: Float, bh: Float) {
        if (broken) return
        // the bodies follow the group (a new group = new people)
        val group = shift.group
        if (people.size != group.size || people.indices.any { people[it].m !== group[it] }) { clear(); for (m in group) people.add(One(ctx, m)) }
        clearItems(); if (people.isEmpty() && !shift.pram.shown) return
        if (hullM[15] == 0f || hypot(hullM[12] - bx, hullM[13] - by) > 3f) level(bx, by, bh)
        try {
            for (a in people) {
                val m = a.m; if (m.gone) { a.body.want(""); continue }
                a.body.scale = m.scale; a.body.want(m.look.encode())
                a.folk.room(a.body.bodyNow, dt); val turned = a.folk.step(dt, bx, by, bh)
                if (turned) { if (a.folk.aboard) a.body.reframe(ident, hullM) else a.body.reframe(hullM, ident) }
                a.body.update(if (a.folk.aboard) hullM else ident, a.folk.act, dt)
            }
        } catch (e: Exception) { android.util.Log.e("Venice", "passengers", e); broken = true; clear(); return }
        // the pram and the other things held
        val pr = shift.pram
        if (pr.shown) { val m = mat(); place(m, pr.x, pr.y, pr.z, pr.yaw, 1f); items.add(Item(props.pram, m, group.any { it.spec.carry == TaxiTalk.Carry.STROLLER && it.aboard })) }
        for (a in people) {
            val m = a.m; if (m.gone) continue; val f = a.folk
            when (m.spec.carry) {
                TaxiTalk.Carry.CART -> {
                    // the cart rolls a little ahead of the hands, until they sit (then it is at their feet)
                    val sit = m.anim == TaxiShift.Anim.SIT
                    val fx = cos(m.yaw); val fy = sin(m.yaw)
                    val mm = mat()
                    if (sit) place(mm, m.x + fx * 0.5f, m.y + fy * 0.5f, m.z - 0.46f, m.yaw, 1f) else { val o = 0.62f + TaxiFolk.PUSH * m.crouch; place(mm, m.x + fx * o, m.y + fy * o, m.z, m.yaw, 1f) }
                    items.add(Item(props.cart, mm, m.aboard))
                }
                TaxiTalk.Carry.CAMERA, TaxiTalk.Carry.BAG -> if (f.holds && a.body.ready) {
                    // in the hand, where the hand really is
                    val mm = mat(); val h = if (m.spec.carry == TaxiTalk.Carry.BAG) a.body.handL else null; val q = if (f.aboard) hullM else ident
                    val x = h?.get(0) ?: ((a.body.handL[0] + a.body.handR[0]) / 2); val y = h?.get(1) ?: ((a.body.handL[1] + a.body.handR[1]) / 2); val z = h?.get(2) ?: ((a.body.handL[2] + a.body.handR[2]) / 2); val c = cos(f.held[3]); val s = sin(f.held[3])
                    for (i in 0..2) { mm[i] = q[i] * c + q[4 + i] * s; mm[4 + i] = -q[i] * s + q[4 + i] * c; mm[8 + i] = q[8 + i]; mm[12 + i] = q[i] * x + q[4 + i] * y + q[8 + i] * z + q[12 + i] }; mm[3] = 0f; mm[7] = 0f; mm[11] = 0f; mm[15] = 1f
                    items.add(Item(if (m.spec.carry == TaxiTalk.Carry.BAG) props.bag else props.camera, mm, false))
                }
                else -> {}
            }
        }
    }

    private fun place(out: FloatArray, x: Float, y: Float, z: Float, yaw: Float, s: Float) {
        val c = cos(yaw) * s; val sn = sin(yaw) * s
        out.fill(0f); out[0] = c; out[1] = sn; out[4] = -sn; out[5] = c; out[10] = s; out[12] = x; out[13] = y; out[14] = z; out[15] = 1f
    }

    /** draws every posed person lit by the sun (call with the camera's matrices already known) */
    fun draw(vp: FloatArray, sunDir: FloatArray, sunCol: FloatArray, skyAmb: FloatArray, cam: FloatArray, k: Float) {
        if (broken) return
        try { for (a in people) if (!a.m.gone && a.body.ready) a.body.draw(vp, false, sunDir, sunCol, skyAmb, cam, k) }
        catch (e: Throwable) { android.util.Log.e("Venice", "passengers draw", e); broken = true }
    }
}
