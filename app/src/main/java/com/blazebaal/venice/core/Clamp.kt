// The standard library's coerceIn / coerceAtLeast / coerceAtMost for the two types the inner loops use, inlined. The
// library's own are calls that also build an error message for min > max, and Android's compiler left them as calls:
// a quarter of the wake solver's time (sampled in the release build). Same package, so these are the ones used here.
@file:Suppress("NOTHING_TO_INLINE")
package com.blazebaal.venice.core

internal inline fun Float.coerceIn(lo: Float, hi: Float): Float = if (this < lo) lo else if (this > hi) hi else this
internal inline fun Float.coerceAtLeast(lo: Float): Float = if (this < lo) lo else this
internal inline fun Float.coerceAtMost(hi: Float): Float = if (this > hi) hi else this
internal inline fun Int.coerceIn(lo: Int, hi: Int): Int = if (this < lo) lo else if (this > hi) hi else this
