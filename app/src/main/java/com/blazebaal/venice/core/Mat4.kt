// Column-major 4x4 matrices (OpenGL convention). Pure Kotlin.
package com.blazebaal.venice.core

import kotlin.math.*

object Mat4 {
    fun identity() = FloatArray(16).also { it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f }

    fun mul(a: FloatArray, b: FloatArray, out: FloatArray = FloatArray(16)): FloatArray {
        // a scratch copy only when the result overwrites one of the inputs (it used to allocate twice every call)
        val r = if (out === a || out === b) FloatArray(16) else out
        for (c in 0 until 4) for (rr in 0 until 4) {
            var s = 0f
            for (k in 0 until 4) s += a[k * 4 + rr] * b[c * 4 + k]
            r[c * 4 + rr] = s
        }
        if (r !== out) r.copyInto(out)
        return out
    }

    // Local to the owning renderer. The caller owns the output matrix.
    class HullTransform {
        private val a=FloatArray(16)
        fun set(x:Float,y:Float,z:Float,yaw:Float,pitch:Float,roll:Float,
                scale:Float,centre:Float,out:FloatArray,pivot:Float=0f,lift:Float=0f):FloatArray {
            val c=cos(yaw); val s=sin(yaw)
            val u=cos(pitch); val v=sin(pitch)
            val r=cos(roll); val t=sin(roll)
            val m=if (pivot==0f) out else a
            m[0]=c*u; m[1]=s*u; m[2]=-v; m[3]=0f
            m[4]= -s*r+c*v*t; m[5]=c*r+s*v*t; m[6]=u*t; m[7]=0f
            m[8]=s*t+c*v*r; m[9]= -c*t+s*v*r; m[10]=u*r; m[11]=0f
            m[12]=x; m[13]=y; m[14]=z; m[15]=1f
            if (pivot!=0f) {
                val cl=cos(lift); val sl=sin(lift)
                for (i in 0..2) {
                    out[i]=a[i]*cl-a[8+i]*sl
                    out[4+i]=a[4+i]
                    out[8+i]=a[i]*sl+a[8+i]*cl
                    out[12+i]=(a[12+i]+a[i]*pivot)-out[i]*pivot
                }
                out[3]=0f; out[7]=0f; out[11]=0f; out[15]=1f
            }
            for (i in 0..2) {
                out[i]*=scale; out[i+4]*=scale; out[i+8]*=scale
                out[i+12]-=out[i]*centre
            }
            return out
        }
    }

    fun perspective(fovYRad: Float, aspect: Float, near: Float, far: Float, out:FloatArray=FloatArray(16)): FloatArray {
        val f = 1f / tan(fovYRad / 2)
        val m = out; m.fill(0f)
        m[0] = f / aspect; m[5] = f; m[10] = (far + near) / (near - far); m[11] = -1f; m[14] = 2 * far * near / (near - far)
        return m
    }

    /** the near plane of [p] laid along a plane of the world (nx, ny, nz, d: what is drawn has n·x + d > 0; the eye is on the other side), seen through [view]:
     *  whatever lies this side of a window's pane is cut off, the picture itself stays the same (Lengyel's oblique clipping) */
    fun oblique(p: FloatArray, view: FloatArray, n: FloatArray) {
        // the plane in the camera's frame: turned with it, and as far off as the eye is
        val a = view[0] * n[0] + view[4] * n[1] + view[8] * n[2]; val b = view[1] * n[0] + view[5] * n[1] + view[9] * n[2]; val c = view[2] * n[0] + view[6] * n[1] + view[10] * n[2]
        val d = n[3] - (a * view[12] + b * view[13] + c * view[14]); if (d >= -0.02f) return
        val qx = ((if (a > 0f) 1f else if (a < 0f) -1f else 0f) + p[8]) / p[0]; val qy = ((if (b > 0f) 1f else if (b < 0f) -1f else 0f) + p[9]) / p[5]; val qw = (1f + p[10]) / p[14]; val k = a * qx + b * qy - c + d * qw; if (kotlin.math.abs(k) < 1e-6f) return
        val s = 2f / k; p[2] = a * s; p[6] = b * s; p[10] = c * s + 1f; p[14] = d * s
    }

    fun lookAt(ex: Float, ey: Float, ez: Float, cx: Float, cy: Float, cz: Float, ux: Float, uy: Float, uz: Float, out:FloatArray=FloatArray(16)): FloatArray {
        var fx = cx - ex; var fy = cy - ey; var fz = cz - ez
        val fl = sqrt(fx * fx + fy * fy + fz * fz); fx /= fl; fy /= fl; fz /= fl
        var sx = fy * uz - fz * uy; var sy = fz * ux - fx * uz; var sz = fx * uy - fy * ux
        val sl = sqrt(sx * sx + sy * sy + sz * sz); sx /= sl; sy /= sl; sz /= sl
        val vx = sy * fz - sz * fy; val vy = sz * fx - sx * fz; val vz = sx * fy - sy * fx
        val m = out; m[3]=0f; m[7]=0f; m[11]=0f; m[15]=1f
        m[0] = sx; m[4] = sy; m[8] = sz
        m[1] = vx; m[5] = vy; m[9] = vz
        m[2] = -fx; m[6] = -fy; m[10] = -fz
        m[12] = -(sx * ex + sy * ey + sz * ez); m[13] = -(vx * ex + vy * ey + vz * ez); m[14] = fx * ex + fy * ey + fz * ez
        return m
    }

    fun ortho(l: Float, r: Float, b: Float, t: Float, n: Float, f: Float): FloatArray {
        val m = identity()
        m[0] = 2 / (r - l); m[5] = 2 / (t - b); m[10] = -2 / (f - n)
        m[12] = -(r + l) / (r - l); m[13] = -(t + b) / (t - b); m[14] = -(f + n) / (f - n)
        return m
    }

    fun translation(x: Float, y: Float, z: Float) = identity().also { it[12] = x; it[13] = y; it[14] = z }

    fun rotZ(a: Float) = identity().also { val c = cos(a); val s = sin(a); it[0] = c; it[1] = s; it[4] = -s; it[5] = c }
    fun rotY(a: Float) = identity().also { val c = cos(a); val s = sin(a); it[0] = c; it[2] = -s; it[8] = s; it[10] = c }
    /** rotation by a about the (unit) axis x, y, z */
    fun rotAxis(x: Float, y: Float, z: Float, a: Float) = identity().also {
        val c = cos(a); val s = sin(a); val t = 1f - c
        it[0] = t * x * x + c; it[1] = t * x * y + s * z; it[2] = t * x * z - s * y
        it[4] = t * x * y - s * z; it[5] = t * y * y + c; it[6] = t * y * z + s * x
        it[8] = t * x * z + s * y; it[9] = t * y * z - s * x; it[10] = t * z * z + c
    }
    fun rotX(a: Float) = identity().also { val c = cos(a); val s = sin(a); it[5] = c; it[6] = s; it[9] = -s; it[10] = c }

    /** General 4x4 inverse. */
    fun invert(m: FloatArray): FloatArray {
        val inv = FloatArray(16)
        inv[0] = m[5] * m[10] * m[15] - m[5] * m[11] * m[14] - m[9] * m[6] * m[15] + m[9] * m[7] * m[14] + m[13] * m[6] * m[11] - m[13] * m[7] * m[10]
        inv[4] = -m[4] * m[10] * m[15] + m[4] * m[11] * m[14] + m[8] * m[6] * m[15] - m[8] * m[7] * m[14] - m[12] * m[6] * m[11] + m[12] * m[7] * m[10]
        inv[8] = m[4] * m[9] * m[15] - m[4] * m[11] * m[13] - m[8] * m[5] * m[15] + m[8] * m[7] * m[13] + m[12] * m[5] * m[11] - m[12] * m[7] * m[9]
        inv[12] = -m[4] * m[9] * m[14] + m[4] * m[10] * m[13] + m[8] * m[5] * m[14] - m[8] * m[6] * m[13] - m[12] * m[5] * m[10] + m[12] * m[6] * m[9]
        inv[1] = -m[1] * m[10] * m[15] + m[1] * m[11] * m[14] + m[9] * m[2] * m[15] - m[9] * m[3] * m[14] - m[13] * m[2] * m[11] + m[13] * m[3] * m[10]
        inv[5] = m[0] * m[10] * m[15] - m[0] * m[11] * m[14] - m[8] * m[2] * m[15] + m[8] * m[3] * m[14] + m[12] * m[2] * m[11] - m[12] * m[3] * m[10]
        inv[9] = -m[0] * m[9] * m[15] + m[0] * m[11] * m[13] + m[8] * m[1] * m[15] - m[8] * m[3] * m[13] - m[12] * m[1] * m[11] + m[12] * m[3] * m[9]
        inv[13] = m[0] * m[9] * m[14] - m[0] * m[10] * m[13] - m[8] * m[1] * m[14] + m[8] * m[2] * m[13] + m[12] * m[1] * m[10] - m[12] * m[2] * m[9]
        inv[2] = m[1] * m[6] * m[15] - m[1] * m[7] * m[14] - m[5] * m[2] * m[15] + m[5] * m[3] * m[14] + m[13] * m[2] * m[7] - m[13] * m[3] * m[6]
        inv[6] = -m[0] * m[6] * m[15] + m[0] * m[7] * m[14] + m[4] * m[2] * m[15] - m[4] * m[3] * m[14] - m[12] * m[2] * m[7] + m[12] * m[3] * m[6]
        inv[10] = m[0] * m[5] * m[15] - m[0] * m[7] * m[13] - m[4] * m[1] * m[15] + m[4] * m[3] * m[13] + m[12] * m[1] * m[7] - m[12] * m[3] * m[5]
        inv[14] = -m[0] * m[5] * m[14] + m[0] * m[6] * m[13] + m[4] * m[1] * m[14] - m[4] * m[2] * m[13] - m[12] * m[1] * m[6] + m[12] * m[2] * m[5]
        inv[3] = -m[1] * m[6] * m[11] + m[1] * m[7] * m[10] + m[5] * m[2] * m[11] - m[5] * m[3] * m[10] - m[9] * m[2] * m[7] + m[9] * m[3] * m[6]
        inv[7] = m[0] * m[6] * m[11] - m[0] * m[7] * m[10] - m[4] * m[2] * m[11] + m[4] * m[3] * m[10] + m[8] * m[2] * m[7] - m[8] * m[3] * m[6]
        inv[11] = -m[0] * m[5] * m[11] + m[0] * m[7] * m[9] + m[4] * m[1] * m[11] - m[4] * m[3] * m[9] - m[8] * m[1] * m[7] + m[8] * m[3] * m[5]
        inv[15] = m[0] * m[5] * m[10] - m[0] * m[6] * m[9] - m[4] * m[1] * m[10] + m[4] * m[2] * m[9] + m[8] * m[1] * m[6] - m[8] * m[2] * m[5]
        var det = m[0] * inv[0] + m[1] * inv[4] + m[2] * inv[8] + m[3] * inv[12]
        if (abs(det) < 1e-12f) return identity()
        det = 1f / det
        for (i in 0 until 16) inv[i] *= det
        return inv
    }
}
