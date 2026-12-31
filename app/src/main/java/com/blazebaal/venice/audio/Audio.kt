// Game audio: real field recordings (assets/*.bank and assets/audio/*.pack, built by tools/audio, sources and licences in
// tools/audio/CREDITS.md) played through a small real-time engine on its own thread (AudioTrack, 24 kHz stereo).
//  - your motor: core/Motors. Nine kinds, each with its own recordings, read cycle by cycle at the revs the motor is doing. Loaded
//    when they are needed, off this thread.
//  - water: the rush along the hull grows and brightens with speed; at rest the hull slaps and creaks in the swell,
//    laps against the fondamenta near the walls; slaps from waves and from vaporetto wakes reaching you. It has its own three
//    volumes ([waterBow], [waterLap], [waterFx]) and nothing else in the mix may change them: docs/sound.md, "L'acqua non si tocca".
//  - the other boats: the seven nearest, each with the motor its kind has, plus their bow wash; distance, air absorption, doppler;
//    horns when they swing round a corner, and angrily when you are in their way; docking and departing.
//  - where you are answers: the walls of a canal from as far as they really are, the vault of a bridge or a tunnel over you.
//  - collisions sound like what you hit; rain, wind, thunder; gulls, terns, swallows; the hour on a big bell, noon in the whole city.
//  - buses: master, engines, other boats, voices, sirens, effects, ambience, water, buttons. Voices push the rest down; a slow
//    limiter keeps the sum from clipping; at most 40 one-shot sounds at once, the faintest gives way, never the water's.
//  - music: none here. audio/Music is its own channel, empty.
// The game writes the @Volatile inputs every frame; nothing here touches GL.
package com.blazebaal.venice.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.blazebaal.venice.core.Motors
import com.blazebaal.venice.core.SoundPack
import java.util.Calendar
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.*

private fun hypot(x: Float, y: Float): Float = kotlin.math.sqrt(x * x + y * y)

object Audio {
    // ---- inputs (written by the game)
    @Volatile var running = false
    @Volatile var paused = false
    /** on the main menu: the world is silent (you can't see it), only the buttons make a sound */
    @Volatile var menu = true
    // ---- inside a building (jobs/StationVisit): the world outside goes dull and far, what is in the room has a bus of its own. [roomTone]: the room's own sound, looped
    @Volatile var room = false; @Volatile var roomTone: ShortArray? = null
    private class Shot(val pcm: ShortArray, val l: Float, val r: Float, val rate: Float, val a: Float) { var p = 0f; var y = 0f }
    private val roomIn = java.util.concurrent.ConcurrentLinkedQueue<Shot>(); private val shots = ArrayList<Shot>(); private var roomK = 0f; private var toneAt = 0; private var toneG = 0f; private var lowL = 0f; private var lowR = 0f
    /** a sound in the room: [pan] -1 left .. 1 right, [dull] 0 near .. 1 behind a wall */
    fun inRoom(pcm: ShortArray, gain: Float, pan: Float = 0f, rate: Float = 1f, dull: Float = 0f) { if (roomIn.size < 24 && gain > 0.003f) roomIn.add(Shot(pcm, gain * (0.62f - 0.34f * pan), gain * (0.62f + 0.34f * pan), rate, 1f - 0.93f * dull)) }
    /** the listener in the room's own metres (speech comes from where people stand) */
    fun hear(x: Float, y: Float, yaw: Float) { lx = x; ly = y; lyaw = yaw }
    @Volatile var master = 0.8f; @Volatile var engineVol = 0.8f; @Volatile var ambienceVol = 0.6f
    /** the mixer's other buses: the one-shot effects (knocks, mooring, fishing, rowing) and the traffic (the other boats,
     *  their horns) */
    @Volatile var sfxVol = 0.8f; @Volatile var trafficVol = 0.8f
    /** the police boat's two-tone siren, on while a chase runs */
    @Volatile var siren = false
    /** it is an ambulance's: its own two notes, brighter, with the walls answering */
    @Volatile var sirenAmb = false
    /** how loud the sirens are (their own slider) */
    @Volatile var sirenVol = 0.8f
    /** you are inside a cabin with the panes shut (0..1): what is outside comes through them */
    @Volatile var cabin = 0f
    /** what moves through the city making a noise of its own: id, kind (MOVE_*), x, y, z, heading, how hard it works 0..1.
     *  Each is followed from one moment to the next, so it is heard coming, passing and going */
    @Volatile var movers: List<FloatArray> = emptyList()
    const val MOVE_SIREN = 0f; const val MOVE_HELI = 1f
    private var sirenEnv = 0f; private var sirenL: Loop? = null
    /** your motor against the rest of the mix */ private const val ENGINE = 0.86f
    @Volatile var engineOn = true
    @Volatile var throttle = 0f; @Volatile var speed = 0f; @Volatile var trim = 0f; @Volatile var airborne = false
    /** a slam while porpoising: the revs flare for a moment (set to 1 at each touchdown, fades in ~0.3 s here) */
    @Volatile var revBlip = 0f
    /** how much the prop is biting (1 = fully in the water, 0 = out): bouncing on the trim/waves unloads it, the
     *  engine flares up, then bogs down as the hull slams back - the "vroom-vrom-vroom" of a porpoising boat */
    @Volatile var propLoad = 1f
    @Volatile var nearLand = 0f            // 0 open lagoon .. 1 narrow canal (more slap, more echo)
    @Volatile var waveAmp = 0.06f          // swell height where you are (m)
    @Volatile var rain = 0f; @Volatile var wind = 0f
    /** weed wound round the prop (0..1): the engine labours, misfires, the blades chop through it */
    @Volatile var tangle = 0f
    // ---- your motor
    /** which it is (core/Motors.kinds), two of them or more, how fast (m/s) it can take this boat */
    @Volatile var motor = Motors.MID; @Volatile var motorTwin = false; @Volatile var motorTop = 20f
    /** the last drops of fuel: it misses and dies by itself; how worn it is, how far the workshop has tuned it, how silenced (all 0..1) */
    @Volatile var starving = false; @Volatile var worn = 0f; @Volatile var tuned = 0f; @Volatile var hushed = 0f
    /** metres of water to the wall on the left and on the right (big: none), and how much of a vault is over you, 0..1 */
    @Volatile var wallL = 99f; @Volatile var wallR = 99f; @Volatile var vault = 0f
    /** the water's own volume (1: as it has always been), and what its three parts are measured against: set once, see ui/Settings */
    @Volatile var waterVol = 1f; @Volatile var waterBow = 0.8f; @Volatile var waterLap = 0.6f; @Volatile var waterFx = 0.8f
    /** the player's boat is gone (wrecked, blown up, respawning): its engine and hull fall silent at once */
    @Volatile var boatMute = false
    private var boatG = 1f
    /** nearest ACTV pontoon: position and distance (they creak, the ropes groan, only near them) */
    @Volatile var pontoonX = 0f; @Volatile var pontoonY = 0f; @Volatile var pontoonD = 1e9f
    @Volatile var lx = 0f; @Volatile var ly = 0f; @Volatile var lyaw = 0f   // listener (camera) position + yaw
    /** nearby boats: x, y, speed, kind, docked, rpm, heading, id, throttle, motor (core/Motors, -1 or not there: by the kind) */
    @Volatile var boats: List<FloatArray> = emptyList()
    private val events = ConcurrentLinkedQueue<FloatArray>()
    const val EV_SPLASH = 1f; const val EV_IMPACT = 2f; const val EV_SCRAPE = 3f; const val EV_DOCK = 4f; const val EV_DEPART = 5f; const val EV_THUNDER = 6f
    /** a wave slapping your hull (strength = vertical speed, m/s) */
    const val EV_SLAP = 7f
    /** a vaporetto's horn at x, y: strength = 1 long blast (a corner), 2 = warning, 3 = angry; kind = boat type */
    const val EV_HORN = 8f
    /** a vaporetto's wake reaching you: a short train of slaps */
    const val EV_WAKE = 9f
    /** a gull calling at x, y (the birds you see) */
    const val EV_GULL = 10f
    const val EV_SWALLOW = 24f
    const val EV_EXPLODE = 25f; const val EV_GLASS = 26f; const val EV_CRASH = 27f
    /** a button: 1 = tap, 2 = back (lower) - plays even over the menus and pause */
    const val EV_UI = 11f
    const val EV_RAIL = 91f
    /** fuel: 1 s of the pump running (the motor's whine, the fuel gurgling into the tank), sent once a second while
     *  it fills; the low-fuel alarm (a double beep); the engine coughing on the last drops */
    const val EV_PUMP = 28f; const val EV_FUEL_ALARM = 29f; const val EV_COUGH = 30f
    /** the ignition: the key's click in the barrel; the starter motor cranking (and the engine catching) */
    const val EV_KEY = 31f; const val EV_CRANK = 32f
    /** the jobs' sounds: the reel's ratchet, a mooring line thrown and made fast, the oar's stroke and the forcola's creak */
    const val EV_REEL = 33f; const val EV_ROPE = 34f; const val EV_OAR = 35f
    /** the police radio: the squelch opening, a voice you can't make out through the noise, the beep at the end (strength: how long) */
    const val EV_RADIO = 36f
    /** a party's loudspeaker (one turn of its tune, PARTY_S long), the speed gun's beep, the handcuffs */
    const val EV_PARTY = 37f; const val EV_BEEP = 38f; const val EV_CUFFS = 39f; /** another patrol's siren, two notes, SIREN_S long */ const val EV_SIREN = 40f; const val SIREN_S = 1.9f; const val PARTY_S = 3.75f
    /** the armed chase (jobs/ArmedRun), [kind]: 0 your pistol, 1 theirs, 2 slide and magazine, 3 a case on the deck, 4 a round in wood and resin, 5 in the engine, 6 in glass, 7 off a wall, 8 one going by, 9 the engine bursting, 12 the holster, 13 an empty click, 14 into the water */
    const val EV_GUN = 44f
    /** the fisherman's hands: the rod's cork taken hold of, the reel's bail snapping over, the fish laid on the ice */
    /** the rams of the power trim and tilt, half a second at a time: kind + up, - down */ const val EV_RAMS = 45f
    const val EV_GRIP = 41f; const val EV_BAIL = 42f; const val EV_ICE = 43f
    /** a step: [kind] 0 on a deck or a jetty, 1 on stone, 2 inside */ const val EV_STEP = 46f
    /** a cabin's sliding door: [kind] 0 opens, 1 shuts */ const val EV_DOOR = 47f
    /** the races, [kind]: 0 a second of the countdown, 1 go (the horn, the people), 2 through a gate, 3 you finish (strength: how loud they cheer), 4 a few on the bank as you pass, 5 a gate missed */ const val EV_RACE = 48f
    /** a horn, [kind] of boat: 0-3 the ACTV's */ const val HORN_SMALL = 10f; const val HORN_BOAT = 11f
    private fun made(pcm: FloatArray, peak: Float): Clip { var mx = 1e-4f; for (v in pcm) mx = max(mx, abs(v)); return Clip(SR, ShortArray(pcm.size) { (pcm[it] / mx * peak).toInt().toShort() }, IntArray(0)) }
    private var partyClip: Clip? = null
    /** two bars at 128: kick, off-beat bass, a clap, four chords - our own, heard through a small loudspeaker */
    private fun party(): Clip = partyClip ?: run {
        val r = java.util.Random(5); val n = (SR * PARTY_S).toInt(); val b = PARTY_S / 8f; val pcm = ShortArray(n); var hp = 0f; var ph = 0f
        val chords = arrayOf(floatArrayOf(220f, 261.6f, 329.6f), floatArrayOf(174.6f, 220f, 261.6f), floatArrayOf(261.6f, 329.6f, 392f), floatArrayOf(196f, 246.9f, 293.7f))
        for (i in 0 until n) {
            val t = i / SR.toFloat(); val beat = t / b; val q = beat - floor(beat); val s = q * b; val w = r.nextFloat() * 2f - 1f; val ch = chords[(beat / 2f).toInt().coerceIn(0, 3)]
            val f = 46f + 90f * exp(-s * 42f); ph += f / SR; val kick = sin(2 * PI.toFloat() * ph) * exp(-s * 9f) * 0.9f
            val off = if (q >= 0.5f) (q - 0.5f) * b else -1f; val bass = if (off >= 0f) { val z = t * ch[0] * 0.5f; ((z - floor(z)) * 2f - 1f) * exp(-off * 7f) * 0.34f } else 0f
            val clap = if (beat.toInt() % 2 == 1) w * exp(-s * 26f) * 0.35f else 0f; val hat = if (off >= 0f) (w - hp) * exp(-off * 60f) * 0.2f else 0f; hp += (w - hp) * 0.5f
            var pad = 0f; val e = q * 2f; val g = exp(-(e - floor(e)) * 2.2f); for (c in ch) { val z = t * c * 2f; pad += (abs((z - floor(z)) * 2f - 1f) * 2f - 1f) * 0.09f * g }
            pcm[i] = ((kick + bass + clap + hat + pad).coerceIn(-1f, 1f) * 24000f).toInt().toShort()
        }
        Clip(SR, pcm, IntArray(0)).also { partyClip = it }
    }
    /** the soft "plop" of a menu button */
    fun ui(back: Boolean = false) = event(EV_UI, if (back) 2f else 1f)

    /** one-shot sound at a world position (NaN = at the player): type, strength, x, y, kind (what was hit / boat type) */
    /** whoever passes on what is heard (jobs/CrewLink) */ @Volatile var ear: ((FloatArray) -> Unit)? = null
    fun event(type: Float, strength: Float, x: Float = Float.NaN, y: Float = Float.NaN, kind: Float = 0f) {
        val e = floatArrayOf(type, strength, x, y, kind); ear?.invoke(e); if (events.size < 48) events.add(e)
    }

    private var thread: Thread? = null
    private var appCtx: Context? = null
    fun start(ctx: Context? = null) {
        if (ctx != null) appCtx = ctx.applicationContext
        if (thread != null) return
        running = true
        thread = Thread({ try { if (bank.isEmpty()) appCtx?.let { loadBank(it) }; loop() } catch (_: Throwable) { } }, "audio").apply { priority = Thread.MAX_PRIORITY - 1; isDaemon = true; start() }
    }
    fun stop() { running = false; thread?.join(300); thread = null }

    // ================================================================ the sound bank
    private const val SR = 24000
    private const val N = 512
    private class Clip(val sr: Int, val pcm: ShortArray, val marks: IntArray) { val n = pcm.size; val step = sr / SR.toFloat() }

    // ---- the files. What the city always needs is read when the sound starts; a motor's recordings when that motor is first near, on a
    //      thread of their own, and let go when it has not been heard for two minutes
    @Volatile private var bank: Map<String, Clip> = emptyMap(); @Volatile private var plain: Map<String, SoundPack.Sound> = emptyMap()
    private fun loadBank(c: Context) {
        val m = HashMap<String, Clip>(); val q = HashMap<String, SoundPack.Sound>()
        for (f in arrayOf("sfx.bank", "police.bank", "town/town.bank", "rail/rail.bank", "audio/effetti.pack")) try { for (s in SoundPack.read(c.assets.open(f).use { it.readBytes() })) { m[s.name] = Clip(s.sr, s.pcm, s.marks); q[s.name] = s } } catch (_: Throwable) { }
        plain = q; bank = m; com.blazebaal.venice.core.StationSound.recorded = { n -> plain[n]?.takeIf { it.sr == SR }?.pcm }
    }
    /** (for the tests: motors are read at once, on the spot) */ @JvmField @Volatile var loadNow = false
    private class Fleet { @Volatile var set: Motors.Set? = null; @Volatile var asked = false; @Volatile var used = 0L; @Volatile var extra: Map<String, SoundPack.Sound> = emptyMap() }
    private val fleet = Array(Motors.kinds.size) { Fleet() }
    private val loader by lazy { java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "audio-motors").apply { isDaemon = true; priority = Thread.MIN_PRIORITY + 1 } } }
    private val packs = HashMap<String, java.lang.ref.WeakReference<Map<String, SoundPack.Sound>>>()
    private fun readMotor(id: Int) { val f = fleet[id]; try { val k = Motors.kind(id); val all = HashMap<String, SoundPack.Sound>(); val c = appCtx
        if (c != null) for (p in k.packs) { val m = packs[p]?.get() ?: SoundPack.read(c.assets.open("audio/motor_$p.pack").use { it.readBytes() }).associateBy { it.name }.also { packs[p] = java.lang.ref.WeakReference(it) }; all.putAll(m) }
        f.extra = all; f.set = Motors.make(k) { all[it] } } catch (_: Throwable) { } }
    /** the recordings of a motor, null while they are being read */
    private fun motorOf(id: Int, now: Long): Motors.Set? { val f = fleet[id]; f.used = now; f.set?.let { return it }; if (!f.asked) { f.asked = true; if (loadNow) readMotor(id) else loader.execute { readMotor(id) } }; return f.set }
    private var swept = 0L
    private fun sweep(now: Long) { if (now - swept < 10_000L) return; swept = now; for (f in fleet) if (f.set != null && now - f.used > 120_000L) { f.set = null; f.extra = emptyMap(); f.asked = false } }
    private fun clip(name: String): Clip? = bank[name]
    /** one of name0, name1 ... at random */
    private fun pick(prefix: String, count: Int): Clip? = bank[prefix + rnd.nextInt(count)] ?: bank[prefix + "0"]

    private val rnd = java.util.Random(7)
    private fun noise() = rnd.nextFloat() * 2f - 1f
    private fun rr(a: Float, b: Float) = a + (b - a) * rnd.nextFloat()

    private class OnePole { var z = 0f; fun lp(x: Float, a: Float): Float { z += (x - z) * a; return z } }
    /** one-pole low-pass coefficient for a cutoff (table: no exp() per sample) */
    private val COEF = FloatArray(1601) { (1f - exp(-2f * PI.toFloat() * (it * 10f) / SR)).coerceIn(0.0001f, 1f) }
    private fun coef(fc: Float): Float = COEF[(fc * 0.1f).toInt().coerceIn(0, 1600)]
    /** Hann window for the engine grains */
    private val WIN = FloatArray(1024) { sin(PI * it / 1023.0).pow(2.0).toFloat() }

    /** a looping recording read at a variable rate (loops were crossfaded seamless offline) */
    private class Loop(val c: Clip, start: Double) {
        var pos = start * c.n
        fun next(rate: Float): Float {
            val i = pos.toInt(); val f = (pos - i).toFloat()
            val a = c.pcm[i].toFloat(); val b = c.pcm[if (i + 1 >= c.n) 0 else i + 1].toFloat()
            pos += rate * c.step
            if (pos >= c.n) pos -= c.n
            return (a + (b - a) * f) * (1f / 32768f)
        }
    }
    private fun loopOf(name: String): Loop? = clip(name)?.let { Loop(it, rnd.nextDouble()) }

    // ================================================================ what moves: sirens, the helicopter
    private class Mover(val id: Int, val kind: Float) {
        var d = -1f; var v = 0f; var rate = 1f; var rateTo = 1f; var env = 0f; var seen = true
        var gl = 0f; var gr = 0f; var tl = 0f; var tr = 0f; var send = 0f; var a = 1f; var a2 = 1f; var work = 0.6f; var ga = 0f; var gb = 0f; var gc = 0f
        val lp = OnePole(); val lp2 = OnePole(); val lq = OnePole(); var x: Loop? = null; var y: Loop? = null; var z: Loop? = null
    }
    private val moving = ArrayList<Mover>()
    private fun moveBlock(dt: Float) {
        val now = movers
        for (m in moving) m.seen = false
        for (q in now) {
            val id = q[0].toInt(); val m = moving.firstOrNull { it.id == id && it.kind == q[1] } ?: run {
                if (moving.size >= 4) null else Mover(id, q[1]).also { n -> if (n.kind == MOVE_SIREN) n.x = clip("siren")?.let { Loop(it, if (id == 0) 0.0 else rnd.nextDouble()) } else { n.x = loopOf("rotor"); n.y = loopOf("thump"); n.z = loopOf("turbine") }; moving.add(n) }
            } ?: continue
            m.seen = true
            val dx = q[2] - lx; val dy = q[3] - ly; val flat = hypot(dx, dy); val d = kotlin.math.sqrt(flat * flat + q[4] * q[4]).coerceAtLeast(1f)
            // the speed it comes or goes at, read off the distance and smoothed: a jump of the camera is not a speed
            if (m.d < 0f) m.d = d
            val v = (d - m.d) / dt; m.d = d; if (abs(v) < 95f) m.v += (v - m.v) * (1f - exp(-dt * 5f)) else m.v *= 0.9f
            m.rateTo = 343f / (343f + m.v)
            val side = if (flat > 0.5f) (dx * sin(lyaw) - dy * cos(lyaw)) / flat * min(1f, flat / 12f) else 0f; val wall = 1f - 0.62f * cabin
            m.work += (q[6] - m.work) * min(1f, dt * 1.5f)
            val g: Float
            if (m.kind == MOVE_SIREN) { g = 0.60f / (1f + (d / 30f).pow(1.25f)) * wall * sirenVol; m.a = coef((13000f / (1f + d / 95f)) * (1f - 0.86f * cabin)); m.send = 0.25f + 0.75f * nearLand }
            else {
                // ahead of it the blades slap, behind it the turbines whine; far off only the thump is left
                val front = if (flat > 1f) -(cos(q[5]) * dx + sin(q[5]) * dy) / flat else 0f
                g = 1.15f * wall * sfxVol; m.a = coef((9500f / (1f + d / 120f)) * (1f - 0.72f * cabin)); m.a2 = coef(700f / (1f + d / 900f))
                m.ga = (0.62f + 0.30f * m.work) / (1f + (d / 62f).pow(1.35f)); m.gb = (0.85f + 0.40f * m.work + 0.35f * max(0f, front)) / (1f + (d / 150f).pow(1.2f)); m.gc = (0.34f - 0.20f * front) / (1f + (d / 45f).pow(1.6f)); m.send = 0.22f + 0.4f * nearLand
            }
            m.tl = (0.5f - 0.40f * side + 0.05f) * g * master; m.tr = (0.5f + 0.40f * side + 0.05f) * g * master
        }
        val it = moving.iterator(); while (it.hasNext()) { val m = it.next(); if (!m.seen && m.env < 0.003f) it.remove() }
    }

    // ================================================================ people speaking (jobs/PoliceVoice)
    /** the radio's and the voices' own volume (Settings) */
    @Volatile var radioVol = 0.9f
    class Speech(val pcm: ShortArray, val gain: Float, val air: Boolean, val loud: Boolean, p: FloatArray?) {
        @Volatile var done = false; @Volatile var x = Float.NaN; @Volatile var y = 0f; @Volatile var z = 1.6f
        internal var i = 0; internal var gl = 0f; internal var gr = 0f; internal var tl = 0f; internal var tr = 0f; internal var a = 1f; internal var send = 0f; private var z1 = 0f; internal fun low(v: Float): Float { z1 += (v - z1) * a; return z1 }; internal var first = true
        init { p?.let { move(it) } }
        fun move(p: FloatArray) { y = p[1]; z = p[2]; x = p[0] }
    }
    @Volatile private var speaker: Speech? = null; private var duck = 0f; private var duckTo = 0f
    fun speech(pcm: ShortArray, gain: Float, air: Boolean, loud: Boolean, at: FloatArray?): Speech { val s = Speech(pcm, gain, air, loud, at); speaker?.done = true; speaker = s; return s }
    fun hushSpeech() { speaker?.done = true }
    private fun speechBlock() {
        Music.master = master; Music.paused = paused || menu; Music.voices = if (duckTo > 0f) 1f else 0f
        val s = speaker; duckTo = if (s != null && !s.done && !menu) (if (s.air) 0.42f else 0.30f) else 0f; if (s == null) return; if (s.done || menu) { speaker = null; s.done = true; return }
        val g = s.gain * master * radioVol
        if (s.x.isNaN()) { s.tl = 0.62f * g; s.tr = 0.62f * g; s.a = 1f; s.send = if (s.air) 0.02f else 0.08f }
        else {
            // somebody there: from where they stand, thinner and duller with the distance; a loudhailer carries, and the houses answer
            val dx = s.x - lx; val dy = s.y - ly; val flat = hypot(dx, dy); val d = kotlin.math.sqrt(flat * flat + s.z * s.z); val side = if (flat > 0.5f) (dx * sin(lyaw) - dy * cos(lyaw)) / flat * min(1f, flat / 6f) else 0f
            val k = (if (s.loud) 1.05f / (1f + (d / 42f).pow(1.2f)) else 1.0f / (1f + (d / 15f).pow(1.6f))) * (1f - (if (s.loud) 0.35f else 0.2f) * cabin); s.a = coef((if (s.loud) 7000f else 10000f) / (1f + d / (if (s.loud) 130f else 55f)) * (1f - 0.6f * cabin)); s.send = if (s.loud) 0.35f + 0.65f * nearLand else 0.15f
            s.tl = (0.62f - 0.42f * side) * g * k; s.tr = (0.62f + 0.42f * side) * g * k
        }
        if (s.first) { s.first = false; s.gl = s.tl; s.gr = s.tr }
    }

    // ================================================================ one-shot voices
    private const val T_CLIP = 0; private const val T_THUD = 1; private const val T_CHURN = 2; private const val T_SUB = 3
    private class Voice(val c: Clip?, val type: Int, val rate: Float, val gain: Float, val pl: Float, val pr: Float,
                        var delay: Int, val lpA: Float, val send: Float, val dur: Float = 0f, val f: Float = 0f, val water: Boolean = false) {
        var pos = 0.0; var dying = 1f; var t = 0f; val lp = OnePole(); val lp2 = OnePole(); var done = false
    }
    private val voices = ArrayList<Voice>()
    private val uiVoices = ArrayList<Voice>()
    /** everything that is started while this is up belongs to the water (its own volumes, never given up for another sound) */ private var wet1 = false
    private const val MOST = 40
    /** room for one more, of this loudness: the faintest of the others fades out in a few milliseconds if it is fainter; false: there is none */
    private fun room(gain: Float): Boolean {
        if (voices.size < MOST) return true; if (voices.size > MOST + 12) return false
        var low: Voice? = null; for (v in voices) if (!v.water && v.dying == 1f && (low == null || v.gain < low.gain)) low = v
        if (low == null || (low.gain >= gain && !wet1)) return wet1; low.dying = 0.999f; return true
    }
    private fun play(c: Clip?, gain: Float, rate: Float = 1f, pan: FloatArray = CENTRE, delay: Float = 0f, lp: Float = 20000f, send: Float = 0.3f, dur: Float = 0f, from: Float = 0f) {
        if (c == null || gain < 0.002f || !room(gain * pan[2])) return
        // the same sound twice at the same instant is only louder: two at most
        if (!wet1 && delay == 0f) { var same = 0; for (v in voices) if (v.c === c && v.delay == 0 && v.t < 0.02f) same++; if (same >= 2) return }
        voices.add(Voice(c, T_CLIP, rate, gain * pan[2], pan[0], pan[1], (delay * SR).toInt(), coef(lp), send, dur, 0f, wet1).also { if (from > 0f) it.pos = (from * c.sr).toDouble().coerceAtMost(c.n * 0.9) })
    }
    private fun synth(type: Int, gain: Float, dur: Float, pan: FloatArray = CENTRE, delay: Float = 0f, f: Float = 0f, send: Float = 0.3f) {
        if (gain < 0.002f || !room(gain * pan[2])) return
        voices.add(Voice(null, type, 1f, gain * pan[2], pan[0], pan[1], (delay * SR).toInt(), 1f, send, dur, f, wet1))
    }
    private val CENTRE = floatArrayOf(0.55f, 0.55f, 1f)

    /** a ship's horn: the recorded attack, a sustain held as long as wanted (two read heads crossfading over its steady part), a smooth
     *  release; darker with distance */
    private class Horn(val c: Clip, val rate: Float, val gain: Float, val pl: Float, val pr: Float, var delay: Int, val hold: Float, val lpA: Float) {
        val s0 = c.marks[0].toDouble(); val s1 = c.marks[1].toDouble(); val half = (s1 - s0) / 2.0
        var a = 0.0; var b = -1.0; var held = 0f; var done = false; var env = 0f
        val lp = OnePole(); val lp2 = OnePole()
        fun next(): Float {
            if (delay > 0) { delay--; return 0f }
            val st = rate * c.step
            held += 1f / SR
            // attack 30 ms, release 220 ms (instead of the recording's own tail)
            env = if (held < hold) min(1f, env + 1f / (0.03f * SR)) else env * 0.99981f
            if (held >= hold && env < 0.002f) { done = true; return 0f }
            var out = at(a)
            if (b >= 0.0) {
                val w = ((b - s0) / half).toFloat().coerceIn(0f, 1f)
                out = out * cos(w * 1.5708f) + at(b) * sin(w * 1.5708f)
                b += st
                if (w >= 1f) { a = b; b = -1.0 }
            } else if (a >= s1 - half) b = s0                    // keep looping the steady part through the release
            a += st
            if (a >= c.n - 2) a = s0
            return lp2.lp(lp.lp(out, lpA), lpA) * gain * env
        }
        private fun at(p: Double): Float { val i = p.toInt().coerceIn(0, c.n - 2); val f = (p - i).toFloat(); return (c.pcm[i] + (c.pcm[i + 1] - c.pcm[i]) * f) / 32768f }
    }
    private val horns = ArrayList<Horn>()

    // ================================================================ your motor
    private var mine: Motors.Voice? = null; private var mineId = -1; private val ask = Motors.Ask(); private val eb = FloatArray(N)
    /** revs a minute of your motor now, as heard (for the dials and the tests) */ @Volatile var revs = 0f; private set
    private val cabLp = OnePole(); private val cabLp2 = OnePole(); private val noCab = OnePole(); private val oldEng = arrayOfNulls<Motors.Voice>(1); private var oldG = 0f; private val oldBuf = FloatArray(N)
    // the walls answer the motor: what it sends off comes back from each side after as long as the sound takes there and back
    private val wl = FloatArray(8192); private var wlAt = 0; private var tapL = 400f; private var tapR = 400f; private var gL = 0f; private var gR = 0f; private val tl = OnePole(); private val tr = OnePole()
    // under a vault it rings: four short lines feeding each other
    private val vb = arrayOf(FloatArray(223), FloatArray(331), FloatArray(457), FloatArray(613)); private val vi = IntArray(4); private var vK = 0f; private val vLp = Array(4) { OnePole() }

    // water + ambience beds
    private var bow: Loop? = null; private var hullLap: Loop? = null; private var lap: Loop? = null; private var gurgle: Loop? = null
    private var rainL: Loop? = null; private var windL: Loop? = null
    private val rushHp = OnePole(); private val rushLp = OnePole(); private val bowLp = OnePole(); private val windLp = OnePole(); private val rainLp = OnePole()
    private var slapT = 1f; private var wakeLeft = 0; private var wakeT = 0f; private var wakeS = 0f; private var wingT = 30f
    private var creakT = 2f; private var farGullT = 10f; private var ternT = 30f
    private var bladePh = 0.0; private val chopLp = OnePole(); private val gurgleLp = OnePole()

    // ACTV boats: one voice per boat (by id), fading in/out as boats come and go
    private class BoatVoice(val id: Int, val motor: Int, val wash: Loop?, val base: Float) {
        var core: Motors.Core? = null; val buf = FloatArray(N); var rpm = 0f; var idle = 700f; var top = 3000f; var twin = false; var way = 0f; var tune = 1f
        var g = 0f; var tg = 0f; var pl = 0.5f; var pr = 0.5f
        var washG = 0f; var tWash = 0f; var fc = 0.2f; var tFc = 0.2f; var dPrev = -1f; var dop = 1f; var seen = true
        val lp = OnePole(); val lp2 = OnePole()
    }
    private const val NEAR = 7
    private val boatVoices = HashMap<Int, BoatVoice>()
    /** same voices as a list: the sample loop walks it 24,000x/s and a HashMap iterator per sample is garbage */
    private val boatVoiceList = ArrayList<BoatVoice>()
    private val nearBoats = arrayOfNulls<FloatArray>(NEAR); private val nearD2 = FloatArray(NEAR)

    // canal echo (ping-pong)
    private val dlL = FloatArray(8192); private val dlR = FloatArray(8192); private var dlPos = 0
    private val echoLpL = OnePole(); private val echoLpR = OnePole()

    // bells: the hour struck on a big bell; at noon the whole city rings (several peals, near and far)
    private var bellsLeft = 0; private var bellT = 0f; private var lastBellHour = -1; private var bellClockT = 0f
    private class Peal(val l: Loop, val rate: Float, val gain: Float, val pl: Float, val pr: Float, val lpA: Float, var delay: Int) { var t = 0f; val lp = OnePole() }
    private val peals = ArrayList<Peal>()
    private const val PEAL_LEN = 75f
    private var fade = 0f

    private fun loop() {
        val minBuf = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(SR).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(max(minBuf, N * 4 * 4)).setTransferMode(AudioTrack.MODE_STREAM).build()
        track.play()
        if (bow == null) {
            rnd.nextDouble(); bow = loopOf("bow"); hullLap = loopOf("hlap"); lap = loopOf("plap") ?: loopOf("lap"); gurgle = loopOf("bubbles")
            rainL = loopOf("rain"); windL = loopOf("wind"); sirenL = clip("x_sir_amb")?.let { Loop(it, 0.0) }
            for ((k, q) in arrayOf("talk", "cafe", "talk", "steps").withIndex()) townL[k] = loopOf(q); calls = (0 until 40).count { clip("call$it") != null }; says = (0 until 40).count { clip("say$it") != null }
        }
        val out = ShortArray(N * 2)
        val l = FloatArray(N); val r = FloatArray(N)
        try {
            while (running) {
                val t0 = System.nanoTime()
                // an error in one block costs that block, never the sound of the rest of the game
                try { renderBlock(l, r); level(l, r) } catch (e: Throwable) { faults++; if (faults <= 5) android.util.Log.e("Venice", "AUDIO block", e); java.util.Arrays.fill(l, 0f); java.util.Arrays.fill(r, 0f); voices.clear(); horns.clear(); boatVoices.clear(); boatVoiceList.clear(); wet1 = false; mine = null; oldEng[0] = null }
                work += System.nanoTime() - t0; if (++blocks >= 470) { load = work / (blocks * N * 1e9f / SR); android.util.Log.w("VenicePerf", "AUDIO sounds %d, motor %s %d rpm, boats %d, voices %d, mixer %.1f%% of a core, faults %d".format(bank.size, mine?.set?.kind?.label ?: "-", revs.toInt(), boatVoiceList.size, voices.size, load * 100f, faults)); blocks = 0; work = 0L }
                for (i in 0 until N) {
                    out[i * 2] = (soft(l[i]) * 30000f).toInt().toShort()
                    out[i * 2 + 1] = (soft(r[i]) * 30000f).toInt().toShort()
                }
                track.write(out, 0, out.size)
            }
        } finally { track.stop(); track.release() }
    }

    /** what the mixer costs, share of one core, over the last ten seconds */ @Volatile var load = 0f; private set
    private var work = 0L; private var blocks = 0; private var faults = 0
    private var keep = 1f
    /** the sum brought down when it would go over, a whole block at once and gently, and let up again over a third of a second: a
     *  crash, a siren and a helicopter together stay clean, and what is quieter than that is not touched at all */
    private fun level(l: FloatArray, r: FloatArray) {
        var pk = 0f; for (i in 0 until N) { pk = max(pk, max(abs(l[i]), abs(r[i]))) }
        val to = if (pk * keep > 0.80f) 0.80f / pk else min(1f, keep + (1f - keep) * 0.06f); if (to >= 0.9999f && keep >= 0.9999f) { keep = 1f; return }
        val d = (to - keep) / 96f; var g = keep; for (i in 0 until N) { if (i < 96) g += d; l[i] *= g; r[i] *= g }; keep = to
    }
    /** gentle limiter: linear up to 0.6, then a smooth knee into +-1 */
    private fun soft(x: Float): Float { val a = abs(x); if (a < 0.6f) return x; val y = 0.6f + 0.4f * tanh((a - 0.6f) / 0.4f); return if (x < 0) -y else y }
    private fun tanh(x: Float): Float { val e = exp(2f * x.coerceIn(-10f, 10f)); return (e - 1f) / (e + 1f) }

    // ================================================================ events
    private fun handle(e: FloatArray) {
        val type = e[0]; val s = e[1]
        val p = pan(e[2], e[3])
        if (type == EV_UI) {
            // the menus' click (on its own bus, never faded out), the sound picked in Settings > Audio; going back plays it a step lower
            val style = com.blazebaal.venice.ui.Settings.clickSound
            if (style == 0) return
            val c = clip("x_ui$style") ?: return
            val g = 0.5f * com.blazebaal.venice.ui.Settings.volUi
            if (uiVoices.size < 6 && g > 0.001f) uiVoices.add(Voice(c, T_CLIP, if (s > 1.5f) 0.75f else 1f, g, 0.55f, 0.55f, 0, coef(12000f), 0f))
            return
        }
        if (menu && type != EV_THUNDER) return                       // nothing of the world while on the menu
        wet1 = type == EV_SPLASH || type == EV_SLAP                    // the water's, as they are
        when (type) {
            EV_RAIL -> if (!paused && !room) {
                val kind=e[4].toInt()
                play(clip("rail$kind"),s*ambienceVol,pan=p,send=if (kind<6) .55f else .2f)
            }
            EV_SPLASH -> {                                  // landing after a jump
                val g = min(1f, s / 5f)
                play(pick("splash", 4), 0.75f * g, rr(0.85f, 1.1f), p, lp = 3000f + 5000f * g)
                play(pick("slap", 5), 0.6f * g, rr(0.6f, 0.8f), p, lp = 1200f)
                synth(T_THUD, 0.35f * g, 0.5f, p, f = 50f)
            }
            EV_SLAP -> {                                    // the hull meeting a wave
                val g = (s / 0.6f).coerceIn(0.05f, 1f)
                play(pick("hslap", 5) ?: pick("slap", 5), (0.2f + 0.55f * g), rr(0.8f, 1.05f), p, lp = 1500f + 3000f * g, send = 0.15f)
                if (g > 0.5f) synth(T_THUD, 0.12f * g, 0.25f, p, f = 70f)
            }
            EV_WAKE -> { wakeLeft = 3 + rnd.nextInt(3); wakeS = s.coerceIn(0.1f, 1.5f); wakeT = 0f }
            EV_IMPACT -> impact(s, e[4].toInt(), p)
            EV_SCRAPE -> {
                play(clip("scrape"), 0.34f, rr(0.75f, 0.95f), p, lp = 4200f)
                play(clip("scrape"), 0.20f, rr(0.5f, 0.6f), p, 0.05f, lp = 1800f)
            }
            EV_DOCK -> {
                // reverse churn, the bump against the pontoon, the rope made fast, the gangway gate
                synth(T_CHURN, 0.55f, 3.0f, p)
                play(clip("bump"), 0.6f, 0.55f, p, 1.6f, lp = 1100f, send = 0.5f)
                play(clip("metal0"), 0.35f, 0.5f, p, 1.62f, lp = 1400f, send = 0.5f)
                synth(T_THUD, 0.4f, 0.8f, p, 1.6f, f = 45f)
                play(pick("creak", 2), 0.3f, rr(0.75f, 0.9f), p, 2.1f, send = 0.4f)
                play(pick("clank", 2), 0.3f, rr(0.85f, 1f), p, 2.7f, lp = 6000f, send = 0.5f)
                play(pick("chain", 2), 0.15f, rr(0.9f, 1.05f), p, 3.0f, lp = 5000f)
            }
            EV_DEPART -> {
                play(pick("clank", 2), 0.3f, rr(0.85f, 1f), p, 0f, lp = 6000f, send = 0.5f)
                play(pick("creak", 2), 0.25f, rr(0.75f, 0.9f), p, 0.3f, send = 0.4f)
                synth(T_CHURN, 0.6f, 3.5f, p, 0.4f, f = 1f)
            }
            EV_HORN -> horn(s.toInt(), e[4].toInt(), e[2], e[3])
            EV_GULL -> {
                val pg = pan(e[2], e[3]).let { floatArrayOf(it[0], it[1], (1f / (1f + (hypotL(e[2], e[3]) / 35f).pow(2f))).coerceAtMost(1f)) }
                play(pick("gull", 6), 0.5f * pg[2] * max(0.3f, s), rr(0.92f, 1.08f), pg, lp = 9000f, send = 0.5f)
            }
            EV_SWALLOW -> {
                val pg = pan(e[2], e[3]).let { floatArrayOf(it[0], it[1], (1f / (1f + (hypotL(e[2], e[3]) / 40f).pow(2f))).coerceAtMost(1f)) }
                play(if (rnd.nextInt(4) == 0) clip("x_swift0") else pick("x_swallow", 3), 0.30f * pg[2] * max(0.3f, s), rr(0.94f, 1.06f), pg, lp = 12000f, send = 0.45f, dur = rr(0.7f, 1.8f), from = rr(0f, 0.6f))
            }
            EV_EXPLODE -> {
                val pg = pan(e[2], e[3])
                val w = floatArrayOf(pg[0], pg[1], 1f); play(clip("x_boom2"), 1.0f, 1f, w, lp = 9000f, send = 0.75f); play(clip("burst"), 0.55f, rr(0.85f, 0.95f), w, lp = 12000f, send = 0.7f); play(clip("blast"), 0.5f, 0.8f, w, 0.05f, lp = 6000f, send = 0.8f)
                for (k in 0..2) play(clip("debris$k"), 0.32f, rr(0.85f, 1.05f), floatArrayOf(rr(0.3f, 0.8f), rr(0.3f, 0.8f), 1f), 0.7f + 0.4f * k, lp = 9000f, send = 0.4f)
            }
            EV_CRASH -> {   // the hull caving in: planks and resin, the metal, things flying; then the petrol catching
                val pg = pan(e[2], e[3]); val w = floatArrayOf(pg[0], pg[1], 1f); val g = max(0.35f, min(1f, s))
                play(clip("x_timber"), 0.75f * g, rr(0.95f, 1.05f), w, lp = 7000f, send = 0.5f); play(clip("wood0"), 0.8f * g, rr(0.55f, 0.65f), w, lp = 4000f); play(clip("metal0"), 0.55f * g, rr(0.5f, 0.6f), w, 0.02f, lp = 3500f, send = 0.5f); play(pick("hit", 3), 0.6f * g, rr(0.6f, 0.75f), w, 0.03f, lp = 6000f); synth(T_THUD, 0.7f * g, 0.9f, w, f = 42f)
                if (s >= 0.95f) { play(clip("x_boom2"), 0.8f, 0.82f, w, 0.55f, lp = 5000f, send = 0.6f); for (k in 0..2) play(clip("debris$k"), 0.35f, rr(0.85f, 1.05f), w, 0.4f + 0.35f * k, send = 0.4f) }
            }
            EV_GLASS -> { val pg = pan(e[2], e[3]); val w = floatArrayOf(pg[0], pg[1], 1f); play(pick("x_glass", 2), 0.6f, rr(0.95f, 1.05f), w, lp = 16000f, send = 0.35f); play(clip("pane"), 0.4f, rr(0.95f, 1.05f), w, lp = 16000f, send = 0.35f) }
            // the station's pump, filling (once a second, each overlapping the next); [kind] 1: a crane's hydraulics, 2: the nozzle put back
            EV_PUMP -> if (e[4] == 2f) play(clip("x_nozzle"), 0.5f, 1f, CENTRE, send = 0.1f) else if (e[4] == 1f) play(clip("x_whine"), 0.5f * s, 0.82f, p, lp = 5000f, send = 0.15f, dur = 0.78f, from = rr(0f, 2f)) else play(pick("x_pump", 3), 0.42f * max(0.3f, s), 1f, CENTRE, lp = 12000f, send = 0.15f)
            EV_FUEL_ALARM -> play(clip("x_alarm"), 0.30f * max(0.3f, s), 1f, CENTRE, lp = 16000f, send = 0.05f)
            EV_COUGH -> { play(pick("x_cough", 3), 0.42f * max(0.3f, s), rr(0.9f, 1.2f), CENTRE, lp = 6000f, send = 0.2f); if (rnd.nextFloat() < 0.4f) play(pick("x_pop", 2), 0.22f * s, rr(0.9f, 1.2f), CENTRE, rr(0.2f, 0.5f), send = 0.3f) }
            EV_KEY -> play(pick("x_key", 3), 0.42f * min(1f, 0.45f + 0.55f * s), rr(0.93f, 1.07f), CENTRE, lp = 16000f, send = 0.05f)
            EV_REEL -> play(pick("x_reel", 4), 0.22f * s, rr(0.92f, 1.06f), p, lp = 12000f, send = 0.05f)
            EV_GRIP -> play(pick("x_grip", 2), 0.24f * s, rr(0.92f, 1.08f), p, lp = 7000f, send = 0.08f)
            EV_BAIL -> { play(clip("x_bail0"), 0.38f * s, rr(1.05f, 1.15f), p, lp = 14000f, send = 0.08f); play(clip("x_reel0"), 0.10f * s, 1.1f, p, 0.03f, dur = 0.06f) }
            EV_ICE -> { play(pick("x_ice", 3), 0.42f * s, rr(0.93f, 1.07f), p, lp = 12000f, send = 0.12f, dur = 0.95f); synth(T_THUD, 0.18f * s, 0.2f, p, f = 85f) }
            EV_ROPE -> { play(pick("x_rope", 4), 0.42f * s, rr(0.95f, 1.08f), p, send = 0.3f, dur = 1.3f); play(pick("clank", 2), 0.13f * s, rr(1.2f, 1.4f), p, 0.6f, lp = 4000f, send = 0.3f) }
            EV_OAR -> { play(pick("x_oar", 3), 0.40f * s, rr(0.94f, 1.06f), p, lp = 7000f, send = 0.4f); play(pick("creak", 2), 0.18f * s, rr(0.8f, 0.95f), p, 0.08f, send = 0.4f) }
            EV_STEP -> play(when (e[4].toInt()) { 0 -> pick("x_deck", 5); 1 -> pick("x_step_hard", 4); else -> pick("x_step_soft", 4) }, 0.26f * s, rr(0.92f, 1.08f), p, lp = 8000f, send = 0.15f)
            EV_DOOR -> play(clip(if (e[4] == 0f) "x_cabdoor1" else "x_cabdoor0"), 0.40f * s, rr(0.96f, 1.04f), p, lp = 9000f, send = 0.1f)
            EV_RACE -> when (e[4].toInt()) {
                0 -> play(clip("x_beep"), 0.42f * s, 0.5f, CENTRE, send = 0.1f)
                1 -> { play(clip("x_airhorn"), 0.55f * s, 1f, p, send = 0.7f); play(pick("x_cheer", 2), 0.40f * s, rr(0.97f, 1.03f), p, 0.35f, lp = 9000f, send = 0.5f) }
                2 -> play(clip("x_ui3"), 0.40f * s, rr(1.10f, 1.14f), CENTRE, send = 0.15f)
                3 -> { play(clip("x_airhorn"), 0.45f, 1.12f, p, send = 0.6f, dur = 0.5f); play(clip("x_cheer0"), 0.35f + 0.35f * s, rr(0.97f, 1.03f), p, 0.1f, lp = 10000f, send = 0.5f); play(clip("x_cheer1"), 0.30f + 0.35f * s, rr(0.97f, 1.03f), p, 0.5f, lp = 10000f, send = 0.5f) }
                4 -> play(pick("x_cheer", 2), 0.38f * s * p[2], rr(0.95f, 1.05f), floatArrayOf(p[0], p[1], 1f), lp = 7000f, send = 0.5f, dur = 2.6f)
                else -> play(clip("x_alarm"), 0.32f * s, 0.7f, CENTRE, send = 0.05f, dur = 0.42f)
            }
            EV_GUN -> {
                val far = if (e[2].isNaN()) 0f else hypotL(e[2], e[3]); val q = if (e[2].isNaN()) CENTRE else floatArrayOf(p[0], p[1], 1f); val near = 1f / (1f + (far / 28f).pow(1.3f)); val dull = 14000f / (1f + far / 60f)
                when (e[4].toInt()) {
                    0 -> { play(pick("pistol", 4), 1.15f, rr(0.97f, 1.03f), CENTRE, lp = 16000f, send = 0.55f + 0.45f * nearLand); synth(T_THUD, 0.4f, 0.16f, CENTRE, f = 95f); play(pick("casing", 3), 0.16f, rr(0.95f, 1.08f), CENTRE, 0.42f + 0.12f * rnd.nextFloat(), send = 0.1f) }
                    24, 25 -> { val t = far / 343f; val big = e[4] > 24.5f; play(pick("pistol", 4), (if (big) 1.15f else 0.9f) / (1f + far / 45f), if (big) rr(0.70f, 0.75f) else rr(1.08f, 1.16f), q, t, lp = dull, send = 0.65f); if (big || far > 40f) play(pick("gunfar", 2), 0.5f * (if (big) 1f else min(1f, far / 90f)), rr(0.9f, 1.02f), q, t + 0.03f, lp = 6500f, send = 0.8f) }      // a colleague's carbine, his precision rifle
                    1 -> { val t = far / 343f; play(pick("pistol", 4), 1.0f / (1f + far / 45f), rr(0.88f, 0.94f), q, t, lp = dull, send = 0.6f); if (far > 40f) play(pick("gunfar", 2), 0.5f * min(1f, far / 90f), rr(0.95f, 1.05f), q, t + 0.02f, lp = 6000f, send = 0.7f) }
                    2 -> play(pick("slide", 4), 0.45f * s, rr(0.95f, 1.05f), CENTRE, lp = 14000f, send = 0.08f)
                    3 -> play(pick("casing", 3), 0.2f * s, rr(0.95f, 1.1f), q, send = 0.1f)
                    // where a round goes in: a hull of resin, hollow; metal rings; a pane; stone chips and sometimes sends it on; a pole or a wooden boat cracks; a person: dull, nothing more
                    4 -> { val t = far / 343f; play(pick("hit", 3), 0.80f * near, rr(0.84f, 0.96f), q, t, lp = dull * 0.8f, send = 0.30f); play(pick("wood", 4), 0.34f * near, rr(1.25f, 1.5f), q, t + 0.004f, lp = min(dull, 3200f), send = 0.2f); synth(T_THUD, 0.26f * near, 0.09f, q, t, f = rr(150f, 185f)) }
                    15 -> { val t = far / 343f; play(pick("wood", 4), 0.95f * near, rr(1.55f, 1.9f), q, t, lp = min(dull, 7500f), send = 0.35f); play(clip("x_timber"), 0.42f * near, rr(1.7f, 2.0f), q, t + 0.006f, lp = min(dull, 9000f), send = 0.3f, dur = 0.28f) }
                    16 -> { val t = far / 343f; synth(T_THUD, 0.55f * near, 0.10f, q, t, f = rr(98f, 118f)); play(pick("hit", 3), 0.34f * near, rr(0.52f, 0.6f), q, t, lp = 900f, send = 0.08f) }
                    5 -> { play(pick("clang", 2), 1.0f * near, rr(0.92f, 1.22f), q, far / 343f, lp = dull, send = 0.45f); play(pick("hit", 3), 0.35f * near, 1.2f, q, far / 343f, lp = dull) }
                    6 -> { play(clip("pane"), 0.8f * near, rr(1.0f, 1.18f), q, far / 343f, lp = dull, send = 0.35f); play(pick("x_glass", 2), 0.22f * near, rr(1.5f, 1.8f), q, far / 343f + 0.01f, lp = dull, send = 0.2f, dur = 0.22f) }
                    17 -> play(pick("x_glass", 2), 0.16f * s * near, rr(1.7f, 2.4f), q, far / 343f, lp = dull, send = 0.15f, dur = 0.16f)      // a splinter of it lands on the deck
                    18 -> { play(pick("x_glass", 2), 0.95f, rr(0.92f, 1.0f), q, lp = 16000f, send = 0.3f); play(clip("pane"), 0.7f, rr(0.85f, 0.95f), q, 0.02f, lp = 16000f, send = 0.3f) }      // the windscreen goes
                    7 -> { if (rnd.nextFloat() < 0.45f) play(pick("ricochet", 3), 0.55f * near, rr(0.9f, 1.15f), q, far / 343f + 0.01f, lp = dull, send = 0.6f); play(pick("debris", 3), 0.32f * near, rr(1.7f, 2.1f), q, far / 343f + 0.02f, lp = dull, send = 0.35f, dur = 0.35f); play(pick("hit", 3), 0.75f * near, rr(1.15f, 1.35f), q, far / 343f, lp = dull) }
                    8 -> play(pick("whizz", 2), 0.75f, rr(0.9f, 1.15f), q, lp = 14000f, send = 0.15f)
                    9 -> { val t = far / 343f; val g = 1f / (1f + far / 120f); play(clip("burst"), 1.2f * g, 1f, q, t, lp = 15000f, send = 0.8f); play(clip("blast"), 1.1f * g, 1f, q, t, lp = 12000f, send = 0.9f); play(clip("boomfar"), 0.7f * g, 1f, q, t + 0.12f, lp = 5000f, send = 0.9f); for (k in 0..2) play(clip("debris$k"), 0.5f * near, rr(0.9f, 1.1f), q, t + 0.5f + 0.35f * k, lp = dull, send = 0.4f); play(clip("hiss"), 0.55f * near, 1f, q, t + 0.9f, lp = dull, send = 0.2f); synth(T_THUD, 0.8f * g, 0.9f, q, t, f = 42f) }
                    // the carbine: shorter and higher; the precision rifle: deep, the houses answer, then its bolt; with a silencer: the bolt and a cough
                    20 -> { play(pick("pistol", 4), 0.92f, rr(1.10f, 1.18f), CENTRE, lp = 15000f, send = 0.42f + 0.4f * nearLand); synth(T_THUD, 0.32f, 0.11f, CENTRE, f = 118f); play(pick("casing", 3), 0.12f, rr(1.0f, 1.12f), CENTRE, 0.40f + 0.12f * rnd.nextFloat(), send = 0.1f) }
                    21 -> { play(pick("pistol", 4), 1.2f, rr(0.70f, 0.75f), CENTRE, lp = 16000f, send = 0.7f + 0.3f * nearLand); play(pick("gunfar", 2), 0.55f, rr(0.86f, 0.94f), CENTRE, 0.05f, lp = 7000f, send = 0.9f); synth(T_THUD, 0.6f, 0.28f, CENTRE, f = 62f); play(pick("slide", 4), 0.42f, rr(0.84f, 0.9f), CENTRE, 0.46f, lp = 13000f, send = 0.1f); play(pick("slide", 4), 0.46f, rr(0.92f, 0.98f), CENTRE, 0.95f, lp = 13000f, send = 0.1f); play(pick("casing", 3), 0.18f, rr(0.82f, 0.9f), CENTRE, 1.05f, send = 0.1f) }
                    22, 23 -> { val k = if (e[4] > 22.5f) 0.8f else 1f; play(pick("pistol", 4), 0.34f, rr(0.80f, 0.86f) * k, CENTRE, lp = 1900f, send = 0.10f); play(pick("slide", 4), 0.30f, rr(1.1f, 1.2f), CENTRE, 0.015f, lp = 12000f, send = 0.05f); play(pick("casing", 3), 0.16f, rr(0.95f, 1.08f), CENTRE, 0.42f, send = 0.1f); if (k < 1f) { play(pick("slide", 4), 0.42f, 0.87f, CENTRE, 0.46f, lp = 13000f, send = 0.1f); play(pick("slide", 4), 0.46f, 0.95f, CENTRE, 0.95f, lp = 13000f, send = 0.1f) } }
                    12 -> play(clip("holster"), 0.5f * s, rr(0.95f, 1.05f), CENTRE, send = 0.05f)
                    13 -> play(clip("x_key2"), 0.5f * s, 1.5f, CENTRE, lp = 12000f, send = 0.04f)
                    14 -> { play(pick("splash", 4), 0.35f * near, rr(1.4f, 1.8f), q, far / 343f, lp = dull, send = 0.3f) }
                }
            }
            EV_RADIO -> { val d = 0.55f + 0.5f * min(1f, s); play(clip("x_squelch"), 0.22f, 1f, CENTRE, lp = 5200f, send = 0.02f, dur = 0.12f); play(clip("x_static"), 0.16f, 1f, CENTRE, 0.04f, lp = 4200f, send = 0.02f, dur = d + 0.15f, from = rr(0f, 3f)); play(pick("x_radio", 2), 0.24f * (0.5f + 0.5f * s), rr(0.92f, 1.08f), CENTRE, 0.12f, lp = 3400f, send = 0.02f, dur = d); play(clip("x_squelch"), 0.2f, 1.1f, CENTRE, d + 0.16f, lp = 5200f, send = 0.02f, dur = 0.16f) }
            EV_PARTY -> play(party(), 0.75f * s, 1f, p, lp = 7000f, send = 0.35f)
            EV_SIREN -> { val q = pan(e[2], e[3]); play(clip("x_sir_far"), 0.9f / (1f + hypotL(e[2], e[3]) / 90f), 1f, floatArrayOf(q[0], q[1], 1f), lp = 2600f, send = 0.6f) }
            EV_RAMS -> play(clip("x_whine"), 0.22f * s, if (e[4] > 0f) 0.97f else 1.10f, CENTRE, lp = 5200f, send = 0.05f, dur = 0.48f, from = rr(0f, 2.4f))
            EV_BEEP -> play(clip("x_beep"), 0.28f * s, 1f, CENTRE, lp = 12000f, send = 0.02f)
            EV_CUFFS -> { play(clip("x_cuff1"), 0.40f * s, rr(0.97f, 1.03f), p, lp = 14000f, send = 0.1f); play(clip("x_cuff0"), 0.40f * s, rr(0.97f, 1.03f), p, 0.55f, lp = 14000f, send = 0.1f) }
            EV_CRANK -> { val k = Motors.kind(motor); play(clip(k.crank[rnd.nextInt(k.crank.size)]), 0.55f * max(0.3f, s), rr(0.97f, 1.03f), CENTRE, lp = 9000f, send = 0.2f) }
            EV_THUNDER -> thunder()
        }
        wet1 = false
    }

    /** what you hit decides the sound: 0/1 stone fondamenta, 2 pontoon, 3 a vaporetto, 4 a wooden bricola */
    private fun impact(s: Float, kind: Int, p: FloatArray) {
        val g = min(1f, s / 6f).coerceAtLeast(0.15f)
        // your own hull: a hollow fibreglass knock + the boat's mass
        synth(T_THUD, 0.6f * g, 0.6f, p, f = rr(55f, 75f))
        play(pick("wood", 4), 0.35f * g, rr(0.7f, 0.85f), p, lp = 2500f)
        play(pick("slap", 5), 0.3f * g, rr(0.6f, 0.8f), p, lp = 1500f, delay = 0.05f)
        when (kind) {
            2 -> {   // pontoon: a steel box on rubber fenders
                play(clip("metal0"), 0.6f * g, rr(0.6f, 0.75f), p, lp = 2500f, send = 0.6f)
                play(clip("bump"), 0.5f * g, 0.6f, p, lp = 1500f)
                play(pick("creak", 2), 0.2f * g, 0.8f, p, delay = 0.2f)
            }
            3 -> {   // a vaporetto's steel hull: a deep boom and rattle
                play(clip("metal0"), 0.85f * g, rr(0.42f, 0.5f), p, lp = 1800f, send = 0.6f)
                play(pick("metal", 4), 0.45f * g, rr(0.75f, 0.9f), p, delay = 0.03f, send = 0.5f)
                synth(T_THUD, 0.5f * g, 0.9f, p, f = 38f)
            }
            5 -> {   // a moored fibreglass boat: hollow plastic knock, it rocks and its fenders squeak
                synth(T_THUD, 0.45f * g, 0.5f, p, f = rr(95f, 130f))
                play(clip("bump"), 0.55f * g, rr(0.9f, 1.15f), p, lp = 3200f)
                play(pick("slap", 5), 0.35f * g, rr(0.9f, 1.1f), p, delay = 0.12f, lp = 2500f)
            }
            6 -> {   // a moored wooden boat: planks knocking, the frames creaking
                play(pick("wood", 4), 0.7f * g, rr(0.65f, 0.8f), p, lp = 2800f, send = 0.4f)
                play(pick("thock", 2), 0.4f * g, rr(0.8f, 0.95f), p, delay = 0.02f)
                play(pick("creak", 2), 0.3f * g, rr(0.8f, 1f), p, delay = 0.25f, send = 0.4f)
            }
            7 -> {   // a rib's inflatable tube: a soft rubbery bounce
                synth(T_THUD, 0.35f * g, 0.45f, p, f = rr(60f, 80f))
                play(clip("bump"), 0.45f * g, rr(0.55f, 0.7f), p, lp = 900f)
            }
            8 -> {   // a moored steel work boat: a clang and a long ring
                play(clip("metal0"), 0.7f * g, rr(0.55f, 0.7f), p, lp = 2600f, send = 0.6f)
                play(pick("metal", 4), 0.35f * g, rr(0.8f, 1f), p, delay = 0.04f, send = 0.5f)
            }
            4 -> {   // bricola: a bundle of oak piles - a dull thock, the pole groaning after
                play(pick("thock", 2), 0.9f * g, rr(0.55f, 0.7f), p, lp = 3000f, send = 0.5f)
                play(clip("wood0"), 0.5f * g, rr(0.75f, 0.9f), p)
                play(pick("creak", 2), 0.35f * g, rr(0.6f, 0.75f), p, delay = 0.18f, send = 0.4f)
            }
            else -> { // stone: Istrian stone and brick along the fondamenta
                play(pick("stone", 5), 0.8f * g, rr(0.7f, 0.95f), p, send = 0.6f)
                if (g > 0.6f) play(pick("stone", 5), 0.5f * g, rr(0.6f, 0.8f), p, delay = 0.04f, send = 0.6f)
            }
        }
        if (s > 9f) play(clip("wood0"), 0.6f * g, rr(0.6f, 0.7f), p, delay = 0.02f)   // something cracked
    }

    /** ACTV horns: one long blast round a corner, a couple of warnings, or an angry burst when you're in the way */
    private fun horn(pattern: Int, kind: Int, x: Float, y: Float) {
        val c = clip("x_boathorn") ?: return
        if (c.marks.size < 2 || horns.size > 6) return
        val dx = x - lx; val dy = y - ly; val d = hypot(dx, dy)
        val att = 1f / (1f + (d / 70f).pow(2f)) * (if (d > 700f) 0f else 1f)
        if (att < 0.01f) return
        val side = -sin(atan2(dy, dx) - lyaw)
        val pl = 0.5f - 0.45f * side + 0.05f; val pr = 0.5f + 0.45f * side + 0.05f
        // a boat's own electric horn, and a bigger boat's
        if (kind >= 10) { val q = floatArrayOf(pl, pr, 1f); val g = 0.42f * att; val r = (if (kind == 11) 0.72f else 1f) * rr(0.98f, 1.02f); when (pattern) { 3 -> for (i in 0..2) play(clip("x_airhorn"), g, r, q, 0.4f * i, lp = 9000f, send = 0.6f, dur = 0.22f); 2 -> for (i in 0..1) play(clip("x_airhorn"), g, r, q, 0.6f * i, lp = 9000f, send = 0.6f, dur = 0.4f); else -> play(clip("x_airhorn"), g, r, q, lp = 9000f, send = 0.6f) }; return }
        // pitch by size: the motonavi are deepest, the motoscafi highest
        val rate = when (kind) { 2 -> 0.92f; 1 -> 1.28f; 3 -> 1.33f; else -> 1.12f } * rr(0.98f, 1.02f)
        val g = 0.6f * att
        val lpA = coef(9000f / (1f + d / 120f) + 600f)
        fun blast(at: Float, hold: Float) { horns.add(Horn(c, rate, g, pl, pr, (at * SR).toInt(), hold, lpA)) }
        when (pattern) {
            3 -> { blast(0f, 0.16f); blast(0.4f, 0.16f); blast(0.8f, 0.16f); blast(1.25f, 1.2f) }
            2 -> { blast(0f, 0.35f); blast(0.7f, 0.35f) }
            else -> blast(0f, 1.4f)
        }
    }

    private fun hypotL(x: Float, y: Float) = if (x.isNaN()) 0f else hypot(x - lx, y - ly)

    /** noon: the bells of the city answering each other - several peals, pitched and placed apart, the far ones darker */
    private fun noonPeal() {
        val c = clip("peal") ?: return
        peals.clear()
        val rates = floatArrayOf(0.62f, 0.74f, 0.86f, 1.0f, 1.13f, 0.8f)
        for ((i, r) in rates.withIndex()) {
            val far = i / (rates.size - 1f)
            val side = rr(-0.9f, 0.9f)
            peals.add(Peal(Loop(c, rnd.nextDouble()), r * rr(0.98f, 1.02f), 0.22f * (1f - 0.6f * far), 0.5f - 0.45f * side + 0.05f, 0.5f + 0.45f * side + 0.05f,
                coef(6000f - 4800f * far), (rr(0f, 6f) * SR).toInt()))
        }
    }

    private fun thunder() {
        val near = rnd.nextFloat()
        if (near < 0.35f) {
            // close: the crack, then the roll rumbling away
            play(if (rnd.nextBoolean()) clip("thX") else clip("thB"), 0.9f, rr(0.9f, 1f), floatArrayOf(rr(0.4f, 0.7f), rr(0.4f, 0.7f), 1f), send = 0.3f)
            play(if (rnd.nextBoolean()) clip("thA") else clip("thB"), 0.7f, rr(0.85f, 0.95f), CENTRE, 0.15f, send = 0.3f)
            play(pick("thR", 2), 0.6f, rr(0.85f, 1f), CENTRE, 1.2f, lp = 1500f)
            synth(T_SUB, 0.5f, 5f)
        } else {
            // far: only the roll, darker and slower
            val k = (near - 0.35f) / 0.65f
            val c = if (rnd.nextBoolean()) pick("thR", 2) else pick("thS", 2)
            play(c, 0.7f - 0.35f * k, rr(0.72f, 0.88f), floatArrayOf(rr(0.35f, 0.75f), rr(0.35f, 0.75f), 1f), lp = 1200f - 700f * k)
            synth(T_SUB, 0.35f - 0.15f * k, 5.5f)
        }
    }

    // ================================================================ the mix
    private fun renderBlock(L: FloatArray, R: FloatArray) {
        val dt = 1f / SR
        val targetFade = if (paused || menu) 0.0f else 1f
        val mute = boatMute || room; while (true) { val q = roomIn.poll() ?: break; if (shots.size < 20) shots.add(q) }
        val spd = if (mute) 0f else speed; val on = engineOn && !mute; val thr = if (on) abs(throttle) else 0f
        val sp = (spd / 39f).coerceIn(0f, 1f)
        val tg = tangle; val now = android.os.SystemClock.uptimeMillis()
        // ---- your motor: another boat, another motor; the one before dies away under it
        if (motor != mineId || mine == null) motorOf(motor, now)?.let { q -> if (mine != null && mineId != motor) { oldEng[0] = mine; oldG = 1f }; val f = fleet[motor].extra; mine = Motors.Voice(q, 11L + motor) { n -> f[n] ?: plain[n] }.also { v -> if (on) v.already() }; mineId = motor }
        fleet[mineId.coerceAtLeast(0)].used = now; sweep(now)
        ask.on = on; ask.lever = if (on) throttle else 0f; ask.way = (spd / max(4f, motorTop)).coerceIn(0f, 1.1f); ask.bite = propLoad; ask.air = airborne; ask.trim = trim; ask.weed = tg; ask.slam = revBlip; ask.starving = starving; ask.worn = worn; ask.tuned = tuned; ask.twin = motorTwin
        val my = mine; if (my != null && !(mute && boatG < 0.01f)) my.play(eb, N, ask) else java.util.Arrays.fill(eb, 0f); revs = my?.rpm ?: 0f
        oldEng[0]?.let { o -> ask.on = false; o.play(oldBuf, N, ask); ask.on = on; for (i in 0 until N) { eb[i] += oldBuf[i] * oldG; oldG *= 0.9999f }; if (oldG < 0.01f) oldEng[0] = null }
        val mv = master * engineVol; val amb = master * ambienceVol
        val still = (1f - spd / 2.5f).coerceIn(0f, 1f)
        // the water's three volumes: what they were for you when it got its own slider, times that slider. Nothing else touches them
        val bowW = master * waterBow * waterVol; val lapW = master * waterLap * waterVol; val fxW = master * waterFx * waterVol; val fxG = master * sfxVol

        while (true) { handle(events.poll() ?: break) }

        // ---- ACTV boats: the 5 nearest get a voice; the others fade out
        updateBoats(master * trafficVol * (0.4f + 0.6f * engineVol), now)
        moveBlock(N * dt); speechBlock(); townBlock(N * dt, amb)

        // bells on the hour (a few strokes), seagulls now and then; the clock only needs
        // checking once a second, not once per 512-sample block
        bellClockT -= N * dt
        val cal = if (bellClockT <= 0f) { bellClockT = 1f; Calendar.getInstance() } else null
        val hr = cal?.get(Calendar.HOUR_OF_DAY) ?: -1
        if (cal != null && cal.get(Calendar.MINUTE) == 0 && hr != lastBellHour) {
            lastBellHour = hr; bellsLeft = if (hr in 7..22) ((hr + 11) % 12) + 1 else 0; bellT = 2.5f
            if (hr == 12 && !menu) noonPeal()
        }
        if (bellsLeft > 0) {
            bellT += N * dt
            if (bellT > 2.6f) { bellT = 0f; bellsLeft--; play(pick("toll", 3), 0.32f * amb, rr(0.44f, 0.46f), floatArrayOf(0.52f, 0.58f, 1f), lp = 5000f, send = 0.9f) }
        }
        // the pontoons: steel boxes on chains, timber and ropes, groaning in the swell - only when you're near one
        creakT -= N * dt
        if (creakT <= 0f) {
            creakT = rr(2.5f, 7f)
            if (pontoonD < 45f) {
                val pp = pan(pontoonX, pontoonY); val k = (1f - pontoonD / 45f).pow(1.5f)
                val g = k * (0.35f + waveAmp * 2.5f) * amb
                when (rnd.nextInt(4)) {
                    0 -> play(pick("groan", 2), 0.45f * g, rr(0.8f, 1.05f), pp, lp = 4000f, send = 0.4f)
                    1 -> play(clip("rope"), 0.35f * g, rr(0.85f, 1.1f), pp, send = 0.3f)
                    2 -> play(pick("creak", 2), 0.3f * g, rr(0.6f, 0.8f), pp, send = 0.4f)
                    else -> play(pick("clank", 2), 0.12f * g, rr(0.7f, 0.9f), pp, lp = 3000f, send = 0.5f)
                }
            }
        }
        // gulls far off over the city (the near ones call from the birds you see); terns out on the lagoon
        farGullT -= N * dt
        if (farGullT <= 0f) {
            farGullT = rr(8f, 30f) / (0.4f + nearLand)
            if (nearLand > 0.25f) {
                val n = 1 + rnd.nextInt(3); val pl = rr(0.25f, 0.85f)
                for (k in 0 until n) play(pick("gull", 6), rr(0.06f, 0.16f) * amb, rr(0.9f, 1.1f), floatArrayOf(pl, 1.1f - pl, 1f), k * rr(0.3f, 0.9f), lp = 3500f, send = 0.6f)
            }
        }
        ternT -= N * dt
        if (ternT <= 0f) {
            ternT = rr(25f, 70f)
            if (nearLand < 0.3f) play(pick("tern", 3), rr(0.05f, 0.12f) * amb, rr(0.95f, 1.05f), floatArrayOf(rr(0.25f, 0.85f), rr(0.25f, 0.85f), 1f), lp = 7000f, send = 0.3f)
        }

        // idle slaps against the hull, the swell lifting the boat; pigeons near the walls
        slapT -= N * dt
        if (slapT <= 0f) {
            slapT = rr(0.5f, 2.4f) / (0.6f + waveAmp * 10f)
            val g = (0.15f + 0.3f * rnd.nextFloat()) * (0.45f + waveAmp * 8f) * (1f - sp * 5f).coerceIn(0f, 1f)
            wet1 = true
            play(pick("hslap", 5) ?: pick("slap", 5), g * lapW / waterVol.coerceAtLeast(1e-3f), rr(0.85f, 1.1f), floatArrayOf(rr(0.35f, 0.75f), rr(0.35f, 0.75f), 1f), lp = rr(2500f, 6000f), send = 0.1f)
            if (rnd.nextFloat() < 0.25f) play(pick("plip", 2), 0.12f * lapW / waterVol.coerceAtLeast(1e-3f) * still, rr(0.8f, 1.2f), floatArrayOf(rr(0.3f, 0.8f), rr(0.3f, 0.8f), 1f), send = 0.2f)
            wet1 = false
        }
        if (wakeLeft > 0) {
            wakeT -= N * dt
            if (wakeT <= 0f) {
                wakeT = rr(0.35f, 0.6f); wakeLeft--
                val g = (0.3f + 0.45f * wakeS) * (lapW.coerceAtLeast(bowW) / waterVol.coerceAtLeast(1e-3f)); wet1 = true
                play(pick("slap", 5), g, rr(0.55f, 0.75f), CENTRE, lp = 1600f, send = 0.2f)
                if (wakeS > 0.5f) synth(T_THUD, 0.15f * wakeS, 0.3f, CENTRE, f = 60f)
                wakeS *= 0.8f; wet1 = false
            }
        }
        wingT -= N * dt
        if (wingT <= 0f) {
            wingT = rr(25f, 70f)
            if (nearLand > 0.5f && still > 0.5f) play(pick("wings", 2), 0.25f * amb, rr(0.9f, 1.1f), floatArrayOf(rr(0.3f, 0.8f), rr(0.3f, 0.8f), 1f), send = 0.4f)
        }
        // rain: single drops on the deck and windscreen, clearest when you sit still
        val dropP = rain * (14f + 30f * rain) * dt
        val dropG = (0.05f + 0.25f * sqrt(rain)) * (0.35f + 0.65f * still) * amb

        // the motor in its place: through the cabin's panes, off the walls, under the vault
        val cab = if (cabin > 0.01f) cabin else 0f; val cabA = coef(950f); val quiet = 1f - 0.35f * hushed; val eg = mv * ENGINE * quiet
        val farL = wallL.coerceIn(1.5f, 60f); val farR = wallR.coerceIn(1.5f, 60f); val tapTL = farL * 2f / 343f * SR; val tapTR = farR * 2f / 343f * SR
        val gTL = if (wallL > 45f) 0f else 0.60f / (1f + farL / 7f); val gTR = if (wallR > 45f) 0f else 0.60f / (1f + farR / 7f); val wallA = coef(3800f)
        val wet = 0.22f + 0.5f * nearLand
        // everything below is fixed for the whole block: it used to be recomputed per sample
        // (24,000x/s) -- two pow(), a dozen coef() table lookups with float maths, the wind mix
        val coef7000 = coef(7000f); val coef140 = coef(140f); val coef700 = coef(700f)
        val coef400 = coef(400f); val coefRush = coef(2200f + 2500f * sp); val coefBow = coef(900f + 4200f * sp)
        val coefGurgle = coef(1400f + 1200f * thr); val gurgleG = if (my != null && my.gear < 0) 1.5f else 1f; val coefRain = coef(3000f + 6000f * rain)
        val bowGain = 0.02f + 0.8f * sp.pow(1.25f)
        val windMix = wind * 0.6f + sp.pow(1.5f) * 0.2f
        val coefWind = coef(400f + 1800f * min(1f, windMix))

        for (i in 0 until N) {
            fade += (targetFade - fade) * 0.0005f
            var send = 0f
            // ---------------- your motor
            var e = eb[i]
            // weed round the propeller: the blades chopping through it
            if (tg > 0.02f && revs > 120f) { bladePh += revs / 60f / 2.08f * 3f / SR; if (bladePh > 1.0) bladePh -= 1.0; val chop = sin(PI * bladePh).toFloat().pow(10f); e += chopLp.lp(noise(), coef700) * chop * tg * (0.2f + thr) * 0.5f }
            if (cab > 0f) { val v = cabLp2.lp(cabLp.lp(e, cabA), cabA); e = e * (1f - cab) + (v * 0.95f + (e - noCab.lp(e, cabA)) * 0.07f) * cab }
            e *= eg
            // prop gurgle: the exhaust bubbling out through the hub, churned water at low speed
            if (on && revs > 300f) gurgle?.let { e += gurgleLp.lp(it.next(0.8f + 0.5f * thr), coefGurgle) * (0.12f + 0.55f * thr) * (1f - sp * 4f).coerceIn(0f, 1f) * (1f + tg) * mv * gurgleG }
            send += e * 0.12f
            // ---------------- water along your hull
            var w = 0f
            bow?.let { w += bowLp.lp(it.next(0.75f + 0.6f * sp), coefBow) * bowGain * (if (airborne) 0.12f else 1f) }
            val wn = noise()
            w += rushLp.lp(wn - rushHp.lp(wn, coef400), coefRush) * sp * sp * 0.07f * (if (airborne) 0.1f else 1f)
            w *= bowW
            hullLap?.let { w += it.next(1f) * (1f - sp * 4f).coerceIn(0f, 1f) * (0.5f + 5f * waveAmp) * lapW }
            lap?.let { w += it.next(1f) * nearLand * (1f - sp * 3f).coerceIn(0f, 1f) * 0.7f * lapW }
            boatG += ((if (mute) 0f else 1f) - boatG) * 0.003f
            // somebody speaks: the motors step back more than the water does
            e *= boatG * (1f - duck * 0.95f); w *= boatG; duck += (duckTo - duck) * 0.0004f
            var rl = 0f; var rr2 = 0f
            var sl = (e + w) * (1f - duck); var sr = sl; var hard = e * (1f - duck)
            // ---------------- ACTV boats
            for (bvi in boatVoiceList.indices) { val bv = boatVoiceList[bvi]
                bv.g += (bv.tg - bv.g) * 0.0015f
                if (bv.g < 0.0005f && bv.tg == 0f) continue
                bv.washG += (bv.tWash - bv.washG) * 0.002f; bv.fc += (bv.tFc - bv.fc) * 0.003f
                var v = bv.buf[i]
                v += (bv.wash?.next(0.62f * bv.dop) ?: 0f) * bv.washG
                v = bv.lp2.lp(bv.lp.lp(v, bv.fc), bv.fc) * bv.g * (1f - duck)
                hard += v * 0.5f
                sl += v * bv.pl; sr += v * bv.pr
                send += v * 0.4f
            }
            // ---------------- one-shot voices
            var k = 0
            while (k < voices.size) {
                val vc = voices[k]
                if (vc.delay > 0) { vc.delay--; k++; continue }
                var s = voice(vc); if (vc.dying < 1f) { vc.dying *= 0.985f; s *= vc.dying; if (vc.dying < 0.01f) vc.done = true }
                if (vc.done) { voices.removeAt(k); continue }
                val o = s * vc.gain * (if (vc.water) fxW else fxG)
                sl += o * vc.pl; sr += o * vc.pr
                send += o * vc.send
                k++
            }
            var h = 0
            while (h < horns.size) {
                val hn = horns[h]
                val s = hn.next() * master * trafficVol
                if (hn.done) { horns.removeAt(h); continue }
                sl += s * hn.pl; sr += s * hn.pr; send += s * 0.7f; hard += s * 0.3f
                h++
            }
            // ---------------- what moves: the police's sirens and the helicopter (moveBlock)
            var mi = 0
            while (mi < moving.size) {
                val m = moving[mi]; mi++
                m.env += ((if (m.seen) 1f else 0f) - m.env) * 0.00025f; m.rate += (m.rateTo - m.rate) * 0.0006f; m.gl += (m.tl - m.gl) * 0.0008f; m.gr += (m.tr - m.gr) * 0.0008f
                val s = if (m.kind == MOVE_SIREN) m.lp2.lp(m.lp.lp(m.x?.next(m.rate) ?: 0f, m.a), m.a) else m.lp.lp((m.x?.next(m.rate) ?: 0f) * m.ga + (m.z?.next(m.rate * (0.94f + 0.08f * m.work)) ?: 0f) * m.gc, m.a) + m.lq.lp(m.y?.next(m.rate) ?: 0f, m.a2) * m.gb * 1.7f
                val o = s * m.env; sl += o * m.gl * (1f - duck * 0.7f); sr += o * m.gr * (1f - duck * 0.7f); send += o * (m.gl + m.gr) * 0.5f * m.send
            }
            speaker?.let { s -> if (!s.done) { if (s.i >= s.pcm.size) s.done = true else { s.gl += (s.tl - s.gl) * 0.002f; s.gr += (s.tr - s.gr) * 0.002f; val o = s.low(s.pcm[s.i++] * (1f / 32768f)); if (roomK > 0.5f) { rl += o * s.gl; rr2 += o * s.gr } else { sl += o * s.gl; sr += o * s.gr }; send += o * (s.gl + s.gr) * 0.5f * s.send } } }
            // ---------------- the ambulance's siren
            if (siren || sirenEnv > 0.001f) {
                sirenEnv += ((if (siren) 1f else 0f) - sirenEnv) * 0.0004f
                val v = (sirenL?.next(1f) ?: 0f) * 0.48f * sirenEnv * master * sirenVol
                sl += v * 0.55f; sr += v * 0.55f; send += v * 0.7f; hard += v * 0.4f
            }
            // ---------------- the walls and the vault: motors, horns and sirens come back from them, the water does not
            wl[wlAt] = hard; gL += (gTL - gL) * 0.0003f; gR += (gTR - gR) * 0.0003f; tapL += (tapTL - tapL) * 0.00015f; tapR += (tapTR - tapR) * 0.00015f
            run {
                fun tap(d: Float): Float { val q = wlAt - d; val a = floor(q).toInt(); val f = q - a; val x = wl[a and 8191]; return x + (wl[(a + 1) and 8191] - x) * f }
                if (gL > 0.004f) { val v = tl.lp(tap(tapL) + 0.45f * tap(min(8000f, tapL * 2f + tapR)), wallA) * gL; sl += v * 0.85f; sr += v * 0.30f }
                if (gR > 0.004f) { val v = tr.lp(tap(tapR) + 0.45f * tap(min(8000f, tapR * 2f + tapL)), wallA) * gR; sl += v * 0.30f; sr += v * 0.85f }
            }
            wlAt = (wlAt + 1) and 8191; vK += (vault - vK) * 0.0004f
            if (vK > 0.004f) {
                val a = vb[0][vi[0]]; val b = vb[1][vi[1]]; val c = vb[2][vi[2]]; val d = vb[3][vi[3]]; val h2 = (a + b + c + d) * 0.5f; val into = hard * vK
                vb[0][vi[0]] = into + vLp[0].lp(a - h2, 0.55f) * 0.80f; vb[1][vi[1]] = into + vLp[1].lp(b - h2, 0.55f) * 0.80f; vb[2][vi[2]] = into + vLp[2].lp(c - h2, 0.5f) * 0.80f; vb[3][vi[3]] = into + vLp[3].lp(d - h2, 0.5f) * 0.80f
                for (q in 0..3) if (++vi[q] >= vb[q].size) vi[q] = 0
                sl += (a + c) * 0.34f * vK; sr += (b + d) * 0.34f * vK
            }
            // ---------------- the quays
            if (townOn) for (q in 0..3) { val lo = townL[q] ?: continue; townGl[q] += (townTl[q] - townGl[q]) * 0.0006f; townGr[q] += (townTr[q] - townGr[q]) * 0.0006f; if (townGl[q] + townGr[q] < 1e-4f) continue; val o = townLp[q].lp(lo.next(1f), townA[q]); sl += o * townGl[q]; sr += o * townGr[q]; send += o * (townGl[q] + townGr[q]) * 0.2f }
            // ---------------- weather
            var a = 0f
            if (rain > 0.01f) {
                rainL?.let { a += rainLp.lp(it.next(1f), coefRain) * rain * 1.1f }
                if (rnd.nextFloat() < dropP) play(pick("drop", 10), dropG * rr(0.4f, 1f), rr(0.75f, 1.3f), floatArrayOf(rr(0.2f, 0.9f), rr(0.2f, 0.9f), 1f), lp = rr(2500f, 9000f), send = 0.1f)
            }
            if (windMix > 0.02f) windL?.let { a += windLp.lp(it.next(0.9f + 0.25f * wind), coefWind) * windMix }
            a *= amb
            // noon: the city's bells
            if (peals.isNotEmpty()) {
                var q = 0
                while (q < peals.size) {
                    val pe = peals[q]
                    if (pe.delay > 0) { pe.delay--; q++; continue }
                    pe.t += dt
                    if (pe.t > PEAL_LEN) { peals.removeAt(q); continue }
                    val env = min(1f, pe.t / 4f) * min(1f, (PEAL_LEN - pe.t) / 8f)
                    val v = pe.lp.lp(pe.l.next(pe.rate), pe.lpA) * pe.gain * env * amb
                    sl += v * pe.pl; sr += v * pe.pr; send += v * 0.8f
                    q++
                }
            }
            // ---------------- canal echo: ping-pong delay, darker on each bounce
            val eL = dlL[(dlPos - 2280) and 8191]; val eR = dlR[(dlPos - 3410) and 8191]
            dlL[dlPos] = send + echoLpR.lp(eR, 0.35f) * 0.38f
            dlR[dlPos] = send + echoLpL.lp(eL, 0.35f) * 0.38f
            dlPos = (dlPos + 1) and 8191
            // menu buttons, on top of everything (not faded with the world)
            var ul = 0f
            if (uiVoices.isNotEmpty()) {
                var q = 0
                while (q < uiVoices.size) {
                    val uv = uiVoices[q]
                    val v = voice(uv)
                    if (uv.done) { uiVoices.removeAt(q); continue }
                    ul += v * uv.gain * master.coerceAtLeast(0.3f)
                    q++
                }
            }
            if (room || roomK > 0.001f) {
                roomK += ((if (room) 1f else 0f) - roomK) * 0.0002f; val tn = roomTone; toneG += ((if (room && tn != null) 0.10f else 0f) - toneG) * 0.0001f
                if (tn != null && tn.size > 1) { if (toneAt >= tn.size) toneAt = 0; val v = tn[toneAt++] / 32768f * toneG * amb; rl += v; rr2 += v }
                var q = 0; while (q < shots.size) { val h = shots[q]; val k = h.p.toInt(); if (k >= h.pcm.size - 1) { shots.removeAt(q); continue }; val f = h.p - k; h.y += ((h.pcm[k] + (h.pcm[k + 1] - h.pcm[k]) * f) / 32768f - h.y) * h.a; h.p += h.rate; rl += h.y * h.l * master; rr2 += h.y * h.r * master; q++ }
                val wl = (sl + a + eL * wet) * fade; val wr = (sr + a + eR * wet) * fade; lowL += (wl - lowL) * 0.055f; lowR += (wr - lowR) * 0.055f; val o = if (paused || menu) 0f else 1f
                L[i] = wl * (1f - roomK) + lowL * 0.7f * roomK + rl * roomK * o + ul; R[i] = wr * (1f - roomK) + lowR * 0.7f * roomK + rr2 * roomK * o + ul
            } else { L[i] = (sl + a + eL * wet) * fade + ul; R[i] = (sr + a + eR * wet) * fade + ul }
        }
    }

    private val townL = arrayOfNulls<Loop>(4); private val townGl = FloatArray(4); private val townGr = FloatArray(4); private val townTl = FloatArray(4); private val townTr = FloatArray(4); private val townA = FloatArray(4) { 1f }; private val townLp = Array(4) { OnePole() }; private var townOn = false; private var calls = 0; private var says = 0
    /** the people on the quays, once a block: how loud and from where each of their sounds comes (audio/TownSound), and whose voice is caught */
    private fun townBlock(dt: Float, amb: Float) {
        val on = !menu && !room && !paused; townOn = false
        for (k in 0..3) { if (k == TownSound.SELL) { townTl[k] = 0f; townTr[k] = 0f; continue }; val g = TownSound.ease(k, dt, on) * amb * (1f - duck * 0.5f); val p = pan(TownSound.x(k), TownSound.y(k)); val far = hypot(TownSound.x(k) - lx, TownSound.y(k) - ly); townTl[k] = g * (0.35f + 0.65f * p[0]); townTr[k] = g * (0.35f + 0.65f * p[1]); townA[k] = coef(9000f / (1f + far / 25f)); if (g > 0.001f || townGl[k] > 0.001f || townGr[k] > 0.001f) townOn = true }
        if (!on) return
        fun voice(n: String, k: Int, loud: Float) { val far = hypot(TownSound.x(k) - lx, TownSound.y(k) - ly); val p = pan(TownSound.x(k) + rr(-6f, 6f), TownSound.y(k) + rr(-6f, 6f)); play(clip(n), loud * ambienceVol / (1f + far * far / 700f), rr(0.94f, 1.06f), floatArrayOf(p[0], p[1], 1f), lp = 8000f / (1f + far / 30f), send = 0.5f) }
        val c = TownSound.call(dt, calls, rnd); if (c >= 0) voice("call$c", TownSound.SELL, 0.8f); val s = TownSound.say(dt, says, rnd); if (s >= 0) voice("say$s", TownSound.TALK, 0.4f)
        TownSound.wings()?.let { play(clip("wingsup"), 1.1f * ambienceVol, rr(0.92f, 1.1f), pan(it[0], it[1]), lp = 7000f, send = 0.3f) }
    }
    private fun voice(vc: Voice): Float {
        vc.t += 1f / SR
        when (vc.type) {
            T_CLIP -> {
                val c = vc.c!!
                val ip = vc.pos.toInt()
                if (ip >= c.n - 1) { vc.done = true; return 0f }
                val fr = (vc.pos - ip).toFloat()
                var s = (c.pcm[ip] + (c.pcm[ip + 1] - c.pcm[ip]) * fr) / 32768f
                // a stretch of a longer sound: in and out in 40 ms
                if (vc.dur > 0f) { if (vc.t >= vc.dur) { vc.done = true; return 0f }; s *= min(1f, min(vc.t, vc.dur - vc.t) * 25f) }
                vc.pos += vc.rate * c.step
                return if (vc.lpA < 0.999f) vc.lp2.lp(vc.lp.lp(s, vc.lpA), vc.lpA) else s
            }
            T_THUD -> {
                if (vc.t > vc.dur) { vc.done = true; return 0f }
                return sin(2.0 * PI * vc.f * vc.t).toFloat() * exp(-vc.t * 9f) * 1.4f + vc.lp.lp(noise(), coef(600f)) * exp(-vc.t * 40f) * 1.2f
            }
            T_CHURN -> {
                if (vc.t > vc.dur) { vc.done = true; return 0f }
                val x = vc.t / vc.dur
                return vc.lp2.lp(vc.lp.lp(noise(), coef(300f + 300f * sin(PI * x).toFloat())), coef(900f)) * sin(PI * x).toFloat() * 2.6f
            }
            T_SUB -> {
                if (vc.t > vc.dur) { vc.done = true; return 0f }
                return vc.lp2.lp(vc.lp.lp(noise(), coef(70f + 90f * exp(-vc.t * 1.5f))), coef(160f)) * (min(1f, vc.t * 6f) * exp(-vc.t * 0.7f) * (0.7f + 0.3f * sin(vc.t * 7f))) * 7f
            }
        }
        vc.done = true; return 0f
    }

    /** the other boats: a motor each, by what they are and the revs they are doing; bow wash by speed, distance (air absorption), doppler */
    private fun updateBoats(mv: Float, now: Long) {
        val list = boats
        for (bv in boatVoices.values) bv.seen = false
        // the nearest, by squared distance into reused arrays: sortedBy allocated two lists
        // and recomputed hypot() on every comparison, 47x a second
        var nearN = 0
        for (li in list.indices) {
            val b = list[li]; val dx = b[0] - lx; val dy = b[1] - ly; val d2 = dx * dx + dy * dy
            var pos = nearN
            while (pos > 0 && nearD2[pos - 1] > d2) pos--
            if (pos < NEAR) {
                val top = min(nearN, NEAR - 1)
                for (j in top downTo pos + 1) { nearBoats[j] = nearBoats[j - 1]; nearD2[j] = nearD2[j - 1] }
                nearBoats[pos] = b; nearD2[pos] = d2
                if (nearN < NEAR) nearN++
            }
        }
        val near = nearBoats
        val blockDt = N / SR.toFloat()
        val sinLyaw = sin(lyaw); val cosLyaw = cos(lyaw)
        for (ni in 0 until nearN) { val b = near[ni]!!
            val id = if (b.size > 7) b[7].toInt() else (b[0].toInt() * 31 + b[1].toInt())
            val kind = b[3].toInt()
            val bv = boatVoices.getOrPut(id) {
                // the ACTV's by their size; the rest say what they have
                val (m, base) = when (kind) { 1 -> Motors.VAPORETTO to 1.10f; 2 -> Motors.VAPORETTO to 0.80f; 3 -> Motors.VAPORETTO to 1.05f; 9 -> (if (b.size > 9 && b[9] >= 0f) b[9].toInt() else if (id % 3 == 0) Motors.BIG else Motors.MID) to 1f; else -> Motors.VAPORETTO to 0.96f }
                BoatVoice(id, m, loopOf("bow"), base * (0.97f + (id % 7) * 0.01f)).also { boatVoiceList.add(it) }
            }
            if (bv.core == null) motorOf(bv.motor, now)?.let { q -> bv.core = Motors.Core(q.bands, id.toLong()); bv.idle = q.kind.idle; bv.top = q.kind.top; bv.tune = q.kind.level } else fleet[bv.motor].used = now
            bv.seen = true
            val dx = b[0] - lx; val dy = b[1] - ly; val d = hypot(dx, dy)
            val att = 1f / (1f + (d / 30f) * (d / 30f)) * (if (d > 340f) 0f else 1f)
            // -sin(atan2(dy,dx) - lyaw) written out: no atan2, and sin/cos(lyaw) are per-block
            val side = if (d > 0.01f) (dx * sinLyaw - dy * cosLyaw) / d else 0f
            bv.pl = 0.5f - 0.45f * side + 0.05f; bv.pr = 0.5f + 0.45f * side + 0.05f
            val rpm = if (b.size > 5) b[5] else (if (b[4] > 0.5f) 0.12f else 0.5f)
            val spd = abs(b[2])
            // full astern coming alongside: the diesel roars and the prop churns the water white
            val astern = if (b.size > 8 && b[8] < -0.1f && spd > 0.3f) rpm else 0f
            bv.tg = att * mv * (0.4f + 0.6f * rpm) * 2.6f * (1f + 0.6f * astern) * bv.tune
            bv.way = ((bv.idle + (bv.top - bv.idle) * (((rpm - 0.12f) / 0.88f).coerceIn(0f, 1f) * 0.86f + 0.06f * astern)) * bv.base).coerceAtLeast(bv.idle * 0.8f)
            bv.tWash = (spd / 6f).coerceIn(0f, 1f) * 0.6f + astern * 0.9f
            // air absorption: distant boats lose their top; an engine under load opens up
            // and one behind you is duller than one ahead
            val ahead = if (d > 1f) (dx * cosLyaw + dy * sinLyaw) / d else 1f
            bv.tFc = coef(((900f + 4200f * rpm + 2000f * astern) / (1f + d / 60f) + 250f) * (0.86f + 0.14f * ahead))
            // doppler from the change of distance (gentle: boats are slow)
            if (bv.dPrev >= 0f) {
                val vr = ((d - bv.dPrev) / blockDt).coerceIn(-32f, 32f)
                bv.dop += (343f / (343f + vr) - bv.dop) * 0.12f
            }
            bv.dPrev = d
            // this block of its motor: the revs follow, a big one slowly
            val r0 = if (bv.rpm < 60f) bv.way else bv.rpm; bv.rpm = r0 + (bv.way - r0) * (1f - exp(-blockDt / 0.45f)); java.util.Arrays.fill(bv.buf, 0f); if (bv.tg > 0.0008f || bv.g > 0.0008f) bv.core?.play(bv.buf, 0, N, r0 * bv.dop, bv.rpm * bv.dop, 1f, 0f)
        }
        val it = boatVoices.values.iterator()
        while (it.hasNext()) {
            val bv = it.next()
            if (!bv.seen) { bv.tg = 0f; bv.tWash = 0f; java.util.Arrays.fill(bv.buf, 0f); if (bv.g > 0.0008f) bv.core?.play(bv.buf, 0, N, bv.rpm * bv.dop, bv.rpm * bv.dop, 1f, 0f); if (bv.g < 0.0005f) { it.remove(); boatVoiceList.remove(bv) } }
        }
    }

    /** stereo pan + distance attenuation for a world position (NaN = at the listener): left, right, attenuation */
    private fun pan(x: Float, y: Float): FloatArray {
        if (x.isNaN()) return CENTRE
        val dx = x - lx; val dy = y - ly
        val d = hypot(dx, dy)
        val att = 1f / (1f + (d / 22f) * (d / 22f)) * (if (d > 300f) 0f else 1f)
        val side = if (d > 0.01f) (dx * sin(lyaw) - dy * cos(lyaw)) / d else 0f   // +1 = to the right of the camera
        return floatArrayOf(0.5f - 0.45f * side + 0.05f, 0.5f + 0.45f * side + 0.05f, att)
    }
}
