package tools
import com.blazebaal.venice.core.*
import java.io.*
import kotlin.math.*
object HelmGunSweep { @JvmStatic fun main(a: Array<String>) { FileInputStream(File(a[0], "jobs/police/fight.bin")).use { Mocap.load(it) }; val H = Helms.PILOTINA; val ps = File(a[0], "characters").list()!!.filter { it.endsWith(".chr") && (it.startsWith("mhp_") || it.startsWith("rb_")) }.sorted().filterIndexed { i, _ -> i % 2 == 0 }.map { BodyRig.read(FileInputStream(File(a[0], "characters/$it"))) }
    println("${ps.size} people"); for (r in listOf(1f)) for (l in listOf(1f)) { val s = StringBuilder("R $r L $l: "); for (y in listOf(-1.9f, -1.7f, -1.5f, -1.3f, -1.1f, -0.9f, -0.5f, 0f, 0.5f, 1f, 1.5f, 1.9f)) { var worst = 0f; var ang = 0f; var wr = 0f
        for (rg in ps) for (h in listOf(0.93f, 1.06f)) for (pt in listOf(-0.25f, 0.2f)) { val g = HelmGun(BodyPose(rg)); val sk = FloatArray(rg.n * 12); g.yaw = y; g.pitch = pt; g.up = 1f; repeat(45) { g.update(1f / 30f, h, H.seat, 0.31f, H.wheel!!, H.up, H.toward, 0f, sk) }; val m = g.hold.gun; worst = max(worst, g.miss); ang = max(ang, max(abs(Pilot.wrap(atan2(m[1], m[0]) - y)), abs(asin(m[2].coerceIn(-1f, 1f)) - pt))); wr = max(wr, max(abs(g.body.wrist[1][0]), abs(g.body.wrist[1][1]))) }
        s.append(" %.1f: %.0fmm %.2f w%.0f".format(y, worst * 1000, ang, wr * 57.3f)) }; println(s) } } }
