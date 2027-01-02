// The multiplayer wire format, shared by the game (core/net) and the room server (tools/play/room.js, which must be
// kept in step with this file). Binary WebSocket messages, big-endian, the first byte says what it is.
//
// Model: the room server is the referee and the clock. Every player sends its own boat 30 times a second (its own
// physics stays on its phone: no lag on the helm); the room relays each state to the others the moment it arrives,
// stamped with when the boat was there. Every boat of the traffic is run by one phone, the nearest player's,
// and told by it (TRAFFIC); the room lets only one have it (core/NpcRunner).
// Clients draw everything that isn't theirs close to now, dead-reckoned forward from the last samples (core/net/Interp).
// A wrecked player is flags=1 from the fatal crash until respawn; observers explode him instantly at the impact
// (the dying player's own slow-motion WASTED sequence is unchanged). No new message: old clients just hide the boat.
//
// client -> server                                   server -> client
//  1 HELLO   u8 version, utf name                     10 WELCOME u8 your id, u8 host id, f64 server ms
//  2 PING    f64 client ms                            11 PONG    f64 client ms, f64 server ms
//  3 STATE   f64 stamp, f32 x STATE_F (PlayerState)   12 SNAP    f64 server ms, u8 n, n x (u8 id, f64 stamp, f32 x STATE_F)
//            (stamp: when the boat was there, on the server's clock; a SNAP carries only states new since the last one)
//  4 NPCS, 13 NPCS, 14 HOST: only between versions from before the shared timetable (one phone ran the traffic for all)
//  5 NAME    utf name                                 14 HOST    u8 id         15 LEFT u8 id
//  6 INSIDE  u8 kind (0 out again), f32 x, f32 y,     16 FULL    (the room has no seat left)  17 NAMES u8 n, (u8 id, utf)
//  7 TRAFFIC u8 n, n x note                           19 TRAFFIC u8 n, n x (u8 player who has it, 0 nobody, note)
//            (note: u16 boat, u8 op, f64 stamp, 4 x f32: core/NpcRunner TrafficNote)   20 ODD u8 how many here have another traffic
//  8 POST, 21 MAIL, 22 CASTED, 23 ACK, 24 ALL: the room's post, messages that arrive once and in order, and what lies on the shelf (core/net/Post)
//  9 RACE, 25 RACE_OUT: the races, utf-8 words between tabs, only for those who KNOW them (tools/play/race.js, core/RaceClient)
// 26 VOICE   a packet of sound, 1000 bytes at most   27 VOICE_OUT i32 whose, the packet: only to whoever is in the same boat and KNOWS it
//            utf building                             18 INSIDE  u8 n, n x (u8 id, u8 kind, f32 x, f32 y, utf building)
//
// Inside a building (a workshop, a police station, the boat dealer) a player has no boat in the lagoon: he sends INSIDE
// once and no STATE until he is out again, and the room gives the others the list of who is inside where. It is a message
// of its own and not a flag of STATE: flags are blended between samples and 1 of them is a wreck, which explodes. Versions
// from before 18 don't know the message and skip it; the room tells them LEFT, so the boat goes away for them too. A room
// from before 6 ignores it as well: the boat then goes a second after its last STATE.
package com.blazebaal.venice.core.net

import com.blazebaal.venice.core.TrafficNote

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

object Protocol {
    const val VERSION = 2
    const val HELLO = 1; const val PING = 2; const val STATE = 3; const val NPCS = 4; const val NAME = 5; const val INSIDE = 6; const val TRAFFIC = 7; const val RACE = 9
    const val WELCOME = 10; const val PONG = 11; const val SNAP = 12; const val NPCS_OUT = 13; const val HOST = 14; const val LEFT = 15
    const val FULL = 16; const val NAMES = 17; const val INSIDE_OUT = 18; const val TRAFFIC_OUT = 19; const val ODD = 20; const val RACE_OUT = 25
    /** a voice, to whoever is in the same boat (core/net/Party): what comes out begins with the speaker's number (i32) */ const val VOICE = 26; const val VOICE_OUT = 27
    /** what a HELLO says after the name, one bit each; rooms and phones that don't know it never read so far: 1, INSIDE_OUT is understood */
    const val KNOWS_INSIDE = 1; /** 2: this phone's traffic is a timetable, which one follows (u16) */ const val KNOWS_TRAFFIC = 2; /** 4: it takes the room's post (core/net/Post), and says who it is for it */ const val KNOWS_POST = 4; /** 8: it understands the races' referee (core/RaceClient) */ const val KNOWS_RACE = 8; /** 16: it understands VOICE_OUT */ const val KNOWS_VOICE = 16
    /** the kinds of building one can be inside of; 0: none */
    const val WORKSHOP = 1; const val POLICE = 2; const val DEALER = 3
    /** a player's boat: x, y, z, heading, pitch, roll, speed (m/s), trim (0..1), throttle (-1..1), flags */
    const val STATE_F = 10

    private inline fun build(f: DataOutputStream.() -> Unit): ByteArray { val b = ByteArrayOutputStream(64); DataOutputStream(b).f(); return b.toByteArray() }

    fun hello(name: String, traffic: Int = 0, post: Post? = null, race: Boolean = false) = build { writeByte(HELLO); writeByte(VERSION); writeUTF(wire(name)); writeByte(KNOWS_INSIDE + (if (traffic > 0) KNOWS_TRAFFIC else 0) + (if (post != null) KNOWS_POST + KNOWS_VOICE else 0) + (if (race) KNOWS_RACE else 0)); if (traffic > 0) writeShort(traffic); post?.hello(this) }
    fun traffic(l: List<TrafficNote>) = build { val n = minOf(l.size, 140); writeByte(TRAFFIC); writeByte(n); for (i in 0 until n) { val e = l[i]; writeShort(e.id); writeByte(e.op); writeDouble(e.stamp); writeFloat(e.a); writeFloat(e.b); writeFloat(e.c); writeFloat(e.d) } }
    /** inside [name], whose door is at [x], [y]; kind 0: out again */
    fun inside(kind: Int, x: Float, y: Float, name: String) = build { writeByte(INSIDE); writeByte(kind); writeFloat(x); writeFloat(y); writeUTF(name.take(40)) }
    /** a word to the races' referee, or from him: tools/play/race.js */
    fun race(text: String) = build { writeByte(RACE); write(text.toByteArray(Charsets.UTF_8)) }
    fun voice(b: ByteArray, len: Int) = ByteArray(len + 1).also { it[0] = VOICE.toByte(); System.arraycopy(b, 0, it, 1, len) }
    fun ping(clientMs: Double) = build { writeByte(PING); writeDouble(clientMs) }
    fun name(name: String) = build { writeByte(NAME); writeUTF(wire(name)) }
    /** the name (24 characters at most) and, after LOOK_SEP, the player's character code (core/Look) */
    const val LOOK_SEP = '\u001f'
    fun wire(n: String) = if (LOOK_SEP in n) n.substringBefore(LOOK_SEP).take(24) + LOOK_SEP + n.substringAfter(LOOK_SEP).take(120) else n.take(24)
    fun state(s: FloatArray, stamp: Double) = build { writeByte(STATE); writeDouble(stamp); for (i in 0 until STATE_F) writeFloat(s.getOrElse(i) { 0f }) }

    /** somebody inside a building: which kind, where its door is, what it is called */
    class Indoors(val kind: Int, val x: Float, val y: Float, val name: String)

    // ---------------------------------------------------------------- reading what the server sends
    sealed class Msg {
        class Welcome(val id: Int, val host: Int, val serverMs: Double) : Msg()
        class Pong(val clientMs: Double, val serverMs: Double) : Msg()
        class Snap(val serverMs: Double, val ids: IntArray, val stamps: DoubleArray, val states: Array<FloatArray>) : Msg()
        class Boats(val l: List<TrafficNote>) : Msg()
        class Odd(val n: Int) : Msg()
        class Host(val id: Int) : Msg()
        class Left(val id: Int) : Msg()
        object Full : Msg()
        class Names(val names: Map<Int, String>) : Msg()
        class Inside(val who: Map<Int, Indoors>) : Msg()
    }

    fun read(b: ByteArray): Msg? = try {
        val d = DataInputStream(b.inputStream())
        when (d.readUnsignedByte()) {
            WELCOME -> Msg.Welcome(d.readUnsignedByte(), d.readUnsignedByte(), d.readDouble())
            PONG -> Msg.Pong(d.readDouble(), d.readDouble())
            SNAP -> {
                val t = d.readDouble(); val n = d.readUnsignedByte()
                val ids = IntArray(n); val ts = DoubleArray(n); val st = Array(n) { FloatArray(STATE_F) }
                for (i in 0 until n) { ids[i] = d.readUnsignedByte(); ts[i] = d.readDouble(); for (j in 0 until STATE_F) st[i][j] = d.readFloat() }
                Msg.Snap(t, ids, ts, st)
            }
            HOST -> Msg.Host(d.readUnsignedByte())
            TRAFFIC_OUT -> { val n = d.readUnsignedByte(); Msg.Boats(List(n) { val w = d.readUnsignedByte(); TrafficNote(d.readUnsignedShort(), d.readUnsignedByte(), d.readDouble(), d.readFloat(), d.readFloat(), d.readFloat(), d.readFloat(), w) }) }
            ODD -> Msg.Odd(d.readUnsignedByte())
            LEFT -> Msg.Left(d.readUnsignedByte())
            FULL -> Msg.Full
            NAMES -> { val n = d.readUnsignedByte(); Msg.Names((0 until n).associate { d.readUnsignedByte() to d.readUTF() }) }
            INSIDE_OUT -> { val n = d.readUnsignedByte(); Msg.Inside((0 until n).associate { d.readUnsignedByte() to Indoors(d.readUnsignedByte(), d.readFloat(), d.readFloat(), d.readUTF()) }) }
            else -> null
        }
    } catch (e: Exception) { null }

}
