package baker

import java.io.File

/** The animation checker in the tests: every movement of every job on real characters, frame by frame (baker/BodyScenes, BodyCheck). What is still wrong is counted for
 *  each job and written down here; a change may lower a number, never raise it. When it does lower one, write the new number. */
object BodyGate {
    private val KNOWN = linkedMapOf(
        "walk" to 5, "clip" to 136, "ambulance" to 671, "cargo" to 255, "ferry" to 201, "fishing" to 515, "market" to 44, "taxi" to 65, "boarding" to 60 /* four real hulls now; the 54 had a light _lod copy among the four */, "arrest aboard" to 148 /* likewise: 140 with the old hulls on the same four, 148 with the new ones */, "arrest" to 329, "launch" to 103, "overboard" to 52, "station outside" to 93, "station inside" to 132, "guns" to 46, "wheel" to 64)
    /** what differs a little from one machine to the next */ private const val SLACK = 4
    fun run(assets: File): String {
        BodyCheck.found.clear(); BodyCheck.played.clear(); BodyCheck.on(); try { BodyScenes(assets, "").play() } finally { BodyCheck.off() }
        fun job(j: String): String { return j.substringBefore(":").substringBefore(" and").trim() }; val now = BodyCheck.serious().groupBy { job(it.job) }; val worse = StringBuilder()
        for ((j, l) in now) { val was = KNOWN[j] ?: 0; if (l.size > was + SLACK + was / 50) { worse.append("$j: ${l.size} serious faults, there were $was. The worst:\n"); for (f in l.sortedByDescending { it.worst / it.serious }.take(12)) worse.append("  ").append(f).append('\n') } }
        check(worse.isEmpty()) { "people move worse than before (java -cp ... baker.BodyScenesKt app/src/main/assets \"<movement>\" shows them all)\n$worse" }
        return "${BodyCheck.frames} frames, " + now.entries.joinToString(", ") { "${it.key} ${it.value.size}" }
    }
}
