package com.blazebaal.venice.ui

/** The editor's stand-in for the game's shared state: only what the shared fleet code reads. */
object GameState {
    @Volatile var x = Float.NaN
    @Volatile var y = Float.NaN
    @Volatile var lat0 = 45.4340
    @Volatile var lon0 = 12.3389
}
