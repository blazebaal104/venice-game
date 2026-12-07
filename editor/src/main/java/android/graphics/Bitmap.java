package android.graphics;
import java.nio.*;
/** Desktop stand-in: an RGBA8 picture (not premultiplied). */
public class Bitmap {
    public enum Config { ARGB_8888, RGB_565, ALPHA_8 }
    final int w, h; final byte[] rgba;
    Bitmap(int w, int h, byte[] rgba) { this.w = w; this.h = h; this.rgba = rgba; }
    public int getWidth() { return w; }
    public int getHeight() { return h; }
    public void copyPixelsToBuffer(Buffer dst) { ((ByteBuffer) dst).put(rgba); }
    public int getPixel(int x, int y) { int i = (y * w + x) * 4; return ((rgba[i + 3] & 255) << 24) | ((rgba[i] & 255) << 16) | ((rgba[i + 1] & 255) << 8) | (rgba[i + 2] & 255); }
    public void recycle() { }
}
