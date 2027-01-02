// The game's own end of the room's post: the online room's when there is a link, else a room for one on this phone, so everything written
// for several officers runs the same alone. The renderer calls frame() once a frame; everybody else uses Wire.post, Wire.card and Wire.now().
package com.blazebaal.venice.core.net

object Wire {
    val post = Post()
    val me get() = post.me
    private var room: PostRoom? = null; private var said: Card? = null; private var tickAt = 0.0
    @Volatile private var session: NetSession? = null
    /** in a room with others (or waiting for the link to come back) */
    val shared get() = session != null
    /** the room's clock, ms: the same moment on every phone */
    fun now(): Double = session?.serverNow() ?: (System.nanoTime() / 1e6)

    // ---- who I am for the others: whoever owns a field sets it, frame() sends the card when it changed
    @Volatile var name = ""; @Volatile var role = Role.NONE; @Volatile var crew = ""; @Volatile var place = ""; @Volatile var sign = ""; @Volatile var health = 1f; /** this game's build: phones with another one may see other things */ @Volatile var build = 0
    val card: Card get() = Card(me, session?.myId?.coerceAtLeast(0) ?: 0, name, role, crew, place, sign, health, homeX, homeY, build)
    @Volatile var homeX = 0f; @Volatile var homeY = 0f

    /** everybody in the room but me, by their number */
    fun others(): List<Card> = post.under("p/").mapNotNull { Card.read(it.data) }.filter { it.who != me }
    fun of(who: Int): Card? = if (who == me) card else post.get(Card.topic(who))?.let { Card.read(it.data) }
    fun officers(): List<Card> = others().filter { it.role == Role.OFFICER }

    /** whoever has another build: his name, and whether ours is the older one */
    fun odd(): List<Pair<Card, Boolean>> = if (build == 0) emptyList() else others().filter { it.build != build }.map { it to (it.build > build) }

    /** once a frame; [net]: the online link, null when playing alone */
    fun frame(net: NetSession?) {
        if (net !== session) { session = net; if (net != null) room = null }
        if (net == null) {
            val t = System.nanoTime() / 1e6
            val r = room ?: PostRoom({ System.nanoTime() / 1e6 }).also { r -> room = r; post.linked { b -> r.message(1, b) }; r.join(1, post.secret, 0, 0) { post.receive(it) } }
            if (t - tickAt > 500) { tickAt = t; r.tick() }
        }
        val c = card; val s = said; val on = post.get(c.topic)
        if (post.ready && (s == null || on == null || c.seat != s.seat || c.name != s.name || c.role != s.role || c.crew != s.crew || c.place != s.place || c.sign != s.sign || kotlin.math.abs(c.health - s.health) > 0.02f || (c.health <= 0f) != (s.health <= 0f) || c.x != s.x || c.y != s.y || c.build != s.build) &&
            System.nanoTime() / 1e6 > sentAt + 150) { said = c; sentAt = System.nanoTime() / 1e6; post.set(c.topic, c.write(), ttl = 3) }
        post.pump(); Party.frame(post)
    }
    /** to those in my boat (Party.sendVoice), from any thread */ internal fun voice(b: ByteArray, len: Int) { session?.voice(b, len) }
    private var sentAt = 0.0
}
