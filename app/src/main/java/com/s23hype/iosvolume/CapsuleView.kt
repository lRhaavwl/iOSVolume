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
    private var scaleY = 1f
    private var frame: Bitmap? = null
    private val glassStyle = LiquidGlassStyle(refraction=1.55f,reflection=.50f,rim=.40f,shadow=1.4f)
    private val radii = FloatArray(4)
    private val lastShape = RectF()
    private var backdropDirty = true
    private var rimShader: LinearGradient? = null
    private var readyPosted = false
    private var rightSide = false
    private var cyan = false
    private var compactMode = false
    private var presses = 1
    private var lastPress = 0L
    private var handedOff = false
    private var shown = 0f
    private var showTarget = 1f
    private var expanded = 0f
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
    // Independent spring for real capsule deformation.
    private var stretch = 0f
    private var stretchVelocity = 0f
    private var stretchTarget = 0f
    private var stretchUntil = 0L
    private var compactAt = 0L
    private var downY = 0f
    private var downLevel = 0f
    private var hasDragged = false
    init { isClickable = true; contentDescription = "Media volume"; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES }
    private fun dp(v: Float) = v * d
    private fun lerp(a: Float,b: Float,t: Float) = a + (b-a)*t
    fun setBackdrop(bitmap: Bitmap, rect: Rect, sampleScale: Float, sampleScaleY: Float) {
        frame = bitmap; crop = Rect(rect); scale = sampleScale; scaleY = sampleScaleY
        backgroundShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        backdropDirty = true
        invalidate()
    }
    fun setStyle(settings: VolumeSettings) {
        rightSide = settings.right; cyan = settings.cyan; invalidate()
    }
    fun clearBackdrop() { frame = null; backgroundShader = null; backdropDirty = true; invalidate() }
    fun markHandedOff() { handedOff = true }
    fun open() {
        shown = .80f; expanded = .25f; showTarget = 1f; expandTarget = 1f
        compactMode = false; presses = 1; lastPress = SystemClock.uptimeMillis()
        stretch = 0f; stretchVelocity = 0f; stretchTarget = 0f; stretchUntil = 0L
        start()
    }
    fun collapse() {
        expandTarget = 0f; showTarget = 0f
        stretchTarget = 0f; stretchUntil = 0L; start()
    }
    fun dispose() { ticking = false; removeCallbacks(step); removeCallbacks(compact); frame = null; backgroundShader = null }
    fun setVolume(v: Float) {
        if (dragging || abs(v-target) < .001f) return
        val next = v.coerceIn(0f,1f)
        val delta = next - target
        target = next; showTarget = 1f
        val now = SystemClock.uptimeMillis()
        presses = if (now-lastPress <= 900L) presses+1 else 1
        lastPress = now
        if (presses >= 3) compactMode = true
        expandTarget = if (compactMode) 0f else 1f
        val amount = if ((next >= .999f && delta > 0f) || (next <= .001f && delta < 0f)) .96f else (.43f + abs(delta)*1.5f).coerceAtMost(.80f)
        stretchTarget = if (delta > 0f) amount else -amount
        stretchUntil = SystemClock.uptimeMillis() + 145L
        start()
    }
    fun isAdjusting(): Boolean = dragging || abs(target-level) > .003f || abs(velocity) > .03f || abs(stretch-stretchTarget) > .025f
    private val compact = Runnable { if (!dragging && showTarget > 0f) { expandTarget = 0f; start() } }
    private fun scheduleCompact(delay: Long) { compactAt = SystemClock.uptimeMillis()+delay; removeCallbacks(compact); postDelayed(compact, delay) }
    private fun start() { if (!ticking) { ticking = true; last = 0L; postOnAnimation(step) } }
    private val step = object : Runnable {
        override fun run() {
            if (!ticking || broken) return
            val now = System.nanoTime()
            val elapsed = if (last == 0L) 1f/120f else ((now-last)/1e9f).coerceIn(.001f,.10f)
            last = now
            if (!dragging && SystemClock.uptimeMillis() >= stretchUntil) stretchTarget = 0f
            val steps = ceil(elapsed * 120f).toInt().coerceIn(1,12)
            val dt = elapsed / steps
            repeat(steps) {
                velocity += ((target-level)*920f - velocity*51f)*dt; level += velocity*dt
                shapeVelocity += ((expandTarget-expanded)*520f - shapeVelocity*34f)*dt; expanded += shapeVelocity*dt
                showVelocity += ((showTarget-shown)*650f - showVelocity*42f)*dt; shown += showVelocity*dt
                stretchVelocity += ((stretchTarget-stretch)*650f - stretchVelocity*34f)*dt
                stretch += stretchVelocity*dt
            }
            invalidate()
            if (abs(shown-showTarget)<.002f && abs(showVelocity)<.01f && abs(expanded-expandTarget)<.002f && abs(shapeVelocity)<.01f && abs(level-target)<.002f && abs(velocity)<.01f && abs(stretch-stretchTarget)<.002f && abs(stretchVelocity)<.01f && (dragging || stretchTarget==0f)) { shown=showTarget; expanded=expandTarget; level=target; stretch=stretchTarget; ticking=false; invalidate() }
            if (ticking) postOnAnimation(this)
        }
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (broken) return
        try { drawCapsule(canvas); if (!handedOff && !readyPosted && shown >= .32f && width >= dp(76f) && height >= dp(205f)) { readyPosted = true; post { frameReady(); readyPosted = false } } } catch (e: Throwable) { broken = true; android.util.Log.e("iOSVolume", "Glass shader failed", e); post { failure() } }
    }
    private fun drawCapsule(c: Canvas) {
        check(c.isHardwareAccelerated)
        val t = expanded.coerceIn(0f,1.06f); val vis = shown.coerceIn(0f,1f)
        // Recompute geometry so refraction, rim, fill and icon all follow the stretch.
        val elastic = stretch.coerceIn(-1.12f,1.12f)
        // Reference: the lower cap is nearly stationary; the upper cap rises
        // as volume changes and the body expands horizontally from its center.
        val progress = level.coerceIn(0f,1f)
        val expansion = t.coerceIn(0f,1f)
        val w = dp(lerp(9f,58f,t) - 1.4f*abs(elastic)*expansion) * lerp(.85f,1f,vis)
        val baseH = dp(lerp(110f,166f,t) + 7f*progress*expansion)
        val fromEdge = dp(lerp(5f,43f,t)) - (1f-vis)*dp(5f)
        val centerX = if (rightSide) width-fromEdge else fromEdge
        val bottom = dp(198f + 2f*max(-elastic,0f)*expansion)
        val top = bottom-baseH-dp(12f)*max(elastic,0f)*expansion+dp(5f)*max(-elastic,0f)*expansion
        shape.set(centerX-w*.5f,top,centerX+w*.5f,bottom)
        val h = shape.height()
        val radius = w*.5f
        clip.reset(); clip.addRoundRect(shape,radius,radius,Path.Direction.CW)
        val shader = backgroundShader
        val geometryChanged = shape != lastShape
        if (geometryChanged || rimShader == null) {
            rimShader = LinearGradient(shape.left,shape.top,shape.right,shape.bottom,intArrayOf(0x99ffffff.toInt(),0x73000000,0x80000000.toInt(),0x99ffffff.toInt()),floatArrayOf(0f,.19f,.80f,1f),Shader.TileMode.CLAMP)
        }
        val saved = c.save()
        c.clipPath(clip)
        p.style=Paint.Style.FILL
        if (shader != null) {
            val oldX = loc[0]; val oldY = loc[1]
            getLocationOnScreen(loc)
            if (oldX != loc[0] || oldY != loc[1]) backdropDirty = true
            if (backdropDirty) {
                matrix.setScale(1f/scale,1f/scaleY)
                matrix.postTranslate(crop.left-loc[0].toFloat(),crop.top-loc[1].toFloat())
                shader.setLocalMatrix(matrix)
                glass.setInputShader("image", shader)
            }
            if (geometryChanged || backdropDirty) {
                radii.fill(radius)
                LiquidGlassShader.update(glass,shape.left,shape.top,w,h,radii,Color.argb(27,36,34,30),glassStyle,d)
                backdropDirty=false
            }
            p.color=Color.WHITE; p.shader=glass; p.alpha=(vis*255).toInt()
        } else {
            // Temporary translucent first frame only, while the real backdrop is acquired.
            p.shader=null; p.color=Color.argb((vis*92).toInt(),55,50,48)
        }
        c.drawRoundRect(shape,radius,radius,p); p.shader=null
        val fillTop = shape.bottom - h*level.coerceIn(0f,1f)
        p.color=Color.argb((vis*244).toInt(),255,255,255)
        c.drawRect(shape.left,fillTop,shape.right,shape.bottom,p)
        c.restoreToCount(saved)
        p.style=Paint.Style.STROKE; p.strokeWidth=dp(.7f)
        p.color=Color.WHITE; p.shader=rimShader; p.alpha=(vis*255).toInt()
        c.drawRoundRect(shape,radius,radius,p); p.shader=null; p.style=Paint.Style.FILL
        lastShape.set(shape)
        if (expansion>.35f && vis>.01f) {
            val a=vis*((expansion-.35f)/.65f).coerceIn(0f,1f)
            val centerX=shape.centerX()
            val centerY=shape.bottom-h*.22f
            val inFill=((centerY-fillTop)/dp(18f)+.5f).coerceIn(0f,1f)
            p.color=if (cyan) Color.argb((a*245).toInt(),0,185,215)
                else Color.argb((a*205).toInt(),lerp(238f,87f,inFill).toInt(),lerp(237f,86f,inFill).toInt(),lerp(229f,84f,inFill).toInt())
            drawSpeaker(c,centerX,centerY,dp(.72f)*lerp(.83f,1f,expansion),level)
        }
    }
    private fun drawSpeaker(c: Canvas,x: Float,y: Float,s: Float,v: Float) {
        val saved=c.save(); c.translate(x,y); c.scale(s,s)
        val right = if (v < .015f) 12f else 11f+8f*((v-.24f)/.18f).coerceIn(0f,1f)+8f*((v-.62f)/.18f).coerceIn(0f,1f)
        c.translate(-(right-12f)*.5f,0f)
        icon.reset(); icon.moveTo(-10f,-4f); icon.lineTo(-5f,-4f); icon.lineTo(1f,-9f); icon.quadTo(3f,-10f,3f,-7f); icon.lineTo(3f,7f); icon.quadTo(3f,10f,1f,9f); icon.lineTo(-5f,4f); icon.lineTo(-10f,4f); icon.quadTo(-12f,4f,-12f,2f); icon.lineTo(-12f,-2f); icon.quadTo(-12f,-4f,-10f,-4f); icon.close(); c.drawPath(icon,p)
        p.style=Paint.Style.STROKE; p.strokeWidth=2.2f; p.strokeCap=Paint.Cap.ROUND
        if (v<.015f) c.drawLine(-11f,-11f,12f,11f,p) else {
            val alpha=p.alpha
            c.drawArc(-1f,-6f,11f,6f,-48f,96f,false,p)
            p.alpha=(alpha*((v-.24f)/.18f).coerceIn(0f,1f)).toInt()
            c.drawArc(-4f,-10f,19f,10f,-44f,88f,false,p)
            p.alpha=(alpha*((v-.62f)/.18f).coerceIn(0f,1f)).toInt()
            c.drawArc(-7f,-14f,27f,14f,-40f,80f,false,p)
            p.alpha=alpha
        }
        p.style=Paint.Style.FILL; c.restoreToCount(saved)
    }
    fun handle(e: MotionEvent): Boolean {
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { if (!(shape.contains(e.x,e.y) || (compactMode && e.y >= shape.top-dp(8f) && e.y <= shape.bottom+dp(8f) && abs(e.x-shape.centerX()) <= dp(22f)))) return false; dragging=true; compactMode=false; presses=0; lastPress=SystemClock.uptimeMillis(); removeCallbacks(compact); expandTarget=1f; hasDragged=false; downY=e.y; downLevel=level; start(); return true }
            MotionEvent.ACTION_MOVE -> if(dragging) {
                if(abs(e.y-downY)>dp(3f))hasDragged=true
                if(hasDragged){
                    val raw=downLevel+(downY-e.y)/dp(170f)
                    val next=raw.coerceIn(0f,1f)
                    val delta=next-target
                    stretchTarget=when {
                        raw>1f -> (1f-exp(-(raw-1f)*4f))
                        raw<0f -> -(1f-exp(raw*4f))
                        else -> (delta*5f).coerceIn(-.48f,.48f)
                    }
                    target=next; level=target; velocity=0f
                    invalidate(); start(); adjust(target)
                }; return true
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> if(dragging){ dragging=false; stretchTarget=0f; stretchUntil=0L; start(); if(!hasDragged)performClick(); return true }
        }; return false
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}
