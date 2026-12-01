package com.s23hype.iosvolume
import android.graphics.*

internal class SpeakerGlyph {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val body=Path().apply {
        moveTo(-11.1f,-5f)
        cubicTo(-12.4f,-5f,-13f,-4.1f,-13f,-2.8f)
        lineTo(-13f,2.8f);cubicTo(-13f,4.1f,-12.4f,5f,-11.1f,5f)
        lineTo(-7.3f,5f);lineTo(-.9f,10.1f)
        cubicTo(.6f,11.3f,2f,10.4f,2f,8.6f)
        lineTo(2f,-8.6f);cubicTo(2f,-10.4f,.6f,-11.3f,-.9f,-10.1f)
        lineTo(-7.3f,-5f);close()
    }
    private val cut=Path().apply {
        moveTo(-15f,-10f); lineTo(-11f,-14f); lineTo(14f,10f); lineTo(10f,14f); close()
    }
    private fun drawRoute(c:Canvas,x:Float,y:Float,scale:Float,color:Int,icon:AudioGlyph){
        val save=c.save();c.translate(x,y);c.scale(scale,scale)
        p.color=color;p.style=Paint.Style.STROKE;p.strokeWidth=2.5f;p.strokeCap=Paint.Cap.ROUND;p.strokeJoin=Paint.Join.ROUND
        when(icon){
            AudioGlyph.HEADPHONES -> {
                c.drawArc(-10.6f,-11.6f,10.6f,9.6f,180f,180f,false,p)
                c.drawLine(-10.6f,-1f,-10.6f,4.5f,p);c.drawLine(10.6f,-1f,10.6f,4.5f,p)
                p.style=Paint.Style.FILL
                c.drawRoundRect(-12.4f,-.5f,-6.2f,10.7f,2.8f,2.8f,p);c.drawRoundRect(6.2f,-.5f,12.4f,10.7f,2.8f,2.8f,p)
            }
            AudioGlyph.PHONE -> {p.style=Paint.Style.FILL;c.drawPath(handset,p)}
            AudioGlyph.BLUETOOTH -> {c.drawLine(0f,-12f,0f,12f,p);c.drawLine(0f,-12f,7f,-5f,p);c.drawLine(7f,-5f,-7f,7f,p);c.drawLine(-7f,-7f,7f,5f,p);c.drawLine(7f,5f,0f,12f,p)}
            AudioGlyph.BELL -> {
                c.drawArc(-7f,-10f,7f,4f,180f,180f,false,p)
                c.drawLine(-7f,-3f,-7f,4f,p);c.drawLine(7f,-3f,7f,4f,p)
                c.drawLine(-7f,4f,-10f,8f,p);c.drawLine(7f,4f,10f,8f,p)
                c.drawLine(-10f,8f,10f,8f,p);c.drawLine(-2f,11f,2f,11f,p)
            }
            AudioGlyph.ALARM -> {
                c.drawCircle(0f,0f,8f,p);c.drawLine(0f,-5f,0f,0f,p);c.drawLine(0f,0f,4f,3f,p)
                c.drawLine(-10f,-8f,-6f,-12f,p);c.drawLine(6f,-12f,10f,-8f,p)
                c.drawLine(-5f,7f,-7f,11f,p);c.drawLine(5f,7f,7f,11f,p)
            }
            AudioGlyph.NOTIFICATION -> {
                c.drawRoundRect(-10f,-8f,10f,6f,4f,4f,p)
                c.drawLine(-5f,6f,-7f,11f,p);c.drawLine(-7f,11f,1f,6f,p)
            }
            AudioGlyph.REMOTE -> {
                c.drawRoundRect(-8f,-12f,8f,12f,2f,2f,p)
                c.drawCircle(0f,-6f,2f,p);c.drawCircle(0f,4f,4f,p)
            }
            AudioGlyph.SYSTEM -> {
                for(i in 0..2){val yy=-7f+i*7f;c.drawLine(-10f,yy,10f,yy,p)
                    val xx=if(i==1)4f else -3f;p.style=Paint.Style.FILL;c.drawCircle(xx,yy,3f,p);p.style=Paint.Style.STROKE}
            }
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
        val right=if(muted) 12.3f else 2f+5.4f*a1+4.4f*a2+4.4f*a3
        val save=c.save()
        c.translate(x,y); c.scale(scale,scale); c.translate(-(-13f+right)*.5f,0f)
        p.color=color; p.style=Paint.Style.FILL
        if(muted) {
            val cs=c.save(); c.clipOutPath(cut); c.drawPath(body,p); c.restoreToCount(cs)
            p.style=Paint.Style.STROKE; p.strokeWidth=2.6f; p.strokeCap=Paint.Cap.ROUND
            c.drawLine(-12f,-11f,11f,11f,p)
        } else {
            c.drawPath(body,p)
            p.style=Paint.Style.STROKE; p.strokeWidth=2.25f; p.strokeCap=Paint.Cap.ROUND
            val alpha=Color.alpha(color)
            p.alpha=(alpha*a1).toInt(); c.drawArc(-3f,-5.5f,7f,5.5f,-46f,92f,false,p)
            p.alpha=(alpha*a2).toInt(); c.drawArc(-7.4f,-9.9f,11.4f,9.9f,-46f,92f,false,p)
            p.alpha=(alpha*a3).toInt(); c.drawArc(-11.8f,-14.3f,15.8f,14.3f,-46f,92f,false,p)
        }
        c.restoreToCount(save)
    }
}
