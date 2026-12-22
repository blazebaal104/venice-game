// Who you see for a person of the police's day (core/Citizens): a face of the right age, hair that has gone grey when it should,
// and the clothes of what they do - the fisherman's boots, the student's hoodie, the clerk's shirt - for the time of the year.
// The same person is always dressed the same. Pure: gives a core/Look.
package com.blazebaal.venice.core

import java.util.Random

object Casting {
    // sorted by what the faces look like (assets/characters/thumbs), not by how their files are filed: two of the women's wear a beard
    private val YOUNG_M = listOf("mhp_mateo", "mhp_trey", "mhp_mikel", "mhp_bo", "mhp_cameron", "mhp_kelvin", "mhp_omari", "mhp_lorenzo", "mhp_orlando")
    private val GROWN_M = listOf("mhp_victor", "mhp_orlando", "mhp_kelvin", "mhp_dominic", "mhp_bruce", "mhp_lorenzo", "mhp_aoi", "mhp_isaiah", "mhp_jorge", "mhp_walter", "mhp_omari", "mhp_mateo")
    private val OLD_M = listOf("mhp_walter", "mhp_bruce", "mhp_jorge", "mhp_lorenzo", "mhp_victor", "mhp_orlando")
    private val YOUNG_F = listOf("mhp_celeste", "mhp_jelena", "mhp_aera", "mhp_sunita", "mhp_tuya", "mhp_vivian", "mhp_lani", "mhp_ada", "mhp_asha")
    private val GROWN_F = listOf("mhp_vivian", "mhp_jelena", "mhp_sunita", "mhp_grace", "mhp_tuya", "mhp_celeste", "mhp_etta", "mhp_ada", "mhp_aera")
    private val OLD_F = listOf("mhp_grace", "mhp_sookja", "mhp_vivian", "mhp_jelena")
    // hair that suits either, 1-based into HairCatalogue.hair
    private val HAIR_M = intArrayOf(6, 9, 13, 15, 16, 17, 18, 22, 24); private val HAIR_OLD_M = intArrayOf(6, 9, 12, 18, 22); private val HAIR_F = intArrayOf(2, 5, 8, 10, 11, 14, 19, 21, 23); private val HAIR_OLD_F = intArrayOf(5, 10, 14, 23)
    enum class Dress { FISHERMAN, WORKER, STUDENT, OFFICE, TOURIST, RETIRED, SPORT, CASUAL }

    fun dress(c: Citizen, year: Int): Dress = when {
        c.foreign -> Dress.TOURIST; c.age(year) > 66 -> Dress.RETIRED
        c.job in setOf("pescatore") -> Dress.FISHERMAN; c.job in setOf("falegname", "idraulico", "elettricista", "maestro d'ascia", "vetraio", "barcaiolo") -> Dress.WORKER
        c.job.startsWith("stud") || c.age(year) < 23 -> Dress.STUDENT; c.job in setOf("impiegato", "insegnante", "commerciante", "infermiera") -> Dress.OFFICE; else -> Dress.CASUAL }

    /** person [i] of the boat of [c] (0: at the wheel); [month] 1-12; [simple]: no real garments, for phones that are short of memory */
    fun look(c: Citizen, i: Int, year: Int, month: Int, simple: Boolean = false): Look {
        val r = Random(c.seed * 131L + i * 977L + 5L); repeat(3) { r.nextInt() }
        val woman = if (i == 0) c.woman else if (i == 1) (if (r.nextFloat() < 0.7f) !c.woman else c.woman) else r.nextBoolean()
        val age = if (i == 0) c.age(year) else (c.age(year) + r.nextInt(13) - 6).coerceIn(18, 82)
        val d = if (i == 0) dress(c, year) else if (c.foreign) Dress.TOURIST else if (age > 66) Dress.RETIRED else if (age < 24) Dress.STUDENT else listOf(Dress.CASUAL, Dress.SPORT, dress(c, year))[r.nextInt(3)]
        return look(r, woman, age, d, month, simple)
    }
    fun look(r: Random, woman: Boolean, age: Int, d: Dress, month: Int, simple: Boolean = false): Look {
        fun <A> of(l: List<A>) = l[r.nextInt(l.size)]
        fun of(l: IntArray) = l[r.nextInt(l.size)]
        fun odds(p: Float) = r.nextFloat() < p
        fun q3(v: Float) = Math.round(v * 1000f) / 1000f
        val old = age > 60; val face = of(if (woman) (if (old) OLD_F else if (age > 36) GROWN_F else YOUNG_F) else if (old) OLD_M else if (age > 36) GROWN_M else YOUNG_M)
        // grey comes little by little
        val grey = if (age > 72) 0.92f else if (old) 0.7f else if (age > 48) 0.28f else 0f
        val hair = if (odds(grey)) 10 + (if (age > 70 || odds(0.4f)) 1 else 0) else if (woman && !old && odds(0.05f)) 12 + r.nextInt(2) else if (odds(0.4f)) -1 else listOf(0, 1, 1, 2, 2, 3, 3, 4, 5, 7, 8)[r.nextInt(11)]
        val style = if (face == "mhp_sookja") of(HAIR_OLD_F) else if (odds(0.45f)) -1 else of(if (woman) (if (old) HAIR_OLD_F else HAIR_F) else if (old) HAIR_OLD_M else HAIR_M)
        val beard = if (woman) 0 else if (odds(0.35f)) -1 else if (odds(0.6f)) 0 else 1 + r.nextInt(HairCatalogue.beard.size)
        val mous = if (woman) 0 else if (beard < 0) -1 else if (odds(if (old) 0.5f else 0.8f)) 0 else 1 + r.nextInt(HairCatalogue.mustache.size)
        // ---- the clothes: a real garment now and then, over the drawn ones; cold months cover the arms and legs
        val cold = month <= 3 || month >= 11; val hot = month in 6..9
        fun g(slot: List<Garment>, vararg id: String): Int { if (simple) return 0; val k = "fab_" + id[r.nextInt(id.size)]; return slot.indexOfFirst { it.id == k && !it.hidden } + 1 }
        var ts = 0; var tp = 0; var tc = r.nextInt(LookPalette.cloth.size); var bs = 2; var bc = of(intArrayOf(0, 2, 3, 4, 11, 12)); var bp = 0; var ss = 0; var sc = -1; var tg = 0; var bg = 0; var sg = 0
        when (d) {
            Dress.FISHERMAN -> { ts = if (hot) 0 else 2; tc = of(intArrayOf(3, 4, 9, 10, 2)); tp = if (odds(0.3f)) 1 else 0; bc = of(intArrayOf(3, 9, 12, 0)); ss = 2; sg = g(Wardrobe.shoes, "boots"); if (odds(0.6f)) bg = g(Wardrobe.bottom, "cargo") }
            Dress.WORKER -> { ts = if (cold) 3 else 0; tc = of(intArrayOf(2, 3, 4, 7, 9)); bg = g(Wardrobe.bottom, "cargo", "jeans"); bc = of(intArrayOf(3, 2, 12)); ss = 2; if (odds(0.7f)) sg = g(Wardrobe.shoes, "boots") }
            Dress.STUDENT -> { ts = if (hot) 0 else 3; if (cold || odds(0.4f)) tg = g(Wardrobe.top, "hoodie"); if (odds(0.18f)) { val o = Wardrobe.all.first { it.id == "fab_street12" }; if (!simple) { tg = Wardrobe.outfitTopIndex(o); bg = Wardrobe.outfitBottomIndex(o) } } else bg = g(Wardrobe.bottom, "jeans", "jeans_slim"); bc = of(intArrayOf(0, 3, 4)); sg = g(Wardrobe.shoes, "hightop", "sneakers_custom", "running") }
            Dress.OFFICE -> { ts = 5; tc = of(intArrayOf(1, 5, 2, 13)); if (!cold || odds(0.5f)) tg = g(Wardrobe.top, "shirt_02"); if (cold && tg == 0) ts = 4; bc = of(intArrayOf(0, 3, 2)); ss = 1; sg = if (woman) g(Wardrobe.shoes, "flats", "loafers") else g(Wardrobe.shoes, "loafers", "oxfords") }
            Dress.TOURIST -> { ts = if (cold) 3 else 0; tp = of(intArrayOf(0, 1, 1, 2)); tc = of(intArrayOf(1, 5, 7, 8, 13, 6)); bs = if (hot) 1 else 2; if (!hot && odds(0.6f)) bg = g(Wardrobe.bottom, "jeans"); if (hot && odds(0.3f)) sg = g(Wardrobe.shoes, "flipflops") else sg = g(Wardrobe.shoes, "running", "sneakers_custom") }
            Dress.RETIRED -> { ts = if (cold) 4 else 5; tp = if (odds(0.45f)) 2 else 0; tc = of(intArrayOf(9, 10, 11, 12, 3, 5)); bc = of(intArrayOf(11, 12, 2, 0)); ss = 1; sg = g(Wardrobe.shoes, "loafers") }
            Dress.SPORT -> { ts = if (cold) 3 else 0; if (cold) tg = g(Wardrobe.top, "hoodie"); if (woman) bg = g(Wardrobe.bottom, "yoga_full") else bs = if (hot) 0 else 2; bc = 0; sg = g(Wardrobe.shoes, "running") }
            Dress.CASUAL -> { ts = if (cold) of(intArrayOf(2, 3, 4)) else of(intArrayOf(0, 0, 5)); tp = if (odds(0.25f)) 1 + r.nextInt(2) else 0; if (odds(0.5f)) tg = if (cold) g(Wardrobe.top, "tshirt_lngcuf", "hoodie") else g(Wardrobe.top, "crewneck", "tshirt_3q", "shirt_02"); bg = if (odds(0.75f)) g(Wardrobe.bottom, "jeans", "jeans_slim") else 0; if (odds(0.7f)) sg = g(Wardrobe.shoes, "sneakers_custom", "hightop", "loafers") }
        }
        if (woman && d in listOf(Dress.CASUAL, Dress.TOURIST, Dress.OFFICE) && hot && odds(0.3f)) { bs = 4; bg = 0 }
        return Look(face, hair = hair, top = tc, bottom = bc, height = q3((if (woman) 0.965f else 1.01f) + (r.nextFloat() - 0.5f) * 0.05f), build = q3(((if (age > 45) 0.25f else -0.1f) + (r.nextFloat() - 0.5f) * 0.9f).coerceIn(-0.7f, 0.8f)),
            hairStyle = style, beardStyle = beard, mustacheStyle = mous, topStyle = ts, topPattern = tp, bottomStyle = bs, bottomPattern = bp, shoeStyle = ss, shoeColour = sc, topGarment = tg, bottomGarment = bg, shoeGarment = sg)
    }
}
