// The stretch of lagoon on the control room's big map (assets/jobs/station/laguna.jpg, made by baker/StationMap.kt) and where a place in the world lies on it.
package com.blazebaal.venice.core

object StationMap {
    const val W = 1024; const val H = 576; const val X0 = -3100f; const val X1 = 3100f; const val Y1 = 1900f
    private const val K = W / (X1 - X0)
    fun px(x: Float) = (x - X0) * K
    fun py(y: Float) = (Y1 - y) * K
    /** on the map, [m] pixels from its edge at least */
    fun on(x: Float, y: Float, m: Float = 6f) = px(x) in m..W - m && py(y) in m..H - m
}
