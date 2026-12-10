// The water-taxi job: people (core/NpcCatalog) waiting on the fondamenta for a taxi, where they want to go, and what
// they pay. Pure logic, no drawing: the game asks `waiting` for the markers and feeds the taxi's state to `update`.
//
//  1. Who and where. Every few seconds, while fewer than MAX_WAITING are about, someone appears at the edge of a quay
//     90-380 m from the taxi, on water wide enough to come alongside (a sample of the water around, then a short walk
//     to the nearest quay edge). Who it is depends on the hour (a fisherman at dawn, a waiter at night).
//  2. Where to. The person's role says how far and to what kind of place (core/Destinations: monuments, stations,
//     islands, ACTV stops); a place at about that distance is drawn, the usual kinds likelier.
//  3. Waiting. Each has their patience (role x person): past it they give up and walk away.
//  4. Pick-up. Come alongside: within 9 m of them, under 2.5 m/s, for 1.5 s.
//  5. The ride. Mood starts at 0.8 and changes on the way: every knock costs (the harder the more), crawling when
//     there is no reason costs a little, a brisk steady pace earns a little, wild turns at speed cost.
//  6. Drop-off. Within 14 m of the place, under 3 m/s, for 1 s. Fare = 8 EUR + 4.5 EUR a km of the straight line,
//     x the role's generosity; on time (under 1.3x the time a taxi needs at 9 m/s on a route 1.35x the straight line)
//     +15 %; tip = fare x 0.45 x (mood - 0.35) x the person's generosity, never negative; stars from the mood.
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

class TaxiPassengers(private val world: WorldMap, private val places: List<Destinations.Place>, seed: Long = 7L) {
    class Passenger(val type: NpcCatalog.Type, val x: Float, val y: Float, val pickX: Float, val pickY: Float, val dest: Destinations.Place) {
        var waited = 0f
        var mood = 0.8f
        var ride = 0f
        var hold = 0f
        val distance get() = hypot(dest.x - pickX, dest.y - pickY)
        val patience get() = type.role.patience * type.patienceMul
    }

    sealed class Event {
        class Appeared(val p: Passenger) : Event()
        class GaveUp(val p: Passenger) : Event()
        class Boarded(val p: Passenger, val line: String) : Event()
        class Grumble(val p: Passenger, val line: String) : Event()
        class Arrived(val p: Passenger, val fare: Float, val tip: Float, val stars: Int, val line: String) : Event()
    }

    companion object {
        const val MAX_WAITING = 3
        const val PICK_R = 9f; const val PICK_V = 2.5f
        const val DROP_R = 14f; const val DROP_V = 3f
        const val TAXI_V = 9f
    }

    val waiting = ArrayList<Passenger>()
    var onboard: Passenger? = null; private set
    var earned = 0f; private set
    private val rnd = Random(seed)
    private var spawnT = 0f
    private var grumbleT = 0f

    /** taxi at (x, y) with forward speed v (m/s) and yaw rate (rad/s); impact: the knock this frame (m/s, 0 none) */
    fun update(dt: Float, x: Float, y: Float, v: Float, yawRate: Float, impact: Float, hour: Int): List<Event> {
        val ev = ArrayList<Event>()
        // 3. patience
        val it = waiting.iterator()
        while (it.hasNext()) {
            val p = it.next(); p.waited += dt
            if (p.waited > p.patience || hypot(p.x - x, p.y - y) > 900f) { it.remove(); ev.add(Event.GaveUp(p)) }
        }
        // 1. someone new
        spawnT -= dt
        if (spawnT <= 0f && waiting.size < MAX_WAITING && onboard == null) {
            spawnT = 4f + rnd.nextFloat() * 6f
            spawn(x, y, hour)?.let { waiting.add(it); ev.add(Event.Appeared(it)) }
        }
        val sp = abs(v)
        val on = onboard
        if (on == null) {
            // 4. pick-up
            for (p in waiting) {
                if (hypot(p.pickX - x, p.pickY - y) < PICK_R && sp < PICK_V) p.hold += dt else p.hold = 0f
                if (p.hold > 1.5f) {
                    waiting.remove(p); onboard = p; p.ride = 0f
                    ev.add(Event.Boarded(p, p.type.role.greet[rnd.nextInt(p.type.role.greet.size)]))
                    break
                }
            }
        } else {
            // 5. the ride
            on.ride += dt
            if (impact > 0.5f) on.mood -= 0.04f + impact * 0.025f
            val near = hypot(on.dest.x - x, on.dest.y - y)
            if (sp < 2f && near > 60f && on.ride > 10f) on.mood -= 0.008f * dt
            if (sp in 6f..20f) on.mood += 0.004f * dt
            if (abs(yawRate) > 0.9f && sp > 10f) on.mood -= 0.04f * dt
            on.mood = on.mood.coerceIn(0f, 1f)
            grumbleT -= dt
            if (on.mood < 0.45f && grumbleT <= 0f) { grumbleT = 20f; ev.add(Event.Grumble(on, on.type.role.grumble[rnd.nextInt(on.type.role.grumble.size)])) }
            // 6. drop-off
            if (near < DROP_R && sp < DROP_V) on.hold += dt else on.hold = 0f
            if (on.hold > 1f) {
                val (fare, tip, stars) = pay(on)
                earned += fare + tip
                onboard = null
                ev.add(Event.Arrived(on, fare, tip, stars, on.type.role.thanks[rnd.nextInt(on.type.role.thanks.size)]))
            }
        }
        return ev
    }

    /** fare, tip and stars for a finished ride (see the header) */
    fun pay(p: Passenger): Triple<Float, Float, Int> {
        val km = p.distance / 1000f
        var fare = (8f + 4.5f * km) * (0.8f + 0.2f * p.type.role.tip)
        val ideal = p.distance * 1.35f / TAXI_V
        if (p.ride <= ideal * 1.3f) fare *= 1.15f
        val tip = max(0f, fare * 0.45f * (p.mood - 0.35f) * p.type.role.tip * p.type.tipMul)
        val stars = (1 + (p.mood * 4.99f).toInt()).coerceIn(1, 5)
        return Triple((fare * 100).roundToInt() / 100f, (tip * 100).roundToInt() / 100f, stars)
    }

    /** 1 + 2: someone on a quay edge near (x, y), and where they want to go */
    fun spawn(x: Float, y: Float, hour: Int): Passenger? {
        for (tries in 0 until 40) {
            val a = rnd.nextFloat() * 2f * PI.toFloat(); val d = 90f + rnd.nextFloat() * 290f
            val wx = x + cos(a) * d; val wy = y + sin(a) * d
            if (world.solid(wx, wy) > 0.1f) continue
            // walk from the water to the nearest quay edge (8 directions, up to 16 m)
            var best = Float.MAX_VALUE; var qx = 0f; var qy = 0f; var bdx = 0f; var bdy = 0f
            for (k in 0 until 8) {
                val ux = cos(k * PI.toFloat() / 4f); val uy = sin(k * PI.toFloat() / 4f)
                var s = 1f
                while (s < 16f) { if (world.solid(wx + ux * s, wy + uy * s) > 0.6f) break; s += 0.5f }
                if (s < 16f && s < best) { best = s; qx = wx + ux * s; qy = wy + uy * s; bdx = ux; bdy = uy }
            }
            if (best == Float.MAX_VALUE) continue
            // the taxi needs room to come alongside: open water out from the quay
            var room = 0f
            while (room < 12f && world.solid(qx - bdx * (room + 1f), qy - bdy * (room + 1f)) < 0.3f) room += 1f
            if (room < 8f) continue
            if (waiting.any { hypot(it.x - qx, it.y - qy) < 40f }) continue
            val type = NpcCatalog.pick(hour, rnd)
            val ro = type.role
            val dest = Destinations.choose(places, qx, qy, max(150f, ro.rideMin), ro.rideMax, ro.dest, rnd) ?: continue
            return Passenger(type, qx + bdx * 0.6f, qy + bdy * 0.6f, qx - bdx * 3f, qy - bdy * 3f, dest)
        }
        return null
    }
}
