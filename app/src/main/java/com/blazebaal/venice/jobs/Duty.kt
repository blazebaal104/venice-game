// What you are doing, for the others: which job, which desk of a station. Said when it changes, kept by the room for whoever joins later (core/Others).
package com.blazebaal.venice.jobs

import com.blazebaal.venice.core.Doing
import com.blazebaal.venice.core.Others

object Duty {
    /** the desk you have taken in the station, "" none */ @Volatile var role = ""
    fun leave() { role = "" }
    private var said = ""; private var room = -1
    /** GL thread, every frame: cheap while nothing changes */
    fun presence() {
        val site = if (StationVisit.on) StationVisit.id else ""; val hot = PoliceRun.on && (PoliceRun.run != null || PoliceRun.freeSiren); val job = JobBook.active
        val k = "$job|$role|$site|$hot"; if (k == said && room == Others.again) return; said = k; room = Others.again; Others.keep("who", Doing(Doing.job(job), role, site, hot).pack())
    }
}
