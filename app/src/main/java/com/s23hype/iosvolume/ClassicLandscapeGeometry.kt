package com.s23hype.iosvolume

import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.max

/** Portrait capsule's geometry rotated into a left-filled horizontal capsule.
 * The view and optical shader stay upright, avoiding rotated screen samples.
 * No per-frame allocations. */
internal object ClassicLandscapeGeometry {
    private fun mix(a:Float,b:Float,t:Float)=a+(b-a)*t
    fun shape(out:RectF,d:Float,slotHeight:Float,level:Float,expansion:Float,visible:Float,stretch:Float,hold:Float,vertical:Float){
        val e=expansion.coerceIn(0f,1f)
        val v=visible.coerceIn(0f,1f)
        val p=level.coerceIn(0f,1f)
        val elastic=stretch.coerceIn(-1.12f,1.12f)
        val squeeze=hold.coerceIn(0f,1f)
        val thin=7.5f-2.2f*abs(elastic).coerceIn(0f,1f)
        val thickness=(mix(thin,52f,e)-1.4f*abs(elastic)*e)*d*mix(.84f,1f,v)*(1f-.09f*squeeze)
        val base=mix(118f+18f*p,154f+6f*p,e)*d
        val strength=mix(1.65f,1f,e)
        val left=32f*d-max(-elastic,0f)*17f*d*strength
        val right=32f*d+base+max(elastic,0f)*17f*d*strength
        val length=(right-left)*mix(.64f,1f,v)*(1f-.045f*squeeze)
        val cx=(left+right)*.5f
        val rest=mix(7.5f,39f,e)*d
        val edge=mix(-thickness*.52f,rest,v)
        val cy=when{
            vertical<.25f->edge
            vertical>.75f->slotHeight-edge
            else->mix(-thickness*.52f,slotHeight*.5f,v)
        }
        out.set(cx-length*.5f,cy-thickness*.5f,cx+length*.5f,cy+thickness*.5f)
    }
}
