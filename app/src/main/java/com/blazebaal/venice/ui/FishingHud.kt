// The fisherman's controls: "Prepara la canna" at the wheel; then, with the driving controls gone, the power arc (hold, drag
// to aim, let go), the bite's cue, the fight for two thumbs (REEL and the rod) with its gauge, the first fish's lesson, and
// the catch card with the fish to turn. Boxes: core/FishBoxes. What the player does goes to jobs/FishingRun.
package com.blazebaal.venice.ui

import android.content.Context
import android.graphics.*
import android.os.VibrationEffect
import android.os.Vibrator
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.Fishing.Phase
import com.blazebaal.venice.jobs.FishingRun
import com.blazebaal.venice.jobs.JobBook
import java.util.Locale
import kotlin.math.*

class FishingHud(private val ink: Ink, private val ctx: Context, private val tick: () -> Unit) {
    private val blue = Color.rgb(90, 220, 235); private val gold = Color.rgb(255, 206, 70); private val green = Color.rgb(96, 226, 140); private val red = Color.rgb(255, 78, 62)
    private var box: FishBoxes? = null; private var s = 1f; private var top = 0f
    private val f get() = JobBook.fishing
    /** the card is up: the money's row makes room for it */
    val cardUp get() = GameState.fishPhase >= 0 && (f.phase == Phase.CARD || FishingRun.visit.phase.let { it == com.blazebaal.venice.core.MarketVisit.Phase.WEIGH || it == com.blazebaal.venice.core.MarketVisit.Phase.PAID })
    private fun rf(a: FloatArray) = RectF(a[0], a[1], a[2], a[3])
    private fun num(v: Float, d: Int) = String.format(Locale.ITALY, "%.${d}f", v)

    // ---------------------------------------------------------------- what the hand feels
    private val vib by lazy { @Suppress("DEPRECATION") (ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator) }
    private var felt = -1; private var sweetWas = false; private var pulseAt = 0L
    private fun buzz(ms: Long, amp: Int) { if (Settings.vibration) try { vib?.vibrate(VibrationEffect.createOneShot(ms, amp)) } catch (e: Exception) {} }
    private fun buzz(t: LongArray, a: IntArray) { if (Settings.vibration) try { vib?.vibrate(VibrationEffect.createWaveform(t, a, -1)) } catch (e: Exception) {} }
    private fun feel(ph: Phase, now: Long) {
        val n = FishingRun.cueN
        if (felt < 0 || n < felt) felt = n
        if (n != felt) {
            felt = n
            when (FishingRun.cueLast) {
                Fishing.What.NIBBLE -> buzz(18, 70)
                Fishing.What.BITE -> buzz(longArrayOf(0, 160, 60, 240), intArrayOf(0, 255, 0, 255))
                Fishing.What.STRIKE -> buzz(70, 230)
                Fishing.What.PERFECT -> buzz(longArrayOf(0, 30, 50, 60), intArrayOf(0, 140, 0, 220))
                Fishing.What.SNAP -> buzz(140, 255); Fishing.What.UNHOOK -> buzz(60, 120)
                Fishing.What.SPLASH, Fishing.What.NET -> buzz(35, 130)
                Fishing.What.WHIP, Fishing.What.GRIP, Fishing.What.BAIL, Fishing.What.ICE -> buzz(14, 90)
                else -> {}
            }
        }
        val sweet = ph == Phase.CHARGE && f.power in FishData.sweet0..FishData.sweet1
        if (sweet && !sweetWas) buzz(25, 200)
        sweetWas = sweet
        if (ph == Phase.FIGHT && f.fight.gauge > 0.85f && now - pulseAt > 240) { pulseAt = now; buzz(45, 180) }
    }

    // ---------------------------------------------------------------- drawing
    private fun fit(t: String, x: Float, y: Float, w: Float, size: Float, col: Int, face: Typeface = Theme.condensedBold, align: Paint.Align = Paint.Align.LEFT, sp: Float = 0f) {
        var z = size; while (z > size * 0.7f && ink.width(t, z, face, sp) > w) z -= 0.25f
        val k = min(1f, w / max(1f, ink.width(t, z, face, sp))); if (k < 1f) ink.text.textScaleX = k
        ink.label(t, x, y, z, col, align, face, sp); ink.text.textScaleX = 1f
    }
    private fun shaded(t: String, x: Float, y: Float, w: Float, size: Float, col: Int) { ink.text.setShadowLayer(4 * s, 0f, 1.5f * s, Color.argb(220, 0, 0, 0)); fit(t, x, y, w, size, col, Theme.black, Paint.Align.CENTER, 0.03f); ink.text.clearShadowLayer() }
    private fun para(t: String, x: Float, y0: Float, w: Float, size: Float, col: Int) {
        var y = y0; var line = ""
        for (q in t.split(" ")) { val n = if (line.isEmpty()) q else "$line $q"; if (ink.width(n, size, Theme.condensed) > w && line.isNotEmpty()) { ink.label(line, x, y, size, col, face = Theme.condensed); y += size * 1.22f * s; line = q } else line = n }
        ink.label(line, x, y, size, col, face = Theme.condensed)
    }
    private fun button(r: RectF, t: String, col: Int, on: Boolean = true, pulse: Float = 0f, size: Float = 14f) {
        val c = ink.c; val rr = min(r.height() / 2, 20 * s); val sv = c.save(); c.scale(1f + 0.03f * pulse, 1f + 0.03f * pulse, r.centerX(), r.centerY())
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(90, 0, 0, 0); c.drawRoundRect(r.left, r.top + 3 * s, r.right, r.bottom + 3 * s, rr, rr, ink.fill)
        if (on) {
            ink.fill.alpha = 255; ink.fill.shader = LinearGradient(0f, r.top, 0f, r.bottom, mix(col, Color.WHITE, 0.28f), mix(col, Color.BLACK, 0.14f), Shader.TileMode.CLAMP); c.drawRoundRect(r, rr, rr, ink.fill); ink.fill.shader = null
        } else ink.glass(r, rr)
        fit(t, r.centerX(), r.centerY() + size * 0.36f * s, r.width() - 16 * s, size, if (on) Color.rgb(6, 22, 32) else Theme.TEXT, Theme.black, Paint.Align.CENTER, 0.05f)
        c.restoreToCount(sv)
    }
    private fun mix(a: Int, b: Int, k0: Float): Int {
        val k = k0.coerceIn(0f, 1f); val i = 1f - k
        return Color.argb((Color.alpha(a) * i + Color.alpha(b) * k).toInt(), (Color.red(a) * i + Color.red(b) * k).toInt(), (Color.green(a) * i + Color.green(b) * k).toInt(), (Color.blue(a) * i + Color.blue(b) * k).toInt())
    }
    /** a triangle pointing [a] deg clockwise from up */
    private fun arrow(x: Float, y: Float, r: Float, a: Float, col: Int) {
        val c = ink.c; val sv = c.save(); c.rotate(a, x, y); ink.path.reset(); ink.path.moveTo(x, y - r); ink.path.lineTo(x + r * 0.9f, y + r * 0.6f); ink.path.lineTo(x - r * 0.9f, y + r * 0.6f); ink.path.close()
        ink.fill.style = Paint.Style.FILL; ink.fill.color = col; c.drawPath(ink.path, ink.fill); c.restoreToCount(sv)
    }

    private val market = MarketHud(ink) { r, t, c, on, p, z -> button(r, t, c, on, p, z) }
    private fun canQuit(p: Phase) = p == Phase.PREPARE || p == Phase.STANCE || p == Phase.WAIT || p == Phase.BITE || p == Phase.FIGHT || p == Phase.REBAIT

    fun draw(lay: HudSafe.Layout, bannerBottom: Float) {
        if (GameState.fishPhase < 0) { felt = -1; FishingRun.cardPic = null; if (pics.isNotEmpty()) pics.clear(); return }
        s = lay.s; top = bannerBottom; if (box?.lay !== lay) box = FishBoxes(lay)
        val b = box!!; val ph = f.phase; val now = System.currentTimeMillis(); val pk = 0.5f + 0.5f * sin((now % 100000L) / 210f)
        feel(ph, now)
        if (ph != Phase.CARD) { FishingRun.cardPic = null; spinA = -1; spinB = -1 }
        val g = f.gear
        if (g.busy) { hauling(b, pk); return }
        if (g.laying) { button(rf(b.prepare), "CHIUDI LA RETE · ${g.out.toInt()} m", gold, true, pk, 13f); return }
        if (!f.away && !FishingRun.visit.busy && GameState.fishMarket.isEmpty() && abs(GameState.speedKmh) < 20f) {
            val near = FishingRun.nearGear; val nl = g.left(SetGear.Kind.NET); val tl = g.left(SetGear.Kind.TRAP)
            if (near != null) button(rf(b.net), if (near == SetGear.Kind.NET) "SALPA LA RETE" else "SALPA LA NASSA", gold, true, pk, 11.5f) else if (nl > 0) button(rf(b.net), "CALA LA RETE", Color.GRAY, false, 0f, 11f)
            if (tl > 0) button(rf(b.trap), "CALA NASSA · $tl", Color.GRAY, false, 0f, 11f)
        }
        if (!f.away) {
            if (ph == Phase.READY) button(rf(b.prepare), "PREPARA LA CANNA", blue, true, pk, 15f)
            if (!FishingRun.visit.busy) { market.wheel(b, s, pk); return }
            market.visit(b, s, top, pk)
        }
        if (canQuit(ph)) button(rf(b.quit), "SMETTI DI PESCARE", Color.GRAY, false, 0f, 11f)
        val i = rf(b.ice); ink.glass(i, i.height() / 2); val full = f.holdKg >= f.holdCap - 0.05f
        ink.icon("fish", i.left + 16 * s, i.centerY(), blue, 0.7f); fit("${f.hold.size} in ghiaccio · ${num(f.holdKg, 1)}/${f.holdCap.toInt()} kg", i.left + 31 * s, i.centerY() + 4 * s, i.width() - 41 * s, 11f, if (full) red else Theme.TEXT)
        when (ph) {
            Phase.STANCE, Phase.CHARGE -> arc(b, ph == Phase.CHARGE, pk)
            Phase.WAIT -> button(rf(b.retrieve), "RITIRA LA LENZA", Color.GRAY, false, 0f, 12f)
            Phase.BITE -> pull(rf(b.pull), pk)
            Phase.FIGHT -> fight(b, pk)
            Phase.CARD -> card(b)
            else -> if (f.canHasten) shaded("Tocca per fare prima", b.arcX, lay.h - lay.margin - 12 * s, 240 * s, 12f, Theme.TEXT)
        }
        if (f.learning) lesson(rf(b.learn), ph)
    }

    /** the power, from weak on the left to strong on the right, with its golden stretch; the needle in it shows the aim */
    private fun arc(b: FishBoxes, on: Boolean, pk: Float) {
        val c = ink.c; val x = b.arcX; val y = b.arcY; val r = b.arcR; val q = RectF(x - r, y - r, x + r, y + r); val p = if (on) f.power else 0f
        val s0 = FishData.sweet0; val s1 = FishData.sweet1; val sweet = on && p in s0..s1; val st = ink.stroke
        st.strokeCap = Paint.Cap.ROUND; st.strokeWidth = 26 * s; st.color = Color.argb(if (on) 170 else 120, 6, 16, 28); c.drawArc(q, 180f, 180f, false, st)
        st.strokeCap = Paint.Cap.BUTT; st.strokeWidth = 18 * s; st.color = mix(gold, Color.WHITE, if (sweet) pk * 0.5f else 0f); st.alpha = if (sweet) 255 else 120; c.drawArc(q, 180f + 180f * s0, 180f * (s1 - s0), false, st)
        if (on) {
            st.strokeWidth = 18 * s; st.color = if (p > s1) Color.rgb(255, 140, 60) else if (sweet) gold else mix(Color.rgb(150, 214, 240), Color.rgb(80, 232, 190), p / s0)
            c.drawArc(q, 180f, 180f * p, false, st)
            if (sweet) { st.strokeWidth = 5 * s; st.color = gold; st.alpha = (90 + 130 * pk).toInt(); c.drawArc(RectF(q.left - 13 * s, q.top - 13 * s, q.right + 13 * s, q.bottom + 13 * s), 180f, 180f, false, st) }
            val a = PI.toFloat() * (1f + p); ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.WHITE; c.drawCircle(x + cos(a) * r, y + sin(a) * r, 11 * s, ink.fill)
        }
        // the aim: a needle that leans with the thumb
        val deg = -Math.toDegrees((if (on) FishingRun.aim else 0f).toDouble()).toFloat(); val sv = c.save(); c.rotate(deg, x, y)
        st.strokeWidth = 3 * s; st.color = Color.argb(200, 255, 255, 255); c.drawLine(x, y - 46 * s, x, y - r + 32 * s, st); arrow(x, y - r + 28 * s, 8 * s, 0f, Color.WHITE); c.restoreToCount(sv)
        shaded(if (!on) "TIENI PREMUTO" else if (sweet) "LASCIA!" else if (p > s1) "TROPPO!" else "CARICA…", x, y - 18 * s, r * 1.6f, if (on) 20f else 16f, if (sweet) gold else Theme.TEXT)
        shaded("trascina di lato per mirare", x, y + 4 * s, r * 1.7f, 10.5f, Theme.TEXT)
    }

    /** the net or a trap: pull after pull, then what is in it */
    private fun hauling(b: FishBoxes, pk: Float) {
        val g = f.gear; val c = ink.c
        if (g.step == SetGear.Step.HAUL) {
            val r = rf(b.pull); val ready = g.pull > 0.72f; button(RectF(r.centerX() - 82 * s, r.bottom - 74 * s, r.centerX() + 82 * s, r.bottom - 14 * s), "TIRA", if (ready) gold else mix(gold, Color.BLACK, 0.35f), true, if (ready) pk else 0f, 24f)
            val q = RectF(r.left, r.top + 26 * s, r.right, r.top + 36 * s); ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(190, 6, 14, 24); c.drawRoundRect(q, 5 * s, 5 * s, ink.fill); ink.fill.color = green; c.drawRoundRect(q.left, q.top, q.left + max(10 * s, q.width() * g.done), q.bottom, 5 * s, 5 * s, ink.fill)
            shaded(if (g.load > 0.6f) "PESA! Una mano dopo l'altra" else "Tira a tempo, una mano dopo l'altra", r.centerX(), r.top + 18 * s, r.width(), 13f, if (g.load > 0.6f) gold else Theme.TEXT)
            return
        }
        if (g.step != SetGear.Step.SORT) return
        val a = b.card(top); val r = rf(a); val bad = g.items.count { it.c.banned }; val junk = g.rubbish(); val net = g.working == SetGear.Kind.NET; ink.panel(r, 20 * s, Color.argb(150, 120, 230, 245))
        val x = r.left + 13 * s; val w = r.width() - 26 * s; fit(if (net) "NELLA RETE" else "NELLA NASSA", x, r.top + 24 * s, w, 18f, Theme.TEXT, Theme.black)
        var y = r.top + 44 * s; val kinds = g.items.filter { !it.c.sp.junk }.groupBy { it.c.sp }.entries.sortedByDescending { e -> e.value.sumOf { it.c.kg.toDouble() } }; val end = r.bottom - 84 * s
        if (kinds.isEmpty()) fit(if (junk > 0) "Niente pesce" else "Vuota. Lasciala giù di più, o prova altrove", x, y, w, 12f, Theme.TEXT_DIM)
        for ((sp, l) in kinds) { if (y > end) break; val n = l.count { it.c.banned }; fit("${l.size} × ${sp.it.substringBefore(" (")}", x, y, w * 0.46f, 13f, Theme.TEXT); fit(l.sumOf { it.c.kg.toDouble() }.toFloat().let { k -> if (k < 1f) "${(k * 1000).roundToInt()} g" else "${num(k, 1)} kg" }, x + w * 0.62f, y, w * 0.16f, 12f, Theme.TEXT_DIM, align = Paint.Align.RIGHT); if (n > 0) fit(if (sp.guarded) "protetta" else if (n == 1) "1 piccolo" else "$n piccoli", x + w, y, w * 0.34f, 11f, Color.rgb(255, 128, 112), align = Paint.Align.RIGHT); y += 17 * s }
        val note = listOfNotNull(if (bad > 0) "$bad da liberare per legge" else null, if (junk > 0) "$junk ${if (junk == 1) "rifiuto" else "rifiuti"} da portare a terra" else null, if (g.weed > 1.2f) "alghe da togliere" else null).joinToString("  ·  ")
        if (note.isNotEmpty()) fit(note, x, r.bottom - 58 * s, w, 11f, gold)
        if (bad > 0) button(rf(b.free(a)), "TIENI TUTTO", Color.GRAY, false, 0f, 12f); button(rf(b.keep(a)), if (bad > 0) "TIENI I BUONI" else if (kinds.isEmpty()) "FATTO" else "IN GHIACCIO", blue, true, 0f, 13f)
    }
    private fun pull(r: RectF, pk: Float) {
        val c = ink.c; val sv = c.save(); c.scale(1f + 0.05f * pk, 1f + 0.05f * pk, r.centerX(), r.centerY())
        ink.panel(r, 26 * s, Color.WHITE, mix(red, Color.WHITE, 0.15f * pk), Color.rgb(190, 26, 20))
        for (k in 0..2) arrow(r.centerX(), r.top + (40 - 13 * k) * s, 11 * s, 0f, Color.argb((255 * (0.35f + 0.65f * ((pk + k * 0.33f) % 1f))).toInt(), 255, 255, 255))
        ink.label("TIRA!", r.centerX(), r.top + 88 * s, 42f, Color.WHITE, Paint.Align.CENTER, Theme.black, 0.04f)
        ink.label("scorri in su", r.centerX(), r.top + 104 * s, 11f, Color.WHITE, Paint.Align.CENTER)
        c.restoreToCount(sv)
    }

    private fun fight(b: FishBoxes, pk: Float) {
        val c = ink.c; val g = f.fight; val k = g.gauge; val hint = g.hint(f.reeling, f.rod); val fill = ink.fill; fill.style = Paint.Style.FILL
        val give = hint == FishFight.Hint.GIVE || hint == FishFight.Hint.JUMP; val pullIn = hint == FishFight.Hint.REEL || hint == FishFight.Hint.FOLLOW || hint == FishFight.Hint.EASY
        // ---- the gauge
        val r = rf(b.gauge); val bar = RectF(r.left, r.top + 34 * s, r.right, r.top + 60 * s); val w = bar.width()
        shaded(hint.text.uppercase(), r.centerX(), r.top + 24 * s, w, 22f, if (give) mix(red, Color.WHITE, 0.4f * pk) else if (pullIn) green else gold)
        fill.color = Color.argb(190, 6, 14, 24); c.drawRoundRect(bar.left - 4 * s, bar.top - 4 * s, bar.right + 4 * s, bar.bottom + 4 * s, 15 * s, 15 * s, fill)
        val x1 = bar.left + w * FishBoxes.SLACK / FishBoxes.FULL; val x2 = bar.left + w * FishBoxes.DANGER / FishBoxes.FULL
        val sv = c.save(); ink.path.reset(); ink.path.addRoundRect(bar, 11 * s, 11 * s, Path.Direction.CW); c.clipPath(ink.path)
        fill.color = Color.rgb(74, 124, 176); c.drawRect(bar.left, bar.top, x1, bar.bottom, fill); fill.color = Color.rgb(40, 168, 96); c.drawRect(x1, bar.top, x2, bar.bottom, fill)
        fill.color = if (k > FishBoxes.DANGER) mix(red, Color.WHITE, 0.45f * pk) else Color.rgb(206, 48, 38); c.drawRect(x2, bar.top, bar.right, bar.bottom, fill); c.restoreToCount(sv)
        ink.label("LENTA", x1 + 6 * s, bar.centerY() + 4 * s, 9.5f, Color.argb(210, 255, 255, 255)); ink.label("BUONA", (x1 + x2) / 2, bar.centerY() + 4 * s, 9.5f, Color.argb(210, 255, 255, 255), Paint.Align.CENTER); ink.label("SI SPEZZA", (x2 + bar.right) / 2, bar.centerY() + 4 * s, 9f, Color.argb(230, 255, 255, 255), Paint.Align.CENTER)
        val nx = bar.left + w * (k / FishBoxes.FULL).coerceIn(0.01f, 0.99f)
        fill.color = Color.argb(150, 0, 0, 0); c.drawRoundRect(nx - 5 * s, bar.top - 7 * s, nx + 5 * s, bar.bottom + 7 * s, 5 * s, 5 * s, fill); fill.color = Color.WHITE; c.drawRoundRect(nx - 3 * s, bar.top - 6 * s, nx + 3 * s, bar.bottom + 6 * s, 3 * s, 3 * s, fill)
        // ---- how far, and what is left in the fish
        val y = r.top + 86 * s; ink.text.setShadowLayer(3 * s, 0f, s, Color.BLACK); ink.label("${num(max(0f, g.dist), if (g.dist < 10f) 1 else 0)} m", r.left + 2 * s, y, 18f, Theme.TEXT, face = Theme.black)
        ink.label("FORZA", r.left + w * 0.48f, y - 2 * s, 10f, Theme.TEXT, Paint.Align.RIGHT); ink.text.clearShadowLayer()
        val e = RectF(r.left + w * 0.50f, y - 11 * s, r.right, y - 1 * s); fill.color = Color.argb(180, 6, 14, 24); c.drawRoundRect(e, 5 * s, 5 * s, fill)
        fill.color = if (g.stamina < 0.25f) green else gold; e.right = e.left + max(8 * s, e.width() * g.stamina); c.drawRoundRect(e, 5 * s, 5 * s, fill)
        // ---- the reel under one thumb
        val o = rf(b.reel); val cx = o.centerX(); val cy = o.centerY(); val rr = o.width() / 2 - 5 * s; val on = f.reeling; val col = if (give) red else green
        fill.color = Color.argb(110, 0, 0, 0); c.drawCircle(cx, cy + 3 * s, rr, fill)
        fill.shader = RadialGradient(cx, cy - rr * 0.3f, rr * 1.3f, mix(col, Color.WHITE, if (on) 0.5f else 0.12f), mix(col, Color.BLACK, if (on) 0.2f else 0.5f), Shader.TileMode.CLAMP); fill.alpha = 255; c.drawCircle(cx, cy, if (on) rr * 0.95f else rr, fill); fill.shader = null
        ink.stroke.color = if (pullIn && !on) mix(green, Color.WHITE, pk) else Color.argb(150, 255, 255, 255); ink.stroke.strokeWidth = 4 * s; c.drawCircle(cx, cy, rr, ink.stroke)
        val a0 = Math.toDegrees((g.wound * 2.2f % (2f * PI.toFloat())).toDouble()).toFloat(); ink.stroke.color = Color.argb(200, 255, 255, 255); ink.stroke.strokeWidth = 5 * s
        for (n in 0..2) c.drawArc(RectF(cx - rr * 0.78f, cy - rr * 0.78f, cx + rr * 0.78f, cy + rr * 0.78f), a0 + 120f * n, 62f, false, ink.stroke)
        ink.label(if (give && on) "MOLLA!" else "MULINELLO", cx, cy + 5 * s, if (give && on) 16f else 13f, Color.WHITE, Paint.Align.CENTER, Theme.black)
        ink.label(if (on) "recuperi" else "tieni premuto", cx, cy + 19 * s, 9.5f, Color.WHITE, Paint.Align.CENTER)
        // ---- the rod under the other
        val t = rf(b.rod); ink.glass(t, 24 * s, Color.argb(150, 13, 31, 56)); val half = t.width() / 2 - 32 * s; val my = t.centerY() + 6 * s
        val wantL = hint == FishFight.Hint.ROD_LEFT; val wantR = hint == FishFight.Hint.ROD_RIGHT; val hot = mix(gold, Color.WHITE, pk); val dim = Color.argb(130, 255, 255, 255)
        fill.style = Paint.Style.FILL; fill.color = Color.argb(70, 255, 255, 255); c.drawRoundRect(t.left + 26 * s, my - 3 * s, t.right - 26 * s, my + 3 * s, 3 * s, 3 * s, fill)
        arrow(t.left + 17 * s, my, (if (wantL) 11 + 2 * pk else 9f) * s, -90f, if (wantL) hot else dim); arrow(t.right - 17 * s, my, (if (wantR) 11 + 2 * pk else 9f) * s, 90f, if (wantR) hot else dim)
        ink.label("CANNA · trascina", t.centerX(), t.top + 18 * s, 10f, if (wantL || wantR) hot else Theme.TEXT_DIM, Paint.Align.CENTER, spacing = 0.06f)
        val kx = t.centerX() - half * f.rod; fill.color = Color.argb(110, 0, 0, 0); c.drawCircle(kx, my + 2 * s, 21 * s, fill); fill.color = if (rodId >= 0) Color.WHITE else blue; c.drawCircle(kx, my, 20 * s, fill)
        ink.stroke.color = Color.rgb(10, 40, 56); ink.stroke.strokeWidth = 4 * s; c.drawLine(kx + 6 * s * f.rod, my + 10 * s, kx - 8 * s * f.rod, my - 11 * s, ink.stroke)
    }

    private fun lesson(r: RectF, ph: Phase) {
        val (n, t) = when (ph) {
            Phase.STANCE, Phase.CHARGE -> "1 · IL LANCIO" to "Tieni premuto: l'arco si riempie. Trascina di lato per mirare e lascia nel tratto d'oro."
            Phase.WAIT, Phase.BITE -> "2 · L'ABBOCCATA" to "Guarda il galleggiante. Se trema, aspetta. Quando affonda, scorri in su."
            Phase.FIGHT -> "3 · IL COMBATTIMENTO" to if (f.fight.gauge > FishBoxes.DANGER) "Lancetta sul rosso: molla il mulinello, o la lenza si spezza." else if (abs(f.fight.ang) > 0.25f && (f.fight.move == FishFight.Move.LEFT || f.fight.move == FishFight.Move.RIGHT)) "Scappa di lato: con l'altro pollice porta la canna dalla parte opposta." else "Tieni premuto il mulinello e resta nel verde. Con l'altro pollice sposti la canna."
            else -> return
        }
        ink.panel(r, 14 * s, gold); ink.label(n, r.left + 12 * s, r.top + 17 * s, 11f, gold, face = Theme.black, spacing = 0.05f); para(t, r.left + 12 * s, r.top + 32 * s, r.width() - 22 * s, 11f, Theme.TEXT)
    }

    // ---------------------------------------------------------------- the catch card
    private val pics = HashMap<String, Bitmap?>()
    private fun pic(id: String) = pics.getOrPut(id) { try { ctx.assets.open("jobs/fish/${id}_card.webp").use { BitmapFactory.decodeStream(it) } } catch (e: Exception) { null } }
    private val hole = Path()
    private fun card(b: FishBoxes) {
        val k = f.current ?: return; val c = ink.c; val a = b.card(top); val r = rf(a); val p = rf(b.pic(a)); val rec = FishingRun.cardRecord; val lay = b.lay
        if (spinFor !== k) { spinFor = k; FishingRun.cardYaw = 0.35f; FishingRun.cardPitch = 0.12f; FishingRun.cardZoom = 1f; turned = false }
        FishingRun.cardPic = floatArrayOf(p.left / lay.w, p.top / lay.h, p.right / lay.w, p.bottom / lay.h)
        // the panel with a window in it: the renderer draws the real fish behind
        hole.reset(); hole.fillType = Path.FillType.EVEN_ODD; hole.addRect(0f, 0f, lay.w, lay.h, Path.Direction.CW); hole.addRoundRect(p, 14 * s, 14 * s, Path.Direction.CW)
        val sv = c.save(); if (FishingRun.cardDrawn) c.clipPath(hole)
        ink.panel(r, 20 * s, if (rec) gold else Color.argb(150, 120, 230, 245)); c.restoreToCount(sv)
        if (!FishingRun.cardDrawn) pic(k.sp.id)?.let { m -> val q = min(p.width() / m.width, p.height() / m.height); c.drawBitmap(m, null, RectF(p.centerX() - m.width * q / 2, p.centerY() - m.height * q / 2, p.centerX() + m.width * q / 2, p.centerY() + m.height * q / 2), ink.bmp) }
        else if (!turned) fit("trascina per girarlo · due dita per ingrandire", p.centerX(), p.bottom - 6 * s, p.width() - 12 * s, 9f, Color.argb(190, 255, 255, 255), Theme.condensed, Paint.Align.CENTER)
        ink.stroke.color = Color.argb(90, 150, 230, 250); ink.stroke.strokeWidth = 1.2f * s; c.drawRoundRect(p, 14 * s, 14 * s, ink.stroke)
        val bad = k.banned; val junk = k.sp.junk
        val tag = if (bad) (if (k.sp.guarded) "SPECIE PROTETTA" else "SOTTO MISURA") else if (k.trophy) "TROFEO!" else if (rec) "RECORD!" else if (FishingRun.cardFirst) "PRIMA VOLTA" else ""
        if (tag.isNotEmpty()) { val w = ink.width(tag, 10.5f, Theme.black) + 18 * s; val t = RectF(p.right - w - 6 * s, p.top + 6 * s, p.right - 6 * s, p.top + 25 * s); ink.fill.style = Paint.Style.FILL; ink.fill.color = if (bad) Color.rgb(214, 62, 52) else if (rec || k.trophy) gold else blue; c.drawRoundRect(t, 9 * s, 9 * s, ink.fill); ink.label(tag, t.centerX(), t.centerY() + 4 * s, 10.5f, Theme.INK, Paint.Align.CENTER, Theme.black) }
        val x = r.left + 13 * s; val w = r.width() - 26 * s; val y = r.bottom - FishBoxes.WORDS * s
        fit(k.sp.it, x, y + 21 * s, w, 20f, Theme.TEXT, Theme.black)
        fit(if (junk) "Non è un pesce" else "«${k.sp.ven}» in veneziano  ·  ${k.sp.sci}", x, y + 35 * s, w, 11f, blue, Theme.condensed)
        fit("${num(k.cm, 1)} cm   ·   ${if (k.kg < 1f) "${(k.kg * 1000).roundToInt()} g" else "${num(k.kg, 2)} kg"}", x, y + 55 * s, w, 16f, Theme.TEXT, Theme.black)
        if (junk) fit(k.sp.line, x, y + 71 * s, w, 11.5f, gold) else if (bad) fit(if (k.sp.guarded) "Va sempre ributtata: tenerla costa una multa" else "Minimo ${num(k.sp.legal, 0)} cm: tenerlo costa una multa", x, y + 71 * s, w, 11.5f, Color.rgb(255, 128, 112))
        else fit("${FishData.RARITY[k.sp.rarity]}  ·  qualità ${"★".repeat(k.quality)}${"☆".repeat(5 - k.quality)}", x, y + 71 * s, w, 11.5f, gold)
        fit("${k.place}  ·  ${java.text.SimpleDateFormat("d MMM yyyy, HH:mm", Locale.ITALY).format(java.util.Date(k.at))}", x, y + 86 * s, w, 10.5f, Theme.TEXT_DIM, Theme.condensed)
        val fits = f.fits; button(rf(b.free(a)), if (junk) "BUTTA" else if (bad) "LIBERALO" else "RILASCIA", if (bad) blue else Color.GRAY, bad, 0f, 13f); button(rf(b.keep(a)), if (!fits) "PIENA" else if (junk) "PORTA A TERRA" else "TIENI", if (fits && !bad) blue else Color.GRAY, fits && !bad, 0f, if (junk) 11.5f else 13f)
    }

    // ---------------------------------------------------------------- the fingers, each with its own work
    private var castId = -1; private var castX = 0f; private var reelId = -1; private var rodId = -1; private var rodX = 0f; private var swipeId = -1; private var swipeY = 0f
    private var spinA = -1; private var spinB = -1; private var ax = 0f; private var ay = 0f; private var bx = 0f; private var by = 0f; private var spinFor: Any? = null; private var turned = false

    /** a finger down: true if the fishing took it. Away from the wheel it takes all but the round buttons at the top right */
    fun down(id: Int, x: Float, y: Float): Boolean {
        if (GameState.fishPhase < 0) return false
        val b = box ?: return false; val ph = f.phase; val lay = b.lay
        fun on(a: FloatArray) = x >= a[0] && x <= a[2] && y >= a[1] && y <= a[3]
        val g = f.gear
        if (g.busy) {
            if (x > lay.w - lay.margin - 156 * s && y < lay.margin + 50 * s) return false
            if (g.step == SetGear.Step.HAUL) FishingRun.tug() else if (g.step == SetGear.Step.SORT) { val a = b.card(top); if (on(b.keep(a))) { tick(); FishingRun.sort(false) } else if (g.items.any { it.c.banned } && on(b.free(a))) { tick(); FishingRun.sort(true) } }
            return true
        }
        if (g.laying) { if (on(b.prepare)) { tick(); FishingRun.net(); return true }; return false }
        if (!f.away && !FishingRun.visit.busy && GameState.fishMarket.isEmpty() && abs(GameState.speedKmh) < 20f) {
            if (on(b.net) && (FishingRun.nearGear != null || g.left(SetGear.Kind.NET) > 0)) { tick(); if (FishingRun.nearGear != null) FishingRun.haul() else FishingRun.net(); return true }
            if (on(b.trap) && g.left(SetGear.Kind.TRAP) > 0) { tick(); FishingRun.trap(); return true }
        }
        if (!f.away) {
            if (ph == Phase.READY && on(b.prepare)) { tick(); FishingRun.prepare(); return true }
            if (!FishingRun.visit.busy) { val took = market.wheelDown(b, x, y); if (took) tick(); return took }
        }
        if (x > lay.w - lay.margin - 156 * s && y < lay.margin + 50 * s) return false
        if (FishingRun.visit.busy) { market.visitDown(b, top, x, y); return true }
        if (canQuit(ph) && on(b.quit)) { tick(); FishingRun.quit(); return true }
        when (ph) {
            Phase.STANCE -> if (castId < 0) { castId = id; castX = x; FishingRun.charge() }
            Phase.WAIT -> if (on(b.retrieve)) { tick(); FishingRun.retrieve() } else { swipeId = id; swipeY = y }
            Phase.BITE -> FishingRun.strike()
            Phase.FIGHT -> {
                val o = b.reel; val r = b.rod
                // the reel answers a little outside its edge: nobody looks at a thumb in a fight
                if (reelId < 0 && x > o[0] - 14 * s && y > o[1] - 14 * s) { reelId = id; FishingRun.reel(true) }
                else if (rodId < 0 && x < lay.w * 0.55f) { rodId = id; rodX = if (on(r)) (r[0] + r[2]) / 2 else x; steer(x) }
            }
            Phase.CARD -> {
                val a = b.card(top)
                if (on(b.keep(a))) { tick(); FishingRun.keep() } else if (on(b.free(a))) { tick(); FishingRun.letGo() }
                else if (on(b.pic(a))) { if (spinA < 0) { spinA = id; ax = x; ay = y } else if (spinB < 0) { spinB = id; bx = x; by = y } }
            }
            else -> FishingRun.tap()
        }
        return true
    }
    private fun apart(x: Float, y: Float) = sqrt(x * x + y * y)
    private fun steer(x: Float) { val r = box?.rod ?: return; FishingRun.rod(FishBoxes.rod(x - rodX, (r[2] - r[0]) / 2)) }
    fun move(id: Int, x: Float, y: Float) {
        val b = box ?: return
        if (id == castId) FishingRun.aim = FishBoxes.aim(x - castX, b.lay.w)
        if (id == rodId) steer(x)
        if (id == swipeId && swipeY - y > 34 * s) { swipeId = -1; FishingRun.strike() }
        if (id == spinA || id == spinB) {
            val d0 = apart(ax - bx, ay - by)
            if (spinA >= 0 && spinB < 0) { FishingRun.cardYaw += (x - ax) / (90 * s); FishingRun.cardPitch = (FishingRun.cardPitch + (y - ay) / (110 * s)).coerceIn(-1.2f, 1.2f); if (abs(x - ax) > 1f) turned = true }
            if (id == spinA) { ax = x; ay = y } else { bx = x; by = y }
            if (spinA >= 0 && spinB >= 0 && d0 > 8 * s) { turned = true; FishingRun.cardZoom = (FishingRun.cardZoom * apart(ax - bx, ay - by) / d0).coerceIn(0.8f, 3.5f) }
        }
    }
    /** a finger up ([id] -2: all of them) */
    fun up(id: Int) {
        val all = id == -2
        if (castId >= 0 && (all || id == castId)) { castId = -1; FishingRun.release() }
        if (reelId >= 0 && (all || id == reelId)) { reelId = -1; FishingRun.reel(false) }
        if (rodId >= 0 && (all || id == rodId)) { rodId = -1; FishingRun.rod(0f) }
        if (all || id == swipeId) swipeId = -1
        if (all) { spinA = -1; spinB = -1 } else if (id == spinB) spinB = -1 else if (id == spinA) { spinA = spinB; ax = bx; ay = by; spinB = -1 }
    }
}

/** the errand jobs' HUD (cargo, water ambulance): the chip with the job, where to, the clock or the patient's health,
 *  the load; the ORMEGGIA button (or what is missing for it) */
class ErrandHud(private val ink: Ink) {
    private var s = 1f; private var w = 0f; private var h = 0f; private var margin = 0f
    private fun moorRect() = RectF(w / 2f - 60 * s, h - margin - 54 * s, w / 2f + 60 * s, h - margin - 14 * s)

    fun draw(c: Canvas, width: Float, height: Float, scale: Float, marg: Float) {
        val ph = GameState.errandPhase; if (ph < 0) return
        val r = com.blazebaal.venice.jobs.ErrandRun.run ?: return
        s = scale; w = width; h = height; margin = marg
        val t = (System.nanoTime() / 1e6 % 1e7).toFloat()
        if (ph == 0 || ph == 3) {
            if (GameState.errandCan) {
                val b = moorRect(); val pk = 0.5f + 0.5f * sin(t / 220f)
                val sv = c.save(); c.scale(1f + 0.04f * pk, 1f + 0.04f * pk, b.centerX(), b.centerY())
                ink.fill.style = Paint.Style.FILL; ink.fill.alpha = 255
                ink.fill.shader = LinearGradient(0f, b.top, 0f, b.bottom, Color.rgb(255, 222, 100), Color.rgb(240, 168, 18), Shader.TileMode.CLAMP)
                c.drawRoundRect(b, 20 * s, 20 * s, ink.fill); ink.fill.shader = null
                ink.label("ORMEGGIA", b.centerX(), b.centerY() + 4 * s, 12f, Color.rgb(30, 22, 4), Paint.Align.CENTER, Theme.black, 0.1f)
                c.restoreToCount(sv)
            } else if (GameState.errandHint.isNotEmpty() && GameState.errandHint != "Avvicinati al punto") {
                ink.label(GameState.errandHint.uppercase(), w / 2f, h - margin - 30 * s, 12f, Theme.TEXT, Paint.Align.CENTER, spacing = 0.06f)
            }
        }
    }
    fun down(x: Float, y: Float): Boolean {
        val ph = GameState.errandPhase
        if ((ph == 0 || ph == 3) && GameState.errandCan && moorRect().contains(x, y)) { GameState.errandMoor = true; return true }
        return false
    }
}

/** the traghetto's HUD: the crossing, the passengers, the oar button with the stroke's rhythm, the moor button */
class TraghettoHud(private val ink: Ink) {
    private var s = 1f; private var w = 0f; private var h = 0f; private var margin = 0f
    private fun oarRect() = RectF(w / 2f + 70 * s, h - margin - 92 * s, w / 2f + 170 * s, h - margin - 14 * s)
    private fun moorRect() = RectF(w / 2f - 60 * s, h - margin - 54 * s, w / 2f + 60 * s, h - margin - 14 * s)

    fun draw(c: Canvas, width: Float, height: Float, scale: Float, marg: Float) {
        val ph = GameState.traghettoPhase; if (ph < 0) return
        val r = com.blazebaal.venice.jobs.TraghettoRun.run ?: return
        s = scale; w = width; h = height; margin = marg
        val t = (System.nanoTime() / 1e6 % 1e7).toFloat()
        // the oar: a round button that breathes with the beat; the rhythm ring fills with good strokes
        if (ph == 0 || ph == 3) {
            val b = oarRect(); val cx = b.centerX(); val cy = b.centerY(); val rr = b.width() / 2
            val beatK = (r.sinceStroke / r.beat).coerceIn(0f, 2f)
            val ready = kotlin.math.abs(beatK - 1f) < 0.25f
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(90, 0, 0, 0); c.drawCircle(cx, cy + 3 * s, rr, ink.fill)
            ink.fill.color = if (ready) Color.rgb(250, 214, 110) else Color.rgb(70, 60, 44); c.drawCircle(cx, cy, rr, ink.fill)
            ink.stroke.strokeWidth = 6 * s; ink.stroke.strokeCap = Paint.Cap.ROUND
            ink.stroke.color = Color.argb(120, 0, 0, 0); c.drawCircle(cx, cy, rr - 6 * s, ink.stroke)
            ink.stroke.color = Color.rgb(120, 230, 150); c.drawArc(RectF(cx - rr + 6 * s, cy - rr + 6 * s, cx + rr - 6 * s, cy + rr - 6 * s), -90f, 360f * r.rhythm, false, ink.stroke)
            ink.stroke.strokeCap = Paint.Cap.BUTT
            // the beat marker: a dot going round once a beat
            val a = (beatK.coerceAtMost(1f) * 360f - 90f) * kotlin.math.PI.toFloat() / 180f
            ink.fill.color = Color.WHITE; c.drawCircle(cx + kotlin.math.cos(a) * (rr - 6 * s), cy + kotlin.math.sin(a) * (rr - 6 * s), 4 * s, ink.fill)
            ink.label("REMA", cx, cy + 5 * s, 14f, if (ready) Color.rgb(40, 26, 4) else Theme.TEXT, Paint.Align.CENTER, Theme.black, 0.08f)
            ink.label("${String.format("%.1f", r.rowSpeed * 3.6f)} km/h", cx, b.top - 6 * s, 10f, Theme.TEXT_DIM, Paint.Align.CENTER)
        }
        if (ph == 0 || ph == 3) {
            if (GameState.errandCan) {
                val b = moorRect(); val pk = 0.5f + 0.5f * kotlin.math.sin(t / 220f)
                val sv = c.save(); c.scale(1f + 0.04f * pk, 1f + 0.04f * pk, b.centerX(), b.centerY())
                ink.fill.style = Paint.Style.FILL; ink.fill.alpha = 255
                ink.fill.shader = LinearGradient(0f, b.top, 0f, b.bottom, Color.rgb(255, 222, 100), Color.rgb(240, 168, 18), Shader.TileMode.CLAMP)
                c.drawRoundRect(b, 20 * s, 20 * s, ink.fill); ink.fill.shader = null
                ink.label("APPRODA", b.centerX(), b.centerY() + 4 * s, 12f, Color.rgb(30, 22, 4), Paint.Align.CENTER, Theme.black, 0.1f)
                c.restoreToCount(sv)
            } else if (GameState.errandHint.isNotEmpty() && GameState.errandHint != "Avvicinati all'approdo") {
                ink.label(GameState.errandHint.uppercase(), w / 2f, h - margin - 30 * s, 12f, Theme.TEXT, Paint.Align.CENTER, spacing = 0.06f)
            }
        }
    }
    fun down(x: Float, y: Float): Boolean {
        val ph = GameState.traghettoPhase; if (ph < 0) return false
        if ((ph == 0 || ph == 3) && kotlin.math.hypot(x - oarRect().centerX(), y - oarRect().centerY()) < oarRect().width() / 2) { GameState.oarStroke = true; return true }
        if ((ph == 0 || ph == 3) && GameState.errandCan && moorRect().contains(x, y)) { GameState.errandMoor = true; return true }
        return false
    }
}
