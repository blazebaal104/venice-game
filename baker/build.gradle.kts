// Pre-bakes the city: runs the game's own CityMesher (app/.../core, shared source) on the build machine for every
// tile of the map and writes the meshes, deflated, as APK assets (tiles/*.gtc). The phone then only loads them -
// no meshing on the device, no first-run stutter, and an update no longer throws the cache away.
plugins { id("org.jetbrains.kotlin.jvm") }

kotlin { jvmToolchain(17) }

sourceSets { main { kotlin.srcDir("../app/src/main/java/com/blazebaal/venice/core") } }

// The wake geometry builder has no Android or OpenGL dependency.
tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileKotlin") {
    source("../app/src/main/java/com/blazebaal/venice/render/WakeDecals.kt")
}

val bakeTiles by tasks.registering(JavaExec::class) {
    group = "build"
    description = "Meshes every map tile and writes app/build/generated/baked/tiles/*.gtc"
    mainClass.set("baker.BakeKt")
    classpath = sourceSets["main"].runtimeClasspath
    val map = rootProject.file("app/src/main/assets/venice.map")
    val out = rootProject.layout.projectDirectory.dir("app/build/generated/baked/tiles").asFile
    args(map.path, out.path)
    inputs.file(map)
    inputs.file(rootProject.file("app/src/main/assets/landmarks/landmarks.txt"))
    rootProject.file("app/src/main/assets/map_edits.txt").let { if (it.exists()) inputs.file(it) }
    inputs.dir("../app/src/main/java/com/blazebaal/venice/core")
    inputs.dir("src/main/kotlin")
    outputs.dir(out)
    maxHeapSize = "3g"
}

// the app's assets as they go into the APK: same content, models packed (baker/PackAssets.kt)
val packAssets by tasks.registering(JavaExec::class) {
    group = "build"
    description = "Copies app/src/main/assets to app/build/generated/packed with the models packed"
    mainClass.set("baker.PackAssetsKt")
    classpath = sourceSets["main"].runtimeClasspath
    val from = rootProject.file("app/src/main/assets")
    val out = rootProject.layout.projectDirectory.dir("app/build/generated/packed").asFile
    args(from.path, out.path)
    inputs.dir(from)
    outputs.dir(out)
    maxHeapSize = "3g"
}

// every vaporetto route of ACTV's timetable, planned with the game's own FleetPlan: app/build/generated/baked/fleet
val bakeFleet by tasks.registering(JavaExec::class) {
    group = "build"
    description = "Plans every leg of ACTV's GTFS timetable and writes app/build/generated/baked/fleet/legs.bin"
    mainClass.set("baker.FleetKt")
    classpath = sourceSets["main"].runtimeClasspath
    val assets = rootProject.file("app/src/main/assets")
    val out = rootProject.layout.projectDirectory.file("app/build/generated/baked/fleet/legs.bin").asFile
    args(assets.path, out.path, "https://actv.avmspa.it/sites/default/files/attachments/opendata/navigazione/actv_nav.zip")
    isIgnoreExitValue = true
    outputs.upToDateWhen { false }        // the timetable changes: plan again on every build
    maxHeapSize = "3g"
}

// the daily data job: service-day packs and (when the timetable changed) the routes, for the game server
val bakeData by tasks.registering(JavaExec::class) {
    group = "build"
    mainClass.set("baker.DataKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(rootProject.file("app/src/main/assets").path, rootProject.file("build/data").path,
        "https://actv.avmspa.it/sites/default/files/attachments/opendata/navigazione/actv_nav.zip",
        "https://github.com/blazebaal104/venice-game/releases/download/data/meta.json")
    outputs.upToDateWhen { false }
    maxHeapSize = "3g"
}

// diagnostic: fetch and decode ACTV's live vaporetto positions in the build log (never fails the build)
val feedSample by tasks.registering(JavaExec::class) {
    group = "verification"
    mainClass.set("baker.FeedKt")
    classpath = sourceSets["main"].runtimeClasspath
    isIgnoreExitValue = true
    outputs.upToDateWhen { false }
}

// the game's logic tests (physics, damage, collisions, routes) on the real map; a failure fails the build
val logicTests by tasks.registering(JavaExec::class) {
    group = "verification"
    mainClass.set("baker.LogicTestsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(rootProject.file("app/src/main/assets").path)
    outputs.upToDateWhen { false }
    maxHeapSize = "2g"
}

// the canal bot (baker/CanalBot): the canals reached, the bridges, quays and banks looked at; with -Pfull every canal driven too.
// Fails on anything that isn't in tools/canals/known.txt. The list, the JSON and the map go to build/canals
tasks.register<JavaExec>("canalBot") {
    group = "verification"
    mainClass.set("baker.CanalBotKt")
    classpath = sourceSets["main"].runtimeClasspath
    maxHeapSize = "5g"; jvmArgs("-Xss64m"); workingDir = rootDir
    args(listOf(rootProject.file("app/src/main/assets").path, rootProject.file("build/canals").path, "gate") + if (project.hasProperty("full")) emptyList() else listOf("quick"))
}
