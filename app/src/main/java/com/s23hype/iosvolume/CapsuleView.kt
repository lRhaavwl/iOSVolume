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
    private val moreRect = RectF()
    private val moreGlass = LiquidGlassShader.create()
    private val morePaint=Paint(Paint.ANTI_ALIAS_FLAG)
    private var moreVisible=false
    private var morePressed=false
    private val clip = Path()
    private val edgePath = Path()
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var edgePulse = 0f
    private var edgePulseTarget = 0f
    private var edgeVelocity = 0f
    private var edgeUntil = 0L
    private val speaker = SpeakerGlyph()
    private val loc = IntArray(2)
    private val matrix = Matrix()
    private val glass = LiquidGlassShader.create()
    private var backgroundShader: BitmapShader? = null
    private var crop = Rect()
    private var scale = 1f
    private var scaleY = 1f
    private var frame: Bitmap? = null
    private val glassStyle = LiquidGlassStyle(refraction=1.10f,reflection=.35f,rim=.35f,shadow=1.15f)
    private val radii = FloatArray(4)
    private val lastShape = RectF()
    private var backdropDirty = true
    private var rimShader: LinearGradient? = null
    private var readyPosted = false
    private var rightSide = false
    private var cyan = false
    private var compactMode = true
    private var presses = 1
    private var handedOff = false
    var onExpandedByTouch: (() -> Unit)? = null
    var onLongPress: (() -> Unit)? = null
    private var downX=0f
    private var longFired=false
    private val longPress=Runnable {
        if(dragging && !hasDragged && isShown && onLongPress!=null) {
            longFired=true; dragging=false; stretchTarget=0f; stretchUntil=0L
            start(); onLongPress?.invoke()
        }
    }
    fun cancelGesture() {
        removeCallbacks(longPress); removeCallbacks(compact); dragging=false; morePressed=false; stretchTarget=0f; stretchUntil=0L
    }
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
    init {
        isClickable = true; contentDescription = "Media volume"; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        // API 35+ per-view refresh request, optional on vendor builds.
        runCatching { View::class.java.getMethod("setRequestedFrameRate",Float::class.javaPrimitiveType).invoke(this,120f) }
    }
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
    fun open(startCompact: Boolean = true) {
        shown = .78f; expanded = if (startCompact) 0f else .80f; showTarget = 1f
        shapeVelocity=0f; showVelocity=0f; removeCallbacks(compact); morePressed=false; moreVisible=false
        if(!startCompact) scheduleCompact(2000L)
        compactMode = startCompact; presses = if (startCompact) 2 else 1
        expandTarget = if (startCompact) 0f else 1f
        stretch = 0f; stretchVelocity = 0f; stretchTarget = 0f; stretchUntil = 0L
        pulseEdge()
        start()
    }
    private fun pulseEdge() {
        edgePulseTarget = 1f
        edgeUntil = SystemClock.uptimeMillis()+95L
        start()
    }
    fun collapse() {
        cancelGesture()
        // Normal dismiss slides away without entering edge mode.
        showTarget = 0f
        stretchTarget = 0f; stretchUntil = 0L; edgePulseTarget = 0f; edgeUntil = 0L; start()
    }
    fun dispose() { cancelGesture(); ticking = false; removeCallbacks(step); removeCallbacks(compact); frame = null; backgroundShader = null }
    fun setVolume(v: Float) {
        if (dragging || abs(v-target) < .001f) return
        val next = v.coerceIn(0f,1f)
        val delta = next - target
        target = next; showTarget = 1f
        if(!compactMode) scheduleCompact(2000L)
        expandTarget = if (compactMode) 0f else 1f
        val amount = if ((next >= .999f && delta > 0f) || (next <= .001f && delta < 0f)) .96f else (.43f + abs(delta)*1.5f).coerceAtMost(.80f)
        stretchTarget = if (delta > 0f) amount else -amount
        stretchUntil = SystemClock.uptimeMillis() + 145L
        start()
    }
    fun setPressCount(count: Int, direction: Int = 0) {
        if (dragging || showTarget == 0f) return
        presses = count.coerceAtLeast(1)
        // Hardware keys only change level; expansion is touch-driven.
        expandTarget = if (compactMode) 0f else 1f
        if(!compactMode) scheduleCompact(2000L)
        if (direction != 0 || count > 1) pulseEdge()
        if (direction != 0) {
            stretchTarget = direction.coerceIn(-1,1)*.86f
            stretchUntil = SystemClock.uptimeMillis()+145L
        }
        start()
    }
    fun isAdjusting(): Boolean = dragging || abs(target-level) > .003f || abs(velocity) > .03f || abs(stretch-stretchTarget) > .025f
    private val compact = Runnable { if (!dragging && !morePressed && showTarget > 0f) { compactMode=true; expandTarget = 0f; start() } }
    private fun scheduleCompact(delay: Long) { compactAt = SystemClock.uptimeMillis()+delay; removeCallbacks(compact); postDelayed(compact, delay) }
    private fun start() { if (!ticking) { ticking = true; last = 0L; postOnAnimation(step) } }
    private val step = object : Runnable {
        override fun run() {
            if (!ticking || broken) return
            val now = System.nanoTime()
            val elapsed = if (last == 0L) 1f/120f else ((now-last)/1e9f).coerceIn(.001f,.10f)
            last = now
            if (!dragging && SystemClock.uptimeMillis() >= stretchUntil) stretchTarget = 0f
            if (SystemClock.uptimeMillis() >= edgeUntil) edgePulseTarget = 0f
            val steps = ceil(elapsed * 120f).toInt().coerceIn(1,12)
            val dt = elapsed / steps
            repeat(steps) {
                velocity += ((target-level)*920f - velocity*51f)*dt; level += velocity*dt
                shapeVelocity += ((expandTarget-expanded)*520f - shapeVelocity*34f)*dt; expanded += shapeVelocity*dt
                showVelocity += ((showTarget-shown)*650f - showVelocity*42f)*dt; shown += showVelocity*dt
                stretchVelocity += ((stretchTarget-stretch)*650f - stretchVelocity*34f)*dt
                stretch += stretchVelocity*dt
                edgeVelocity += ((edgePulseTarget-edgePulse)*820f-edgeVelocity*39f)*dt
                edgePulse += edgeVelocity*dt
            }
            invalidate()
            if (abs(shown-showTarget)<.002f && abs(showVelocity)<.01f && abs(expanded-expandTarget)<.002f && abs(shapeVelocity)<.01f && abs(level-target)<.002f && abs(velocity)<.01f && abs(stretch-stretchTarget)<.002f && abs(stretchVelocity)<.01f && (dragging || stretchTarget==0f) && edgePulseTarget==0f && abs(edgePulse)<.003f && abs(edgeVelocity)<.02f) { shown=showTarget; expanded=expandTarget; level=target; stretch=stretchTarget; edgePulse=0f; edgeVelocity=0f; ticking=false; invalidate() }
            if (ticking) postOnAnimation(this)
        }
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (broken) return
        try { drawCapsule(canvas); if (!handedOff && !readyPosted && shown >= .32f && width >= dp(65f) && height >= dp(190f)) { readyPosted = true; post { frameReady(); readyPosted = false } } } catch (e: Throwable) { broken = true; android.util.Log.e("iOSVolume", "Glass shader failed", e); post { failure() } }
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
        // Compact state is a rounded glass tab, partially tucked into the edge.
        val w = dp(lerp(7.5f,58f,t) - 1.4f*abs(elastic)*expansion) * lerp(.96f,1f,vis)
        val baseH = dp(lerp(146f,166f,t) + 7f*progress*expansion)
        val fromEdge = dp(lerp(7f,43f,t)) - (1f-vis)*dp(lerp(9f,80f,expansion))
        val centerX = if (rightSide) width-fromEdge else fromEdge
        // Both directions elongate the capsule; downward feedback no longer shortens it.
        val strength = lerp(.22f,1f,expansion)
        val up = max(elastic,0f)*dp(17f)*strength
        val down = max(-elastic,0f)*dp(17f)*strength
        val anchor = dp(198f)
        val bottom = anchor+down
        val top = anchor-baseH-up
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
        val fillTop = shape.bottom - h*progress
        val glassClip=c.save()
        // Do not run the costly refraction shader under the opaque white fill.
        c.clipRect(shape.left,shape.top,shape.right,fillTop)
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
                LiquidGlassShader.update(glass,shape.left,shape.top,w,h,radii,Color.argb(48,40,40,42),glassStyle,d)
                backdropDirty=false
            }
            p.color=Color.WHITE; p.shader=glass; p.alpha=(vis*255).toInt()
        } else {
            // Temporary translucent first frame only, while the real backdrop is acquired.
            p.shader=null; p.color=Color.argb((vis*92).toInt(),55,50,48)
        }
        c.drawRoundRect(shape,radius,radius,p); p.shader=null
        c.restoreToCount(glassClip)
        p.color=Color.argb((vis*255).toInt(),250,250,248)
        c.drawRect(shape.left,fillTop,shape.right,shape.bottom,p)
        c.restoreToCount(saved)
        p.style=Paint.Style.STROKE; p.strokeWidth=dp(lerp(.48f,.7f,expansion))
        p.color=Color.WHITE; p.shader=rimShader; p.alpha=(vis*255).toInt()
        c.drawRoundRect(shape,radius,radius,p); p.shader=null; p.style=Paint.Style.FILL
        lastShape.set(shape)
        drawMore(c,expansion,vis)
        if (expansion>.35f && vis>.01f) {
            val a=vis*((expansion-.35f)/.65f).coerceIn(0f,1f)
            val centerX=shape.centerX()
            val centerY=shape.bottom-h*.19f
            val inFill=((centerY-fillTop)/dp(18f)+.5f).coerceIn(0f,1f)
            p.color=if (cyan) Color.argb((a*245).toInt(),0,185,215)
                else Color.argb((a*205).toInt(),lerp(238f,87f,inFill).toInt(),lerp(237f,86f,inFill).toInt(),lerp(229f,84f,inFill).toInt())
            val iconSave=c.save()
            c.clipPath(clip)
            speaker.draw(c,centerX,centerY,dp(.84f)*expansion,level,p.color)
            c.restoreToCount(iconSave)
        }
    }
    private fun drawMore(c:Canvas,expansion:Float,vis:Float) {
        val a=((expansion-.48f)/.52f).coerceIn(0f,1f)*vis
        moreVisible=expansion>.78f && !compactMode && vis>.8f
        if(a<.01f){ moreRect.setEmpty(); return }
        val w=shape.width(); val h=dp(lerp(12f,36f,expansion))
        val top=shape.bottom+dp(7f)
        moreRect.set(shape.centerX()-w/2,top,shape.centerX()+w/2,top+h)
        val r=min(w,h)*.46f
        val shader=backgroundShader
        morePaint.style=Paint.Style.FILL
        if(shader!=null && c.isHardwareAccelerated) {
            // Separate shader: never overwrite the main capsule's uniforms.
            radii.fill(r)
            LiquidGlassShader.update(moreGlass,moreRect.left,moreRect.top,w,h,radii,Color.argb(82,45,45,50),glassStyle,d)
            moreGlass.setInputShader("image",shader)
            morePaint.color=Color.WHITE; morePaint.shader=moreGlass; morePaint.alpha=(a*255).toInt()
        } else {
            morePaint.shader=null; morePaint.color=Color.argb((a*135).toInt(),62,62,69)
        }
        c.drawRoundRect(moreRect,r,r,morePaint); morePaint.shader=null
        morePaint.style=Paint.Style.STROKE; morePaint.strokeWidth=dp(.6f)
        morePaint.color=Color.argb((a*95).toInt(),255,255,255)
        c.drawRoundRect(moreRect,r,r,morePaint)
        morePaint.style=Paint.Style.FILL; morePaint.color=Color.argb((a*245).toInt(),250,250,252)
        for(i in -1..1) c.drawCircle(moreRect.centerX()+i*dp(6f),moreRect.centerY(),dp(1.8f),morePaint)
    }
    private fun drawEdgePulse(c: Canvas, expansion: Float, vis: Float, cy: Float) {
        // A short, inward-curving screen-edge response, separate from the slider.
        // Fade out in compact mode so it cannot look like a second volume bar.
        val amount = edgePulse.coerceIn(0f,1f)*expansion*vis
        if (amount < .015f) return
        val edge = if (rightSide) width.toFloat() else 0f
        val sign = if (rightSide) -1f else 1f
        val depth = dp(8f)*amount*sign
        val half = dp(38f)
        edgePath.reset()
        edgePath.moveTo(edge,cy-half)
        edgePath.cubicTo(edge,cy-half*.65f,edge+depth,cy-half*.45f,edge+depth,cy)
        edgePath.cubicTo(edge+depth,cy+half*.45f,edge,cy+half*.65f,edge,cy+half)
        edgePath.close()
        edgePaint.color = Color.argb((amount*215f).toInt(),0,0,0)
        c.drawPath(edgePath,edgePaint)
    }
    fun handle(e: MotionEvent): Boolean {
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if(moreVisible && moreRect.contains(e.x,e.y)) {
                    morePressed=true; removeCallbacks(compact); return true
                }
                if(!(shape.contains(e.x,e.y) || (compactMode && e.y>=shape.top-dp(10f) && e.y<=shape.bottom+dp(10f) && abs(e.x-shape.centerX())<=dp(24f)))) return false
                val wasCompact=compactMode
                dragging=true; compactMode=false; presses=0; edgePulseTarget=0f; edgeUntil=0L
                onExpandedByTouch?.invoke(); removeCallbacks(compact); expandTarget=1f
                hasDragged=false; downX=e.x; downY=e.y; downLevel=level; longFired=false
                removeCallbacks(longPress)
                if(!wasCompact) postDelayed(longPress,430L)
                start(); return true
            }
            MotionEvent.ACTION_MOVE -> {
                if(morePressed) return true
                if(dragging) {
                    if(abs(e.y-downY)>dp(6f) || abs(e.x-downX)>dp(6f)) { hasDragged=true; removeCallbacks(longPress) }
                    if(hasDragged) {
                        val raw=downLevel+(downY-e.y)/dp(170f)
                        val next=raw.coerceIn(0f,1f); val delta=next-target
                        stretchTarget=when {
                            raw>1f -> (1f-exp(-(raw-1f)*4f))
                            raw<0f -> -(1f-exp(raw*4f))
                            else -> (delta*5f).coerceIn(-.48f,.48f)
                        }
                        target=next; level=target; velocity=0f
                        invalidate(); start(); adjust(target)
                    }
                    return true
                }
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                if(morePressed) {
                    morePressed=false
                    if(e.actionMasked==MotionEvent.ACTION_UP && moreRect.contains(e.x,e.y)) onLongPress?.invoke()
                    else scheduleCompact(2000L)
                    return true
                }
                if(longFired) { longFired=false; return true }
                if(dragging) {
                    dragging=false; stretchTarget=0f; stretchUntil=0L; start()
                    scheduleCompact(2000L)
                    if(!hasDragged && e.actionMasked==MotionEvent.ACTION_UP) performClick()
                    return true
                }
            }
        }
        return false
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}
