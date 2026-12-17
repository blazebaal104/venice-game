package editor

import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import java.io.File

fun assetRoot(): File {
    val cands = listOf(File(System.getProperty("venice.assets") ?: "-"), File("assets"), File(System.getProperty("user.dir"), "app/assets"),
        File("../app/src/main/assets"), File("app/src/main/assets"))
    return cands.firstOrNull { File(it, "venice.map").isFile } ?: error("assets folder with venice.map not found")
}

fun dataDir(): File {
    val base = System.getenv("APPDATA")?.let { File(it) } ?: File(System.getProperty("user.home"), ".config")
    return File(base, "VeniceEditor").also { it.mkdirs() }
}

fun main(args: Array<String>) {
    if (args.firstOrNull() == "--shot") { headlessShot(args.drop(1)); return }
    if (args.firstOrNull() == "--shots") { headlessShots(args[1]); return }
    App().run()
}

/** QA batch: one boot, many poses. File lines: name x y z yaw pitch hour
 *  (yaw radians from +X towards +Y: N=1.57, W=3.14, S=-1.57, E=0). PNGs land
 *  next to the list file. Used for the west-Venice boat-level audit, day+night. */
fun headlessShots(listPath: String) {
    check(glfwInit())
    glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
    glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 4); glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3)
    glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE)
    val w = 1280; val h = 720
    val win = glfwCreateWindow(w, h, "shots", 0, 0); check(win != 0L)
    glfwMakeContextCurrent(win); GL.createCapabilities()
    val ctx = android.content.Context(assetRoot(), dataDir())
    val scene = Scene(ctx)
    while (!scene.bootStep()) { println("boot: ${scene.bootStage}") }
    val dir = File(listPath).absoluteFile.parentFile
    for (line in File(listPath).readLines()) {
        val p = line.trim().split(Regex("\\s+"))
        if (p.size < 7 || p[0].startsWith("#")) continue
        Layers.hour = p[6].toFloat()
        val cam = Camera(p[1].toFloat(), p[2].toFloat(), p[3].toFloat(), p[4].toFloat(), p[5].toFloat())
        repeat(45) { scene.frame(1f / 30f, cam, w, h) { }; Thread.sleep(10) }
        File(dir, p[0] + ".png").writeBytes(Shot.png(w, h))
        println("saved ${p[0]}")
    }
    glfwTerminate()
    System.exit(0)
}

/** testing: boot, fly to a pose, save a picture (used on the build machine).
 *  args: x y z yaw pitch outPath frames [hour 0..24, default 15] — hour lets QA
 *  render the same pose at night, which is where west-Venice readability broke. */
fun headlessShot(a: List<String>) {
    Layers.hour = a.getOrNull(7)?.toFloat() ?: 15f
    check(glfwInit())
    glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
    glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 4); glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3)
    glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE)
    val w = 1280; val h = 720
    val win = glfwCreateWindow(w, h, "shot", 0, 0); check(win != 0L)
    glfwMakeContextCurrent(win); GL.createCapabilities()
    val ctx = android.content.Context(assetRoot(), dataDir())
    val scene = Scene(ctx)
    while (!scene.bootStep()) { println("boot: ${scene.bootStage}") }
    val cam = Camera(a.getOrNull(0)?.toFloat() ?: -330f, a.getOrNull(1)?.toFloat() ?: 380f, a.getOrNull(2)?.toFloat() ?: 60f,
        a.getOrNull(3)?.toFloat() ?: 0.7f, a.getOrNull(4)?.toFloat() ?: -0.45f)
    repeat(a.getOrNull(6)?.toInt() ?: 120) { scene.frame(1f / 30f, cam, w, h) { }; Thread.sleep(20) }
    File(a.getOrNull(5) ?: "/tmp/shot.png").writeBytes(Shot.png(w, h))
    println("saved")
    glfwTerminate()
    System.exit(0)
}
