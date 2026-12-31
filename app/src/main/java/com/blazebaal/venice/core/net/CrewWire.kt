// What the driver's phone and those of whoever is aboard say to each other about a call (jobs/CrewLink uses it in the game, core/CrewBot plays either part in the tests).
//   mate/<crew>/st  the call whole, in pieces    /at  where its boats are    /ev  what was said and heard    /do  a tap
package com.blazebaal.venice.core.net

import com.blazebaal.venice.core.*
import kotlin.math.min

/** everything of the police's a friend aboard has to see. Ages, not hours: two phones' clocks differ */
class CrewState(@JvmField var run: Pursuit?, @JvmField var gone: Pursuit?, @JvmField var mission: PoliceMission?, @JvmField var going: PatrolRadio.Incident?, @JvmField var gut: Instinct?) {
    /** the last words on the air: who, what, what about (null: nothing to answer), how old (ms) */ @JvmField var lineWho = ""; @JvmField var lineText = ""; @JvmField var lineOf: PatrolRadio.Incident? = null; @JvmField var lineAge = 0
    /** a big call offered */ @JvmField var big: PoliceMission? = null; @JvmField var bigAge = 0
    @JvmField var siren = false; @JvmField var radio = true; @JvmField var search = true; @JvmField var standing = 4f; @JvmField var canBoard = false; @JvmField var hint = ""; @JvmField var hull = ""; /** who goes over: 0 the driver */ @JvmField var boarder = 0; @JvmField var desk = 0; @JvmField var direct = false
    /** the pin of the call; NaN none */ @JvmField var wpX = Float.NaN; @JvmField var wpY = 0f; @JvmField var wpName = ""; /** the searchlight's yaw and pitch while somebody holds it */ @JvmField var lampYaw = Float.NaN; @JvmField var lampPitch = 0f; @JvmField var lampOn = false
}
enum class CrewDo { ANSWER, BIG, ORDER, BOARD, SIREN, LAMP, RADIO, PAPERS, ACT, VERDICT, REPLY, TONE, GUT, STOP, PURSUE, SAVED, SKIP, RAID, AIM, SPEAK, /** somebody aboard wants to go ashore here */ SHORE }

object CrewWire {
    private const val PIECE = 2600
    fun topic(crew: String, what: String) = "mate/$crew/$what"
    fun state(post: Post, crew: String, seq: Int, build: Int, s: CrewState): Int { val b = Mirror.pack(Mirror().write(s)); val n = (b.size + PIECE - 1) / PIECE; if (n > 8) return b.size
        for (i in 0 until n) post.cast(topic(crew, "st"), Post.build { writeShort(seq); writeByte(i); writeByte(n); writeInt(build); write(b, i * PIECE, min(PIECE, b.size - i * PIECE)) }); return b.size }
    /** id, x, y, heading, speed of each */
    fun places(post: Post, crew: String, now: Double, l: List<FloatArray>) { if (l.isNotEmpty()) post.cast(topic(crew, "at"), Post.build { writeDouble(now); writeByte(l.size); for (q in l) { writeInt(q[0].toInt()); for (i in 1..4) writeFloat(q[i]) } }) }
    fun act(post: Post, crew: String, d: CrewDo, a: Int = 0, f: Float = 0f, g: Float = 0f) { val b = Post.build { writeByte(d.ordinal); writeInt(a); writeFloat(f); writeFloat(g) }; if (d == CrewDo.AIM && a == 0) post.cast(topic(crew, "do"), b) else post.event(topic(crew, "do"), b) }
    /** puts the pieces of a state together: null until it is whole, or from another build ([odd]) */
    class Inbox { private var parts = arrayOfNulls<ByteArray>(1); private var of = -1; var odd = false; private set; private var held: CrewState? = null
        fun piece(b: ByteArray, build: Int, given: List<Any>): CrewState? { if (b.size < 9) return null; val d = java.io.DataInputStream(java.io.ByteArrayInputStream(b)); val s = d.readUnsignedShort(); val i = d.readUnsignedByte(); val n = d.readUnsignedByte(); val v = d.readInt(); if (n !in 1..8 || i >= n) return null; odd = v != build; if (odd) return null
            if (s != of) { of = s; parts = arrayOfNulls(n) }; if (parts.size != n) return null; parts[i] = b.copyOfRange(8, b.size); if (parts.any { it == null }) return null; val o = java.io.ByteArrayOutputStream(); for (p in parts) o.write(p!!); of = -1
            return try { (Mirror(given).read(Mirror.unpack(o.toByteArray()), held) as CrewState).also { held = it } } catch (e: Exception) { held = null; throw e } }
        fun clear() { parts = arrayOfNulls(1); of = -1; held = null; odd = false } }
}
