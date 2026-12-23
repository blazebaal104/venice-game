// How somebody stands there while the police have a word with them: nobody is a statue, and nobody is all of a piece. A person
// shifts, checks the time, rubs their neck, folds their arms when they've had enough, talks with their hands - this is Venice -
// and, when there is something under the tarpaulin, looks at the tarpaulin once too often. Nervous isn't guilty: an anxious
// innocent does most of it too. Pure: fills core/Act; the words are core/PatrolCheck's, the drawing render/PoliceScene's.
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

class Demeanour(private val c: Citizen, /** 0: at the wheel */ private val i: Int) {
    enum class G(/** seconds */ val takes: Float) { REST(3.5f), HIPS(7f), CROSSED(9f), /** a hand at the chin */ NECK(3.2f), BROW(2.6f), WATCH(2.8f), LOOK_ROUND(3.4f), GLANCE(1.7f), PALMS(2.6f), EXPLAIN(4f), POINT(2.6f), CHEST(2.4f), SHRUG(1.9f), PINECONE(2.4f), PRAY(2.8f), EASY(2.4f), GIVE(4f), BLOW(5f), UP(3f), WAVE(3f), NOD(1.6f), NO(1.8f), LEAN(6f) }
    private val r = Random(c.seed * 53L + i * 17L)
    var now = G.REST; private set; var t = 0f; private set; private var clock = r.nextFloat() * 20f
    /** 0 at ease .. 1 beside themselves */
    var stress = 0f; private set
    /** how high their eyes are over the floor (m), standing: what goes to the face finds it on short and tall */ var eyes = 1.66f
    private var last = G.REST; private var said = 0; private var k = 0f; private var rest = 1.5f
    private val drunk = if (i == 0) (c.alcohol / 1.6f).coerceIn(0f, 1f) else 0f
    /** something they'd rather you didn't look at, and a face that can't hide it */
    private val tell = (Citizen.Trouble.CONTRABAND in c.troubles || Citizen.Trouble.ARMED in c.troubles) && c.mood != Citizen.Mood.CALM
    // open hands talk; a closed one rests on a hip, gathers its fingers, holds a paper
    private fun hands(k: Grip.Kind, r: Float) = Array(2) { Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 0f, 0f), r, k, slips = false) }
    private val open = hands(Grip.Kind.FLAT, 0.004f); private val fine = hands(Grip.Kind.PINCH, 0.006f)
    // where each hand is on its way to: it never jumps to a new place, it gathers speed, swings there in an arc and settles
    private val at = Array(2) { FloatArray(9) }; private val v = Array(2) { FloatArray(3) }; private val want = Array(2) { FloatArray(9) }; private var begun = false; private var dt0 = 0f
    // ---- the recorded ones (core/Mocap, tools/actor/mocap_export.py police): a real person's whole body. What has no clip is posed by hand over the clip of somebody standing there
    private fun name(g: G) = when (g) { G.SHRUG -> "shrug"; G.EXPLAIN -> "ask"; G.PALMS -> if (flip) "argue" else "argue2"; G.GIVE -> "pockets"; G.NOD -> "nod"; G.NO -> "no"; G.NECK -> "think"; G.WAVE -> "wave"; G.CHEST -> "thanks"; G.BROW -> "reject"; G.EASY -> "dismiss"; else -> null }
    private val still = if (drunkAtAll(c, i)) "drunk" else "idle"
    private var clip: Mocap.Clip? = null; private var clipOf: G? = null; private var clipT = 0f; private var standT = r.nextFloat() * 30f; private var flip = false
    private fun drunkAtAll(c: Citizen, i: Int) = i == 0 && c.alcohol > 0.8f
    /** the clip of what they are doing, null: none is there, or it is done by hand */
    private fun recorded(): Mocap.Clip? { if (clipOf != now) { clipOf = now; flip = r.nextBoolean(); clip = name(now)?.let { Mocap.clip(it) }; clipT = 0f }; return clip }
    private var legs = -1f; private var back = 0f; private var head = 0f
    /** how much of the recording there is: it comes and goes, it doesn't switch */
    private fun share(l: Float, b: Float, h: Float, dt: Float) { if (legs < 0f) { legs = l; back = b; head = h; return }; val k = 1f - exp(-dt * 5f); legs += (l - legs) * k; back += (b - back) * k; head += (h - head) * k }
    /** how long this one goes on: a recording is played out, not cut */
    private fun lasts(): Float { val k = recorded(); return if (k == null || k.loop || now == G.GIVE) now.takes else (k.seconds - 0.35f).coerceIn(1.2f, 7f) }
    // the body goes first: the weight on one leg or the other, the chest turning to what the hand is about to do
    private var weight = 0f; private var weightTo = 0.6f; private var weightT = 2f; private var lead = 0f
    private fun go(g: G) { now = g; t = 0f }

    /** [check]: null before it begins. [speaks]: it is this one's turn to talk */
    fun update(dt: Float, check: PatrolCheck?, handsUp: Boolean) {
        clock += dt; t += dt; clipT += dt; standT += dt; dt0 += dt; weightT -= dt; if (weightT <= 0f) { weightT = 3.5f + 5f * r.nextFloat(); weightTo = (if (weightTo > 0f) -1f else 1f) * (0.45f + 0.55f * r.nextFloat()) }
        val base = when (c.mood) { Citizen.Mood.NERVOUS -> 0.6f; Citizen.Mood.ANNOYED -> 0.35f; Citizen.Mood.CALM, Citizen.Mood.FRIENDLY -> 0.1f; else -> 0.2f } + (if (c.character == Citizen.Character.ANXIOUS) 0.25f else 0f) + (if (c.worst >= 3) 0.12f else 0f)
        val want = (base + (check?.pressure ?: 0f)).coerceIn(0f, 1f); stress += (want - stress) * min(1f, dt * 0.5f)
        if (handsUp) { if (now != G.UP) go(G.UP); k = min(1f, k + dt * 3f); return }
        if (now == G.UP) go(G.REST)
        val d = check?.doing
        // what they are asked to do comes first
        if (i == 0 && d == PatrolCheck.Act.DOCUMENTS) { if (now != G.GIVE) go(G.GIVE) }
        else if (i == 0 && d == PatrolCheck.Act.BREATH) { if (now != G.BLOW) go(G.BLOW) }
        else {
            if (now == G.GIVE || now == G.BLOW) go(G.REST)
            // a line just said: the hands say it too
            if (check != null) { val l = check.log; if (l.size > said) { for (q in said until l.size) if (!l[q].you && (if (l[q].who == c.name) i == 0 else l[q].who == "Passeggero" && i == 1 || l[q].who == "Bambino" && i == 2)) { run { var g = speech(l[q].topic); if (g == now || g == last) g = speech(l[q].topic); last = now; go(g) }; rest = 0.6f }; said = l.size } }
            if (t > lasts()) { if (now != G.REST) { go(G.REST); rest = 0.8f + 4.5f * r.nextFloat() * (1.2f - stress) } else if (t > rest) go(idle(check)) }
        }
        k += ((if (now == G.REST) 0f else 1f) - k) * min(1f, dt * 5f)
    }
    /** the gesture that goes with what is said ([topic]: the line's key) */
    private fun speech(topic: String): G {
        fun of(vararg g: G) = g[r.nextInt(g.size)]
        val t0 = topic.removePrefix("en."); val hot = c.character == Citizen.Character.GRUFF || c.character == Citizen.Character.CHEEKY
        return when {
            t0.startsWith("whose.NOBODY") || t0.startsWith("motor.lie") || t0.startsWith("search.bad") -> of(G.SHRUG, G.PALMS, G.NECK)
            t0.startsWith("where") -> of(G.POINT, G.POINT, G.EXPLAIN); t0.startsWith("whose") -> of(G.CHEST, G.EXPLAIN, G.PALMS); t0.startsWith("hello") -> if (hot) of(G.PINECONE, G.SHRUG) else of(G.NOD, G.WAVE, G.PALMS)
            t0.startsWith("reason") -> if (hot) of(G.PINECONE, G.SHRUG, G.PALMS) else of(G.PALMS, G.CHEST, G.EXPLAIN); t0.startsWith("fine") || t0.startsWith("seize") || t0.startsWith("arrest") -> if (hot) of(G.PINECONE, G.NO) else of(G.PRAY, G.BROW, G.NO)
            t0.startsWith("bribe") -> of(G.EASY, G.PRAY); t0.startsWith("press.confess") || t0.startsWith("sorry") -> of(G.BROW, G.PRAY, G.NECK); t0.startsWith("press.angry") -> of(G.PINECONE, G.NO, G.CROSSED); t0.startsWith("press") -> of(G.EXPLAIN, G.PALMS)
            t0.startsWith("free") || t0.startsWith("warn") || t0.startsWith("thanks") -> of(G.NOD, G.WAVE, G.CHEST); t0.startsWith("wait") -> if (stress > 0.5f) of(G.PALMS, G.PRAY) else of(G.WATCH, G.PALMS); t0.startsWith("drink.lie") -> of(G.EASY, G.NO, G.CHEST); t0.startsWith("plead") -> G.PRAY
            else -> of(G.EXPLAIN, G.PALMS, if (hot) G.PINECONE else G.NOD)
        }
    }
    /** what they do with themselves while nothing is said */
    private fun idle(check: PatrolCheck?): G {
        val w = ArrayList<Pair<G, Float>>(); val p = check?.patience ?: 1f
        w.add(G.REST to 1.6f); w.add(G.LOOK_ROUND to 1.2f + stress); w.add(G.WATCH to if (p < 0.6f) 1.6f else 0.4f); w.add(G.HIPS to 0.9f); w.add(G.CROSSED to (if (p < 0.5f) 2.4f else 0.5f) + (if (c.character == Citizen.Character.GRUFF || c.character == Citizen.Character.PROUD) 1f else 0f))
        w.add(G.NECK to 0.3f + 2.2f * stress); w.add(G.BROW to 1.6f * stress); w.add(G.GLANCE to if (i == 0 && tell) 2.6f else 0.35f + 0.5f * stress); w.add(G.LEAN to if (stress < 0.3f) 1f else 0.2f)
        var u = r.nextFloat() * w.sumOf { it.second.toDouble() }.toFloat(); for ((g, x) in w) { u -= x; if (u <= 0f) return g }; return G.REST
    }

    /** lays the gesture over [a] (standing or sitting where it is); [to]: where the officer is from here, rad against the boat; [stern]: where the stern is */
    fun pose(a: Act, to: Float, stern: Float) {
        val set = when (now) { G.PINECONE, G.GIVE, G.BLOW, G.NECK -> fine; else -> open }; val l = set[0]; val q = set[1]
        val sit = a.body == Act.Body.SIT; val drop = if (sit) a.seat + 0.62f - 1.42f - a.seat else 0f; val co = cos(a.yaw); val si = sin(a.yaw); val e = (t / 0.45f).coerceIn(0f, 1f); val w = clock
        /** a hand at (forward, left, up): the back of it to (bf, bs, bu), the way from its little finger to the index (tf, ts, tu); all against the body */
        fun put(g: Grip, f: Float, s: Float, u: Float, bf: Float, bs: Float, bu: Float, tf: Float, ts: Float, tu: Float) { val w = want[if (g === l) 0 else 1]; val nb = sqrt(bf * bf + bs * bs + bu * bu); val nt = sqrt(tf * tf + ts * ts + tu * tu); w[0] = f; w[1] = s; w[2] = u; w[3] = bf / nb; w[4] = bs / nb; w[5] = bu / nb; w[6] = tf / nt; w[7] = ts / nt; w[8] = tu / nt }
        // unless there is something to do with them: hanging by the thighs, or on the knees
        if (sit) { put(l, 0.30f, 0.12f, 0.955f, 0f, 0f, 1f, 0f, -1f, 0f); put(q, 0.30f, -0.12f, 0.955f, 0f, 0f, 1f, 0f, 1f, 0f) } else { put(l, 0.03f, 0.25f, 0.87f, 0.12f, 1f, 0f, 1f, -0.12f, 0.1f); put(q, 0.03f, -0.25f, 0.87f, 0.12f, -1f, 0f, 1f, 0.12f, 0.1f) }
        a.reach = 0.55f
        // breathing, the weight from one foot to the other, and what the drink does to it
        weight += (weightTo - weight) * (1f - exp(-dt0 * 1.7f)); a.side = 0.055f * weight + 0.012f * sin(w * 0.55f + i) + drunk * 0.09f * sin(w * 0.9f); a.twist = -0.05f * weight + 0.04f * sin(w * 0.33f + 2f * i) + drunk * 0.08f * sin(w * 0.7f + 1f); a.bend += 0.012f * sin(w * 1.5f) + drunk * 0.06f; a.lean = drunk * 0.05f * sin(w * 0.8f + 2f)
        var look = Pilot.wrap(to - a.yaw); var pitch = 0.03f * sin(w * 0.8f)
        // the shy look at the floor, the bold look back
        if (stress > 0.5f && sin(w * 0.47f + 3f * i) > 0.35f) { look *= 0.35f; pitch = 0.32f }
        val fade = ((t - 0.9f) / 1.2f).coerceIn(0f, 1f)
        when (now) {
            G.REST -> { }
            G.HIPS -> { put(l, 0.03f, 0.19f, 1.03f, 0.15f, 1f, 0f, 0.75f, 0f, 0.6f); put(q, 0.03f, -0.19f, 1.03f, 0.15f, -1f, 0f, 0.75f, 0f, 0.6f) }
            G.CROSSED -> { put(l, 0.27f, -0.13f, 1.20f, 1f, 0f, 0.1f, 0f, 0f, 1f); put(q, 0.24f, 0.13f, 1.14f, 1f, 0f, 0.1f, 0f, 0f, 1f) }
            G.NECK -> { put(q, 0.15f, 0.03f, eyes - 0.17f + 0.012f * sin(w * 7f), 0.45f, -0.85f, -0.2f, -0.75f, -0.3f, 0.5f); pitch += 0.22f; look *= 0.6f }
            G.BROW -> { put(q, 0.17f, -0.05f + 0.05f * sin(w * 5f), eyes + 0.02f, 1f, 0f, 0.2f, 0f, 0f, 1f); pitch += 0.12f }
            G.WATCH -> { put(l, 0.26f, 0.06f, 1.20f, 0.2f, 0f, 1f, 1f, 0f, 0f); pitch += 0.42f; look *= 0.2f }
            G.LOOK_ROUND -> look = 0.9f * sin(t * 1.8f)
            G.GLANCE -> { look = Pilot.wrap(stern - a.yaw).coerceIn(-1.25f, 1.25f); pitch = 0.22f; a.twist += look * 0.18f }
            G.PALMS -> { val b = 0.028f * sin(w * 5f) * (1.4f - fade) - 0.10f * fade; put(l, 0.29f, 0.26f, 1.13f + b, 0f, 0.3f, -1f, 0.25f, 1f, 0.2f); put(q, 0.27f, -0.28f, 1.11f + b * 0.8f, 0f, -0.3f, -1f, 0.25f, -1f, 0.2f) }
            G.EXPLAIN -> { put(q, 0.36f, -0.18f + 0.09f * sin(w * 3.1f), 1.22f + 0.07f * sin(w * 4.6f), 0.1f, -0.5f, -0.8f, 0.3f, -0.8f, 0.5f); if (sin(w * 0.9f) > -0.2f) put(l, 0.33f, 0.22f + 0.05f * sin(w * 2.7f), 1.14f + 0.05f * sin(w * 3.9f), 0.1f, 0.5f, -0.8f, 0.3f, 0.8f, 0.5f); a.twist += 0.05f * sin(w * 1.7f) }
            G.POINT -> { val o = 0.27f * e; put(q, 0.36f + o * 0.5f, -0.28f - o * 0.7f, 1.30f + 0.04f * sin(w * 5f), 0.2f, 0f, 1f, 0.5f, 0.85f, 0f); a.twist -= 0.18f * e; look += -0.45f * e * (if (sin(w * 2f) > 0f) 1f else 0f) }
            G.CHEST -> put(q, 0.19f, 0.02f, 1.27f + 0.015f * sin(w * 8f), 1f, 0f, 0.1f, 0f, 0.2f, 1f)
            G.SHRUG -> { val b = 0.10f * sin((t / now.takes).coerceIn(0f, 1f) * PI.toFloat()); put(l, 0.22f, 0.36f, 1.10f + b, 0f, 0.2f, -1f, 0.2f, 1f, 0f); put(q, 0.22f, -0.36f, 1.10f + b, 0f, -0.2f, -1f, 0.2f, -1f, 0f); a.lean -= 0.03f; pitch -= 0.08f }
            // the fingers gathered, going up and down: "but what do you want?"
            G.PINECONE -> { put(q, 0.33f, -0.13f, 1.27f + 0.05f * sin(w * 11f), 0.35f, 0f, -0.93f, 0.9f, 0f, 0.35f); a.lean += 0.03f; pitch -= 0.05f }
            G.PRAY -> { val b = 0.05f * sin(w * 8f); put(l, 0.32f + b * 0.4f, 0.030f, 1.27f + b, 0f, 1f, 0f, -0.8f, 0f, 0.6f); put(q, 0.32f + b * 0.4f, -0.030f, 1.27f + b, 0f, -1f, 0f, -0.8f, 0f, 0.6f); a.bend += 0.05f }
            G.EASY -> { val b = 0.05f * sin(w * 6f); put(l, 0.38f, 0.17f, 1.10f + b, 0f, 0f, 1f, 0f, -1f, 0f); put(q, 0.38f, -0.17f, 1.10f + b, 0f, 0f, 1f, 0f, 1f, 0f) }
            G.GIVE -> if (t < 2.3f) { put(q, 0.02f, -0.24f, 0.98f, 0f, -1f, 0f, 0f, 0f, 1f); pitch += 0.35f; look *= 0.3f } else put(q, 0.52f, -0.10f, 1.28f, 0f, -1f, 0f, 0f, 0f, 1f)
            G.BLOW -> { put(q, 0.175f, 0.045f, eyes - 0.095f, 0.25f, -0.95f, -0.15f, -0.85f, -0.2f, 0.45f); a.lean += 0.05f + 0.03f * sin(t * 1.2f); pitch += 0.05f }
            G.UP -> { put(l, 0.16f, 0.33f, 1.78f, -1f, 0f, 0f, 0f, -1f, 0f); put(q, 0.16f, -0.33f, 1.78f, -1f, 0f, 0f, 0f, 1f, 0f) }
            G.WAVE -> put(q, 0.24f, -0.34f + 0.10f * sin(w * 9f), 1.62f, -1f, 0f, 0f, 0f, 1f, 0f)
            G.NOD -> pitch += 0.16f * sin(t * 9f); G.NO -> look += 0.30f * sin(t * 9f)
            G.LEAN -> { a.bend += 0.05f; a.side += 0.05f; if (sit) put(l, 0.30f, 0.13f, 0.96f, 0f, 0f, 1f, 0f, -1f, 0f) else put(l, 0.03f, 0.19f, 1.03f, 0.15f, 1f, 0f, 0.75f, 0f, 0.6f) }
        }
        // ---- on their way: a spring that is never in a hurry, the height a little ahead of the reach on the way up and behind it on the way down
        val dt = dt0.coerceIn(0f, 0.05f); dt0 = 0f; val pace = if (stress > 0.6f) 9f else 7.6f
        for (h in 0..1) { val p = this.at[h]; val g = want[h]; val vv = v[h]
            if (!begun) { g.copyInto(p); vv.fill(0f) } else for (n in 0..2) { val o = pace * (if (n == 2) (if (g[2] > p[2]) 1.12f else 0.9f) else if (h == 1) 1f else 0.94f); val d = p[n] - g[n] - (if (n == 1) a.side * g[2] * 0.95f else if (n == 0) a.lean * g[2] * 0.95f else 0f); val c = (vv[n] + o * d) * dt; val x = exp(-o * dt); vv[n] = (vv[n] - o * c) * x; p[n] += (d + c) * x - d }
            val q2 = if (begun) 1f - exp(-dt * pace * 0.75f) else 1f; for (b in intArrayOf(3, 6)) { for (n in 0..2) p[b + n] += (g[b + n] - p[b + n]) * q2; val m = sqrt(p[b] * p[b] + p[b + 1] * p[b + 1] + p[b + 2] * p[b + 2]); if (m > 0.05f) for (n in 0..2) p[b + n] /= m else g.copyInto(p, b, b, b + 3) }
            val o = set[h]; o.p[0] = a.x + co * p[0] - si * p[1]; o.p[1] = a.y + si * p[0] + co * p[1]; o.p[2] = a.z + p[2] + drop
            o.back[0] = co * p[3] - si * p[4]; o.back[1] = si * p[3] + co * p[4]; o.back[2] = p[5]; o.axis[0] = co * p[6] - si * p[7]; o.axis[1] = si * p[6] + co * p[7]; o.axis[2] = p[8] }
        begun = true; a.left = l; a.right = q
        // settled by the thighs: let go, the arms hang as arms do
        if ((now == G.REST || now == G.LOOK_ROUND || now == G.GLANCE || now == G.NOD || now == G.NO) && !sit && (0..1).all { hypot(this.at[it][0] - want[it][0], this.at[it][2] - want[it][2]) < 0.06f && hypot(v[it][0], v[it][2]) < 0.25f }) { a.left = null; a.right = null }
        // the chest leads: towards the busier hand while it moves
        val busy = (hypot(v[0][0], v[0][2]) - hypot(v[1][0], v[1][2])).coerceIn(-1.5f, 1.5f); lead += (-0.11f * busy - lead) * min(1f, dt * 6f); a.twist += lead; a.lean += 0.015f * (v[0][0] + v[1][0]).coerceIn(-1.5f, 1.5f)
        // ---- the recording under it all, or on its own
        // the papers: through the pockets as people do, then the hand out with them
        val k = recorded()?.takeIf { now != G.GIVE || clipT < it.seconds - 0.3f }; val base = (if (now == G.PINECONE || now == G.NO && Mocap.clip("no") == null) Mocap.clip("angry") else null) ?: Mocap.clip(if (sit) "sit" else still) ?: if (sit) null else Mocap.clip("idle") ?: Mocap.clip("bored")
        if (k != null && !sit) { a.left = null; a.right = null; a.clip = k; a.clipT = clipT; share(1f, 1f, when (now) { G.LOOK_ROUND, G.GLANCE, G.NOD, G.NO, G.BROW, G.NECK -> 1f; else -> 0.45f }, dt) }
        else if (base != null) { a.clip = base; a.clipT = standT; share(if (sit) 0f else 1f, if (sit) 0.6f else if (a.left == null) 1f else 0.7f, 0.35f, dt) }
        else { a.clip = null; share(0f, 0f, 0f, dt) }
        a.clipLegs = legs; a.clipBack = back; a.clipHead = head; a.stand = if (sit) null else Mocap.clip(still) ?: Mocap.clip("idle"); a.standT = standT
        a.lookYaw = look.coerceIn(-1.25f, 1.25f); a.lookPitch = pitch.coerceIn(-0.3f, 0.6f)
    }
}
