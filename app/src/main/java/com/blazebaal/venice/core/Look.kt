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
) {
    fun encode(): String = listOf("L1", preset, q(skin), hair, eyes, top, bottom, q(height), q(build), faceA, faceB, q(faceMix)).joinToString(".")
    val p get() = Presets.byId(preset)
    /** the face weights to apply (morph name -> weight); empty for a preset's own face */
    fun faceWeights(): Map<String, Float> {
        if (!p.metahuman) return emptyMap()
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
                if (t[0] != "L1") return Look()
                fun f(i: Int) = t[i].toInt() / 1000f
                val id = Presets.byId(t[1]).id
                val fa = t.getOrElse(9) { "" }.let { x -> if (Presets.faces.any { it.id == x }) x else "" }
                val fb = t.getOrElse(10) { "" }.let { x -> if (Presets.faces.any { it.id == x }) x else "" }
                Look(id, f(2).coerceIn(-1f, 1f), t[3].toInt().coerceIn(-1, LookPalette.hair.size - 1), t[4].toInt().coerceIn(-1, LookPalette.eyes.size - 1),
                    t[5].toInt().coerceIn(-1, LookPalette.cloth.size - 1), t[6].toInt().coerceIn(-1, LookPalette.cloth.size - 1),
                    f(7).coerceIn(0.92f, 1.08f), f(8).coerceIn(-1f, 1f), fa, fb, f(11).coerceIn(0f, 1f))
            } catch (e: Exception) { Look() }
        }
        /** a believable random person */
        fun random(r: java.util.Random): Look {
            val p = Presets.all[r.nextInt(Presets.all.size)]
            val faces = Presets.faces
            return Look(p.id,
                skin = if (r.nextFloat() < 0.4f) -1f else r.nextFloat(),
                hair = if (r.nextFloat() < 0.35f) -1 else r.nextInt(12),
                eyes = if (!p.canEyes || r.nextFloat() < 0.3f) -1 else r.nextInt(LookPalette.eyes.size),
                top = if (!p.canClothes) -1 else r.nextInt(LookPalette.cloth.size),
                bottom = if (!p.canClothes) -1 else r.nextInt(LookPalette.cloth.size),
                height = 0.95f + r.nextFloat() * 0.1f, build = (r.nextFloat() - 0.5f) * 1.2f,
                faceA = if (p.metahuman) faces[r.nextInt(faces.size)].id else "",
                faceB = if (p.metahuman) faces[r.nextInt(faces.size)].id else "",
                faceMix = if (p.metahuman) r.nextFloat() else 0f)
        }
    }
}
