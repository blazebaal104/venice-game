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
    App().run()
}

/** testing: boot, fly to a pose, save a picture (used on the build machine) */
fun headlessShot(a: List<String>) {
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
