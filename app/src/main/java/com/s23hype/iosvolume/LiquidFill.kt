package com.s23hype.iosvolume
import android.graphics.*
import kotlin.math.*

/** A damped meniscus, shared by the real HUD and mixer. No per-frame allocations. */
internal class LiquidFill {
    val path=Path()
    private val dots=Paint(Paint.ANTI_ALIAS_FLAG)
    private var previous=Float.NaN
    private var bend=0f
    private var speed=0f
    private var phase=0f
    private var energy=0f
    fun reset(level:Float) { previous=level; bend=0f; speed=0f; energy=0f }
    fun advance(level:Float,dt:Float):Boolean {
        if(previous.isNaN())reset(level)
        val delta=level-previous;previous=level
        val drive=(delta/dt.coerceAtLeast(.004f)*.22f).coerceIn(-1f,1f)
        val n=ceil(dt*120f).toInt().coerceIn(1,12);val step=dt/n
        repeat(n) {
            speed+=((drive-bend)*390f-speed*17f)*step
            bend+=speed*step
        }
        energy=max(abs(drive),energy*exp(-dt*3.7f))
        phase=(phase+dt*.8f)%1f
        return abs(bend)>.003f || abs(speed)>.025f || energy>.015f
    }
    fun make(r:RectF,level:Float,style:Int):Path {
        val f=level.coerceIn(0f,1f)
        val y=r.bottom-r.height()*f
        val limit=min(y-r.top,r.bottom-y).coerceAtLeast(0f)
        val amp=if(style==0)0f else (bend*r.width()*.40f).coerceIn(-limit*.8f,limit*.8f)
        path.reset();path.moveTo(r.left,y)
        path.cubicTo(r.left+r.width()*.26f,y-amp,r.right-r.width()*.26f,y-amp,r.right,y)
        path.lineTo(r.right,r.bottom);path.lineTo(r.left,r.bottom);path.close()
        return path
    }
    // Same spring and particle energy as the vertical style, with a right-anchored fill.
    fun makeHorizontal(r:RectF,level:Float,style:Int):Path {
        val f=level.coerceIn(0f,1f)
        val x=r.right-r.width()*f
        val limit=min(x-r.left,r.right-x).coerceAtLeast(0f)
        val amp=if(style==0)0f else (bend*r.height()*.40f).coerceIn(-limit*.8f,limit*.8f)
        path.reset()
        if(f<=0f)return path
        path.moveTo(x,r.top)
        path.cubicTo(x-amp,r.top+r.height()*.26f,x-amp,r.bottom-r.height()*.26f,x,r.bottom)
        path.lineTo(r.right,r.bottom);path.lineTo(r.right,r.top);path.close()
        return path
    }
    fun horizontalParticles(c:Canvas,r:RectF,level:Float,style:Int,alpha:Float){
        if(style!=2 || energy<.015f || level>.98f)return
        val save=c.save();c.clipOutPath(path)
        val edge=r.right-r.width()*level.coerceIn(0f,1f)
        for(i in 0..6){
            val t=(phase+i*.173f)%1f
            val y=r.centerY()+sin(i*2.31f+t*4f)*r.height()*.26f
            val x=edge-t*(edge-r.left).coerceAtLeast(0f)
            val a=(alpha*energy*sin(t*PI).toFloat()*135f).toInt().coerceIn(0,135)
            dots.color=Color.argb(a,255,255,255)
            c.drawCircle(x,y,r.height()*(.012f+.005f*(i%3)),dots)
        }
        c.restoreToCount(save)
    }
    fun particles(c:Canvas,r:RectF,level:Float,style:Int,alpha:Float) {
        if(style!=2 || energy<.015f || level>.98f)return
        val save=c.save();c.clipOutPath(path)
        val top=r.bottom-r.height()*level.coerceIn(0f,1f)
        for(i in 0..6) {
            val t=(phase+i*.173f)%1f
            val x=r.centerX()+sin(i*2.31f+t*4f)*r.width()*.26f
            val y=top-t*(top-r.top).coerceAtLeast(0f)
            val a=(alpha*energy*sin(t*PI).toFloat()*135f).toInt().coerceIn(0,135)
            dots.color=Color.argb(a,255,255,255)
            c.drawCircle(x,y,r.width()*(.012f+.005f*(i%3)),dots)
        }
        c.restoreToCount(save)
    }
}
