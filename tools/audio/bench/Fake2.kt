package android.content.res
class AssetManager { fun open(n: String): java.io.InputStream = java.io.File(System.getProperty("assets"), n).inputStream().buffered() }
