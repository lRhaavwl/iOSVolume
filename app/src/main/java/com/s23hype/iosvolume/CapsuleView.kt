package com.s23hype.iosvolume

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.drdisagree.glasslayer.xposed.glass.LiquidGlassShader
import com.drdisagree.glasslayer.xposed.glass.LiquidGlassStyle
import kotlin.math.*

internal class CapsuleView(context: Context, initial: Float, private val adjust: (Float) -> Unit, private val failure: () -> Unit, private val frameReady: () -> Unit) : View(context) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shape = RectF()
    private val clip = Path()
    private val icon = Path()
    private val loc = IntArray(2)
    private val matrix = Matrix()
    private val glass = LiquidGlassShader.create()
    private var backgroundShader: BitmapShader? = null
    private var crop = Rect()
    private var scale = 1f
    private var frame: Bitmap? = null
    private var shown = 0f
    private var showTarget = 1f
    private var expanded = 1f
    private var expandTarget = 1f
    private var level = initial
    private var target = initial
    private var velocity = 0f
    private var shapeVelocity = 0f
    private var showVelocity = 0f
    private var dragging = false
    private var last = 0L
    private var ticking = false
    private var broken = false
    private var compactAt = 0L
    private var downY = 0f
    private var downLevel = 0f
    private var hasDragged = false
    init { isClickable = true; contentDescription = "Media volume"; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES }
    private fun dp(v: Float) = v * d
    private fun lerp(a: Float,b: Float,t: Float) = a + (b-a)*t
    fun setBackdrop(bitmap: Bitmap, rect: Rect, sampleScale: Float) {
        frame = bitmap; crop = Rect(rect); scale = sampleScale
        backgroundShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        invalidate()
    }
    fun open() { shown = 0f; showTarget = 1f; expandTarget = 1f; scheduleCompact(1050L); start() }
    fun collapse() { showTarget = 0f; expandTarget = 0f; start() }
    fun dispose() { ticking = false; removeCallbacks(step); removeCallbacks(compact); frame = null; backgroundShader = null }
    fun setVolume(v: Float) {
        if (dragging || abs(v-target) < .001f) return
        target = v.coerceIn(0f,1f); expandTarget = 1f; scheduleCompact(1050L); start()
    }
    private val compact = Runnable { if (!dragging && showTarget > 0f) { expandTarget = 0f; start() } }
    private fun scheduleCompact(delay: Long) { compactAt = SystemClock.uptimeMillis()+delay; removeCallbacks(compact); postDelayed(compact, delay) }
    private fun start() { if (!ticking) { ticking = true; last = 0L; postOnAnimation(step) } }
    private val step = object : Runnable {
        override fun run() {
            if (!ticking || broken) return
            val now = System.nanoTime(); val dt = if (last == 0L) 1f/120f else ((now-last)/1e9f).coerceIn(.001f,.025f); last = now
            if (!dragging && showTarget > 0f && SystemClock.uptimeMillis() >= compactAt) expandTarget = 0f
            velocity += ((target-level)*360f - velocity*32f)*dt; level += velocity*dt
            shapeVelocity += ((expandTarget-expanded)*290f - shapeVelocity*26f)*dt; expanded += shapeVelocity*dt
            showVelocity += ((showTarget-shown)*320f - showVelocity*29f)*dt; shown += showVelocity*dt
            invalidate()
            if (abs(shown-showTarget)<.002f && abs(showVelocity)<.01f && abs(expanded-expandTarget)<.002f && abs(shapeVelocity)<.01f && abs(level-target)<.002f && abs(velocity)<.01f) { shown=showTarget; expanded=expandTarget; level=target; ticking=false; invalidate() }
            if (ticking) postOnAnimation(this)
        }
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (broken || frame == null) return
        try { drawCapsule(canvas); if (shown >= .55f && width >= dp(76f) && height >= dp(205f)) post { frameReady() } } catch (e: Throwable) { broken = true; android.util.Log.e("iOSVolume", "Glass shader failed", e); post { failure() } }
    }
    private fun drawCapsule(c: Canvas) {
        check(c.isHardwareAccelerated)
        val t = expanded.coerceIn(0f,1.06f); val vis = shown.coerceIn(0f,1f)
        val w = dp(lerp(10f,58f,t)) * lerp(.76f,1f,vis)
        val h = dp(lerp(138f,174f,t)) * lerp(.80f,1f,vis)
        val left = dp(lerp(3f,14f,t)) - (1f-vis)*dp(14f)
        val top = dp(28f)+(dp(174f)-h)*.5f
        shape.set(left,top,left+w,top+h)
        val radius = w*.5f
        clip.reset(); clip.addRoundRect(shape,radius,radius,Path.Direction.CW)
        val shader = backgroundShader ?: return
        val layer = c.saveLayerAlpha(0f,0f,width.toFloat(),height.toFloat(),(vis*255).toInt())
        c.clipPath(clip)
        getLocationOnScreen(loc)
        matrix.setScale(1f/scale,1f/scale); matrix.postTranslate(crop.left-loc[0].toFloat(),crop.top-loc[1].toFloat()); shader.setLocalMatrix(matrix)
        glass.setInputShader("image", shader)
        LiquidGlassShader.update(glass,shape.left,shape.top,w,h,floatArrayOf(radius,radius,radius,radius),Color.argb(43,38,34,30),LiquidGlassStyle(refraction=1.35f,reflection=.75f,rim=.8f,shadow=1.35f),d)
        p.shader=glass; p.style=Paint.Style.FILL; p.alpha=255; c.drawRoundRect(shape,radius,radius,p); p.shader=null
        val fillTop = shape.bottom - h*level.coerceIn(0f,1f)
        p.color=Color.argb(248,255,255,255); c.drawRect(shape.left,fillTop,shape.right,shape.bottom,p)
        c.restoreToCount(layer)
        val rimLayer = c.saveLayerAlpha(0f,0f,width.toFloat(),height.toFloat(),(vis*255).toInt())
        p.style=Paint.Style.STROKE; p.strokeWidth=dp(.7f)
        p.shader=LinearGradient(shape.left,shape.top,shape.right,shape.bottom,intArrayOf(0x88ffffff.toInt(),0x66000000,0x99000000.toInt(),0x77ffffff),floatArrayOf(0f,.23f,.70f,1f),Shader.TileMode.CLAMP)
        c.drawRoundRect(shape,radius,radius,p); p.shader=null; p.style=Paint.Style.FILL
        if (t>.30f) {
            val a=((t-.30f)/.70f).coerceIn(0f,1f)
            val centerX=shape.centerX(); val centerY=shape.bottom-dp(28f)
            p.color=if (fillTop < centerY-dp(9f)) Color.argb((a*160).toInt(),70,70,70) else Color.argb((a*175).toInt(),235,235,235)
            drawSpeaker(c,centerX,centerY,dp(1f)*a,level)
            p.color=Color.argb((a*245).toInt(),255,255,255); p.textSize=dp(13f); p.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL); p.textAlign=Paint.Align.CENTER
            c.drawText("Volume",centerX,shape.top-dp(9f),p)
        }
        c.restoreToCount(rimLayer)
    }
    private fun drawSpeaker(c: Canvas,x: Float,y: Float,s: Float,v: Float) {
        val saved=c.save(); c.translate(x,y); c.scale(s,s)
        icon.reset(); icon.moveTo(-10f,-4f); icon.lineTo(-5f,-4f); icon.lineTo(1f,-9f); icon.quadTo(3f,-10f,3f,-7f); icon.lineTo(3f,7f); icon.quadTo(3f,10f,1f,9f); icon.lineTo(-5f,4f); icon.lineTo(-10f,4f); icon.quadTo(-12f,4f,-12f,2f); icon.lineTo(-12f,-2f); icon.quadTo(-12f,-4f,-10f,-4f); icon.close(); c.drawPath(icon,p)
        p.style=Paint.Style.STROKE; p.strokeWidth=2.2f; p.strokeCap=Paint.Cap.ROUND
        if (v<.015f) c.drawLine(-11f,-11f,12f,11f,p) else { c.drawArc(-1f,-6f,11f,6f,-48f,96f,false,p); if(v>.36f)c.drawArc(-4f,-10f,19f,10f,-44f,88f,false,p); if(v>.74f)c.drawArc(-7f,-14f,27f,14f,-40f,80f,false,p) }
        p.style=Paint.Style.FILL; c.restoreToCount(saved)
    }
    fun handle(e: MotionEvent): Boolean {
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { if (!shape.contains(e.x,e.y)) return false; dragging=true; removeCallbacks(compact); expandTarget=1f; hasDragged=false; downY=e.y; downLevel=level; start(); return true }
            MotionEvent.ACTION_MOVE -> if(dragging) { if(abs(e.y-downY)>dp(3f))hasDragged=true; if(hasDragged){ target=(downLevel+(downY-e.y)/dp(174f)).coerceIn(0f,1f); level=target; velocity=0f; adjust(target) }; return true }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> if(dragging){ dragging=false; scheduleCompact(1250L); if(!hasDragged)performClick(); return true }
        }; return false
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}
