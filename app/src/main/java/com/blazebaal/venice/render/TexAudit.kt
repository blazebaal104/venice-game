// The textures' own book-keeping: what they take on the GPU, and how a model's sheet gets there.
package com.blazebaal.venice.render

import android.opengl.GLES30.*

/** A model's sheet, read on a worker and put on the GPU in one call: the ETC2 copy next to it when there is one (an eighth
 *  of the memory, nothing to decode), else the picture itself. */
class Sheet private constructor(private val etc: Etc.Data?, private val bmp: android.graphics.Bitmap?) {
    /** on the GL thread, once; bound to the active unit */
    fun upload(): Int = if (etc != null) Etc.upload(etc) else PropSet.texture(bmp!!).also { bmp.recycle() }
    companion object { fun read(ctx: android.content.Context, asset: String): Sheet? {
        Etc.read(ctx, asset.substringBeforeLast('.') + ".etc")?.let { return Sheet(it, null) }
        return ctx.assets.open(asset).use { android.graphics.BitmapFactory.decodeStream(it) }?.let { Sheet(null, it) } } }
}
