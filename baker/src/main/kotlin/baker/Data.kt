package baker

import com.blazebaal.venice.core.*
import java.io.File
import java.security.MessageDigest
import java.util.Calendar
import java.util.TimeZone

/** The daily data job (GitHub Actions, once a day and on every push): today's and the next week's service days
 *  as small packs for the game server, and - only when ACTV's timetable or the route planner changed - every
 *  vaporetto route again. args: assets dir, output dir, GTFS url, url of the previous meta.json */
fun main(args: Array<String>) {
    val assets = File(args[0]); val out = File(args[1]).apply { mkdirs() }
    val gtfs = download(args[2]) ?: run { println("data: timetable not reachable"); return }
    val sha = MessageDigest.getInstance("SHA-256").digest(gtfs).joinToString("") { "%02x".format(it) }
    val old = try { download(args[3])?.toString(Charsets.UTF_8) } catch (e: Exception) { null }.orEmpty()
    fun field(json: String, k: String) = Regex(""""$k"\s*:\s*"?([^",}]*)""").find(json)?.groupValues?.get(1)
    val sameTimetable = field(old, "gtfs") == sha && field(old, "legVersion") == FleetPlan.LEG_VERSION.toString()
    val g = GtfsPack.parse(gtfs.inputStream())
    val rome = Calendar.getInstance(TimeZone.getTimeZone("Europe/Rome"))
    rome.add(Calendar.DAY_OF_YEAR, -1)
    val days = ArrayList<Int>()
    repeat(9) {
        val ymd = GtfsPack.ymdOf(rome)
        val d = g.day(ymd)
        File(out, "day-$ymd.bin").outputStream().buffered().use { GtfsPack.write(d, it) }
        println("data: $ymd ${d.trips.size} trips")
        days.add(ymd); rome.add(Calendar.DAY_OF_YEAR, 1)
    }
    var legsSha = field(old, "legs").orEmpty()
    if (!sameTimetable || legsSha.isEmpty()) {
        val lf = File(out, "legs.bin")
        if (bakeLegs(assets, gtfs, lf)) legsSha = MessageDigest.getInstance("SHA-256").digest(lf.readBytes()).joinToString("") { "%02x".format(it) }.take(16)
    } else println("data: timetable unchanged, routes kept")
    File(out, "meta.json").writeText("""{"gtfs":"$sha","legVersion":"${FleetPlan.LEG_VERSION}","legs":"$legsSha","days":[${days.joinToString(",")}],"built":${System.currentTimeMillis() / 1000}}""")
}
