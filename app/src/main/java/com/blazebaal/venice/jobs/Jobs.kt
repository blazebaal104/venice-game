// The jobs: the player's money and what each job's boat has been fitted with. For now one job, the water taxi
// (core/TaxiShift has the rides); the other jobs will be added to JOBS and use the same wallet and the same kind of
// upgrade ladders. Pure logic + SharedPreferences, no drawing.
//
// The taxi has three ladders of real things to fit, each one dearer than the one before, bought in order within a
// ladder but in any order across them (all the engines first, or a bit of each):
//   MOTORE   the inboard diesel: top speed (85 -> 105 km/h). The engine hatch and its trim change colour with it.
//   COMFORT  what the passengers sit in and look at: the tip they leave (the full tip 22 % of the fare -> 40 %).
//   SCAFO    the hull: knocks hurt it less and the passengers notice them less (up to -50 %).
// Every item also adds 3 % to every fare (a better taxi is a dearer taxi). A whole taxi is about 60 000 EUR: some
// 1 500 good rides, with the cheap first steps in reach after a handful.
package com.blazebaal.venice.jobs

import android.content.Context
import kotlin.math.*

object Jobs {
    class Job(val id: String, val name: String, val blurb: String, val color: Int)
    /** the jobs on the page; the colour is the one of the vehicle (taxi yellow) */
    val JOBS = listOf(Job("taxi", "TAXI D'ACQUA", "Porta i passeggeri dove devono andare. Più guidi bene, più ti pagano.", android.graphics.Color.rgb(255, 199, 44)))

    /** one thing to fit: its name, a line on what it is, what it gives ([value]: km/h, tip points or % less damage),
     *  its price (0 = what the taxi comes with) and the picture of it (assets/upgrades/<image>.jpg) */
    class Item(val name: String, val maker: String, val desc: String, val value: Float, val price: Int, val image: String)
    class Track(val id: String, val name: String, val blurb: String, val items: List<Item>)

    val TAXI = listOf(
        Track("motore", "Motore", "Più cavalli, più velocità massima.", listOf(
            Item("Yanmar 4LHA", "Diesel entrobordo · 240 cv", "Il motore di serie: affidabile, robusto, non un fulmine.", 85f, 0, "engine_0"),
            Item("Volvo Penta D4", "Diesel entrobordo · 300 cv", "Più coppia ai bassi: esce dai rii più svelto e regge il taxi carico.", 89f, 900, "engine_1"),
            Item("FPT N67", "Diesel entrobordo · 370 cv", "Il cuore di mezza flotta di Venezia: tanta spinta, consumi giusti.", 93f, 2200, "engine_2"),
            Item("Yanmar 6LY", "Diesel common rail · 440 cv", "Sei cilindri silenziosi: il taxi plana prima e tiene la velocità.", 97f, 4500, "engine_3"),
            Item("Volvo Penta D6", "Diesel con compressore · 480 cv", "Il compressore fa la differenza: ripresa immediata in ogni canale.", 101f, 8000, "engine_4"),
            Item("MAN i6 Laguna", "Diesel da corsa · 550 cv", "Il motore dei taxi più veloci del Bacino. Prezzo da collezione.", 105f, 14000, "engine_5"))),
        Track("comfort", "Comfort", "Interni più belli, mance più alte.", listOf(
            Item("Interni di serie", "Similpelle e compensato", "Funziona, ma nessuno lascia la mancia per questo.", 22f, 0, "comfort_0"),
            Item("Pavimento in teak", "Doghe di teak vero, posate a mano", "Il legno vero sotto i piedi: il cliente se ne accorge appena sale.", 25f, 500, "comfort_1"),
            Item("Sedili in pelle", "Pelle bianca cucita a mano", "Morbidi, chiari, eleganti: chi si siede qui lascia di più.", 29f, 1200, "comfort_2"),
            Item("Luci di cortesia", "Faretti caldi nel cielo della cabina", "Di sera la cabina diventa un salotto: perfetta per le coppie.", 32f, 2000, "comfort_3"),
            Item("Vetri oscurati", "A specchio: si vede fuori, non dentro", "Privacy per i clienti importanti: da fuori nessuno vede chi c'è.", 36f, 3500, "comfort_4"),
            Item("Tendalino e ottoni", "Tenda di poppa e finiture in ottone", "Il tocco da motoscafo d'epoca: foto assicurate, mance da record.", 40f, 6000, "comfort_5"))),
        Track("scafo", "Scafo", "Urti meno dannosi, clienti più tranquilli.", listOf(
            Item("Scafo di serie", "Legno e vetroresina", "Fa il suo lavoro. Ogni urto si sente tutto.", 0f, 0, "hull_0"),
            Item("Parabordi in gomma", "Tre per lato, sempre fuori", "Assorbono i colpi contro rive e pali: meno danni, meno spavento.", 10f, 400, "hull_1"),
            Item("Carena rinforzata", "Strati di kevlar nella vetroresina", "Lo scafo non si apre più al primo palo preso male.", 20f, 1500, "hull_2"),
            Item("Mogano verniciato", "Dieci mani di vernice a pennello", "Più bello e più duro: la vernice protegge il legno dagli urti.", 30f, 3000, "hull_3"),
            Item("Opera viva in rame", "Fondo rivestito come una volta", "Scivola meglio e regge le secche: il taxi è più stabile.", 40f, 5500, "hull_4"),
            Item("Mogano a specchio", "Restauro completo da maestro d'ascia", "Il taxi più bello di Venezia, e il più robusto.", 50f, 9000, "hull_5"))),
    )
    /** for the old pages and the save format: the last item of a ladder */
    fun maxLevel(track: Int) = TAXI[track].items.size - 1

    private val level = IntArray(TAXI.size)
    @Volatile var cents = 0L; private set
    var rides = 0; private set
    var starSum = 0; private set
    private var ctx: Context? = null

    fun load(c: Context) {
        ctx = c.applicationContext
        val p = c.getSharedPreferences("venice", Context.MODE_PRIVATE)
        cents = p.getLong("jobsCents", 0L)
        for ((i, t) in TAXI.withIndex()) {
            level[i] = if (p.contains("taxi2_${t.id}")) p.getInt("taxi2_${t.id}", 0)
            else {
                // the old 12-level tracks: what was paid for becomes the items it would have bought (never less)
                val old = p.getInt("taxi_${t.id}", if (i == 1) p.getInt("taxi_allestimento", 0) else 0)
                (old + 1) / 2
            }
            level[i] = level[i].coerceIn(0, maxLevel(i))
        }
        rides = p.getInt("taxiRides", 0); starSum = p.getInt("taxiStars", 0)
    }
    private fun save() {
        val c = ctx ?: return
        val e = c.getSharedPreferences("venice", Context.MODE_PRIVATE).edit().putLong("jobsCents", cents).putInt("taxiRides", rides).putInt("taxiStars", starSum)
        for ((i, t) in TAXI.withIndex()) e.putInt("taxi2_${t.id}", level[i])
        e.apply()
    }

    /** the item fitted now on a ladder (0 = what the taxi came with) */
    fun level(track: Int) = level[track]
    fun item(track: Int) = TAXI[track].items[level[track]]
    fun next(track: Int) = TAXI[track].items.getOrNull(level[track] + 1)
    fun totalLevels() = level.sum()
    fun price(track: Int): Int? = next(track)?.price
    fun canBuy(track: Int): Boolean { val p = price(track) ?: return false; return cents >= p * 100L }
    fun buy(track: Int): Boolean {
        val p = price(track) ?: return false
        if (cents < p * 100L) return false
        cents -= p * 100L; level[track]++; save(); return true
    }

    // ---- what the items give
    fun topSpeedKmh() = item(0).value
    /** the full tip, as a share of the fare (0.22 .. 0.40) */
    fun tipShare() = item(1).value / 100f
    /** share of a knock's damage and fright that gets through (1 = all of it) */
    fun hullTake() = 1f - item(2).value / 100f
    /** the comfort ladder as the taxi's visible stages (0 nothing .. 4 everything; render/Props) */
    fun lookStage() = when (level[1]) { 0, 1 -> 0; 2 -> 1; 3 -> 2; 4 -> 3; else -> 4 }
    fun comfortLevel() = level[1]
    fun engineLevel() = level[0]
    fun hullLevel() = level[2]
    /** the self test looks at an upgrade it hasn't bought (never saved) */ fun tryHull(l: Int) { if (com.blazebaal.venice.SelfTest.on) level[2] = l }
    /** fares are multiplied by this */
    /** what a ride pays: the fares doubled (Dec 2026: the real ones made the taxi a slow way to earn a boat), +3 % an upgrade */
    fun payMultiplier() = 2f * (1f + 0.03f * totalLevels())
    fun averageStars() = if (rides == 0) 0f else starSum.toFloat() / rides

    // ---- money
    fun euros() = cents / 100f
    fun money(c: Long = cents): String = String.format("€ %d,%02d", c / 100, c % 100)
    /** pays [c] cents if there is enough (the boat dealer); false and nothing taken if not */
    fun spend(c: Long): Boolean { if (c < 0 || cents < c) return false; cents -= c; save(); return true }
    /** money given back (a purchase that couldn't be delivered) */
    fun refund(c: Long) { if (c > 0) { cents += c; save() } }
    /** money earned by another job (no taxi ride counted) */
    fun credit(amount: Float) { if (amount > 0f) { cents += (amount * 100f).roundToLong(); save() } }
    /** money taken, never below nothing */
    fun fine(amount: Float) { cents = maxOf(0L, cents - (amount * 100f).roundToLong()); save() }
    fun earn(amount: Float, stars: Int) {
        cents += (amount * 100f).roundToLong(); rides++; starSum += stars; save()
    }
}
