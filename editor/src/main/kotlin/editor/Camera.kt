package editor

import com.blazebaal.venice.core.Mat4
import kotlin.math.*

/** A free drone camera: position, heading (yaw, radians from +X towards +Y) and pitch (radians, up positive). */
class Camera(var x: Float = -330f, var y: Float = 380f, var z: Float = 60f, var yaw: Float = 0.7f, var pitch: Float = -0.45f) {
    var fov = 60f
    fun forward() = floatArrayOf(cos(pitch) * cos(yaw), cos(pitch) * sin(yaw), sin(pitch))
    fun view(): FloatArray { val f = forward(); return Mat4.lookAt(x, y, z, x + f[0], y + f[1], z + f[2], 0f, 0f, 1f) }
    /** a smooth flight towards a pose (Claude's moves, "go to") */
    var flyTo: FloatArray? = null
    fun stepFlight(dt: Float) {
        val t = flyTo ?: return
        val k = 1f - exp(-dt * 3.5f)
        x += (t[0] - x) * k; y += (t[1] - y) * k; z += (t[2] - z) * k
        var dyaw = t[3] - yaw; while (dyaw > PI) dyaw -= (2 * PI).toFloat(); while (dyaw < -PI) dyaw += (2 * PI).toFloat()
        yaw += dyaw * k; pitch += (t[4] - pitch) * k
        if (abs(t[0] - x) + abs(t[1] - y) + abs(t[2] - z) < 0.05f && abs(dyaw) < 0.002f) flyTo = null
    }
    /** a pose from which the point (px, py, pz) is seen from `dist` metres, from the current side, a little above */
    fun poseLookingAt(px: Float, py: Float, pz: Float, dist: Float, elev: Float = 0.45f): FloatArray {
        var dx = x - px; var dy = y - py
        val l = hypot(dx, dy); if (l < 1f) { dx = -cos(yaw); dy = -sin(yaw) } else { dx /= l; dy /= l }
        val cx = px + dx * dist * cos(elev); val cy = py + dy * dist * cos(elev); val cz = pz + dist * sin(elev)
        return floatArrayOf(cx, cy, cz, atan2(py - cy, px - cx), atan2(pz - cz, hypot(px - cx, py - cy)))
    }
}
