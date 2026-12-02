package com.s23hype.iosvolume

import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.max

/** Portrait capsule's geometry rotated into a left-filled horizontal capsule.
 * The view and optical shader stay upright, avoiding rotated screen samples.
 * No per-frame allocations. */
internal object ClassicLandscapeGeometry {
    private fun mix(a:Float,b:Float,t:Float)=a+(b-a)*t
    fun shape(out:RectF,d:Float,slotHeight:Float,level:Float,expansion:Float,visible:Float,stretch:Float,hold:Float,vertical:Float,compact:Boolean=false){
        val e=expansion.coerceIn(0f,1f)
        val v=visible.coerceIn(0f,1f)
        val p=level.coerceIn(0f,1f)
        val elastic=stretch.coerceIn(-1.12f,1.12f)
        val squeeze=hold.coerceIn(0f,1f)
        val thin=(if(compact)7.5f else 8f)-(if(compact)2.2f else 2.6f)*abs(elastic).coerceIn(0f,1f)
        val thickness=(mix(thin,if(compact)52f else 58f,e)-1.4f*abs(elastic)*e)*d*mix(.84f,1f,v)*(1f-.09f*squeeze)
        val base=mix(if(compact)118f+18f*p else 124f+20f*p,if(compact)154f+6f*p else 166f+7f*p,e)*d
        val strength=mix(1.65f,1f,e)
        val left=32f*d-max(-elastic,0f)*17f*d*strength
        val right=32f*d+base+max(elastic,0f)*17f*d*strength
        val length=(right-left)*mix(.64f,1f,v)*(1f-.045f*squeeze)
        val cx=(left+right)*.5f
        val rest=mix(7.5f,if(compact)39f else 43f,e)*d
        val edge=mix(-thickness*.52f,rest,v)
        val cy=when{
            vertical<.25f->edge
            vertical>.75f->slotHeight-edge
            else->mix(-thickness*.52f,slotHeight*.5f,v)
        }
        out.set(cx-length*.5f,cy-thickness*.5f,cx+length*.5f,cy+thickness*.5f)
    }
}
