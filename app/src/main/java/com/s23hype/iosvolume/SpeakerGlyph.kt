package com.s23hype.iosvolume
import android.graphics.*

internal class SpeakerGlyph {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val body=Path().apply {
        moveTo(-11f,-4.8f); quadTo(-12.5f,-4.8f,-12.5f,-3.1f)
        lineTo(-12.5f,3.1f); quadTo(-12.5f,4.8f,-11f,4.8f)
        lineTo(-7f,4.8f); lineTo(-1.1f,9.3f)
        quadTo(1.1f,10.9f,1.1f,8.1f)
        lineTo(1.1f,-8.1f); quadTo(1.1f,-10.9f,-1.1f,-9.3f)
        lineTo(-7f,-4.8f); close()
    }
    private val cut=Path().apply {
        moveTo(-15f,-10f); lineTo(-11f,-14f); lineTo(14f,10f); lineTo(10f,14f); close()
    }
    private fun drawRoute(c:Canvas,x:Float,y:Float,scale:Float,color:Int,icon:AudioGlyph){
        val save=c.save();c.translate(x,y);c.scale(scale,scale)
        p.color=color;p.style=Paint.Style.STROKE;p.strokeWidth=2.5f;p.strokeCap=Paint.Cap.ROUND;p.strokeJoin=Paint.Join.ROUND
        when(icon){
            AudioGlyph.HEADPHONES -> {
                c.drawArc(-11f,-12f,11f,10f,180f,180f,false,p)
                c.drawLine(-11f,-1f,-11f,5f,p);c.drawLine(11f,-1f,11f,5f,p)
                p.style=Paint.Style.FILL
                c.drawRoundRect(-13f,0f,-6f,11f,3f,3f,p);c.drawRoundRect(6f,0f,13f,11f,3f,3f,p)
            }
            AudioGlyph.PHONE -> {p.style=Paint.Style.FILL;c.drawPath(handset,p)}
            AudioGlyph.BLUETOOTH -> {c.drawLine(0f,-12f,0f,12f,p);c.drawLine(0f,-12f,7f,-5f,p);c.drawLine(7f,-5f,-7f,7f,p);c.drawLine(-7f,-7f,7f,5f,p);c.drawLine(7f,5f,0f,12f,p)}
            else -> Unit
        }
        c.restoreToCount(save)
    }
    private val handset=Path().apply {
        moveTo(-8.6f,-11f);quadTo(-5.4f,-11.6f,-4f,-8.8f);lineTo(-1.5f,-4.8f);quadTo(-.8f,-3.3f,-3.6f,-1.4f)
        quadTo(-1.5f,3.8f,3.6f,5.7f);quadTo(5.5f,2.4f,7f,3.5f);lineTo(11f,6.1f);quadTo(13f,7.8f,10f,11f)
        quadTo(6.7f,14f,0f,10f);quadTo(-9f,4f,-11f,-4f);quadTo(-12.4f,-8f,-8.6f,-11f);close()
    }
    fun draw(c:Canvas,x:Float,y:Float,scale:Float,volume:Float,color:Int,icon:AudioGlyph=AudioGlyph.SPEAKER) {
        if(icon!=AudioGlyph.SPEAKER){drawRoute(c,x,y,scale,color,icon);return}
        val muted=volume<.015f
        val a1=((volume-.015f)/.08f).coerceIn(0f,1f)
        val a2=((volume-.28f)/.23f).coerceIn(0f,1f)
        val a3=((volume-.65f)/.24f).coerceIn(0f,1f)
        val right=if(muted) 12f else 1.1f+6.4f*a1+4f*a2+4f*a3
        val save=c.save()
        c.translate(x,y); c.scale(scale,scale); c.translate(-(-12.5f+right)*.5f,0f)
        p.color=color; p.style=Paint.Style.FILL
        if(muted) {
            val cs=c.save(); c.clipOutPath(cut); c.drawPath(body,p); c.restoreToCount(cs)
            p.style=Paint.Style.STROKE; p.strokeWidth=2.6f; p.strokeCap=Paint.Cap.ROUND
            c.drawLine(-12f,-11f,11f,11f,p)
        } else {
            c.drawPath(body,p)
            p.style=Paint.Style.STROKE; p.strokeWidth=2.8f; p.strokeCap=Paint.Cap.ROUND
            val alpha=Color.alpha(color)
            p.alpha=(alpha*a1).toInt(); c.drawArc(-4f,-5f,6f,5f,-48f,96f,false,p)
            p.alpha=(alpha*a2).toInt(); c.drawArc(-8f,-9.2f,10f,9.2f,-47f,94f,false,p)
            p.alpha=(alpha*a3).toInt(); c.drawArc(-12f,-13.4f,14f,13.4f,-46f,92f,false,p)
        }
        c.restoreToCount(save)
    }
}
