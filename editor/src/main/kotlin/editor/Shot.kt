package editor

import android.opengl.GLES30.*
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO

/** The window's current picture as PNG (Claude's look through someone's eyes; testing). */
object Shot {
    fun png(w: Int, h: Int, maxW: Int = 1280): ByteArray = encode(w, h, maxW, "png")
    /** smaller for sending through the room (a WebSocket message stays well under 1 MB) */
    fun jpeg(w: Int, h: Int, maxW: Int = 1100): ByteArray = encode(w, h, maxW, "jpg")
    private fun encode(w: Int, h: Int, maxW: Int, fmt: String): ByteArray {
        val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glPixelStorei(GL_PACK_ALIGNMENT, 1)
        glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, buf)
        val k = if (w > maxW) w.toFloat() / maxW else 1f
        val ow = (w / k).toInt(); val oh = (h / k).toInt()
        val img = BufferedImage(ow, oh, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until oh) for (x in 0 until ow) {
            val sx = (x * k).toInt().coerceAtMost(w - 1); val sy = (h - 1 - (y * k).toInt()).coerceIn(0, h - 1)
            val i = (sy * w + sx) * 4
            img.setRGB(x, y, ((buf.get(i).toInt() and 255) shl 16) or ((buf.get(i + 1).toInt() and 255) shl 8) or (buf.get(i + 2).toInt() and 255))
        }
        val out = ByteArrayOutputStream()
        if (fmt == "jpg") {
            val wr = ImageIO.getImageWritersByFormatName("jpg").next()
            val prm = wr.defaultWriteParam.apply { compressionMode = javax.imageio.ImageWriteParam.MODE_EXPLICIT; compressionQuality = 0.82f }
            javax.imageio.stream.MemoryCacheImageOutputStream(out).use { ios -> wr.output = ios; wr.write(null, javax.imageio.IIOImage(img, null, null), prm) }
            wr.dispose()
        } else ImageIO.write(img, "png", out)
        return out.toByteArray()
    }
}
