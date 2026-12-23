// The multiplayer wire format, shared by the game (core/net) and the room server (tools/play/room.js, which must be
// kept in step with this file). Binary WebSocket messages, big-endian, the first byte says what it is.
//
// Model: the room server is the referee and the clock. Every player sends its own boat 30 times a second (its own
// physics stays on its phone: no lag on the helm); the room relays each state to the others the moment it arrives,
// stamped with when the boat was there. The NPC boats are simulated by ONE player, the host (the first in the room,
// the next one when the host leaves), with the same code as single player (core/NpcRunner), and relayed the same way.
// Clients draw everything that isn't theirs close to now, dead-reckoned forward from the last samples (core/net/Interp).
// A wrecked player is flags=1 from the fatal crash until respawn; observers explode him instantly at the impact
// (the dying player's own slow-motion WASTED sequence is unchanged). No new message: old clients just hide the boat.
//
// client -> server                                   server -> client
//  1 HELLO   u8 version, utf name                     10 WELCOME u8 your id, u8 host id, f64 server ms
//  2 PING    f64 client ms                            11 PONG    f64 client ms, f64 server ms
//  3 STATE   f64 stamp, f32 x STATE_F (PlayerState)   12 SNAP    f64 server ms, u8 n, n x (u8 id, f64 stamp, f32 x STATE_F)
//            (stamp: when the boat was there, on the server's clock; a SNAP carries only states new since the last one)
//  4 NPCS    npc blob (host only, see encodeNpcs)     13 NPCS    f64 server ms, npc blob
//  5 NAME    utf name                                 14 HOST    u8 id         15 LEFT u8 id
//  6 INSIDE  u8 kind (0 out again), f32 x, f32 y,     16 FULL    (the room has no seat left)  17 NAMES u8 n, (u8 id, utf)
//            utf building                             18 INSIDE  u8 n, n x (u8 id, u8 kind, f32 x, f32 y, utf building)
//
// Inside a building (a workshop, a police station, the boat dealer) a player has no boat in the lagoon: he sends INSIDE
// once and no STATE until he is out again, and the room gives the others the list of who is inside where. It is a message
// of its own and not a flag of STATE: flags are blended between samples and 1 of them is a wreck, which explodes. Versions
// from before 18 don't know the message and skip it; the room tells them LEFT, so the boat goes away for them too. A room
// from before 6 ignores it as well: the boat then goes a second after its last STATE.
package com.blazebaal.venice.core.net

import kotlin.math.abs

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

object Protocol {
    const val VERSION = 2
    const val HELLO = 1; const val PING = 2; const val STATE = 3; const val NPCS = 4; const val NAME = 5; const val INSIDE = 6
    const val WELCOME = 10; const val PONG = 11; const val SNAP = 12; const val NPCS_OUT = 13; const val HOST = 14; const val LEFT = 15
    const val FULL = 16; const val NAMES = 17; const val INSIDE_OUT = 18
    /** what a HELLO says after the name, one bit each; rooms and phones that don't know it never read so far: 1, INSIDE_OUT is understood */
    const val KNOWS_INSIDE = 1
    /** the kinds of building one can be inside of; 0: none */
    const val WORKSHOP = 1; const val POLICE = 2; const val DEALER = 3
    /** a player's boat: x, y, z, heading, pitch, roll, speed (m/s), trim (0..1), throttle (-1..1), flags */
    const val STATE_F = 10
    /** most NPC boats in one blob, most floats per boat */
    const val MAX_NPCS = 40; const val MAX_NPC_F = 6 + 4 * 9

    private inline fun build(f: DataOutputStream.() -> Unit): ByteArray { val b = ByteArrayOutputStream(64); DataOutputStream(b).f(); return b.toByteArray() }

    fun hello(name: String) = build { writeByte(HELLO); writeByte(VERSION); writeUTF(wire(name)); writeByte(KNOWS_INSIDE) }
    /** inside [name], whose door is at [x], [y]; kind 0: out again */
    fun inside(kind: Int, x: Float, y: Float, name: String) = build { writeByte(INSIDE); writeByte(kind); writeFloat(x); writeFloat(y); writeUTF(name.take(40)) }
    fun ping(clientMs: Double) = build { writeByte(PING); writeDouble(clientMs) }
    fun name(name: String) = build { writeByte(NAME); writeUTF(wire(name)) }
    /** the name (24 characters at most) and, after LOOK_SEP, the player's character code (core/Look) */
    const val LOOK_SEP = '\u001f'
    fun wire(n: String) = if (LOOK_SEP in n) n.substringBefore(LOOK_SEP).take(24) + LOOK_SEP + n.substringAfter(LOOK_SEP).take(120) else n.take(24)
    fun state(s: FloatArray, stamp: Double) = build { writeByte(STATE); writeDouble(stamp); for (i in 0 until STATE_F) writeFloat(s.getOrElse(i) { 0f }) }

    /** the host's NPC boats: u8 count, then per boat u16 id, u8 float count, the floats (NpcBoats pose layout) */
    fun npcs(ids: List<Int>, poses: List<FloatArray>, stamp: Double = 0.0) = build {
        writeByte(NPCS)
        val n = minOf(ids.size, MAX_NPCS)
        writeByte(n)
        for (i in 0 until n) {
            val p = poses[i]; val k = minOf(p.size, MAX_NPC_F)
            writeShort(ids[i] and 0xffff); writeByte(k); for (j in 0 until k) writeFloat(p[j])
        }
        // when the host made them, on the room's clock, at the END of the blob (the server relays the blob as it is;
        // older readers stop before it). Stamping them with the server's arrival time put the host's uplink jitter
        // straight into every NPC's position.
        if (stamp > 0.0) writeDouble(stamp)
    }

    /** somebody inside a building: which kind, where its door is, what it is called */
    class Indoors(val kind: Int, val x: Float, val y: Float, val name: String)

    // ---------------------------------------------------------------- reading what the server sends
    sealed class Msg {
        class Welcome(val id: Int, val host: Int, val serverMs: Double) : Msg()
        class Pong(val clientMs: Double, val serverMs: Double) : Msg()
        class Snap(val serverMs: Double, val ids: IntArray, val stamps: DoubleArray, val states: Array<FloatArray>) : Msg()
        class Npcs(val serverMs: Double, val ids: IntArray, val poses: Array<FloatArray>) : Msg()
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
            NPCS_OUT -> {
                val t = d.readDouble(); d.readUnsignedByte()      // the NPCS type byte of the host's blob, relayed as is
                val n = d.readUnsignedByte()
                val ids = IntArray(n); val ps = arrayOfNulls<FloatArray>(n)
                for (i in 0 until n) { ids[i] = d.readUnsignedShort(); val k = d.readUnsignedByte(); ps[i] = FloatArray(k) { d.readFloat() } }
                val made = if (d.available() >= 8) d.readDouble() else 0.0          // the host's own stamp, if it sent one
                @Suppress("UNCHECKED_CAST")
                Msg.Npcs(if (made > 0.0 && abs(made - t) < 5000.0) made else t, ids, ps as Array<FloatArray>)
            }
            HOST -> Msg.Host(d.readUnsignedByte())
            LEFT -> Msg.Left(d.readUnsignedByte())
            FULL -> Msg.Full
            NAMES -> { val n = d.readUnsignedByte(); Msg.Names((0 until n).associate { d.readUnsignedByte() to d.readUTF() }) }
            INSIDE_OUT -> { val n = d.readUnsignedByte(); Msg.Inside((0 until n).associate { d.readUnsignedByte() to Indoors(d.readUnsignedByte(), d.readFloat(), d.readFloat(), d.readUTF()) }) }
            else -> null
        }
    } catch (e: Exception) { null }

}
