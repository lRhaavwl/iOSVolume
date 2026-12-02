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
    private val horizontalBar=appSettings.horizontalBar
    private val d=resources.displayMetrics.density
    private fun dp(v:Float)=v*d
    private val names=arrayOf(if(VolumeRoute.isCall(primaryStream))"Call" else "Media","Ringtone","Alarm","Notifications","System","Media")
    private val streams=intArrayOf(primaryStream,AudioManager.STREAM_RING,AudioManager.STREAM_ALARM,AudioManager.STREAM_NOTIFICATION,AudioManager.STREAM_SYSTEM,AudioManager.STREAM_MUSIC)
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
    private val liquid=Array(streams.size){LiquidFill()}
    private val stretch=FloatArray(streams.size)
    private val stretchVelocity=FloatArray(streams.size)
    private val stretchTarget=FloatArray(streams.size)
    private val stretchUntil=LongArray(streams.size)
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
                if((i!=4 || horizontalBar) && liquid[i].advance(drawn[i],dt))moving=true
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
    private var transformScale=1f
    private var transformPivotX=0f
    private var transformPivotY=0f
    private var crop=Rect()
    private var sx=1f
    private var sy=1f
    private var blurSx=1f
    private var blurSy=1f
    private var progress=0f
    fun isMorphing()=progress<.999f || returning
    private val cadence=RenderCadence("Mixer")
    private val originCapsule=RectF()
    private var originVolume=0f
    private var originSet=false
    private var corner=0f
    private val originPath=Path()
    private val morphRect=RectF()
    private fun mix(a:Float,b:Float,t:Float)=a+(b-a)*t
    fun setOrigin(rect:RectF,volume:Float){originCapsule.set(rect);originVolume=volume.coerceIn(0f,1f);originSet=!rect.isEmpty;invalidate()}
    private var active=-1
    private var lastWritten=-1
    private var animator:ValueAnimator?=null
    private var disposed=false
    private var failed=false
    private val glyph=SpeakerGlyph()
    private val materialLens=LiquidMaterial(d)
    private val trackLenses=Array(streams.size){LiquidMaterial(d)}
    private val appLenses=Array(4){LiquidMaterial(d)}
    private var palette=appSettings
    private var capsuleTheme=appSettings.sliderTheme
    // The expanded mixer has one material for its background AND all tracks.
    private var materialTheme=appSettings.resolvedMixerTheme
    private var heavyGlass=appSettings.glassStrength==1
    private var liquidBlur=appSettings.liquidBlur && appSettings.blurRadiusDp>0
    private val morphLens=LiquidMaterial(d)
    private val edgeGlow=EdgeGlow(d)
    private fun configureOptics(settings:VolumeSettings){
        materialLens.configure(settings);morphLens.configure(settings);edgeGlow.configure(settings)
        trackLenses.forEach{it.configure(settings)};appLenses.forEach{it.configure(settings)}
        liquidBlur=settings.liquidBlur && settings.blurRadiusDp>0
    }
    init{configureOptics(appSettings)}
    private var showSystemVolume=appSettings.showSystemVolume
    private var showSoundModes=appSettings.showSoundModes
    private var allowMediaDuringCalls=appSettings.mediaDuringCalls
    private var callPairVisible=false
    private fun extraMediaVisible()=callPairVisible
    private fun syncCallPair():Boolean{
        val mode=runCatching{audio.mode}.getOrDefault(AudioManager.MODE_NORMAL)
        val inCall=VolumeRoute.isCall(streams[0]) || mode==AudioManager.MODE_IN_CALL || mode==AudioManager.MODE_IN_COMMUNICATION
        val was=callPairVisible
        val next=if(VolumeRoute.isCall(streams[0]))AudioManager.STREAM_MUSIC else AudioManager.STREAM_VOICE_CALL
        val max=if(allowMediaDuringCalls && inCall)runCatching{audio.getStreamMaxVolume(next)}.getOrDefault(0)else 0
        callPairVisible=allowMediaDuringCalls && inCall && max>0
        val changed=was!=callPairVisible || (callPairVisible && streams[5]!=next)
        if(changed){
            if(active==5){active=-1;lastWritten=-1;lastTouchFraction=Float.NaN}
            if(callPairVisible){
                streams[5]=next;names[5]=if(VolumeRoute.isCall(next))"Call" else "Media";maxima[5]=max
                minima[5]=runCatching{audio.getStreamMinVolume(next)}.getOrDefault(0).coerceIn(0,max)
                val value=(runCatching{audio.getStreamVolume(next)}.getOrDefault(minima[5]).toFloat()/max).coerceIn(0f,1f)
                levels[5]=value;drawn[5]=value;liquid[5].reset(value)
                stretch[5]=0f;stretchTarget[5]=0f;stretchVelocity[5]=0f;stretchUntil[5]=0L
            }
            updateDescription();invalidate()
        }
        return changed
    }
    private fun visibleStream(i:Int)=when(i){4->showSystemVolume;5->extraMediaVisible();else->true}
    private var appEnabled=appSettings.appVolume && appSettings.showMixerTabs
    private var returning=false
    private var returnPageBlend=0f
    private val returnOrigin=RectF()
    private var returnStart=1f
    private val appPage=AppVolumePage(this,audio,activity,right).apply{horizontalLayout=horizontalBar}.apply{configure(appSettings.appVolume && appSettings.showMixerTabs,appSettings.appPackages,appSettings.motion,appSettings.resolvedMixerTheme)
        setPalette(appSettings)
        drawOpticalTrack={canvas,paint,rect,rad,alpha,index->
            drawSliderMaterial(canvas,paint,rect,rad,alpha,appLenses[index])
            true
        }}
    private var appsOpen=false
    private var pageBlend=0f
    private var pageAnimator:ValueAnimator?=null
    private val tabs=RectF()
    private var tabPressed=false
    fun setAppSettings(settings:VolumeSettings){
        palette=settings;configureOptics(settings);appPage.setPalette(settings)
        capsuleTheme=settings.sliderTheme;materialTheme=settings.resolvedMixerTheme;heavyGlass=settings.glassStrength==1;showSystemVolume=settings.showSystemVolume;showSoundModes=settings.showSoundModes;allowMediaDuringCalls=settings.mediaDuringCalls;appEnabled=settings.appVolume && settings.showMixerTabs;appPage.configure(appEnabled,settings.appPackages,settings.motion,settings.resolvedMixerTheme)
        if(!appEnabled){tabPressed=false;if(appsOpen)switchPage(false)}
        if(active>=0 && !visibleStream(active)){active=-1;lastWritten=-1;lastTouchFraction=Float.NaN}
        refreshLevels(true);updateDescription()
        if(!showSoundModes){modePress=-1;modeDragging=false}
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
    init {
        clipChildren=false;clipToPadding=false
        // Backdrop and controls share the same hardware Canvas traversal.
        isClickable=true
        runCatching { View::class.java.getMethod("setRequestedFrameRate",Float::class.javaPrimitiveType).invoke(this,120f) }
        for(i in streams.indices) {
            maxima[i]=runCatching { audio.getStreamMaxVolume(streams[i]) }.getOrDefault(1).coerceAtLeast(1)
            minima[i]=runCatching { audio.getStreamMinVolume(streams[i]) }.getOrDefault(0).coerceIn(0,maxima[i])
        }
        refreshLevels(true);updateDescription()
    }
    private fun updateDescription(){
        contentDescription="Sound mixer: "+names.filterIndexed{i,_->visibleStream(i)}.joinToString(", ")
    }
    fun setPrimaryStream(stream:Int){
        if(!VolumeRoute.mixerPrimary(stream) || streams[0]==stream)return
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
        if(active==5 && !extraMediaVisible()){active=-1;lastWritten=-1;lastTouchFraction=Float.NaN}
        refreshLevels(true);updateDescription();invalidate()
    }
    fun refreshLevels(force:Boolean=false) {
        val now=android.os.SystemClock.uptimeMillis()
        if(disposed || (!force && now-lastRead<96L)) return
        lastRead=now
        if(appsOpen)appPage.refresh()
        var dirty=syncCallPair()
        val mode=runCatching { audio.ringerMode }.getOrDefault(ringerMode)
        if(mode!=ringerMode){ringerMode=mode;dirty=true}
        if(!modeInitialized) {
            moveSelection(modeValues.indexOf(ringerMode).coerceAtLeast(0),true);modeInitialized=true
        } else if(!modeDragging) {
            val selected=modeValues.indexOf(ringerMode).coerceAtLeast(0)
            if(abs(modeTarget-selected)>.001f)moveSelection(selected)
        }
        for(i in streams.indices) {
            if(i==active || (i==5 && !extraMediaVisible())) continue
            val n=runCatching { audio.getStreamVolume(streams[i]) }.getOrDefault((levels[i]*maxima[i]).roundToInt()).toFloat()/maxima[i]
            if(abs(n-levels[i])>.001f) {
                if(!firstLevels)stretchPulse(i,((n-levels[i])*7f).coerceIn(-1f,1f))
                levels[i]=n.coerceIn(0f,1f); dirty=true
            }
        }
        if(firstLevels){levels.copyInto(drawn);for(i in streams.indices)if(i!=4 || horizontalBar)liquid[i].reset(drawn[i]);firstLevels=false}
        if(dirty) animateLevels()
    }
    fun setBackdrop(bitmap:Bitmap,rect:Rect,x:Float,y:Float,blurred:Bitmap?=null) {
        if(disposed) return
        backdrop=BitmapShader(bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply { setFilterMode(BitmapShader.FILTER_MODE_LINEAR) }
        blurredBackdrop=blurred?.let{BitmapShader(it,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply{setFilterMode(BitmapShader.FILTER_MODE_LINEAR)}}
        crop.set(rect); sx=x; sy=y
        blurSx=blurred?.let{it.width.toFloat()/rect.width().coerceAtLeast(1)} ?: x
        blurSy=blurred?.let{it.height.toFloat()/rect.height().coerceAtLeast(1)} ?: y
        shaderDirty=true
        updateBackdropMatrix()
        // The hardware backdrop layer and dispatchDraw have independent display lists.
        // Refresh both when a new capture arrives, even when no volume changes.
        postInvalidateOnAnimation()
    }
    fun open() { returning=false;animateTo(1f,if(horizontalBar)430L else 620L,true,null) }
    fun closeAnimated(done:()->Unit) {
        active=-1;modePress=-1;tabPressed=false
        pageAnimator?.cancel();returnPageBlend=pageBlend;returning=true;returnStart=progress.coerceAtLeast(.001f)
        appPage.show(false)
        animateTo(0f,if(horizontalBar)260L else 360L,false,done)
    }
    private fun animateTo(to:Float,ms:Long,opening:Boolean,done:(()->Unit)?) {
        animator?.removeAllListeners(); animator?.cancel()
        animator=ValueAnimator.ofFloat(progress,to).apply {
            duration=ms
            interpolator=if(opening) android.view.animation.PathInterpolator(.22f,.65f,.24f,1f) else if(horizontalBar)android.view.animation.PathInterpolator(.20f,.76f,.24f,1f) else android.view.animation.PathInterpolator(.24f,.62f,.30f,1f)
            addUpdateListener { progress=it.animatedValue as Float; postInvalidateOnAnimation() }
            if(done!=null) addListener(object:android.animation.AnimatorListenerAdapter(){
                override fun onAnimationEnd(animation:android.animation.Animator) { if(!disposed) done() }
            })
            start()
        }
    }
    fun dispose() {
        disposed=true;appPage.dispose();pageAnimator?.cancel(); animator?.removeAllListeners(); animator?.cancel(); animator=null
        removeCallbacks(levelStep); removeCallbacks(modeStep); levelAnimating=false; modeAnimating=false; backdrop=null;blurredBackdrop=null
    }
    private fun calculateLayout() {
        if(horizontalBar){calculateHorizontalLayout();return}
        val pad=dp(7f)
        val inner=dp(12f)
        val gap=dp(9f)
        val vertical=if(extraMediaVisible())intArrayOf(0,5,1,2,3)else intArrayOf(0,1,2,3)
        val count=vertical.size
        val spacing=if(count==5)dp(6f) else gap
        val availableWidth=(width-2*pad-2*inner-spacing*(count-1)).coerceAtLeast(dp(1f))
        val w=(availableWidth/count).coerceAtMost(dp(58f))
        // Normal capsule proportions are retained even when optional rows disappear.
        val desiredH=dp(166f).coerceAtMost(w*3.05f)
        val tabH=if(appEnabled)dp(30f)else 0f
        val labelH=if(count==5)dp(18f)else 0f
        val modeH=if(showSoundModes)dp(53f)else 0f
        val systemH=if(showSystemVolume)dp(42f)else 0f
        val footer=modeH+systemH+(if(showSoundModes)gap else 0f)+(if(showSystemVolume)gap else 0f)
        val availableHeight=(height-2*pad-2*inner-tabH-labelH-footer).coerceAtLeast(dp(1f))
        val sliderH=desiredH.coerceAtMost(availableHeight)
        val systemHeight=2*inner+tabH+labelH+sliderH+footer
        // Apps needs room for its labels and paging buttons; keep its own compact
        // bounds, and animate between the two panel sizes with the existing tab blend.
        val appsHeight=if(appEnabled)(dp(64f)+desiredH+dp(65f)).coerceAtMost(height-2*pad)else systemHeight
        val panelH=mix(systemHeight,appsHeight,pageBlend.coerceIn(0f,1f)).coerceAtMost(height-2*pad)
        val panelW=(2*inner+w*count+spacing*(count-1)).coerceAtMost(width-2*pad)
        val leftEdge=if(this.right)width-pad-panelW else pad
        val topEdge=pad
        box.set(leftEdge,topEdge,leftEdge+panelW,topEdge+panelH)
        val left=box.left+inner
        val right=box.right-inner
        tabs.set(left,box.top+dp(8f),right,box.top+dp(34f))
        val top=box.top+inner+tabH+labelH
        val sliderBottom=top+sliderH
        rows[5].setEmpty();tracks[5].setEmpty()
        for((slot,i) in vertical.withIndex()){
            val x=left+(if(this.right)count-1-slot else slot)*(w+spacing)
            rows[i].set(x,top,x+w,sliderBottom)
            tracks[i].set(rows[i])
        }
        var cursor=sliderBottom
        if(showSystemVolume){
            cursor+=gap
            rows[4].set(left,cursor,right,cursor+systemH)
            tracks[4].set(left+dp(39f),cursor+dp(23f),right-dp(4f),cursor+systemH-dp(4f))
            cursor+=systemH
        }else{rows[4].setEmpty();tracks[4].setEmpty()}
        if(showSoundModes){
            cursor+=gap;modeRow.set(left,cursor,right,cursor+modeH)
        }else modeRow.setEmpty()
        val cellW=modeRow.width()/3f
        for(i in 0..2){
            val x=modeRow.left+i*cellW
            modeCells[i].set(x,modeRow.top,x+cellW,modeRow.bottom)
        }
    }
    private fun calculateHorizontalLayout(){
        val pad=dp(7f);val inner=dp(11f);val gap=dp(5f)
        val order=(if(extraMediaVisible())listOf(0,5,1,2,3)else listOf(0,1,2,3))+(if(showSystemVolume)listOf(4)else emptyList())
        val tabH=if(appEnabled)dp(32f)else 0f
        val modeH=if(showSoundModes)dp(44f)+gap else 0f
        val maxH=(height-2*pad-2*inner-tabH-modeH-gap*(order.size-1)).coerceAtLeast(dp(1f))
        val rowH=(maxH/order.size).coerceAtMost(dp(54f))
        val sysH=2*inner+tabH+modeH+rowH*order.size+gap*(order.size-1)
        val appH=if(appEnabled)dp(338f).coerceAtMost(height-2*pad)else sysH
        val panelH=mix(sysH,appH,pageBlend.coerceIn(0f,1f)).coerceAtMost(height-2*pad)
        val top=if(originSet)(originCapsule.centerY()-panelH/2f).coerceIn(pad,(height-pad-panelH).coerceAtLeast(pad))else pad
        box.set(pad,top,width-pad,top+panelH)
        val left=box.left+inner;val right=box.right-inner
        tabs.set(left,box.top+dp(8f),right,box.top+dp(34f))
        rows.forEach{it.setEmpty()};tracks.forEach{it.setEmpty()}
        var y=box.top+inner+tabH
        for(i in order){rows[i].set(left,y,right,y+rowH);tracks[i].set(rows[i]);y+=rowH+gap}
        if(showSoundModes)modeRow.set(left,y,right,y+modeH-gap)else modeRow.setEmpty()
        val cell=modeRow.width()/3f
        for(i in 0..2){val x=modeRow.left+i*cell;modeCells[i].set(x,modeRow.top,x+cell,modeRow.bottom)}
    }
    private fun glass(c:Canvas,r:RectF,rad:Float,index:Int,tint:Int,opacity:Int){
        if(index==0){
            val t=progress.coerceIn(0f,1f)
            val blend=t*t*(3f-2f*t)
            if(capsuleTheme!=materialTheme && blend<.999f){
                // Match capsule material at the morph origin, then transition to chosen background.
                drawPanelMaterial(c,r,rad,capsuleTheme,opacity,morphLens)
                if(blend>.001f)drawPanelMaterial(c,r,rad,materialTheme,(opacity*blend).toInt(),materialLens)
            }else drawPanelMaterial(c,r,rad,materialTheme,opacity,materialLens)
        }else{
            drawSliderMaterial(c,p,r,rad,opacity,trackLenses.getOrNull(index-1))
        }
    }
    private fun drawSliderMaterial(c:Canvas,paint:Paint,r:RectF,rad:Float,opacity:Int,lens:LiquidMaterial?){
        val alpha=opacity.coerceIn(0,255)
        if(alpha==0 || r.isEmpty)return
        val optical=materialTheme==2 && lens?.draw(c,paint,r,rad,backdrop ?: blurredBackdrop,alpha,0x3a182231,volumeOptics=true,heavy=heavyGlass,softSource=blurredBackdrop)==true
        if(!optical){
            // Every non-refractive track samples the real live blur, not the
            // already-rendered parent background or a clear translucent tint.
            GlassMaterial.surface(c,paint,r,rad,if(materialTheme==2 && !liquidBlur && !palette.safeGlass)backdrop ?: blurredBackdrop else blurredBackdrop ?: backdrop,materialTheme,alpha,1f)
            if(materialTheme==1){
                paint.color=Color.argb((alpha*.12f).toInt(),230,238,250)
                c.drawRoundRect(r,rad,rad,paint)
            }
        }
    }
    private fun drawPanelMaterial(c:Canvas,r:RectF,rad:Float,theme:Int,opacity:Int,lens:LiquidMaterial){
        if(theme!=2 || !lens.draw(c,p,r,rad,backdrop ?: blurredBackdrop,opacity,0x301c2331,volumeOptics=true,heavy=heavyGlass,softSource=blurredBackdrop))
            GlassMaterial.surface(c,p,r,rad,if(theme==2 && !liquidBlur && !palette.safeGlass)backdrop ?: blurredBackdrop else blurredBackdrop ?: backdrop,theme,opacity,1f)
        GlassMaterial.edge(c,p,r,rad,theme,opacity,d)
    }
    private fun prepareGeometry() {
        calculateLayout()
        val t=progress.coerceIn(0f,1f)
        animationOffset=0f;transformScale=1f;transformPivotX=0f;transformPivotY=0f
        val source=if(originSet)originCapsule else rows[0]
        drawBox.set(mix(source.left,box.left,t),mix(source.top,box.top,t),
            mix(source.right,box.right,t),mix(source.bottom,box.bottom,t))
        corner=mix(min(source.width(),source.height())*.5f,dp(29f),t).coerceAtMost(min(drawBox.width(),drawBox.height())*.5f)
    }
    private fun updateBackdropMatrix(){
        if(backdrop==null && blurredBackdrop==null)return
        getLocationOnScreen(loc)
        matrix.setScale(1f/sx,1f/sy)
        matrix.postTranslate(crop.left-loc[0].toFloat(),crop.top-loc[1].toFloat())
        backdrop?.setLocalMatrix(matrix)
        matrix.setScale(1f/blurSx,1f/blurSy)
        matrix.postTranslate(crop.left-loc[0].toFloat(),crop.top-loc[1].toFloat())
        blurredBackdrop?.setLocalMatrix(matrix)
    }
    // Called on the UI thread by the capture scheduler. During a morph or
    // a tab transition keep the larger crop so no visible lens samples outside it.
    fun captureRectOnScreen():Rect?{
        if(isMorphing() || pageAnimator?.isRunning==true || box.isEmpty || width<=0 || height<=0)return null
        val xy=IntArray(2);getLocationOnScreen(xy)
        return Rect(kotlin.math.floor(box.left).toInt()+xy[0],kotlin.math.floor(box.top).toInt()+xy[1],
            kotlin.math.ceil(box.right).toInt()+xy[0],kotlin.math.ceil(box.bottom).toInt()+xy[1])
    }
    var onRenderFailure:(()->Unit)?=null
    private var renderFailed=false
    override fun dispatchDraw(c:Canvas) {
        if(renderFailed)return
        val checkpoint=c.save()
        try{renderMixer(c)}catch(e:Throwable){renderFailed=true;android.util.Log.e("iOSVolume","Mixer draw failed; restoring capsule",e);post{onRenderFailure?.invoke() ?: close()}}finally{c.restoreToCount(checkpoint)}
    }
    private fun renderMixer(c:Canvas){
        super.dispatchDraw(c)
        if(disposed || width<dp(120f) || height<dp(200f)) return
        val drawStarted=System.nanoTime()
        prepareGeometry()
        updateBackdropMatrix()
        val a=progress.coerceIn(0f,1f)
        val glowAmount=1f-.76f*a
        val glowLevel=mix(originVolume,drawn[0],a).coerceIn(0f,1f)
        edgeGlow.halo(c,drawBox,corner,horizontalBar,glowAmount,1f,glowLevel,0f)
        glass(c,drawBox,corner,0,Color.argb(175,25,26,33),255)
        edgeGlow.rim(c,drawBox,corner,horizontalBar,glowAmount,1f,glowLevel,0f)
        shaderDirty=false
        val transform=c.save()
        val outer=c.save()
        path.reset();path.addRoundRect(drawBox,corner,corner,Path.Direction.CW)
        c.clipPath(path)
        val closeProgress=if(returning)(a/returnStart).coerceIn(0f,1f)else 1f
        // The outgoing page retracts directly instead of flashing the full System page.
        val blend=if(returning)returnPageBlend*((closeProgress-.60f)/.40f).coerceIn(0f,1f)else pageBlend*((a-.65f)/.35f).coerceIn(0f,1f)
        val closingPrimaryOnly=returning && returnPageBlend>.5f
        if(blend<.999f){
        val layer=if(blend>.001f)c.saveLayerAlpha(box,(255*(1f-blend)).toInt())else -1
        for(i in rows.indices) {
            if(!visibleStream(i))continue
            // Secondary rows fade with the outgoing page, never pop back in.
            val order=if(i==5)1 else if(extraMediaVisible() && i in 1..3)i+1 else i
            val reveal=((a-.14f-order*.06f)/(.78f-order*.06f)).coerceIn(0f,1f)
            val exit=if(returning)((closeProgress-.55f-order*.025f)/(.45f-order*.025f)).coerceIn(0f,1f) else reveal
            val appear=if(i==0)1f else exit*exit*(3f-2f*exit)*(if(returning)1f-returnPageBlend else 1f)
            if(appear<.01f)continue
            val source=if(originSet)originCapsule else rows[0]
            if(i==0) {
                drawRow.set(mix(source.left,rows[i].left,a),mix(source.top,rows[i].top,a),
                    mix(source.right,rows[i].right,a),mix(source.bottom,rows[i].bottom,a))
                drawTrack.set(drawRow)
            } else {
                val offset=if(returning)(source.centerX()-rows[i].centerX())*(1f-appear)*.38f else (if(right)1f else -1f)*dp(8f)*(1f-appear)
                val rise=if(returning)(source.centerY()-rows[i].centerY())*(1f-appear)*.18f else dp(6f)*(1f-appear)
                drawRow.set(rows[i]);drawRow.offset(offset,rise)
                drawTrack.set(tracks[i]);drawTrack.offset(offset,rise)
            }
            val r=drawRow;val tr=drawTrack
            val elastic=stretch[i].coerceIn(-1.1f,1.1f)*a
            if(returning && i!=0 && i!=4){
                val shrink=(1f-appear)*.22f
                r.inset(r.width()*shrink*.5f,r.height()*shrink*.5f)
            }
            if(horizontalBar){
                r.left-=dp(7f)*max(-elastic,0f);r.right+=dp(7f)*max(elastic,0f);r.inset(0f,dp(.8f)*abs(elastic));tr.set(r)
            }else if(i!=4) {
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
            if(horizontalBar){
                drawHorizontalRow(c,r,i,f,alpha)
            }else if(i!=4) {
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
                p.color=VolumePalette.alpha(palette.fillColor,alpha)
                c.drawPath(fillPath,p)
                liquid[i].particles(c,r,f,motionStyle,appear)
                c.restoreToCount(clipped)
                GlassMaterial.edge(c,p,r,rad,materialTheme,(appear*120*(if(i==0)a else 1f)).toInt(),d)
                val iy=if(i==0)mix(r.bottom-r.height()*.19f,r.bottom-r.width()*.49f,a) else r.bottom-r.width()*.49f
                // Draw the symbol in both clipped regions for correct contrast at any volume.
                val save=c.save();path.reset();path.addRoundRect(r,rad,rad,Path.Direction.CW);c.clipPath(path)
                if(f<.999f){val top=c.save();c.clipOutPath(fillPath)
                    drawIcon(c,if(i==5)8 else i,r.centerX(),iy,Color.argb(alpha,242,242,245),if(i==0)mix(.84f/.72f,1f,a) else 1f);c.restoreToCount(top)}
                if(f>.001f){val low=c.save();c.clipPath(fillPath)
                    drawIcon(c,if(i==5)8 else i,r.centerX(),iy,VolumePalette.filledIcon(palette,alpha),if(i==0)mix(.84f/.72f,1f,a) else 1f);c.restoreToCount(low)}
                c.restoreToCount(save)
                if(extraMediaVisible()){
                    val labelAlpha=(alpha*a).toInt().coerceIn(0,255)
                    text.textAlign=Paint.Align.CENTER;text.textSize=dp(9f);text.color=Color.argb(labelAlpha,245,245,250)
                    val label=when(i){0,5->names[i];1->"Ring";2->"Alarm";else->"Notif."}
                    c.drawText(label,r.centerX(),rows[i].top-dp(5f),text)
                }
            } else {
                // No separate card around System; the icon, label and track sit on the parent glass.
                drawIcon(c,4,r.left+dp(17f),r.centerY(),Color.argb(alpha,240,240,243),.95f)
                text.textAlign=Paint.Align.LEFT;text.textSize=dp(12f);text.color=Color.argb(alpha,245,245,247)
                c.drawText("System",tr.left,r.top+dp(18f),text)
                drawSliderMaterial(c,p,tr,tr.height()/2,alpha,trackLenses[4])
                GlassMaterial.edge(c,p,tr,tr.height()/2,materialTheme,alpha,d)
                val clipped=c.save();path.reset();path.addRoundRect(tr,tr.height()/2,tr.height()/2,Path.Direction.CW);c.clipPath(path)
                p.color=VolumePalette.alpha(palette.fillColor,alpha);if(f>.001f)c.drawRoundRect(tr.left,tr.top,tr.left+tr.width()*f,tr.bottom,tr.height()/2,tr.height()/2,p)
                c.restoreToCount(clipped)
            }
        }
        // One moving circular selection; no separate tiles and no visible slider track.
        if(showSoundModes && !closingPrimaryOnly){
        val modeReveal=if(returning)((closeProgress-.64f)/.36f).coerceIn(0f,1f)else ((a-.43f)/.57f).coerceIn(0f,1f)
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
        }
        if(layer>=0)c.restoreToCount(layer)
        }
        if(blend>.001f)appPage.draw(c,box,blend)
        if(appEnabled && a>.55f)drawTabs(c,if(returning)((closeProgress-.72f)/.28f).coerceIn(0f,1f)else ((a-.55f)/.45f).coerceIn(0f,1f))
        c.restoreToCount(outer)
        c.restoreToCount(transform)
        cadence.record(drawStarted)
    }
    private fun drawHorizontalRow(c:Canvas,r:RectF,i:Int,f:Float,alpha:Int){
        if(r.isEmpty)return
        val rad=min(r.width(),r.height())*.5f
        val fill=liquid[i].makeHorizontal(r,f,motionStyle)
        path.reset();path.addRoundRect(r,rad,rad,Path.Direction.CW)
        val saved=c.save();c.clipPath(path)
        val empty=c.save();c.clipOutPath(fill)
        glass(c,r,rad,i+1,Color.argb(75,30,31,37),alpha);c.restoreToCount(empty)
        p.color=VolumePalette.alpha(palette.fillColor,alpha);c.drawPath(fill,p)
        liquid[i].horizontalParticles(c,r,f,motionStyle,alpha/255f)
        // One upright icon, anchored to the left cap; no stream labels.
        val x=r.left+r.height()*.55f;val y=r.centerY()
        val scale=(r.height()/dp(54f)).coerceIn(.40f,1.05f)
        val light=Color.argb(alpha,242,242,245)
        val dark=VolumePalette.filledIcon(palette,alpha)
        val e=c.save();c.clipOutPath(fill);drawIcon(c,if(i==5)8 else i,x,y,light,scale);c.restoreToCount(e)
        val v=c.save();c.clipPath(fill);drawIcon(c,if(i==5)8 else i,x,y,dark,scale);c.restoreToCount(v)
        c.restoreToCount(saved);GlassMaterial.edge(c,p,r,rad,materialTheme,alpha,d)
    }
    private var audioGlyph=AudioGlyph.SPEAKER
    fun setAudioGlyph(icon:AudioGlyph){if(audioGlyph!=icon){audioGlyph=icon;invalidate()}}
    private fun drawIcon(c:Canvas,i:Int,x:Float,y:Float,baseColor:Int,scale:Float=1f) {
        val color=VolumePalette.icon(palette,baseColor)
        if(i==0){glyph.draw(c,x,y,dp(.72f)*scale,drawn[0],color,audioGlyph);return}
        if(i==8){glyph.draw(c,x,y,dp(.64f)*scale,drawn[5],color,if(VolumeRoute.isCall(streams[5]))AudioGlyph.PHONE else AudioGlyph.SPEAKER);return}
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
        if(active !in streams.indices || !visibleStream(active))return
        val i=active; val tr=tracks[i]
        if(tr.width()<=0f || tr.height()<=0f)return
        val raw=if(horizontalBar)(x-tr.left)/tr.width().coerceAtLeast(1f) else if(i!=4) (tr.bottom-y)/tr.height().coerceAtLeast(1f) else (x-tr.left)/tr.width()
        val fraction=raw.coerceIn(0f,1f)
        val delta=if(lastTouchFraction.isNaN())fraction-levels[i] else fraction-lastTouchFraction
        lastTouchFraction=fraction
        val elastic=when {raw>1f -> ((raw-1f)*4f).coerceAtMost(1f);raw<0f -> (raw*4f).coerceAtLeast(-1f);else -> (delta*8f).coerceIn(-.85f,.85f)}
        if(abs(elastic)>.025f)stretchPulse(i,elastic)
        val value=(fraction*maxima[i]).roundToInt().coerceIn(minima[i],maxima[i])
        if(lastWritten==value && (levels[i]*maxima[i]).roundToInt()==value) return
        lastWritten=value
        try {
            if((levels[i]*maxima[i]).roundToInt()!=value) audio.setStreamVolume(streams[i],value,0)
            levels[i]=audio.getStreamVolume(streams[i]).toFloat()/maxima[i]
            if((levels[i]*maxima[i]).roundToInt()!=value)lastWritten=-1
        } catch(e:Exception) { android.util.Log.w("iOSVolume","Stream adjustment rejected: "+names[i],e);lastWritten=-1;levels[i]=runCatching{audio.getStreamVolume(streams[i]).toFloat()/maxima[i]}.getOrDefault(levels[i]).coerceIn(0f,1f) }
        refreshLevels(); animateLevels()
    }
    fun handle(e:MotionEvent) {
        activity()
        if(returning || progress<.94f) return
        calculateLayout()
        val localX=(e.x-transformPivotX)/transformScale.coerceAtLeast(.01f)+transformPivotX-animationOffset
        val localY=(e.y-transformPivotY)/transformScale.coerceAtLeast(.01f)+transformPivotY
        if(e.actionMasked==MotionEvent.ACTION_DOWN && !box.contains(localX,localY)){close();return}
        if(e.actionMasked==MotionEvent.ACTION_DOWN)tabPressed=appEnabled && tabs.contains(localX,localY)
        if(tabPressed){
            if(e.actionMasked==MotionEvent.ACTION_UP){tabPressed=false;if(appEnabled && tabs.contains(localX,localY))switchPage(localX>tabs.centerX())}
            else if(e.actionMasked==MotionEvent.ACTION_CANCEL)tabPressed=false
            return
        }
        if(appsOpen){
            if(pageBlend<.95f)return
            val local=MotionEvent.obtain(e)
            local.offsetLocation(localX-e.x,localY-e.y)
            try{appPage.touch(local)}finally{local.recycle()}
            return
        }
        if(pageBlend>.05f)return
        val x=localX
        val y=localY
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if(!box.contains(x,y)){close();return}
                lastWritten=-1;lastTouchFraction=Float.NaN
                modePress=if(showSoundModes)modeCells.indexOfFirst{it.contains(x,y)}else -1
                modeDownX=x;modeDownY=y;modeDragging=false
                active=if(modePress>=0) -1 else rows.indices.firstOrNull{visibleStream(it) && rows[it].contains(x,y)} ?: -1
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
