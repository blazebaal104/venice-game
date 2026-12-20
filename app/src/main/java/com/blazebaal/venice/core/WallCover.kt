package com.blazebaal.venice.core

import java.nio.FloatBuffer
import kotlin.math.*

/** Only complete opaque rectangular facade pairs. Never bridge a gap between walls. */
class WallCover {
    companion object {
        fun extract(src: FloatBuffer, stride: Int): FloatArray {
            var out = FloatArray(96)
            var size = 0
            var i = 0
            while (i + 6*stride <= src.limit()) {
                val ax = src[i]; val ay = src[i+1]; val base = src[i+2]
                val bx = src[i+stride]; val by = src[i+stride+1]; val top = src[i+2*stride+2]
                fun point(j: Int, x: Float, y: Float, z: Float): Boolean {
                    val p = i + stride*j
                    return src[p]==x && src[p+1]==y && src[p+2]==z
                }
                if (top-base < 4f || src[i+stride+2] != base || !point(2,bx,by,top) ||
                    !point(3,ax,ay,base) || !point(4,bx,by,top) || !point(5,ax,ay,top)) {
                    i += 3*stride
                    continue
                }
                i += 6*stride
                val dx = bx-ax; val dy = by-ay
                val p = size-6
                if (p>=0 && out[p+2]==ax && out[p+3]==ay && out[p+4]==base && out[p+5]==top) {
                    val u = ax-out[p]; val v = ay-out[p+1]
                    if (u*dx+v*dy>0 && abs(u*dy-v*dx)<0.001f) {
                        out[p+2]=bx; out[p+3]=by
                        continue
                    }
                }
                if (size == out.size) out = out.copyOf(size*2)
                out[size++] = ax; out[size++] = ay; out[size++] = bx
                out[size++] = by; out[size++] = base; out[size++] = top
            }
            var n = 0
            for (p in 0 until size step 6) {
                val dx = out[p+2]-out[p]; val dy = out[p+3]-out[p+1]
                if (dx*dx + dy*dy >= 64f) for (j in 0..5) out[n++] = out[p+j]
            }
            return out.copyOf(n)
        }
    }

    private val walls = FloatArray(6*6)
    private var count = 0
    private var cx = 0f; private var cy = 0f; private var cz = 0f
    fun reset(x: Float,y: Float,z: Float) { count = 0; cx = x; cy = y; cz = z }
    fun add(segments: FloatArray, ox: Float, oy: Float) {
        for (i in segments.indices step 6) {
            if (count == walls.size) return
            val ax = segments[i]+ox-cx; val ay = segments[i+1]+oy-cy
            val bx = segments[i+2]+ox-cx; val by = segments[i+3]+oy-cy
            if (max(abs(ax+bx),abs(ay+by)) > 76f) continue
            val cross = ax*by-ay*bx
            val len = sqrt((ax-bx)*(ax-bx)+(ay-by)*(ay-by))
            if (abs(cross)<2f*len || abs(cross)<0.35f*sqrt((ax*ax+ay*ay)*(bx*bx+by*by))) continue
            walls[count++] = ax; walls[count++] = ay
            walls[count++] = bx-ax; walls[count++] = by-ay
            walls[count++] = segments[i+4]-cz+0.15f; walls[count++] = segments[i+5]-cz-0.15f
        }
    }

    // The volume hidden by one rectangle is convex. Require all eight AABB corners
    // behind the SAME rectangle with a margin on every edge, including the roof.
    fun hides(x0: Float,y0: Float,z0: Float,x1: Float,y1: Float,z1: Float): Boolean {
        wall@ for (i in 0 until count step 6) {
            val ax = walls[i]; val ay = walls[i+1]; val dx = walls[i+2]; val dy = walls[i+3]
            val cross = ax*dy-ay*dx
            for (corner in 0..3) {
                val x = (if (corner<2) x0 else x1)-cx
                val y = (if (corner%2==0) y0 else y1)-cy
                val den = x*dy-y*dx
                if (abs(den)<0.001f) continue@wall
                val t = cross/den
                if (t <= 0f || t >= 0.98f) continue@wall
                val u = (ax*y-ay*x)/den
                if (u <= 0.025f || u >= 0.975f || t*(z0-cz)<=walls[i+4] || t*(z1-cz)>=walls[i+5]) continue@wall
            }
            return true
        }
        return false
    }
}
