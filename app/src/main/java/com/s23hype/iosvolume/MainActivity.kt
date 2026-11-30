package com.s23hype.iosvolume

import android.app.Activity
import android.os.Bundle
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*

class MainActivity : Activity() {
    private lateinit var preview: PositionPreview
    private lateinit var left: Button
    private lateinit var right: Button
    private lateinit var height: SeekBar
    private lateinit var cyan: Switch
    private lateinit var motion: RadioGroup
    private lateinit var startup: RadioGroup
    private lateinit var appsEnabled:Switch
    private lateinit var chooseApps:Button
    private lateinit var themes:RadioGroup
    private lateinit var body:LinearLayout
    private val panels=mutableListOf<LinearLayout>()
    private var blurListener:java.util.function.Consumer<Boolean>?=null
    private var blurSupported=false
    private var state = VolumeSettings()
    private var updating = false
    private fun dp(v: Int) = (v*resources.displayMetrics.density+.5f).toInt()
    private fun update(next: VolumeSettings) {
        state=next
        VolumeSettings.save(this,state)
        render()
    }
    private fun panelBackground():android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply{
            cornerRadius=dp(23).toFloat()
            setColor(if(state.theme==0)0x35dce5f3 else 0x170d1724)
            if(state.theme==0)setStroke(dp(1),0x38ffffff)
        }
    private fun applyTheme(){
        val frosted=state.theme==0
        body.background=android.graphics.drawable.ColorDrawable(if(blurSupported)Color.TRANSPARENT else 0xff111722.toInt())
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(if(blurSupported) (if(frosted)0x99303946.toInt() else 0x77202b38) else 0xff111722.toInt()))
        runCatching{window.setBackgroundBlurRadius(if(blurSupported)dp(if(frosted)30 else 24)else 0)}
        panels.forEach{it.background=panelBackground()}
    }
    override fun onDestroy(){
        blurListener?.let{runCatching{windowManager.removeCrossWindowBlurEnabledListener(it)}}
        super.onDestroy()
    }
    private fun render() {
        updating=true
        left.alpha=if(state.right) .55f else 1f
        right.alpha=if(state.right) 1f else .55f
        height.progress=(state.height*100).toInt()
        cyan.isChecked=state.cyan
        motion.check(4100+state.motion)
        startup.check(if(state.thinFirst)4200 else 4201)
        appsEnabled.isChecked=state.appVolume
        chooseApps.isEnabled=state.appVolume
        chooseApps.text="Choose apps (${state.appPackages.size})"
        themes.check(4300+state.theme)
        applyTheme()
        preview.state=state; preview.invalidate()
        updating=false
    }
    private fun pickApps(){
        val intent=android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        val apps=packageManager.queryIntentActivities(intent,0).distinctBy{it.activityInfo.packageName}
            .filter{it.activityInfo.packageName!=packageName}.sortedBy{it.loadLabel(packageManager).toString().lowercase()}
        val selected=state.appPackages.toMutableSet()
        android.app.AlertDialog.Builder(this).setTitle("Individual app volume")
            .setMultiChoiceItems(apps.map{it.loadLabel(packageManager).toString()}.toTypedArray(),BooleanArray(apps.size){apps[it].activityInfo.packageName in selected}){_,i,checked->
                val pkg=apps[i].activityInfo.packageName
                if(checked)selected.add(pkg) else selected.remove(pkg)
            }.setNegativeButton("Cancel",null).setPositiveButton("Save"){_,_->update(state.copy(appPackages=selected.toSet()))}.show()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        state=VolumeSettings.local(this)
        window.statusBarColor=Color.TRANSPARENT; window.navigationBarColor=Color.TRANSPARENT
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        blurSupported=runCatching{windowManager.isCrossWindowBlurEnabled}.getOrDefault(false)
        val scroll=ScrollView(this)
        body=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(22),dp(36),dp(22),dp(24)) }
        fun text(t: String, size: Float, color: Int=Color.WHITE): TextView = TextView(this).apply { text=t; textSize=size; setTextColor(color) }
        body.addView(text("iOSVolume",30f).apply{typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)})
        val themePanel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(12),dp(16),dp(12))}
        panels.add(themePanel)
        body.addView(themePanel,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(18);bottomMargin=dp(20)})
        themePanel.addView(text("Glass theme",18f))
        themes=RadioGroup(this).apply{
            orientation=RadioGroup.VERTICAL
            listOf("Frosted Glass","Live Blur").forEachIndexed{i,title->
                addView(RadioButton(this@MainActivity).apply{id=4300+i;text=title;setTextColor(Color.WHITE)})
            }
            setOnCheckedChangeListener{_,id->if(!updating && id in 4300..4301)update(state.copy(theme=id-4300))}
        }
        themePanel.addView(themes)
        themePanel.addView(text("Applies to settings and both volume menus.",13f,0xffd0d5df.toInt()))
        body.addView(text("Position",17f))
        preview=PositionPreview(this) { update(it) }
        body.addView(preview,LinearLayout.LayoutParams(-1,dp(270)))
        body.addView(text("Drag the capsule to either edge and choose its height.",13f,0xffaaaaaa.toInt()))
        val row=LinearLayout(this)
        left=Button(this).apply { text="Left"; setOnClickListener { update(state.copy(right=false)) } }
        right=Button(this).apply { text="Right"; setOnClickListener { update(state.copy(right=true)) } }
        row.addView(left,LinearLayout.LayoutParams(0,dp(52),1f)); row.addView(right,LinearLayout.LayoutParams(0,dp(52),1f)); body.addView(row)
        body.addView(text("Vertical position",16f))
        height=SeekBar(this).apply { max=100; contentDescription="Vertical position"; setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar:SeekBar?,progress:Int,fromUser:Boolean) { if(fromUser&&!updating) update(state.copy(height=progress/100f)) }
            override fun onStartTrackingTouch(bar:SeekBar?) {}
            override fun onStopTrackingTouch(bar:SeekBar?) {}
        }) }
        body.addView(height)
        cyan=Switch(this).apply { text="Cyan speaker icon"; setTextColor(Color.WHITE); setOnCheckedChangeListener { _,checked -> if(!updating) update(state.copy(cyan=checked)) } }
        body.addView(cyan)
        body.addView(text("First volume bar",18f))
        startup=RadioGroup(this).apply {
            orientation=RadioGroup.VERTICAL
            listOf("Thin bar first", "Full bar first (iOS behavior)").forEachIndexed { i,title ->
                addView(RadioButton(this@MainActivity).apply { id=4200+i;text=title;setTextColor(Color.WHITE) })
            }
            setOnCheckedChangeListener { _,id -> if(!updating && id in 4200..4201)update(state.copy(thinFirst=id==4200)) }
        }
        body.addView(startup)
        body.addView(text("Full bar first: the next volume-button press shrinks it to the edge. Tap the thin bar to expand.",13f,0xffaaaaaa.toInt()))
        body.addView(text("Volume animation",18f))
        motion=RadioGroup(this).apply {
            orientation=RadioGroup.VERTICAL
            listOf("Classic", "Liquid wave", "Liquid wave + particles").forEachIndexed { i, title ->
                addView(RadioButton(this@MainActivity).apply { id=4100+i; text=title; setTextColor(Color.WHITE) })
            }
            setOnCheckedChangeListener { _, id -> if(!updating && id in 4100..4102) update(state.copy(motion=id-4100)) }
        }
        body.addView(motion)
        body.addView(text("Applies to the system volume capsule and expanded mixer.",13f,0xffaaaaaa.toInt()))
        body.addView(text("Individual app volume",18f))
        appsEnabled=Switch(this).apply { text="Enable individual app volume";setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(state.copy(appVolume=checked))} }
        body.addView(appsEnabled)
        chooseApps=Button(this).apply { setOnClickListener{pickApps()} }
        body.addView(chooseApps)
        body.addView(text("Open the volume mixer and tap Apps. Playing apps appear automatically; selected apps remain available.",13f,0xffaaaaaa.toInt()))
        body.addView(text("Changes apply live. Enable System UI in LSPosed once to activate the module.",13f,0xffaaaaaa.toInt()))
        body.addView(text("Made by s23_hype · GlassLayer / drdisagree",12f,0xff888888.toInt()))
        scroll.addView(body); setContentView(scroll); render()
        blurListener=java.util.function.Consumer<Boolean>{enabled->runOnUiThread{if(!isDestroyed){blurSupported=enabled;applyTheme()}}}
        runCatching{windowManager.addCrossWindowBlurEnabledListener(mainExecutor,blurListener!!)}
    }
}
private class PositionPreview(context: Context, val changed:(VolumeSettings)->Unit):View(context) {
    var state=VolumeSettings()
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val phone=RectF()
    private val capsule=RectF()
    private val clip=Path()
    private val speaker=SpeakerGlyph()
    override fun onDraw(c: Canvas) {
        val h=height*.94f; val w=h*.48f
        phone.set(width/2f-w/2f,height*.03f,width/2f+w/2f,height*.03f+h)
        val radius=w*.12f
        p.shader=LinearGradient(phone.left,phone.top,phone.right,phone.bottom,intArrayOf(0xff263550.toInt(),0xff55516b.toInt(),0xff1d4650.toInt()),null,Shader.TileMode.CLAMP)
        c.drawRoundRect(phone,radius,radius,p);p.shader=null
        val barW=w*(if(state.thinFirst).023f else .15f); val barH=h*.25f
        val x=if(state.right) phone.right-barW-w*.035f else phone.left+w*.035f
        val top=phone.top+h*.065f+(h*.83f-barH)*state.height
        capsule.set(x,top,x+barW,top+barH)
        GlassMaterial.surface(c,p,capsule,barW/2,null,state.theme,255,1f)
        GlassMaterial.edge(c,p,capsule,barW/2,state.theme,255,resources.displayMetrics.density)
        clip.reset(); clip.addRoundRect(capsule,barW/2,barW/2,Path.Direction.CW)
        val save=c.save(); c.clipPath(clip); p.color=Color.WHITE; c.drawRect(x,top+barH*.48f,x+barW,top+barH,p); c.restoreToCount(save)
        p.color=if(state.cyan) 0xff00bed7.toInt() else 0xff777777.toInt()
        if(!state.thinFirst)speaker.draw(c,capsule.centerX(),capsule.bottom-barH*.22f,barW/58f*.95f,.52f,p.color)
    }
    override fun onTouchEvent(e: MotionEvent):Boolean {
        if(e.actionMasked==MotionEvent.ACTION_DOWN || e.actionMasked==MotionEvent.ACTION_MOVE) {
            parent.requestDisallowInterceptTouchEvent(true)
            val h=phone.height()
            if(h>0) changed(state.copy(right=e.x>phone.centerX(),height=((e.y-phone.top-h*.065f-h*.125f)/(h*.58f)).coerceIn(0f,1f)))
            return true
        }
        if(e.actionMasked==MotionEvent.ACTION_UP || e.actionMasked==MotionEvent.ACTION_CANCEL) { parent.requestDisallowInterceptTouchEvent(false); performClick(); return true }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}
