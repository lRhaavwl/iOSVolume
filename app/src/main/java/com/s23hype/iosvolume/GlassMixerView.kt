package com.s23hype.iosvolume

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.media.AudioManager
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import com.drdisagree.glasslayer.xposed.glass.LiquidGlassShader
import com.drdisagree.glasslayer.xposed.glass.LiquidGlassStyle
import kotlin.math.*

/** Separate mixer renderer. No changes to the ordinary capsule draw path. */
internal class GlassMixerView(
    context:Context, private val audio:AudioManager, private val right:Boolean,
    private val cyan:Boolean, private val activity:()->Unit, private val close:()->Unit
):View(context) {
    private val d=resources.displayMetrics.density
    private fun dp(v:Float)=v*d
    private val names=arrayOf("Media","Ringtone","Notifications","Alarm")
    private val streams=intArrayOf(AudioManager.STREAM_MUSIC,AudioManager.STREAM_RING,AudioManager.STREAM_NOTIFICATION,AudioManager.STREAM_ALARM)
    private val levels=FloatArray(4)
    private val maxima=IntArray(4)
    private val minima=IntArray(4)
    private val rows=Array(4){RectF()}
    private val tracks=Array(4){RectF()}
    private val box=RectF()
    private val path=Path()
    private val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text=Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL) }
    private val shaders=Array(5){LiquidGlassShader.create()}
    private val radii=FloatArray(4)
    private val style=LiquidGlassStyle(refraction=.92f,reflection=.38f,rim=.44f,shadow=1.12f)
    private val loc=IntArray(2)
    private val matrix=Matrix()
    private var backdrop:BitmapShader?=null
    private var crop=Rect()
    private var sx=1f
    private var sy=1f
    private var progress=0f
    private var active=-1
    private var lastWritten=-1
    private var animator:ValueAnimator?=null
    private var disposed=false
    private var failed=false
    private val glyph=SpeakerGlyph()
    private var lastRead=0L
    init {
        isClickable=true; contentDescription="Sound mixer: media, ringtone, notifications, alarm"
        runCatching { View::class.java.getMethod("setRequestedFrameRate",Float::class.javaPrimitiveType).invoke(this,120f) }
        for(i in streams.indices) {
            maxima[i]=runCatching { audio.getStreamMaxVolume(streams[i]) }.getOrDefault(1).coerceAtLeast(1)
            minima[i]=runCatching { audio.getStreamMinVolume(streams[i]) }.getOrDefault(0).coerceIn(0,maxima[i])
        }
        refreshLevels(true)
    }
    fun refreshLevels(force:Boolean=false) {
        val now=android.os.SystemClock.uptimeMillis()
        if(disposed || (!force && now-lastRead<180L)) return
        lastRead=now
        var dirty=false
        for(i in streams.indices) {
            if(i==active) continue
            val n=runCatching { audio.getStreamVolume(streams[i]) }.getOrDefault((levels[i]*maxima[i]).roundToInt()).toFloat()/maxima[i]
            if(abs(n-levels[i])>.001f) { levels[i]=n.coerceIn(0f,1f); dirty=true }
        }
        if(dirty) invalidate()
    }
    fun setBackdrop(bitmap:Bitmap,rect:Rect,x:Float,y:Float) {
        if(disposed) return
        backdrop=BitmapShader(bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
        crop=Rect(rect); sx=x; sy=y
        invalidate()
    }
    fun open() { animateTo(1f,340L,true,null) }
    fun closeAnimated(done:()->Unit) { active=-1; animateTo(0f,185L,false,done) }
    private fun animateTo(to:Float,ms:Long,opening:Boolean,done:(()->Unit)?) {
        animator?.removeAllListeners(); animator?.cancel()
        animator=ValueAnimator.ofFloat(progress,to).apply {
            duration=ms
            interpolator=if(opening) OvershootInterpolator(.65f) else DecelerateInterpolator()
            addUpdateListener { progress=it.animatedValue as Float; invalidate() }
            if(done!=null) addListener(object:android.animation.AnimatorListenerAdapter(){
                override fun onAnimationEnd(animation:android.animation.Animator) { if(!disposed) done() }
            })
            start()
        }
    }
    fun dispose() {
        disposed=true; animator?.removeAllListeners(); animator?.cancel(); animator=null
        backdrop=null
    }
    private fun layout() {
        val pad=dp(9f)
        box.set(pad,pad,width-pad,height-pad)
        val top=box.top+dp(43f)
        val gap=dp(7f)
        val rh=((box.bottom-dp(12f)-top-gap*3f)/4f).coerceAtLeast(dp(28f))
        for(i in rows.indices) {
            val y=top+i*(rh+gap)
            rows[i].set(box.left+dp(12f),y,box.right-dp(12f),y+rh)
            tracks[i].set(rows[i].left+dp(38f),y+rh*.59f,rows[i].right-dp(13f),y+rh*.83f)
        }
    }
    private fun glass(c:Canvas,r:RectF,rad:Float,index:Int,tint:Int,opacity:Int) {
        val shader=backdrop
        p.style=Paint.Style.FILL
        if(shader!=null && !failed && c.isHardwareAccelerated) {
            try {
                radii.fill(rad)
                LiquidGlassShader.update(shaders[index],r.left,r.top,r.width(),r.height(),radii,tint,style,d)
                shaders[index].setInputShader("image",shader)
                p.color=Color.WHITE; p.shader=shaders[index]; p.alpha=opacity
                c.drawRoundRect(r,rad,rad,p); p.shader=null
            } catch(e:Throwable) {
                failed=true; p.shader=null; android.util.Log.e("iOSVolume","Mixer shader fallback",e)
            }
        }
        if(shader==null || failed || !c.isHardwareAccelerated) {
            p.shader=null; p.color=Color.argb(if(index==0) 205 else 100,48,49,55)
            c.drawRoundRect(r,rad,rad,p)
        }
        p.style=Paint.Style.STROKE; p.strokeWidth=dp(.65f)
        p.color=Color.argb(if(index==0) 130 else 85,255,255,255)
        c.drawRoundRect(r,rad,rad,p); p.style=Paint.Style.FILL
    }
    override fun onDraw(c:Canvas) {
        super.onDraw(c)
        if(disposed || width<dp(120f) || height<dp(200f)) return
        layout()
        val a=progress.coerceIn(0f,1f)
        if(a<.005f)return
        // Animate the actual glass geometry (no whole-view GPU saveLayer).
        // Each surface samples the same physical capture, not an image of another row.
        val shader=backdrop
        if(shader!=null) {
            getLocationOnScreen(loc)
            matrix.setScale(1f/sx,1f/sy)
            matrix.postTranslate(crop.left-loc[0].toFloat(),crop.top-loc[1].toFloat())
            shader.setLocalMatrix(matrix)
        }
        val save=c.save()
        val scale=.90f+.10f*progress.coerceIn(0f,1.08f)
        // Translate the rows in from the selected edge; the backdrop remains aligned at rest.
        c.scale(scale,scale,if(right) box.right else box.left,box.centerY())
        glass(c,box,dp(25f),0,Color.argb(170,25,25,30),(a*255).toInt())
        text.color=Color.argb((a*255).toInt(),250,250,252)
        text.textSize=dp(19f); text.textAlign=Paint.Align.LEFT
        c.drawText("Sound",box.left+dp(19f),box.top+dp(29f),text)
        p.color=Color.argb((a*200).toInt(),245,245,248); p.strokeWidth=dp(1.8f); p.strokeCap=Paint.Cap.ROUND
        val cx=box.right-dp(26f); val cy=box.top+dp(22f)
        c.drawLine(cx-dp(5f),cy-dp(5f),cx+dp(5f),cy+dp(5f),p)
        c.drawLine(cx-dp(5f),cy+dp(5f),cx+dp(5f),cy-dp(5f),p)
        for(i in rows.indices) {
            val r=rows[i]; val tr=tracks[i]
            val appear=((a-i*.055f)/(.82f-i*.04f)).coerceIn(0f,1f)
            if(appear<.01f)continue
            val saved=c.save()
            c.translate((if(right) 1f else -1f)*dp(13f)*(1f-appear),0f)
            glass(c,r,dp(15f),i+1,Color.argb(98,44,45,49),(appear*255).toInt())
            text.color=Color.argb((appear*250).toInt(),250,250,252)
            text.textSize=dp(12.5f)
            c.drawText(names[i],tr.left,r.top+r.height()*.40f,text)
            p.color=Color.argb((appear*74).toInt(),0,0,0)
            c.drawRoundRect(tr,tr.height()/2,tr.height()/2,p)
            val f=levels[i].coerceIn(0f,1f)
            path.reset(); path.addRoundRect(tr,tr.height()/2,tr.height()/2,Path.Direction.CW)
            val clip=c.save(); c.clipPath(path)
            p.color=Color.argb((appear*255).toInt(),250,250,248)
            c.drawRect(tr.left,tr.top,tr.left+tr.width()*f,tr.bottom,p)
            c.restoreToCount(clip)
            drawIcon(c,i,r.left+dp(20f),r.centerY(),appear)
            c.restoreToCount(saved)
        }
        c.restoreToCount(save)
    }
    private fun drawIcon(c:Canvas,i:Int,x:Float,y:Float,a:Float) {
        val color=if(cyan) Color.argb((a*255).toInt(),0,190,215) else Color.argb((a*235).toInt(),245,245,250)
        if(i==0){ glyph.draw(c,x,y,dp(.64f),levels[i],color); return }
        val saved=c.save(); c.translate(x,y); c.scale(d,d)
        p.color=color; p.style=Paint.Style.STROKE; p.strokeWidth=1.65f; p.strokeCap=Paint.Cap.ROUND; p.strokeJoin=Paint.Join.ROUND
        if(i==3) {
            c.drawCircle(0f,0f,6.5f,p); c.drawLine(0f,0f,0f,-4f,p); c.drawLine(0f,0f,3f,1.5f,p)
            c.drawLine(-7f,-7f,-4f,-9f,p); c.drawLine(4f,-9f,7f,-7f,p)
        } else {
            path.reset(); path.moveTo(-6f,4f); path.quadTo(-4f,1f,-4f,-3f); path.quadTo(-4f,-7f,0f,-7f)
            path.quadTo(4f,-7f,4f,-3f); path.quadTo(4f,1f,6f,4f); path.close(); c.drawPath(path,p)
            c.drawLine(-1.6f,7f,1.6f,7f,p)
            if(i==1){ c.drawArc(-10f,-9f,0f,1f,145f,75f,false,p); c.drawArc(0f,-9f,10f,1f,-40f,75f,false,p) }
        }
        p.style=Paint.Style.FILL; c.restoreToCount(saved)
    }
    private fun adjust(x:Float) {
        if(active !in streams.indices)return
        val i=active; val tr=tracks[i]
        if(tr.width()<=0f)return
        val fraction=((x-tr.left)/tr.width()).coerceIn(0f,1f)
        val value=(fraction*maxima[i]).roundToInt().coerceIn(minima[i],maxima[i])
        if(lastWritten==value) return
        lastWritten=value
        try {
            if((levels[i]*maxima[i]).roundToInt()!=value) audio.setStreamVolume(streams[i],value,0)
            levels[i]=audio.getStreamVolume(streams[i]).toFloat()/maxima[i]
        } catch(e:Throwable) { android.util.Log.w("iOSVolume","Stream adjustment rejected: "+names[i],e) }
        refreshLevels(); invalidate()
    }
    fun handle(e:MotionEvent) {
        activity()
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if(!box.contains(e.x,e.y) || (e.x>box.right-dp(48f) && e.y<box.top+dp(44f))) { close(); return }
                lastWritten=-1
                active=rows.indexOfFirst { it.contains(e.x,e.y) }
                if(active>=0 && e.x>=tracks[active].left-dp(8f)) adjust(e.x)
                else active=-1
            }
            MotionEvent.ACTION_MOVE -> if(active>=0)adjust(e.x)
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> { active=-1; lastWritten=-1; refreshLevels(true) }
        }
    }
}
