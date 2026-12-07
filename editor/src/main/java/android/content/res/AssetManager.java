package android.content.res;
import java.io.*;
/** Desktop stand-in: the game's assets are a folder next to the editor. */
public class AssetManager {
    private final File root;
    public AssetManager(File root) { this.root = root; }
    public File getRoot() { return root; }
    public InputStream open(String name) throws IOException {
        File f = new File(root, name);
        if (!f.isFile()) throw new FileNotFoundException(name);
        return new BufferedInputStream(new FileInputStream(f), 1 << 16);
    }
    public String[] list(String path) { String[] r = new File(root, path).list(); return r == null ? new String[0] : r; }
}
