package baker

import com.blazebaal.venice.core.*
import java.io.File
import java.util.zip.CRC32
import kotlin.math.*

/** the sound files, the motors made of them, and the water, which nobody may touch */
fun soundTests(assets: File, test: (String, () -> String) -> Unit) {
    fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }
    val all = HashMap<String, SoundPack.Sound>()
    fun load() { if (all.isEmpty()) for (f in listOf("sfx.bank", "police.bank", "town/town.bank") + File(assets, "audio").list()!!.map { "audio/$it" }) for (s in SoundPack.read(File(assets, f).readBytes())) all[s.name] = s }
    /** the water as it was on 27 December 2026: every sample of every file. If this fails somebody has changed the sounds the game's author asked to be left alone (docs/sound.md) */
    val water = mapOf("bow" to 3732015563L, "hlap" to 4273076308L, "lap" to 3662329129L, "plap" to 1153914448L, "bubbles" to 3881360889L, "slap0" to 720475697L, "slap1" to 1357640383L, "slap2" to 2166876294L, "slap3" to 2410182452L, "slap4" to 1912800682L, "hslap0" to 1853643170L, "hslap1" to 61970381L, "hslap2" to 4144785984L, "hslap3" to 611011128L, "hslap4" to 545713700L, "plip0" to 2405032305L, "plip1" to 2751319842L, "splash0" to 3360056908L, "splash1" to 3090764759L, "splash2" to 2121773903L, "splash3" to 1614457932L)
    test("suoni: l'acqua è la stessa, campione per campione") { load()
        for ((n, h) in water) { val s = all[n] ?: throw Exception("manca $n"); val b = ByteArray(s.pcm.size * 2); for (i in s.pcm.indices) { b[i * 2] = s.pcm[i].toByte(); b[i * 2 + 1] = (s.pcm[i].toInt() shr 8).toByte() }; val c = CRC32().also { it.update(b) }.value; need(c == h) { "$n è cambiato ($c, era $h)" } }
        "${water.size} file" }
    test("suoni: tutto quello che il mixer chiama c'è") { load()
        val src = File(assets, "../java/com/blazebaal/venice"); var n = 0
        for (f in listOf("audio/Audio.kt", "core/Motors.kt", "core/StationSound.kt")) { val t = File(src, f).readText()
            for (m in Regex("\"(x_[a-z_0-9]+|e_[a-z_0-9]+)\"").findAll(t)) { val k = m.groupValues[1]; if (Regex("pick\\(\"" + k + "\"").containsMatchIn(t)) continue; n++; need(k in all) { "$f chiama $k" } }
            for (m in Regex("pick\\(\"([a-z_]+)\", (\\d+)\\)").findAll(t)) for (i in 0 until m.groupValues[2].toInt()) { n++; need(m.groupValues[1] + i in all) { "$f chiama ${m.groupValues[1]}$i" } } }
        for (k in Motors.kinds) for (q in k.start + k.stop + k.crank + k.gear) { n++; need(q in all) { "${k.label}: manca $q" } }
        "$n nomi, ${all.size} suoni" }
    test("motori: dal minimo al massimo senza gradini, senza buchi e poco stirati") { load(); val out = StringBuilder(); val b = FloatArray(512)
        for (k in Motors.kinds) { val set = Motors.make(k) { all[it] }!!; need(set.bands.size == k.takes.size) { "${k.label}: mancano registrazioni" }
            var was = Double.NaN; var most = 0.0; var far = 1f; var r = k.idle
            while (r < k.top) { val c = Motors.Core(set.bands, 3); var e = 0.0; for (i in 0 until 70) { b.fill(0f); c.play(b, 0, 512, r, r, 1f, 0f); if (i > 4) for (v in b) e += v * v }; far = max(far, c.stretch); val db = 10 * log10(e / 512 / 65 + 1e-12); if (!was.isNaN()) most = max(most, abs(db - was)); was = db; r *= 1.06f }
            need(most < 3.5) { "${k.label}: un gradino di %.1f dB".format(most) }; need(far < 2.0f) { "${k.label}: stirato %.2f volte".format(far) }; out.append("%s %.1f dB ×%.2f  ".format(k.label, most, far)) }
        out.toString() }
    test("motori: avvio, marcia, retro, spento; mai oltre la scala, e si fermano davvero") { load(); val b = FloatArray(512); var peak = 0f
        for (k in Motors.kinds) { val v = Motors.Voice(Motors.make(k) { all[it] }!!, 7) { all[it] }; val a = Motors.Ask(); var tail = 0f; var revs = 0f; var astern = false; var starts = 0f
            for (i in 0 until 1100) { val t = i * 512 / 24000f; a.on = t in 0.5f..18f; a.lever = if (t < 4f) 0f else if (t < 9f) 1f else if (t < 11f) 0f else if (t < 15f) -0.7f else 0f; a.way = if (t in 5f..10f) 0.9f else 0.1f; a.bite = if (t in 7f..7.4f) 0.1f else 1f
                v.play(b, 512, a); for (x in b) { need(!x.isNaN()) { "${k.label}: NaN" }; peak = max(peak, abs(x)); if (t > 21.5f) tail = max(tail, abs(x)) }; if (t in 0.5f..1.2f) starts = max(starts, b.maxOf { abs(it) }); revs = max(revs, v.rpm); if (v.gear < 0) astern = true }
            need(tail < 1e-3f) { "${k.label} non si spegne (%.4f)".format(tail) }; need(revs > k.top * 0.8f && revs < k.top * 1.25f) { "${k.label}: ${revs.toInt()} giri" }; need(astern) { "${k.label}: niente retro" }; need(starts > 0.02f) { "${k.label}: avvio muto" } }
        need(peak < 1.6f) { "picco %.2f".format(peak) }; "picco %.2f prima del mixer".format(peak) }
    test("motori: ogni barca della città ha il suo") { val c = BoatCatalog(File(assets, "boats/catalog.txt").readLines()); val n = HashMap<Int, Int>()
        for (v in c.variants) { val m = Motors.ofBoat(v.base, v.propulsion, v.hp, PoliceFleet.isPolice(v.model)); need((m < 0) == (v.propulsion == "row" || v.hp <= 0f)) { "${v.model} ${v.propulsion} ${v.hp}: $m" }; n[m] = (n[m] ?: 0) + 1 }
        need(n.keys.containsAll(listOf(Motors.SMALL, Motors.MID, Motors.BIG, Motors.BARGE, Motors.TAXI))) { "$n" }; n.entries.sortedBy { it.key }.joinToString { (k, q) -> (if (k < 0) "a remi" else Motors.kind(k).label) + " " + q } }
    test("suoni: i file impacchettati tornano uguali, e quelli rovinati non fermano il gioco") { val p = File(assets, "audio/effetti.pack").readBytes(); val a = SoundPack.read(p); need(a.size > 90 && a.all { s -> s.pcm.any { it.toInt() != 0 } }) { "${a.size}" }; need(SoundPack.read(ByteArray(3)).isEmpty() && SoundPack.read(ByteArray(64)).isEmpty()) { "vuoto" }; "${a.size} suoni, ${a.sumOf { it.pcm.size.toLong() } / 24000} s" }
}
