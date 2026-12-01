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


/** Measures actual HWUI frame duration and deadline misses, not merely the
 * rate of onDraw callbacks. Only attached to the custom volume window. */
internal class WindowTiming(private val label:String){
    private var attached:android.view.Window?=null
    private var listener:android.view.Window.OnFrameMetricsAvailableListener?=null
    fun attach(window:android.view.Window,handler:android.os.Handler){
        detach()
        var start=0L
        var count=0
        var total=0L
        var gpu=0L
        var misses=0
        var droppedReports=0
        val observer=android.view.Window.OnFrameMetricsAvailableListener{_,metrics,dropped->
            val duration=metrics.getMetric(android.view.FrameMetrics.TOTAL_DURATION)
            val deadline=metrics.getMetric(android.view.FrameMetrics.DEADLINE)
            if(duration>0){
                val now=System.nanoTime()
                if(start==0L)start=now
                count++;total+=duration
                gpu+=metrics.getMetric(android.view.FrameMetrics.GPU_DURATION).coerceAtLeast(0L)
                if(deadline>0 && duration>deadline)misses++
                droppedReports+=dropped
                val elapsed=now-start
                if(elapsed>=1_500_000_000L){
                    android.util.Log.i("iOSVolume","$label HWUI frames/s=${count*1e9/elapsed}; total ms=${total.toDouble()/count/1e6}; GPU ms=${gpu.toDouble()/count/1e6}; deadline misses=$misses/$count; dropped reports=$droppedReports")
                    start=now;count=0;total=0L;gpu=0L;misses=0;droppedReports=0
                }
            }
        }
        runCatching{window.addOnFrameMetricsAvailableListener(observer,handler);attached=window;listener=observer}
            .onFailure{android.util.Log.w("iOSVolume","HWUI timing unavailable",it)}
    }
    fun detach(){
        val w=attached;val l=listener
        attached=null;listener=null
        if(w!=null && l!=null)runCatching{w.removeOnFrameMetricsAvailableListener(l)}
    }
}
