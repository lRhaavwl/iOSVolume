package com.s23hype.iosvolume

/** UI recording cadence is not GPU presentation FPS. Log separately from
 * actual captured backdrop frames so a refresh request is never called 120 FPS. */
internal class RenderCadence(private val label:String){
    private var start=0L
    private var count=0
    private var total=0L
    fun record(begin:Long){
        val now=System.nanoTime()
        if(start==0L)start=now
        total+=now-begin;count++
        val elapsed=now-start
        if(elapsed>=2_000_000_000L){
            android.util.Log.i("iOSVolume","$label draw callbacks/s=${count*1e9/elapsed}; CPU draw record ms=${total.toDouble()/count/1e6}")
            start=now;count=0;total=0L
        }
    }
}
