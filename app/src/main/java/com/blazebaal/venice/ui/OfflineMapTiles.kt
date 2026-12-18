// Offline cartography generated on demand from the same world data as the 3D game.
// Independent square raster tiles: the UI only composites images, never tessellates geometry.
package com.blazebaal.venice.ui

import android.graphics.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.MapTiles.Bounds
import com.blazebaal.venice.core.MapTiles.Key
import kotlin.math.*

internal class OfflineMapTiles(private val map: MapData) {
    companion object {
        const val PAD = 2
        const val N = MapTiles.PIXELS + PAD * 2
        private val MARSH = 0xFFA8C5A3.toInt()
        private val QUAY = 0xFFE9E2D6.toInt()
        private val BUILDING = 0xFFD4AB92.toInt()
        private val BUILDING_EDGE = 0xFFB88C75.toInt()
        private val RAIL = 0xFF888681.toInt()
        private val ROAD_EDGE = 0xFFCBC8BF.toInt()
    }
    val bounds = Bounds(map.minX, -(map.minY + map.tilesY * TILE_SIZE), map.minX + map.tilesX * TILE_SIZE, -map.minY)
    val cache = MapTileCache<Key, Bitmap>(32 * 1024 * 1024, ::bitmapBytes)
    @Volatile private var wanted = emptySet<Key>()
    private val work = LatestMapWork(2, "offline-map", cache::contains) { key ->
        val image = render(key)
        if (image != null) { cache.put(key, image); true } else false
    }
    fun request(keys: List<Key>, done: () -> Unit) {
        val visible = keys.filter { it.bounds().intersects(bounds) }
        wanted = visible.toSet()
        work.request(visible, done)
    }

    // World geometry is bucketed in 256 m cells. The index is immutable once published.
    private class Index<T : Any>(private val items: List<T>, private val box: (T) -> Bounds) {
        private val grid = HashMap<Long, MutableList<Int>>()
        private val global = ArrayList<Int>()
        private fun k(x: Int, y: Int) = (x.toLong() shl 32) xor (y.toLong() and 0xffffffffL)
        private fun cell(v: Float) = floor(v / TILE_SIZE).toInt()
        init {
            for ((i, item) in items.withIndex()) {
                val b = box(item)
                val x0 = cell(b.left); val x1 = cell(b.right); val y0 = cell(b.top); val y1 = cell(b.bottom)
                if ((x1 - x0 + 1L) * (y1 - y0 + 1L) > 64L) global.add(i)
                else for (y in y0..y1) for (x in x0..x1) grid.getOrPut(k(x,y)) { ArrayList() }.add(i)
            }
        }
        fun query(b: Bounds): List<T> {
            val ids = HashSet<Int>()
            for (y in cell(b.top)..cell(b.bottom)) for (x in cell(b.left)..cell(b.right))
                grid[k(x,y)]?.let(ids::addAll)
            ids.addAll(global)
            return ids.sorted().mapNotNull { i -> items[i].takeIf { box(it).expand(0.1f).intersects(b) } }
        }
    }
    private fun extent(xy: FloatArray, padding: Float = 0f): Bounds {
        var l = Float.POSITIVE_INFINITY; var t = l; var r = Float.NEGATIVE_INFINITY; var b = r
        for (i in xy.indices step 2) { l = min(l, xy[i]); r = max(r, xy[i]); t = min(t, -xy[i+1]); b = max(b, -xy[i+1]) }
        return Bounds(l, t, r, b).expand(padding)
    }
    private data class Line(val kind: Int, val width: Float, val xy: FloatArray, val west: Boolean, val box: Bounds)
    private data class Area(val kind: Int, val xy: FloatArray, val box: Bounds)
    private data class Extra(val roof: Int, val xy: FloatArray, val box: Bounds)
    private class Geometry(val lines: Index<Line>, val areas: Index<Area>, val extras: Index<Extra>)
    private val geometry by lazy {
        val lines = ArrayList<Line>()
        for (l in OsmMap.lines) if (!l.westOwned && l.kind != OsmMap.L_WATERWAY && l.xy.size >= 4)
            lines.add(Line(l.kind, l.width, l.xy, false, extent(l.xy, l.width+3)))
        for (l in WestOverlay.lines) {
            val kind = when (l.kind) { 0 -> OsmMap.L_ROAD; 1 -> OsmMap.L_RAIL; 2 -> OsmMap.L_TRAM; 3 -> 6; else -> OsmMap.L_PATH }
            if (l.xy.size < 4) continue
            if (kind == OsmMap.L_ROAD || kind == OsmMap.L_TRAM) {
                for (i in 0 until l.xy.size-2 step 2) {
                    val ax=l.xy[i]; val ay=l.xy[i+1]; val bx=l.xy[i+2]; val by=l.xy[i+3]
                    if (WestOverlay.roadSuppressed((ax+bx)/2, (ay+by)/2, bx-ax, by-ay)) continue
                    val xy=floatArrayOf(ax,ay,bx,by)
                    lines.add(Line(kind,l.width,xy,true,extent(xy,l.width+3)))
                }
            } else lines.add(Line(kind,l.width,l.xy,true,extent(l.xy,l.width+3)))
        }
        // Only use mapped parks / recreation overlays. Broad land-use and water polygons can
        // overlap the navigable canal mask, which is authoritative for coastlines.
        val areas = OsmMap.areas.filter { it.kind == OsmMap.A_GREEN || it.kind == OsmMap.A_PITCH }
            .filter { it.xy.size >= 6 }.map { Area(it.kind,it.xy,extent(it.xy)) }
        val extras = OsmMap.extraBuildings.filter { it.xy.size >= 6 }.map { Extra(it.roof,it.xy,extent(it.xy)) }
        Geometry(Index(lines) { it.box }, Index(areas) { it.box }, Index(extras) { it.box })
    }

    private data class Base(val t: TileData, val ground: Bitmap?, val mask: Bitmap?, val roofs: List<Roof>)
    private data class Roof(val path: Path, val box: Bounds, val color: Int)
    private val base = MapTileCache<Int, Base>(28 * 1024 * 1024) { b ->
        (b.ground?.allocationByteCount ?: 0) + (b.mask?.allocationByteCount ?: 0) +
            (b.t.hard?.size ?: 0) + (b.t.marsh?.size ?: 0) + (b.t.cls?.size ?: 0) +
            b.t.buildings.sumOf { it.xy.size * 12 + it.roofTris.size * 2 } + 2048
    }

    private fun mix(a: Int, b: Int, f: Int): Int {
        fun channel(s: Int) = (((a shr s) and 255) * (255-f) + ((b shr s) and 255)*f + 127)/255
        return Color.rgb(channel(16),channel(8),channel(0))
    }
    private fun mutedRoof(color: Int) = mix(color, BUILDING, 100)

    private fun path(xy: FloatArray, ox: Float = 0f, oy: Float = 0f, closed: Boolean = false): Path {
        val p = Path()
        if (xy.size >= 2) {
            p.moveTo(xy[0]+ox, -(xy[1]+oy))
            for (i in 2 until xy.size step 2) p.lineTo(xy[i]+ox,-(xy[i+1]+oy))
            if (closed) p.close()
        }
        return p
    }
    private fun roof(t: TileData, b: BuildingData): Roof? {
        if (b.ringSizes.isEmpty() || b.ringSizes[0] < 3) return null
        val xy = FloatArray(b.xy.size) { i -> b.xy[i] + if (i%2 == 0) t.ox else t.oy }
        val p = Path().apply { fillType = Path.FillType.EVEN_ODD }
        var o = 0
        for (n in b.ringSizes) {
            if (n >= 3) {
                p.moveTo(xy[o],-xy[o+1])
                for (i in 1 until n) p.lineTo(xy[o+2*i],-xy[o+2*i+1])
                p.close()
            }
            o += n*2
        }
        var sx=0f; var sy=0f; var area=0f
        val n=b.ringSizes[0]
        for (i in 0 until n) {
            val j=(i+1)%n; sx+=xy[i*2]; sy+=xy[i*2+1]
            area+=b.xy[i*2]*b.xy[j*2+1]-b.xy[j*2]*b.xy[i*2+1]
        }
        val wc=WestOverlay.classify(sx/n,sy/n,abs(area)*0.5f,b.height)
        val color=when {
            wc != WestOverlay.B_HISTORIC -> MapPalette.WEST_ROOFS.getOrElse(wc) { BUILDING }
            b.kind == 2 -> MapPalette.ROOF_CHURCH
            b.kind == 3 -> MapPalette.ROOF_PUBLIC
            b.kind == 4 -> MapPalette.ROOF_SHED
            b.kind == 5 -> MapPalette.ROOF_PONTOON
            b.kind == 6 -> MapPalette.ROOF_TOWER
            else -> MapPalette.ROOFS[Math.floorMod(b.seed,MapPalette.ROOFS.size)]
        }
        return Roof(p,extent(xy),mutedRoof(color))
    }
    private fun baseTile(tx: Int, ty: Int): Base? {
        if (!map.hasTile(tx,ty)) return null
        val id=ty*map.tilesX+tx
        base[id]?.let { return it }
        val t = MapFixes.applyTo(map.load(tx,ty) ?: return null)
        WestOverlay.applyGround(t)
        val hard=t.hard
        val ground: Bitmap?; val mask: Bitmap?
        if (hard == null) { ground=null; mask=null }
        else {
            // The one-metre mask has a one-sample border on every side. Keep the border
            // for bilinear sampling across the exact world-tile boundary.
            val colors=IntArray(MASK_N*MASK_N); val masks=IntArray(colors.size)
            for (j in 0 until MASK_N) for (i in 0 until MASK_N) {
                val k=(MASK_N-1-j)*MASK_N+i
                val solid=hard[k].toInt() and 255
                val vegetation=t.marsh?.get(k)?.toInt()?.and(255) ?: 0
                val cls=t.cls?.get(k)?.toInt()?.and(255) ?: 0
                val land=if (cls==8) QUAY else MapPalette.GROUND.getOrElse(cls.coerceAtLeast(1)) { MapPalette.GROUND[1] }
                colors[j*MASK_N+i]=mix(mix(MapPalette.WATER,MARSH,vegetation),land,solid)
                masks[j*MASK_N+i]=solid shl 24
            }
            ground=Bitmap.createBitmap(colors,MASK_N,MASK_N,Bitmap.Config.RGB_565)
            mask=Bitmap.createBitmap(masks,MASK_N,MASK_N,Bitmap.Config.ARGB_8888)
        }
        val b=Base(t,ground,mask,t.buildings.mapNotNull { roof(t,it) })
        base.put(id,b)
        return b
    }
    private fun cellBounds(t: TileData) = Bounds(t.ox,-t.oy-TILE_SIZE,t.ox+TILE_SIZE,-t.oy)
    private fun bases(b: Bounds, pad: Int): Sequence<Base> = sequence {
        val x0=max(0,floor((b.left-map.minX)/TILE_SIZE).toInt()-pad)
        val x1=min(map.tilesX-1,floor((b.right-map.minX)/TILE_SIZE).toInt()+pad)
        val y0=max(0,floor((-b.bottom-map.minY)/TILE_SIZE).toInt()-pad)
        val y1=min(map.tilesY-1,floor((-b.top-map.minY)/TILE_SIZE).toInt()+pad)
        for (ty in y0..y1) for (tx in x0..x1) baseTile(tx,ty)?.let { yield(it) }
    }

    private fun render(key: Key): Bitmap? {
        if (key !in wanted) return null
        val b=key.bounds(); val scale=MapTiles.PIXELS/key.span
        val view=b.expand(PAD/scale+0.5f)
        val image=Bitmap.createBitmap(N,N,Bitmap.Config.RGB_565)
        val c=Canvas(image)
        c.drawColor(MapPalette.WATER)
        c.translate(PAD.toFloat(),PAD.toFloat()); c.scale(scale,scale); c.translate(-b.left,-b.top)
        val fill=Paint(Paint.ANTI_ALIAS_FLAG)
        val stroke=Paint(Paint.ANTI_ALIAS_FLAG).apply { style=Paint.Style.STROKE; strokeCap=Paint.Cap.ROUND; strokeJoin=Paint.Join.ROUND }
        val bitmapPaint=Paint(Paint.FILTER_BITMAP_FLAG)
        val rect=RectF()
        fun ground(bases: Iterable<Base>, mask: Boolean) {
            for (g in bases) {
                val t=g.t; val bb=cellBounds(t)
                if (!bb.intersects(view)) continue
                val bm=if (mask) g.mask else g.ground
                if (bm == null) continue
                val save=c.save()
                c.clipRect(bb.left,bb.top,bb.right,bb.bottom)
                rect.set(bb.left-1,bb.top-1,bb.right+1,bb.bottom+1)
                c.drawBitmap(bm,null,rect,bitmapPaint)
                c.restoreToCount(save)
            }
        }
        // Zoomed-out tiles may cover hundreds of world cells. Stream them through the
        // byte-bounded cache instead of retaining a city's worth of masks and paths at once.
        if (scale < 0.15f) {
            for (g in bases(view,0)) {
                // A zoomed-out tile can span hundreds of world cells. Yield obsolete work
                // before it blocks both workers when the player returns to driving.
                if (key !in wanted) return null
                ground(listOf(g),false)
                if (scale>=0.045f) {
                    val sv=c.save(); val bb=cellBounds(g.t)
                    c.clipRect(bb.left,bb.top,bb.right,bb.bottom)
                    for (r in g.roofs) if (r.box.intersects(view)) {
                        fill.color=r.color; c.drawPath(r.path,fill)
                    }
                    c.restoreToCount(sv)
                }
            }
        }
        val tiles=if (scale>=0.15f) bases(view,1).toList() else emptyList()
        if (key !in wanted) return null
        ground(tiles,false)
        val geo=geometry
        val areas=geo.areas.query(view)
        // Clip park polygons to solid ground using the mask. No OSM polygon can block a canal.
        if (areas.isNotEmpty() && tiles.isNotEmpty()) {
            val save=c.saveLayer(view.left,view.top,view.right,view.bottom,null)
            for (a in areas) { fill.color=if (a.kind==OsmMap.A_PITCH) 0xFFC1D9AF.toInt() else MapPalette.GROUND[2]; c.drawPath(path(a.xy,closed=true),fill) }
            val maskLayer=Paint().apply { xfermode=PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
            val m=c.saveLayer(view.left,view.top,view.right,view.bottom,maskLayer)
            ground(tiles,true)
            c.restoreToCount(m); c.restoreToCount(save)
        }

        // Quay / water boundary stays clean and visible even when zoomed out.
        if (scale>=0.25f) {
            stroke.color=MapPalette.COAST; stroke.strokeWidth=max(0.25f,0.65f/scale)
            for (g in tiles) if (cellBounds(g.t).expand(2f).intersects(view)) for (w in g.t.walls)
                c.drawPath(path(w,g.t.ox,g.t.oy),stroke)
        }
        val roads=geo.lines.query(view.expand(8f))
        val roadDetail=scale>=0.16f; val fine=scale>=0.85f
        // Area roads first, narrow calli only when there is room to see them.
        for (kind in intArrayOf(OsmMap.L_RAIL,OsmMap.L_ROAD,OsmMap.L_TRAM,OsmMap.L_PATH,OsmMap.L_STEPS,6)) {
            if (kind in OsmMap.L_PATH..OsmMap.L_STEPS && !roadDetail) continue
            for (pass in 0..1) for (l in roads) if (l.kind==kind) {
                val width=when (kind) {
                    OsmMap.L_RAIL -> max(1.7f,l.width)
                    OsmMap.L_PATH,OsmMap.L_STEPS -> max(0.8f,l.width)
                    6 -> 4.6f
                    else -> max(1.4f,l.width)
                }
                if (!roadDetail && kind==OsmMap.L_ROAD && width<4f) continue
                if (kind==OsmMap.L_RAIL && pass==0) stroke.color=MapPalette.RAIL_BED
                else stroke.color=if (pass==0) ROAD_EDGE else when(kind) {
                    OsmMap.L_RAIL -> RAIL
                    OsmMap.L_TRAM -> 0xFF969EA0.toInt()
                    6 -> MapPalette.MOVER_DECK
                    else -> MapPalette.ROAD
                }
                stroke.strokeWidth=if (kind==OsmMap.L_RAIL && pass==1) max(0.3f,0.7f/scale)
                    else width+if(pass==0) min(1.5f,1f/scale) else 0f
                c.drawPath(path(l.xy),stroke)
            }
        }

        // Building rings are separate paths, preserving their actual courtyard holes without
        // cancelling overlapping neighbours via a global even-odd fill.
        if (scale>=0.045f) {
            for (g in tiles) for (r in g.roofs) if (r.box.intersects(view)) {
                fill.color=r.color; c.drawPath(r.path,fill)
                if (fine) { stroke.color=BUILDING_EDGE; stroke.strokeWidth=max(0.1f,0.55f/scale); c.drawPath(r.path,stroke) }
            }
            for (r in geo.extras.query(view)) {
                fill.color=mutedRoof(r.roof); c.drawPath(path(r.xy,closed=true),fill)
            }
            for (xy in listOf(MapVector.STATION,MapVector.GARAGE)) if (extent(xy).intersects(view)) {
                fill.color=if (xy===MapVector.STATION) MapPalette.STATION_ROOF else MapPalette.GARAGE_DECK
                c.drawPath(path(xy,closed=true),fill)
            }
        }
        // Navigable bridges and piers must be above the bank/building layer.
        if (roadDetail) for (g in tiles) {
            val t=g.t
            fill.color=MapPalette.PIER
            for (p in t.pierPolys) c.drawPath(path(p.xy,t.ox,t.oy,true),fill)
            for (p in t.piers) { stroke.color=MapPalette.PIER; stroke.strokeWidth=max(1f,p.width); c.drawPath(path(p.xy,t.ox,t.oy),stroke) }
            for (br in t.bridges) {
                val p=path(br.xy,t.ox,t.oy)
                stroke.color=MapPalette.BRIDGE_CASING; stroke.strokeWidth=br.width+1f; c.drawPath(p,stroke)
                stroke.color=MapPalette.BRIDGE; stroke.strokeWidth=br.width; c.drawPath(p,stroke)
            }
            if (scale>=1.1f) {
                fill.color=MapPalette.TREE
                for (p in t.points) if (p.type==Feature.TREE) c.drawCircle(p.x+t.ox,-p.y-t.oy,1.8f,fill)
            }
        }
        return image
    }
}
