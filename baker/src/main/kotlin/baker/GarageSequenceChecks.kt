package baker

import com.blazebaal.venice.core.GarageSequence as Garage
import kotlin.math.*

/** Dependency-free scenario checks: compile this and GarageSequence.kt and run this main. */
fun checkGarageSequence() {
    val s = Garage.Site("ferrovia", 70f, -23f, 0.81f, berthDepth = 11f)
    val size = Garage.BoatPose(0f, 0f, 0f, 0f, 3f, 1f)
    fun boat(depth: Float, side: Float = 0f, turn: Float = 0f, speed: Float = 0f) =
        s.at(depth,side,s.insideHeading+turn,speed,size)
    fun Garage.tick(b: Garage.BoatPose, leave: Boolean = false) = advance(0.05f,s,b,leave)
    fun Garage.open(b: Garage.BoatPose = boat(-3.2f)): Garage.Frame {
        repeat(45) { check(!tick(b).ownsBoat) }
        return tick(b).also { check(it.phase == Garage.Phase.READY && it.shutter == 1f) }
    }

    val g = Garage()
    repeat(45) {
        check(g.tick(boat(-15f)).site == null)
        check(g.tick(boat(-3.2f,side=3f)).site == null)
        check(g.tick(boat(-3.2f,turn=0.8f)).site == null)
        check(g.tick(boat(2f)).site == null)
    }
    repeat(20) { check(g.advance(0.05f,s,boat(-3.2f).copy(halfBeam = 4f)).site == null) }
    val startOpening = g.tick(boat(-6.0f))
    check(startOpening.site == s && startOpening.phase == Garage.Phase.OPENING && startOpening.shutter in 0f..0.1f)
    repeat(20) { g.tick(boat(-20f)) }
    check(g.tick(boat(-20f)).site == null)

    g.open()
    check(g.tick(boat(-0.02f,speed=1f)).pose == null)
    check(g.tick(boat(-0.001f,speed=0.2f)).pose == null)
    val crossPose = boat(0.025f,speed=0.6f)
    val cross = g.tick(crossPose)
    check(cross.captured && cross.ownsBoat && cross.pose == crossPose)
    val switchCandidate = Garage.Site("other",s.doorX+10f,s.doorY,s.insideHeading)
    val phases = mutableSetOf<Garage.Phase>()
    var lastDepth = s.depth(crossPose.x,crossPose.y)
    var lastLift = 0f
    for (i in 0 until 360) {
        val f = g.advance(0.05f,switchCandidate,boat(-70f))
        val p = checkNotNull(f.pose)
        val depth = s.depth(p.x,p.y)
        check(f.site == s && !f.captured)
        check(depth >= lastDepth-0.001f && depth-lastDepth < 0.20f)
        if (depth < size.halfLength) check(f.shutter == 1f && f.lift == 0f)
        if (f.lift > 0f) check(f.shutter == 0f && f.sling == 1f && f.insideLighting == 1f)
        check(f.lift >= lastLift)
        if (f.menuVisible) {
            check(abs(depth-s.berthDepth) < 0.001f && abs(p.speed) < 0.001f)
            check(f.lift == 1f && f.liftMeters == s.liftHeight)
        }
        phases.add(f.phase)
        lastDepth = depth
        lastLift = f.lift
    }
    for (p in listOf(Garage.Phase.GUIDING, Garage.Phase.SEALING, Garage.Phase.RIGGING, Garage.Phase.LIFTING, Garage.Phase.MENU))
        check(p in phases) { "Did not reach $p, saw $phases" }

    check(g.tick(boat(-40f),leave=true).phase == Garage.Phase.LOWERING)
    var reentryBoat: Garage.BoatPose? = null
    for (i in 0 until 550) {
        val f = g.tick(reentryBoat ?: boat(-40f))
        val p = f.pose
        if (p != null && f.phase == Garage.Phase.EXITING && s.depth(p.x,p.y)<size.halfLength) {
            check(f.shutter == 1f && f.lift == 0f)
        }
        if (f.released) {
            check(p != null && s.depth(p.x,p.y) < -size.halfLength && p.speed == 0f)
            check(reentryBoat == null)
            reentryBoat = p
        }
    }
    val outside = checkNotNull(reentryBoat)
    val idle = g.tick(outside)
    check(idle.phase == Garage.Phase.IDLE && !idle.ownsBoat)

    // A bad frame cannot arm capture while the boat is already inside.
    g.reset()
    g.open()
    g.tick(boat(-3.2f,speed=1f))
    check(!g.tick(boat(2f,speed=1f)).captured)
    check(!g.tick(boat(2.1f,speed=1f)).captured)
    check(!g.tick(boat(-0.02f,speed=-1f)).captured)
    check(!g.tick(boat(0.03f,speed=-1f)).captured)

    // Low positive progress crossing must not create a zero-speed deadlock.
    g.reset()
    g.open()
    g.tick(boat(-0.007f,speed=0.08f))
    check(g.tick(boat(0.007f,speed=0.08f)).captured)
    repeat(400) { g.tick(boat(-80f)) }
    check(g.tick(boat(-80f)).menuVisible)
}
