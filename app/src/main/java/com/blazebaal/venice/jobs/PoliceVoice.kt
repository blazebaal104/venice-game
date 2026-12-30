// The voices of the police job: recorded people (assets/jobs/voices.ogg, made by tools/audio/police_voices.py), never the phone's own
// speech. The control room's four, the other patrols, you, the colleague, the helicopter, the loudhailers, the people you stop. One
// line at a time: what matters more goes first, what has grown old is dropped. Decoded on a worker, mixed by audio/Audio.
package com.blazebaal.venice.jobs

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.VoiceBook
import java.util.concurrent.Executors
import java.util.concurrent.PriorityBlockingQueue
import kotlin.math.*

object PoliceVoice {
    /** who speaks: [book] in voices.txt, [air] over the radio, [loud] a loudhailer out in the world */
    class Who(val book: String, val air: Boolean = false, val loud: Boolean = false, val gain: Float = 1f)
    val YOU = Who("you"); val YOU_AIR = Who("yr", air = true); val YOU_LOUD = Who("yh", loud = true, gain = 1.1f); val MATE = Who("mate"); /** the officer on the pontoon of a station */ val AGENT = Who("ag"); /** the two of them under fire */ val MATE_HOT = Who("mz", gain = 1.1f); val THEM_HOT = Who("mx", loud = true, gain = 0.95f); val FALCO = Who("hr", air = true); val FALCO_LOUD = Who("hh", loud = true, gain = 1.25f)
    private val room = Array(4) { Who("d$it", air = true) }; private val patrols = Array(4) { Who("p$it", air = true) }
    private val folk = mapOf("m0" to Who("m0"), "m1" to Who("m1"), "f0" to Who("f0"), "f1" to Who("f1"), "kid" to Who("kid"))
        /** who sits in the control room this shift */
    @Volatile var desk = 0
    val ROOM get() = room[desk]
    /** a person of the traffic: always the same voice for the same one */
    fun person(woman: Boolean, seed: Long, old: Boolean = false, child: Boolean = false): Who = folk.getValue(if (child) "kid" else if (woman) (if (old) "f1" else "f0") else if (old) "m0" else "m1")
    fun patrol(name: String): Who? { val k = NUM.indexOfFirst { name.lowercase().endsWith(it) }; return if (k < 0) null else patrols[k % 4] }
    private val NUM = listOf("due", "tre", "quattro", "cinque", "sei", "sette")

    /** one after the other in the test menu: who, what, whose voice */
    val SAMPLES: List<Triple<String, String, Who>> by lazy { com.blazebaal.venice.core.PoliceDesk.ALL.mapIndexed { i, d -> Triple(d.name + ", centrale", d.first, room[i]) } + listOf(
        Triple("Tu alla radio", "Centrale, ci sparano! Ripeto, ci sparano addosso!", YOU_AIR), Triple("Tu", "Che cosa c'è sotto quel telo?", YOU), Triple("Tu all'altoparlante", "Ultimo avviso! Fermate la barca!", YOU_LOUD), Triple("Collega", "Sparano! Giù la testa!", MATE), Triple("Falco uno", "Ce l'ho. Non scappa.", FALCO), Triple("Elicottero, altoparlante", "Non avete dove andare. Fermatevi subito!", FALCO_LOUD)) +
        listOf("due", "tre", "quattro", "cinque").mapIndexed { i, n -> Triple("Pattuglia $n", "Gli tagliamo la strada noi.", patrols[i]) } + listOf(Triple("Fermato", "Va bene, va bene! Ci arrendiamo!", folk.getValue("m0")), Triple("Fermato, giovane", "Non sparate! Ci fermiamo!", folk.getValue("m1"))) }
    /** how much a line matters: the small talk waits and is dropped first */
    const val CHAT = 0; const val TALK = 1; const val CALL = 2; const val NOW = 3
    private class Line(val who: Who, val other: Who?, val text: String, val level: Int, val at: () -> FloatArray?, val n: Long) : Comparable<Line> { val born = System.currentTimeMillis(); override fun compareTo(other: Line) = if (level != other.level) other.level - level else n.compareTo(other.n) }
    private val queue = PriorityBlockingQueue<Line>(); private var count = 0L; @Volatile private var ctx: Context? = null; @Volatile private var book: VoiceBook? = null; @Volatile private var fd: AssetFileDescriptor? = null
    @Volatile private var live = false; @Volatile private var now: Line? = null; private val cache = object : LinkedHashMap<Int, ShortArray>(32, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, ShortArray>?) = size > 48 }
    private var worker: Thread? = null

    fun init(c: Context) { ctx = c.applicationContext }
    /** the shift begins: the index read, the worker up */
    @Synchronized fun warm() {
        if (live) return; val c = ctx ?: return; live = true
        worker = Thread({
            try {
                if (book == null) book = c.assets.open("jobs/voices.txt").bufferedReader().use { VoiceBook(it.lineSequence()) }
                if (fd == null) fd = c.assets.openFd("jobs/voices.ogg")
            } catch (e: Exception) { android.util.Log.w("Venice", "no voices", e); live = false; return@Thread }
            while (live) try { play(queue.take()) } catch (e: InterruptedException) { if (!live) break } catch (e: Throwable) { android.util.Log.w("Venice", "voice", e) }
        }, "police-voice").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1; start() }
    }
    /** the shift is over: what is being said is finished, then silence */
    fun close() { if (!live) return; queue.removeAll { it.level < CALL }; Thread({ val t = System.currentTimeMillis(); while ((now != null || queue.isNotEmpty()) && System.currentTimeMillis() - t < 7000) Thread.sleep(100); if (com.blazebaal.venice.jobs.PoliceRun.on.not()) hush() }, "police-voice-end").apply { isDaemon = true; start() } }
    @Synchronized fun hush() { live = false; queue.clear(); now = null; Audio.hushSpeech(); worker?.interrupt(); worker = null; synchronized(cache) { cache.clear() } }
    /** [other]: the voice to try when [who] never recorded it. [at]: where it is spoken from (x, y, z), asked again as it moves; null: in your ear */
    fun say(text: String, who: Who, level: Int = TALK, other: Who? = null, at: () -> FloatArray? = { null }) {
        ear?.invoke(text, who, other, level, try { at() } catch (e: Exception) { null })
        if (!live) return
        if (level == NOW) { queue.removeAll { it.level <= CHAT }; now?.let { if (it.level <= CHAT) Audio.hushSpeech() } }
        if (level == CHAT && queue.size > 1 || queue.size > 5) return
        queue.add(Line(who, other, text, level, at, count++))
    }
    /** whoever passes on what is said (jobs/CrewLink) */ @Volatile var ear: ((String, Who, Who?, Int, FloatArray?) -> Unit)? = null
    val speaking get() = now != null
    /** the self-test's: every sample found and decoded here on the phone? What is wrong, or "" ([says] how long they last) */
    fun check(says: (String) -> Unit): String { val b = book ?: return "no index"; val o = StringBuilder(); var bad = ""; for ((n, t, w) in SAMPLES) { val f = b.find(w.book, t); val s = f.pieces.sumOf { decode(it).size } / RATE.toFloat(); o.append("$n %.1f s, ".format(s)); if (f.share < 0.99f || s < t.length / 30f || s > t.length / 5f) bad += "$n: share ${f.share}, $s s; " }; says(o.toString()); return bad }

    private fun play(l: Line) {
        val age = (System.currentTimeMillis() - l.born) / 1000f; if (age > (when (l.level) { CHAT -> 5f; TALK -> 7f; CALL -> 14f; else -> 6f })) return
        var who = l.who; var f = book?.find(who.book, l.text) ?: return; l.other?.let { o -> val g = book!!.find(o.book, l.text); if (g.share > f.share + 0.2f) { f = g; who = o } }; if (f.pieces.isEmpty() || f.share < 0.5f) return
        val parts = f.pieces.map { p -> pcm(p) to p.rest }; var n = 0; for ((a, r) in parts) n += a.size + (r * RATE).toInt() + GAP
        val head = if (who.air) keyUp.size else 0; val tail = if (who.air) keyOff.size else 0; val out = ShortArray(head + n + tail); if (head > 0) keyUp.copyInto(out); var i = head
        for ((a, r) in parts) { a.copyInto(out, i); i += a.size + (r * RATE).toInt() + GAP }
        if (who.air) { val rnd = java.util.Random(3); var lp = 0f; for (k in head until i) { lp += (rnd.nextFloat() - 0.5f - lp) * 0.5f; out[k] = (out[k] + lp * 340f).toInt().coerceIn(-32767, 32767).toShort() }; keyOff.copyInto(out, min(i, out.size - tail)) }
        now = l; val s = Audio.speech(out, who.gain, who.air, who.loud, l.at())
        val end = System.currentTimeMillis() + out.size * 1000L / RATE + 400
        while (!s.done && live && System.currentTimeMillis() < end + 1500) { l.at()?.let { s.move(it) }; try { Thread.sleep(30) } catch (e: InterruptedException) { if (!live) { s.done = true; break } } }
        now = null; if (live) Thread.sleep(if (who.air) 160 else 90)
    }
    private const val RATE = 24000; private const val GAP = 900
    private fun pcm(p: VoiceBook.Piece): ShortArray { synchronized(cache) { cache[p.at] }?.let { return it }; val a = decode(p); synchronized(cache) { cache[p.at] = a }; return a }
    /** one ogg/opus recording inside the big file, as 24 kHz mono */
    private fun decode(p: VoiceBook.Piece): ShortArray {
        val f = fd ?: return ShortArray(0); val x = MediaExtractor(); var c: MediaCodec? = null
        try {
            x.setDataSource(f.fileDescriptor, f.startOffset + p.at, p.size.toLong()); val fm = x.getTrackFormat(0); x.selectTrack(0); c = MediaCodec.createDecoderByType(fm.getString(MediaFormat.KEY_MIME)!!); c.configure(fm, null, null, 0); c.start()
            var rate = fm.getInteger(MediaFormat.KEY_SAMPLE_RATE); var ch = fm.getInteger(MediaFormat.KEY_CHANNEL_COUNT); val info = MediaCodec.BufferInfo(); var ended = false; val all = java.io.ByteArrayOutputStream(p.size * 16); val until = System.currentTimeMillis() + 4000
            while (System.currentTimeMillis() < until) {
                if (!ended) { val i = c.dequeueInputBuffer(4000); if (i >= 0) { val b = c.getInputBuffer(i)!!; val n = x.readSampleData(b, 0); if (n < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); ended = true } else { c.queueInputBuffer(i, 0, n, x.sampleTime, 0); x.advance() } } }
                val o = c.dequeueOutputBuffer(info, 4000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { rate = c.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = c.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
                else if (o >= 0) { val b = c.getOutputBuffer(o)!!; val q = ByteArray(info.size); b.position(info.offset); b.get(q); all.write(q); c.releaseOutputBuffer(o, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break }
            }
            val s = java.nio.ByteBuffer.wrap(all.toByteArray()).order(java.nio.ByteOrder.nativeOrder()).asShortBuffer(); val n = s.remaining() / ch; val step = rate.toFloat() / RATE; val m = (n / step).toInt(); val r = max(1, step.roundToInt())
            return ShortArray(m) { k -> val at = (k * step).toInt(); var v = 0; for (q in 0 until r) v += s.get(min(n - 1, at + q) * ch); (v / r).toShort() }
        } catch (e: Exception) { android.util.Log.w("Venice", "voice piece", e); return ShortArray(0) } finally { try { c?.stop(); c?.release() } catch (e: Exception) { }; x.release() }
    }
    /** the set's own noises: the key pressed (a click, the carrier opening) and let go (the squelch's tail) */
    private val keyUp by lazy { noise(0.13f, 7) { t -> (if (t < 0.012f) 0.9f else 0f) + 0.22f * min(1f, t / 0.02f) * (1f - t / 0.13f) } }
    private val keyOff by lazy { noise(0.26f, 9) { t -> (if (t < 0.17f) 0.30f * min(1f, t / 0.008f) else 0.30f * exp(-(t - 0.17f) * 90f)) + (if (t in 0.17f..0.18f) 0.5f else 0f) } }
    private fun noise(len: Float, seed: Long, env: (Float) -> Float): ShortArray { val r = java.util.Random(seed); var a = 0f; var b = 0f; return ShortArray((len * RATE).toInt()) { i -> val w = r.nextFloat() * 2f - 1f; a += (w - a) * 0.62f; b += (a - b) * 0.10f; ((a - b) * env(i.toFloat() / RATE) * 13000f).toInt().coerceIn(-32000, 32000).toShort() } }
}
