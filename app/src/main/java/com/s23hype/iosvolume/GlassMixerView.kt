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
    private val cyan:Boolean, private val activity:()->Unit, private val close:()->Unit, private var motionStyle:Int=1, primaryStream:Int=AudioManager.STREAM_MUSIC, appSettings:VolumeSettings=VolumeSettings()
):android.widget.FrameLayout(context) {
    private val d=resources.displayMetrics.density
    private fun dp(v:Float)=v*d
    private val names=arrayOf(if(VolumeRoute.isCall(primaryStream))"Call" else "Media","Ringtone","Alarm","Notifications","System")
    private val streams=intArrayOf(primaryStream,AudioManager.STREAM_RING,AudioManager.STREAM_ALARM,AudioManager.STREAM_NOTIFICATION,AudioManager.STREAM_SYSTEM)
    private val levels=FloatArray(streams.size)
    private val maxima=IntArray(streams.size)
    private val minima=IntArray(streams.size)
    private val rows=Array(streams.size){RectF()}
    private val tracks=Array(streams.size){RectF()}
    private val box=RectF()
    private val drawBox=RectF()
    private val drawRow=RectF()
    private val drawTrack=RectF()
    private val tile=RectF()
    private val modeRow=RectF()
    private val modeCells=Array(3){RectF()}
    private val modeDraw=RectF()
    private val iconPath=Path()
    private var ringerMode=AudioManager.RINGER_MODE_NORMAL
    private val modeValues=intArrayOf(AudioManager.RINGER_MODE_NORMAL,AudioManager.RINGER_MODE_VIBRATE,AudioManager.RINGER_MODE_SILENT)
    private val modeNames=arrayOf("Sound","Vibrate","Silent")
    private var modePress=-1
    private var modePosition=0f
    private var modeTarget=0f
    private var modeVelocity=0f
    private var modeAnimating=false
    private var modeInitialized=false
    private var modeDragging=false
    private var modeDownX=0f
    private var modeDownY=0f
    private var modeFrame=0L
    private val modeStep=object:Runnable {
        override fun run() {
            if(disposed){modeAnimating=false;return}
            val now=System.nanoTime()
            val elapsed=if(modeFrame==0L) 1f/120f else ((now-modeFrame)/1e9f).coerceIn(.001f,.06f)
            modeFrame=now
            val steps=ceil(elapsed*120f).toInt().coerceIn(1,8)
            val dt=elapsed/steps
            repeat(steps) {
                modeVelocity += ((modeTarget-modePosition)*320f-modeVelocity*30f)*dt
                modePosition += modeVelocity*dt
            }
            if(abs(modeTarget-modePosition)<.002f && abs(modeVelocity)<.02f) {
                modePosition=modeTarget;modeVelocity=0f;modeAnimating=false
            }
            postInvalidateOnAnimation()
            if(modeAnimating)postOnAnimation(this)
        }
    }
    private fun moveSelection(index:Int, immediate:Boolean=false) {
        modeTarget=index.coerceIn(0,2).toFloat()
        if(immediate) {
            removeCallbacks(modeStep);modePosition=modeTarget;modeVelocity=0f;modeAnimating=false
            invalidate()
        } else if(!modeAnimating) {
            modeAnimating=true;modeFrame=0L;postOnAnimation(modeStep)
        }
    }
    private fun selectMode(index:Int) {
        if(index !in modeValues.indices)return
        try { audio.ringerMode=modeValues[index] }
        catch(e:Throwable){android.util.Log.w("iOSVolume","Sound mode rejected",e)}
        refreshLevels(true)
        moveSelection(modeValues.indexOf(ringerMode).coerceAtLeast(0))
    }
    private val borderColors=intArrayOf(0x88ffffff.toInt(),0x22777780,0x55444450,0x77ffffff)
    private val borderStops=floatArrayOf(0f,.24f,.76f,1f)
    private val drawn=FloatArray(streams.size)
    private val liquid=Array(4){LiquidFill()}
    private val stretch=FloatArray(5)
    private val stretchVelocity=FloatArray(5)
    private val stretchTarget=FloatArray(5)
    private val stretchUntil=LongArray(5)
    private var lastTouchFraction=Float.NaN
    private fun stretchPulse(i:Int, amount:Float) {
        stretchTarget[i]=amount.coerceIn(-1f,1f)
        stretchUntil[i]=android.os.SystemClock.uptimeMillis()+115L
        animateLevels()
    }
    private var levelFrame=0L
    fun setMotion(style:Int){motionStyle=style;invalidate()}
    private val lastBounds=Array(streams.size+1){RectF()}
    private var shaderDirty=true
    private var animationOffset=0f
    private var firstLevels=true
    private var levelAnimating=false
    private val levelStep=object:Runnable {
        override fun run() {
            if(disposed){levelAnimating=false;return}
            var moving=false
            val now=System.nanoTime()
            val dt=if(levelFrame==0L)1f/120f else ((now-levelFrame)/1e9f).coerceIn(.004f,.06f)
            levelFrame=now
            val clock=android.os.SystemClock.uptimeMillis()
            val steps=ceil(dt*120f).toInt().coerceIn(1,8)
            val step=dt/steps
            for(i in levels.indices) {
                if(clock>=stretchUntil[i])stretchTarget[i]=0f
                repeat(steps) {
                    stretchVelocity[i]+=((stretchTarget[i]-stretch[i])*390f-stretchVelocity[i]*28f)*step
                    stretch[i]+=stretchVelocity[i]*step
                }
                if(abs(stretch[i]-stretchTarget[i])>.002f || abs(stretchVelocity[i])>.02f || stretchTarget[i]!=0f) moving=true
                else {stretch[i]=0f;stretchVelocity[i]=0f}
                val delta=levels[i]-drawn[i]
                if(abs(delta)>.001f){drawn[i]+=delta*(1f-exp(-dt*18f));moving=true}else drawn[i]=levels[i]
                if(i<4 && liquid[i].advance(drawn[i],dt))moving=true
            }
            invalidate()
            if(moving)postOnAnimation(this)else levelAnimating=false
        }
    }
    private fun animateLevels() { if(!levelAnimating){levelAnimating=true;levelFrame=0L;postOnAnimation(levelStep)} }
    private val path=Path()
    private val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text=Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL) }
    private val loc=IntArray(2)
    private val matrix=Matrix()
    private var backdrop:BitmapShader?=null
    private var blurredBackdrop:BitmapShader?=null
    private val blendLens=runCatching{RuntimeShader("""
        uniform shader rawImage;
        uniform shader softImage;
        uniform float amount;
        half4 main(float2 p){return mix(rawImage.eval(p),softImage.eval(p),half(amount));}
    """.trimIndent())}.getOrNull()
    private var blurReadyAt=0L
    private var blurReadyBlend=0f
    private val capsuleLensStyle=LiquidGlassStyle(refraction=1.10f,reflection=.35f,rim=.35f,shadow=1.15f)
    private val capsuleRimColors=intArrayOf(0x99ffffff.toInt(),0x73000000,0x80000000.toInt(),0x99ffffff.toInt())
    private val capsuleRimStops=floatArrayOf(0f,.19f,.80f,1f)
    private var capsuleRim:LinearGradient?=null
    private val panelLens=runCatching { LiquidGlassShader.create() }.getOrNull()
    private val lensStyle=LiquidGlassStyle(refraction=.88f,reflection=.68f,rim=.64f,shadow=.95f)
    private val lensRadii=FloatArray(4)
    private val lensBounds=RectF()
    private var lensFailed=false
    private val glossColors=intArrayOf(0x28ffffff,0x07ffffff,0x00000000,0x11000000)
    private val glossStops=floatArrayOf(0f,.23f,.69f,1f)
    private val edgeColors=intArrayOf(0xbfffffff.toInt(),0x448c969f,0x44555c66,0x99ffffff.toInt())
    private val edgeStops=floatArrayOf(0f,.27f,.74f,1f)
    private var gloss:LinearGradient?=null
    private var edge:LinearGradient?=null
    private var transformScale=1f
    private var transformPivotX=0f
    private var transformPivotY=0f
    private var crop=Rect()
    private var sx=1f
    private var sy=1f
    private var progress=0f
    private val originCapsule=RectF()
    private var originVolume=0f
    private var originSet=false
    private var corner=0f
    private val originPath=Path()
    private val morphRect=RectF()
    private fun mix(a:Float,b:Float,t:Float)=a+(b-a)*t
    fun setOrigin(rect:RectF,volume:Float){originCapsule.set(rect);originVolume=volume.coerceIn(0f,1f);originSet=!rect.isEmpty;glassSurface.invalidate();invalidate()}
    private var active=-1
    private var lastWritten=-1
    private var animator:ValueAnimator?=null
    private var disposed=false
    private var failed=false
    private val glyph=SpeakerGlyph()
    private var appEnabled=appSettings.appVolume
    private val appPage=AppVolumePage(this,audio,activity,right).apply{configure(appSettings.appVolume,appSettings.appPackages,appSettings.motion)}
    private var appsOpen=false
    private var pageBlend=0f
    private var pageAnimator:ValueAnimator?=null
    private val tabs=RectF()
    private var tabPressed=false
    fun setAppSettings(settings:VolumeSettings){
        appEnabled=settings.appVolume;appPage.configure(appEnabled,settings.appPackages,settings.motion)
        if(!appEnabled && appsOpen)switchPage(false)
        invalidate()
    }
    private fun switchPage(on:Boolean){
        appsOpen=on;appPage.show(on);active=-1;modePress=-1;modeDragging=false
        pageAnimator?.cancel();pageAnimator=ValueAnimator.ofFloat(pageBlend,if(on)1f else 0f).apply{
            duration=360L;interpolator=android.view.animation.PathInterpolator(.25f,.1f,.25f,1f)
            addUpdateListener{pageBlend=it.animatedValue as Float;postInvalidateOnAnimation()};start()
        }
    }
    private fun drawTabs(c:Canvas,alpha:Float){
        val a=(alpha*255).toInt().coerceIn(0,255)
        val half=tabs.width()/2;val center=tabs.left+half*(.5f+pageBlend)
        p.style=Paint.Style.FILL;p.color=Color.argb((a*.22f).toInt(),245,247,255)
        c.drawRoundRect(center-half/2,tabs.top,center+half/2,tabs.bottom,dp(14f),dp(14f),p)
        text.textAlign=Paint.Align.CENTER;text.textSize=dp(12f);text.color=Color.argb(a,250,250,250)
        c.drawText("System",tabs.left+half*.5f,tabs.centerY()+dp(4f),text)
        c.drawText("Apps",tabs.left+half*1.5f,tabs.centerY()+dp(4f),text)
    }
    private var lastRead=0L
    // Separate hardware layer: the expensive optical shader is cached until a new
    // capture or panel transition. Slider and mode animation never invalidates it.
    private val glassSurface=object:View(context) {
        override fun onDraw(canvas:Canvas) { drawBackdrop(canvas) }
    }
    init {
        clipChildren=false;clipToPadding=false
        glassSurface.setLayerType(View.LAYER_TYPE_HARDWARE,null)
        glassSurface.importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(glassSurface,android.widget.FrameLayout.LayoutParams(-1,-1))
        isClickable=true; updateDescription()
        runCatching { View::class.java.getMethod("setRequestedFrameRate",Float::class.javaPrimitiveType).invoke(this,120f) }
        for(i in streams.indices) {
            maxima[i]=runCatching { audio.getStreamMaxVolume(streams[i]) }.getOrDefault(1).coerceAtLeast(1)
            minima[i]=runCatching { audio.getStreamMinVolume(streams[i]) }.getOrDefault(0).coerceIn(0,maxima[i])
        }
        refreshLevels(true)
    }
    private fun updateDescription(){
        contentDescription="Sound mixer: "+names.joinToString(", ")
    }
    fun setPrimaryStream(stream:Int){
        if(!VolumeRoute.supported(stream) || streams[0]==stream)return
        val max=runCatching{audio.getStreamMaxVolume(stream)}.getOrDefault(0)
        if(max<=0)return
        if(active==0)active=-1
        lastWritten=-1;lastTouchFraction=Float.NaN
        streams[0]=stream
        names[0]=if(VolumeRoute.isCall(stream))"Call" else "Media"
        maxima[0]=max
        minima[0]=runCatching{audio.getStreamMinVolume(stream)}.getOrDefault(if(VolumeRoute.isCall(stream))1 else 0).coerceIn(0,max)
        val level=runCatching{audio.getStreamVolume(stream)}.getOrDefault(minima[0]).toFloat()/max
        levels[0]=level;drawn[0]=level;liquid[0].reset(level)
        stretch[0]=0f;stretchVelocity[0]=0f;stretchTarget[0]=0f;stretchUntil[0]=0L
        updateDescription();invalidate()
    }
    fun refreshLevels(force:Boolean=false) {
        val now=android.os.SystemClock.uptimeMillis()
        if(disposed || (!force && now-lastRead<64L)) return
        lastRead=now
        if(appsOpen)appPage.refresh()
        var dirty=false
        val mode=runCatching { audio.ringerMode }.getOrDefault(ringerMode)
        if(mode!=ringerMode){ringerMode=mode;dirty=true}
        if(!modeInitialized) {
            moveSelection(modeValues.indexOf(ringerMode).coerceAtLeast(0),true);modeInitialized=true
        } else if(!modeDragging) {
            val selected=modeValues.indexOf(ringerMode).coerceAtLeast(0)
            if(abs(modeTarget-selected)>.001f)moveSelection(selected)
        }
        for(i in streams.indices) {
            if(i==active) continue
            val n=runCatching { audio.getStreamVolume(streams[i]) }.getOrDefault((levels[i]*maxima[i]).roundToInt()).toFloat()/maxima[i]
            if(abs(n-levels[i])>.001f) {
                if(!firstLevels)stretchPulse(i,((n-levels[i])*7f).coerceIn(-1f,1f))
                levels[i]=n.coerceIn(0f,1f); dirty=true
            }
        }
        if(firstLevels){levels.copyInto(drawn);for(i in 0..3)liquid[i].reset(drawn[i]);firstLevels=false}
        if(dirty) animateLevels()
    }
    fun setBackdrop(bitmap:Bitmap,rect:Rect,x:Float,y:Float,blurred:Bitmap?=null) {
        if(disposed) return
        backdrop=BitmapShader(bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply { setFilterMode(BitmapShader.FILTER_MODE_LINEAR) }
        if(blurred!=null && blurredBackdrop==null)blurReadyAt=android.os.SystemClock.uptimeMillis()
        blurredBackdrop=blurred?.let{BitmapShader(it,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply{setFilterMode(BitmapShader.FILTER_MODE_LINEAR)}}
        crop.set(rect); sx=x; sy=y; shaderDirty=true
        glassSurface.postInvalidateOnAnimation()
    }
    fun open() { animateTo(1f,620L,true,null) }
    fun closeAnimated(done:()->Unit) { active=-1;if(appsOpen)switchPage(false); animateTo(0f,520L,false,done) }
    private fun animateTo(to:Float,ms:Long,opening:Boolean,done:(()->Unit)?) {
        animator?.removeAllListeners(); animator?.cancel()
        animator=ValueAnimator.ofFloat(progress,to).apply {
            duration=ms
            interpolator=if(opening) android.view.animation.PathInterpolator(.22f,.65f,.24f,1f) else android.view.animation.PathInterpolator(.30f,.0f,.25f,1f)
            addUpdateListener { progress=it.animatedValue as Float; glassSurface.postInvalidateOnAnimation(); postInvalidateOnAnimation() }
            if(done!=null) addListener(object:android.animation.AnimatorListenerAdapter(){
                override fun onAnimationEnd(animation:android.animation.Animator) { if(!disposed) done() }
            })
            start()
        }
    }
    fun dispose() {
        disposed=true;appPage.dispose();pageAnimator?.cancel(); animator?.removeAllListeners(); animator?.cancel(); animator=null
        removeCallbacks(levelStep); removeCallbacks(modeStep); levelAnimating=false; modeAnimating=false; backdrop=null;blurredBackdrop=null
        glassSurface.setLayerType(View.LAYER_TYPE_NONE,null)
    }
    private fun calculateLayout() {
        val pad=dp(7f)
        box.set(pad,pad,width-pad,height-pad)
        val inner=dp(12f)
        val gap=dp(9f)
        val left=box.left+inner
        val right=box.right-inner
        tabs.set(box.left+inner,box.top+dp(8f),box.right-inner,box.top+dp(34f))
        val top=box.top+inner+(if(appEnabled)dp(30f) else 0f)
        val bottom=box.bottom-inner
        val modeH=dp(53f)
        val systemH=dp(42f)
        val sliderBottom=bottom-modeH-systemH-gap*2
        val w=(right-left-gap*3)/4f
        for(i in 0..3) {
            val x=left+(if(this.right)3-i else i)*(w+gap)
            rows[i].set(x,top,x+w,sliderBottom)
            tracks[i].set(rows[i])
        }
        rows[4].set(left,sliderBottom+gap,right,sliderBottom+gap+systemH)
        tracks[4].set(left+dp(39f),rows[4].top+dp(23f),right-dp(4f),rows[4].bottom-dp(4f))
        modeRow.set(left,rows[4].bottom+gap,right,bottom)
        val cellW=modeRow.width()/3f
        for(i in 0..2) {
            val x=modeRow.left+i*cellW
            modeCells[i].set(x,modeRow.top,x+cellW,modeRow.bottom)
        }
    }
    private fun glass(c:Canvas,r:RectF,rad:Float,index:Int,tint:Int,opacity:Int) {
        p.style=Paint.Style.FILL;p.shader=null
        if(index==0) {
            val raw=backdrop
            val soft=blurredBackdrop
            val t=progress.coerceIn(0f,1f)
            val eased=t*t*(3f-2f*t)
            val source:Shader?=if(raw!=null && soft!=null && blendLens!=null){
                blendLens.setInputShader("rawImage",raw);blendLens.setInputShader("softImage",soft)
                blendLens.setFloatUniform("amount",eased*blurReadyBlend);blendLens
            }else raw ?: soft
            val lens=panelLens
            val moved=lensBounds!=r
            if(moved || gloss==null) {
                gloss=LinearGradient(r.left,r.top,r.left,r.bottom,glossColors,glossStops,Shader.TileMode.CLAMP)
                edge=LinearGradient(r.left,r.top,r.right,r.bottom,edgeColors,edgeStops,Shader.TileMode.CLAMP)
                capsuleRim=LinearGradient(r.left,r.top,r.right,r.bottom,capsuleRimColors,capsuleRimStops,Shader.TileMode.CLAMP)
            }
            var sampled=false
            if(source!=null && lens!=null && !lensFailed && c.isHardwareAccelerated) {
                try {
                    if(moved || shaderDirty) {
                        lensRadii.fill(rad)
                        LiquidGlassShader.update(lens,r.left,r.top,r.width(),r.height(),lensRadii,
                            Color.argb(mix(48f,43f,eased).toInt(),mix(40f,30f,eased).toInt(),mix(40f,35f,eased).toInt(),42),
                            LiquidGlassStyle(refraction=mix(1.10f,.88f,eased),reflection=mix(.35f,.68f,eased),rim=mix(.35f,.64f,eased),shadow=mix(1.15f,.95f,eased)),d)
                        lens.setInputShader("image",source)
                    }
                    p.color=Color.WHITE;p.shader=lens;p.alpha=opacity
                    c.drawRoundRect(r,rad,rad,p);sampled=true
                } catch(e:Throwable){lensFailed=true;android.util.Log.w("iOSVolume","Panel lens unavailable",e)}
                finally{p.shader=null}
            }
            if(!sampled) {
                // Use the continuous blur itself if refraction cannot initialize.
                if(source!=null){
                    p.color=Color.WHITE;p.shader=source;p.alpha=opacity
                    c.drawRoundRect(r,rad,rad,p);p.shader=null
                    p.color=Color.argb((opacity*.20f).toInt(),30,35,43)
                } else p.color=Color.argb((opacity*.78f).toInt(),55,60,69)
                c.drawRoundRect(r,rad,rad,p)
            }
            // A restrained contrast veil, not the previous nearly black slab.
            p.color=Color.argb((opacity*.13f*eased).toInt(),20,25,34)
            c.drawRoundRect(r,rad,rad,p)
            p.color=Color.WHITE;p.shader=gloss;p.alpha=(opacity*eased).toInt()
            c.drawRoundRect(r,rad,rad,p);p.shader=null
            p.style=Paint.Style.STROKE;p.strokeWidth=dp(.85f)
            p.color=Color.WHITE;p.shader=capsuleRim;p.alpha=(opacity*(1f-eased)).toInt()
            c.drawRoundRect(r,rad,rad,p)
            p.color=Color.WHITE;p.shader=edge;p.alpha=(opacity*eased).toInt()
            c.drawRoundRect(r,rad,rad,p);p.shader=null;p.style=Paint.Style.FILL
            lensBounds.set(r)
        } else {
            // All controls sit on the same optical surface. No repeated backdrop copies.
            p.color=Color.argb((opacity*.16f).toInt(),245,248,255)
            c.drawRoundRect(r,rad,rad,p)
            p.color=Color.argb((opacity*.14f).toInt(),23,28,39)
            c.drawRoundRect(r,rad,rad,p)
            p.style=Paint.Style.STROKE;p.strokeWidth=dp(.55f)
            p.color=Color.argb((opacity*.36f).toInt(),235,240,250)
            c.drawRoundRect(r,rad,rad,p);p.style=Paint.Style.FILL
        }
    }
    private fun prepareGeometry() {
        calculateLayout()
        val t=progress.coerceIn(0f,1f)
        animationOffset=0f;transformScale=1f;transformPivotX=0f;transformPivotY=0f
        val source=if(originSet)originCapsule else rows[0]
        drawBox.set(mix(source.left,box.left,t),mix(source.top,box.top,t),
            mix(source.right,box.right,t),mix(source.bottom,box.bottom,t))
        corner=mix(source.width()*.5f,dp(29f),t).coerceAtMost(min(drawBox.width(),drawBox.height())*.5f)
    }
    private fun drawBackdrop(c:Canvas) {
        if(disposed || width<dp(120f) || height<dp(200f))return
        prepareGeometry()
        if(backdrop!=null) {
            getLocationOnScreen(loc)
            matrix.setScale(1f/sx,1f/sy)
            matrix.postTranslate(crop.left-loc[0].toFloat(),crop.top-loc[1].toFloat())
            backdrop?.setLocalMatrix(matrix);blurredBackdrop?.setLocalMatrix(matrix)
            shaderDirty=true
        }
        val a=progress.coerceIn(0f,1f)
        blurReadyBlend=if(blurredBackdrop!=null)((android.os.SystemClock.uptimeMillis()-blurReadyAt)/160f).coerceIn(0f,1f)else 0f
        glass(c,drawBox,corner,0,Color.argb(175,25,26,33),255)
        if(blurredBackdrop!=null && blurReadyBlend<1f)glassSurface.postInvalidateOnAnimation()
        shaderDirty=false
    }
    override fun dispatchDraw(c:Canvas) {
        super.dispatchDraw(c)
        if(disposed || width<dp(120f) || height<dp(200f)) return
        prepareGeometry()
        val a=progress.coerceIn(0f,1f)
        val transform=c.save()
        val outer=c.save()
        path.reset();path.addRoundRect(drawBox,corner,corner,Path.Direction.CW)
        c.clipPath(path)
        val blend=pageBlend*((a-.65f)/.35f).coerceIn(0f,1f)
        if(blend<.999f){
        val layer=if(blend>.001f)c.saveLayerAlpha(box,(255*(1f-blend)).toInt())else -1
        for(i in rows.indices) {
            val order=i
            val reveal=((a-.14f-order*.06f)/(.78f-order*.06f)).coerceIn(0f,1f)
            val appear=if(i==0)1f else reveal*reveal*(3f-2f*reveal)
            if(appear<.01f)continue
            val source=if(originSet)originCapsule else rows[0]
            if(i==0) {
                drawRow.set(mix(source.left,rows[i].left,a),mix(source.top,rows[i].top,a),
                    mix(source.right,rows[i].right,a),mix(source.bottom,rows[i].bottom,a))
                drawTrack.set(drawRow)
            } else {
                val offset=(if(right)1f else -1f)*dp(8f)*(1f-appear)
                val rise=dp(6f)*(1f-appear)
                drawRow.set(rows[i]);drawRow.offset(offset,rise)
                drawTrack.set(tracks[i]);drawTrack.offset(offset,rise)
            }
            val r=drawRow;val tr=drawTrack
            val elastic=stretch[i].coerceIn(-1.1f,1.1f)*a
            if(i<4) {
                // Anchor opposite cap, preserve real pill geometry and icon alignment.
                r.top-=dp(9f)*max(elastic,0f)
                r.bottom+=dp(8f)*max(-elastic,0f)
                r.inset(dp(1.4f)*abs(elastic),0f)
            } else {
                tr.left-=dp(3f)*max(-elastic,0f)
                tr.right+=dp(3f)*max(elastic,0f)
            }
            val f=if(i==0)mix(originVolume,drawn[i],a).coerceIn(0f,1f) else drawn[i].coerceIn(0f,1f)
            val alpha=(appear*255).toInt()
            if(i<4) {
                val rad=r.width()*.5f
                // Same capsule treatment as the original volume panel: clear lens,
                // straight fill boundary, rounded ends and a bottom anchored symbol.
                val fillTop=r.bottom-r.height()*f
                val fillPath=liquid[i].make(r,f,motionStyle)
                val clipped=c.save()
                path.reset();path.addRoundRect(r,rad,rad,Path.Direction.CW);c.clipPath(path)
                if(f<.999f){
                    val empty=c.save();c.clipOutPath(fillPath)
                    glass(c,r,rad,i+1,Color.argb(75,30,31,37),if(i==0)(alpha*a).toInt() else alpha)
                    c.restoreToCount(empty)
                }
                p.color=Color.argb(alpha,250,250,248)
                c.drawPath(fillPath,p)
                liquid[i].particles(c,r,f,motionStyle,appear)
                c.restoreToCount(clipped)
                p.style=Paint.Style.STROKE;p.strokeWidth=dp(.6f);p.color=Color.argb((appear*75*(if(i==0)a else 1f)).toInt(),225,225,230)
                c.drawRoundRect(r,rad,rad,p);p.style=Paint.Style.FILL
                val iy=if(i==0)mix(r.bottom-r.height()*.19f,r.bottom-r.width()*.49f,a) else r.bottom-r.width()*.49f
                // Draw the symbol in both clipped regions for correct contrast at any volume.
                val save=c.save();path.reset();path.addRoundRect(r,rad,rad,Path.Direction.CW);c.clipPath(path)
                if(f<.999f){val top=c.save();c.clipOutPath(fillPath)
                    drawIcon(c,i,r.centerX(),iy,if(i==0 && cyan)Color.argb(alpha,0,185,215) else Color.argb(alpha,242,242,245),if(i==0)mix(.84f/.72f,1f,a) else 1f);c.restoreToCount(top)}
                if(f>.001f){val low=c.save();c.clipPath(fillPath)
                    drawIcon(c,i,r.centerX(),iy,if(i==0 && cyan)Color.argb(alpha,0,185,215) else Color.argb(alpha,72,72,77),if(i==0)mix(.84f/.72f,1f,a) else 1f);c.restoreToCount(low)}
                c.restoreToCount(save)
            } else {
                // No separate card around System; the icon, label and track sit on the parent glass.
                drawIcon(c,4,r.left+dp(17f),r.centerY(),Color.argb(alpha,240,240,243),.95f)
                text.textAlign=Paint.Align.LEFT;text.textSize=dp(12f);text.color=Color.argb(alpha,245,245,247)
                c.drawText("System",tr.left,r.top+dp(18f),text)
                p.color=Color.argb((appear*95).toInt(),22,26,36);c.drawRoundRect(tr,tr.height()/2,tr.height()/2,p)
                val clipped=c.save();path.reset();path.addRoundRect(tr,tr.height()/2,tr.height()/2,Path.Direction.CW);c.clipPath(path)
                p.color=Color.argb(alpha,250,250,248);c.drawRect(tr.left,tr.top,tr.left+tr.width()*f,tr.bottom,p)
                c.restoreToCount(clipped)
            }
        }
        // One moving circular selection; no separate tiles and no visible slider track.
        val modeReveal=((a-.43f)/.57f).coerceIn(0f,1f)
        val modeAlpha=modeReveal*modeReveal*(3f-2f*modeReveal)
        val selectX=modeCells[0].centerX()+modePosition.coerceIn(-.06f,2.06f)*modeCells[0].width()+animationOffset
        val iconY=modeRow.top+dp(17f)
        val circleR=dp(16f).coerceAtMost(modeCells[0].width()*.37f)
        p.style=Paint.Style.FILL; p.shader=null
        p.color=Color.argb((modeAlpha*229).toInt(),248,248,250)
        c.drawCircle(selectX,iconY,circleR,p)
        p.style=Paint.Style.STROKE;p.strokeWidth=dp(.65f);p.color=Color.argb((modeAlpha*100).toInt(),255,255,255)
        c.drawCircle(selectX,iconY,circleR,p);p.style=Paint.Style.FILL
        for(i in modeCells.indices) {
            val x=modeCells[i].centerX()+animationOffset
            // Draw both contrast colors, clipped to the actual moving highlight.
            val light=Color.argb((modeAlpha*245).toInt(),246,246,250)
            val dark=Color.argb((modeAlpha*255).toInt(),38,39,44)
            drawIcon(c,5+i,x,iconY,light,.84f)
            val saved=c.save()
            path.reset();path.addCircle(selectX,iconY,circleR,Path.Direction.CW);c.clipPath(path)
            drawIcon(c,5+i,x,iconY,dark,.84f);c.restoreToCount(saved)
            text.textAlign=Paint.Align.CENTER;text.textSize=dp(11f)
            text.color=Color.argb((modeAlpha*(if(ringerMode==modeValues[i]) 255 else 190)).toInt(),248,248,250)
            c.drawText(modeNames[i],x,modeRow.bottom-dp(4f),text)
        }
        if(layer>=0)c.restoreToCount(layer)
        }
        if(blend>.001f)appPage.draw(c,box,blend)
        if(appEnabled && a>.55f)drawTabs(c,((a-.55f)/.45f).coerceIn(0f,1f))
        c.restoreToCount(outer)
        c.restoreToCount(transform)
    }
    private var audioGlyph=AudioGlyph.SPEAKER
    fun setAudioGlyph(icon:AudioGlyph){if(audioGlyph!=icon){audioGlyph=icon;invalidate()}}
    private fun drawIcon(c:Canvas,i:Int,x:Float,y:Float,color:Int,scale:Float=1f) {
        if(i==0){glyph.draw(c,x,y,dp(.72f)*scale,drawn[0],color,audioGlyph);return}
        val save=c.save();c.translate(x,y);c.scale(d*scale,d*scale)
        p.color=color;p.style=Paint.Style.FILL;p.strokeCap=Paint.Cap.ROUND;p.strokeJoin=Paint.Join.ROUND
        iconPath.reset()
        when(i) {
            1,5,7 -> {
                if(i==7){val cut=c.save();c.rotate(43f);c.clipOutRect(-1.9f,-15f,1.9f,15f);c.rotate(-43f);drawBell(c);c.restoreToCount(cut);p.style=Paint.Style.STROKE;p.strokeWidth=2.1f;c.drawLine(-8f,-9f,8f,9f,p)}
                else drawBell(c)
            }
            2 -> {
                p.style=Paint.Style.STROKE;p.strokeWidth=1.9f
                c.drawCircle(0f,0f,7f,p);c.drawLine(0f,-4.1f,0f,0f,p);c.drawLine(0f,0f,3.7f,2f,p)
                c.drawLine(-7f,-6.5f,-4f,-9f,p);c.drawLine(4f,-9f,7f,-6.5f,p)
                c.drawLine(-4.6f,6f,-6f,8.4f,p);c.drawLine(4.6f,6f,6f,8.4f,p)
            }
            3 -> {
                iconPath.addRoundRect(RectF(-9f,-7f,9f,5.5f),4f,4f,Path.Direction.CW)
                iconPath.moveTo(-4f,4f);iconPath.lineTo(-6.5f,9f);iconPath.lineTo(1f,5f);iconPath.close();c.drawPath(iconPath,p)
            }
            4 -> {
                p.style=Paint.Style.STROKE;p.strokeWidth=2f
                for(k in 0..2){val yy=-6f+k*6f;c.drawLine(-8f,yy,8f,yy,p);p.style=Paint.Style.FILL;c.drawCircle(if(k==1)3f else -2f,yy,2.8f,p);p.style=Paint.Style.STROKE}
            }
            6 -> {
                p.style=Paint.Style.STROKE;p.strokeWidth=1.8f;c.drawRoundRect(-4.5f,-8.5f,4.5f,8.5f,2f,2f,p)
                c.drawLine(-8f,-4f,-8f,4f,p);c.drawLine(8f,-4f,8f,4f,p)
            }
        }
        p.style=Paint.Style.FILL;c.restoreToCount(save)
    }
    private fun drawBell(c:Canvas) {
        p.style=Paint.Style.FILL;iconPath.reset()
        iconPath.moveTo(-7.7f,4.8f);iconPath.quadTo(-5.6f,2.6f,-5.6f,-2f)
        iconPath.cubicTo(-5.6f,-8f,5.6f,-8f,5.6f,-2f)
        iconPath.quadTo(5.6f,2.6f,7.7f,4.8f);iconPath.quadTo(8.2f,6f,6.4f,6f)
        iconPath.lineTo(-6.4f,6f);iconPath.quadTo(-8.2f,6f,-7.7f,4.8f);iconPath.close()
        c.drawPath(iconPath,p);c.drawCircle(0f,-7.1f,1.6f,p);c.drawOval(-2.2f,7f,2.2f,9.1f,p)
    }
    private fun adjust(x:Float,y:Float) {
        if(active !in streams.indices)return
        val i=active; val tr=tracks[i]
        if(tr.width()<=0f)return
        val raw=if(i<4) (tr.bottom-y)/tr.height().coerceAtLeast(1f) else (x-tr.left)/tr.width()
        val fraction=raw.coerceIn(0f,1f)
        val delta=if(lastTouchFraction.isNaN())fraction-levels[i] else fraction-lastTouchFraction
        lastTouchFraction=fraction
        val elastic=when {raw>1f -> ((raw-1f)*4f).coerceAtMost(1f);raw<0f -> (raw*4f).coerceAtLeast(-1f);else -> (delta*8f).coerceIn(-.85f,.85f)}
        if(abs(elastic)>.025f)stretchPulse(i,elastic)
        val value=(fraction*maxima[i]).roundToInt().coerceIn(minima[i],maxima[i])
        if(lastWritten==value) return
        lastWritten=value
        try {
            if((levels[i]*maxima[i]).roundToInt()!=value) audio.setStreamVolume(streams[i],value,0)
            levels[i]=audio.getStreamVolume(streams[i]).toFloat()/maxima[i]
        } catch(e:Throwable) { android.util.Log.w("iOSVolume","Stream adjustment rejected: "+names[i],e) }
        refreshLevels(); animateLevels()
    }
    fun handle(e:MotionEvent) {
        activity()
        if(progress<.94f) return
        if(e.actionMasked==MotionEvent.ACTION_DOWN && !box.contains(e.x,e.y)){close();return}
        if(e.actionMasked==MotionEvent.ACTION_DOWN)tabPressed=appEnabled && tabs.contains(e.x,e.y)
        if(tabPressed){
            if(e.actionMasked==MotionEvent.ACTION_UP){tabPressed=false;if(tabs.contains(e.x,e.y))switchPage(e.x>tabs.centerX())}
            else if(e.actionMasked==MotionEvent.ACTION_CANCEL)tabPressed=false
            return
        }
        if(appsOpen){appPage.touch(e);return}
        if(pageBlend>.05f)return
        val x=(e.x-transformPivotX)/transformScale+transformPivotX-animationOffset
        val y=(e.y-transformPivotY)/transformScale+transformPivotY
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if(!box.contains(x,y)){close();return}
                lastWritten=-1;lastTouchFraction=Float.NaN
                modePress=modeCells.indexOfFirst{it.contains(x,y)}
                modeDownX=x;modeDownY=y;modeDragging=false
                active=if(modePress>=0) -1 else rows.indexOfFirst{it.contains(x,y)}
                if(active>=0)adjust(x,y)
            }
            MotionEvent.ACTION_MOVE -> {
                if(active>=0)adjust(x,y)
                else if(modePress>=0) {
                    if(abs(x-modeDownX)>dp(5f))modeDragging=true
                    if(modeDragging)moveSelection(((x-modeRow.left)/modeCells[0].width()).toInt().coerceIn(0,2))
                }
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                val selected=if(modePress>=0 && e.actionMasked==MotionEvent.ACTION_UP &&
                    y>=modeRow.top-dp(16f) && y<=modeRow.bottom+dp(16f))
                    ((x-modeRow.left)/modeCells[0].width()).toInt().coerceIn(0,2) else -1
                if(active>=0){stretchTarget[active]=0f;stretchUntil[active]=0L;animateLevels()}
                active=-1;modePress=-1;modeDragging=false;lastWritten=-1;lastTouchFraction=Float.NaN
                if(selected>=0) selectMode(selected)
                else {refreshLevels(true);moveSelection(modeValues.indexOf(ringerMode).coerceAtLeast(0))}
            }
        }
    }
}
