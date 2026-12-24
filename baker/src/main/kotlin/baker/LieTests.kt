package baker
import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.*
/** somebody taken ill lies on the ground, whatever the frame rate */
fun lieTests(assets: File, test: (String, () -> String) -> Unit) = test("people: whoever is taken ill lies on the ground, at 60 frames a second and at 4") {
    for (f in listOf("jobs/people.bin", "jobs/walk.bin", "jobs/scene.bin", "jobs/police_mocap.bin")) File(assets, f).inputStream().use { Mocap.load(it) }
    val rig = File(assets, "characters/rb_m01.chr").inputStream().use { BodyRig.read(it) }; val say = StringBuilder()
    for (fps in listOf(60, 20, 4)) { val b = BodyPose(rig); val a = Act(); a.x = 5f; a.y = 3f; a.z = 1.1f; a.yaw = 0.7f; var k = 0f; var t = 0f; val dt = 1f / fps; val s = Mocap.clip("s_down")!!
        while (t < 4f) { t += dt; k = min(1f, k + dt / 0.5f); a.clip = s; a.clipT = t; a.clipLegs = k; a.clipBack = k; a.clipHead = 0.6f; b.update(a, dt, 1f) }
        val head = b.pos[rig.head * 3 + 2]; val hip = b.pos[rig.thigh[0] * 3 + 2]; say.append("$fps: head %.2f hips %.2f; ".format(head, hip)); if (head > 0.45f || hip > 0.35f) throw Exception("at $fps frames a second the head is $head m up, the hips $hip") }
    say.toString() }
