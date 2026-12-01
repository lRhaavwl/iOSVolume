package com.s23hype.iosvolume

import android.content.Context
import android.graphics.*
import android.media.AudioManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

/** Per-UID gain using the Samsung methods verified in the supplied framework.
 * No global volume writes, audio capture, or mixer modifications. */
internal class AppVolumePage(private val host:View,private val audio:AudioManager,private val activity:()->Unit,private val right:Boolean) {
    companion object {
        private val worker by lazy { Handler(HandlerThread("iOSVolumeAppGain").apply{start()}.looper) }
        private val getter by lazy {runCatching{AudioManager::class.java.getMethod("getAppVolume",Int::class.javaPrimitiveType)}.getOrNull()}
        private val setter by lazy {runCatching{AudioManager::class.java.getMethod("setAppVolume",Int::class.javaPrimitiveType,Int::class.javaPrimitiveType)}.getOrNull()}
        private val uidGetter by lazy {runCatching{android.media.AudioPlaybackConfiguration::class.java.getMethod("getClientUid")}.getOrNull()
            ?: runCatching{android.media.AudioPlaybackConfiguration::class.java.getMethod("semGetClientUid")}.getOrNull()}
    }
    private data class Item(val uid:Int,val name:String,val icon:Bitmap,val value:Int)
    private class Row(val item:Item) {
        var target=item.value/100f;var level=target
        val liquid=LiquidFill().apply{reset(level)}
        var stretch=0f
        var stretchVelocity=0f
        var stretchTarget=0f
        var stretchUntil=0L
        var lastSent=item.value
    }
    private val ui=Handler(Looper.getMainLooper())
    private var selected=emptySet<String>()
    private var rows=emptyList<Row>()
    private var page=0
    private var enabled=false
    private var visible=false
    private var disposed=false
    private var pending=false
    private var generation=0
    private var drag:Row?=null
    private var downButton=0
    private var status="Loading apps…"
    private val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text=Paint(Paint.ANTI_ALIAS_FLAG).apply{typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)}
    private val clip=Path()
    private val rect=RectF()
    private val iconRect=RectF()
    private val slots=Array(4){RectF()}
    private val previous=RectF()
    private val next=RectF()
    private var motion=1
    private var materialTheme=0
    var drawOpticalTrack:((Canvas,Paint,RectF,Float,Int,Int)->Boolean)?=null
    private var lastFrame=0L
    private var running=false
    private var lastLoad=0L
    private fun dp(v:Float)=v*host.resources.displayMetrics.density
    fun configure(on:Boolean,packages:Set<String>,style:Int,theme:Int){
        val changed=selected!=packages || enabled!=on
        enabled=on;selected=packages;motion=style;materialTheme=theme
        if(changed && visible){generation++;pending=false;refresh(true)}
    }
    fun show(on:Boolean){
        visible=on
        if(on){refresh(true);start()} else {drag?.let{it.stretchTarget=0f;it.stretchUntil=0L};drag=null;downButton=0}
    }
    fun dispose(){disposed=true;visible=false;drag=null;generation++;host.removeCallbacks(step);ui.removeCallbacks(step)}
    private fun read(uid:Int):Int?=runCatching{(getter?.invoke(audio,uid) as? Int)?.takeIf{it in 0..100}}.getOrNull()
    fun refresh(force:Boolean=false){
        val now=SystemClock.uptimeMillis()
        if(disposed || !enabled || !visible || pending || drag!=null || (!force && now-lastLoad<1500L))return
        lastLoad=now;pending=true
        val token=++generation
        val packages=selected.toSet()
        val ctx=host.context
        worker.post {
            val result=runCatching {
                check(getter!=null && setter!=null){"Samsung app volume API unavailable"}
                val pm=ctx.packageManager
                val uids=linkedMapOf<Int,String>()
                // Prefer playing apps; the OS returns anonymized UIDs to callers without permission.
                runCatching {
                    audio.activePlaybackConfigurations.filter{it.audioAttributes.usage in
                        listOf(android.media.AudioAttributes.USAGE_MEDIA,android.media.AudioAttributes.USAGE_GAME)}
                        .forEach { cfg ->
                            val uid=(uidGetter?.invoke(cfg) as? Int) ?: -1
                            if(uid>=10000 && uid/100000==android.os.Process.myUid()/100000) {
                                val pkg=pm.getPackagesForUid(uid)?.firstOrNull{pm.getLaunchIntentForPackage(it)!=null}
                                if(pkg!=null)uids[uid]=pkg
                            }
                        }
                }
                for(pkg in packages)runCatching{
                    val info=pm.getApplicationInfo(pkg,0)
                    if(info.uid>=10000 && info.uid/100000==android.os.Process.myUid()/100000)uids.putIfAbsent(info.uid,pkg)
                }
                var failures=0
                val list=uids.entries.take(48).mapNotNull{(uid,pkg)->
                    runCatching{
                        val value=read(uid) ?: run{failures++;return@runCatching null}
                        val info=pm.getApplicationInfo(pkg,0)
                        val icon=pm.getApplicationIcon(info)
                        val size=dp(36f).toInt().coerceIn(24,128)
                        val bmp=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888)
                        icon.setBounds(0,0,size,size);icon.draw(Canvas(bmp))
                        Item(uid,pm.getApplicationLabel(info).toString(),bmp,value)
                    }.getOrNull()
                }
                Pair(list,if(failures>0 && list.isEmpty())"App volume unavailable on this firmware" else "No playing or selected apps")
            }
            ui.post {
                if(disposed || token!=generation)return@post
                pending=false
                if(!visible || drag!=null)return@post
                val (items,message)=result.getOrElse{Pair(emptyList<Item>(),"Samsung app volume unavailable")}
                val old=rows.associateBy{it.item.uid}
                rows=items.map{item->
                    val existing=old[item.uid]
                    if(existing!=null){
                        val next=item.value/100f
                        val delta=next-existing.target
                        if(abs(delta)>.001f){
                            existing.stretchTarget=(delta*7f).coerceIn(-1f,1f)
                            existing.stretchUntil=SystemClock.uptimeMillis()+115L
                        }
                        existing.target=next;existing.lastSent=item.value
                        existing
                    }else Row(item)
                }
                status=message;page=page.coerceIn(0,((rows.size-1).coerceAtLeast(0))/4)
                start();host.invalidate()
            }
        }
    }
    private fun send(row:Row,value:Int){
        if(row.lastSent==value)return
        row.lastSent=value
        val uid=row.item.uid
        generation++;pending=false
        worker.post {
            val ok=runCatching{checkNotNull(setter).invoke(audio,uid,value);true}.getOrDefault(false)
            if(!ok)ui.post{
                if(!disposed){status="Volume change rejected";row.target=(readBackFallback(row))/100f;host.invalidate()}
            }
        }
    }
    private fun readBackFallback(row:Row)=row.item.value
    private fun start(){if(!running && !disposed){running=true;lastFrame=0L;host.postOnAnimation(step)}}
    private val step=object:Runnable{
        override fun run(){
            if(disposed){running=false;return}
            val now=System.nanoTime()
            val dt=if(lastFrame==0L)1f/120f else ((now-lastFrame)/1e9f).coerceIn(.004f,.06f)
            lastFrame=now;var moving=false
            for(row in rows){
                val delta=row.target-row.level
                if(abs(delta)>.001f){row.level+=delta*(1f-exp(-dt*17f));moving=true}else row.level=row.target
                if(SystemClock.uptimeMillis()>=row.stretchUntil)row.stretchTarget=0f
                val steps=ceil(dt*120f).toInt().coerceIn(1,8)
                val step=dt/steps
                repeat(steps){
                    row.stretchVelocity+=((row.stretchTarget-row.stretch)*390f-row.stretchVelocity*28f)*step
                    row.stretch+=row.stretchVelocity*step
                }
                if(abs(row.stretch-row.stretchTarget)>.002f || abs(row.stretchVelocity)>.02f || row.stretchTarget!=0f)moving=true
                else{row.stretch=0f;row.stretchVelocity=0f}
                if(row.liquid.advance(row.level,dt))moving=true
            }
            host.invalidate()
            if(moving && visible)host.postOnAnimation(this)else running=false
        }
    }
    var horizontalLayout=false
    private val horizontalFill=Path()
    private fun layout(box:RectF){
        val l=box.left+dp(12f);val r=box.right-dp(12f)
        val top=box.top+dp(64f);val bottom=box.bottom-dp(65f)
        val gap=dp(8f);val w=(r-l-gap*3)/4f
        if(horizontalLayout){val y0=box.top+dp(46f);val h=((box.bottom-dp(46f)-y0-gap*3)/4f).coerceAtLeast(dp(1f));for(i in 0..3){val y=y0+i*(h+gap);slots[i].set(l,y,r,y+h)}}
        else for(i in 0..3){val x=l+(if(right)3-i else i)*(w+gap);slots[i].set(x,top,x+w,bottom)}
        previous.set(l,box.bottom-dp(39f),l+dp(48f),box.bottom-dp(5f))
        next.set(r-dp(48f),previous.top,r,previous.bottom)
    }
    fun draw(c:Canvas,box:RectF,alpha:Float){
        layout(box)
        val a=(alpha*255).toInt().coerceIn(0,255)
        text.textAlign=Paint.Align.CENTER;text.textSize=dp(11f);text.color=Color.argb(a,245,245,248)
        if(rows.isEmpty()){
            val label=android.text.TextUtils.ellipsize(status,android.text.TextPaint(text),box.width()-dp(20f),android.text.TextUtils.TruncateAt.END)
            c.drawText(label.toString(),box.centerX(),box.centerY(),text);return
        }
        for(i in 0..3){
            val row=rows.getOrNull(page*4+i)?:continue
            val slot=slots[i]
            val reveal=((alpha-i*.075f)/(1f-i*.075f)).coerceIn(0f,1f)
            val appear=reveal*reveal*(3f-2f*reveal)
            val rowAlpha=(appear*255).toInt()
            if(rowAlpha==0)continue
            val elastic=row.stretch.coerceIn(-1.1f,1.1f)
            rect.set(slot)
            rect.offset((if(right)1f else -1f)*dp(8f)*(1f-appear),dp(6f)*(1f-appear))
            if(horizontalLayout){rect.left-=dp(4f)*max(elastic,0f);rect.right+=dp(4f)*max(-elastic,0f)}else{rect.top-=dp(9f)*max(elastic,0f);rect.bottom+=dp(8f)*max(-elastic,0f)}
            rect.inset(dp(1.4f)*abs(elastic),0f)
            val rad=min(rect.width(),rect.height())/2
            val save=c.save();clip.reset();clip.addRoundRect(rect,rad,rad,Path.Direction.CW);c.clipPath(clip)
            val fill=if(horizontalLayout){horizontalFill.reset();if(row.level>0f)horizontalFill.addRect(rect.right-rect.width()*row.level.coerceIn(0f,1f),rect.top,rect.right,rect.bottom,Path.Direction.CW);horizontalFill}else row.liquid.make(rect,row.level,motion)
            if(row.level<.999f){
                val empty=c.save();c.clipOutPath(fill)
                if(drawOpticalTrack?.invoke(c,p,rect,rad,rowAlpha,i)!=true)
                    GlassMaterial.track(c,p,rect,rad,materialTheme,rowAlpha,host.resources.displayMetrics.density)
                c.restoreToCount(empty)
            }
            p.color=Color.argb(rowAlpha,250,250,248);c.drawPath(fill,p);if(!horizontalLayout)row.liquid.particles(c,rect,row.level,motion,appear)
            val size=min(dp(30f),min(rect.width(),rect.height())*.58f);val cy=if(horizontalLayout)rect.centerY() else rect.bottom-rect.width()*.48f
            val cx=if(horizontalLayout)rect.right-rect.height()*.55f else rect.centerX()
            iconRect.set(cx-size/2,cy-size/2,cx+size/2,cy+size/2)
            p.color=Color.WHITE;p.alpha=rowAlpha;c.drawBitmap(row.item.icon,null,iconRect,p);c.restoreToCount(save)
            GlassMaterial.edge(c,p,rect,rad,materialTheme,rowAlpha,host.resources.displayMetrics.density)
            if(horizontalLayout){
                text.textAlign=Paint.Align.LEFT;text.textSize=dp(12f).coerceAtMost(rect.height()*.4f)
                val label=android.text.TextUtils.ellipsize(row.item.name+" · "+(row.target*100).roundToInt()+"%",android.text.TextPaint(text),(rect.width()-rect.height()-dp(14f)).coerceAtLeast(0f),android.text.TextUtils.TruncateAt.END)
                val x=rect.left+dp(12f);val y=rect.centerY()-(text.ascent()+text.descent())/2f
                val saved=c.save();clip.reset();clip.addRoundRect(rect,rad,rad,Path.Direction.CW);c.clipPath(clip)
                val dark=c.save();c.clipPath(fill);text.color=Color.argb(rowAlpha,65,65,72);c.drawText(label.toString(),x,y,text);c.restoreToCount(dark)
                val light=c.save();c.clipOutPath(fill);text.color=Color.argb(rowAlpha,245,245,250);c.drawText(label.toString(),x,y,text);c.restoreToCount(light);c.restoreToCount(saved)
                text.textAlign=Paint.Align.CENTER;continue
            }
            text.textSize=dp(11f);text.color=Color.argb(rowAlpha,250,250,250);c.drawText("${(row.target*100).roundToInt()}%",slot.centerX(),slot.top-dp(10f),text)
            text.textSize=dp(10f)
            val label=android.text.TextUtils.ellipsize(row.item.name,android.text.TextPaint(text),slot.width(),android.text.TextUtils.TruncateAt.END)
            c.drawText(label.toString(),slot.centerX(),slot.bottom+dp(18f),text)
        }
        text.textSize=dp(11f)
        if(status=="Volume change rejected")c.drawText(status,box.centerX(),box.bottom-dp(45f),text)
        text.color=Color.argb(a,240,240,245)
        c.drawText("${page+1} / ${(rows.size+3)/4}",box.centerX(),previous.centerY()+dp(4f),text)
        p.color=Color.argb(a,240,240,245);p.strokeWidth=dp(2f);p.strokeCap=Paint.Cap.ROUND
        if(page>0){val x=previous.centerX();val y=previous.centerY();c.drawLine(x+dp(3f),y-dp(5f),x-dp(2f),y,p);c.drawLine(x-dp(2f),y,x+dp(3f),y+dp(5f),p)}
        if((page+1)*4<rows.size){val x=next.centerX();val y=next.centerY();c.drawLine(x-dp(3f),y-dp(5f),x+dp(2f),y,p);c.drawLine(x+dp(2f),y,x-dp(3f),y+dp(5f),p)}
    }
    private fun adjust(row:Row,x:Float,y:Float){
        val slot=slots[rows.indexOf(row)%4]
        val raw=if(horizontalLayout)(slot.right-x)/slot.width().coerceAtLeast(1f) else (slot.bottom-y)/slot.height().coerceAtLeast(1f)
        val value=(raw.coerceIn(0f,1f)*100).roundToInt()
        row.stretchTarget=when{raw>1f->((raw-1f)*4f).coerceAtMost(1f);raw<0f->(raw*4f).coerceAtLeast(-1f);else->((value/100f-row.target)*5f).coerceIn(-1f,1f)}
        row.stretchUntil=SystemClock.uptimeMillis()+115L
        row.target=value/100f;send(row,value);start();host.invalidate()
    }
    fun touch(e:MotionEvent){
        activity()
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{
                downButton=when{previous.contains(e.x,e.y)->-1;next.contains(e.x,e.y)->1;else->0}
                val i=slots.indexOfFirst{it.contains(e.x,e.y)}
                drag=if(i>=0)rows.getOrNull(page*4+i)else null
                drag?.let{adjust(it,e.x,e.y)}
            }
            MotionEvent.ACTION_MOVE->drag?.let{adjust(it,e.x,e.y)}
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{
                if(e.actionMasked==MotionEvent.ACTION_UP && drag==null){
                    if(downButton<0 && previous.contains(e.x,e.y))page=(page-1).coerceAtLeast(0)
                    if(downButton>0 && next.contains(e.x,e.y))page=(page+1).coerceAtMost(((rows.size-1).coerceAtLeast(0))/4)
                }
                drag?.let{it.stretchTarget=0f;it.stretchUntil=0L};start()
                drag=null;downButton=0;host.invalidate();refresh(true)
            }
        }
    }
}
