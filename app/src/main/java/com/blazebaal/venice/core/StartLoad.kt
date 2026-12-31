// Going somewhere that has to be loaded: a job's start and end, a new start after a wreck, a teleport, a colleague's boat, a station's rooms, a workshop. The game
// (GL thread) says what is still missing, the loading screen (ui/LoadingView, the page's own thread) shows it. All times are the clock's, never the game's: the game's step
// is cut at 0.05 s, so on a phone at five frames a second its "4 seconds" were sixteen. Pure; tested in StartTests.
package com.blazebaal.venice.core

class StartLoad(private val now: () -> Long = System::nanoTime) {
    enum class Phase { IDLE, LOADING, /** ready behind the screen: the first pictures are being drawn */ SETTLING, /** the screen goes, the game is there */ OPENING, FAILED }
    /** something it waits for: what the screen says while it is the one, and its share of the bar */
    class Part(val id: String, val says: String, val weight: Float) { @Volatile var done = 0f }

    @Volatile var phase = Phase.IDLE; private set
    /** the job ("" none), what it is called on the screen, a line about it, may it be given up */
    @Volatile var key = ""; private set; @Volatile var title = ""; private set; @Volatile var tip = ""; private set; @Volatile var cancellable = false; private set
    @Volatile var parts: List<Part> = emptyList(); private set
    /** the picture is black already: the screen comes at once, without waiting to see whether it is over in a moment */ @Volatile var fromBlack = false
    /** counts the starts: a view or a worker that kept an old number is out of date */ @Volatile var turn = 0; private set
    /** the screen's buttons, taken by the game */ @Volatile private var wantCancel = false; @Volatile private var wantRetry = false
    private var t0 = 0L; private var moved = 0L; private var best = 0f; private var openAt = 0L; @Volatile private var last = 0L; private var shownR = 0f; private var shownAt = 0L; private var frames = 0; private val took = LinkedHashMap<String, Float>()

    /** what is still missing, for whoever looks into it */ @Volatile var note = ""
    val busy get() = phase == Phase.LOADING || phase == Phase.SETTLING || phase == Phase.FAILED
    /** nothing of the city can be seen: no need to draw it */ val hidden get() = phase == Phase.LOADING || phase == Phase.FAILED
    @Synchronized fun age(): Float = if (phase == Phase.IDLE) 0f else (now() - t0) / 1e9f
    @Synchronized fun openFor(): Float = if (phase == Phase.OPENING) (now() - openAt) / 1e9f else 0f

    /** false: something is already on its way, and this changes nothing (a second tap) */
    @Synchronized fun begin(key: String, title: String, tip: String, cancellable: Boolean, parts: List<Part>): Boolean {
        if (busy) return false
        this.key = key; this.title = title; this.tip = tip; this.cancellable = cancellable; this.parts = parts; turn++; t0 = now(); moved = t0; last = t0; best = 0f; shownR = 0f; shownAt = t0; wantCancel = false; wantRetry = false; frames = 0; took.clear(); fromBlack = false; phase = Phase.LOADING; return true
    }
    /** the same journey, now with other things to wait for (you are there: the view) */
    @Synchronized fun next(parts: List<Part>) { if (!busy) return; val was = this.parts.filter { a -> parts.none { it.id == a.id } }; for (p in was) p.done = 1f; this.parts = was + parts; moved = now() }

    fun part(id: String) = parts.firstOrNull { it.id == id }
    @Synchronized fun set(id: String, done: Float) { val p = part(id) ?: return; val d = if (done.isFinite()) done.coerceIn(0f, 1f) else 0f; if (d > p.done) { p.done = d; moved = now(); if (d >= 1f && id !in took) took[id] = (now() - t0) / 1e9f } }
    val ready get() = parts.all { it.done >= 1f }
    /** how much is really there */
    fun real(): Float { val w = parts.sumOf { it.weight.toDouble() }; return if (w <= 0.0) 1f else (parts.sumOf { (it.weight * it.done).toDouble() } / w).toFloat().coerceIn(0f, 1f) }
    /** what the bar shows: goes after what is there, never back, and while nothing new comes creeps a little into the next piece, so one sees it is alive */
    @Synchronized fun bar(): Float {
        val n = now(); val dt = ((n - shownAt) / 1e9f).coerceIn(0f, 0.25f); shownAt = n
        if (phase == Phase.OPENING || phase == Phase.SETTLING) { shownR += (1f - shownR) * (1f - Math.exp(-dt * 14.0).toFloat()); return shownR }
        val r = real(); val lead = r + (1f - r) * CREEP; val behind = shownR < r - 0.005f; val to = if (behind) r else lead; val v = if (behind) 7f else 0.22f
        shownR = maxOf(shownR, shownR + (to - shownR) * (1f - Math.exp((-dt * v).toDouble()).toFloat())).coerceAtMost(0.99f); return shownR
    }
    fun says(): String = when (phase) { Phase.FAILED -> "Il caricamento si è fermato"; Phase.SETTLING, Phase.OPENING -> "Si parte"; else -> parts.firstOrNull { it.done < 1f }?.says ?: "Quasi pronto" }

    /** seconds since the game last came by */ fun quiet(): Float = if (phase == Phase.IDLE) 0f else (now() - last) / 1e9f
    /** once a frame while it lasts. The page in the background is no time (a frame counts a second at most). True: it has just given up waiting */
    @Synchronized fun tick(): Boolean {
        val n = now(); val gap = n - last; last = n; if (gap > SECOND) { t0 += gap - SECOND; moved += gap - SECOND }
        if (phase == Phase.OPENING && n - openAt > SECOND) phase = Phase.IDLE
        if (phase == Phase.LOADING && (n - moved > HANG_S * SECOND || n - t0 > MOST_S * SECOND)) { phase = Phase.FAILED; return true }
        return false
    }
    /** everything is in: draw a few pictures behind the screen (what is made the first time it is drawn), then open. True: open now */
    @Synchronized fun settled(): Boolean { if (phase == Phase.LOADING) { phase = Phase.SETTLING; frames = 0; return false }; return phase == Phase.SETTLING && ++frames >= SETTLE }
    @Synchronized fun open() { if (!busy) return; took["fine"] = (now() - t0) / 1e9f; phase = Phase.OPENING; openAt = now() }
    /** too late to give it up */ fun noReturn() { cancellable = false }
    @Synchronized fun stop() { phase = Phase.IDLE; wantCancel = false; wantRetry = false }
    fun askCancel() { if (busy && cancellable) wantCancel = true }
    fun askRetry() { if (phase == Phase.FAILED) wantRetry = true }
    @Synchronized fun takeCancel(): Boolean { val w = wantCancel; wantCancel = false; return w && busy }
    /** "Riprova": the same journey from now, what is there already stays */
    @Synchronized fun takeRetry(): Boolean { val w = wantRetry; wantRetry = false; if (!w || phase != Phase.FAILED) return false; phase = Phase.LOADING; t0 = now(); moved = t0; return true }
    /** "merci 2.31 s: posti 0.01, città 1.40, vista 2.20" */
    @Synchronized fun story(): String = "${key.ifEmpty { title.lowercase() }} %.2f s: ".format(java.util.Locale.US, took["fine"] ?: age()) + parts.joinToString(", ") { p -> p.id + (took[p.id]?.let { " %.2f".format(java.util.Locale.US, it) } ?: " %d%%".format((p.done * 100).toInt())) }

    companion object {
        const val SECOND = 1_000_000_000L
        /** nothing new for this long: it hangs; and the longest it may take in all */ const val HANG_S = 12L; const val MOST_S = 60L
        const val CREEP = 0.10f; const val SETTLE = 3
        /** the one of the game */ val it = StartLoad()
    }
}
