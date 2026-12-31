// People: the .chr files baked by tools/characters (MetaHumans and Microsoft Rocketbox avatars), skinned on the GPU,
// and the character creator's photo studio. Loading (inflate, parse, picture decoding) runs on a worker thread; the
// GL thread only uploads.
package com.blazebaal.venice.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES30.*
import android.opengl.GLUtils
import com.blazebaal.venice.core.ClothStyles
import com.blazebaal.venice.core.HairCatalogue
import com.blazebaal.venice.core.HairPart
import com.blazebaal.venice.core.LoadGate
import com.blazebaal.venice.core.Look
import com.blazebaal.venice.core.Mat4
import com.blazebaal.venice.core.LookPalette
import com.blazebaal.venice.core.Wardrobe
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.zip.InflaterInputStream
import kotlin.math.*

/** A character file read into memory (worker thread): no GL here. */
class ChrData(val id: String) {
    /** the Look.modelKey() this was assembled for (preset + swapped parts), so reloads happen only then */
    var key = id
    class Joint(val name: String, val parent: Int, val rest: FloatArray)
    class Part(val kind: Int, val flags: Int, val tex: String, val tex2: String, val mask: String, val params: FloatArray,
               val nVerts: Int, val verts: ByteBuffer, val idx: ByteBuffer, val nIdx: Int) {
        val idx32 get() = flags and 1 != 0
        val alphaTest get() = flags and 2 != 0
        val blend get() = flags and 4 != 0
        val twoSided get() = flags and 8 != 0
        /** kind HAIR only: which facial-hair slot this part fills (ROLE_*), so beard and moustache get their
         *  own colour and can be swapped separately from the hair */
        var role = 0
        /** a baked wardrobe garment: its own texture colours stand unless the player picks a colour, and the
         *  procedural style cuts/patterns never touch it */
        var garment = false
        /** wardrobe garments only: groups of vertices at exactly the same donor
         *  position (UV-seam splits), welded back together after every fitting
         *  stage — see weldCoincident */
        var weldGroups: Array<IntArray>? = null
        /** the same, per vertex: which one stands for its group */
        fun welded(): IntArray { val to = IntArray(nVerts) { it }; weldGroups?.forEach { g -> for (v in g) to[v] = g[0] }; return to }
        /** the untouched positions and normals, when a face blend changes this part */
        var basePos: FloatArray? = null; var baseNrm: ByteArray? = null
    }
    class Morph(val name: String, val part: Int, val dpos: ShortArray, val dnrm: ByteArray)
    class Clip(val name: String, val fps: Float, val frames: Int, val mats: FloatArray)

    val bbox = FloatArray(6)
    val joints = ArrayList<Joint>(); val parts = ArrayList<Part>(); val clips = ArrayList<Clip>(); val morphs = ArrayList<Morph>()
    /** decoded pictures, by asset name (uploaded and recycled by the GL thread) */
    val bitmaps = HashMap<String, Bitmap>()

    fun joint(name: String) = joints.indexOfFirst { it.name == name }

    companion object {
        const val SKIN_FACE = 1; const val SKIN_BODY = 2; const val TEETH = 3; const val EYE = 4; const val LASH = 5; const val HAIR = 6
        const val TOP = 7; const val BOTTOM = 8; const val SHOES = 9; const val OUTFIT = 10; const val RB_BODY = 11; const val RB_HEAD = 12; const val RB_HAIR = 13
        const val ROLE_HAIR = 1; const val ROLE_BEARD = 2; const val ROLE_MUSTACHE = 3

        fun load(ctx: Context, id: String, halfTextures: Boolean): ChrData = loadPath(ctx, "characters/$id.chr", id, halfTextures)

        /** [texKinds]: when set (donor files, see cached), only those parts' pictures are decoded */
        private fun loadPath(ctx: Context, path: String, id: String, halfTextures: Boolean, texKinds: IntArray? = null): ChrData {
            val c = ChrData(id)
            val bytes = com.blazebaal.venice.core.ChrPack.open(ctx.assets.open(path))
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            fun str(): String { val n = b.short.toInt() and 0xffff; val a = ByteArray(n); b.get(a); return String(a, Charsets.UTF_8) }
            require(bytes[0] == 'C'.code.toByte() && bytes[1] == 'H'.code.toByte() && bytes[2] == 'R'.code.toByte()) { "not a character file" }
            b.position(4); val version = b.short.toInt()
            for (i in 0 until 6) c.bbox[i] = b.float
            val nj = b.short.toInt() and 0xffff
            repeat(nj) { val n = str(); val par = b.short.toInt(); val m = FloatArray(16) { b.float }; c.joints.add(Joint(n, par, m)) }
            val np = b.short.toInt() and 0xffff
            repeat(np) {
                val kind = b.get().toInt() and 255; val flags = b.get().toInt() and 255
                val t1 = str(); val t2 = str(); val t3 = str(); val prm = FloatArray(8); for (k in 0 until (if (version >= 2) 8 else 4)) prm[k] = b.float
                val nv = b.int; val ni = b.int
                val vb = ByteBuffer.allocateDirect(nv * 32).order(ByteOrder.nativeOrder())
                val sl = b.slice().order(ByteOrder.LITTLE_ENDIAN); sl.limit(nv * 32); vb.put(sl); vb.flip(); b.position(b.position() + nv * 32)
                val isz = if (flags and 1 != 0) 4 else 2
                val ib = ByteBuffer.allocateDirect(ni * isz).order(ByteOrder.nativeOrder())
                val sl2 = b.slice().order(ByteOrder.LITTLE_ENDIAN); sl2.limit(ni * isz); ib.put(sl2); ib.flip(); b.position(b.position() + ni * isz)
                c.parts.add(Part(kind, flags, t1, t2, t3, prm, nv, vb, ib, ni))
            }
            for (p in c.parts) if (p.kind == HAIR) p.role = when {
                "_beard_" in p.tex || "_goatee_" in p.tex -> ROLE_BEARD
                "_mustache_" in p.tex -> ROLE_MUSTACHE
                else -> ROLE_HAIR
            }
            // donors (texKinds set) only give up transplanted parts: don't allocate
            // their idle clip / face morphs at all, just step over the bytes. Parsing
            // whole people for every hair tap was the memory churn behind styles
            // "not applying" on build 176 (donor cache six whole people deep).
            val donorOnly = texKinds != null
            val nc = b.short.toInt() and 0xffff
            repeat(nc) {
                val n = str(); val fps = b.float; val nf = b.short.toInt() and 0xffff
                if (donorOnly) b.position(b.position() + nf * nj * 48)
                else {
                    val m = FloatArray(nf * nj * 12); b.asFloatBuffer().get(m); b.position(b.position() + m.size * 4)
                    c.clips.add(Clip(n, fps, nf, m))
                }
            }
            val nm = b.short.toInt() and 0xffff
            repeat(nm) {
                val n = str(); val pi = b.get().toInt() and 255; val nv = c.parts[pi].nVerts
                if (donorOnly) b.position(b.position() + nv * 9)
                else {
                    val d = ShortArray(nv * 3); b.asShortBuffer().get(d); b.position(b.position() + nv * 6)
                    val dn = ByteArray(nv * 3); b.get(dn)
                    c.morphs.add(Morph(n, pi, d, dn))
                }
            }
            // morphed parts keep their base shape for re-blending
            for (pi in c.morphs.map { it.part }.toSet()) {
                val p = c.parts[pi]; val pos = FloatArray(p.nVerts * 3); val nrm = ByteArray(p.nVerts * 3)
                for (v in 0 until p.nVerts) {
                    val o = v * 32
                    pos[v * 3] = p.verts.getFloat(o); pos[v * 3 + 1] = p.verts.getFloat(o + 4); pos[v * 3 + 2] = p.verts.getFloat(o + 8)
                    nrm[v * 3] = p.verts.get(o + 12); nrm[v * 3 + 1] = p.verts.get(o + 13); nrm[v * 3 + 2] = p.verts.get(o + 14)
                }
                p.basePos = pos; p.baseNrm = nrm
            }
            // pictures
            val opts = BitmapFactory.Options().apply { inPremultiplied = false; inScaled = false; if (halfTextures) inSampleSize = 2 }
            for (p in c.parts) if (texKinds == null || p.kind in texKinds)
                for (t in listOf(p.tex, p.tex2, p.mask)) if (t.isNotEmpty() && t !in c.bitmaps) {
                    try { ctx.assets.open("characters/tex/$t").use { s -> BitmapFactory.decodeStream(s, null, opts)?.let { c.bitmaps[t] = it } } }
                    catch (e: Exception) { android.util.Log.e("Venice", "character texture $t", e) }
                }
            return c
        }

        // ---------------------------------------------------------------- assembling a Look
        // Donor presets and baked garments, parsed once and shared by the studio, the local driver and every
        // remote driver (worker threads only; the bitmaps in here are copied out, never uploaded directly,
        // because uploading recycles them). Small on purpose: a few hair textures, not whole people twice.
        private val donorCache = object : LinkedHashMap<String, ChrData>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ChrData>?): Boolean = size > (if (com.blazebaal.venice.MemTrack.small) 2 else 6)
        }
        private fun cached(ctx: Context, cacheKey: String, path: String, id: String, half: Boolean): ChrData =
            synchronized(donorCache) {
                donorCache.getOrPut(cacheKey) {
                    // a donor only ever gives up transplanted parts (hair from a preset, cloth
                    // from a garment file): decoding and retaining the whole person — every
                    // texture, the idle clip, the face morphs — kept ~30 MB per cached donor
                    // alive, six donors deep, until garment pictures started failing to decode
                    // and garments drew as black silhouettes (build 176)
                    val kinds = if ("/wardrobe/" in path) intArrayOf(TOP, BOTTOM, SHOES, OUTFIT) else intArrayOf(HAIR)
                    loadPath(ctx, path, id, half, kinds).also { d ->
                        d.clips.clear(); d.morphs.clear()
                        // keep only what a transplant can take (plus the face part,
                        // whose bbox sizes borrowed hair); body/cloth geometry of a
                        // hair donor is dead weight in the cache
                        d.parts.retainAll { it.kind in kinds || it.kind == SKIN_FACE }
                    }
                }
            }

        private fun restPos(c: ChrData, joint: String): FloatArray? {
            val j = c.joints.firstOrNull { it.name == joint } ?: return null
            return floatArrayOf(j.rest[12], j.rest[13], j.rest[14])
        }

        /** Arc-length along the PIECEWISE arm axis ua->la->ha (round 8, mirrors
         *  look_preview.arm_s). The rest elbow sits ~8 cm off the ua->ha chord;
         *  sleeve centring/extension/weights/hiding on the chord dragged cuffs
         *  medially/forward off the forearm, so forearm skin emerged BESIDE the
         *  cuff and hands looked detached (r7 zoom, Bhoom). Returns
         *  [s, closestX, closestY, closestZ, tangentX, tangentY, tangentZ]. */
        private fun armS(x: Float, y: Float, z: Float,
                         ua: FloatArray, la: FloatArray, ha: FloatArray): FloatArray {
            val d1x = la[0] - ua[0]; val d1y = la[1] - ua[1]; val d1z = la[2] - ua[2]
            val d2x = ha[0] - la[0]; val d2y = ha[1] - la[1]; val d2z = ha[2] - la[2]
            val l1 = sqrt(d1x * d1x + d1y * d1y + d1z * d1z).coerceAtLeast(1e-6f)
            val l2 = sqrt(d2x * d2x + d2y * d2y + d2z * d2z).coerceAtLeast(1e-6f)
            val t1 = (((x - ua[0]) * d1x + (y - ua[1]) * d1y + (z - ua[2]) * d1z) / (l1 * l1)).coerceIn(0f, 1f)
            val t2 = (((x - la[0]) * d2x + (y - la[1]) * d2y + (z - la[2]) * d2z) / (l2 * l2)).coerceIn(0f, 1f)
            val c1x = ua[0] + d1x * t1; val c1y = ua[1] + d1y * t1; val c1z = ua[2] + d1z * t1
            val c2x = la[0] + d2x * t2; val c2y = la[1] + d2y * t2; val c2z = la[2] + d2z * t2
            val dist1 = (x - c1x) * (x - c1x) + (y - c1y) * (y - c1y) + (z - c1z) * (z - c1z)
            val dist2 = (x - c2x) * (x - c2x) + (y - c2y) * (y - c2y) + (z - c2z) * (z - c2z)
            return if (dist2 < dist1)
                floatArrayOf(l1 + t2 * l2, c2x, c2y, c2z, d2x / l2, d2y / l2, d2z / l2)
            else
                floatArrayOf(t1 * l1, c1x, c1y, c1z, d1x / l1, d1y / l1, d1z / l1)
        }

        /** Point + tangent on the piecewise arm axis at arc length [s]:
         *  [x, y, z, tangentX, tangentY, tangentZ]. */
        private fun armPoint(s: Float, ua: FloatArray, la: FloatArray, ha: FloatArray): FloatArray {
            val d1x = la[0] - ua[0]; val d1y = la[1] - ua[1]; val d1z = la[2] - ua[2]
            val d2x = ha[0] - la[0]; val d2y = ha[1] - la[1]; val d2z = ha[2] - la[2]
            val l1 = sqrt(d1x * d1x + d1y * d1y + d1z * d1z).coerceAtLeast(1e-6f)
            val l2 = sqrt(d2x * d2x + d2y * d2y + d2z * d2z).coerceAtLeast(1e-6f)
            return if (s <= l1) {
                val t = s / l1
                floatArrayOf(ua[0] + d1x * t, ua[1] + d1y * t, ua[2] + d1z * t, d1x / l1, d1y / l1, d1z / l1)
            } else {
                val t = (s - l1) / l2
                floatArrayOf(la[0] + d2x * t, la[1] + d2y * t, la[2] + d2z * t, d2x / l2, d2y / l2, d2z / l2)
            }
        }

        private fun armElbowS(ua: FloatArray, la: FloatArray): Float {
            val dx = la[0] - ua[0]; val dy = la[1] - ua[1]; val dz = la[2] - ua[2]
            return sqrt(dx * dx + dy * dy + dz * dz)
        }

        /** Linear interpolation over bin centres (lo + 0.015), clamped at ends. */
        private fun interpBins(s: Float, vals: FloatArray): Float {
            val x = ((s - 0.015f) / 0.03f).coerceIn(0f, (vals.size - 1).toFloat())
            val i = x.toInt().coerceAtMost(vals.size - 2)
            val f = x - i
            return vals[i] * (1 - f) + vals[i + 1] * f
        }

        /** Centre sleeve rings on the arm axis, shift interpolated along arc
         *  length (round 12, mirrors look_preview._centre_rings): per-3cm-bin
         *  step shifts tore panel shells apart at bin boundaries — the dark
         *  elbow slit sat exactly on a bin edge. */
        private fun centreRings(p: Part, arm: List<Int>, sOf: (Int) -> Float,
                                ua: FloatArray, la: FloatArray, ha: FloatArray,
                                capF: Float, f: Float, moved: (Int) -> Unit) {
            val bins = 25
            val shifts = Array(bins) { FloatArray(3) }
            val have = BooleanArray(bins)
            for (i in 0 until bins) {
                val lo = i * 0.03f
                val ring = arm.filter { val sv = sOf(it); sv >= lo && sv < lo + 0.03f }
                if (ring.size < 6) continue
                var cxm = 0f; var cym = 0f; var czm = 0f
                for (v in ring) {
                    cxm += p.verts.getFloat(v * 32); cym += p.verts.getFloat(v * 32 + 4)
                    czm += p.verts.getFloat(v * 32 + 8)
                }
                cxm /= ring.size; cym /= ring.size; czm /= ring.size
                val tc = armPoint(lo + 0.015f, ua, la, ha)
                val cf = if (lo < 0.09f) capF else f
                var shx = (tc[0] - cxm) * cf
                var shy = (tc[1] - cym) * cf
                var shz = (tc[2] - czm) * cf
                val along = shx * tc[3] + shy * tc[4] + shz * tc[5]
                shx -= tc[3] * along; shy -= tc[4] * along; shz -= tc[5] * along
                shifts[i][0] = shx; shifts[i][1] = shy; shifts[i][2] = shz; have[i] = true
            }
            if (have.none { it }) return
            for (i in 0 until bins) if (!have[i]) {
                var best = -1; var bestD = Int.MAX_VALUE
                for (j in 0 until bins) if (have[j] && abs(j - i) < bestD) { bestD = abs(j - i); best = j }
                shifts[i] = shifts[best].copyOf()
            }
            val sx = FloatArray(bins) { shifts[it][0] }
            val sy = FloatArray(bins) { shifts[it][1] }
            val sz = FloatArray(bins) { shifts[it][2] }
            for (v in arm) {
                val sv = sOf(v); val o = v * 32
                p.verts.putFloat(o, p.verts.getFloat(o) + interpBins(sv, sx))
                p.verts.putFloat(o + 4, p.verts.getFloat(o + 4) + interpBins(sv, sy))
                p.verts.putFloat(o + 8, p.verts.getFloat(o + 8) + interpBins(sv, sz))
                moved(v)
            }
        }
        /** a part's bbox as [cx, cy, cz, sx, sy, sz], for fitting a borrowed part onto a different body */
        private fun partBox(p: Part): FloatArray {
            val lo = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
            val hi = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
            for (v in 0 until p.nVerts) for (a in 0..2) {
                val x = p.verts.getFloat(v * 32 + a * 4)
                if (x < lo[a]) lo[a] = x; if (x > hi[a]) hi[a] = x
            }
            return floatArrayOf((lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2, (lo[2] + hi[2]) / 2,
                hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2])
        }
        private fun copyBitmaps(from: ChrData, into: ChrData, p: Part) {
            for (t in listOf(p.tex, p.tex2, p.mask)) if (t.isNotEmpty() && t !in into.bitmaps) {
                from.bitmaps[t]?.let { bmp -> bmp.copy(bmp.config ?: Bitmap.Config.ARGB_8888, false)?.let { into.bitmaps[t] = it } }
            }
        }
        /** a donor part copied onto [base]: joints remapped by name (every MetaHuman shares the skeleton, but
         *  the remap keeps that an assumption we check, not one we bake in), positions moved/scaled by
         *  [anchor] + (pos - [donorAnchor]) * [scale] so it sits on this body instead of the donor's */
        private fun transplant(base: ChrData, donor: ChrData, p: Part, anchor: FloatArray, donorAnchor: FloatArray, scale: FloatArray): Part {
            val remap = IntArray(donor.joints.size) { base.joint(donor.joints[it].name).coerceAtLeast(0) }
            val vb = ByteBuffer.allocateDirect(p.nVerts * 32).order(ByteOrder.nativeOrder())
            val src = p.verts.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            for (v in 0 until p.nVerts) {
                val o = v * 32
                vb.putFloat(o, anchor[0] + (src.getFloat(o) - donorAnchor[0]) * scale[0])
                vb.putFloat(o + 4, anchor[1] + (src.getFloat(o + 4) - donorAnchor[1]) * scale[1])
                vb.putFloat(o + 8, anchor[2] + (src.getFloat(o + 8) - donorAnchor[2]) * scale[2])
                for (k in 12 until 24) vb.put(o + k, src.get(o + k))                 // normal, bulk, uv
                for (k in 0 until 4) vb.put(o + 24 + k, remap[src.get(o + 24 + k).toInt() and 255].toByte())
                for (k in 0 until 4) vb.put(o + 28 + k, src.get(o + 28 + k))         // weights
            }
            val ib = ByteBuffer.allocateDirect(p.idx.capacity()).order(ByteOrder.nativeOrder())
            val isrc = p.idx.duplicate(); isrc.position(0); ib.put(isrc); ib.flip()
            return Part(p.kind, p.flags or if (p.kind == TOP || p.kind == BOTTOM || p.kind == SHOES || p.kind == OUTFIT) 8 else 0,
                p.tex, p.tex2, p.mask, p.params.copyOf(), p.nVerts, vb, ib, p.nIdx)  // garments two-sided: sleeve/hem interiors were black holes
                .also { it.role = p.role; it.garment = p.garment }
        }

        /**
         * The person a [look] describes, assembled on a worker thread: the preset, with its hair/beard/moustache
         * swapped for borrowed ones, baked wardrobe garments in place of the procedural clothes, and generated
         * shoes/skirt when those styles are picked. Colour-only changes never come through here (ChrDraw tints).
         */
        private val UNDER = mapOf("mhp_celeste_hair_l_straightbangs.png" to ("mhp_tuya" to "mhp_tuya_hair_m_bobcurly.png"), "mhp_dominic_hair_s_pulledback.png" to ("mhp_victor" to "mhp_victor_hair_s_brushcut.png"))
        /** [from] as it sits on the head [donor], put on the head [host] into [to]: moved by what the nearest points of the skull differ */
        private fun fitToSkull(from: Part, to: Part, donor: Part, host: Part) {
            val n = donor.nVerts; val d = FloatArray(n * 3); val m = FloatArray(n * 3)
            for (i in 0 until n) for (q in 0..2) { d[i * 3 + q] = donor.verts.getFloat(i * 32 + q * 4); m[i * 3 + q] = host.verts.getFloat(i * 32 + q * 4) - d[i * 3 + q] }
            val bi = IntArray(6); val bd = FloatArray(6)
            for (v in 0 until from.nVerts) {
                val o = v * 32; val x = from.verts.getFloat(o); val y = from.verts.getFloat(o + 4); val z = from.verts.getFloat(o + 8); bd.fill(Float.MAX_VALUE)
                for (i in 0 until n) { val dx = x - d[i * 3]; val dy = y - d[i * 3 + 1]; val dz = z - d[i * 3 + 2]; val q = dx * dx + dy * dy + dz * dz; if (q >= bd[5]) continue; var k = 5; while (k > 0 && bd[k - 1] > q) { bd[k] = bd[k - 1]; bi[k] = bi[k - 1]; k-- }; bd[k] = q; bi[k] = i }
                var w = 0f; var mx = 0f; var my = 0f; var mz = 0f; for (k in 0..5) { val u = 1f / (bd[k] + 2e-5f); val i = bi[k] * 3; w += u; mx += u * m[i]; my += u * m[i + 1]; mz += u * m[i + 2] }
                to.verts.putFloat(o, x + mx / w); to.verts.putFloat(o + 4, y + my / w); to.verts.putFloat(o + 8, z + mz / w)
            }
        }
        fun loadLook(ctx: Context, look: Look, halfTextures: Boolean): ChrData {
            val c = load(ctx, look.preset, halfTextures)
            c.key = look.modelKey()
            if (!look.p.metahuman) { stitch(c); return c }
            // ---- hair, beard, moustache: every such part is rigid on the head joint, so a borrowed one
            // only needs mapping from the donor's face bbox onto this face's bbox, per axis. Heads
            // differ mostly in width/depth, barely in height (Asha->Bruce 1.44 x 1.31 x 1.02), and
            // the head joint sits at a different height inside each head: the old uniform face-width
            // ratio clamped to 1.12, anchored on the joint, left most styles INSIDE a broad preset's
            // scalp — bald patches, "only 3 hairs apply" (Bhoom, build 176). The clamp is now just a
            // sanity rail, wide enough for the real preset range (0.71..1.51).
            val head = restPos(c, "head") ?: return c
            val faceBox = c.parts.firstOrNull { it.kind == SKIN_FACE }?.let { partBox(it) }
            fun swap(style: Int, catalogue: List<HairPart>, role: Int) {
                if (style < 0) return                                    // the preset's own
                val entry = catalogue.getOrNull(style - 1)
                if (entry != null && entry.donor == look.preset) return  // already wearing it
                c.parts.removeAll { it.kind == HAIR && it.role == role }
                if (entry == null) return                                // none (or a style we don't know)
                val donor = cached(ctx, "${entry.donor}|$halfTextures", "characters/${entry.donor}.chr", entry.donor, halfTextures)
                val part = donor.parts.firstOrNull { it.tex == entry.tex } ?: return
                val dHead = restPos(donor, "head") ?: return
                val dFaceBox = donor.parts.firstOrNull { it.kind == SKIN_FACE }?.let { partBox(it) }
                val moved = if (faceBox != null && dFaceBox != null)
                    transplant(c, donor, part,
                        floatArrayOf(faceBox[0], faceBox[1], faceBox[2]),
                        floatArrayOf(dFaceBox[0], dFaceBox[1], dFaceBox[2]),
                        floatArrayOf(
                            (faceBox[3] / max(0.01f, dFaceBox[3])).coerceIn(0.65f, 1.60f),
                            (faceBox[4] / max(0.01f, dFaceBox[4])).coerceIn(0.65f, 1.60f),
                            (faceBox[5] / max(0.01f, dFaceBox[5])).coerceIn(0.65f, 1.60f)))
                else transplant(c, donor, part, head, dHead, floatArrayOf(1f, 1f, 1f))
                moved.role = role
                // every MetaHuman head is the same 615 points in another place: each hair goes where the skull under it went. (The box above
                // only matched the heads' outer sizes: half of the styles sank into the back of a rounder skull and left it bald)
                val hf = c.parts.firstOrNull { it.kind == SKIN_FACE }; val df = donor.parts.firstOrNull { it.kind == SKIN_FACE }
                if (hf != null && df != null && hf.nVerts == df.nVerts && moved.nVerts == part.nVerts) fitToSkull(part, moved, df, hf)
                if (role == ROLE_BEARD || role == ROLE_MUSTACHE) {
                    // facial-hair cards hug the DONOR's chin/cheeks; bbox scaling alone
                    // left them inside a broader/flatter wearer's face (Lorenzo soulpatch
                    // strip invisible on Bruce/Jorge/Aoi, Isaiah beard cheekless on
                    // Jorge — r13). Push every card vertex out along the nearest face
                    // normal until it clears the skin by 4 mm (cap 20 mm), like the
                    // garment conform clearance. Mirrors look_preview.swap_hair.
                    val face = c.parts.firstOrNull { it.kind == SKIN_FACE }
                    if (face != null) {
                        val cell = 0.02f
                        val grid = HashMap<Long, MutableList<Int>>()
                        fun key(cx: Int, cy: Int, cz: Int) =
                            ((cx + 512).toLong() shl 42) or ((cy + 512).toLong() shl 21) or (cz + 512).toLong()
                        for (v in 0 until face.nVerts) {
                            val o = v * 32
                            grid.getOrPut(key(floor(face.verts.getFloat(o) / cell).toInt(),
                                floor(face.verts.getFloat(o + 4) / cell).toInt(),
                                floor(face.verts.getFloat(o + 8) / cell).toInt())) { ArrayList() }.add(v)
                        }
                        for (v in 0 until moved.nVerts) {
                            val o = v * 32
                            val x = moved.verts.getFloat(o); val y = moved.verts.getFloat(o + 4); val z = moved.verts.getFloat(o + 8)
                            var best = -1; var bestD = Float.MAX_VALUE
                            val cx = floor(x / cell).toInt(); val cy = floor(y / cell).toInt(); val cz = floor(z / cell).toInt()
                            for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) {
                                val bucket = grid[key(cx + dx, cy + dy, cz + dz)] ?: continue
                                for (fv in bucket) {
                                    val fo = fv * 32
                                    val ddx = x - face.verts.getFloat(fo); val ddy = y - face.verts.getFloat(fo + 4); val ddz = z - face.verts.getFloat(fo + 8)
                                    val d = ddx * ddx + ddy * ddy + ddz * ddz
                                    if (d < bestD) { bestD = d; best = fv }
                                }
                            }
                            if (best < 0) continue
                            val fo = best * 32
                            var nx = face.verts.get(fo + 12) / 127f; var ny = face.verts.get(fo + 13) / 127f; var nz = face.verts.get(fo + 14) / 127f
                            val nl = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f); nx /= nl; ny /= nl; nz /= nl
                            val signed = (x - face.verts.getFloat(fo)) * nx + (y - face.verts.getFloat(fo + 4)) * ny + (z - face.verts.getFloat(fo + 8)) * nz
                            val amt = (0.004f - signed).coerceIn(0f, 0.020f)
                            if (amt > 0f) {
                                moved.verts.putFloat(o, x + nx * amt)
                                moved.verts.putFloat(o + 4, y + ny * amt)
                                moved.verts.putFloat(o + 8, z + nz * amt)
                            }
                        }
                    }
                }
                c.parts.add(moved); copyBitmaps(donor, c, moved)
            }
            swap(look.hairStyle, HairCatalogue.hair, ROLE_HAIR)
            // two styles came without their back or their sides (even on their own heads): a second one underneath makes them whole
            c.parts.filter { it.kind == HAIR && it.role == ROLE_HAIR }.firstNotNullOfOrNull { UNDER[it.tex] }?.let { (id, tex) ->
                val donor = cached(ctx, "$id|$halfTextures", "characters/$id.chr", id, halfTextures); val p = donor.parts.firstOrNull { it.tex == tex }; val df = donor.parts.firstOrNull { it.kind == SKIN_FACE }; val hf = c.parts.firstOrNull { it.kind == SKIN_FACE }
                if (p != null && df != null && hf != null && df.nVerts == hf.nVerts) { val o = floatArrayOf(0f, 0f, 0f); val m = transplant(c, donor, p, o, o, floatArrayOf(1f, 1f, 1f)); m.role = ROLE_HAIR; if (id != look.preset) fitToSkull(p, m, df, hf); c.parts.add(m); copyBitmaps(donor, c, m) }
            }
            swap(look.beardStyle, HairCatalogue.beard, ROLE_BEARD)
            swap(look.mustacheStyle, HairCatalogue.mustache, ROLE_MUSTACHE)
            // ---- baked wardrobe garments (clothing packs). Each was modelled tight on ONE medium body,
            // so a plain scale by joint positions left broad presets' skin phasing through everywhere
            // (build 164). The fit is now three things together, all on this worker thread:
            //  1. anchored scaling — tops hang from the neck, bottoms from the pelvis, shoes stay on the
            //     ground (scaling z from the floor separated torso from legs at the waist);
            //  2. conforming — every garment vertex is pushed out to a clearance shell around THIS
            //     wearer's body, region by region (sleeve to arm, trouser leg to that leg);
            //  3. covered skin is hidden (the MetaHuman way): body triangles under a garment are dropped,
            //     so nothing can phase through in motion either.
            val topGarment = Wardrobe.top.getOrNull(look.topGarment - 1)
            val bottomGarment = Wardrobe.bottom.getOrNull(look.bottomGarment - 1)
            val shoeGarment = Wardrobe.shoes.getOrNull(look.shoeGarment - 1)
            val pelvis = restPos(c, "pelvis"); val neck = restPos(c, "neck_01")
            val skinBody = c.parts.firstOrNull { it.kind == SKIN_BODY }
            // Body shell (round 6): skin has NO torso/hip surface (no chest/abdomen/
            // pelvis verts under the default clothes), so chest/waist conform had
            // nothing to fit to and Celeste wore enormous pants. The preset's OWN
            // top/bottom parts are fitted to this body: use them as torso/hip proxy.
            // wearer neck radius by angle (round 12, mirrors look_preview):
            // collar opening must sit on THIS neck; a fixed cap left a black
            // annulus at the sides/back on broad presets
            val neckProf = FloatArray(24) { 0.06f }
            if (neck != null) {
                for (sp in c.parts) {
                    if (sp.kind != SKIN_FACE && sp.kind != SKIN_BODY) continue
                    for (v in 0 until sp.nVerts) {
                        val o = v * 32
                        val x = sp.verts.getFloat(o); val y = sp.verts.getFloat(o + 4) - neck[1]
                        val z = sp.verts.getFloat(o + 8)
                        val rad = hypot(x, y)
                        if (z <= neck[2] - 0.02f || z >= neck[2] + 0.10f || rad <= 0.02f || rad >= 0.11f) continue
                        var ab = ((atan2(y, x) + PI.toFloat()) / (2f * PI.toFloat()) * 24).toInt() % 24
                        if (ab < 0) ab += 24
                        if (rad > neckProf[ab]) neckProf[ab] = rad
                    }
                }
                val rawProf = neckProf.copyOf()
                for (i in 0 until 24)
                    neckProf[i] = max(rawProf[i],
                        max(rawProf[(i + 1) % 24], rawProf[(i + 23) % 24]) * 0.92f)
            }
            val shellParts = c.parts.filter { it.kind == SKIN_BODY || it.kind == TOP || it.kind == BOTTOM }
            val body = if (skinBody != null && (topGarment != null || bottomGarment != null || shoeGarment != null))
                BodyShell(c, shellParts) else null
            val worn = ArrayList<Part>()   // fitted garment parts, for covered-skin hiding
            // piece by piece (Bhoom): an outfit garment's .chr already carries separate
            // TOP and BOTTOM parts, so wearing it in one slot takes only that slot's
            // piece — jacket with any pants, shorts with any top. onlyKind 0 = all parts.
            fun wear(g: com.blazebaal.venice.core.Garment?, onlyKind: Int = 0) {
                if (g == null || pelvis == null || neck == null) return
                val donor = cached(ctx, "${g.asset}|$halfTextures", "characters/${g.asset}", g.id, halfTextures)
                val dPelvis = restPos(donor, "pelvis") ?: return
                val dNeck = restPos(donor, "neck_01") ?: return
                for (p in donor.parts) {
                    if (p.kind != TOP && p.kind != BOTTOM && p.kind != SHOES && p.kind != OUTFIT) continue
                    if (onlyKind != 0 && p.kind != onlyKind && p.kind != OUTFIT) continue
                    // scale floors stay near 1: shrinking a top to a narrow preset pulled its
                    // shoulder seams in and left skin shoulders exposed (solid-render audit)
                    val sx = widthRatio(c, donor, if (p.kind == BOTTOM) "thigh_l" else "upperarm_l")
                        .coerceIn(if (p.kind == TOP || p.kind == OUTFIT) 0.80f else 0.78f, 1.3f)
                    val (anchor, dAnchor, sz) = when (p.kind) {
                        BOTTOM -> Triple(pelvis[2], dPelvis[2],
                            (pelvis[2] / max(0.1f, dPelvis[2])).coerceIn(0.85f, 1.2f))
                        SHOES -> Triple(0f, 0f, 1f)
                        else -> Triple(neck[2], dNeck[2],
                            ((neck[2] - pelvis[2]) / max(0.1f, dNeck[2] - dPelvis[2])).coerceIn(0.85f, 1.2f))
                    }
                    val moved = transplant(c, donor, p, floatArrayOf(0f, 0f, anchor),
                        floatArrayOf(0f, 0f, dAnchor),
                        if (p.kind == SHOES) floatArrayOf(1f, 1f, 1f) else floatArrayOf(sx, sx, sz))
                    moved.garment = true
                    moved.weldGroups = coincidentGroups(moved)
                    if (p.kind == SHOES && skinBody != null) { fitShoesToFeet(c, skinBody, moved); weldCoincident(moved) }
                    if (g.id == "fab_tshirt_lngcuf") { lengthenSleeves(c, moved); weldCoincident(moved) }
                    if (p.kind == TOP) { lengthenTop(c, moved, pelvis[2]); weldCoincident(moved) }
                    // clearance vs the clothed proxy shell; tops sit outside bottoms
                    val clearance = when (g.id) {
                        "fab_cargo" -> 0.022f; "fab_jeans" -> 0.008f; "fab_jeans_slim" -> 0.006f
                        "fab_shirt_02", "fab_shirt_03", "fab_shirt_05" -> 0.018f
                        "fab_crewneck", "fab_tshirt_3q", "fab_tshirt_lngcuf" -> 0.014f
                        else -> when (p.kind) { SHOES -> 0.012f; BOTTOM -> 0.010f; TOP -> 0.014f; else -> 0.012f }
                    }
                    body?.conform(c, moved, clearance, neck[2], pelvis[2], g.id, neckProf)
                    c.parts.add(moved); copyBitmaps(donor, c, moved)
                    worn.add(moved)
                }
            }
            if (topGarment != null) c.parts.removeAll { it.kind == TOP }
            if (bottomGarment != null) c.parts.removeAll { it.kind == BOTTOM }
            // every slot is independent: an outfit garment contributes only the
            // piece for the slot it was picked in, the other slot keeps its own
            // choice (pick it in both grids for the full outfit)
            wear(topGarment, if (topGarment?.slot == "outfit") TOP else 0)
            wear(bottomGarment, if (bottomGarment?.slot == "outfit") BOTTOM else 0)
            wear(shoeGarment)
            if (pelvis != null) layerWaist(c, worn, pelvis, topGarment?.id)
            if (pelvis != null) layerShoesAndHems(c, worn, pelvis)
            // NO waist-layering triangle drop (round 6): it cut waistbands off the
            // pants (floating ring + black side gaps). Tucked hem + waistband pull-in
            // layer cleanly without dropping cloth.
            if (body != null && skinBody != null && worn.isNotEmpty()) {
                // closed shoes hide the whole foot, else toes poke through the toe box
                val closedShoe = shoeGarment != null &&
                    shoeGarment.id !in listOf("fab_flipflops", "fab_flats")
                smoothBoundary(skinBody)
                c.parts.firstOrNull { it.kind == SKIN_FACE }?.let { smoothBoundary(it) }
                val teeTop = topGarment?.id in listOf("fab_crewneck", "fab_tshirt_3q", "fab_tshirt_lngcuf")
                val openShoe = shoeGarment?.id in listOf("fab_flipflops", "fab_flats")
                hideCoveredSkin(c, skinBody, worn, neck?.get(2) ?: 1.5f, hideFeet = closedShoe,
                    teeTop = teeTop, openShoe = openShoe, neckProf = neckProf, neckY = neck?.get(1) ?: 0f)
                // the face part extends over neck/upper chest/shoulders: unhidden, it put a
                // skin trapezoid through every top's chest
                c.parts.firstOrNull { it.kind == SKIN_FACE }?.let {
                    hideCoveredSkin(c, it, worn, neck?.get(2) ?: 1.5f, teeTop = teeTop, openShoe = openShoe,
                        neckProf = neckProf, neckY = neck?.get(1) ?: 0f)
                }
                // r13: skin two-sided (mirrors look_preview). The black star
                // at the ankle (flats/flipflops) and the wrist speck were
                // not dropped triangles: ankle/wrist crease triangles fold
                // back-facing in pose and single-sided skin culled them
                // into a star hole. Garments already render two-sided.
                for (i in c.parts.indices) {
                    val sp = c.parts[i]
                    if ((sp.kind == SKIN_BODY || sp.kind == SKIN_FACE) && !sp.twoSided) {
                        val copy = Part(sp.kind, sp.flags or 8, sp.tex, sp.tex2, sp.mask,
                            sp.params, sp.nVerts, sp.verts, sp.idx, sp.nIdx)
                        copy.role = sp.role; copy.garment = sp.garment
                        copy.weldGroups = sp.weldGroups
                        copy.basePos = sp.basePos; copy.baseNrm = sp.baseNrm
                        c.parts[i] = copy
                    }
                }
            }
            // ---- generated geometry for the procedural styles that need some
            if (shoeGarment == null && look.shoeStyle != ClothStyles.SHOE_NONE) makeShoes(c, look.shoeStyle)?.let { c.parts.add(it) }
            if (bottomGarment == null && look.bottomStyle == 4) makeSkirt(c)?.let { c.parts.add(it) }
            stitch(c)
            return c
        }
        /** shoes' thickness (m), put into their shape; the other clothes get theirs from ChrDraw */
        const val SHOE_SOLID = 0.002f
        /** the seams of everything worn (core/Cloth), last of all */
        private fun stitch(c: ChrData) {
            val at = FloatArray(c.joints.size * 3); val count = IntArray(c.joints.size)
            for (j in c.joints) if (j.parent >= 0) { count[j.parent]++; for (k in 0..2) at[j.parent * 3 + k] += j.rest[12 + k] }
            for (i in c.joints.indices) for (k in 0..2) at[i * 3 + k] = if (count[i] == 0) c.joints[i].rest[12 + k] else (c.joints[i].rest[12 + k] + at[i * 3 + k] / count[i]) * 0.5f
            for (p in c.parts) if (p.kind == TOP || p.kind == BOTTOM || p.kind == OUTFIT || p.kind == RB_BODY || p.kind == SHOES && p.garment)
                com.blazebaal.venice.core.Cloth.stitch(p.verts, p.nVerts, p.kind == SHOES, SHOE_SOLID) { v, o -> val j = dominantJoint(p, v); for (k in 0..2) o[k] = at[j * 3 + k] }
        }
        private fun widthRatio(base: ChrData, donor: ChrData, joint: String): Float {
            val a = restPos(base, joint); val b = restPos(donor, joint)
            if (a == null || b == null || abs(b[0]) < 0.03f) return 1f
            return (abs(a[0]) / abs(b[0])).coerceIn(0.8f, 1.25f)
        }

        /** Scale each shoe to the wearer's foot (width about the foot centre, length about
         *  the heel, a little toe room). Donor shoes were short on longer-footed presets:
         *  toes poked through almost every closed shoe (round-4 audit). */
        private fun fitShoesToFeet(c: ChrData, skin: Part, shoe: Part) {
            for (side in listOf("_l", "_r")) {
                var fx0 = Float.MAX_VALUE; var fx1 = -Float.MAX_VALUE
                var fy0 = Float.MAX_VALUE; var fy1 = -Float.MAX_VALUE
                for (v in 0 until skin.nVerts) {
                    val jn = c.joints[dominantJoint(skin, v)].name
                    if (!jn.endsWith(side) || ("foot" !in jn && "ball" !in jn)) continue
                    val o = v * 32
                    fx0 = min(fx0, skin.verts.getFloat(o)); fx1 = max(fx1, skin.verts.getFloat(o))
                    fy0 = min(fy0, skin.verts.getFloat(o + 4)); fy1 = max(fy1, skin.verts.getFloat(o + 4))
                }
                if (fx1 <= fx0) continue
                val neg = fx0 + fx1 < 0f
                var sx0 = Float.MAX_VALUE; var sx1 = -Float.MAX_VALUE
                var sy0 = Float.MAX_VALUE; var sy1 = -Float.MAX_VALUE
                for (v in 0 until shoe.nVerts) {
                    val o = v * 32; val x = shoe.verts.getFloat(o)
                    if ((x < 0f) != neg) continue
                    sx0 = min(sx0, x); sx1 = max(sx1, x)
                    sy0 = min(sy0, shoe.verts.getFloat(o + 4)); sy1 = max(sy1, shoe.verts.getFloat(o + 4))
                }
                if (sx1 <= sx0) continue
                val kx = ((fx1 - fx0 + 0.024f) / max(0.01f, sx1 - sx0)).coerceIn(0.85f, 1.35f)
                val ky = ((fy1 - fy0 + 0.03f) / max(0.01f, sy1 - sy0)).coerceIn(0.85f, 1.4f)
                for (v in 0 until shoe.nVerts) {
                    val o = v * 32; val x = shoe.verts.getFloat(o)
                    if ((x < 0f) != neg) continue
                    shoe.verts.putFloat(o, (fx0 + fx1) / 2 + (x - (sx0 + sx1) / 2) * kx)
                    shoe.verts.putFloat(o + 4, fy1 + 0.008f + (shoe.verts.getFloat(o + 4) - sy1) * ky)
                }
            }
        }


        /** Waist layering (round 7, mirrors look_preview): conform alone left the
         *  top's waist recessed INSIDE the bottom's fly/waistband at front centre
         *  (jeans front -0.156 vs crewneck -0.138 on Celeste), so the fly poked
         *  through the hem as a spike. Guarantee radial order in the overlap band:
         *  top verts sit >= 1 cm outside the bottom surface at the same angle/z
         *  bin (bottom within +-4 cm in z counts, for hip/pocket corners). Push is
         *  neighbour-smoothed, then the guarantee restored. Tee hem boundary loops
         *  are levelled to the hem line (they waved +-1 cm = teeth at zoom). */
        private fun layerWaist(c: ChrData, worn: List<Part>, pelvis: FloatArray, topId: String?) {
            val tops = worn.filter { it.kind == TOP }
            val bots = worn.filter { it.kind == BOTTOM }
            if (tops.isEmpty() || bots.isEmpty()) return
            val pelvisZ = pelvis[2]; val yc = pelvis[1]
            val nb = 48; val z0 = pelvisZ - 0.08f
            fun px(p: Part, v: Int) = p.verts.getFloat(v * 32)
            fun py(p: Part, v: Int) = p.verts.getFloat(v * 32 + 4)
            fun pz(p: Part, v: Int) = p.verts.getFloat(v * 32 + 8)
            fun abin(x: Float, y: Float): Int {
                var a = ((atan2(y - yc, x) + PI.toFloat()) / (2f * PI.toFloat()) * nb).toInt() % nb
                if (a < 0) a += nb
                return a
            }
            fun zbin(z: Float) = ((z - z0) / 0.02f).toInt().coerceIn(0, 11)
            var surf = Array(12) { FloatArray(nb) }
            for (b in bots) for (v in 0 until b.nVerts) {
                val r = hypot(px(b, v), py(b, v) - yc)
                val zb = zbin(pz(b, v)); val ab = abin(px(b, v), py(b, v))
                if (r > surf[zb][ab]) surf[zb][ab] = r
            }
            repeat(3) {  // fill empty angle bins from same-z neighbours only
                val prev = surf
                surf = Array(12) { z -> FloatArray(nb) { a ->
                    max(prev[z][a], max(prev[z][(a + 1) % nb], prev[z][(a + nb - 1) % nb]) * 0.995f)
                } }
            }
            run {  // bottom within +-4 cm in z counts
                val prev = surf
                surf = Array(12) { z -> FloatArray(nb) { a ->
                    var m = 0f
                    for (dz in -2..2) m = max(m, prev[(z + dz).coerceIn(0, 11)][a])
                    m
                } }
            }
            for (q in tops) {
                val push = FloatArray(q.nVerts * 2)
                val need = FloatArray(q.nVerts); val fade = FloatArray(q.nVerts)
                val sel = BooleanArray(q.nVerts)
                // a hem has two layers: the one that looks inwards stops 6 mm short of the outer one. Pushed out to the same
                // place they showed through each other in patches
                fun out(v: Int): Float { val x = px(q, v); val y = py(q, v) - yc; val n = (q.verts.get(v * 32 + 12) * x + q.verts.get(v * 32 + 13) * y) / 127f
                    return 0.015f + 0.003f * (n / hypot(x, y).coerceAtLeast(1e-4f) * 2f).coerceIn(-1f, 1f) }
                for (v in 0 until q.nVerts) {
                    val z = pz(q, v)
                    val torso = regionOf(c.joints[dominantJoint(q, v)].name) == REG_TORSO
                    if (!((torso || (abs(px(q, v)) < 0.34f && z < pelvisZ + 0.02f)) &&
                            z > z0 && z < pelvisZ + 0.09f)) continue
                    sel[v] = true
                    fade[v] = ((pelvisZ + 0.09f - z) / 0.04f).coerceIn(0f, 1f)
                    val r = hypot(px(q, v), py(q, v) - yc)
                    need[v] = (surf[zbin(z)][abin(px(q, v), py(q, v))] + out(v) - r) * fade[v]
                    if (need[v] > 0f && r > 1e-6f) {
                        push[v * 2] = px(q, v) / r * need[v]
                        push[v * 2 + 1] = (py(q, v) - yc) / r * need[v]
                    }
                }
                val idx = q.indexList()
                repeat(3) {
                    val acc = FloatArray(push.size); val cnt = IntArray(q.nVerts)
                    var t = 0
                    while (t + 2 < idx.size) {
                        for (k in 0 until 3) for (m in 0 until 3) if (m != k) {
                            val a = idx[t + k]; val b = idx[t + m]
                            acc[a * 2] += push[b * 2]; acc[a * 2 + 1] += push[b * 2 + 1]
                        }
                        for (k in 0 until 3) cnt[idx[t + k]] += 2
                        t += 3
                    }
                    for (v in 0 until q.nVerts) if (cnt[v] > 0) for (k in 0 until 2)
                        push[v * 2 + k] = push[v * 2 + k] * 0.5f + acc[v * 2 + k] / cnt[v] * 0.5f
                }
                for (v in 0 until q.nVerts) {
                    q.verts.putFloat(v * 32, px(q, v) + push[v * 2])
                    q.verts.putFloat(v * 32 + 4, py(q, v) + push[v * 2 + 1])
                }
                // smoothing dilutes the push; restore the guarantee
                for (v in 0 until q.nVerts) if (sel[v] && need[v] > 0f) {
                    val r = hypot(px(q, v), py(q, v) - yc)
                    val need2 = (surf[zbin(pz(q, v))][abin(px(q, v), py(q, v))] + out(v) - r) * fade[v]
                    if (need2 > 0f && r > 1e-6f) {
                        q.verts.putFloat(v * 32, px(q, v) + px(q, v) / r * need2)
                        q.verts.putFloat(v * 32 + 4, py(q, v) + (py(q, v) - yc) / r * need2)
                    }
                }
                weldCoincident(q)
                if (topId in listOf("fab_crewneck", "fab_tshirt_3q", "fab_tshirt_lngcuf",
                        "fab_hoodie", "fab_shirt_02", "fab_street12")) {
                    val boundary = BooleanArray(q.nVerts); for (v in boundaryPairs(q)) boundary[v] = true
                    // tees level to the hem line; hoodie/shirt/jacket (r12)
                    // level to their own median hem height — the wide light
                    // hoodie band + pointed flap was boundary verts waving
                    val hemZs = ArrayList<Float>()
                    for (v in 0 until q.nVerts)
                        if (boundary[v] && pz(q, v) < pelvisZ - 0.01f && abs(px(q, v)) < 0.36f)
                            hemZs.add(pz(q, v))
                    if (hemZs.isNotEmpty()) {
                        hemZs.sort()
                        val targetZ = if (topId in listOf("fab_crewneck", "fab_tshirt_3q",
                                "fab_tshirt_lngcuf")) pelvisZ - 0.045f else hemZs[hemZs.size / 2]
                        for (v in 0 until q.nVerts)
                            if (boundary[v] && pz(q, v) < pelvisZ - 0.01f && abs(px(q, v)) < 0.36f)
                                q.verts.putFloat(v * 32 + 8, pz(q, v) + (targetZ - pz(q, v)) * 0.8f)
                    }
                    weldCoincident(q)
                }
            }
        }

        /** Where the cloth ends, as vertex pairs. Not where only its picture is cut: those seams used to count too, and the hem's
         *  levelling folded the ribbed band's upper seam down onto its lower edge (the saw-toothed hem). */
        private fun boundaryPairs(p: Part): IntArray = com.blazebaal.venice.core.Cloth.ends(p.indexList(), p.welded())

        /** Boots tuck + bottom hem loop levelling (round 12, mirrors
         *  look_preview): jeans/cargo leg surface sat OUTSIDE the boot shaft
         *  at the sides/back — the teal specks on boots were jeans poking
         *  through (boot texture has no teal). Tuck the pant leg inside any
         *  tall shoe. Shorts hem boundary waved into a pointy inner flap on
         *  Grace; smooth boundary z along its own loop. */
        private fun layerShoesAndHems(c: ChrData, worn: List<Part>, pelvis: FloatArray) {
            val bots = worn.filter { it.kind == BOTTOM }
            val shoes = worn.filter { it.kind == SHOES }
            if (bots.isEmpty()) return
            if (shoes.isNotEmpty()) {
                var shoeTop = 0f
                for (q in shoes) for (v in 0 until q.nVerts)
                    shoeTop = max(shoeTop, q.verts.getFloat(v * 32 + 8))
                if (shoeTop > 0.14f) for (q in bots) {
                    for (side in listOf("_l", "_r")) {
                        val calf = restPos(c, "calf$side") ?: continue
                        for (v in 0 until q.nVerts) {
                            val o = v * 32
                            val x = q.verts.getFloat(o); val y = q.verts.getFloat(o + 4)
                            val z = q.verts.getFloat(o + 8)
                            if ((x < 0f) != (calf[0] < 0f) || z >= shoeTop + 0.10f) continue
                            val fade = ((shoeTop + 0.10f - z) / 0.08f).coerceIn(0f, 1f)
                            val k = 1f - 0.40f * fade
                            q.verts.putFloat(o, calf[0] + (x - calf[0]) * k)
                            q.verts.putFloat(o + 4, calf[1] + (y - calf[1]) * k)
                        }
                        // r13: scaling about the calf axis barely moves the
                        // MEDIAL jeans wall (it sits ~2 cm from the axis), so
                        // on Celeste/Grace it stayed coincident with the
                        // boot's medial shaft wall — a teal drip down the
                        // inner boot. Cap the pant-leg radius at the shoe's
                        // own shaft radius profile (per angle, shoe verts
                        // above the foot) minus 7 mm, fading above the shaft.
                        val bins = Array(24) { ArrayList<Float>() }
                        for (sh in shoes) for (v in 0 until sh.nVerts) {
                            val o = v * 32
                            val x = sh.verts.getFloat(o); val y = sh.verts.getFloat(o + 4)
                            val z = sh.verts.getFloat(o + 8)
                            if ((x < 0f) != (calf[0] < 0f) || z <= 0.09f || z >= shoeTop + 0.01f) continue
                            val relX = x - calf[0]; val relY = y - calf[1]
                            var ab = ((atan2(relY, relX) + PI.toFloat()) / (2f * PI.toFloat()) * 24).toInt() % 24
                            if (ab < 0) ab += 24
                            bins[ab].add(hypot(relX, relY))
                        }
                        val prof = FloatArray(24) { Float.NaN }
                        for (i in 0 until 24) if (bins[i].size >= 3) {
                            bins[i].sort()
                            prof[i] = bins[i][(bins[i].size * 0.20f).toInt().coerceIn(0, bins[i].size - 1)]
                        }
                        if (!prof.any { !it.isNaN() }) continue
                        for (i in 0 until 24) if (prof[i].isNaN()) {
                            var best = -1; var bestD = Int.MAX_VALUE
                            for (j in 0 until 24) if (!prof[j].isNaN()) {
                                val d = min(abs(j - i), 24 - abs(j - i))
                                if (d < bestD) { bestD = d; best = j }
                            }
                            prof[i] = prof[best]
                        }
                        for (v in 0 until q.nVerts) {
                            val o = v * 32
                            val x = q.verts.getFloat(o); val y = q.verts.getFloat(o + 4)
                            val z = q.verts.getFloat(o + 8)
                            if ((x < 0f) != (calf[0] < 0f) || z >= shoeTop + 0.10f) continue
                            val relX = x - calf[0]; val relY = y - calf[1]
                            val rad = hypot(relX, relY)
                            if (rad <= 1e-6f) continue
                            var ab = ((atan2(relY, relX) + PI.toFloat()) / (2f * PI.toFloat()) * 24).toInt() % 24
                            if (ab < 0) ab += 24
                            val cap = prof[ab] - 0.018f  // r14: teal speck inner boot
                            if (rad <= cap) continue
                            val capFade = ((shoeTop + 0.06f - z) / 0.06f).coerceIn(0f, 1f)
                            val newRad = rad + (cap - rad) * capFade
                            q.verts.putFloat(o, calf[0] + relX / rad * newRad)
                            q.verts.putFloat(o + 4, calf[1] + relY / rad * newRad)
                        }
                    }
                    weldCoincident(q)
                }
            }
            for (q in bots) {
                val be = boundaryPairs(q)
                if (be.isEmpty()) continue
                val pairs = ArrayList<Int>()
                var i = 0
                while (i + 1 < be.size) {
                    val a = be[i]; val b = be[i + 1]
                    if (q.verts.getFloat(a * 32 + 8) < pelvis[2] - 0.15f &&
                        q.verts.getFloat(b * 32 + 8) < pelvis[2] - 0.15f) { pairs.add(a); pairs.add(b) }
                    i += 2
                }
                if (pairs.isEmpty()) continue
                repeat(6) {
                    val acc = FloatArray(q.nVerts); val cnt = IntArray(q.nVerts)
                    var j = 0
                    while (j + 1 < pairs.size) {
                        val a = pairs[j]; val b = pairs[j + 1]
                        acc[a] += q.verts.getFloat(b * 32 + 8)
                        acc[b] += q.verts.getFloat(a * 32 + 8)
                        cnt[a]++; cnt[b]++; j += 2
                    }
                    for (v in 0 until q.nVerts) if (cnt[v] > 0) {
                        val cur = q.verts.getFloat(v * 32 + 8)
                        q.verts.putFloat(v * 32 + 8, cur + (acc[v] / cnt[v] - cur) * 0.30f)
                    }
                }
                // r13: ankle hem boundary still waved into pointy teeth
                // over the ankle (Grace/Celeste yoga). Level the low
                // boundary loop to its own per-side hem height (20th
                // percentile: inseam boundary verts run up the leg and
                // dragged a median above the hem); only verts already
                // near that height move.
                val bnd = HashSet<Int>()
                var bi = 0
                while (bi + 1 < be.size) { bnd.add(be[bi]); bnd.add(be[bi + 1]); bi += 2 }
                for (sgn in listOf(1f, -1f)) {
                    val sideV = bnd.filter {
                        q.verts.getFloat(it * 32) * sgn > 0f &&
                            q.verts.getFloat(it * 32 + 8) < 0.22f
                    }
                    if (sideV.size < 6) continue
                    val zs = sideV.map { q.verts.getFloat(it * 32 + 8) }.sorted()
                    val med = zs[(zs.size * 0.20f).toInt().coerceIn(0, zs.size - 1)]
                    for (v in sideV) {
                        val z = q.verts.getFloat(v * 32 + 8)
                        if (abs(z - med) < 0.04f)
                            q.verts.putFloat(v * 32 + 8, z + (med - z) * 0.8f)
                    }
                }
                weldCoincident(q)
            }
        }

        /** Long-torso presets left top hems above the waistband (grey/white bands, pointed
         *  centre flap): stretch the lower top so the hem reaches below the pelvis, level
         *  it, and pin hem verts to the pelvis joint so thigh weights can't drag it down. */
        private fun lengthenTop(c: ChrData, p: Part, pelvisZ: Float) {
            val zs = ArrayList<Float>()
            for (v in 0 until p.nVerts)
                if (regionOf(c.joints[dominantJoint(p, v)].name) == REG_TORSO)
                    zs.add(p.verts.getFloat(v * 32 + 8))
            if (zs.isEmpty()) return
            zs.sort()
            val hem = zs[(zs.size * 0.04f).toInt().coerceIn(0, zs.size - 1)]
            val target = pelvisZ - 0.06f
            val ext = if (hem > target) min(0.13f, hem - target) else 0f
            val pelvisIdx = c.joint("pelvis")
            // how much of a vertex hangs on an arm: a sleeve's end is as low as the hem, and was pulled down with it, up to 13 cm
            // off the arm (a pointed tongue under the wrist, seen with the hands behind the back)
            val armish = BooleanArray(c.joints.size) { regionOf(c.joints[it].name).let { r -> r == REG_ARM_L || r == REG_ARM_R } && !c.joints[it].name.startsWith("clavicle") }
            for (v in 0 until p.nVerts) {
                val o = v * 32
                var z = p.verts.getFloat(o + 8)
                var arm = 0f; for (k in 0 until 4) if (armish[p.verts.get(o + 24 + k).toInt() and 255]) arm += (p.verts.get(o + 28 + k).toInt() and 255) / 255f
                if (ext > 0f) {
                    // r12: ramp over the whole lower top stretched the hem
                    // band away from the body panel edge (wide light hoodie
                    // band, pointed flap). Translate the lower top uniformly;
                    // ramp only across the mid-torso.
                    val f = ((pelvisZ + 0.30f - z) / 0.20f).coerceIn(0f, 1f)
                    z -= ext * f * (1f - arm).coerceAtLeast(0f)
                }
                // round 7: soft-compress the hem band toward the hem line.
                // Round 6 flattened every torso vert below pelvis+0.02 onto one
                // plane; the collapsed band boundary-smoothed into a V-notch at
                // front centre and the jeans fly spiked through it in every tile.
                // only what hangs below the hem line: up to 3 cm over the pelvis it all used to be drawn down too, so of two
                // neighbours one jumped 5 cm and the other stayed (zigzag checks, the ribbed band folded under the hoodie)
                val hemZ = pelvisZ - 0.045f
                if (regionOf(c.joints[dominantJoint(p, v)].name) == REG_TORSO && z < hemZ) {
                    z = hemZ + (z - hemZ) * 0.35f  // r12: max(...,0) flattened below-hem verts onto the line = pointed hoodie flap
                }
                if (abs(p.verts.getFloat(o)) < 0.26f && arm < 0.5f) {
                    if (pelvisIdx >= 0 && z < pelvisZ + 0.06f) {
                        for (k in 0 until 4) {
                            p.verts.put(o + 24 + k, pelvisIdx.toByte())
                            p.verts.put(o + 28 + k, if (k == 0) 255.toByte() else 0)
                        }
                    }
                }
                p.verts.putFloat(o + 8, z)
            }
        }

        /** Long-cuff tee: donor sleeves end mid-forearm on longer-armed presets (bare
         *  forearm band under a "long" sleeve, clip_audit round 5). Stretch the sleeve
         *  past the elbow to the wrist. Mirrors look_preview.assemble_fixed. */
        private fun lengthenSleeves(c: ChrData, p: Part) {
            for (side in listOf("_l", "_r")) {
                val ua = restPos(c, "upperarm$side") ?: continue
                val la = restPos(c, "lowerarm$side") ?: continue
                val ha = restPos(c, "hand$side") ?: continue
                fun sOf(x: Float, y: Float, z: Float) = armS(x, y, z, ua, la, ha)[0]
                val sElbow = armElbowS(ua, la); val sWrist = sElbow + armElbowS(la, ha)
                val ss = ArrayList<Float>()
                for (v in 0 until p.nVerts) {
                    val jn = c.joints[dominantJoint(p, v)].name
                    if (jn == "upperarm$side" || jn == "lowerarm$side") {
                        val o = v * 32
                        ss.add(sOf(p.verts.getFloat(o), p.verts.getFloat(o + 4), p.verts.getFloat(o + 8)))
                    }
                }
                if (ss.size < 10) continue
                ss.sort()
                val sEnd = ss[(ss.size * 0.98f).toInt().coerceIn(0, ss.size - 1)]
                if (sEnd <= sElbow + 0.03f || sEnd >= sWrist - 0.02f) continue
                val k = (sWrist - 0.02f - sElbow) / (sEnd - sElbow)
                for (v in 0 until p.nVerts) {
                    val jn = c.joints[dominantJoint(p, v)].name
                    if (jn != "upperarm$side" && jn != "lowerarm$side") continue
                    val o = v * 32
                    val a = armS(p.verts.getFloat(o), p.verts.getFloat(o + 4), p.verts.getFloat(o + 8), ua, la, ha)
                    val s = a[0]
                    if (s <= sElbow) continue
                    val d = (s - sElbow) * (k - 1f)
                    p.verts.putFloat(o, p.verts.getFloat(o) + a[4] * d)
                    p.verts.putFloat(o + 4, p.verts.getFloat(o + 4) + a[5] * d)
                    p.verts.putFloat(o + 8, p.verts.getFloat(o + 8) + a[6] * d)
                }
            }
        }

        // body regions for garment conforming / skin hiding: a sleeve answers to its arm, a trouser
        // leg to that leg, everything else to the torso
        const val REG_TORSO = 0; const val REG_ARM_L = 1; const val REG_ARM_R = 2
        const val REG_LEG_L = 3; const val REG_LEG_R = 4
        fun regionOf(joint: String): Int = when {
            // fingers included (round 6): without them finger verts fell into REG_TORSO
            // and waistband/chest conform pulled toward the hands
            joint.endsWith("_l") && ("arm" in joint || "clavicle" in joint || "hand" in joint ||
                "thumb" in joint || "index" in joint || "middle" in joint || "ring" in joint ||
                "pinky" in joint) -> REG_ARM_L
            joint.endsWith("_r") && ("arm" in joint || "clavicle" in joint || "hand" in joint ||
                "thumb" in joint || "index" in joint || "middle" in joint || "ring" in joint ||
                "pinky" in joint) -> REG_ARM_R
            joint.endsWith("_l") && ("thigh" in joint || "calf" in joint || "foot" in joint || "ball" in joint) -> REG_LEG_L
            joint.endsWith("_r") && ("thigh" in joint || "calf" in joint || "foot" in joint || "ball" in joint) -> REG_LEG_R
            else -> REG_TORSO
        }
        fun Part.indexList(): IntArray {
            val out = IntArray(nIdx); val b = idx.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until nIdx) out[i] = if (idx32) b.getInt(i * 4) else b.getShort(i * 2).toInt() and 0xffff
            return out
        }
        fun dominantJoint(p: Part, v: Int): Int {
            val o = v * 32; var best = 0; var bw = -1
            for (k in 0 until 4) { val w = p.verts.get(o + 28 + k).toInt() and 255
                if (w > bw) { bw = w; best = p.verts.get(o + 24 + k).toInt() and 255 } }
            return best
        }

        /** Groups of vertices at EXACTLY the same position: UV-seam splits.
         *  Every fitting stage moves verts by joint/normal/region, so seam
         *  twins drift apart — measured up to 57 mm at hems, 35 mm at cuffs
         *  (round 11, look_preview). That separation IS the black inner-elbow
         *  triangles, the seam lines and the pointed side-hem flaps: holes
         *  between shells that were coincident in the donor. Capture the
         *  groups right after transplant (uniform scale keeps twins exact),
         *  then weldCoincident after every stage. */
        fun coincidentGroups(p: Part): Array<IntArray> {
            val seen = HashMap<String, MutableList<Int>>()
            for (v in 0 until p.nVerts) {
                val o = v * 32
                val key = "${p.verts.getFloat(o).toBits()},${p.verts.getFloat(o + 4).toBits()}," +
                    "${p.verts.getFloat(o + 8).toBits()}"
                seen.getOrPut(key) { ArrayList() }.add(v)
            }
            return seen.values.filter { it.size > 1 }.map { it.toIntArray() }.toTypedArray()
        }

        /** Average coincident groups' skin-weight rows: seam twins must skin
         *  identically or they tear apart in pose. */
        fun weldWeightRows(p: Part, w: FloatArray, nj: Int) {
            val groups = p.weldGroups ?: return
            for (g in groups) {
                for (j in 0 until nj) {
                    var sum = 0f
                    for (v in g) sum += w[v * nj + j]
                    val avg = sum / g.size
                    for (v in g) w[v * nj + j] = avg
                }
            }
        }

        /** Average each coincident group back to one position. */
        fun weldCoincident(p: Part) {
            val groups = p.weldGroups ?: return
            for (g in groups) {
                var x = 0f; var y = 0f; var z = 0f
                for (v in g) {
                    val o = v * 32
                    x += p.verts.getFloat(o); y += p.verts.getFloat(o + 4); z += p.verts.getFloat(o + 8)
                }
                x /= g.size; y /= g.size; z /= g.size
                for (v in g) {
                    val o = v * 32
                    p.verts.putFloat(o, x); p.verts.putFloat(o + 4, y); p.verts.putFloat(o + 8, z)
                }
            }
        }

        /** Pairs of vertices within [radius] metres (spatial smoothing across shells). */
        fun pairsWithin(p: Part, radius: Float): IntArray {
            val grid = HashMap<Long, MutableList<Int>>()
            fun key(x: Float, y: Float, z: Float): Long {
                val cx = floor(x / radius).toLong() + 512; val cy = floor(y / radius).toLong() + 512
                val cz = floor(z / radius).toLong() + 512
                return (cx shl 42) or (cy shl 21) or cz
            }
            for (v in 0 until p.nVerts) {
                val o = v * 32
                grid.getOrPut(key(p.verts.getFloat(o), p.verts.getFloat(o + 4), p.verts.getFloat(o + 8))) { ArrayList() }.add(v)
            }
            val out = ArrayList<Int>()
            val r2 = radius * radius
            for (v in 0 until p.nVerts) {
                val o = v * 32
                val x = p.verts.getFloat(o); val y = p.verts.getFloat(o + 4); val z = p.verts.getFloat(o + 8)
                val cx = floor(x / radius).toInt(); val cy = floor(y / radius).toInt(); val cz = floor(z / radius).toInt()
                for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) {
                    val cell = grid[key((cx + dx) * radius, (cy + dy) * radius, (cz + dz) * radius)] ?: continue
                    for (u in cell) {
                        if (u <= v) continue
                        val uo = u * 32
                        val ddx = x - p.verts.getFloat(uo); val ddy = y - p.verts.getFloat(uo + 4)
                        val ddz = z - p.verts.getFloat(uo + 8)
                        if (ddx * ddx + ddy * ddy + ddz * ddz < r2) { out.add(v); out.add(u) }
                    }
                }
            }
            return out.toIntArray()
        }

        /** Smooth a part's boundary loops (skin forearm top edge was jagged teeth
         *  where the default sleeve used to cover it; garment hems/cuffs likewise). */
        fun smoothBoundary(p: Part, iterations: Int = 3, blend: Float = 0.25f, collarZ: Float = Float.MAX_VALUE,
                           gentle: BooleanArray? = null) {
            val idx = p.indexList()
            val be = com.blazebaal.venice.core.Cloth.ends(idx, p.welded())
            if (be.isEmpty()) return
            repeat(iterations) {
                val acc = FloatArray(p.nVerts * 3); val cnt = IntArray(p.nVerts)
                var i = 0
                while (i + 1 < be.size) {
                    val a = be[i]; val b = be[i + 1]
                    for (k in 0 until 3) {
                        acc[a * 3 + k] += p.verts.getFloat(b * 32 + k * 4)
                        acc[b * 3 + k] += p.verts.getFloat(a * 32 + k * 4)
                    }
                    cnt[a]++; cnt[b]++; i += 2
                }
                for (v in 0 until p.nVerts) if (cnt[v] > 0) {
                    val o = v * 32
                    // collar barely moves: full blend scalloped it into teeth (round 7);
                    // sleeve panel edges barely move either (round 11: boundary
                    // smoothing shrank the underarm edge and opened the elbow hole)
                    val bf = if (p.verts.getFloat(o + 8) > collarZ || gentle?.get(v) == true)
                        min(blend, 0.08f) else blend
                    for (k in 0 until 3) {
                        val cur = p.verts.getFloat(o + k * 4)
                        p.verts.putFloat(o + k * 4, cur + (acc[v * 3 + k] / cnt[v] - cur) * bf)
                    }
                }
            }
        }

        /** The wearer's body surface, gridded by region, to conform garments onto
         *  (worker thread). Skin + the preset's own fitted top/bottom as torso/hip
         *  proxy (skin has no torso surface). Proxy top contributes torso verts only:
         *  its short sleeves dragged long cuffs off the arm. */
        class BodyShell(c: ChrData, shellParts: List<Part>) {
            private val pos: FloatArray
            private val nrm: FloatArray
            private val shellJoint: Array<String>
            private val grids = Array(5) { HashMap<Long, MutableList<Int>>() }
            init {
                val pp = ArrayList<Float>(); val nn = ArrayList<Float>()
                val jj = ArrayList<String>()
                // region per joint once, not string scans per shell vertex
                val jointRegion = IntArray(c.joints.size) { regionOf(c.joints[it].name) }
                for (sp in shellParts) {
                    for (v in 0 until sp.nVerts) {
                        val dj = dominantJoint(sp, v)
                        val r = jointRegion[dj]
                        if (sp.kind == TOP && r != REG_TORSO) continue
                        // r12: hand/finger skin in the arm shell made cuffs
                        // conform to the hand surface (street12 cuff radius
                        // 0.076-0.10 vs donor 0.041 = wide black band)
                        val jn = c.joints[dj].name
                        if (jn.startsWith("hand") || jn.startsWith("thumb") ||
                            jn.startsWith("index") || jn.startsWith("middle") ||
                            jn.startsWith("ring") || jn.startsWith("pinky")) continue
                        jj.add(jn)
                        val o = v * 32
                        val vi = pp.size / 3
                        for (k in 0 until 3) {
                            pp.add(sp.verts.getFloat(o + k * 4))
                            nn.add(sp.verts.get(o + 12 + k) / 127f)
                        }
                        grids[r].getOrPut(cellKey(pp[vi * 3], pp[vi * 3 + 1], pp[vi * 3 + 2])) { ArrayList() }.add(vi)
                    }
                }
                pos = pp.toFloatArray(); nrm = nn.toFloatArray(); shellJoint = jj.toTypedArray()
            }
            private fun cellKey(x: Float, y: Float, z: Float): Long {
                val cx = floor(x / CELL).toLong() + 512; val cy = floor(y / CELL).toLong() + 512
                val cz = floor(z / CELL).toLong() + 512
                return (cx shl 42) or (cy shl 21) or cz
            }

            /** Fit [p] to this body, mirroring look_preview.assemble_fixed (round 6):
             *  panel/cuff/ring pre-shaping, TWO-WAY conform (push out to [clearance]
             *  AND pull in toward it — push-only left Celeste in enormous pants),
             *  spatial smoothing across shells (pocket flaps tore away), boundary-loop
             *  smoothing, waist pin, limb-axis weights + spatial weight smoothing so
             *  shells cannot tear apart in pose ("strappi"). */
            fun conform(c: ChrData, p: Part, clearance: Float, neckZ: Float, pelvisZ: Float, garmentId: String,
                        neckProf: FloatArray) {
                fun px(v: Int) = p.verts.getFloat(v * 32)
                fun py(v: Int) = p.verts.getFloat(v * 32 + 4)
                fun pz(v: Int) = p.verts.getFloat(v * 32 + 8)
                fun setP(v: Int, x: Float, y: Float, z: Float) {
                    p.verts.putFloat(v * 32, x); p.verts.putFloat(v * 32 + 4, y); p.verts.putFloat(v * 32 + 8, z)
                }
                fun jname(v: Int) = c.joints[dominantJoint(p, v)].name
                if (p.kind == BOTTOM) {
                    // Waistband height cap (round 7): donor waistbands reach
                    // pelvis+0.15 and the old upward front-panel stretch pushed
                    // the fly in FRONT of the top's recessed waist — the centre
                    // spike through every hem. Soft-compress above pelvis+0.03
                    // (band tops out near pelvis+0.065, under the draped hem).
                    for (v in 0 until p.nVerts) {
                        val z = pz(v)
                        if (z > pelvisZ + 0.03f)
                            setP(v, px(v), py(v), pelvisZ + 0.03f + (z - pelvisZ - 0.03f) * 0.30f)
                    }
                    weldCoincident(p)
                }
                if (p.kind == TOP || p.kind == OUTFIT) {
                    for (side in listOf("_l", "_r")) {
                        val ua = restPos(c, "upperarm$side") ?: continue
                        val la = restPos(c, "lowerarm$side") ?: continue
                        val ha = restPos(c, "hand$side") ?: continue
                        // arc-length cache: ring filters asked sOf for every arm
                        // vert in every 3 cm bin (25x armS per vert). Cached
                        // values are exact; moved verts are invalidated below.
                        val sCache = FloatArray(p.nVerts) { Float.NaN }
                        fun sOf(v: Int): Float {
                            if (sCache[v].isNaN()) sCache[v] = armS(px(v), py(v), pz(v), ua, la, ha)[0]
                            return sCache[v]
                        }
                        val arm = (0 until p.nVerts).filter {
                            val jn = jname(it); jn == "upperarm$side" || jn == "lowerarm$side"
                        }
                        if (arm.size < 10) continue
                        val ss = arm.map { sOf(it) }.sorted()
                        val sEnd = ss[(ss.size * 0.98f).toInt().coerceIn(0, ss.size - 1)]
                        val sElbow = armElbowS(ua, la)
                        // r12: only sleeves ending well short of the wrist get a
                        // small 1.5 cm extension; the generic +4 cm stretched
                        // cuff ribbing into a wide flared band (street12) and
                        // pushed lngcuf cuffs past the wrist onto the hand
                        val sWrist = sElbow + armElbowS(la, ha)
                        if (sEnd >= sElbow + 0.02f && sEnd < sWrist - 0.07f) for (v in arm) {
                            val a = armS(px(v), py(v), pz(v), ua, la, ha)
                            val ext = ((a[0] - (sEnd - 0.08f)) / 0.08f).coerceIn(0f, 1f) * 0.015f
                            if (ext > 0f) { setP(v, px(v) + a[4] * ext, py(v) + a[5] * ext, pz(v) + a[6] * ext); sCache[v] = Float.NaN }
                        }
                        weldCoincident(p); sCache.fill(Float.NaN)
                        // centre sleeve rings on the piecewise arm axis, shift
                        // interpolated along arc length (r12: per-bin step
                        // shifts tore shells at bin edges = dark elbow slit)
                        centreRings(p, arm, { sOf(it) }, ua, la, ha, 0.25f, 0.55f) { sCache[it] = Float.NaN }
                        weldCoincident(p)
                    }
                }
                // r13 collar feather (mirrors look_preview): conform fades
                // out toward the collar ring by distance below it / outside
                // the neck profile. The r12 hard exemption box re-zeroed
                // after push smoothing stepped the push field at the box
                // edge — Jorge/Bruce wore the band as a folded flap.
                val neckY = restPos(c, "neck_01")?.get(1) ?: 0f
                fun collarFeather(v: Int): Float {
                    if (regionOf(jname(v)) != REG_TORSO) return 1f
                    val relX = px(v); val relY = py(v) - neckY
                    val rad = hypot(relX, relY)
                    var ab = ((atan2(relY, relX) + PI.toFloat()) / (2f * PI.toFloat()) * 24).toInt() % 24
                    if (ab < 0) ab += 24
                    return max((neckZ - 0.04f - pz(v)) / 0.10f,
                        (rad - (neckProf[ab] + 0.015f)) / 0.06f).coerceIn(0f, 1f)
                }
                val push = FloatArray(p.nVerts * 3)
                for (v in 0 until p.nVerts) {
                    val x = px(v); val y = py(v); val z = pz(v)
                    val o = v * 32
                    val gx = p.verts.get(o + 12) / 127f; val gy = p.verts.get(o + 13) / 127f
                    val gz = p.verts.get(o + 14) / 127f
                    val region = regionOf(jname(v))
                    val grid = grids[region]
                    var bestD = 0.22f; var best = -1
                    val cx = floor(x / CELL).toInt(); val cy = floor(y / CELL).toInt(); val cz = floor(z / CELL).toInt()
                    for (dx in -5..5) for (dy in -5..5) for (dz in -5..5) {
                        val cell = grid[cellKey((cx + dx) * CELL, (cy + dy) * CELL, (cz + dz) * CELL)] ?: continue
                        for (bv in cell) {
                            val ddx = x - pos[bv * 3]; val ddy = y - pos[bv * 3 + 1]; val ddz = z - pos[bv * 3 + 2]
                            val d = sqrt(ddx * ddx + ddy * ddy + ddz * ddz)
                            if (d < bestD) { bestD = d; best = bv }
                        }
                    }
                    if (best < 0) continue
                    val bx = nrm[best * 3]; val by = nrm[best * 3 + 1]; val bz = nrm[best * 3 + 2]
                    val clear = (x - pos[best * 3]) * bx + (y - pos[best * 3 + 1]) * by + (z - pos[best * 3 + 2]) * bz
                    val align = gx * bx + gy * by + gz * bz
                    var tgt = clearance; var pullFrac = 0.65f
                    if (p.kind == BOTTOM && z > pelvisZ - 0.02f) { tgt = 0.006f; pullFrac = 1f }  // waistband tight
                    if (p.kind == TOP && z < pelvisZ + 0.10f) { tgt = 0.030f; pullFrac = 0.65f }  // hem drapes OVER waistband
                    if ((p.kind == TOP || p.kind == OUTFIT) && region != REG_TORSO) {
                        tgt = max(tgt, 0.011f)  // sleeve (r12: 0.024 ballooned sleeves to 2x donor radius)
                        // sleeves keep donor looseness (round 11): full pull-in
                        // shrank the sleeve panel edge away from the torso panel,
                        // opening a black slit at the inner elbow in arms-down pose
                        pullFrac = min(pullFrac, 0.35f)
                    }
                    // shoulder cap (round 10): deltoid panel verts conformed to the
                    // torso shell and pull-in shrank the cap onto the shoulder
                    // point; cap intersected the panel in pose (seam holes)
                    if ((p.kind == TOP || p.kind == OUTFIT) && z > neckZ - 0.20f && abs(x) > 0.10f) {
                        tgt = max(tgt, 0.018f); pullFrac = 0f  // r12: was 0.026
                    }
                    var amt = (tgt - clear).coerceIn(0f, 0.055f)
                    if (amt <= 0f) {
                        val excess = clear - (tgt + 0.010f)  // deadband: natural folds stay
                        // design-offset verts (pocket flaps, cuff rolls) are not pulled flat
                        if (excess > 0f && (excess < 0.05f || pullFrac >= 1f))
                            amt = -min(excess * pullFrac, 0.07f)
                    }
                    if (amt == 0f || clear < -0.06f) continue
                    if (amt > 0f && align <= 0f) continue
                    if (amt < 0f && align <= 0.4f) continue
                    if (region == REG_TORSO && z > neckZ - 0.15f && abs(x) < 0.12f) amt *= 0.25f  // collar, not shoulder point
                    // r12: tee collar band is never conformed — the push along
                    // its up-facing normal (z zeroed) spread the flat donor
                    // ribbing into a standing wavy ring. r13: feathered, and
                    // pull-in feathered harder than push-out (Jorge shelf).
                    if (garmentId in setOf("fab_crewneck", "fab_tshirt_3q", "fab_tshirt_lngcuf")) {
                        val feather = collarFeather(v)
                        amt *= if (amt < 0f) feather * feather else feather
                    }
                    push[v * 3] = gx * amt; push[v * 3 + 1] = gy * amt
                    push[v * 3 + 2] = if (p.kind == SHOES) gz * amt else 0f  // horizontal only off shoes
                }
                // smooth the push field over mesh neighbours, then spatially across
                // shells (pocket flaps / cuff rolls tore away from leg/sleeve)
                val idx = p.indexList()
                repeat(4) {
                    val acc = FloatArray(push.size); val cnt = IntArray(p.nVerts)
                    var t = 0
                    while (t + 2 < idx.size) {
                        for (k in 0 until 3) {
                            val a = idx[t + k]
                            for (m in 0 until 3) if (m != k) {
                                val b = idx[t + m]
                                acc[a * 3] += push[b * 3]; acc[a * 3 + 1] += push[b * 3 + 1]; acc[a * 3 + 2] += push[b * 3 + 2]
                            }
                            cnt[a] += 2
                        }
                        t += 3
                    }
                    for (v in 0 until p.nVerts) if (cnt[v] > 0) for (k in 0 until 3)
                        push[v * 3 + k] = push[v * 3 + k] * 0.5f + acc[v * 3 + k] / cnt[v] * 0.5f
                }
                val pairs = pairsWithin(p, 0.05f)
                repeat(4) {
                    val acc = FloatArray(push.size); val cnt = IntArray(p.nVerts)
                    var i = 0
                    while (i + 1 < pairs.size) {
                        val a = pairs[i]; val b = pairs[i + 1]
                        for (k in 0 until 3) {
                            acc[a * 3 + k] += push[b * 3 + k]
                            acc[b * 3 + k] += push[a * 3 + k]
                        }
                        cnt[a]++; cnt[b]++; i += 2
                    }
                    for (v in 0 until p.nVerts) if (cnt[v] > 0) for (k in 0 until 3)
                        push[v * 3 + k] = push[v * 3 + k] * 0.5f + acc[v * 3 + k] / cnt[v] * 0.5f
                }
                // smoothing leaks chest/shoulder push into the collar band;
                // re-apply the feather (not a hard zero: that step was the
                // folded-flap fold line on Jorge/Bruce)
                if (garmentId in setOf("fab_crewneck", "fab_tshirt_3q", "fab_tshirt_lngcuf"))
                    for (v in 0 until p.nVerts) {
                        val feather = collarFeather(v)
                        push[v * 3] *= feather; push[v * 3 + 1] *= feather; push[v * 3 + 2] *= feather
                    }
                for (v in 0 until p.nVerts) setP(v, px(v) + push[v * 3], py(v) + push[v * 3 + 1], pz(v) + push[v * 3 + 2])
                weldCoincident(p)
                if (p.kind != SHOES) {
                    val gentle = BooleanArray(p.nVerts) { regionOf(jname(it)) != REG_TORSO }
                    smoothBoundary(p, 4, 0.22f, neckZ - 0.12f, gentle)  // round 7: 6x0.35 scalloped collar/cuffs
                }
                weldCoincident(p)
                if (p.kind == TOP || p.kind == OUTFIT) {
                    // Round 8 sleeve finish (mirrors look_preview): re-centre rings
                    // on the piecewise axis after conform, then guarantee sleeve
                    // radius >= wearer arm radius + 1.2 cm per arc-length bin, so
                    // forearm skin exits through the cuff centre, not beside it.
                    for (side in listOf("_l", "_r")) {
                        val ua = restPos(c, "upperarm$side") ?: continue
                        val la = restPos(c, "lowerarm$side") ?: continue
                        val ha = restPos(c, "hand$side") ?: continue
                        val arm = (0 until p.nVerts).filter {
                            val jn = jname(it); jn == "upperarm$side" || jn == "lowerarm$side"
                        }
                        if (arm.size < 10) continue
                        // arc-length cache: ring filters asked sOf for every arm
                        // vert in every 3 cm bin (25x armS per vert). Cached
                        // values are exact; moved verts are invalidated below.
                        val sCache = FloatArray(p.nVerts) { Float.NaN }
                        fun sOf(v: Int): Float {
                            if (sCache[v].isNaN()) sCache[v] = armS(px(v), py(v), pz(v), ua, la, ha)[0]
                            return sCache[v]
                        }
                        centreRings(p, arm, { sOf(it) }, ua, la, ha, 0.2f, 0.35f) { sCache[it] = Float.NaN }
                        // wearer arm radius per bin from the body shell
                        val region = if (side == "_l") REG_ARM_L else REG_ARM_R
                        val shellIdx = ArrayList<Int>()
                        for (cell in grids[region].values) for (bv in cell)
                            if (shellJoint[bv] == "upperarm$side" || shellJoint[bv] == "lowerarm$side")
                                shellIdx.add(bv)
                        if (shellIdx.size < 10) continue
                        val shellS = FloatArray(shellIdx.size)
                        val shellR = FloatArray(shellIdx.size)
                        for ((i, bv) in shellIdx.withIndex()) {
                            val a = armS(pos[bv * 3], pos[bv * 3 + 1], pos[bv * 3 + 2], ua, la, ha)
                            shellS[i] = a[0]
                            val dx = pos[bv * 3] - a[1]; val dy = pos[bv * 3 + 1] - a[2]
                            val dz = pos[bv * 3 + 2] - a[3]
                            shellR[i] = sqrt(dx * dx + dy * dy + dz * dz)
                        }
                        // r12: want interpolated per-vertex along s (per-bin
                        // steps tore shells), slimmer margins: fitted sleeve
                        // radius was ~0.09-0.10 vs donor 0.051 (balloon,
                        // bunching, cuff flare)
                        val wants = FloatArray(25) { Float.NaN }
                        for (i in 0 until 25) {
                            val lo = i * 0.03f
                            val radii = ArrayList<Float>()
                            for (j in shellIdx.indices)
                                if (shellS[j] >= lo - 0.015f && shellS[j] < lo + 0.045f) radii.add(shellR[j])
                            if (radii.size < 4) continue
                            radii.sort()
                            val sElbow = armElbowS(ua, la)
                            val elbowBonus = 0.004f * exp(-((lo + 0.015f - sElbow) / 0.07f).let { it * it })
                            // r14: crewneck cap bins +12 mm (deltoid slit, mirrors look_preview)
                            val capB = if (garmentId == "fab_crewneck") 0.012f else 0.006f
                            wants[i] = radii[(radii.size * 0.92f).toInt().coerceIn(0, radii.size - 1)] + 0.007f +
                                (if (lo < 0.12f) capB else 0f) + elbowBonus
                        }
                        if (wants.any { !it.isNaN() }) {
                            for (i in 0 until 25) if (wants[i].isNaN()) {
                                var best = -1; var bestD = Int.MAX_VALUE
                                for (j in 0 until 25) if (!wants[j].isNaN() && abs(j - i) < bestD) {
                                    bestD = abs(j - i); best = j
                                }
                                wants[i] = wants[best]
                            }
                            for (v in arm) {
                                val want = interpBins(sOf(v), wants)
                                val a = armS(px(v), py(v), pz(v), ua, la, ha)
                                var rx = px(v) - a[1]; var ry = py(v) - a[2]; var rz = pz(v) - a[3]
                                val along = rx * a[4] + ry * a[5] + rz * a[6]
                                rx -= a[4] * along; ry -= a[5] * along; rz -= a[6] * along
                                val dist = sqrt(rx * rx + ry * ry + rz * rz)
                                if (dist > 1e-4f && dist < want) {
                                    val amt = min(want - dist, 0.035f) * 0.9f / dist
                                    setP(v, px(v) + rx * amt, py(v) + ry * amt, pz(v) + rz * amt)
                                    sCache[v] = Float.NaN
                                }
                            }
                        }
                        // Medial sleeve expansion (round 11, mirrors look_preview):
                        // unconditional push of medial sleeve verts toward the
                        // torso, profiled along the arm, closes the inner-elbow
                        // slit between sleeve panel edge and torso panel.
                        for (v in arm) {
                            val a = armS(px(v), py(v), pz(v), ua, la, ha)
                            var rx = px(v) - a[1]; var ry = py(v) - a[2]; var rz = pz(v) - a[3]
                            val along = rx * a[4] + ry * a[5] + rz * a[6]
                            rx -= a[4] * along; ry -= a[5] * along; rz -= a[6] * along
                            val dist = sqrt(rx * rx + ry * ry + rz * rz)
                            val medial = if (ua[0] > 0f) rx < -0.01f else rx > 0.01f
                            val prof = sin(((a[0] - 0.06f) / 0.42f).coerceIn(0f, 1f) * PI.toFloat())
                            if (medial && dist > 1e-4f && prof > 0f) {
                                val amt = 0.006f * prof / dist  // r12: was 0.018 (balloon contributor)
                                setP(v, px(v) + rx * amt, py(v) + ry * amt, pz(v) + rz * amt)
                            }
                        }
                    }
                }
                weldCoincident(p)
                if (p.kind == BOTTOM) {
                    // Leg radius guarantee (r13, mirrors look_preview, same
                    // idea as the sleeve finish): skin-tight donor bottoms
                    // (yoga on every preset, cargo on Bruce) fitted INSIDE
                    // the calf skin — median tube radius 0.029 vs skin 0.041
                    // on Grace. Skin hiding masked it except at the hem,
                    // where kept ankle skin patched beside the tube and the
                    // hem read as a point. Grow the leg tube to skin radius
                    // + 6 mm per arc-length bin along thigh->calf->foot.
                    for (side in listOf("_l", "_r")) {
                        val th = restPos(c, "thigh$side") ?: continue
                        val ca = restPos(c, "calf$side") ?: continue
                        val ft = restPos(c, "foot$side") ?: continue
                        val leg = (0 until p.nVerts).filter {
                            val jn = jname(it); jn == "thigh$side" || jn == "calf$side"
                        }
                        if (leg.size < 10) continue
                        val region = if (side == "_l") REG_LEG_L else REG_LEG_R
                        val shellIdx = ArrayList<Int>()
                        for (cell in grids[region].values) for (bv in cell)
                            if (shellJoint[bv] == "thigh$side" || shellJoint[bv] == "calf$side")
                                shellIdx.add(bv)
                        if (shellIdx.size < 10) continue
                        val shellS = FloatArray(shellIdx.size)
                        val shellR = FloatArray(shellIdx.size)
                        for ((i, bv) in shellIdx.withIndex()) {
                            val a = armS(pos[bv * 3], pos[bv * 3 + 1], pos[bv * 3 + 2], th, ca, ft)
                            shellS[i] = a[0]
                            val dx = pos[bv * 3] - a[1]; val dy = pos[bv * 3 + 1] - a[2]
                            val dz = pos[bv * 3 + 2] - a[3]
                            shellR[i] = sqrt(dx * dx + dy * dy + dz * dz)
                        }
                        val wants = FloatArray(30) { Float.NaN }
                        for (i in 0 until 30) {
                            val lo = i * 0.03f
                            val radii = ArrayList<Float>()
                            for (j in shellIdx.indices)
                                if (shellS[j] >= lo - 0.015f && shellS[j] < lo + 0.045f) radii.add(shellR[j])
                            if (radii.size < 4) continue
                            radii.sort()
                            wants[i] = radii[(radii.size * 0.92f).toInt().coerceIn(0, radii.size - 1)] + 0.006f
                        }
                        if (!wants.any { !it.isNaN() }) continue
                        for (i in 0 until 30) if (wants[i].isNaN()) {
                            var best = -1; var bestD = Int.MAX_VALUE
                            for (j in 0 until 30) if (!wants[j].isNaN() && abs(j - i) < bestD) {
                                bestD = abs(j - i); best = j
                            }
                            wants[i] = wants[best]
                        }
                        for (v in leg) {
                            val a = armS(px(v), py(v), pz(v), th, ca, ft)
                            val want = interpBins(a[0], wants)
                            var rx = px(v) - a[1]; var ry = py(v) - a[2]; var rz = pz(v) - a[3]
                            val along = rx * a[4] + ry * a[5] + rz * a[6]
                            rx -= a[4] * along; ry -= a[5] * along; rz -= a[6] * along
                            val dist = sqrt(rx * rx + ry * ry + rz * rz)
                            if (dist > 1e-4f && dist < want) {
                                val amt = min(want - dist, 0.035f) * 0.9f / dist
                                setP(v, px(v) + rx * amt, py(v) + ry * amt, pz(v) + rz * amt)
                            }
                        }
                    }
                    weldCoincident(p)
                }
                if (garmentId in setOf("fab_crewneck", "fab_tshirt_3q", "fab_tshirt_lngcuf")) {
                    // Collar annulus (round 11, mirrors look_preview): fitted
                    // collar opening ~3 cm wider than the neck showed garment
                    // interior as a black crescent front/back. Lift the collar
                    // band toward the head (graded, chest untouched below) and
                    // cap its radius mildly so the ribbing meets the neck skin.
                    // r13: ELLIPTICAL cap (mirrors look_preview). The r12
                    // radial cap pulled the band's side points ~3 cm inward
                    // on broad presets — the opening's side point sits on
                    // the trapezius slope at |x| ~0.13, not on the neck
                    // cylinder — folding the band into a flap standing off
                    // the chest with dark slits where it tore from the panel
                    // (Jorge). Cap x wide, y tight front/back, loosening
                    // below the ribbing so the chest is untouched.
                    for (v in 0 until p.nVerts) {
                        if (pz(v) <= neckZ - 0.10f || abs(px(v)) >= 0.16f) continue
                        if (regionOf(jname(v)) != REG_TORSO) continue
                        val relX = px(v); val relY = py(v) - neckY
                        val fade = ((pz(v) - (neckZ - 0.07f)) / 0.05f).coerceIn(0f, 1f)
                        val ax = max(neckProf[0], neckProf[12]) + 0.028f + 0.020f * (1f - fade)
                        val ay = (if (relY < 0f) neckProf[6] - 0.012f else neckProf[18] + 0.002f) +
                            0.020f * (1f - fade)
                        val e = sqrt((relX / ax) * (relX / ax) + (relY / ay) * (relY / ay))
                        if (e <= 1f) continue
                        val scale = 1f + (1f / max(e, 1e-6f) - 1f) * fade
                        setP(v, relX * scale, neckY + relY * scale, pz(v))
                    }
                    weldCoincident(p)
                    // collar boundary loop smoothing along its own loop
                    // (r13: xyz gentle — z-only left xy teeth on the band
                    // edge, Jorge wings / Grace back; strong xy Laplacian
                    // shrank the ring into a fold)
                    val be = boundaryPairs(p)
                    val cpairs = ArrayList<Int>()
                    var bi = 0
                    while (bi + 1 < be.size) {
                        val a = be[bi]; val b = be[bi + 1]
                        if (pz(a) > neckZ - 0.06f && pz(b) > neckZ - 0.06f &&
                            abs(px(a)) < 0.16f && abs(px(b)) < 0.16f) { cpairs.add(a); cpairs.add(b) }
                        bi += 2
                    }
                    if (cpairs.isNotEmpty()) {
                        repeat(6) {
                            val acc = FloatArray(p.nVerts * 3); val cnt = IntArray(p.nVerts)
                            var j = 0
                            while (j + 1 < cpairs.size) {
                                val a = cpairs[j]; val b = cpairs[j + 1]
                                for (k in 0 until 3) {
                                    acc[a * 3 + k] += p.verts.getFloat(b * 32 + k * 4)
                                    acc[b * 3 + k] += p.verts.getFloat(a * 32 + k * 4)
                                }
                                cnt[a]++; cnt[b]++; j += 2
                            }
                            for (v in 0 until p.nVerts) if (cnt[v] > 0)
                                setP(v, px(v) + (acc[v * 3] / cnt[v] - px(v)) * 0.20f,
                                    py(v) + (acc[v * 3 + 1] / cnt[v] - py(v)) * 0.20f,
                                    pz(v) + (acc[v * 3 + 2] / cnt[v] - pz(v)) * 0.20f)
                        }
                        weldCoincident(p)
                    }
                    // r14 shoulder-slope z conform (mirrors look_preview):
                    // conform push is horizontal only, so the tee kept the
                    // donor's neck-to-shoulder drop — on Aoi/Walter the slope
                    // sat below the trapezius (skin trapezoids, wide scoop),
                    // on Jorge the band side points stood up as wings. Move
                    // up-facing collar/slope verts in z toward the wearer's
                    // own-top shell surface at the same xy (+12 mm, p92 of
                    // the 16 nearest shell verts), capped both ways.
                    val shellZone = ArrayList<Int>()
                    for (i in shellJoint.indices) {
                        if (regionOf(shellJoint[i]) != REG_TORSO) continue
                        val sz = pos[i * 3 + 2]
                        if (sz > neckZ - 0.20f && sz < neckZ + 0.07f && abs(pos[i * 3]) < 0.24f)
                            shellZone.add(i)
                    }
                    if (shellZone.size > 20) {
                        val bnd = BooleanArray(p.nVerts)
                        val be2 = boundaryPairs(p)
                        var bi2 = 0
                        while (bi2 + 1 < be2.size) { bnd[be2[bi2]] = true; bnd[be2[bi2 + 1]] = true; bi2 += 2 }
                        val dz = FloatArray(p.nVerts)
                        val sel = ArrayList<Int>()
                        for (v in 0 until p.nVerts) {
                            if (regionOf(jname(v)) != REG_TORSO) continue
                            val z = pz(v)
                            if (z <= neckZ - 0.17f || z >= neckZ + 0.03f) continue
                            val relX = px(v); val relY = py(v) - neckY
                            val rad = hypot(relX, relY)
                            if (rad >= 0.21f) continue
                            if (p.verts.get(v * 32 + 14) / 127f <= 0.20f && !bnd[v]) continue
                            // 16 nearest shell verts in xy (insertion, no allocs)
                            val nd = FloatArray(16) { Float.MAX_VALUE }
                            val nz2 = FloatArray(16)
                            var nNear = 0
                            for (i in shellZone) {
                                val dx = pos[i * 3] - px(v); val dy = pos[i * 3 + 1] - py(v)
                                val d2 = dx * dx + dy * dy
                                if (d2 >= nd[15]) continue
                                var k = 15
                                while (k > 0 && nd[k - 1] > d2) {
                                    nd[k] = nd[k - 1]; nz2[k] = nz2[k - 1]; k--
                                }
                                nd[k] = d2; nz2[k] = pos[i * 3 + 2]
                                if (nNear < 16) nNear++
                            }
                            var nOk = 0
                            while (nOk < nNear && nd[nOk] < 0.045f * 0.045f) nOk++
                            if (nOk < 4) continue
                            val zs = nz2.copyOf(nOk).sorted()
                            val fp = (zs.size - 1) * 0.92f
                            val lo = fp.toInt()
                            val top = zs[lo] + (zs[min(lo + 1, zs.size - 1)] - zs[lo]) * (fp - lo)
                            val feather = ((0.21f - rad) / 0.06f).coerceIn(0f, 1f) *
                                ((z - (neckZ - 0.17f)) / 0.07f).coerceIn(0f, 1f)
                            dz[v] = (top + 0.012f - z).coerceIn(-0.016f, 0.045f) * feather
                            sel.add(v)
                        }
                        if (sel.isNotEmpty()) {
                            val raw = dz.copyOf()
                            val idx2 = p.indexList()
                            repeat(2) {
                                val acc = FloatArray(p.nVerts); val cnt = IntArray(p.nVerts)
                                var t = 0
                                while (t + 2 < idx2.size) {
                                    for (k in 0 until 3) for (m in 0 until 3) if (m != k) {
                                        acc[idx2[t + k]] += dz[idx2[t + m]]; cnt[idx2[t + k]]++
                                    }
                                    t += 3
                                }
                                for (v in 0 until p.nVerts)
                                    dz[v] = if (cnt[v] > 0) dz[v] * 0.5f + acc[v] / cnt[v] * 0.5f
                                            else dz[v] * 0.5f
                            }
                            // smoothing dilutes the lift below the trapezius
                            for (v in sel) dz[v] = max(dz[v], raw[v] * 0.85f)
                            for (v in 0 until p.nVerts) if (dz[v] != 0f)
                                setP(v, px(v), py(v), pz(v) + dz[v])
                            weldCoincident(p)
                            // level the collar loop z along itself (lift peaks
                            // at the ring side points, shell there is neck skin)
                            val be3 = boundaryPairs(p)
                            val cp3 = ArrayList<Int>()
                            var bi3 = 0
                            while (bi3 + 1 < be3.size) {
                                val a = be3[bi3]; val b = be3[bi3 + 1]
                                if (pz(a) > neckZ - 0.08f && pz(b) > neckZ - 0.08f &&
                                    abs(px(a)) < 0.17f && abs(px(b)) < 0.17f) { cp3.add(a); cp3.add(b) }
                                bi3 += 2
                            }
                            if (cp3.isNotEmpty()) {
                                repeat(4) {
                                    val acc = FloatArray(p.nVerts); val cnt = IntArray(p.nVerts)
                                    var j = 0
                                    while (j + 1 < cp3.size) {
                                        val a = cp3[j]; val b = cp3[j + 1]
                                        acc[a] += pz(b); acc[b] += pz(a); cnt[a]++; cnt[b]++; j += 2
                                    }
                                    for (v in 0 until p.nVerts) if (cnt[v] > 0)
                                        setP(v, px(v), py(v), pz(v) + (acc[v] / cnt[v] - pz(v)) * 0.25f)
                                }
                                weldCoincident(p)
                            }
                        }
                    }
                }
                // pose tears: waistband=spine vs pants=pelvis separated in animation
                if (p.kind == BOTTOM) {
                    val pelvisIdx = c.joint("pelvis")
                    if (pelvisIdx >= 0) for (v in 0 until p.nVerts) if (pz(v) > pelvisZ - 0.02f) {
                        val o = v * 32
                        for (k in 0 until 4) {
                            p.verts.put(o + 24 + k, pelvisIdx.toByte())
                            p.verts.put(o + 28 + k, if (k == 0) 255.toByte() else 0)
                        }
                    }
                }
                // limb weights from axis position: baked weights jump between shells
                // at elbow/knee and tear in pose; a smooth axis blend cannot
                for (side in listOf("_l", "_r")) {
                    val ua = restPos(c, "upperarm$side"); val la = restPos(c, "lowerarm$side")
                    val ha = restPos(c, "hand$side")
                    val iUa = c.joint("upperarm$side"); val iLa = c.joint("lowerarm$side"); val iHa = c.joint("hand$side")
                    if (ua != null && la != null && ha != null && iUa >= 0 && iLa >= 0 && iHa >= 0) {
                        val sEl = armElbowS(ua, la)
                        val sWr = sEl + armElbowS(la, ha)
                        for (v in 0 until p.nVerts) {
                            val jn = jname(v)
                            if (jn != "upperarm$side" && jn != "lowerarm$side" && jn != "hand$side") continue
                            val s = armS(px(v), py(v), pz(v), ua, la, ha)[0]
                            val wLa = ((s - (sEl - 0.09f)) / 0.18f).coerceIn(0f, 1f)  // r12: donor blends ~0.24 m; 0.12 creased at elbow
                            val wHa = ((s - (sWr - 0.02f)) / 0.04f).coerceIn(0f, 1f)
                            val o = v * 32
                            p.verts.put(o + 24, iUa.toByte()); p.verts.put(o + 25, iLa.toByte())
                            p.verts.put(o + 26, iHa.toByte()); p.verts.put(o + 27, iUa.toByte())
                            p.verts.put(o + 28, ((1 - wLa) * 255).toInt().toByte())
                            p.verts.put(o + 29, (wLa * (1 - wHa) * 255).toInt().toByte())
                            p.verts.put(o + 30, (wLa * wHa * 255).toInt().toByte())
                            p.verts.put(o + 31, 0)
                        }
                    }
                    val th = restPos(c, "thigh$side"); val ca = restPos(c, "calf$side")
                    val iTh = c.joint("thigh$side"); val iCa = c.joint("calf$side")
                    if (th != null && ca != null && iTh >= 0 && iCa >= 0) {
                        for (v in 0 until p.nVerts) {
                            val jn = jname(v)
                            if (jn != "thigh$side" && jn != "calf$side") continue
                            val wCa = (((ca[2] + 0.07f) - pz(v)) / 0.14f).coerceIn(0f, 1f)
                            val o = v * 32
                            p.verts.put(o + 24, iTh.toByte()); p.verts.put(o + 25, iCa.toByte())
                            p.verts.put(o + 26, iTh.toByte()); p.verts.put(o + 27, iTh.toByte())
                            p.verts.put(o + 28, ((1 - wCa) * 255).toInt().toByte())
                            p.verts.put(o + 29, (wCa * 255).toInt().toByte())
                            p.verts.put(o + 30, 0); p.verts.put(o + 31, 0)
                        }
                    }
                }
                // spatial weight smoothing so neighbouring shells move together
                val nj = c.joints.size
                val w = FloatArray(p.nVerts * nj)
                for (v in 0 until p.nVerts) {
                    val o = v * 32
                    for (k in 0 until 4)
                        w[v * nj + (p.verts.get(o + 24 + k).toInt() and 255)] +=
                            (p.verts.get(o + 28 + k).toInt() and 255) / 255f
                }
                if (p.kind == TOP || p.kind == OUTFIT) {
                    // shoulder seam blend (round 10): cap 100% upperarm vs panel
                    // spine/clavicle opened black seam holes in pose; blend cap
                    // verts toward the clavicle by arc length (full upperarm s>=0.18)
                    for (side in listOf("_l", "_r")) {
                        val ua = restPos(c, "upperarm$side"); val la = restPos(c, "lowerarm$side")
                        val ha = restPos(c, "hand$side"); val iCl = c.joint("clavicle$side")
                        if (ua == null || la == null || ha == null || iCl < 0) continue
                        for (v in 0 until p.nVerts) {
                            val jn = jname(v)
                            if (jn != "upperarm$side" && jn != "clavicle$side" && jn != "spine_04") continue
                            if (abs(px(v)) <= 0.08f || pz(v) <= neckZ - 0.25f) continue
                            if ((px(v) < 0) != (ua[0] < 0)) continue
                            val s = armS(px(v), py(v), pz(v), ua, la, ha)[0]
                            val wc = 0.55f * ((0.18f - s) / 0.18f).coerceIn(0f, 1f)
                            if (wc <= 0f) continue
                            for (j in 0 until nj) w[v * nj + j] *= (1 - wc)
                            w[v * nj + iCl] += wc
                        }
                    }
                }
                // r12 weight redistribution (mirrors look_preview): bottoms
                // pelvis<->thigh graded by height (thigh-weighted cargo front
                // rotated through the tee hem in pose = white patch; hard
                // pelvis/thigh seam creased shorts inner thigh); tops
                // pelvis<->spine_02 at the hem (100% pelvis hem vs spine body
                // sheared into the pointed hoodie flap)
                if (p.kind == BOTTOM) {
                    val iPel = c.joint("pelvis")
                    val iThL = c.joint("thigh_l"); val iThR = c.joint("thigh_r")
                    if (iPel >= 0 && iThL >= 0 && iThR >= 0) for (v in 0 until p.nVerts) {
                        if (abs(px(v)) <= 0.03f || pz(v) >= pelvisZ + 0.04f) continue
                        val iTh = if (px(v) > 0f) iThL else iThR
                        val wTh = ((pelvisZ + 0.02f - pz(v)) / 0.18f).coerceIn(0f, 1f)
                        val mass = w[v * nj + iPel] + w[v * nj + iTh]
                        if (mass <= 0f) continue
                        w[v * nj + iTh] = mass * wTh
                        w[v * nj + iPel] = mass * (1f - wTh)
                    }
                }
                if (p.kind == TOP || p.kind == OUTFIT) {
                    val iPel = c.joint("pelvis"); val iSp = c.joint("spine_02")
                    if (iPel >= 0 && iSp >= 0) for (v in 0 until p.nVerts) {
                        if (abs(px(v)) >= 0.30f || pz(v) <= pelvisZ - 0.10f ||
                            pz(v) >= pelvisZ + 0.16f) continue
                        val wSp = ((pz(v) - (pelvisZ - 0.06f)) / 0.18f).coerceIn(0f, 1f)
                        val mass = w[v * nj + iPel] + w[v * nj + iSp]
                        if (mass <= 0f) continue
                        w[v * nj + iSp] = mass * wSp
                        w[v * nj + iPel] = mass * (1f - wSp)
                    }
                    // the hem goes with the thighs as much as the trousers under it do (the same grade as above), the two
                    // sides into each other across the middle: sitting down, the thighs came up through a hem that stayed on the
                    // pelvis, and what was left of it over the jeans was a jagged line
                    val iThL = c.joint("thigh_l"); val iThR = c.joint("thigh_r")
                    if (iPel >= 0 && iThL >= 0 && iThR >= 0) for (v in 0 until p.nVerts) {
                        val wTh = ((pelvisZ + 0.02f - pz(v)) / 0.18f).coerceIn(0f, 1f)
                        if (wTh <= 0f || regionOf(jname(v)) == REG_ARM_L || regionOf(jname(v)) == REG_ARM_R) continue
                        val mass = w[v * nj + iPel]; val left = (0.5f + px(v) / 0.12f).coerceIn(0f, 1f)
                        w[v * nj + iPel] = mass * (1f - wTh); w[v * nj + iThL] += mass * wTh * left; w[v * nj + iThR] += mass * wTh * (1f - left)
                    }
                }
                weldWeightRows(p, w, nj)
                // r12: 0.06/3 passes (was 0.04/2) — panel shells gapped in pose
                val wpairs = pairsWithin(p, 0.06f)
                // smooth only joints this part actually uses (a garment touches
                // ~15 of ~65 joints; the rest of the matrix is zeros and stays
                // zero). Top-4 selection below still scans every joint: its
                // zero-weight tie order is load-bearing.
                val usedJoints = (0 until nj).filter { j ->
                    var any = false
                    for (v in 0 until p.nVerts) if (w[v * nj + j] != 0f) { any = true; break }
                    any
                }
                repeat(3) {
                    val acc = FloatArray(w.size); val cnt = IntArray(p.nVerts)
                    var i = 0
                    while (i + 1 < wpairs.size) {
                        val a = wpairs[i]; val b = wpairs[i + 1]
                        for (j in usedJoints) {
                            acc[a * nj + j] += w[b * nj + j]
                            acc[b * nj + j] += w[a * nj + j]
                        }
                        cnt[a]++; cnt[b]++; i += 2
                    }
                    for (v in 0 until p.nVerts) if (cnt[v] > 0) for (j in usedJoints)
                        w[v * nj + j] = w[v * nj + j] * 0.5f + acc[v * nj + j] / cnt[v] * 0.5f
                }
                weldWeightRows(p, w, nj)
                // r12 cross-side cleanup: spatial smoothing dragged opposite-
                // thigh mass across the crotch (Grace shorts pointy flap);
                // a vert clearly on one side carries no opposite limb mass
                for (base in listOf("thigh", "calf", "foot", "upperarm", "lowerarm", "hand", "clavicle")) {
                    val iL = c.joint(base + "_l"); val iR = c.joint(base + "_r")
                    if (iL < 0 || iR < 0 || base == "thigh" && p.kind != BOTTOM) continue
                    for (v in 0 until p.nVerts) {
                        if (px(v) > 0.005f && w[v * nj + iR] > 0f) {
                            w[v * nj + iL] += w[v * nj + iR]; w[v * nj + iR] = 0f
                        } else if (px(v) < -0.005f && w[v * nj + iL] > 0f) {
                            w[v * nj + iR] += w[v * nj + iL]; w[v * nj + iL] = 0f
                        }
                    }
                }
                for (v in 0 until p.nVerts) {
                    var sum = 0f
                    for (j in 0 until nj) sum += w[v * nj + j]
                    if (sum < 1e-6f) continue
                    val top = (0 until nj).sortedByDescending { w[v * nj + it] }.take(4)
                    val o = v * 32
                    val four = FloatArray(4)
                    for (k in 0 until 4) {
                        val j = top.getOrElse(k) { top[0] }
                        p.verts.put(o + 24 + k, j.toByte()); four[k] = w[v * nj + j]
                    }
                    com.blazebaal.venice.core.Cloth.weights(p.verts, v, four)
                }
                if (p.kind == BOTTOM) {
                    // waistband shells tear/spike above the hem (round 6 zoom):
                    // degenerate triangles entirely above the capped waistband
                    // top (round 7: pelvis+0.005 sawtoothed the cargo top edge)
                    val idx = p.indexList()
                    val b = p.idx.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                    var t = 0
                    while (t + 2 < idx.size) {
                        val a = idx[t]; val bb = idx[t + 1]; val cc = idx[t + 2]
                        if (pz(a) > pelvisZ + 0.07f && pz(bb) > pelvisZ + 0.07f && pz(cc) > pelvisZ + 0.07f) {
                            if (p.idx32) { b.putInt(t * 4, a); b.putInt((t + 1) * 4, a); b.putInt((t + 2) * 4, a) }
                            else { b.putShort(t * 2, a.toShort()); b.putShort((t + 1) * 2, a.toShort()); b.putShort((t + 2) * 2, a.toShort()) }
                        }
                        t += 3
                    }
                }
            }
            companion object { const val CELL = 0.05f }
        }

        /** Drop skin triangles a garment covers. A skin vertex is covered iff a ray along
         *  its outward normal hits a garment triangle within 6 cm (a little behind counts:
         *  chest skin protrudes through top front panels). Proximity-to-garment-vertex
         *  hiding jagged at every hem/cuff and still left patches; ray coverage is exact
         *  at garment edges. Hands are never hidden; feet only by shoes; on the face part
         *  head/neck_02 verts are protected (its spine_04/clavicle chest/shoulder verts
         *  must hide). Mirrors tools/characters/look_preview.assemble_fixed. */
        fun hideCoveredSkin(c: ChrData, skin: Part, garments: List<Part>, neckZ: Float, minZ: Float = -1f,
                            hideFeet: Boolean = false, teeTop: Boolean = false, openShoe: Boolean = false,
                            neckProf: FloatArray = FloatArray(24) { 0.06f }, neckY: Float = 0f) {
            // garment triangles, gridded by centroid
            val cell = 0.10f
            fun key(x: Float, y: Float, z: Float): Long {
                val cx = floor(x / cell).toLong() + 512; val cy = floor(y / cell).toLong() + 512
                val cz = floor(z / cell).toLong() + 512
                return (cx shl 42) or (cy shl 21) or cz
            }
            val tris = ArrayList<FloatArray>()   // 9 floats per triangle
            val triShoe = ArrayList<Boolean>()
            val grid = HashMap<Long, MutableList<Int>>()
            for (g in garments) {
                val idx = g.indexList()
                var t = 0
                while (t + 2 < idx.size) {
                    val tri = FloatArray(9)
                    for (k in 0 until 3) {
                        val o = idx[t + k] * 32
                        tri[k * 3] = g.verts.getFloat(o); tri[k * 3 + 1] = g.verts.getFloat(o + 4)
                        tri[k * 3 + 2] = g.verts.getFloat(o + 8)
                    }
                    grid.getOrPut(key((tri[0] + tri[3] + tri[6]) / 3, (tri[1] + tri[4] + tri[7]) / 3,
                        (tri[2] + tri[5] + tri[8]) / 3)) { ArrayList() }.add(tris.size)
                    tris.add(tri); triShoe.add(g.kind == SHOES)
                    t += 3
                }
            }
            if (tris.isEmpty()) return
            fun covered(px: Float, py: Float, pz: Float, dx: Float, dy: Float, dz: Float,
                        foot: Boolean, tMin: Float): Boolean {
                val cx = floor(px / cell).toInt(); val cy = floor(py / cell).toInt(); val cz = floor(pz / cell).toInt()
                for (gx in -1..1) for (gy in -1..1) for (gz in -1..1) {
                    val lst = grid[key((cx + gx) * cell, (cy + gy) * cell, (cz + gz) * cell)] ?: continue
                    for (ti in lst) {
                        if (foot && !triShoe[ti]) continue
                        val tr = tris[ti]
                        val e1x = tr[3] - tr[0]; val e1y = tr[4] - tr[1]; val e1z = tr[5] - tr[2]
                        val e2x = tr[6] - tr[0]; val e2y = tr[7] - tr[1]; val e2z = tr[8] - tr[2]
                        val pvx = dy * e2z - dz * e2y; val pvy = dz * e2x - dx * e2z; val pvz = dx * e2y - dy * e2x
                        val det = e1x * pvx + e1y * pvy + e1z * pvz
                        if (abs(det) < 1e-9f) continue
                        val inv = 1f / det
                        val tvx = px - tr[0]; val tvy = py - tr[1]; val tvz = pz - tr[2]
                        val u = (tvx * pvx + tvy * pvy + tvz * pvz) * inv
                        if (u < -0.02f || u > 1.02f) continue
                        val qx = tvy * e1z - tvz * e1y; val qy = tvz * e1x - tvx * e1z; val qz = tvx * e1y - tvy * e1x
                        val v = (dx * qx + dy * qy + dz * qz) * inv
                        if (v < -0.02f || u + v > 1.02f) continue
                        val tt = (e2x * qx + e2y * qy + e2z * qz) * inv
                        if (tt > tMin && tt < 0.06f) return true
                    }
                }
                return false
            }
            val hasTop = garments.any { it.kind == TOP || it.kind == OUTFIT }
            val tMin = if (skin.kind == SKIN_FACE) -0.05f else -0.02f
            // Region-full hiding (round 5, clip_audit zero-defect): ray coverage + erosion
            // still left specks/lines (calf through jeans inner shin, elbow patches).
            // Skin inside a worn garment's extent hides unconditionally: arm skin under
            // the sleeve hem, leg skin above the pant hem, face-part chest under a top.
            val isSkin = skin.kind == SKIN_BODY || skin.kind == SKIN_FACE
            val sleeveEnd = HashMap<String, Float>()
            var botHemZ = Float.MAX_VALUE
            if (isSkin) {
                for (g in garments) {
                    if (g.kind == BOTTOM || g.kind == OUTFIT) {
                        val zs = FloatArray(g.nVerts) { g.verts.getFloat(it * 32 + 8) }.sortedArray()
                        if (zs.isNotEmpty()) botHemZ = min(botHemZ,
                            zs[(zs.size * 0.02f).toInt().coerceIn(0, zs.size - 1)])
                    }
                    if (g.kind != TOP && g.kind != OUTFIT) continue
                    for (side in listOf("_l", "_r")) {
                        val ua = restPos(c, "upperarm$side") ?: continue
                        val la = restPos(c, "lowerarm$side") ?: continue
                        val ha = restPos(c, "hand$side") ?: continue
                        val ss = ArrayList<Float>()
                        for (v in 0 until g.nVerts) {
                            val jn = c.joints[dominantJoint(g, v)].name
                            if (jn == "upperarm$side" || jn == "lowerarm$side") {
                                val o = v * 32
                                ss.add(armS(g.verts.getFloat(o), g.verts.getFloat(o + 4),
                                    g.verts.getFloat(o + 8), ua, la, ha)[0])
                            }
                        }
                        if (ss.size > 10) {
                            ss.sort()
                            val e = ss[(ss.size * 0.98f).toInt().coerceIn(0, ss.size - 1)]
                            sleeveEnd[side] = max(sleeveEnd[side] ?: 0f, e)
                        }
                    }
                }
            }
            var shoeTop = 0f
            for (g in garments) if (g.kind == SHOES)
                for (v in 0 until g.nVerts) shoeTop = max(shoeTop, g.verts.getFloat(v * 32 + 8))
            val hemZ = if (botHemZ < Float.MAX_VALUE) botHemZ else 0.15f
            val hidden = BooleanArray(skin.nVerts)
            val protect = BooleanArray(skin.nVerts)  // collar skin, below
            val slotV = BooleanArray(skin.nVerts)  // r14 collar slot drop
            val ringOk = BooleanArray(skin.nVerts)
            // r12 ring protects: skin triangles crossing the unhide boundary
            // were dropped by the 1-hidden-vert rule, leaving black star
            // holes at the ankle (flats/flipflops) and cuff specks
            val ankleProtect = BooleanArray(skin.nVerts)
            val ankleOk = BooleanArray(skin.nVerts)
            val armProtect = BooleanArray(skin.nVerts)
            val armOk = BooleanArray(skin.nVerts) { true }
            val pos = FloatArray(skin.nVerts * 3); val nrm = FloatArray(skin.nVerts * 3)
            val footV = BooleanArray(skin.nVerts)
            for (v in 0 until skin.nVerts) {
                val o = v * 32
                pos[v * 3] = skin.verts.getFloat(o); pos[v * 3 + 1] = skin.verts.getFloat(o + 4)
                pos[v * 3 + 2] = skin.verts.getFloat(o + 8)
                var nx = skin.verts.get(o + 12) / 127f; var ny = skin.verts.get(o + 13) / 127f
                var nz = skin.verts.get(o + 14) / 127f
                val nl = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
                nx /= nl; ny /= nl; nz /= nl
                nrm[v * 3] = nx; nrm[v * 3 + 1] = ny; nrm[v * 3 + 2] = nz
                val jn = c.joints[dominantJoint(skin, v)].name
                footV[v] = "foot" in jn || "ball" in jn
                // Collar skin (round 11): unconditional spine_04/clavicle hiding
                // + ray hiding also removed the neck skin INSIDE the collar
                // opening, leaving a black crescent between neck and collar,
                // front and back. Neck skin inside the opening is
                // legitimately visible: protect it and its triangle ring,
                // like the hand rule. Mirrors look_preview.
                // tee tops only: hoodie/shirt/jacket collars cover the neck
                // themselves; protecting there poked skin specks through them
                // r13 root cause of the remaining crescent: back/side neck
                // skin is spine_04/clavicle-weighted, not neck_01, so the
                // r12 neck_01-only protect never kept it — kept skin started
                // ~3 cm above the collar back edge. Protect by POSITION
                // inside the collar cap ellipse, whatever joint it carries;
                // front sector tighter (chest skin patches through the
                // panel slope, Aoi), side/back trapezius skin is legit.
                val relX = pos[v * 3]; val relY = pos[v * 3 + 1] - neckY
                val ax = max(neckProf[0], neckProf[12]) + 0.028f
                val ay = if (relY < 0f) neckProf[6] - 0.012f else neckProf[18] + 0.002f
                val e = sqrt((relX / ax) * (relX / ax) + (relY / ay) * (relY / ay))
                // r14: front-SIDE counts as front, tighter ellipse — the
                // slope now z-conforms to the trapezius, so kept skin only
                // fills the neck opening; r13 bounds kept slope triangles
                // that slotted through the panel/cap seam (Aoi/Walter)
                val front = relY < -0.03f || (relY < 0.01f && abs(pos[v * 3]) > 0.05f)
                // clavicle slope triangles outside the opening slot through
                // the seam even after z-conform: drop them, the panel
                // behind covers the hole on clean presets
                val slot = teeTop && abs(pos[v * 3]) > 0.075f &&
                    pos[v * 3 + 2] < neckZ + 0.005f && pos[v * 3 + 2] > neckZ - 0.12f  // any y; z bound or it eats leg skin
                slotV[v] = slot
                // an open collar (jacket, hood, shirt): the throat's own skin stays, well inside it, down to the collarbones. Without
                // it the head floated over the collar of a long neck, seen from the front
                protect[v] = !teeTop && hasTop && e < 0.80f && abs(pos[v * 3]) < 0.08f && pos[v * 3 + 2] > neckZ - 0.03f ||
                    !slot && teeTop && abs(pos[v * 3]) < 0.10f &&
                    if (front) pos[v * 3 + 2] > neckZ - 0.01f && e < 0.78f
                    else pos[v * 3 + 2] > neckZ - 0.02f && e < 0.82f
                ringOk[v] = !slot && abs(pos[v * 3]) < 0.12f &&
                    if (front) pos[v * 3 + 2] > neckZ - 0.018f && e < 0.88f
                    else pos[v * 3 + 2] > neckZ - 0.035f && e < 0.94f
                // r13 ankle ring: foot verts too, any shoe below the hem
                // (cargo+hightop black gap), bounds tight — skin triangles
                // are big and a loose ring patched through yoga/shoes
                ankleProtect[v] = ((jn.startsWith("thigh") || jn.startsWith("calf")) ||
                    (footV[v] && pos[v * 3 + 2] > 0.07f &&
                        (openShoe || pos[v * 3 + 2] > shoeTop - 0.01f))) &&
                    pos[v * 3 + 2] < min(0.17f, hemZ + 0.04f) &&
                    (openShoe || pos[v * 3 + 2] < hemZ + 0.03f)
                ankleOk[v] = pos[v * 3 + 2] > (if (openShoe) 0.04f else shoeTop - 0.03f) &&
                    pos[v * 3 + 2] < min(if (openShoe) 0.20f else 0.24f, hemZ + 0.08f)
                if ("hand" in jn || "thumb" in jn || "index" in jn || "middle" in jn ||
                    "ring" in jn || "pinky" in jn) continue
                if (skin.kind == SKIN_FACE && (jn == "head" || jn == "neck_02")) continue
                // toes only (z<=0.045): hiding ankle verts sawtoothed above low shoes
                hidden[v] = (hideFeet && footV[v] && pos[v * 3 + 2] <= 0.045f) ||
                    (pos[v * 3 + 2] >= minZ &&
                        covered(pos[v * 3], pos[v * 3 + 1], pos[v * 3 + 2], nx, ny, nz, footV[v], tMin))
                if (isSkin) {
                    val side = when {
                        jn.endsWith("_l") -> "_l"; jn.endsWith("_r") -> "_r"; else -> ""
                    }
                    val send = sleeveEnd[side]
                    if (send != null && send > 0f &&
                        (jn.startsWith("upperarm") || jn.startsWith("lowerarm"))) {
                        val ua = restPos(c, "upperarm$side"); val la = restPos(c, "lowerarm$side")
                        val ha = restPos(c, "hand$side")
                        if (ua != null && la != null && ha != null) {
                            val s = armS(pos[v * 3], pos[v * 3 + 1], pos[v * 3 + 2], ua, la, ha)[0]
                            val bridge = if (send > 0.30f) 0.06f else 0.012f  // r14: deltoid slit at crewneck cap seam
                            if (s < send - bridge) hidden[v] = true
                        }
                    }
                    if (botHemZ < Float.MAX_VALUE &&
                        (jn.startsWith("thigh") || jn.startsWith("calf")) &&
                        pos[v * 3 + 2] > max(botHemZ + 0.02f, min(0.15f, botHemZ + 0.06f))) hidden[v] = true  // ankle into pant leg
                    // both skin parts carry clavicle/spine_04 shoulder verts (round 10)
                    if (sleeveEnd.isNotEmpty() &&
                        (jn == "spine_04" || jn.startsWith("clavicle"))) hidden[v] = true
                    // ankle/cuff skin must survive ray hiding too, else
                    // sawtooth teeth. r13: unhide only just above the hem —
                    // fixed z<0.15 kept calf skin above a low yoga hem where
                    // it sits outside the tube (Grace pointy hem), and the
                    // cargo hem (~0.16) over hightops left a black band.
                    if ((jn.startsWith("thigh") || jn.startsWith("calf")) &&
                        pos[v * 3 + 2] < min(max(hemZ + 0.02f, 0.12f), 0.30f)) hidden[v] = false
                    // front-ankle/instep skin ray-hidden by flipflop straps /
                    // flats uppers dropped its triangles (black ankle star);
                    // never ray-hide it where bare: open shoe or above the
                    // shoe top (inside a boot shaft the medial ankle skin is
                    // wider than the shaft wall and patches through it)
                    if (footV[v] && pos[v * 3 + 2] > 0.09f &&
                        (openShoe || pos[v * 3 + 2] > shoeTop - 0.01f)) hidden[v] = false
                    val send2 = sleeveEnd[side]
                    if (send2 != null && send2 > 0f &&
                        (jn.startsWith("upperarm") || jn.startsWith("lowerarm"))) {
                        val ua = restPos(c, "upperarm$side"); val la = restPos(c, "lowerarm$side")
                        val ha = restPos(c, "hand$side")
                        if (ua != null && la != null && ha != null) {
                            val s = armS(pos[v * 3], pos[v * 3 + 1], pos[v * 3 + 2], ua, la, ha)[0]
                            val bridge = if (send2 > 0.30f) 0.06f else 0.012f
                            if (s > send2 - bridge) { hidden[v] = false; armProtect[v] = true }
                            if (s <= send2 - bridge - (if (send2 > 0.30f) 0.10f else 0.07f)) armOk[v] = false
                        }
                    }
                }
            }
            for (v in 0 until skin.nVerts) if (protect[v]) hidden[v] = false
            // under a hood's or a shirt's collar the throat goes in a little (up to 1 cm), or its lower edge comes through the cloth
            if (!teeTop && hasTop) for (v in 0 until skin.nVerts) {
                val f = 1f - com.blazebaal.venice.core.Cloth.ease(pos[v * 3 + 2], neckZ - 0.02f, neckZ + 0.03f)
                if (f <= 0f || abs(pos[v * 3]) > 0.12f || pos[v * 3 + 2] < neckZ - 0.10f) continue
                skin.verts.putFloat(v * 32, pos[v * 3] * (1f - 0.16f * f)); skin.verts.putFloat(v * 32 + 4, neckY + (pos[v * 3 + 1] - neckY) * (1f - 0.16f * f))
            }
            for (v in 0 until skin.nVerts) if (slotV[v]) hidden[v] = true
            val idx = skin.indexList()
            // No erosion (round 5): eroding left the specks clip_audit counts. The
            // region-full hidden set ends under garment hems/cuffs, which cover the edge.
            // (Round 11: the old centroid ray-cast here was unreachable — drop is
            // already true at nHidden >= 1 — and its Python twin's result was
            // never used. Both removed; output unchanged.)
            val kept = ArrayList<Int>(idx.size)
            var t = 0
            while (t + 2 < idx.size) {
                val a = idx[t]; val b = idx[t + 1]; val d = idx[t + 2]
                val nHidden = (if (hidden[a]) 1 else 0) + (if (hidden[b]) 1 else 0) + (if (hidden[d]) 1 else 0)
                var drop = nHidden >= 1  // round 6: 1-hidden tris left shoulder specks
                // never sever the hand from the wrist (round 6)
                if (listOf(a, b, d).any {
                        val jn = c.joints[dominantJoint(skin, it)].name
                        "hand" in jn || "thumb" in jn || "index" in jn || "middle" in jn ||
                            "ring" in jn || "pinky" in jn
                    }) drop = false
                if ((protect[a] || protect[b] || protect[d]) && ringOk[a] && ringOk[b] && ringOk[d])
                    drop = false  // neck ring in collar
                if ((ankleProtect[a] || ankleProtect[b] || ankleProtect[d]) &&
                    ankleOk[a] && ankleOk[b] && ankleOk[d])
                    drop = false  // ankle ring above open shoe (r12)
                if ((armProtect[a] || armProtect[b] || armProtect[d]) &&
                    armOk[a] && armOk[b] && armOk[d])
                    drop = false  // cuff ring (r12)
                if (!drop) { kept.add(a); kept.add(b); kept.add(d) }
                t += 3
            }
            if (kept.size == idx.size) return
            val isz = if (skin.idx32) 4 else 2
            val ib = ByteBuffer.allocateDirect(kept.size * isz).order(ByteOrder.nativeOrder())
            for (i in kept) if (skin.idx32) ib.putInt(i) else ib.putShort(i.toShort())
            ib.flip()
            val at = c.parts.indexOf(skin)
            c.parts[at] = Part(skin.kind, skin.flags, skin.tex, skin.tex2, skin.mask, skin.params,
                skin.nVerts, skin.verts, ib, kept.size).also { it.role = skin.role; it.garment = skin.garment }
        }

        /** Builds a part from raw triangles: positions, normals, uvs, joint indices and weights per vertex. */
        private class PartBuilder(val kind: Int, val flags: Int) {
            val pos = ArrayList<Float>(); val nrm = ArrayList<Float>(); val uv = ArrayList<Float>()
            val jnt = ArrayList<Int>(); val wgt = ArrayList<Int>(); val idx = ArrayList<Int>()
            fun vert(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float, joints: IntArray, weights: IntArray): Int {
                pos.add(x); pos.add(y); pos.add(z); nrm.add(nx); nrm.add(ny); nrm.add(nz); uv.add(u); uv.add(v)
                for (k in 0 until 4) { jnt.add(joints.getOrElse(k) { joints[0] }); wgt.add(weights.getOrElse(k) { 0 }) }
                return pos.size / 3 - 1
            }
            fun tri(a: Int, b: Int, c: Int) { idx.add(a); idx.add(b); idx.add(c) }
            fun quad(a: Int, b: Int, c: Int, d: Int) { tri(a, b, c); tri(a, c, d) }
            fun build(tex: String): Part {
                val nv = pos.size / 3
                val vb = ByteBuffer.allocateDirect(nv * 32).order(ByteOrder.nativeOrder())
                for (v in 0 until nv) {
                    val o = v * 32
                    vb.putFloat(o, pos[v * 3]); vb.putFloat(o + 4, pos[v * 3 + 1]); vb.putFloat(o + 8, pos[v * 3 + 2])
                    val nx = nrm[v * 3]; val ny = nrm[v * 3 + 1]; val nz = nrm[v * 3 + 2]
                    val l = max(1e-6f, sqrt(nx * nx + ny * ny + nz * nz))
                    vb.put(o + 12, (nx / l * 127f).roundToInt().toByte()); vb.put(o + 13, (ny / l * 127f).roundToInt().toByte()); vb.put(o + 14, (nz / l * 127f).roundToInt().toByte())
                    vb.put(o + 15, 0)                                            // no build-slider bulk
                    vb.putFloat(o + 16, uv[v * 2]); vb.putFloat(o + 20, uv[v * 2 + 1])
                    for (k in 0 until 4) { vb.put(o + 24 + k, jnt[v * 4 + k].toByte()); vb.put(o + 28 + k, wgt[v * 4 + k].toByte()) }
                }
                val ib = ByteBuffer.allocateDirect(idx.size * 2).order(ByteOrder.nativeOrder())
                for (i in idx) ib.putShort(i.toShort()); ib.flip()
                return Part(kind, flags, tex, "", "", floatArrayOf(0.55f, 0.55f, 0.55f, 0f, 0f, 0f, 0f, 0f), nv, vb, ib, idx.size)
            }
        }

        /**
         * Shoes with no source mesh: a lofted shell round each foot (heel to toe, half-ellipse sections),
         * skinned foot->ball, sized from this preset's own foot/ball joints. uv.x runs heel(0)->toe(1) and
         * uv.y sole(0)->top(1), which is how the shader paints the sole and the sneaker laces.
         * Styles: 0 sneakers, 1 scarpe eleganti (low, pointed, a heel), 2 stivali (plus a shaft up the calf),
         * 3 sandali (a sole slab and two straps).
         */
        private fun makeShoes(c: ChrData, style: Int): Part? {
            val b = PartBuilder(SHOES, 0)
            for (side in listOf("l", "r")) {
                val foot = c.joint("foot_$side"); val ball = c.joint("ball_$side"); val calf = c.joint("calf_$side")
                if (foot < 0 || ball < 0) return null
                val f = restPos(c, "foot_$side")!!; val t = restPos(c, "ball_$side")!!
                // centred between ankle and ball (the foot itself sits outboard of the ankle joint)
                val cx = (f[0] + t[0]) / 2f; val heelY = f[1] + 0.055f; val toeY = t[1] - 0.09f
                val halfW = 0.06f * (c.bbox[5] / 1.75f).coerceIn(0.85f, 1.15f)
                val sole = when (style) { 1 -> 0.012f; 3 -> 0.016f; else -> 0.024f }
                fun topH(u: Float): Float = when (style) {
                    1 -> 0.052f - 0.03f * u
                    3 -> 0.004f
                    else -> (0.07f - 0.038f * u * u).coerceAtLeast(0.03f)
                }
                fun width(u: Float): Float = halfW * when {
                    style == 1 -> (1f - 0.45f * max(0f, u - 0.55f) / 0.45f) * (0.92f + 0.08f * sin(u * PI.toFloat()))
                    else -> 0.9f + 0.14f * sin(min(1f, u * 1.15f) * PI.toFloat())
                }
                fun weights(u: Float): Pair<IntArray, IntArray> {
                    val wBall = ((u - 0.5f) / 0.35f).coerceIn(0f, 1f)
                    val wb = (wBall * 255f).roundToInt()
                    return intArrayOf(foot, ball) to intArrayOf(255 - wb, wb)
                }
                // the shell: sections heel->toe, each a half-ellipse from one sole edge over the top to the other
                val secs = 9; val arc = 9; val grid = Array(secs) { IntArray(arc) }
                for (si in 0 until secs) {
                    val u = si / (secs - 1f); val y = heelY + (toeY - heelY) * u
                    val heelLift = if (style == 1) 0.03f * max(0f, 1f - u / 0.4f) else 0f   // the elegant heel
                    val (joints, wts) = weights(u)
                    for (ai in 0 until arc) {
                        val a = ai / (arc - 1f) * PI.toFloat()
                        val x = cx + cos(a) * width(u); val z = heelLift + sole + sin(a) * topH(u)
                        grid[si][ai] = b.vert(x, y, z, cos(a), if (u > 0.85f) -0.7f else 0f, sin(a), u, (z - heelLift) / (sole + topH(0f)), joints, wts)
                    }
                }
                for (si in 0 until secs - 1) for (ai in 0 until arc - 1)
                    b.quad(grid[si][ai], grid[si][ai + 1], grid[si + 1][ai + 1], grid[si + 1][ai])   // (seen from outside: the other way round the shoe was culled and the bare foot showed)
                // the sole underneath, and caps at heel and toe
                val soleL = IntArray(secs); val soleR = IntArray(secs)
                for (si in 0 until secs) {
                    val u = si / (secs - 1f); val y = heelY + (toeY - heelY) * u
                    val heelLift = if (style == 1) 0.03f * max(0f, 1f - u / 0.4f) else 0f
                    val (joints, wts) = weights(u)
                    soleL[si] = b.vert(cx - width(u), y, heelLift, 0f, 0f, -1f, u, 0f, joints, wts)
                    soleR[si] = b.vert(cx + width(u), y, heelLift, 0f, 0f, -1f, u, 0f, joints, wts)
                }
                for (si in 0 until secs - 1) {
                    b.quad(soleL[si], soleR[si], soleR[si + 1], soleL[si + 1])
                    b.quad(grid[si][arc - 1], soleL[si], soleL[si + 1], grid[si + 1][arc - 1])
                    b.quad(soleR[si], grid[si][0], grid[si + 1][0], soleR[si + 1])
                }
                for ((si, flip) in listOf(0 to false, secs - 1 to true)) {
                    val u = si / (secs - 1f); val y = heelY + (toeY - heelY) * u
                    val (joints, wts) = weights(u)
                    val centre = b.vert(cx, y, sole + topH(u) * 0.4f, 0f, if (flip) -1f else 1f, 0f, u, 0.4f, joints, wts)
                    for (ai in 0 until arc - 1) if (flip) b.tri(centre, grid[si][ai], grid[si][ai + 1]) else b.tri(centre, grid[si][ai + 1], grid[si][ai])
                }
                if (style == 2 && calf >= 0) {
                    // the boot shaft: rings round the ankle rising up the calf, foot->calf weights
                    val rings = 4; val seg = 12; val shaft = Array(rings) { IntArray(seg) }
                    for (ri in 0 until rings) {
                        val v = ri / (rings - 1f); val z = 0.05f + v * 0.24f
                        val rx = halfW * 0.95f + v * 0.006f; val ry = 0.06f + v * 0.008f
                        val wc = (v * 200f).roundToInt()
                        for (ai in 0 until seg) {
                            val a = ai / seg.toFloat() * 2f * PI.toFloat()
                            shaft[ri][ai] = b.vert(cx + cos(a) * rx, f[1] + 0.005f + sin(a) * ry, z, cos(a), sin(a), 0f,
                                0.15f, 0.35f + v * 0.6f, intArrayOf(foot, calf), intArrayOf(255 - wc, wc))
                        }
                    }
                    for (ri in 0 until rings - 1) for (ai in 0 until seg) {
                        val aj = (ai + 1) % seg
                        b.quad(shaft[ri][ai], shaft[ri][aj], shaft[ri + 1][aj], shaft[ri + 1][ai])
                    }
                }
                if (style == 3) {
                    // sandal straps: two arched bands across the foot
                    for (u in listOf(0.38f, 0.68f)) {
                        val y = heelY + (toeY - heelY) * u; val (joints, wts) = weights(u)
                        val band = Array(2) { IntArray(arc) }
                        for (bi in 0 until 2) for (ai in 0 until arc) {
                            val a = ai / (arc - 1f) * PI.toFloat()
                            band[bi][ai] = b.vert(cx + cos(a) * width(u), y + (bi - 0.5f) * 0.028f, sole + sin(a) * 0.042f,
                                cos(a), 0f, sin(a), u, 0.9f, joints, wts)
                        }
                        for (ai in 0 until arc - 1) b.quad(band[0][ai], band[1][ai], band[1][ai + 1], band[0][ai + 1])
                    }
                }
            }
            return b.build("fabric.jpg")
        }

        /** A skirt with no source mesh: flared rings from the waist, the lower rings weighted to the thighs so
         *  it follows the legs when seated instead of cutting through them. */
        private fun makeSkirt(c: ChrData): Part? {
            val pelvis = c.joint("pelvis"); val thighL = c.joint("thigh_l"); val thighR = c.joint("thigh_r")
            if (pelvis < 0 || thighL < 0 || thighR < 0) return null
            val p = restPos(c, "pelvis")!!; val hipX = abs(restPos(c, "thigh_l")!![0])
            val b = PartBuilder(BOTTOM, 8)   // double sided: the inside shows when seated
            val rings = 5; val seg = 24; val grid = Array(rings) { IntArray(seg) }
            for (ri in 0 until rings) {
                val v = ri / (rings - 1f)
                val z = p[2] + 0.07f - v * 0.4f * (c.bbox[5] / 1.75f).coerceIn(0.85f, 1.15f)
                val rx = hipX + 0.085f + v * 0.1f; val ry = 0.135f + v * 0.085f
                for (ai in 0 until seg) {
                    val a = ai / seg.toFloat() * 2f * PI.toFloat()
                    val side = cos(a)                                   // +1 over the left thigh, -1 over the right
                    val wThigh = (v * v * 190f).roundToInt()
                    val wL = (wThigh * max(0f, side)).roundToInt(); val wR = (wThigh * max(0f, -side)).roundToInt()
                    grid[ri][ai] = b.vert(cos(a) * rx, p[1] + sin(a) * ry, z, cos(a), sin(a), 0.25f,
                        ai / seg.toFloat(), v, intArrayOf(pelvis, thighL, thighR), intArrayOf(255 - wL - wR, wL, wR))
                }
            }
            for (ri in 0 until rings - 1) for (ai in 0 until seg) {
                val aj = (ai + 1) % seg
                b.quad(grid[ri][ai], grid[ri][aj], grid[ri + 1][aj], grid[ri + 1][ai])
            }
            return b.build("fabric.jpg").also { it.role = 4 }   // generated: the gonna cut must not eat the skirt itself
        }
    }
}

/** People's pictures on the GPU, each once however many wear it (everybody aboard, ashore and in a station used to bring their own copies: some 10 MB a
 *  person). GL thread. */
object PeopleTex {
    private class T(val id: Int) { var n = 1 }
    private val all = HashMap<String, T>()
    /** the picture [name], put there from [bmp] (which is used up) unless somebody has it already */
    fun take(name: String, bmp: Bitmap): Int {
        val key = "$name ${bmp.width}"; all[key]?.let { it.n++; bmp.recycle(); return it.id }
        val t = IntArray(1); glGenTextures(1, t, 0); glBindTexture(GL_TEXTURE_2D, t[0])
        bitmapTex(GL_TEXTURE_2D, 0, bmp, 0); glGenerateMipmap(GL_TEXTURE_2D)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        Aniso.apply(GL_TEXTURE_2D, 4f)
        bmp.recycle(); all[key] = T(t[0]); return t[0]
    }
    fun drop(id: Int) { val e = all.entries.firstOrNull { it.value.id == id } ?: return; if (--e.value.n > 0) return; all.remove(e.key); glDeleteTextures(1, intArrayOf(id), 0) }
    /** the context went, and all of them with it */
    fun lost() = all.clear()
}

/** A character on the GPU (GL thread). [slowly]: a piece at a time, step() until it says true. */
class ChrModel(val data: ChrData, slowly: Boolean = false) {
    class GpuPart(val p: ChrData.Part, val vao: Int, val vbo: Int, val ibo: Int) {
        /** fewer triangles over the same vertices, for somebody far away (core/BodyLod); 0 = none */
        var farIbo = 0; var farN = 0
        fun setFar(idx: java.nio.IntBuffer) {
            val a = IntArray(1); glGenBuffers(1, a, 0); farIbo = a[0]; farN = idx.limit()
            glBindVertexArray(0); glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, farIbo); glBufferData(GL_ELEMENT_ARRAY_BUFFER, farN * 4, idx, GL_STATIC_DRAW); glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0)
        }
    }
    val parts = ArrayList<GpuPart>()
    private val textures = HashMap<String, Int>()
    /** 1x1 white, bound when a part's picture failed to decode: binding texture 0 sampled
     *  black, so the garment drew as a dark shadow-silhouette of itself (build 176) */
    private var whiteTex = 0
    private var morphKey = ""
    val nJoints = data.joints.size
    /** 3 rows of 4 per joint, this frame */
    val pose = FloatArray(nJoints * 12)
    val headJoint = data.joints.indexOfFirst { it.name == "head" || it.name == "Bip01 Head" }
    /** rest-pose measures the clothing shader cuts by (height, shoulder x, pelvis z, knee z), so the same
     *  style lands in the same place on a 1.57 m preset and a 1.97 m one */
    val metrics = FloatArray(4).also { m ->
        fun rest(name: String, i: Int, dflt: Float): Float {
            val j = data.joints.firstOrNull { it.name == name } ?: return dflt
            return j.rest[12 + i]
        }
        m[0] = if (data.bbox[5] > 0.5f) data.bbox[5] else 1.75f
        m[1] = abs(rest("upperarm_l", 0, 0.16f)); m[2] = rest("pelvis", 2, m[0] * 0.53f); m[3] = rest("calf_l", 2, m[0] * 0.28f)
    }

    private val pics = ArrayList(data.bitmaps.entries.map { it.key to it.value }); private var done = 0
    /** everything of theirs is on the GPU */ var whole = false; private set

    init {
        val w = IntArray(1); glGenTextures(1, w, 0); whiteTex = w[0]
        glBindTexture(GL_TEXTURE_2D, whiteTex)
        val px = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).put(byteArrayOf(-1, -1, -1, -1))
        px.position(0)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 1, 1, 0, GL_RGBA, GL_UNSIGNED_BYTE, px)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glBindTexture(GL_TEXTURE_2D, 0)
        if (!slowly) while (!step()) { }
    }
    /** the next piece of them on the GPU, a part of the body or one picture: true when that was the last. (Somebody whole, a dozen parts and as many pictures with their
     *  smaller copies, in one frame: the game stopped for a moment whenever people came near) */
    fun step(): Boolean {
        if (whole) return true
        val i = done++
        if (i < data.parts.size) { val p = data.parts[i]
            val a = IntArray(3); glGenVertexArrays(1, a, 0); glGenBuffers(2, a, 1)
            glBindVertexArray(a[0])
            glBindBuffer(GL_ARRAY_BUFFER, a[1]); p.verts.position(0); glBufferData(GL_ARRAY_BUFFER, p.nVerts * 32, p.verts, if (p.basePos != null) GL_DYNAMIC_DRAW else GL_STATIC_DRAW)
            glEnableVertexAttribArray(0); glVertexAttribPointer(0, 3, GL_FLOAT, false, 32, 0)
            glEnableVertexAttribArray(1); glVertexAttribPointer(1, 4, GL_BYTE, true, 32, 12)
            glEnableVertexAttribArray(2); glVertexAttribPointer(2, 2, GL_FLOAT, false, 32, 16)
            glEnableVertexAttribArray(3); glVertexAttribIPointer(3, 4, GL_UNSIGNED_BYTE, 32, 24)
            glEnableVertexAttribArray(4); glVertexAttribPointer(4, 4, GL_UNSIGNED_BYTE, true, 32, 28)
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, a[2]); p.idx.position(0); glBufferData(GL_ELEMENT_ARRAY_BUFFER, p.idx.capacity(), p.idx, GL_STATIC_DRAW)
            glBindVertexArray(0)
            parts.add(GpuPart(p, a[0], a[1], a[2])); bytes += p.nVerts * 32L + p.idx.capacity()
        } else if (i - data.parts.size < pics.size) { val (name, bmp) = pics[i - data.parts.size]; textures[name] = PeopleTex.take(name, bmp); glBindTexture(GL_TEXTURE_2D, 0) }
        if (done < data.parts.size + pics.size) return false
        whole = true; pics.clear(); data.bitmaps.clear(); com.blazebaal.venice.MemTrack.vboAdd(bytes); return true
    }
    private var bytes = 0L

    fun tex(name: String) = textures[name] ?: whiteTex

    /** blend the faces (MetaHumans): the changed parts are rebuilt from their base shape and sent again */
    fun applyFace(weights: Map<String, Float>) {
        val key = weights.entries.sortedBy { it.key }.joinToString { "${it.key}=${(it.value * 200).roundToInt()}" }
        if (key == morphKey) return
        morphKey = key
        for (gp in parts) {
            val p = gp.p; val bp = p.basePos ?: continue; val bn = p.baseNrm!!
            val pos = bp.copyOf(); val nrm = FloatArray(bn.size) { bn[it] / 127f }
            for (m in data.morphs) if (m.part == data.parts.indexOf(p)) {
                val w = weights[m.name] ?: continue
                if (w <= 0f) continue
                val k = w / 4000f; val kn = w / 127f
                for (i in pos.indices) { pos[i] += m.dpos[i] * k; nrm[i] += m.dnrm[i] * kn }
            }
            val vb = p.verts
            for (v in 0 until p.nVerts) {
                val o = v * 32
                vb.putFloat(o, pos[v * 3]); vb.putFloat(o + 4, pos[v * 3 + 1]); vb.putFloat(o + 8, pos[v * 3 + 2])
                val nx = nrm[v * 3]; val ny = nrm[v * 3 + 1]; val nz = nrm[v * 3 + 2]; val l = max(1e-6f, sqrt(nx * nx + ny * ny + nz * nz))
                vb.put(o + 12, (nx / l * 127f).roundToInt().toByte()); vb.put(o + 13, (ny / l * 127f).roundToInt().toByte()); vb.put(o + 14, (nz / l * 127f).roundToInt().toByte())
            }
            vb.position(0)
            glBindBuffer(GL_ARRAY_BUFFER, gp.vbo); glBufferSubData(GL_ARRAY_BUFFER, 0, p.nVerts * 32, vb)
        }
    }

    /** the idle at time t (s), looping, frames blended */
    fun animate(t: Float) {
        val c = data.clips.firstOrNull() ?: return
        if (c.frames == 0) return
        val x = (t * c.fps) % c.frames; val f0 = x.toInt() % c.frames; val f1 = (f0 + 1) % c.frames; val f = x - floor(x)
        val n = nJoints * 12; val a = f0 * n; val b = f1 * n
        for (i in 0 until n) pose[i] = c.mats[a + i] + (c.mats[b + i] - c.mats[a + i]) * f
    }

    /** where a joint is right now (model space, before the model matrix) */
    fun jointPos(j: Int, out: FloatArray) {
        val r = data.joints[j].rest; val o = j * 12
        val x = r[12]; val y = r[13]; val z = r[14]
        out[0] = pose[o] * x + pose[o + 1] * y + pose[o + 2] * z + pose[o + 3]
        out[1] = pose[o + 4] * x + pose[o + 5] * y + pose[o + 6] * z + pose[o + 7]
        out[2] = pose[o + 8] * x + pose[o + 9] * y + pose[o + 10] * z + pose[o + 11]
    }

    fun release() {
        for (gp in parts) { glDeleteVertexArrays(1, intArrayOf(gp.vao), 0); glDeleteBuffers(3, intArrayOf(gp.vbo, gp.ibo, gp.farIbo), 0) }
        for (id in textures.values) PeopleTex.drop(id)
        if (whole) com.blazebaal.venice.MemTrack.vboAdd(-bytes)
        if (whiteTex != 0) glDeleteTextures(1, intArrayOf(whiteTex), 0)
        parts.clear(); textures.clear()
    }
}

/** The creator's studio: one character on a photographer's backdrop, lit by a key, a fill and a rim light. */
class CharacterStudio(private val ctx: Context) {
    private val skin = Program(VS, FS, "character")
    private val back = Program(Shaders.POST_VS, BACK_FS, "studio backdrop")
    private val floor = Program(FLOOR_VS, FLOOR_FS, "studio floor")
    /** the bones of this frame, 3 texels (rows of a 3x4) per joint: a float texture read by the vertex shader (a
     *  uniform array that big is over the vertex uniform limit of many phones) */
    private val boneTex: Int
    private val boneBuf: FloatBuffer = ByteBuffer.allocateDirect(MAXJ * 48).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val floorMesh = Mesh(floatArrayOf(-1f, -1f, 1f, -1f, 1f, 1f, -1f, -1f, 1f, 1f, -1f, 1f), 2, intArrayOf(2))
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "characters").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private var loading: Future<ChrData>? = null
    /** coalesces taps while a load runs (core/LoadGate): only the latest wanted look waits,
     *  re-tapping the in-flight look drops the queue, and a failed load is not retried
     *  every frame (build 176: outfit taps on many characters seemed lost entirely) */
    private val gate = LoadGate<Pair<Look, Boolean>>()
    var model: ChrModel? = null; private set
    /** a different person is coming in: the old one fades out, the new one in */
    private var fade = 0f
    private var time = 0f
    // camera: 0 whole body .. 1 face, eased
    private var focus = 0f
    private var yaw = 0f

    init {
        val a = IntArray(1); glGenTextures(1, a, 0); boneTex = a[0]
        glBindTexture(GL_TEXTURE_2D, boneTex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA32F, MAXJ * 3, 1, 0, GL_RGBA, GL_FLOAT, null)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glBindTexture(GL_TEXTURE_2D, 0)
    }

    val busy get() = loading != null || (model == null && !gate.failed)
    val holding get() = loading != null || model != null

    /** start bringing in this look (if it isn't the one shown); colours and sliders never reload it */
    fun want(look: Look, halfTextures: Boolean) {
        if (gate.want(look.modelKey(), look to halfTextures))
            loading = worker.submit<ChrData> { ChrData.loadLook(ctx, look, halfTextures) }
    }

    /** GL thread, once a frame: a finished load is uploaded and replaces the shown person */
    private fun poll() {
        val f = loading ?: return
        if (!f.isDone) return
        loading = null
        // OOM is an Error, not an Exception: uncaught it killed the whole studio for the
        // session; caught, the old person stays up and the gate stops retrying this look
        val d = try { f.get() } catch (e: Exception) { android.util.Log.e("Venice", "character load", e); null }
            catch (e: OutOfMemoryError) { android.util.Log.e("Venice", "character load OOM", e); null }
        if (d != null) { model?.release(); model = ChrModel(d); fade = 0f }
        gate.finished(d != null)?.let { (_, q) -> want(q.first, q.second) }
    }

    fun release() { loading?.cancel(true); loading = null; gate.reset(); model?.release(); model = null }
    fun shutdown() { release(); worker.shutdownNow() }
    /** the GL context is gone (its objects with it): only stop the worker */
    fun dropContext() { loading?.cancel(true); worker.shutdownNow() }

    /**
     * Draws into the bound target (the scene). [vw]x[vh] its size; [cx01] where (0..1 across) the person should stand;
     * [faceFocus] 0 body, 1 face; [yawIn] the turn the finger gave; [outK] scales the light for the target's range.
     */
    fun draw(dt: Float, look: Look, vw: Int, vh: Int, cx01: Float, faceFocus: Float, yawIn: Float, outK: Float) {
        poll()
        time += dt
        focus += (faceFocus - focus) * (1f - exp(-dt * 4.5f))
        yaw = yawIn
        val m = model
        // ---- backdrop
        glDisable(GL_DEPTH_TEST); glDepthMask(false)
        back.use(); glUniform2f(back.loc("uCentre"), cx01, 0.52f); back.f("uK", outK); back.f("uAspect", vw.toFloat() / max(1, vh))
        skyTri.draw()
        glEnable(GL_DEPTH_TEST); glDepthMask(true)
        if (m == null) return
        fade = min(1f, fade + dt * 3f)
        if (m.data.id == look.preset) m.applyFace(look.faceWeights())
        m.animate(time)
        // ---- camera: the person stands at the origin facing -Y; the camera looks at them from the front
        val h = look.height
        val head = FloatArray(3)
        if (m.headJoint >= 0) m.jointPos(m.headJoint, head) else { head[2] = m.data.bbox[5] - 0.12f }
        val fovY = Math.toRadians(28.0).toFloat()
        val bodyTop = m.data.bbox[5] * h
        // whole body: feet just above the buttons, the top of the head under the name; face: head and shoulders
        val tz = (bodyTop * 0.5f) + (head[2] * h + 0.01f - bodyTop * 0.5f) * focus
        val half = (bodyTop * 0.7f) + (0.27f - bodyTop * 0.7f) * focus
        val dist = half / tan(fovY / 2f)
        val camZ = tz + 0.1f * (1f - focus) + 0.015f
        val aspect = vw.toFloat() / max(1, vh)
        val proj = Mat4.perspective(fovY, aspect, 0.05f, 30f)
        // shift the picture sideways: the person stands where the panel leaves room (cx01)
        proj[8] += (cx01 * 2f - 1f) * -1f
        val camY = -dist
        val view = Mat4.lookAt(0f, camY, camZ, 0f, 0f, tz, 0f, 0f, 1f)
        val vp = Mat4.mul(proj, view)
        var model4 = Mat4.rotZ(yaw)
        val s = Mat4.identity(); s[0] = h; s[5] = h; s[10] = h
        model4 = Mat4.mul(model4, s)
        // ---- a soft shadow on the floor
        glEnable(GL_BLEND); glBlendFunc(GL_ZERO, GL_SRC_COLOR); glDepthMask(false)
        floor.use(); floor.mat4("uVP", vp); floor.f("uR", 0.55f * h)
        floorMesh.draw()
        glDisable(GL_BLEND); glDepthMask(true)
        // ---- the bones of this frame
        boneBuf.clear(); boneBuf.put(m.pose, 0, min(m.pose.size, MAXJ * 12)); boneBuf.flip()
        glActiveTexture(GL_TEXTURE3); glBindTexture(GL_TEXTURE_2D, boneTex)
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, boneBuf.limit() / 4, 1, GL_RGBA, GL_FLOAT, boneBuf)
        skin.use(); skin.i("uBones", 3)
        skin.mat4("uVP", vp); skin.mat4("uModel", model4)
        skin.vec3("uCam", 0f, camY, camZ)
        // the yaw turns the person: the lights stay with the studio, so pass the camera in model terms is not needed
        skin.f("uBuild", if (look.build >= 0f) look.build * 0.028f else look.build * 0.014f)
        skin.f("uK", outK * (0.25f + 0.75f * fade))
        skin.f("uWorld", 0f)
        ChrDraw.parts(skin, m, look, false)
    }

    lateinit var skyTri: Mesh

    companion object {
        const val MAXJ = 96

        const val VS = """#version 300 es
precision highp float;
layout(location=0) in vec3 aPos; layout(location=1) in vec4 aNrm; layout(location=2) in vec2 aUv;
layout(location=3) in uvec4 aJ; layout(location=4) in vec4 aW;
uniform highp sampler2D uBones;
uniform mat4 uVP; uniform mat4 uModel; uniform float uBuild;
// hair in the wind (the boat at the helm): xyz = how far the ends stream (model space), w = time; uHairTop = the scalp's height
uniform vec4 uHairWind; uniform float uHairTop;
uniform float uInflate;   // cloth thickness for this part/pass (a felpa sits prouder than a maglietta)
out vec3 vN; out vec3 vP; out vec2 vUv; out vec3 vModel; flat out int vJoint;
void main() {
    vec3 n = aNrm.xyz;
    vec4 p = vec4(aPos + n * (aNrm.w * uBuild + (aNrm.w < 0.0 ? -uInflate : uInflate)), 1.0);   // below zero: a lining at a fold (core/Cloth.stitch)
    vModel = aPos;
    vJoint = int(aJ.x); float bw = aW.x;
    if (aW.y > bw) { bw = aW.y; vJoint = int(aJ.y); }
    if (aW.z > bw) { bw = aW.z; vJoint = int(aJ.z); }
    if (aW.w > bw) { vJoint = int(aJ.w); }
    vec3 sp = vec3(0.0); vec3 sn = vec3(0.0);
    for (int k = 0; k < 4; k++) {
        float w = aW[k];
        if (w <= 0.0) continue;
        int j = int(aJ[k]) * 3;
        vec4 r0 = texelFetch(uBones, ivec2(j, 0), 0), r1 = texelFetch(uBones, ivec2(j + 1, 0), 0), r2 = texelFetch(uBones, ivec2(j + 2, 0), 0);
        sp += w * vec3(dot(r0, p), dot(r1, p), dot(r2, p));
        sn += w * vec3(dot(r0.xyz, n), dot(r1.xyz, n), dot(r2.xyz, n));
    }
    if (dot(uHairWind.xyz, uHairWind.xyz) > 1e-8) {
        // the further below the scalp, the more a strand streams out (long hair flies back at speed), and flutters
        float f = clamp((uHairTop - sp.z) / 0.38, 0.0, 1.0); f = f * sqrt(f);
        float s = length(uHairWind.xyz);
        float fl = sin(uHairWind.w * 11.0 + sp.z * 23.0 + sp.x * 17.0) * 0.5 + sin(uHairWind.w * 17.0 + sp.y * 29.0) * 0.5;
        sp += uHairWind.xyz * f + vec3(0.0, 0.0, 0.35 * s * f) + normalize(uHairWind.xyz + vec3(1e-4)).zxy * fl * 0.06 * s * f;
    }
    vec4 wp = uModel * vec4(sp, 1.0);
    vP = wp.xyz; vN = mat3(uModel) * sn; vUv = aUv;
    gl_Position = uVP * wp;
}
"""

        const val FS = """#version 300 es
precision highp float;
in vec3 vN; in vec3 vP; in vec2 vUv; in vec3 vModel; flat in int vJoint;
uniform sampler2D uTex; uniform sampler2D uTex2; uniform sampler2D uMask;
uniform int uKind; uniform float uHasOrm; uniform float uHasMask;
// clothing styles (core ClothStyles): x top style, y bottom style, z top pattern, w bottom pattern;
// uClothPass 0 the part itself, 1 sleeves redrawn from the body, 2 legs redrawn from the body, 3 a jacket's
// inner shirt. uMetrics: height, shoulder x, pelvis z, knee z (rest pose). uGarment: a baked pack garment,
// which the procedural cuts and patterns never touch. All -1/0 for Rocketbox and plain looks.
uniform vec4 uStyle; uniform float uClothPass; uniform float uNoCut; uniform vec4 uMetrics; uniform float uShoeStyle; uniform float uGarment;
uniform vec4 uBase; uniform vec4 uTint; uniform vec4 uBase2; uniform vec4 uTint2; uniform float uCut; uniform float uPass; uniform vec3 uCam; uniform float uK;
uniform float uWorld; uniform vec3 uSunDir; uniform vec3 uSunCol; uniform vec3 uSkyAmb;
uniform vec4 uKit[3];   // a police officer's cap and vest (core/PoliceKit.Kit.shader); all 0: nobody's
out vec4 o;
const float PI = 3.14159265;
vec3 lin(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }
float lum(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
float ggx(vec3 n, vec3 v, vec3 l, float r) {
    vec3 h = normalize(v + l); float nh = max(dot(n, h), 0.0); float a = r * r; float a2 = a * a;
    float d = nh * nh * (a2 - 1.0) + 1.0; float D = a2 / (PI * d * d);
    float k = (r + 1.0) * (r + 1.0) / 8.0; float nv = max(dot(n, v), 0.02), nl = max(dot(n, l), 0.0);
    float G = nv / (nv * (1.0 - k) + k) * nl / (nl * (1.0 - k) + k);
    float F = 0.028 + (1.0 - 0.028) * pow(1.0 - max(dot(h, v), 0.0), 5.0);
    return D * G * F / max(4.0 * nv * nl, 0.02) * nl;
}
void main() {
    vec4 t = texture(uTex, vUv);
    float a = (uKind == 5 || uKind == 6 || uKind == 13) ? t.a : 1.0;
    if (uCut > 0.0) {
        if (uPass > 0.5) { if (a >= 0.5 || a < uCut) discard; }      // hair's soft fringe only
        else if (a < uCut) discard;
    }
    if (uKit[0].x > 0.5 && (uKind == 1 || uKind == 6 || uKind == 12 || uKind == 13)) {
        // under the cap: no hair above its lower edge, and of the head only what its band can't hide
        float over = vModel.z - uKit[0].y - uKit[0].z * (vModel.y - uKit[0].w);
        if (over > (uKind == 1 ? 0.018 : (uKind == 12 ? 0.004 : 0.0))) discard;
    }
    // ---- clothing style cuts, in rest-pose model space (MetaHuman joint numbers; see core/Look)
    if (uStyle.x >= 0.0 && uGarment < 0.5 && uNoCut < 0.5) {
        bool upperArm = vJoint == 11 || vJoint == 15;
        bool arm = upperArm || vJoint == 12 || vJoint == 16;
        bool leg = vJoint == 18 || vJoint == 22 || vJoint == 19 || vJoint == 23;
        if (uClothPass > 0.5 && uClothPass < 1.5 && !arm) discard;              // sleeves: arms only
        if (uClothPass > 1.5 && uClothPass < 2.5) {                             // trouser legs: legs only
            if (!leg) discard;
            if (uStyle.y < 1.5 && vModel.z < uMetrics.w + 0.02) discard;        // bermuda end above the knee
        }
        if (uClothPass < 0.5 && uKind == 7) {
            if (uStyle.x > 0.5 && uStyle.x < 1.5 && upperArm) discard;          // canotta: no sleeves
            if (uStyle.x > 3.5 && uStyle.x < 4.5 && vModel.y < -0.03) {        // giacca aperta: the front opening
                float open = 0.028 + 0.05 * clamp((uMetrics.z + 0.32 * uMetrics.x - vModel.z) / (0.35 * uMetrics.x), 0.0, 1.0);
                if (abs(vModel.x) < open) discard;
            }
        }
        if (uClothPass < 0.5 && uKind == 8 && uStyle.y > 3.5 && vModel.z < uMetrics.z - 0.03) discard;   // gonna: waistband only
    }
    vec3 alb = lin(t.rgb);
    bool skin = uKind == 1 || uKind == 2 || uKind == 11 || uKind == 12;
    bool hair = uKind == 6 || uKind == 13;
    // ---- recolouring: the texture's detail is kept, its colour is moved to the chosen one
    if (uTint.a > 0.5) {
        vec3 base = lin(uBase.rgb); vec3 tg = lin(uTint.rgb);
        if (skin) {
            float m = uHasMask > 0.5 ? texture(uMask, vUv).r : 1.0;
            // brows, stubble and the hairline stay dark: only skin-bright texels follow the new tone
            m *= smoothstep(0.18, 0.55, lum(alb) / max(lum(base), 0.01));
            vec3 ratio = clamp(tg / max(base, vec3(0.015)), vec3(0.12), vec3(4.5));
            alb = mix(alb, alb * ratio, m);
        } else if (uKind == 4) {
            float d = distance(vUv, vec2(0.5)); float r = uBase.a;
            float m = smoothstep(r + 0.012, r - 0.012, d) * smoothstep(0.042, 0.062, d);
            alb = mix(alb, tg * (lum(alb) / max(lum(base), 0.01)), m);
        } else {
            float l = lum(alb) / max(lum(base), 0.006);
            // garments: full hue replacement at the texture's own shading, so a
            // chosen colour is unmistakable even on dark denim (Bhoom: colours
            // "aren't really customizable"); detail rides in l
            vec3 c = tg * clamp(hair ? l : (uGarment > 0.5 ? mix(0.55, l, 0.9) : mix(1.0, l, 0.85)), 0.0, 3.0);
            alb = mix(alb, c, 1.0);
        }
    }
    if (uTint2.a > 0.5 && uHasMask > 0.5) {
        float hm = texture(uMask, vUv).g;
        float l = lum(alb) / max(lum(lin(uBase2.rgb)), 0.006);
        alb = mix(alb, lin(uTint2.rgb) * clamp(l, 0.0, 3.0), hm);
    }
    // ---- fabric patterns and the little painted details, in rest-pose space so they follow the cloth
    if (uStyle.x >= 0.0 && uGarment < 0.5 && uClothPass < 2.5 && (uKind == 7 || uKind == 8 || uKind == 10)) {
        float pat = uKind == 8 ? uStyle.w : uStyle.z;
        if (pat > 8.5) {
            // the officers' indoors, painted in the rest pose: a light blue shirt with collar, tie, straps on the shoulders, two pockets and a name, or a navy
            // jersey with patches over it; tucked in, with a belt; pressed trousers with a side pocket. Nobody's real badge
            float k = uMetrics.x / 1.8, sz = uMetrics.x * 0.815; float dz = (sz - vModel.z) / k, ax = abs(vModel.x) / k, sx = vModel.x / k, vy = vModel.y / k; bool front = vModel.y < -0.02, knit = pat > 9.5;
            float sh = clamp(lum(alb) / max(lum(uTint.a > 0.5 ? lin(uTint.rgb) : alb), 0.02), 0.62, 1.2); float px = max(fwidth(vModel.z), 1e-5) / k;
            vec3 blue = vec3(0.255, 0.385, 0.585), navy = vec3(0.016, 0.024, 0.060), dark = vec3(0.006, 0.007, 0.010), silver = vec3(0.55, 0.57, 0.60); vec3 c;
            float waist = (sz - uMetrics.z) / k - 0.055;                                               // the belt's upper edge
            if (uKind == 8) {
                float kn = (uMetrics.w - vModel.z) / k; c = navy; float cr = abs(ax - uMetrics.y / k * 0.52);
                if (front && kn > -0.30) c *= 1.0 + 0.9 * smoothstep(0.004, 0.0, cr);                   // the crease
                if (vModel.y > 0.03 && dz > waist + 0.10 && dz < waist + 0.108 && ax > 0.03 && ax < 0.14) c = dark;
            } else if (uClothPass > 0.5) {
                float a = length(vec2(abs(vModel.x) - uMetrics.y, vModel.z - sz)) / k; c = knit ? navy * 1.5 : blue;
                if (knit && a > 0.20 && a < 0.31 && vy > -0.01) c = navy * 0.75;                        // the elbow's patch
                if (a > 0.455) { c = knit ? navy * 1.15 : blue * 0.93; if (abs(a - 0.458) < 0.0025) c *= 0.45; }   // the cuff
            } else {
                c = knit ? navy * 1.5 : blue; bool sleeve = vJoint == 11 || vJoint == 15; float neck = length(vec2(vModel.x, vModel.y - 0.012)) / k;
                if (sleeve) { float a = length(vec2(abs(vModel.x) - uMetrics.y, vModel.z - sz)) / k; vec2 p = vec2(a - 0.085, vy - 0.012); float e = max(abs(p.x) - 0.030, abs(p.y) - 0.026 + max(0.0, p.x) * 0.5); if (e < 0.0) { c = e > -0.0035 ? silver * 0.7 : navy * 1.1; if (length(p) < 0.011) c = silver; } }
                else if (dz > waist + 0.040) c = navy;                                                       // tucked in
                else if (dz > waist) { c = dark; if (front && ax < 0.030) { float q = max(ax - 0.022, abs(dz - waist - 0.020) - 0.013); c = q < 0.0 ? silver * (ax < 0.014 && abs(dz - waist - 0.020) < 0.006 ? 0.35 : 1.0) : dark; } if (abs(ax - 0.10) < 0.006 || abs(ax - 0.05) < 0.005) c = navy * 1.4; }
                else {
                    if (!knit && front && ax < 0.0165) { c = blue * 0.96; if (abs(ax - 0.0155) < 0.0011) c = blue * 0.55; }
                    // the pockets, each with its flap and button; the jersey has none
                    if (!knit && front) { vec2 p = vec2(ax - 0.088, dz - 0.205); vec2 q = abs(p) - vec2(0.050, 0.058); float e = max(q.x, q.y); if (abs(e) < 0.0014 + px * 0.5) c *= 0.62; if (e < 0.0 && p.y < -0.030 + 0.010 * (1.0 - abs(p.x) / 0.05)) { c *= 1.04; } if (e < 0.0 && abs(p.y + 0.030 - 0.010 * (1.0 - abs(p.x) / 0.05)) < 0.0014 + px * 0.5) c *= 0.55; if (length(p + vec2(0.0, 0.031)) < 0.0052) c = blue * 0.35; }
                    // the tie, from the collar down to between the pockets, then in between two buttons
                    float V = knit ? 0.105 : 0.0;
                    if (front && (!knit || dz < V - ax * 1.0)) { if (knit) c = blue; float w = dz < 0.035 ? 0.017 - max(0.0, dz) * 0.10 : 0.013 + (dz - 0.035) * 0.055; if (ax < w && dz > 0.004 && dz < waist) { c = navy * 1.25 * (0.9 + 0.25 * step(0.5, fract((sx + vModel.z / k) * 60.0))); if (dz < 0.036 && dz > 0.031) c = dark; } }
                    if (knit && front && abs(dz - (V - ax * 1.0)) < 0.007 && dz < V + 0.004) c = navy * 0.8;
                    // the collar's two points over it
                    if (neck < 0.098 && dz < 0.020 || (front && ax > 0.012 && ax < 0.062 && dz < 0.050 - abs(ax - 0.036) * 0.9 && dz > -0.05)) { c = blue * 1.06; float ed = 0.050 - abs(ax - 0.036) * 0.9 - dz; if (front && ed < 0.0030 + px * 0.5 && dz > 0.0) c = blue * 0.5; }
                    // straps on the shoulders, seen from above
                    if (dz < 0.045 && ax > 0.075 && ax < 0.178 && abs(vy - 0.012) < 0.025) { c = abs(vy - 0.012) > 0.0215 || ax > 0.174 ? dark : navy * 1.2; if (length(vec2(ax - 0.150, vy - 0.012)) < 0.0085 || length(vec2(ax - 0.125, vy - 0.012)) < 0.0085) c = silver; if (length(vec2(ax - 0.090, vy - 0.012)) < 0.005) c = silver * 0.8; }
                    if (knit && dz < 0.10 && ax > 0.075 && abs(vy) < 0.09 && c == navy * 1.5) c = navy * 0.75;             // its shoulder patches
                    // a name on the one side, a plain round badge on the other
                    if (front && abs(sx + 0.088) < 0.036 && abs(dz - 0.128) < 0.0085) { c = abs(sx + 0.088) > 0.0345 || abs(dz - 0.128) > 0.0072 ? silver * 0.6 : navy * 0.9; if (abs(dz - 0.128) < 0.0028 && fract(sx * 170.0) < 0.62 && abs(sx + 0.088) < 0.026) c = vec3(0.75); }
                    if (front) { float b = length(vec2(sx - 0.088, dz - 0.122)); if (b < 0.0155) c = b > 0.0125 ? silver * 0.7 : (b < 0.0055 ? navy * 1.4 : silver); }
                }
            }
            if (knit && uKind == 7 && dz < waist) { float fl = clamp(1.0 - px * 520.0, 0.0, 1.0); sh *= 1.0 + 0.22 * fl * sin((abs(vModel.x) > abs(vModel.y) ? vModel.y : vModel.x) * 1500.0 / k * 0.6); }   // its ribs
            alb = c * sh;
        } else if (pat > 7.5) {
            // the ambulance crew's: hi-vis orange, a yellow yoke and upper sleeves, silver bands round the body, the sleeves
            // and the legs, a white cross on the heart and one on the back (core/JobRules.Uniform; nobody's real badge)
            float k = uMetrics.x / 1.8; float sz = uMetrics.x * 0.815; float dz = (sz - vModel.z) / k; float ax = abs(vModel.x) / k;
            float sh = clamp(lum(alb) / max(lum(uTint.a > 0.5 ? lin(uTint.rgb) : alb), 0.02), 0.55, 1.3);
            vec3 orange = vec3(0.95, 0.135, 0.012), yellow = vec3(0.66, 0.80, 0.02), silver = vec3(0.60, 0.63, 0.66), navy = vec3(0.012, 0.018, 0.05); vec3 c = orange;
            if (uKind == 8) {
                float d = (uMetrics.w - vModel.z) / k; float b = min(abs(d - 0.07), abs(d - 0.17));
                c = b < 0.024 ? silver : (b < 0.034 ? yellow : orange);
            } else if (uClothPass > 0.5) {
                float a = length(vec2(abs(vModel.x) - uMetrics.y, vModel.z - sz)) / k; float b = min(abs(a - 0.24), abs(a - 0.38));
                c = b < 0.022 ? silver : (a < 0.17 ? yellow : (a < 0.178 ? navy : orange));
            } else {
                float b = min(abs(dz - 0.25), abs(dz - 0.36)); c = b < 0.025 ? silver : (dz < 0.075 ? yellow : (dz < 0.083 ? navy : orange));
                vec2 q = vModel.y < 0.0 ? vec2(vModel.x / k - 0.085, dz - 0.145) : vec2(vModel.x / k, dz - 0.155); float r = vModel.y < 0.0 ? 0.034 : 0.072; q = abs(q);
                if (max(q.x, q.y) < r && min(q.x, q.y) < r * 0.36) c = vec3(0.86);
            }
            alb = c * sh;
        } else if (pat > 0.5) {
            float f = 24.0 / max(uMetrics.x, 0.5);
            bool on = false;
            if (pat < 1.5) on = fract(vModel.z * f) < 0.5;                                            // righe
            else if (pat < 2.5) on = mod(floor(vModel.x * f) + floor(vModel.z * f), 2.0) < 1.0;      // quadri
            else { vec2 cell = fract(vec2(vModel.x, vModel.z) * f * 0.72) - 0.5; on = dot(cell, cell) < 0.045; }   // pois
            if (on) alb = lum(alb) > 0.22 ? alb * 0.52 : alb * 1.9 + 0.05;
        }
        if (uKind == 7 && uStyle.x > 4.5 && uStyle.z < 8.5 && uClothPass < 0.5 && vModel.y < -0.06 && abs(vModel.x) < 0.011) {
            alb *= 0.55;                                                                              // camicia: the button strip
            if (fract(vModel.z * 16.0 / max(uMetrics.x, 0.5)) < 0.22) alb *= 0.45;                   // and its buttons
        }
    }
    if (uKit[1].x > 0.0 && ((uKind == 7 && uClothPass < 0.5) || uKind == 10 || uKind == 11)) {
        // the hi-vis vest: painted on the shirt in the rest pose, so it bends with the body and never clips
        float ax = abs(vModel.x), dz = uKit[1].y - vModel.z; bool front = vModel.y < uKit[2].x;
        float e = min(uKit[1].x - 0.012 + max(0.0, dz - 0.09) * 0.6 - ax, vModel.z - uKit[1].w);       // armholes, hem
        e = min(e, length(vModel.xy - vec2(0.0, uKit[1].z)) - 0.082 + max(0.0, dz + 0.02) * 1.5);         // the neck, a shallow scoop
        bool arm = uKit[2].y > 0.5;                                                                       // the stab vest: navy, closed up to the neck
        if (front && !arm) e = min(e, (ax - (0.17 - dz) * 0.40) * 0.93);                                 // its V
        if (e > 0.0) {
            float l = clamp(lum(alb) / max(lum(uTint.a > 0.5 ? lin(uTint.rgb) : alb), 0.02), 0.6, 1.25);
            bool band = abs(dz - 0.215) < 0.025 || abs(dz - 0.315) < 0.025 || (abs(ax - uKit[1].x * 0.55) < 0.022 && dz < 0.215);
            if (arm) alb = (e < 0.008 ? vec3(0.010, 0.013, 0.026) : (abs(ax - uKit[1].x * 0.62) < 0.018 && dz < 0.12) || (dz > 0.30 && abs(fract(dz * 26.0) - 0.5) < 0.16) ? vec3(0.012, 0.017, 0.036) : vec3(0.021, 0.030, 0.064)) * l;
            else alb = e < 0.007 || (front && ax < 0.004) ? vec3(0.045, 0.05, 0.06) : (band ? vec3(0.62, 0.65, 0.68) : vec3(0.60, 0.80, 0.015)) * l;
            skin = false;
        }
    }
    if (uKind == 9 && uGarment < 0.5) {
        if (vUv.y < 0.24) alb = uShoeStyle < 0.5 ? vec3(0.72) : vec3(0.035);                          // the sole
        else if (uShoeStyle < 0.5 && vUv.y > 0.45 && vUv.x > 0.32 && vUv.x < 0.82 && fract(vUv.x * 7.0) < 0.38)
            alb = mix(alb, vec3(0.75), 0.75);                                                         // sneaker laces
    }
    vec3 n = normalize(vN); if (!gl_FrontFacing) n = -n;
    if (uStyle.z > 8.5 && uGarment < 0.5 && (uKind == 7 || uKind == 8) && uClothPass < 2.5) {
        // cloth, not a skin: soft folds, more of them where it is pulled together (the belt, the elbows, behind the knees)
        vec3 q = vModel * 26.0; float gather = uKind == 7 ? smoothstep(0.24, 0.02, abs(vModel.z - uMetrics.z - 0.06)) : smoothstep(0.16, 0.0, abs(vModel.z - uMetrics.w));
        float h = sin(q.x * 1.3 + 2.1 * sin(q.z * 0.33 + q.y * 0.4)) * (0.35 + gather) + 0.6 * sin(q.z * 1.1 + 1.7 * sin(q.x * 0.9 + q.y)) * (0.45 + 0.5 * gather) + 0.35 * sin(q.y * 1.9 + q.z * 0.8);
        vec3 dx = dFdx(vP), dy = dFdy(vP); vec3 r1 = cross(dy, n), r2 = cross(n, dx); float det = dot(dx, r1); vec3 g = sign(det) * (dFdx(h) * r1 + dFdy(h) * r2);
        float fade = clamp(1.0 - fwidth(h) * 0.9, 0.0, 1.0); n = normalize(abs(det) * n - g * 0.0026 * fade);
    }
    vec3 v = normalize(uCam - vP);
    float ao = 1.0, rough = 0.6;
    if (uHasOrm > 0.5) { vec3 orm = texture(uTex2, vUv).rgb; ao = mix(1.0, orm.r, 0.85); rough = orm.g; }
    if (skin) rough = clamp(uHasOrm > 0.5 ? rough : 0.55, uWorld > 0.5 ? 0.56 : 0.36, 0.82);     // out of doors arms and legs shone like wet clay beside the face
    else if (hair) rough = 0.42;
    else if (uKind == 4) rough = 0.06;
    else if (uKind == 3) rough = 0.35;
    else if (uHasOrm < 0.5) rough = 0.8;
    // ---- the studio's three lights (studio space: the person faces -Y)
    vec3 L1 = normalize(vec3(-0.55, -0.75, 0.62)); vec3 C1 = vec3(2.15, 2.0, 1.86);   // key, warm, front left high
    vec3 L2 = normalize(vec3(0.8, -0.5, 0.15));   vec3 C2 = vec3(0.5, 0.58, 0.7);    // fill, cool, right
    vec3 L3 = normalize(vec3(0.3, 0.9, 0.55));    vec3 C3 = vec3(1.5, 1.42, 1.3);    // rim, from behind
    vec3 amb = mix(vec3(0.09, 0.08, 0.075), vec3(0.16, 0.18, 0.22), n.z * 0.5 + 0.5);
    if (uWorld > 0.5) {
        // out on the water: the sun, the sky's light from above, the water's bounce from below (world space)
        L1 = normalize(uSunDir); C1 = uSunCol; L2 = vec3(0.0, 0.0, 1.0); C2 = uSkyAmb * 0.35; L3 = vec3(0.0, 0.0, -1.0); C3 = uSkyAmb * 0.12;
        amb = uSkyAmb * mix(0.35, 0.8, n.z * 0.5 + 0.5) * (skin ? 1.25 : 1.0);
    }
    float w = skin ? 0.35 : (hair ? 0.25 : 0.1);
    vec3 dif = vec3(0.0), spec = vec3(0.0);
    vec3 Ls[3] = vec3[3](L1, L2, L3); vec3 Cs[3] = vec3[3](C1, C2, C3);
    for (int i = 0; i < 3; i++) {
        float nl = dot(n, Ls[i]);
        float wr = max((nl + w) / (1.0 + w), 0.0);
        vec3 d = Cs[i] * wr;
        // light scattered under the skin; out on the water a lot weaker: with the low sun behind them the hands at the
        // helm went a flat dark red (all scatter, no light)
        if (skin) d += Cs[i] * (uWorld > 0.5 ? vec3(0.10, 0.055, 0.045) : vec3(0.55, 0.16, 0.1)) * max(wr - max(nl, 0.0), 0.0);
        dif += d;
        float sp = ggx(n, v, Ls[i], rough);
        if (hair) { vec3 hv = normalize(v + Ls[i]); sp = 0.5 * pow(1.0 - abs(dot(n, hv)), 6.0) * max(nl, 0.0) + sp * 0.5; }
        spec += Cs[i] * sp;
    }
    if (skin && uWorld > 0.5) { spec *= 0.6; if (uKind == 2 || uKind == 11) alb = mix(vec3(lum(alb)), alb, 0.84); }
    vec3 col = alb * (dif + amb) * ao + spec * (uKind == 4 ? 2.5 : 1.0) * mix(ao, 1.0, 0.5);
    // a bright edge where the rim light grazes (more on skin and hair)
    float fr = pow(1.0 - max(dot(n, v), 0.0), 4.0);
    col += fr * (skin || hair ? 0.18 : 0.08) * C3 * alb * (uWorld > 0.5 ? 0.0 : 2.0);
    o = vec4(col * uK, a);
}
"""

        const val BACK_FS = """#version 300 es
precision mediump float;
in vec2 vUv; uniform vec2 uCentre; uniform float uK; uniform float uAspect; out vec4 o;
void main() {
    vec2 d = (vUv - uCentre) * vec2(uAspect, 1.0);
    float glow = exp(-dot(d, d) * 2.4);
    vec3 top = vec3(0.018, 0.022, 0.03), mid = vec3(0.09, 0.08, 0.075);
    vec3 c = mix(top, mid, glow);
    c += vec3(0.07, 0.055, 0.04) * exp(-dot(d * vec2(1.0, 3.5), d * vec2(1.0, 3.5)) * 3.0) * smoothstep(0.45, 0.2, vUv.y);
    o = vec4(c * uK, 1.0);
}
"""
        const val FLOOR_VS = """#version 300 es
layout(location=0) in vec2 aPos; uniform mat4 uVP; uniform float uR; out vec2 vQ;
void main() { vQ = aPos; gl_Position = uVP * vec4(aPos * uR * vec2(1.0, 0.8), 0.002, 1.0); }
"""
        const val FLOOR_FS = """#version 300 es
precision mediump float;
in vec2 vQ; out vec4 o;
void main() { float r = length(vQ); float s = 1.0 - 0.62 * exp(-r * r * 3.5) * smoothstep(1.0, 0.6, r); o = vec4(vec3(s), 1.0); }
"""
    }
}
