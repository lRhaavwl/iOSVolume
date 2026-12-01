package com.s23hype.iosvolume

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.SeekBar
import kotlin.math.min

/**
 * Native SeekBar semantics (touch, keyboard, accessibility and RTL) with an
 * independently rendered glass thumb. No background capture or infinite animator.
 */
internal class GlassSeekBar(context:Context):SeekBar(context){
    private val d=resources.displayMetrics.density
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val track=RectF()
    private val knob=RectF()
    private val rim=RectF()
    private val active=RectF()
    private val lens=LiquidMaterial(d)
    private val matrix=Matrix()
    private val accent=LinearGradient(0f,0f,1f,0f,intArrayOf(0xff6389e8.toInt(),0xffb8e4ff.toInt()),null,Shader.TileMode.CLAMP)
    private val spectrum=LinearGradient(0f,0f,1f,0f,intArrayOf(0xffff5050.toInt(),0xffffeb48.toInt(),0xff45e66b.toInt(),0xff42e9e9.toInt(),0xff4b73ff.toInt(),0xffdc50fa.toInt(),0xffff5050.toInt()),null,Shader.TileMode.CLAMP)
    private val body=LinearGradient(0f,0f,0f,1f,intArrayOf(0xd8f3fbff.toInt(),0x697f9dbf,0xb8b8d2ef.toInt()),floatArrayOf(0f,.52f,1f),Shader.TileMode.CLAMP)
    private val bevel=LinearGradient(0f,0f,0f,1f,intArrayOf(0xf0ffffff.toInt(),0x329bb7dc,0xc0cce6ff.toInt()),null,Shader.TileMode.CLAMP)
    private var held=0f
    private var holdAnim:ValueAnimator?=null
    private var targetHeld=0f
    var hueTrack=false
        set(value){field=value;invalidate()}
    init{
        background=null
        progressDrawable=ColorDrawable(Color.TRANSPARENT)
        thumb=GradientDrawable().apply{setColor(Color.TRANSPARENT);setSize(px(30f).toInt(),px(22f).toInt())}
        thumbOffset=thumb.intrinsicWidth/2
        setPadding(px(19f).toInt(),0,px(19f).toInt(),0)
        splitTrack=false
        minimumHeight=px(34f).toInt()
    }
    private fun px(v:Float)=v*d
    private fun animateHeld(to:Float){
        if(targetHeld==to)return
        targetHeld=to;holdAnim?.cancel()
        holdAnim=ValueAnimator.ofFloat(held,to).apply{
            duration=if(to>0f)210L else 350L
            interpolator=if(to>0f)PathInterpolator(.19f,.8f,.25f,1f) else android.view.animation.OvershootInterpolator(.9f)
            addUpdateListener{held=it.animatedValue as Float;invalidate()}
            start()
        }
    }
    override fun onTouchEvent(event:MotionEvent):Boolean{
        val handled=super.onTouchEvent(event)
        when(event.actionMasked){
            MotionEvent.ACTION_DOWN->if(handled && isEnabled)animateHeld(1f)
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->animateHeld(0f)
        }
        return handled
    }
    override fun onDraw(c:Canvas){
        // Native drawables are transparent; superclass retains state and focus.
        super.onDraw(c)
        val left=paddingLeft.toFloat()
        val right=(width-paddingRight).toFloat()
        if(right<=left || height<=0)return
        val y=height*.5f
        val fraction=if(max>min)(progress-min).toFloat()/(max-min) else 0f
        val rtl=layoutDirection==View.LAYOUT_DIRECTION_RTL
        val x=left+(right-left)*(if(rtl)1f-fraction else fraction).coerceIn(0f,1f)
        val motion=held.coerceIn(0f,1.1f)
        val half=px(3.2f+2.0f*motion)
        track.set(left,y-half,right,y+half)
        paint.shader=null;paint.style=Paint.Style.FILL;paint.color=0xff303c4d.toInt()
        c.drawRoundRect(track,half,half,paint)
        val shader=if(hueTrack)spectrum else accent
        matrix.setScale(right-left,1f);matrix.postTranslate(left,0f);shader.setLocalMatrix(matrix)
        paint.shader=shader;paint.alpha=255
        if(hueTrack)c.drawRoundRect(track,half,half,paint)
        else if(fraction>0f){
            active.set(if(rtl)x else left,track.top,if(rtl)right else x,track.bottom)
            val rad=min(half,active.width()*.5f)
            c.drawRoundRect(active,rad,rad,paint)
        }
        paint.shader=null
        // The lens widens as it is pressed, while keeping the real native thumb
        // center and range. The bright bevel follows the same animated geometry.
        val hw=px(12.5f+6f*motion)
        val hh=min(px(8.5f+4.4f*motion),(height*.5f-px(1f)).coerceAtLeast(1f))
        knob.set(x-hw,y-hh,x+hw,y+hh)
        val radius=hh
        paint.color=Color.argb((45+18*held).toInt(),8,15,28)
        rim.set(knob);rim.offset(0f,px(1.6f))
        c.drawRoundRect(rim,radius,radius,paint)
        // Refract the slider's own colored gradient, then layer a clear
        // specular body. The GPU shader has the existing safe fallback.
        val drawn=lens.draw(c,paint,knob,radius,shader,205,0x26334455,volumeOptics=true)
        if(!drawn){paint.shader=null;paint.color=0xff7893b5.toInt();c.drawRoundRect(knob,radius,radius,paint)}
        matrix.setScale(1f,knob.height());matrix.postTranslate(0f,knob.top)
        body.setLocalMatrix(matrix);paint.shader=body;paint.alpha=255
        c.drawRoundRect(knob,radius,radius,paint)
        bevel.setLocalMatrix(matrix);paint.shader=bevel;paint.style=Paint.Style.STROKE;paint.strokeWidth=px(.9f)
        rim.set(knob);rim.inset(px(.6f),px(.6f))
        c.drawRoundRect(rim,(radius-px(.6f)).coerceAtLeast(0f),(radius-px(.6f)).coerceAtLeast(0f),paint)
        paint.shader=null;paint.style=Paint.Style.FILL
    }
    override fun onDetachedFromWindow(){
        holdAnim?.cancel();holdAnim=null;held=0f;targetHeld=0f
        super.onDetachedFromWindow()
    }
}
