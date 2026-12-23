package baker

import com.blazebaal.venice.core.FleetBake
import com.blazebaal.venice.core.MeshPack
import java.io.File
import java.util.stream.Collectors

/**
 * app/src/main/assets as the APK gets them: the models packed (core/MeshPack, bit for bit the same: each one is read
 * back and compared before it is written) and the big sheets' JPEGs left out where the .etc next to them is what the
 * game loads. Everything else as it is.
 */
fun main(args: Array<String>) {
    val from = File(args[0]); val to = File(args[1]); to.deleteRecursively(); to.mkdirs()
    val files = from.walkTopDown().filter { it.isFile }.toList()
    val names = files.map { it.relativeTo(from).invariantSeparatorsPath }.toHashSet()
    // read through render/Gl.kt Sheet: the .etc if there is one, never both
    val sheets = setOf("fuel/boats/moored.webp", "boats/police/launch.jpg", "jobs/ambulance/amb.jpg", "jobs/stall/stall.webp", "jobs/ferry/wood.jpg", "jobs/ferry/signs.jpg") + listOf("goods", "boat_0", "boat_1", "boat_2").map { "jobs/cargo/$it.webp" }
    fun unread(n: String) = ((n.startsWith("landmarks/") || n.startsWith("bridges/")) && n.endsWith("_atlas.jpg") || n in sheets) && n.substringBeforeLast('.') + ".etc" in names
    val sizes = files.parallelStream().map { f ->
        val n = f.relativeTo(from).invariantSeparatorsPath
        if (unread(n)) return@map longArrayOf(f.length(), 0)
        val out = File(to, n); out.parentFile.mkdirs()
        val packed = if (n.endsWith(".mesh")) pack(f) else null
        if (packed != null) out.writeBytes(packed) else f.copyTo(out, true)
        longArrayOf(f.length(), out.length())
    }.collect(Collectors.toList())
    println("assets: ${files.size} files, ${sizes.sumOf { it[0] } / 1_000_000} MB -> ${sizes.sumOf { it[1] } / 1_000_000} MB")
}

/** null: leave the file alone (not smaller, or it would not come back the same) */
fun pack(f: File): ByteArray? = try {
    val a = f.inputStream().use { FleetBake.readMesh(it) }; val b = MeshPack.write(a)
    val back = b.inputStream().use { FleetBake.readMesh(it) }
    val same = back.size == a.size && a.indices.all { a[it].toRawBits() == back[it].toRawBits() }
    if (!same) System.err.println("${f.name}: did not come back the same, left as it is")
    b.takeIf { same && it.size < f.length() }
} catch (e: Exception) { System.err.println("${f.name}: $e, left as it is"); null }
