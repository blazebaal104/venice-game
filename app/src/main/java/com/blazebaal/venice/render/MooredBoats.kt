// Boats tied up along the fondamenta (core/Moorings, core/BoatCatalog): placed per map tile around the camera,
// drawn as the shared hull of their type + their own merged parts, repainted through the generic shader's paint
// slots. They ride the waves at their lines, collide (core/Obstacles.moored) and sound like what they're made of.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import java.io.DataInputStream
import java.util.zip.InflaterInputStream
import kotlin.math.*

class MooredBoats(private val ctx: Context, private val world: WorldMap) {
    val catalog: BoatCatalog = try { BoatCatalog(ctx.assets.open("boats/catalog.txt").bufferedReader().readLines()) } catch (e: Exception) { BoatCatalog(emptyList()) }
    init { if (BoatLayout.models.isEmpty()) try { BoatLayout.load(ctx.assets.open("boats/layout.txt").bufferedReader().readLines()) } catch (e: Exception) { android.util.Log.e("Venice", "boat layout", e) } }
    /** wheels, motors, tillers, oars: what moves */ private val movers = BoatMovers { n -> try { FleetBake.readMesh(ctx.assets.open("boats/parts/$n.mesh")) } catch (e: Exception) { null } }
    /** parts as numbers, for the kits they are merged into: the last ones used, [keep] floats at most (every part of every boat ever met used to stay) */
    private class Parts(val keep: Int) { private val m = LinkedHashMap<String, FloatArray>(64, .75f, true); private var n = 0
        @Synchronized operator fun get(k: String): FloatArray? = m[k]
        @Synchronized operator fun set(k: String, d: FloatArray) { m.put(k, d)?.let { n -= it.size }; n += d.size; val it = m.entries.iterator(); while (n > keep && m.size > 1) { val e = it.next(); if (e.key == k) continue; n -= e.value.size; it.remove() } }
        @Synchronized fun remove(k: String): FloatArray? = m.remove(k)?.also { n -= it.size }
        @Synchronized fun clear() { m.clear(); n = 0 } }
    private val partData = Parts(4_000_000)
    // ---- hulls and kits are read, merged and welded on this worker (30-100 ms each on a phone: they stopped the game
    // whenever a new kind of boat came near); the render thread uploads one a frame. Until then the boat shows its light
    // version, which it does further away anyway
    private class Made(val done: (Mesh?) -> Unit, val data: LmModel.Welded?)
    private val worker = java.util.concurrent.ThreadPoolExecutor(1, 1, 5, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.LinkedBlockingQueue()) { r ->
        Thread(r, "boat-loader").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 2 } }.apply { allowCoreThreadTimeOut(true) }
    private val made = java.util.concurrent.ConcurrentLinkedQueue<Made>()
    private val asked = HashSet<String>()
    private fun ask(key: String, read: () -> FloatArray?, done: (Mesh?) -> Unit) {
        if (!asked.add(key)) return
        worker.execute {
            val d = try { read()?.takeIf { it.size >= 36 }?.let { LmModel.Welded(it, true) } } catch (e: Throwable) { android.util.Log.e("Venice", "boat $key", e); null }
            made.add(Made({ asked.remove(key); done(it) }, d))
        }
    }
    private var going: Made? = null; private var half: Mesh? = null; private var sent = 0
    /** one step a frame: the room for a mesh, or a quarter of a megabyte of it. A whole boat at once (its corners put in a row one by one, too) was a frame of its own */
    private fun uploadMade() {
        val m = going ?: made.poll() ?: return; val d = m.data; if (d == null) { m.done(null); return }
        val q = half; if (q == null) { going = m; sent = 0; half = Mesh(null, d.count, d.stride, packedNormals = d.packed, tenBit = true, indexed = d.index != null, verts = d.verts); return }
        val ix = d.index
        if (sent < d.floats) { val n = min(65520, d.floats - sent); q.fill(d.buf, sent, n); sent += n; if (sent < d.floats) return }
        val at = sent - d.floats; if (ix != null && at < ix.size) { val n = min(65536, ix.size - at); q.fillIndex(ix, at, n); sent += n; if (at + n < ix.size) return }
        going = null; half = null; m.done(q)
    }
    private val hulls = HashMap<String, Mesh?>()
    private val hullLods = HashMap<String, Mesh?>()
    private val covers = HashMap<String, Mesh?>()
    /** merged parts per variant (LRU: only the variants around the camera stay on the GPU) */
    private val kits = object : LinkedHashMap<Int, Mesh>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, Mesh>): Boolean { if (size > MAX_KITS) { e.value.release(); return true }; return false }
    }
    /** boats under way driven by NPCs (core/NpcBoats): x, y, heading, variant, speed. Drawn with the same hulls,
     *  without their mooring lines and fenders, the outboard down */
    @Volatile var traffic: List<FloatArray> = emptyList()
    /** the NPC ids of traffic, same order (for the damage that has to follow a boat under way) */
    @Volatile var trafficIds: List<Int> = emptyList()

    /** a boat of the traffic drawn by somebody else (the police's suspect): only its wake, its lights and its box are the traffic's */
    @Volatile var hiddenId = -1

    // ---- damage done to other boats: up to 6 marks each, in the boat's own coordinates (metres, waterline z = 0),
    // drawn by the same per-pixel dent shading as the player's boat (crumpled hollow, creases, scratched paint)
    private class Damage { val m = FloatArray(6 * 8); var n = 0 }
    private val damage = HashMap<Long, Damage>()
    private val dentA = FloatArray(6 * 4); private val dentB = FloatArray(6 * 4); private val invModel = FloatArray(16)
    private fun keyOf(b: FloatArray, id: Int): Long = if (id >= 0) (1L shl 40) or id.toLong() else ((b[0] * 2f).roundToLong() shl 20) xor (b[1] * 2f).roundToLong()
    /** The player hit a boat at world (wx, wy) going `speed` m/s; `along` +-1 is the way the scratches trail. The boat
     *  nearest the point gets a mark where it was hit: a scratch for a knock, a dent (deeper with the speed) for a crash */
    fun hit(wx: Float, wy: Float, speed: Float, along: Float) {
        var best: FloatArray? = null; var bestId = -1; var bestD = 1e9f
        val mv = traffic; val ids = trafficIds
        for (bi in 0 until near.size + mv.size) {
            val b = if (bi < near.size) near[bi] else mv[bi - near.size]
            val v = catalog.variants.getOrNull(b[3].toInt()) ?: continue
            val d = hypot(b[0] - wx, b[1] - wy) - v.len * 0.5f
            if (d < bestD) { bestD = d; best = b; bestId = if (bi < near.size) -1 else ids.getOrElse(bi - near.size) { -1 } }
        }
        val b = best ?: return
        if (bestD > 2.5f) return
        val v = catalog.variants.getOrNull(b[3].toInt()) ?: return
        val c = cos(b[2]); val sn = sin(b[2])
        val dx = wx - b[0]; val dy = wy - b[1]
        val lx = (c * dx + sn * dy).coerceIn(-v.len * 0.48f, v.len * 0.48f)
        val ly = (-sn * dx + c * dy).let { if (it >= 0f) v.beam * 0.5f else -v.beam * 0.5f }
        if (bestId >= 0) rides[same(bestId)]?.also { if (speed > 1.5f) it.struck = true }?.knock(if (ly >= 0f) 1f else -1f, speed, lx / (v.len * 0.5f))
        val dmg = damage.getOrPut(keyOf(b, same(bestId))) { Damage() }
        val k = if (dmg.n < 6) dmg.n++ else { System.arraycopy(dmg.m, 8, dmg.m, 0, 5 * 8); 5 }
        val depth = if (speed > 5f) min(0.14f, 0.03f + speed * 0.008f) else 0.012f
        val o = k * 8
        dmg.m[o] = lx; dmg.m[o + 1] = ly; dmg.m[o + 2] = 0.35f; dmg.m[o + 3] = if (depth > 0.03f) 0.25f + depth * 1.8f else 0f
        dmg.m[o + 4] = depth; dmg.m[o + 5] = (lx * 13.1f + ly * 7.7f + k) % 6.283f; dmg.m[o + 6] = 0.4f + depth * 4f + speed * 0.06f; dmg.m[o + 7] = along
        if (damage.size > 120) damage.remove(damage.keys.first())
    }
    private var dentSet = false
    /** world -> boat of the matrix in [model] (turned, moved, maybe stretched along its axes): its planks' grain is read in it */
    private val boatInv = FloatArray(16)
    private fun grain(p: Program, on: Boolean) {
        boatInv.fill(0f)
        if (on) {
            for (i in 0 until 3) {
                val o = i * 4; val a = model[o]; val b = model[o + 1]; val c = model[o + 2]; val k = 1f / max(a * a + b * b + c * c, 1e-6f)
                boatInv[i] = a * k; boatInv[4 + i] = b * k; boatInv[8 + i] = c * k; boatInv[12 + i] = -(a * model[12] + b * model[13] + c * model[14]) * k
            }
            boatInv[15] = 1f
        }
        p.mat4("uBoatInv", boatInv)
    }
    /** the damage setting (set by the game; the map editor shares this class and has no settings) */
    @Volatile var damageOn = true
    private fun dentUniforms(p: Program, b: FloatArray, id: Int) {
        val dmg = if (damage.isEmpty() || !damageOn) null else damage[keyOf(b, id)]
        if (dmg == null || dmg.n == 0) { if (dentSet) { p.i("uDentN", 0); dentSet = false }; return }
        for (k in 0 until dmg.n) for (j in 0 until 4) { dentA[k * 4 + j] = dmg.m[k * 8 + j]; dentB[k * 4 + j] = dmg.m[k * 8 + 4 + j] }
        p.i("uDentN", dmg.n); glUniform4fv(p.loc("uDent"), dmg.n, dentA, 0); glUniform4fv(p.loc("uDentB"), dmg.n, dentB, 0)
        val inv = Mat4.invert(model); System.arraycopy(inv, 0, invModel, 0, 16); p.mat4("uDentInv", invModel)
        dentSet = true
    }
    private val movingKits = object : LinkedHashMap<Int, Mesh>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, Mesh>): Boolean { if (size > 24) { e.value.release(); return true }; return false }
    }
    private fun movingKit(v: BoatCatalog.Variant): Mesh? {
        movingKits[v.id]?.let { return it }
        val d = movingData(v)
        if (d.isEmpty()) return null
        return Mesh(d).also { movingKits[v.id] = it }
    }
    private fun movingData(v: BoatCatalog.Variant): FloatArray {
        // what moves is drawn on its own (BoatMovers): motors, propellers, wheel, throttle, tiller and its rudder
        val own = BoatLayout.of(v.model) != null; val parts = v.parts.filter { !it.name.startsWith("line_") && !it.name.startsWith("fender_") && !it.name.startsWith("cover_") && !it.name.startsWith("ob_") && !(own && BoatMovers.moves(it.name, v.model)) }
        return BoatCatalog.mergeParts(BoatCatalog.Variant(v.id, v.base, v.len, v.beam, v.material, v.propulsion, v.hp, v.paint, parts, v.model), { data(it) }) + (if (v.parts.any { it.name == "console" }) FloatArray(0) else movers.stools(v.model))
    }
    // ---- the player's own taxi during a shift: the NPC taxis' hull and parts, but the wood a good deal darker, a yellow
    // stripe, its own registration and no fenders. Drawn like a boat under way (core/Jobs gives its upgrades)
    private var mine: BoatCatalog.Variant? = null
    /** the model matrix of the taxi as last drawn (boat frame -> world) */
    var taxiPhysics: Boat? = null
    /** how far your wheel is turned, and the other player's being drawn (rad) */ var playerWheel = 0f; var otherWheel = 0f
    val playerModel = FloatArray(16)
    private val playerPose = FloatArray(6)
    /** what the player is driving: the taxi, or a job's boat by its catalogue model (drawn in its own paint) */
    @Volatile var playerVehicle = "taxi"
    private val vehicles = HashMap<String, BoatCatalog.Variant?>()
    private fun playerVariant() = if (playerVehicle == "taxi") mineVariant() else vehicles.getOrPut(playerVehicle) { catalog.variants.firstOrNull { it.model == playerVehicle } }
    private fun mineVariant(): BoatCatalog.Variant? {
        mine?.let { return it }
        val base = catalog.variants.firstOrNull { it.base == "taxi" && it.model == "taxi" } ?: return null
        val pt = base.paint.copyOf()
        // topsides: the same wood, darker; the stripe: taxi yellow; the interior a deep green leather-look
        pt[1] = 0.24f; pt[2] = 0.105f; pt[3] = 0.04f
        pt[4] = -1.2f; pt[5] = 0.95f; pt[6] = 0.70f; pt[7] = 0.08f
        val parts = base.parts.filter { !it.name.startsWith("fender_") }.map {
            if (it.name.startsWith("reg_VE_")) BoatCatalog.Part("reg_VE_37737_A", it.x, it.y, it.z, it.yaw, it.pitch) else it }
        return BoatCatalog.Variant(9001, base.base, base.len, base.beam, base.material, base.propulsion, 420f, pt, parts, base.model).also { mine = it }
    }
    // ---- the upgrades you can see: the player's hull is its own copy of the taxi's, with six of its materials turned
    // into paint slots the game sets from jobs/Jobs (render can't see Jobs: the map editor builds this file too)
    /** slot colours (code, r, g, b) x 6: 0 bottom paint, 1 topsides, 2 cabin wood, 3 cabin sole, 4 the drive leg
     *  under the stern (the engine's colour), 5 the cabin windows. Start as the hull was modelled. */
    val playerPaint = floatArrayOf(-1.65f, 0.9f, 0.9f, 0.87f, -1.85f, 0.56f, 0.22f, 0.07f, -1.85f, 0.6f, 0.24f, 0.08f,
        -1.75f, 0.92f, 0.92f, 0.89f, -1.7f, 0.03f, 0.03f, 0.03f, -1.95f, 0.01f, 0.02f, 0.02f)
    /** the hull ladder's fenders hung over the side */
    @Volatile var playerFenders = false
    /** the materials of hull_taxi as modelled (code, r, g, b) that take the six colours above (the shader swaps them:
     *  no second copy of the 18 MB hull in memory) */
    private val recolorFrom = floatArrayOf(-1.65f, 0.9f, 0.9f, 0.87f, -1.85f, 0.56f, 0.22f, 0.07f, -1.85f, 0.6f, 0.24f, 0.08f,
        -1.75f, 0.92f, 0.92f, 0.89f, -1.7f, 0.03f, 0.03f, 0.03f, -1.95f, 0.01f, 0.02f, 0.02f)
    private var fenderKit: Mesh? = null; private var fenderTried = false
    // ---- the city's taxis, each its own: the hull's woods, varnish, bottom paint, engine leg and cabin sole picked per
    // boat (seeded by its variant), and its length stretched a few per cent either way
    private val taxiPalettes = HashMap<Int, FloatArray>()
    // Match the visible drive, including the individual taxi stretch and lowered outboard.
    fun propDistance(v: BoatCatalog.Variant, id: Int): Float {
        if (v.model == "taxi") return WakeWaves.TAXI * taxiStretch(id * 131 + v.id)
        val motor = v.parts.firstOrNull { it.name.startsWith("ob_") } ?: return v.len * 0.5f
        val scale = 0.55f + 0.45f * min(1f, ln(1f + v.hp/2.5f) / ln(81f))
        return -motor.x + 0.68f * scale - 0.05f
    }

    private fun taxiStretch(id: Int): Float = 0.93f + 0.13f * (((id * 2654435761L) ushr 7) % 1000L).toFloat() / 1000f
    private fun taxiRecolor(p: Program, id: Int, on: Boolean) {
        if (!on) { p.f("uRecolor", 0f); return }
        if (taxiPalettes.size > 3000) taxiPalettes.clear()
        val pal = taxiPalettes.getOrPut(id) {
            val r = java.util.Random(id * 7919L + 17L)
            val woods = arrayOf(floatArrayOf(0.56f, 0.22f, 0.07f), floatArrayOf(0.66f, 0.33f, 0.12f), floatArrayOf(0.45f, 0.16f, 0.06f),
                floatArrayOf(0.72f, 0.46f, 0.22f), floatArrayOf(0.38f, 0.13f, 0.05f), floatArrayOf(0.62f, 0.28f, 0.10f), floatArrayOf(0.52f, 0.30f, 0.16f))
            val bottoms = arrayOf(floatArrayOf(-1.65f, 0.9f, 0.9f, 0.87f), floatArrayOf(-1.7f, 0.08f, 0.12f, 0.26f), floatArrayOf(-1.7f, 0.5f, 0.07f, 0.06f),
                floatArrayOf(-1.7f, 0.05f, 0.28f, 0.14f), floatArrayOf(-1.65f, 0.05f, 0.05f, 0.06f), floatArrayOf(-1.65f, 0.9f, 0.9f, 0.87f))
            val legs = arrayOf(floatArrayOf(-1.7f, 0.03f, 0.03f, 0.03f), floatArrayOf(-1.8f, 0.36f, 0.37f, 0.4f), floatArrayOf(-1.85f, 0.85f, 0.86f, 0.88f), floatArrayOf(-1.8f, 0.5f, 0.07f, 0.06f))
            val fin = floatArrayOf(-1.8f, -1.86f, -1.92f, -1.96f)[r.nextInt(4)]
            val top = woods[r.nextInt(woods.size)]; val cab = if (r.nextInt(3) == 0) top else woods[r.nextInt(woods.size)]
            val b = bottoms[r.nextInt(bottoms.size)]; val l = legs[r.nextInt(legs.size)]
            val sole = if (r.nextBoolean()) floatArrayOf(26f, 0.62f, 0.40f, 0.18f) else floatArrayOf(-1.75f, 0.92f, 0.92f, 0.89f)
            floatArrayOf(b[0], b[1], b[2], b[3], fin, top[0], top[1], top[2], fin, cab[0], cab[1], cab[2],
                sole[0], sole[1], sole[2], sole[3], l[0], l[1], l[2], l[3], -1.95f, 0.01f, 0.02f, 0.02f)
        }
        glUniform4fv(p.loc("uPaint"), 6, pal, 0); glUniform4fv(p.loc("uRecolorFrom"), 6, recolorFrom, 0); p.f("uRecolor", 1f)
    }
    private fun fenders(): Mesh? {
        if (fenderTried) return fenderKit
        fenderTried = true
        val base = catalog.variants.firstOrNull { it.base == "taxi" && it.model == "taxi" } ?: return null
        // three a side: the moored boat has them towards its quay only
        val fs = base.parts.filter { it.name.startsWith("fender_") }.flatMap { listOf(it, BoatCatalog.Part(it.name, it.x, -it.y, it.z, PI.toFloat() - it.yaw, it.pitch)) }
        if (fs.isEmpty()) return null
        val d = BoatCatalog.mergeParts(BoatCatalog.Variant(9002, base.base, base.len, base.beam, base.material, base.propulsion, base.hp, base.paint, fs, base.model), { data(it) })
        if (d.isEmpty()) return null
        fenderKit = Mesh(d); return fenderKit
    }

    /** Where the player's own taxi is this frame (its matrix in [playerModel]). Called before the camera, so the
     *  driver and the first-person eye ride the hull of THIS frame - they used to read last frame's and judder. */
    fun posePlayer(x: Float, y: Float, h: Float, speed: Float, time: Float, amp: Float) {
        val v = playerVariant() ?: return
        playerPose[0] = x; playerPose[1] = y; playerPose[2] = h; playerPose[3] = 0f; playerPose[4] = speed; playerPose[5] = 0f
        pose(playerPose, v, time, amp)
        System.arraycopy(model, 0, playerModel, 0, 16)
        // a load aboard: deeper, leaning to where it weighs, the bow up or down (core/CargoHold)
        val l = playerLoad ?: return
        val cr = cos(l[1]); val sr = sin(l[1]); val cp = cos(l[2]); val sp = sin(l[2])
        loadM.fill(0f); loadM[0] = cp; loadM[1] = -sr * sp; loadM[2] = cr * sp; loadM[5] = cr; loadM[6] = sr; loadM[8] = -sp; loadM[9] = -sr * cp; loadM[10] = cr * cp; loadM[14] = -l[0]; loadM[15] = 1f
        Mat4.mul(model, loadM, playerModel)
    }
    /** the job boat's load: metres deeper, the list (+ port side up), the trim (+ bow up); null: none */
    var playerLoad: FloatArray? = null
    private val loadM = FloatArray(16)
    /** another player's taxi: its own matrix, never the player's (drawing one into [playerModel] once put your
     *  first-person eye in your friend's taxi) */
    val otherModel = FloatArray(16)
    private val otherPose = FloatArray(6)

    /** draws a taxi: yours ([mine], into [playerModel]) or another player's (into [otherModel]) */
    fun drawPlayer(p: Program, x: Float, y: Float, h: Float, speed: Float, time: Float, amp: Float, mine: Boolean = true) {
        val job = mine && playerVehicle != "taxi"
        val v = (if (mine) playerVariant() else mineVariant()) ?: return
        val pp = if (mine) playerPose else otherPose
        pp[0] = x; pp[1] = y; pp[2] = h; pp[3] = 0f; pp[4] = speed; pp[5] = 0f
        pose(pp, v, time, amp)
        System.arraycopy(model, 0, if (mine) playerModel else otherModel, 0, 16)
        glActiveTexture(GL_TEXTURE8); glBindTexture(GL_TEXTURE_2D, decals); p.i("uSign", 8)
        glUniform4f(p.loc("uSignRect"), 0f, 0f, 1f, 1f)
        p.f("uPaintOn", 1f)
        p.mat4("uModel", model); grain(p, true)
        glUniform1f(p.loc("uDither"), 0f)
        // the hull with its six upgradable materials recoloured, then the kit with the variant's own paints
        glUniform4fv(p.loc("uPaint"), 6, playerPaint, 0); glUniform4fv(p.loc("uRecolorFrom"), 6, recolorFrom, 0); if (!job) p.f("uRecolor", 1f) else { for (i in 0 until 24) paint[i] = v.paint[i]; glUniform4fv(p.loc("uPaint"), 6, paint, 0) }
        // your own taxi: the cabin's side windows open (outer glass and inner lining), the panes drawn over them
        if (mine && !job) { p.mat4("uCutInv", Mat4.invert(model)); p.f("uCut", 1f) }
        hullFor(v.model).now()?.draw()          // (your own is never missing: read here if it has to be)
        p.f("uRecolor", 0f); p.f("uCut", 0f)
        for (i in 0 until 24) paint[i] = v.paint[i]
        glUniform4fv(p.loc("uPaint"), 6, paint, 0)
        movingKit(v)?.draw()
        BoatLayout.of(v.model)?.wheel?.let { w -> if (v.parts.none { it.name == "console" }) movers.wheel(p, model, v.model, w, if (mine) playerWheel else otherWheel) }
        // (the wheel has just been drawn in a frame of its own, turned by the helm: in that one the fenders flew round the boat with every turn of it)
        if (playerFenders && !job) { p.mat4("uModel", model); fenders()?.draw() }
        p.f("uPaintOn", 0f); grain(p, false)
    }
    var decals = 0; private set
    private val people = HashMap<String, Mesh?>()
    private val decks = HashMap<String, Mesh?>()
    /** the boats drawn in the main pass this frame (model matrix, hull) for the water lids (drawLids) */
    private val lidModels = ArrayList<FloatArray>(); private val lidBases = ArrayList<String>(); private var lidN = 0
    /** the panes of the boats drawn whole this frame */
    private val glassModels = ArrayList<FloatArray>(); private val glassOf = ArrayList<Mesh>(); private var glassN = 0
    /** the windows, over everything that isn't glass; [p]: the program of the tinted panes, blending set by the caller */
    val hasGlass get() = glassN > 0
    fun glass(p: Program) {
        if (glassN == 0) return
        p.f("uDark", 0.10f); for (i in 0 until glassN) { p.mat4("uModel", glassModels[i]); glassOf[i].draw() }
    }
    private val riderLocal = FloatArray(16); private val riderModel = FloatArray(16)
    private val tilePlaces = HashMap<Long, List<FloatArray>>()
    /** tiles whose berths are being worked out off the drawing thread (a tile can take tens of milliseconds) */
    private val placing = HashMap<Long, java.util.concurrent.Future<List<FloatArray>>>()
    private val placer = java.util.concurrent.Executors.newSingleThreadExecutor { q -> Thread(q, "moorings").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    /** boats within reach this frame: x, y, heading, variant */
    private val near = ArrayList<FloatArray>()
    /** the far stretches of quay in one mesh each (core/FarRow); [nearRow]: which one the boat of the same place in [near] belongs to, null: none */
    private val rows = HashMap<Long, List<FarRow>>(); private val rowOf = java.util.IdentityHashMap<FloatArray, FarRow>(); private val nearRow = ArrayList<FarRow?>()
    private val rowMesh = HashMap<String, Mesh?>(); private val rowsNow = ArrayList<FarRow>(); private val rowOn = java.util.IdentityHashMap<FarRow, Boolean>()
    /** off: every boat on its own (the performance test compares the two) */ @Volatile var rowsOn = true
    private fun dropRow(q: FarRow) { rowMesh.remove(q.key)?.release(); for (b in q.boats) rowOf.remove(b) }
    /** the rows far enough to be drawn whole, their meshes made one at a time */
    private fun pickRows(cx: Float, cy: Float, from: Float, to: Float) { rowOn.clear(); if (!rowsOn) return
        for (q in rowsNow) { val d = hypot(q.x - cx, q.y - cy); if (d - q.r > to) continue; if (d - q.r < from - 12f) continue
            if (!rowMesh.containsKey(q.key)) { ask(q.key, { q.mesh(catalog.variants) { n -> readPart(n) } }) { m -> if (rowsNow.any { it === q }) rowMesh[q.key] = m else m?.release() }; continue }
            if (d - q.r >= from && rowMesh[q.key] != null) rowOn[q] = true } }
    /** the boats at the police stations (core/Station) */
    private var kept: IntArray? = null
    private var atStations: List<FloatArray>? = null; private var onDuty = false; private var usedWas: BooleanArray? = null
    private var lastTx = Int.MIN_VALUE; private var lastTy = Int.MIN_VALUE
    private val model = FloatArray(16)
    private val paint = FloatArray(24)

    fun init(loadAtlas: (String) -> Int) { decals = loadAtlas("boats/decals.png") }

    private fun data(name: String): FloatArray? = dataOnce(name)
    private val missing: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private fun meshOf(map: HashMap<String, Mesh?>, name: String): Mesh? {
        map[name]?.let { return it }
        if (name in missing) return null            // a part that isn't there is looked up once, not every frame
        // whole meshes (hulls, lids, people) go straight to the GPU: no copy of them kept on the heap (the taxi's hull
        // alone is ~6 MB of floats); only the small parts merged into the kits stay cached (dataOnce)
        val m = ((if (name.startsWith("hull_")) partData.remove(name) else partData[name]) ?: readPart(name))?.let { Mesh(it) }
        if (m == null) missing.add(name) else map[name] = m
        return m
    }
    private fun readPart(name: String): FloatArray? =
        try { movers.strip(name, FleetBake.readMesh(ctx.assets.open("boats/parts/$name.mesh"))) } catch (e: Exception) { null }
    /** a part in one piece again: what doesn't move on a boat tied up */
    private fun wholePart(name: String): FloatArray? { val d = data(name) ?: return null; return movers.off(name)?.let { d + it } ?: d }
    /** everything of a moored boat besides its hull, its wheel too (which was cut out of the hull) */
    private fun mooredData(v: BoatCatalog.Variant): FloatArray { val k = BoatCatalog.mergeParts(v, { wholePart(it) }) + (if (v.parts.any { it.name == "console" }) FloatArray(0) else movers.stools(v.model)); if (BoatLayout.of(v.model)?.wheel == null || v.parts.any { it.name == "console" || it.name.startsWith("wheel_") }) return k
        val h = "hull_${v.model}"; if (movers.off("wheel_${v.model}") == null && partData[h] == null && h !in missing) readPart(h)?.let { partData[h] = it }; return movers.off("wheel_${v.model}")?.let { k + it } ?: k }
    private fun dataOnce(name: String): FloatArray? {
        partData[name]?.let { return it }
        if (name in missing) return null
        val d = readPart(name)
        if (d == null) missing.add(name) else partData[name] = d
        return d
    }
    /** a mesh if it is there, else null while the worker gets it */
    private fun meshSoon(map: HashMap<String, Mesh?>, name: String): Mesh? {
        map[name]?.let { return it }
        if (name in missing) return null
        ask(name, { (if (name.startsWith("hull_")) partData.remove(name) else partData[name]?.copyOf()) ?: readPart(name) }) { m -> if (m == null) missing.add(name) else if (map[name] == null) map[name] = m else m.release() }
        return null
    }
    /** the shared meshes of a variant's hull (the names built once, not per boat per frame) */
    private inner class Hull(base: String) {
        private val nFull = "hull_$base"; private val nLod = "hull_${base}_lod"; private val nCover = "cover_$base"
        val nDeck = "deck_$base"
        private val nGlass = "glass_$base"
        private var f: Mesh? = null; private var l: Mesh? = null; private var c: Mesh? = null; private var g: Mesh? = null
        /** the second it was last drawn from near by */ private var at = 0L
        val full: Mesh? get() { at = sec; return f ?: meshSoon(hulls, nFull)?.also { f = it } }
        fun now(): Mesh? { at = sec; return f ?: meshOf(hulls, nFull)?.also { f = it } }
        /** nobody has been near one of these for a while: only its light version stays */
        fun rest(idle: Long) { if (sec - at < idle || f == null && g == null && c == null) return; hulls.remove(nFull); f?.release(); f = null; covers.remove(nGlass); g?.release(); g = null; covers.remove(nCover); c?.release(); c = null }
        /** its panes: see-through, drawn after the water (glass()) */
        val glass: Mesh? get() { at = sec; return g ?: meshSoon(covers, nGlass)?.also { g = it } }
        val lod: Mesh? get() = l ?: meshSoon(hullLods, nLod)?.also { l = it } ?: if (nLod in missing) full else null
        /** from far away and in the water's mirror: the big shapes alone, half the light version's triangles */
        private val nFar = "hull_${base}_far"; private var w: Mesh? = null
        val far: Mesh? get() = w ?: meshSoon(hullLods, nFar)?.also { w = it } ?: lod
        val cover: Mesh? get() { at = sec; return c ?: meshSoon(covers, nCover)?.also { c = it } }
    }
    private val hullOf = HashMap<String, Hull>()
    private fun hullFor(base: String) = hullOf.getOrPut(base) { Hull(base) }
    private var sec = 0L; private var restAt = 0L
    /** what isn't near any more leaves the memory (every kind of boat ever met used to stay in it) */
    private fun rest() { sec = System.nanoTime() / 1_000_000_000L; if (sec - restAt < 4) return; restAt = sec; val idle = if (com.blazebaal.venice.MemTrack.tight > 0) 8L else 45L; for (h in hullOf.values) h.rest(idle); if (com.blazebaal.venice.MemTrack.tight > 0 && asked.isEmpty()) partData.clear() }
    /** variants without any part of their own */
    private val noKit = HashSet<Int>(); private val noMovingKit = HashSet<Int>()
    private val askedKit = HashSet<Int>(); private val askedMoving = HashSet<Int>()
    /** true once the boat's own parts are on the GPU (or it has none); else the worker is on them */
    private fun kitReady(v: BoatCatalog.Variant, under: Boolean): Boolean {
        val map = if (under) movingKits else kits; val none = if (under) noMovingKit else noKit
        if (map.containsKey(v.id) || v.id in none) return true
        val waiting = if (under) askedMoving else askedKit
        if (waiting.add(v.id)) ask(if (under) "moving ${v.id}" else "kit ${v.id}", { if (under) movingData(v) else mooredData(v) }) { m ->
            waiting.remove(v.id)
            if (m == null) none.add(v.id) else map.put(v.id, m)?.release()
        }
        return false
    }

    /** the tiles around (x, y): placements computed once per tile; near-list and collision boxes refreshed */
    private var lastX = Float.NaN; private var lastY = Float.NaN; private var lastNs = 0L
    /** other places whose boats stay placed (the city's cameras): x, y */ var keep: List<FloatArray> = emptyList()
    /** boats laid out by the self test (x, y, heading, variant) */ @Volatile var parade: List<FloatArray> = emptyList()
    fun update(x: Float, y: Float, radius: Float) {
        if (catalog.variants.isEmpty()) return; rest()
        // the lists only need refreshing when the camera has moved a little (no garbage every frame)
        val now = System.nanoTime()
        if (!lastX.isNaN() && hypot(x - lastX, y - lastY) < 4f && now - lastNs < 400_000_000L) return
        lastX = x; lastY = y; lastNs = now
        if (placing.isNotEmpty()) { val it = placing.entries.iterator(); while (it.hasNext()) { val e = it.next(); if (e.value.isDone) { tilePlaces[e.key] = e.value.get(); it.remove() } } }
        val (tx, ty) = world.tileCoords(x, y)
        val r = ceil(radius / TILE_SIZE).toInt()
        if (tx != lastTx || ty != lastTy) {
            lastTx = tx; lastTy = ty
            val keep = HashSet<Long>()
            val all = ArrayList<IntArray>(); for (j in ty - r..ty + r) for (i in tx - r..tx + r) all.add(intArrayOf(i, j))
            for (q in this.keep) for (dy in -1..1) for (dx in -1..1) { val (i, j) = world.tileCoords(q[0] + dx * 80f, q[1] + dy * 80f); all.add(intArrayOf(i, j)) }
            for (ij in all) { val i = ij[0]; val j = ij[1]
                val k = (i.toLong() shl 32) or (j.toLong() and 0xffffffffL); keep.add(k)
                if (tilePlaces.containsKey(k) || placing.containsKey(k)) continue
                placing[k] = placer.submit(java.util.concurrent.Callable { try { world.tile(i, j)?.let { Moorings.place(it, catalog) } ?: emptyList() } catch (e: Throwable) { emptyList<FloatArray>() } })
            }
            tilePlaces.keys.retainAll(keep); val gone = rows.keys.filter { it !in keep }; for (k in gone) rows.remove(k)?.forEach { dropRow(it) }
            val it = placing.entries.iterator(); while (it.hasNext()) { val e = it.next(); if (e.key !in keep) { e.value.cancel(false); it.remove() } }
        }
        near.clear(); nearRow.clear(); rowsNow.clear()
        for ((k, l) in tilePlaces) if (k !in rows) rows[k] = FarRow.of(k, l, catalog.variants).also { for (q in it) for (b in q.boats) rowOf[b] = q }
        for (l in rows.values) rowsNow.addAll(l)
        val r2 = radius * radius
        for (l in tilePlaces.values) for (b in l) { val dx = b[0] - x; val dy = b[1] - y; if (dx * dx + dy * dy < r2) { near.add(b); nearRow.add(rowOf[b]) } }
        for (b in parade) near.add(b)
        val duty = Station.duty; if (duty != onDuty || atStations == null || kept !== Station.keep || usedWas !== Station.used) { onDuty = duty; usedWas = Station.used; kept = Station.keep; atStations = Station.moored(catalog, duty) }
        atStations?.let { l -> for (b in l) { val dx = b[0] - x; val dy = b[1] - y; if (dx * dx + dy * dy < r2) near.add(b) } }
        // collision boxes for the ones the player could reach: x, y, heading, half length, half beam, sound kind
        val boxes = ArrayList<FloatArray>()
        for (b in near) {
            if (abs(b[0] - x) > 120f || abs(b[1] - y) > 120f) continue
            val v = catalog.variants.getOrNull(b[3].toInt()) ?: continue
            boxes.add(floatArrayOf(b[0], b[1], b[2], v.len * 0.47f, v.beam * 0.5f, v.hitKind.toFloat()))
        }
        Obstacles.moored = boxes
    }

    /** generic program bound and common uniforms set by the caller; camera at (cx, cy) */
    /** how much closer the picture brings things (the police's scanner): 1 as with bare eyes */
    var zoom = 1f
    fun draw(p: Program, cx: Float, cy: Float, time: Float, waveAmp: Float, maxDist: Float, lodAt: Float, reflection: Boolean,
             trafficDist: Float = maxDist,
             visible: (Float, Float, Float) -> Boolean) {
        val lodDist = if (reflection) lodAt else lodAt * zoom
        val moving = traffic
        trafficIdsNow = trafficIds
        if (near.isEmpty() && moving.isEmpty()) return
        glActiveTexture(GL_TEXTURE8); glBindTexture(GL_TEXTURE_2D, decals); p.i("uSign", 8)
        glUniform4f(p.loc("uSignRect"), 0f, 0f, 1f, 1f)
        p.f("uPaintOn", 1f)
        val loc = p.loc("uPaint")
        val ditherLoc = p.loc("uDither")
        val band = lodDist * 0.35f                 // the detail fades in over this distance instead of popping
        if (!reflection) uploadMade()
        var lastPaint: FloatArray? = null
        val fadeLoc = p.loc("uFadeDist")
        var lastFade = -1f
        if (!reflection) { lidN = 0; glassN = 0 }
        if (!reflection) pickRows(cx, cy, lodDist * 1.7f, maxDist)
        for (bi in 0 until near.size + moving.size) {
            if (!reflection && bi < nearRow.size) { val q = nearRow[bi]; if (q != null && rowOn.containsKey(q)) continue }        // (drawn with its row, below)
            val b = if (bi < near.size) near[bi] else moving[bi - near.size]
            if (bi >= near.size) { val tid = trafficIdsNow.getOrElse(bi - near.size) { -1 }; if (hiddenId >= 0 && tid == hiddenId || tid >= 990100) continue }        // (drawn by their own scenes: render/PoliceScene, render/RaidScene)
            val under = b.size > 4                     // under way (NPC traffic), not tied up
            val ddx = b[0] - cx; val ddy = b[1] - cy
            val d2 = ddx * ddx + ddy * ddy
            // traffic is drawn much further than the moored rows and dissolves in/out at its edge (uFadeDist):
            // at the old hard 230 m cutoff a boat under way simply appeared, whole, in front of you
            val limit = if (under) trafficDist else maxDist
            if (d2 > limit * limit) continue
            if (limit != lastFade) { glUniform1f(fadeLoc, limit); lastFade = limit }
            val v = catalog.variants.getOrNull(b[3].toInt()) ?: continue
            val d = sqrt(d2)
            // the full detail is made ready a little before it is needed (one boat a frame), not when it pops in
            val whole = !reflection && d < lodDist + band * 2.5f && kitReady(v, under) and (hullFor(v.model).full != null)
            if (!visible(b[0], b[1], v.len * 0.6f)) continue
            val tid = if (under) same(trafficIdsNow.getOrElse(bi - near.size) { -1 }) else -1; val ride = if (under) rides[tid] else null
            pose(b, v, time, waveAmp, ride)
            val isTaxi = v.model == "taxi"
            // which taxi this is: a boat under way by its traffic id, a moored one by where it is tied up
            val tseed = if (!isTaxi) 0 else if (under) (if (tid >= 0) tid else bi) * 131 + v.id else (b[0] * 0.5f).toInt() * 73856093 xor (b[1] * 0.5f).toInt() * 19349663
            if (isTaxi) {
                // no two taxis alike: each one a little longer or shorter (the model's length axis stretched)
                val st = taxiStretch(tseed)
                model[0] *= st; model[1] *= st; model[2] *= st
            }
            if (lastPaint !== v.paint) { for (i in 0 until 24) paint[i] = v.paint[i]; glUniform4fv(loc, 6, paint, 0); lastPaint = v.paint }
            p.mat4("uModel", model); grain(p, true)
            if (!reflection) dentUniforms(p, b, tid)
            // 1 = all full detail, 0 = all the light version; in between, both drawn on complementary pixels
            val f = if (!whole) 0f else ((lodDist + band - d) / band).coerceIn(0f, 1f)
            if (f > 0f) {
                val hh = hullFor(v.model)
                val full = hh.full
                if (full != null) {
                    glUniform1f(ditherLoc, if (f < 1f) f else 0f)
                    if (isTaxi) { taxiRecolor(p, tseed, true); full.draw(); taxiRecolor(p, tseed, false); glUniform4fv(loc, 6, paint, 0) } else
                    full.draw()
                    (if (under) movingKits[v.id] else kits[v.id])?.draw()
                    if (!reflection && f > 0.3f && !(v.covered && !under)) hh.glass?.let { g ->
                        if (glassN == glassModels.size) { glassModels.add(FloatArray(16)); glassOf.add(g) }
                        System.arraycopy(model, 0, glassModels[glassN], 0, 16); glassOf[glassN] = g; glassN++
                    }
                    if (under) { movers.draw(p, model, v, ride, d, partOf, aboard?.invoke(tid)); p.mat4("uModel", model) }
                }
            }
            if (f < 1f) {
                glUniform1f(ditherLoc, if (f > 0f) -f else 0f)
                val hh = hullFor(v.model); val low = if (f <= 0f && (reflection || d > lodDist * 1.7f)) hh.far else hh.lod
                if (isTaxi) { taxiRecolor(p, tseed, true); hh.lod?.draw(); taxiRecolor(p, tseed, false); glUniform4fv(loc, 6, paint, 0) } else
                low?.draw()
                if (v.covered && !under) hh.cover?.draw()
            }
            // the water lid (see drawLids): only open boats near enough for the water to show inside
            if (!reflection && !(v.covered && !under) && d < 160f * zoom) {
                if (lidN == lidModels.size) { lidModels.add(FloatArray(16)); lidBases.add("") }
                System.arraycopy(model, 0, lidModels[lidN], 0, 16); lidBases[lidN] = v.model; lidN++
            }
            // the people aboard a boat under way (simple bodies; paint slots A shirt, B trousers, C skin, D hair),
            // dissolving in at their own distance instead of appearing on deck whole
            val folk = if (reflection) 180f else 180f * min(zoom, 2.4f)
            val fid = if (under) trafficIdsNow.getOrElse(bi - near.size) { -1 } else -1
            val real = if (fid >= 0) bodied[fid] ?: 0 else 0
            if (under && b.size > 6 && d < folk && b[5] > real && fid !in lent) {
                glUniform1f(ditherLoc, 0f)
                glUniform1f(fadeLoc, folk); lastFade = folk
                val nr = b[5].toInt()
                for (k in real until nr) {
                    val o = 6 + k * NpcBoats.RIDER_F
                    if (o + NpcBoats.RIDER_F > b.size) break
                    val mesh = meshSoon(people, if (b[o] > 0.5f) "person_stand" else "person_sit") ?: continue
                    val own = if (tid in 0 until 990000) personPaint?.invoke(tid, k, v) else null
                    for (j in 0 until 4) {
                        val c = own?.get(j) ?: b[o + 5 + j].toInt(); val q = j * 4
                        paint[q] = -1.15f; paint[q + 1] = srgb((c shr 16) and 255); paint[q + 2] = srgb((c shr 8) and 255); paint[q + 3] = srgb(c and 255)
                    }
                    glUniform4fv(loc, 6, paint, 0)
                    val cy = cos(b[o + 4]); val sy = sin(b[o + 4])
                    riderLocal.fill(0f); riderLocal[0] = cy; riderLocal[1] = sy; riderLocal[4] = -sy; riderLocal[5] = cy; riderLocal[10] = 1f; riderLocal[15] = 1f
                    riderLocal[12] = b[o + 1]; riderLocal[13] = b[o + 2]; riderLocal[14] = b[o + 3]
                    Mat4.mul(model, riderLocal, riderModel)
                    p.mat4("uModel", riderModel)
                    mesh.draw()
                }
                lastPaint = null                       // the boat's paint is no longer the one set
            }
        }
        glUniform1f(ditherLoc, 0f)
        if (!reflection && rowOn.isNotEmpty()) { grain(p, false); if (dentSet) { p.i("uDentN", 0); dentSet = false }; glUniform1f(fadeLoc, maxDist)
            for (q in rowOn.keys) { if (!visible(q.x, q.y, q.r + 9f)) continue; model.fill(0f); model[0] = 1f; model[5] = 1f; model[10] = 1f; model[15] = 1f; model[12] = q.x; model[13] = q.y; model[14] = Waves.height(q.x, q.y, time, waveAmp) * 0.6f; p.mat4("uModel", model); rowMesh[q.key]?.draw() } }
        glUniform1f(fadeLoc, 0f)
        p.f("uPaintOn", 0f); grain(p, false)
        if (dentSet) { p.i("uDentN", 0); dentSet = false }
    }
    private var trafficIdsNow: List<Int> = emptyList()
    /** the traffic's boats whose people have real bodies just now (render/NearFolk), and how many of them */ var bodied: Map<Int, Int> = emptyMap()
    /** those whose other people the town's own figures play (render/Town, core/TownLife.aboard) */ val lent = HashSet<Int>()
    /** who is seen aboard boat number id: their hands move the throttle and the oar */ var aboard: ((Int) -> AboardFolk?)? = null
    private val partOf = { n: String -> partData[n] ?: run { if (n !in missing && asked.none { it == n }) ask(n, { dataOnce(n); null }) { }; null } }
    /** a boat stopped by the police goes on being itself: what is drawn as [sameId] is boat number [same] of the traffic */ @Volatile var sameId = -1; @Volatile var sameAs = -1
    private fun same(id: Int) = if (id == sameId && sameAs >= 0) sameAs else id
    // ---- how each of them is being driven (core/BoatRide)
    private val rides = HashMap<Int, BoatRide>(); private val rideM = FloatArray(16); private val seenNow = HashSet<Int>()
    fun ride(id: Int): BoatRide? = rides[same(id)]
    fun ride(dt: Float, cx: Float, cy: Float, time: Float, amp: Float) { val mv = traffic; val ids = trafficIds; seenNow.clear()
        for (i in mv.indices) { val b = mv[i]; val id = same(ids.getOrElse(i) { -1 }); if (id < 0 || abs(b[0] - cx) > 170f || abs(b[1] - cy) > 170f) continue; val v = catalog.variants.getOrNull(b[3].toInt()) ?: continue; seenNow.add(id); val r = rides.getOrPut(id) { BoatRide(id, v) }
            pose(b, v, time, amp, r); var cover = 1f; var rad = 0.1f; if (abs(b[0] - cx) < 90f && abs(b[1] - cy) < 90f) movers.rig(v)?.motors?.firstOrNull()?.let { q -> val hp = movers.rig(v)!!.hp1; rad = Outboard.radius(hp); Outboard.hubAt(hp, q.x, q.y, q.z + Outboard.drop(hp), 0f, Outboard.angle(r.trim, r.tilt), hubP); val hx = model[0] * hubP[0] + model[4] * hubP[1] + model[8] * hubP[2] + model[12]; val hy = model[1] * hubP[0] + model[5] * hubP[1] + model[9] * hubP[2] + model[13]; val hz = model[2] * hubP[0] + model[6] * hubP[1] + model[10] * hubP[2] + model[14]; cover = Waves.height(hx, hy, time, amp) + WakeWaves.sample(hx, hy) - hz - rad }
            r.step(dt, b[2], b[4], asin(model[6].coerceIn(-1f, 1f)), asin(model[2].coerceIn(-1f, 1f)), cover, rad) }
        if (rides.size > seenNow.size) rides.keys.retainAll(seenNow) }
    private var blockT = 0f; private var hornT = 0f
    /** somebody lies across the bows of a boat that wants to go on, or runs into it: whoever steers it sounds the horn ([sound] at x, y), the hand on the button */
    fun inTheWay(dt: Float, x: Float, y: Float, v: Float, sound: (Float, Float) -> Unit) { hornT -= dt; val mv = traffic; val ids = trafficIds; var near: BoatRide? = null; var nx = 0f; var ny = 0f
        for (i in mv.indices) { val b = mv[i]; if (abs(b[0] - x) > 30f || abs(b[1] - y) > 30f) continue; val r = rides[same(ids.getOrElse(i) { -1 })] ?: continue; val q = catalog.variants.getOrNull(b[3].toInt()) ?: continue; if (r.struck) { r.struck = false; if (hornT <= 0f) { near = r; nx = b[0]; ny = b[1]; blockT = 9f }; continue }
            if (q.hp <= 0f || same(ids[i]) == sameAs || b[4] > 1.2f || v > 2f) continue; val c = cos(b[2]); val s = sin(b[2]); val lx = c * (x - b[0]) + s * (y - b[1]) - q.len / 2; val ly = -s * (x - b[0]) + c * (y - b[1]); if (near == null && lx in 0f..9f && abs(ly) < 2.6f) { near = r; nx = b[0]; ny = b[1] } }
        blockT = if (near == null) 0f else blockT + dt; if (near != null && blockT > 2.5f && hornT <= 0f) { hornT = 7f; blockT = 0f; near.horn = 1.3f; sound(nx, ny) } }
    private val hubP = FloatArray(3)
    /** the colours of person k aboard boat number id (jobs/NpcPeople): the same somebody from far and near */ var personPaint: ((Int, Int, BoatCatalog.Variant) -> IntArray?)? = null
    /** the frame of a boat of the traffic, as it is drawn: heave, trim and all */
    fun frameOf(b: FloatArray, v: BoatCatalog.Variant, time: Float, amp: Float, out: FloatArray, id: Int = -1) { val q = same(id); pose(b, v, time, amp, rides[q]); model.copyInto(out)
        // no two taxis are as long: the people go along with their seats
        if (v.model == "taxi" && q >= 0) { val k = (taxiStretch(q * 131 + v.id) - 1f) * (BoatLayout.of("taxi")?.helm?.x ?: 1f); for (i in 0..2) out[12 + i] += model[i] * k } }

    private fun smoothstep(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3f - 2f * t) }
    private fun srgb(c: Int): Float = (c / 255f).pow(2.2f)

    /** An invisible lid over every open boat drawn this frame, into the depth buffer only, between the boats and the
     *  water: the water (flat, or a wave rising) never shows inside a hull. Any program with uModel (generic) */
    fun drawLids(p: Program) {
        if (lidN == 0) return
        glColorMask(false, false, false, false)
        for (i in 0 until lidN) {
            val m = meshSoon(decks, hullFor(lidBases[i]).nDeck) ?: continue
            p.mat4("uModel", lidModels[i]); m.draw()
        }
        glColorMask(true, true, true, true)
    }

    /** riding at its lines: heave with the waves, a little roll and pitch, a slow yaw swing */
    private fun pose(b: FloatArray, v: BoatCatalog.Variant, time: Float, amp: Float, r: BoatRide? = null) {
        val x = b[0]; val y = b[1]
        val ph = (x * 0.37f + y * 0.73f)
        val h0 = Waves.height(x, y, time, amp)
        val hb = Waves.height(x + cos(b[2]) * v.len * 0.4f, y + sin(b[2]) * v.len * 0.4f, time, amp)
        val hs = Waves.height(x - sin(b[2]) * v.beam * 0.5f, y + cos(b[2]) * v.beam * 0.5f, time, amp)
        val light = 1f / (1f + v.len * 0.12f)
        val under = b.size > 4
        // under way: a planing hull lifts its bow as it speeds up and rides up highest flat out; a work boat
        // (displacement hull) only squats a little. No swinging at the lines, a steadier ride
        var lift = 0f; var rise = 0f
        if (under) {
            val sp = b[4]; val top = NpcBoats.top(v.base)
            val planing = top > 8f
            val f = (sp / top).coerceIn(0f, 1.2f)
            // 10 deg (taxi) .. 13 deg flat out, pivoting on the transom (the centre rises so the stern stays at the water)
            // taxis (heavy, 10 m) top out at 10 deg, the lighter planing hulls at ~13
            val maxLift = if (v.base == "taxi") 0.145f else 0.20f
            lift = if (planing) 0.03f * smoothstep(0.1f, 0.35f, f) + maxLift * smoothstep(0.5f, 1f, f) else 0.025f * f
            rise = if (planing) 0.08f * smoothstep(0.4f, 1f, f) + sin(lift) * v.len * 0.38f else 0f
        }
        // under way a hull is long next to the short chop: it rides the average of the water along its length, and only
        // part of that (heavy, fast hulls don't bounce on every ripple)
        val hz = if (under) {
            var acc = 0f
            for (k in -2..2) acc += Waves.height(x + cos(b[2]) * v.len * 0.2f * k, y + sin(b[2]) * v.len * 0.2f * k, time, amp)
            acc / 5f * 0.55f
        } else h0
        // Resolve both ends and both sides of the hull on the same field as the water mesh.
        val dx = cos(b[2]); val dy = sin(b[2])
        val l = v.len*0.4f; val w = v.beam*0.45f
        val bow = WakeWaves.sample(x+dx*l, y+dy*l)
        val aft = WakeWaves.sample(x-dx*l, y-dy*l)
        val port = WakeWaves.sample(x-dy*w, y+dx*w)
        val star = WakeWaves.sample(x+dy*w, y-dx*w)
        val ride = 0.25f*(bow+aft+port+star)
        var z = ride + hz + rise + (if (under) 0f else 0.012f * sin(time * 1.1f + ph))
        var pitch = ((bow-aft)/(2f*l)).coerceIn(-0.15f,0.15f) + ((hb - h0) / (v.len * 0.4f)) * (if (under) 0.12f else 0.6f) + (if (under) 0f else 0.004f * sin(time * 0.9f + ph) * light) + lift
        var roll = ((port-star)/(2f*w)).coerceIn(-0.21f,0.21f) + ((hs - h0) / (v.beam * 0.5f)) * (if (under) 0.14f else 0.5f) + (if (under) 0f else 0.012f * sin(time * 1.3f + ph * 1.7f) * light)
        if (r != null) { pitch += r.pitch; roll += r.heel }
        // For the driven taxi use the integrated buoyancy, including momentum on landing.
        // Keep its trim about the transom, subtract the planing offset already included by Boat.
        if (b === playerPose) taxiPhysics?.let { hull ->
            val plane = (hull.surge/9f).coerceIn(0f,1f)
            z = rise + hull.z - plane*(0.16f+0.06f*hull.trim) + hull.porpZ
            pitch = lift + hull.pitch + hull.porpPitch
            roll = hull.roll
        }
        val yaw = b[2] + (if (under) 0f else 0.012f * sin(time * 0.21f + ph))
        val cy = cos(yaw); val sy = sin(yaw); val cp = cos(pitch); val sp = -sin(pitch); val cr = cos(roll); val sr = sin(roll)
        // R = Rz(yaw) * Ry(-pitch) * Rx(roll): bow up for positive pitch, port side up for positive roll
        val m00 = cp; val m01 = sp * sr; val m02 = sp * cr
        val m10 = 0f; val m11 = cr; val m12 = -sr
        val m20 = -sp; val m21 = cp * sr; val m22 = cp * cr
        model[0] = cy * m00 - sy * m10; model[1] = sy * m00 + cy * m10; model[2] = m20; model[3] = 0f
        model[4] = cy * m01 - sy * m11; model[5] = sy * m01 + cy * m11; model[6] = m21; model[7] = 0f
        model[8] = cy * m02 - sy * m12; model[9] = sy * m02 + cy * m12; model[10] = m22; model[11] = 0f
        model[12] = x; model[13] = y; model[14] = z; model[15] = 1f
    }

    companion object { const val MAX_KITS = 64; /** how far the hulls of the traffic are drawn (set by the renderer): no light of a boat is shown further away than that */ var SEEN_M = 410f }
}
