// The robberies going on in the room (core/Raid), the same for everybody: who is told, who answers, whose phone runs each one and who goes
// on with it when he is gone, what an officer does to them, and the pay, once each. Alone it works the same on the phone's own room.
//   inc/<id>          the Incident                         inc/<id>/s    how it stands (cast, 10 a second; to everybody)
//   inc/<id>/boss     whose phone runs it (claim)          inc/<id>/now  the same, kept, for whoever comes later
//   inc/<id>/on/<who> an officer who answered              inc/<id>/ev   what happened, from the boss
//   inc/<id>/paid/<who> he has had his money               inc/<id>/do   what an officer does: the boss decides
package com.blazebaal.venice.core.net

import com.blazebaal.venice.core.Raid
import com.blazebaal.venice.core.WorldMap
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import kotlin.math.*

class Raids(val world: WorldMap, private val post: Post, private val now: () -> Double) {
    /** one robbery as this phone has it */
    inner class Case(val id: Int) {
        var inc: Incident? = null; internal set; var raid: Raid? = null; internal set
        /** I answered it; I said no */ var on = false; internal set; var no = false; internal set
        /** this phone runs it */ var boss = false; internal set
        val out = ArrayList<Raid.Ev>(); internal var castT = 0f; internal var keepT = 0f; internal var heard = 0.0; internal var asked = 0.0; internal var orphan = 0f; /** seconds of my own frames without a word from whose phone runs it */ internal var mute = 0f; internal var shutT = 0f; /** seconds since it was over */ val shut get() = shutT; internal var born = now()
        /** seconds I have really been there: what the pay asks for */ var there = 0f; internal set; /** 0 not yet, 1 asked for, 2 paid */ var pay = 0; internal set; internal var openT = 0f; internal var seed = 0
        val officers get() = post.under("inc/$id/on/").mapNotNull { it.topic.substringAfterLast('/').toLongOrNull(16)?.toInt() }
        val over get() = inc?.over == true
    }
    val cases = ArrayList<Case>()
    /** those I have been told of and not answered, the newest last */
    val offers get() = cases.filter { !it.on && !it.no && it.id < OWN && it.inc?.let { i -> i.stage < Incident.Stage.CUSTODY } == true }
    /** the one I am on */ val mine get() = cases.lastOrNull { it.on && it.inc != null }
    /** a round somebody else fired, for the eye and the ear: who, from, to, what with */
    class Fired(val who: Int, val x: Float, val y: Float, val z: Float, val tx: Float, val ty: Float, val tz: Float, val arm: Int, val on: Int)
    val fired = ArrayList<Fired>()
    private val stop = post.on("inc/") { take(it) }
    fun close() = stop()
    private fun case(id: Int) = cases.firstOrNull { it.id == id } ?: Case(id).also { cases.add(it) }

    private fun take(m: Mail) {
        val p = m.topic.split('/'); val id = p.getOrNull(1)?.toIntOrNull() ?: return
        if (p.size == 2) { if (m.data.isEmpty() || m.op == Post.DEL) { cases.removeAll { it.id == id }; return }; val i = Incident.read(m.data) ?: return; if (i.type != Incident.Type.ROBBERY) return; val c = case(id); c.inc = i; make(c); return }
        val c = cases.firstOrNull { it.id == id } ?: return
        when (p[2]) {
            "s" -> if (!c.boss) { c.raid?.hear(m.data); c.heard = now(); c.mute = 0f }
            "now" -> if (!c.boss && now() - c.heard > 1500) c.raid?.hear(m.data, first = c.heard == 0.0)
            "ev" -> if (!m.isMine()) readEv(m.data)?.let { c.out.addAll(it) }
            "do" -> if (c.boss) act(c, m)
            "f" -> if (!m.isMine()) try { DataInputStream(ByteArrayInputStream(m.data)).run { fired.add(Fired(m.who, readFloat(), readFloat(), readFloat(), readFloat(), readFloat(), readFloat(), readUnsignedByte(), readUnsignedByte())) } } catch (e: Exception) { }
        }
    }
    private fun Mail.isMine() = who == post.me
    private fun make(c: Case) { if (c.raid == null) c.inc?.let { i -> c.raid = Raid(world, i.id, i.seed, i.x, i.y); post.get("inc/${c.id}/now")?.let { q -> c.raid!!.hear(q.data, first = true) } } }

    /** a new one: at a quay (x, y) */
    fun report(id: Int, place: String, x: Float, y: Float, seed: Int) { post.set("inc/$id", Incident(id, Incident.Type.ROBBERY, place, x, y, since = now(), seed = seed).write()) }
    /** one that is mine from the start: they have given up already (Raid.caught). Nobody else is called to it */
    fun adopt(rd: Raid, place: String): Case { post.set("inc/${rd.id}/now", rd.write()); post.set("inc/${rd.id}", Incident(rd.id, Incident.Type.ROBBERY, place, rd.x0, rd.y0, Incident.Stage.STOPPED, since = now(), seed = rd.seed).write()); val c = case(rd.id); if (c.inc == null) c.inc = Incident(rd.id, Incident.Type.ROBBERY, place, rd.x0, rd.y0, Incident.Stage.STOPPED, since = now(), seed = rd.seed); c.raid = c.raid ?: rd; c.there = 60f; answer(c); return c }
    fun answer(c: Case) { if (c.on) return; for (o in cases) if (o !== c && o.on) leave(o); c.on = true; c.no = false; post.set("inc/${c.id}/on/${Post.hex(post.me)}", ByteArray(1), ttl = 4) }
    fun refuse(c: Case) { c.no = true }
    fun leave(c: Case) { if (!c.on) return; c.on = false; c.no = true; post.drop("inc/${c.id}/on/${Post.hex(post.me)}"); if (c.boss) { val r = c.raid; if (r != null && r.stage >= Raid.Stage.TOW && r.stage != Raid.Stage.CLOSED && c.officers.none { it != post.me }) { evs.clear(); r.cancel(evs); tell(c) } else keep(c); c.boss = false; post.drop("inc/${c.id}/boss") } }

    // ---- what an officer does
    private fun act(id: Int, f: java.io.DataOutputStream.() -> Unit) = post.event("inc/$id/do", Post.build(f))
    /** something the boss's own game has done: the others are told */ fun say(c: Case, l: List<Raid.Ev>) { if (l.isNotEmpty()) { post.event("inc/${c.id}/ev", writeEv(l)); keep(c) } }
    fun hitMotor(c: Case, craft: Int, k: Float) = act(c.id) { writeByte(0); writeByte(craft); writeFloat(k) }
    fun hitMan(c: Case, man: Int, k: Float, at: Int = 0, from: Float = 1f) = act(c.id) { writeByte(1); writeByte(man); writeFloat(k); writeByte(at); writeBoolean(from > 0f) }
    /** somebody on this officer's launch goes over for him; the launch lies alongside already ([side], [against]: Raid.beside); [who] arrests, [mate]: his colleague does */
    fun arrest(c: Case, man: Int, who: Int, mate: Boolean, side: Float, against: Boolean) = act(c.id) { writeByte(5); writeByte(man); writeInt(who); writeBoolean(mate); writeBoolean(side > 0f); writeBoolean(against) }
    /** an arrest is over at once: nobody else is here to see it (jobs/Cut) */
    fun finish(c: Case, man: Int) = act(c.id) { writeByte(6); writeByte(man) }
    /** no room on the launch: a patrol sees to him */ fun pass(c: Case, man: Int) = act(c.id) { writeByte(7); writeByte(man) }
    /** an officer and whoever is on the same launch (jobs/RaidRun) */ var mates: (Int) -> Set<Int> = { setOf(it) }
    fun cuff(c: Case, man: Int) = act(c.id) { writeByte(2); writeByte(man) }
    fun block(c: Case, x: Float, y: Float) = act(c.id) { writeByte(4); writeFloat(x); writeFloat(y) }
    fun pick(c: Case, n: Int) = act(c.id) { writeByte(3); writeByte(n) }
    fun shot(c: Case, x: Float, y: Float, z: Float, tx: Float, ty: Float, tz: Float, arm: Int, on: Int) = post.cast("inc/${c.id}/f", Post.build { writeFloat(x); writeFloat(y); writeFloat(z); writeFloat(tx); writeFloat(ty); writeFloat(tz); writeByte(arm); writeByte(on) })
    private fun act(c: Case, m: Mail) { val r = c.raid ?: return; if (m.who !in c.officers) return; evs.clear(); try { DataInputStream(ByteArrayInputStream(m.data)).run { when (readUnsignedByte()) {
        0 -> { val i = readUnsignedByte(); val k = readFloat(); r.craft.getOrNull(i)?.let { r.hurt(it, k.coerceIn(0f, 0.34f), evs) } }; 1 -> { val i = readUnsignedByte(); val k = readFloat(); val at = readUnsignedByte(); val sd = if (readBoolean()) 1f else -1f; r.men.getOrNull(i)?.let { r.hurt(it, k.coerceIn(0f, 0.9f), evs, at, sd) } }
        2 -> r.men.getOrNull(readUnsignedByte())?.let { if (it.does == Raid.Does.HANDS) r.cuff(it, m.who, evs) }; 6 -> r.men.getOrNull(readUnsignedByte())?.let { if (it.by == m.who) r.finish(it) }; 3 -> r.cases.getOrNull(readUnsignedByte())?.let { r.take(it) }; 7 -> r.men.getOrNull(readUnsignedByte())?.let { r.pass(it) }; 5 -> { val i = readUnsignedByte(); val w = readInt(); val mt = readBoolean(); val sd = if (readBoolean()) 1f else -1f; val ag = readBoolean(); r.men.getOrNull(i)?.let { r.take(it, w, mt, sd, ag, evs, mates(w)) } }; 4 -> if (!r.block(readFloat(), readFloat())) evs.add(Raid.Ev.Say("noblock")) } } } catch (e: Exception) { }; tell(c) }
    private val evs = ArrayList<Raid.Ev>()
    private fun tell(c: Case) { if (evs.isEmpty()) return; c.out.addAll(evs); post.event("inc/${c.id}/ev", writeEv(evs)); if (evs.any { it is Raid.Ev.Go || it is Raid.Ev.Out }) { state(c); keep(c) }; evs.clear() }
    private fun keep(c: Case) { c.raid?.let { c.keepT = 0f; post.set("inc/${c.id}/now", it.write()) } }
    private fun state(c: Case) { val i = c.inc ?: return; val r = c.raid ?: return
        val st = when (r.stage) { Raid.Stage.LOADING -> Incident.Stage.REPORTED; Raid.Stage.CHASE -> Incident.Stage.CHASE; Raid.Stage.SHOOTOUT -> Incident.Stage.SHOOTOUT; Raid.Stage.STOPPED -> Incident.Stage.STOPPED; Raid.Stage.CUSTODY -> Incident.Stage.CUSTODY; Raid.Stage.TOW -> Incident.Stage.TOW; Raid.Stage.CLOSED -> Incident.Stage.CLOSED }
        val b = r.craft.firstOrNull { !it.police && !it.empty }?.boat; val men = r.men.map { Suspect(it.n, it.seed, when (it.does) { Raid.Does.HANDS, Raid.Does.TAKEN -> Suspect.State.SURRENDERED; Raid.Does.CUFFED -> Suspect.State.CUFFED; Raid.Does.DOWN -> Suspect.State.DOWN; Raid.Does.GONE -> Suspect.State.GONE; else -> Suspect.State.FREE }, it.health, it.craft, it.by) }
        val out = if (!r.stage.let { it >= Raid.Stage.CUSTODY }) Incident.Outcome.NONE else if (men.any { it.state == Suspect.State.CUFFED }) Incident.Outcome.ARRESTED else if (men.all { it.state == Suspect.State.GONE }) Incident.Outcome.ESCAPED else Incident.Outcome.DOWN
        val n = i.with(st, b?.x ?: i.x, b?.y ?: i.y, men, c.officers, out, r.craft.size); c.inc = n; post.set("inc/${c.id}", n.write()) }

    /** once a frame. [cop]: an officer as this phone sees him now, null: not here. [paid]: his money for one, once */
    fun tick(dt: Float, cop: (Int) -> Raid.Cop?, paid: (Case) -> Unit) {
        val t = now()
        for (c in cases.toList()) {
            val i = c.inc ?: continue; val r = c.raid ?: continue; val key = "inc/${c.id}/boss"; val held = post.get(key); val was = c.boss
            c.boss = held != null && held.owner == post.me && c.on
            if (was && !c.boss) c.heard = t
            // nobody runs it: the officers on it in turn, the first a moment before the next
            if (held == null && c.on && !i.over && post.ready) { c.orphan += dt; val turn = c.officers.sorted().indexOf(post.me).coerceAtLeast(0); if (c.orphan > 0.05f + turn * 0.9f && t - c.asked > 1500) { c.asked = t; post.claim(key, ttl = 2) } } else c.orphan = 0f
            // somebody has it and says nothing (a phone call, the game in the background): it is taken from him, by one only (the revision he had it with)
            if (held != null && !c.boss && c.on && !i.over && r.stage != Raid.Stage.CLOSED && post.ready) { c.mute += min(dt, 0.1f); val turn = c.officers.filter { it != held.owner }.sorted().indexOf(post.me).coerceAtLeast(0)
                if (c.mute > MUTE_S + turn * 0.9f && t - c.asked > 1500) { c.asked = t; post.set(key, ByteArray(0), expect = held.rev, ttl = 2) } } else c.mute = 0f
            if (c.boss && !was) { r.takeOver(); keep(c) }
            val here = c.officers.mapNotNull { cop(it) }
            if (c.boss) {
                evs.clear(); r.update(dt, here, evs); tell(c); c.castT += dt; c.keepT += dt
                if (c.castT >= 0.1f) { c.castT = 0f; post.cast("inc/${c.id}/s", r.write()) }; if (c.keepT > 4f) keep(c)
            } else if (r.craft.isNotEmpty()) { r.follow(dt); r.makeWay(here) }
            if (c.on) { cop(post.me)?.let { q -> val d = r.craft.minOfOrNull { hypot(it.boat.x - q.x, it.boat.y - q.y) } ?: hypot(i.x - q.x, i.y - q.y); if (d < 350f && r.stage >= Raid.Stage.CHASE) c.there += dt }
                // the pay: claimed on the room's shelf, so that no way of leaving and coming back gives it twice
                if (r.stage >= Raid.Stage.TOW && c.pay == 0 && c.there > 6f && i.outcome != Incident.Outcome.ESCAPED && i.outcome != Incident.Outcome.NONE) { c.pay = 1; post.claim("inc/${c.id}/paid/${Post.hex(post.me)}", ttl = 600) { ok -> if (ok) { c.pay = 2; paid(c) } else c.pay = 3 } } }
            // nobody goes: somebody else sees to it. Over: off the shelf after a while. The first officer of the room does it
            c.openT = if (c.officers.isEmpty()) c.openT + dt else 0f; c.shutT = if (i.over || r.stage == Raid.Stage.CLOSED) c.shutT + dt else 0f
            if (clerk && (c.openT > OPEN_S || c.shutT > 25f)) { c.openT = 0f; c.shutT = 0f; for (s in post.under("inc/${c.id}/")) post.drop(s.topic); post.drop("inc/${c.id}") }
        }
    }
    /** this phone keeps the shelf tidy: one in the room does, the caller knows which */ var clerk = true

    companion object { /** silence of whoever runs it before another takes it */ const val MUTE_S = 3.5f;
        const val OPEN_S = 95f; /** the numbers of those somebody took on alone */ const val OWN = 500_000_000
        fun writeEv(l: List<Raid.Ev>) = Post.build { writeByte(l.size); for (e in l) when (e) {
            is Raid.Ev.Shot -> { writeByte(0); writeByte(e.man); writeByte(e.craft); writeInt(e.at); writeBoolean(e.hit); writeFloat(e.a); writeFloat(e.b); writeFloat(e.c) }; is Raid.Ev.Burst -> { writeByte(1); writeByte(e.craft) }; is Raid.Ev.Out -> { writeByte(2); writeByte(e.man); writeByte(e.does.ordinal) }
            is Raid.Ev.Loot -> { writeByte(3); writeFloat(e.x); writeFloat(e.y) }; is Raid.Ev.Go -> { writeByte(4); writeByte(e.stage.ordinal) }; is Raid.Ev.Say -> { writeByte(5); writeUTF(e.key) }; is Raid.Ev.Patrol -> { writeByte(6); writeByte(e.craft) } } }
        fun readEv(b: ByteArray): List<Raid.Ev>? = try { DataInputStream(ByteArrayInputStream(b)).run { List(readUnsignedByte()) { when (readUnsignedByte()) {
            0 -> Raid.Ev.Shot(readUnsignedByte(), readUnsignedByte(), readInt(), readBoolean(), readFloat(), readFloat(), readFloat()); 1 -> Raid.Ev.Burst(readUnsignedByte()); 2 -> Raid.Ev.Out(readUnsignedByte(), Raid.Does.values()[readUnsignedByte()]); 3 -> Raid.Ev.Loot(readFloat(), readFloat())
            4 -> Raid.Ev.Go(Raid.Stage.values()[readUnsignedByte()]); 5 -> Raid.Ev.Say(readUTF()); else -> Raid.Ev.Patrol(readUnsignedByte()) } } } } catch (e: Exception) { null }
    }
}
