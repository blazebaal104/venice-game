// The multiplayer lobby (tools/play/worker.js): which room to join - a public lagoon, a private room with an invite
// code, or a friend's room - and who of your friends is online. Every call runs on its own short thread and answers
// on that thread; the screens read the @Volatile fields. While you play online a heartbeat tells the server where
// you are every 30 s, so your friends see you.
package com.blazebaal.venice.online

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object Lobby {
    const val HOST = "venice-play.perlospam696.workers.dev"
    private const val BASE = "https://$HOST"
    private const val ABC = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    class Friend(val code: String, val name: String, val online: Boolean, val room: String)
    /** the friends list as last seen by the server (the codes come from the settings) */
    @Volatile var friends: List<Friend> = emptyList(); private set
    @Volatile var friendsAt = 0L; private set
    /** one line for the screen while a request runs or after one fails */
    @Volatile var note = ""

    fun newCode(): String { val r = java.security.SecureRandom(); return String(CharArray(6) { ABC[r.nextInt(ABC.length)] }) }
    fun validCode(c: String) = c.length == 6 && c.all { it in ABC }
    /** a room's name from an invite code, or the code back from a private room's name */
    fun roomOf(code: String) = "p-" + code.lowercase()
    fun codeOf(room: String) = if (room.startsWith("p-")) room.removePrefix("p-").uppercase() else ""
    /** a room elsewhere, for the filmed runs (SelfTest) */ @Volatile var test = ""
    fun wsUrl(room: String) = if (test.isNotEmpty()) "$test/room/$room/ws" else "wss://$HOST/room/$room/ws"

    private fun http(path: String, post: String? = null): String {
        // (the filmed runs' own server, on the machine beside the emulator: plain, and only there)
        if (test.isNotEmpty()) { val u = java.net.URI(test); java.net.Socket().use { k -> k.connect(java.net.InetSocketAddress(u.host, u.port), 7000); k.soTimeout = 7000; k.getOutputStream().write("GET $path HTTP/1.0\r\nHost: x\r\n\r\n".toByteArray()); return k.getInputStream().bufferedReader().readText().substringAfter("\r\n\r\n") } }
        val c = URL(BASE + path).openConnection() as HttpURLConnection
        c.connectTimeout = 7000; c.readTimeout = 7000
        try {
            if (post != null) {
                c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("content-type", "application/json")
                c.outputStream.use { it.write(post.toByteArray()) }
            }
            if (c.responseCode != 200) throw RuntimeException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().readText()
        } finally { c.disconnect() }
    }
    private fun bg(f: () -> Unit) = Thread({ try { f() } catch (_: Throwable) { } }, "lobby").apply { isDaemon = true; start() }

    /** the public lagoon with people in it and a seat left */
    /** which traffic this version has (core/Traffic.version): in the public lagoons only phones with the same one meet */ @Volatile var traffic = 0
    fun publicRoom(done: (String?) -> Unit) = bg {
        note = "Cerco una laguna…"
        val r = try { JSONObject(http("/public" + (if (traffic > 0) "?t=$traffic" else ""))).optString("room", "") } catch (e: Exception) { "" }
        note = if (r.isEmpty()) "Server non raggiungibile: riprova" else ""
        done(r.ifEmpty { null })
    }

    /** a new private room: its invite code */
    fun createRoom(done: (String?) -> Unit) = bg {
        note = "Creo la stanza…"
        val code = try { JSONObject(http("/create")).optString("code", "") } catch (e: Exception) { "" }
        note = if (code.isEmpty()) "Server non raggiungibile: riprova" else ""
        done(code.ifEmpty { null })
    }

    /** what became of a race of mine in a room I am not in: in the referee's own words (core/RaceClient), null: not reachable, or it still runs */
    fun raceOf(room: String, id: String, key: String, done: (String?) -> Unit) = bg {
        val r = try { val o = JSONObject(http("/room/$room/race/$id/$key")); if (o.optBoolean("running") || !o.has("race")) null else "result\t$id\t${o.optInt("place")}\t${o.optLong("prize")}\t${o.optLong("fine")}\t${o.optInt("ms")}\t${o.optInt("none")}" } catch (e: Exception) { null }
        done(r)
    }

    /** the race rooms one can join or watch (and those a friend with my [code] was invited to); null: no server, or one that doesn't have them yet */
    fun races(code: String, done: (List<com.blazebaal.venice.jobs.RaceRun.Open>?) -> Unit) = bg {
        val r = try { val a = JSONArray(http("/races?c=$code")); List(a.length()) { i -> val o = a.getJSONObject(i); val n = o.optJSONArray("names"); com.blazebaal.venice.jobs.RaceRun.Open(o.getString("room"), o.getString("id"), o.getString("route"), o.optLong("fee"), o.optInt("priv") == 1, o.optInt("state"), o.optInt("n"), o.optString("host", ""), if (n == null) emptyList() else List(n.length()) { n.optString(it) }, o.optInt("watch")) } } catch (e: Exception) { null }
        done(r)
    }
    /** the best times of a course over all the rooms: name, boat, ms */
    fun records(route: String, done: (List<Triple<String, String, Int>>) -> Unit) = bg { val a = JSONArray(http("/records?r=$route")); done(List(a.length()) { i -> val o = a.getJSONObject(i); Triple(o.optString("name", ""), o.optString("boat", ""), o.optInt("ms")) }) }

    /** where your friends are now */
    fun refreshFriends(codes: List<String>) = bg {
        if (codes.isEmpty()) { friends = emptyList(); friendsAt = System.currentTimeMillis(); return@bg }
        val arr = JSONArray(http("/friends?c=" + codes.joinToString(",")))
        friends = List(arr.length()) { i -> arr.getJSONObject(i).let { Friend(it.getString("code"), it.optString("name", ""), it.optBoolean("online"), it.optString("room", "")) } }
        friendsAt = System.currentTimeMillis()
    }

    // ---------------------------------------------------------------- "I'm here": every 30 s while online
    @Volatile private var beat: Thread? = null
    fun heartbeat(code: () -> String, name: () -> String, room: () -> String) {
        if (beat != null) return
        beat = Thread({
            try {
                while (true) {
                    val r = room()
                    try {
                        val o = JSONObject().put("code", code()).put("name", name())
                        if (r.isEmpty()) o.put("offline", true) else o.put("room", r)
                        http("/presence", o.toString())
                    } catch (_: Exception) { }
                    Thread.sleep(if (r.isEmpty()) 60_000L else 30_000L)
                }
            } catch (_: InterruptedException) { }
        }, "presence").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }
    /** said at once when you leave, so friends don't see you online for another minute */
    fun leaving(code: String) = bg { http("/presence", JSONObject().put("code", code).put("offline", true).toString()) }
}
