// The boats moored at the fuel stations, drawn: near ones in full, the far ones lighter, nothing kept once you have gone (core/FuelBoats).
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.ui.Settings

class FuelBoatScene(ctx: Context) {
    private val props = PropSet(ctx, "fuel/boats", "moored.webp", arrayOf("topetta", "console", "rib")); private var all: List<FuelBoats.Placed>? = null; private var near = false; private var loaded = false
    /** the atlas unit has been used: put the caller's own back */
    var drew = false; private set
    fun update(x: Float, y: Float, t: Float, amp: Float) {
        val l = all ?: FuelBoats.place(Fuel.stations).also { if (it.isNotEmpty()) all = it }; val d = l.minOfOrNull { hypot(it.x - x, it.y - y) } ?: 9e9f; near = d < FAR
        if (near) { props.load(!Settings.simple); loaded = true; for (b in l) if (hypot(b.x - x, b.y - y) < FAR) FuelBoats.rock(b, t, amp) } else if (loaded && d > FAR + 160f) { props.release(); loaded = false }
    }
    fun draw(p: Program, reflection: Boolean, x: Float, y: Float, visible: (Float, Float, Float) -> Boolean) {
        drew = false; if (!near || !props.ready) return
        for (b in all ?: return) {
            val d = hypot(b.x - x, b.y - y); if (d > (if (reflection) 70f else FAR) || !visible(b.x, b.y, 4.5f)) continue
            if (!drew) { props.bind(p); glUniform4f(p.loc("uTilt"), 0f, 0f, 0f, 0f); p.f("uPaintOn", 0f); glUniform1f(p.loc("uDither"), 0f); drew = true }
            props.draw(p, b.m, b.g.model, if (reflection) 2 else if (d < 22f && !Settings.simple) 0 else if (d < 75f) 1 else 2)
        }
    }
    fun release() { props.release(); loaded = false }
    fun lost() { props.lost(); loaded = false }
    private companion object { const val FAR = 420f }
}
