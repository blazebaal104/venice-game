package com.blazebaal.venice.ui

import android.graphics.*
import android.os.SystemClock
import com.blazebaal.venice.BuildConfig
import com.blazebaal.venice.core.MapTiles.SatKey
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.*

/** Only visible satellite tiles are downloaded, with a small parent level for progressive display.
 * Network work is independent of offline rendering and the most recent view wins the pending queue. */
internal class SatelliteMapTiles(private val dir: File) {
    companion object {
        const val MT = 1; const val PCN = 2; const val ESRI = 4
        private const val PCN_URL = "http://wms.pcn.minambiente.it/ogc?map=/ms_ogc/WMS_v1.3/raster/ortofoto_colore_12.map"
        private const val MAX_BYTES = 3 * 1024 * 1024
        private const val DISK_BYTES = 96L * 1024 * 1024
    }
    data class Image(val bitmap: Bitmap, val source: Int)
    val cache=MapTileCache<SatKey,Image>(40*1024*1024) { bitmapBytes(it.bitmap) }
    private val worker=LatestMapWork(4,"satellite-map",cache::contains) { k ->
        val image=fetch(k)
        if (image!=null) { cache.put(k,image); true } else false
    }
    fun request(keys: List<SatKey>, done: () -> Unit) = worker.request(keys,done)
    private var mtRetryAt=0L
    private var pcnRetryAt=0L
    private var nextTrim=0L
    @Volatile private var pcnLayer: String?=null
    private val gate=Any()

    init { dir.mkdirs() }

    // Keep using the configured providers and existing disk cache. Decode and validate before
    // publishing; no broken JPEG or interrupted download can poison the memory cache.
    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
        if (bounds.outWidth !in 64..1024 || bounds.outHeight !in 64..1024) return null
        return BitmapFactory.decodeByteArray(bytes,0,bytes.size,BitmapFactory.Options().apply {
            inPreferredConfig=Bitmap.Config.RGB_565
            inSampleSize=if(max(bounds.outWidth,bounds.outHeight)>512) 2 else 1
        })
    }

    private fun file(src: Int,k: SatKey) = File(dir,"${when(src){MT->"mt";PCN->"pcn";else->"sat"}}_${k.z}_${k.x}_${k.y}.jpg")
    private fun saved(src: Int,k: SatKey): Image? {
        val f=file(src,k)
        if (f.length() !in 1L..MAX_BYTES.toLong()) return null
        val b=try { decode(f.readBytes()) } catch (_:Exception) { null }
        if (b==null || src==PCN && blank(b)) { f.delete(); return null }
        f.setLastModified(System.currentTimeMillis()); trim()
        return Image(b,src)
    }

    private fun blank(b: Bitmap): Boolean {
        var lit=0
        for (i in 0..7) for (j in 0..7) {
            val p=b.getPixel(i*(b.width-1)/7,j*(b.height-1)/7)
            if (Color.alpha(p)>200 && Color.red(p)+Color.green(p)+Color.blue(p) in 30..720) lit++
        }
        return lit<6
    }

    private fun get(url: String, image: Boolean): ByteArray? {
        val conn=URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout=3500; conn.readTimeout=5000
            conn.setRequestProperty("User-Agent","GTACTV/1.0 (Venice boat game; github.com/blazebaal104/venice-game)")
            if (conn.responseCode!=200 || image && conn.contentType?.startsWith("image/")!=true) return null
            val output=java.io.ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val data=ByteArray(8192)
                while (true) {
                    val n=input.read(data); if (n<0) break
                    if (output.size()+n>MAX_BYTES) return null
                    output.write(data,0,n)
                }
            }
            return output.toByteArray()
        } finally { conn.disconnect() }
    }

    private fun pcnUrl(k: SatKey): String? {
        var name=pcnLayer
        if (name==null) {
            val xml=get("$PCN_URL&SERVICE=WMS&REQUEST=GetCapabilities&VERSION=1.1.1",false)
                ?.toString(Charsets.UTF_8) ?: return null
            name=Regex("<Name>([^<]+)</Name>").findAll(xml).map { it.groupValues[1] }
                .firstOrNull { it.contains("2012") && it.endsWith("33") } ?: "OI.ORTOIMMAGINI.2012.33"
            pcnLayer=name
        }
        val n=(1 shl k.z).toDouble()
        fun lon(t:Int)=t/n*360.0-180.0
        fun lat(t:Int)=Math.toDegrees(atan(sinh(PI*(1.0-2.0*t/n))))
        val bbox="${lon(k.x)},${lat(k.y+1)},${lon(k.x+1)},${lat(k.y)}"
        return "$PCN_URL&SERVICE=WMS&VERSION=1.1.1&REQUEST=GetMap&LAYERS=$name&STYLES=&SRS=EPSG:4326&BBOX=$bbox&WIDTH=512&HEIGHT=512&FORMAT=image/jpeg"
    }

    private fun trySource(src:Int,k:SatKey):Image? {
        try {
            val url=when(src) {
                MT->"https://api.maptiler.com/tiles/satellite-v2/${k.z}/${k.x}/${k.y}.jpg?key=${BuildConfig.MAPTILER_KEY}"
                PCN->pcnUrl(k) ?: return null
                else->"https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/${k.z}/${k.y}/${k.x}"
            }
            val bytes=get(url,true) ?: return null
            val b=decode(bytes) ?: return null
            if (src==PCN && blank(b)) return null
            val target=file(src,k)
            val tmp=File(dir,target.name+".tmp")
            try { tmp.writeBytes(bytes); if (!tmp.renameTo(target)) tmp.delete() } catch (_:Exception) { tmp.delete() }
            trim()
            return Image(b,src)
        } catch (_:Exception) { return null }
    }

    private fun fetch(k: SatKey): Image? {
        val preferred=if (BuildConfig.MAPTILER_KEY.isNotEmpty()) MT else PCN
        // Cache reads precede any network attempt, including fallback photos already saved.
        saved(preferred,k)?.let { return it }
        saved(ESRI,k)?.let { return it }
        val now=SystemClock.elapsedRealtime()
        val allowed=synchronized(gate) { now >= (if (preferred==MT) mtRetryAt else pcnRetryAt) }
        if (allowed) {
            trySource(preferred,k)?.let { return it }
            synchronized(gate) {
                // Outages / rate limiting no longer hold up every subsequent minimap tile.
                if (preferred==MT) mtRetryAt=now+60_000L else pcnRetryAt=now+60_000L
            }
        }
        return trySource(ESRI,k)
    }

    private fun trim() {
        synchronized(gate) {
            val now=SystemClock.elapsedRealtime()
            if(now<nextTrim) return
            nextTrim=now+90_000L
            val files=dir.listFiles { f -> f.name.endsWith(".jpg") }?.sortedBy { it.lastModified() } ?: return
            var bytes=files.sumOf { it.length() }
            for (f in files) { if(bytes<=DISK_BYTES) break; val n=f.length(); if(f.delete()) bytes-=n }
        }
    }
}
