// What you are doing, for the others: which job, which desk of a station. Said when it changes, kept by the room for whoever joins later (core/Wire).
package com.blazebaal.venice.jobs

import com.blazebaal.venice.core.Doing
import com.blazebaal.venice.core.Wire

object Duty {
    /** the desk you have taken in the station, "" none */ @Volatile var role = ""
    private var said = ""; private var room = -1
    /** GL thread, every frame: cheap while nothing changes */
    fun presence() {
        val site = if (StationVisit.on) StationVisit.id else ""; val hot = PoliceRun.on && (PoliceRun.run != null || PoliceRun.freeSiren); val job = JobBook.active
        val k = "$job|$role|$site|$hot"; if (k == said && room == Wire.again) return; said = k; room = Wire.again; Wire.keep("who", Doing(Doing.job(job), role, site, hot).pack())
    }
}
