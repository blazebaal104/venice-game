package baker
import com.blazebaal.venice.core.*
import java.io.File
object Dbg { @JvmStatic fun main(x: Array<String>) { val k = AboardCheck(File("app/src/main/assets")); val m = x[0]; val key = x[1]
  val v = k.cat.variants.first { it.model == m && !it.covered && it.hp > 0f && NpcBoats.steers(it, k.layouts[m]!!) }
  for (o in x.drop(2)) { val l0 = BoatLayout.write(k.layouts[m]!!); val l = BoatLayout.read(listOf(l0.replace(Regex(" $key=\\S+"), " $key=$o")))[m]!!; val c = java.util.TreeMap<String, Int>()
    for (b in listOf("mhp_bruce", "mhp_jorge", "mhp_aoi", "mhp_bo", "mhp_ada", "mhp_walter")) for (s in listOf(0f, 0.9f, -0.9f)) for (e in k.check(v, l, listOf(b), s, if (s == 0f) 0.8f else 0.3f, s == 0f && b == "mhp_bo")) c.merge(e.replace(Regex("\\d+ cm"), "cm"), 1, Int::plus); println("$o ${c.values.sum()} $c") } } }
