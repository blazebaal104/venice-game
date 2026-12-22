// A person on their feet: poses an [Act] (core/Act) on a MetaHuman or Rocketbox character with IK legs and arms and
// fingers that close on what they hold, and draws it like the driver.
package com.blazebaal.venice.render

import android.content.Context
import com.blazebaal.venice.core.Act

class Actor(private val ctx: Context) {
    /** loaded and posed at least once */
    val ready get() = false
    /** where the hands ended up (the palm's hold), in update's frame: hang props from here */
    val handL = FloatArray(3); val handR = FloatArray(3)
    /** the eyes, world */
    val eye = floatArrayOf(Float.NaN, 0f, 0f)
    /** the character's code (core/Look), loaded on a worker */
    fun want(code: String) {}
    /** [frame]: column-major matrix of the frame the act is in (a boat's playerModel, or identity) */
    fun update(frame: FloatArray, act: Act, dt: Float) {}
    fun draw(vp: FloatArray, noHead: Boolean, sunDir: FloatArray, sunCol: FloatArray, skyAmb: FloatArray, cam: FloatArray, k: Float) {}
    fun release() {}
    fun shutdown() {}
    fun dropContext() {}
}
