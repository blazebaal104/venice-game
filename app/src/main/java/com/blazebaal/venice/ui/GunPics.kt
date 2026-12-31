// The pictures that go with the weapons (assets/jobs/gun): what one sees through each sight, the keys of the lamp, the laser, the sight, the zoom, the finishes' samples.
// Read off the UI thread the first time they are asked for.
package com.blazebaal.venice.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory

object GunPics {
    private val got = java.util.concurrent.ConcurrentHashMap<String, Bitmap>(); private val sought = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "gun-pics").apply { isDaemon = true; priority = Thread.MIN_PRIORITY + 1 } }
    /** null: not yet, or there is none; [half]: a quarter of the points will do */
    fun of(file: String, half: Boolean = false): Bitmap? { if (file.isEmpty()) return null; val k = if (half) "$file:" else file; got[k]?.let { return it }; val c = com.blazebaal.venice.jobs.Armory.context ?: return null; if (!sought.add(k)) return null
        worker.execute { try { c.assets.open("jobs/gun/$file").use { s -> BitmapFactory.decodeStream(s, null, BitmapFactory.Options().apply { if (half) inSampleSize = 4 }) }?.let { got[k] = it } } catch (e: Exception) { android.util.Log.e("Venice", "gun picture $file", e) } }; return null }
}
