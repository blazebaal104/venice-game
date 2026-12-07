package editor

/** A Minecraft-spectator style head: a cube (1 unit, centred) facing +X, with eyes; vertex colours (pos + rgba) that
 *  the participant's colour tints. */
object Heads {
    private var cache: FloatArray? = null
    fun mesh(): FloatArray = cache ?: build().also { cache = it }

    private fun build(): FloatArray {
        val v = ArrayList<Float>()
        fun quad(a: FloatArray, b: FloatArray, c: FloatArray, d: FloatArray, col: FloatArray) {
            for (p in listOf(a, b, c, a, c, d)) { v.add(p[0]); v.add(p[1]); v.add(p[2]); v.add(col[0]); v.add(col[1]); v.add(col[2]); v.add(col[3]) }
        }
        val h = 0.5f
        fun P(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)
        val side = floatArrayOf(0.8f, 0.8f, 0.8f, 1f); val top = floatArrayOf(1f, 1f, 1f, 1f); val face = floatArrayOf(0.92f, 0.92f, 0.92f, 1f)
        val bottom = floatArrayOf(0.55f, 0.55f, 0.55f, 1f); val eye = floatArrayOf(0.02f, 0.02f, 0.03f, 1f); val white = floatArrayOf(1.6f, 1.6f, 1.6f, 1f)
        quad(P(h, -h, -h), P(h, h, -h), P(h, h, h), P(h, -h, h), face)            // front (+X)
        quad(P(-h, h, -h), P(-h, -h, -h), P(-h, -h, h), P(-h, h, h), side)        // back
        quad(P(-h, -h, -h), P(h, -h, -h), P(h, -h, h), P(-h, -h, h), side)        // right (-Y)
        quad(P(h, h, -h), P(-h, h, -h), P(-h, h, h), P(h, h, h), side)            // left (+Y)
        quad(P(-h, -h, h), P(h, -h, h), P(h, h, h), P(-h, h, h), top)
        quad(P(-h, h, -h), P(h, h, -h), P(h, -h, -h), P(-h, -h, -h), bottom)
        // eyes: just in front of the face
        val x = h + 0.01f
        for (s in floatArrayOf(-1f, 1f)) {
            val y0 = s * 0.12f; val y1 = s * 0.32f
            quad(P(x, minOf(y0, y1), 0.02f), P(x, maxOf(y0, y1), 0.02f), P(x, maxOf(y0, y1), 0.2f), P(x, minOf(y0, y1), 0.2f), white)
            val pa = s * 0.17f; val pb = s * 0.27f
            quad(P(x + 0.005f, minOf(pa, pb), 0.03f), P(x + 0.005f, maxOf(pa, pb), 0.03f), P(x + 0.005f, maxOf(pa, pb), 0.15f), P(x + 0.005f, minOf(pa, pb), 0.15f), eye)
        }
        // mouth
        quad(P(x, -0.15f, -0.22f), P(x, 0.15f, -0.22f), P(x, 0.15f, -0.16f), P(x, -0.15f, -0.16f), eye)
        return v.toFloatArray()
    }
}
