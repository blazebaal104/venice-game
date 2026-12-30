// Reading the game's model files (assets/*.mesh: deflated vertex count + 12 big-endian floats per vertex).
package com.blazebaal.venice.render

import com.blazebaal.venice.core.FleetBake

/** a model asset's vertex floats, or null (logged) if it is missing or broken; any thread */
fun readMeshFloats(ctx: android.content.Context, asset: String): FloatArray? = try {
    com.blazebaal.venice.SelfTest.stall(asset); readAhead?.invoke(asset) ?: FleetBake.readMesh(ctx.assets.open(asset))
} catch (e: Exception) { android.util.Log.e("Venice", "mesh $asset", e); null }

/** a file already read while the game loads (render/Ahead) */
@Volatile var readAhead: ((String) -> FloatArray?)? = null
