package com.s23hype.iosvolume

import android.graphics.*
import kotlin.math.min

/**
 * Reusable GPU-friendly gradient rim and soft halo. All motion comes from the
 * caller's existing springs: no second animator, bitmap, capture or blur pass.
 * The glow is drawn around the actual current rectangle rather than a fixed overlay.
 */
internal class EdgeGlow(private val density:Float){
    private val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE}
    private val matrix=Matrix()
    private val rect=RectF()
    private val ice=LinearGradient(0f,0f,1f,0f,intArrayOf(0xff60a5ff.toInt(),0xffb0fbff.toInt(),0xff40cfff.toInt(),0xff566bff.toInt()),floatArrayOf(0f,.32f,.68f,1f),Shader.TileMode.CLAMP)
    private val aurora=LinearGradient(0f,0f,1f,0f,intArrayOf(0xff38dafa.toInt(),0xff7377ff.toInt(),0xffd977ff.toInt(),0xfff9a7d8.toInt()),floatArrayOf(0f,.35f,.7f,1f),Shader.TileMode.CLAMP)
    private var custom:LinearGradient?=null
    private var customColor=0
    private var style=0
    private var intensity=.65f
    fun configure(settings:VolumeSettings){
        style=settings.glowStyle.coerceIn(0,2)
        intensity=settings.glowIntensity.coerceIn(0,100)/100f
        if(customColor!=settings.customGlow){
            customColor=settings.customGlow
            custom=if(customColor==0)null else LinearGradient(0f,0f,1f,0f,intArrayOf(customColor,0xffeeeeff.toInt(),customColor),floatArrayOf(0f,.45f,1f),Shader.TileMode.CLAMP)
        }
    }
    private fun begin(r:RectF,horizontal:Boolean,visible:Float,expansion:Float,level:Float,pulse:Float):Float{
        if(style==0 || intensity<=0f || visible<=.003f || r.width()<1f || r.height()<1f)return 0f
        val shader=custom ?: if(style==1)ice else aurora
        // Map the gradient along the long axis. Volume shifts its highlights.
        val len=(if(horizontal)r.width() else r.height()).coerceAtLeast(1f)
        val start=-len*.18f*(level.coerceIn(0f,1f)-.5f)
        matrix.reset();matrix.setScale(len,1f)
        if(horizontal)matrix.postTranslate(r.left+start,r.centerY())
        else{matrix.postRotate(-90f);matrix.postTranslate(r.centerX(),r.bottom-start)}
        shader.setLocalMatrix(matrix)
        p.shader=shader
        // Compact rails receive a stronger glow while a full capsule keeps subtle glass edges.
        return (intensity*visible.coerceIn(0f,1f)*(.66f+.34f*(1f-expansion.coerceIn(0f,1f))+.38f*pulse.coerceIn(0f,1f))).coerceIn(0f,1f)
    }
    fun halo(c:Canvas,r:RectF,rad:Float,horizontal:Boolean,visible:Float,expansion:Float,level:Float,pulse:Float){
        val a=begin(r,horizontal,visible,expansion,level,pulse)
        if(a<=.003f)return
        val spread=density*(4.5f+2.5f*(1f-expansion.coerceIn(0f,1f))+2f*pulse.coerceIn(0f,1f))
        // Five feathered strokes approximate a glow without software shadow layers.
        for(i in 5 downTo 1){
            val offset=spread*i/5f
            rect.set(r);rect.inset(-offset,-offset)
            p.strokeWidth=spread*.48f
            val weight=1f-i/6f
            p.alpha=(a*62f*weight*weight).toInt().coerceIn(0,255)
            c.drawRoundRect(rect,rad+offset,rad+offset,p)
        }
        p.shader=null
    }
    fun rim(c:Canvas,r:RectF,rad:Float,horizontal:Boolean,visible:Float,expansion:Float,level:Float,pulse:Float){
        val a=begin(r,horizontal,visible,expansion,level,pulse)
        if(a<=.003f)return
        val short=min(r.width(),r.height())
        val stroke=(density*(1.15f+.8f*(1f-expansion.coerceIn(0f,1f)))).coerceAtMost(short*.42f)
        rect.set(r);rect.inset(stroke*.5f,stroke*.5f)
        val radius=(rad-stroke*.5f).coerceAtLeast(0f)
        p.strokeWidth=stroke
        p.alpha=(a*250f).toInt().coerceIn(0,255)
        c.drawRoundRect(rect,radius,radius,p)
        p.shader=null
    }
}
