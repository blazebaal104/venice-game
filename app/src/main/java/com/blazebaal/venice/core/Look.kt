// The player's character: which ready-made person it starts from (a preset) and what was changed on top of it.
// Pure Kotlin (the baker compiles core/ on the JVM): no Android here.
package com.blazebaal.venice.core

/** A ready-made person in assets/characters (baked by tools/characters). */
class Preset(
    val id: String, val name: String, val female: Boolean,
    /** MetaHumans: full customisation, faces that blend; Rocketbox: skin, hair, height and build */
    val metahuman: Boolean,
    val hasHair: Boolean = true,
    /** carries the other faces as blend shapes (the VOLTO tab) */
    val morphs: Boolean = false,
) {
    val canFace get() = metahuman && morphs
    val canEyes get() = metahuman
    val canClothes get() = metahuman
    /** MetaHumans can borrow every other MetaHuman's hair, beard and moustache (they share one skeleton) */
    val canHairStyle get() = metahuman
    val canBeard get() = metahuman
}

object Presets {
    val all = listOf(
        Preset("mhp_ada", "ada", true, true),
        Preset("mhp_aera", "aera", true, true),
        Preset("mhp_aoi", "aoi", true, true),
        Preset("mhp_asha", "asha", true, true),
        Preset("mhp_bo", "bo", true, true),
        Preset("mhp_bruce", "bruce", false, true),
        Preset("mhp_cameron", "cameron", false, true),
        Preset("mhp_celeste", "celeste", true, true),
        Preset("mhp_dominic", "dominic", false, true),
        Preset("mhp_etta", "etta", true, true),
        Preset("mhp_grace", "grace", true, true),
        Preset("mhp_isaiah", "isaiah", false, true),
        Preset("mhp_jelena", "jelena", true, true),
        Preset("mhp_jorge", "jorge", false, true),
        Preset("mhp_kelvin", "kelvin", false, true),
        Preset("mhp_lani", "lani", true, true),
        Preset("mhp_lorenzo", "lorenzo", false, true),
        Preset("mhp_mateo", "mateo", false, true),
        Preset("mhp_mikel", "mikel", false, true),
        Preset("mhp_omari", "omari", false, true),
        Preset("mhp_orlando", "orlando", false, true),
        Preset("mhp_sookja", "sookja", true, true),
        Preset("mhp_sunita", "sunita", true, true),
        Preset("mhp_trey", "trey", false, true),
        Preset("mhp_tuya", "tuya", true, true),
        Preset("mhp_victor", "victor", false, true),
        Preset("mhp_vivian", "vivian", true, true),
        Preset("mhp_walter", "walter", false, true),
        Preset("rb_f01", "f01", true, false), Preset("rb_m01", "m01", false, false),
        Preset("rb_f04", "f04", true, false), Preset("rb_m04", "m04", false, false),
        Preset("rb_f08", "f08", true, false), Preset("rb_m06", "m06", false, false),
        Preset("rb_f12", "f12", true, false), Preset("rb_m12", "m12", false, false),
        Preset("rb_f17", "f17", true, false), Preset("rb_m16", "m16", false, false),
    )
    val faces get() = all.filter { it.metahuman }
    fun byId(id: String) = all.firstOrNull { it.id == id } ?: all[0]
}


/** A borrowable hair/beard/moustache part: which preset it comes from, its texture in assets/characters/tex
 *  (the part is found by that name in the donor's .chr) and its Italian label in the creator. */
class HairPart(val donor: String, val tex: String, val label: String)

/** Every MetaHuman hair, beard and moustache in the assets. A style index in [Look] is 1-based into these lists;
 *  -1 keeps the preset's own part and 0 removes it. The lists only ever grow at the end, so saved codes keep
 *  meaning the same style. */
object HairCatalogue {
    val hair = listOf(
        HairPart("mhp_ada", "mhp_ada_hair_s_coil.png", "Ricci corti · Ada"),
        HairPart("mhp_aera", "mhp_aera_hair_m_bobmessy.png", "Bob spettinato · Aera"),
        HairPart("mhp_aoi", "mhp_aoi_hair_s_updobuns.png", "Chignon doppi · Aoi"),
        HairPart("mhp_asha", "mhp_asha_hair_s_cornrows.png", "Treccine aderenti · Asha"),
        HairPart("mhp_bo", "mhp_bo_hair_s_sidesweptfringe.png", "Frangia di lato · Bo"),
        HairPart("mhp_bruce", "mhp_bruce_hair_s_casual.png", "Corto casual · Bruce"),
        HairPart("mhp_cameron", "mhp_cameron_hair_m_twistedbraids.png", "Trecce ritorte · Cameron"),
        HairPart("mhp_celeste", "mhp_celeste_hair_l_straightbangs.png", "Lunghi lisci · Celeste"),
        HairPart("mhp_dominic", "mhp_dominic_hair_s_pulledback.png", "Tirati indietro · Dominic"),
        HairPart("mhp_grace", "mhp_grace_hair_s_boblayered.png", "Bob scalato · Grace"),
        HairPart("mhp_jelena", "mhp_jelena_hair_s_updobraids.png", "Trecce raccolte · Jelena"),
        HairPart("mhp_jorge", "mhp_jorge_hair_s_hairloss.png", "Diradati · Jorge"),
        HairPart("mhp_kelvin", "mhp_kelvin_hair_s_curlyfade.png", "Ricci sfumati · Kelvin"),
        HairPart("mhp_lani", "mhp_lani_hair_s_pixie.png", "Pixie · Lani"),
        HairPart("mhp_lorenzo", "mhp_lorenzo_hair_m_layered.png", "Scalati medi · Lorenzo"),
        HairPart("mhp_mateo", "mhp_mateo_hair_m_sidesweptfringe.png", "Frangia media · Mateo"),
        HairPart("mhp_omari", "mhp_omari_hair_s_curlyfade.png", "Ricci sfumati · Omari"),
        HairPart("mhp_orlando", "mhp_orlando_hair_s_sweptup.png", "Spazzolati su · Orlando"),
        HairPart("mhp_sunita", "mhp_sunita_hair_s_lowponytail.png", "Coda bassa · Sunita"),
        HairPart("mhp_trey", "mhp_trey_hair_s_afrofade.png", "Afro sfumato · Trey"),
        HairPart("mhp_tuya", "mhp_tuya_hair_m_bobcurly.png", "Bob riccio · Tuya"),
        HairPart("mhp_victor", "mhp_victor_hair_s_brushcut.png", "A spazzola · Victor"),
        HairPart("mhp_vivian", "mhp_vivian_hair_s_boblayered.png", "Bob scalato · Vivian"),
        HairPart("mhp_walter", "mhp_walter_hair_s_boblayered.png", "Bob scalato · Walter"),
    )
    val beard = listOf(
        HairPart("mhp_aoi", "mhp_aoi_beard_l_full.png", "Barba lunga · Aoi"),
        HairPart("mhp_bruce", "mhp_bruce_beard_m_muttonchops.png", "Favoriti · Bruce"),
        HairPart("mhp_isaiah", "mhp_isaiah_beard_s_curly.png", "Barba corta riccia · Isaiah"),
        HairPart("mhp_lorenzo", "mhp_lorenzo_goatee_s_soulpatchstrip.png", "Pizzetto a striscia · Lorenzo"),
        HairPart("mhp_victor", "mhp_victor_goatee_m_soulpatch.png", "Pizzetto · Victor"),
        HairPart("mhp_walter", "mhp_walter_goatee_l_wavy.png", "Pizzetto lungo · Walter"),
    )
    val mustache = listOf(
        HairPart("mhp_aoi", "mhp_aoi_mustache_l_full.png", "Baffi lunghi · Aoi"),
        HairPart("mhp_isaiah", "mhp_isaiah_mustache_s_curly.png", "Baffi corti ricci · Isaiah"),
        HairPart("mhp_kelvin", "mhp_kelvin_mustache_s_curly.png", "Baffi corti ricci · Kelvin"),
        HairPart("mhp_lorenzo", "mhp_lorenzo_mustache_m_gunslinger.png", "Baffi da pistolero · Lorenzo"),
        HairPart("mhp_omari", "mhp_omari_mustache_s_curly.png", "Baffi corti ricci · Omari"),
        HairPart("mhp_orlando", "mhp_orlando_mustache_m_curly.png", "Baffi medi ricci · Orlando"),
        HairPart("mhp_trey", "mhp_trey_mustache_s_full.png", "Baffi pieni · Trey"),
        HairPart("mhp_victor", "mhp_victor_mustache_m_curly.png", "Baffi medi ricci · Victor"),
    )
}

/** Clothing and shoe styles (derived in the character shader / generated geometry; see render/Characters.kt).
 *  The index is what [Look] saves, so these lists only ever grow at the end. */
object ClothStyles {
    /** a job's own pattern, never on the player's list: the ambulance crew's bands and yoke (render/Characters.FS) */
    const val CREW = 8
    /** the officers' indoors: the shirt with its tie, straps and pockets, or the knitted jersey over it (same shader); the belt and the trousers go with both */
    const val POLICE_SHIRT = 9; const val POLICE_KNIT = 10
    val top = listOf("Maglietta", "Canotta", "Maniche lunghe", "Felpa", "Giacca aperta", "Camicia")
    val bottom = listOf("Pantaloncini", "Bermuda", "Pantaloni lunghi", "Leggings", "Gonna")
    val pattern = listOf("Tinta unita", "Righe", "Quadri", "Pois")
    val shoes = listOf("Sneakers", "Scarpe eleganti", "Stivali", "Sandali", "Nessuna")
    const val SHOE_NONE = 4
}


/** A real garment baked once from a clothing pack (tools/characters/wardrobe_bake.py) as its own skinned
 *  .chr in assets/characters/wardrobe/, combined with any MetaHuman at load time — never baked per character.
 *  [slot] is "top", "bottom", "shoes" or "outfit" (top+bottom together). Adding a pack garment is one entry
 *  here plus its baked file and textures; no other code changes. Indices in [Look] are 1-based into the
 *  per-slot lists below (0 = the procedural style instead), and entries only ever append, so saved codes
 *  keep their meaning. Record each pack's source and licence in assets/characters/wardrobe/LICENSES.txt. */
class Garment(val id: String, val label: String, val slot: String, val asset: String, val hidden: Boolean = false)

object Wardrobe {
    // Baked from the free Fab MetaHuman clothing packs (tools/characters/fab_export); each garment was
    // modelled on one medium body shape and is fitted to the wearer at load time. Append only.
    // hidden = kept for saved-look indices but not offered in the picker: solid-render audits
    // (tools/characters/solid_render.py, every garment x Bruce/Celeste/Walter, tile by tile)
    // showed casual_f/m, khaos/street01/tank, the four crops, street12/techwear/half_outfit,
    // crew_tee/sweater, arcj_shorts, jeans_akn/yoga_akn, sneakers_casual, the near-duplicate
    // "tk" variants, and in round 4 shorts (jagged white trim), jeans_mcf (ragged cropped hem),
    // tshirt_lng/pushcuf (elbow skin patches) and yoga_full (waistband flap) cannot be made to
    // look right. Round 9 re-enabled hoodie, yoga_full and street12 (jacket outfit) after
    // solid renders on Bruce/Celeste/Walter + magenta detector 0 for hoodie/yoga combos.
    val all = listOf(
        Garment("fab_arcj_shorts", "Shorts ARCJ · Fab", "bottom", "wardrobe/fab_arcj_shorts.chr", hidden = true),
        Garment("fab_boots", "Stivali · Fab", "shoes", "wardrobe/fab_boots.chr"),
        Garment("fab_cargo", "Pantaloni cargo · Fab", "bottom", "wardrobe/fab_cargo.chr"),
        Garment("fab_casual_f", "Outfit casual donna · Fab", "outfit", "wardrobe/fab_casual_f.chr", hidden = true),
        Garment("fab_casual_m", "Outfit casual uomo · Fab", "outfit", "wardrobe/fab_casual_m.chr", hidden = true),
        Garment("fab_crew_tee", "T-shirt girocollo · Fab", "top", "wardrobe/fab_crew_tee.chr", hidden = true),
        Garment("fab_crewneck", "Maglietta girocollo · Fab", "top", "wardrobe/fab_crewneck.chr"),
        Garment("fab_crewneck_tk", "Maglietta girocollo spessa · Fab", "top", "wardrobe/fab_crewneck_tk.chr", hidden = true),
        Garment("fab_crop_3q", "Crop 3/4 · Fab", "top", "wardrobe/fab_crop_3q.chr", hidden = true),
        Garment("fab_crop_lng", "Crop lungo · Fab", "top", "wardrobe/fab_crop_lng.chr", hidden = true),
        Garment("fab_crop_lngcuf", "Crop maniche lunghe · Fab", "top", "wardrobe/fab_crop_lngcuf.chr", hidden = true),
        Garment("fab_crop_pushcuf", "Crop manica arricciata · Fab", "top", "wardrobe/fab_crop_pushcuf.chr", hidden = true),
        Garment("fab_flats", "Ballerine · Fab", "shoes", "wardrobe/fab_flats.chr"),
        Garment("fab_flipflops", "Infradito · Fab", "shoes", "wardrobe/fab_flipflops.chr"),
        Garment("fab_half_outfit", "Maglietta e jeans · Fab", "outfit", "wardrobe/fab_half_outfit.chr", hidden = true),
        Garment("fab_hightop", "Sneakers alte · Fab", "shoes", "wardrobe/fab_hightop.chr"),
        Garment("fab_hoodie", "Felpa con cappuccio · Fab", "top", "wardrobe/fab_hoodie.chr"),
        Garment("fab_jeans", "Jeans · Fab", "bottom", "wardrobe/fab_jeans.chr"),
        Garment("fab_jeans_akn", "Jeans AKN · Fab", "bottom", "wardrobe/fab_jeans_akn.chr", hidden = true),
        Garment("fab_jeans_mcf", "Jeans MCF · Fab", "bottom", "wardrobe/fab_jeans_mcf.chr", hidden = true),
        Garment("fab_jeans_slim", "Jeans slim · Fab", "bottom", "wardrobe/fab_jeans_slim.chr"),
        Garment("fab_khaos_mdf255", "Outfit Khaos · Fab", "outfit", "wardrobe/fab_khaos_mdf255.chr", hidden = true),
        Garment("fab_loafers", "Mocassini · Fab", "shoes", "wardrobe/fab_loafers.chr"),
        Garment("fab_oxfords", "Scarpe Oxford · Fab", "shoes", "wardrobe/fab_oxfords.chr"),
        Garment("fab_running", "Scarpe da corsa · Fab", "shoes", "wardrobe/fab_running.chr"),
        Garment("fab_shirt_02", "Camicia 02 · Fab", "top", "wardrobe/fab_shirt_02.chr"),
        Garment("fab_shirt_03", "Camicia 03 · Fab", "top", "wardrobe/fab_shirt_03.chr", hidden = true),  // round 6: hem teeth,
        Garment("fab_shirt_05", "Camicia 05 · Fab", "top", "wardrobe/fab_shirt_05.chr", hidden = true),  // round 6: cuff-roll tear + blotchy texture
        Garment("fab_shorts", "Pantaloncini · Fab", "bottom", "wardrobe/fab_shorts.chr", hidden = true),
        Garment("fab_sneakers_casual", "Sneakers casual · Fab", "shoes", "wardrobe/fab_sneakers_casual.chr", hidden = true),
        Garment("fab_sneakers_custom", "Sneakers custom · Fab", "shoes", "wardrobe/fab_sneakers_custom.chr"),
        Garment("fab_street01", "Streetwear 01 · Fab", "outfit", "wardrobe/fab_street01.chr", hidden = true),
        Garment("fab_street12", "Streetwear 12 · Fab", "outfit", "wardrobe/fab_street12.chr"),
        Garment("fab_street12_shoes", "Scarpe streetwear · Fab", "shoes", "wardrobe/fab_street12_shoes.chr"),
        Garment("fab_sweater", "Maglione · Fab", "top", "wardrobe/fab_sweater.chr", hidden = true),
        Garment("fab_tank_khaos", "Canotta Khaos · Fab", "top", "wardrobe/fab_tank_khaos.chr", hidden = true),
        Garment("fab_techwear", "Techwear · Fab", "outfit", "wardrobe/fab_techwear.chr", hidden = true),
        Garment("fab_techwear_shoes", "Scarpe techwear · Fab", "shoes", "wardrobe/fab_techwear_shoes.chr"),
        Garment("fab_tshirt_3q", "Maglietta 3/4 · Fab", "top", "wardrobe/fab_tshirt_3q.chr"),
        Garment("fab_tshirt_lng", "Maglietta lunga · Fab", "top", "wardrobe/fab_tshirt_lng.chr", hidden = true),
        Garment("fab_tshirt_lngcuf", "Maglietta maniche lunghe · Fab", "top", "wardrobe/fab_tshirt_lngcuf.chr"),
        Garment("fab_tshirt_pushcuf", "Maglietta manica arricciata · Fab", "top", "wardrobe/fab_tshirt_pushcuf.chr", hidden = true),
        Garment("fab_tshirt_tk_3q", "Maglietta spessa 3/4 · Fab", "top", "wardrobe/fab_tshirt_tk_3q.chr", hidden = true),
        Garment("fab_tshirt_tk_lng", "Maglietta spessa manica lunga · Fab", "top", "wardrobe/fab_tshirt_tk_lng.chr", hidden = true),
        Garment("fab_tshirt_tk_lngcuf", "Maglietta spessa lunga · Fab", "top", "wardrobe/fab_tshirt_tk_lngcuf.chr", hidden = true),
        Garment("fab_tshirt_tk_pushcuf", "Maglietta spessa arricciata · Fab", "top", "wardrobe/fab_tshirt_tk_pushcuf.chr", hidden = true),
        Garment("fab_yoga_akn", "Leggings yoga AKN · Fab", "bottom", "wardrobe/fab_yoga_akn.chr", hidden = true),
        Garment("fab_yoga_full", "Leggings yoga · Fab", "bottom", "wardrobe/fab_yoga_full.chr"),
    )
    // top/bottom include outfits because Look indices are into these lists and saved
    // codes must keep their meaning; the PICKER keeps categories pure instead: MAGLIA
    // shows only tops, PANTALONI only bottoms, outfits live in their own grid and
    // set both slots at once (then either piece can be swapped on its own).
    val top get() = all.filter { it.slot == "top" || it.slot == "outfit" }
    val bottom get() = all.filter { it.slot == "bottom" || it.slot == "outfit" }
    val shoes get() = all.filter { it.slot == "shoes" }
    val outfits get() = all.filter { it.slot == "outfit" && !it.hidden }
    /** 1-based index of an outfit garment in the top/bottom list (its jacket/shorts piece) */
    fun outfitTopIndex(g: Garment) = top.indexOf(g) + 1
    fun outfitBottomIndex(g: Garment) = bottom.indexOf(g) + 1
}

/** Swatches (sRGB 0..255). Index -1 everywhere means "as the preset was made". */
object LookPalette {
    /** a light-to-deep skin ramp; the slider moves continuously along it */
    val skin = intArrayOf(0xF6D7C3.toInt(), 0xEDC3A6.toInt(), 0xE0AC8A.toInt(), 0xD39A76.toInt(), 0xC08562.toInt(),
        0xA86F4F.toInt(), 0x8D5A3E.toInt(), 0x744831.toInt(), 0x5A3626.toInt(), 0x43281D.toInt())
    val hair = intArrayOf(0x0E0C0B, 0x2A1D16, 0x47301F, 0x6B4A2F, 0x8A6440, 0xA8471F, 0xC2793C, 0xB89662.toInt(),
        0xDCC08A.toInt(), 0xE9DFC9.toInt(), 0x8C8C8C.toInt(), 0xD8D8D8.toInt(), 0x7A1F2B, 0x2E4E8C)
    val eyes = intArrayOf(0x4A2C17, 0x6B4423, 0x8E6B3A, 0x5C6E3A, 0x3F7A54, 0x4C7FA6, 0x8AA6C2.toInt(), 0x5E6870)
    val cloth = intArrayOf(0x101114, 0xF1F1EE.toInt(), 0x8A8D93.toInt(), 0x1F2A44, 0x3B5B92, 0x7FA8D6.toInt(), 0x8E1E22.toInt(),
        0xD9472B.toInt(), 0xE6B83A.toInt(), 0x2F5A3A, 0x7E8E52.toInt(), 0xC8B08A.toInt(), 0x6B4A35, 0xD98FA6.toInt())

    fun rgb(c: Int) = floatArrayOf(((c shr 16) and 255) / 255f, ((c shr 8) and 255) / 255f, (c and 255) / 255f)
    /** a point on the skin ramp (0..1), interpolated between its swatches */
    fun skinAt(t: Float): FloatArray {
        val x = t.coerceIn(0f, 1f) * (skin.size - 1); val i = x.toInt().coerceAtMost(skin.size - 2); val f = x - i
        val a = rgb(skin[i]); val b = rgb(skin[i + 1])
        return floatArrayOf(a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f)
    }
}

/** What the player changed. Kept as a short text code: saved in the settings, and later sent to other players. */
data class Look(
    val preset: String = Presets.all[0].id,
    /** -1 the preset's own skin, else 0 (lightest) .. 1 (deepest) on the ramp */
    val skin: Float = -1f,
    val hair: Int = -1, val eyes: Int = -1, val top: Int = -1, val bottom: Int = -1,
    /** 0.92 .. 1.08 */
    val height: Float = 1f,
    /** -1 slim .. 1 heavy */
    val build: Float = 0f,
    /** MetaHumans: two faces and how much of the second one (0 = all the first) */
    val faceA: String = "", val faceB: String = "", val faceMix: Float = 0f,
    /** hair/beard/moustache style: -1 the preset's own, 0 none, else 1-based into HairCatalogue */
    val hairStyle: Int = -1, val beardStyle: Int = -1, val mustacheStyle: Int = -1,
    /** beard+moustache colour (LookPalette.hair index); -1 follows the hair colour */
    val beardColour: Int = -1,
    /** clothing style/pattern indices into ClothStyles; shoeColour -1 is the style's own colour */
    val topStyle: Int = 0, val topPattern: Int = 0, val bottomStyle: Int = 0, val bottomPattern: Int = 0,
    val shoeStyle: Int = 0, val shoeColour: Int = -1,
    /** baked pack garment per slot: 0 the procedural style above, else 1-based into Wardrobe's slot list */
    val topGarment: Int = 0, val bottomGarment: Int = 0, val shoeGarment: Int = 0,
) {
    /** L2: the L1 fields, then the style indices. Compact on purpose: the whole code rides in the player's
     *  wire name, capped at 120 characters (core/net/Protocol), so everything after the faces is a small index. */
    fun encode(): String = listOf("L2", preset, q(skin), hair, eyes, top, bottom, q(height), q(build), faceA, faceB, q(faceMix),
        hairStyle, beardStyle, mustacheStyle, beardColour, topStyle, topPattern, bottomStyle, bottomPattern,
        shoeStyle, shoeColour, topGarment, bottomGarment, shoeGarment).joinToString(".")
    /** What the loaded model depends on: changing anything else (colours, sliders, patterns,
     *  shader-cut styles) never reloads it. Only geometry counts: the generated shoes, and
     *  the generated skirt (bottomStyle 4) when no garment covers that slot; the other
     *  bottom/shoe styles are shader cuts and tints applied per frame. Picking the preset's
     *  own hair/beard/moustache from the catalogue is the same model as "Del modello"
     *  (loadLook's swap early-returns), so it keys the same and does not reload. */
    fun modelKey(): String {
        fun part(style: Int, catalogue: List<HairPart>) =
            if (style > 0 && catalogue.getOrNull(style - 1)?.donor == preset) -1 else style
        val shoes = if (shoeGarment == 0) shoeStyle else -1
        val skirt = if (bottomGarment == 0 && bottomStyle == 4) 1 else 0
        return "$preset|${part(hairStyle, HairCatalogue.hair)}|${part(beardStyle, HairCatalogue.beard)}|" +
            "${part(mustacheStyle, HairCatalogue.mustache)}|$shoes|$skirt|$topGarment|$bottomGarment|$shoeGarment"
    }
    val p get() = Presets.byId(preset)
    /** the face weights to apply (morph name -> weight); empty for a preset's own face, and
     *  empty while no preset carries face morphs (canFace false: the VOLTO tab stays hidden) */
    fun faceWeights(): Map<String, Float> {
        if (!p.canFace) return emptyMap()
        val a = faceA.ifEmpty { preset }; val b = faceB.ifEmpty { a }
        val m = HashMap<String, Float>()
        fun add(id: String, w: Float) { if (w > 0f && id != preset) m["face:$id"] = (m["face:$id"] ?: 0f) + w }
        add(a, 1f - faceMix); add(b, faceMix)
        return m
    }

    companion object {
        private fun q(v: Float) = Math.round(v * 1000f).toString()
        fun fresh(preset: String) = Look(preset = preset)
        fun decode(s: String?): Look {
            if (s.isNullOrEmpty()) return Look()
            return try {
                val t = s.split('.')
                if (t[0] != "L1" && t[0] != "L2") return Look()
                // a truncated code (cut wire name, half-written save) keeps the fields it
                // has instead of resetting the whole person to the first preset
                fun f(i: Int, dflt: Int = 0) = (t.getOrNull(i)?.toIntOrNull() ?: dflt) / 1000f
                fun idx(i: Int, lo: Int, hi: Int, dflt: Int) = t.getOrNull(i)?.toIntOrNull()?.coerceIn(lo, hi) ?: dflt
                // a garment hidden since the code was saved cannot be worn cleanly and has
                // no tile to show as selected: fall back to the procedural style in that slot
                fun garment(i: Int, slot: List<Garment>): Int {
                    val v = idx(i, 0, slot.size, 0)
                    return if (v > 0 && slot[v - 1].hidden) 0 else v
                }
                val id = Presets.byId(t[1]).id
                val fa = t.getOrElse(9) { "" }.let { x -> if (Presets.faces.any { it.id == x }) x else "" }
                val fb = t.getOrElse(10) { "" }.let { x -> if (Presets.faces.any { it.id == x }) x else "" }
                // an L1 code (an old save, an older client) keeps exactly the look it had: own hair/beard,
                // the plain t-shirt and shorts, bare feet. Unknown extra fields are ignored, so a newer
                // client's code degrades to the closest look this build knows instead of crashing.
                Look(id, f(2, -1000).let { if (it < 0f) -1f else it.coerceAtMost(1f) },
                    idx(3, -1, LookPalette.hair.size - 1, -1), idx(4, -1, LookPalette.eyes.size - 1, -1),
                    idx(5, -1, LookPalette.cloth.size - 1, -1), idx(6, -1, LookPalette.cloth.size - 1, -1),
                    f(7, 1000).coerceIn(0.92f, 1.08f), f(8).coerceIn(-1f, 1f), fa, fb, f(11).coerceIn(0f, 1f),
                    hairStyle = idx(12, -1, HairCatalogue.hair.size, -1),
                    beardStyle = idx(13, -1, HairCatalogue.beard.size, -1),
                    mustacheStyle = idx(14, -1, HairCatalogue.mustache.size, -1),
                    beardColour = idx(15, -1, LookPalette.hair.size - 1, -1),
                    topStyle = idx(16, 0, ClothStyles.top.size - 1, 0),
                    topPattern = idx(17, 0, ClothStyles.POLICE_KNIT, 0).let { if (it in ClothStyles.pattern.size until ClothStyles.CREW) 0 else it },
                    bottomStyle = idx(18, 0, ClothStyles.bottom.size - 1, 0),
                    bottomPattern = idx(19, 0, ClothStyles.POLICE_KNIT, 0).let { if (it in ClothStyles.pattern.size until ClothStyles.CREW) 0 else it },
                    shoeStyle = idx(20, 0, ClothStyles.shoes.size - 1, ClothStyles.SHOE_NONE),
                    shoeColour = idx(21, -1, LookPalette.cloth.size - 1, -1),
                    topGarment = garment(22, Wardrobe.top),
                    bottomGarment = garment(23, Wardrobe.bottom),
                    shoeGarment = garment(24, Wardrobe.shoes))
            } catch (e: Exception) { Look() }
        }
        /** a believable random person */
        fun random(r: java.util.Random): Look {
            val p = Presets.all[r.nextInt(Presets.all.size)]
            val faces = Presets.faces
            fun style(n: Int, own: Float, none: Float): Int {
                val x = r.nextFloat(); return if (x < own) -1 else if (x < own + none) 0 else 1 + r.nextInt(n)
            }
            // facial hair is the player's choice for anyone in the creator; a random person stays believable
            val beard = if (!p.metahuman) -1 else if (p.female) (if (r.nextFloat() < 0.92f) 0 else 1 + r.nextInt(HairCatalogue.beard.size))
                else style(HairCatalogue.beard.size, 0.35f, 0.3f)
            val mustache = if (!p.metahuman) -1 else if (p.female) (if (r.nextFloat() < 0.95f) 0 else 1 + r.nextInt(HairCatalogue.mustache.size))
                else style(HairCatalogue.mustache.size, 0.3f, 0.35f)
            fun pattern() = if (r.nextFloat() < 0.7f) 0 else 1 + r.nextInt(ClothStyles.pattern.size - 1)
            // CASUALE wears the real wardrobe too (it used to roll procedural styles only,
            // so the Fab garments/outfit never showed up): visible pieces only, sometimes
            // a whole outfit, otherwise top/bottom/shoes rolled independently so mixing shows
            fun worn(slot: List<Garment>, kind: String, chance: Float): Int {
                if (!p.canClothes || r.nextFloat() >= chance) return 0
                val visible = slot.withIndex().filter { !it.value.hidden && it.value.slot == kind }
                return if (visible.isEmpty()) 0 else visible[r.nextInt(visible.size)].index + 1
            }
            var topGarment = worn(Wardrobe.top, "top", 0.45f)
            var bottomGarment = worn(Wardrobe.bottom, "bottom", 0.45f)
            val shoeGarment = worn(Wardrobe.shoes, "shoes", 0.5f)
            if (p.canClothes && Wardrobe.outfits.isNotEmpty() && r.nextFloat() < 0.15f) {
                val outfit = Wardrobe.outfits[r.nextInt(Wardrobe.outfits.size)]
                topGarment = Wardrobe.outfitTopIndex(outfit); bottomGarment = Wardrobe.outfitBottomIndex(outfit)
            }
            // mostly natural hair colours, the two dyed swatches (12, 13) now and then
            fun hairColour() = if (r.nextFloat() < 0.08f) 12 + r.nextInt(2) else r.nextInt(12)
            // floats are saved to 3 decimals in the code, so a random look is born at that precision
            fun q3(v: Float) = Math.round(v * 1000f) / 1000f
            return Look(p.id,
                skin = if (r.nextFloat() < 0.4f) -1f else q3(r.nextFloat()),
                hair = if (r.nextFloat() < 0.35f) -1 else hairColour(),
                eyes = if (!p.canEyes || r.nextFloat() < 0.3f) -1 else r.nextInt(LookPalette.eyes.size),
                top = if (!p.canClothes) -1 else r.nextInt(LookPalette.cloth.size),
                bottom = if (!p.canClothes) -1 else r.nextInt(LookPalette.cloth.size),
                height = q3(0.95f + r.nextFloat() * 0.1f), build = q3((r.nextFloat() - 0.5f) * 1.2f),
                // no face blend is rolled while no preset carries morphs: it changed
                // nothing on screen and only lengthened the saved code
                faceA = if (p.canFace) faces[r.nextInt(faces.size)].id else "",
                faceB = if (p.canFace) faces[r.nextInt(faces.size)].id else "",
                faceMix = if (p.canFace) q3(r.nextFloat()) else 0f,
                hairStyle = if (!p.metahuman) -1 else style(HairCatalogue.hair.size, 0.55f, 0.05f),
                beardStyle = beard, mustacheStyle = mustache,
                beardColour = if (r.nextFloat() < 0.75f) -1 else hairColour(),
                topStyle = if (!p.canClothes) 0 else r.nextInt(ClothStyles.top.size),
                topPattern = if (!p.canClothes) 0 else pattern(),
                bottomStyle = if (!p.canClothes) 0 else r.nextInt(ClothStyles.bottom.size),
                bottomPattern = if (!p.canClothes) 0 else pattern(),
                shoeStyle = if (!p.canClothes) ClothStyles.SHOE_NONE else when (r.nextInt(10)) { 0, 1, 2, 3, 4 -> 0; 5, 6 -> 1; 7 -> 2; 8 -> 3; else -> ClothStyles.SHOE_NONE },
                shoeColour = if (!p.canClothes || r.nextFloat() < 0.5f) -1 else r.nextInt(LookPalette.cloth.size),
                topGarment = topGarment, bottomGarment = bottomGarment, shoeGarment = shoeGarment)
        }
    }
}
