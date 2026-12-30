// One call for the whole crew. The driver's phone runs it, as when he is alone (jobs/PoliceRun); whoever is aboard has the same call on his own screen: the state of it whole two or three
// times a second (core/net/Mirror), the boat it is about eight times, and every word, sound and line as it comes. What he taps goes to the driver's phone, which does it as if it had been
// tapped there: anybody aboard can answer, order, check, decide. The money is everybody's. Whoever comes aboard in the middle, or comes back after his line was cut, has it all with the
// next state: nothing has to be caught up with. Topics: mate/<crew>/st (state), /at (where the boat is), /ev (what was said and heard), /do (a tap).
package com.blazebaal.venice.jobs

import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.core.net.*
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.GameState
import kotlin.math.*

object CrewLink {
    /** everything of the police's a friend aboard has to see */
    class State(@JvmField var run: Pursuit?, @JvmField var gone: Pursuit?, @JvmField var line: PoliceRun.Line?, @JvmField var big: PoliceRun.MissionOffer?, @JvmField var mission: PoliceMission?, @JvmField var going: PatrolRadio.Incident?, @JvmField var gut: Instinct?,
                @JvmField var siren: Boolean, @JvmField var radio: Boolean, @JvmField var search: Boolean, @JvmField var standing: Float, @JvmField var canBoard: Boolean, @JvmField var hint: String, @JvmField var hull: String, @JvmField var boarder: Int, @JvmField var desk: Int, @JvmField var direct: Boolean,
                @JvmField var wpX: Float, @JvmField var wpY: Float, @JvmField var wpName: String, @JvmField var lamp: FloatArray, @JvmField var speaker: Boolean, @JvmField var wall: Long)
    enum class Do { ANSWER, BIG, ORDER, BOARD, SIREN, LAMP, RADIO, PAPERS, ACT, VERDICT, REPLY, TONE, GUT, STOP, PURSUE, SAVED, SKIP, RAID, AIM, SPEAK }
    private const val POST = 1; private const val VOICE = 2; private const val SOUND = 3; private const val PAY = 4; private const val CUT = 5; private const val SKIP = 6
    private const val STATE_S = 0.38f; private const val AT_S = 0.12f; const val PAY_MOST = 6000f
    private var stT = 0f; private var atT = 0f; private var seq = 0; private var wired = false; private var world: WorldMap? = null
    /** the driver, with somebody aboard */ val sharing get() = Wire.shared && !CrewRun.riding && CrewRun.aboard.isNotEmpty() && PoliceRun.on
    /** the crew you are of, "" none */ private val crew get() = CrewRun.crews?.let { if (CrewRun.riding) it.id else it.own } ?: ""
    private fun of(m: Mail, what: String) = crew.isNotEmpty() && m.topic == "mate/$crew/$what"
    private fun fromDriver(m: Mail) = CrewRun.riding && m.who == CrewRun.driverWho; private fun fromMate(m: Mail) = !CrewRun.riding && CrewRun.aboard.any { it.first == m.who }
    private fun wire() { if (wired) return; wired = true
        Wire.post.on("mate/") { m -> try { when {
            of(m, "st") && fromDriver(m) -> piece(m.data); of(m, "at") && fromDriver(m) -> java.io.DataInputStream(java.io.ByteArrayInputStream(m.data)).run { val at = readDouble(); val n = readUnsignedByte(); repeat(n) { told(readInt()).put(readFloat(), readFloat(), readFloat(), readFloat(), at, Wire.now()) } }
            of(m, "ev") && fromDriver(m) -> java.io.DataInputStream(java.io.ByteArrayInputStream(m.data)).run { while (available() > 0) heard(this) }
            of(m, "do") && fromMate(m) -> java.io.DataInputStream(java.io.ByteArrayInputStream(m.data)).run { does(m.who, Do.values()[readUnsignedByte()], readInt(), readFloat(), readFloat()) } } } catch (e: Exception) { android.util.Log.w("Venice", "crew link ${m.topic}", e) } } }

    // ---------------------------------------------------------------- the driver's side
    /** round the police's own frame: what is said and heard in it goes to those aboard too */
    fun begin(w: WorldMap) { wire(); world = w; val on = sharing; Events.ear = if (on) ::posted else null; PoliceVoice.ear = if (on) ::spoken else null; Audio.ear = if (on) ::sounded else null }
    fun end(dt: Float) {
        Events.ear = null; PoliceVoice.ear = null; Audio.ear = null; if (!sharing) { said.reset(); return }; flush()
        atT -= dt; if (atT <= 0f) { atT = AT_S; val l = ArrayList<FloatArray>(); PoliceRun.run?.boat?.let { l.add(floatArrayOf(1f, it.x, it.y, it.heading, it.surge)) }; PoliceRun.last0?.boat?.let { l.add(floatArrayOf(2f, it.x, it.y, it.heading, it.surge)) }; PoliceRun.mission?.boats?.forEach { if (!it.gone) l.add(floatArrayOf(it.id.toFloat(), it.x, it.y, it.h, it.v)) }
            if (l.isNotEmpty()) Wire.post.cast("mate/$crew/at", Post.build { writeDouble(Wire.now()); writeByte(l.size); for (q in l) { writeInt(q[0].toInt()); for (i in 1..4) writeFloat(q[i]) } }) }
        stT -= dt; if (stT > 0f) return; stT = STATE_S; seq = (seq + 1) and 0x7fff; val b = Mirror.pack(Mirror().write(PoliceRun.mirror())); val n = (b.size + 2599) / 2600; if (n > 8) return
        for (i in 0 until n) Wire.post.cast("mate/$crew/st", Post.build { writeShort(seq); writeByte(i); writeByte(n); writeInt(Wire.build); write(b, i * 2600, min(2600, b.size - i * 2600)) })
    }
    private val said = java.io.ByteArrayOutputStream(); private val out = java.io.DataOutputStream(said); private var sounds = 0
    private fun flush() { sounds = 0; if (said.size() == 0) return; val b = said.toByteArray(); said.reset(); if (b.size <= Post.DATA) Wire.post.event("mate/$crew/ev", b) }
    private fun room() { if (said.size() > 1900) flush() }
    private fun posted(text: String, color: Int, sub: String, life: Long, speech: Boolean) { room(); out.writeByte(POST); out.writeUTF(text.take(300)); out.writeInt(color); out.writeUTF(sub.take(160)); out.writeInt(life.toInt()); out.writeBoolean(speech) }
    private fun spoken(text: String, who: PoliceVoice.Who, other: PoliceVoice.Who?, level: Int, at: FloatArray?) { room(); out.writeByte(VOICE); out.writeUTF(text.take(400)); for (w in arrayOf(who, other)) { out.writeUTF(w?.book ?: ""); out.writeBoolean(w?.air == true); out.writeBoolean(w?.loud == true); out.writeFloat(w?.gain ?: 1f) }; out.writeByte(level); out.writeBoolean(at != null); if (at != null) for (i in 0..2) out.writeFloat(at[i]) }
    private fun sounded(e: FloatArray) { if (sounds++ > 10) return; room(); out.writeByte(SOUND); for (i in 0..4) out.writeFloat(e[i]) }
    /** what this call was worth: everybody aboard gets it, once */
    fun paid(eur: Float, stars: Int, what: String) { if (!sharing || eur <= 0f) return; room(); out.writeByte(PAY); out.writeFloat(eur); out.writeByte(stars); out.writeUTF(what.take(160)) }
    /** the picture dark for a moment, on all screens: the one who goes on isn't the one who began */
    var cutT = -1f; private set; private var then: (() -> Unit)? = null
    fun cut(f: () -> Unit) { if (sharing) out.writeByte(CUT); cutT = 0f; then = f }
    private fun cutting(dt: Float) { if (cutT < 0f) return; val was = cutT; cutT += dt; GameState.black = if (cutT < 0.3f) cutT / 0.3f else if (cutT < 0.7f) 1f else (1f - (cutT - 0.7f) / 0.4f).coerceAtLeast(0f); if (was < 0.5f && cutT >= 0.5f) { then?.invoke(); then = null }; if (cutT > 1.1f) { cutT = -1f; GameState.black = 0f } }
    fun tick(dt: Float) { wire(); cutting(dt); loudT -= dt; lampT += dt }

    /** a tap of [who]'s, done here */
    private fun does(who: Int, d: Do, a: Int, f: Float, g: Float) {
        val P = PoliceRun; when (d) {
            Do.ANSWER -> P.answer = a; Do.BIG -> P.tapMission = a; Do.ORDER -> P.tapOrder = true; Do.SIREN -> P.tapSiren = true; Do.LAMP -> P.tapLamp = true; Do.RADIO -> P.tapRadio = true
            Do.BOARD -> if (P.canBoard) { P.boarder = who; P.tapBoard = true }
            Do.PAPERS -> { P.decided = Papers.Verdict.values().getOrNull(a); if (P.decided == Papers.Verdict.ARREST) hands(who) }; Do.ACT -> P.tapAct = PatrolCheck.Act.values().getOrNull(a); Do.VERDICT -> { val v = PatrolCheck.Verdict.values().getOrNull(a); if (v == PatrolCheck.Verdict.ARREST) arrest(who, v) else P.tapVerdict = v }
            Do.REPLY -> P.tapAnswer = a; Do.TONE -> P.tapTone = PatrolCheck.Tone.values().getOrNull(a); Do.GUT -> P.tapGut = a
            Do.SAVED -> P.saved(a, f); Do.STOP -> if (P.choose(a, f)) P.tapStop = true; Do.PURSUE -> if (P.choose(a, f)) P.tapPursue = true
            Do.SKIP -> P.skipCustody = true; Do.RAID -> if (RaidRun.offer != null) RaidRun.tapAnswer = a; Do.AIM -> { lamp = floatArrayOf(f, g); lampT = 0f; lampWho = who; if (a == 1) lampOn = !lampOn }; Do.SPEAK -> speaker(a) }
    }
    private fun hands(who: Int) { if (PoliceRun.boarder != who) PoliceRun.boarder = who }
    /** the handcuffs are put on by whoever says so: if it is the one who was covering, they change places in a dark moment */
    fun arrest(who: Int, v: PatrolCheck.Verdict) { val b = if (PoliceRun.boarder == 0) Wire.me else PoliceRun.boarder; if (b == who || !sharing) PoliceRun.tapVerdict = v else cut { PoliceRun.boarder = who; PoliceRun.tapVerdict = v } }

    // ---------------------------------------------------------------- the searchlight turned by hand, and the loudspeaker
    /** where it is held against the bow, down (rad); seconds since; by whom. NaN: it turns by itself */ @Volatile var lamp = floatArrayOf(Float.NaN, 0f); private var lampT = 99f; private var lampWho = 0; @Volatile var lampOn = false
    /** the passenger has it in his hand: he looks, it follows */ @Volatile var holdLamp = false
    val lampHeld get() = !lamp[0].isNaN() && lampT < 3f
    /** as they were recorded (assets/jobs/voices.txt, yh) */ val LOUD = listOf("Accosta" to "Polizia locale, accosta!", "Motori" to "Polizia! Spegnete i motori, subito!", "Mani" to "Mani bene in vista, non muovetevi!", "Ultimo avviso" to "Ultimo avviso: fermate la barca!", "Fate largo" to "Fate largo, polizia!", "Via di qui" to "Allontanatevi subito!")
    private var loudT = 0f
    /** a line over the loudspeaker of the launch: everybody near hears it; [n]: which */
    fun speaker(n: Int) { if (loudT > 0f) return; val t = LOUD.getOrNull(n)?.second ?: return; loudT = 2.6f; if (CrewRun.riding) { send(Do.SPEAK, n); return }
        if (sharing) { Events.ear = ::posted; PoliceVoice.ear = ::spoken }; Events.post(t, android.graphics.Color.WHITE, "Altoparlante", cooldownMs = 0, life = 3200L, speech = true); PoliceVoice.say(t, PoliceVoice.YOU_LOUD, PoliceVoice.CALL, PoliceVoice.YOU) { floatArrayOf(GameState.x, GameState.y, 2.6f) }; Events.ear = null; PoliceVoice.ear = null; flush()
        if ((n == 0 || n == 3) && PoliceRun.run?.canOrder == true) PoliceRun.tapOrder = true; if (PoliceRun.run?.phase == Pursuit.Phase.FLEE) PoliceRun.run?.hail() }
    /** both, once a frame: [yaw], [pitch] where you look, against the bow */
    fun hold(dt: Float, yaw: Float, pitch: Float) { if (!CrewRun.riding) { if (holdLamp) holdLamp = false; return }; if (!holdLamp) return; lamp = floatArrayOf(yaw, pitch); lampT = 0f; sendT -= dt; if (sendT <= 0f) { sendT = 0.12f; send(Do.AIM, 0, yaw, pitch) } }
    private var sendT = 0f
    fun lampSwitch() { holdLamp = !holdLamp; send(Do.AIM, 1, lamp[0].takeIf { !it.isNaN() } ?: 0f, lamp[1]) }

    // ---------------------------------------------------------------- the passenger's side
    fun send(d: Do, a: Int = 0, f: Float = 0f, g: Float = 0f) { if (crew.isEmpty()) return; val b = Post.build { writeByte(d.ordinal); writeInt(a); writeFloat(f); writeFloat(g) }; if (d == Do.AIM && a == 0) Wire.post.cast("mate/$crew/do", b) else Wire.post.event("mate/$crew/do", b) }
    private val tolds = HashMap<Int, Told>(); private fun told(id: Int) = tolds.getOrPut(id) { Told(id) }
    private var parts = arrayOfNulls<ByteArray>(1); private var partOf = -1; private var state: State? = null; private var fresh: State? = null; /** when the last whole state came */ var stateAt = 0.0; private set
    /** his game is another build: his calls can't be shown here */ @Volatile var odd = false; private set
    private fun piece(b: ByteArray) {
        if (b.size < 9) return; val d = java.io.DataInputStream(java.io.ByteArrayInputStream(b)); val s = d.readUnsignedShort(); val i = d.readUnsignedByte(); val n = d.readUnsignedByte(); val build = d.readInt(); if (n !in 1..8 || i >= n) return; odd = build != Wire.build; if (odd) return
        if (s != partOf) { partOf = s; parts = arrayOfNulls(n) }; if (parts.size != n) return; parts[i] = b.copyOfRange(8, b.size); if (parts.any { it == null }) return
        val o = java.io.ByteArrayOutputStream(); for (p in parts) o.write(p!!); partOf = -1
        try { val q = Mirror(listOfNotNull(world)).read(Mirror.unpack(o.toByteArray()), state) as? State ?: return; state = q; fresh = q; stateAt = Wire.now() } catch (e: Exception) { state = null; android.util.Log.w("Venice", "crew state", e) }
    }
    private fun heard(d: java.io.DataInputStream) {
        when (d.readUnsignedByte()) {
            POST -> { val t = d.readUTF(); val c = d.readInt(); val s = d.readUTF(); val l = d.readInt(); Events.post(t, c, s, cooldownMs = 0, life = l.toLong().coerceIn(500, 15000), speech = d.readBoolean()) }
            VOICE -> { val t = d.readUTF(); val w = arrayOfNulls<PoliceVoice.Who>(2); for (i in 0..1) { val b = d.readUTF(); val a = d.readBoolean(); val lo = d.readBoolean(); val g = d.readFloat(); if (b.isNotEmpty()) w[i] = PoliceVoice.Who(b, a, lo, g.coerceIn(0f, 2f)) }; val lv = d.readUnsignedByte(); val at = if (d.readBoolean()) FloatArray(3) { d.readFloat() } else null
                w[0]?.let { v -> PoliceVoice.say(t, v, lv, w[1]) { if (at == null) null else (PoliceRun.run ?: PoliceRun.last0)?.boat?.takeIf { hypot(it.x - at[0], it.y - at[1]) < 25f }?.let { floatArrayOf(it.x, it.y, at[2]) } ?: at } } }
            SOUND -> Audio.event(d.readFloat(), d.readFloat().coerceIn(0f, 3f), d.readFloat(), d.readFloat(), d.readFloat())
            PAY -> { val e = d.readFloat(); val st = d.readUnsignedByte(); val t = d.readUTF(); if (e.isFinite() && e in 0f..PAY_MOST) PoliceRun.share(e, st.coerceIn(0, 5), t) }
            CUT -> cut { }; SKIP -> PoliceRun.skipCustody = true
            else -> throw java.io.IOException("event") }
    }
    /** once a frame while you are carried: his call as it is now, and your taps on the way to him */
    fun ride(dt: Float, w: WorldMap) {
        wire(); world = w; val P = PoliceRun
        fresh?.let { fresh = null; P.mirrored(it); if (!it.lamp[0].isNaN() && !holdLamp) { lamp = it.lamp; lampT = 0f }; for (b in listOf(1 to it.run?.boat, 2 to it.gone?.boat)) if (b.second == null) tolds.remove(b.first) }
        // nothing heard for a while (he is indoors, or his line is cut): it stands still; later there is nothing
        if (state != null && Wire.now() - stateAt > 6000) { state = null; tolds.clear(); P.mirrored(null) }
        val now = Wire.now(); val o = FloatArray(4); fun move(b: Boat?, id: Int) { b ?: return; val t = tolds[id]; if (t == null) { b.x += cos(b.heading) * b.surge * dt; b.y += sin(b.heading) * b.surge * dt } else { t.at(now, o); b.x = o[0]; b.y = o[1]; b.heading = o[2]; b.surge = o[3] } }
        P.run?.let { move(it.boat, 1); it.drift(dt) }; P.last0?.let { move(it.boat, 2); it.drift(dt) }; P.mission?.boats?.forEach { q -> tolds[q.id]?.let { it.at(now, o); q.x = o[0]; q.y = o[1]; q.h = o[2]; q.v = o[3] } }
        // a point you put on the map is everybody's mark
        if (!GameState.wpJob && !GameState.wpX.isNaN() && (GameState.wpX != markX || GameState.wpY != markY)) { markX = GameState.wpX; markY = GameState.wpY; Wire.post.event(Ping.TOPIC, Ping(Ping.Kind.HERE, markX, markY).write()); Events.post("PUNTO SEGNATO", Events.GOOD, "lo vede tutto l'equipaggio", cooldownMs = 0) }
        // ---- your taps
        if (P.answer != 0) { send(Do.ANSWER, P.answer); P.answer = 0 }; if (P.tapMission != 0) { send(Do.BIG, P.tapMission); P.tapMission = 0 }; if (P.tapOrder) { P.tapOrder = false; send(Do.ORDER) }; if (P.tapBoard) { P.tapBoard = false; send(Do.BOARD) }; if (P.tapSiren) { P.tapSiren = false; send(Do.SIREN) }; if (P.tapLamp) { P.tapLamp = false; send(Do.LAMP) }; if (P.tapRadio) { P.tapRadio = false; send(Do.RADIO) }
        P.decided?.let { send(Do.PAPERS, it.ordinal); P.decided = null }; P.tapAct?.let { send(Do.ACT, it.ordinal); P.tapAct = null }; P.tapVerdict?.let { send(Do.VERDICT, it.ordinal); P.tapVerdict = null }; if (P.tapAnswer >= 0) { send(Do.REPLY, P.tapAnswer); P.tapAnswer = -1 }; P.tapTone?.let { send(Do.TONE, it.ordinal); P.tapTone = null }; if (P.tapGut != 0) { send(Do.GUT, P.tapGut); P.tapGut = 0 }
        if (P.tapStop || P.tapPursue) { val l = P.lock; if (l != null) send(if (P.tapStop) Do.STOP else Do.PURSUE, l.id, l.saved); P.tapStop = false; P.tapPursue = false }; if (P.skipCustody && !skipSaid) send(Do.SKIP); skipSaid = P.skipCustody
    }
    private var skipSaid = false; private var markX = Float.NaN; private var markY = Float.NaN
    fun left() { state = null; fresh = null; tolds.clear(); parts = arrayOfNulls(1); partOf = -1; holdLamp = false; lamp = floatArrayOf(Float.NaN, 0f); lampOn = false; odd = false; Events.ear = null; PoliceVoice.ear = null; Audio.ear = null; if (cutT >= 0f) { cutT = -1f; GameState.black = 0f }; then = null }
}
