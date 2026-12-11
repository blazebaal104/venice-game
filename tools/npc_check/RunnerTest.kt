// Checks core/NpcRunner: the NPC boats on their own thread at 30 Hz, sampled by a 60 Hz "render" loop for 40 s.
// Compile it like NpcSim.kt (tools/npc_check/run.sh) with this file instead, then run RunnerTestKt.
import com.blazebaal.venice.core.*
import java.io.File
fun main() {
    val root = "app/src/main/assets"
    val map = MapData(File("$root/venice.map").inputStream()); val world = WorldMap(map)
    val cat = BoatCatalog(File("$root/boats/catalog.txt").readLines())
    val places = Destinations.build(Places.named(map.lat0, map.lon0), File("$root/landmarks/actv.txt").readLines())
    val r = NpcRunner(NpcBoats(world, cat, places)); r.start()
    val out = ArrayList<FloatArray>(); val ids = ArrayList<Int>(); val sz = ArrayList<FloatArray>()
    var maxJump = 0f; val last = HashMap<Int, FloatArray>(); var sampleNs = 0L; var n = 0
    val t0 = System.nanoTime()
    while (System.nanoTime() - t0 < 40_000_000_000L) {
        r.input(-235f, 452f, 0.7f, 0f, 12, emptyList())
        val s0 = System.nanoTime(); r.sample(System.nanoTime(), out, ids, sz); sampleNs += System.nanoTime() - s0; n++
        for ((i, p) in out.withIndex()) { last[ids[i]]?.let { q -> maxJump = maxOf(maxJump, kotlin.math.hypot(p[0] - q[0], p[1] - q[1])) }; last[ids[i]] = floatArrayOf(p[0], p[1]) }
        Thread.sleep(16)
    }
    println("boats ${out.size}, render-thread cost %.3f ms/frame, largest move between two 60 Hz frames %.2f m".format(sampleNs / 1e6 / n, maxJump))
    System.exit(0)
}
