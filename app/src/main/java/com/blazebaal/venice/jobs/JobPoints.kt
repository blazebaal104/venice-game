// The mooring points of the city as the jobs use them (assets/taxi_points.txt, fitted to the real quays and pontoons, only
// the ones a boat can lie at): built once, on a worker, for every job.
package com.blazebaal.venice.jobs

import com.blazebaal.venice.core.CallPoint

object JobPoints {
    @Volatile var points: List<CallPoint>? = null
}
