// The fishmonger's stall at the Pescheria di Rialto and what happens there (core/FishMarket says where everybody is): the
// bench with the scale and the crates, the ice display, the awning, the lamp, the board with the hours, the fishmonger,
// you with your crate, the fish on the scale, the money. Part of render/FishingScene, whose fish and gear it uses.
package com.blazebaal.venice.render

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import com.blazebaal.venice.core.*
import com.blazebaal.venice.jobs.FishingRun
import com.blazebaal.venice.ui.Settings
import java.util.Locale
import kotlin.math.*

class MarketScene(private val ctx: Context, private val s: FishingScene) {
    private val props = PropSet(ctx, "jobs/stall", "stall.webp", arrayOf("display", "awning", "lamp", "board", "tarp", "notes"))
    private val v get() = FishingRun.visit
    private var monger: Actor? = null; private var me: Actor? = null; private var who = ""
    private val frame = FloatArray(16); private val loc = FloatArray(16); private val m = FloatArray(16); private val m2 = FloatArray(16); private val away = Act().apply { x = 90f }
    private val board = PaintedFace(512, 592); private val figures = PaintedFace(256, 96)
    var near = false; private set
    private val open get() = FishingRun.open
    /** you are on your feet ashore */
    val feet get() = v.ashore
    private var figure = ""; private var figureOf = -1f

    /** once a frame while the shift is on; ([x], [y]) the boat, [look] you in your clothes */
    fun update(dt: Float, x: Float, y: Float, look: String) {
        val d = hypot(Pescheria.wx(Pescheria.STEPS, 0f) - x, Pescheria.wy(Pescheria.STEPS, 0f) - y)
        if (d > (if (near) 330f else 270f)) { if (near) release(); return }
        near = true; props.load(!Settings.simple)
        val c = cos(Pescheria.rot); val n = sin(Pescheria.rot); frame.fill(0f); frame[0] = c; frame[1] = n; frame[4] = -n; frame[5] = c; frame[10] = 1f; frame[12] = Pescheria.x; frame[13] = Pescheria.y; frame[15] = 1f
        // (hurried: every small step of the frame posed in turn, the last one as ever)
        var h = dt
        v.pace.play(dt) { sec, back, last -> h = sec; v.pose(sec, back); if (!last) { monger?.between(frame, v.monger, sec); me?.between(frame, if (v.stepped) v.me else away, sec) } }
        if ((open || v.busy) && d < 110f) { val a = monger ?: Actor(ctx).also { monger = it; if (who.isEmpty()) who = someone() }; a.want(who); a.update(frame, v.monger, h) } else { monger?.release(); monger = null }
        // you: loaded while the boat glides in, out of sight until you step over the side (a jump that long is a cut, not a walk)
        if (v.busy && !(v.home || v.phase == MarketVisit.Phase.PUSH)) { val a = me ?: Actor(ctx).also { me = it }; a.want(look); a.update(frame, if (v.ashore) v.me else away, h) } else { me?.release(); me = null }
        if (v.ashore) { val l = v.loads; val i = v.fish; if (i in l.indices) s.fish(l[i].sp.id); for (k in 0 until min(3, v.inCrate)) s.fish(l[l.size - v.inCrate + k].sp.id); for (k in 1..min(3, v.done)) s.fish(l[v.done - k].sp.id) }
        else if (v.busy) for (k in 0 until min(3, v.loads.size)) s.fish(v.loads[k].sp.id)
    }
    /** the same face every day: white shirt and the blue trousers of the trade */
    private fun someone(): String { val r = java.util.Random(1907L); var l = Look.random(r); var n = 0; while (n++ < 80 && !Presets.byId(l.preset).canClothes) l = Look.random(r); return JobRules.Uniform(2, 1, 2, 3).on(l).encode() }
    fun release() { near = false; pole?.release(); pole = null; plank?.release(); plank = null; plate.release(); props.release(); monger?.release(); monger = null; me?.release(); me = null; board.release(); figures.release(); figure = ""; figureOf = -1f }
    fun lost() { near = false; pole = null; plank = null; plate.lost(); props.lost(); monger?.dropContext(); monger = null; me?.dropContext(); me = null; board.lost(); figures.lost(); figure = ""; figureOf = -1f }

    private fun at(x: Float, y: Float, z: Float, a: Float, o: FloatArray = m): FloatArray { loc.fill(0f); val c = cos(a); val n = sin(a); loc[0] = c; loc[1] = n; loc[4] = -n; loc[5] = c; loc[10] = 1f; loc[12] = x; loc[13] = y; loc[14] = z; loc[15] = 1f; return Mat4.mul(frame, loc, o) }
    private var cx = 0f; private var cy = 0f; private var far = 0f
    private var pole: Mesh? = null; private var plank: Mesh? = null; private val plate = PaintedFace(768, 288)
    private fun berth(p: Program) {
        val a = pole ?: Mesh(GearMesh.pole(2.6f)).also { pole = it }; val b = plank ?: Mesh(GearMesh.boardFrame()).also { plank = it }
        p.mat4("uModel", at(Pescheria.POLE_A, Pescheria.POLE_Y, 0f, 0f)); a.draw(); p.mat4("uModel", at(Pescheria.POLE_B, Pescheria.POLE_Y, 0f, 0.7f)); a.draw(); p.mat4("uModel", at(Pescheria.SIGN_X, Pescheria.SIGN_Y, Pescheria.DECK, 0f)); b.draw()
    }
    /** what is solid, with the world's shader; [gear]: binds the gear's picture */
    fun draw(p: Program, camX: Float, camY: Float, gear: () -> Unit) {
        if (!near) return
        far = hypot(Pescheria.wx(Pescheria.STEPS, 2f) - camX, Pescheria.wy(Pescheria.STEPS, 2f) - camY); if (far > 240f) return
        val lod = if (far < 9f) 0 else if (far < 32f) 1 else 2; val q = Pescheria.QUAY
        val shut = !open && !v.busy
        // the gear's: the bench, the scale, the crates
        s.piece(p, at(Pescheria.BENCH_X, Pescheria.BENCH_Y, q, 0f), FishingScene.TABLE, lod)
        if (!shut) {
            s.piece(p, at(Pescheria.SCALE_X, Pescheria.BENCH_Y, Pescheria.TOP, 0f), FishingScene.SCALE, lod); s.piece(p, at(Pescheria.SOLD_X, Pescheria.BENCH_Y, Pescheria.TOP, 1.5708f), FishingScene.CRATE, lod)
            if (v.ashore) s.piece(p, at(v.crate[0], v.crate[1], v.crate[2], v.crate[3]), FishingScene.CRATE, lod)
        }
        if (props.bind(p)) {
            if (shut) props.draw(p, at(Pescheria.BENCH_X, Pescheria.BENCH_Y, q, 0f), 4, lod) else props.draw(p, at(Pescheria.ICE_X, Pescheria.BENCH_Y - 0.05f, q, 0f), 0, lod)
            props.draw(p, at(8.5f, 1.62f, q, 0f), 1, lod); props.draw(p, at(Pescheria.BENCH_X - 0.1f, Pescheria.BENCH_Y - 0.12f, Pescheria.LAMP_Z, 0f), 2, lod); props.draw(p, at(Pescheria.BOARD_X, Pescheria.BOARD_Y, q, 0.12f), 3, lod)
            if (v.money) props.draw(p, at(v.moneyP[0], v.moneyP[1], v.moneyP[2], v.moneyYaw), 5, 0)
        }
        gear(); berth(p)
    }
    /** the crate while it is still aboard: on the ice box, then in your hands ([boat] the boat's frame) */
    fun aboard(p: Program, boat: FloatArray, stage: FishStage) {
        if (!(v.phase == MarketVisit.Phase.MOOR || v.aboard)) return
        s.piece(p, Mat4.mul(boat, inCrate(stage), m2), FishingScene.CRATE, 0)
    }
    private fun inCrate(st: FishStage): FloatArray { val k = st.crate; loc.fill(0f); val c = cos(k[3]); val n = sin(k[3]); loc[0] = c; loc[1] = n; loc[4] = -n; loc[5] = c; loc[10] = 1f; loc[12] = k[0]; loc[13] = k[1]; loc[14] = k[2]; loc[15] = 1f; return loc }

    fun people(vp: FloatArray, sun: FloatArray, sunCol: FloatArray, sky: FloatArray, eye: FloatArray) {
        if (!near || far > 130f) return
        if (v.ashore) me?.let { if (it.ready) it.draw(vp, false, sun, sunCol, sky, eye, 1f) }
        monger?.let { if (it.ready) it.draw(vp, false, sun, sunCol, sky, eye, 1f) }
    }
    /** the catch: in the crate, on the pan, among the sold ones (the fish's program in use) */
    fun fishes(q: Program, boat: FloatArray, st: FishStage) {
        if (!near) return; val l = v.loads
        if (v.phase == MarketVisit.Phase.MOOR || v.aboard) { Mat4.mul(boat, inCrate(st), m2); for (k in 0 until min(3, l.size)) lie(q, m2, k, l[k]); return }
        if (!v.ashore) return
        at(v.crate[0], v.crate[1], v.crate[2], v.crate[3], m2); for (k in 0 until min(3, v.inCrate)) lie(q, m2, k, l[l.size - v.inCrate + k])
        val sold = if (v.fish >= 0) v.fish else if (v.phase == MarketVisit.Phase.UNLOAD) 0 else v.done
        at(Pescheria.SOLD_X, Pescheria.BENCH_Y, Pescheria.TOP, 1.5708f, m2); for (k in 1..min(3, sold)) lie(q, m2, (sold - k) % 3, l[sold - k])
        val i = v.fish; if (i in l.indices) { val f = v.fishP; s.lay(q, l[i].sp, frame, f[0], f[1], f[2], v.fishYaw, min(0.62f, l[i].cm / 100f)) }
    }
    private fun lie(q: Program, crate: FloatArray, k: Int, l: MarketVisit.Load) = s.lay(q, l.sp, crate, 0.01f * (k - 1), 0.075f * (k - 1), 0.085f + 0.006f * k, 0.10f * (k - 1), min(0.43f, l.cm / 100f))

    /** the board and the scale's figures ([sky]: the light on them; the glass of the scale shines by itself) */
    fun faces(q: Program, quad: Mesh, sky: FloatArray, night: Float, glow: Float) {
        if (!near || far > 90f) return
        board.paint(open) { c -> chalk(c, open) }
        // the slate leans back nine degrees
        at(Pescheria.BOARD_X, Pescheria.BOARD_Y, Pescheria.QUAY, 0.12f, m2); face(m2, 0f, 0.74f * 0.1564f - 0.004f, 0.74f * 0.9877f, 0.1564f, 0.9877f, 0.365f, 0.425f)
        val lamp = if (open) night * 0.35f * glow else 0f; board.draw(q, m, quad, sky[0] * 0.9f + lamp, sky[1] * 0.9f + lamp * 0.85f, sky[2] * 0.9f + lamp * 0.6f)
        // the berth's board, to the canal and to the quay
        plate.paint("a") { c -> c.drawColor(Color.rgb(12, 46, 108)); ink.style = Paint.Style.STROKE; ink.strokeWidth = 10f; ink.color = Color.rgb(236, 238, 228); c.drawRect(14f, 14f, 754f, 274f, ink); ink.style = Paint.Style.FILL; ink.textAlign = Paint.Align.CENTER; ink.typeface = BOLD; ink.textSize = 92f; c.drawText("ORMEGGIO", 384f, 112f, ink); c.drawText("PESCATORI", 384f, 196f, ink); ink.textSize = 40f; ink.color = Color.rgb(250, 214, 120); c.drawText("riservato allo scarico del pescato", 384f, 248f, ink) }
        at(Pescheria.SIGN_X, Pescheria.SIGN_Y, Pescheria.DECK, 0f, m2); face(m2, 0f, -0.060f, 2.07f, 0f, 1f, 0.86f, 0.322f); plate.draw(q, m, quad, sky[0] * 0.9f, sky[1] * 0.9f, sky[2] * 0.9f)
        at(Pescheria.SIGN_X, Pescheria.SIGN_Y, Pescheria.DECK, 3.1415927f, m2); face(m2, 0f, -0.060f, 2.07f, 0f, 1f, 0.86f, 0.322f); plate.draw(q, m, quad, sky[0] * 0.9f, sky[1] * 0.9f, sky[2] * 0.9f)
        if (!open && !v.busy) return
        val now = v.shown; if (now != figureOf) { figureOf = now; figure = String.format(Locale.ITALY, "%.3f", now) }
        figures.paint(figure) { c -> c.drawColor(Color.rgb(14, 30, 20)); ink.textAlign = Paint.Align.RIGHT; ink.typeface = MONO; ink.textSize = 72f; ink.color = Color.rgb(140, 255, 150); c.drawText(figure, 196f, 73f, ink); ink.textSize = 34f; c.drawText("kg", 246f, 73f, ink) }
        at(Pescheria.SCALE_X, Pescheria.BENCH_Y, Pescheria.TOP, 0f, m2); face(m2, 0f, 0.1512f, 0.456f, 0f, 1f, 0.110f, 0.038f); figures.draw(q, m, quad, 0.9f * glow, 0.9f * glow, 0.9f * glow)
    }
    /** a face looking to -y in [f]'s frame, its top leaning to (0, [uy], [uz]) */
    private fun face(f: FloatArray, x: Float, y: Float, z: Float, uy: Float, uz: Float, w: Float, h: Float) { loc.fill(0f); loc[0] = w; loc[5] = uy * h; loc[6] = uz * h; loc[9] = -uz; loc[10] = uy; loc[12] = x; loc[13] = y; loc[14] = z; loc[15] = 1f; Mat4.mul(f, loc, m) }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun chalk(c: android.graphics.Canvas, open: Boolean) {
        val k = FishData.markets.firstOrNull() ?: return; val W = 512f; c.drawColor(Color.rgb(34, 42, 43)); ink.textAlign = Paint.Align.CENTER
        fun put(t: String, y: Float, size: Float, col: Int, f: android.graphics.Typeface) { ink.typeface = f; ink.textSize = size; ink.color = col; val w = ink.measureText(t); if (w > W - 40f) ink.textSize = size * (W - 40f) / w; c.drawText(t, W / 2, y, ink) }
        val white = Color.rgb(236, 238, 228); val warm = Color.rgb(250, 214, 120)
        put("Pescheria", 76f, 70f, white, HAND); put("DI RIALTO", 112f, 28f, white, BOLD); ink.strokeWidth = 3f; c.drawLine(60f, 132f, W - 60f, 132f, ink)
        put(if (open) "APERTO" else "CHIUSO", 196f, 64f, if (open) Color.rgb(150, 235, 160) else Color.rgb(255, 130, 110), BOLD)
        put("ogni giorno ${k.open}:00 – ${k.close}:00", 240f, 36f, warm, BOLD); c.drawLine(60f, 262f, W - 60f, 262f, ink)
        put("compro pesce di laguna", 304f, 34f, white, HAND)
        ink.textSize = 33f; ink.typeface = BOLD; var y = 350f
        for (sp in FishData.species.sortedByDescending { it.eurKg }.take(6)) { ink.color = white; ink.textAlign = Paint.Align.LEFT; ink.textSize = 33f; c.drawText(sp.it.substringBefore(" ("), 50f, y, ink); ink.textAlign = Paint.Align.RIGHT; ink.color = warm; c.drawText("${(sp.eurKg * FishData.pay * k.factor).roundToInt()} €/kg", W - 50f, y, ink); y += 42f }
    }
    /** the lamp over the bench: x, y, z in the world */
    fun lamp(o: FloatArray): Boolean { if (!near || !open && !v.busy) return false; val x = Pescheria.BENCH_X - 0.1f; val y = Pescheria.BENCH_Y - 0.12f; o[0] = Pescheria.wx(x, y); o[1] = Pescheria.wy(x, y); o[2] = Pescheria.LAMP_Z; return true }
    /** the market's camera in the world */
    fun world(p: FloatArray, o: FloatArray) { o[0] = Pescheria.wx(p[0], p[1]); o[1] = Pescheria.wy(p[0], p[1]); o[2] = p[2] }

    companion object {
        private val BOLD = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD); private val MONO = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
        private val HAND = android.graphics.Typeface.create("cursive", android.graphics.Typeface.BOLD)
    }
}
