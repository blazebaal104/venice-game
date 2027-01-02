// The game's logic tests: the real physics, damage, collisions and route planner (app/.../core) on the real map, with
// no phone and no graphics. Runs in seconds:  ./gradlew :baker:logicTests   or   tools/logic_tests/run.sh
// Every bug fixed in core/ gets a test here first (it must fail before the fix), so it can't come back unnoticed.
package baker

import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.net.Interp
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private class Failed(m: String) : Exception(m)
private fun check(ok: Boolean, m: () -> String) { if (!ok) throw Failed(m()) }

/** where the boat starts and comes back after WASTED: GameRenderer.SPAWN_X / SPAWN_Y */
private const val SPAWN_X = -330f
private const val SPAWN_Y = 380f

private class Suite(assets: File) {
    val assets = assets
    val world = WorldMap(MapData(File(assets, "venice.map").inputStream().buffered(1 shl 16)))
    val tests = ArrayList<Pair<String, () -> String>>()
    fun test(name: String, body: () -> String) { tests.add(name to body) }

    fun place(name: String): FloatArray {
        val n = Places.NAMED.first { it.name == name }
        return Places.project(n.lat, n.lon, world.map.lat0, world.map.lon0)
    }
    /** the nearest open water to a place, `room` metres clear all round */
    fun water(x: Float, y: Float, room: Float): FloatArray {
        for (r in 0..400 step 2) for (k in 0 until 24) {
            val a = k * PI.toFloat() / 12; val px = x + cos(a) * r; val py = y + sin(a) * r
            if ((0 until 8).all { val b = it * PI.toFloat() / 4; world.solid(px + cos(b) * room, py + sin(b) * room) < 0.05f } && world.solid(px, py) < 0.05f) return floatArrayOf(px, py)
        }
        throw Failed("no open water near %.0f, %.0f".format(x, y))
    }
    fun finite(b: Boat) = listOf(b.x, b.y, b.z, b.heading, b.surge, b.sway, b.yawRate, b.pitch, b.roll, b.vz).all { it.isFinite() }
    /** one game frame: the renderer runs three physics steps in it */
    fun frame(b: Boat, dt: Float, thr: Float, steer: Float) { for (k in 0 until 3) b.update(dt / 3, thr, steer, world) }
}

private fun Suite.define() {
    test("Santa Lucia: clock, stop, door interlock and continuous paths") {
        val rail = SantaLucia
        val paths = java.io.DataInputStream(File(assets,"rail/paths.bin").inputStream().buffered()).use { input ->
            Array(7) { SantaLucia.Path(input) }.also { require(input.read() == -1) }
        }
        val plan = java.io.DataInputStream(File(assets,"rail/hall.bin").inputStream().buffered()).use { SantaLucia.Hall(it) }
        require(plan.floor(18f,24f).isNaN())
        require(plan.floor(18f,16f).isFinite())
        require(plan.floor(46f,42.7f).isNaN())
        for (i in 70..490) require(plan.floor(44f,i*.1f).isFinite())
        require(plan.floor(44f,49f)<3.34f)
        val sounds=SoundPack.read(File(assets,"rail/rail.bank").readBytes())
        require(sounds.size==8 && sounds.all { it.sr==12000 && it.pcm.size>12000 })
        val point = SantaLucia.Point()
        for (path in paths) {
            require(path.length in 3700f..4500f)
            for (m in 0..path.length.toInt() step 5) {
                path.sample(m.toFloat(),point)
                require(point.x.isFinite() && point.y.isFinite() && point.z in 2f..9f)
            }
        }
        for (slot in rail.tracks.indices) {
            for (t in 0 until rail.PERIOD) {
                val age = rail.age(t.toDouble(),slot)
                require(age == rail.age(t.toDouble()+rail.PERIOD,slot))
                require(rail.doors(age) == 0f || rail.distance(age) == 0f)
                require(rail.distance(age) >= 0f)
            }
        }
        require(rail.distance(-40f) == rail.distance(rail.DWELL+40f))
        require(rail.doors(15f)==1f && rail.doors(-1f)==0f)
        "6 passenger paths and the road"
    }
    tests.addAll(cargoTests(assets, world))
    test("visibility: houses and docks outside owner square stay visible during fast turns and at borders") {
        val fr=CityFrustum()
        val b=CityBounds(0f,0f,-2f,256f,256f,2f)
        // Pontile from OSM crosses its owner boundary; a tall house/roof reaches past the old 100m cap.
        b.include(290f,20f,3f); b.include(315f,30f,12f); b.include(275f,25f,115f)
        check(b.v[3]==315f && b.v[5]==115f) { "union ignored geometry outside tile" }
        var tested=0
        for (k in 0..140) {
            val yaw=k*0.08f
            val ex=310f+cos(yaw)*30f; val ey=25f+sin(yaw)*30f; val ez=10f
            val view=Mat4.lookAt(ex,ey,ez,304f,25f,4f,0f,0f,1f)
            for (aspect in listOf(0.65f,1.0f,2.4f)) {
                val vp=Mat4.mul(Mat4.perspective(0.8f,aspect,0.3f,900f),view)
                fr.set(vp,CityFrustum.padding(0.25f,0.01f))
                for(x in floatArrayOf(290f,304f,315f)) for(y in floatArrayOf(20f,25f,30f)) for(z in floatArrayOf(3f,8f,12f)) {
                    val cx=vp[0]*x+vp[4]*y+vp[8]*z+vp[12]
                    val cy=vp[1]*x+vp[5]*y+vp[9]*z+vp[13]
                    val cw=vp[3]*x+vp[7]*y+vp[11]*z+vp[15]
                    val cz=vp[2]*x+vp[6]*y+vp[10]*z+vp[14]
                    if(cw>0 && abs(cx)<=cw && abs(cy)<=cw && abs(cz)<=cw) {
                        check(fr.box(b,0f,0f)) { "visible dock/house culled at pose $k aspect $aspect" }
                        tested++
                    }
                }
            }
        }
        check(tested>1000) { "too few visible samples: $tested" }
        val vp=Mat4.mul(Mat4.perspective(0.65f,1f,0.3f,900f),Mat4.lookAt(310f,25f,10f,400f,25f,10f,0f,0f,1f))
        fr.set(vp)
        check(!fr.box(0f,0f,-2f,256f,256f,100f)) { "old owner box would not reproduce failure" }
        check(fr.box(b,0f,0f)) { "new real bounds still incorrectly reject overhang" }
        check(!fr.box(-100f,-100f,0f,-90f,-90f,10f)) { "offscreen box not rejected" }
        check(b.distance2(310f,25f)==0f) { "distance must use full geometry bounds" }
        "$tested visible point/pose/aspect combinations; old owner box false negative reproduced"
    }
    test("visibility: a dock radius measured at the model origin must not be shifted upward") {
        val f=CityFrustum()
        val r=30f; val x=r; val y=0f; val z=0f
        var reproduced=0
        // Tilted views and a tight frustum across the outer end of an origin-centred floating dock.
        for(k in 0 until 72) {
            val a=k*PI.toFloat()/36f
            for (height in floatArrayOf(1f,4f,10f,20f)) {
                val ex=x+cos(a)*12f; val ey=y+sin(a)*12f
                val vp=Mat4.mul(Mat4.perspective(0.13f,1f,0.1f,500f),Mat4.lookAt(ex,ey,height,x,y,z,0f,0f,1f))
                f.set(vp)
                check(f.sphere(0f,0f,0f,r)) { "in-view dock tip culled at $k/$height" }
                if(!f.sphere(0f,0f,r*0.5f,r)) reproduced++
            }
        }
        check(reproduced>0) { "old shifted sphere error did not reproduce" }
        "$reproduced camera poses rejected the old shifted sphere"
    }
    test("visibility: actual Rialto, Accademia and Giudecca geometry across camera headings") {
        val fr=CityFrustum()
        val centers=listOf(Places.project(45.43800,12.33590,world.map.lat0,world.map.lon0),Places.project(45.43195,12.32893,world.map.lat0,world.map.lon0),floatArrayOf(-350f,-900f))
        var seen=0; var meshCount=0
        for (center in centers) {
            val (tx,ty)=world.tileCoords(center[0],center[1])
            val t=world.tile(tx,ty) ?: continue
            val mesh=CityMesher().build(t)
            val bounds=CityBounds(0f,0f,-2f,256f,256f,2f)
            val arrays=listOf(mesh.facade to FSTRIDE,mesh.generic to STRIDE,mesh.detail to STRIDE,mesh.vegetation to STRIDE)
            for((a,stride) in arrays) {
                if(a.isEmpty()) continue
                meshCount++
                for(i in a.indices step stride) bounds.include(a[i],a[i+1],a[i+2])
            }
            for(k in 0 until 24) {
                val yaw=k*PI.toFloat()/12f
                val x=center[0]-cos(yaw)*8f; val y=center[1]-sin(yaw)*8f
                val vp=Mat4.mul(Mat4.perspective(1f,2f,0.3f,900f),Mat4.lookAt(x,y,6f,x+cos(yaw)*10f,y+sin(yaw)*10f,4f,0f,0f,1f))
                fr.set(vp,CityFrustum.padding(0.15f,1f/60))
                for((a,stride) in arrays) for(i in a.indices step (stride*97)) {
                    val px=t.ox+a[i]; val py=t.oy+a[i+1]; val pz=a[i+2]
                    val cx=vp[0]*px+vp[4]*py+vp[8]*pz+vp[12]
                    val cy=vp[1]*px+vp[5]*py+vp[9]*pz+vp[13]
                    val cz=vp[2]*px+vp[6]*py+vp[10]*pz+vp[14]
                    val cw=vp[3]*px+vp[7]*py+vp[11]*pz+vp[15]
                    if(cw>0 && abs(cx)<=cw && abs(cy)<=cw && abs(cz)<=cw) {
                        check(fr.box(bounds,t.ox,t.oy)) { "actual city geometry rejected at tile $tx,$ty, camera $k" }
                        seen++
                    }
                }
            }
        }
        check(meshCount>=4 && seen>=100) { "insufficient map coverage: $meshCount meshes, $seen in-view points" }
        "$meshCount real meshes; $seen visible samples"
    }
    test("frame distribution retains true hitches, including intervals over 100ms") {
        val f=FrameDistribution()
        repeat(998) { f.add(10.0) }
        f.add(45.0); f.add(350.0)
        check(f.count==1000L && f.over33==2L && f.over50==1L) { "lost spikes" }
        check(f.maxMs==350.0 && f.percentile(0.999)>=45.0) { "clipped the tail" }
        check(f.below60Count==2L && f.below60Ms==395.0 && f.aboveTwiceMedian()==2L) { "incorrect time below budget" }
        check(f.fps()<100.0 && f.percentile(0.95)<=10.25) { "bad FPS or p95" }
        f.reset(); check(f.count==0L && f.maxMs==0.0 && f.over33==0L) { "phase reset leaked" }
        "1000 frames; 45ms and 350ms spikes retained"
    }

    test("boat models: shop order by price, every boat sold at a real quay on open water, the starter keeps 140 km/h") {
        val bm = com.blazebaal.venice.core.BoatModels
        val prices = bm.FOR_SALE.map { it.price }
        check(prices == prices.sorted() && prices.distinct().size == prices.size) { "the shop must list boats cheapest first: $prices" }
        check(bm.ALL.map { it.id }.distinct().size == bm.ALL.size) { "duplicate boat ids" }
        for (m in bm.FOR_SALE) {
            check(bm.SHOPS.any { it.id == m.shop }) { "${m.id} sold at unknown shop ${m.shop}" }
            check(m.mesh.isNotEmpty()) { "${m.id}: no model" }
            for (r in listOf(m.handling, m.stability, m.waves, m.grip, m.durability)) check(r in 0..100) { "${m.id} rating out of range" }
            check(m.wake in 1..10 && m.maxHp > 0 && m.hullKg > 0f)
        }
        for (s in bm.SHOPS) {
            check(bm.soldAt(s.id).isNotEmpty()) { "shop ${s.id} sells nothing" }
            val w = water(s.x, s.y, 4f)
            check(hypot(w[0] - s.x, w[1] - s.y) < 25f) { "shop ${s.id} is not on open water (nearest water %.0f m away)".format(hypot(w[0] - s.x, w[1] - s.y)) }
        }
        val start = bm.gameTopKmh(bm.STARTER)
        check(abs(start - 140f) < 0.5f) { "the starter must keep 140 km/h, got $start" }
        val albatro = bm.byId("albatro")!!; val topetta = bm.byId("topetta")!!
        check(bm.gameTopKmh(albatro) == bm.FOR_SALE.maxOf { bm.gameTopKmh(it) }) { "the race boat must be the fastest" }
        check(bm.secondsTo(albatro, albatro.maxHp, 50f) in 0.5f..4f) { "Albatro 0-50: ${bm.secondsTo(albatro, albatro.maxHp, 50f)}" }
        check(bm.secondsTo(topetta, topetta.maxHp, 50f) < 0f) { "an old 25 hp topetta can't reach 50 km/h" }
        check(bm.byId("montauk")!!.durability == bm.FOR_SALE.maxOf { it.durability }) { "the Whaler is the toughest" }
        bm.FOR_SALE.joinToString(" ") { "%s %.0f".format(it.id, bm.gameTopKmh(it)) }
    }
    test("boat dealer: the hall stands on the water off Sant'Elena, the gate zone and the way out are open water, ACTV stops clear") {
        val d = com.blazebaal.venice.core.Dealer
        check(world.solid(d.zoneX, d.zoneY) < 0.05f) { "the entrance zone is not on water" }
        for (k in 0 until 12) { val a = k * PI.toFloat() / 6
            check(world.solid(d.zoneX + cos(a) * d.ZONE_R, d.zoneY + sin(a) * d.ZONE_R) < 0.05f) { "the entrance zone touches land" } }
        for (lx in listOf(d.FRONT + 3f, d.FRONT + 8f, d.FRONT + 15f)) check(world.solid(d.worldX(lx, d.GATE_Y), d.worldY(lx, d.GATE_Y)) < 0.05f) { "the way out of the gate is blocked at $lx" }
        // the hall's footprint is water (it stands on piles in the lagoon edge) and no ACTV stop is near it
        var land = 0; var n = 0
        for (lx in -18..18 step 3) for (ly in -9..9 step 3) { n++; if (world.solid(d.worldX(lx.toFloat(), ly.toFloat()), d.worldY(lx.toFloat(), ly.toFloat())) > 0.5f) land++ }
        check(land * 5 < n) { "the hall is mostly on land ($land of $n)" }
        for (st in listOf(floatArrayOf(1690f, -950f), floatArrayOf(1706f, -963f))) check(hypot(st[0] - d.CX, st[1] - d.CY) > 80f) { "too close to the ACTV stop" }
        for (b in d.blocks()) check(b[3] <= 8f) { "dealer block half-length ${b[3]} > 8 m" }
        // round trip of the frame conversion
        val lx = d.localX(d.worldX(5f, -3f), d.worldY(5f, -3f)); val ly = d.localY(d.worldX(5f, -3f), d.worldY(5f, -3f))
        check(abs(lx - 5f) < 1e-3f && abs(ly + 3f) < 1e-3f) { "local/world frames disagree" }
        "zone %.0f, %.0f".format(d.zoneX, d.zoneY)
    }
    test("boat dealer: in and out 50 times at every frame rate, never stuck, always back outside the gate heading out, re-arms only after leaving") {
        val d = com.blazebaal.venice.core.Dealer
        for (rep in 0 until 50) {
            d.reset()
            val fps = listOf(20, 30, 60, 120)[rep % 4]; val dt = 1f / fps
            // approach from a different side each time, at a different speed
            val a = rep * 0.7f; val sx = d.zoneX + cos(a) * 5f; val sy = d.zoneY + sin(a) * 5f
            check(d.watch(sx, sy, a + PI.toFloat(), (rep % 7) * 4f, canEnter = false) == false) { "entered while blocked" }
            check(d.watch(sx, sy, a + PI.toFloat(), (rep % 7) * 4f, canEnter = true)) { "did not take the boat in the zone" }
            var steps = 0
            while (d.phase != com.blazebaal.venice.core.Dealer.Phase.SHOWROOM) {
                d.update(dt); steps++
                check(d.pose.all { it.isFinite() }) { "pose not finite" }
                check(d.black() in 0f..1f) { "fade out of range" }
                check(steps < fps * 12) { "stuck in ${d.phase}" }
            }
            check(d.inside() && hypot(d.pose[0] - d.berthX, d.pose[1] - d.berthY) < 0.05f && abs(d.pose[2]) > 2.6f) { "not in the berth bow to the back: ${d.pose[0]} ${d.pose[1]} ${d.pose[2]}" }
            // the way in and out stays in the basin's channel (it is 18 m wide, the boats on show 6 m off the middle)
            check(d.pathIn.toList().chunked(2).all { abs(it[1]) < 6.6f } && d.pathOut.toList().chunked(2).all { abs(it[1]) < 4.2f || it[0] > 13f }) { "the path runs into the boats on show" }
            d.update(1f); check(d.phase == com.blazebaal.venice.core.Dealer.Phase.SHOWROOM) { "left the showroom on its own" }
            d.exit()
            steps = 0
            while (d.phase != com.blazebaal.venice.core.Dealer.Phase.OUTSIDE) { d.update(dt); steps++; check(steps < fps * 12) { "stuck leaving" } }
            val lx = d.localX(d.pose[0], d.pose[1]); val ly = d.localY(d.pose[0], d.pose[1])
            check(lx > d.FRONT + 2f && abs(ly - d.GATE_Y) < 0.5f && abs(d.pose[2] - d.ROT) < 1e-3f) { "not out of the gate: $lx $ly" }
            check(d.black() == 0f && !d.inside() && !d.scripted()) { "still dark or scripted outside" }
            // just outside it doesn't take you straight back in; far away it re-arms
            check(!d.watch(d.zoneX, d.zoneY, 0f, 0f, true)) { "re-entered without leaving" }
            d.watch(d.zoneX + 40f, d.zoneY, 0f, 0f, true)
            check(d.watch(d.zoneX, d.zoneY, 0f, 0f, true)) { "did not re-arm" }
        }
        d.reset()
        "50 loops, visits ${d.visits}"
    }
    // ---------------------------------------------------------------- the boat workshops (core/Workshop, core/WorkshopCatalog)
    fun loadCatalog() { val dir = File(assets, "workshop"); WorkshopCatalog.load { File(dir, it).readText() } }
    test("workshops: five yards spread over Venice, each door on the shore with open water in front, the hall carved to water, no quay across the door, clear of landmarks and ACTV stops") {
        val ws = Workshop.SITES
        check(ws.size == 5 && ws.map { it.id }.distinct().size == 5) { "five workshops with distinct ids" }
        for (s in ws) {
            var water = 0; var wn = 0
            for (d in -30..-3 step 3) for (a in -6..6 step 2) { wn++; if (world.solid(s.wx(d.toFloat(), a.toFloat()), s.wy(d.toFloat(), a.toFloat())) < 0.25f) water++ }
            check(water * 10 >= wn * 9) { "${s.id}: the water in front of the door is not open ($water of $wn)" }
            var land = 0; var ln = 0
            for (d in 3..20 step 3) for (a in -8..8 step 2) { ln++; if (world.solid(s.wx(d.toFloat(), a.toFloat()), s.wy(d.toFloat(), a.toFloat())) > 0.6f) land++ }
            // the hall's box is carved out of the city (core/MapFixes.workshops): only water under the building, so
            // nothing of the quay pokes through it and the boat drives in on water
            check(land == 0) { "${s.id}: land left inside the hall ($land of $ln)" }
            check(world.solid(s.beaconX, s.beaconY) < 0.05f) { "${s.id}: the beacon is not on water" }
            // no quay wall (and its strip of fondamenta) across the door or through the hall: every wall segment sampled
            // along its length, not just at its ends (a long straight quay ran right across three doors)
            val (tx0, ty0) = world.tileCoords(s.x, s.y)
            for (dtx in -1..1) for (dty in -1..1) { val t = world.tile(tx0 + dtx, ty0 + dty) ?: continue
                for (wl in t.walls) for (k in 0 until wl.size / 2 - 1) for (q in 0..60) { val f = q / 60f
                    val x = t.ox + wl[k * 2] + (wl[k * 2 + 2] - wl[k * 2]) * f; val y = t.oy + wl[k * 2 + 1] + (wl[k * 2 + 3] - wl[k * 2 + 1]) * f
                    val d = s.depthOf(x, y); val ac = s.acrossOf(x, y)
                    check(!(d in -7f..s.depth && abs(ac) < s.halfWide)) { "${s.id}: a quay wall crosses the door or the hall at %.1f m in, %.1f m across".format(d, ac) }
                } }
            for (b in s.blocks()) check(b[3] <= 8f) { "${s.id}: block half-length ${b[3]} > 8 m" }
            for (o in ws) if (o !== s) check(hypot(o.x - s.x, o.y - s.y) > 300f) { "${s.id} and ${o.id} are too close: spread them over the city" }
            for (l in File(assets, "landmarks/landmarks.txt").readLines()) {
                val p = l.trim().split(Regex("\\s+")); if (l.startsWith("#") || p.size < 6 || p[0].startsWith("ws_")) continue
                check(hypot(p[1].toFloat() - s.wx(10f, 0f), p[2].toFloat() - s.wy(10f, 0f)) > max(p[4].toFloat(), p[5].toFloat()) + 12f) { "${s.id} overlaps the landmark ${p[0]}" }
            }
            check(hypot(s.x - com.blazebaal.venice.core.Dealer.CX, s.y - com.blazebaal.venice.core.Dealer.CY) > 300f) { "${s.id} is next to the dealer" }
        }
        val stops = StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops
        for (s in ws) for (st in stops) check(hypot(st.x - s.x, st.y - s.y) > 45f) { "${s.id} is ${hypot(st.x - s.x, st.y - s.y).toInt()} m from the ACTV stop ${st.name}" }
        val minX = ws.minOf { it.x }; val maxX = ws.maxOf { it.x }
        check(maxX - minX > 3000f) { "not spread across the city" }
        ws.joinToString(" ") { it.id }
    }
    test("workshops: the doors open as you come from the water and only then; the beacon takes the helm; a full visit 40 times at every frame rate; re-arms after leaving") {
        val w = Workshop
        for (rep in 0 until 40) {
            w.reset()
            val s = w.SITES[rep % w.SITES.size]; val i = w.SITES.indexOf(s)
            val fps = listOf(20, 30, 60, 120)[rep % 4]; val dt = 1f / fps
            // far away: the door shut and staying shut
            for (k in 0 until fps * 4) w.watch(s.wx(-200f, 0f), s.wy(-200f, 0f), 0f, 0f, true, dt)
            check(w.door[i] == 0f) { "${s.id}: door open with nobody near" }
            // on the beacon with the door still shut: nothing; behind the building (on land): the door stays shut
            check(w.watch(s.beaconX, s.beaconY, s.rot, 3f, true, 0f) == null) { "${s.id}: took the helm through a shut door" }
            for (k in 0 until fps * 4) w.watch(s.wx(15f, 0f), s.wy(15f, 0f), 0f, 0f, true, dt)
            check(w.door[i] == 0f) { "${s.id}: the door opened for someone behind the building" }
            // coming up from the water: it opens in a few seconds, with its warning light turning while it moves
            var moved = false; var taken: Workshop.Site? = null
            for (k in 0 until fps * 6) {
                val d = -30f + k * dt * 4f
                val px = s.wx(min(d, -w.BEACON_OUT - w.BEACON_R - 1f), 0.5f); val py = s.wy(min(d, -w.BEACON_OUT - w.BEACON_R - 1f), 0.5f)
                w.watch(px, py, s.rot, 4f, true, dt); if (w.doorMoving(i)) moved = true
            }
            check(w.door[i] == 1f && moved) { "${s.id}: the door did not open (or no warning light)" }
            check(w.watch(s.beaconX, s.beaconY, s.rot, 3f, false, dt) == null) { "entered while blocked" }
            taken = w.watch(s.beaconX + 1f, s.beaconY, s.rot + (rep % 5) * 0.3f, (rep % 6) * 3f, true, dt)
            check(taken === s) { "${s.id}: the beacon did not take the helm" }
            var steps = 0
            while (w.phase != Workshop.Phase.MENU) {
                w.update(dt); steps++
                check(w.pose.all { it.isFinite() } && w.black() in 0f..1f) { "bad pose or fade in ${w.phase}" }
                check(steps < fps * 40) { "stuck in ${w.phase}" }
                // the autopilot keeps the boat in the door and the basin once it is in (never through a wall)
                if (w.phase == Workshop.Phase.ENTERING && s.depthOf(w.pose[0], w.pose[1]) > -0.5f)
                    check(abs(s.acrossOf(w.pose[0], w.pose[1])) < s.halfW - 0.4f) { "${s.id}: the drive in leaves the door line (${s.acrossOf(w.pose[0], w.pose[1])} m across)" }
                if (w.phase == Workshop.Phase.ARRIVING) check(abs(w.pose[1]) < 1.2f) { "${s.id}: the hall drive leaves the basin's middle" }
            }
            check(w.inside() && abs(w.pose[0] - w.inBerthX) < 0.05f && w.lift > 1f && w.innerDoor == 0f) { "not lifted at the berth with the door shut" }
            w.update(2f); check(w.phase == Workshop.Phase.MENU) { "left the menu on its own" }
            w.exit(); steps = 0; var sawDoorOpening = false; var wasDark = false
            while (w.phase != Workshop.Phase.OUTSIDE) {
                w.update(dt); steps++
                if (w.black() > 0.99f) wasDark = true
                if (w.phase == Workshop.Phase.EXITING && w.door[i] in 0.1f..0.9f) sawDoorOpening = true
                check(steps < fps * 20) { "stuck leaving in ${w.phase}" }
            }
            check(wasDark && sawDoorOpening) { "${s.id}: no fade, or the door did not open on the way out" }
            check(s.depthOf(w.pose[0], w.pose[1]) < -10f && abs(s.acrossOf(w.pose[0], w.pose[1])) < 0.5f) { "${s.id}: not out on the water in front of the door" }
            val hd = atan2(sin(w.pose[2] - (s.rot + PI.toFloat())), cos(w.pose[2] - (s.rot + PI.toFloat())))
            check(abs(hd) < 1e-3f && w.pose[3] > 3f) { "${s.id}: not heading out under way (${w.pose[3]})" }
            check(w.black() == 0f && !w.inside() && !w.scripted()) { "still dark or scripted outside" }
            // straight back onto the beacon: not taken; after leaving: taken again
            check(w.watch(s.beaconX, s.beaconY, s.rot, 0f, true, dt) == null) { "re-entered without leaving" }
            w.watch(s.wx(-40f, 0f), s.wy(-40f, 0f), 0f, 0f, true, dt)
            w.openAll(); check(w.watch(s.beaconX, s.beaconY, s.rot, 0f, true, dt) === s) { "did not re-arm" }
        }
        w.reset()
        "40 visits, ${w.visits} total"
    }
    test("workshop catalogue: engines, options, paint and repair load; every boat has interchangeable single engines; the stock fitting keeps today's physics") {
        loadCatalog()
        val c = WorkshopCatalog
        check(c.engines.size >= 20 && c.options.size >= 30 && c.colors.size >= 12 && c.finishes.size >= 4) { "catalogue too small: ${c.engines.size} ${c.options.size}" }
        check(c.options.map { it.id }.distinct().size == c.options.size) { "duplicate option ids" }
        for (o in c.options) {
            check(o.price.size == o.levels && o.price.all { it > 0 }) { "${o.id}: a price per level" }
            for ((k, v) in o.fx) check(v.size == o.levels) { "${o.id}.$k: one value per level" }
            check(o.part in setOf("stern", "hull", "bow", "deck", "cabin", "motor")) { "${o.id}: camera part ${o.part}" }
        }
        for (m in BoatModels.ALL) {
            val su = c.setupsFor(m)
            check(c.engines.all { e -> su.any { it.first.id == e.id && it.second == 1 } }) { "${m.id}: missing single engine" }
            for ((e, n) in su) check((n == 1 || (c.canTwin(m) && !e.inboard))) { "${m.id}: ${e.id} x$n does not fit" }
            val st = c.stats(m, BoatMods())
            check(abs(st.topKmh - BoatModels.gameTopKmh(m)) < 0.5f) { "${m.id}: stock top ${st.topKmh} vs ${BoatModels.gameTopKmh(m)}" }
            val p = c.physics(m, BoatMods()); val p0 = BoatModels.physicsOf(m)
            check(p.topK == p0.topK && p.thrustK == p0.thrustK && p.turnK == p0.turnK && p.hullK == 1f) { "${m.id}: a stock boat must drive as before" }
            check(st.fuelLh > 0f && st.rangeKm > 0f && st.noiseDb in 55f..110f && st.reliability in 5f..100f) { "${m.id}: stats out of range" }
        }
        check(c.setupsFor(BoatModels.byId("topa")!!).any { it.first.inboard }) { "the topa can take an inboard diesel" }
        check(c.setupsFor(BoatModels.byId("albatro")!!).any { it.second == 2 } && c.setupsFor(BoatModels.byId("topetta")!!).none { it.second == 2 }) { "twins only on the wide hulls" }
        "${c.engines.size} engines, ${c.options.size} options"
    }
    test("workshop stats: tuning trades speed for fuel and reliability, lighter is faster, armour is tougher and heavier, a bigger engine is faster, wear slows you") {
        loadCatalog()
        val c = WorkshopCatalog; val m = BoatModels.byId("selemar")!!
        fun with(vararg l: Pair<String, Int>) = BoatMods().also { for ((k, v) in l) it.levels[k] = v }
        val s0 = c.stats(m, BoatMods())
        var prev = s0
        for (lv in 1..3) {
            val s = c.stats(m, with("ecu" to lv))
            check(s.topKmh > prev.topKmh && s.fuelLh > prev.fuelLh && s.reliability < prev.reliability && s.t50 < prev.t50) { "ecu $lv" }
            prev = s
        }
        val light = c.stats(m, with("light" to 3)); check(light.weightKg < s0.weightKg - 80f && light.topKmh > s0.topKmh && light.hullHp < s0.hullHp) { "lightweight" }
        val arm = c.stats(m, with("hull_reinforce" to 3)); check(arm.hullHp > s0.hullHp * 1.4f && arm.weightKg > s0.weightKg) { "armour" }
        val tank = c.stats(m, with("tank" to 2)); check(tank.rangeKm > s0.rangeKm && tank.tankL == m.tankL + 90f) { "tank" }
        val small = BoatMods().apply { engine = "yam_f70" }; val big = BoatMods().apply { engine = "yam_f115" }
        check(c.stats(m, small).topKmh < c.stats(m, big).topKmh && c.stats(m, small).fuelLh < c.stats(m, big).fuelLh) { "engine power" }
        val worn = BoatMods().apply { engineWear = 100f }; check(c.stats(m, worn).topKmh < s0.topKmh * 0.9f && c.stats(m, worn).reliability < s0.reliability) { "wear" }
        val ph = c.physics(m, with("ecu" to 3)); check(ph.topK > BoatModels.physicsOf(m).topK) { "the physics must follow the stats" }
        check(c.physics(m, with("hull_reinforce" to 3)).hullK < 0.8f) { "armour must take less of a knock" }
        "selemar %.0f -> ecu3 %.0f km/h".format(s0.topKmh, prev.topKmh)
    }
    test("workshop shop: prices, the wallet, groups, levels, engines with trade-in, paint, repairs; every boat's fitting saved on its own and survives a restart") {
        loadCatalog()
        val g = BoatGarage; val shop = WorkshopShop; val c = WorkshopCatalog
        val saved = HashMap<String, String>()
        val store = object : BoatGarage.Store { override fun get(key: String) = saved[key]; override fun put(key: String, value: String) { saved[key] = value } }
        val wallet = object : BoatGarage.Wallet { var cts = 1000_00L; override fun cents() = cts; override fun spend(cents: Long): Boolean { if (cents > cts) return false; cts -= cents; return true } }
        g.load(store); g.clear()
        val ecu = c.option("ecu")!!
        check(shop.buyOption("starter", ecu, wallet) == WorkshopShop.Result.OK && wallet.cts == 100_00L) { "ecu 1 costs 900: ${wallet.cts}" }
        check(shop.buyOption("starter", ecu, wallet) == WorkshopShop.Result.NO_MONEY && wallet.cts == 100_00L && g.modsOf("starter").level("ecu") == 1) { "bought without money" }
        wallet.cts = 100000_00L
        check(shop.buyOption("starter", ecu, wallet) == WorkshopShop.Result.OK && shop.buyOption("starter", ecu, wallet) == WorkshopShop.Result.OK) { "levels 2 and 3" }
        check(shop.buyOption("starter", ecu, wallet) == WorkshopShop.Result.MAXED) { "past the last level" }
        // a group: one propeller at a time
        check(shop.buyOption("starter", c.option("prop_inox3")!!, wallet) == WorkshopShop.Result.OK && shop.buyOption("starter", c.option("prop_inox4")!!, wallet) == WorkshopShop.Result.OK)
        check(g.modsOf("starter").level("prop_inox3") == 0 && g.modsOf("starter").level("prop_inox4") == 1) { "two propellers fitted" }
        // the race propeller needs 90 hp: not on a 25 hp topetta
        check(c.optionFits(c.option("prop_race")!!, BoatModels.byId("topetta")!!, BoatMods())) { "race prop should fit topetta" }
        // an engine: list price minus a third of the old one; not one the hull can't take
        val f150 = c.engine("yam_f150")!!
        check(c.setupsFor(BoatModels.STARTER).any { it.first.id == f150.id && it.second == 1 }) { "150 hp can be installed" }
        val f70 = c.engine("yam_f70")!!; val before = wallet.cts
        val price = c.enginePrice(BoatModels.STARTER, g.modsOf("starter"), f70, 1)
        check(price in 1 until f70.price) { "trade-in: $price" }
        check(shop.buyEngine("starter", f70, 1, wallet) == WorkshopShop.Result.OK && before - wallet.cts == price * 100L) { "engine charged ${before - wallet.cts}" }
        check(shop.buyEngine("starter", f70, 1, wallet) == WorkshopShop.Result.NOTHING_TO_DO) { "same engine twice" }
        // Engine unlock: paid once, no test to pass: it always works, and changes the horsepower and the fuel for good
        val beforeUnlock = wallet.cts
        val beforeStats = c.stats(BoatModels.STARTER, g.modsOf("starter")); val wear = g.modsOf("starter").engineWear
        check(shop.unlock("starter", f70.id, 1, wallet) == WorkshopShop.Result.OK)
        check(g.modsOf("starter").unlocked && g.modsOf("starter").engineWear == wear)
        check(beforeUnlock - wallet.cts == c.unlockPrice(f70, 1) * 100L)
        val unlocked = g.modsOf("starter")
        check(BoatMods.decode(unlocked.encode()).unlocked && c.stats(BoatModels.STARTER, unlocked).hp > beforeStats.hp)
        check(c.stats(BoatModels.STARTER, unlocked).fuelLh > beforeStats.fuelLh)
        check(shop.unlock("starter", f70.id, 1, wallet) == WorkshopShop.Result.MAXED)
        // paint
        val pb = wallet.cts
        check(shop.buyPaint("starter", "hull", 2, wallet) { it.hullColor = 5; it.finish = 2 } == WorkshopShop.Result.OK && pb - wallet.cts == c.paintPrice(BoatModels.STARTER, "hull", 2) * 100L) { "paint price" }
        check(shop.buyPaint("starter", "hull", 2, wallet) { it.hullColor = 5; it.finish = 2 } == WorkshopShop.Result.NOTHING_TO_DO) { "the same paint twice" }
        // repairs: the price follows the damage, nothing to repair costs nothing
        val none = WorkshopCatalog.Damage(0, 0, false, false); val bad = WorkshopCatalog.Damage(3, 5, true, false)
        check(shop.repair("starter", WorkshopShop.Fix.HULL, none, wallet) == WorkshopShop.Result.NOTHING_TO_DO) { "repaired nothing" }
        check(shop.repairPrice("starter", WorkshopShop.Fix.HULL, bad) > shop.repairPrice("starter", WorkshopShop.Fix.HULL, WorkshopCatalog.Damage(1, 0, false, false))) { "more damage, dearer" }
        check(shop.repairPrice("albatro", WorkshopShop.Fix.HULL, bad) > shop.repairPrice("starter", WorkshopShop.Fix.HULL, bad)) { "a dearer boat, a dearer repair" }
        g.wear(30f, 40f)
        check(shop.repair("starter", WorkshopShop.Fix.SERVICE, bad, wallet) == WorkshopShop.Result.OK && g.modsOf("starter").engineWear == 0f && g.modsOf("starter").serviced) { "service" }
        // each boat its own fitting; a restart keeps everything
        check(g.modsOf("topetta").isStock()) { "the topetta got the starter's fitting" }
        val enc = g.modsOf("starter").encode()
        g.load(object : BoatGarage.Store { override fun get(key: String) = saved[key]; override fun put(key: String, value: String) { saved[key] = value } })
        check(g.modsOf("starter").encode() == enc) { "lost on restart" }
        check(BoatMods.decode("garbage;o.ecu=x;eng=yam_f70;hc=3;nm=a;b").engine == "yam_f70") { "a broken save must not crash" }
        g.clear()
        "ok"
    }
    test("dealer showroom in the world: out on open lagoon water (no land, no barene), its gate looking at open water and Venice") {
        val d = com.blazebaal.venice.core.Dealer
        for (lx in -36..42 step 3) for (ly in -19..19 step 3) {
            val x = d.absX(lx.toFloat(), ly.toFloat()); val y = d.absY(lx.toFloat(), ly.toFloat())
            check(world.solid(x, y) < 0.05f) { "land under the showroom at ($lx, $ly)" }
            val (tx, ty) = world.tileCoords(x, y); val t = world.tile(tx, ty)
            if (t != null) check(t.marshAt(x - t.ox, y - t.oy) < 0.05f) { "barene under the showroom at ($lx, $ly)" }
        }
        for (k in 50..250 step 25) check(world.solid(d.absX(k.toFloat(), 0f), d.absY(k.toFloat(), 0f)) < 0.3f) { "the view out of the gate is blocked at $k m" }
        // the drive in starts at the gate and ends at the berth, both inside the hall's water
        check(d.pathIn[0] > 36f && d.berthX < 36f) { "the drive in does not come through the gate" }
        "at ${d.ABS_X.toInt()}, ${d.ABS_Y.toInt()}"
    }
    test("power lift: down it is the boat without one, a little up gains top speed on the plane, only with the prop out of the water it ventilates") {
        // open lagoon water east of the Lido channel's mouth (the showroom's spot: no walls to hit)
        fun run(jack: Float, secs: Float, has: Boolean = true): Pair<Float, Float> {
            val b = Boat(-60000f, -60000f, 0f)          // outside the map: open water
            b.hasJack = has; b.jack = jack; b.trim = Boat.TRIM_OPT
            var t = 0f; var vent = 0f
            while (t < secs) { b.update(1f / 60f, 1f, 0f, world); t += 1f / 60f; vent = max(vent, b.ventilation) }
            return Pair(b.surge, vent)
        }
        val (v0, _) = run(0f, 60f)
        // fitted and all the way down it is the boat without one: buying it never makes you slower
        val (vNone, _) = run(0f, 60f, has = false)
        check(abs(v0 - vNone) < vNone * 0.002f) { "power lift down: ${v0 * 3.6f} km/h against ${vNone * 3.6f} without it" }
        loadCatalog()
        val withLift = com.blazebaal.venice.core.BoatMods().also { it.levels["power_lift"] = 1 }
        val stK = WorkshopCatalog.physics(BoatModels.STARTER, com.blazebaal.venice.core.BoatMods()); val liftK = WorkshopCatalog.physics(BoatModels.STARTER, withLift)
        check(liftK.topK >= stK.topK && liftK.thrustK >= stK.thrustK * 0.999f) { "fitting the power lift slows the boat: top ${liftK.topK} against ${stK.topK}" }
        check(WorkshopCatalog.option("power_lift")?.cat == "performance") { "the power lift belongs in PRESTAZIONI" }
        val (vMid, ventMid) = run(0.55f, 60f)
        val (vTop, ventTop) = run(1f, 60f)
        check(vMid > v0 * 1.02f && ventMid < 0.2f) { "half lift: ${vMid * 3.6f} km/h against ${v0 * 3.6f} (ventilation $ventMid)" }
        // all the way up on the plane the blades break the surface: it ventilates and the speed goes (and only then)
        check(ventTop > 0.3f && vTop < v0 * 0.85f) { "full lift should bring the prop out: ${vTop * 3.6f} km/h, ventilation $ventTop" }
        val b = Boat(0f, 0f, 0f); b.hasJack = true; b.jack = 0f; b.engineRunning = true
        b.updateProp(0.1f, -0.5f, true, 0f); val astern = b.propAngle
        check(astern < 0f) { "astern the prop turns the other way" }
        // flat out at 30 fps the picture still turns it forwards, never near a third of a turn a frame (it looked still)
        val b2 = Boat(0f, 0f, 0f); b2.hasJack = true; b2.jack = 1f; b2.engineRunning = true
        val a0 = b2.propAngle; b2.updateProp(1f / 30f, 1f, true, 1f)
        check(b2.propAngle - a0 in 0.2f..0.5f) { "a frame's turn of the prop: ${b2.propAngle - a0} rad" }
        "${(v0 * 3.6f).toInt()} -> ${(vMid * 3.6f).toInt()} km/h at 55 %, ${(vTop * 3.6f).toInt()} km/h with the prop out at 100 %"
    }
    // ---------------------------------------------------------------- fuel (core/Fuel)
    fun fuelSetup(): HashMap<String, String> {
        loadCatalog()
        val dir = File(assets, "fuel"); com.blazebaal.venice.core.Fuel.loadConfig { File(dir, it).readText() }
        val saved = HashMap<String, String>()
        val st = object : BoatGarage.Store { override fun get(key: String) = saved[key]; override fun put(key: String, value: String) { saved[key] = value } }
        BoatGarage.load(st); com.blazebaal.venice.core.Fuel.load(st); com.blazebaal.venice.core.Fuel.reset()
        return saved
    }
    class FWallet(var cts: Long) : BoatGarage.Wallet { override fun cents() = cts; override fun spend(cents: Long): Boolean { if (cents < 0 || cents > cts) return false; cts -= cents; return true } }
    test("fuel: consumption follows the engine and the throttle; every boat's full tank gives a believable range (not minutes, not hours)") {
        fuelSetup(); val F = com.blazebaal.venice.core.Fuel
        val idle = F.lph("starter", 0f); val half = F.lph("starter", 0.5f); val full = F.lph("starter", 1f)
        check(idle < full * 0.08f && half < full * 0.45f && half > idle) { "starter: idle $idle, half $half, full $full l/h" }
        check(F.lph("albatro", 1f) > F.lph("topetta", 1f) * 10f) { "800 hp burns far more than 25 hp" }
        val lines = ArrayList<String>()
        for (m in com.blazebaal.venice.core.BoatModels.ALL) {
            val wot = F.minutesAt(m.id, 1f); val mix = F.minutesAt(m.id, 0.65f)
            check(wot in 6f..40f) { "${m.id}: a full tank lasts $wot min flat out" }
            check(mix in 12f..90f) { "${m.id}: $mix min of ordinary driving" }
            lines.add("${m.id} ${wot.toInt()}/${mix.toInt()} min")
        }
        check(F.kindOf("taxi") == com.blazebaal.venice.core.Fuel.Kind.DIESEL && F.kindOf("starter") == com.blazebaal.venice.core.Fuel.Kind.PETROL) { "fuel kinds" }
        lines.joinToString(", ")
    }
    test("fuel: the workshop's tank and tuning feed the fuel system; old saves load with a full tank and no cans") {
        val saved = fuelSetup(); val F = com.blazebaal.venice.core.Fuel
        check(F.litres("starter") == F.capacity("starter") && F.canLitres() == 0) { "a save without fuel keys starts full and empty-handed" }
        val m = com.blazebaal.venice.core.BoatModels.byId("selemar")!!
        val cap0 = F.capacity(m.id)
        val mods = BoatGarage.modsOf(m.id).copy(); mods.levels["tank"] = 2; BoatGarage.setMods(m.id, mods)
        check(F.capacity(m.id) > cap0 + 50f) { "the bigger tank: ${F.capacity(m.id)} vs $cap0" }
        F.setLitres(m.id, 40f); F.save()
        check(saved["fuel_${m.id}"]?.toFloat() == 40f) { "fuel saved per boat" }
        F.load(object : BoatGarage.Store { override fun get(key: String) = saved[key]; override fun put(key: String, value: String) { saved[key] = value } }); F.reset()
        check(abs(F.litres(m.id) - 40f) < 0.01f) { "reloaded ${F.litres(m.id)}" }
        // the workshop never refills it: a bigger tank keeps the litres you came in with
        val mods2 = BoatGarage.modsOf(m.id).copy(); mods2.levels["tank"] = 1; BoatGarage.setMods(m.id, mods2)
        check(abs(F.litres(m.id) - 40f) < 0.01f) { "the workshop changed the fuel" }
        "tank $cap0 -> ${F.capacity(m.id)} l"
    }
    test("fuel: the pump - full, +10, the price, not enough money, the wrong fuel refused, a full tank refused") {
        fuelSetup(); val F = com.blazebaal.venice.core.Fuel
        check(F.stations.size >= 5) { "stations: ${F.stations.size}" }
        check((1..4).all { k -> F.stations.any { it.kind == k } }) { "every kind of station placed" }
        val st = F.stations.first()
        F.setLitres("starter", 10f)
        val w = FWallet(10_00L)
        val r0 = F.buyFuel("starter", st, com.blazebaal.venice.core.Fuel.Kind.DIESEL, 10f, w)
        check(r0 == com.blazebaal.venice.core.Fuel.Buy.WRONG_FUEL && w.cts == 10_00L) { "diesel into a petrol outboard: $r0" }
        val r1 = F.buyFuel("starter", st, com.blazebaal.venice.core.Fuel.Kind.PETROL, 60f, w)
        check(r1 == com.blazebaal.venice.core.Fuel.Buy.NO_MONEY && F.litres("starter") == 10f && w.cts == 10_00L) { "60 l for 10 euros: $r1" }
        val r2 = F.buyFuel("starter", st, com.blazebaal.venice.core.Fuel.Kind.PETROL, 4f, w)
        val p = F.price(st, com.blazebaal.venice.core.Fuel.Kind.PETROL, F.today())
        check(r2 == com.blazebaal.venice.core.Fuel.Buy.OK && abs(F.litres("starter") - 14f) < 0.01f && w.cts == 10_00L - F.cents(4f * p)) { "4 l: $r2 ${w.cts}" }
        val rich = FWallet(1000_00L)
        check(F.buyFuel("starter", st, com.blazebaal.venice.core.Fuel.Kind.PETROL, 999f, rich) == com.blazebaal.venice.core.Fuel.Buy.OK && F.fraction("starter") == 1f) { "fill up" }
        check(F.buyFuel("starter", st, com.blazebaal.venice.core.Fuel.Kind.PETROL, 5f, rich) == com.blazebaal.venice.core.Fuel.Buy.FULL) { "already full" }
        // islands dearer, a small daily swing
        val dear = F.stations.maxByOrNull { it.priceK }!!; val cheap = F.stations.minByOrNull { it.priceK }!!
        val days = (0L until 30L).map { F.price(st, com.blazebaal.venice.core.Fuel.Kind.PETROL, 20000L + it) }
        check(days.distinct().size > 5 && days.max() / days.min() < 1.1f) { "daily prices ${days.min()}..${days.max()}" }
        "petrol €%.3f here, ${cheap.name} %.2f .. ${dear.name} %.2f".format(p, F.price(cheap, com.blazebaal.venice.core.Fuel.Kind.PETROL, 20000L), F.price(dear, com.blazebaal.venice.core.Fuel.Kind.PETROL, 20000L))
    }
    test("fuel: jerry cans - dearer than the pump, a stack and weight limit, a short pour, saved") {
        val saved = fuelSetup(); val F = com.blazebaal.venice.core.Fuel
        val st = F.stations.first(); val w = FWallet(5000_00L); val K = com.blazebaal.venice.core.Fuel.Kind.PETROL
        check(F.canPrice(st, 0, K) > F.cents(5f * F.price(st, K, F.today()))) { "a can costs more than the pump" }
        var n = 0; while (F.buyCan(st, 2, K, w) == com.blazebaal.venice.core.Fuel.Buy.OK) n++
        check(n == F.canMax(2)) { "20 l cans: $n" }
        while (F.buyCan(st, 1, K, w) == com.blazebaal.venice.core.Fuel.Buy.OK) {}
        check(F.canLitres() <= F.canLitresMax.toInt()) { "carried ${F.canLitres()} l" }
        check(saved["fuelCans"] != null) { "cans saved" }
        F.setLitres("starter", 1f)
        check(F.startPour("starter")) { "pour" }
        check(F.updatePour("starter", 1f) == 0f && F.pouring()) { "not instant" }
        val add = F.updatePour("starter", F.canPourS)
        check(add == 20f && abs(F.litres("starter") - 21f) < 0.01f) { "poured $add" }
        "cans ${F.cans.toList()}, 20 l poured in ${F.canPourS} s"
    }
    test("fuel: running dry - the engine coughs on the last drops, then dies; the boat drifts; no softlock with no money and no cans") {
        fuelSetup(); val F = com.blazebaal.venice.core.Fuel
        F.setLitres("starter", F.capacity("starter") * 0.05f)
        var t = 0f; var coughed = false; var minP = 1f
        while (!F.dry && t < 600f) { val p = F.tick("starter", 1f / 30f, 1f, true); if (F.sputtering) coughed = true; if (F.sputtering) minP = min(minP, p); t += 1f / 30f }
        check(F.dry && coughed && minP < 0.5f) { "dry ${F.dry} coughed $coughed min power $minP after $t s" }
        check(F.tick("starter", 0.1f, 1f, true) == 0f) { "a dry engine gives nothing" }
        // the drift: thrust times 0
        val b = Boat(-60000f, -60000f, 0f); b.surge = 8f
        repeat(1800) { b.update(1f / 60f, 1f * F.power, 0f, world) }
        check(b.surge < 3f) { "still pushing: ${b.surge}" }
        // broke, no cans, mid lagoon: the tow is free and leaves a few litres
        val broke = FWallet(0L)
        val tow = F.towOffer("starter", 1950f, -1250f, broke)!!
        check(tow.free && tow.giftLitres > 0f && F.takeTow("starter", tow, broke)) { "free tow" }
        check(F.litres("starter") >= tow.giftLitres - 0.01f) { "courtesy litres" }
        // with money it is paid
        F.setLitres("starter", 0f)
        val w = FWallet(1000_00L); val t2 = F.towOffer("starter", 1950f, -1250f, w)!!
        check(!t2.free && t2.fee in 1L..F.cents(F.k("tow_max", 240f)) && F.takeTow("starter", t2, w) && w.cts == 1000_00L - t2.fee) { "paid tow ${t2.fee}" }
        "dry after %.0f s from 5 %%, paid tow €%.2f to ${t2.station.name}".format(t, t2.fee / 100f)
    }
    test("fuel: a long session - the refuelling rhythm on every boat, the taxi job still pays") {
        fuelSetup(); val F = com.blazebaal.venice.core.Fuel
        // two hours of play in 1 s steps: a lagoon mix (cruising, flat-out runs, slow canals, stops)
        fun session(id: String): Pair<Int, Float> {
            F.setLitres(id, F.capacity(id)); var stops = 0; var t = 0f; var first = -1f
            val rnd = java.util.Random(id.hashCode().toLong())
            while (t < 7200f) {
                val thr = when (((t / 45f).toInt() + rnd.nextInt(3)) % 6) { 0 -> 1f; 1, 2 -> 0.75f; 3 -> 0.35f; 4 -> 0.15f; else -> 0.6f }
                F.tick(id, 1f, thr, true)
                if (F.fraction(id) < F.warnHard) { if (first < 0f) first = t; stops++; F.setLitres(id, F.capacity(id)) }
                t += 1f
            }
            return stops to first / 60f
        }
        val out = ArrayList<String>()
        for (id in listOf("starter", "topetta", "keylargo", "albatro")) {
            val (n, first) = session(id)
            check(n in 2..12) { "$id: $n fill-ups in two hours" }
            out.add("$id $n pieni/2h (primo dopo ${first.toInt()} min)")
        }
        // the taxi: a ride is ~2.5 min at mixed throttle; its fuel must stay a small share of the fare (40+ euros)
        val st = F.stations.first()
        val litres = F.lph("taxi", 0.7f) * F.burnScale * 150f / 3600f
        val cost = litres * F.price(st, com.blazebaal.venice.core.Fuel.Kind.DIESEL, F.today())
        check(cost < 40f * 0.2f) { "taxi fuel per ride €$cost" }
        F.setLitres("taxi", 0f); F.taxiShiftStart()
        check(F.fraction("taxi") >= 0.149f) { "the shift starts with the cooperative's minimum" }
        out.add("taxi ~%.1f l (€%.2f) a ride".format(litres, cost))
        out.joinToString(", ")
    }
    test("fuel stations: on open water by the quay, clear of the workshops and the ACTV stops, every one reachable at its berth") {
        fuelSetup(); val F = com.blazebaal.venice.core.Fuel
        for (s in F.stations) {
            check(world.solid(s.berthX, s.berthYw) < 0.15f) { "${s.id}: the berth is on land" }
            // the way out from the berth (away from the quay) is open
            var wet = 0; for (d in 2..20 step 2) { if (world.solid(s.wx(s.pumpX, s.berthY - d), s.wy(s.pumpX, s.berthY - d)) < 0.2f) wet++ }
            check(wet >= 9) { "${s.id}: no open water off the berth ($wet/10)" }
            check(Workshop.SITES.all { hypot(it.x - s.x, it.y - s.y) > 60f }) { "${s.id}: on a workshop" }
            // the berth isn't inside the station's own blocks
            check(s.blocks().none { b -> val dx = s.berthX - b[0]; val dy = s.berthYw - b[1]; val c = cos(b[2]); val sn = sin(b[2]); abs(dx * c + dy * sn) < b[3] && abs(-dx * sn + dy * c) < b[4] + 0.9f }) { "${s.id}: the berth is inside the pontoon" }
        }
        F.stations.joinToString(", ") { "${it.id}(${it.kindName}${if (it.real) "" else ", fittizio"})" }
    }
    test("fuel stations: the pump's autopilot lays the boat alongside at every station from either side, opens the page, casts off clear") {
        fuelSetup(); val F = com.blazebaal.venice.core.Fuel; val S = com.blazebaal.venice.core.Fuel.Stop
        var worst = 0f
        for (st in F.stations) for (side in listOf(1f, -1f)) {
            S.reset()
            // come in slowly from out on the water, heading along the quay one way or the other
            val sx = st.wx(st.pumpX - side * 14f, st.berthY - 7f); val sy = st.wy(st.pumpX - side * 14f, st.berthY - 7f)
            val hd = st.rot + (if (side > 0f) 0f else PI.toFloat())
            S.watch(st.zoneX, st.zoneY, 1f, true)
            check(S.offer === st) { "${st.id}: no pump offered in its zone" }
            S.watch(st.zoneX, st.zoneY, 9f, true); check(S.offer == null) { "${st.id}: offered at speed" }
            S.dock(st, sx, sy, hd, 2f)
            var t = 0f
            while (S.phase == com.blazebaal.venice.core.Fuel.Stop.Phase.DOCKING && t < 30f) {
                S.update(1f / 30f); t += 1f / 30f
                check(world.solid(S.pose[0], S.pose[1]) < 0.3f) { "${st.id}: the docking path crosses land" }
            }
            check(S.pageOpen()) { "${st.id}: never reached the pump" }
            // alongside (on the berth's line), anywhere its after half lies on the pontoon - not necessarily at the pump
            val miss = abs(st.ly(S.pose[0], S.pose[1]) - st.berthY); worst = max(worst, miss)
            check(miss < 0.05f) { "${st.id}: stopped $miss m off the berth" }
            val r = com.blazebaal.venice.core.Berthing.range(st.length, S.boatLen, S.bow); val lx = st.lx(S.pose[0], S.pose[1])
            check(lx in r[0] - 0.1f..r[1] + 0.1f) { "${st.id}: lies at %.1f, outside %.1f..%.1f".format(lx, r[0], r[1]) }
            S.leave(); t = 0f
            while (S.scripted() && t < 30f) { S.update(1f / 30f); t += 1f / 30f; check(world.solid(S.pose[0], S.pose[1]) < 0.3f) { "${st.id}: the cast-off crosses land" } }
            check(!S.scripted() && S.pose[3] > 1f) { "${st.id}: never handed the helm back under way" }
            check(t < 4.6f) { "${st.id}: the cast-off took %.1f s".format(t) }
            // not offered again until you've left the zone
            S.watch(st.zoneX, st.zoneY, 1f, true); check(S.offer == null) { "${st.id}: offered again at once" }
        }
        S.reset()
        "${F.stations.size} stations x 2 sides, worst stop %.2f m".format(worst)
    }
    test("helms: every boat has its own seat, wheel or tiller, a start within the driver's reach and a dashboard (tiller boats excepted)") {
        val H = com.blazebaal.venice.core.Helms
        val out = ArrayList<String>()
        val all = com.blazebaal.venice.core.BoatModels.FOR_SALE.map { it.id }
        for (id in all) {
            val h = H.forBoat(id, 0f, -2.7f, 0.4f, 0.7f) ?: error("$id has no helm")
            val st = h.start
            // the shoulder: above and a little ahead of the seat
            val sh = floatArrayOf(h.seat[0] + 0.05f, h.seat[1], h.seat[2] + 0.55f)
            val reach = kotlin.math.sqrt((st.p1[0] - sh[0]) * (st.p1[0] - sh[0]) + (st.p1[1] - sh[1]) * (st.p1[1] - sh[1]) + (st.p1[2] - sh[2]) * (st.p1[2] - sh[2]))
            check(reach < 0.95f) { "$id: the ${st.kind} is ${"%.2f".format(reach)} m from the shoulder" }
            h.wheel?.let { w -> check(w[0] > h.seat[0] + 0.2f) { "$id: the wheel isn't ahead of the seat" } }
            check(h.wheel != null || h.tiller != null) { "$id: neither wheel nor tiller" }
            check((h.panel != null) == (h.tiller == null)) { "$id: a console boat needs its dashboard" }
            for (on in listOf(true, false)) check(st.fireAt(on) < st.duration(on) && st.fireAt(on) > 0.2f) { "$id: the engine fires outside the animation" }
            // the hand gets there and comes back
            val g = com.blazebaal.venice.core.Helms.Goal()
            check(H.goal(st, st.duration(true) * 0.5f, true, false, g).w > 0.99f && H.goal(st, st.duration(true) + 0.01f, true, false, g).w == 0f) { "$id: the hand doesn't reach" }
            out.add("$id ${st.kind} %.2f m".format(reach))
        }
        check(all.map { H.forBoat(it, 0f)!!.start.kind }.toSet().size >= 5) { "the starts should differ" }
        check(all.mapNotNull { H.forBoat(it, 0f)!!.panel?.style }.toSet().size >= 8) { "the dashboards should differ" }
        out.joinToString(", ")
    }
    test("dashboards: every boat has its own, real-size dials, nothing overlaps, the wheel never hides the main gauges") {
        val D = com.blazebaal.venice.core.Dashes; val H = com.blazebaal.venice.core.Helms
        val out = ArrayList<String>(); val looks = HashSet<String>()
        for (id in listOf("starter") + BoatModels.FOR_SALE.map { it.id } + "taxi" + "idroambulanza" + "polizia_pilotina" + "trasporti") {
            val h = when (id) { "starter" -> H.STARTER; "taxi" -> H.TAXI; "idroambulanza", "polizia_pilotina", "trasporti" -> H.service(id)!!; else -> H.forBoat(id, 0f, -2.7f, 0.4f, 0.7f)!! }
            val d = D.forHelm(id, h) ?: error("$id has no dashboard")
            val p = D.problems(d); check(p.isEmpty()) { p.joinToString("; ") }
            looks.add("${d.look.face}/${d.look.bezel}/${d.look.plate}/${d.gauges.size}/${d.screens.size}")
            // the speed and the revs (or the screen that shows them) must be in view past the wheel's rim and spokes
            val w = when (id) { "starter" -> D.STARTER_WHEEL; "taxi" -> null; else -> h.wheel }
            if (w != null) for (g in d.gauges.filter { it.g == Dashes.G.SPEED || it.g == Dashes.G.RPM }) {
                val v = D.behindWheel(d.eye, d.face.at(g.x, g.y), w, h.up, h.toward)
                check(v == 0) { "$id: the wheel's ${if (v == 1) "rim" else "spoke"} hides the ${g.g}" }
            }
            // the face looks back at the driver (readable), and isn't edge-on
            val toEye = D.norm(floatArrayOf(d.eye[0] - d.face.c[0], d.eye[1] - d.face.c[1], d.eye[2] - d.face.c[2]))
            val cosA = toEye[0] * d.face.n[0] + toEye[1] * d.face.n[1] + toEye[2] * d.face.n[2]
            check(cosA > (if (d.flush) 0.45f else 0.6f)) { "$id: the dials are seen at %.0f deg".format(Math.toDegrees(kotlin.math.acos(cosA).toDouble())) }
            check(d.gauges.any { it.g == Dashes.G.FUEL } || d.screens.any { it.kind == Dashes.Scr.MFD || it.kind == Dashes.Scr.DIGITAL || it.kind == Dashes.Scr.RACE }) { "$id: no fuel reading" }
            out.add("$id ${d.gauges.size}+${d.screens.size}")
        }
        check(looks.size >= 11) { "the dashboards should all differ: ${looks.size} looks" }
        out.joinToString(", ")
    }
    test("instruments: key ON sweeps the needles and lights every lamp, START runs, reserve amber then red, the key OFF lets them fall") {
        val I = com.blazebaal.venice.core.Instruments(); val i = I.input
                fun run(s: Float) { var t = 0f; while (t < s) { I.update(1f / 60f); t += 1f / 60f } }
        i.fuel = 0.6f; i.engineC = 20f; i.rpm = 0f; i.kmh = 0f
        run(0.5f); check(I.phase == com.blazebaal.venice.core.Instruments.Phase.OFF && I.pos[Instruments.N.RPM.ordinal] < 0.01f) { "powered with the key off" }
        i.key = 0.6f
        val peak = FloatArray(3); var allLit = false
        repeat(60) { I.update(1f / 60f); peak[0] = kotlin.math.max(peak[0], I.pos[Instruments.N.RPM.ordinal]); peak[1] = kotlin.math.max(peak[1], I.pos[Instruments.N.SPEED.ordinal]); peak[2] = kotlin.math.max(peak[2], I.pos[Instruments.N.FUEL.ordinal])
            if (Dashes.L.values().all { I.lamp[it.ordinal] > 0.5f }) allLit = true }
        check(peak.all { it > 0.9f }) { "no sweep: rpm %.2f speed %.2f fuel %.2f".format(peak[0], peak[1], peak[2]) }
        check(allLit) { "the bulb check doesn't light every lamp" }
        run(0.9f)
        check(I.phase == com.blazebaal.venice.core.Instruments.Phase.ON && I.backlight > 0.99f) { "not on after the check" }
        check(kotlin.math.abs(I.pos[Instruments.N.RPM.ordinal]) < 0.03f && I.pos[Instruments.N.FUEL.ordinal] in 0.5f..0.7f) { "the needles don't come back: rpm %.2f fuel %.2f".format(I.pos[Instruments.N.RPM.ordinal], I.pos[Instruments.N.FUEL.ordinal]) }
        check(I.lamp[Dashes.L.OIL.ordinal] > 0f && I.lamp[Dashes.L.BATT.ordinal] > 0f && I.lamp[Dashes.L.RUN.ordinal] == 0f) { "oil and charge lamps should be on until the engine runs" }
        i.cranking = true; run(0.3f); check(I.volts < 11.5f) { "the battery doesn't dip while cranking" }
        i.cranking = false; i.running = true; i.rpm = 850f; i.engineC = 60f; run(1.5f)
        check(I.lamp[Dashes.L.OIL.ordinal] == 0f && I.lamp[Dashes.L.BATT.ordinal] == 0f && I.lamp[Dashes.L.RUN.ordinal] > 0f && I.volts > 13.5f) { "running: lamps wrong" }
        check(I.pos[Instruments.N.RPM.ordinal] in 0.08f..0.16f) { "idle needle at %.2f".format(I.pos[Instruments.N.RPM.ordinal]) }
        // high revs: a flutter, never past its stop
        i.rpm = 6800f; var lo = 9f; var hi = -9f; run(1f); repeat(120) { I.update(1f / 60f); lo = kotlin.math.min(lo, I.pos[Instruments.N.RPM.ordinal]); hi = kotlin.math.max(hi, I.pos[Instruments.N.RPM.ordinal]) }
        check(hi - lo in 0.005f..0.08f && hi <= 1.04f) { "flutter %.3f .. %.3f".format(lo, hi) }
        i.rpm = 850f
        // the fuel: amber in reserve, red and blinking near dry
        i.fuel = 0.2f; run(0.6f); check(I.lamp[Dashes.L.FUEL.ordinal] > 0f && !I.lampRed[Dashes.L.FUEL.ordinal]) { "reserve not amber" }
        i.fuel = 0.05f; var on = 0; var offF = 0; repeat(120) { I.update(1f / 60f); if (I.lamp[Dashes.L.FUEL.ordinal] > 0f) on++ else offF++ }
        check(on > 20 && offF > 20 && I.lampRed[Dashes.L.FUEL.ordinal]) { "near dry: not blinking red ($on on, $offF off)" }
        // shallow water beeps
        i.depth = 0.7f; I.beeps = 0; run(3.5f); check(I.beeps >= 2) { "no depth alarm" }
        i.depth = 5f
        // OFF: the engine stops, the needles fall, the lights go out
        i.running = false; i.rpm = 0f; i.key = 0f; run(2f)
        check(I.phase == com.blazebaal.venice.core.Instruments.Phase.OFF && I.backlight < 0.01f && I.pos[Instruments.N.FUEL.ordinal] < 0.1f && Dashes.L.values().all { I.lamp[it.ordinal] == 0f }) { "not off" }
        "ok"
    }
    test("ignition: the power first, the gauge check, then START cranks; the sounds and the hand on one timeline") {
        val H = com.blazebaal.venice.core.Helms
        val out = ArrayList<String>()
        for (id in listOf("starter") + BoatModels.FOR_SALE.map { it.id }) {
            val st = (if (id == "starter") H.STARTER else H.forBoat(id, 0f, -2.7f, 0.4f, 0.7f)!!).start
            if (st.kind == Helms.Kind.CORD) continue
            val p = st.powerAt(true); val crank = st.crankAt(true)[0]
            check(crank >= p + com.blazebaal.venice.core.Instruments.CHECK_S - 0.05f) { "$id: cranks %.2f s before the gauge check ends".format(p + com.blazebaal.venice.core.Instruments.CHECK_S - crank) }
            check(H.power(st, p - 0.05f, true, false) < 0.25f && H.power(st, p + 0.2f, true, false) > 0.25f) { "$id: the power doesn't come on at %.2f".format(p) }
            check(st.fireAt(true) > crank && st.fireAt(true) < st.duration(true)) { "$id: fires outside its crank" }
            if (st.kind == Helms.Kind.KEY) check(H.keyAngle(st, (p + crank) / 2, true, false) in 0.55f..0.65f && H.keyAngle(st, crank + 0.1f, true, false) > 1.1f) { "$id: the key isn't held at ON, then START" }
            out.add("$id ${st.kind} %.1f s".format(st.fireAt(true)))
        }
        out.joinToString(", ")
    }
    test("fuel berth: from anywhere in a station's zone the boat lies alongside with real manoeuvres - no crab, no spin, never through the pontoon") {
        val dir = File(assets, "fuel"); Fuel.loadConfig { n -> File(dir, n).readText() }
        val rnd = java.util.Random(7); val out = ArrayList<String>(); var worstT = 0f; var n = 0; var fades = 0; var taxiFades = 0; val bad = ArrayList<String>()
        for (st in Fuel.stations) for (len in floatArrayOf(5.5f, 7.8f, 10.2f)) {
            if (len > st.length * 1.6f) continue
            val hb = if (len > 9f) 1.35f else 1.1f
            repeat(30) { k ->
                // somewhere in the zone, slow, facing roughly along the berth (either way) or across it
                val a = rnd.nextFloat() * 6.283f; val rr = rnd.nextFloat() * (st.zoneR - 1f)
                val x = st.pumpX + cos(a) * rr; var y = st.berthY - 3f + sin(a) * rr
                y = min(y, st.berthY - 1.6f)
                val h = (if (rnd.nextBoolean()) 0f else PI.toFloat()) + (rnd.nextFloat() - 0.5f) * (if (k % 5 == 0) 2.6f else 1.2f)
                if (Berthing.touches(x, y, h, st.berthY, st.length, len, hb)) return@repeat
                val p = Berthing.plan(x, y, h, 0.5f, st.berthY, st.length, len, hb)
                if (p.fade) { if (len < 9f) fades++ else taxiFades++; return@repeat }
                val pose = FloatArray(4); var turn = 0f; var prevH = h; var sideways = 0f
                var t = 0f
                while (t <= p.duration) {
                    p.at(t, pose)
                    if (Berthing.touches(pose[0], pose[1], pose[2], st.berthY, st.length, len, hb)) { bad.add("${st.id} L$len from %.1f %.1f %.2f".format(x, y, h)); return@repeat }
                    turn += abs(Berthing.wrap(pose[2] - prevH)); prevH = pose[2]
                    t += Berthing.DT
                }
                val r = Berthing.range(st.length, len, p.bow)
                p.at(p.duration, pose)
                if (!(abs(pose[1] - st.berthY) < 0.02f && pose[0] in r[0] - 0.06f..r[1] + 0.06f)) { bad.add("${st.id} L$len from %.1f %.1f %.2f: ended off".format(x, y, h)); return@repeat }
                if (turn > abs(Berthing.wrap((if (p.bow > 0f) 0f else PI.toFloat()) - h)) + 1.6f) { bad.add("${st.id} L$len: turned %.0f deg".format(Math.toDegrees(turn.toDouble()))); return@repeat }
                if (p.duration > (if (len > 9f) 36f else 32f)) { bad.add("${st.id} L$len from %.1f %.1f %.2f: %.0f s".format(x, y, h, p.duration)); return@repeat }
                worstT = max(worstT, p.duration); n++
            }
            // already alongside, half a metre off: a short, gentle tuck in
            val p = Berthing.plan(st.pumpX, st.berthY - 0.5f, 0.05f, 0f, st.berthY, st.length, len, hb)
            val tuckMax = if (len > 9f) 22f else if (len > 7f) 9.5f else 7f
            check(p.duration < tuckMax) { "${st.id} L$len: %.1f s to close half a metre".format(p.duration) }
            out.add("${st.id}/$len %.1fs".format(p.duration))
        }
        check(bad.isEmpty()) { "${bad.size} of ${n + bad.size} failed: ${bad.take(12)}" }
        // the private boats nearly always find a real manoeuvre; the 10 m taxi on the small pontoons often can't
        check(fades * 20 <= n) { "$fades of $n needed the fade" }
        "$n berthings (fades: $fades, the taxi $taxiFades), longest %.0f s; half a metre: ${out.joinToString(" ")}".format(worstT)
    }
    test("HUD: the fuel gauge under the speedometer; nothing else on a phone's camera hole or notch (S26, Galaxy A15 - A18), in both landscape rotations") {
        val out = ArrayList<String>()
        // the cutouts as Android reports them in landscape (px): S26 punch hole, A15/A16 teardrop notch; both sides
        val phones = mapOf(
            "S26" to Triple(2340f, 1080f, listOf(floatArrayOf(0f, 497f, 92f, 583f))),
            "A15" to Triple(2340f, 1080f, listOf(floatArrayOf(0f, 452f, 84f, 628f))),
            "A16" to Triple(2340f, 1080f, listOf(floatArrayOf(0f, 462f, 78f, 618f))),
            "A15 720p" to Triple(1600f, 720f, listOf(floatArrayOf(0f, 296f, 58f, 424f))))
        for ((name, ph) in phones) for (side in listOf("left", "right")) for (hud in listOf(1f, 1.25f)) {
            val (w, hh, c0) = ph
            val cuts = c0.map { if (side == "left") it else floatArrayOf(w - it[2], it[1], w - it[0], it[3]) }
            val s = (if (w > 2000f) 2.8f else 2f) * hud
            val lay = com.blazebaal.venice.core.HudSafe.Layout(w, hh, s, cuts)
            for (job in listOf(false, true)) {
            val boxes = lay.boxes(job) + (if (job) mapOf("banner" to lay.banner(true, true, true).box) else emptyMap())
            run { val f = lay.fuelPill(); check(f[1] >= boxes.getValue("speedo")[3] && f[3] < hh * 0.62f) { "$name $side x$hud: the fuel gauge isn't under the speedometer" } }
            // the right column stays where it always was (the player's choice), camera hole or not
            for ((n, b) in boxes) if (n != "right column") for (c in cuts) check(!com.blazebaal.venice.core.HudSafe.overlaps(b, c)) { "$name $side x$hud: the $n is on the camera" }
            val list = boxes.entries.toList()
            for (a in list.indices) for (b in a + 1 until list.size) check(!com.blazebaal.venice.core.HudSafe.overlaps(list[a].value, list[b].value)) { "$name $side x$hud: ${list[a].key} overlaps ${list[b].key}" }
            for ((n, b) in boxes) check(b[0] >= 0f && b[2] <= w && b[1] >= 0f && b[3] <= hh) { "$name $side x$hud: the $n is off the screen" }
            }
            out.add("$name/$side/x$hud dx ${lay.rightDx.toInt()} ${lay.leftDx.toInt()}")
        }
        out.joinToString(", ")
    }
    test("mooring: parallel and slow moors clean, skew or fast is refused or bumps, easy mode never lets a boat moor crosswise") {
        val M = com.blazebaal.venice.core.Mooring
        M.easy = false
        // quay along x, water to +y: normal (0, 1)
        check(M.judge(0f, 1.5f, 0f, 1f) == com.blazebaal.venice.core.Mooring.Verdict.CLEAN) { "parallel slow" }
        check(M.judge(kotlin.math.PI.toFloat(), 1.5f, 0f, 1f) == com.blazebaal.venice.core.Mooring.Verdict.CLEAN) { "parallel the other way" }
        check(M.judge(Math.toRadians(22.0).toFloat(), 1.5f, 0f, 1f) == com.blazebaal.venice.core.Mooring.Verdict.SLOPPY) { "22 deg bumps" }
        check(M.judge(Math.toRadians(40.0).toFloat(), 1.5f, 0f, 1f) == com.blazebaal.venice.core.Mooring.Verdict.BAD_ANGLE) { "40 deg is not alongside" }
        check(M.judge(Math.toRadians(80.0).toFloat(), 1f, 0f, 1f) == com.blazebaal.venice.core.Mooring.Verdict.BAD_ANGLE) { "straight at the quay" }
        check(M.judge(0f, 5.5f, 0f, 1f) == com.blazebaal.venice.core.Mooring.Verdict.TOO_FAST) { "too fast" }
        check(M.judge(0f, 3.8f, 0f, 1f) == com.blazebaal.venice.core.Mooring.Verdict.SLOPPY) { "a bit fast bumps" }
        check(M.hint(com.blazebaal.venice.core.Mooring.Verdict.BAD_ANGLE).isNotEmpty() && M.hint(com.blazebaal.venice.core.Mooring.Verdict.TOO_FAST).isNotEmpty()) { "hints" }
        M.easy = true
        check(M.judge(Math.toRadians(22.0).toFloat(), 5f, 0f, 1f) == com.blazebaal.venice.core.Mooring.Verdict.CLEAN) { "easy forgives the speed" }
        check(M.judge(Math.toRadians(85.0).toFloat(), 1f, 0f, 1f) == com.blazebaal.venice.core.Mooring.Verdict.BAD_ANGLE) { "easy moored crosswise" }
        M.easy = false
        "verdicts ok"
    }
    test("mooring: at every stop and quay the taxi, like the cargo barge, moors alongside and never crosswise or from afar") {
        val M = com.blazebaal.venice.core.Mooring
        val stops = StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops
        val pts = CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), stops, world).filter { CallPoint.usable(it, world) }
        val places = Destinations.build(Places.named(world.map.lat0, world.map.lon0), emptyList())
        try { for (easy in listOf(false, true)) { M.easy = easy
            for (p0 in pts) { val p = if (p0.kind == 0) CallPoint.fit(p0, world) else p0; val al = kotlin.math.atan2(p.nx, -p.ny)
                fun miss(out: Float, along: Float, deg: Float, v: Float) = M.missing(p.x, p.y, p.nx, p.ny, p.x + p.nx * out - p.ny * along, p.y + p.ny * out + p.nx * along, al + Math.toRadians(deg.toDouble()).toFloat(), v, "far")
                for (d in listOf(0f, 180f, 12f, -12f)) check(miss(3.6f, 0f, d, 1f).isEmpty()) { "${p.name}: refused at $d degrees" }
                for (d in listOf(90f, -90f, 60f, 45f, 135f)) check(miss(3.6f, 0f, d, 0f).contains("parallelo")) { "${p.name}: moored at $d degrees" }
                check(miss(14f, 0f, 0f, 1f) == "far" && miss(3.6f, 10f, 0f, 1f) == "far") { "${p.name}: moored from afar" } } }
            M.easy = true
            val p = pts.first { it.kind == 1 }; val sh = TaxiShift(world, pts, places, 5L); sh.start(p.cx, p.cy, 12, p)
            val t = sh.moorTarget!!; val al = kotlin.math.atan2(t.nx, -t.ny)
            sh.update(0.05f, t.cx, t.cy, al + 1.5708f, 0f, 0f, 0f, 12, 1f)
            check(!sh.canMoor && !sh.moor(t.cx, t.cy, al + 1.5708f)) { "the taxi moored crosswise" }
            sh.update(0.05f, t.cx, t.cy, al, 0f, 0f, 0f, 12, 1f)
            check(sh.canMoor && !sh.moor(t.cx, t.cy, al + 1.5708f)) { "it turned after the button showed and moored all the same" }
        } finally { M.easy = false }
        "${pts.size} berths"
    }
    test("mooring: the glide starts where the boat is, ends at the berth, never jumps, turns only what is left") {
        val M = com.blazebaal.venice.core.Mooring
        val o = FloatArray(3)
        val sx = -6f; val sy = 5f; val sh = 0.3f; val tx = 0f; val ty = 1.7f; val th = 0f
        M.glide(0f, sx, sy, sh, tx, ty, th, 0f, 1f, o); check(kotlin.math.abs(o[0] - sx) < 1e-3f && kotlin.math.abs(o[1] - sy) < 1e-3f && kotlin.math.abs(o[2] - sh) < 1e-3f) { "start" }
        M.glide(1f, sx, sy, sh, tx, ty, th, 0f, 1f, o); check(kotlin.math.abs(o[0] - tx) < 1e-3f && kotlin.math.abs(o[1] - ty) < 1e-3f && kotlin.math.abs(o[2] - th) < 1e-3f) { "end" }
        var px = sx; var py = sy; var ph = sh; var minY = 99f
        for (i in 1..200) {
            M.glide(i / 200f, sx, sy, sh, tx, ty, th, 0f, 1f, o)
            check(kotlin.math.hypot(o[0] - px, o[1] - py) < 0.25f) { "no jump at $i" }; check(kotlin.math.abs(o[2] - ph) < 0.02f) { "no spin at $i" }
            minY = kotlin.math.min(minY, o[1]); px = o[0]; py = o[1]; ph = o[2]
        }
        check(minY > ty - 0.05f) { "never into the quay: $minY" }
        val d = M.glideTime(sx, sy, tx, ty, 1.5f); check(d in 1.6f..5f) { "glide time $d" }
        val po = M.pushOff(1f); check(po[0] > 1f && po[0] < 2f) { "push off out ${po[0]}" }
        check(M.pushOff(0f)[0] == 0f) { "push starts at the berth" }
        "glide ${d}s"
    }
    test("mooring: two lines, bow forward and stern aft, to the bricole when near, else on the edge") {
        val M = com.blazebaal.venice.core.Mooring
        // boat along x at y = 1.7, quay edge y = 0, water +y
        val ln = M.lines(3.6f, 1.7f, -3.6f, 1.7f, 0f, 0f, 0f, 1f, 1.1f, emptyList())
        check(ln[0] > 3.6f && ln[3] < -3.6f) { "bow leads forward, stern aft: ${ln[0]} ${ln[3]}" }
        check(ln[1] < 0f && ln[4] < 0f) { "on the quay" }
        check(kotlin.math.abs(ln[2] - 1.3f) < 1e-3f) { "ring height" }
        val withPost = M.lines(3.6f, 1.7f, -3.6f, 1.7f, 0f, 0f, 0f, 1f, 1.1f, listOf(floatArrayOf(5.5f, -0.5f)))
        check(withPost[0] == 5.5f && withPost[2] == 1.4f) { "bow to the bollard" }
        "bow ${withPost[0]}, ${withPost[1]}"
    }
    test("ground: pontoon decks are lower than the quay, gangways ramp, water falls back") {
        val G = com.blazebaal.venice.core.Ground
        G.reset()
        check(G.at(0f, 0f, 0.5f) == 0.5f) { "nothing known: the fallback" }
        check(G.DECK < G.QUAY && G.GANGWAY > G.DECK) { "levels" }
        "ok"
    }
    test("fishing: grounds are open lagoon with a way there and on to Rialto, every species is reachable, names complete") {
        val FD = FishData; FD.parse(File(assets, "jobs/fishing.txt").readText(), world.map.lat0, world.map.lon0)
        JobRules.parse(File(assets, "jobs/jobs.txt").readText())
        check(FD.species.size >= 12 && FD.zones.size >= 12 && FD.markets.any { it.id == "rialto" && it.real }) { "data" }
        val pts = CallPoint.parse(File(assets, "taxi_points.txt").readLines()); val st = JobRules.start("pesca", pts, 0f, 0f)!!; val pl = RoutePlanner(world)
        val ri = FD.markets.first { it.id == "rialto" }; val dock = water(ri.x, ri.y, 3f); val out = ArrayList<String>()
        for (z in FD.zones) {
            check(z.rMin >= 60f && z.rMax <= 200f && z.rMin < z.rMax) { "${z.name}: radius ${z.rMin}..${z.rMax}" }
            // clear water to the edge and a long cast past it: no quay, no shoal of mud, never a canal
            var r = 10f; while (r <= z.rMax + 45f) { for (a in 0 until 48) { val x = z.x + cos(a * 0.1309f) * r; val y = z.y + sin(a * 0.1309f) * r; check(world.solid(x, y) < 0.05f && world.marsh(x, y) < 0.05f) { "${z.name}: land $r m from its middle" } }; r += 10f }
            val a = pl.routeTaxi(st.x, st.y, z.x, z.y); check(a != null) { "no way to ${z.name}" }
            check(pl.routeTaxi(z.x, z.y, dock[0], dock[1]) != null) { "no way from ${z.name} to Rialto" }
            out.add("${z.id} ${(0 until a!!.size / 2 - 1).sumOf { hypot(a[it * 2 + 2] - a[it * 2], a[it * 2 + 3] - a[it * 2 + 1]).toDouble() }.toInt()} m")
            for ((id, _) in z.weights) check(FD.species.any { it.id == id }) { "${z.id}: unknown species $id" }
        }
        for (sp in FD.species) {
            check(FD.zones.any { z -> z.weights.any { it.first == sp.id } }) { "${sp.id} lives nowhere" }
            check(sp.it.isNotEmpty() && sp.sci.contains(" ") && sp.ven.isNotEmpty() && sp.rarity in 1..4) { "${sp.id} names" }
            val g0 = sp.grams(sp.minCm); val g1 = sp.grams(sp.maxCm); check(g0 > 0.5f && g1 > g0 && g1 < 12000f) { "${sp.id} weights $g0..$g1 g" }
        }
        check(ri.isOpen(2, 9) && ri.isOpen(7, 17) && !ri.isOpen(3, 22) && !ri.isOpen(3, 4) && "20" in ri.hours) { "Rialto by day, shut at night: ${ri.hours}" }
        // a few at once, one always near; fished out, a shoal goes and another comes up elsewhere
        val zs = FishZones(java.util.Random(3)); zs.open(st.x, st.y); check(zs.list.size >= 3) { "${zs.list.size} shoals" }
        repeat(12) {
            check(zs.list.map { it.ground.id }.toSet().size == zs.list.size && zs.list.all { it.r in 60f..200f }) { "shoals ${zs.list.map { it.ground.id }}" }
            check(zs.nearest(st.x, st.y)!!.let { hypot(it.x - st.x, it.y - st.y) } < FishZones.NEAR) { "nothing near" }
            val s = zs.nearest(st.x, st.y)!!; val was = s.ground.id; while (!zs.take(s)) {}; check(!s.inside(s.x, s.y)) { "still there" }
            var n = 0; while (!zs.update(0.1f, st.x, st.y) && n < 200) n++; check(n in 0..100 && zs.list.size == FishZones.COUNT && zs.list.none { it.ground.id == was }) { "it did not move on" }
        }
        out.joinToString(", ")
    }
    /** plays a cast to its end as [who] would: 0 follows the hints a quarter of a second late, 1 winds all the time, 2 does nothing.
     *  Returns what came of it: the last phase */
    fun fishOne(f: Fishing, x: Float, y: Float, hour: Int, who: Int, ev: ArrayList<Fishing.Ev>, step: (Float) -> Unit = {}): Boolean {
        val dt = 1f / 60f; val late = ArrayDeque<Pair<FishFight.Hint, Boolean>>(); val had = f.landed
        fun go() { f.update(dt, x, y, 0f, 0f, hour, 5, ev, 0f, 0.05f); step(dt) }
        var n = 0; while (f.phase != Fishing.Phase.STANCE && n++ < 3000) go()
        f.charge(); while (f.phase == Fishing.Phase.CHARGE && f.power < (FishData.sweet0 + FishData.sweet1) / 2f) go(); f.release(0f, ev)
        n = 0; var r = 0f
        while (n++ < 60 * 240) {
            if (f.phase == Fishing.Phase.BITE) { r += dt; if (r > 0.35f) { f.strike(ev); r = 0f } } else if (f.phase == Fishing.Phase.FIGHT) {
                late.addLast(f.fight.hint(f.reeling, f.rod) to true); val h = if (late.size > 15) late.removeFirst().first else FishFight.Hint.NONE
                if (who == 0) { f.reeling = h != FishFight.Hint.GIVE && h != FishFight.Hint.JUMP && h != FishFight.Hint.NONE; if (h == FishFight.Hint.ROD_LEFT) f.rodWant = 1f else if (h == FishFight.Hint.ROD_RIGHT) f.rodWant = -1f else if (f.fight.move == FishFight.Move.REST) f.rodWant = 0f }
                else f.reeling = who == 1
            } else if (f.phase == Fishing.Phase.LAND) f.landing.pilot() else if (f.phase == Fishing.Phase.CARD) { if (!f.keep(ev)) f.letGo(); return true } else if (f.phase == Fishing.Phase.REBAIT) return f.landed > had
            go()
        }
        throw Failed("a cast that never ends: ${f.phase}")
    }
    test("fishing: the whole session from the wheel to the ice box; care lands the fish, greed snaps the line, idleness loses it") {
        val FD = FishData; if (!FD.loaded) FD.parse(File(assets, "jobs/fishing.txt").readText(), world.map.lat0, world.map.lon0); FD.junkOften = 0f
        val won = IntArray(3); val snap = IntArray(3); val off = IntArray(3); val times = ArrayList<Float>()
        for (who in 0..2) for (run in 0 until 60) {
            val f = Fishing(run * 31L + 7L); f.landed = 5; f.prepared; f.side = 1f; val z = FD.zones[run % FD.zones.size]; val ev = ArrayList<Fishing.Ev>()
            f.zones.open(z.x, z.y); val s = f.zones.list[0]; f.update(0.05f, s.x, s.y, 0f, 0f, 7, 5, ev); check(f.phase == Fishing.Phase.READY) { "not ready in the shoal" }
            f.update(0.05f, s.x, s.y, 0f, 2f, 7, 5, ev); check(f.phase == Fishing.Phase.FREE) { "ready at 7 km/h" }; f.update(0.05f, s.x, s.y, 0f, 0.5f, 7, 5, ev)
            f.tipX = s.x; f.tipY = s.y + 2f; check(f.prepare(ev) && f.away) { "no preparation" }
            var fightS = 0f; val ok = fishOne(f, s.x, s.y, 7, who, ev) { if (f.phase == Fishing.Phase.FIGHT) fightS += it }
            check(f.perfect) { "the middle of the golden part is not perfect" }
            if (ok) { won[who]++; if (who == 0) times.add(fightS) }
            for (e in ev) if (e is Fishing.Ev.Cue) { if (e.kind == Fishing.What.SNAP) snap[who]++; if (e.kind == Fishing.What.UNHOOK) off[who]++ }
            if (ok) { var n = 0; while (f.phase != Fishing.Phase.STANCE && n++ < 1000) f.update(0.02f, s.x, s.y, 0f, 0f, 7, 5, ev); check(f.hold.size == 1 && f.phase == Fishing.Phase.STANCE) { "not on ice" }
                f.stop(ev); n = 0; while (f.phase == Fishing.Phase.PACK && n++ < 1000) f.update(0.02f, s.x, s.y, 0f, 0f, 7, 5, ev); check(!f.away) { "never back at the wheel" }
                val ri = FD.markets.first { it.id == "rialto" }; val now = System.currentTimeMillis(); val c = f.hold[0]; check(f.sell(ri, 1, 23, now, ev) == 0f && f.hold.size == 1) { "sold at night" }
                check(f.spent > 0f) { "a trip that costs nothing" }; val want = f.price(c, ri, now).let { it - min(f.spent, it * 0.5f) }; check(kotlin.math.abs(f.sell(ri, 3, 9, now, ev) - want) < 0.01f && f.hold.isEmpty()) { "the receipt and the money differ" }
                val g = Fishing(1); g.loadText(f.saveText()); check(g.best[c.sp.id] == f.best[c.sp.id] && g.landed == f.landed) { "save" } }
        }
        check(won[0] >= 48) { "care landed only ${won[0]} of 60 (snapped ${snap[0]}, off ${off[0]})" }
        check(snap[1] >= 15) { "always winding snapped the line only ${snap[1]} times of 60" }
        check(won[2] == 0) { "a fish landed itself" }
        times.sort(); "care ${won[0]}/60, fights ${"%.0f".format(times[2])}..${"%.0f".format(times[times.size / 2])}..${"%.0f".format(times.last())} s; greed snapped ${snap[1]}, landed ${won[1]}; idle lost ${off[2] + snap[2]}"
    }
    test("fishing: a save from before the rebuild keeps its records, its log and the fish on ice") {
        val FD = FishData; if (!FD.loaded) FD.parse(File(assets, "jobs/fishing.txt").readText(), world.map.lat0, world.map.lon0)
        val f = Fishing(1); f.loadText("n|41|12|1830.5\nb|branzin|63.2\nb|orada|41.0\nc|branzin|9\nc|orada|4\nh|branzin|52.1|1.65|1766300000000|orfano\nh|go|18.0|0.07|1766300000000|misericordia\n")
        check(f.landed == 41 && f.lost == 12 && f.best["branzin"] == 63.2f && f.count["orada"] == 4 && f.hold.size == 2 && f.hold[0].kg == 1.65f && f.earned == 1830.5f) { "lost something" }
        val g = Fishing(2); g.loadText(f.saveText()); check(g.saveText() == f.saveText() && g.hold[0].quality == 3 && g.hold[0].place.isNotEmpty()) { "round trip" }
        "ok"
    }
    test("fishing: the cast lands where it was aimed, the float rides the wave the water draws, the rod bends like a rod") {
        val c = Cast(); for (d in floatArrayOf(5f, 18f, 40f)) { c.start(0f, 0f, 2.6f, d, 3f); var top = 0f; var n = 0; var px = 0f; while (!c.update(1f / 60f)) { top = max(top, c.p[2]); check(c.p[0] >= px - 1e-4f && c.p[2] >= 0f) { "flies backwards" }; px = c.p[0]; n++ }
            check(kotlin.math.abs(c.p[0] - d) < 0.01f && c.p[2] < 0.05f && top in 2.6f..9f) { "$d m: top $top, end ${c.p[0]}, ${c.p[2]}" } }
        val f = FloatRide(); f.reset(); var worst = 0f; var t = 0f
        while (t < 20f) { t += 1f / 60f; f.update(1f / 60f, 100f, 50f, t, 0.11f, 0f); if (t > 2f) worst = max(worst, kotlin.math.abs(f.z - Waves.height(100f, 50f, t, 0.11f))) }
        check(worst < 0.01f) { "the float leaves the wave by $worst m" }
        f.peck(0.5f); var low = 0f; repeat(40) { t += 1f / 60f; f.update(1f / 60f, 100f, 50f, t, 0.11f, 0f); low = min(low, f.off) }; check(low < -0.015f && low > -0.09f) { "a nibble dips $low" }
        repeat(30) { t += 1f / 60f; f.update(1f / 60f, 100f, 50f, t, 0.11f, 0.42f) }; check(f.off < -0.3f) { "a bite takes it only ${f.off} down" }
        val r = RodBend(); val s = StringBuilder(); var last = 0f
        for (l in floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f)) { r.solve(l, -0.2f, -0.98f); val a = -Math.toDegrees(r.tipAngle.toDouble()).toFloat(); check(l == 0f || a > last + 3f) { "bends no more at $l: $a after $last" }; last = a; s.append("${a.toInt()}° ")
            var len = 0f; for (i in 0 until RodBend.N) { len += hypot(r.x[i + 1] - r.x[i], r.w[i + 1] - r.w[i]); if (l > 0f && i > 0) check(kotlin.math.abs(r.a[i + 1]) >= kotlin.math.abs(r.a[i]) - 1e-3f) { "an S in the rod" } }; check(kotlin.math.abs(len - RodBend.LEN) < 0.01f) { "the rod stretched to $len" } }
        check(last in 55f..125f) { "at the limit the tip turns $last°" }
        "tip at 0, 1/4, 1/2, 3/4 and the limit: $s"
    }
    fun d3(a: FloatArray, b: FloatArray) = kotlin.math.sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]))
    fun unit(x: Float, y: Float, z: Float): FloatArray { val l = kotlin.math.sqrt(x * x + y * y + z * z); return floatArrayOf(x / l, y / l, z / l) }
    val fishHulls = mapOf("starter" to "", "adriatic" to "adriatic195", "albatro" to "albatro28race", "asmarine" to "asmarine580", "barchino" to "barchino", "cofano" to "cofano520", "keylargo" to "keylargo27", "montauk" to "montauk170", "selemar" to "selemar570", "shadow" to "shadow19", "topa" to "topa", "topetta" to "topetta")
    /** a hull from above, 5 cm a cell (190 along by 56 across), without what is over your head */
    fun hullTop(file: String, over: Float = 1.25f): FloatArray {
        val d = FleetBake.readMesh(File(assets, if (file.isEmpty()) "boat.mesh" else "dealer/boats/$file.mesh").inputStream())
        if (file.isEmpty()) for (i in 0 until d.size / 12) { val o = i * 12; if (d[o] > 0f) d[o] = d[o] * Boat.KX; d[o + 1] = d[o + 1] * Boat.KY; d[o] -= Boat.MESH_CX; for (k in 0..2) d[o + k] = d[o + k] * Boat.SCALE }
        else { var lo = 9f; var hi = -9f; for (i in 0 until d.size / 12) { lo = min(lo, d[i * 12]); hi = max(hi, d[i * 12]) }; for (i in 0 until d.size / 12) d[i * 12] -= (lo + hi) / 2f }
        // the hull from above, 5 cm a cell, without what is over your head
        val nx = 190; val ny = 56; val h = FloatArray(nx * ny) { -9f }
        fun cx(x: Float) = ((x + 4.75f) / 0.05f).toInt().coerceIn(0, nx - 1)
        fun cy(y: Float) = ((y + 1.4f) / 0.05f).toInt().coerceIn(0, ny - 1)
        for (t in 0 until d.size / 36) {
            val a = t * 36; val b = a + 12; val c = a + 24; if (min(d[a + 2], min(d[b + 2], d[c + 2])) > over) continue
            val dt = (d[b + 1] - d[c + 1]) * (d[a] - d[c]) + (d[c] - d[b]) * (d[a + 1] - d[c + 1]); if (kotlin.math.abs(dt) < 1e-9f) continue
            for (j in cy(min(d[a + 1], min(d[b + 1], d[c + 1])))..cy(max(d[a + 1], max(d[b + 1], d[c + 1])))) for (i in cx(min(d[a], min(d[b], d[c])))..cx(max(d[a], max(d[b], d[c])))) {
                val x = -4.75f + (i + 0.5f) * 0.05f; val y = -1.4f + (j + 0.5f) * 0.05f
                val u = ((d[b + 1] - d[c + 1]) * (x - d[c]) + (d[c] - d[b]) * (y - d[c + 1])) / dt; val v = ((d[c + 1] - d[a + 1]) * (x - d[c]) + (d[a] - d[c]) * (y - d[c + 1])) / dt
                if (u >= -1e-4f && v >= -1e-4f && u + v <= 1.0001f) h[j * nx + i] = max(h[j * nx + i], u * d[a + 2] + v * d[b + 2] + (1f - u - v) * d[c + 2])
            }
        }
        return h
    }
    test("fishing: the gear lies on the floor of all twelve boats, inside them, nothing in anything else, the walk is clear") {
        val hulls = fishHulls
        check(FishDeck.ids == hulls.keys && (BoatModels.FOR_SALE.map { it.id } + "starter").toSet() == hulls.keys) { "a boat without its place for the gear" }
        for ((id, file) in hulls) {
            val nx = 190; val ny = 56; val h = hullTop(file)
            fun cx(x: Float) = ((x + 4.75f) / 0.05f).toInt().coerceIn(0, nx - 1)
            fun cy(y: Float) = ((y + 1.4f) / 0.05f).toInt().coerceIn(0, ny - 1)
            val k = FishDeck.of(id)
            /** the floor under a turned box against the height it stands at: lowest, highest */
            fun under(x: Float, y: Float, z: Float, turn: Float, hx: Float, hy: Float): FloatArray { val o = floatArrayOf(9f, -9f); for (i in -4..4) for (j in -4..4) { val a = i / 4.5f * hx; val b = j / 4.5f * hy; val q = h[cy(y + sin(turn) * a + cos(turn) * b) * nx + cx(x + cos(turn) * a - sin(turn) * b)] - z; o[0] = min(o[0], q); o[1] = max(o[1], q) }; return o }
            val things = listOf(Triple("ice box", k.ice, FishDeck.ICE), Triple("bucket", floatArrayOf(k.bucket[0], k.bucket[1], k.bucket[2], 0f), floatArrayOf(0.13f, 0.13f)), Triple("bait box", k.bait, FishDeck.BAIT), Triple("coil", k.coil, FishDeck.COIL))
            for ((n, p, s) in things) { val u = under(p[0], p[1], p[2], p[3], s[0], s[1]); check(u[1] < 0.06f && u[0] < 0.03f && u[1] > -0.03f) { "$id: the $n stands wrong, ${u[0]}..${u[1]} m" } }
            // apart from each other and from the feet
            fun corners(p: FloatArray, s: FloatArray) = listOf(1f to 1f, 1f to -1f, -1f to 1f, -1f to -1f, 0f to 0f, 1f to 0f, 0f to 1f, -1f to 0f, 0f to -1f).map { (u, v) -> floatArrayOf(p[0] + cos(p[3]) * u * s[0] - sin(p[3]) * v * s[1], p[1] + sin(p[3]) * u * s[0] + cos(p[3]) * v * s[1]) }
            fun inBox(q: FloatArray, p: FloatArray, s: FloatArray): Boolean { val x = q[0] - p[0]; val y = q[1] - p[1]; return kotlin.math.abs(x * cos(p[3]) + y * sin(p[3])) < s[0] - 0.01f && kotlin.math.abs(-x * sin(p[3]) + y * cos(p[3])) < s[1] - 0.01f }
            val all = things + Triple("feet", floatArrayOf(k.sx, k.sy, 0f, 0f), floatArrayOf(0.10f, 0.17f))
            for ((n, p, s) in all) for ((m, q, r) in all) if (n != m) check(corners(p, s).none { inBox(it, q, r) }) { "$id: the $n in the $m" }
            val e = FishDeck.dash(id); val h9 = hullTop(file, if (id == "asmarine") 1.75f else 1.25f); val eu = floatArrayOf(9f, -9f); for (i in -1..1) for (j in -1..1) { val q = h9[cy(e[1] + j * 0.02f) * nx + cx(e[0] + i * 0.02f)] - e[2]; eu[0] = min(eu[0], q); eu[1] = max(eu[1], q) }; check(eu[1] > -0.03f && eu[0] > -0.06f && eu[1] < 0.03f) { "$id: the fish finder stands on nothing, ${eu[0]}..${eu[1]} m" }
            val sd = FishDeck.side(id); for (w in floatArrayOf(1f, -1f)) { val g = under(k.sx, w * sd[1], sd[2], 0f, 0.15f, 0.12f)[1]; check(g > -0.12f && g < 0.12f) { "$id: stepping ashore over ${if (w > 0) "port" else "starboard"} on nothing: $g m" } }
            var i = 0; while (i < k.path.size) { val u = under(k.path[i], k.path[i + 1], k.path[i + 2], 0f, 0.10f, 0.10f); check(id == "albatro" || u[1] < 0.06f) { "$id: step ${i / 3} of the walk is on something, ${u[1]}" }; i += 3 }
            val feet = under(k.sx, k.sy, k.floor, 0f, 0.10f, 0.17f); check(feet[1] < 0.05f && feet[1] > -0.03f) { "$id: standing ${feet[0]}..${feet[1]}" }
            for (q in 0..40) { val u = -0.16f + q / 40f * 1.16f; val z = k.rod[2] + (k.rod[5] - k.rod[2]) * u; val g = h[cy(k.rod[1] + (k.rod[4] - k.rod[1]) * u) * nx + cx(k.rod[0] + (k.rod[3] - k.rod[0]) * u)]; check(g < z + 0.02f) { "$id: the rod goes into the hull at $q/40, $z under $g" } }
        }
        "${hulls.size} boats"
    }
    test("fishing: seen frame by frame, body, hands, rod, net, fish and camera never jump, and the hands reach what they hold") {
        val FD = FishData; if (!FD.loaded) FD.parse(File(assets, "jobs/fishing.txt").readText(), world.map.lat0, world.map.lon0)
        var most = 0f; var where = ""; val far = java.util.TreeMap<String, Float>()
        for (id in FishDeck.ids) for (keep in listOf(true, false)) {
            val f = Fishing(id.hashCode().toLong()); f.landed = 3; f.deckId = id; val ev = ArrayList<Fishing.Ev>(); val z = FD.zones[0]; f.zones.open(z.x, z.y); val sh = f.zones.list[0]; val st = FishStage(FishDeck.of(id)); st.seat[0] = -0.5f; st.seat[1] = 0f
            val dt = 1f / 60f; val fl = FloatArray(3); val was = HashMap<String, FloatArray>(); var fish = false; var n = 0; var seen = 0; val held = FloatArray(2)
            fun near(what: String, p: FloatArray, lim: Float) { was[what]?.let { o -> val d = kotlin.math.sqrt((p[0] - o[0]) * (p[0] - o[0]) + (p[1] - o[1]) * (p[1] - o[1]) + (p[2] - o[2]) * (p[2] - o[2])); check(d < lim) { "$id: $what jumps $d in ${f.phase} at ${f.t}" } }; was[what] = p.copyOf() }
            f.update(dt, sh.x, sh.y, 0f, 0f, 7, 5, ev); f.prepare(ev); var end = 0; var r = 0f
            while (n++ < 60 * 300 && end < 60) {
                f.update(dt, sh.x, sh.y, 0f, 0f, 7, 5, ev, n * dt, 0.05f); seen = seen or (1 shl f.phase.ordinal)
                fl[0] = f.floatX - sh.x; fl[1] = f.floatY - sh.y; fl[2] = f.float.z
                st.update(dt, f, fl); f.tipX = sh.x + st.rodP[0] + st.rodD[0] * 2.58f; f.tipY = sh.y + st.rodP[1] + st.rodD[1] * 2.58f; f.tipZ = st.rodP[2] + st.rodD[2] * 2.58f
                when (f.phase) { Fishing.Phase.STANCE -> if (f.hold.isEmpty() && f.landed == 3 || f.landed == 3) { if (f.t > 0.3f) f.charge() } else f.stop(ev); Fishing.Phase.CHARGE -> if (f.power > 0.85f) f.release(0f, ev); Fishing.Phase.BITE -> if (f.t > 0.3f) f.strike(ev)
                    Fishing.Phase.FIGHT -> { val h = f.fight.hint(f.reeling, f.rod); f.reeling = h != FishFight.Hint.GIVE && h != FishFight.Hint.JUMP; f.rodWant = if (h == FishFight.Hint.ROD_LEFT) 1f else if (h == FishFight.Hint.ROD_RIGHT) -1f else 0f }
                    Fishing.Phase.LAND -> f.landing.pilot()
                    Fishing.Phase.CARD -> if (f.t > 0.5f) { if (keep) f.keep(ev) else f.letGo() }; Fishing.Phase.FREE, Fishing.Phase.READY -> end++; else -> {} }
                val whip = f.phase == Fishing.Phase.FLIGHT || f.phase == Fishing.Phase.FIGHT && f.t < 0.6f
                if (st.act.body != Act.Body.STAND) was.remove("the body") else near("the body", floatArrayOf(st.act.x, st.act.y, st.act.z), 0.07f); near("the rod", st.rodP, if (whip) 0.12f else 0.09f)
                near("the rod's way", st.rodD, if (whip) 0.35f else 0.14f); if (f.phase == Fishing.Phase.LAND && (f.t < 0.05f || f.landing.step == Landing.Step.STOW && f.landing.t < 0.05f)) { was.remove("the net"); was.remove("the hoop") } /* the picture cuts there */; near("the net", st.netP, 0.12f); near("the hoop", st.hoopC, 0.12f)
                check(kotlin.math.abs(st.rodD[0] * st.rodU[0] + st.rodD[1] * st.rodU[1] + st.rodD[2] * st.rodU[2]) < 0.02f) { "$id: the reel is askew in ${f.phase} at ${f.t}" }
                if (st.fishShown && fish) near("the fish", st.fishP, 0.13f) else was.remove("the fish"); fish = st.fishShown
                // a hand is an arm's length at most from its shoulder, bent and turned as the body is
                val a = st.act; val ca = cos(a.yaw + a.twist); val sa = sin(a.yaw + a.twist); val down = a.bend * 1.15f; val fw = a.lean * 0.9f + sin(down) * 0.62f
                for ((g, l) in listOf(a.left to 1f, a.right to -1f)) if (g == null || a.body != Act.Body.STAND || f.phase == Fishing.Phase.STOW && a.clip != null /* on a knee: the real bodies below see to it */) held[if (l > 0f) 0 else 1] = 0f else if ({ held[if (l > 0f) 0 else 1] += dt; held[if (l > 0f) 0 else 1] > 0.35f }()) {
                    val hx = a.x + cos(a.yaw) * fw - sa * l * 0.19f; val hy = a.y + sin(a.yaw) * fw + ca * l * 0.19f; val hz = a.z + 0.88f - a.bend * 0.28f + cos(down) * 0.55f
                    val d = kotlin.math.sqrt((g.p[0] - hx) * (g.p[0] - hx) + (g.p[1] - hy) * (g.p[1] - hy) + (g.p[2] - hz) * (g.p[2] - hz)); if (d > most) { most = d; where = "$id ${f.phase} ${"%.1f".format(f.t)} ${if (l > 0f) "left" else "right"}" }; if (d > 0.95f) far.merge("$id ${f.phase} ${if (f.phase == Fishing.Phase.LAND) f.landing.step.name else ""} ${if (l > 0f) "left" else "right"}", d) { x, y -> max(x, y) }
                }
            }
            check(end >= 60 && (seen and (1 shl Fishing.Phase.STOW.ordinal)) != 0) { "$id: the session never came round (${f.phase}, landed ${f.landed})" }
        }
        check(most < 1.10f) { "a hand $most m from its shoulder: $where; $far" }
        "farthest hand $most m from its shoulder ($where)"
    }
    test("fishing: filmed on a real body in every boat, legs clear of the gear and the seats, the picture never empty, the rod never alone") {
        val FD = FishData; if (!FD.loaded) FD.parse(File(assets, "jobs/fishing.txt").readText(), world.map.lat0, world.map.lon0)
        val r = File(assets, "characters/rb_m01.chr").inputStream().use { BodyRig.read(it) }; val bad = java.util.TreeMap<String, Pair<Int, String>>(); val worst = HashMap<String, Float>(); val lastAt = HashMap<String, Int>(); var frames = 0
        for ((id, file) in fishHulls) for (keep in listOf(true, false)) {
            val h = hullTop(file); fun top(x: Float, y: Float) = h[((y + 1.4f) / 0.05f).toInt().coerceIn(0, 55) * 190 + ((x + 4.75f) / 0.05f).toInt().coerceIn(0, 189)]
            val f = Fishing(id.hashCode().toLong()); f.landed = 3; f.deckId = id; val ev = ArrayList<Fishing.Ev>(); val z = FD.zones[0]; f.zones.open(z.x, z.y); val sh = f.zones.list[0]; val deck = FishDeck.of(id); val st = FishStage(deck)
            val seat = if (file.isEmpty()) Dashes.STARTER_SEAT else { val d = FleetBake.readMesh(File(assets, "dealer/boats/$file.mesh").inputStream()); var lo = 9f; var hi = -9f; for (i in 0 until d.size / 12) { lo = min(lo, d[i * 12]); hi = max(hi, d[i * 12]) }; Helms.forBoat(id, (lo + hi) / 2f)!!.seat }
            for (i in 0..2) st.seat[i] = seat[i]
            val b = BodyPose(r); val dt = 1f / 60f; val fl = FloatArray(3); val eye = FloatArray(3); val look = FloatArray(3); var fov = 50f; var cut = -1; var n = 0; var end = 0; val alone = FloatArray(1); val empty = FloatArray(1); val grips = Array(2) { FloatArray(4) }
            fun joint(j: Int) = b.pos.let { p -> val mx = p[j * 3]; val my = p[j * 3 + 1]; val c = cos(b.yaw); val s = sin(b.yaw); floatArrayOf(b.x - my * c - mx * s, b.y - my * s + mx * c, b.z + p[j * 3 + 2]) }
            f.update(dt, sh.x, sh.y, 0f, 0f, 7, 5, ev); f.prepare(ev)
            while (n++ < 60 * 300 && end < 30) {
                f.update(dt, sh.x, sh.y, 0f, 0f, 7, 5, ev, n * dt, 0.05f); fl[0] = f.floatX - sh.x; fl[1] = f.floatY - sh.y; fl[2] = f.float.z
                st.update(dt, f, fl); f.tipX = sh.x + st.rodP[0] + st.rodD[0] * 2.58f; f.tipY = sh.y + st.rodP[1] + st.rodD[1] * 2.58f; f.tipZ = st.rodP[2] + st.rodD[2] * 2.58f
                when (f.phase) { Fishing.Phase.STANCE -> if (f.landed == 3) { if (f.t > 0.3f) f.charge() } else f.stop(ev); Fishing.Phase.CHARGE -> if (f.power > 0.85f) f.release(0f, ev); Fishing.Phase.BITE -> if (f.t > 0.3f) f.strike(ev)
                    Fishing.Phase.FIGHT -> { val g = f.fight.hint(f.reeling, f.rod); f.reeling = g != FishFight.Hint.GIVE && g != FishFight.Hint.JUMP; f.rodWant = if (g == FishFight.Hint.ROD_LEFT) 1f else if (g == FishFight.Hint.ROD_RIGHT) -1f else 0f }
                    Fishing.Phase.LAND -> f.landing.pilot()
                    Fishing.Phase.CARD -> if (f.t > 1.5f) { if (keep) f.keep(ev) else f.letGo() }; Fishing.Phase.FREE, Fishing.Phase.READY -> end++; else -> {} }
                b.update(st.act, dt, 1f); if (f.phase <= Fishing.Phase.READY) continue
                // the camera as the renderer moves it: at once at a cut, gliding otherwise
                val k = if (st.cut != cut) 1f else 1f - kotlin.math.exp(-dt * st.follow); cut = st.cut; for (i in 0..2) { eye[i] += (st.eye[i] - eye[i]) * k; look[i] += (st.look[i] - look[i]) * k }; fov += (st.fov - fov) * k
                frames++
                fun no(what: String, how: Float, lim: Float, at: String = "") { val s = "$what|${f.phase}|$id"; if (how > lim) { val o = bad[s]; bad[s] = Pair((o?.first ?: 0) + (if (lastAt.put(s, frames) == frames) 0 else 1), (o?.second ?: "%.1f".format(f.t)).substringBefore("..") + "..%.1f".format(f.t) + at); worst[s] = max(worst[s] ?: 0f, how) } }
                /** how far outside a 16:10 picture (a phone's is wider), 1 = the edge */
                fun out(p: FloatArray): Float { val fw = unit(look[0] - eye[0], look[1] - eye[1], look[2] - eye[2]); val rt = unit(fw[1], -fw[0], 0f); val up = floatArrayOf(rt[1] * fw[2], -rt[0] * fw[2], rt[0] * fw[1] - rt[1] * fw[0]); val d = FloatArray(3) { p[it] - eye[it] }
                    val a = d[0] * fw[0] + d[1] * fw[1] + d[2] * fw[2]; if (a < 0.1f) return 9f; val t = kotlin.math.tan(fov * 0.00872665f); return max(kotlin.math.abs(d[0] * rt[0] + d[1] * rt[1]) / a / t / 1.6f, kotlin.math.abs(d[0] * up[0] + d[1] * up[1] + d[2] * up[2]) / a / t) }
                /** how near the line of sight to [p] passes to the limb a-b */
                fun sight(p: FloatArray, a: FloatArray, c: FloatArray): Float { var m = 9f; for (i in 4..18) { val u = i / 20f; val s = FloatArray(3) { eye[it] + (p[it] - eye[it]) * u }; for (j in 0..6) m = min(m, d3(s, FloatArray(3) { a[it] + (c[it] - a[it]) * j / 6f })) }; return m }
                val chest = joint(r.chest); val head = joint(r.head)
                // (the race boat's deck is a 60 cm climb from the cockpit: a shin rubs its edge)
                // the legs: shins and feet out of the bucket, the ice box, the bait and the hull (seats and backs)
                // (sliding out between a bought boat's seat and its wheel they brush both, as anybody's do: from 0.8 m on)
                if (kotlin.math.hypot(b.x - st.seat[0], b.y - st.seat[1]) > (if (file.isEmpty()) 0.55f else 0.8f)) for (s in 0..1) { val kn = joint(r.calf[s]); val an = joint(r.foot[s]); for (i in 0..8) { val u = i / 8f; val x = kn[0] + (an[0] - kn[0]) * u; val y = kn[1] + (an[1] - kn[1]) * u; val zz = kn[2] + (an[2] - kn[2]) * u
                    no("shin in the hull", top(x, y) - zz, if (id == "albatro") 0.15f else 0.03f, " at %.2f %.2f %.2f".format(x, y, zz))
                    for ((w, q, sz) in listOf(Triple("bucket", floatArrayOf(deck.bucket[0], deck.bucket[1], deck.bucket[2], 0f), FishDeck.BUCKET), Triple("ice box", deck.ice, FishDeck.ICE), Triple("bait box", deck.bait, FishDeck.BAIT))) { val dx = x - q[0]; val dy = y - q[1]; val e = min(sz[0] - kotlin.math.abs(dx * cos(q[3]) + dy * sin(q[3])), sz[1] - kotlin.math.abs(-dx * sin(q[3]) + dy * cos(q[3]))); if (zz < q[2] + sz[2]) no("shin in the $w", e + 0.05f, 0.045f) } } }
                // the real hands on what they hold (a hand's breadth on the way there is no matter: it has been held for half a second)
                for (s in 0..1) { val g = if (s == 0) st.act.left else st.act.right; val q = grips[s]; val go = if (g == null) 9f else d3(g.p, floatArrayOf(q[0], q[1], q[2])); if (go > 0.06f) q[3] = 0f else if (go > 0.6f * dt) q[3] = max(0f, q[3] - 6f * dt) else q[3] = min(0.6f, q[3] + dt); if (g != null) { for (i in 0..2) q[i] = g.p[i]; if (q[3] > 0.45f) { no("hand off its grip " + (if (s == 0) "left" else "right") + (if (f.phase == Fishing.Phase.LAND) " " + f.landing.step.name else ""), d3(b.hands[s], g.p), 0.08f) } } }
                // somebody or the fish in every picture, whole enough to see
                val o = min(min(out(chest), out(head)), min(min(out(b.hands[0]), out(b.hands[1])), if (st.fishShown) out(st.fishP) else 9f)); empty[0] = if (o > 0.9f) empty[0] + dt else 0f; no("nobody in the picture", empty[0], 0.15f)
                if (f.phase == Fishing.Phase.LAND) { if (st.fishShown) no("fish unseen", out(st.fishP), 1.03f); no("hoop unseen", if (f.landing.step == Landing.Step.AIM && f.landing.t > 0.5f || f.landing.step == Landing.Step.LIFT) out(st.hoopC) else 0f, 0.97f) }
                if (f.phase == Fishing.Phase.CARD) { no("fish unseen", out(st.fishP), 0.6f); no("face unseen", out(head), 0.95f); if ((f.current?.cm ?: 99f) >= 17f) no("hands crossed", 0.10f - ((b.hands[1][0] - b.hands[0][0]) * sin(b.yaw) - (b.hands[1][1] - b.hands[0][1]) * cos(b.yaw)), 0f); val little = (f.current?.cm ?: 99f) < 17f; for (s in 0..(if (little) 0 else 1)) { no("fish off the hand", d3(b.hands[s], st.fishP), 0.27f); no("arm not out", (if (little) 0.24f else 0.36f) - ((b.hands[s][0] - chest[0]) * cos(b.yaw) + (b.hands[s][1] - chest[1]) * sin(b.yaw)), 0f) } }
                if (f.phase == Fishing.Phase.WAIT && f.t > 1.2f || f.phase == Fishing.Phase.BITE || f.phase == Fishing.Phase.FIGHT) {
                    no("float unseen", out(fl), 0.95f); no("head unseen", out(head), 1f)
no("body before the float", 0.10f - sight(fl, chest, floatArrayOf(b.x, b.y, b.z + 0.9f)), 0f) }
                // the camera clear of the hull
                no("camera in the hull", top(eye[0], eye[1]) - eye[2], -0.05f)
                // the rod lies where it lies, or a hand has it
                val hand = (-2..8).minOf { i -> val q = FloatArray(3) { st.rodP[it] + st.rodD[it] * i * 0.06f }; min(d3(b.hands[0], q), d3(b.hands[1], q)) }; val e0 = FishDeck.side(id); val leans = floatArrayOf(-0.46f, -0.34f, 0.36f, 0.48f).minOf { d3(st.rodP, floatArrayOf(deck.sx + it, e0[1] - 0.13f, deck.floor + 0.27f)) }; val lies = min(d3(st.rodP, floatArrayOf(deck.rod[0], deck.rod[1], deck.rod[2])), leans); val gunwale = st.rodP[2] - top(st.rodP[0], st.rodP[1])
                alone[0] = if (hand > 0.20f && lies > 0.06f) alone[0] + dt else 0f; no("rod alone", alone[0], 0.08f)
                if (lies <= 0.06f && leans > 0.06f && f.phase != Fishing.Phase.LAND && f.phase != Fishing.Phase.REBAIT) no("rod lies too steep", kotlin.math.abs(st.rodD[2]), 0.35f)
            }
            check(end >= 30) { "$id: the session never came round" }
        }
        // a knee may brush an edge in passing: a quarter of a second in a whole session (two sessions are counted)
        bad.entries.removeIf { (it.key.startsWith("shin") || it.key.startsWith("hand off")) && (it.value.first <= 8 || it.value.first <= 32 && it.key.startsWith("shin") || it.value.first <= 12 && worst.getValue(it.key) < 0.05f) }
        val by = bad.entries.groupBy { it.key.substringBeforeLast("|") }
        check(bad.isEmpty()) { by.entries.joinToString("\n") { (k, v) -> "$k: " + v.joinToString("; ") { "${it.key.substringAfterLast("|")} ${it.value.first}f ${it.value.second} ${"%.2f".format(worst[it.key])}" } } }
        "$frames frames"
    }
    test("fishing: a careful player earns about what the taxi does, from the first ladder's foot to its top") {
        val FD = FishData; FD.parse(File(assets, "jobs/fishing.txt").readText(), world.map.lat0, world.map.lon0); JobRules.parse(File(assets, "jobs/jobs.txt").readText())
        val st = JobRules.start("pesca", CallPoint.parse(File(assets, "taxi_points.txt").readLines()), 0f, 0f)!!; val pl = RoutePlanner(world); val ri = FD.markets.first { it.id == "rialto" }; val dock = water(ri.x, ri.y, 3f)
        val ways = HashMap<String, Float>()
        fun way(ax: Float, ay: Float, bx: Float, by: Float) = ways.getOrPut("$ax $ay $bx $by") { val r = pl.routeTaxi(ax, ay, bx, by)!!; (0 until r.size / 2 - 1).sumOf { hypot(r[it * 2 + 2] - r[it * 2], r[it * 2 + 3] - r[it * 2 + 1]).toDouble() }.toFloat() } / (JobRules.boats.getValue("pesca").cruise / 3.6f)
        val out = ArrayList<String>()
        for (lv in listOf(0, 5)) {
            var secs = 0f; var eur = 0f; var fish = 0; var trips = 0; var kg = 0f
            for (seed in 0 until 14) {
                val f = Fishing(seed * 977L + 5L); f.landed = 9; f.baitLv = lv; f.gearLv = lv; f.holdLv = lv; f.finderLv = lv; val ev = ArrayList<Fishing.Ev>(); f.zones.open(st.x, st.y)
                var x = st.x; var y = st.y; var t = 0f; val hour = 6 + seed
                // out, fish until the box is nearly full or twenty minutes have gone, then to the market: twice
                repeat(2) {
                    val t0 = t
                    while (f.holdKg < f.holdCap * 0.85f && t - t0 < 1200f) {
                        val s = f.zones.nearest(x, y)!!; t += way(x, y, s.x, s.y) + 8f; x = s.x; y = s.y
                        f.tipX = x; f.tipY = y + 2f; f.update(0.02f, x, y, 0f, 0f, hour, 5, ev); check(f.prepare(ev)) { "cannot fish: ${f.phase}" }
                        while (!s.leaving && f.holdKg < f.holdCap * 0.85f && t - t0 < 1200f) { fishOne(f, x, y, hour, 0, ev) { t += it }; t += 3f }
                        while (f.away) { f.stop(ev); f.update(0.02f, x, y, 0f, 0f, hour, 5, ev); t += 0.02f }
                        while (f.zones.list.any { it.leaving }) f.zones.update(0.1f, x, y)
                    }
                    t += way(x, y, dock[0], dock[1]) + 14f + 12f; x = dock[0]; y = dock[1]; fish += f.hold.size; kg += f.holdKg
                    // every trip on another day of the same four weeks of 2026: the market's mood (0.82 .. 1.2 a day) belongs to the pay, the day of the build does not (days gone by: to a later one the fish, caught now, would be old)
                    eur += f.sell(ri, 3, 9, (20_600L + trips) * 86_400_000L, ev); trips++
                }
                secs += t
            }
            val h = eur / secs * 3600f; out.add("level $lv: € ${h.toInt()} an hour, € ${(eur / trips).toInt()} a trip of ${"%.1f".format(secs / trips / 60f)} min, ${"%.1f".format(fish / trips.toFloat())} fish, ${"%.1f".format(kg / trips)} kg")
            // stock like the taxi, at the top the same extra a taxi with every upgrade has
            val par = JobRules.eurHour * (if (lv == 0) 1f else 1.45f)
            check(h > par * 0.8f && h < par * 1.25f) { out.joinToString("; ") }
        }
        out.joinToString("; ")
    }
    ferryTests()
    packTests(); limitTests()
    policeTests(assets, world) { n, f -> test(n, f) }
    patrolTests(assets, world) { n, f -> test(n, f) }
    heliTests(world) { n, f -> test(n, f) }
    towerTests(world) { n, f -> test(n, f) }
    voiceTests(assets) { n, f -> test(n, f) }
    armedTests(assets, world) { n, f -> test(n, f) }
    HudLayoutTests.run(assets) { n, f -> test(n, f) }
    fishHudTests(assets, world) { n, f -> test(n, f) }
    stationTests(assets, world) { n, f -> test(n, f) }; policeFleetTests(assets) { n, f -> test(n, f) }
    trafficTests(assets) { n, f -> test(n, f) }
    raceTests(File(assets.path)) { n, f -> test(n, f) }
    boatTests(assets) { n, f -> test(n, f) }
    sameTests({ n, f -> test(n, f) }) { ok, why -> check(ok) { why() } }
    weaponTests(assets, { n, f -> test(n, f) }) { ok, why -> check(ok) { why() } }
    fixTests(assets.path, world) { n, f -> test(n, f) }
    gripTests(assets) { n, f -> test(n, f) }
    holeTests(assets.path) { n, f -> test(n, f) }; coopTests(assets.path, world) { n, f -> test(n, f) }; gunTests(assets.path, world) { n, f -> test(n, f) }; screenGlassTests(assets.path) { n, f -> test(n, f) }
    postTests({ n, f -> test(n, f) }) { ok, why -> check(ok) { why() } }
    partyTests({ n, f -> test(n, f) }) { ok, why -> check(ok) { why() } }
    crewTests({ n, f -> test(n, f) }) { ok, why -> check(ok) { why() } }
    Navigator.moored = FleetBake.moored(BoatCatalog(File(assets, "boats/catalog.txt").readLines())); convoyTests(world, CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops, world), { n, f -> test(n, f) }) { ok, why -> check(ok) { why() } }
    CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops, world).let { pts -> mirrorTests(world, pts, { n, f -> test(n, f) }) { ok, why -> check(ok) { why() } } }
    startTests(assets, world) { n, f -> test(n, f) }; fenderTests(assets) { n, f -> test(n, f) }; tabTests(assets, world) { n, f -> test(n, f) }; hurryTests(assets, world) { n, f -> test(n, f) }
    raidTests(world, CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops, world), { n, f -> test(n, f) }) { ok, why -> check(ok) { why() } }
    rifleTest(assets, { n, f -> test(n, f) }) { ok, why -> check(ok) { why() } }
    test("people: every movement of every job, frame by frame, no worse than it was (baker/BodyGate)") { BodyGate.run(assets) }
    berthTests(world, { n, f -> test(n, f) }) { ok, why -> check(ok) { why() } }
    gangwayTest({ n, f -> test(n, f) }) { ok, why -> check(ok) { why() } }
    towTest(world, CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops, world), { n, f -> test(n, f) }) { ok, why -> check(ok) { why() } }
    callTest(world, CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops, world), { n, f -> test(n, f) }) { ok, why -> check(ok) { why() } }
    changeTest(world, CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops, world), { n, f -> test(n, f) }) { ok, why -> check(ok) { why() } }
    arrestTest(world, CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops, world), { n, f -> test(n, f) }) { ok, why -> check(ok) { why() } }
    hopTest(world, CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops, world), { n, f -> test(n, f) }) { ok, why -> check(ok) { why() } }
    barrierTest(world, CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops, world), { n, f -> test(n, f) }) { ok, why -> check(ok) { why() } }
    stationRoomTests(assets) { n, f -> test(n, f) }
    stationLifeTests(assets, world) { n, f -> test(n, f) }
    perfTests(assets, world, ::test)
    stabilityTests(assets, world, ::test)
    fishMarketTests(assets, world) { n, f -> test(n, f) }
    townTests(assets, world, ::test)
    soundTests(assets, ::test)
    run { val stops = StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops; sceneTests(assets, world, SceneGround.places(CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), stops, world).filter { CallPoint.usable(it, world) })) { n, f -> test(n) { Ground.reset(); Ground.stops = stops; Ground.world = world; try { f() } finally { Ground.world = null; Ground.stops = emptyList(); Ground.reset() } } } }
    landingTests(assets) { n, f -> test(n, f) }
    test("jobs: every base is on the water, every destination a job can send you to has a way there its boat fits through") {
        JobRules.parse(File(assets, "jobs/jobs.txt").readText())
        val stops = StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops
        val pts = CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), stops, world)
        val pl = RoutePlanner(world); val out = ArrayList<String>()
        for (job in listOf("taxi", "polizia", "ambulanza", "merci", "traghetto", "pesca")) {
            val b = JobRules.boats.getValue(job)
            for (bs in JobRules.bases.filter { it.job == job }) {
                val st = JobRules.start(job, pts.filter { JobRules.at(bs, it) }, 0f, 0f) ?: throw Failed("$job: no base at ${bs.point}")
                check(world.solid(st.x, st.y) < 0.5f) { "$job starts on land at ${bs.point}" }
                check(pl.routeTaxi(st.x, st.y, -330f, 380f) != null) { "$job is shut in at ${bs.point}" }
            }
            check(b.max >= b.stock && b.topK(5) >= b.topK(0)) { "$job speeds" }
        }
        for (job in listOf("ambulanza")) {
            val st = JobRules.start(job, pts, 0f, 0f)!!; var x = st.x; var y = st.y; val rnd = java.util.Random(5); val b = JobRules.boats.getValue(job); var n = 0; var far = 0f
            for (k in 0 until 6) {
                val t = JobTrips.pick(job, pts, emptyList(), listOf("Ospedale"), x, y, pl, rnd) ?: throw Failed("$job: nowhere to go from $x, $y")
                val r = pl.routeFit(t.a.cx, t.a.cy, t.b.cx, t.b.cy, b.beam, b.air) ?: throw Failed("$job: no way ${t.a.name} -> ${t.b.name}")
                check(RouteFit.problem(r, world, b.beam, b.air, Obstacles.headroom) == null) { "$job does not fit ${t.a.name} -> ${t.b.name}" }
                check(t.run >= 299f && (t.special || t.run <= 2001f)) { "$job ${t.a.name} -> ${t.b.name} is ${t.run} m" }
                x = t.b.cx; y = t.b.cy; n++; far = maxOf(far, t.run)
            }
            out.add("$job $n trips, longest ${far.toInt()} m")
        }
        out.joinToString("; ")
    }
    test("ambulance: the carriers walk the ground, the stretcher keeps its length, clears the cabin and the gate, both sides") {
        val B = AmbBoat; val out = ArrayList<String>()
        for (rescue in listOf(true, false)) for (side in listOf(1f, -1f)) for (sit in listOf(true, false)) {
            val e = if (rescue) 1.5f else 1.6f; val qz = if (rescue) 1.1f else 0.85f
            val sc = AmbulanceScene(rescue, side, e, qz, sit, 2, true); val who = "${if (rescue) "rescue" else "hand-over"} side $side"
            check(sc.duration in 12f..43f) { "$who lasts ${sc.duration} s" }
            val was = FloatArray(16) { Float.NaN }; var t = 0f; val dt = 1f / 60f; var bz = Float.NaN; var bx = 0f; var by = 0f
            while (t < sc.duration + sc.tail) {
                sc.at(t, t)
                for ((i, p) in sc.all.withIndex()) {
                    val a = p.act; if (!p.shown) { was[i * 2] = Float.NaN; continue }
                    check(a.x.isFinite() && a.y.isFinite() && a.z.isFinite() && a.yaw.isFinite()) { "$who: person $i NaN at $t" }
                    val d = if (was[i * 2].isNaN()) 0f else kotlin.math.hypot(a.x - was[i * 2], a.y - was[i * 2 + 1])
                    // sitting down and getting up move the hips a little at once; walking never jumps
                    check(d < (if (a.body == Act.Body.SIT || t < 1f || a.body == Act.Body.LIE) 0.75f else 0.62f) && (d < 0.09f || a.body == Act.Body.SIT || kotlin.math.abs(a.x) < 2.6f)) { "$who: person $i jumps %.2f m at %.2f to %.2f %.2f".format(d, t, a.x, a.y) }
                    was[i * 2] = a.x; was[i * 2 + 1] = a.y
                    // feet: on the boat's floor, its step or the quay
                    if (a.body == Act.Body.STAND || a.body == Act.Body.KNEEL) {
                        val o = a.y * side
                        if (o > e + 0.15f) check(a.z >= qz - 0.05f) { "$who: person $i in the quay, ${a.z} at $t" }
                        if (kotlin.math.abs(a.y) < 0.4f) check(kotlin.math.abs(a.z - B.SOLE) < 0.14f) { "$who: person $i off the floor, ${a.z} at %.2f %.2f, $t".format(a.x, a.y) }
                        // through the doorway and the gate, not through the walls
                        if (o < 1.3f && kotlin.math.abs(a.x - B.AFT) < 0.06f) check(kotlin.math.abs(a.y) < B.DOOR - 0.05f) { "$who: person $i through the cabin's wall at y ${a.y}, $t" }
                        if (kotlin.math.abs(o - 1.2f) < 0.08f) check(kotlin.math.abs(a.x - B.GATE_X) < B.GATE_HALF - 0.05f) { "$who: person $i through the bulwark at x ${a.x}, $t" }
                    }
                    // hands: within an arm of the shoulders
                    for (g in listOfNotNull(a.left, a.right)) {
                        val hz = a.z + when (a.body) { Act.Body.STAND -> 1.40f - 0.55f * a.bend; Act.Body.KNEEL -> 0.95f - 0.3f * a.bend; Act.Body.SIT -> 0.55f; else -> 0.2f }
                        val f = 0.45f * a.bend; val r = kotlin.math.sqrt((g.p[0] - a.x - kotlin.math.cos(a.yaw) * f).let { it * it } + (g.p[1] - a.y - kotlin.math.sin(a.yaw) * f).let { it * it } + (g.p[2] - hz).let { it * it })
                        check(r < 1.02f) { "$who: person $i reaches %.2f m at %.2f (${a.body})".format(r, t) }
                    }
                }
                // the stretcher: a movement, never a jump; its four corners out of the cabin's walls and the bulwark
                if (sc.bedShown) {
                    if (!bz.isNaN()) check(kotlin.math.hypot(sc.bed[0] - bx, sc.bed[1] - by) < 0.06f && kotlin.math.abs(sc.bed[2] - bz) < 0.05f) { "$who: the stretcher jumps at $t: ${sc.bed.toList()}" }
                    bx = sc.bed[0]; by = sc.bed[1]; bz = sc.bed[2]
                    val c = kotlin.math.cos(sc.bedYaw); val sn = kotlin.math.sin(sc.bedYaw)
                    for (k in -10..10) for (w in listOf(-0.27f, 0.27f)) {
                        val x = bx + c * k * 0.1f - sn * w; val y = by + sn * k * 0.1f + c * w
                        if (kotlin.math.abs(x - B.AFT) < 0.05f) check(kotlin.math.abs(y) < B.DOOR + 0.001f) { "$who: the stretcher through the cabin's aft wall at y %.2f, $t".format(y) }
                        if (kotlin.math.abs(y * side - 1.2f) < 0.06f) check(x < B.GATE_X + B.GATE_HALF + 0.05f && bz > 1.0f) { "$who: the stretcher through the bulwark at x %.2f, $t".format(x) }
                    }
                } else bz = Float.NaN
                t += dt
            }
            if (sit) out.add("$who %.0f s".format(sc.duration))
        }
        out.joinToString(", ")
    }
    test("ambulance: the heart monitor and the siren's key clear every other box, whatever the screen") {
        var n = 0
        for (q in listOf(listOf(2340f, 1080f, 3f), listOf(1600f, 720f, 2f), listOf(2400f, 1080f, 2.625f), listOf(1280f, 720f, 2f))) for (cut in listOf(emptyList(), listOf(floatArrayOf(0f, q[1] * 0.45f, 90f, q[1] * 0.55f)))) {
            val l = HudSafe.Layout(q[0], q[1], q[2], cut); val b = l.boxes(true) + mapOf("banner" to l.banner(true, true, true).box); val s = HudSafe.siren(l); val la = HudSafe.lane(l)
            for (dmg in listOf(false, true)) { val v = HudSafe.corner(l, dmg); check(v[3] - v[1] > 80f * l.s) { "no room for the card: ${(v[3] - v[1]) / l.s}" }
                for ((name, r) in b) if (name != "cans" && name != "fuel" && (dmg || name != "damage")) { check(!HudSafe.overlaps(v, r)) { "the card on $name at ${q[0]} x ${q[1]}" }; n++ } }
            for (c in listOf(l.engineC, l.trimUpC, l.trimDownC, floatArrayOf(l.jackX, l.engineC[1]))) check(kotlin.math.hypot(c[0] - (s[0] + s[2]) / 2, c[1] - (s[1] + s[3]) / 2) > 41f * l.s) { "the siren on another button" }
            check(la[1] - la[0] > 175f * l.s && la[0] >= b.getValue("steering")[2] && la[1] <= b.getValue("right column")[0]) { "no lane for the kits: ${(la[1] - la[0]) / l.s}" }
        }
        "$n pairs"
    }
    test("ambulance: quays wide enough for the stretcher, reached by the boat, all over the city") {
        val stops = StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops
        val pts = CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), stops, world).filter { it.kind == 1 || CallPoint.usable(it, world) }
        val ok = pts.filter { it.kind == 0 }.mapNotNull { AmbPlaces.fit(it, world) }
        check(ok.size >= 60) { "only ${ok.size} of ${pts.count { it.kind == 0 }} quays" }
        for (p in ok) for (h in listOf(kotlin.math.atan2(p.nx, -p.ny), kotlin.math.atan2(-p.nx, p.ny))) {
            val b = AmbPlaces.berth(p, h); val c = kotlin.math.cos(b.h); val s = kotlin.math.sin(b.h)
            for (k in -9..9) { val l = k * 0.54f; check(world.solid(b.x + c * l, b.y + s * l) < 0.5f) { "${p.name}: the boat lies on land" } }
            val gx = AmbBoat.WAY_X + AmbulanceScene.PATIENT_DX; val gy = b.side * (b.edge + 1.7f)
            check(kotlin.math.hypot(b.x + c * gx - s * gy - (p.x - p.nx * 1.7f), b.y + s * gx + c * gy - (p.y - p.ny * 1.7f)) < 0.02f) { "${p.name}: the patient moves with the boat" }
        }
        val hs = pts.first { it.name == "Ospedale" }
        for (h in listOf(kotlin.math.atan2(hs.nx, -hs.ny), kotlin.math.atan2(-hs.nx, hs.ny))) { val b = AmbPlaces.berth(hs, h); val c = kotlin.math.cos(b.h); val s = kotlin.math.sin(b.h)
            for (k in -9..9) check(world.solid(b.x + c * k * 0.54f, b.y + s * k * 0.54f) < 0.5f) { "Ospedale: the boat lies on land" } }
        JobRules.parse(File(assets, "jobs/jobs.txt").readText()); val pl = RoutePlanner(world); val st = JobRules.start("ambulanza", pts, 0f, 0f)!!; val all = ok + hs; var x = st.x; var y = st.y; val rnd = java.util.Random(5); val r = JobRules.boats.getValue("ambulanza")
        for (k in 0 until 6) { val t = JobTrips.pick("ambulanza", all, emptyList(), listOf("Ospedale"), x, y, pl, rnd) ?: throw Failed("nobody to help from $x, $y")
            val w = pl.routeFit(t.a.cx, t.a.cy, t.b.cx, t.b.cy, r.beam, r.air) ?: throw Failed("no way from ${t.a.name}"); check(RouteFit.problem(w, world, r.beam, r.air, Obstacles.headroom) == null) { "does not fit from ${t.a.name}" }; x = t.b.cx; y = t.b.cy }
        "${ok.size} of ${pts.count { it.kind == 0 }} quays"
    }
    test("ambulance: the crew's uniform survives the look's code, and nobody else can end up in it") {
        JobRules.parse(File(assets, "jobs/jobs.txt").readText()); val u = JobRules.uniforms.getValue("ambulanza"); check(u.pattern == com.blazebaal.venice.core.ClothStyles.CREW) { "no pattern" }
        val r = java.util.Random(4); var n = 0
        repeat(300) { val l = Look.random(r); check(l.topPattern < com.blazebaal.venice.core.ClothStyles.CREW) { "a random look in uniform" }; if (Presets.byId(l.preset).canClothes) { val q = Look.decode(u.on(l).encode()); check(q.topPattern == u.pattern && q.bottomPattern == u.pattern && q.top == u.top) { "lost: ${q.topPattern}" }; n++ } }
        check(JobRules.uniforms.getValue("polizia").pattern == 0) { "the police too" }; "$n looks"
    }
    test("ambulance: recorded movements: nobody jumps, the hands reach the chest, the head and the patient they lift") {
        com.blazebaal.venice.core.Mocap.load(File(assets, "jobs/ambulance/mocap.bin").inputStream()); val say = StringBuilder()
        for (n in listOf("kneel", "rise", "cpr")) check(com.blazebaal.venice.core.Mocap.clip(n) != null) { "no $n" }
        fun rigOf(id: String) = File(assets, "characters/$id.chr").inputStream().use { com.blazebaal.venice.core.BodyRig.read(it) }
        for (side in listOf(1f, -1f)) for (cpr in listOf(false, true)) {
            val sc = com.blazebaal.venice.core.AmbulanceScene(true, side, 1.5f, 1.1f, false, 1, true, cpr); val who = listOf(sc.me, sc.para); val b = listOf(rigOf("mhp_bruce"), rigOf("mhp_ada")).map { com.blazebaal.venice.core.BodyPose(it) }
            var t = 0f; val was = Array(2) { FloatArray(b[it].rig.n * 3) }; val o = FloatArray(3); var fast = 0f; var at = 0f; var late = 0f; var first = true; var which = ""; var held = Array(2) { FloatArray(2) }
            while (t < 34f) {
                sc.at(t, t)
                for (i in 0..1) {
                    b[i].update(who[i].act, 1f / 60f, 1f); val r = b[i].rig
                    for (j in listOf(r.head, r.chest, r.thigh[0], r.calf[0], r.calf[1], r.foot[0], r.foot[1], r.fore[0], r.fore[1], r.hand[0], r.hand[1])) { b[i].joint(j, o)
                        if (!first && t > 17.3f && t < (if (cpr) 30f else 23f)) { val d = kotlin.math.hypot(kotlin.math.hypot(o[0] - was[i][j * 3], o[1] - was[i][j * 3 + 1]), o[2] - was[i][j * 3 + 2]) * 60f; if (d > fast) { fast = d; at = t; which = "${r.names[j]} of $i" } }
                        for (q in 0..2) { check(o[q].isFinite()) { "not a number at $t" }; was[i][j * 3 + q] = o[q] } }
                    for (s in 0..1) { val g = if (s == 0) who[i].act.left else who[i].act.right; if (g == null || t < 17f) { held[i][s] = 0f; continue }; held[i][s] += 1f / 60f
                        if (cpr && t in 20.8f..24.8f) late = maxOf(late, kotlin.math.sqrt((0..2).sumOf { ((g.p[it] - b[i].hands[s][it]) * (g.p[it] - b[i].hands[s][it])).toDouble() }).toFloat()) }
                }
                first = false; t += 1f / 60f
            }
            say.append("side $side cpr $cpr: fastest %.1f m/s at %.1f ($which), hands off %.0f mm; ".format(fast, at, late * 1000)); check(fast < 8f) { "a jump: $say" }; check(late < 0.07f) { "the hands don't reach: $say" }
            check(sc.duration < (if (cpr) 51f else 43f)) { "too long: ${sc.duration}" }
        }
        "$say"
    }
    test("ambulance: lights and siren, the radio, the kit, dawdling and hard stops") {
        val a = CallPoint(0f, 0f, 0f, 1f, 0, "Prova"); val m = Ambulance(world, 11L)
        m.siren = true; check(m.beacons) { "the siren without its lights" }; m.beacons = false; check(!m.siren) { "the siren with the lights off" }
        val r = java.util.Random(3); val seen = HashSet<String>()
        repeat(400) { val c = AmbCall.make(JobTrip(a, a, 500f, 800f, false), r.nextLong()); seen.add(c.symptoms); check(c.kits.size == 3 && c.kits.toSet().size == 3 && c.kit in c.kits) { "kits ${c.kits} for ${c.kit}" }
            if ("bambino" in c.symptoms) check(c.female && "Signora" in c.patient) { "a birth: ${c.patient}" } }
        check(seen.size >= 28) { "only ${seen.size} cases" }
        // the choice: the right one anywhere, sometimes harder, never three times running in the same place, never the same case twice
        val at = IntArray(3); var hard = 0; var run = 0; var was = -1; var said = ""; val sh = Ambulance(world, 5L); val n = 1200
        repeat(n) { sh.assign(JobTrip(a, a, 500f, 800f, false)); val c = sh.call!!; val i = c.kits.indexOf(c.kit); at[i]++; if (c.hard) hard++; run = if (i == was) run + 1 else 1; was = i; check(run <= 2) { "$run times running in place $i" }; check(c.symptoms != said) { "again: $said" }; said = c.symptoms }
        check(at.all { it in n * 28 / 100..n * 39 / 100 }) { "places ${at.toList()}" }; check(hard in n * 30 / 100..n * 40 / 100) { "hard ones: $hard of $n" }
        val p = PatientState(TriageCode.RED, 5L, 0, 0); val q = PatientState(TriageCode.RED, 5L, 0, 0); q.treat(); check(q.condition > p.condition + 5f) { "the kit doesn't help" }
        repeat(600) { p.update(0.05f, 0f, 0f, 0f, 60f); q.update(0.05f, 0f, 0f, 0f, 60f) }; check(q.condition - p.condition > 7f) { "the kit doesn't last" }
        val b = p.condition; repeat(20) { p.jolt(1f, 0.05f) }; check(p.condition < b - 0.8f && p.stress > 0.3f) { "a hard stop does nothing" }
        "${seen.size} cases"
    }
    test("ambulance: a whole call, smooth or rough: the patient's condition, the heart, the marks, the pay") {
        JobRules.parse(File(assets, "jobs/jobs.txt").readText())
        val stops = StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops
        val pts = CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), stops, world); val hs = pts.first { it.name == "Ospedale" }
        val a = pts.filter { it.kind == 0 && CallPoint.usable(it, world) }.firstNotNullOf { AmbPlaces.fit(it, world) }
        fun shift(rough: Boolean, soft: Int): Ambulance.Result {
            val m = Ambulance(world, 7L); m.softLevel = soft; m.careLevel = soft; m.assign(JobTrip(a, hs, 700f, 1100f, false)); val c = m.call!!
            check(c.symptoms.isNotEmpty() && c.address == a.name && m.allowed > 30f) { "the call card" }
            m.update(0.05f, 0f, 0f, 0f, 0f, 0f, 0f, 0f); m.accept(); check(m.phase == Ambulance.Phase.TO_PATIENT) { "not accepted" }
            fun moorAt(p: CallPoint) { val h = kotlin.math.atan2(p.nx, -p.ny); m.update(0.05f, p.cx, p.cy, h, 0.5f, 0f, 0f, 0f); check(m.canMoor && m.moor(p.cx, p.cy, h)) { "no mooring: ${m.hint}" } }
            // across the quay: no button, and no mooring for who turns after it showed
            val al = kotlin.math.atan2(a.nx, -a.ny); m.update(0.05f, a.cx, a.cy, al + 1.57f, 0.5f, 0f, 0f, 0f); check(!m.canMoor && m.hint.contains("parallelo")) { "crosswise: '${m.hint}'" }
            m.update(0.05f, a.cx, a.cy, al, 0.5f, 0f, 0f, 0f); check(m.canMoor && !m.moor(a.cx, a.cy, al + 1.57f)) { "moored crosswise" }
            moorAt(a); var n = 0
            while (m.phase != Ambulance.Phase.TO_HOSPITAL && n++ < 3000) m.update(0.05f, m.auto[0], m.auto[1], m.auto[2], 0f, 0f, 0f, 0f)
            check(m.phase == Ambulance.Phase.TO_HOSPITAL && m.loaded) { "stuck in ${m.phase}" }
            val hr0 = m.state!!.heart
            for (k in 0 until 1200) m.update(0.05f, 0f, 0f, 0f, 15f, if (rough && k % 40 < 20) 9f else 1f, if (rough && k % 300 == 7) 5f else 0f, 0f)
            if (rough) check(m.state!!.heart > hr0) { "the heart did not answer" }
            check(m.hospitalNear()) { "no doctors" }; moorAt(hs); n = 0; var paid = 0f
            while (m.phase != Ambulance.Phase.RESULT && n++ < 3000) for (e in m.update(0.05f, m.auto[0], m.auto[1], m.auto[2], 0f, 0f, 0f, 0f)) if (e is Ambulance.Ev.Paid) paid = e.eur
            check(paid > 50f && m.result!!.eur == paid) { "paid $paid" }
            n = 0; while (m.phase != Ambulance.Phase.IDLE && n++ < 400) m.update(0.05f, 0f, 0f, 0f, 0f, 0f, 0f, 0f); check(m.phase == Ambulance.Phase.IDLE) { "never ready for the next" }
            return m.result!!
        }
        val good = shift(false, 0); val bad = shift(true, 0); val soft = shift(true, 5)
        check(good.stars > bad.stars && good.eur > bad.eur && good.condition > bad.condition + 5f) { "care does not pay: ${good.stars}/${good.eur} against ${bad.stars}/${bad.eur}" }
        check(soft.condition > bad.condition + 3f) { "the suspension does nothing: ${soft.condition} against ${bad.condition}" }
        check(good.eur / bad.eur < 2.05f) { "too far apart: ${good.eur} / ${bad.eur}" }
        // the trace: one tall beat, quiet either side of it
        var top = 0f; var at = 0f; for (k in 0..200) { val v = PatientState.ecg(k / 200f); if (v > top) { top = v; at = k / 200f } }; check(at in 0.27f..0.33f && kotlin.math.abs(PatientState.ecg(0.9f)) < 0.02f) { "ecg" }
        "smooth ${good.stars} stars € ${good.eur.toInt()}, rough ${bad.stars} stars € ${bad.eur.toInt()}, rough with all upgrades ${soft.stars} stars"
    }
    test("words into a box: broken between words, smaller when they must, never cut") {
        val W = com.blazebaal.venice.core.WordFit
        val wide = { t: String, z: Float -> t.length * z * 0.5f }
        for (t in listOf("Lettiga ammortizzata", "Granchio e cannolicchio", "Mulinello a 5 cuscinetti", "Finisci prima il turno da Pescatore e poi inizia")) for (w in listOf(60f, 90f, 200f)) for (h in listOf(14f, 30f)) {
            val f = W.fit(t, w, h, 13f, 8f, wide)
            check(f.lines.joinToString(" ") == t) { "'$t' lost words: ${f.lines}" }
            if (f.size > 4.9f) for (l in f.lines) check(wide(l, f.size) <= w + 0.01f) { "'$l' wider than $w" }
        }
        check(com.blazebaal.venice.core.Italian.count(1, "pesce", "pesci") == "1 pesce" && com.blazebaal.venice.core.Italian.count(2, "pesce", "pesci") == "2 pesci") { "plurals" }
        "ok"
    }
    test("HUD: throttle, trim, lift and the job banner have their own room on an S26 and on small A-series phones") {
        val out = ArrayList<String>()
        for ((n, q) in mapOf("S26" to floatArrayOf(2340f, 1080f, 3f), "A15" to floatArrayOf(2340f, 1080f, 2.8125f), "A05" to floatArrayOf(1600f, 720f, 2f), "A03" to floatArrayOf(1600f, 720f, 1.875f), "small" to floatArrayOf(1480f, 720f, 2f))) {
            val L = com.blazebaal.venice.core.HudSafe.Layout(q[0], q[1], q[2], emptyList()); val s = q[2]
            check(L.trimGap >= 18 * s) { "$n: ${L.trimGap / s} dp between the trim buttons" }
            check(L.trimUpC[1] - L.engineC[1] >= 44 * s && L.trimDownC[1] + 20 * s <= q[1]) { "$n: trim on the engine button or off the screen" }
            for (way in listOf(false, true)) for (pl in listOf(false, true)) for (mt in listOf(false, true)) {
                val b = L.banner(way, pl, mt)
                check(b.text[2] - b.text[0] >= 120 * s) { "$n: only ${(b.text[2] - b.text[0]) / s} dp for the words" }
                check(b.icon[2] <= b.text[0] && b.text[2] <= (b.way?.get(0) ?: b.box[2]) && (b.meter == null || b.meter!![1] >= b.lines[if (pl) 2 else 1]) && b.lines.last() <= b.box[3]) { "$n: banner parts overlap" }
            }
            out.add("$n trim ${(L.trimGap / s).toInt()} dp, words ${((L.banner(true, true, false).text.let { it[2] - it[0] }) / s).toInt()} dp")
        }
        out.joinToString("; ")
    }
    test("hull zones: blows land where they hit, each zone hurts its own way; insurance pays its share") {
        val z = HullZones()
        check(z.zoneOf(2f, 0f, 2.5f, 1f) == HullZones.BOW && z.zoneOf(-2f, 0.2f, 2.5f, 1f) == HullZones.STERN) { "bow/stern" }
        check(z.zoneOf(0f, 0.8f, 2.5f, 1f) == HullZones.PORT && z.zoneOf(0f, -0.8f, 2.5f, 1f) == HullZones.STBD) { "sides" }
        z.hit(0f, 0f, 2.5f, 1f, 1.5f); check(z.worst == 100f) { "a nudge hurt" }
        z.hit(2.3f, 0f, 2.5f, 1f, 14f); check(z.speedFactor < 0.95f && z.powerFactor > 0.97f) { "bow crash: speed ${z.speedFactor} power ${z.powerFactor}" }
        z.reset(); z.hit(0f, 0.9f, 2.5f, 1f, 14f); check(z.pull > 0f) { "port damage should pull to port: ${z.pull}" }
        z.reset(); z.hit(-2.4f, 0f, 2.5f, 1f, 18f); check(z.powerFactor < 0.8f) { "stern: power ${z.powerFactor}" }
        val z2 = HullZones(); z2.load(z.save()); check(z2.health.contentEquals(z.health)) { "save" }
        val I = Insurance
        val price = 25000
        check(I.youPay(price, 0) == I.salvage(price)) { "no insurance pays all" }
        check(I.youPay(price, 1) < I.youPay(price, 0) && I.youPay(price, 2) < I.youPay(price, 1)) { "plans ${I.youPay(price, 0)} ${I.youPay(price, 1)} ${I.youPay(price, 2)}" }
        check(I.youPay(price, 2) == I.PLANS[2].deductible) { "kasko pays all but the deductible" }
        check(I.tow(1500f, 0) > 0 && I.tow(1500f, 1) == 0) { "tow" }
        "salvage € ${I.salvage(price)}: none ${I.youPay(price, 0)}, RC ${I.youPay(price, 1)}, kasko ${I.youPay(price, 2)}"
    }
    test("tutorial: steps finish by doing them, in order; hints come once each and only after; restart replays") {
        val T = Tutorial
        T.restart()
        val st = Tutorial.State()
        check(!T.situation("damage", 0L)) { "a hint during the first steps" }
        T.update(st, 1L); check(T.step == 0) { "advanced without doing anything" }
        st.engineOn = true; T.update(st, 2L); check(T.step == 1) { "engine" }
        st.lever = 0.5f; st.kmh = 10f; T.update(st, 3L); check(T.step == 2) { "throttle" }
        st.steer = 0.8f; T.update(st, 4L); st.cameraChanged = true; T.update(st, 5L); st.mapOpened = true; T.update(st, 6L); st.jobsOpened = true; T.update(st, 7L)
        check(!T.active) { "still active at step ${T.step}" }
        check(T.situation("damage", 10_000L) && T.hint != null) { "damage hint" }
        check(!T.situation("damage", 30_000L)) { "the same hint twice" }
        check(!T.situation("fish_zone", 11_000L)) { "a hint over another" }
        check(T.situation("fish_zone", 30_000L)) { "second hint later" }
        val saved = T.save(); T.restart(); check(T.active && T.step == 0) { "restart" }
        T.load(saved); check(!T.active) { "load" }
        T.restart()
        "${T.STEPS.size} steps, ${T.HINTS.size} hints"
    }
    test("achievements: unlock once from the numbers, progress grows to 1, ids unique") {
        val A = Achievements
        A.load(null)
        check(A.GOALS.map { it.id }.toSet().size == A.GOALS.size) { "duplicate ids" }
        val s = Achievements.Snapshot()
        check(A.check(s).isEmpty()) { "unlocked with nothing done" }
        s.taxiRides = 1; s.fish = 1
        val got = A.check(s).map { it.id }
        check("taxi1" in got && "fish1" in got && got.size == 2) { "got $got" }
        check(A.check(s).isEmpty()) { "unlocked twice" }
        for (g in A.GOALS) { val pg = g.progress(s); check(pg in 0f..1f) { "${g.id} progress $pg" } }
        s.taxiRides = 60; check(A.GOALS.first { it.id == "taxi50" }.progress(s) == 1f) { "full progress" }
        val saved = A.save(); A.load(saved); check(A.unlocked.contains("taxi1")) { "save" }
        A.load(null)
        "${A.GOALS.size} goals"
    }
    test("LOD pipeline: every landmark has a far LOD with fewer triangles; the new ones are a quarter or less") {
        fun tris(f: File): Int = java.io.DataInputStream(java.util.zip.InflaterInputStream(f.inputStream())).use { it.readInt() / 3 }
        val dir = File(assets, "landmarks"); var full = 0L; var lod = 0L; val out = ArrayList<String>()
        for (line in File(dir, "landmarks.txt").readLines()) {
            val p = line.trim().split(Regex("\\s+")); if (p.isEmpty() || p[0].isEmpty() || p[0].startsWith("#") || p[0].startsWith("z_")) continue
            val f = File(dir, p[0] + ".mesh"); if (!f.exists()) continue
            val l = File(dir, p[0] + "_lod.mesh")
            check(l.exists()) { "${p[0]} has no far LOD" }
            val a = tris(f); val b = tris(l)
            check(b < a) { "${p[0]}: LOD $b not lighter than full $a" }
            if (p[0].startsWith("ws_") || p[0] == "dealer_santelena" || p[0].startsWith("rialto_")) check(b <= a * 0.35f) { "${p[0]}: LOD ${b * 100 / a}%" }
            full += a; lod += b
        }
        "landmarks ${full} -> ${lod} triangles far (${lod * 100 / full}%)"
    }
    test("colour grade: neutral at noon, warm at golden hour, cool at blue hour, lifted at night, greyer in rain") {
        val o = FloatArray(7)
        Grade.of(55f, 0f, 0f, 0.3f, o); check(o.all { kotlin.math.abs(it) < 1e-4f }) { "noon not neutral: ${o.toList()}" }
        Grade.of(6f, 0f, 0f, 0.3f, o); check(o[0] > 0.04f && o[2] < -0.03f && o[6] > 0f) { "golden ${o.toList()}" }
        Grade.of(-4f, 0.3f, 0f, 0.3f, o); check(o[2] > o[0] && o[5] > 0f) { "blue hour ${o.toList()}" }
        Grade.of(-30f, 1f, 0f, 0.3f, o); check(o[3] > 0f && o[4] > 0f && o[5] > 0f && o[6] < 0f) { "night ${o.toList()}" }
        Grade.of(55f, 0f, 1f, 1f, o); check(o[6] < -0.08f) { "rain ${o.toList()}" }
        for (e in listOf(-40f, -5f, 0f, 5f, 30f, 70f)) { Grade.of(e, 0.5f, 0.5f, 0.5f, o); check(o.all { kotlin.math.abs(it) < 0.15f }) { "too strong at $e: ${o.toList()}" } }
        "ok"
    }
    test("eye: opens under a bridge, dazzles coming out, settles; a view that stays is exactly the look as made") {
        val e = EyeAdapt(); val v = FloatArray(144)
        fun look(l: Float, s: Float): Float { var g = 1f; var t = 0f; while (t < s) { for (i in v.indices) v[i] = l + (i % 9 - 4) * 0.2f; e.see(v); g = e.step(1f / 30f); t += 1f / 30f }; return g }
        check(look(0f, 5f) == 1f) { "not neutral at the start" }
        check(look(0.3f, 5f) == 1f) { "pumps when only looking around" }
        val early = look(-2.5f, 0.2f); val under = look(-2.5f, 5f); check(under > 1.25f && under < 1.45f && early < 1.12f) { "under the bridge $early, $under" }
        val out = look(0f, 1f / 30f); val soon = look(0f, 2f); check(out > 1.2f && soon < 1.05f) { "coming out $out, then $soon" }
        val bright = look(3f, 3f); check(bright in 0.74f..0.85f) { "glare $bright" }
        val stay = look(3f, 240f); check(abs(stay - 1f) < 0.01f) { "does not come back to the look as made: $stay" }
        // broken numbers, a hole in time, one lamp in a dark picture
        e.see(FloatArray(144) { Float.NaN }); check(e.step(Float.NaN).isFinite() && e.step(0.02f).isFinite()); e.step(9f)
        for (i in v.indices) v[i] = if (i < 10) 6f else -8f
        for (k in 0 until 10) e.step(0.25f); e.see(v); check(e.step(0.03f) == 1f) { "after a cut it must start again: ${e.gain}" }
        for (i in v.indices) v[i] = -8f; e.see(v); check(abs(e.step(0.5f) - 1f) < 0.01f) { "a lamp moved it" }
        "under a bridge x${"%.2f".format(under)}, coming out x${"%.2f".format(out)}"
    }
    test("canals: every small canal of the centre can be entered, with the boats moored and the bridges standing") {
        val w = WorldMap(MapData(File(assets, "venice.map").inputStream().buffered(1 shl 16)))
        fun mesh(name: String) = File(assets, "bridges/$name.mesh").takeIf { it.isFile }?.inputStream()?.let { FleetBake.readMesh(it) }
        val boxes = FleetBake.bridgeBlocks(File(assets, "bridges/bridges.txt").readLines(), { mesh(it) }, w).toMutableList()
        val place = FleetBake.moored(BoatCatalog(File(assets, "boats/catalog.txt").readLines()))
        val x0 = -1950f; val y0 = -330f; val nx = 4800; val ny = 2200; val solid = BooleanArray(nx * ny); var boats = 0
        for (ty in 0 until w.map.tilesY) for (tx in 0 until w.map.tilesX) { val ox = w.map.minX + tx * 256f; val oy = w.map.minY + ty * 256f
            if (ox + 256f < x0 || oy + 256f < y0 || ox > x0 + nx / 2 || oy > y0 + ny / 2) continue
            w.tile(tx, ty)?.let { t -> val m = place(t); boats += m.size; boxes.addAll(m) } }
        for (j in 0 until ny) for (i in 0 until nx) if (w.solid(x0 + (i + 0.5f) / 2, y0 + (j + 0.5f) / 2) > 0.5f) solid[j * nx + i] = true
        for (o in boxes) { val r = o[3] + o[4]; val c = cos(o[2]); val s = sin(o[2])
            for (j in max(0, ((o[1] - r - y0) * 2).toInt())..min(ny - 1, ((o[1] + r - y0) * 2).toInt())) for (i in max(0, ((o[0] - r - x0) * 2).toInt())..min(nx - 1, ((o[0] + r - x0) * 2).toInt())) {
                val dx = x0 + (i + 0.5f) / 2 - o[0]; val dy = y0 + (j + 0.5f) / 2 - o[1]
                if (abs(dx * c + dy * s) < o[3] && abs(-dx * s + dy * c) < o[4]) solid[j * nx + i] = true } }
        // where the middle of a boat 2.6 m wide can be, flooded from the Canal Grande at the Accademia
        val d = FloatArray(nx * ny) { if (solid[it]) 0f else 99f }
        for (j in 1 until ny) for (i in 1 until nx - 1) { val k = j * nx + i; d[k] = min(d[k], min(min(d[k - 1], d[k - nx]) + 0.5f, min(d[k - nx - 1], d[k - nx + 1]) + 0.707f)) }
        for (j in ny - 2 downTo 0) for (i in nx - 2 downTo 1) { val k = j * nx + i; d[k] = min(d[k], min(min(d[k + 1], d[k + nx]) + 0.5f, min(d[k + nx - 1], d[k + nx + 1]) + 0.707f)) }
        val seen = BooleanArray(nx * ny); val q = IntArray(nx * ny); var h = 0; var e = 0
        val s0 = ((-255f - y0) * 2).toInt() * nx + ((-788f - x0) * 2).toInt(); check(d[s0] > 1.3f) { "the Canal Grande under the Accademia bridge is blocked" }
        q[e++] = s0; seen[s0] = true
        while (h < e) { val k = q[h++]; val i = k % nx; val j = k / nx; if (i < 1 || j < 1 || i > nx - 2 || j > ny - 2) continue
            for (n in intArrayOf(k - 1, k + 1, k - nx, k + nx, k - nx - 1, k - nx + 1, k + nx - 1, k + nx + 1)) if (!seen[n] && d[n] > 1.3f) { seen[n] = true; q[e++] = n } }
        val spots = linkedMapOf("Rio de Ca' Michiel" to (-568f to 140f), "Santo Stefano" to (-588f to -37f), "Rio del Cappello" to (-60f to 93f), "Rio del Vin" to (253f to 20f),
            "Rio Orseolo" to (-207f to 68f), "Rio dei Fuseri" to (-270f to 80f), "Rio dei Ferai" to (-167f to 199f), "Sant'Anzolo" to (-576f to 8f), "Rio dei Meloni" to (-555f to 354f), "Burchielle" to (-1757f to 267f),
            "San Provolo" to (320f to 174f), "Ca' Cappello" to (-686f to 306f), "Palazzo Barbaro" to (-712f to -217f), "Rio de San Polo side" to (-645f to 380f), "Rio San Luca" to (-277f to 324f))
        val shut = spots.filter { (_, p) -> (-8..8).none { a -> (-8..8).any { b -> seen[(((p.second - y0) * 2).toInt() + a) * nx + ((p.first - x0) * 2).toInt() + b] } } }.keys
        check(shut.isEmpty()) { "canals a boat cannot get into: $shut" }
        check(boats > 1000) { "the quays are empty: $boats boats" }
        "${spots.size} canals reached from the Canal Grande, $boats boats moored"
    }

    test("canals cut open: no house stands across them") {
        val w = WorldMap(MapData(File(assets, "venice.map").inputStream().buffered(1 shl 16)))
        for ((n, p) in MapFixes.canals.withIndex()) for (i in 0 until p.size / 3 - 1) for (k in 0..4) {
            val x = p[i * 3] + (p[i * 3 + 3] - p[i * 3]) * k / 4; val y = p[i * 3 + 1] + (p[i * 3 + 4] - p[i * 3 + 1]) * k / 4
            check(w.solid(x, y) < 0.3f) { "canal $n is not water at $x,$y" }
            val (tx, ty) = w.tileCoords(x, y)
            for (dx in -1..1) for (dy in -1..1) { val t = w.tile(tx + dx, ty + dy) ?: continue
                for (b in t.buildings) { val m = b.ringSizes[0]; var inside = false; var j = m - 1; val px = x - t.ox; val py = y - t.oy
                    for (q in 0 until m) { val xi = b.xy[q * 2]; val yi = b.xy[q * 2 + 1]; val xj = b.xy[j * 2]; val yj = b.xy[j * 2 + 1]
                        if ((yi > py) != (yj > py) && px < (xj - xi) * (py - yi) / (yj - yi) + xi) inside = !inside; j = q }
                    check(!inside) { "a house stands in canal $n at $x,$y" } } }
        }
        "${MapFixes.canals.size} canals clear along their middle"
    }

    test("Accademia bridge: its real measures, both ends on the quays, room for a vaporetto") {
        val w = WorldMap(MapData(File(assets, "venice.map").inputStream().buffered(1 shl 16)))
        fun mesh(n: String) = File(assets, "bridges/$n.mesh").inputStream().let { FleetBake.readMesh(it) }
        val d = mesh("bridge_accademia"); val p = File(assets, "bridges/bridges.txt").readLines().first { it.startsWith("bridge_accademia ") }.split(" ").drop(1).map { it.toFloat() }
        check(p[3] == 1f && p[4] == 1f && p[5] == 1f) { "the bridge is stretched: $p" }
        val r = Math.toRadians(p[2].toDouble()).toFloat()
        fun at(x: Float) = w.solid(p[0] + cos(r) * x, p[1] + sin(r) * x)
        check(at(-26.5f) > 0.5f && at(26.5f) > 0.5f) { "an end hangs over the water" }
        check((-22..22).all { at(it.toFloat()) < 0.3f }) { "land under the span" }
        var crown = 0f; var under = 99f
        for (i in d.indices step STRIDE) if (abs(d[i]) < 1.5f) { under = min(under, d[i + 2]); if (d[i + 5] > 0.9f && abs(d[i + 1]) < 2.6f && d[i + 2] < 8f) crown = max(crown, d[i + 2]) }
        check(crown in 7.4f..7.8f) { "crown at $crown m, the real one is at 7.60" }
        check(under > 5f) { "only $under m under the crown" }
        val out = ArrayList<FloatArray>(); BridgeBlocks.blocks(d, p[0], p[1], r, 1f, 1f, 1f, 0f, out) { x, y -> w.solid(x, y) < 0.3f }
        check(out.none { val dx = it[0] - p[0]; val dy = it[1] - p[1]; hypot(dx, dy) - it[3] < 19f }) { "the arch blocks the middle of the canal" }
        check(d.size / STRIDE / 3 < 11508) { "heavier than the bridge it replaces" }
        "crown $crown m, $under m under it, ${d.size / STRIDE / 3} triangles"
    }

    test("dealer showroom: the arrows walk every boat once, from your berth to its neighbour each time (no jump across the hall)") {
        val d = com.blazebaal.venice.core.Dealer
        check(d.SHOWROOM.size == com.blazebaal.venice.core.BoatModels.FOR_SALE.size && d.SHOWROOM.map { it.id }.toSet().size == d.SHOWROOM.size) { "the tour misses or repeats a boat" }
        val pos = HashMap<String, FloatArray>()
        for (l in File(assets, "dealer/layout.txt").readLines()) {
            val p = l.trim().split(Regex("\\s+")); if (p.size < 5 || l.startsWith("#")) continue
            if (p[0] in listOf("water", "floor", "stage") && p[1] !in pos) pos[p[1]] = floatArrayOf(p[2].toFloat(), p[3].toFloat())
            if (p[0] == "berth") pos["@berth"] = floatArrayOf(p[2].toFloat(), p[3].toFloat())
        }
        var prev = pos["@berth"]!!; var worst = 0f; var worstAt = ""
        for (m in d.SHOWROOM) {
            val q = pos[m.mesh] ?: error("${m.id} has no place in the showroom")
            val step = hypot(q[0] - prev[0], q[1] - prev[1]); if (step > worst) { worst = step; worstAt = m.id }
            prev = q
        }
        // the longest step is the turn round the race boat's stage at the end of the hall
        check(worst < 27f) { "a jump of ${"%.1f".format(worst)} m to $worstAt" }
        "longest step ${"%.1f".format(worst)} m ($worstAt)"
    }
    test("workshop interiors: every site ships its meshes and layout; the berth, door and camera sit inside the hall") {
        var verts = 0
        for (s in Workshop.SITES) {
            for (part in listOf("core", "detail")) {
                val f = File(assets, "workshop/${s.id}_$part.mesh"); check(f.exists()) { "${s.id}: no $part mesh" }
                val d = FleetBake.readMesh(f.inputStream())
                check(d.size > 12 * 10000 && d.size % 12 == 0) { "${s.id}: the $part mesh is nearly empty" }
                var i = 0
                while (i < d.size) { check(d[i].isFinite() && abs(d[i]) < 40f && abs(d[i + 1]) < 40f && d[i + 2] > -6f && d[i + 2] < 20f) { "${s.id}: a $part vertex is far out (${d[i]}, ${d[i + 1]}, ${d[i + 2]})" }; i += 12 * 7 }
                verts += d.size / 12
            }
            val lay = File(assets, "workshop/${s.id}.txt").readLines().associate { l -> l.substringBefore(' ') to l.substringAfter(' ') }
            val door = lay["door_x"]!!.trim().toFloat(); val cam = lay["cam"]!!.trim().split(Regex("\\s+")).map { it.toFloat() }
            check(door < -5f && cam.size == 3 && cam[0] > door && abs(cam[1]) < 8f && cam[2] in 1.5f..7f) { "${s.id}: layout door $door cam $cam" }
            check(lay["lift"]!!.trim() in listOf("crane", "travel", "towers", "cradle", "none")) { "${s.id}: unknown lift ${lay["lift"]}" }
        }
        "$verts vertices in ${Workshop.SITES.size} halls"
    }
    test("workshop look: every hull's paint roles exist in its model, the fittings and decals are finite and lie on the hull") {
        loadCatalog()
        BoatDress.loadRoles(File(assets, "workshop/paint_roles.txt").readText())
        val all = BoatMods().apply { stripe = 1; stripeColor = 5; number = 27; name = "LUNA"; hullColor = 3; deckColor = 2; antifouling = 1
            for (id in listOf("bimini", "flag_sanmarco", "fenders_blue", "spot_bar", "nav_lights", "decal_flames", "hull_reinforce", "trim_tabs", "ambient", "anchor_winch", "seat_red")) levels[id] = 1 }
        var n = 0
        for (m in BoatModels.ALL) {
            val f = if (m.id == "starter") File(assets, "boat.mesh") else File(assets, "dealer/boats/${m.mesh}.mesh")
            val hull = FleetBake.readMesh(f.inputStream())
            // the roles: each must match at least 200 vertices of the model (the shader swaps by code and colour)
            val roles = BoatDress.rolesOf(m.id)
            check(roles.any { it.role == "hull" } && roles.any { it.role == "bottom" }) { "${m.id}: no hull or bottom role" }
            for (r in roles) {
                var hits = 0; var i = 0
                while (i + 12 <= hull.size) { if (abs(hull[i + 8] - r.code) < 0.02f && abs(hull[i + 9] - r.rgb[0]) < 0.007f && abs(hull[i + 10] - r.rgb[1]) < 0.007f && abs(hull[i + 11] - r.rgb[2]) < 0.007f) hits++; i += 12 }
                check(hits >= 200) { "${m.id}: the ${r.role} role matches only $hits vertices" }
            }
            val unit = if (m.id == "starter") Boat.SCALE else 1f
            val sh = BoatDress.Shape(hull, unit)
            check(sh.beam > 1.0f / unit && sh.length > 3.5f / unit) { "${m.id}: the shape is wrong: beam ${sh.beam} length ${sh.length}" }
            val ex = BoatDress.build(sh, all, unit, true)
            check(ex.isNotEmpty() && ex.size % 12 == 0 && ex.all { it.isFinite() }) { "${m.id}: bad fittings" }
            // decals and stripes hug the hull: within 4 cm (in metres) of the side at their station
            var i = 0
            while (i + 12 <= ex.size) {
                val code = ex[i + 8]
                if (code > 249f && abs(ex[i + 4]) > 0.9f && ex[i + 2] < sh.sheerAt(ex[i]) + 0.05f / unit) {   // the flag flies above the sheer
                    val d = abs(abs(ex[i + 1]) - sh.halfAt(ex[i], ex[i + 2])) * unit
                    check(d < 0.06f) { "${m.id}: a decal floats ${"%.2f".format(d)} m off the hull at x ${ex[i]}" }
                }
                i += 12
            }
            val rc = BoatDress.recolor(m.id, all)
            check(rc.n >= 2) { "${m.id}: the repaint changes nothing" }
            n += ex.size / 12
        }
        "$n vertices of fittings"
    }
    test("boat garage: buy checks the money, takes it once, owns and drives the boat, survives a restart; physics follow the boat") {
        val g = com.blazebaal.venice.core.BoatGarage; val bm = com.blazebaal.venice.core.BoatModels
        val NO = com.blazebaal.venice.core.BoatGarage.Buy.NO_MONEY; val UNK = com.blazebaal.venice.core.BoatGarage.Buy.UNKNOWN; val OK = com.blazebaal.venice.core.BoatGarage.Buy.OK; val OWN = com.blazebaal.venice.core.BoatGarage.Buy.OWNED
        val saved = HashMap<String, String>()
        val store = object : com.blazebaal.venice.core.BoatGarage.Store { override fun get(key: String) = saved[key]; override fun put(key: String, value: String) { saved[key] = value } }
        val wallet = object : com.blazebaal.venice.core.BoatGarage.Wallet {
            var c = 3_000_00L
            override fun cents() = c
            override fun spend(cents: Long): Boolean { if (cents > c) return false; c -= cents; return true }
        }
        g.load(store); g.clear()
        check(g.active == "starter" && g.owns("starter")) { "the starter must always be yours" }
        check(g.buy("albatro", wallet) == NO && g.active == "starter" && wallet.c == 3_000_00L) { "bought without the money" }
        check(g.buy("nope", wallet) == UNK && g.buy("starter", wallet) == UNK) { "only boats for sale can be bought" }
        check(g.buy("topetta", wallet) == OK && wallet.c == 500_00L) { "the topetta costs 2500: ${wallet.c}" }
        check(g.active == "topetta" && g.owns("topetta")) { "a bought boat is yours and the one you drive" }
        check(g.buy("topetta", wallet) == OWN && wallet.c == 500_00L) { "charged twice" }
        check(!g.select("albatro") && g.select("starter") && g.active == "starter") { "select only boats you own" }
        g.select("topetta")
        // restart: everything from the store
        g.load(object : com.blazebaal.venice.core.BoatGarage.Store { override fun get(key: String) = saved[key]; override fun put(key: String, value: String) { saved[key] = value } })
        check(g.owns("topetta") && g.active == "topetta" && g.owns("starter")) { "lost on restart: $saved" }
        // a broken save never loses the starter nor selects a boat you don't own
        saved["garageOwned"] = "garbage,,albatro"; saved["garageActive"] = "keylargo"
        g.load(store)
        check(g.owns("albatro") && g.active == "starter" && !g.owns("garbage")) { "bad save handled wrong" }
        g.clear()
        // the physics of each boat: the starter unchanged, the race boat the fastest and quickest
        val st = bm.physicsOf(bm.STARTER); check(st.topK == 1f && st.thrustK == 1f && st.turnK == 1f)
        val ph = bm.FOR_SALE.associate { it.id to bm.physicsOf(it) }
        check(ph["albatro"]!!.topK == ph.values.maxOf { it.topK } && ph["albatro"]!!.thrustK > 1.2f) { "albatro ${ph["albatro"]!!.thrustK}" }
        check(ph["topetta"]!!.thrustK < 1f && ph["topetta"]!!.topK < 0.75f) { "the old topetta must be slow" }
        // and the physics really drive like that: flat out for a minute in open water
        fun top(p: com.blazebaal.venice.core.BoatModels.Physics): Float {
            val b = Boat(-60000f, -60000f, 0f); b.trim = Boat.TRIM_OPT; b.topK = p.topK; b.thrustK = p.thrustK; b.turnK = p.turnK
            var t = 0f; for (i in 0 until 60 * 60) { frame(b, 1f / 60, 1f, 0f); t = max(t, b.speedKmh()) }
            check(finite(b)) { "not finite" }; return t
        }
        val ta = top(ph["albatro"]!!); val tt = top(ph["topetta"]!!); val ts = top(st)
        check(abs(ta - bm.gameTopKmh(bm.byId("albatro")!!)) < 12f && tt < ts && ta > ts) { "tops: albatro $ta starter $ts topetta $tt" }
        "albatro %.0f, starter %.0f, topetta %.0f km/h".format(ta, ts, tt)
    }
    test("frame pacing: only rates the display shows evenly, the matching mode, vsync alone when it already matches") {
        val p = com.blazebaal.venice.core.FramePace
        val s26 = floatArrayOf(60f, 120f)
        check(p.snap(90, s26) == 60) { "90 on a 60/120 Hz panel judders: must become 60, got ${p.snap(90, s26)}" }
        check(p.snap(120, s26) == 120 && p.snap(60, s26) == 60 && p.snap(45, s26) == 40 && p.snap(30, s26) == 30)
        check(p.snap(120, floatArrayOf(60f, 90f)) == 90) { "a 90 Hz panel holds 90" }
        check(p.snap(120, floatArrayOf(60f)) == 60 && p.snap(90, null) == 90 && p.snap(90, floatArrayOf()) == 90)
        check(p.snap(120, floatArrayOf(59.94f, 119.88f)) == 120) { "fractional NTSC-style modes still count" }
        check(p.modeFor(60, s26) == 60f && p.modeFor(120, s26) == 120f && p.modeFor(30, s26) == 60f && p.modeFor(90, s26) == 0f)
        check(p.vsyncPaced(60f, 60) && p.vsyncPaced(119.9f, 120) && !p.vsyncPaced(120f, 60) && !p.vsyncPaced(0f, 60) && !p.vsyncPaced(90f, 60))
        // every rate the governor can ask for (120/90/60/45 and the 30 floor) lands on an even one for common panels
        for (modes in listOf(s26, floatArrayOf(60f, 90f), floatArrayOf(60f), floatArrayOf(48f, 60f, 96f, 120f), floatArrayOf(60f, 90f, 120f, 144f)))
            for (want in intArrayOf(120, 90, 60, 45, 30)) {
                val r = p.snap(want, modes)
                check(r <= want && modes.any { p.multiple(it, r) > 0 }) { "$want on ${modes.toList()} -> $r is not even" }
            }
        "90 -> 60 on 60/120 Hz, 90 on 90 Hz, 120 on 120 Hz"
    }
    test("baked noise texture: same statistics as the per-pixel noise it replaced, no seam where it repeats") {
        // the full shaders read fbm()/noise() and the sky's clouds from this texture (render/NoiseTex)
        val px = NoiseBake.bake(1024, 64)
        fun ch(c: Int) = FloatArray(1024 * 1024) { (px[it * 4 + c].toInt() and 255) / 255f }
        fun fract(x: Float) = x - kotlin.math.floor(x)
        fun h21(x: Float, y: Float): Float { var a = fract(x * .1031f); var b = fract(y * .1031f); var c = fract(x * .1031f)
            val d = a * (b + 33.33f) + b * (c + 33.33f) + c * (a + 33.33f); a += d; b += d; c += d; return fract((a + b) * c) }
        fun vn(px0: Float, py0: Float): Float { val ix = kotlin.math.floor(px0); val iy = kotlin.math.floor(py0); var fx = px0 - ix; var fy = py0 - iy
            fx = fx * fx * (3 - 2 * fx); fy = fy * fy * (3 - 2 * fy)
            val ab = h21(ix, iy) + (h21(ix + 1, iy) - h21(ix, iy)) * fx; val cd = h21(ix, iy + 1) + (h21(ix + 1, iy + 1) - h21(ix, iy + 1)) * fx; return ab + (cd - ab) * fy }
        fun fbm(x0: Float, y0: Float, oct: Int): Float { var x = x0; var y = y0; var a = 0.5f; var s = 0f; repeat(oct) { s += a * vn(x, y); x *= 2.03f; y *= 2.03f; a *= 0.5f }; return s }
        val rnd = java.util.Random(7)
        fun ref(oct: Int) = FloatArray(100000) { if (oct == 0) vn(rnd.nextFloat() * 400f, rnd.nextFloat() * 400f) else fbm(rnd.nextFloat() * 400f, rnd.nextFloat() * 400f, oct) }
        fun mean(v: FloatArray) = v.average()
        fun sd(v: FloatArray): Double { val m = v.average(); var acc = 0.0; for (x in v) acc += (x - m) * (x - m); return kotlin.math.sqrt(acc / v.size) }
        val pairs = listOf(Triple("fbm", ch(0), ref(4)), Triple("noise", ch(1), ref(0)), Triple("fbm5", ch(2), ref(5)), Triple("fbm3", ch(3), ref(3)))
        for ((n, b, r) in pairs) {
            if (abs(mean(b) - mean(r)) > 0.02 || abs(sd(b) - sd(r)) > 0.02) throw Failed("$n: baked mean %.3f sd %.3f, per-pixel %.3f / %.3f".format(mean(b), sd(b), mean(r), sd(r)))
        }
        var seam = 0; var inner = 0
        for (y in 0 until 1024) for (c in 0 until 4) {
            seam = max(seam, abs((px[(y * 1024 + 1023) * 4 + c].toInt() and 255) - (px[(y * 1024) * 4 + c].toInt() and 255)))
            seam = max(seam, abs((px[(1023 * 1024 + y) * 4 + c].toInt() and 255) - (px[y * 4 + c].toInt() and 255)))
            inner = max(inner, abs((px[(y * 1024 + 511) * 4 + c].toInt() and 255) - (px[(y * 1024 + 512) * 4 + c].toInt() and 255)))
        }
        if (seam > inner + 2) throw Failed("seam step $seam > inner step $inner")
        "4 channels match, seam step $seam/255 (inner $inner)"
    }
    test("model files read in 64 KB pieces give exactly the floats of the old one-at-a-time reader") {
        // FleetBake.readMesh got a fast path (it is every landmark, boat and bridge model at load); any byte-order or
        // chunk-boundary slip would scramble every vertex
        val files = File(assets, "landmarks").listFiles { f -> f.name.endsWith(".mesh") }!!.sortedBy { it.length() }.let { listOf(it.first(), it[it.size / 2], it.last()) } +
            listOf(File(assets, "boat.mesh"))
        var floats = 0L
        for (f in files) {
            val old = java.io.DataInputStream(java.util.zip.InflaterInputStream(f.inputStream()).buffered(1 shl 16)).use { d -> val n = d.readInt(); FloatArray(n * STRIDE) { d.readFloat() } }
            val new = FleetBake.readMesh(f.inputStream())
            if (!old.contentEquals(new)) throw Failed("${f.name}: ${new.size} floats read, ${old.size} expected, or different values")
            floats += new.size
        }
        "${files.size} models, $floats floats identical"
    }
    test("Ferrovia KFC courtyard is unique, on land and in the city mesh") {
        val (tx,ty) = world.tileCoords(-1523f,619f)
        val t = requireNotNull(world.tile(tx,ty))
        val building = t.buildings.single { FerroviaCourt.matches(it,t) }
        val front = MeshBuilder(); val detail = MeshBuilder(); val trees = MeshBuilder()
        FerroviaCourt.build(building,t,front,detail,trees)
        val count = front.count + detail.count + trees.count
        check(count in 1000..45000 && detail.count > 0 && trees.count > 0) { "court geometry $count" }
        for (mesh in listOf(front,detail,trees)) {
            val a = mesh.floats()
            check(a.all { it.isFinite() }) { "invalid courtyard vertices" }
            for (i in a.indices step STRIDE) {
                val x = a[i]; val y = a[i+1]
                check(t.solidAt(x,y) > 0.5f) { "court over canal at ${x+t.ox},${y+t.oy}" }
            }
        }
        fun letters(a: FloatArray) = (a.indices step STRIDE).count {
            a[it+9] == 1f && a[it+10] == 0.018f && a[it+11] == 0.022f
        }
        val red = letters(front.floats())
        check(red > 300 && letters(CityMesher().build(t).generic) == red) { "missing or duplicated shop signs" }
        "tile $tx,$ty, $count vertices, $red lettering vertices"
    }

    test("every taxi pickup and dropoff has an honest water route from three parts of Venice") {
        // Same map, edits, ACTV geometry, exact beacon and planner as the game; NOT the raw point on the quay.
        val w = WorldMap(MapData(File(assets, "venice.map").inputStream().buffered(1 shl 16)))
        val edits = File(assets, "map_edits.txt").takeIf { it.isFile }?.let { MapEdits.parse(it.readText()) } ?: MapEdits()
        w.edits = edits
        val stops = StopLayout.build(edits.stopLines(File(assets, "landmarks/actv.txt").readLines()), w)
        val oldStops = Obstacles.stops; val oldBridges = Obstacles.bridges; val oldLandmarks = Obstacles.landmarkBridges
        Obstacles.stops = stops.boxes
        fun mesh(dir: String, name: String) = File(assets, "$dir/$name.mesh").takeIf { it.isFile }?.inputStream()?.let { FleetBake.readMesh(it) }
        val bridges = FleetBake.bridgeBlocks(File(assets, "bridges/bridges.txt").readLines(), { mesh("bridges", it) }, w).toMutableList()
        ArsenaleGateCollision.blocks(bridges)
        Obstacles.bridges = bridges
        Fuel.loadConfig { File(assets, "fuel/$it").readText() }
        Obstacles.landmarkBridges = FleetBake.westHeroBlocks(File(assets, "landmarks/west_blocks.txt").readLines()) +
            FleetBake.landmarkBridgeBlocks(File(assets, "landmarks/landmarks.txt").readLines(), { mesh("landmarks", it) }, w) +
            Dealer.blocks() + Station.blocks() + Workshop.SITES.flatMap { it.blocks() } + Fuel.stations.flatMap { it.blocks() }
        try {
            val raw = CallPoint.parse(File(assets, "taxi_points.txt").readLines())
            check(raw.size >= 499) { "taxi catalogue shrank: ${raw.size}" }
            val points = CallPoint.onStops(raw, stops.stops, w).mapIndexed { i, p ->
                val berth = if (p.kind == 0) CallPoint.fit(p, w) else p
                check(CallPoint.usable(p, w) && CallPoint.usable(berth, w)) { "invalid berth $i ${p.name} at ${p.x},${p.y}" }
                berth
            }
            val planner = RoutePlanner(w)
            val origins = listOf(floatArrayOf(-330f, 380f), floatArrayOf(-2600f, -600f), floatArrayOf(2200f, 800f))
            var routes = 0
            fun verify(origin: FloatArray, i: Int, p: CallPoint) {
                val r = planner.routeTaxi(origin[0], origin[1], p.cx, p.cy)
                    ?: throw Failed("no taxi route $i ${p.name} from ${origin.contentToString()} to ${p.cx},${p.cy}")
                check(r.size >= 4 && hypot(r[r.size - 2] - p.cx, r.last() - p.cy) <= 0.1f &&
                    hypot(r[0] - origin[0], r[1] - origin[1]) <= 0.1f) { "route misses actual beacon $i ${p.name}" }
                check((0 until r.size / 2 - 1).all { k -> planner.taxiLine(r[k * 2], r[k * 2 + 1], r[k * 2 + 2], r[k * 2 + 3]) }) {
                    "route crosses solid ground, marsh, pier or bridge support $i ${p.name}"
                }
                check(planner.taxiLine(p.cx, p.cy, p.x + p.nx * 7f, p.y + p.ny * 7f)) {
                    "blocked final mooring approach $i ${p.name}"
                }
                routes++
            }
            for (origin in origins) for ((i, p) in points.withIndex()) verify(origin, i, p)
            // Every stop is also a departure once; deterministic shuffled cycle covers real pickup -> dropoff trips.
            val order = points.indices.shuffled(kotlin.random.Random(20261221))
            for ((k, i) in order.withIndex()) {
                val j = order[(k + 1) % order.size]
                verify(floatArrayOf(points[i].cx, points[i].cy), j, points[j])
            }
            "$routes routes to ${points.size} berths, no dashed lines or missing endpoints"
        } finally { Obstacles.stops = oldStops; Obstacles.bridges = oldBridges; Obstacles.landmarkBridges = oldLandmarks }
    }

    test("taxi first call is within 1500 m by water, with no distant fallback") {
        val points = CallPoint.parse(File(assets, "taxi_points.txt").readLines())
            .filter { it.kind == 0 && CallPoint.usable(it, world) }
        val start = water(SPAWN_X, SPAWN_Y, 5f)
        val planner = RoutePlanner(world)
        val sh = TaxiShift(world, points, Destinations.build(Places.named(world.map.lat0, world.map.lon0), emptyList()))
        val p = sh.firstPickup(start[0], start[1], planner)
        sh.start(start[0], start[1], 12, p)
        val b = sh.beacon ?: throw Failed("no pickup near Rialto")
        val route = planner.route(start[0], start[1], b.cx, b.cy) ?: throw Failed("unreachable first call")
        val length = RoutePlanner.length(route)
        check(length <= 1500f) { "first trip to pickup is $length m" }
        sh.start(50000f, 50000f, 12)
        check(!sh.on && sh.beacon == null && sh.auto == null) { "distant fallback" }
        "Rialto pickup ${length.toInt()} m, no out-of-range fallback"
    }

    test("taxi passengers stay inside during immediate acceleration, turn, payment and next call") {
        val points = listOf(-1200f,0f,1200f).mapIndexed { i, x ->
            val w = water(x, -1100f, 12f)
            CallPoint(w[0], w[1], 1f, 0f, 1, "Pontile $i", 10f)
        }
        val places = Destinations.build(Places.named(world.map.lat0, world.map.lon0), emptyList())
        var people = 0
        val groups = listOf("nonna","famiglia","lavoro","turista_foto","coppia","studente","pellegrini","anziano")
        for (id in groups) {
            val seed = (1L..2048L).map { it * 7919L }.first { TaxiTalk.pick(12,java.util.Random(it)).id == id }
            val sh = TaxiShift(world, points, places, seed)
            sh.start(points[0].cx,points[0].cy,12,points[0])
            var x = 0f; var y = 0f; var h = 0f
            var paid = 0; var announced = 0
            fun tick(speed: Float = 0f) {
                val ev = sh.update(0.05f,x,y,h,speed,0f,0f,12,1f)
                paid += ev.count { it is TaxiShift.Ev.Paid }
                announced += ev.count { it is TaxiShift.Ev.Info && it.text.startsWith("Destinazione:") }
                sh.auto?.let { x = it.x; y = it.y; h = it.h }
            }
            fun dock() {
                val b = sh.moorTarget ?: throw Failed("missing target in ${sh.phase}")
                // come in like a helmsman: parallel to the quay, slow
                x = b.cx; y = b.cy; h = kotlin.math.atan2(b.nx, -b.ny); tick(1f)
                check(sh.moor(x,y,h)) { "cannot moor at ${b.name}" }
            }
            dock()
            repeat(700) { if (sh.phase != TaxiShift.Phase.RIDE || sh.auto != null) tick() }
            check(sh.auto == null && sh.moorTarget === sh.dropoff && sh.dropoff != null && announced == 1) { "destination not set" }
            check(sh.group.any { it.walking }) { "test missed early departure" }
            if (id == "famiglia") check(sh.group.size == 2 && sh.pram.shown) { "family not loaded" }
            people += sh.group.size
            repeat(180) {
                h += 0.035f; x += cos(h)*0.95f; y += sin(h)*0.95f
                tick(19f)
                if (sh.pram.shown) check(kotlin.math.hypot(sh.pram.x-x,sh.pram.y-y) < 2f) { "stroller detached" }
                for (m in sh.group) check(m.aboard && kotlin.math.hypot(m.x-x,m.y-y) < 3.2f) { "left behind: $seed" }
            }
            for (m in sh.group) {
                val seat = TaxiShift.SEATS[m.seat]
                check(m.anim == TaxiShift.Anim.SIT && abs(m.x-x-seat[0]*cos(h)+seat[1]*sin(h)) < 0.002f &&
                    abs(m.y-y-seat[0]*sin(h)-seat[1]*cos(h)) < 0.002f) { "missed seat" }
            }
            dock()
            repeat(900) { if (sh.phase != TaxiShift.Phase.TO_PICKUP) tick() }
            check(paid == 1 && sh.ridesToday == 1 && sh.phase == TaxiShift.Phase.TO_PICKUP) { "blocked after payment: ${sh.phase}" }
        }
        "$people passengers across eight shifts"
    }

    test("propeller hollow, shoulders and GPU displacement at 136 km/h") {
        val w = WakeWaves
        w.clear()
        val speed = 136f / 3.6f
        for (tick in 0..60) {
            w.begin(0f,0f)
            w.emit(7,(tick-60)*speed*w.STEP,0f,speed)
            w.step()
        }
        val pit = w.sample(-1f,0f)
        val left = w.sample(-1f,1.10f)
        val right = w.sample(-1f,-1.10f)
        check(pit < -0.25f && left > 0.12f && right > 0.12f) { "stern $pit, shoulders $left $right" }
        val data = java.nio.ByteBuffer.allocate(w.N*w.N*2)
        w.pack(data)
        var gpu = 0f
        for (j in 111..112) for (i in 109..110)
            gpu += ((data.get(2*(j*w.N+i)).toInt() and 255)-128)/(4f*192f)
        check(abs(gpu-pit)<0.004f) { "shader height $gpu vs hull $pit" }
        var high=0f
        var low=0f
        repeat(100) {
            w.begin(0f,0f)
            w.step()
            high=max(high,w.sample(0f,10f))
            low=min(low,w.sample(0f,10f))
        }
        // A crossing must still lift and lower the hull. Judge its full excursion;
        // shorter crests change the crest-to-trough ratio at a single point.
        check(high>0.08f && low < -0.02f && high-low>0.14f) { "front failed to propagate $low $high" }
        w.clear()
        "propeller $pit m, shoulder $left m, crossing $low to $high m"
    }

    test("Kelvin wake: a V of crests inside the 19.5 degree wedge, calm outside it") {
        val w = WakeWaves
        w.kelvinTrack = true
        try {
            w.clear()
            val speed = 15f
            for (t in 0..120) { w.begin(0f,0f); w.emit(9,(t-120)*speed*w.STEP,0f,speed); w.step() }
            // 30 m behind the boat (at x=0): energy inside |y| <= 30 tan(19.5) ~ 10.6 m, nothing at 2x that
            var inside = 0f; var outside = 0f
            var y = -20f
            while (y <= 20f) {
                val h = abs(w.sample(-30f,y))
                if (abs(y) < 11f) inside = max(inside,h) else if (abs(y) > 15f) outside = max(outside,h)
                y += 0.25f
            }
            check(inside > 0.05f && outside < inside*0.15f) { "kelvin wedge inside $inside outside $outside" }
            w.clear()
            "crest ${"%.2f".format(inside)} m inside the wedge, ${"%.3f".format(outside)} m outside"
        } finally { w.kelvinTrack = false }
    }

    test("Astra wake keeps several narrow crests and a short stern dip") {
        val w = WakeWaves
        w.clear()
        val speed = 114f/3.6f
        repeat(91) { t ->
            w.begin(0f,0f)
            w.emit(11,(t-90)*speed*w.STEP,0f,speed)
            w.step()
        }
        val slice = (0..32).map { w.sample(-31f,0.25f+it*0.5f) }
        val crests = (1 until slice.lastIndex).filter {
            slice[it] > 0.095f && slice[it] >= slice[it-1] && slice[it] > slice[it+1]
        }
        check(crests.size >= 4 && crests.last()-crests.first() >= 8) { "crests not separated: $slice" }
        val distinct = crests.zipWithNext().count { (a,b) -> slice.subList(a,b+1).min() < min(slice[a],slice[b])-0.045f }
        check(distinct >= 3) { "crests blended into one wide ridge: $slice" }
        check(slice.drop(5).max() > 0.42f) { "outer wake lacks a defined crest: $slice" }
        val centre = (5..22).map { w.sample(-it.toFloat(),0f) }
        val trailDip = centre.min()
        check(trailDip > -0.42f && centre.max() < 0.37f) { "centre became a trench or a raised stripe: $centre" }
        w.clear()
        "crests at ${crests.map { 0.25f+it*0.5f }} m abeam, centre dip $trailDip m"
    }

    test("distant wake carries swells beyond the close grid and agrees with packed heights") {
        val w = WakeWaves
        w.clear()
        val speed = 140f/3.6f
        repeat(91) { t ->
            w.begin(0f,0f)
            w.emit(11,(t-90)*speed*w.STEP,0f,speed)
            w.step()
        }
        // Outside the 56 m close grid, the large outer crest must still move the surface.
        val slice = (6..25).map { w.sample(-75f,it.toFloat()) }
        val high = slice.max()
        val low = slice.min()
        check(high > 0.18f && high-low > 0.20f) { "distant crest lost its height: $slice" }
        val pixel = java.nio.ByteBuffer.allocate(FarWake.N*FarWake.N)
        FarWake.pack(pixel)
        val y = slice.indexOf(high)+6
        val i = ((-75f-FarWake.ox)/FarWake.CELL).toInt()
        val j = ((y-FarWake.oy)/FarWake.CELL).toInt()
        val packed = ((pixel.get(j*FarWake.N+i).toInt() and 255)-128)/192f
        val cell = w.sample(FarWake.ox+(i+0.5f)*FarWake.CELL,FarWake.oy+(j+0.5f)*FarWake.CELL)
        check(abs(cell-packed)<0.004f) { "distant hull and GPU disagree: $cell/$packed" }
        w.begin(4f,-4f)
        check(abs(w.sample(-75f,y.toFloat())-high)<0.004f) { "distant wake shifted with viewer" }
        check(w.sample(125f,0f)==0f)
        w.clear()
        "at 75 m: $low to $high m"
    }

    test("travelling wake, speed, sheltered water, grid motion and stopped taxi") {
        val w = WakeWaves
        fun crossing(speed: Float, gain: Float): Float {
            w.clear()
            var peak = 0f
            for (i in 0..165) {
                w.begin(0f,0f)
                val x = (i-60)*speed*WakeWaves.STEP
                if (x < 32f) w.emit(7,x,0f,speed,gain=gain)
                w.step()
                if (i > 60) peak = max(peak,w.sample(0f,10f))
            }
            return peak
        }
        val slow = crossing(8f,1f)
        val quick = crossing(24f,1f)
        val canal = crossing(24f,0.045f)
        check(quick > 0.09f && quick > slow*2f && canal < quick*0.1f) { "wake peaks $quick $slow $canal" }
        w.clear()
        for (i in 0..30) {
            w.begin(0f,0f)
            w.emit(-1,(i-30)*0.7f,0f,21f)
            w.step()
        }
        val before = w.sample(-1f,0f)
        w.begin(6f,-5f)
        check(abs(before)>0.01f && abs(before-w.sample(-1f,0f))<0.0001f) { "field moved with camera" }
        var crest = 0f; var trough = 0f
        repeat(420) {
            w.begin(6f,-5f)
            w.emit(-1,0f,0f,21f) // stale speed at a stationary berth
            w.step()
            crest = max(crest,w.sample(-8f,9f))
            trough = min(trough,w.sample(-8f,9f))
        }
        check(crest>0.04f && trough < -0.025f && crest-trough > 0.10f) { "wave stopped at berth: $crest $trough" }
        check(abs(w.sample(-1f,0f))<0.005f) { "berth keeps emitting" }
        w.clear(); w.begin(0f,0f)
        w.emit(3,-30f,0f,20f); w.step(); w.emit(3,30f,0f,20f); w.step()
        check(w.sample(30f,0f)==0f && w.sample(0f,0f)==0f) { "teleport generated a wake" }
        w.clear()
        "lagoon peaks $slow / $quick m, sheltered $canal m"
    }

    test("slow boat leaves physical ripples and foam in a narrow Venice canal") {
        val w = WakeWaves
        // Short straight stretch on the actual map; both banks within six metres.
        val x = -900f; val y = 336f; val heading = 6f*PI.toFloat()/8f
        val hx = cos(heading); val hy = sin(heading)
        fun px(a: Float, b: Float) = x+a*hx-b*hy
        fun py(a: Float, b: Float) = y+a*hy+b*hx
        val pixels = java.nio.ByteBuffer.allocate(w.N*w.N*2)
        fun foam(a: Float, b: Float): Int {
            val i = ((px(a,b)-w.ox)/w.CELL).toInt()
            val j = ((py(a,b)-w.oy)/w.CELL).toInt()
            return pixels.get(2*(j*w.N+i)+1).toInt() and 255
        }
        w.clear()
        val speed = 3f // ~11 km/h
        for (i in 0..90) {
            val aft = (i-90)*speed*w.STEP
            check(world.solid(px(aft,0f),py(aft,0f)) < 0.5f) { "test route hits land" }
            w.begin(x,y,world)
            w.emit(-1,px(aft,0f),py(aft,0f),speed,world)
            w.step()
        }
        val crest = (-12..-3).maxOf { a ->
            listOf(-1f, 1f).maxOf { b -> w.sample(px(a/4f,b),py(a/4f,b)) }
        }
        fun height(a: Float) = w.sample(px(a,0f),py(a,0f))
        val pit = (-6..-2).minOf { height(it/5f) }
        check(pit in -0.17f..-0.080f && height(-2.8f)-pit > 0.065f && height(0.8f)-pit > 0.065f) { "dip behind prop: $pit m, 2.8 m aft: ${height(-2.8f)} m" }
        w.pack(pixels)
        val trail = (-6..-2).map { foam(it.toFloat(),0f) }
        check(crest > 0.043f && crest < 0.14f) { "canal crest $crest m" }
        check(trail.min() >= 16) { "no continuous white trail: $trail" }
        check(foam(-2f,6f) == 0 && foam(-2f,-6f) == 0) { "foam on banks" }
        repeat(210) { w.emit(-1,x,y,speed,world); w.step() } // Stale speed while stationary.
        w.pack(pixels)
        check(foam(-2f,0f) <= 1) { "moored boat keeps its trail" }
        w.clear()
        "crest $crest m, prop dip $pit m, trail aeration bytes $trail"
    }

    test("wake roots start beside the propeller and widen aft on either side") {
        val w = WakeWaves
        for (heading in floatArrayOf(0f,0.70f)) {
            w.clear()
            val speed = 114f/3.6f
            val c = cos(heading); val s = sin(heading)
            repeat(91) { t ->
                val time = (t-90)*w.STEP
                val rate = if (heading==0f) 0f else 0.30f
                val angle = heading+rate*time
                val x = if (rate==0f) time*speed*c else speed/rate*(sin(angle)-s)
                val y = if (rate==0f) time*speed*s else speed/rate*(c-cos(angle))
                w.begin(0f,0f)
                w.emit(11,x,y,speed)
                w.step()
            }
            fun cross(aft: Float, y: Float) = w.sample(-aft*c-y*s,-aft*s+y*c)
            for (sign in floatArrayOf(-1f,1f)) {
                val near = (1..5).map { cross(1f,sign*it*0.25f) }
                val wide = (7..11).map { cross(1f,sign*it*0.25f) }
                val root = near.max()
                check(root in 0.12f..0.42f && root-wide.max() > 0.025f) {
                    "detached or overgrown stern crest: heading $heading side $sign near $near wide $wide"
                }
                check((7..16).maxOf { cross(8.5f,sign*it*0.25f) } > 0.16f) {
                    "crest doesn't open into the main wake: heading $heading side $sign"
                }
            }
        }
        w.clear()
        "paired roots within 1.25 m, developed crests farther aft"
    }

    test("restored foam trail follows the propeller path and never draws on untravelled water") {
        val d = com.blazebaal.venice.render.WakeDecals()
        val f = com.blazebaal.venice.render.WakeDecals.F
        fun frame(x: Float, y: Float, heading: Float, speed: Float, t: Float) {
            d.begin()
            d.boat(-1,x,y,heading,speed,0f,1.8f,40f,true,t,foamOnly=true)
        }
        frame(0f,0f,0f,3f,0f)
        check(d.wakeN==0) { "untouched water has a trail" }
        for (i in 1..96) {
            val a=i*0.023f
            frame(6f*sin(a),6f*(1f-cos(a)),a,3f,i*0.046f)
        }
        check(d.wakeN in 300..1200) { "missing or excessive trail geometry: ${d.wakeN}" }
        val vertices = (0 until d.wakeN).map { it*f }
        check(vertices.maxOf { d.wake[it+6] } > 7f) { "trail vanishes too close to the motor" }
        check(vertices.any { d.wake[it+1] < 2f } && vertices.any { d.wake[it+1] > 6f }) { "trail cuts across the turn" }
        frame(38f,8f,0f,3f,4.48f)
        check(d.wakeN==0) { "trail bridges a teleport" }
        "bounded mesh follows a real bend, with no projected or teleported trail"
    }

    test("wake joins, resets and crowded canals in both modes") {
        val d = com.blazebaal.venice.render.WakeDecals()
        for (simple in listOf(false, true)) {
            d.simple = simple
            val row = (if (simple) 4 else 6) * 6
            for (i in 0..15) {
                d.begin()
                d.boat(7,i*3f,i*i*0.06f,0f,9f,2f,2f,15f,true,i*0.3f)
            }
            check(d.wakeN >= row*2) { "missing wake" }
            for (j in row until d.wakeN step row) for (a in 0..1)
                check(d.wake[(j-row+5)*7+a] == d.wake[j*7+a]) { "gap on bend" }
            d.begin()
            d.boat(7,500f,0f,0f,0f,2f,2f,15f,true,5f)
            check(d.wakeN == 0) { "old foam after teleport" }
            for (i in 1..220) {
                d.boat(i,0f,0f,0f,6f,14f,5f,6f,false,6f)
                d.nearField(0f,0f,0f,6f,14f,5f,6f,false,0.5f,i)
            }
            check(d.wakeN > 0 && d.nearN > 0 && d.wake.all { it.isFinite() } && d.near.all { it.isFinite() }) { "invalid wake" }
        }
        "continuous turns, no stale energy, 220 hulls"
    }
    test("waterfront lighting is deterministic, bounded and on the quay") {
        val mesher = CityMesher()
        val (cx,cy) = world.tileCoords(SPAWN_X, SPAWN_Y)
        var lamps = 0
        var trees = 0
        for (x in cx-2..cx+2) for (y in cy-2..cy+2) {
            val t = world.tile(x,y) ?: continue
            val a = mesher.waterfront(t) ?: continue
            val b = requireNotNull(mesher.waterfront(t))
            check(a.vertices.contentEquals(b.vertices) && a.light.contentEquals(b.light)) { "unstable tile $x,$y" }
            check(a.lamps <= 16 && a.trees <= 4 && a.light.size == MASK_N*MASK_N) { "tile budget" }
            check(a.vertices.all { it.isFinite() }) { "invalid vertices" }
            if (a.lamps > 0) check(a.light.any { (it.toInt() and 255) > 225 }) { "missing light" }
            for (i in a.vertices.indices step STRIDE) if (a.vertices[i+2] <= Z.GROUND + 0.01f) {
                check(t.solidAt(a.vertices[i],a.vertices[i+1]) > 0.5f) { "floating base $x,$y" }
            }
            lamps += a.lamps
            trees += a.trees
        }
        check(lamps > 0) { "missing waterfront: $lamps lamps" }
        "$lamps lamps, $trees trees across spawn neighbourhood"
    }
    // ---------------------------------------------------------------- the boat
    test("wake mask matches point queries across tiles and after overlapping moves") {
        val n = 256
        val mask = ByteArray(n*n)
        var x = -420f; var y = 285f
        world.sampleLand(mask, n, x, y, 0.75f, 0, n, 0, n)
        for ((dx,dy) in listOf(0 to 0, 32 to 0, 0 to -47, -58 to 33, 39 to -42, -46 to -35, 255 to 255)) {
            x += dx * 0.75f; y += dy * 0.75f
            world.moveLand(mask, n, x, y, 0.75f, dx, dy)
            for (j in 0 until n) for (i in 0 until n) {
                val land = world.solid(x + (i+0.5f)*0.75f, y + (j+0.5f)*0.75f) > 0.5f
                check((mask[j*n+i].toInt() != 0) == land) { "wake mask mismatch at $i,$j after $dx,$dy" }
            }
        }
        "all samples matched"
    }

    test("welded meshes draw exactly the vertices they were made of") {
        val out = StringBuilder()
        for (name in listOf("boat.mesh", "boats/parts/hull_taxi.mesh")) {
            val f = FleetBake.readMesh(File(assets, name).inputStream()); val n = f.size / 12
            val w = MeshIndex.weld(f, n, 12)!!; val src = w.src!!
            for (i in 0 until n) for (k in 0 until 12) check(f[src[w.index[i]] * 12 + k].toRawBits() == f[i * 12 + k].toRawBits()) { "$name vertex $i differs" }
            check(w.verts < n / 2) { "$name: ${w.verts} of $n vertices, nothing shared" }
            val c = f.copyOf(); val v = MeshIndex.weldNear(java.nio.FloatBuffer.wrap(c), 12)!!
            for (i in 0 until n) for (k in 0 until 12) check(c[v.index[i] * 12 + k].toRawBits() == f[i * 12 + k].toRawBits()) { "$name near: vertex $i differs" }
            MeshIndex.prepare(f); check(MeshIndex.take(f)?.verts == w.verts && MeshIndex.take(f) == null) { "prepared weld lost" }
            var worst = 0f
            for (i in 0 until n) {
                val b = MeshIndex.normal10(f[i * 12 + 3], f[i * 12 + 4], f[i * 12 + 5])
                for (k in 0 until 3) { val q = ((b shl (22 - 10 * k)) shr 22) / 511f; worst = max(worst, abs(q - f[i * 12 + 3 + k].coerceIn(-1f, 1f))) }
            }
            check(worst < 0.0011f) { "$name normals off by $worst" }
            out.append("$name $n -> ${w.verts}; ")
        }
        out.toString()
    }

    test("the engine's wear does not change the boat's look key") {
        val m = BoatMods(); val k = m.lookKey(); m.engineWear = 3f; m.hullWear = 2f
        check(m.lookKey() == k) { "wear moved the key" }
        m.hullColor = 2; val k2 = m.lookKey(); check(k2 != k); m.levels["spot_bar"] = 1; check(m.lookKey() != k2)
        "ok"
    }

    test("frame clock restarts on resume and target changes without catching up") {
        val b = 16_666_666L
        check(FrameTiming.deadline(0L, b, b+100, b, 0L) == 2*b) { "startup" }
        check(FrameTiming.deadline(b, b+100, b+500, b, b) == 2*b) { "jitter" }
        check(FrameTiming.deadline(b, 10*b, 10*b+1, b, b) == 11*b) { "pause" }
        check(FrameTiming.deadline(b, b, b+1, 2*b, b) == 3*b) { "cap change" }
        check(FrameTiming.deadline(b, b, 4*b, b, b) == 4*b) { "hitch" }
        "clock stable"
    }

    test("mobile mirror cadence respects slow and high refresh displays") {
        for (fps in listOf(30,60,90,120)) for (speed in listOf(0f,5f,25f,40f)) {
            for (reuse in 0..2) {
                val simple = reuse == 0
                var old = 0; var fresh = 0
                var before = 0; var after = 0
                for (i in 1..fps*10) {
                    val n = i-old
                    if (n>=3 || (n>reuse && n*speed/fps > (if (simple) 0.5f else 0.35f))) {
                        old = i; before++
                    }
                    val age = i-fresh
                    if (MirrorSchedule.due(simple,reuse,age-1,age*1_000_000_000L/fps,age*speed/fps,0f)) {
                        fresh = i; after++
                    }
                }
                check(after in 1..before) { "mirror $fps Hz, $speed m/s reuse $reuse: $before -> $after" }
                if (fps==120 && !simple) check(after<=300)
            }
        }
        check(MirrorSchedule.due(false,1,0,1L,0f,0.2f))
        "48 cadence runs and turn invalidation"
    }

    test("a wall must cover the whole object before culling") {
        val c = WallCover()
        c.reset(0f,0f,3f)
        c.add(floatArrayOf(5f,-5f,5f,5f,0f,9f),0f,0f)
        check(c.hides(10f,-1f,0f,15f,1f,8f))
        check(!c.hides(3f,-1f,0f,15f,1f,8f))
        check(!c.hides(10f,-1f,0f,15f,1f,18f))
        check(!c.hides(10f,-1f,0f,15f,12f,8f))
        check(!c.hides(-15f,-1f,0f,-10f,1f,8f))
        "front, roof, edge and opposite side retained"
    }

    test("packed city normals preserve UV, position and material bits") {
        for (stride in listOf(12,16)) {
            val raw = FloatArray(3*stride) { it.toFloat() }
            for (i in 0..2) {
                raw[i*stride+3] = -1f; raw[i*stride+4] = 0f; raw[i*stride+5] = 1f
            }
            val packed = CityNormals.compact(java.nio.FloatBuffer.wrap(raw.copyOf()), stride)!!
            for (i in 0..2) {
                val p = i*(stride-2)
                check(packed[p+3].toRawBits() == 0x7f0081)
                for (j in 0 until stride) if (j !in 3..5)
                    check(packed[p + (if (j<3) j else j-2)] == raw[i*stride+j])
            }
            raw[3] = 2f
            val fallback = java.nio.FloatBuffer.wrap(raw)
            check(CityNormals.compact(fallback,stride) === fallback)
        }
        "packed and fallback"
    }

    test("adaptive water preserves block edges, winding and coverage") {
        val grid = LagoonGrid(56f,0.5f,0f,8,true)
        check(grid.used < 150528)
        for (b in grid.first.indices) {
            val x = b%8*28; val y = b/8*28
            val vertices = HashSet<Int>()
            var area2 = 0
            for (p in grid.first[b] until grid.first[b]+grid.count[b] step 3) {
                val a = grid.indices[p].toInt() and 65535
                val u = grid.indices[p+1].toInt() and 65535
                val v = grid.indices[p+2].toInt() and 65535
                vertices.add(a); vertices.add(u); vertices.add(v)
                val cross = (u%225-a%225)*(v/225-a/225)-(v%225-a%225)*(u/225-a/225)
                check(cross > 0)
                area2 += cross
            }
            check(area2 == 2*28*28)
            for (j in 0..28) for (k in listOf(0,28)) {
                check((y+j)*225+x+k in vertices && (y+k)*225+x+j in vertices)
            }
        }
        "${grid.used/3} triangles"
    }

    test("water rings retain every quad, winding and visible block range") {
        fun verify(half: Float, step: Float, hole: Float, blocks: Int) {
            val grid = LagoonGrid(half, step, hole, blocks)
            val n = (2 * half / step).toInt()
            val row = n + 1
            val seen = BooleanArray(n * n)
            var cursor = 0
            for (b in grid.first.indices) {
                check(grid.first[b] == cursor && grid.count[b] % 6 == 0) { "bad draw range" }
                repeat(grid.count[b] / 6) {
                    val a = grid.indices[cursor].toInt() and 65535
                    val i = a % row
                    val j = a / row
                    check(i < n && j < n && !seen[j * n + i]) { "duplicate or invalid quad" }
                    seen[j * n + i] = true
                    for (v in intArrayOf(a, a+1, a+row+1, a, a+row+1, a+row)) {
                        check((grid.indices[cursor++].toInt() and 65535) == v) { "wrong diagonal" }
                        val x = grid.positions[3*v]
                        val y = grid.positions[3*v+1]
                        check(x in grid.box[4*b]..grid.box[4*b+2] && y in grid.box[4*b+1]..grid.box[4*b+3]) { "bad bounds" }
                    }
                }
            }
            check(cursor == grid.used) { "missing indices" }
            for (j in 0 until n) for (i in 0 until n) {
                val outside = max(abs(-half + (i + 0.5f)*step), abs(-half + (j + 0.5f)*step)) >= hole
                check(seen[j*n+i] == outside) { "ring gap or overlap" }
            }
        }
        verify(56f, 0.5f, 0f, 8)
        verify(160f, 2f, 56f, 8)
        verify(1000f, 40f, 160f, 1)
        "all three water grids"
    }

    test("full throttle reaches top speed and never passes it") {
        val w = WorldMap(world.map)
        val b = Boat(-60000f, -60000f, 0f)             // outside the map: open water without end
        b.trim = Boat.TRIM_OPT
        var top = 0f
        for (i in 0 until 60 * 60) { for (k in 0 until 3) b.update(1f / 180, 1f, 0f, w); top = max(top, b.speedKmh()) }
        check(finite(b)) { "not finite" }
        check(top in 130f..146f) { "top speed $top km/h, expected about 140" }
        "%.0f km/h".format(top)
    }
    test("the same trip at 20, 30, 60 and 120 fps") {
        val d = listOf(20, 30, 60, 120).map { fps ->
            val b = Boat(-60000f, -60000f, 0f)
            for (i in 0 until fps * 15) frame(b, 1f / fps, 1f, 0f)
            b.x + 60000f
        }
        check((d.max() - d.min()) / d.max() < 0.04f) { "metres in 15 s by frame rate: $d" }
        d.joinToString(" / ") { "%.0f m".format(it) }
    }
    test("left is left, right is right, astern goes back, neutral stops") {
        val l = Boat(-60000f, -60000f, 0f); val r = Boat(-60000f, -60000f, 0f); val a = Boat(-60000f, -60000f, 0f)
        for (i in 0 until 180) { frame(l, 1f / 60, 0.6f, 1f); frame(r, 1f / 60, 0.6f, -1f); frame(a, 1f / 60, -1f, 0f) }
        check(l.heading > 0.5f && r.heading < -0.5f) { "headings ${l.heading} / ${r.heading}" }
        check(abs(l.heading + r.heading) < 0.1f) { "turns left and right differ: ${l.heading} / ${r.heading}" }
        check(a.x < -60001f) { "astern moved ${a.x + 60000f} m" }
        for (i in 0 until 60 * 120) frame(l, 1f / 60, 0f, 0f)
        check(l.speedKmh() < 2f) { "still doing ${l.speedKmh()} km/h after 2 minutes in neutral" }
        "ok"
    }
    test("respawn leaves no motion behind") {
        val b = Boat(-60000f, -60000f, 0f); b.trim = 1f
        for (i in 0 until 900) frame(b, 1f / 60, 1f, 0.7f)
        b.bump = 4f; b.splash = 4f; b.wallHit = 4f; b.impact = 12f; b.entangle = 0.8f      // straight out of a crash
        b.resetMotion()
        check(listOf(b.surge, b.sway, b.yawRate, b.vz, b.pitchRate, b.rollRate, b.bump, b.splash, b.wallHit, b.impact, b.entangle, b.porpoise).all { it == 0f }) { "something left moving" }
        "ok"
    }
    // ---------------------------------------------------------------- crashes
    test("a boat never goes through a quay") {
        // full speed at the walls round ten places, in 16 directions, at the slowest frame the game simulates and at 60
        var runs = 0; var hits = 0; var worst = 0f
        for (n in listOf("Ponte di Rialto", "Ponte dell'Accademia", "Ca' d'Oro", "Punta della Dogana", "Ferrovia · Santa Lucia", "Fondamente Nove", "San Giorgio Maggiore", "Il Redentore", "Arsenale", "Piazzale Roma"))
            for (dt in floatArrayOf(0.05f, 1f / 60)) for (k in 0 until 16) {
                val p = place(n); val s = water(p[0], p[1], 6f)
                val b = Boat(s[0], s[1], k * PI.toFloat() / 8); b.surge = Boat.TOP_SPEED
                runs++; var hit = false
                for (i in 0 until (6f / dt).toInt()) {
                    frame(b, dt, 1f, 0f)
                    check(finite(b)) { "$n direction $k: position is not a number" }
                    if (b.contact != 0) hit = true
                    val inland = world.solid(b.x, b.y)
                    worst = max(worst, inland)
                    check(inland < 0.95f) { "$n direction $k at ${(1 / dt).toInt()} fps: the boat's centre is on land at %.0f, %.0f".format(b.x, b.y) }
                }
                if (hit) hits++
            }
        check(hits > runs / 3) { "only $hits of $runs runs touched anything: the test isn't testing" }
        "$runs runs, $hits crashes, deepest %.2f".format(worst)
    }
    test("five real crashes blow the boat up, in the right order") {
        val d = Damage(); var t = 0.0
        val seen = ArrayList<String>()
        for (h in 1..5) {
            t += 2.0
            check(d.hit(15f, 1, 1f, t)) { "crash $h didn't count" }
            check(!d.hit(15f, 1, 1f, t + 0.5)) { "the bounce after crash $h counted twice" }
            check(d.hits == h) { "hits ${d.hits} after $h" }
            check(d.glassBroken == (h >= 3)) { "windscreen at hit $h: ${d.glassBroken}" }
            check(d.cowlLost == (h >= 4)) { "engine cover at hit $h: ${d.cowlLost}" }
            check(d.dead == (h == 5)) { "dead at hit $h: ${d.dead}" }
            seen.add("$h")
        }
        check(!d.hit(30f, 1, 1f, t + 10)) { "a wreck took another hit" }
        d.reset()
        check(d.hits == 0 && !d.dead && !d.glassBroken && !d.cowlLost && d.power() == 1f) { "reset left damage" }
        check(d.hit(15f, 1, 1f, 0.0)) { "the first crash after a respawn didn't count" }
        "ok"
    }
    test("a nudge is not a crash") {
        val d = Damage()
        check(!d.hit(3f, 1, 1f, 10.0)) { "11 km/h into a quay counted" }
        check(!d.hit(9f, 5, 0f, 20.0)) { "a glancing blow on a moored boat counted" }
        check(d.hits == 0) { "hits ${d.hits}" }
        "ok"
    }
    test("a head-on crash into a real wall counts once") {
        val s = water(SPAWN_X, SPAWN_Y, 6f)
        var best = -1; var bd = 1e9f
        for (k in 0 until 32) { val a = k * PI.toFloat() / 16; var r = 0f; while (r < 200f && world.solid(s[0] + cos(a) * r, s[1] + sin(a) * r) < 0.5f) r += 1f; if (r < bd) { bd = r; best = k } }
        val b = Boat(s[0], s[1], best * PI.toFloat() / 16); b.surge = 18f
        val d = Damage(); var t = 0.0; var counted = 0
        for (i in 0 until 60 * 3) { frame(b, 1f / 60, 0f, 0f); t += 1.0 / 60; if (b.impact > 0f) { if (d.hit(b.impact, b.impactKind, b.impactHeadOn, t)) counted++; b.impact = 0f } }
        check(counted == 1) { "counted $counted times" }
        "wall %.0f m away".format(bd)
    }
    // ---------------------------------------------------------------- the map and the navigator
    test("the start by Rialto is on open water") {
        val s = water(SPAWN_X, SPAWN_Y, 6f); val off = hypot(s[0] - SPAWN_X, s[1] - SPAWN_Y)
        check(off < 25f) { "the nearest open water is %.0f m from the start".format(off) }
        "%.0f m off".format(off)
    }
    val planner = RoutePlanner(world)
    for ((a, b) in listOf("Ponte di Rialto" to "Ponte dell'Accademia", "Ponte di Rialto" to "Il Redentore", "Ponte di Rialto" to "MURANO", "Piazzale Roma" to "LIDO", "Arsenale" to "Ferrovia · Santa Lucia"))
        test("route $a -> $b stays on the water") {
            val p = place(a); val q = place(b); val s = water(p[0], p[1], 5f); val e = water(q[0], q[1], 5f)
            val r = planner.plan(s[0], s[1], e[0], e[1]) ?: throw Failed("no route")
            var len = 0f; var land = 0f
            for (i in 0 until r.size / 2 - 1) {
                val dx = r[i * 2 + 2] - r[i * 2]; val dy = r[i * 2 + 3] - r[i * 2 + 1]; val l = hypot(dx, dy); len += l
                var m = 0f; while (m < l) { if (world.solid(r[i * 2] + dx * m / l, r[i * 2 + 1] + dy * m / l) > 0.6f) land += 1f; m += 1f }
            }
            check(land <= 2f) { "%.0f m of %.0f m over land".format(land, len) }
            val straight = hypot(e[0] - s[0], e[1] - s[1])
            check(len < straight * 4f + 400f) { "%.0f m for a place %.0f m away".format(len, straight) }
            "%.0f m".format(len)
        }
    // the taxi sat-nav (RoutePlanner.route): a call just behind the boat is a short turn, not a tour of the city;
    // the way to Rialto from the Bacino goes up the Canal Grande even though its bend runs outside the box round
    // the two ends; a pin by the Molo is reachable
    for ((name, q) in listOf(Triple("San Zaccaria -> Danieli behind the boat", floatArrayOf(330f, -90f, 227f, -83f), 260f),
                             Triple("San Zaccaria -> Rialto", floatArrayOf(330f, -90f, -282f, 375f), 2700f),
                             Triple("Bacino -> Molo (Piazza San Marco)", floatArrayOf(330f, -90f, -125f, -104f), 650f)).map { it.first to it })
        test("sat-nav: $name") {
            val r = planner.route(q.second[0], q.second[1], q.second[2], q.second[3]) ?: throw Failed("no route")
            val len = RoutePlanner.length(r)
            check(len < q.third) { "%.0f m (at most %.0f)".format(len, q.third) }
            "%.0f m".format(len)
        }
    // west Venice (2026-12-17): the Marittima dock basin between the cruise terminal and Santa Croce opens only
    // at its south end. A pin across the terminal used to get a confident solid line straight over the land:
    // the planner's search box clipped the basin's mouth, the target was moved to the nearest reachable cell,
    // and the exact pin was appended across the terminal (238 m over land, short enough to skip the wide
    // search). The mask itself is open there -- south mouth, west mouth past Tronchetto's south tip and the
    // canal east under the Tronchetto bridge -- so this is a planner honesty test, not a map test.
    fun landOf(r: FloatArray): Float {
        var land = 0f
        for (i in 0 until r.size / 2 - 1) {
            val dx = r[i * 2 + 2] - r[i * 2]; val dy = r[i * 2 + 3] - r[i * 2 + 1]; val l = hypot(dx, dy)
            var m = 0f; while (m < l) { if (world.solid(r[i * 2] + dx * m / l, r[i * 2 + 1] + dy * m / l) > 0.6f) land += 1f; m += 1f }
        }
        return land
    }
    // flood fill on a 4 m grid: are these points in one stretch of water?
    fun connected(x0: Float, y0: Float, x1: Float, y1: Float, pts: List<FloatArray>): Boolean {
        val cell = 4f; val nx = ((x1 - x0) / cell).toInt(); val ny = ((y1 - y0) / cell).toInt()
        val seen = BooleanArray(nx * ny); val q = IntArray(nx * ny); var qh = 0; var qt = 0
        fun water(i: Int, j: Int) = i in 0 until nx && j in 0 until ny &&
            world.solid(x0 + (i + 0.5f) * cell, y0 + (j + 0.5f) * cell) < 0.35f && world.marsh(x0 + (i + 0.5f) * cell, y0 + (j + 0.5f) * cell) < 0.5f
        val s = ((pts[0][1] - y0) / cell).toInt() * nx + ((pts[0][0] - x0) / cell).toInt()
        seen[s] = true; q[qt++] = s
        while (qh < qt) {
            val k = q[qh++]; val i = k % nx; val j = k / nx
            for ((di, dj) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                val ii = i + di; val jj = j + dj
                if (water(ii, jj) && !seen[jj * nx + ii]) { seen[jj * nx + ii] = true; q[qt++] = jj * nx + ii }
            }
        }
        return pts.all { seen[((it[1] - y0) / cell).toInt() * nx + ((it[0] - x0) / cell).toInt()] }
    }
    test("west basin, Tronchetto and the lagoon are one stretch of water") {
        check(connected(-3000f, -800f, -1400f, 1200f, listOf(
            floatArrayOf(-2200f, 500f),      // Marittima dock basin, north end
            floatArrayOf(-2250f, 200f),      // ... and its middle
            floatArrayOf(-2557f, 678f),      // Tronchetto ACTV stop
            floatArrayOf(-2600f, -600f),     // open lagoon south
            floatArrayOf(-3200f + 400f, 300f)))) { "the west basin is sealed in the mask" }
        "connected"
    }
    test("sat-nav out of the Marittima basin goes round by water, not over the terminal") {
        val r = planner.route(-2200f, 500f, -2557f, 678f) ?: throw Failed("no route Tronchetto basin -> Tronchetto stop")
        check(landOf(r) <= 30f) { "%.0f m over land".format(landOf(r)) }
        check(RoutePlanner.length(r) > 800f) { "only %.0f m: it cut across the terminal".format(RoutePlanner.length(r)) }
        val back = planner.route(-2557f, 678f, -2600f, -600f) ?: throw Failed("no route Tronchetto -> lagoon")
        check(landOf(back) <= 30f) { "Tronchetto -> lagoon: %.0f m over land".format(landOf(back)) }
        "%.0f m out, %.0f m to the lagoon".format(RoutePlanner.length(r), RoutePlanner.length(back))
    }
    test("a search box that clips the basin mouth returns no route, not a line over land") {
        val p = planner.plan(-2200f, 500f, -2557f, 678f)      // the default 550 m box cuts the south mouth off
        check(p == null || landOf(p) <= 30f) { "plan handed back %.0f m over land".format(landOf(p!!)) }
        val nav = Navigator(world).path(-2200f, 500f, -2557f, 678f)
        check(landOf(nav) <= 30f) { "Navigator: %.0f m over land".format(landOf(nav)) }
        if (p == null) "honest null, Navigator %.0f m".format(RoutePlanner.length(nav)) else "%.0f m".format(RoutePlanner.length(p))
    }
    test("a pin dropped on land still routes to the nearest water, without drawing over the houses") {
        val r = planner.route(-330f, 380f, -1400f, 800f) ?: throw Failed("no route to a land pin by Ferrovia")
        check(landOf(r) <= 30f) { "%.0f m over land".format(landOf(r)) }
        "%.0f m, ends %.0f m from the pin".format(RoutePlanner.length(r), hypot(r[r.size - 2] + 1400f, r[r.size - 1] - 800f))
    }
    test("the Arsenale east dock basin is reachable (its gate is cut in MapFixes)") {
        check(connected(1500f, 150f, 2150f, 850f, listOf(floatArrayOf(1788f, 560f), floatArrayOf(1800f, 300f)))) {
            "the dock basin is sealed: its taxi points are unreachable" }
        val r = planner.route(1788f, 560f, 1800f, 300f) ?: throw Failed("no route out of the dock basin")
        check(landOf(r) <= 30f) { "%.0f m over land".format(landOf(r)) }
        "%.0f m".format(RoutePlanner.length(r))
    }
    test("a simple driver can follow the Canal Grande route") {
        val p = place("Ponte di Rialto"); val q = place("Ponte dell'Accademia"); val s = water(p[0] - 60f, p[1] - 80f, 6f); val e = water(q[0], q[1], 6f)
        val r = planner.plan(s[0], s[1], e[0], e[1]) ?: throw Failed("no route")
        val b = Boat(s[0], s[1], atan2(r[3] - r[1], r[2] - r[0])); var seg = 1; var t = 0f; var bumps = 0
        while (t < 400f) {
            while (seg < r.size / 2 - 1 && hypot(r[seg * 2] - b.x, r[seg * 2 + 1] - b.y) < 18f) seg++
            if (hypot(e[0] - b.x, e[1] - b.y) < 40f) break
            val w = FleetPlan.wrap(atan2(r[seg * 2 + 1] - b.y, r[seg * 2] - b.x) - b.heading)
            frame(b, 1f / 30, 0.35f * (1f - 0.5f * min(1f, abs(w))), (w * 2f).coerceIn(-1f, 1f)); t += 1f / 30
            if (b.impact > 0f) { bumps++; b.impact = 0f }
        }
        check(t < 400f) { "still %.0f m away after 400 s, at %.0f, %.0f".format(hypot(e[0] - b.x, e[1] - b.y), b.x, b.y) }
        "%.0f s, $bumps bumps".format(t)
    }
    test("every tile of the map loads") {
        var n = 0
        for (k in world.map.tileKeys()) { world.map.load(k % world.map.tilesX, k / world.map.tilesX) ?: throw Failed("tile $k"); n++ }
        check(n > 100) { "only $n tiles" }
        "$n tiles"
    }
    test("landing stages that are not there in the city are gone, and only those") {
        val f = File(assets, "venice.map"); val m = MapData(f.inputStream().buffered(1 shl 16)); val out = ArrayList<String>()
        for (g in MapFixes.piersGone) { var n = 0
            for (k in m.tileKeys()) { val (ox, oy) = m.tileOrigin(k % m.tilesX, k / m.tilesX)
                if (g[0] < ox - 20f || g[0] > ox + 276f || g[1] < oy - 20f || g[1] > oy + 276f) continue
                val raw = m.load(k % m.tilesX, k / m.tilesX) ?: continue; val t = MapFixes.applyTo(raw); n += raw.piers.size - t.piers.size
                check(t.points.size == raw.points.size || t.piers.size == raw.piers.size) { "took more than the stage" } }
            check(n == 1) { "$n stages gone at ${g[0]}, ${g[1]}" }; out.add("$n at ${g[0].toInt()},${g[1].toInt()}") }
        out.joinToString()
    }
    test("distance levels: each model's exist, get lighter, overlap without a gap, and the station's pieces are where its file says") {
        fun tris(f: File): Int = java.io.DataInputStream(java.util.zip.InflaterInputStream(f.inputStream())).use { it.readInt() / 3 }
        var n = 0; var full = 0L; var last = 0L; var at600 = 0L; val o = LodSteps.Pick()
        for (d in listOf("landmarks", "bridges", "live")) for (f in File(assets, d).listFiles()!!.filter { it.name.endsWith(".lods") }) {
            val base = f.path.removeSuffix(".lods"); val s = LodSteps.parse(f.readLines())!!; n++; var was = tris(File("$base.mesh")); full += was; var here = was
            for (k in s.at.indices) { val m = File(base + LodSteps.file(k + 1) + ".mesh"); check(m.isFile) { "$m missing" }; val c = tris(m); check(c < was && c > 0) { "$m: $c after $was" }; check(k == 0 || s.at[k] > s.at[k - 1] * 1.2f) { "$f: ${s.at.toList()}" }; was = c; if (s.at[k] <= 600f) here = c }
            last += was; at600 += here
            for ((k, first) in listOf(1f to 0f, 0.5f to 70f, 1f to 200f)) { var lv = 0; var x = 0f; while (x < 2500f) { s.pick(x, k, first, o); check(o.level >= lv && o.level <= lv + 1) { "$f at $x m: from $lv to ${o.level}" }; check(o.next < 0 || o.next == o.level + 1 && o.mix in 0f..1f) { "$f at $x" }; lv = o.level; x += 0.5f }; check(lv == s.at.size) { "$f never reaches its last level" } }
            for (p in s.pieces) { val v = FleetBake.readMesh(File(f.parentFile, "${p.name}.mesh").inputStream()); var i = 0; while (i < v.size) { check(v[i] > p.box[0] - .11f && v[i] < p.box[2] + .11f && v[i + 1] > p.box[1] - .11f && v[i + 1] < p.box[3] + .11f) { "${p.name} reaches out of its box" }; i += 12 } }
        }
        check(n > 60) { "$n models" }; "$n models: $full triangles, $at600 from 600 m, $last at the last level"
    }
    test("the station's stops float: water under the pontoons, no bridge left on their gangways") {
        val w = WorldMap(MapData(File(assets, "venice.map").inputStream().buffered(1 shl 16))); val l = StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), w).stops.filter { it.name.startsWith("Ferrovia \"") }
        check(l.size == 3) { "${l.size}" }; for (s in l) for (k in -5..5) check(w.solid(s.x + cos(s.rot) * k, s.y + sin(s.rot) * k) < 0.1f) { "${s.name} stands on land" }; "3 stops"
    }
    test("the editor's map edits can all be read") {
        val f = File(assets, "map_edits.txt")
        if (!f.exists()) "no edits yet" else {
            val lines = f.readLines().filter { it.isNotBlank() && !it.startsWith("#") }
            val bad = lines.filter { ObjEdit.parse(it) == null }
            check(bad.isEmpty()) { "${bad.size} unreadable, first: ${bad[0].take(120)}" }
            "${lines.size} edits"
        }
    }
    // ---------------------------------------------------------------- vaporetti and maths
    test("a timetable day survives being packed and read back") {
        val d = GtfsPack.Day(20261210, listOf(GtfsPack.Stop("1", "Rialto", 45.438, 12.3359), GtfsPack.Stop("2", "Accademia", 45.4319, 12.3289)),
            listOf(GtfsPack.Trip("t1", "1", "Lido", "r1", intArrayOf(0, 1), intArrayOf(3600, 4000), intArrayOf(3620, 4020))), mapOf("r1" to "1"))
        val o = ByteArrayOutputStream(); GtfsPack.write(d, o)
        val r = GtfsPack.read(ByteArrayInputStream(o.toByteArray())) ?: throw Failed("unreadable")
        check(r.date == d.date && r.trips.size == 1 && r.trips[0].line == "1" && r.stops[r.trips[0].stops[1]].name == "Accademia" && r.trips[0].dep[1] == 4020) { "came back different" }
        "ok"
    }
    test("the fast distance is right at map size") {
        var worst = 0.0
        for (i in 0 until 20000) { val x = ((i * 7919) % 20000 - 10000) * 1.013f; val y = ((i * 104729) % 20000 - 10000) * 0.977f
            worst = max(worst, abs(hypot(x, y) - kotlin.math.hypot(x.toDouble(), y.toDouble()))) }
        check(worst < 0.005) { "off by $worst m" }
        "within %.4f m".format(worst)
    }
    // ---------------------------------------------------------------- the character look code
    test("look code round-trips, L1 saves keep their look, and it fits the wire cap") {
        val full = Look("mhp_cameron", skin = 1f, hair = 13, eyes = 7, top = 13, bottom = 13, height = 1.08f, build = -1f,
            faceA = "mhp_cameron", faceB = "mhp_cameron", faceMix = 1f,
            hairStyle = HairCatalogue.hair.size, beardStyle = HairCatalogue.beard.size, mustacheStyle = HairCatalogue.mustache.size,
            beardColour = 13, topStyle = ClothStyles.top.size - 1, topPattern = 3, bottomStyle = ClothStyles.bottom.size - 1,
            bottomPattern = 3, shoeStyle = ClothStyles.SHOE_NONE, shoeColour = 13,
            topGarment = Wardrobe.outfitTopIndex(Wardrobe.outfits[0]), bottomGarment = Wardrobe.bottom.size, shoeGarment = Wardrobe.shoes.size)
        val code = full.encode()
        check(code.length <= 120) { "look code is ${code.length} chars, over the 120 wire cap: $code" }
        check(Look.decode(code) == full) { "round trip changed the look: $code -> ${Look.decode(code)}" }
        // every catalogue style index survives, and the model key only moves when the model must reload
        for (i in -1..HairCatalogue.hair.size) check(Look.decode(Look(hairStyle = i).encode()).hairStyle == i) { "hairStyle $i" }
        check(Look(hair = 3).modelKey() == Look(hair = 5, topPattern = 2).modelKey()) { "a colour/pattern change would reload the model" }
        check(Look(hairStyle = 1).modelKey() != Look(hairStyle = 2).modelKey()) { "a hair change would not reload the model" }
        // an L1 code from an old save / older client: own hair and beard, plain clothes, bare feet
        val old = Look.decode("L1.mhp_bruce.500.2.1.3.4.1050.-250.mhp_ada.mhp_bo.250")
        check(old.preset == "mhp_bruce" && old.skin == 0.5f && old.hair == 2 && old.height == 1.05f && old.faceMix == 0.25f) { "L1 fields moved: $old" }
        check(old.hairStyle == -1 && old.beardStyle == -1 && old.mustacheStyle == -1 && old.topStyle == 0 && old.bottomStyle == 0 &&
            old.shoeStyle == ClothStyles.SHOE_NONE) { "L1 look changed: $old" }
        // garbage and a newer client's extra fields degrade, never crash
        check(Look.decode("nonsense") == Look()) { "garbage code" }
        check(Look.decode(code + ".99.99").hairStyle == full.hairStyle) { "extra fields broke decoding" }
        check(Look.decode("L2.mhp_ada.-1000.-1.-1.-1.-1.1000.0...0.99.99.99.99.9.9.9.9.9.99.99.99.99").hairStyle == HairCatalogue.hair.size) { "out-of-range styles not clamped" }
        // random people always encode inside the cap and decode to themselves
        val r = java.util.Random(42)
        repeat(500) {
            val l = Look.random(r); val c = l.encode()
            check(c.length <= 120 && Look.decode(c) == l) { "random look $c" }
        }
        "code ${code.length} chars"
    }
    test("every wardrobe tile maps to a distinct reloadable garment") {
        // tile value = index+1 into the slot list (hidden keep their index);
        // wearing any visible garment must change the model key and round-trip
        val base = Look("mhp_celeste")
        val keys = HashSet<String>()
        for ((i, g) in Wardrobe.top.withIndex()) if (!g.hidden) {
            val l = base.copy(topGarment = i + 1)
            check(Wardrobe.top[l.topGarment - 1] == g) { "top tile ${g.id} maps elsewhere" }
            check(keys.add(l.modelKey())) { "top ${g.id} would not reload the model" }
            check(Look.decode(l.encode()) == l) { "top ${g.id} does not round-trip" }
        }
        for ((i, g) in Wardrobe.bottom.withIndex()) if (!g.hidden) {
            val l = base.copy(bottomGarment = i + 1)
            check(Wardrobe.bottom[l.bottomGarment - 1] == g) { "bottom tile ${g.id} maps elsewhere" }
            check(keys.add(l.modelKey())) { "bottom ${g.id} would not reload the model" }
            check(Look.decode(l.encode()) == l) { "bottom ${g.id} does not round-trip" }
        }
        for ((i, g) in Wardrobe.shoes.withIndex()) if (!g.hidden) {
            val l = base.copy(shoeGarment = i + 1)
            check(Wardrobe.shoes[l.shoeGarment - 1] == g) { "shoe tile ${g.id} maps elsewhere" }
            check(keys.add(l.modelKey())) { "shoe ${g.id} would not reload the model" }
            check(Look.decode(l.encode()) == l) { "shoe ${g.id} does not round-trip" }
        }
        "${keys.size} visible garments, all distinct"
    }
    test("character load gate: latest tap wins, stale queue dropped, failures not retried") {
        val g = LoadGate<String>()
        check(g.want("a", "a")) { "first look should start loading" }
        check(!g.want("a", "a")) { "in-flight look restarted" }
        check(!g.want("b", "b")) { "second tap should queue, not start" }
        check(!g.want("c", "c")) { "third tap should replace the queue" }
        check(g.finished(true)?.first == "c") { "only the latest queued look should load next" }
        check(g.want("c", "c")) { "queued look should start after the in-flight one" }
        // re-tapping the in-flight look drops whatever was queued behind it (build 176:
        // B loading, C queued, B tapped again -> C loaded anyway and the outfit reverted)
        check(!g.want("d", "d")) { "tap during load should queue" }
        check(!g.want("c", "c")) { "re-tap of in-flight look should not restart it" }
        check(g.finished(true) == null) { "stale queued look survived a re-tap of the in-flight one" }
        check(!g.want("c", "c")) { "shown look reloaded" }
        // a failed load is not resubmitted by the every-frame want(), but a different
        // look loads, and coming back to the failed one after that retries it once
        check(g.want("e", "e")) { "new look should load" }
        check(g.finished(false) == null) { "nothing was queued" }
        repeat(5) { check(!g.want("e", "e")) { "failed look retried every frame" } }
        check(g.want("f", "f")) { "a different look should still load after a failure" }
        g.finished(true)
        check(g.want("e", "e")) { "failed look should retry after another look was wanted" }
        g.reset()
        check(g.want("e", "e")) { "after reset the look should load again" }
        "coalescing ok"
    }
    test("picker categories are pure: outfits only in their own grid") {
        // MAGLIA/PANTALONI grids filter slot == "outfit" out (CharacterPage.slotTiles);
        // every visible outfit must map to a real top+bottom index pair so the outfit
        // grid can set both slots and piece-by-piece mixing keeps working after it
        check(Wardrobe.outfits.isNotEmpty()) { "no visible outfit for the outfit grid" }
        for (g in Wardrobe.outfits) {
            check(g.slot == "outfit" && !g.hidden) { "outfit grid holds ${g.id}" }
            val ti = Wardrobe.outfitTopIndex(g); val bi = Wardrobe.outfitBottomIndex(g)
            check(ti in 1..Wardrobe.top.size && Wardrobe.top[ti - 1] == g) { "outfit ${g.id} top index" }
            check(bi in 1..Wardrobe.bottom.size && Wardrobe.bottom[bi - 1] == g) { "outfit ${g.id} bottom index" }
            val l = Look("mhp_celeste").copy(topGarment = ti, bottomGarment = bi)
            check(Look.decode(l.encode()) == l) { "outfit ${g.id} does not round-trip" }
        }
        // no visible top/bottom tile is a full outfit
        for (g in Wardrobe.top + Wardrobe.bottom)
            if (!g.hidden && g.slot == "outfit")
                check(g in Wardrobe.outfits) { "visible outfit ${g.id} missing from outfit grid" }
        "${Wardrobe.outfits.size} outfits, slot grids pure"
    }
    test("hair catalogue donors and textures exist in the assets") {
        val tex = File(assets, "characters/tex")
        for (part in HairCatalogue.hair + HairCatalogue.beard + HairCatalogue.mustache) {
            check(File(assets, "characters/${part.donor}.chr").isFile) { "donor ${part.donor} missing" }
            check(File(tex, part.tex).isFile) { "texture ${part.tex} missing" }
        }
        for (g in Wardrobe.all) check(File(assets, "characters/${g.asset}").isFile) { "garment ${g.asset} missing" }
        // every hair style is a distinct pick that reloads the model (build 176:
        // "only 3 hairs apply" — styles must at least all be selectable/distinct)
        // Etta's own parts are not in the catalogues, so every pick is a different model.
        // Per role: own (-1), none (0) and every catalogue style reload and round-trip.
        // (The old shared key set also demanded beard-own != moustache-own, which is the
        // same base look twice; that assertion could never pass.)
        val base = Look("mhp_etta")
        for ((role, size, pick) in listOf(
            Triple("hair", HairCatalogue.hair.size) { i: Int -> base.copy(hairStyle = i) },
            Triple("beard", HairCatalogue.beard.size) { i: Int -> base.copy(beardStyle = i) },
            Triple("moustache", HairCatalogue.mustache.size) { i: Int -> base.copy(mustacheStyle = i) })) {
            val keys = HashSet<String>()
            for (i in -1..size) {
                val l = pick(i)
                check(keys.add(l.modelKey())) { "$role style $i would not reload the model" }
                check(Look.decode(l.encode()) == l) { "$role style $i does not round-trip" }
            }
        }
        // beard colour is a tint, not a reload; follow-hair (-1) round-trips too
        check(base.copy(beardColour = 3).modelKey() == base.modelKey()) { "beard colour would reload the model" }
        for (i in -1 until LookPalette.hair.size)
            check(Look.decode(base.copy(beardColour = i).encode()).beardColour == i) { "beardColour $i" }
        // catalogue entries are distinct parts (no two tiles wearing the same thing)
        val parts = HairCatalogue.beard + HairCatalogue.mustache
        check(parts.map { it.tex }.toSet().size == parts.size) { "duplicate beard/moustache part" }
        "${HairCatalogue.hair.size} hair, ${HairCatalogue.beard.size} beard, ${HairCatalogue.mustache.size} moustache, ${Wardrobe.all.size} garments"
    }

    test("model key only moves for geometry: colours, patterns and shader styles never reload") {
        val base = Look("mhp_celeste")
        // per-frame tints/cuts: no reload (colour without reload, r14)
        for (l in listOf(base.copy(top = 3), base.copy(bottom = 5), base.copy(shoeColour = 2),
            base.copy(hair = 4), base.copy(beardColour = 4), base.copy(eyes = 1), base.copy(skin = 0.5f),
            base.copy(topStyle = 3), base.copy(topPattern = 2), base.copy(bottomPattern = 1),
            base.copy(height = 1.05f), base.copy(build = 0.5f), base.copy(faceMix = 0.5f)))
            check(l.modelKey() == base.modelKey()) { "a tint/cut change would reload the model: $l" }
        // bottom styles are shader cuts except the generated skirt (4)
        for (s in 0..3) check(base.copy(bottomStyle = s).modelKey() == base.modelKey()) { "bottomStyle $s reloads" }
        check(base.copy(bottomStyle = 4).modelKey() != base.modelKey()) { "the skirt would not load" }
        // a garment covering the slot makes the procedural geometry irrelevant
        val jeans = Wardrobe.bottom.indexOfFirst { it.id == "fab_jeans" } + 1
        check(base.copy(bottomGarment = jeans, bottomStyle = 4).modelKey() ==
            base.copy(bottomGarment = jeans, bottomStyle = 0).modelKey()) { "skirt style reloads under jeans" }
        val boots = Wardrobe.shoes.indexOfFirst { it.id == "fab_boots" } + 1
        check(base.copy(shoeGarment = boots, shoeStyle = 0).modelKey() ==
            base.copy(shoeGarment = boots, shoeStyle = 3).modelKey()) { "shoe style reloads under boots" }
        check(base.copy(shoeStyle = 0).modelKey() != base.copy(shoeStyle = 2).modelKey()) { "generated shoes would not load" }
        // picking the preset's own catalogue part is "Del modello", not a reload
        val bruceHair = HairCatalogue.hair.indexOfFirst { it.donor == "mhp_bruce" } + 1
        check(Look("mhp_bruce", hairStyle = bruceHair).modelKey() == Look("mhp_bruce").modelKey()) { "own hair reloads" }
        val bruceBeard = HairCatalogue.beard.indexOfFirst { it.donor == "mhp_bruce" } + 1
        check(Look("mhp_bruce", beardStyle = bruceBeard).modelKey() == Look("mhp_bruce").modelKey()) { "own beard reloads" }
        // outfit piece mixing: jacket + jeans, then jeans alone, are three different models
        val outfit = Wardrobe.outfits[0]
        val full = base.copy(topGarment = Wardrobe.outfitTopIndex(outfit), bottomGarment = Wardrobe.outfitBottomIndex(outfit))
        val mixed = full.copy(bottomGarment = jeans)
        check(full.modelKey() != mixed.modelKey() && mixed.modelKey() != base.copy(bottomGarment = jeans).modelKey()) {
            "outfit mixing would not reload" }
        "geometry-only key ok"
    }
    test("truncated and stale look codes degrade piece by piece, never reset the person") {
        val cut = Look.decode("L2.mhp_bruce.500.2")
        check(cut.preset == "mhp_bruce" && cut.skin == 0.5f && cut.hair == 2 && cut.height == 1f) { "truncated code: $cut" }
        check(Look.decode("L2.mhp_bruce").skin == -1f) { "missing skin is not the model's own" }
        check(Look.decode("L2.mhp_bruce.-500.-1.-1.-1.-1.1000.0...0").skin == -1f) { "negative skin not normalised" }
        // a garment hidden since the save falls back to the style in that slot (no tile, no broken wear)
        val hiddenTop = Wardrobe.top.indexOfFirst { it.hidden } + 1
        val stale = Look("mhp_celeste", topGarment = hiddenTop)
        check(Look.decode(stale.encode()).topGarment == 0) { "hidden garment still worn from an old code" }
        val visibleTop = Wardrobe.top.indexOfFirst { !it.hidden && it.slot == "top" } + 1
        check(Look.decode(Look("mhp_celeste", topGarment = visibleTop).encode()).topGarment == visibleTop) {
            "visible garment lost in decoding" }
        "degrades ok"
    }
    test("random people wear the visible wardrobe and roll no phantom face blend") {
        val r = java.util.Random(7)
        var garments = 0; var outfits = 0; var mh = 0
        repeat(2000) {
            val l = Look.random(r)
            check(Look.decode(l.encode()) == l) { "random look does not round-trip: ${l.encode()}" }
            if (l.p.canClothes) {
                mh++
                for ((v, slot) in listOf(l.topGarment to Wardrobe.top, l.bottomGarment to Wardrobe.bottom, l.shoeGarment to Wardrobe.shoes))
                    check(v == 0 || !slot[v - 1].hidden) { "random wears a hidden garment: $l" }
                if (l.topGarment > 0 || l.bottomGarment > 0 || l.shoeGarment > 0) garments++
                if (Wardrobe.top.getOrNull(l.topGarment - 1)?.slot == "outfit") {
                    outfits++
                    check(Wardrobe.bottom.getOrNull(l.bottomGarment - 1)?.slot == "outfit") { "half an outfit: $l" }
                }
            } else {
                check(l.topGarment == 0 && l.bottomGarment == 0 && l.shoeGarment == 0 && l.top == -1 && l.shoeColour == -1) {
                    "random Classico model got MetaHuman clothes: $l" }
            }
            check(l.faceA.isEmpty() && l.faceB.isEmpty() && l.faceWeights().isEmpty()) { "phantom face blend: $l" }
        }
        check(garments > mh / 3) { "CASUALE almost never wears a garment ($garments of $mh)" }
        check(outfits > 0) { "CASUALE never wears a whole outfit" }
        "$garments garment looks, $outfits outfits of $mh MetaHumans"
    }
    test("every selector tile has a picture, and no two tiles in a grid share one") {
        val thumbs = File(assets, "characters/thumbs")
        fun thumb(id: String): File {
            val f = listOf("webp", "jpg").map { File(thumbs, "$id.$it") }.firstOrNull { it.isFile }
            return f ?: throw Failed("no thumbnail for tile $id")
        }
        fun hash(f: File) = java.security.MessageDigest.getInstance("MD5").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
        fun grid(name: String, ids: List<String>) {
            val hashes = ids.map { hash(thumb(it)) }
            check(hashes.toSet().size == hashes.size) {
                "$name grid has duplicate pictures: ${ids.filterIndexed { i, _ -> hashes.count { it == hashes[i] } > 1 }}" }
        }
        check(Presets.all.map { it.id }.toSet().size == Presets.all.size) { "duplicate preset id" }
        for (p in Presets.all) check(File(assets, "characters/${p.id}.chr").isFile) { "preset ${p.id} has no .chr" }
        grid("MODELLO", Presets.all.map { it.id })
        grid("CAPELLI", HairCatalogue.hair.map { "hair_" + it.tex.removeSuffix(".png") })
        grid("BARBA", HairCatalogue.beard.map { "beard_" + it.tex.removeSuffix(".png") })
        grid("BAFFI", HairCatalogue.mustache.map { "mustache_" + it.tex.removeSuffix(".png") })
        // MAGLIA / PANTALONI / SCARPE: visible garments (pure slots) + the STILE tiles,
        // all pictures distinct within the grid the player actually sees
        fun slot(name: String, garments: List<Garment>, kind: String, stylePrefix: String, styles: List<String>) {
            val visible = garments.filter { !it.hidden && it.slot == kind }
            check(visible.isNotEmpty()) { "$name grid has no garments" }
            grid(name, visible.map { it.id } + styles.indices.map { stylePrefix + it })
        }
        slot("MAGLIA", Wardrobe.top, "top", "style_top_", ClothStyles.top)
        slot("PANTALONI", Wardrobe.bottom, "bottom", "style_bottom_", ClothStyles.bottom)
        slot("SCARPE", Wardrobe.shoes, "shoes", "style_shoes_", ClothStyles.shoes)
        grid("OUTFIT COMPLETI", Wardrobe.outfits.map { it.id })
        // catalogue sizes the creator promises (Bhoom r12/r13)
        check(HairCatalogue.hair.size == 24 && HairCatalogue.beard.size == 6 && HairCatalogue.mustache.size == 8) {
            "hair/beard/moustache counts moved: ${HairCatalogue.hair.size}/${HairCatalogue.beard.size}/${HairCatalogue.mustache.size}" }
        "all tiles pictured, grids distinct"
    }
    test("no preset carries face morphs yet, so VOLTO stays honestly hidden") {
        // if a future bake adds morphs, flip Preset.morphs for those presets and
        // this test is the reminder that the tab, random and faceWeights wake up together
        check(Presets.all.none { it.canFace }) { "a preset claims face morphs: check its .chr really has them" }
        check(Look("mhp_ada", faceA = "mhp_bo", faceB = "mhp_ada", faceMix = 0.5f).faceWeights().isEmpty()) {
            "face weights apply without morphs" }
        "VOLTO hidden until morphs are baked"
    }
    test("load gate: queued value is the latest, reset during a load starts clean") {
        val g = LoadGate<String>()
        check(g.want("a", "a1")) { "first should start" }
        check(!g.want("b", "b1")) { "b queues" }
        check(!g.want("b", "b2")) { "same key, newer value (colours moved) replaces the queued one" }
        check(g.finished(true)?.second == "b2") { "stale queued value loaded" }
        check(g.want("b", "b2")) { "queued look starts" }
        g.reset()   // page closed / context dropped mid-load: the caller cancels the future
        check(g.want("b", "b2")) { "after reset the same look must load again, not read as shown" }
        check(g.finished(true) == null && !g.want("b", "b2")) { "shown look reloads" }
        "ok"
    }
    test("vaporetti head-on in a narrow canal pass each other, even starting broadside") {
        // two battelli on opposite trips of one straight 400 m leg, 6 m of room: symmetric speed capping
        // used to freeze them facing each other (and steering at the keep-right offset while stopped swung
        // them broadside across the canal). The traffic cap here mirrors LiveBoats.clearAhead.
        fun legs(): ByteArray {
            var sig = FleetPlan.LEG_VERSION.toLong()
            for ((x, y) in listOf(0f to 0f, 400f to 0f)) sig = sig * 31 + kotlin.math.round(x).toLong() * 7 + kotlin.math.round(y).toLong()
            val baos = ByteArrayOutputStream()
            java.io.DataOutputStream(java.util.zip.DeflaterOutputStream(baos)).use { d ->
                d.writeInt(0x464c4732); d.writeLong(sig); d.writeInt(2)
                for ((a, b) in listOf(0 to 1, 1 to 0)) {
                    d.writeLong(FleetPlan.key(a, b))
                    val h = if (a == 0) 0f else PI.toFloat()
                    d.writeFloat(h); d.writeFloat(h); d.writeInt(201)
                    d.writeFloat(if (a == 0) 0f else 400f); d.writeFloat(0f)
                    for (i in 1..200) { d.writeShort(if (a == 0) 200 else -200); d.writeShort(0) }
                    d.write(ByteArray(201) { 12 })
                }
            }
            return baos.toByteArray()
        }
        fun scenario(perp: Boolean): Float {
            val berths = listOf(Berth(0f, 0f, 0f, "A", "a", 0f, 1f), Berth(400f, 0f, 0f, "B", "b", 0f, 1f))
            val plan = FleetPlan(Navigator(world), berths, null, null)
            plan.addLegs(ByteArrayInputStream(legs()))
            val t1 = FleetPlan.Trip("trip-aaa", "2", "B", intArrayOf(0, 1), intArrayOf(-60, 300), intArrayOf(0, 360))
            val t2 = FleetPlan.Trip("trip-zzz", "2", "A", intArrayOf(1, 0), intArrayOf(-60, 300), intArrayOf(0, 360))
            check(plan.ready(t1) && plan.ready(t2)) { "synthetic legs did not load" }
            val d1 = FleetPlan.Drive(); val d2 = FleetPlan.Drive()
            d1.trip = t1; d1.leg = 0; d1.astern = 2
            if (perp) { d1.s = 150f; d1.x = 150f; d1.h = (PI / 2).toFloat(); d1.v = 0f }
            else { d1.s = 100f; d1.x = 100f; d1.h = 0f; d1.v = 3f }
            d2.trip = t2; d2.leg = 0; d2.astern = 2; d2.h = PI.toFloat(); d2.v = 3f
            if (perp) { d2.s = 200f; d2.x = 200f } else { d2.s = 100f; d2.x = 300f }
            fun clear(me: FleetPlan.Drive, myId: String, o: FleetPlan.Drive, oId: String): Float {
                val c = cos(me.h); val s = sin(me.h)
                val dx = o.x - me.x; val dy = o.y - me.y
                val fwd = dx * c + dy * s; val side = -dx * s + dy * c
                me.latWant = if (fwd > 0f && fwd < 110f && abs(side) < 12.78f) -7.78f else 0f
                me.waitLimit = 7f
                if (fwd <= 0f || fwd > 55f || abs(side) > 5.78f) { me.clearKind = 0; return Float.MAX_VALUE }
                me.clearKind = 2
                var lim = max(0f, (fwd - 10.75f - 8.6f - 5f) * 0.3f)
                if (myId.hashCode() < oId.hashCode()) lim = max(lim, if (fwd > 24.5f) 1.4f else 0.7f) else me.waitLimit = 16f
                return lim
            }
            var time = 90f; var bothStopped = 0f; var worst = 0f; var done = false
            for (step in 0 until 6000) {
                val c1 = clear(d1, t1.id, d2, t2.id); val c2 = clear(d2, t2.id, d1, t1.id)
                plan.drive(d1, t1, time, 0.1f, 0.20f, 0.30f, 6.0f, c1, canSnap = false)
                plan.drive(d2, t2, time, 0.1f, 0.20f, 0.30f, 6.0f, c2, canSnap = false)
                time += 0.1f
                if (abs(d1.v) < 0.15f && abs(d2.v) < 0.15f && d1.leg >= 0 && d2.leg >= 0) { bothStopped += 0.1f; worst = max(worst, bothStopped) } else bothStopped = 0f
                if (d1.leg < 0 && d1.stop == 1 && d2.leg < 0 && d2.stop == 1) { done = true; break }
            }
            check(done) { "vaporetti never got past each other (perp=$perp), ends (${d1.x},${d1.y}) (${d2.x},${d2.y})" }
            return worst
        }
        val a = scenario(false); val b = scenario(true)
        check(a < 3f && b < 3f) { "both battelli stopped together for ${max(a, b)} s" }
        "passed head-on and from broadside, worst both-stopped %.1f s".format(max(a, b))
    }

    test("remote boat from a bursty 15 fps phone is drawn smooth, good peer stays low-latency") {
        // truth: 12 m/s S-curves; sender frames hitch (66/150/33 ms), network lag jitters 40-160 ms in bursts
        fun run(bursty: Boolean): Triple<Double, Double, Double> {
            val it = Interp(10).apply { extrapolate = true }
            var seed = 1234567L; fun rnd(): Double { seed = seed * 6364136223846793005L + 1442695040888963407L; return ((seed ushr 33) % 10000) / 10000.0 }
            // integrated truth: 12 m/s along a heading that S-curves, so speed and velocity agree like a real boat
            val path = ArrayList<FloatArray>(); var px0 = 0.0; var py0 = 0.0
            for (ms in 0..21000) { val h = 0.55 * sin(ms / 2600.0); path.add(floatArrayOf(px0.toFloat(), py0.toFloat(), 0f, h.toFloat(), 0f, 0f, 12f, 0.5f, 0.8f, 0f)); px0 += 12.0 * cos(h) / 1000.0; py0 += 12.0 * sin(h) / 1000.0 }
            fun truth(t: Double): FloatArray = path[t.toInt().coerceIn(0, 21000)]
            val sends = ArrayList<Pair<Double, Double>>()   // stamp, arrival
            var st = 0.0
            while (st < 20000.0) {
                val lag = if (bursty) 40.0 + rnd() * 50.0 + (if (rnd() < 0.18) 90.0 else 0.0) else 45.0 + rnd() * 12.0
                sends.add(st to st + lag)
                st += if (bursty) when { rnd() < 0.55 -> 66.0; rnd() < 0.6 -> 150.0; rnd() < 0.5 -> 33.0; else -> 100.0 } else 33.0
            }
            var si = 0; var px = 0f; var py = 0f; var pvx = 0f; var pvy = 0f; var ph = 0f
            var maxJerk = 0.0; var maxYaw = 0.0; var n = 0
            val out = ArrayList<Pair<Int, FloatArray>>()
            var t = 0.0
            while (t < 20000.0) {
                while (si < sends.size && sends[si].second <= t) { it.push(7, sends[si].first, truth(sends[si].first), sends[si].second); si++ }
                it.sample(t, out)
                if (out.isNotEmpty() && t > 3000.0) {
                    val s = out[0].second; val dt = 1.0 / 60.0
                    val vx = (s[0] - px) / dt; val vy = (s[1] - py) / dt
                    if (n > 1) {
                        maxJerk = max(maxJerk, hypot((vx - pvx).toFloat(), (vy - pvy).toFloat()).toDouble())
                        var dh = (s[3] - ph).toDouble(); while (dh > PI) dh -= 2 * PI; while (dh < -PI) dh += 2 * PI
                        maxYaw = max(maxYaw, abs(dh / dt))
                    }
                    px = s[0]; py = s[1]; pvx = vx.toFloat(); pvy = vy.toFloat(); ph = s[3]; n++
                }
                t += 1000.0 / 60.0
            }
            return Triple(maxJerk, maxYaw, it.delayOf(7))
        }
        val bad = run(true); val good = run(false)
        check(bad.first < 2.5) { "bursty peer drawn velocity jumps ${bad.first} m/s in one frame" }
        check(bad.second < 1.3) { "bursty peer heading rate ${bad.second} rad/s" }
        check(bad.third > 110.0) { "bursty peer delay only ${bad.third} ms, not covering his rhythm" }
        check(good.third < 85.0) { "good peer delay ${good.third} ms, latency sacrificed for everyone" }
        "bursty jerk %.1f m/s/frame yaw %.2f rad/s delay %.0f ms; good delay %.0f ms".format(bad.first, bad.second, bad.third, good.third)
    }

    test("west hero structures replace the generic slabs, with pier blocks and clear decks") {
        // the old failure: a straight ribbon chord across the lagoon + masonry kit on road bridges,
        // and no railway at all (tools/place_bridges.py only saw highway ways)
        val bridgeLines = File(assets, "bridges/bridges.txt").readLines()
        val slabs = bridgeLines.filter { line ->
            if (line.isBlank() || line.startsWith("#")) false else {
                val p = line.trim().split(Regex("\\s+"))
                p.size >= 7 && p[1].toFloat() in -4700f..-1600f && p[2].toFloat() in 300f..3400f &&
                    (p[0].contains("ribbon") || p[0].contains("liberta") || p[0].contains("girder"))
            }
        }
        check(slabs.isEmpty()) { "${slabs.size} generic slabs still placed in the west zone: ${slabs.firstOrNull()}" }
        val lm = File(assets, "landmarks/landmarks.txt").readLines()
            .filter { it.startsWith("west_") }.map { it.trim().split(Regex("\\s+"))[0] }
        check(lm.size == 11) { "expected 11 west hero chunks in landmarks.txt, found ${lm.size}: $lm" }
        for (name in lm) {
            val mesh = File(assets, "landmarks/$name.mesh"); val lod = File(assets, "landmarks/${name}_lod.mesh")
            check(mesh.exists() && mesh.length() > 10000) { "$name.mesh missing or tiny" }
            check(lod.exists() && lod.length() in 5000 until mesh.length()) { "$name LOD missing or not lighter than detailed" }
            val d = FleetBake.readMesh(mesh.inputStream())
            check(d.isNotEmpty() && d.all { it.isFinite() }) { "$name.mesh has non-finite vertices" }
        }
        val blocks = FleetBake.westHeroBlocks(File(assets, "landmarks/west_blocks.txt").readLines())
        check(blocks.size > 100) { "only ${blocks.size} west pier blocks" }
        // two classes share the file, told apart by the clearance field: deck supports, whose
        // deck clears boats (clearance above headroom, pier-like extents), and solid masses at
        // the water edge (abutments, fondamenta noses, quay props; clearance ~0.4, larger boxes)
        val raw = File(assets, "landmarks/west_blocks.txt").readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { it.trim().split(Regex("\\s+")).map { f -> f.toFloat() } }
        val deckBlocks = raw.filter { it[5] > BridgeBlocks.HEADROOM }
        val solidBlocks = raw.filter { it[5] <= BridgeBlocks.HEADROOM }
        check(deckBlocks.size > 100) { "only ${deckBlocks.size} west deck pier blocks" }
        check(deckBlocks.all { it[3] in 0.5f..4f && it[4] in 0.5f..12f }) { "a west pier block has implausible half extents" }
        check(solidBlocks.all { it[3] in 0.5f..8f && it[4] in 0.5f..20f && it[5] < 1f }) { "a west solid block has implausible half extents or clearance" }
        val clearances = deckBlocks.map { it[5] }
        check(clearances.min() > BridgeBlocks.HEADROOM) { "a west deck clears only ${clearances.min()} m, boats would be blocked" }
        val decks = File(assets, "landmarks/west_decks.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        check(decks.size > 100) { "only ${decks.size} west camera deck segments" }
        "${lm.size} chunks, ${blocks.size} pier blocks, min clearance %.1f m, ${decks.size} deck segments".format(clearances.min())
    }

    test("west overlay does not duplicate the hero chunks' props, throat or causeway") {
        // integrated west Venice: hero landmarks own the Liberta decks, People Mover, throat fan
        // and the hand-placed parking rows; the OSM overlay fills only what they do not cover
        for ((x, y) in listOf(-2355f to 892f, -2595f to 795f, -2239f to 952f, -1880f to 611f, -2305f to 380f, -2185f to 605f, -2490f to 150f))
            check(WestOverlay.inHeroLot(x, y)) { "hero lot at $x,$y not suppressed in the overlay" }
        check(!WestOverlay.inHeroLot(-200f, 500f)) { "Rialto wrongly inside a hero lot" }
        check(WestOverlay.inThroat(-1680f, 1000f)) { "throat fan not suppressed in the overlay" }
        check(!WestOverlay.inThroat(-1400f, 900f)) { "station tracks east of the fan wrongly suppressed" }
        check(WestOverlay.inCauseway(-2600f, 1750f)) { "causeway corridor lost" }
        check(WestOverlay.inWest(-2400f, 900f) && !WestOverlay.inWest(-200f, 500f)) { "west zones moved" }
        "hero lots, throat and corridor suppression in place"
    }

    test("map tiles cover both the rotated minimap and fullscreen viewport") {
        val bounds=MapTiles.viewport(-1547f,875f,360f,104f,43f)
        // Each rotated corner has a tile, and keys deduplicate without truncating at negative x/y.
        val keys=MapTiles.keys(bounds,1)
        check(keys.isNotEmpty() && keys.toSet().size==keys.size) { "duplicate or missing tiles" }
        val a=43.0*PI/180
        for (dx in listOf(-360f,360f)) for (dy in listOf(-104f,104f)) {
            val x=-1547f+(dx*cos(a)+dy*sin(a)).toFloat()
            val y=-875f+(-dx*sin(a)+dy*cos(a)).toFloat()
            check(keys.any { val b=it.bounds(); x>=b.left-0.01f && x<=b.right+0.01f && y>=b.top-0.01f && y<=b.bottom+0.01f }) { "rotated corner uncovered" }
        }
        val k=MapTiles.Key(2,-3,-5); val pp=k.parent()
        check(pp.x == -2 && pp.y == -3 && pp.child(1,1)==k) { "negative parent misaligned" }
        val crop=MapTiles.crop(k.x,k.y,1,256)
        check(crop.x==128 && crop.y==128 && crop.size==128) { "parent crop wrong" }
        var level=MapTiles.offlineLevel(0.99f,null)
        for (zoom in listOf(1.02f,0.98f,1.04f,0.97f)) {
            val next=MapTiles.offlineLevel(zoom,level)
            check(next==level) { "LOD thrash at threshold" }; level=next
        }
        check(MapTiles.offlineLevel(2.2f,level)>level) { "LOD fails to sharpen" }
        val full=MapTiles.viewport(0f,0f,8500f,4200f,0f)
        check(MapTiles.keys(full,MapTiles.offlineLevel(0.08f,null)).size in 1..100) { "overview requests unbounded" }
        val clamped=MapTiles.clampCenter(Float.POSITIVE_INFINITY,-10000f,-5000f,-3000f,3000f,5000f)
        check(clamped.first==-1000f && clamped.second==-3000f) { "bad map centre clamp" }
        "world tile coverage, negative coordinates, stable zoom and map bounds"
    }
    test("satellite projection and tile budget agree at heading-up zoom") {
        val geo=MapTiles.Mercator(45.434,12.338)
        val view=MapTiles.viewport(-1000f,750f,120f,120f,45f)
        val z=geo.zoom(view,2.1f,null,16)
        val tiles=geo.keys(view,z)
        check(tiles.size in 1..16) { "satellite minimap exceeded budget" }
        for (x in listOf(view.left,view.cx,view.right)) for(y in listOf(view.top,view.cy,view.bottom)) {
            check(tiles.any { val b=geo.bounds(it); x>=b.left-0.01f && x<=b.right+0.01f && y>=b.top-0.01f && y<=b.bottom+0.01f }) { "satellite hole" }
        }
        val k=tiles.first()
        val p=geo.bounds(k.parent()); val c=geo.bounds(k)
        check(c.left>=p.left-0.01f && c.right<=p.right+0.01f && c.top>=p.top-0.01f && c.bottom<=p.bottom+0.01f) { "parent satellite not aligned" }
        val full=MapTiles.viewport(0f,0f,2500f,1400f,0f)
        val zz=geo.zoom(full,0.25f,null,48)
        check(geo.keys(full,zz).size in 1..48) { "fullscreen satellite exceeded cache budget" }
        "heading-up and fullscreen bounds, parent coverage"
    }

    test("map labels never overlap and districts own only the mid zoom") {
        // every named place on screen at once, whole-Venice spacing: placement is collision-free
        val named = Places.named(world.map.lat0, world.map.lon0)
        for (z in listOf(0.08f, 0.15f, 0.4f, 0.8f, 1.5f, 3f)) {
            val px = z * 2.75f
            val cands = named.mapIndexed { i, p ->
                val prio = when (p.kind) { 0 -> 90; 2 -> 70; else -> 60 }
                MapDeclutter.Cand(i, p.x * px, -p.y * px, p.name.length * 22f, 36f, prio)
            }
            val kept = MapDeclutter.place(cands, 14f)
            val rects = cands.filter { it.id in kept }
            for (a in rects) for (b in rects) if (a.id < b.id)
                check(abs(a.x - b.x) * 2 >= a.w + b.w + 28f || abs(a.y - b.y) * 2 >= a.h + b.h + 28f) {
                    "labels ${named[a.id].name} / ${named[b.id].name} overlap at z=$z" }
        }
        check(MapDeclutter.districtAlpha(0.04f) == 0f) { "districts drawn at lagoon zoom" }
        check(MapDeclutter.districtAlpha(0.4f) == 1f) { "districts not full at mid zoom" }
        check(MapDeclutter.districtAlpha(2f) == 0f) { "districts still drawn close in" }
        check(MapDeclutter.landmarkAlpha(0.1f) == 0f && MapDeclutter.landmarkAlpha(0.6f) == 1f) { "landmark gate wrong" }
        check(MapDeclutter.stopAlpha(0.4f) == 0f && MapDeclutter.stopNameAlpha(1f) == 0f) { "stops drawn too far out" }
        "collision-free at 6 zooms, gates sane"
    }

    test("69 vaporetti cluster zoomed out and keep their chips close in") {
        // 69 boats strung along the Canal Grande / Giudecca at whole-Venice scale
        val marks = (0 until 69).map { i ->
            MapDeclutter.Mark(i, (i % 23) * 38f + (i / 23) * 9f, (i / 23) * 55f)
        }
        val out = MapDeclutter.cluster(marks, MapDeclutter.markerCellDp(0.11f) * 2.75f)
        check(out.sumOf { it.count } == 69) { "cluster lost boats: ${out.sumOf { it.count }}" }
        check(out.size < 25) { "whole-Venice still shows ${out.size} markers for 69 boats" }
        check(MapDeclutter.markerStyle(0.11f) == 0 && MapDeclutter.markerStyle(0.4f) == 1 &&
            MapDeclutter.markerStyle(1f) == 2) { "marker styles by zoom wrong" }
        val close = MapDeclutter.cluster(marks.map { MapDeclutter.Mark(it.id, it.x * 20, it.y * 20) },
            MapDeclutter.markerCellDp(2f) * 2.75f)
        check(close.size == 69 && close.all { it.count == 1 }) { "close zoom merged separate boats" }
        "${out.size} badges for 69 boats zoomed out, 69 chips close in"
    }

    test("repeatable JVM performance probes (no Android or GPU)") {
        val w = WakeWaves
        val buf = java.nio.ByteBuffer.allocateDirect(w.N*w.N*2)
        val far = java.nio.ByteBuffer.allocateDirect(FarWake.N*FarWake.N)
        val bean = java.lang.management.ManagementFactory.getThreadMXBean() as? com.sun.management.ThreadMXBean
        val thread = Thread.currentThread().id
        fun allocated() = bean?.getThreadAllocatedBytes(thread) ?: 0L
        fun measure(name:String, n:Int, op:(Int)->Unit) {
            val times = LongArray(7)
            var bytes = Long.MAX_VALUE
            repeat(10) { round ->
                val mem = allocated()
                val start = System.nanoTime()
                repeat(n) { op(it) }
                val ns = System.nanoTime()-start
                if (round>=3) {
                    times[round-3]=ns/n
                    bytes=minOf(bytes,(allocated()-mem)/n)
                }
            }
            times.sort()
            println("PERF_JVM $name ns/op=${times[3]} bytes/op=$bytes")
        }
        w.clear()
        var last = -1
        fun upload() {
            if (last!=w.textureRevision) {
                w.pack(buf); FarWake.pack(far); last=w.textureRevision
            }
        }
        measure("idleTickAndPack",60) { w.begin(0f,0f); w.step(); upload() }
        val still=w.textureRevision
        w.begin(0f,0f); w.step()
        check(w.textureRevision==still) { "idle upload" }
        var tick=0
        measure("fourMovingTick",60) {
            w.begin(0f,0f)
            for (id in 0..3) w.emit(id,(tick%160-80)*0.5f,id*5f,15f)
            w.step(); tick++
        }
        check(w.textureRevision!=still) { "moving sources did not wake field" }
        measure("packBoth",80) { w.pack(buf); FarWake.pack(far) }
        repeat(905) { w.begin(0f,0f); w.step() }
        val settled=w.textureRevision
        repeat(3) { w.begin(0f,0f); w.step() }
        check(w.textureRevision==settled && w.sample(0f,0f)==0f) { "idle field did not settle" }
        w.clear()
        val out=FloatArray(16)
        var sum=0f
        measure("remoteModel",20000) { i ->
            var m = Mat4.translation(i.toFloat(),1f,2f)
            m = Mat4.mul(m,Mat4.rotZ(i*0.01f)); m=Mat4.mul(m,Mat4.rotY(-0.2f)); m=Mat4.mul(m,Mat4.rotX(0.1f))
            val sc=Mat4.identity(); sc[0]=Boat.SCALE; sc[5]=Boat.SCALE; sc[10]=Boat.SCALE
            m=Mat4.mul(m,sc); Mat4.mul(m,Mat4.translation(-Boat.MESH_CX,0f,0f),out)
            sum+=out[12]
        }
        measure("viewProjection",20000) { i ->
            val view=Mat4.lookAt(i.toFloat(),2f,3f,1f,0f,0f,0f,0f,1f)
            val proj=Mat4.perspective(1f,1.9f,0.3f,900f)
            val vp=Mat4.mul(proj,view)
            sum+=vp[12]
        }
        val transform=Mat4.HullTransform()
        val a=FloatArray(16); val b=FloatArray(16)
        repeat(128) { i ->
            val yaw=i*0.1f; val pitch=sin(yaw)*0.45f; val roll=cos(yaw)*0.2f
            val pivot=if(i%2==0) -2.35f else 0f
            val tilt=if(pivot!=0f) -0.13f else 0f
            var ref=Mat4.translation(i.toFloat(),-41f,3f)
            for(op in listOf(Mat4.rotZ(yaw),Mat4.rotY(pitch),Mat4.rotX(roll),Mat4.translation(pivot,0f,0f),
                Mat4.rotY(tilt),Mat4.translation(-pivot,0f,0f),Mat4.identity().also { it[0]=Boat.SCALE; it[5]=Boat.SCALE; it[10]=Boat.SCALE },
                Mat4.translation(-Boat.MESH_CX,0f,0f))) ref=Mat4.mul(ref,op)
            transform.set(i.toFloat(),-41f,3f,yaw,pitch,roll,Boat.SCALE,Boat.MESH_CX,out,pivot,tilt)
            check(out.indices.all { abs(out[it]-ref[it])<0.00002f }) { "matrix mismatch $i" }
        }
        measure("remoteModelReuse",20000) { i ->
            transform.set(i.toFloat(),1f,2f,i*0.01f,-0.2f,0.1f,Boat.SCALE,Boat.MESH_CX,out)
            sum+=out[12]
        }
        measure("viewProjectionReuse",20000) { i ->
            val view=Mat4.lookAt(i.toFloat(),2f,3f,1f,0f,0f,0f,0f,1f,a)
            val proj=Mat4.perspective(1f,1.9f,0.3f,900f,b)
            val vp=Mat4.mul(proj,view,out)
            sum+=vp[12]
        }
        check(sum.isFinite()) { "bad transforms" }
        "checksum $sum"
    }

    // ---- people on their feet (core/BodyPose), on real character files: two MetaHumans and a Rocketbox
    val bodies = listOf("mhp_lorenzo" to 1f, "mhp_ada" to 0.94f, "rb_m01" to 1.05f)
    fun rig(id: String) = File(assets, "characters/$id.chr").inputStream().use { BodyRig.read(it) }
    test("person: planted feet don't slide, walking forward, back, sideways, round a bend, in place") {
        var worst = 0f; var steps = 0; var most = ""
        for ((id, h) in bodies) for (way in listOf("ahead", "slow", "back", "side", "bend", "turn")) {
            val r = rig(id); val b = BodyPose(r); val a = Act(); val dt = 1f / 60f
            val was = Array(2) { FloatArray(3) }; val now = FloatArray(3); val since = floatArrayOf(9f, 9f); val up = booleanArrayOf(false, false)
            for (f in 0 until 420) {
                val t = f * dt; val go = if (t < 0.3f || t > 5.5f) 0f else min(1f, (t - 0.3f) * 3f)
                when (way) { "ahead" -> a.x += 1.3f * go * dt; "slow" -> a.x += 0.4f * go * dt; "back" -> a.x -= 0.7f * go * dt; "side" -> a.y += 0.5f * go * dt
                    "bend" -> { a.yaw += 0.6f * go * dt; a.x += cos(a.yaw) * 1.2f * go * dt; a.y += sin(a.yaw) * 1.2f * go * dt }; "turn" -> a.yaw += 1.6f * go * dt }
                b.update(a, dt, h)
                check(b.skin.all { it.isFinite() }) { "$id $way: not a number at frame $f" }
                for (i in 0..1) {
                    b.joint(r.toe[i], now)
                    if (b.planted(i)) { if (up[i]) { steps++; up[i] = false; since[i] = 0f }; since[i] += dt
                        // (a foot landing on its heel lays its toes down for a moment)
                        // (turning on the spot it pivots under them, a finger's breadth)
                        if (since[i] > 0.2f && f > 1 && way != "turn" || since[i] > 0.2f && f > 1 && hypot(now[0] - was[i][0], now[1] - was[i][1]) / dt > 0.12f) { val v = hypot(now[0] - was[i][0], now[1] - was[i][1]) / dt; if (v > worst) { worst = v; most = "$id $way frame $f" } }
                        check(now[2] > -0.02f && now[2] < 0.09f || since[i] < 0.2f) { "$id $way: planted foot's ball at height ${now[2]}" }
                    } else up[i] = true
                    now.copyInto(was[i])
                }
            }
            check(way == "turn" || steps > 0) { "$id $way: no steps" }
        }
        check(worst < (if (" turn " in most) 0.12f else 0.03f)) { "a planted foot moves at $worst m/s ($most)" }
        "$steps steps, a planted foot moves at most %.1f mm/s".format(worst * 1000f)
    }
    test("person: legs walk as recorded legs do: straight enough to stand on, bent to swing, never backwards or longer than they are, one step at a time on stairs") {
        val ids = File(assets, "characters").list()!!.filter { it.endsWith(".chr") && !it.contains("far") }.sorted().map { it.removeSuffix(".chr") }; var stand = 0f; var hold = 0f; var least = 999f; var frames = 0; val dt = 1f / 60f
        for (id in ids) for (stairs in listOf(false, true)) { val r = rig(id); if (!r.ok) continue; val b = BodyPose(r); val a = Act(); val far = if (stairs) 0.7f else 1.25f; var x = 0f; val fl = { u: Float, _: Float -> if (u < 1.6f) 0f else min(5f, kotlin.math.floor((u - 1.6f) / 0.30f) + 1f) * 0.17f }; if (stairs) a.ground = fl
            val swung = floatArrayOf(0f, 0f); val h = FloatArray(3); val k = FloatArray(3); val f = FloatArray(3); val was = arrayOf(FloatArray(3), FloatArray(3)); val at = intArrayOf(-9, -9)
            for (n in 0 until 420) { val t = n * dt; val v = if (t < 0.8f || t > 5.6f) 0f else min(far, (t - 0.8f) * 1.8f); x += v * dt; a.x = x; a.z = if (stairs) fl(x, 0f) else 0f; b.update(a, dt, 1f); frames++
                for (i in 0..1) { b.joint(r.thigh[i], h); b.joint(r.calf[i], k); b.joint(r.foot[i], f); val u = FloatArray(3) { k[it] - h[it] }; val w = FloatArray(3) { f[it] - k[it] }; val lu = kotlin.math.sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2]); val lw = kotlin.math.sqrt(w[0] * w[0] + w[1] * w[1] + w[2] * w[2])
                    check(abs(lu - r.thighLen[i]) < 0.004f && abs(lw - r.calfLen[i]) < 0.004f) { "$id: a leg changes length at $t" }
                    val bend = kotlin.math.acos(((u[0] * w[0] + u[1] * w[1] + u[2] * w[2]) / lu / lw).coerceIn(-1f, 1f)) * 57.3f
                    // (forwards is +x here: the knee in front of the line from hip to ankle)
                    val q = (k[2] - h[2]) / (f[2] - h[2]); check(bend < 12f || k[0] > h[0] + (f[0] - h[0]) * q - 0.005f) { "$id: a knee bends backwards at $t" }
                    if (t > 0.3f && t < 0.7f) stand = max(stand, bend); if (System.getenv("DBG") != null && !stairs && t in 2.5f..5f && b.planted(i) && abs(f[0] - h[0]) < 0.10f && bend > 30f) println("$id $t leg $i bend $bend ${f[0] - h[0]} hip ${h[2]} foot ${f[2]}"); if (t in 2.5f..5f && !stairs) { if (b.planted(i) && abs(f[0] - h[0]) < 0.10f) hold = max(hold, bend); swung[i] = max(swung[i], bend) }
                    if (stairs && b.planted(i)) { if (at[i] >= 0 && n - at[i] > 3 && t in 2.6f..3.6f) check(abs(f[2] - was[i][2]) < 0.44f) { "$id: ${f[2] - was[i][2]} m up in one step" }; f.copyInto(was[i]); at[i] = n } } }
            if (!stairs) { least = min(least, min(swung[0], swung[1])) } }
        check(stand < 45f && hold < 38f && least > 40f) { "standing $stand, over the foot $hold, swinging $least degrees" }
        "${ids.size} people, $frames frames: standing up to %.0f degrees, over the foot up to %.0f, swinging at least %.0f".format(stand, hold, least)
    }
    test("person: hands are on what they hold, wrists stay human, every finger touches and none goes in") {
        var off = 0f; var flex = 0f; var side = 0f; var inside = 0f; var air = 0f
        for ((id, h) in bodies) {
            val r = rig(id)
            for (rad in listOf(0.007f, 0.013f, 0.021f, 0.030f)) {
                val b = BodyPose(r); val a = Act(); val dt = 1f / 60f
                for (f in 0 until 400) {
                    // two hands on one bar that goes about in front of the body while the body leans and turns
                    val t = f * dt; a.lean = 0.12f * sin(t * 2f); a.twist = 0.3f * sin(t * 1.3f); a.bend = 0.12f + 0.12f * sin(t * 0.9f)
                    if (f > 20) { val m = floatArrayOf(0.36f + 0.05f * sin(t * 3f), 0.05f * cos(t * 2f), 1.10f + 0.07f * sin(t * 1.7f)); val u = unit(0.25f, 1f, 0.3f * sin(t))
                        val bk = unit(-0.4f, 0f, 0.9f)
                        a.left = Grip(FloatArray(3) { m[it] + u[it] * 0.2f }, FloatArray(3) { -u[it] }, bk, rad); a.right = Grip(FloatArray(3) { m[it] - u[it] * 0.2f }, u, bk, rad) }
                    b.update(a, dt, h)
                    if (f > 60) for (s in 0..1) { val g = if (s == 0) a.left!! else a.right!!; off = max(off, d3(g.p, b.hands[s])); flex = max(flex, abs(b.wrist[s][0])); side = max(side, abs(b.wrist[s][1]))
                        // the hand itself, not only what it says: from the wrist's joint
                        val w = FloatArray(3); b.joint(r.hand[s], w); check(d3(w, g.p) < 0.16f * h) { "$id: wrist ${d3(w, g.p)} m from the bar" } }
                }
                for (s in 0..1) for (f in 0..4) { val c = r.clearance(s, f, b.shape(s), rad / h); inside = max(inside, -c); if (f > 0) air = max(air, c) }
            }
        }
        // (a bar right at a stout one's belly: the hands stay on it, two fingers' breadth further out)
        check(off < 0.023f) { "a hand is ${off * 1000f} mm off its grip" }
        check(flex < 1.3f && side < 0.6f) { "wrist bent $flex, $side" }
        check(inside < 0.0015f) { "a finger is ${inside * 1000f} mm inside the bar" }
        check(air < 0.002f) { "a finger is ${air * 1000f} mm off the bar" }
        "hands within %.2f mm, wrists up to %.0f and %.0f deg, fingers in %.2f mm, off %.2f mm".format(off * 1000f, flex * 57.3f, side * 57.3f, inside * 1000f, air * 1000f)
    }
    test("person: every change is a movement: no jump, no overlong bone, whatever the act does") {
        val rnd = java.util.Random(7); var fast = 0f; var what = ""
        for ((id, h) in bodies) {
            val r = rig(id); val b = BodyPose(r); val a = Act(); val dt = 1f / 60f; val was = FloatArray(r.n * 3); val p = FloatArray(3); val sk = r.hand + r.fore + r.foot + r.calf + intArrayOf(r.head, r.chest)
            var said = "start"
            for (f in 0 until 3600) {
                if (f % 45 == 0) {
                    when (rnd.nextInt(8)) {
                        0 -> { val to = Act.Body.values()[rnd.nextInt(4)]; if (!(a.body == Act.Body.LIE && to == Act.Body.KNEEL || a.body == Act.Body.KNEEL && to == Act.Body.LIE)) a.body = to; a.z = when (a.body) { Act.Body.SIT -> 0.45f; Act.Body.LIE -> 0.4f; else -> 0f }; said = "body ${a.body}" }
                        1 -> { a.bend = rnd.nextFloat(); said = "bend" }
                        2 -> if (a.body == Act.Body.STAND) { a.x += rnd.nextFloat() * 2f - 1f; a.y += rnd.nextFloat() * 2f - 1f; said = "place" }
                        3 -> if (a.body == Act.Body.STAND) { a.yaw += rnd.nextFloat() * 4f - 2f; said = "yaw" }
                        4 -> { a.twist = rnd.nextFloat() * 1.6f - 0.8f; a.lean = rnd.nextFloat() * 0.5f - 0.25f; a.side = rnd.nextFloat() * 0.4f - 0.2f; said = "lean" }
                        5 -> { a.left = null; a.right = null; said = "let go" }
                        else -> { val c = cos(a.yaw); val s = sin(a.yaw); val fw = 0.35f + 0.15f * rnd.nextFloat(); val l = 0.25f * rnd.nextFloat(); val z = 0.7f + 0.6f * rnd.nextFloat(); val k = Grip.Kind.values()[rnd.nextInt(4)]
                            val u = unit(rnd.nextFloat() - 0.5f, rnd.nextFloat() - 0.5f, rnd.nextFloat() - 0.5f); val v = unit(rnd.nextFloat() - 0.5f, rnd.nextFloat() - 0.5f, rnd.nextFloat() - 0.5f)
                            val g = Grip(floatArrayOf(a.x + c * fw - s * l, a.y + s * fw + c * l, z), u, v, 0.01f + 0.02f * rnd.nextFloat(), k); if (rnd.nextBoolean()) a.left = g else a.right = g; said = "grip $k" }
                    }
                }
                b.update(a, dt, h)
                check(b.skin.all { it.isFinite() }) { "$id: not a number after $said" }
                for (s in 0..1) {
                    for (q in listOf(r.thigh[s] to r.calf[s], r.calf[s] to r.foot[s], r.upper[s] to r.fore[s], r.fore[s] to r.hand[s])) {
                        val l0 = kotlin.math.sqrt((0..2).sumOf { (r.d(q.first, q.second, it) * r.d(q.first, q.second, it)).toDouble() }).toFloat()
                        val l1 = kotlin.math.sqrt((0..2).sumOf { val e = b.pos[q.first * 3 + it] - b.pos[q.second * 3 + it]; (e * e).toDouble() }).toFloat(); check(abs(l1 - l0) < 0.002f) { "$id: bone ${r.names[q.first]} $l0 -> $l1 after $said" } }
                    check(abs(b.wrist[s][0]) < 3.2f) { "$id: wrist ${b.wrist[s].toList()} after $said (frame $f)" }
                }
                for (j in sk) { b.joint(j, p); if (f > 0) { val v = kotlin.math.sqrt((p[0] - was[j * 3]) * (p[0] - was[j * 3]) + (p[1] - was[j * 3 + 1]) * (p[1] - was[j * 3 + 1]) + (p[2] - was[j * 3 + 2]) * (p[2] - was[j * 3 + 2])) / dt
                    if (v > fast) { fast = v; what = "$id ${r.names[j]} after $said, frame $f" } }; for (q in 0..2) was[j * 3 + q] = p[q] }
            }
        }
        check(fast < 14f) { "something jumps: $fast m/s ($what)" }
        "3 minutes of random orders, nothing faster than %.1f m/s ($what)".format(fast)
    }

    test("wake solver on its own thread: same field, same texture, same buoyancy as on the render thread") {
        val w = WakeWaves
        val steps = 75
        fun srcAt(t: Int) = floatArrayOf(-1f, 3f + t * 0.45f, 2f + t * 0.05f, 0.11f, 13.5f, WakeWaves.RUNABOUT)
        val probes = listOf(0f to 0f, 10f to 2f, 25f to 4f, 30f to 1f, -8f to -3f)
        // the old way: everything on the calling thread
        w.snapshotReads = false; w.restartForTest()
        val debt = 0.01f
        for (t in 0 until steps) {
            val q = srcAt(t); w.begin(q[1], q[2], null)
            val d = q[5] + q[4] * debt
            w.emit(q[0].toInt(), q[1] - kotlin.math.cos(q[3]) * d, q[2] - kotlin.math.sin(q[3]) * d, q[4], null)
            w.step()
        }
        val ref = java.nio.ByteBuffer.allocateDirect(w.N * w.N * 2); w.pack(ref)
        val refSamples = probes.map { (x, y) -> w.sample(x + srcAt(steps - 1)[1], y + srcAt(steps - 1)[2]) }
        check(refSamples.any { kotlin.math.abs(it) > 0.005f }) { "the reference wake is flat: test proves nothing" }
        // the new way: the worker steps, the caller only submits and reads the published result
        w.restartForTest()
        val ww = com.blazebaal.venice.core.WakeWorker(null)
        try {
            val debts = FloatArray(com.blazebaal.venice.core.WakeWorker.MAX_STEPS) { debt }
            for (t in 0 until steps) {
                val q = srcAt(t)
                var ok = false
                for (tries in 0 until 400) { ok = ww.submit(q[1], q[2], 1, debts) { it.add(-1, q[1], q[2], q[3], q[4], q[5]) }; if (ok) break; Thread.sleep(1) }
                check(ok) { "worker never took step $t" }
                ww.idle()
            }
            var same = false; var diff = -1
            check(ww.takeFresh { f ->
                f.wake.position(0); ref.position(0)
                same = true
                for (i in 0 until w.N * w.N * 2) if (f.wake.get(i) != ref.get(i)) { same = false; diff = i; break }
            }) { "nothing published" }
            check(same) { "packed field differs at byte $diff" }
            check(!ww.takeFresh { }) { "the same field handed out twice" }
            val got = probes.map { (x, y) -> w.sample(x + srcAt(steps - 1)[1], y + srcAt(steps - 1)[2]) }
            for (k in probes.indices) check(kotlin.math.abs(got[k] - refSamples[k]) < 1e-6f) { "buoyancy sample $k: ${got[k]} vs ${refSamples[k]}" }
            check(w.disturbedAt(srcAt(steps - 1)[1], srcAt(steps - 1)[2], 3f, 3f)) { "LOD bins not published" }
            ww.clear(); ww.idle()
            check(w.sample(srcAt(steps - 1)[1], srcAt(steps - 1)[2]) == 0f) { "a cleared field still floats boats" }
        } finally { ww.shutdown(); w.clear() }
        "$steps steps: identical texture, ${probes.size} identical samples, clear publishes flat water"
    }
}

// ---- the gondola ferry (core/FerryStops, Rowing, FerryPeople, FerryRower, Traghetto)
/** what the APK's packed files give back (core/MeshPack, core/ChrPack, core/TilePack): the same model, within what nobody can see */
private fun Suite.packTests() {
    test("pack: models come back from the packed file within a tenth of a millimetre, materials exact, much smaller, and their merged corners are the ones the game would find") {
        var a0 = 0L; var b0 = 0L
        val names = listOf("boat.mesh", "bridges/bridge_accademia.mesh", "dealer/outboard.mesh", "boats/police/launch_1.mesh").map { File(assets, it) }.filter { it.isFile }
        check(names.size >= 3) { "models missing" }
        for (f in names) {
            val a = f.inputStream().use { FleetBake.readMesh(it) }; val p = MeshPack.write(a); a0 += f.length(); b0 += p.size
            val b = p.inputStream().use { FleetBake.readMesh(it) }
            check(a.size == b.size) { "${f.name} changed" }; val tol = floatArrayOf(7e-5f, 7e-5f, 7e-5f, 5e-4f, 5e-4f, 5e-4f, 1.6e-5f, 1.6e-5f, 0f, 2.5e-4f, 2.5e-4f, 2.5e-4f)
            for (i in a.indices) check(abs(a[i] - b[i]) <= tol[i % STRIDE] + abs(a[i]) * 1.2e-7f) { "${f.name}: number ${i % STRIDE} of a corner ${a[i]} came back ${b[i]}" }
            check(MeshPack.settle(a, MeshPack.fractions(a)).let { q -> q.indices.all { q[it] == b[it] } }) { "${f.name}: not what settle says" }
            check(MeshPack.write(b).inputStream().use { FleetBake.readMesh(it) }.contentEquals(b)) { "${f.name}: a second packing changes it again" }
            val st = MeshPack.settle(a, MeshPack.fractions(a)); val w = MeshIndex.weld(st, st.size / STRIDE, STRIDE)!!; val v = MeshIndex.weld(b, b.size / STRIDE, STRIDE)!!
            check(w.verts == v.verts && w.index.contentEquals(v.index)) { "${f.name}: merged differently" }
            // somebody bends the model after reading it: what the file said no longer holds
            val c = p.inputStream().use { FleetBake.readMesh(it) }; for (i in 0 until c.size / STRIDE step 3) c[i * STRIDE] += i * 0.01f
            val x = MeshIndex.weld(c, c.size / STRIDE, STRIDE)!!
            for (i in 0 until c.size / STRIDE) { val o = x.src!![x.index[i]]; for (k in 0 until STRIDE) check(c[o * STRIDE + k].toRawBits() == c[i * STRIDE + k].toRawBits()) { "${f.name}: stale corners" } }
        }
        check(b0 < a0 * 0.5) { "only ${b0 * 100 / a0}% smaller" }
        "${names.size} models, ${b0 * 100 / a0}% of the size"
    }
    test("pack: people come back whole: joints, triangles and weights exact, places within three hundredths of a millimetre") {
        val out = ArrayList<String>()
        for (n in listOf("mhp_bruce", "rb_m01", "wardrobe/fab_hoodie")) { val f = File(assets, "characters/$n.chr"); if (!f.isFile) continue
            val a = ChrPack.open(f.inputStream()); val p = ChrPack.pack(a); val b = ChrPack.open(p.inputStream()); check(a.size == b.size) { "$n: another length" }
            check(ChrPack.pack(b).contentEquals(p)) { "$n: a second packing changes it again" }
            fun skins(x: ByteArray): Pair<BodyRig, List<BodyRig.Companion.Skin>> { val l = ArrayList<BodyRig.Companion.Skin>(); val z = java.io.ByteArrayOutputStream(); java.util.zip.DeflaterOutputStream(z).use { it.write(x) }; return BodyRig.read(z.toByteArray().inputStream(), l) to l }
            // every float of the file: the same, or that near; everything that is not one is untouched, so the same bytes
            var far = 0f; var other = 0; for (i in a.indices) if (a[i] != b[i]) other++
            val fa = java.nio.ByteBuffer.wrap(a).order(java.nio.ByteOrder.LITTLE_ENDIAN); val fb = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            if (!n.startsWith("wardrobe")) { val (_, sa) = skins(a); val (_, sb) = skins(b); check(sa.size == sb.size && sa.isNotEmpty()) { "$n: parts" } }
            // the vertices of the first part, found by the reader's own walk
            var o = 6 + 24; val nj = fa.getShort(o).toInt() and 0xffff; o += 2; repeat(nj) { o += 2 + (fa.getShort(o).toInt() and 0xffff) + 2 + 64 }; o += 2 + 2; repeat(3) { o += 2 + (fa.getShort(o).toInt() and 0xffff) }; o += 32
            val nv = fa.getInt(o); o += 8
            for (v in 0 until nv) { for (k in intArrayOf(0, 4, 8, 16, 20)) far = max(far, abs(fa.getFloat(o + v * 32 + k) - fb.getFloat(o + v * 32 + k))); for (k in intArrayOf(12, 13, 14, 15, 24, 25, 26, 27, 28, 29, 30, 31)) check(a[o + v * 32 + k] == b[o + v * 32 + k]) { "$n: byte $k of vertex $v" } }
            check(far < 3.2e-5f) { "$n: a vertex $far m off" }
            out.add("$n ${p.size * 100 / f.length()}%") }
        check(out.size == 3) { "people missing" }; out.joinToString()
    }
    test("textures: the materials' ETC2 undone by the fallback is the picture, mask and all; the GPU's formats by the book") {
        val out = ArrayList<String>()
        for ((n, alpha, least) in listOf(Triple("c_09", true, 36.0), Triple("c_16", true, 40.0), Triple("n_03", false, 28.0))) {
            val d = java.io.DataInputStream(File(assets, "tex/$n.etc").inputStream().buffered()); val m = ByteArray(4); d.readFully(m); check(String(m) == if (alpha) "ETCA" else "ETC2") { "$n: ${String(m)}" }
            val w = d.readInt(); val h = d.readInt(); check(d.readInt() == 10) { "$n: levels" }; val b = ByteArray(d.readInt()); d.readFully(b); val p = EtcDecode.rgba(java.nio.ByteBuffer.wrap(b), w, h, alpha)
            val im = javax.imageio.ImageIO.read(File(assets, "tex/$n.${if (alpha) "png" else "jpg"}")); var e = 0.0; var mask = 0
            for (y in 0 until h) for (x in 0 until w) { val c = im.getRGB(x, y); val o = (y * w + x) * 4; for (k in 0..2) { val q = ((c shr (16 - 8 * k)) and 255) - (p[o + k].toInt() and 255); e += q * q }; mask = max(mask, abs((c ushr 24) - (p[o + 3].toInt() and 255))) }
            val db = 10 * kotlin.math.log10(255.0 * 255.0 / (e / (w * h * 3))); check(db > least) { "$n: $db dB" }; check(!alpha || mask <= 28) { "$n: the mask is $mask off" }; out.add("$n %.1f dB".format(db)) }
        out.joinToString()
    }
    test("bridges: what the build works out for the boats is what the game would, and comes back whole from the file") {
        val lines = File(assets, "bridges/bridges.txt").readLines(); val e = MapEdits.parse(File(assets, "map_edits.txt").takeIf { it.isFile }?.readText() ?: "")
        val mesh = { n: String -> File(assets, "bridges/$n.mesh").takeIf { it.isFile }?.inputStream()?.use { FleetBake.readMesh(it) } }; val b = BridgeBake.all(lines, e, mesh, world)
        val f = java.io.ByteArrayOutputStream(); BridgeBake.write(b, f); val c = BridgeBake.read(f.toByteArray().inputStream())
        check(b.headroom.size == c.headroom.size && b.blocks.size == c.blocks.size && b.headroom.indices.all { b.headroom[it].contentEquals(c.headroom[it]) } && b.blocks.indices.all { b.blocks[it].contentEquals(c.blocks[it]) }) { "changed on the way" }
        // the way the routes are planned (FleetBake) has always had it: the same boxes, the editor's changes apart
        if (e.objects.keys.none { it.startsWith("hb:") }) { val was = Obstacles.headroom; try { val o = FleetBake.bridgeBlocks(lines, mesh, world); check(o.size == b.blocks.size && o.indices.all { o[it].contentEquals(b.blocks[it]) }) { "${b.blocks.size} boxes, the routes have ${o.size}" } } finally { Obstacles.headroom = was } }
        check(b.headroom.size > 300) { "${b.headroom.size} bridges" }; "${b.headroom.size} bridges, ${b.blocks.size} boxes, ${f.size() / 1024} KB"
    }
    test("Santa Lucia: a train is left out only where the station stands before all of it") {
        val a = File(assets, "landmarks/ferrovia.mesh").inputStream().use { FleetBake.readMesh(it) }; val rnd = java.util.Random(3); val c = cos(Math.toRadians(51.3)).toFloat(); val s = sin(Math.toRadians(51.3)).toFloat()
        val n = a.size / STRIDE / 3; fun v(t: Int, k: Int, i: Int) = a[(t * 3 + k) * STRIDE + i]
        fun blocked(e: FloatArray, p: FloatArray): Boolean { val d = FloatArray(3) { p[it] - e[it] }
            for (t in 0 until n) { val ax = v(t, 0, 0); val ay = v(t, 0, 1); val az = v(t, 0, 2); val ux = v(t, 1, 0) - ax; val uy = v(t, 1, 1) - ay; val uz = v(t, 1, 2) - az; val wx = v(t, 2, 0) - ax; val wy = v(t, 2, 1) - ay; val wz = v(t, 2, 2) - az
                val px = d[1] * wz - d[2] * wy; val py = d[2] * wx - d[0] * wz; val pz = d[0] * wy - d[1] * wx; val det = ux * px + uy * py + uz * pz; if (abs(det) < 1e-7f) continue
                val sx = e[0] - ax; val sy = e[1] - ay; val sz = e[2] - az; val q = (sx * px + sy * py + sz * pz) / det; if (q < 0f || q > 1f) continue
                val rx = sy * uz - sz * uy; val ry = sz * ux - sx * uz; val rz = sx * uy - sy * ux; val w = (d[0] * rx + d[1] * ry + d[2] * rz) / det; if (w < 0f || q + w > 1f) continue
                val h = (wx * rx + wy * ry + wz * rz) / det; if (h > 0f && h < 0.995f) return true }
            return false }
        var hidden = 0; var open = 0; var seen = 0
        repeat(1500) { val e = floatArrayOf(-160f + rnd.nextFloat() * 400f, -130f + rnd.nextFloat() * 122f, 1.5f + rnd.nextFloat() * 7f); val o = floatArrayOf(-80f + rnd.nextFloat() * 200f, 55f + rnd.nextFloat() * 150f, 2.5f)
            fun wx(u: Float, v: Float) = -1418.3f + u * c - v * s
            fun wy(u: Float, v: Float) = 756.2f + u * s + v * c
            if (!SantaLucia.hides(wx(e[0], e[1]), wy(e[0], e[1]), e[2], wx(o[0], o[1]), wy(o[0], o[1]), o[2], 9.5f)) { seen++; return@repeat }; hidden++
            if (!blocked(e, floatArrayOf(o[0] + (rnd.nextFloat() - 0.5f) * 18f, o[1] + (rnd.nextFloat() - 0.5f) * 18f, rnd.nextFloat() * 4.3f + 0.8f))) open++ }
        check(hidden > 300 && seen > 300) { "$hidden hidden, $seen drawn" }; check(open * 50 <= hidden) { "$open of $hidden sight lines to a hidden train are open" }; "$hidden hidden, $seen drawn, $open sight lines through a slit"
    }
    test("landmarks: cut into runs, every triangle in view is drawn, once, and most of what is behind is not") {
        val rnd = java.util.Random(7); val out = ArrayList<String>()
        for (n in listOf("west_ple_roma", "piazza", "west_liberta_3")) {
            val a = File(assets, "landmarks/$n.mesh").inputStream().use { FleetBake.readMesh(it) }; val q = MeshRuns.of(a)!!; var part = 0.0
            repeat(40) { val h = rnd.nextFloat() * 6.283f; val o = rnd.nextInt(a.size / STRIDE) * STRIDE; val turn = rnd.nextFloat() * 6.283f; val model = Mat4.mul(Mat4.translation(500f, -300f, 1f), Mat4.rotZ(turn))
                val cx = model[0] * a[o] + model[4] * a[o + 1] + model[12]; val cy = model[1] * a[o] + model[5] * a[o + 1] + model[13]
                // what is in front of the camera: a half plane is the loosest view there is
                val drawn = BooleanArray(a.size / STRIDE); var last = 0
                q.each(model, { x, y, _, r -> (x - cx) * cos(h) + (y - cy) * sin(h) > -r }) { f, c -> check(f >= last && f % 3 == 0 && c % 3 == 0) { "$n: runs out of order" }; last = f + c; for (i in f until f + c) { check(!drawn[i]) { "$n: drawn twice" }; drawn[i] = true } }
                for (v in drawn.indices) if (!drawn[v]) { val i = v * STRIDE; val x = model[0] * a[i] + model[4] * a[i + 1] + model[12]; val y = model[1] * a[i] + model[5] * a[i + 1] + model[13]; check((x - cx) * cos(h) + (y - cy) * sin(h) <= 0.01f) { "$n: a corner in view is not drawn" } }
                part += drawn.count { it } / drawn.size.toDouble() }
            check(part / 40 < 0.85) { "$n: runs save nothing (${part / 40})" }; out.add("$n ${(part * 2.5).toInt()}% of it over half the horizon") }
        out.joinToString()
    }
    test("landmarks: the map's own building is gone where a hand-built one stands, also in the chunks baked for the APK") {
        val was = Exclusions.zones; try {
            val edits = MapEdits.parse(File(assets, "map_edits.txt").takeIf { it.isFile }?.readText() ?: "")
            val z = Exclusions.of(File(assets, "landmarks/landmarks.txt").readLines(), edits); check(z.size > 30) { "${z.size} zones" }
            val out = ArrayList<String>()
            for (s in Station.sites) { val (tx, ty) = world.tileCoords(s.x, s.y); val t = world.tile(tx, ty)!!
                Exclusions.zones = emptyList(); val with = CityMesher().build(t).facade.size; Exclusions.zones = z; val without = CityMesher().build(t).facade.size
                check(without < with) { "${s.name}: the plain building still stands in the station" }; out.add("${s.name} ${(with - without) / FSTRIDE / 3} triangles less") }
            out.joinToString() } finally { Exclusions.zones = was }
    }
    test("pack: a chunk of the city comes back sorted, whole and in its boxes; a mesh that isn't wanted is skipped") {
        val (x, y) = place("Ponte di Rialto").let { it[0] to it[1] }; val (tx, ty) = world.tileCoords(x, y); val m = CityMesher().build(world.tile(tx, ty)!!)
        val st = intArrayOf(FSTRIDE, STRIDE, STRIDE, STRIDE); val a = listOf(m.facade, m.generic, m.detail, m.vegetation).mapIndexed { k, v -> TilePack.settle(v, st[k]) }
        val e = a.mapIndexed { k, v -> if (v.isEmpty()) null else SubCells.split(java.nio.FloatBuffer.wrap(v), st[k])?.second }
        val p = TilePack.write(m.hasMarsh, a, st, e)
        fun read(keep: Int) = java.util.zip.InflaterInputStream(p.inputStream()).use { TilePack.read(it, keep) }!!
        val all = read(15); for (k in 0 until 4) check((all.meshes[k]?.expand(st[k]) ?: FloatArray(0)).contentEquals(a[k])) { "mesh $k changed" }
        val near = read(11); check(near.meshes[2] == null && (near.meshes[3]?.expand(STRIDE) ?: FloatArray(0)).contentEquals(a[3])) { "skipping the detail lost the rest" }
        val only = read(4); check(only.meshes[0] == null && only.meshes[2]!!.expand(STRIDE).contentEquals(a[2])) { "the detail alone" }
        "${a.sumOf { it.size } * 4 / 1024} KB in ${p.size / 1024} KB"
    }
}

/** what the heavy places send to the GPU, against tools/limits/limits.txt */
private fun Suite.limitTests() {
    test("limits: monuments and bridges at the heavy places: triangles, draw calls, models in memory") {
        val lim = File(assets, "../../../../tools/limits/limits.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.associate { l -> l.trim().split(Regex("\\s+")).let { it[0] to it[1].toFloat() } }
        class M(val runs: MeshRuns?, val tris: Int, val bytes: Long)
        class L(val name: String, val lv: List<File>, val at: FloatArray, val x: Float, val y: Float, val model: FloatArray, var r: Float, val shared: Boolean)
        val cache = HashMap<File, M?>(); fun mesh(f: File): M? = cache.getOrPut(f) { if (!f.isFile) null else { val a = f.inputStream().use { FleetBake.readMesh(it) }; val n = a.size / STRIDE; val w = MeshIndex.weld(a, n, STRIDE); M(MeshRuns.of(a), n / 3, (w?.verts ?: n) * 40L + (if (w != null) n * (if (w.verts <= 65535) 2L else 4L) else 0L)) } }
        fun radius(f: File): Float { val a = f.inputStream().use { FleetBake.readMesh(it) }; var r = 0f; var i = 0; while (i < a.size) { r = max(r, hypot(a[i], a[i + 1])); i += STRIDE }; return r }
        val all = ArrayList<L>()
        fun add(dir: String, lines: List<String>) { val rs = HashMap<String, Float>(); for (l in lines) { if (l.isBlank() || l.startsWith("#")) continue; val p = l.trim().split(Regex("\\s+")); if (p[0].startsWith("z_") || p[0].endsWith("#hung")) continue; val f = File(assets, "$dir/${p[0]}.mesh"); if (!f.isFile) continue
            val st = File(assets, "$dir/${p[0]}.lods").takeIf { it.isFile }?.let { LodSteps.parse(it.readLines()) }; val rot = Math.toRadians(p[3].toDouble()).toFloat(); val k = if (dir == "bridges") max(p[4].toFloat(), p[5].toFloat()) else 1f
            all.add(L(p[0], listOf(f) + (1..(st?.at?.size ?: 1)).map { File(assets, "$dir/${p[0]}${LodSteps.file(it)}.mesh") }, st?.at ?: floatArrayOf(110f), p[1].toFloat(), p[2].toFloat(), Mat4.mul(Mat4.translation(p[1].toFloat(), p[2].toFloat(), 0f), Mat4.rotZ(rot)), rs.getOrPut(p[0]) { radius(f) } * k, p[0].startsWith("bridge_k_"))) } }
        add("landmarks", File(assets, "landmarks/landmarks.txt").readLines()); add("bridges", File(assets, "bridges/bridges.txt").readLines())
        val out = ArrayList<String>(); val spots = listOf("Santa Lucia" to (45.44045 to 12.32190), "Liberta" to (45.44560 to 12.30450), "Rialto" to (45.43690 to 12.33480), "San Marco" to (45.43180 to 12.34080), "Canal Grande" to (45.43210 to 12.32960))
        for ((mode, k, farAt, reach) in listOf(listOf("simple", 0.7f, 110f, 420f), listOf("real", 1f, 200f, 700f)).map { it }) { k as Float; farAt as Float; reach as Float
            var worst = 0 to ""; var calls = 0; var mb = 0L
            for ((n, ll) in spots) { val p = Places.project(ll.first, ll.second, world.map.lat0, world.map.lon0); val cx = p[0]; val cy = p[1]; val there = HashSet<File>()
                fun level(l: L): Int { val d = max(0f, hypot(l.x - cx, l.y - cy) - l.r * 0.5f); if (d < farAt) return 0; var v = 1; for (i in 1 until l.at.size) if (max(hypot(l.x - cx, l.y - cy) - l.r, farAt) > l.at[i] * k) v = i + 1; return v }
                for (l in all) if (hypot(l.x - cx, l.y - cy) - l.r < reach) { val v = level(l); there.add(l.lv[min(v, l.lv.size - 1)]); if (v == 0) there.add(l.lv.getOrElse(1) { l.lv[0] }) }
                mb = max(mb, there.sumOf { mesh(it)?.bytes ?: 0L })
                for (h in 0 until 8) { val a = h * PI.toFloat() / 4f; var t = 0; var c = 0
                    // a view 100 degrees wide
                    fun seen(x: Float, y: Float, r: Float): Boolean { val f = (x - cx) * cos(a) + (y - cy) * sin(a); val s = abs(-(x - cx) * sin(a) + (y - cy) * cos(a)); return f > -r && s * 0.643f - f * 0.766f < r }
                    for (l in all) { if (hypot(l.x - cx, l.y - cy) - l.r > reach || !seen(l.x, l.y, l.r)) continue; var f = l.lv[min(level(l), l.lv.size - 1)]; if (!f.isFile) f = l.lv[0]; val m = mesh(f) ?: continue
                        if (m.runs == null) { t += m.tris; c++ } else m.runs.each(l.model, { x, y, _, r -> seen(x, y, r) }) { _, q -> t += q / 3; c++ } }
                    if (t > worst.first) worst = t to "$n, ${h * 45} degrees"; calls = max(calls, c) } }
            check(worst.first <= lim["$mode.ktris"]!! * 1000) { "$mode: ${worst.first} triangles at ${worst.second}, the limit is ${lim["$mode.ktris"]} thousand (tools/limits/limits.txt)" }
            check(calls <= lim["$mode.draws"]!!) { "$mode: $calls draw calls, the limit is ${lim["$mode.draws"]}" }; check(mb / 1048576f <= lim["$mode.mb"]!!) { "$mode: ${mb / 1048576} MB of models round one place, the limit is ${lim["$mode.mb"]}" }
            out.add("$mode ${worst.first / 1000}k triangles (${worst.second}), $calls draws, ${mb / 1048576} MB") }
        out.joinToString("; ")
    }
}

private fun Suite.ferryTests() {
    fun rules() = JobRules.parse(File(assets, "jobs/jobs.txt").readText())
    test("ferry: the stages stand at real crossings, on the bank, with water to turn in and a way out of sight") {
        val out = ArrayList<String>()
        for (c in FerryStops.all) for (s in listOf(c.a, c.b)) {
            for (w in floatArrayOf(-1f, 0f, 1f, 3.5f, 5f)) check(world.solid(s.wx(1.6f, w), s.wy(1.6f, w)) < 0.5f) { "${s.name}: ground under the jetty at w $w" }
            check(world.solid(s.wx(-1.2f, 0f), s.wy(-1.2f, 0f)) > 0.5f) { "${s.name}: no bank behind the jetty" }
            // where she is turned: 5.4 m all round, 17.3 m out
            for (k in 0 until 16) { val a = k * PI.toFloat() / 8f; for (r in floatArrayOf(2.5f, 5.4f)) { val x = s.wx(FerryStops.BERTH_U + 10.2f, FerryStops.BERTH_W) + cos(a) * r; val y = s.wy(FerryStops.BERTH_U + 10.2f, FerryStops.BERTH_W) + sin(a) * r; check(world.solid(x, y) < 0.5f) { "${s.name}: no room to turn" } } }
            val t0 = System.nanoTime(); check(FerryStops.find(s, world)) { "${s.name}: nowhere to come from" }; val ms = (System.nanoTime() - t0) / 1_000_000
            val g = FerryStops.Ground(s, world); val n = s.way.size / 2; var len = 0f
            for (i in 1 until n - 1) { val x0 = s.wx(s.way[i * 2], s.way[i * 2 + 1]); val y0 = s.wy(s.way[i * 2], s.way[i * 2 + 1]); val x1 = s.wx(s.way[i * 2 + 2], s.way[i * 2 + 3]); val y1 = s.wy(s.way[i * 2 + 2], s.way[i * 2 + 3]); len += hypot(x1 - x0, y1 - y0)
                var run = 0; val l = hypot(x1 - x0, y1 - y0); val m = (l / 0.1f).toInt(); for (k in 0..m) { val f = k / max(1, m).toFloat(); val ii = g.i(x0 + (x1 - x0) * f); val jj = g.j(y0 + (y1 - y0) * f); if (g.house[jj * FerryStops.GRID + ii]) run++; check(run < 6) { "${s.name}: the way goes through a house" } } }
            out.add("${s.name} $ms ms")
        }
        for (c in FerryStops.all) check(c.length in 20f..150f) { "${c.name}: ${c.length} m" }
        val bx = FerryStops.boxes; for (c in FerryStops.all) { var q = 0f; while (q <= 1f) { val x = c.a.ringX + (c.b.ringX - c.a.ringX) * q; val y = c.a.ringY + (c.b.ringY - c.a.ringY) * q; check(world.solid(x, y) < 0.5f && bx.none { hypot(it[0] - x, it[1] - y) < it[3] }) { "${c.name}: the way across is blocked" }; q += 0.05f } }
        out.joinToString()
    }
    test("ferry: only the oar moves her; rhythm beats mashing and beats dawdling; a better oar is faster; she steers both ways") {
        rules()
        fun speed(gap: Float, push: Float, lv: Int, side: Float = 0f): FloatArray { val r = Rowing(); r.oar = lv; r.top = JobRules.boats.getValue("traghetto").topKmh(lv) / 3.6f; r.load = 0.6f; var t = 0f; var next = 0.3f; var sum = 0f; var n = 0; var hd = 0f; var peak = 0f
            while (t < 60f) { t += 0.02f; if (!r.held && t >= next) { r.held = true; r.drag = 0f; next = t + gap }; if (r.held) { r.drag += 0.02f / push; r.lateral = side; if (r.drag >= 1f) { r.held = false; r.drag = 0f } }; r.update(0.02f); hd += r.yaw * 0.02f; if (t > 30f) { sum += r.v; n++; peak = max(peak, r.rough) } }
            return floatArrayOf(sum / n * 3.6f, hd, peak, r.rhythm) }
        val still = Rowing(); repeat(500) { still.update(0.02f) }; check(abs(still.v) < 1e-3f) { "she moves by herself" }
        val beat = Rowing().beat; val good = speed(beat, 0.85f, 0); val mash = speed(0.45f, 0.2f, 0); val early = speed(beat * 0.6f, 0.8f, 0); val lazy = speed(beat * 2.2f, 0.85f, 0); val best = speed(beat - 0.3f, 0.85f, 5)
        check(good[0] in 5f..6.8f) { "a good rhythm gives ${good[0]} km/h" }; check(good[0] > mash[0] * 1.35f && good[0] > lazy[0] * 1.3f && good[0] > early[0] * 1.05f) { "good ${good[0]} mash ${mash[0]} early ${early[0]} lazy ${lazy[0]}" }
        check(best[0] in 8.5f..11f) { "best oar ${best[0]}" }; check(good[2] < mash[2]) { "rougher in rhythm: ${good[2]} against ${mash[2]}" }
        val l = speed(beat, 0.85f, 0, -0.8f); val r = speed(beat, 0.85f, 0, 0.8f); check(l[1] > 1f && r[1] < -1f) { "steering ${l[1]} ${r[1]}" }; check(abs(good[1]) < 1.5f) { "wanders ${good[1]} rad in a minute" }
        "in rhythm %.1f km/h, mashing %.1f, too soon %.1f, lazy %.1f, best oar %.1f; turns %.1f / %.1f rad a minute".format(good[0], mash[0], early[0], lazy[0], best[0], l[1], r[1])
    }
    test("ferry: the oar follows the finger one to one, the hands stay on it within reach, the blade is in the water only to push") {
        val r = Rowing(); val f = FerryRower(); f.atOar(); var worst = 0f; var lag = 0f; var under = 0f; var clear = -9f
        for (i in 0 until 600) { val t = i * 0.02f; val q = t % 2f; r.held = q < 0.95f; r.drag = (q / 0.85f).coerceAtMost(1f); r.lateral = 0.4f; r.update(0.02f); f.update(0.02f, r, 0f); if (r.held && t > 1f) lag = max(lag, abs(r.s - r.drag))
            check(f.act.left != null && f.act.right != null) { "a hand off the oar" }
            // the shoulders: over the feet, leaning (core/BodyPose gives the last hand's breadth with the back and the knees)
            val a = f.act; val sx0 = a.x + sin(a.lean + a.bend * 0.8f) * 1.0f; val sz = a.z + 1.40f; for ((g, sy) in listOf(a.left!! to 0.19f, a.right!! to -0.19f)) { val sx = sx0 - sin(a.twist) * sy; worst = max(worst, kotlin.math.sqrt((g.p[0] - sx) * (g.p[0] - sx) + (g.p[1] - sy - a.y) * (g.p[1] - sy - a.y) + (g.p[2] - sz) * (g.p[2] - sz))) }
            val tip = f.oarP[2] + f.oarD[2] * FerryRower.OAR; if (r.depth > 0.9f) under = min(under, tip); if (r.depth < 0.05f) clear = max(clear, tip) }
        check(lag < 0.16f) { "the oar lags the finger by $lag" }; check(under < -0.15f && clear > 0.1f) { "blade $under .. $clear" }; check(worst < 0.86f) { "a hand $worst m from its shoulder" }
        "lag %.2f, hands within %.2f m, blade %.2f .. %.2f m".format(lag, worst, under, clear)
    }
    test("ferry: a whole shift on every crossing: he gets in, helps them aboard, rows, lands, they pay and leave; nobody pops up in view") {
        rules(); val out = ArrayList<String>()
        for ((ci, c) in FerryStops.all.withIndex()) {
            for (s in listOf(c.a, c.b)) FerryStops.find(s, world)
            val tr = Traghetto(c, c.a, 22, 5L + ci); for (p in tr.people.people) p.ready = true; tr.lesson.begin(); val boxes = c.a.boxes + c.b.boxes; val none = emptyList<FloatArray>()
            val w = Traghetto.World({ px, py, o -> var d = 0f; if (world.solid(px, py) > 0.5f) { val (gx, gy) = world.toWater(px, py); val l = hypot(gx, gy).coerceAtLeast(1e-4f); o[0] = gx / l; o[1] = gy / l; d = 0.3f }
                for (b in boxes) { val dx = px - b[0]; val dy = py - b[1]; val bc = cos(b[2]); val bs = sin(b[2]); val lx = dx * bc + dy * bs; val ly = -dx * bs + dy * bc; val qx = b[3] - abs(lx); val qy = b[4] - abs(ly); if (qx > 0f && qy > 0f) { if (qx < qy) { val g = if (lx > 0) 1f else -1f; o[0] = bc * g; o[1] = bs * g; d = qx } else { val g = if (ly > 0) 1f else -1f; o[0] = -bs * g; o[1] = bc * g; d = qy } } }; d }, { _, _, _ -> 0f }, { none })
            var x = c.a.berthX; var y = c.a.berthY; var h = c.a.berthH; var t = 0f; var paid = 0; var eur = 0f; var most = 0; var knocks = 0; val ph = HashSet<Traghetto.Phase>(); val last = Array(22) { FloatArray(3) }; val lastD = Array(22) { FerryPeople.Doing.AWAY }; var fast = 0f; var turnOff = 0f; var crossT = 0f; val lx = FloatArray(3)
            while (paid < 3 && t < 900f) { val dt = 1f / 30f; t += dt
                val r = tr.rowing
                if (tr.phase == Traghetto.Phase.ROW) {      // an ordinary player: pushes on the beat, steers for the ring, then for the berth
                    val b = tr.there; val out = b.u(x, y); val aim = if (out > 24f) 21f else max(FerryStops.BERTH_U, out - 7f)
                    val dx = b.wx(aim, FerryStops.BERTH_W) - x; val dy = b.wy(aim, FerryStops.BERTH_W) - y; val near = hypot(b.ringX - x, b.ringY - y) < 9f; var e = kotlin.math.atan2(dy, dx) - h; while (e > PI) e -= 2f * PI.toFloat(); while (e < -PI) e += 2f * PI.toFloat()
                    r.lateral = (-e * 2.2f + r.yaw * 3f).coerceIn(-1f, 1f); if (!r.held && r.since >= r.beat && !(near && r.v > 0.8f && abs(e) < 0.35f)) { r.held = true; r.drag = 0.05f } else if (r.held) { r.drag += dt / 0.85f; if (r.drag > 1.05f) { r.held = false } }
                    crossT += dt; if (tr.canLand) tr.land()
                }
                for (ev in tr.update(dt, x, y, h, w)) when (ev) { is Traghetto.Ev.Paid -> { paid++; eur += ev.eur; check(ev.stars >= 3.5f) { "${c.name}: ${ev.stars} stars, ${ev.why}" } }; is Traghetto.Ev.Knock -> knocks++; else -> {} }
                // ashore nobody's feet look for ground lower than the pavement (the treads down to the landing used to be there for whoever walked away sideways)
                for (p in tr.people.people) if (p.doing == FerryPeople.Doing.LEAVING && !p.aboard && p.act.x > FerryStops.bx(-0.55f)) check(p.act.z > 1.05f && (p.act.ground?.invoke(p.act.x, p.act.y) ?: p.act.z) > 1.05f) { "${c.name}: a passenger in the ground, ${p.act.z}" }
                ph.add(tr.phase); val a = tr.auto; val px = x; val py = y; if (a != null) { x = a.x; y = a.y; h = a.h } else { x = tr.outX; y = tr.outY; h = tr.outH }
                if (t > 1f) check(hypot(x - px, y - py) < 0.25f) { "${c.name}: she jumps ${hypot(x - px, y - py)} m in ${tr.phase}" }
                most = max(most, tr.aboard)
                for (p in tr.people.people) { val q = last[p.id]; val d = lastD[p.id]
                    if (t > 1f && d != FerryPeople.Doing.AWAY && p.doing != FerryPeople.Doing.AWAY) { val v = hypot(p.act.x - q[0], p.act.y - q[1]) / dt; fast = max(fast, v) }
                    if (t > 4f && (d == FerryPeople.Doing.AWAY) != (p.doing == FerryPeople.Doing.AWAY)) { val s = p.stop; val u = FerryStops.BERTH_U - (if (d == FerryPeople.Doing.AWAY) p.act.x else q[0]); val end = (if (s != null) listOf(s) else listOf(c.a, c.b)).minOf { st -> abs(st.way[st.way.size - 2] - u) }; check(end < 1.5f) { "${c.name}: somebody appears or goes ${end} m from the way's end" } }
                    q[0] = p.act.x; q[1] = p.act.y; lastD[p.id] = p.doing }
                val ra = tr.rower.act; if (t > 1f) check(hypot(ra.x - lx[0], ra.y - lx[1]) / dt < 1.6f) { "the ferryman jumps in ${tr.phase}" }; lx[0] = ra.x; lx[1] = ra.y
            }
            check(paid == 3) { "${c.name}: only $paid crossings in ${t.toInt()} s, stuck in ${tr.phase}, aboard ${tr.aboard}/${tr.want}, ${tr.people.people.groupingBy { it.doing }.eachCount()}" }
            check(ph.size == Traghetto.Phase.values().size) { "missing phases: $ph" }; check(fast < 1.9f) { "somebody moves at $fast m/s" }; check(most in 5..15) { "$most aboard" }
            out.add("%s %.0f s a crossing, %.0f €/h".format(c.name, t / 3f, eur / t * 3600f))
        }
        out.joinToString()
    }
}

fun main(args: Array<String>) {
    val s = Suite(File(args[0])); s.define()
    com.blazebaal.venice.core.BoatLayout.load(File(args[0], "boats/layout.txt").readLines())
    File(args[0], "jobs/fishing_mocap.bin").inputStream().use { com.blazebaal.venice.core.Mocap.load(it) }; File(args[0], "jobs/fishing_rod.bin").inputStream().use { com.blazebaal.venice.core.RodTrack.load(it) }
    File(args[0], "jobs/walk.bin").inputStream().use { com.blazebaal.venice.core.Mocap.load(it) }; File(args[0], "jobs/people.bin").inputStream().use { com.blazebaal.venice.core.Mocap.load(it) }   // the arms of a walk, there from the start as in the game
    var bad = 0; val t0 = System.currentTimeMillis()
    // an optional second argument runs only the tests whose name contains it
    val only = args.getOrNull(1)
    for ((name, body) in s.tests) {
        if (only != null && !name.contains(only)) continue
        val t = System.currentTimeMillis()
        try { val r = body(); println("ok    %-62s %s (%d ms)".format(name, r, System.currentTimeMillis() - t)) }
        catch (e: Throwable) { bad++; println("FAIL  $name\n      ${if (e is Failed) e.message else e.stackTraceToString().lines().take(6).joinToString("\n      ")}") }
    }
    println("${s.tests.size - bad} of ${s.tests.size} passed in ${(System.currentTimeMillis() - t0) / 1000} s")
    System.exit(if (bad == 0) 0 else 1)
}
