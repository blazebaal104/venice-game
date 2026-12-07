package android.graphics;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import javax.imageio.ImageIO;
/** Desktop stand-in: decodes PNG / JPEG with ImageIO into RGBA bytes (alpha not premultiplied). */
public class BitmapFactory {
    public static class Options { public boolean inPremultiplied = true; public Bitmap.Config inPreferredConfig = Bitmap.Config.ARGB_8888; public int inSampleSize = 1; public boolean inScaled = true; }
    public static Bitmap decodeStream(InputStream in) { return decodeStream(in, null, null); }
    public static Bitmap decodeStream(InputStream in, Object outPadding, Options o) {
        try {
            BufferedImage img = ImageIO.read(in);
            if (img == null) return null;
            int s = o == null ? 1 : Math.max(1, o.inSampleSize);
            int w = img.getWidth() / s, h = img.getHeight() / s;
            byte[] px = new byte[w * h * 4];
            int[] row = new int[img.getWidth()];
            for (int y = 0; y < h; y++) {
                img.getRGB(0, y * s, img.getWidth(), 1, row, 0, img.getWidth());
                for (int x = 0; x < w; x++) {
                    int c = row[x * s]; int i = (y * w + x) * 4;
                    px[i] = (byte) (c >> 16); px[i + 1] = (byte) (c >> 8); px[i + 2] = (byte) c; px[i + 3] = (byte) (c >>> 24);
                }
            }
            return new Bitmap(w, h, px);
        } catch (Exception e) { return null; }
    }
}
