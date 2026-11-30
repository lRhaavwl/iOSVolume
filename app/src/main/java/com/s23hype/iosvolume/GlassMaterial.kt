package com.s23hype.iosvolume

import android.graphics.*

/** Two non-refractive materials over the same continuous captured blur.
 * Geometry and motion stay entirely in the existing renderers. */
internal object GlassMaterial {
    fun surface(c:Canvas,p:Paint,r:RectF,rad:Float,blur:Shader?,theme:Int,opacity:Int,expansion:Float){
        val a=opacity.coerceIn(0,255)
        p.style=Paint.Style.FILL;p.shader=null
        if(blur!=null){
            p.color=Color.WHITE;p.shader=blur;p.alpha=a
            c.drawRoundRect(r,rad,rad,p);p.shader=null
        }else{
            p.color=Color.argb((a*.62f).toInt(),43,48,59)
            c.drawRoundRect(r,rad,rad,p)
        }
        if(theme==0){
            p.color=Color.argb((a*(.17f+.07f*expansion)).toInt(),225,230,240)
            c.drawRoundRect(r,rad,rad,p)
            p.color=Color.argb((a*.18f).toInt(),24,29,39)
        }else p.color=Color.argb((a*.14f).toInt(),20,24,32)
        c.drawRoundRect(r,rad,rad,p)
    }
    fun edge(c:Canvas,p:Paint,r:RectF,rad:Float,theme:Int,opacity:Int,density:Float){
        if(theme!=0 || opacity<=0)return
        p.shader=null;p.style=Paint.Style.STROKE;p.strokeWidth=.65f*density
        p.color=Color.argb((opacity.coerceIn(0,255)*.30f).toInt(),240,244,250)
        c.drawRoundRect(r,rad,rad,p);p.style=Paint.Style.FILL
    }
    fun track(c:Canvas,p:Paint,r:RectF,rad:Float,theme:Int,opacity:Int,density:Float){
        p.shader=null;p.style=Paint.Style.FILL
        p.color=Color.argb((opacity.coerceIn(0,255)*(if(theme==0).18f else .09f)).toInt(),245,248,255)
        c.drawRoundRect(r,rad,rad,p)
        edge(c,p,r,rad,theme,opacity,density)
    }
}
