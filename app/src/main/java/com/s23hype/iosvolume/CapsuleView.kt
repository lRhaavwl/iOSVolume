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
    private val percentPaint=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        textAlign=Paint.Align.CENTER;typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    }
    private var percentValue=-1
    private var percentLabel=""
    private var lastStepHaptic=0L
    fun volumeStepHaptic(){
        val now=SystemClock.uptimeMillis()
        if(palette.stepHaptics && now-lastStepHaptic>=45L){
            lastStepHaptic=now
            performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        }
    }
    private fun drawPercentage(c:Canvas,fill:Path,x:Float,y:Float,alpha:Int){
        if(!palette.showPercent || alpha<5)return
        val value=(target.coerceIn(0f,1f)*100f).roundToInt()
        if(value!=percentValue){percentValue=value;percentLabel="$value%"}
        percentPaint.textSize=dp(11f)
        val baseline=y-(percentPaint.ascent()+percentPaint.descent())*.5f
        val empty=c.save()
        c.clipOutPath(fill);percentPaint.color=VolumePalette.icon(palette,Color.argb(alpha,242,242,245))
        c.drawText(percentLabel,x,baseline,percentPaint);c.restoreToCount(empty)
        val full=c.save()
        c.clipPath(fill);percentPaint.color=VolumePalette.filledIcon(palette,alpha)
        c.drawText(percentLabel,x,baseline,percentPaint);c.restoreToCount(full)
    }
    private val shape = RectF()
    private val clip = Path()
    private val thinFill=Path()
    private val fillBounds=RectF()
    private val liquid = LiquidFill()
    private var motionStyle=1
    private var materialTheme=2
    private var heavyGlass=false
    private var liquidBlur=false
    private val liquidMaterial=LiquidMaterial(d)
    private val edgeGlow=EdgeGlow(d)
    private var waveMoving=false
    private val edgePath = Path()
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var edgePulse = 0f
    private var edgePulseTarget = 0f
    private var edgeVelocity = 0f
    private var edgeUntil = 0L
    private val speaker = SpeakerGlyph()
    private var audioGlyph=AudioGlyph.SPEAKER
    fun setAudioGlyph(icon:AudioGlyph,call:Boolean){
        if(audioGlyph!=icon){audioGlyph=icon;invalidate()}
        val label=when(icon){AudioGlyph.BELL->"Ringtone volume";AudioGlyph.ALARM->"Alarm volume";AudioGlyph.NOTIFICATION->"Notification volume";AudioGlyph.SYSTEM->"System volume";AudioGlyph.REMOTE->"Remote playback volume";else->if(call)"Call volume" else "Media volume"}
        if(contentDescription!=label)contentDescription=label
    }
    private val loc = IntArray(2)
    private val matrix = Matrix()
    private var backgroundShader: BitmapShader? = null
    private var rawShader:BitmapShader?=null
    private var crop = Rect()
    private var scale = 1f
    private var scaleY = 1f
    private var blurScaleX=1f
    private var blurScaleY=1f
    private var frame: Bitmap? = null
    private val lastShape = RectF()
    private var backdropDirty = true
    private var readyPosted = false
    private var rightSide = false
    private var cyan = false
    private var palette=VolumeSettings()
    private var compactMode = false
    private var horizontalBar = false
    private var horizontalAnchor=0f
    private var horizontalVerticalAnchor=0f
    private var presses = 1
    private var handedOff = false
    var onExpandedByTouch: (() -> Unit)? = null
    var onAdjustmentFinished: (() -> Unit)? = null
    fun isCompact():Boolean=compactMode
    fun touchInProgress():Boolean=dragging || longFired
    fun displayedLevel():Float=level.coerceIn(0f,1f)
    fun pulseAtLimit(){
        if(dragging || showTarget==0f)return
        if(target>=.995f || target<=.005f){
            stretchTarget=if(target>=.995f)1f else -1f
            stretchUntil=SystemClock.uptimeMillis()+180L;start()
        }
    }
    fun shrinkToEdge() {
        if(palette.keepFull || showTarget==0f || compactMode)return
        compactMode=true;presses=2;expandTarget=0f;titleVisible=false
        stretchTarget=0f;stretchUntil=0L;holdTarget=0f
        start()
    }
    var onLongPress: (() -> Unit)? = null
    private var downX=0f
    private var longFired=false
    private var compactTouch=false
    private var titleVisible=false
    private val titlePaint=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        textAlign=Paint.Align.CENTER;typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL);textSize=dp(11f)
    }
    private val volumeTitle=UiText.tr(context,"Volume")
    private val expandThin=Runnable{
        if(palette.holdExpand && dragging && compactTouch && !hasDragged && isShown){
            compactMode=false;expandTarget=1f;titleVisible=true
            if(palette.stepHaptics)performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            start()
        }
    }
    private fun drawVolumeTitle(c:Canvas,expansion:Float,vis:Float){
        if(!palette.volumeTitle || !titleVisible || expansion<.50f)return
        val alpha=(vis*((expansion-.50f)/.50f).coerceIn(0f,1f)*255f).toInt()
        val half=(titlePaint.measureText(volumeTitle)*.5f+dp(5f)).coerceAtMost(width*.5f)
        val x=shape.centerX().coerceIn(half,width-half)
        val h=dp(18f)
        val gap=dp(4f)
        val y=when{
            shape.top>=h+gap->shape.top-h-gap
            shape.bottom+gap+h<=height->shape.bottom+gap
            else->return // do not draw a label on top of a slider when space is constrained
        }
        titlePaint.color=Color.argb((alpha*.26f).toInt(),0,0,0)
        c.drawRoundRect(x-half,y,x+half,y+h,dp(6f),dp(6f),titlePaint)
        titlePaint.color=Color.argb(alpha,248,248,248)
        c.drawText(volumeTitle,x,y+h*.5f-(titlePaint.ascent()+titlePaint.descent())*.5f,titlePaint)
    }
    fun hardwarePress(){
        if(palette.pressDepth && showTarget>0f)pulseEdge()
    }
    private fun drawPressDepth(c:Canvas,vis:Float){
        if(!palette.pressDepth)return
        val amount=edgePulse.coerceIn(0f,1f)*vis
        if(amount<.015f)return
        val saved=c.save();c.clipPath(clip)
        edgePaint.color=Color.argb((amount*48f).toInt(),0,0,0)
        val depth=dp(5f)*amount
        if(horizontalBar){
            val y=if(horizontalVerticalAnchor>.75f)shape.bottom else shape.top
            c.drawOval(shape.centerX()-dp(20f),y-depth,shape.centerX()+dp(20f),y+depth,edgePaint)
        }else{
            val x=if(rightSide)shape.right else shape.left
            c.drawOval(x-depth,shape.centerY()-dp(22f),x+depth,shape.centerY()+dp(22f),edgePaint)
        }
        c.restoreToCount(saved)
    }
    private var holdSqueeze=0f
    private var holdTarget=0f
    private var holdVelocity=0f
    private val openAfterHaptic=Runnable {
        holdTarget=0f
        if(isShown && showTarget>0f){start();onLongPress?.invoke()}
        if(!longFired)onAdjustmentFinished?.invoke()
    }
    private val longPress=Runnable {
        if(dragging && !hasDragged && isShown && onLongPress!=null) {
            longFired=true; dragging=false; stretchTarget=0f; stretchUntil=0L
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            holdTarget=1f
            start()
            postDelayed(openAfterHaptic,120L)
        }
    }
    fun cancelGesture() {
        removeCallbacks(longPress); removeCallbacks(openAfterHaptic); removeCallbacks(compact);removeCallbacks(expandThin)
        compactTouch=false;titleVisible=false
        dragging=false;longFired=false;holdTarget=0f;stretchTarget=0f;stretchUntil=0L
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
    private var lastDragFraction=0f
    private var hasDragged = false
    init {
        isClickable = true; contentDescription = "Media volume"; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        // API 35+ per-view refresh request, optional on vendor builds.
        runCatching { View::class.java.getMethod("setRequestedFrameRate",Float::class.javaPrimitiveType).invoke(this,120f) }
    }
    private fun dp(v: Float) = v * d
    private fun lerp(a: Float,b: Float,t: Float) = a + (b-a)*t
    fun setBackdrop(bitmap: Bitmap?, rect: Rect, sampleScale: Float, sampleScaleY: Float,raw:Bitmap?=null) {
        frame = bitmap; crop = Rect(rect); scale = sampleScale; scaleY = sampleScaleY
        blurScaleX=bitmap?.let{it.width.toFloat()/rect.width().coerceAtLeast(1)} ?: sampleScale
        blurScaleY=bitmap?.let{it.height.toFloat()/rect.height().coerceAtLeast(1)} ?: sampleScaleY
        backgroundShader = bitmap?.let{BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setFilterMode(BitmapShader.FILTER_MODE_LINEAR) }}
        rawShader=raw?.let{BitmapShader(it,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply{setFilterMode(BitmapShader.FILTER_MODE_LINEAR)}}
        backdropDirty = true
        invalidate()
    }
    fun setStyle(settings: VolumeSettings) {
        if(horizontalBar!=settings.horizontalBar){
            horizontalBar=settings.horizontalBar;cancelGesture();compactMode=false;expandTarget=1f;expanded=1f;shapeVelocity=0f;start()
        }
        if(settings.keepFull && compactMode){compactMode=false;expandTarget=1f;removeCallbacks(compact);removeCallbacks(expandThin);start()}
        if(palette.holdExpand && !settings.holdExpand && compactTouch && dragging){
            removeCallbacks(expandThin);compactMode=false;expandTarget=1f;titleVisible=true;start()
        }
        horizontalAnchor=settings.landscapePositionX;horizontalVerticalAnchor=settings.landscapeY
        palette=settings;rightSide = settings.right; cyan = settings.cyan; motionStyle=settings.motion; materialTheme=settings.sliderTheme;heavyGlass=settings.glassStrength==1;liquidBlur=settings.liquidBlur && settings.blurRadiusDp>0;liquidMaterial.configure(settings);edgeGlow.configure(settings);backdropDirty=true;invalidate()
    }
    fun clearBackdrop() { frame = null; backgroundShader = null; rawShader=null; backdropDirty = true; invalidate() }
    fun markHandedOff() { handedOff = true }
    fun open(startCompact: Boolean = false) {
        titleVisible=false;compactTouch=false;removeCallbacks(expandThin)
        val useCompact=startCompact && !palette.keepFull
        shown = .04f; expanded = if (useCompact) 0f else 1f; showTarget = 1f
        holdSqueeze=0f;holdTarget=0f;holdVelocity=0f
        shapeVelocity=0f; showVelocity=0f; removeCallbacks(compact)
        liquid.reset(level);waveMoving=false
        
        compactMode = useCompact; presses = if (useCompact) 2 else 1
        expandTarget = if (useCompact) 0f else 1f
        stretch = 0f; stretchVelocity = 0f; stretchTarget = 0f; stretchUntil = 0L
        pulseEdge()
        start()
    }
    fun currentShape():RectF = RectF(shape)
    fun restingShape(value:Float, windowWidth:Int):RectF {
        if(horizontalBar && palette.portraitLandscape)return RectF().also{ClassicLandscapeGeometry.shape(it,d,dp(100f),value,1f,1f,0f,0f,horizontalVerticalAnchor,palette.compactSize)}
        if(horizontalBar){val w=dp(if(palette.compactSize)156f else 170f);val h=dp(if(palette.compactSize)52f else 58f);val cx=windowWidth/2f;return RectF(cx-w/2f,dp(40f)-h/2f,cx+w/2f,dp(40f)+h/2f)}
        val w=dp(if(palette.compactSize)52f else 58f)
        val inset=dp(if(palette.compactSize)39f else 43f)
        val cx=if(rightSide) windowWidth-inset else inset
        val bottom=dp(if(palette.compactSize)194f else 198f)
        val v=value.coerceIn(0f,1f)
        return RectF(cx-w*.5f,bottom-dp(if(palette.compactSize)154f+6f*v else 166f+7f*v),cx+w*.5f,bottom)
    }
    fun resumeFromMixer(value:Float) {
        cancelGesture()
        shown=1f;showTarget=1f;expanded=1f;expandTarget=1f;compactMode=false;presses=1
        level=value.coerceIn(0f,1f);target=level
        velocity=0f;shapeVelocity=0f;showVelocity=0f;stretch=0f;stretchVelocity=0f
        holdSqueeze=0f;holdVelocity=0f;holdTarget=0f
        edgePulse=0f;edgeVelocity=0f;edgePulseTarget=0f;edgeUntil=0L
        liquid.reset(level);backdropDirty=true;invalidate()
    }
    private fun pulseEdge() {
        edgePulseTarget = 1f
        edgeUntil = SystemClock.uptimeMillis()+95L
        start()
    }
    fun reopen(){
        showTarget=1f
        expandTarget=if(compactMode)0f else 1f
        start()
    }
    fun collapse() {
        cancelGesture()
        // Normal dismiss slides away without entering edge mode.
        showTarget = 0f
        stretchTarget = 0f; stretchUntil = 0L; edgePulseTarget = 0f; edgeUntil = 0L; start()
    }
    fun dispose() { cancelGesture(); ticking = false; removeCallbacks(step); removeCallbacks(compact); frame = null; backgroundShader = null;rawShader=null }
    fun syncActualVolume(v:Float){
        val actual=v.coerceIn(0f,1f)
        if(dragging){
            target=actual
            start();invalidate()
        }else setVolume(actual)
    }
    fun setVolume(v: Float) {
        if (dragging || showTarget==0f || abs(v-target) < .001f) return
        val next = v.coerceIn(0f,1f)
        val delta = next - target
        target = next; showTarget = 1f
        
        expandTarget = if (compactMode) 0f else 1f
        val amount = if ((next >= .999f && delta > 0f) || (next <= .001f && delta < 0f)) .96f else (.43f + abs(delta)*1.5f).coerceAtMost(.80f)
        stretchTarget = if (delta > 0f) amount else -amount
        stretchUntil = SystemClock.uptimeMillis() + 145L
        start()
    }
    fun setPressCount(count: Int, direction: Int = 0) {
        if (dragging || showTarget == 0f) return
        presses = count.coerceAtLeast(1)
        val enteringCompact=count>=2 && !compactMode && !palette.keepFull
        if (count >= 2 && !palette.keepFull) compactMode = true
        expandTarget = if (compactMode) 0f else 1f
        if(enteringCompact) {
            titleVisible=false
            // Morph from the current spring position rather than reinitializing the view.
            stretchTarget=0f;stretchUntil=0L;edgePulseTarget=0f;edgeUntil=0L
        }
        
        if (!compactMode && direction != 0) pulseEdge()
        if (direction != 0) {
            stretchTarget = direction.coerceIn(-1,1)*.86f
            stretchUntil = SystemClock.uptimeMillis()+145L
        }
        start()
    }
    fun isAdjusting(): Boolean = dragging || abs(target-level) > .003f || abs(velocity) > .03f || abs(stretch-stretchTarget) > .025f
    private val compact = Runnable { if (!palette.keepFull && !dragging && showTarget > 0f) { compactMode=true; expandTarget = 0f; titleVisible=false;start() } }
    private fun scheduleCompact(delay: Long) { compactAt = SystemClock.uptimeMillis()+delay; removeCallbacks(compact); postDelayed(compact, delay) }
    private fun start() { if (!ticking) { ticking = true; last = 0L; postOnAnimation(step) } }
    private val step = object : Runnable {
        override fun run() {
            if (!ticking || broken) return
            val now = System.nanoTime()
            val elapsed = if (last == 0L) 1f/120f else ((now-last)/1e9f).coerceIn(.001f,.10f)
            last = now
            if (SystemClock.uptimeMillis() >= stretchUntil) stretchTarget = 0f
            if (SystemClock.uptimeMillis() >= edgeUntil) edgePulseTarget = 0f
            val steps = ceil(elapsed * 120f).toInt().coerceIn(1,12)
            val dt = elapsed / steps
            repeat(steps) {
                val fillK=if(palette.fluidMotion)300f else 410f
                val fillD=if(palette.fluidMotion)29f else 35f
                velocity += ((target-level)*fillK - velocity*fillD)*dt; level += velocity*dt
                if(level<0f || level>1f){level=level.coerceIn(0f,1f);velocity=0f}
                val stiffness=if(palette.fluidMotion){if(compactMode)470f else 390f}else if(compactMode)530f else 405f
                val damping=if(palette.fluidMotion){if(compactMode)40f else 35f}else if(compactMode)39f else 34f
                shapeVelocity += ((expandTarget-expanded)*stiffness - shapeVelocity*damping)*dt; expanded += shapeVelocity*dt
                val revealK=if(showTarget==0f){if(horizontalBar && !palette.portraitLandscape && !compactMode)760f else 470f}else if(horizontalBar && !palette.portraitLandscape && !compactMode)490f else 365f
                val revealD=if(showTarget==0f){if(horizontalBar && !palette.portraitLandscape && !compactMode)49f else 39f}else if(horizontalBar && !palette.portraitLandscape && !compactMode)37f else 32f
                showVelocity += ((showTarget-shown)*revealK - showVelocity*revealD)*dt; shown += showVelocity*dt
                stretchVelocity += ((stretchTarget-stretch)*(if(palette.fluidMotion)270f else 330f) - stretchVelocity*(if(palette.fluidMotion)22f else 26f))*dt
                stretch += stretchVelocity*dt
                edgeVelocity += ((edgePulseTarget-edgePulse)*820f-edgeVelocity*39f)*dt
                edgePulse += edgeVelocity*dt
                holdVelocity+=((holdTarget-holdSqueeze)*850f-holdVelocity*38f)*dt
                holdSqueeze+=holdVelocity*dt
            }
            waveMoving=liquid.advance(level,elapsed)
            invalidate()
            if (!waveMoving && abs(holdSqueeze-holdTarget)<.002f && abs(holdVelocity)<.01f && abs(shown-showTarget)<.002f && abs(showVelocity)<.01f && abs(expanded-expandTarget)<.002f && abs(shapeVelocity)<.01f && abs(level-target)<.002f && abs(velocity)<.01f && abs(stretch-stretchTarget)<.002f && abs(stretchVelocity)<.01f && (dragging || stretchTarget==0f) && edgePulseTarget==0f && abs(edgePulse)<.003f && abs(edgeVelocity)<.02f) { shown=showTarget; expanded=expandTarget; level=target; stretch=stretchTarget; edgePulse=0f; edgeVelocity=0f; ticking=false; invalidate() }
            if (ticking) postOnAnimation(this)
        }
    }
    private val cadence=RenderCadence("Capsule")
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (broken) return
        val drawStarted=System.nanoTime()
        try { drawCapsule(canvas); cadence.record(drawStarted); if (!handedOff && !readyPosted && shown >= .32f && (if(horizontalBar)width >= dp(180f) && height >= dp(72f) else width >= dp(65f) && height >= dp(190f))) { readyPosted = true; post { frameReady(); readyPosted = false } } } catch (e: Throwable) { broken = true; android.util.Log.e("iOSVolume", "Glass shader failed", e); post { failure() } }
    }
    private fun drawHudMaterial(c:Canvas,radius:Float,opacity:Int):Boolean{
        val sharp=rawShader ?: backgroundShader
        val soft=backgroundShader
        val optical=materialTheme==2 && liquidMaterial.draw(c,p,shape,radius,sharp,opacity,0x301c2331,volumeOptics=true,heavy=heavyGlass,softSource=soft,hud=true)
        if(!optical)GlassMaterial.hudSurface(c,p,shape,radius,
            if(materialTheme==2 && !liquidBlur && !palette.safeGlass)sharp else soft ?: sharp,palette,opacity)
        return optical
    }
    private fun drawCapsule(c: Canvas) {
        // The material renderer already handles unsupported/software canvases.
        if(horizontalBar){drawHorizontal(c);return}
        val t = expanded.coerceIn(0f,1f); val vis = shown.coerceIn(0f,1f)
        // Recompute geometry so refraction, rim, fill and icon all follow the stretch.
        val elastic = stretch.coerceIn(-1.12f,1.12f)
        // Reference: the lower cap is nearly stationary; the upper cap rises
        // as volume changes and the body expands horizontally from its center.
        val progress = level.coerceIn(0f,1f)
        val expansion = if(horizontalBar)1f else t.coerceIn(0f,1f)
        // Reference motion: the narrow edge rail lengthens as the level rises.
        // At full size retain the existing capsule dimensions and icon alignment.
        val thinWidth=(if(palette.compactSize)7.5f else 8f)-(if(palette.compactSize)2.2f else 2.6f)*abs(elastic).coerceIn(0f,1f)
        val w=dp(if(horizontalBar)40f else lerp(thinWidth,if(palette.compactSize)52f else 58f,expansion)-1.4f*abs(elastic)*expansion)
        val baseH=dp(if(horizontalBar)184f else lerp(if(palette.compactSize)118f+18f*progress else 124f+20f*progress,if(palette.compactSize)154f+6f*progress else 166f+7f*progress,expansion))
        val strength=lerp(1.65f,1f,expansion)
        val up=if(horizontalBar)0f else max(elastic,0f)*dp(17f)*strength
        val down=if(horizontalBar)0f else max(-elastic,0f)*dp(17f)*strength
        val anchor=dp(if(palette.compactSize)194f else 198f)
        val bottom=anchor+down
        val top=anchor-baseH-up
        val squeeze=holdSqueeze.coerceIn(0f,1f)
        val actualW=w*lerp(.84f,1f,vis)*(1f-.09f*squeeze)
        // The entire shape travels from just outside its own edge. No cross-screen slide.
        val restCenter=dp(lerp(7.5f,if(palette.compactSize)39f else 43f,expansion))
        val fromEdge=lerp(-actualW*.52f,restCenter,vis)
        val centerX=if(rightSide)width-fromEdge else fromEdge
        val cy=(top+bottom)*.5f
        val actualH=(bottom-top)*lerp(.64f,1f,vis)*(1f-.045f*squeeze)
        shape.set(centerX-actualW*.5f,cy-actualH*.5f,centerX+actualW*.5f,cy+actualH*.5f)
        val h = shape.height()
        val radius = actualW*.5f
        val glowPulse=(abs(elastic)*.52f+abs(shapeVelocity)*.08f+edgePulse*.35f).coerceIn(0f,1f)
        edgeGlow.halo(c,shape,radius,false,vis,expansion,progress,glowPulse)
        clip.reset(); clip.addRoundRect(shape,radius,radius,Path.Direction.CW)
        val shader = backgroundShader
        val saved = c.save()
        c.clipPath(clip)
        val fillTop = shape.bottom - h*progress
        val wavePath=liquid.make(shape,progress,motionStyle)
        // A rounded white meniscus on the narrow rail, flat/wave fill on the full capsule.
        val fillPath=if(expansion<.22f){
            thinFill.reset()
            if(progress>0f){
                fillBounds.set(shape.left,fillTop,shape.right,shape.bottom)
                val cap=min(actualW*.5f,fillBounds.height()*.5f)*.60f*(1f-expansion/.22f)
                thinFill.addRoundRect(fillBounds,cap,cap,Path.Direction.CW)
            }
            thinFill
        }else wavePath
        p.style=Paint.Style.FILL
        if(shader!=null || rawShader!=null){
            val oldX=loc[0];val oldY=loc[1]
            getLocationOnScreen(loc)
            if(oldX!=loc[0] || oldY!=loc[1])backdropDirty=true
            if(backdropDirty){
                matrix.setScale(1f/scale,1f/scaleY)
                matrix.postTranslate(crop.left-loc[0].toFloat(),crop.top-loc[1].toFloat())
                rawShader?.setLocalMatrix(matrix)
                matrix.setScale(1f/blurScaleX,1f/blurScaleY)
                matrix.postTranslate(crop.left-loc[0].toFloat(),crop.top-loc[1].toFloat())
                shader?.setLocalMatrix(matrix);backdropDirty=false
            }
        }
        val opacity=(vis*255).toInt()
        val optical=drawHudMaterial(c,radius,opacity)
        p.color=GlassMaterial.hudFill(palette,opacity,optical)
        c.drawPath(fillPath,p)
        if(expansion>.35f)liquid.particles(c,shape,progress,motionStyle,vis*expansion)
        if(expansion>.72f)drawPercentage(c,fillPath,shape.centerX(),shape.top+dp(22f),(opacity*((expansion-.72f)/.28f).coerceIn(0f,1f)).toInt())
        drawPressDepth(c,vis)
        c.restoreToCount(saved)
        GlassMaterial.hudEdge(c,p,shape,radius,opacity,d,palette,expansion)
        edgeGlow.rim(c,shape,radius,false,vis,expansion,progress,glowPulse)
        lastShape.set(shape)
        if (expansion>.35f && vis>.01f) {
            val iconReveal=((expansion-.35f)/.65f).coerceIn(0f,1f)
            val a=vis*iconReveal*iconReveal*(3f-2f*iconReveal)
            val centerX=shape.centerX()
            val centerY=shape.bottom-h*.19f
            val inFill=((centerY-fillTop)/dp(18f)+.5f).coerceIn(0f,1f)
            p.color=if(inFill>.5f)VolumePalette.filledIcon(palette,(a*245).toInt()) else VolumePalette.icon(palette,Color.argb((a*245).toInt(),242,242,245))
            val iconSave=c.save()
            c.clipPath(clip)
            speaker.draw(c,centerX,centerY,dp(if(horizontalBar).68f else .84f)*expansion,level,p.color,audioGlyph)
            c.restoreToCount(iconSave)
        }
        drawVolumeTitle(c,expansion,vis)
    }
    private fun drawHorizontal(c:Canvas){
        val vis=shown.coerceIn(0f,1f)
        val progress=level.coerceIn(0f,1f)
        val elastic=stretch.coerceIn(-1f,1f)
        // Same compact state and spring as the portrait rail, rotated into landscape.
        val expansion=expanded.coerceIn(0f,1f)
        val exiting=showTarget==0f
        val thinHeight=8f-2.6f*abs(elastic).coerceIn(0f,1f)
        val fullWidth=if(palette.compactSize)156f else 170f
        val baseW=dp(lerp(if(palette.compactSize)118f+18f*progress else 124f+20f*progress,fullWidth,expansion))
        val baseH=dp(lerp(thinHeight,if(palette.compactSize)52f else 58f,expansion)-1.4f*abs(elastic)*expansion)
        val strength=lerp(1.65f,1f,expansion)
        val w=baseW*lerp(if(exiting).42f else .70f,1f,vis)
        val h=baseH*lerp(if(exiting).46f else .78f,1f,vis)*(1f-.08f*holdSqueeze.coerceIn(0f,1f))
        val rest=width/2f-(dp(fullWidth)-baseW)/2f
        val travel=if(exiting)vis*vis*(3f-2f*vis) else vis
        val startX=if(horizontalAnchor<.25f)-w/2f else if(horizontalAnchor>.75f)width+w/2f else rest
        val cx=lerp(startX,rest,travel)
        val thinY=if(horizontalVerticalAnchor<.25f)dp(7.5f) else if(horizontalVerticalAnchor>.75f)height-dp(7.5f) else dp(40f)
        val cy=lerp(thinY,dp(40f),expansion)
        val left=(cx-w/2f-dp(10f)*strength*max(-elastic,0f)*vis).coerceAtLeast(if(vis>.99f)0f else -width.toFloat())
        val right=(cx+w/2f+dp(10f)*strength*max(elastic,0f)*vis).coerceAtMost(if(vis>.99f)width.toFloat() else width*2f)
        shape.set(left,cy-h/2f,right,cy+h/2f)
        if(palette.portraitLandscape)ClassicLandscapeGeometry.shape(shape,d,height.toFloat(),progress,expansion,vis,stretch,holdSqueeze,horizontalVerticalAnchor,palette.compactSize)
        val actualH=shape.height()
        val actualY=shape.centerY()
        val radius=actualH/2f
        val glowPulse=(abs(elastic)*.52f+abs(shapeVelocity)*.08f+edgePulse*.35f).coerceIn(0f,1f)
        edgeGlow.halo(c,shape,radius,true,vis,expansion,progress,glowPulse)
        val opacity=(vis*255).toInt()
        val shader=backgroundShader
        val oldX=loc[0];val oldY=loc[1];getLocationOnScreen(loc)
        if(oldX!=loc[0] || oldY!=loc[1])backdropDirty=true
        if(backdropDirty){
            matrix.setScale(1f/scale,1f/scaleY);matrix.postTranslate(crop.left-loc[0].toFloat(),crop.top-loc[1].toFloat());rawShader?.setLocalMatrix(matrix)
            matrix.setScale(1f/blurScaleX,1f/blurScaleY);matrix.postTranslate(crop.left-loc[0].toFloat(),crop.top-loc[1].toFloat());shader?.setLocalMatrix(matrix);backdropDirty=false
        }
        clip.reset();clip.addRoundRect(shape,radius,radius,Path.Direction.CW)
        val wave=liquid.makeHorizontal(shape,progress,motionStyle)
        val fill=if(expansion<.22f){
            thinFill.reset()
            if(progress>0f){fillBounds.set(shape.left,shape.top,shape.left+shape.width()*progress,shape.bottom)
                val cap=min(actualH*.5f,fillBounds.width()*.5f)*.60f*(1f-expansion/.22f);thinFill.addRoundRect(fillBounds,cap,cap,Path.Direction.CW)}
            thinFill
        }else wave
        val saved=c.save();c.clipPath(clip)
        val optical=drawHudMaterial(c,radius,opacity)
        p.color=GlassMaterial.hudFill(palette,opacity,optical);c.drawPath(fill,p)
        if(expansion>.35f){
            liquid.horizontalParticles(c,shape,progress,motionStyle,vis*expansion)
            val iconReveal=((expansion-.35f)/.65f).coerceIn(0f,1f)
            val ia=(opacity*iconReveal*iconReveal*(3f-2f*iconReveal)).toInt()
            val ix=if(palette.portraitLandscape)shape.left+shape.width()*.19f else shape.left+actualH*.54f
            val iconScale=dp(.84f)*(actualH/dp(58f)).coerceIn(.4f,1f)*if(palette.portraitLandscape)expansion else 1f
            val light=VolumePalette.icon(palette,Color.argb(ia,242,242,245))
            val dark=VolumePalette.filledIcon(palette,ia)
            val e=c.save();c.clipOutPath(fill);speaker.draw(c,ix,actualY,iconScale,level,light,audioGlyph);c.restoreToCount(e)
            val f=c.save();c.clipPath(fill);speaker.draw(c,ix,actualY,iconScale,level,dark,audioGlyph);c.restoreToCount(f)
        }
        if(expansion>.72f)drawPercentage(c,fill,shape.right-dp(25f),actualY,(opacity*((expansion-.72f)/.28f).coerceIn(0f,1f)).toInt())
        drawPressDepth(c,vis)
        c.restoreToCount(saved)
        GlassMaterial.hudEdge(c,p,shape,radius,opacity,d,palette,expansion)
        edgeGlow.rim(c,shape,radius,true,vis,expansion,progress,glowPulse);lastShape.set(shape)
        drawVolumeTitle(c,expansion,vis)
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
                val compactHit=compactMode && if(horizontalBar)
                    e.x>=shape.left-dp(10f) && e.x<=shape.right+dp(10f) && abs(e.y-shape.centerY())<=dp(24f)
                else e.y>=shape.top-dp(10f) && e.y<=shape.bottom+dp(10f) && abs(e.x-shape.centerX())<=dp(24f)
                if(!shape.contains(e.x,e.y) && !compactHit)return false
                val wasCompact=compactMode
                dragging=true;compactTouch=wasCompact;presses=0;edgePulseTarget=0f;edgeUntil=0L
                onExpandedByTouch?.invoke();removeCallbacks(compact)
                if(!wasCompact || !palette.holdExpand){compactMode=false;expandTarget=1f;if(wasCompact)titleVisible=true}
                hasDragged=false;downX=e.x;downY=e.y;downLevel=target;lastDragFraction=target;longFired=false
                removeCallbacks(longPress);removeCallbacks(openAfterHaptic);removeCallbacks(expandThin)
                if(wasCompact){if(palette.holdExpand)postDelayed(expandThin,220L)} else postDelayed(longPress,430L)
                start(); return true
            }
            MotionEvent.ACTION_MOVE -> {
                if(dragging) {
                    if((if(horizontalBar)abs(e.x-downX) else abs(e.y-downY))>dp(6f) || (if(horizontalBar)abs(e.y-downY) else abs(e.x-downX))>dp(12f)) { hasDragged=true; removeCallbacks(longPress);removeCallbacks(expandThin);compactMode=false;expandTarget=1f;if(compactTouch)titleVisible=true }
                    if(hasDragged) {
                        val travel=dp(if(palette.compactSize)156f else 170f)
                        val raw=downLevel+if(horizontalBar)(e.x-downX)/travel else (downY-e.y)/travel
                        val next=raw.coerceIn(0f,1f)
                        val delta=next-lastDragFraction;lastDragFraction=next
                        when {
                            raw>1f -> stretchTarget=(1f-exp(-(raw-1f)*4f))
                            raw<0f -> stretchTarget=-(1f-exp(raw*4f))
                            abs(delta)>.001f -> stretchTarget=sign(delta)*(.22f+abs(delta)*7f).coerceAtMost(.85f)
                        }
                        if(abs(delta)>.001f || raw !in 0f..1f)stretchUntil=SystemClock.uptimeMillis()+110L
                        // The setter/readback updates target; the display spring is
                        // never assigned a new level directly by a touch event.
                        adjust(next);start();invalidate()
                    }
                    return true
                }
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress);removeCallbacks(expandThin)
                if(compactTouch && !hasDragged && e.actionMasked==MotionEvent.ACTION_UP && !palette.holdExpand){compactMode=false;expandTarget=1f;titleVisible=true;start()}
                compactTouch=false
                if(longFired) {
                    longFired=false
                    if(e.actionMasked==MotionEvent.ACTION_CANCEL){removeCallbacks(openAfterHaptic);holdTarget=0f;start()}
                    onAdjustmentFinished?.invoke()
                    return true
                }
                if(dragging) {
                    dragging=false; stretchTarget=0f; stretchUntil=0L; start()
                    
                    if(hasDragged && e.actionMasked==MotionEvent.ACTION_UP) { shrinkToEdge();onAdjustmentFinished?.invoke() }
                    else if(!hasDragged && e.actionMasked==MotionEvent.ACTION_UP) {performClick();onAdjustmentFinished?.invoke()}
                    else if(e.actionMasked==MotionEvent.ACTION_CANCEL)onAdjustmentFinished?.invoke()
                    return true
                }
            }
        }
        return false
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}
