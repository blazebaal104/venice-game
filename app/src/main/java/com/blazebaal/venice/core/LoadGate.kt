// Coalescing for character loads (studio + drivers): one assembly runs at a time, only the
// latest wanted look waits behind it. Pure Kotlin so the baker's logic tests cover it.
//
// Two failure modes this exists to prevent (Bhoom, build 176: "many characters, when I make
// them wear something it doesn't update"):
//  - stale queue: tap garment B (loading), tap C (queued), tap B again — the queued C must be
//    dropped, or it loads after B and the character reverts to a look nobody asked for;
//  - failed-load retry loop: want() is called every frame, so a load that threw (OOM on a
//    heavy preset+garment) was resubmitted forever, saturating the worker and never updating.
//    A failed key stays failed until a different look is wanted.
package com.blazebaal.venice.core

class LoadGate<T> {
    /** key of the model currently shown, null when nothing is shown yet */
    var shownKey: String? = null; private set
    /** key of the load in flight, null when idle */
    var loadingKey: String? = null; private set
    private var queued: Pair<String, T>? = null
    private var failedKey: String? = null

    val busy get() = loadingKey != null
    /** the last load failed and will not be retried until a different look is wanted */
    val failed get() = failedKey != null

    /**
     * The look [key]/[value] is wanted now (called every frame). Returns true exactly when the
     * caller must start loading it; otherwise it is already shown, already loading, queued
     * behind the in-flight load, or known to fail.
     */
    fun want(key: String, value: T): Boolean {
        if (key != failedKey) failedKey = null
        if (key == failedKey) return false
        val loading = loadingKey
        if (loading != null) {
            // wanting the in-flight look again cancels whatever was queued behind it
            queued = if (key == loading) null else key to value
            return false
        }
        if (key == shownKey) { queued = null; return false }
        loadingKey = key
        return true
    }

    /**
     * The in-flight load finished. On success its key becomes the shown one; on failure it is
     * remembered so want() does not resubmit it every frame. Returns the queued look, if any,
     * for the caller to pass back through [want] (which decides whether it still needs loading).
     */
    fun finished(ok: Boolean): Pair<String, T>? {
        val loading = loadingKey ?: return null
        loadingKey = null
        if (ok) shownKey = loading else failedKey = loading
        val q = queued; queued = null
        return q
    }

    /** nothing shown, nothing wanted (release / nobody at the helm) */
    fun reset() {
        shownKey = null; loadingKey = null; queued = null; failedKey = null
    }
}
