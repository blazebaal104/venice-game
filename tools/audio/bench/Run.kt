import com.blazebaal.venice.audio.Audio
import java.io.*
import kotlin.math.*
const val SR = 24000; const val N = 512
fun set(n: String, v: Any) { try { val f = Audio::class.java.getDeclaredField(n); f.isAccessible = true; f.set(Audio, v) } catch (_: NoSuchFieldException) { } }
class Sc(val name: String, val secs: Float, val f: (Float) -> Unit)
fun wav(f: File, x: ShortArray) { DataOutputStream(BufferedOutputStream(FileOutputStream(f))).use { o ->
    fun i(v: Int) { o.writeInt(Integer.reverseBytes(v)) }
    fun s(v: Int) { o.writeShort(java.lang.Short.reverseBytes(v.toShort()).toInt()) }
    o.writeBytes("RIFF"); i(36 + x.size * 2); o.writeBytes("WAVEfmt "); i(16); s(1); s(2); i(SR); i(SR * 4); s(4); s(16); o.writeBytes("data"); i(x.size * 2); for (v in x) s(v.toInt()) } }
var mot0 = 1; var spd = 0f; var once = HashSet<String>()
fun at(k: String, t: Float, w: Float, f: () -> Unit) { if (t >= w && once.add(k)) f() }
fun drive(thr: Float, dt: Float = N / SR.toFloat(), top: Float = 16f) { Audio.throttle = thr; val want = thr * top; spd += (want - spd) * dt / (if (abs(want) > abs(spd)) 2.6f else 2.2f); Audio.speed = abs(spd) }
fun reset() { spd = 0f; set("motor", mot0); set("motorTop", 20f); set("motorTwin", false); set("worn", 0f); set("tuned", 0f); set("starving", false); set("vault", 0f); set("wallL", 99f); set("wallR", 99f); once.clear(); Audio.engineOn = true; Audio.throttle = 0f; Audio.speed = 0f; Audio.propLoad = 1f; Audio.airborne = false; Audio.trim = -.4f; Audio.revBlip = 0f; Audio.nearLand = 0f; Audio.waveAmp = .04f; Audio.rain = 0f; Audio.wind = .1f; Audio.tangle = 0f
    Audio.boats = emptyList(); Audio.movers = emptyList(); Audio.siren = false; Audio.sirenAmb = false; Audio.cabin = 0f; Audio.pontoonD = 1e9f; Audio.lx = 0f; Audio.ly = 0f; Audio.lyaw = 0f; Audio.menu = false; Audio.paused = false }
fun main(a: Array<String>) {
    val out = File(a[0]); out.mkdirs(); val only = a.getOrNull(1)?.split(",")?.toSet(); val motor = a.getOrNull(2)
    val nan = Float.NaN
    val all = listOf(
        Sc("01_minimo", 9f) { },
        Sc("02_avvio_accelerata", 17f) { t -> Audio.engineOn = t > 2.2f; at("k", t, .4f) { Audio.event(Audio.EV_KEY, 1f) }; at("c", t, 1.1f) { Audio.event(Audio.EV_CRANK, 1f) }; drive(if (t < 5f) 0f else min(1f, (t - 5f) / 1.5f)) },
        Sc("03_crociera", 12f) { t -> if (t < .1f) spd = 11f; drive(.68f) },
        Sc("04_rallenta_retro_spegne", 17f) { t -> if (t < .1f) spd = 16f; drive(if (t < 2f) 1f else if (t < 6f) 0f else if (t < 11f) -.6f else 0f); Audio.engineOn = t < 14f },
        Sc("05_onde_tonfi", 16f) { t -> Audio.waveAmp = .16f; drive(.55f); val p = (t * .8f) % 1f; Audio.propLoad = if (p < .18f) .3f else 1f; Audio.airborne = false
            for (k in 1..12) at("s$k", t, k * 1.25f) { if (k % 3 == 0) Audio.event(Audio.EV_SPLASH, 3.2f) else Audio.event(Audio.EV_SLAP, .3f + .05f * k) } },
        Sc("06_acqua_ferma", 20f) { t -> Audio.engineOn = false; Audio.waveAmp = .09f; Audio.nearLand = if (t > 10f) 1f else 0f; at("w", t, 6f) { Audio.event(Audio.EV_WAKE, 1f) } },
        Sc("07_acqua_veloce", 14f) { t -> Audio.engineOn = false; Audio.waveAmp = .1f; Audio.speed = min(16f, t * 2f); at("a", t, 9f) { Audio.event(Audio.EV_SPLASH, 4f) }; at("b", t, 11f) { Audio.event(Audio.EV_SLAP, .5f) } },
        Sc("08_vaporetto", 22f) { t -> val x = -70f + t * 6.4f; Audio.waveAmp = .07f; Audio.boats = listOf(floatArrayOf(x, 13f, 6.4f, 0f, 0f, .62f, 0f, 77f, .6f)); Audio.nearLand = .5f; at("h", t, 5f) { Audio.event(Audio.EV_HORN, 1f, x, 13f, 0f) } },
        Sc("09_rio_stretto", 14f) { t -> Audio.nearLand = 1f; drive(if (t < 3f) 0f else if (t < 8f) .35f else 0f, top = 16f) },
        Sc("10_barchini", 14f) { t -> Audio.boats = listOf(floatArrayOf(-90f + t * 15f, 9f, 15f, 9f, 0f, .85f, 0f, 78f, 1f)); Audio.nearLand = .3f },
        Sc("11_polizia_elicottero", 16f) { t -> drive(.9f); Audio.movers = listOf(floatArrayOf(0f, Audio.MOVE_SIREN, 0f, 0f, 2f, 0f, 1f), floatArrayOf(90f, Audio.MOVE_HELI, -120f + t * 14f, 25f, 45f, 0f, .8f)) },
        Sc("12_pioggia_tuono", 16f) { t -> Audio.rain = .8f; Audio.wind = .6f; Audio.engineOn = false; at("t", t, 3f) { Audio.event(Audio.EV_THUNDER, 1f) }; at("u", t, 9f) { Audio.event(Audio.EV_THUNDER, 1f) } },
        Sc("13_urti", 18f) { t -> Audio.engineOn = false; for (k in 1..8) at("i$k", t, k * 2f - 1f) { Audio.event(Audio.EV_IMPACT, 5f, nan, nan, k.toFloat()) } },
        Sc("14_effetti", 40f) { t -> Audio.engineOn = false; val l = listOf(Audio.EV_PUMP, Audio.EV_FUEL_ALARM, Audio.EV_COUGH, Audio.EV_KEY, Audio.EV_CRANK, Audio.EV_REEL, Audio.EV_ROPE, Audio.EV_OAR, Audio.EV_RADIO, Audio.EV_BEEP, Audio.EV_CUFFS, Audio.EV_GRIP, Audio.EV_BAIL, Audio.EV_ICE, Audio.EV_RAMS, Audio.EV_SCRAPE, Audio.EV_DOCK, Audio.EV_DEPART, Audio.EV_SWALLOW, Audio.EV_SIREN); for ((k, e) in l.withIndex()) at("e$k", t, .5f + k * 1.95f) { Audio.event(e, 1f, if (e == Audio.EV_DOCK || e == Audio.EV_DEPART || e == Audio.EV_SIREN || e == Audio.EV_SWALLOW) 8f else nan, 5f) } },
        Sc("15_scoppi", 14f) { t -> Audio.engineOn = false; at("a", t, .5f) { Audio.event(Audio.EV_CRASH, 1f) }; at("b", t, 5f) { Audio.event(Audio.EV_EXPLODE, 1f) }; at("c", t, 11f) { Audio.event(Audio.EV_GLASS, 1f) } },
        Sc("16_menu", 5f) { t -> Audio.menu = true; for (k in 0..4) at("m$k", t, .4f + k * .9f) { com.blazebaal.venice.ui.Settings.clickSoundX = k + 1; Audio.ui(k == 4) } },
        Sc("17_tutto_insieme", 16f) { t -> drive(1f); Audio.rain = .7f; Audio.nearLand = .8f; Audio.boats = (0..4).map { floatArrayOf(-40f + 15f * it + t * 5f, 12f + it, 6f, (it % 4).toFloat(), 0f, .8f, 0f, 100f + it, 1f) }; Audio.movers = listOf(floatArrayOf(0f, Audio.MOVE_SIREN, 0f, 0f, 2f, 0f, 1f), floatArrayOf(90f, Audio.MOVE_HELI, 30f, 25f, 45f, 0f, 1f)); for (k in 1..14) at("x$k", t, k * 1f) { Audio.event(if (k % 2 == 0) Audio.EV_SPLASH else Audio.EV_IMPACT, 6f, nan, nan, 3f); if (k == 7) Audio.event(Audio.EV_EXPLODE, 1f) } },
        Sc("18_sotto_il_ponte", 14f) { t -> Audio.nearLand = 1f; set("wallL", 4f); set("wallR", 3.5f); set("vault", if (t in 5f..8.5f) 1f else 0f); drive(.4f, top = 14f) },
        Sc("19_in_cabina", 12f) { t -> set("motor", 5); Audio.cabin = if (t in 4f..8f) .85f else 0f; drive(.6f, top = 14f) },
        Sc("20_benzina_finita", 16f) { t -> if (t < .1f) spd = 11f; val st = t > 4f && t < 12f; set("starving", t > 4f); Audio.engineOn = if (t > 12f) false else !(st && ((t * 1.3f) % 1f) < .22f); drive(if (t < 12f) .6f else 0f); for (k in 0..6) at("c$k", t, 4.5f + k * 1.1f) { Audio.event(Audio.EV_COUGH, .8f) } },
        Sc("21_fuoribordo_piccolo", 16f) { t -> set("motor", 0); set("motorTop", 9f); drive(if (t < 3f) 0f else if (t < 11f) min(1f, (t - 3f) / 2f) else 0f, top = 9f) },
        Sc("22_due_grandi", 16f) { t -> set("motor", 2); set("motorTwin", true); set("motorTop", 26f); drive(if (t < 3f) 0f else if (t < 12f) min(1f, (t - 3f) / 2f) else 0f, top = 26f) },
        Sc("23_taxi", 16f) { t -> set("motor", 4); set("motorTop", 14f); drive(if (t < 3f) 0f else if (t < 11f) min(1f, (t - 3f) / 2f) else 0f, top = 14f) },
        Sc("24_mototopo", 16f) { t -> set("motor", 6); set("motorTop", 8f); drive(if (t < 4f) 0f else if (t < 12f) min(1f, (t - 4f) / 2f) else 0f, top = 8f) },
        Sc("25_motovedetta", 16f) { t -> set("motor", 5); set("motorTwin", true); set("motorTop", 18f); drive(if (t < 3f) 0f else if (t < 12f) min(1f, (t - 3f) / 2f) else 0f, top = 18f) },
        Sc("26_rovinato", 14f) { t -> set("motor", 1); set("worn", .9f); drive(if (t < 5f) 0f else .7f) },
        Sc("27_truccato", 14f) { t -> set("motor", 2); set("tuned", .9f); set("motorTop", 24f); drive(if (t < 2f) 0f else if (t < 7f) 1f else if (t < 9f) 0f else if (t < 11f) 1f else 0f, top = 24f) },
        Sc("28_gara", 20f) { t -> drive(if (t < 4f) 0f else 1f); for (k in 0..2) at("n$k", t, 1f + k) { Audio.event(48f, 1f, kind = 0f) }; at("go", t, 4f) { Audio.event(48f, 1f, kind = 1f) }; at("g1", t, 8f) { Audio.event(48f, 1f, kind = 2f) }; at("g2", t, 11f) { Audio.event(48f, 1f, kind = 5f) }; at("f", t, 14f) { Audio.event(48f, 1f, kind = 3f) } },
        Sc("29_voci", 12f) { t -> drive(.8f); at("v", t, 3f) { val c = ShortArray(24000 * 5) { (8000 * sin(it * .06) * (.5 + .5 * sin(it * .0009))).toInt().toShort() }; Audio.speech(c, 1f, false, false, null) } },
        Sc("30_giro_completo", 25f) { t -> set("motorTop", floatArrayOf(9f, 16f, 24f, 9f, 14f, 17f, 7f, 7f, 15f)[mot0]); at("c", t, .4f) { Audio.event(Audio.EV_CRANK, 1f) }; Audio.engineOn = t in 1.3f..21.5f
            drive(if (t < 4.5f) 0f else if (t < 12f) min(1f, (t - 4.5f) / 3f) else if (t < 14.5f) 0f else if (t < 18.5f) -.6f else 0f, top = floatArrayOf(9f, 16f, 24f, 9f, 14f, 17f, 7f, 7f, 15f)[mot0]) },
    ) .filter { only == null || it.name.substring(0, 2) in only }
    set("master", .8f); set("loadNow", true); set("lastBellHour", java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)); if (motor != null) { mot0 = motor.toInt(); set("motor", mot0) }
    Audio.engineOn = false
    var si = 0; var n = 0; var buf = ShortArray(0); val lock = Object(); var warm = 0; var fin = false; var cpu = 0L; var t0 = 0L
    android.media.Bench.on = { b, k ->
        if (t0 != 0L) cpu += System.nanoTime() - t0
        if (si < all.size) { val s = all[si]
            if (warm == 0) { reset(); buf = ShortArray((s.secs * SR).toInt() / N * N * 2); n = 0 }
            if (warm < 120) { warm++; if (s.name.startsWith("16")) Audio.menu = true; if (s.name.startsWith("06") || s.name.startsWith("07") || s.name.startsWith("12") || s.name.startsWith("13") || s.name.startsWith("14") || s.name.startsWith("15") || s.name.startsWith("02") || s.name.startsWith("30")) Audio.engineOn = false }
            else { if (n < buf.size) { b.copyInto(buf, n, 0, k); n += k; s.f(n / 2f / SR) }
                if (n >= buf.size) { wav(File(out, s.name + ".wav"), buf); println("%s cpu %.2f%% of one core".format(s.name, cpu / 1e9 / s.secs * 100 * (buf.size / 2f) / (buf.size / 2f + 0f))); cpu = 0; si++; warm = 0 } }
        } else if (!fin) { fin = true; synchronized(lock) { lock.notifyAll() } }
        t0 = System.nanoTime()
    }
    Audio.start(android.content.Context()); synchronized(lock) { while (!fin) lock.wait(500) }; Audio.stop(); System.exit(0)
}
