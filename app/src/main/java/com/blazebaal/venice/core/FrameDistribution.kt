package com.blazebaal.venice.core

import kotlin.math.*

/** Raw start-to-start frame intervals, including recoveries and uploads. 0.25 ms resolution through 2 seconds.
 * A >2 second sample goes into the overflow bin; report the exact maximum and an upper bound for quantiles there.
 * Fixed memory, no allocation in add(). All values are from the same raw frame population. */
class FrameDistribution {
    private val bins=IntArray(8001)
    var count=0L; private set
    var totalMs=0.0; private set
    var maxMs=0.0; private set
    var over20=0L; private set
    var over33=0L; private set
    var over50=0L; private set
    var below60Ms=0.0; private set
    var below90Ms=0.0; private set
    var below60Count=0L; private set
    var below90Count=0L; private set
    fun reset() {
        bins.fill(0); count=0; totalMs=0.0; maxMs=0.0
        over20=0; over33=0; over50=0; below60Ms=0.0; below90Ms=0.0; below60Count=0; below90Count=0
    }
    fun add(ms:Double) {
        if(!ms.isFinite() || ms<=0.0) return
        val b=(ms*4).toInt().coerceIn(0,bins.lastIndex)
        bins[b]++; count++; totalMs+=ms; maxMs=max(maxMs,ms)
        if(ms>20.0) over20++
        if(ms>33.0) over33++
        if(ms>50.0) over50++
        if(ms>1000.0/60) { below60Ms+=ms; below60Count++ }
        if(ms>1000.0/90) { below90Ms+=ms; below90Count++ }
    }
    fun percentile(p:Double):Double {
        if(count==0L) return 0.0
        val n=ceil(count*p).toLong().coerceAtLeast(1); var q=0L
        for(i in bins.indices) { q+=bins[i]; if(q>=n) return if(i==bins.lastIndex) maxMs else min(maxMs,(i+1)*0.25) }
        return maxMs
    }
    /** Conservative upper-bound median threshold; the histogram resolution is 0.25 ms. */
    fun aboveTwiceMedian():Long {
        val threshold=percentile(0.5)*2
        val first=(floor(threshold*4).toInt()+1).coerceIn(0,bins.size)
        var n=0L
        for(i in first until bins.size) n+=bins[i]
        return n
    }
    fun fps()=if(totalMs>0) count*1000.0/totalMs else 0.0
}
