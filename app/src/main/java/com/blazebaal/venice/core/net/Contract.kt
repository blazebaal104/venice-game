// What the parts of the game made by different hands agree on: who plays what, who sits with whom, what is going on in the city.
// Each is an entry of the room's post (core/net/Post), so everybody sees the same and whoever comes later finds it. Written with a version
// first and read leniently: a field added at the end is simply not there for a phone that doesn't know it.
//
//   p/<who>              Card       every player, set by himself, gone with him                                (Post.hex(Post.me) is <who>)
//   crew/<id>            Crew       a boat with more than one officer; set by whoever has the wheel
//   crew/<id>/<seat>     -          who sits there: Post.claim, so two never get the same seat (Crew.Seat.name in small letters)
//   inc/<id>             Incident   set only by its boss
//   inc/<id>/boss        -          whose phone runs it: Post.claim, gone with him, then the next officer on it takes it over
//   inc/<id>/on/<who>    -          an officer who answered it
//   and events: inc/<id>/say (a radio line, utf), ping (Ping), radio (a preset line's number)
package com.blazebaal.venice.core.net

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/** what a player is doing in the city; new ones only at the end */
enum class Role { NONE, OFFICER, DISPATCHER, PILOT }

private inline fun pack(version: Int, f: DataOutputStream.() -> Unit) = Post.build { writeByte(version); f() }
private inline fun <T> unpack(b: ByteArray, f: DataInputStream.(Int) -> T): T? = try { val d = DataInputStream(ByteArrayInputStream(b)); d.f(d.readUnsignedByte()) } catch (e: Exception) { null }
private fun <T> List<T>.at(i: Int) = getOrElse(i) { this[0] }

/** a player as the others know him */
class Card(val who: Int, /** his seat number in the room (the boats' and names' id), changes with every connection */ val seat: Int, val name: String, val role: Role = Role.NONE,
           /** the crew he sits in, "" his own boat */ val crew: String = "", /** the station he is in, "" none */ val place: String = "", /** the call sign on the radio */ val sign: String = "",
           /** health 0..1; 0 is down */ val health: Float = 1f, /** where he waits when he has no boat in the water */ val x: Float = 0f, val y: Float = 0f, /** the build of his game; 0: too old to say */ val build: Int = 0) {
    fun write() = pack(1) { writeInt(who); writeShort(seat); writeUTF(name.take(24)); writeByte(role.ordinal); writeUTF(crew); writeUTF(place.take(40)); writeUTF(sign.take(24)); writeFloat(health); writeFloat(x); writeFloat(y); writeInt(build) }
    val topic get() = topic(who)
    companion object {
        fun topic(who: Int) = "p/" + Post.hex(who)
        fun read(b: ByteArray) = unpack(b) { Card(readInt(), readUnsignedShort(), readUTF(), Role.values().toList().at(readUnsignedByte()), readUTF(), readUTF(), readUTF(), readFloat(), readFloat(), readFloat(), if (available() >= 4) readInt() else 0) }
    }
}

/** the officers in one boat; who sits where are the claims under it */
class Crew(val id: String, /** who has the wheel */ val driver: Int, val sign: String, val boat: String, /** the incident they are on, 0 none */ val incident: Int = 0, val open: Boolean = true) {
    enum class Seat { DRIVER, GUNNER, RADAR; val key get() = name.lowercase() }
    fun write() = pack(1) { writeUTF(id); writeInt(driver); writeUTF(sign.take(24)); writeUTF(boat.take(32)); writeInt(incident); writeBoolean(open) }
    val topic get() = "crew/$id"
    companion object {
        fun seat(id: String, s: Seat) = "crew/$id/${s.key}"
        fun read(b: ByteArray) = unpack(b) { Crew(readUTF(), readInt(), readUTF(), readUTF(), readInt(), readBoolean()) }
    }
}

/** one of those you are after */
class Suspect(/** his number in the incident */ val n: Int, /** who he is: everybody dresses the same person from it */ val seed: Int, val state: State = State.FREE, val health: Float = 1f, /** which of their boats, -1 none */ val boat: Int = 0,
              /** the officer who has him, 0 nobody */ val by: Int = 0) {
    enum class State { FREE, SURRENDERED, DOWN, CUFFED, GONE }
}

/** something the police goes to. Only its boss writes it; everybody reads it */
class Incident(val id: Int, val type: Type, val place: String, val x: Float, val y: Float, val stage: Stage = Stage.REPORTED, /** the room's clock, ms */ val since: Double = 0.0,
               val suspects: List<Suspect> = emptyList(), val officers: List<Int> = emptyList(), val outcome: Outcome = Outcome.NONE, val boats: Int = 1, /** everything it is made from */ val seed: Int = 0) {
    enum class Type { ROBBERY, SMUGGLING, SPEEDING, STOLEN, WANTED, FIGHT, FIRE, RESCUE, OTHER }
    enum class Stage { REPORTED, CHASE, SHOOTOUT, STOPPED, CUSTODY, TOW, CLOSED }
    enum class Outcome { NONE, ARRESTED, ESCAPED, DOWN, CANCELLED }
    fun write() = pack(1) { writeInt(id); writeByte(type.ordinal); writeUTF(place.take(60)); writeFloat(x); writeFloat(y); writeByte(stage.ordinal); writeDouble(since); writeByte(boats); writeInt(seed); writeByte(outcome.ordinal)
        writeByte(suspects.size); for (s in suspects) { writeByte(s.n); writeInt(s.seed); writeByte(s.state.ordinal); writeFloat(s.health); writeByte(s.boat); writeInt(s.by) }; writeByte(officers.size); for (o in officers) writeInt(o) }
    fun with(stage: Stage = this.stage, x: Float = this.x, y: Float = this.y, suspects: List<Suspect> = this.suspects, officers: List<Int> = this.officers, outcome: Outcome = this.outcome, boats: Int = this.boats) = Incident(id, type, place, x, y, stage, since, suspects, officers, outcome, boats, seed)
    val topic get() = topic(id)
    val over get() = stage == Stage.CLOSED
    companion object {
        fun topic(id: Int) = "inc/$id"
        fun read(b: ByteArray) = unpack(b) { val id = readInt(); val ty = Type.values().toList().at(readUnsignedByte()); val pl = readUTF(); val x = readFloat(); val y = readFloat(); val st = Stage.values().toList().at(readUnsignedByte()); val since = readDouble(); val boats = readByte().toInt(); val seed = readInt(); val out = Outcome.values().toList().at(readUnsignedByte())
            val s = List(readUnsignedByte()) { Suspect(readUnsignedByte(), readInt(), Suspect.State.values().toList().at(readUnsignedByte()), readFloat(), readByte().toInt(), readInt()) }; Incident(id, ty, pl, x, y, st, since, s, List(readUnsignedByte()) { readInt() }, out, boats, seed) }
    }
}

/** a mark one puts on everybody's map for a while */
class Ping(val kind: Kind, val x: Float, val y: Float) {
    enum class Kind { HERE, SUSPECT, HELP, BLOCK, DANGER }
    fun write() = pack(1) { writeByte(kind.ordinal); writeFloat(x); writeFloat(y) }
    companion object { const val TOPIC = "ping"; fun read(b: ByteArray) = unpack(b) { Ping(Kind.values().toList().at(readUnsignedByte()), readFloat(), readFloat()) } }
}
