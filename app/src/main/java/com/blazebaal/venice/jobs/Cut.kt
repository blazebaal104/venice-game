// Whatever takes the picture away from you can be skipped: which one is on now, and the end of it. What it shows happens all the same - a
// skipped arrest is an arrest, a skipped tow is still on its way - and nobody else's picture is touched. The button is ui/HudView's.
package com.blazebaal.venice.jobs

import com.blazebaal.venice.core.net.Wire

object Cut {
    /** something to skip is on the screen */
    val on: Boolean get() = when { RaceRun.film != RaceRun.Film.NONE -> RaceRun.skippable; ArmedRun.cut in 0.3f..ArmedRun.CUT_S - 0.5f -> true; RaidRun.scene in 0.9f..RaidRun.SCENE_S - 1.5f -> true; RaidRun.taking && !RaidRun.unseen && !CrewRun.riding -> true; StationRun.camera() != null -> true; SceneRun.moving -> true; PoliceRun.relief -> true; else -> PoliceRun.run.let { it ?: PoliceRun.last0 }?.custody == true }
    /** only the picture (true), or the button stands over the ordinary HUD */
    val bare: Boolean get() = RaceRun.filming || ArmedRun.cut >= 0f || RaidRun.scene in 0.9f..RaidRun.SCENE_S - 0.7f
    fun skip() { when { RaceRun.film != RaceRun.Film.NONE -> RaceRun.skip(); ArmedRun.cut >= 0f -> ArmedRun.tapSkip = true; RaidRun.scene >= 0f -> RaidRun.tapSkip = true; RaidRun.taking -> RaidRun.tapSkip = true; StationRun.camera() != null -> StationRun.tapSkip = true; SceneRun.moving -> SceneRun.tapSkip = true; else -> PoliceRun.skipCustody = true } }
    /** nobody else plays here: then what is skipped is really over at once */
    fun alone() = Wire.others().isEmpty()
}
