// Where the fisherman's gear lies in every boat you can own, low down inside it, and where you walk and stand to fish:
// in the boat's own frame (metres, x to the bow, y to port, z up from the waterline). Read off each hull's own mesh from
// above; the logic tests lay every piece on that mesh again and check that nothing floats, sinks in or overlaps.
package com.blazebaal.venice.core

class FishDeck(
    /** the floor you stand on to fish */ val floor: Float,
    /** the feet while fishing (you face the water to port) */ val sx: Float, val sy: Float,
    /** the way from the wheel to there: x, y, z ... */ val path: FloatArray,
    /** the rod at rest: its reel seat, then its tip */ val rod: FloatArray,
    /** each x, y, z (what it stands on), turn (rad) */ val ice: FloatArray, val bucket: FloatArray, val bait: FloatArray, val coil: FloatArray,
    /** the landing net: x, y, z, turn, roll (it leans on its edge against the side, or lies flat) */ val net: FloatArray) {
    companion object {
        private const val H = 1.5708f
        private fun f(vararg v: Float) = v
        private val decks = mapOf(
            "starter" to FishDeck(0.05f, -1.73f, 0.42f, f(-0.80f, 0.40f, 0.05f, -1.02f, 0.53f, 0.05f, -1.48f, 0.48f, 0.05f),
                f(-1.47f, 0.65f, 0.17f, 0.97f, 0.50f, 0.62f), f(-1.74f, -0.42f, 0.05f, H), f(0.32f, -0.52f, 0.05f, 0.4f), f(-2.13f, 0.55f, 0.364f, H), f(-0.66f, -0.56f, 0.05f, 0f), f(-2.25f, -0.20f, 0.375f, -H, 0f)),
            "adriatic" to FishDeck(0.30f, 1.00f, 0.38f, f(-0.16f, 0.56f, 0.30f, 0.72f, 0.53f, 0.30f),
                f(0.75f, 0.73f, 0.42f, -1.72f, 0.80f, 0.98f), f(0.98f, -0.36f, 0.30f, 0f), f(0.35f, -0.52f, 0.30f, 0.4f), f(1.20f, 0.02f, 0.30f, 0f), f(-0.15f, -0.62f, 0.30f, 0f), f(0.02f, 0.81f, 0.54f, 3.1416f, H)),
            "albatro" to FishDeck(0.88f, -2.10f, 0.52f, f(-0.45f, 0.0f, 0.30f, -1.15f, 0.08f, 0.89f),
                f(-1.80f, 0.86f, 1.00f, -4.34f, 0.80f, 1.02f), f(-2.05f, -0.40f, 0.89f, 0f), f(-2.60f, 0.02f, 0.89f, 0.4f), f(-1.75f, 0.02f, 0.89f, 0f), f(-2.75f, -0.45f, 0.89f, 0f), f(-3.05f, 0.55f, 0.895f, 3.1416f, 0f)),
            "asmarine" to FishDeck(0.73f, 1.05f, 0.42f, f(-0.28f, 0.62f, 0.73f, 0.70f, 0.58f, 0.73f),
                f(0.72f, 0.72f, 0.84f, -1.78f, 0.74f, 1.34f), f(0.95f, -0.32f, 0.73f, 0f), f(0.30f, -0.50f, 0.73f, 0.4f), f(1.22f, 0.02f, 0.73f, 0f), f(-0.35f, -0.55f, 0.73f, 0f), f(0.00f, 0.86f, 0.735f, 3.1416f, 0f)),
            "barchino" to FishDeck(0.06f, -0.85f, 0.14f, f(-1.60f, 0.10f, 0.06f, -1.25f, 0.10f, 0.06f),
                f(-1.25f, 0.66f, 0.48f, 1.20f, 0.40f, 0.82f), f(-0.29f, 0f, 0.06f, H), f(-1.42f, -0.22f, 0.06f, 0.4f), f(-0.95f, -0.61f, 0.36f, 0f), f(-0.62f, -0.61f, 0.36f, 0f), f(-0.35f, 0.75f, 0.62f, 0f, H)),
            "cofano" to FishDeck(0.12f, -1.25f, 0.42f, f(-0.05f, 0.60f, 0.12f, -0.75f, 0.60f, 0.12f),
                f(-1.10f, 0.74f, 0.24f, 1.36f, 0.58f, 0.86f), f(-1.28f, -0.42f, 0.12f, 0f), f(-0.77f, -0.55f, 0.12f, 0.4f), f(-0.98f, 0.00f, 0.12f, 0f), f(-0.40f, -0.62f, 0.12f, 0f), f(-0.10f, 0.83f, 0.36f, 0f, H)),
            "keylargo" to FishDeck(0.22f, 1.12f, 0.50f, f(-0.18f, -0.35f, 0.22f, -0.15f, 0.40f, 0.22f, 0.60f, 0.57f, 0.22f),
                f(0.85f, 0.95f, 0.34f, -1.66f, 0.94f, 0.86f), f(0.55f, 0.15f, 0.22f, 0f), f(1.12f, -0.52f, 0.22f, 0.4f), f(1.17f, 0.03f, 0.22f, 0f), f(1.10f, -0.22f, 0.22f, 0f), f(0.35f, 1.03f, 0.46f, 3.1416f, H)),
            "montauk" to FishDeck(0.30f, 1.00f, 0.30f, f(-0.38f, 0.60f, 0.30f, 0.60f, 0.58f, 0.30f),
                f(0.55f, 0.69f, 0.44f, -1.99f, 0.80f, 0.84f), f(0.98f, -0.30f, 0.30f, 0f), f(0.30f, -0.50f, 0.30f, 0.4f), f(1.32f, 0.03f, 0.30f, 0f), f(-0.30f, -0.60f, 0.30f, 0f), f(0.00f, 0.82f, 0.54f, 3.1416f, H)),
            "selemar" to FishDeck(0.26f, 1.02f, 0.225f, f(-0.08f, 0.56f, 0.26f, 0.66f, 0.49f, 0.26f),
                f(0.62f, 0.62f, 0.40f, -1.88f, 0.86f, 0.92f), f(0.99f, -0.33f, 0.26f, 0f), f(0.35f, -0.52f, 0.26f, 0.4f), f(1.20f, -0.045f, 0.26f, 0f), f(-0.35f, -0.70f, 0.26f, 0f), f(-0.02f, 0.88f, 0.50f, 3.1416f, H)),
            "shadow" to FishDeck(0.25f, -1.12f, 0.46f, f(0.02f, -0.10f, 0.25f, -0.35f, 0.02f, 0.25f, -0.85f, 0.15f, 0.25f),
                f(-0.75f, 0.83f, 0.50f, -3.20f, 0.80f, 1.14f), f(-0.98f, -0.56f, 0.25f, 0f), f(-1.50f, -0.62f, 0.25f, 0.4f), f(-1.00f, 0.00f, 0.25f, 0f), f(-0.70f, 0.00f, 0.25f, H), f(-0.70f, 0.90f, 0.49f, 0f, H)),
            "topa" to FishDeck(0.07f, 0.22f, 0.32f, f(-0.45f, -0.10f, 0.07f, -0.30f, 0.20f, 0.07f),
                f(0.35f, 0.74f, 0.64f, -2.20f, 0.72f, 0.70f), f(0.56f, -0.32f, 0.07f, 0f), f(-0.92f, 0.10f, 0.07f, 0.4f), f(0.62f, 0.05f, 0.07f, 0f), f(-1.30f, 0.05f, 0.07f, 0f), f(1.42f, 0.35f, 0.525f, 0f, 0f)),
            "topetta" to FishDeck(0.09f, -1.22f, 0.16f, f(-1.55f, 0.10f, 0.09f),
                f(-1.40f, 0.54f, 0.50f, 1.12f, 0.40f, 0.66f), f(-1.12f, -0.34f, 0.09f, 0f), f(-0.25f, 0.25f, 0.09f, 0.4f), f(-1.53f, -0.18f, 0.09f, H), f(-0.72f, -0.22f, 0.36f, H), f(0.00f, 0.63f, 0.40f, 0f, H)),
        )
        val ids get() = decks.keys
        /** the side you go ashore over, where you fish from: the hull's half width, the gunwale you step on (its y, its z) */
        private val sides = mapOf("starter" to f(0.92f, 0.76f, 0.41f), "adriatic" to f(1.10f, 0.96f, 0.86f), "albatro" to f(1.13f, 1.00f, 0.88f), "asmarine" to f(1.12f, 0.86f, 0.73f), "barchino" to f(0.89f, 0.76f, 0.68f), "cofano" to f(1.10f, 0.96f, 0.69f),
            "keylargo" to f(1.32f, 1.11f, 0.85f), "montauk" to f(1.08f, 0.81f, 0.77f), "selemar" to f(1.17f, 0.76f, 0.83f), "shadow" to f(1.15f, 1.00f, 0.81f), "topa" to f(1.06f, 0.90f, 0.70f), "topetta" to f(0.91f, 0.65f, 0.53f))
        fun side(id: String): FloatArray = sides[id] ?: sides.getValue("starter")
        /** the fish finder's foot: on the console beside the instruments; the tiller boats carry it on a thwart */
        private val dashes = mapOf("starter" to f(-0.03f, 0.13f, 0.76f), "adriatic" to f(0.33f, 0.17f, 1.272f), "albatro" to f(0.72f, 0.02f, 0.92f), "asmarine" to f(0.68f, 0.17f, 1.605f), "barchino" to f(-1.22f, -0.60f, 0.35f), "cofano" to f(0.36f, 0.17f, 0.905f),
            "keylargo" to f(0.70f, -0.24f, 1.255f), "montauk" to f(0.12f, 0.17f, 1.262f), "selemar" to f(0.36f, 0.17f, 1.172f), "shadow" to f(0.52f, -0.32f, 1.075f), "topa" to f(0.18f, -0.40f, 0.855f), "topetta" to f(-0.72f, 0.30f, 0.36f))
        fun dash(id: String): FloatArray = dashes[id] ?: dashes.getValue("starter")
        /** where the picture of the cast and of the wait is taken from: how far behind you, how far to your right, how high over the floor (m): clear of canopy, console and arch in every boat (the tests look) */
        private val views = mapOf<String, FloatArray>()
        private val VIEW = f(2.15f, 0.95f, 1.86f)
        fun view(id: String): FloatArray = views[id] ?: VIEW
        /** by the boat's id (core/BoatModels); an unknown one is fished from as the starter */
        fun of(id: String): FishDeck = decks[id] ?: decks.getValue("starter")
        /** half the length and half the width of each thing on the floor, and how high it is (they are what the tests lay down) */
        val ICE = f(0.305f, 0.172f, 0.30f); val BUCKET = f(0.155f, 0.155f, 0.30f); val BAIT = f(0.138f, 0.097f, 0.065f); val COIL = f(0.125f, 0.080f, 0.055f)
    }
}
