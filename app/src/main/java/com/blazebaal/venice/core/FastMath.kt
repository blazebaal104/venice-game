// Float distance without java.lang.Math.hypot: on Android that is a slow, exact library call (tens of nanoseconds),
// and the game asks for distances thousands of times a frame. For map-sized numbers sqrt(x*x + y*y) is the same
// to the last bit that matters. Being in the package, this wins over kotlin.math.hypot for Float arguments
// (Double arguments still fall through to the library version).
package com.blazebaal.venice.core

fun hypot(x: Float, y: Float): Float = kotlin.math.sqrt(x * x + y * y)
