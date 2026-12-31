// How the officers' weapons look beyond their shape: the finishes, what one sees through each sight, the keys for what is fitted, as assets/jobs/gun/custom.json says.
// And where a finish lies on the metal (the same numbers as tools/blender/guns/Fucili.jpg was made with). Pure: jobs/Armory keeps which is yours, render/GunPaint paints.
package com.blazebaal.venice.core

object GunLook {
    class Skin(val id: String, val name: String, val price: Int, val rank: Int, /** "" as it came */ val file: String) { /** as it is kept among what you own */ val own get() = "skin_$id" }
    class Sight(val id: String, val file: String, val zoom: Float, val steps: FloatArray, /** ms until it is at the eye */ val ads: Int)
    class Key(val id: String, val name: String, val file: String, val on: Set<String>, val action: String) { /** its place on the HUD (core/HudItems) */ val hud = id.replace('_', '-') }
    val FACTORY = Skin("factory", "Ordinanza", 0, 0, "")
    @Volatile var skins: List<Skin> = listOf(FACTORY); private set
    @Volatile var sights: Map<String, Sight> = emptyMap(); private set
    @Volatile var keys: List<Key> = emptyList(); private set
    fun skin(id: String?) = skins.firstOrNull { it.id == id } ?: skins[0]
    fun read(text: String) {
        val o = Json(text).value() as? Map<*, *> ?: return
        fun l(k: String) = (o[k] as? List<*>)?.mapNotNull { it as? Map<*, *> } ?: emptyList()
        fun s(m: Map<*, *>, k: String) = m[k] as? String ?: ""
        fun n(m: Map<*, *>, k: String) = (m[k] as? Double)?.toFloat() ?: 0f
        // (its pictures come as PNG and are kept as WebP: a fifth of the room, tools/limits)
        fun pic(m: Map<*, *>) = s(m, "file").replace(".png", ".webp")
        l("skins").map { Skin(s(it, "id"), s(it, "name"), n(it, "price").toInt(), n(it, "rank").toInt().coerceIn(0, 9), pic(it)) }.filter { it.id.isNotEmpty() }.let { if (it.isNotEmpty()) skins = it }
        sights = l("sights").map { m -> Sight(s(m, "id"), pic(m), n(m, "zoom").coerceIn(1f, 12f), ((m["steps"] as? List<*>)?.mapNotNull { (it as? Double)?.toFloat() } ?: emptyList()).filter { it >= 1f }.toFloatArray().ifEmpty1(), n(m, "adsMs").toInt().coerceIn(60, 900)) }.associateBy { it.id }.ifEmpty { sights }
        keys = l("buttons").map { m -> Key(s(m, "id"), s(m, "name"), pic(m), (m["for"] as? List<*>)?.mapNotNull { it as? String }?.toSet() ?: emptySet(), s(m, "action")) }.ifEmpty { keys }
    }
    private fun FloatArray.ifEmpty1() = if (isEmpty()) floatArrayOf(1f) else this
    /** the picture's place at a point of the weapon (bind coordinates, m): u, v from its top; one picture is 24 cm */
    fun at(arm: Arm, x: Float, y: Float, z: Float) = floatArrayOf((x + 0.35f * y) / SIZE, (-z + 0.35f * y + offset(arm)) / SIZE)
    const val SIZE = 0.24f; /** the main motif on the receiver */ fun offset(arm: Arm) = if (arm.long) 0.032f else 0f
    /** a face that takes the finish: neither bright steel, nor rubber, nor a lens. [style] and [red] as the mesh has them (floats 8 and 9 of a corner) */
    fun painted(style: Float, red: Float) = red >= 0.031f && red <= 0.15f && style > -1.85f

    /** just enough of JSON for that file */
    private class Json(val t: String) { var i = 0
        private fun skip() { while (i < t.length && (t[i].isWhitespace() || t[i] == ',' || t[i] == ':')) i++ }
        fun value(): Any? { skip(); if (i >= t.length) return null
            when (val c = t[i]) {
                '{' -> { i++; val m = LinkedHashMap<String, Any?>(); while (true) { skip(); if (i >= t.length || t[i] == '}') { i++; return m }; val k = value() as? String ?: return m; m[k] = value() } }
                '[' -> { i++; val l = ArrayList<Any?>(); while (true) { skip(); if (i >= t.length || t[i] == ']') { i++; return l }; l.add(value()) } }
                '"' -> { val b = StringBuilder(); i++; while (i < t.length && t[i] != '"') { if (t[i] == '\\' && i + 1 < t.length) { i++; if (t[i] == 'u' && i + 4 < t.length) { b.append(t.substring(i + 1, i + 5).toInt(16).toChar()); i += 4 } else b.append(when (t[i]) { 'n' -> '\n'; 't' -> '\t'; else -> t[i] }) } else b.append(t[i]); i++ }; i++; return b.toString() }
                else -> { val a = i; while (i < t.length && t[i] !in ",]} \n\r\t") i++; if (i == a) { i++; return null }; val w = t.substring(a, i); return if (w == "true") true else if (w == "false") false else if (c == '-' || c.isDigit()) w.toDoubleOrNull() else null } } }
    }
}
