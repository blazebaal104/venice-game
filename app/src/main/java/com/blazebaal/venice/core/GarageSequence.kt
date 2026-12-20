package com.blazebaal.venice.core

import kotlin.math.*

/** Presentation-independent boat capture, guided wet berth and sling hoist. Angles are radians, metres, and seconds. */
class GarageSequence {
    data class Site(
        val id: String, val doorX: Float, val doorY: Float, val insideHeading: Float,
        val halfOpening: Float = 3.2f, val berthDepth: Float = 11f, val liftHeight: Float = 2.2f,
    ) {
        init {
            require(doorX.isFinite() && doorY.isFinite() && insideHeading.isFinite())
            require(halfOpening.isFinite() && halfOpening > 0.6f)
            require(berthDepth.isFinite() && berthDepth > 1f)
            require(liftHeight.isFinite() && liftHeight > 0f)
        }

        /** Door-front plane: positive longitudinal coordinates point into the building. */
        fun depth(x: Float, y: Float) = (x - doorX) * cos(insideHeading) + (y - doorY) * sin(insideHeading)
        fun lateral(x: Float, y: Float) = -(x - doorX) * sin(insideHeading) + (y - doorY) * cos(insideHeading)

        fun at(depth: Float, lateral: Float, heading: Float, speed: Float, size: BoatPose): BoatPose =
            BoatPose(doorX + depth * cos(insideHeading) - lateral * sin(insideHeading),
                doorY + depth * sin(insideHeading) + lateral * cos(insideHeading), heading, speed,
                size.halfLength, size.halfBeam)
    }

    /** x/y are the hull centre, not the bow, and speed is signed along heading. */
    data class BoatPose(val x: Float, val y: Float, val heading: Float, val speed: Float,
                        val halfLength: Float, val halfBeam: Float)

    enum class Phase { IDLE, OPENING, READY, CLOSING, GUIDING, SEALING, RIGGING, LIFTING, MENU,
        LOWERING, EXIT_OPENING, EXITING }

    data class Frame(
        val phase: Phase, val site: Site?, val shutter: Float, val pose: BoatPose?, val lift: Float,
        val insideLighting: Float, val sling: Float, val captured: Boolean, val released: Boolean,
    ) {
        val liftMeters: Float get() = lift * (site?.liftHeight ?: 0f)
        val menuVisible: Boolean get() = phase == Phase.MENU
        val ownsBoat: Boolean get() = pose != null
    }

    private var phase = Phase.IDLE
    private var site: Site? = null
    private var shutter = 0f
    private var pose: BoatPose? = null
    private var previous: BoatPose? = null
    private var separationRequired: String? = null
    private var age = 0f
    private var lift = 0f
    private var interior = 0f
    private var sling = 0f
    private var startDepth = 0f
    private var startSide = 0f
    private var startTurn = 0f

    fun reset() {
        phase = Phase.IDLE
        site = null
        shutter = 0f
        pose = null
        previous = null
        separationRequired = null
        age = 0f
        lift = 0f
        interior = 0f
        sling = 0f
    }

    private fun smooth(t0: Float): Float {
        val t = t0.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun angle(a: Float) = atan2(sin(a), cos(a))

    private fun transition(next: Phase) {
        phase = next
        age = 0f
    }

    private fun depthRadius(s: Site, b: BoatPose): Float {
        val turn = angle(b.heading - s.insideHeading)
        return abs(cos(turn)) * b.halfLength + abs(sin(turn)) * b.halfBeam
    }

    private fun sideRadius(s: Site, b: BoatPose): Float {
        val turn = angle(b.heading - s.insideHeading)
        return abs(sin(turn)) * b.halfLength + abs(cos(turn)) * b.halfBeam
    }

    private fun fits(s: Site, b: BoatPose) =
        abs(s.lateral(b.x, b.y)) + sideRadius(s, b) <= s.halfOpening - 0.15f

    private fun aligned(s: Site, b: BoatPose) = abs(angle(b.heading - s.insideHeading)) <= 0.36f

    private fun nearby(s: Site, b: BoatPose): Boolean {
        val depth = s.depth(b.x, b.y)
        return depth <= 0f && depth + depthRadius(s, b) >= -APPROACH_METRES &&
            aligned(s, b) && fits(s, b) && s.berthDepth >= b.halfLength + 1.5f
    }

    private fun overlapsSill(s: Site, b: BoatPose): Boolean {
        val depth = s.depth(b.x, b.y)
        return abs(depth) <= depthRadius(s, b) + 0.15f &&
            abs(s.lateral(b.x, b.y)) <= s.halfOpening + sideRadius(s, b)
    }

    private fun valid(b: BoatPose) = b.x.isFinite() && b.y.isFinite() && b.heading.isFinite() &&
        b.speed.isFinite() && b.halfLength.isFinite() && b.halfBeam.isFinite() &&
        b.halfLength > 0f && b.halfBeam > 0f

    private fun frame(captured: Boolean = false, released: Boolean = false) =
        Frame(phase, site, shutter, pose, lift, interior, sling, captured, released)

    /** Call on the simulation thread. [candidate] is the nearest authored doorway.
     * [Frame.pose] is authoritative whenever non-null; on [Frame.released] apply that last pose
     * before returning the same boat to manual physics next tick. Shutter collision is a world concern.
     */
    fun advance(dt: Float, candidate: Site?, boat: BoatPose, requestExit: Boolean = false): Frame {
        if (!dt.isFinite() || dt <= 0f || !valid(boat)) return frame()
        val step = min(dt, 0.10f)
        age += step
        var captured = false
        var released = false
        if (phase == Phase.IDLE || phase == Phase.OPENING || phase == Phase.READY || phase == Phase.CLOSING) {
            // The final returned frame still applies the exact position at the auto/manual handover.
            pose = null
            var s = site
            val blocked = separationRequired
            if (blocked != null && (candidate?.id != blocked || !nearby(candidate, boat))) separationRequired = null
            if (s == null && candidate != null && candidate.id != separationRequired && nearby(candidate, boat)) {
                s = candidate
                site = s
                previous = null
                transition(Phase.OPENING)
            }
            if (s != null) {
                val keepOpen = s.id != separationRequired &&
                    (nearby(s, boat) || (shutter > 0f && overlapsSill(s, boat)))
                if (keepOpen) {
                    shutter = min(1f, shutter + step / OPEN_SECONDS)
                    val next = if (shutter == 1f) Phase.READY else Phase.OPENING
                    if (next != phase) transition(next)
                } else {
                    if (phase != Phase.CLOSING) transition(Phase.CLOSING)
                    shutter = max(0f, shutter - step / CLOSE_SECONDS)
                    if (shutter == 0f) {
                        site = null
                        previous = null
                        transition(Phase.IDLE)
                        return frame()
                    }
                }
                val prev = previous
                previous = boat
                if (phase == Phase.READY && prev != null) {
                    val depth = s.depth(boat.x, boat.y)
                    val prevDepth = s.depth(prev.x, prev.y)
                    val travelled = hypot(boat.x - prev.x, boat.y - prev.y)
                    // Central plane crossing for a symmetric hull. Require inward motion from the canal,
                    // not a spawn already inside, backing out, or teleport across the opening.
                    val plausible = travelled <= 0.18f + max(0f, max(boat.speed, prev.speed)) * step * 1.5f
                    if (prevDepth <= 0f && depth > 0f && boat.speed > 0.02f && plausible &&
                        aligned(s, boat) && fits(s, boat) && s.berthDepth >= boat.halfLength + 1.5f &&
                        depth < s.berthDepth - boat.halfLength) {
                        startDepth = depth
                        startSide = s.lateral(boat.x, boat.y)
                        startTurn = angle(boat.heading - s.insideHeading)
                        pose = boat
                        captured = true
                        transition(Phase.GUIDING)
                    }
                }
            }
            return frame(captured)
        }

        val s = site ?: return frame()
        val p = pose ?: return frame()
        val depth = s.depth(p.x, p.y)
        when (phase) {
            Phase.GUIDING -> {
                val left = (s.berthDepth - depth).coerceAtLeast(0f)
                val target = min(GUIDE_SPEED, sqrt(2f * BRAKE * left))
                val speed = if (p.speed > target) max(target, p.speed - BRAKE * step)
                    else min(target, p.speed + ACCELERATION * step)
                val nextDepth = min(s.berthDepth, depth + speed * step)
                // Begin at the captured heading/offset; align onto the authored centreline before the berth.
                val mergeLength = min(6f, (s.berthDepth - startDepth) * 0.8f)
                val blend = smooth((nextDepth - startDepth) / mergeLength)
                val heading = p.heading + angle(s.insideHeading + startTurn * (1f - blend) - p.heading)
                pose = s.at(nextDepth, startSide * (1f - blend), heading,
                    if (nextDepth >= s.berthDepth) 0f else speed, p)
                // Light transitions once the stern is genuinely clear, leaving the water at sea level.
                interior = 0.75f * smooth((nextDepth - p.halfLength) / max(1f, s.berthDepth - p.halfLength))
                if (nextDepth >= s.berthDepth) transition(Phase.SEALING)
            }
            Phase.SEALING -> {
                shutter = max(0f, shutter - step / CLOSE_SECONDS)
                interior = 0.75f + 0.25f * (1f - shutter)
                if (shutter == 0f) transition(Phase.RIGGING)
            }
            Phase.RIGGING -> {
                // Both slings drop into receiving pockets before the boat starts lifting.
                sling = smooth(age / RIG_SECONDS)
                if (sling == 1f) transition(Phase.LIFTING)
            }
            Phase.LIFTING -> {
                lift = smooth(age / LIFT_SECONDS)
                if (lift == 1f) transition(Phase.MENU)
            }
            Phase.MENU -> if (requestExit) transition(Phase.LOWERING)
            Phase.LOWERING -> {
                lift = 1f - smooth(age / LIFT_SECONDS)
                sling = 1f - smooth((age - LIFT_SECONDS) / RIG_SECONDS)
                if (sling == 0f) transition(Phase.EXIT_OPENING)
            }
            Phase.EXIT_OPENING -> {
                shutter = min(1f, shutter + step / OPEN_SECONDS)
                interior = 1f - 0.25f * shutter
                if (shutter == 1f) transition(Phase.EXITING)
            }
            Phase.EXITING -> {
                val targetDepth = -p.halfLength - 2f
                val left = (depth - targetDepth).coerceAtLeast(0f)
                val target = min(GUIDE_SPEED, sqrt(2f * BRAKE * left))
                val speed = min(target, -p.speed + ACCELERATION * step)
                val nextDepth = max(targetDepth, depth - speed * step)
                val done = left <= 0.015f || nextDepth <= targetDepth
                pose = s.at(if (done) targetDepth else nextDepth, 0f, p.heading, if (done) 0f else -speed, p)
                interior = 0.75f * smooth((nextDepth + p.halfLength) / (s.berthDepth + p.halfLength))
                if (done) {
                    separationRequired = s.id
                    previous = null
                    released = true
                    transition(Phase.CLOSING)
                }
            }
            else -> Unit
        }
        return frame(released = released)
    }

    companion object {
        const val APPROACH_METRES = 7f
        private const val OPEN_SECONDS = 1.75f
        private const val CLOSE_SECONDS = 1.45f
        private const val RIG_SECONDS = 1.35f
        private const val LIFT_SECONDS = 3.8f
        private const val GUIDE_SPEED = 1.45f
        private const val BRAKE = 2.6f
        private const val ACCELERATION = 1.4f
    }
}
