package com.s23hype.iosvolume

import android.graphics.*
import kotlin.math.*

/** Filled, rounded speaker with concentric wave geometry shared by panel and preview. */
internal class SpeakerGlyph {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val body=Path().apply {
        moveTo(-13f,-4.6f); quadTo(-13f,-6f,-11.4f,-6f)
        lineTo(-7.2f,-6f); lineTo(-1.2f,-10f)
        quadTo(1.5f,-11.6f,1.5f,-8.6f)
        lineTo(1.5f,8.6f); quadTo(1.5f,11.6f,-1.2f,10f)
        lineTo(-7.2f,6f); lineTo(-11.4f,6f)
        quadTo(-13f,6f,-13f,4.6f); close()
    }
    private val muteCut=Path().apply {
        moveTo(-15f,-10f); lineTo(-11f,-14f); lineTo(14f,10f); lineTo(10f,14f); close()
    }
    fun draw(c:Canvas,x:Float,y:Float,scale:Float,volume:Float,color:Int) {
        val muted=volume<.015f
        val wave1=((volume-.015f)/.08f).coerceIn(0f,1f)
        val wave2=((volume-.22f)/.22f).coerceIn(0f,1f)
        val wave3=((volume-.62f)/.20f).coerceIn(0f,1f)
        val right=if(muted) 11f else 1.5f+5.5f*wave1+5f*wave2+4.5f*wave3
        val save=c.save()
        c.translate(x,y); c.scale(scale,scale); c.translate(-(-13f+right)*.5f,0f)
        paint.color=color; paint.style=Paint.Style.FILL
        if(muted) {
            val cut=c.save(); c.clipOutPath(muteCut); c.drawPath(body,paint); c.restoreToCount(cut)
            paint.style=Paint.Style.STROKE; paint.strokeCap=Paint.Cap.ROUND; paint.strokeWidth=2.6f
            c.drawLine(-12f,-11f,10f,11f,paint)
        } else {
            c.drawPath(body,paint)
            paint.style=Paint.Style.STROKE; paint.strokeWidth=2.5f; paint.strokeCap=Paint.Cap.ROUND
            val alpha=Color.alpha(color)
            paint.alpha=(alpha*wave1).toInt(); c.drawArc(-3f,-6f,6f,6f,-48f,96f,false,paint)
            paint.alpha=(alpha*wave2).toInt(); c.drawArc(-6f,-11f,11f,11f,-48f,96f,false,paint)
            paint.alpha=(alpha*wave3).toInt(); c.drawArc(-9f,-16f,16f,16f,-45f,90f,false,paint)
        }
        c.restoreToCount(save)
    }
}
