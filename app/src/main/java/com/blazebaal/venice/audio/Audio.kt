// Game audio: real CC0 field recordings (assets/sfx.bank, built by tools/audio/build_bank.py, credits in
// tools/audio/CREDITS.md) played through a small real-time engine on its own thread (AudioTrack, 24 kHz stereo).
//  - your outboard: granular, the way racing games do it. A recording of a real outboard running steady
//    (~103 firings/s) is cut into its single firing pulses (pitch marks found offline); they are laid back down at
//    the rate the simulated engine fires (rpm/30 for a 4-cylinder 4-stroke), so idle, cruise and full revs keep
//    the recorded timbre instead of the chipmunk/slow-motion of plain pitch shifting. A recorded low rumble fills in
//    at idle; throttle opens the tone; the prop unloading on a wave makes it flare (vroom) and bog on landing.
//  - water: the rush along the hull grows and brightens with speed; at rest the hull slaps and creaks in the swell,
//    laps against the fondamenta near the walls; slaps from waves and from vaporetto wakes reaching you.
//  - ACTV boats: a recorded diesel per boat type, revving with the boat's engine, plus their bow wash;
//    distance, air absorption and doppler; horns when they swing round a corner, and angrily when you are in their way
//    (they don't stop); docking and departing (reverse churn, fender thump on the steel pontoon, ropes, gangway).
//  - collisions sound like what you hit: stone fondamenta, pontoon, a vaporetto's steel hull, a wooden bricola.
//  - weather: rain on the water and single drops on the boat (clearest when you're still), wind, thunder near or far.
//  - canals echo: a short ping-pong delay, stronger between the walls.
//  - real gull calls (from the gulls you see, and distant ones near the city), terns over the open lagoon; the hour
//    struck on a big bell, and at noon the bells of the whole city ringing together.
// The game writes the @Volatile inputs every frame; nothing here touches GL.
package com.blazebaal.venice.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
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
    private var sirenPh = 0.0; private var sirenT = 0f; private var sirenEnv = 0f; private val sirenLp = OnePole()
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
    /** the player's boat is gone (wrecked, blown up, respawning): its engine and hull fall silent at once */
    @Volatile var boatMute = false
    private var boatG = 1f
    /** nearest ACTV pontoon: position and distance (they creak, the ropes groan, only near them) */
    @Volatile var pontoonX = 0f; @Volatile var pontoonY = 0f; @Volatile var pontoonD = 1e9f
    @Volatile var lx = 0f; @Volatile var ly = 0f; @Volatile var lyaw = 0f   // listener (camera) position + yaw
    /** nearby boats: x, y, speed, kind, docked, rpm, heading, id */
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
    private var gripClip: Clip? = null; private var bailClip: Clip? = null; private var iceClip: Clip? = null
    private fun made(pcm: FloatArray, peak: Float): Clip { var mx = 1e-4f; for (v in pcm) mx = max(mx, abs(v)); return Clip(SR, ShortArray(pcm.size) { (pcm[it] / mx * peak).toInt().toShort() }, IntArray(0)) }
    /** a palm on cork: a dull knock, then the skin rubbing */
    private fun grip(): Clip = gripClip ?: run {
        val r = java.util.Random(71); val n = (SR * 0.24f).toInt(); var a = 0f; var b = 0f
        made(FloatArray(n) { val t = it / SR.toFloat(); val w = r.nextFloat() * 2f - 1f; a += (w - a) * 0.22f; b += (a - b) * 0.05f
            sin(2 * PI.toFloat() * 165f * t) * exp(-t * 55f) * 0.7f + (a - b) * (exp(-t * 90f) + 0.45f * max(0f, sin((t - 0.05f) * 16f)) * exp(-t * 7f)) }, 17000f).also { gripClip = it }
    }
    /** a thin wire arm over its spring: the scrape of the spring, the clack at the stop, a short ring */
    private fun bail(): Clip = bailClip ?: run {
        val r = java.util.Random(72); val n = (SR * 0.26f).toInt()
        made(FloatArray(n) { val t = it / SR.toFloat(); val w = r.nextFloat() * 2f - 1f; val d = t - 0.045f
            (if (d < 0f) w * 0.10f * t / 0.045f else (w * 0.7f * exp(-d * 420f) + sin(2 * PI.toFloat() * 1180f * d) * 0.55f * exp(-d * 95f) + sin(2 * PI.toFloat() * 2930f * d) * 0.40f * exp(-d * 60f) + sin(2 * PI.toFloat() * 4710f * d) * 0.22f * exp(-d * 45f))) }, 19000f).also { bailClip = it }
    }
    /** a wet weight settling into broken ice: the slap, then the pieces shifting against each other */
    private fun ice(): Clip = iceClip ?: run {
        val r = java.util.Random(73); val n = (SR * 0.95f).toInt(); val pcm = FloatArray(n); var a = 0f
        for (i in 0 until n) { val t = i / SR.toFloat(); a += ((r.nextFloat() * 2f - 1f) - a) * 0.16f; pcm[i] = a * 1.5f * exp(-t * 24f) + sin(2 * PI.toFloat() * 88f * t) * 0.5f * exp(-t * 30f) }
        repeat(46) {
            val at = ((0.02f + r.nextFloat().pow(1.7f) * 0.75f) * SR).toInt(); val fq = 1500f + r.nextFloat() * 3600f; val dec = 70f + r.nextFloat() * 120f; val g = (0.12f + 0.3f * r.nextFloat()) * (1f - 0.7f * at / n)
            for (i in at until min(n, at + SR / 14)) { val d = (i - at) / SR.toFloat(); pcm[i] += g * exp(-d * dec) * (sin(2 * PI.toFloat() * fq * d) + 0.5f * (r.nextFloat() * 2f - 1f)) }
        }
        made(pcm, 20000f).also { iceClip = it }
    }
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
    private var sirenClip: Clip? = null
    private fun farSiren(): Clip = sirenClip ?: run {
        val n = (SR * SIREN_S).toInt(); var ph = 0f
        Clip(SR, ShortArray(n) { val t = it / SR.toFloat(); val f = if (t < SIREN_S / 2) 660f else 466f; ph += f / SR; val z = ph - floor(ph); val e = min(1f, t / 0.02f) * min(1f, (SIREN_S - t) / 0.02f); ((sin(2 * PI.toFloat() * z) * 0.6f + sin(4 * PI.toFloat() * z) * 0.25f + sin(6 * PI.toFloat() * z) * 0.12f) * e * 20000f).toInt().toShort() }, IntArray(0)).also { sirenClip = it }
    }
    private var beepClip: Clip? = null
    /** an electric pump pushing oil: a steady whine with its gears in it, that joins on to the next half second */
    private var ramsClip: Clip? = null
    private fun rams(): Clip { val n = (SR * 0.5f).toInt(); val r = java.util.Random(5); var lp = 0f; return Clip(SR, ShortArray(n) { val t = it / SR.toFloat(); val w = 2 * PI.toFloat() * t; lp += (r.nextFloat() * 2f - 1f - lp) * 0.25f; val v = 0.42f * sin(w * 236f) + 0.26f * sin(w * 472f + 0.5f) + 0.20f * sin(w * 708f) * (0.7f + 0.3f * sin(w * 24f)) + 0.10f * sin(w * 1416f) + 0.22f * lp; (v * min(1f, t / 0.05f) * min(1f, (0.5f - t) / 0.08f) * 17000f).toInt().coerceIn(-32000, 32000).toShort() }, IntArray(0)) }
    private fun beep(): Clip = beepClip ?: Clip(SR, ShortArray((SR * 0.07f).toInt()) { val t = it / SR.toFloat(); (sin(2 * PI.toFloat() * 2050f * t) * min(1f, t / 0.003f) * min(1f, (0.07f - t) / 0.01f) * 15000f).toInt().toShort() }, IntArray(0)).also { beepClip = it }

    /** the soft "plop" of a menu button */
    fun ui(back: Boolean = false) = event(EV_UI, if (back) 2f else 1f)

    /** one-shot sound at a world position (NaN = at the player): type, strength, x, y, kind (what was hit / boat type) */
    fun event(type: Float, strength: Float, x: Float = Float.NaN, y: Float = Float.NaN, kind: Float = 0f) {
        if (events.size < 48) events.add(floatArrayOf(type, strength, x, y, kind))
    }

    private var thread: Thread? = null
    private var appCtx: Context? = null
    fun start(ctx: Context? = null) {
        if (ctx != null) appCtx = ctx.applicationContext
        if (thread != null) return
        running = true
        thread = Thread({ try { if (bank.isEmpty()) appCtx?.let { loadBank(it) }; boom(); crash(); glass(); loop() } catch (_: Throwable) { } }, "audio").apply { priority = Thread.MAX_PRIORITY - 1; isDaemon = true; start() }
    }
    fun stop() { running = false; thread?.join(300); thread = null }

    // ================================================================ the sound bank
    private const val SR = 24000
    private const val N = 512
    private class Clip(val sr: Int, val pcm: ShortArray, val marks: IntArray) { val n = pcm.size; val step = sr / SR.toFloat() }

    /** Click sounds for the menus, built once each: 1 tick, 2 soft pop, 3 glass bell, 4 wood block, 5 water drop.
     *  Plain additive synthesis with a fast attack and an exponential decay: short, quiet, never harsh. */
    private val uiTones = HashMap<Int, Clip>()
    private fun uiTone(style: Int, back: Boolean): Clip = uiTones.getOrPut(style * 2 + if (back) 1 else 0) {
        val semis = if (back) -5f else 0f
        val k = 2f.pow(semis / 12f)
        val dur = when (style) { 1 -> 0.035f; 2 -> 0.09f; 3 -> 0.45f; 4 -> 0.08f; else -> 0.16f }
        val n = (SR * dur).toInt()
        val pcm = ShortArray(n)
        for (i in 0 until n) {
            val t = i / SR.toFloat()
            val att = min(1f, t / 0.0015f)
            val v = when (style) {
                1 -> sin(2 * PI.toFloat() * 2400f * k * t) * exp(-t * 140f) * 0.6f + sin(2 * PI.toFloat() * 4100f * k * t) * exp(-t * 220f) * 0.25f
                2 -> { val f = 520f * k * (1f + 0.9f * exp(-t * 60f)); sin(2 * PI.toFloat() * f * t) * exp(-t * 38f) * 0.8f }
                3 -> (sin(2 * PI.toFloat() * 1318f * k * t) * 0.55f + sin(2 * PI.toFloat() * 2637f * k * t) * 0.22f * exp(-t * 9f) + sin(2 * PI.toFloat() * 3952f * k * t) * 0.1f * exp(-t * 14f)) * exp(-t * 7.5f)
                4 -> (sin(2 * PI.toFloat() * 880f * k * t) * 0.6f + sin(2 * PI.toFloat() * 2310f * k * t) * 0.3f * exp(-t * 60f)) * exp(-t * 55f)
                else -> { val f = 900f * k * (1f + 1.4f * (1f - exp(-t * 30f))); sin(2 * PI.toFloat() * f * t) * exp(-t * 26f) * 0.7f }
            }
            pcm[i] = (v * att * 26000f).toInt().coerceIn(-32767, 32767).toShort()
        }
        Clip(SR, pcm, IntArray(0))
    }
    /** An explosion: the crack of the blast, the deep thump that follows (a falling low tone under filtered
     *  noise), the long rolling rumble and the crackle of burning debris. */
    private var boomClip: Clip? = null
    /** The fatal crash itself: the hull caving in (a heavy low thud, fibreglass and wood cracking - low, splintery
     *  snaps, nothing tinkly), the tank rupturing and the fuel catching with a deep WHUMP that swells into a roar. */
    private var crashClip: Clip? = null
    private fun crash(): Clip = crashClip ?: run {
        val r = java.util.Random(17); val n = (SR * 3.6f).toInt(); val pcm = FloatArray(n)
        var a1 = 0f; var a2 = 0f; var b1 = 0f; var b2 = 0f; var c1 = 0f; var c2 = 0f; var ph = 0f
        for (i in 0 until n) {
            val t = i / SR.toFloat(); val w = r.nextFloat() * 2f - 1f
            // the hit: a dark noise slam and a 55 -> 30 Hz body thud
            a1 += (w - a1) * 0.12f; a2 += (a1 - a2) * 0.12f
            val slam = a2 * min(1f, t / 0.003f) * exp(-t * 18f) * 2.6f
            val f = 30f + 25f * exp(-t * 9f); ph += 2 * PI.toFloat() * f / SR
            val thud = sin(ph) * min(1f, t / 0.004f) * exp(-t * 5f) * 1.0f
            // the ignition: 0.28 s in, a swelling WHUMP (very low noise opening up) and the fire taking hold
            val ti = t - 0.28f
            var whump = 0f; var roar = 0f
            if (ti > 0f) {
                val open = 0.003f + 0.035f * exp(-((ti - 0.18f) * (ti - 0.18f)) / 0.03f)
                b1 += (w - b1) * open; b2 += (b1 - b2) * open
                whump = b2 * 10f * min(1f, ti / 0.06f) * exp(-ti * 1.6f)
                c1 += (w - c1) * 0.06f; c2 += (c1 - c2) * 0.06f
                roar = (c1 - c2 * 0.5f) * 0.9f * min(1f, ti / 0.4f) * exp(-max(0f, ti - 0.8f) * 1.3f)
            }
            pcm[i] = slam + thud + whump + roar
        }
        // the hull breaking up: low splintering cracks in the first 0.4 s (band-limited bursts, 250-1200 Hz)
        repeat(26) {
            val t0 = r.nextFloat().pow(1.8f) * 0.45f; val fc = 250f + r.nextFloat() * 950f
            val a = 0.55f * exp(-t0 * 4f) * (0.4f + r.nextFloat()); val len = (SR * (0.025f + r.nextFloat() * 0.05f)).toInt(); val i0 = (t0 * SR).toInt()
            var lp = 0f; var lp2 = 0f; val k = coef(fc)
            for (q in 0 until len) { val i = i0 + q; if (i >= n) break; val x = r.nextFloat() * 2f - 1f; lp += (x - lp) * k; lp2 += (lp - lp2) * k * 0.6f
                pcm[i] += (lp - lp2) * a * 4f * exp(-q / (len * 0.3f)) }
        }
        var mx = 0f; for (v in pcm) mx = max(mx, abs(v))
        Clip(SR, ShortArray(n) { (kotlin.math.tanh(pcm[it] / mx * 1.5f) / kotlin.math.tanh(1.5f) * 30000f).toInt().coerceIn(-32767, 32767).toShort() }, IntArray(0)).also { crashClip = it }
    }
    private var radioClip: Clip? = null
    private fun radio(): Clip = radioClip ?: run {
        val r = java.util.Random(31); val n = (SR * 1.25f).toInt(); val pcm = ShortArray(n); var hp = 0f; var lp = 0f; var lp2 = 0f; var ph = 0f; var f1 = 0f; var f2 = 0f; var syl = 0f; var form = 700f; var beep = 0f
        for (i in 0 until n) {
            val t = i / SR.toFloat(); val w = r.nextFloat() * 2f - 1f
            if (i % (SR / 7) == 0) { syl = 0.35f + 0.65f * r.nextFloat(); form = 420f + 700f * r.nextFloat() }
            // hiss through a small loudspeaker
            lp += (w - lp) * 0.55f; hp += (lp - hp) * 0.12f; val hiss = (lp - hp) * 0.32f
            // the voice: a buzz through one moving formant, chopped into syllables
            val talk = t > 0.10f && t < 0.98f
            ph += (108f + 22f * sin(t * 9f)) / SR; if (ph > 1f) ph -= 1f
            val buzz = (if (ph < 0.18f) 1f else -0.22f); val k = 2f * PI.toFloat() * form / SR
            f1 += k * (buzz - 0.35f * f1 - f2); f2 += k * f1
            val e = if (talk) syl * (0.5f + 0.5f * sin(t * 44f).coerceAtLeast(-0.4f)) else 0f
            lp2 += ((f1 * 0.5f * e) - lp2) * 0.6f
            beep += 2f * PI.toFloat() * 1560f / SR
            val end = if (t in 1.06f..1.17f) sin(beep) * 0.32f else 0f
            val open = min(1f, t / 0.004f) * min(1f, (1.25f - t) / 0.01f); val click = if (t < 0.012f) w * 0.9f else 0f
            pcm[i] = (((lp2 * 0.8f + hiss * (if (t < 1.04f) 1f else 0.4f) + end) * open + click).coerceIn(-1f, 1f) * 26000f).toInt().toShort()
        }
        Clip(SR, pcm, IntArray(0)).also { radioClip = it }
    }
    private fun boom(): Clip = boomClip ?: run {
        // no white-noise crack and no crackle (that read as fireworks): a soft-edged blast front, a deep falling
        // thump, the WHOOMP of the fuel catching (dark noise swelling and opening up), the roar of the fireball
        // burning for a couple of seconds, and the long rumble rolling off the buildings
        val r = java.util.Random(9); val n = (SR * 4.5f).toInt(); val pcm = FloatArray(n)
        var a1 = 0f; var a2 = 0f; var b1 = 0f; var b2 = 0f; var c1 = 0f; var c2 = 0f; var c3 = 0f; var ph = 0f; var rh = 0f
        for (i in 0 until n) {
            val t = i / SR.toFloat()
            val w = r.nextFloat() * 2f - 1f
            // blast front: low-passed noise, 4 ms attack, gone in ~80 ms
            a1 += (w - a1) * 0.18f; a2 += (a1 - a2) * 0.18f
            val front = a2 * min(1f, t / 0.004f) * exp(-t * 28f) * 2.2f
            // the thump: 70 Hz falling to 24 Hz
            val f = 24f + 46f * exp(-t * 5f); ph += 2 * PI.toFloat() * f / SR
            val thump = sin(ph) * min(1f, t / 0.006f) * exp(-t * 2.6f) * 1.1f
            // whoomp: very dark noise whose filter opens over the first 0.35 s then closes
            val open = 0.004f + 0.03f * exp(-((t - 0.3f) * (t - 0.3f)) / 0.05f)
            b1 += (w - b1) * open; b2 += (b1 - b2) * open
            val whoomp = b2 * 9f * min(1f, t / 0.05f) * exp(-t * 1.4f)
            // fire roar: mid noise, slowly breathing, holding ~2.5 s
            c1 += (w - c1) * 0.05f; c2 += (c1 - c2) * 0.05f
            rh += 2 * PI.toFloat() * (1.3f + 0.6f * sin(t * 0.7f)) / SR
            val roar = (c1 - c2 * 0.6f) * 1.3f * smoothIn(t, 0.1f, 0.5f) * exp(-max(0f, t - 1.2f) * 1.1f) * (0.75f + 0.25f * sin(rh))
            // rumble: the deepest part, rolling away for seconds
            c3 += (c2 - c3) * 0.02f
            val rumble = c3 * 26f * min(1f, t * 8f) * exp(-t * 0.75f)
            pcm[i] = front + thump + whoomp + roar + rumble
        }
        // a soft limiter instead of hard peaks
        var mx = 0f; for (v in pcm) mx = max(mx, abs(v))
        Clip(SR, ShortArray(n) { (kotlin.math.tanh(pcm[it] / mx * 1.6f) / kotlin.math.tanh(1.6f) * 30000f).toInt().coerceIn(-32767, 32767).toShort() }, IntArray(0)).also { boomClip = it }
    }
    private fun smoothIn(t: Float, a: Float, b: Float): Float { val x = ((t - a) / (b - a)).coerceIn(0f, 1f); return x * x * (3f - 2f * x) }
    /** a windscreen bursting: a sharp crunch, then the shards tinkling down */
    private var glassClip: Clip? = null
    private fun glass(): Clip = glassClip ?: run {
        val r = java.util.Random(5); val n = (SR * 1.3f).toInt(); val pcm = FloatArray(n)
        var prev = 0f
        for (i in 0 until n) {
            val t = i / SR.toFloat(); val w = r.nextFloat() * 2f - 1f
            val hp = w - prev; prev = w
            pcm[i] = hp * exp(-t * 18f) * 0.8f
        }
        repeat(70) {
            val t0 = 0.02f + r.nextFloat().pow(1.6f) * 1.0f; val f = 3000f + r.nextFloat() * 6000f; val dec = 30f + r.nextFloat() * 60f
            val a = 0.25f * exp(-t0 * 1.5f) * (0.4f + r.nextFloat())
            val i0 = (t0 * SR).toInt(); val len = (SR * 0.12f).toInt()
            for (k in 0 until len) { val i = i0 + k; if (i >= n) break; val tt = k / SR.toFloat(); pcm[i] += sin(2 * PI.toFloat() * f * tt) * exp(-tt * dec) * a }
        }
        var mx = 0f; for (v in pcm) mx = max(mx, abs(v))
        Clip(SR, ShortArray(n) { (pcm[it] / mx * 26000f).toInt().coerceIn(-32767, 32767).toShort() }, IntArray(0)).also { glassClip = it }
    }

    /** the fuel pump: a motor's whine with its ripple and a gurgle of liquid (low noise with a slow wobble), 1.05 s so
     *  the next second's clip overlaps it a little */
    private var pumpClip: Clip? = null
    private fun pump(): Clip = pumpClip ?: run {
        val r = java.util.Random(41); val n = (SR * 1.05f).toInt(); val pcm = FloatArray(n)
        var a = 0f; var b = 0f; var ph = 0f
        for (i in 0 until n) {
            val t = i / SR.toFloat(); val w = r.nextFloat() * 2f - 1f
            a += (w - a) * 0.08f; b += (a - b) * 0.08f
            ph += 2 * PI.toFloat() * (118f + 3f * sin(t * 31f)) / SR
            val motor = (sin(ph) * 0.35f + sin(ph * 2f) * 0.18f + sin(ph * 3f) * 0.07f) * (0.85f + 0.15f * sin(t * 2 * PI.toFloat() * 24f))
            val gurgle = b * 3.2f * (0.6f + 0.4f * sin(t * 2 * PI.toFloat() * (5f + 2f * sin(t * 3f))))
            val env = min(1f, t / 0.03f) * min(1f, (1.05f - t) / 0.05f)
            pcm[i] = (motor + gurgle) * env
        }
        var mx = 0f; for (v in pcm) mx = max(mx, abs(v))
        Clip(SR, ShortArray(n) { (pcm[it] / mx * 22000f).toInt().coerceIn(-32767, 32767).toShort() }, IntArray(0)).also { pumpClip = it }
    }
    /** the low-fuel alarm: two short square-ish beeps, like a dashboard's */
    private var alarmClip: Clip? = null
    private fun alarm(): Clip = alarmClip ?: run {
        val n = (SR * 0.42f).toInt()
        val pcm = ShortArray(n) { i ->
            val t = i / SR.toFloat()
            val on = (t < 0.13f) || (t > 0.2f && t < 0.33f)
            val tt = if (t < 0.17f) t else t - 0.2f
            val env = if (!on) 0f else min(1f, tt / 0.004f) * min(1f, (0.13f - tt) / 0.01f).coerceAtLeast(0f)
            val v = (sin(2 * PI.toFloat() * 1760f * t) + 0.3f * sin(2 * PI.toFloat() * 5280f * t)) * env * 0.7f
            (v * 26000f).toInt().coerceIn(-32767, 32767).toShort()
        }
        Clip(SR, pcm, IntArray(0)).also { alarmClip = it }
    }
    /** the engine coughing: a few irregular low pops and a sputter of noise */
    private var coughClip: Clip? = null
    private fun cough(): Clip = coughClip ?: run {
        val r = java.util.Random(9); val n = (SR * 0.6f).toInt(); val pcm = FloatArray(n)
        var a = 0f
        val pops = floatArrayOf(0f, 0.09f, 0.15f, 0.31f, 0.38f)
        for (i in 0 until n) {
            val t = i / SR.toFloat(); val w = r.nextFloat() * 2f - 1f
            a += (w - a) * 0.15f
            var v = 0f
            for (p0 in pops) { val d = t - p0; if (d >= 0f && d < 0.08f) v += (sin(2 * PI.toFloat() * 55f * d) * 0.8f + a * 1.6f) * exp(-d * 45f) }
            pcm[i] = v
        }
        var mx = 0f; for (v in pcm) mx = max(mx, abs(v))
        Clip(SR, ShortArray(n) { (pcm[it] / mx * 26000f).toInt().coerceIn(-32767, 32767).toShort() }, IntArray(0)).also { coughClip = it }
    }

    /** the key turning in the barrel: two quick metallic ticks */
    private var keyClip: Clip? = null
    private fun keyClick(): Clip = keyClip ?: run {
        val r = java.util.Random(3); val n = (SR * 0.12f).toInt(); val pcm = FloatArray(n)
        for (i in 0 until n) {
            val t = i / SR.toFloat(); var v = 0f
            for (t0 in floatArrayOf(0f, 0.055f)) { val d = t - t0; if (d >= 0f) v += (sin(2 * PI.toFloat() * 3400f * d) * 0.6f + (r.nextFloat() * 2f - 1f) * 0.5f) * exp(-d * 220f) }
            pcm[i] = v
        }
        var mx = 0f; for (v in pcm) mx = max(mx, abs(v))
        Clip(SR, ShortArray(n) { (pcm[it] / mx * 20000f).toInt().coerceIn(-32767, 32767).toShort() }, IntArray(0)).also { keyClip = it }
    }
    /** the starter motor: a whirring, pulsing crank (the compression strokes), the engine catching with a low burst */
    private var crankClip: Clip? = null
    private fun crank(): Clip = crankClip ?: run {
        val r = java.util.Random(13); val n = (SR * 0.75f).toInt(); val pcm = FloatArray(n)
        var ph = 0f; var a = 0f
        for (i in 0 until n) {
            val t = i / SR.toFloat(); val w = r.nextFloat() * 2f - 1f
            a += (w - a) * 0.2f
            ph += 2 * PI.toFloat() * (180f + 40f * t) / SR
            val pulse = 0.55f + 0.45f * sin(2 * PI.toFloat() * 9f * t)
            val starter = (sin(ph) * 0.4f + sin(ph * 2.3f) * 0.2f + a * 0.5f) * pulse * min(1f, t / 0.02f) * (if (t < 0.5f) 1f else exp(-(t - 0.5f) * 18f))
            val td = t - 0.48f
            val catch = if (td > 0f) (sin(2 * PI.toFloat() * 48f * td) * 0.9f + a * 1.2f) * exp(-td * 9f) * min(1f, td / 0.01f) else 0f
            pcm[i] = starter + catch
        }
        var mx = 0f; for (v in pcm) mx = max(mx, abs(v))
        Clip(SR, ShortArray(n) { (pcm[it] / mx * 24000f).toInt().coerceIn(-32767, 32767).toShort() }, IntArray(0)).also { crankClip = it }
    }

    /** a swallow's twitter: a run of quick high chirps, each a fast up-sweep with a trill, irregular gaps */
    private val swallows = HashMap<Int, Clip>()
    private fun swallow(v: Int): Clip = swallows.getOrPut(v) {
        val r = java.util.Random(31L + v)
        val n = (SR * 1.1f).toInt(); val pcm = FloatArray(n)
        var t0 = 0.02f
        repeat(4 + r.nextInt(5)) {
            val dur = 0.035f + r.nextFloat() * 0.045f
            val f0 = 3600f + r.nextFloat() * 1400f; val f1 = f0 + 1500f + r.nextFloat() * 2200f
            val tr = 90f + r.nextFloat() * 80f
            var ph = 0f
            val i0 = (t0 * SR).toInt(); val i1 = min(n, ((t0 + dur) * SR).toInt())
            for (i in i0 until i1) {
                val u = (i - i0) / ((i1 - i0).toFloat())
                val f = f0 + (f1 - f0) * u + 380f * sin(2 * PI.toFloat() * tr * (i - i0) / SR)
                ph += 2 * PI.toFloat() * f / SR
                val env = sin(PI.toFloat() * u).pow(0.7f)
                pcm[i] += sin(ph) * env * 0.55f + sin(ph * 2f) * env * 0.12f
            }
            t0 += dur + 0.025f + r.nextFloat() * 0.09f
            if (t0 > 1.0f) return@repeat
        }
        Clip(SR, ShortArray(n) { (pcm[it] * 24000f).toInt().coerceIn(-32767, 32767).toShort() }, IntArray(0))
    }
    @Volatile private var bank: Map<String, Clip> = emptyMap()
    private fun loadBank(c: Context) { val m = HashMap<String, Clip>(); loadBank(c, "sfx.bank", m); loadBank(c, "police.bank", m); loadBank(c, "town/town.bank", m); bank = m }
    private fun loadBank(c: Context, file: String, m: HashMap<String, Clip>) {
        try {
            val bytes = c.assets.open(file).use { it.readBytes() }
            val bb = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            if (bb.get() != 'S'.code.toByte() || bb.get() != 'F'.code.toByte() || bb.get() != 'X'.code.toByte() || bb.get() != '1'.code.toByte()) return
            val n = bb.short.toInt() and 0xFFFF
            repeat(n) {
                val ln = bb.get().toInt() and 0xFF
                val nb = ByteArray(ln); bb.get(nb)
                val name = String(nb, Charsets.US_ASCII)
                val sr = bb.int; val frames = bb.int; val nm = bb.int
                val marks = IntArray(nm) { bb.int }
                val pcm = ShortArray(frames)
                bb.asShortBuffer().get(pcm)
                bb.position(bb.position() + frames * 2)
                m[name] = Clip(sr, pcm, marks)
            }
        } catch (_: Throwable) { }
    }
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
    private const val T_CLIP = 0; private const val T_THUD = 1; private const val T_CHURN = 2; private const val T_SUB = 3; private const val T_SCRAPE = 4
    private class Voice(val c: Clip?, val type: Int, val rate: Float, val gain: Float, val pl: Float, val pr: Float,
                        var delay: Int, val lpA: Float, val send: Float, val dur: Float = 0f, val f: Float = 0f) {
        var pos = 0.0; var t = 0f; val lp = OnePole(); val lp2 = OnePole(); var done = false
    }
    private val voices = ArrayList<Voice>()
    private val uiVoices = ArrayList<Voice>()
    private fun play(c: Clip?, gain: Float, rate: Float = 1f, pan: FloatArray = CENTRE, delay: Float = 0f, lp: Float = 20000f, send: Float = 0.3f) {
        if (c == null || gain < 0.002f || voices.size >= 40) return
        voices.add(Voice(c, T_CLIP, rate, gain * pan[2], pan[0], pan[1], (delay * SR).toInt(), coef(lp), send))
    }
    private fun synth(type: Int, gain: Float, dur: Float, pan: FloatArray = CENTRE, delay: Float = 0f, f: Float = 0f, send: Float = 0.3f) {
        if (gain < 0.002f || voices.size >= 40) return
        voices.add(Voice(null, type, 1f, gain * pan[2], pan[0], pan[1], (delay * SR).toInt(), 1f, send, dur, f))
    }
    private val CENTRE = floatArrayOf(0.55f, 0.55f, 1f)

    /** an air horn: the recorded attack, a sustain held as long as wanted (two read heads crossfading over its
     *  steady part), a smooth release; a low reed body under it (a ship's horn has a fuller bottom than the recording),
     *  darker with distance */
    private class Horn(val c: Clip, val rate: Float, val gain: Float, val pl: Float, val pr: Float, var delay: Int, val hold: Float, val lpA: Float) {
        val s0 = c.marks[0].toDouble(); val s1 = c.marks[1].toDouble(); val half = (s1 - s0) / 2.0
        var a = 0.0; var b = -1.0; var held = 0f; var done = false; var env = 0f
        var ph = 0.0; val f0 = 1290.0 * rate * 0.5; val lp = OnePole(); val lp2 = OnePole(); val bodyLp = OnePole()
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
            // the body: a reedy tone an octave under, a touch of vibrato
            ph += f0 * (1.0 + 0.003 * sin(held * 31.0)) / SR; if (ph > 1.0) ph -= 1.0
            val p2 = 2.0 * PI * ph
            val body = bodyLp.lp((sin(p2) + 0.55 * sin(2 * p2) + 0.32 * sin(3 * p2) + 0.18 * sin(4 * p2)).toFloat(), 0.25f) * 0.22f
            return lp2.lp(lp.lp(out + body, lpA), lpA) * gain * env
        }
        private fun at(p: Double): Float { val i = p.toInt().coerceIn(0, c.n - 2); val f = (p - i).toFloat(); return (c.pcm[i] + (c.pcm[i + 1] - c.pcm[i]) * f) / 32768f }
    }
    private val horns = ArrayList<Horn>()

    // ================================================================ engine (granular)
    private class Grain { var active = false; var src = 0.0; var step = 0.0; var k = 0; var len = 1; var gain = 0f }
    private val grains = Array(12) { Grain() }
    private var rpm = 0f; private var grainT = 0f; private var gj = 0; private var gJump = 64; private var lastOn = false
    private val eLp = OnePole(); private val eLp2 = OnePole(); private val burble = OnePole()
    private var shaftPhase = 0.0
    private var engIdle: Loop? = null

    // water + ambience beds
    private var bow: Loop? = null; private var hullLap: Loop? = null; private var lap: Loop? = null; private var gurgle: Loop? = null
    private var rainL: Loop? = null; private var windL: Loop? = null
    private val rushHp = OnePole(); private val rushLp = OnePole(); private val bowLp = OnePole(); private val windLp = OnePole(); private val rainLp = OnePole()
    private var slapT = 1f; private var wakeLeft = 0; private var wakeT = 0f; private var wakeS = 0f; private var wingT = 30f
    private var creakT = 2f; private var farGullT = 10f; private var ternT = 30f
    private var lugPh = 0.0; private var bladePh = 0.0; private val chopLp = OnePole(); private val gurgleLp = OnePole()

    // ACTV boats: one voice per boat (by id), fading in/out as boats come and go
    private class BoatVoice(val id: Int, val eng: Loop?, val wash: Loop?, val base: Float) {
        var g = 0f; var tg = 0f; var pl = 0.5f; var pr = 0.5f; var rate = 1f; var tRate = 1f
        var washG = 0f; var tWash = 0f; var fc = 0.2f; var tFc = 0.2f; var dPrev = -1f; var dop = 1f; var seen = true
        val lp = OnePole(); val lp2 = OnePole()
    }
    private val boatVoices = HashMap<Int, BoatVoice>()
    /** same voices as a list: the sample loop walks it 24,000x/s and a HashMap iterator per sample is garbage */
    private val boatVoiceList = ArrayList<BoatVoice>()
    private val nearBoats = arrayOfNulls<FloatArray>(5); private val nearD2 = FloatArray(5)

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
            engIdle = loopOf("eng_idle"); bow = loopOf("bow"); hullLap = loopOf("hlap"); lap = loopOf("plap") ?: loopOf("lap"); gurgle = loopOf("bubbles")
            rainL = loopOf("rain"); windL = loopOf("wind")
            for ((k, q) in arrayOf("talk", "cafe", "talk", "steps").withIndex()) townL[k] = loopOf(q); calls = (0 until 40).count { clip("call$it") != null }; says = (0 until 40).count { clip("say$it") != null }
        }
        val out = ShortArray(N * 2)
        val l = FloatArray(N); val r = FloatArray(N)
        try {
            while (running) {
                renderBlock(l, r)
                for (i in 0 until N) {
                    out[i * 2] = (soft(l[i]) * 30000f).toInt().toShort()
                    out[i * 2 + 1] = (soft(r[i]) * 30000f).toInt().toShort()
                }
                track.write(out, 0, out.size)
            }
        } finally { track.stop(); track.release() }
    }

    /** gentle limiter: linear up to 0.6, then a smooth knee into +-1 */
    private fun soft(x: Float): Float { val a = abs(x); if (a < 0.6f) return x; val y = 0.6f + 0.4f * tanh((a - 0.6f) / 0.4f); return if (x < 0) -y else y }
    private fun tanh(x: Float): Float { val e = exp(2f * x.coerceIn(-10f, 10f)); return (e - 1f) / (e + 1f) }

    // ================================================================ events
    private fun handle(e: FloatArray) {
        val type = e[0]; val s = e[1]
        val p = pan(e[2], e[3])
        if (type == EV_UI) {
            // the menus' click (on its own bus, never faded out): a short, clean synthesized tone, the sound picked
            // in Settings > Audio; going back plays it a step lower
            val style = com.blazebaal.venice.ui.Settings.clickSound
            if (style == 0) return
            val c = uiTone(style, s > 1.5f)
            val g = 0.5f * com.blazebaal.venice.ui.Settings.volUi
            if (uiVoices.size < 6 && g > 0.001f) uiVoices.add(Voice(c, T_CLIP, 1f, g, 0.55f, 0.55f, 0, coef(12000f), 0f))
            return
        }
        if (menu && type != EV_THUNDER) return                       // nothing of the world while on the menu
        when (type) {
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
                play(clip("scrape"), 0.28f, rr(0.75f, 0.95f), p, lp = 3500f)
                synth(T_SCRAPE, 0.22f, 0.5f, p)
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
                play(swallow(rnd.nextInt(4)), 0.32f * pg[2] * max(0.3f, s), rr(0.94f, 1.06f), pg, lp = 12000f, send = 0.45f)
            }
            EV_EXPLODE -> {
                val pg = pan(e[2], e[3])
                play(boom(), 1.0f, 1f, floatArrayOf(pg[0], pg[1], 1f), lp = 9000f, send = 0.75f)
            }
            EV_CRASH -> { val pg = pan(e[2], e[3]); play(crash(), 1.0f, 1f, floatArrayOf(pg[0], pg[1], 1f), lp = 9000f, send = 0.6f) }
            EV_GLASS -> { val pg = pan(e[2], e[3]); play(glass(), 0.7f, rr(0.95f, 1.05f), floatArrayOf(pg[0], pg[1], 1f), lp = 16000f, send = 0.35f) }
            EV_PUMP -> play(pump(), 0.45f * max(0.3f, s), 1f, CENTRE, lp = 12000f, send = 0.15f)
            EV_FUEL_ALARM -> play(alarm(), 0.5f * max(0.3f, s), 1f, CENTRE, lp = 16000f, send = 0.05f)
            EV_COUGH -> play(cough(), 0.7f * max(0.3f, s), rr(0.9f, 1.1f), CENTRE, lp = 6000f, send = 0.2f)
            EV_KEY -> play(keyClick(), 0.5f, rr(0.95f, 1.05f), CENTRE, lp = 16000f, send = 0.05f)
            EV_REEL -> { play(keyClick(), 0.18f * s, rr(1.6f, 1.9f), p, lp = 9000f, send = 0.05f); play(keyClick(), 0.12f * s, rr(1.7f, 2.0f), p, 0.045f, lp = 9000f, send = 0.05f) }
            EV_GRIP -> play(grip(), 0.45f * s, rr(0.92f, 1.08f), p, lp = 6000f, send = 0.08f)
            EV_BAIL -> play(bail(), 0.40f * s, rr(0.96f, 1.05f), p, lp = 14000f, send = 0.08f)
            EV_ICE -> play(ice(), 0.6f * s, rr(0.93f, 1.07f), p, lp = 12000f, send = 0.12f)
            EV_ROPE -> { play(pick("creak", 2), 0.3f * s, rr(1.1f, 1.3f), p, send = 0.3f); synth(T_SCRAPE, 0.08f * s, 0.25f, p, 0.25f); play(pick("clank", 2), 0.15f * s, rr(1.2f, 1.4f), p, 0.6f, lp = 4000f, send = 0.3f) }
            EV_OAR -> { play(clip("bump"), 0.12f * s, rr(1.4f, 1.7f), p, lp = 1800f, send = 0.5f); play(pick("creak", 2), 0.22f * s, rr(0.8f, 0.95f), p, 0.08f, send = 0.4f) }
            EV_GUN -> {
                val far = if (e[2].isNaN()) 0f else hypotL(e[2], e[3]); val q = if (e[2].isNaN()) CENTRE else floatArrayOf(p[0], p[1], 1f); val near = 1f / (1f + (far / 28f).pow(1.3f)); val dull = 14000f / (1f + far / 60f)
                when (e[4].toInt()) {
                    0 -> { play(pick("pistol", 4), 1.15f, rr(0.97f, 1.03f), CENTRE, lp = 16000f, send = 0.55f + 0.45f * nearLand); synth(T_THUD, 0.4f, 0.16f, CENTRE, f = 95f); play(pick("casing", 3), 0.16f, rr(0.95f, 1.08f), CENTRE, 0.42f + 0.12f * rnd.nextFloat(), send = 0.1f) }
                    1 -> { val t = far / 343f; play(pick("pistol", 4), 1.0f / (1f + far / 45f), rr(0.88f, 0.94f), q, t, lp = dull, send = 0.6f); if (far > 40f) play(pick("gunfar", 2), 0.5f * min(1f, far / 90f), rr(0.95f, 1.05f), q, t + 0.02f, lp = 6000f, send = 0.7f) }
                    2 -> play(pick("slide", 4), 0.45f * s, rr(0.95f, 1.05f), CENTRE, lp = 14000f, send = 0.08f)
                    3 -> play(pick("casing", 3), 0.2f * s, rr(0.95f, 1.1f), q, send = 0.1f)
                    4 -> play(pick("hit", 3), 0.95f * near, rr(0.9f, 1.1f), q, far / 343f, lp = dull, send = 0.35f)
                    5 -> { play(pick("clang", 2), 1.0f * near, rr(0.9f, 1.1f), q, far / 343f, lp = dull, send = 0.45f); play(pick("hit", 3), 0.5f * near, 0.8f, q, far / 343f, lp = dull) }
                    6 -> play(clip("pane"), 0.9f * near, rr(0.95f, 1.08f), q, far / 343f, lp = dull, send = 0.35f)
                    7 -> { play(pick("ricochet", 3), 0.6f * near, rr(0.9f, 1.15f), q, far / 343f, lp = dull, send = 0.6f); play(pick("hit", 3), 0.4f * near, 0.7f, q, far / 343f, lp = dull) }
                    8 -> play(pick("whizz", 2), 0.75f, rr(0.9f, 1.15f), q, lp = 14000f, send = 0.15f)
                    9 -> { val t = far / 343f; val g = 1f / (1f + far / 120f); play(clip("burst"), 1.2f * g, 1f, q, t, lp = 15000f, send = 0.8f); play(clip("blast"), 1.1f * g, 1f, q, t, lp = 12000f, send = 0.9f); play(clip("boomfar"), 0.7f * g, 1f, q, t + 0.12f, lp = 5000f, send = 0.9f); for (k in 0..2) play(clip("debris$k"), 0.5f * near, rr(0.9f, 1.1f), q, t + 0.5f + 0.35f * k, lp = dull, send = 0.4f); play(clip("hiss"), 0.55f * near, 1f, q, t + 0.9f, lp = dull, send = 0.2f); synth(T_THUD, 0.8f * g, 0.9f, q, t, f = 42f) }
                    12 -> play(clip("holster"), 0.5f * s, rr(0.95f, 1.05f), CENTRE, send = 0.05f)
                    13 -> play(keyClick(), 0.5f * s, 1.5f, CENTRE, lp = 12000f, send = 0.04f)
                    14 -> { play(pick("splash", 4), 0.35f * near, rr(1.4f, 1.8f), q, far / 343f, lp = dull, send = 0.3f) }
                }
            }
            EV_RADIO -> play(radio(), 0.5f * s, 1f, CENTRE, lp = 5200f, send = 0.08f)
            EV_PARTY -> play(party(), 0.75f * s, 1f, p, lp = 7000f, send = 0.35f)
            EV_SIREN -> { val q = pan(e[2], e[3]); play(farSiren(), 0.7f / (1f + hypotL(e[2], e[3]) / 90f), 1f, floatArrayOf(q[0], q[1], 1f), lp = 2600f, send = 0.6f) }
            EV_RAMS -> play(ramsClip ?: rams().also { ramsClip = it }, 0.16f * s, if (e[4] > 0f) 0.94f else 1.08f, CENTRE, lp = 5200f, send = 0.05f)
            EV_BEEP -> play(beep(), 0.35f * s, 1f, CENTRE, lp = 12000f, send = 0.02f)
            EV_CUFFS -> { for (k in 0 until 5) play(keyClick(), 0.32f * s, rr(1.9f, 2.3f), p, 0.045f * k, lp = 14000f, send = 0.1f); for (k in 0 until 6) play(keyClick(), 0.32f * s, rr(1.8f, 2.2f), p, 0.55f + 0.045f * k, lp = 14000f, send = 0.1f) }
            EV_CRANK -> play(crank(), 0.75f * max(0.3f, s), 1f, CENTRE, lp = 9000f, send = 0.2f)
            EV_THUNDER -> thunder()
        }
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
        val c = clip("horn") ?: return
        if (c.marks.size < 2 || horns.size > 6) return
        val dx = x - lx; val dy = y - ly; val d = hypot(dx, dy)
        val att = 1f / (1f + (d / 70f).pow(2f)) * (if (d > 700f) 0f else 1f)
        if (att < 0.01f) return
        val side = -sin(atan2(dy, dx) - lyaw)
        val pl = 0.5f - 0.45f * side + 0.05f; val pr = 0.5f + 0.45f * side + 0.05f
        // pitch by size: the motonavi are deepest, the motoscafi highest
        val rate = when (kind) { 2 -> 0.36f; 1 -> 0.48f; 3 -> 0.5f; else -> 0.42f } * rr(0.98f, 1.02f)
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
        if (mute && boatG < 0.01f) rpm = 0f
        val sp = (spd / 39f).coerceIn(0f, 1f)
        val load = (1f - (spd / 38f).coerceIn(0f, 1f)) * thr               // pushing hard at low speed = load
        val trimFree = 1f + 0.12f * trim                                     // trimmed out revs a little higher
        val tg = tangle
        val targetRpm = if (!on) 0f else (750f + 5100f * (0.55f * thr + 0.45f * sp) * trimFree - 450f * load * (1f - trim) * 0.5f +
            (if (airborne) 900f * thr else 0f) + 1300f * thr * (1f - propLoad) - 2600f * tg * thr + 750f * revBlip * thr).coerceIn(if (tg > 0.6f) 480f else 650f, 6300f)
        if (on && !lastOn && rpm < 300f) rpm = 220f                         // starting: it catches and spins up
        lastOn = on
        val mv = master * engineVol; val amb = master * ambienceVol
        val still = (1f - spd / 2.5f).coerceIn(0f, 1f)

        while (true) { handle(events.poll() ?: break) }
        if (voices.size > 40) voices.subList(0, voices.size - 40).clear()

        // ---- ACTV boats: the 5 nearest get a voice; the others fade out
        updateBoats(master * trafficVol * (0.4f + 0.6f * engineVol))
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
            play(pick("hslap", 5) ?: pick("slap", 5), g * amb, rr(0.85f, 1.1f), floatArrayOf(rr(0.35f, 0.75f), rr(0.35f, 0.75f), 1f), lp = rr(2500f, 6000f), send = 0.1f)
            if (rnd.nextFloat() < 0.25f) play(pick("plip", 2), 0.12f * amb * still, rr(0.8f, 1.2f), floatArrayOf(rr(0.3f, 0.8f), rr(0.3f, 0.8f), 1f), send = 0.2f)
        }
        if (wakeLeft > 0) {
            wakeT -= N * dt
            if (wakeT <= 0f) {
                wakeT = rr(0.35f, 0.6f); wakeLeft--
                val g = (0.3f + 0.45f * wakeS) * amb.coerceAtLeast(mv)
                play(pick("slap", 5), g, rr(0.55f, 0.75f), CENTRE, lp = 1600f, send = 0.2f)
                if (wakeS > 0.5f) synth(T_THUD, 0.15f * wakeS, 0.3f, CENTRE, f = 60f)
                wakeS *= 0.8f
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

        // engine block parameters
        val eng = clip("eng_grain")
        val idleW = (1f - (rpm - 900f) / 1100f).coerceIn(0f, 1f) * (if (rpm > 150f) 1f else 0f)
        val lvl = (0.45f + 0.55f * rpm / 6300f) * (0.6f + 0.4f * thr) * (if (airborne) 0.8f else 1f) * (rpm / 650f).coerceIn(0f, 1f)
        val tone = coef(1100f + 5500f * thr + rpm * 0.35f + 1500f * (1f - propLoad))
        val wet = 0.22f + 0.5f * nearLand
        // everything below is fixed for the whole block: it used to be recomputed per sample
        // (24,000x/s) -- two pow(), a dozen coef() table lookups with float maths, the wind mix
        val coef7000 = coef(7000f); val coef140 = coef(140f); val coef700 = coef(700f)
        val coef400 = coef(400f); val coefRush = coef(2200f + 2500f * sp); val coefBow = coef(900f + 4200f * sp)
        val coefGurgle = coef(1400f + 1200f * thr); val coefRain = coef(3000f + 6000f * rain)
        val bowGain = 0.02f + 0.8f * sp.pow(1.25f)
        val windMix = wind * 0.6f + sp.pow(1.5f) * 0.2f
        val coefWind = coef(400f + 1800f * min(1f, windMix))

        for (i in 0 until N) {
            fade += (targetFade - fade) * 0.0005f
            // an unloaded prop spins up fast, and the load comes back just as quickly when it bites again
            rpm += (targetRpm - rpm) * (if (propLoad < 0.9f) 0.0007f else if (targetRpm > rpm) 0.00018f else 0.00035f)
            var send = 0f
            // ---------------- your outboard
            var e = 0f
            if (rpm > 120f && eng != null && eng.marks.size >= 8) {
                val f = rpm / 30f
                grainT += 1f
                val spacing = SR / f
                if (grainT >= spacing) {
                    grainT -= spacing
                    // weed in the prop: the engine is lugging, now and then a cylinder misses
                    if (tg < 0.05f || rnd.nextFloat() > tg * 0.28f * (0.3f + thr)) spawnGrain(eng, f)
                }
                var g = 0f
                for (gr in grains) {
                    if (!gr.active) continue
                    val p = gr.src + gr.k * gr.step
                    val ip = p.toInt(); val fr = (p - ip).toFloat()
                    val a = eng.pcm[ip].toFloat(); val b = eng.pcm[ip + 1].toFloat()
                    g += (a + (b - a) * fr) * WIN[(gr.k * 1023) / gr.len] * gr.gain
                    if (++gr.k >= gr.len) gr.active = false
                }
                e = g * (1f / 32768f) * (0.55f + 0.45f * (1f - idleW))
                engIdle?.let { e += it.next((rpm / 900f).coerceIn(0.6f, 1.7f)) * idleW * 0.9f }
                e = eLp2.lp(eLp.lp(e, tone), coef7000)
                // gearcase whine at speed, exhaust burble in the water at idle
                shaftPhase += rpm / 60f / 2.08f * 13f / SR; if (shaftPhase > 1.0) shaftPhase -= 1.0
                e += sin(2.0 * PI * shaftPhase).toFloat() * 0.012f * sp
                e += burble.lp(noise(), coef140) * (0.5f - thr * 0.4f) * 0.12f * (rpm / 900f).coerceAtMost(1f)
                // labouring against the weed: an uneven surge, and the blades chopping through it
                if (tg > 0.02f) {
                    lugPh += (4.0 + 3.0 * rnd.nextFloat()) / SR
                    e *= 1f - 0.4f * tg * (0.5f + 0.5f * sin(2.0 * PI * lugPh).toFloat())
                    bladePh += rpm / 60f / 2.08f * 3f / SR; if (bladePh > 1.0) bladePh -= 1.0
                    val chop = sin(PI * bladePh).toFloat().pow(10f)
                    e += chopLp.lp(noise(), coef700) * chop * tg * (0.2f + thr) * 1.6f
                    e += sin(2.0 * PI * shaftPhase).toFloat() * 0.03f * tg * thr       // the gearcase whining under the strain
                }
                e *= lvl
            } else grainT = 0f
            e *= mv * 2.8f
            // prop gurgle: the exhaust bubbling out through the hub, churned water at low speed
            if (on && rpm > 300f) gurgle?.let { e += gurgleLp.lp(it.next(0.8f + 0.5f * thr), coefGurgle) * (0.12f + 0.55f * thr) * (1f - sp * 4f).coerceIn(0f, 1f) * (1f + tg) * mv }
            send += e * 0.12f
            // ---------------- water along your hull
            var w = 0f
            bow?.let { w += bowLp.lp(it.next(0.75f + 0.6f * sp), coefBow) * bowGain * (if (airborne) 0.12f else 1f) }
            val wn = noise()
            w += rushLp.lp(wn - rushHp.lp(wn, coef400), coefRush) * sp * sp * 0.07f * (if (airborne) 0.1f else 1f)
            w *= mv
            hullLap?.let { w += it.next(1f) * (1f - sp * 4f).coerceIn(0f, 1f) * (0.5f + 5f * waveAmp) * amb }
            lap?.let { w += it.next(1f) * nearLand * (1f - sp * 3f).coerceIn(0f, 1f) * 0.7f * amb }
            boatG += ((if (mute) 0f else 1f) - boatG) * 0.003f
            e *= boatG; w *= boatG; duck += (duckTo - duck) * 0.0004f
            var rl = 0f; var rr2 = 0f
            var sl = (e + w) * (1f - duck); var sr = sl
            // ---------------- ACTV boats
            for (bvi in boatVoiceList.indices) { val bv = boatVoiceList[bvi]
                bv.g += (bv.tg - bv.g) * 0.0015f
                if (bv.g < 0.0005f && bv.tg == 0f) continue
                bv.rate += (bv.tRate - bv.rate) * 0.002f; bv.washG += (bv.tWash - bv.washG) * 0.002f; bv.fc += (bv.tFc - bv.fc) * 0.003f
                var v = (bv.eng?.next(bv.rate * bv.base * bv.dop) ?: 0f)
                v += (bv.wash?.next(0.62f * bv.dop) ?: 0f) * bv.washG
                v = bv.lp2.lp(bv.lp.lp(v, bv.fc), bv.fc) * bv.g
                sl += v * bv.pl; sr += v * bv.pr
                send += v * 0.4f
            }
            // ---------------- one-shot voices
            var k = 0
            while (k < voices.size) {
                val vc = voices[k]
                if (vc.delay > 0) { vc.delay--; k++; continue }
                val s = voice(vc)
                if (vc.done) { voices.removeAt(k); continue }
                val o = s * vc.gain * master * sfxVol
                sl += o * vc.pl; sr += o * vc.pr
                send += o * vc.send
                k++
            }
            var h = 0
            while (h < horns.size) {
                val hn = horns[h]
                val s = hn.next() * master * trafficVol
                if (hn.done) { horns.removeAt(h); continue }
                sl += s * hn.pl; sr += s * hn.pr; send += s * 0.7f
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
            // ---------------- the ambulance's siren: its own two tones
            if (siren || sirenEnv > 0.001f) {
                sirenEnv += ((if (siren) 1f else 0f) - sirenEnv) * 0.0004f
                sirenT += 1f / SR
                val fq = if (sirenAmb) (if ((sirenT / 0.52f).toInt() % 2 == 0) 392.0 else 660.0) else if ((sirenT / 0.6f).toInt() % 2 == 0) 650.0 else 950.0
                sirenPh += fq / SR; if (sirenPh > 1.0) sirenPh -= 1.0
                val sq = if (sirenPh < 0.5) 1f else -1f
                val v = sirenLp.lp(sq, if (sirenAmb) 0.32f else 0.18f) * (if (sirenAmb) 0.075f else 0.06f) * sirenEnv * master * sirenVol
                sl += v * 0.55f; sr += v * 0.55f; send += v * (if (sirenAmb) 0.7f else 0.4f)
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
    /** one firing pulse of the recorded outboard, read at rate r, Hann-windowed over two periods */
    private fun spawnGrain(c: Clip, fire: Float) {
        val nm = c.marks.size / 2
        // walk the pulses in order (keeps the cylinder-to-cylinder variation), now and then jump elsewhere
        if (--gJump <= 0) { gJump = 48 + rnd.nextInt(64); gj = (rnd.nextInt(nm / 4) * 4 + (gj and 3)) % nm }
        gj = (gj + 1) % nm
        val centre = c.marks[gj * 2]; val period = c.marks[gj * 2 + 1] / 16f
        val r = (fire / 103f).pow(0.4f).coerceIn(0.72f, 1.35f) * c.step
        val len = (2f * period / r).toInt().coerceIn(16, 4000)
        val overlap = len / (SR / fire)
        val g = rr(0.9f, 1.1f) / max(1f, overlap / 2f).pow(0.7f)
        for (gr in grains) if (!gr.active) {
            gr.active = true; gr.src = (centre - period).toDouble().coerceAtLeast(0.0); gr.step = r.toDouble(); gr.k = 0; gr.len = len; gr.gain = g
            // never read past the end
            if (gr.src + len * r >= c.n - 2) gr.len = ((c.n - 3 - gr.src) / r).toInt().coerceAtLeast(1)
            return
        }
    }

    private fun voice(vc: Voice): Float {
        vc.t += 1f / SR
        when (vc.type) {
            T_CLIP -> {
                val c = vc.c!!
                val ip = vc.pos.toInt()
                if (ip >= c.n - 1) { vc.done = true; return 0f }
                val fr = (vc.pos - ip).toFloat()
                val s = (c.pcm[ip] + (c.pcm[ip + 1] - c.pcm[ip]) * fr) / 32768f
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
            T_SCRAPE -> {
                if (vc.t > vc.dur) { vc.done = true; return 0f }
                val x = vc.t / vc.dur; val n = noise()
                return (n - vc.lp.lp(n, coef(1800f))) * sin(PI * x).toFloat() * (0.6f + 0.4f * sin(vc.t * 90f)) * 0.7f
            }
        }
        vc.done = true; return 0f
    }

    /** ACTV boats: engines by type and rpm, bow wash by speed, distance (air absorption), doppler */
    private fun updateBoats(mv: Float) {
        val list = boats
        for (bv in boatVoices.values) bv.seen = false
        // the 5 nearest, by squared distance into reused arrays: sortedBy allocated two lists
        // and recomputed hypot() on every comparison, 47x a second
        var nearN = 0
        for (li in list.indices) {
            val b = list[li]; val dx = b[0] - lx; val dy = b[1] - ly; val d2 = dx * dx + dy * dy
            var pos = nearN
            while (pos > 0 && nearD2[pos - 1] > d2) pos--
            if (pos < 5) {
                val top = min(nearN, 4)
                for (j in top downTo pos + 1) { nearBoats[j] = nearBoats[j - 1]; nearD2[j] = nearD2[j - 1] }
                nearBoats[pos] = b; nearD2[pos] = d2
                if (nearN < 5) nearN++
            }
        }
        val near = nearBoats
        val blockDt = N / SR.toFloat()
        val sinLyaw = sin(lyaw); val cosLyaw = cos(lyaw)
        for (ni in 0 until nearN) { val b = near[ni]!!
            val id = if (b.size > 7) b[7].toInt() else (b[0].toInt() * 31 + b[1].toInt())
            val kind = b[3].toInt()
            val bv = boatVoices.getOrPut(id) {
                val (eng, base) = when (kind) { 2 -> "dsl_md22" to 0.8f; 1 -> "dsl_hood" to 0.85f; 3 -> "dsl_big" to 1f; 9 -> "eng_idle" to 1.3f; else -> "dsl_md22" to 0.95f }
                BoatVoice(id, loopOf(eng) ?: loopOf("dsl_big"), loopOf("bow"), base).also { boatVoiceList.add(it) }
            }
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
            bv.tg = att * mv * (0.4f + 0.6f * rpm) * 2.6f * (1f + 0.6f * astern)
            bv.tRate = 0.82f + 0.42f * rpm + 0.015f * spd + 0.08f * astern
            bv.tWash = (spd / 6f).coerceIn(0f, 1f) * 0.6f + astern * 0.9f
            // air absorption: distant boats lose their top; an engine under load opens up
            bv.tFc = coef((700f + 3800f * rpm + 2000f * astern) / (1f + d / 60f) + 250f)
            // doppler from the change of distance (gentle: boats are slow)
            if (bv.dPrev >= 0f) {
                val vr = ((d - bv.dPrev) / blockDt).coerceIn(-20f, 20f)
                bv.dop += (343f / (343f + vr) - bv.dop) * 0.1f
            }
            bv.dPrev = d
        }
        val it = boatVoices.values.iterator()
        while (it.hasNext()) {
            val bv = it.next()
            if (!bv.seen) { bv.tg = 0f; bv.tWash = 0f; if (bv.g < 0.0005f) { it.remove(); boatVoiceList.remove(bv) } }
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
