// Venice map editor (Windows): the game's own core + renderer on desktop OpenGL (LWJGL), ImGui panels, and a live
// co-working link (Cloudflare room) that Claude reaches through MCP.
plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

kotlin { jvmToolchain(17) }

val shared = "../app/src/main/java/com/blazebaal/venice"
sourceSets {
    main {
        // the game's own code, unchanged: map data, meshing, the fleet, the GL helpers and shaders
        kotlin.srcDir("$shared/core")
        kotlin.srcDir("$shared/render")
        kotlin.srcDir("$shared/live")
        kotlin.exclude("**/RailScene.kt", "**/GameRenderer.kt", "**/LmAtlas.kt", "**/Ahead.kt", "**/BootLog.kt", "**/HdrScreen.kt", "**/EyeMeter.kt", "**/Ears.kt", "**/Town.kt", "**/TownKit.kt", "**/TownShaders.kt", "**/TelelaserArt.kt", "**/StationScene.kt", "**/SceneArt.kt", "**/RaidScene.kt", "**/CuffArt.kt", "**/GoreArt.kt", "**/RaceScene.kt", "**/RaceGlow.kt", "**/RaceFans.kt", "**/CrewScene.kt", "**/NearFolk.kt", "**/CargoArt.kt", "**/FerryScene.kt", "**/Characters.kt", "**/Driver.kt", "**/MenuScene.kt", "**/Gulls.kt", "**/Rain.kt", "**/MarshGrass.kt", "**/WakeGpu.kt", "**/Passengers.kt", "**/ArsenaleGate.kt", "**/Props.kt", "**/Beacon.kt", "**/DealerScene.kt", "**/BoatLook.kt", "**/WorkshopScene.kt", "**/HelmParts.kt", "**/DashRender.kt", "**/FishingScene.kt", "**/MarketScene.kt", "**/ShoalArt.kt", "**/PropSet.kt", "**/TexAudit.kt", "**/TexBook.kt", "**/CleanContext.kt", "**/ErrandProps.kt", "**/PoliceScene.kt", "**/PoliceFolk.kt", "**/Actor.kt", "**/AmbulanceArt.kt", "**/DashMap.kt", "**/HeliScene.kt", "**/ArmedScene.kt", "**/GunHand.kt", "**/GunPaint.kt", "**/StationRooms.kt", "**/StationScreens.kt", "**/StationPeople.kt", "**/FuelBoatScene.kt", "**/CityCams.kt", "**/Mose.kt")
    }
}

val lwjgl = "3.3.4"
val imgui = "1.86.11"
val natives = listOf("natives-windows", "natives-linux")
dependencies {
    implementation(platform("org.lwjgl:lwjgl-bom:$lwjgl"))
    for (m in listOf("lwjgl", "lwjgl-glfw", "lwjgl-opengl")) {
        implementation("org.lwjgl:$m")
        for (n in natives) runtimeOnly("org.lwjgl:$m::$n")
    }
    implementation("io.github.spair:imgui-java-binding:$imgui")
    implementation("io.github.spair:imgui-java-lwjgl3:$imgui")
    runtimeOnly("io.github.spair:imgui-java-natives-windows:$imgui")
    runtimeOnly("io.github.spair:imgui-java-natives-linux:$imgui")
    implementation("org.json:json:20240303")
}

application {
    mainClass.set("editor.MainKt")
    applicationDefaultJvmArgs = listOf("-Xmx3g")
}

// every dependency jar in one folder (CI publishes it so the editor can be built and tested anywhere)
val copyDeps by tasks.registering(Copy::class) {
    from(configurations.runtimeClasspath)
    into(layout.buildDirectory.dir("deps"))
}
