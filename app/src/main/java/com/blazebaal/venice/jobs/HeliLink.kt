// The police helicopter shared by the whole room: one at a time, the same for everybody, flown by whoever has taken the stick (Role.PILOT,
// the control room's), else by the phone that runs the robbery it is over, by itself. For the control room (Claude B):
//   HeliLink.take(x, y) { ok -> }   asks for the stick; the machine comes up near (x, y) if none is in the air.  HeliLink.leave()
//   HeliLink.stick.fwd/side/up/turn -1..1, .lamp on or off, .aimX/.aimY the point on the water the light looks at
//   HeliLink.view()                 its camera: x, y, z, look x, y, z, null when none is in the air; HeliOps.overIt: the light has them
package com.blazebaal.venice.jobs

import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.net.*
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import kotlin.math.*

object HeliLink {
    val stick = Heli.Hands()
    @Volatile var mine = false; private set
    /** somebody else flies it: jobs/HeliOps leaves it alone */ @Volatile var remote = false; private set
    /** I fly the one I have and tell it: of two who do, the one with the lower number goes on. (Both used to give way to each other, and neither flew) */ private var flying = false
    private var ears = false; private var heard: FloatArray? = null; private var heardT = 9f; private var fresh = false; private var sendT = 0f; private const val SEAT = "heli/seat"
    fun take(x: Float, y: Float, done: (Boolean) -> Unit) { stick.aimX = x; stick.aimY = y; Wire.post.claim(SEAT, ttl = 3) { ok -> mine = ok; if (ok) { Wire.role = Role.PILOT; HeliOps.scramble(x, y) }; done(ok) } }
    fun leave() { if (!mine) return; mine = false; Wire.post.drop(SEAT); HeliOps.heli?.hands = null; HeliOps.heli?.leave(); if (Wire.role == Role.PILOT) Wire.role = Role.NONE }
    /** seen from its belly, along the light */
    fun view(): FloatArray? { val h = HeliOps.heli ?: return null; val p = h.lampAt; val d = h.lampDir; return floatArrayOf(p[0] + d[0] * 0.3f, p[1] + d[1] * 0.3f, p[2] + d[2] * 0.3f - 0.25f, p[0] + d[0] * 50f, p[1] + d[1] * 50f, p[2] + d[2] * 50f) }
    /** once a frame, everywhere; [boss]: this phone runs the robbery it is over */
    fun tick(dt: Float, boss: Boolean) {
        if (!ears) { ears = true; Wire.post.on("heli/s") { m -> if (m.isCast && !mine && (!flying || m.who == Wire.post.get(SEAT)?.owner || Integer.compareUnsigned(m.who, Wire.me) < 0)) try { DataInputStream(ByteArrayInputStream(m.data)).run { heard = FloatArray(Heli.STATE) { readFloat() }; heardT = 0f; fresh = true } } catch (e: Exception) { } } }
        heardT += dt; if (mine && !Wire.post.owns(SEAT) && Wire.post.ready) { mine = false; HeliOps.heli?.hands = null }
        val s = heard; if (s != null && heardT < 1.6f && !mine) { remote = true; flying = false; val h = HeliOps.remote(s) ?: return; h.follow(dt, s, fresh); fresh = false; return }
        if (remote) { remote = false; heard = null; HeliOps.stop() }
        flying = false; val h = HeliOps.heli; if (h != null && (mine || boss && Wire.post.get(SEAT) == null)) { flying = true; if (mine) h.hands = stick; sendT -= dt; if (sendT <= 0f) { sendT = 0.1f; val o = h.state(); Wire.post.cast("heli/s", Post.build { for (v in o) writeFloat(v) }) } }
    }
}
