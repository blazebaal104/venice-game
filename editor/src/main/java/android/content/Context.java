package android.content;
import android.content.res.AssetManager;
import java.io.File;
/** Desktop stand-in for the bits of Context the game's shared code uses: assets and private folders. */
public class Context {
    private final AssetManager assets; private final File files; private final File cache;
    public Context(File assetRoot, File dataDir) {
        assets = new AssetManager(assetRoot);
        files = new File(dataDir, "files"); files.mkdirs();
        cache = new File(dataDir, "cache"); cache.mkdirs();
    }
    public AssetManager getAssets() { return assets; }
    public File getFilesDir() { return files; }
    public File getCacheDir() { return cache; }
}
