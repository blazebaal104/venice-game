// North-up, world-aligned image tiles shared by the map screens. The camera transform is applied
// on the UI canvas once; rotation / zoom / pan never cause a synchronous map redraw.
package com.blazebaal.venice.ui

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.MapTiles.Bounds
import com.blazebaal.venice.core.MapTiles.Key
import com.blazebaal.venice.core.MapTiles.SatKey
import java.io.File
import kotlin.math.*

object MapLayer {
    const val SATELLITE_ATTRIBUTION = "Powered by Esri — Source: Esri, Maxar, Earthstar Geographics, and the GIS User Community"
    class Stop(val name: String, val x: Float, val y: Float)
    @Volatile var stops: List<Stop> = emptyList(); private set

    private class State(val offline: OfflineMapTiles, val satellite: SatelliteMapTiles,
                        val geo: MapTiles.Mercator, val overview: Bitmap?, val overviewBounds: Bounds)
    @Volatile private var state: State? = null
    @Volatile private var loading = false
    private val lock = Any()

    // No shared viewport bitmap. The views have separate zoom hysteresis and demand throttles;
    // switching screens keeps both caches intact.
    private class ViewState {
        var offlineLevel: Int?=null
        var satelliteZoom: Int?=null
        var requestedAt=Long.MIN_VALUE
        var satellite=false
    }
    private val mini=ViewState()
    private val full=ViewState()
    private var lastView:ViewState?=null

    fun load(ctx: Context, onReady: () -> Unit) {
        synchronized(lock) {
            if (state!=null) { onReady(); return }
            if (loading) return
            loading=true
        }
        val app=ctx.applicationContext
        Thread({
            try {
                val m=app.assets.open("venice.map").use { MapData(it) }
                GameState.minX=m.minX; GameState.minY=m.minY
                stops=try {
                    app.assets.open("landmarks/actv.txt").bufferedReader().useLines { lines ->
                        lines.mapNotNull { l ->
                            val p=l.split('\t')
                            if(p.size<3) null else {
                                val x=p[1].toFloatOrNull(); val y=p[2].toFloatOrNull()
                                if(x==null || y==null) null else Stop(p[0],x,y)
                            }
                        }.distinctBy { it.name }.toList()
                    }
                } catch (_:Exception) { emptyList() }
                // The bundled low-resolution overview is used only while the new tiles are
                // being generated. Its original 3 m/px coordinate system is unchanged.
                val dims=BitmapFactory.Options().apply { inJustDecodeBounds=true }
                var overview:Bitmap?=null
                try {
                    app.assets.open("minimap.png").use { BitmapFactory.decodeStream(it,null,dims) }
                    val opts=BitmapFactory.Options().apply {
                        inSampleSize=4; inPreferredConfig=Bitmap.Config.RGB_565
                    }
                    overview=app.assets.open("minimap.png").use { BitmapFactory.decodeStream(it,null,opts) }
                } catch (_:Exception) { }
                val offline=OfflineMapTiles(m)
                val ob=if(overview==null || dims.outWidth<=0 || dims.outHeight<=0) offline.bounds
                    else Bounds(m.minX,-(m.minY+dims.outHeight*3f),m.minX+dims.outWidth*3f,-m.minY)
                state=State(offline,SatelliteMapTiles(File(app.cacheDir,"sat")),MapTiles.Mercator(m.lat0,m.lon0),overview,ob)
            } catch(e:Exception) {
                android.util.Log.e("MapLayer","Could not load map",e)
            } finally { loading=false; onReady() }
        },"map-data").apply { isDaemon=true; priority=Thread.NORM_PRIORITY-1; start() }
    }

    /** Cancel queued work on leaving the fullscreen map, never clear its useful downloaded tiles. */
    fun dropRegion() {
        full.requestedAt=Long.MIN_VALUE; mini.requestedAt=Long.MIN_VALUE; lastView=null
        val s=state ?: return
        s.offline.request(emptyList()) {}; s.satellite.request(emptyList()) {}
    }
    fun clampCenter(x:Float,y:Float):Pair<Float,Float> {
        val b=state?.offline?.bounds ?: return x to y
        return MapTiles.clampCenter(x,y,b.left-256f,-b.bottom-256f,b.right+256f,-b.top+256f)
    }
    fun named()=Places.named(GameState.lat0,GameState.lon0)

    fun toScreen(x:Float,y:Float,cx:Float,cy:Float,pxPerM:Float,rotDeg:Float):PointF {
        val dx=(x-cx)*pxPerM; val dy=-(y-cy)*pxPerM
        val a=Math.toRadians(rotDeg.toDouble())
        return PointF((dx*cos(a)-dy*sin(a)).toFloat(),(dx*sin(a)+dy*cos(a)).toFloat())
    }

    /** Source bits only for imagery actually composited this frame. */
    data class DrawResult(val sources:Int=0,val coverage:Float=0f) {
        val satellite get()=coverage>0.5f
        fun credit():String=buildList {
            if(sources and SatelliteMapTiles.MT!=0) add("© MapTiler, Maxar")
            if(sources and SatelliteMapTiles.PCN!=0) add("© Geoportale Nazionale")
            if(sources and SatelliteMapTiles.ESRI!=0) add("© Esri, Maxar")
        }.joinToString(" · ")
    }
    private val paint=Paint(Paint.FILTER_BITMAP_FLAG)
    private val background=Paint()
    private val dst=RectF()

    private fun drawBitmap(c:Canvas, image:Bitmap, b:Bounds, clip:Bounds, pad:Int=0) {
        val s=c.save()
        c.clipRect(clip.left,clip.top,clip.right,clip.bottom)
        val px=(b.right-b.left)*pad/(image.width-2*pad)
        val py=(b.bottom-b.top)*pad/(image.height-2*pad)
        dst.set(b.left-px,b.top-py,b.right+px,b.bottom+py)
        c.drawBitmap(image,null,dst,paint)
        c.restoreToCount(s)
    }

    private fun offline(c:Canvas,s:State,k:Key) {
        val clip=k.bounds()
        // Parent fallback in world coordinates retains the exact alignment even for negative
        // indices. Draw the padded tile with its full transform, then clip to the child bounds.
        var parent=k
        while(parent.level>=MapTiles.MIN_LEVEL) {
            val b=s.offline.cache[parent]
            if(b!=null) {
                drawBitmap(c,b,parent.bounds(),clip,OfflineMapTiles.PAD)
                return
            }
            parent=parent.parent()
        }
        // On zooming out, retain any of the detailed tiles already available. The overview
        // stays beneath the uncovered portions until the coarse tile finishes.
        if(k.level<MapTiles.MAX_LEVEL) for(y in 0..1) for(x in 0..1) {
            val child=k.child(x,y); val b=s.offline.cache[child] ?: continue
            drawBitmap(c,b,child.bounds(),child.bounds(),OfflineMapTiles.PAD)
        }
    }

    private data class SatelliteDraw(val sources:Int,val fraction:Float)
    private fun satelliteParent(s:State,k:SatKey):Pair<SatKey,SatelliteMapTiles.Image>? {
        var parent=k
        while(parent.z>=10 && parent.z>=k.z-5) {
            val image=s.satellite.cache[parent]
            if(image!=null) return parent to image
            parent=parent.parent()
        }
        return null
    }
    private fun satellite(c:Canvas,s:State,k:SatKey,ready:Pair<SatKey,SatelliteMapTiles.Image>?):SatelliteDraw {
        val b=s.geo.bounds(k)
        ready?.let { (parent,image) ->
            drawBitmap(c,image.bitmap,s.geo.bounds(parent),b)
            return SatelliteDraw(image.source,1f)
        }
        if(k.z<19) {
            var bits=0; var n=0
            for(y in 0..1) for(x in 0..1) {
                val child=k.child(x,y); val image=s.satellite.cache[child] ?: continue
                drawBitmap(c,image.bitmap,s.geo.bounds(child),s.geo.bounds(child))
                bits=bits or image.source; n++
            }
            if(n>0) return SatelliteDraw(bits,n/4f)
        }
        return SatelliteDraw(0,0f)
    }

    /** Call inside a clipped canvas whose origin is the centre of the view. Width/height are
     * actual visible half extents, not a pre-expanded circle. Selection and drawing use the
     * same rotated bounds. */
    fun draw(ink:Ink,cx:Float,cy:Float,pxPerM:Float,rotDeg:Float,halfW:Float,halfH:Float=halfW,
             minimap:Boolean=false,active:Boolean=true,done:()->Unit):DrawResult {
        val c=ink.c
        background.color=MapPalette.WATER
        c.drawRect(-halfW*pxPerM,-halfH*pxPerM,halfW*pxPerM,halfH*pxPerM,background)
        val s=state ?: return DrawResult()
        if(!cx.isFinite() || !cy.isFinite() || !pxPerM.isFinite() || pxPerM<=0f) return DrawResult()
        val v=if(minimap) mini else full
        val b=MapTiles.viewport(cx,cy,halfW,halfH,rotDeg)
        val level=MapTiles.offlineLevel(pxPerM,v.offlineLevel)
        v.offlineLevel=level
        val offlineKeys=MapTiles.keys(b,level)
        val wantSat=Settings.mapSatellite
        val sz=if(wantSat) s.geo.zoom(b,pxPerM,v.satelliteZoom,if(minimap) 16 else 48) else 0
        if(wantSat) v.satelliteZoom=sz
        val satKeys=if(wantSat) s.geo.keys(b,sz) else emptyList()
        // Hold references for this frame so background suppression cannot race cache eviction.
        val readySat=satKeys.associateWith { satelliteParent(s,it) }
        val fullSatellite=satKeys.isNotEmpty() && readySat.values.all { it!=null }
        val now=SystemClock.elapsedRealtime()
        if(active && (lastView!==v || v.requestedAt==Long.MIN_VALUE || now-v.requestedAt>=120 || v.satellite!=wantSat)) {
            v.requestedAt=now; v.satellite=wantSat; lastView=v
            // Current visible tiles first. A small adjacent halo is useful while driving or panning.
            val margin=min(Key(level,0,0).span*0.40f, if(minimap) 60f else 100f)
            val nearby=MapTiles.keys(b.expand(margin),level)
            val parent=if(level> -2) offlineKeys.map { it.parent() }.distinct() else emptyList()
            s.offline.request(if(fullSatellite) emptyList() else (offlineKeys+parent+nearby).distinct(),done)
            val parents=if(sz>10) satKeys.map { it.parent() }.distinct() else emptyList()
            s.satellite.request((parents+satKeys).distinct(),done)
        }
        val save=c.save()
        c.rotate(rotDeg); c.scale(pxPerM,pxPerM); c.translate(-cx,cy)

        // Vector fallback stays visible in every missing satellite rectangle, including while
        // driving offline. A satellite tile arriving never wipes any other part of the map.
        if(!fullSatellite) {
            s.overview?.let { drawBitmap(c,it,s.overviewBounds,b) }
            for(k in offlineKeys) if(k.bounds().intersects(s.offline.bounds)) offline(c,s,k)
        }
        var source=0; var covered=0f; var total=0f
        for(k in satKeys) {
            val kb=s.geo.bounds(k)
            val area=(min(kb.right,b.right)-max(kb.left,b.left)).coerceAtLeast(0f)*
                (min(kb.bottom,b.bottom)-max(kb.top,b.top)).coerceAtLeast(0f)
            total+=area
            val result=satellite(c,s,k,readySat[k])
            source=source or result.sources; covered+=area*result.fraction
        }
        c.restoreToCount(save)
        return DrawResult(source,(if(total>0f) covered/total else 0f).coerceIn(0f,1f))
    }
}
