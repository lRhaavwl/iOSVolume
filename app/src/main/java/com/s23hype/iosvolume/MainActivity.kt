package com.s23hype.iosvolume

import android.animation.ValueAnimator
import android.app.Activity
import android.os.Bundle
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.*
import kotlin.math.*

class MainActivity : Activity() {
    private lateinit var preview: PositionPreview
    private lateinit var side: GlassChoice
    private lateinit var landscapeSide:GlassChoice
    private lateinit var landscapeX:SeekBar
    private lateinit var landscapeXLabel:TextView
    private lateinit var matchMixer:Switch
    private lateinit var themeChoice: GlassChoice
    private lateinit var sliderChoice:GlassChoice
    private lateinit var backgroundChoice:GlassChoice
    private lateinit var strengthChoice:GlassChoice
    private lateinit var refractionSlider:SeekBar
    private lateinit var blurRadiusSlider:SeekBar
    private lateinit var refractionLabel:TextView
    private lateinit var blurRadiusLabel:TextView
    private lateinit var liquidBlur:Switch
    private lateinit var glowChoice:GlassChoice
    private lateinit var glowSlider:SeekBar
    private lateinit var glowLabel:TextView
    private lateinit var fillButton:Button
    private lateinit var iconButton:Button
    private lateinit var tintButton:Button
    private lateinit var glowButton:Button
    private lateinit var safeGlass:Switch
    private lateinit var startup: GlassChoice
    private lateinit var barStyle: GlassChoice
    private lateinit var motion: GlassChoice
    private lateinit var height: SeekBar
    private lateinit var cyan: Switch
    private lateinit var appsEnabled: Switch
    private lateinit var chooseApps: Button
    private lateinit var showTabs:Switch
    private lateinit var showSystem:Switch
    private lateinit var showModes:Switch
    private lateinit var mediaDuringCalls:Switch
    private lateinit var lockscreenBar:Switch
    private lateinit var keepFull:Switch
    private lateinit var showPercent:Switch
    private lateinit var stepHaptics:Switch
    private lateinit var batteryGlass:Switch
    private lateinit var hudDuration:GlassChoice
    private lateinit var compactSizeSwitch:Switch
    private lateinit var bodyRefractionSwitch:Switch
    private lateinit var fluidMotionSwitch:Switch
    private lateinit var holdExpandSwitch:Switch
    private lateinit var volumeTitleSwitch:Switch
    private lateinit var pressDepthSwitch:Switch
    private lateinit var darkRimSwitch:Switch
    private lateinit var body: LinearLayout
    private lateinit var screenScroll:ScrollView
    private lateinit var menu:LinearLayout
    private lateinit var hero:View
    private lateinit var pageTitle:TextView
    private lateinit var backButton:View
    private lateinit var opticsPreview:PositionPreview
    private val extraLabels=ArrayList<TextView>()
    private val extraSliders=ArrayList<SeekBar>()
    private var pageSerial=0
    private lateinit var footer:View
    private val pageGroups=linkedMapOf<Int,MutableList<View>>()
    private var currentPage=0
    private val pageNames=listOf("Overview","Appearance","Colors & lighting","Layout & motion","Volume controls","About")
    private lateinit var atmosphere: SettingsAtmosphere
    private val panels=mutableListOf<LinearLayout>()
    private val glassViews=mutableListOf<View>()
    private var blurListener:java.util.function.Consumer<Boolean>?=null
    private var blurSupported=false
    private var settings=VolumeSettings()
    private val saveHandler=android.os.Handler(android.os.Looper.getMainLooper())
    private var savePending=false
    private val saveLatest=Runnable{savePending=false;VolumeSettings.save(this,settings)}
    private fun flushSettings(){if(savePending){saveHandler.removeCallbacks(saveLatest);saveLatest.run()}}
    private var updating=false
    private var themeBlend=0f
    private var themeAnimator:ValueAnimator?=null
    private var entrancePlayed=false
    private var welcome:WelcomeFlow?=null
    private fun tr(s:String)=UiText.tr(this,s)
    private fun dp(v:Int)=(v*resources.displayMetrics.density+.5f).toInt()
    private fun update(next:VolumeSettings,animate:Boolean=true){
        if(next==settings)return
        val changedTheme=next.theme!=settings.theme
        settings=next
        if(animate){saveHandler.removeCallbacks(saveLatest);saveLatest.run()}
        else if(!savePending){savePending=true;saveHandler.postDelayed(saveLatest,70L)}
        render(animate)
        if(changedTheme)animateTheme(settings.theme.toFloat())
    }
    private fun materialFor(view:View,radius:Float):android.graphics.drawable.Drawable =
        SettingsGlassDrawable(view,radius,{settings.theme},{atmosphere.sourceFor(view)})
    private fun applyTheme(){
        val theme=settings.theme
        val color=Color.argb(if(blurSupported)when(theme){0->165;1->115;else->150} else 255,4,6,10)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(color))
        atmosphere.setMaterial(theme.toFloat(),blurSupported)
        glassViews.forEach{it.invalidate()}
        listOf(themeChoice,sliderChoice,backgroundChoice,strengthChoice,side,landscapeSide,startup,barStyle,motion,glowChoice,hudDuration).forEach{it.material=theme.toFloat()}
    }
    private fun animateTheme(target:Float){
        themeAnimator?.cancel()
        applyTheme()
        body.alpha=.82f
        body.animate().alpha(1f).setDuration(320L).setInterpolator(PathInterpolator(.22f,.72f,.25f,1f)).start()
        runCatching{window.setBackgroundBlurRadius(if(blurSupported)dp(blurRadius())else 0)}
    }
    private fun blurRadius()=when(settings.theme){0->42;1->28;else->8}
    private fun render(animate:Boolean=true){
        updating=true
        side.select(if(settings.right)1 else 0,animate)
        val special=settings.horizontalBar
        side.visibility=if(special)View.GONE else View.VISIBLE
        landscapeSide.visibility=if(special)View.VISIBLE else View.GONE
        landscapeX.visibility=if(special)View.VISIBLE else View.GONE
        landscapeXLabel.visibility=if(special)View.VISIBLE else View.GONE
        val x=settings.landscapePositionX
        landscapeSide.select(if(x<.25f)0 else if(x>.75f)2 else 1,animate)
        if(landscapeX.progress!=(x*100).toInt())landscapeX.progress=(x*100).toInt()
        landscapeXLabel.text="${tr("Horizontal position")} · ${(x*100).toInt()}%"
        themeChoice.select(settings.theme,animate)
        sliderChoice.select(settings.sliderTheme,animate)
        backgroundChoice.select(settings.resolvedMixerTheme,animate)
        matchMixer.isChecked=settings.matchMixer
        backgroundChoice.alpha=if(settings.matchMixer).65f else 1f
        strengthChoice.select(settings.glassStrength,animate)
        refractionSlider.progress=settings.refractionPercent
        val values=listOf(settings.reflectionPercent,settings.rimPercent,settings.depthPercent,settings.tintPercent)
        val names=listOf("Reflection", "Rim brightness", "Shadow depth", "Tint strength").map{tr(it)}
        for(i in extraSliders.indices){extraSliders[i].progress=values[i];extraLabels[i].text="${names[i]}  ·  ${values[i]}%"}
        blurRadiusSlider.progress=settings.blurRadiusDp
        refractionLabel.text="${tr("Refraction")} · ${settings.refractionPercent}%"
        blurRadiusLabel.text="${tr("Blur radius")} · ${settings.blurRadiusDp} dp"
        liquidBlur.isChecked=settings.liquidBlur
        glowChoice.select(settings.glowStyle,animate)
        glowSlider.progress=settings.glowIntensity
        glowSlider.isEnabled=settings.glowStyle!=0
        glowSlider.alpha=if(settings.glowStyle!=0)1f else .45f
        glowLabel.text="${tr("Glow intensity")} · ${settings.glowIntensity}%"
        startup.select(if(settings.thinFirst && !settings.keepFull)0 else 1,animate)
        startup.isEnabled=!settings.keepFull
        startup.alpha=if(settings.keepFull).45f else 1f
        for(i in 0 until startup.childCount)startup.getChildAt(i).isEnabled=!settings.keepFull
        keepFull.isChecked=settings.keepFull
        showPercent.isChecked=settings.showPercent
        stepHaptics.isChecked=settings.stepHaptics
        batteryGlass.isChecked=settings.batteryGlass
        hudDuration.select(settings.hudDuration,animate)
        compactSizeSwitch.isChecked=settings.compactSize
        bodyRefractionSwitch.isChecked=settings.bodyRefraction
        fluidMotionSwitch.isChecked=settings.fluidMotion
        holdExpandSwitch.isChecked=settings.holdExpand
        volumeTitleSwitch.isChecked=settings.volumeTitle
        pressDepthSwitch.isChecked=settings.pressDepth
        darkRimSwitch.isChecked=settings.darkRim
        barStyle.select(if(!settings.horizontalBar)0 else if(settings.portraitLandscape)2 else 1,animate)
        motion.select(settings.motion,animate)
        val y=if(special)settings.landscapeY else settings.height
        if(height.progress!=(y*100).toInt())height.progress=(y*100).toInt()
        cyan.isChecked=settings.cyan
        safeGlass.isChecked=settings.safeGlass
        fillButton.text="${tr("Bar fill")} · ${colorLabel(settings.fillColor)}"
        iconButton.text="${tr("Icons")} · ${if(settings.cyan)tr("Cyan") else colorLabel(settings.iconColor)}"
        tintButton.text="${tr("Glass tint")} · ${colorLabel(settings.glassTint)}"
        glowButton.text="${tr("Glow color")} · ${colorLabel(settings.customGlow)}"
        appsEnabled.isChecked=settings.appVolume
        showTabs.isChecked=settings.showMixerTabs
        showSystem.isChecked=settings.showSystemVolume
        showModes.isChecked=settings.showSoundModes
        mediaDuringCalls.isChecked=settings.mediaDuringCalls
        lockscreenBar.isChecked=settings.lockscreenBar
        chooseApps.isEnabled=settings.appVolume
        chooseApps.alpha=if(settings.appVolume)1f else .45f
        chooseApps.text="${tr("Choose apps")} · ${settings.appPackages.size}"
        preview.applySettings(settings.copy(thinFirst=settings.thinFirst && !settings.keepFull),animate)
        opticsPreview.applySettings(settings.copy(thinFirst=false),animate)
        updating=false
    }
    private fun colorLabel(color:Int):String=if(color==0)tr("Auto") else String.format(java.util.Locale.US,"#%06X",color and 0xffffff)
    private fun chooseColor(title:String,current:Int,defaultColor:Int,change:(Int)->Unit){
        val dialog=android.app.Dialog(this)
        val layout=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(18),dp(20),dp(18));background=shape(0xff161c28.toInt(),28,0xff3d495b.toInt())}
        layout.addView(text(title,23f,Color.WHITE,true))
        layout.addView(text("Choose any color",12f,0xffa7b5ca.toInt()).apply{setPadding(0,dp(4),0,dp(14))})
        var chosen=if(current==0)0xfffafaf8.toInt()else current
        var editing=false
        val hsv=FloatArray(3);Color.colorToHSV(chosen,hsv)
        val sample=text(colorLabel(chosen),18f,Color.BLACK,true).apply{gravity=Gravity.CENTER;background=shape(chosen,18)}
        layout.addView(sample,LinearLayout.LayoutParams(-1,dp(76)))
        val field=EditText(this).apply{isSingleLine=true;hint="#RRGGBB";setTextColor(Color.WHITE);setHintTextColor(0xff9caabf.toInt());setText(colorLabel(chosen));inputType=android.text.InputType.TYPE_CLASS_TEXT;setPadding(dp(13),0,dp(13),0);background=shape(0xff232c39.toInt(),14)}
        layout.addView(field,LinearLayout.LayoutParams(-1,dp(49)).apply{topMargin=dp(12)})
        val names=listOf("Hue","Saturation","Brightness").map{tr(it)}
        val bars=ArrayList<SeekBar>()
        val labels=ArrayList<TextView>()
        fun redraw(fromField:Boolean=false){
            sample.background=shape(chosen,18);sample.text=colorLabel(chosen);sample.setTextColor(if(Color.luminance(chosen)>.45f)Color.BLACK else Color.WHITE)
            editing=true
            if(!fromField){field.setText(colorLabel(chosen));field.setSelection(field.text.length)}
            for(i in bars.indices){bars[i].progress=if(i==0)hsv[i].roundToInt().coerceIn(0,359)else (hsv[i]*100).roundToInt();labels[i].text=names[i]+"  "+bars[i].progress+(if(i==0)"°" else "%")}
            editing=false
        }
        for(i in 0..2){
            val label=text(names[i],12f,0xffbdcadb.toInt(),true);labels.add(label)
            layout.addView(label,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(10)})
            val bar=GlassSeekBar(this).apply{max=if(i==0)359 else 100;contentDescription=names[i];hueTrack=i==0}
            bars.add(bar);layout.addView(bar,LinearLayout.LayoutParams(-1,dp(34)))
            bar.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onProgressChanged(view:SeekBar?,progress:Int,fromUser:Boolean){if(fromUser && !editing){hsv[i]=if(i==0)progress.toFloat()else progress/100f;chosen=Color.HSVToColor(hsv);redraw()}}
                override fun onStartTrackingTouch(view:SeekBar?){}
                override fun onStopTrackingTouch(view:SeekBar?){}
            })
        }
        val swatches=intArrayOf(0xfffafaf8.toInt(),0xff00b9d7.toInt(),0xff347bff.toInt(),0xffa66aff.toInt(),0xffed75bd.toInt(),0xff32c875.toInt(),0xffff9a35.toInt(),0xfff54852.toInt(),0xff111111.toInt())
        for(row in swatches.toList().chunked(5)){
            val line=LinearLayout(this).apply{gravity=Gravity.CENTER;orientation=LinearLayout.HORIZONTAL}
            for(color in row){val swatch=View(this).apply{background=shape(color,50,0x55ffffff);contentDescription=colorLabel(color);isClickable=true;isFocusable=true;setOnClickListener{chosen=color;Color.colorToHSV(chosen,hsv);redraw();performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)}}
                line.addView(swatch,LinearLayout.LayoutParams(0,dp(29),1f).apply{setMargins(dp(2),dp(2),dp(2),dp(2))})}
            layout.addView(line,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(10)})
        }
        field.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){if(editing)return;val raw=s.toString().trim().removePrefix("#");if(raw.length==6){val next=runCatching{Color.parseColor("#"+raw)}.getOrNull();if(next!=null){chosen=next;Color.colorToHSV(chosen,hsv);redraw(true)}}}
            override fun afterTextChanged(s:android.text.Editable?){}
        })
        layout.addView(action("System accent"){chosen=getColor(android.R.color.system_accent1_500);Color.colorToHSV(chosen,hsv);redraw()},LinearLayout.LayoutParams(-1,dp(44)).apply{topMargin=dp(9)})
        val actions=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        actions.addView(action("Reset"){change(defaultColor);dialog.dismiss()},LinearLayout.LayoutParams(0,dp(45),1f).apply{rightMargin=dp(6)})
        actions.addView(action("Cancel"){dialog.dismiss()},LinearLayout.LayoutParams(0,dp(45),1f).apply{rightMargin=dp(6)})
        actions.addView(action("Apply"){
            val raw=field.text.toString().trim().removePrefix("#")
            val valid=if(raw.length==6)runCatching{Color.parseColor("#"+raw)}.getOrNull()else null
            if(valid==null)field.error=tr("Enter six hex digits") else {change(valid);dialog.dismiss()}
        }.apply{background=shape(0xff91b7ff.toInt(),16);setTextColor(0xff0d1b32.toInt())},LinearLayout.LayoutParams(0,dp(45),1f))
        layout.addView(actions,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(12)})
        val scroll=ScrollView(this).apply{isVerticalScrollBarEnabled=false;addView(layout)}
        dialog.setContentView(scroll);redraw();dialog.show()
        dialog.window?.apply{setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));setLayout((resources.displayMetrics.widthPixels-dp(32)).coerceAtMost(dp(430)),WindowManager.LayoutParams.WRAP_CONTENT);setDimAmount(.65f);setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)}
        layout.alpha=0f;layout.scaleX=.94f;layout.scaleY=.94f;layout.translationY=dp(18).toFloat()
        layout.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(290L).setInterpolator(PathInterpolator(.2f,.8f,.25f,1f)).start()
    }
    private fun pickApps(){
        val intent=android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        val apps=packageManager.queryIntentActivities(intent,0).distinctBy{it.activityInfo.packageName}
            .filter{it.activityInfo.packageName!=packageName}.sortedBy{it.loadLabel(packageManager).toString().lowercase()}
        val selected=settings.appPackages.toMutableSet()
        android.app.AlertDialog.Builder(this).setTitle(tr("Individual app volume"))
            .setMultiChoiceItems(apps.map{it.loadLabel(packageManager).toString()}.toTypedArray(),BooleanArray(apps.size){apps[it].activityInfo.packageName in selected}){_,i,checked->
                val pkg=apps[i].activityInfo.packageName
                if(checked)selected.add(pkg)else selected.remove(pkg)
            }.setNegativeButton(tr("Cancel"),null).setPositiveButton(tr("Save")){_,_->update(settings.copy(appPackages=selected.toSet()))}.show()
    }
    private fun text(label:String,size:Float,color:Int=Color.WHITE,medium:Boolean=false)=TextView(this).apply{
        text=tr(label);textSize=size;setTextColor(color);includeFontPadding=false;gravity=Gravity.START or Gravity.CENTER_VERTICAL
        setLineSpacing(dp(2).toFloat(),1f)
        typeface=Typeface.create(if(medium)"sans-serif-medium" else "sans-serif",Typeface.NORMAL)
    }
    private fun section(title:String):LinearLayout{
        val group=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL;setPadding(dp(18),dp(17),dp(18),dp(17))
        }
        panels.add(group);glassViews.add(group)
        group.background=materialFor(group,24f)
        group.elevation=0f
        body.addView(group,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(15)})
        group.addView(text(title,19f,Color.WHITE,true),LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(12)})
        return group
    }
    private fun shape(color:Int,radius:Int=20,stroke:Int=0):GradientDrawable=GradientDrawable().apply{
        setColor(color);cornerRadius=dp(radius).toFloat();if(stroke!=0)setStroke(dp(1),stroke)
    }
    private fun menuRow(title:String,subtitle:String,symbol:String,page:Int):View{
        val line=LinearLayout(this).apply{
            orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(15),dp(13),dp(15),dp(13))
            background=RippleDrawable(ColorStateList.valueOf(0x24ffffff),shape(0xff171b25.toInt(),22,0xff292f3b.toInt()),null)
            isClickable=true;isFocusable=true;contentDescription="${tr(title)}, ${tr(subtitle)}"
            setOnClickListener{performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);showPage(page,true)}
            setOnTouchListener{v,event->when(event.actionMasked){
                MotionEvent.ACTION_DOWN->v.animate().scaleX(.975f).scaleY(.975f).setDuration(100).start()
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->v.animate().scaleX(1f).scaleY(1f).setDuration(250).setInterpolator(android.view.animation.OvershootInterpolator(.9f)).start()
            };false}
        }
        line.addView(text(symbol,22f,0xffb7d4ff.toInt(),true).apply{gravity=Gravity.CENTER;background=shape(0xff26344a.toInt(),14)},LinearLayout.LayoutParams(dp(46),dp(46)))
        val labels=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.START or Gravity.CENTER_VERTICAL;setPaddingRelative(dp(13),0,dp(8),0)}
        labels.addView(text(title,16f,Color.WHITE,true));labels.addView(text(subtitle,12f,0xffa0a9ba.toInt()).apply{setPadding(0,dp(3),0,0)})
        line.addView(labels,LinearLayout.LayoutParams(0,-2,1f))
        line.addView(MenuChevron(this,false),LinearLayout.LayoutParams(dp(24),dp(44)))
        return line
    }
    private fun showPage(page:Int,animate:Boolean){
        val previous=currentPage
        currentPage=page.coerceIn(0,pageNames.lastIndex)
        val token=++pageSerial
        pageTitle.text=if(currentPage==0)"iOSVolume" else tr(pageNames[currentPage])
        backButton.visibility=if(currentPage==0)View.INVISIBLE else View.VISIBLE
        hero.visibility=if(currentPage==0)View.VISIBLE else View.GONE
        menu.visibility=if(currentPage==0)View.VISIBLE else View.GONE
        footer.visibility=if(currentPage==0 || currentPage==5)View.VISIBLE else View.GONE
        val visible=pageGroups[currentPage].orEmpty()
        for(group in panels){group.animate().cancel();group.alpha=1f;group.translationY=0f;group.scaleX=1f;group.scaleY=1f;group.visibility=if(group in visible)View.VISIBLE else View.GONE}
        if(currentPage!=3)preview.stopDemo()
        if(currentPage!=1)opticsPreview.stopDemo()
        val entering=if(currentPage==0)listOf(hero)+ (0 until menu.childCount).map{menu.getChildAt(it)} else visible
        val direction=if(currentPage==0 && previous!=0)-1f else 1f
        for(v in entering){v.animate().cancel();v.alpha=1f;v.translationX=0f;v.translationY=0f;v.scaleX=1f;v.scaleY=1f}
        body.requestLayout()
        screenScroll.post{
            if(token!=pageSerial || isDestroyed)return@post
            screenScroll.scrollTo(0,0)
            if(animate && ValueAnimator.areAnimatorsEnabled()){
                entering.forEachIndexed{i,v->
                    v.alpha=0f;v.translationX=dp(36)*direction;v.translationY=dp(12).toFloat();v.scaleX=.96f;v.scaleY=.96f
                    v.animate().alpha(1f).translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setStartDelay((i*45L).coerceAtMost(180L)).setDuration(420L).setInterpolator(PathInterpolator(.16f,.86f,.24f,1f)).start()
                }
                pageTitle.animate().cancel();pageTitle.alpha=.35f;pageTitle.translationX=dp(8)*direction
                pageTitle.animate().alpha(1f).translationX(0f).setDuration(330L).start()
                if(currentPage==1)opticsPreview.playDemo() else if(currentPage==3)preview.playDemo()
            }
        }
    }
    private fun action(label:String,onClick:()->Unit)=Button(this).apply{
        text=tr(label);isAllCaps=false;textSize=14f;setTextColor(Color.WHITE);includeFontPadding=false;gravity=Gravity.CENTER;maxLines=2
        setAutoSizeTextTypeUniformWithConfiguration(11,14,1,android.util.TypedValue.COMPLEX_UNIT_SP)
        minHeight=0;minimumHeight=0;setPadding(dp(14),0,dp(14),0)
        val bg=shape(0xff242b38.toInt(),16,0xff384151.toInt())
        background=RippleDrawable(ColorStateList.valueOf(0x30ffffff),bg,null)
        setOnTouchListener{v,e->
            when(e.actionMasked){MotionEvent.ACTION_DOWN->v.animate().scaleX(.96f).scaleY(.94f).setDuration(110L).start()
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->v.animate().scaleX(1f).scaleY(1f).setDuration(280L).setInterpolator(android.view.animation.OvershootInterpolator(.8f)).start()};false
        }
        setOnClickListener{performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);onClick()}
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        settings=VolumeSettings.local(this);themeBlend=settings.theme.toFloat()
        window.statusBarColor=Color.TRANSPARENT;window.navigationBarColor=Color.TRANSPARENT
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        window.decorView.systemUiVisibility=0
        blurSupported=runCatching{windowManager.isCrossWindowBlurEnabled}.getOrDefault(false)
        val root=FrameLayout(this)
        root.post{RefreshTarget.apply(window,root)}
        atmosphere=SettingsAtmosphere(this)
        root.addView(atmosphere,FrameLayout.LayoutParams(-1,-1))
        val shell=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        root.addView(shell,FrameLayout.LayoutParams(-1,-1))
        val scroll=ScrollView(this).apply{isFillViewport=true;isVerticalScrollBarEnabled=false;clipToPadding=false};screenScroll=scroll
        body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(18),dp(8),dp(18),dp(24))}
        scroll.addView(body,FrameLayout.LayoutParams(-1,-2));shell.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        root.setOnApplyWindowInsetsListener{_,insets->
            val bars=insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            shell.setPadding(bars.left,bars.top,bars.right,bars.bottom)
            insets
        }
        val toolbar=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(18),dp(6),dp(18),dp(8));background=shape(0xff10151e.toInt(),0)}
        backButton=MenuChevron(this,true).apply{contentDescription=tr("Back to menu");isClickable=true;isFocusable=true;background=RippleDrawable(ColorStateList.valueOf(0x35ffffff),shape(0xff222a37.toInt(),15),null);setOnClickListener{showPage(0,true)}}
        toolbar.addView(backButton,LinearLayout.LayoutParams(dp(44),dp(44)))
        pageTitle=text("iOSVolume",23f,Color.WHITE,true).apply{gravity=Gravity.CENTER;letterSpacing=-.025f;isSingleLine=true;ellipsize=android.text.TextUtils.TruncateAt.END;setPadding(dp(8),0,dp(8),0);setAutoSizeTextTypeUniformWithConfiguration(14,23,1,android.util.TypedValue.COMPLEX_UNIT_SP)}
        toolbar.addView(pageTitle,LinearLayout.LayoutParams(0,dp(50),1f))
        toolbar.addView(text("β",17f,0xffb7d4ff.toInt(),true).apply{gravity=Gravity.CENTER;background=shape(0xff202b3e.toInt(),15)},LinearLayout.LayoutParams(dp(44),dp(44)))
        shell.addView(toolbar,0,LinearLayout.LayoutParams(-1,-2))
        val header=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setPadding(dp(12),dp(12),dp(12),dp(17));background=shape(0xff151b27.toInt(),28,0xff2a3547.toInt())}
        header.addView(DepthEmblem(this,0),LinearLayout.LayoutParams(-1,dp(108)))
        header.addView(text("Make it yours",29f,Color.WHITE,true).apply{gravity=Gravity.CENTER;letterSpacing=-.035f})
        header.addView(text("${tr("Public Beta")} 0.9.22  ·  s23_hype",12f,0xffa4b3cc.toInt()).apply{gravity=Gravity.CENTER;setPadding(0,dp(6),0,0)})
        body.addView(header,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(10)})
        hero=header
        menu=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        body.addView(menu,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(17)})
        val entries=listOf(Triple("Appearance","Glass, blur and refraction","◈"),Triple("Colors & lighting","Fill, icons and edge glow","◉"),Triple("Layout & motion","Position, preview and animation","≋"),Triple("Volume controls","Mixer, calls and individual apps","☷"),Triple("About","Beta information and support","ⓘ"))
        entries.forEachIndexed{i,item->menu.addView(menuRow(item.first,item.second,item.third,i+1),LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(9)})}
        val appearance=section("App theme")
        themeChoice=GlassChoice(this,listOf("Frosted Glass","Live Blur","Liquid Glass")){update(settings.copy(theme=it))}
        appearance.addView(themeChoice,LinearLayout.LayoutParams(-1,dp(48)))
        val volumeAppearance=section("Volume appearance")
        volumeAppearance.addView(text("Standalone volume bar",13f,0xffc7d1df.toInt()))
        sliderChoice=GlassChoice(this,listOf("Frosted","Live Blur","Liquid Glass")){update(settings.copy(volumeTheme=it))}
        volumeAppearance.addView(sliderChoice,LinearLayout.LayoutParams(-1,dp(48)).apply{topMargin=dp(8)})
        volumeAppearance.addView(text("System & Apps mixer (all sliders)",13f,0xffc7d1df.toInt()),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(14)})
        matchMixer=Switch(this).apply{text=tr("Match volume bar material");setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(matchMixer=checked))}}
        volumeAppearance.addView(matchMixer,LinearLayout.LayoutParams(-1,dp(48)))
        backgroundChoice=GlassChoice(this,listOf("Frosted","Live Blur","Liquid Glass")){update(settings.copy(mixerTheme=it,matchMixer=false))}
        volumeAppearance.addView(backgroundChoice,LinearLayout.LayoutParams(-1,dp(48)).apply{topMargin=dp(8)})
        volumeAppearance.addView(text("Liquid Glass intensity",13f,0xffc7d1df.toInt()),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(14)})
        strengthChoice=GlassChoice(this,listOf("Soft","Heavy")){update(settings.copy(glassStrength=it))}
        volumeAppearance.addView(strengthChoice,LinearLayout.LayoutParams(-1,dp(46)).apply{topMargin=dp(8)})
        val presets=section("One-tap presets")
        presets.addView(action("Crystal"){update(settings.copy(volumeTheme=2,matchMixer=true,glassStrength=1,refractionPercent=140,liquidBlur=false,safeGlass=false,glowStyle=0,fillColor=0xfffafaf8.toInt(),iconColor=0,cyan=false,glassTint=0,customGlow=0,reflectionPercent=115,rimPercent=110,depthPercent=100,tintPercent=100))},LinearLayout.LayoutParams(-1,dp(46)))
        presets.addView(action("Aurora glass"){update(settings.copy(volumeTheme=2,matchMixer=true,glassStrength=1,refractionPercent=125,liquidBlur=false,safeGlass=false,glowStyle=2,glowIntensity=85,fillColor=0xffe6f4ff.toInt(),iconColor=0,cyan=false,glassTint=0xff344a84.toInt(),customGlow=0,reflectionPercent=120,rimPercent=130,depthPercent=100,tintPercent=65))},LinearLayout.LayoutParams(-1,dp(46)).apply{topMargin=dp(8)})
        presets.addView(action("Minimal glass"){update(settings.copy(volumeTheme=2,matchMixer=true,glassStrength=0,refractionPercent=75,liquidBlur=false,safeGlass=false,glowStyle=0,fillColor=0xfffafaf8.toInt(),iconColor=0,cyan=false,glassTint=0,customGlow=0,reflectionPercent=70,rimPercent=65,depthPercent=80,tintPercent=70))},LinearLayout.LayoutParams(-1,dp(46)).apply{topMargin=dp(8)})
        val optics=section("Glass & blur customization")
        opticsPreview=PositionPreview(this,false){}
        optics.addView(opticsPreview,LinearLayout.LayoutParams(-1,dp(176)))
        optics.addView(action("Play glass animation"){opticsPreview.playDemo()},LinearLayout.LayoutParams(-1,dp(44)).apply{bottomMargin=dp(12)})
        refractionLabel=text("Refraction",13f,0xffc7d1df.toInt())
        optics.addView(refractionLabel)
        fun tuningSlider(maximum:Int,description:String,change:(Int)->Unit)=GlassSeekBar(this).apply{
            max=maximum;contentDescription=tr(description)
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onProgressChanged(bar:SeekBar?,progress:Int,fromUser:Boolean){if(fromUser && !updating)change(progress)}
                override fun onStartTrackingTouch(bar:SeekBar?){}
                override fun onStopTrackingTouch(bar:SeekBar?){}
            })
        }
        refractionSlider=tuningSlider(200,"Liquid Glass refraction"){update(settings.copy(refractionPercent=it),false)}
        optics.addView(refractionSlider,LinearLayout.LayoutParams(-1,dp(44)))
        liquidBlur=Switch(this).apply{
            text=tr("Blur behind Liquid Glass");setTextColor(Color.WHITE)
            setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(liquidBlur=checked))}
        }
        optics.addView(liquidBlur,LinearLayout.LayoutParams(-1,dp(48)))
        blurRadiusLabel=text("Blur radius",13f,0xffc7d1df.toInt())
        optics.addView(blurRadiusLabel)
        blurRadiusSlider=tuningSlider(40,"Volume blur radius"){update(settings.copy(blurRadiusDp=it),false)}
        optics.addView(blurRadiusSlider,LinearLayout.LayoutParams(-1,dp(44)))
        val extraNames=listOf("Reflection","Rim brightness","Shadow depth","Tint strength")
        for(i in extraNames.indices){
            val label=text(extraNames[i],13f,0xffc7d1df.toInt());extraLabels.add(label);optics.addView(label,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8)})
            val slider=tuningSlider(200,extraNames[i]){value->update(when(i){0->settings.copy(reflectionPercent=value);1->settings.copy(rimPercent=value);2->settings.copy(depthPercent=value);else->settings.copy(tintPercent=value)},false)}
            extraSliders.add(slider);optics.addView(slider,LinearLayout.LayoutParams(-1,dp(46)))
        }
        optics.addView(text("Blur radius applies to Live Blur, Frosted and optional Liquid Glass blur. Higher blur can affect performance. Refraction follows your Soft / Heavy preset.",12f,0xffaab7ca.toInt()))
        optics.addView(action("Reset glass & blur"){update(settings.copy(refractionPercent=100,blurRadiusDp=10,liquidBlur=false,reflectionPercent=100,rimPercent=100,depthPercent=100,tintPercent=100))},LinearLayout.LayoutParams(-1,dp(44)).apply{topMargin=dp(8)})
        val colors=section("Colors")
        fillButton=action("Bar fill"){chooseColor("Bar fill",settings.fillColor,VolumePalette.defaultFill){update(settings.copy(fillColor=it))}}
        iconButton=action("Icons"){chooseColor("Icon color",settings.iconColor,0){update(settings.copy(iconColor=it,cyan=false))}}
        tintButton=action("Glass tint"){chooseColor("Liquid Glass tint",settings.glassTint,0){update(settings.copy(glassTint=it))}}
        glowButton=action("Glow color"){chooseColor("Edge glow color",settings.customGlow,0){update(settings.copy(customGlow=it,glowStyle=if(settings.glowStyle==0 && it!=0)1 else settings.glowStyle))}}
        listOf(fillButton,iconButton,tintButton,glowButton).forEach{colors.addView(it,LinearLayout.LayoutParams(-1,dp(46)).apply{bottomMargin=dp(5)})}
        colors.addView(action("Reset colors"){update(settings.copy(fillColor=VolumePalette.defaultFill,iconColor=0,glassTint=0,customGlow=0,cyan=false))},LinearLayout.LayoutParams(-1,dp(44)))
        safeGlass=Switch(this).apply{text=tr("Glass compatibility mode");setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(safeGlass=checked))}}
        optics.addView(safeGlass,LinearLayout.LayoutParams(-1,dp(48)))
        optics.addView(text("Use a simpler blurred glass renderer if optical effects are broken on your device.",12f,0xffaab7ca.toInt()))
        val lighting=section("Edge glow")
        glowChoice=GlassChoice(this,listOf("Off","Ice","Aurora")){update(settings.copy(glowStyle=it))}
        lighting.addView(glowChoice,LinearLayout.LayoutParams(-1,dp(46)))
        glowLabel=text("Glow intensity",13f,0xffc7d1df.toInt())
        lighting.addView(glowLabel,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(12)})
        glowSlider=tuningSlider(100,"Glow intensity"){update(settings.copy(glowIntensity=it),false)}
        lighting.addView(glowSlider,LinearLayout.LayoutParams(-1,dp(44)))
        lighting.addView(text("Sound Assistant-inspired lighting follows the spring, volume level and shrinking edge rail. Works with all materials.",12f,0xffaab7ca.toInt()))
        val position=section("Volume preview")
        preview=PositionPreview(this){next->update(settings.copy(right=next.right,height=next.height,landscapeX=next.landscapeX,landscapeY=next.landscapeY),false)}
        position.addView(preview,LinearLayout.LayoutParams(-1,dp(238)))
        val demo=action("Play animation"){preview.playDemo()}
        position.addView(demo,LinearLayout.LayoutParams(-1,dp(44)).apply{topMargin=dp(8)})
        side=GlassChoice(this,listOf("Left","Right")){update(settings.copy(right=it==1))}
        position.addView(side,LinearLayout.LayoutParams(-1,dp(44)).apply{topMargin=dp(12)})
        landscapeSide=GlassChoice(this,listOf("Left","Center","Right")){update(settings.copy(landscapeX=it/2f))}
        position.addView(landscapeSide,LinearLayout.LayoutParams(-1,dp(44)).apply{topMargin=dp(12)})
        landscapeXLabel=text("Horizontal position",13f,0xffc7d1df.toInt())
        position.addView(landscapeXLabel,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(10)})
        landscapeX=GlassSeekBar(this).apply{
            max=100;contentDescription=tr("Landscape horizontal position")
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onProgressChanged(bar:SeekBar?,progress:Int,fromUser:Boolean){if(fromUser&&!updating)update(settings.copy(landscapeX=progress/100f),false)}
                override fun onStartTrackingTouch(bar:SeekBar?){}
                override fun onStopTrackingTouch(bar:SeekBar?){}
            })
        }
        position.addView(landscapeX,LinearLayout.LayoutParams(-1,dp(40)))
        position.addView(text("Vertical position",13f,0xffc7d1df.toInt()),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(12)})
        height=GlassSeekBar(this).apply{
            max=100;contentDescription=tr("Vertical position")
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onProgressChanged(bar:SeekBar?,progress:Int,fromUser:Boolean){if(fromUser&&!updating)update(if(settings.horizontalBar)settings.copy(landscapeY=progress/100f)else settings.copy(height=progress/100f),false)}
                override fun onStartTrackingTouch(bar:SeekBar?){}
                override fun onStopTrackingTouch(bar:SeekBar?){}
            })
        }
        position.addView(height,LinearLayout.LayoutParams(-1,dp(40)))
        val behavior=section("Volume behavior")
        behavior.addView(text("Landscape volume style",13f,0xffc7d1df.toInt()))
        barStyle=GlassChoice(this,listOf("Default capsule","Stacked glass","Classic horizontal")){update(settings.copy(horizontalBar=it!=0,portraitLandscape=it==2))}
        behavior.addView(barStyle,LinearLayout.LayoutParams(-1,dp(46)).apply{topMargin=dp(8)})
        behavior.addView(text("Classic horizontal rotates the portrait capsule motion. Horizontal styles apply only in landscape.",12f,0xffaab7ca.toInt()),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8);bottomMargin=dp(8)})
        startup=GlassChoice(this,listOf("Thin first","Full first")){update(settings.copy(thinFirst=it==0))}
        behavior.addView(startup,LinearLayout.LayoutParams(-1,dp(45)))
        keepFull=Switch(this).apply{text=tr("Always full capsule");setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(keepFull=checked))}}
        showPercent=Switch(this).apply{text=tr("Volume percentage");setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(showPercent=checked))}}
        stepHaptics=Switch(this).apply{text=tr("Volume step haptics");setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(stepHaptics=checked))}}
        batteryGlass=Switch(this).apply{text=tr("Battery-friendly glass");setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(batteryGlass=checked))}}
        listOf(keepFull,showPercent,stepHaptics,batteryGlass).forEach{behavior.addView(it,LinearLayout.LayoutParams(-1,dp(52)))}
        behavior.addView(text("Reduces backdrop sampling, not display refresh.",12f,0xffaab7ca.toInt()))
        behavior.addView(text("Panel visibility time",13f,0xffc7d1df.toInt()),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(12)})
        hudDuration=GlassChoice(this,listOf("Default","3 seconds","5 seconds")){update(settings.copy(hudDuration=it))}
        behavior.addView(hudDuration,LinearLayout.LayoutParams(-1,dp(46)).apply{topMargin=dp(8)})
        cyan=Switch(this).apply{
            text=tr("Cyan icons (all volume controls)");setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(cyan=checked))}
        }
        behavior.addView(cyan,LinearLayout.LayoutParams(-1,dp(48)).apply{topMargin=dp(5)})
        mediaDuringCalls=Switch(this).apply{
            text=tr("Media volume during calls");setTextColor(Color.WHITE)
            setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(mediaDuringCalls=checked))}
        }
        behavior.addView(mediaDuringCalls,LinearLayout.LayoutParams(-1,dp(52)))
        val callHint=text("Adds a separate Media slider to the expanded mixer when call volume is active.",12f,0xffaab7ca.toInt())
        behavior.addView(callHint)
        val ios=section("Optional iOS refinements")
        compactSizeSwitch=Switch(this).apply{text=tr("Compact panel dimensions");setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(compactSize=checked))}}
        ios.addView(compactSizeSwitch,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(4)});compactSizeSwitch.minHeight=dp(52)
        bodyRefractionSwitch=Switch(this).apply{text=tr("Full-surface refraction");setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(bodyRefraction=checked))}}
        ios.addView(bodyRefractionSwitch,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(4)});bodyRefractionSwitch.minHeight=dp(52)
        fluidMotionSwitch=Switch(this).apply{text=tr("Fluid iOS springs");setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(fluidMotion=checked))}}
        ios.addView(fluidMotionSwitch,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(4)});fluidMotionSwitch.minHeight=dp(52)
        holdExpandSwitch=Switch(this).apply{text=tr("Hold thin bar to expand");setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(holdExpand=checked))}}
        ios.addView(holdExpandSwitch,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(4)});holdExpandSwitch.minHeight=dp(52)
        volumeTitleSwitch=Switch(this).apply{text=tr("Volume label on expansion");setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(volumeTitle=checked))}}
        ios.addView(volumeTitleSwitch,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(4)});volumeTitleSwitch.minHeight=dp(52)
        pressDepthSwitch=Switch(this).apply{text=tr("Hardware button depth effect");setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(pressDepth=checked))}}
        ios.addView(pressDepthSwitch,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(4)});pressDepthSwitch.minHeight=dp(52)
        darkRimSwitch=Switch(this).apply{text=tr("Subtle dark border");setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(darkRim=checked))}}
        ios.addView(darkRimSwitch,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(4)});darkRimSwitch.minHeight=dp(52)
        ios.addView(action("Enable all refinements"){update(settings.copy(compactSize=true,bodyRefraction=true,fluidMotion=true,holdExpand=true,volumeTitle=true,pressDepth=true,darkRim=true))},LinearLayout.LayoutParams(-1,dp(46)).apply{topMargin=dp(8)})
        ios.addView(action("Disable all refinements"){update(settings.copy(compactSize=false,bodyRefraction=false,fluidMotion=false,holdExpand=false,volumeTitle=false,pressDepth=false,darkRim=false))},LinearLayout.LayoutParams(-1,dp(46)).apply{topMargin=dp(8)})
        val animations=section("Animation style")
        motion=GlassChoice(this,listOf("Classic","Wave","Particles")){update(settings.copy(motion=it));preview.playDemo()}
        animations.addView(motion,LinearLayout.LayoutParams(-1,dp(48)))
        val visibility=section("Mixer controls")
        lockscreenBar=Switch(this).apply{text=tr("Custom bar on lock screen");setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(lockscreenBar=checked))}}
        visibility.addView(lockscreenBar,LinearLayout.LayoutParams(-1,dp(52)))
        visibility.addView(text("Uses the existing Samsung volume window. Live screen sampling and the expanded mixer stay off while locked.",12f,0xffaab7ca.toInt()))
        showTabs=Switch(this).apply{text=tr("System / Apps tabs");setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(showMixerTabs=checked))}}
        showSystem=Switch(this).apply{text=tr("Horizontal System volume");setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(showSystemVolume=checked))}}
        showModes=Switch(this).apply{text=tr("Sound / Vibrate / Silent");setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(showSoundModes=checked))}}
        listOf(showTabs,showSystem,showModes).forEach{visibility.addView(it,LinearLayout.LayoutParams(-1,dp(49)))}
        visibility.addView(text("System volume stays horizontal below the capsules. Hidden controls reduce the panel size.",12f,0xffaab7ca.toInt()))
        val apps=section("Individual app volume")
        appsEnabled=Switch(this).apply{
            text=tr("Enable app volume");setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(appVolume=checked))}
        }
        apps.addView(appsEnabled,LinearLayout.LayoutParams(-1,dp(48)))
        chooseApps=action("Choose apps"){pickApps()}
        apps.addView(chooseApps,LinearLayout.LayoutParams(-1,dp(44)))
        val about=section("About")
        about.addView(action("Language"){UiText.choose(this)},LinearLayout.LayoutParams(-1,dp(48)).apply{bottomMargin=dp(8)})
        about.addView(text("0.9.22 · ${tr("Public Beta")}",14f,0xffb8eaff.toInt()),LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(10)})
        about.addView(action("Public Beta information"){welcome?.dismiss();welcome=WelcomeFlow(this);welcome?.reviewBeta()},LinearLayout.LayoutParams(-1,dp(46)).apply{bottomMargin=dp(8)})
        about.addView(action("Telegram · @s23_hype"){WelcomeFlow.openChannel(this)},LinearLayout.LayoutParams(-1,dp(46)))
        about.addView(action("Privacy information"){welcome?.dismiss();welcome=WelcomeFlow(this);welcome?.show(true)},LinearLayout.LayoutParams(-1,dp(46)).apply{topMargin=dp(8)})
        about.addView(action("Open source licenses"){showLicenses()},LinearLayout.LayoutParams(-1,dp(46)).apply{topMargin=dp(8)})
        footer=text("Made by s23_hype",11f,0xffaab7ca.toInt()).apply{gravity=Gravity.CENTER}
        body.addView(footer,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(20)})
        pageGroups[1]=mutableListOf(appearance,volumeAppearance,presets,optics)
        pageGroups[2]=mutableListOf(colors,lighting)
        pageGroups[3]=mutableListOf(position,behavior,ios,animations)
        pageGroups[4]=mutableListOf(visibility,apps)
        pageGroups[5]=mutableListOf(about)
        // Keep a single view instance for each setting; move call and cyan controls into their relevant menus.
        behavior.removeView(cyan);colors.addView(cyan,LinearLayout.LayoutParams(-1,dp(48)))
        behavior.removeView(mediaDuringCalls);visibility.addView(mediaDuringCalls,LinearLayout.LayoutParams(-1,dp(52)))
        behavior.removeView(callHint);visibility.addView(callHint,LinearLayout.LayoutParams(-1,-2))
        onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT){if(currentPage!=0)showPage(0,true)else finish()}
        for(choice in listOf(themeChoice,sliderChoice,backgroundChoice,strengthChoice,side,landscapeSide,startup,barStyle,motion,glowChoice,hudDuration)){
            choice.source={atmosphere.sourceFor(choice)};glassViews.add(choice)
        }
        val visibleGlass=Rect()
        atmosphere.onFrame={if(settings.theme==2)glassViews.forEach{if(it.isShown && it.getGlobalVisibleRect(visibleGlass))it.postInvalidateOnAnimation()}}
        scroll.setOnScrollChangeListener{_,_,_,_,_->if(settings.theme==2)glassViews.forEach{it.invalidate()}}
        setContentView(root);root.requestApplyInsets()
        render(false);applyTheme();showPage(savedInstanceState?.getInt("menu_page",0) ?: 0,false)
        blurListener=java.util.function.Consumer<Boolean>{enabled->runOnUiThread{
            if(!isDestroyed){blurSupported=enabled;applyTheme();runCatching{window.setBackgroundBlurRadius(if(enabled)dp(blurRadius())else 0)}}
        }}
        runCatching{windowManager.addCrossWindowBlurEnabledListener(mainExecutor,blurListener!!)}
        runCatching{window.setBackgroundBlurRadius(if(blurSupported)dp(blurRadius())else 0)}
        root.post{
            if(!isDestroyed){welcome=WelcomeFlow(this);welcome?.show(false)}
            if(!entrancePlayed && !isDestroyed){
                entrancePlayed=true
                showPage(currentPage,true)
            }
        }
    }
    override fun onSaveInstanceState(outState:Bundle){outState.putInt("menu_page",currentPage);super.onSaveInstanceState(outState)}
    private fun showLicenses(){
        val credits=runCatching{assets.open("licenses/credits.txt").bufferedReader().use{it.readText()}}.getOrDefault("See the source repository for licenses.")
        android.app.AlertDialog.Builder(this).setTitle(tr("Open source licenses")).setMessage(credits).setPositiveButton(tr("Close"),null)
            .setNeutralButton("GPLv3"){_,_->licenseText("GPLv3","licenses/gpl-3.0.txt")}
            .setNegativeButton(tr("Apache 2.0")){_,_->licenseText("Apache 2.0","licenses/android_liquid_glass_apache.txt")}.show()
    }
    private fun licenseText(title:String,path:String){
        val content=runCatching{assets.open(path).bufferedReader().use{it.readText()}}.getOrDefault("See the source repository.")
        android.app.AlertDialog.Builder(this).setTitle(title).setMessage(content).setPositiveButton(tr("Close"),null).show()
    }
    override fun onResume(){super.onResume();if(::atmosphere.isInitialized)atmosphere.resumeMotion()}
    override fun onPause(){flushSettings();if(::atmosphere.isInitialized)atmosphere.pauseMotion();if(::preview.isInitialized)preview.stopDemo();if(::opticsPreview.isInitialized)opticsPreview.stopDemo();super.onPause()}
    override fun onDestroy(){
        flushSettings();welcome?.dismiss();welcome=null
        themeAnimator?.cancel();if(::atmosphere.isInitialized)atmosphere.pauseMotion()
        blurListener?.let{runCatching{windowManager.removeCrossWindowBlurEnabledListener(it)}}
        super.onDestroy()
    }
}

/** Drawn chevron: geometry is centered independently of font metrics. */
private class MenuChevron(context:Context,private val back:Boolean):View(context){
    private val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=0xffd7e5ff.toInt();style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
    private val path=Path()
    override fun onDraw(canvas:Canvas){
        val d=resources.displayMetrics.density
        val x=width*.5f;val y=height*.5f;val sign=(if(back)-1f else 1f)*(if(layoutDirection==View.LAYOUT_DIRECTION_RTL)-1f else 1f)
        p.strokeWidth=2.2f*d;path.reset();path.moveTo(x-sign*3.5f*d,y-6f*d);path.lineTo(x+sign*2.5f*d,y);path.lineTo(x-sign*3.5f*d,y+6f*d);canvas.drawPath(path,p)
    }
}
/** Real buttons remain accessible. A single moving highlight draws behind them. */
private class GlassChoice(context:Context,labels:List<String>,private val changed:(Int)->Unit):LinearLayout(context){
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private var current=-1
    private var position=0f
    private var animator:ValueAnimator?=null
    private val d=resources.displayMetrics.density
    private val lens=LiquidMaterial(d)
    private val selectedRect=RectF()
    var source:(()->Shader?)?=null
    var material=0f
        set(value){field=value;invalidate()}
    init{
        orientation=HORIZONTAL;setWillNotDraw(false);setPadding((4*d).toInt(),(4*d).toInt(),(4*d).toInt(),(4*d).toInt())
        labels.forEachIndexed{i,label->
            val button=TextView(context).apply{
                text=UiText.tr(context,label);textSize=13f;gravity=Gravity.CENTER;setTextColor(Color.WHITE);includeFontPadding=false;maxLines=2;setPadding((3*d).toInt(),0,(3*d).toInt(),0);setAutoSizeTextTypeUniformWithConfiguration(10,13,1,android.util.TypedValue.COMPLEX_UNIT_SP)
                typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
                isClickable=true;isFocusable=true
                setOnClickListener{performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);changed(i)}
            }
            addView(button,LayoutParams(0,-1,1f))
        }
        select(0,false)
    }
    fun select(index:Int,animate:Boolean){
        val next=index.coerceIn(0,childCount-1)
        if(next==current && (animate || position==next.toFloat()))return
        current=next
        for(i in 0 until childCount)getChildAt(i).isSelected=i==next
        animator?.cancel()
        if(!animate){position=next.toFloat();invalidate();return}
        animator=ValueAnimator.ofFloat(position,next.toFloat()).apply{
            duration=340;interpolator=PathInterpolator(.20f,.75f,.25f,1f)
            addUpdateListener{position=it.animatedValue as Float;invalidate()};start()
        }
    }
    override fun onDraw(c:Canvas){
        val radius=17*d
        p.color=0xff121720.toInt();c.drawRoundRect(0f,0f,width.toFloat(),height.toFloat(),radius,radius,p)
        val w=(width-paddingLeft-paddingRight).toFloat()/childCount.coerceAtLeast(1)
        val x=paddingLeft+w*(if(layoutDirection==View.LAYOUT_DIRECTION_RTL)childCount-1-position else position)
        selectedRect.set(x,paddingTop.toFloat(),x+w,height-paddingBottom.toFloat())
        if(material.toInt()!=2 || !lens.draw(c,p,selectedRect,13*d,source?.invoke(),255,0x353c536d)){
            p.color=0xff354662.toInt()
            c.drawRoundRect(selectedRect,13*d,13*d,p)
        }
        p.style=Paint.Style.STROKE;p.strokeWidth=.75f*d;p.color=0x558da9d1;c.drawRoundRect(selectedRect,13*d,13*d,p);p.style=Paint.Style.FILL
        super.onDraw(c)
    }
    override fun onDetachedFromWindow(){animator?.cancel();super.onDetachedFromWindow()}
}

/** Soft moving color fields complement native window blur. No screen capture in the app. */
private class SettingsAtmosphere(context:Context):View(context){
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase=0f
    private var material=0f
    private var nativeBlur=false
    var onFrame:(()->Unit)?=null
    private val location=IntArray(2)
    private val targetLocation=IntArray(2)
    fun sourceFor(view:View):Shader?{
        if(width<=0 || height<=0)return null
        getLocationInWindow(location);view.getLocationInWindow(targetLocation)
        val dx=(targetLocation[0]-location[0]).toFloat();val dy=(targetLocation[1]-location[1]).toFloat()
        return scene(dx,dy)
    }
    private fun scene(dx:Float,dy:Float):Shader{
        val angle=phase*2f*PI.toFloat()
        val w=width.toFloat().coerceAtLeast(1f);val h=height.toFloat().coerceAtLeast(1f)
        return LinearGradient(w*(.12f+.10f*sin(angle))-dx,-dy,w*(.88f+.08f*cos(angle))-dx,h-dy,
            intArrayOf(0xff080b11.toInt(),0xff111924.toInt(),0xff151a26.toInt(),0xff090e16.toInt()),floatArrayOf(0f,.36f,.68f,1f),Shader.TileMode.CLAMP)
    }
    private var animator:ValueAnimator?=null
    private val colors=intArrayOf(0x28355999,0x00355999)
    private val violet=intArrayOf(0x203b2859,0x003b2859)
    fun setMaterial(value:Float,live:Boolean){material=value;nativeBlur=live;invalidate()}
    fun resumeMotion(){
        if(animator!=null)return
        animator=ValueAnimator.ofFloat(0f,1f).apply{
            duration=16000L;repeatCount=ValueAnimator.INFINITE;interpolator=android.view.animation.LinearInterpolator()
            addUpdateListener{phase=it.animatedValue as Float;invalidate();onFrame?.invoke()};start()
        }
    }
    fun pauseMotion(){animator?.cancel();animator=null}
    override fun onDraw(c:Canvas){
        if(material.toInt()==2){
            p.shader=scene(0f,0f);p.alpha=if(nativeBlur)180 else 255;c.drawRect(0f,0f,width.toFloat(),height.toFloat(),p);p.shader=null;return
        }
        if(!nativeBlur)c.drawColor(0xff05070b.toInt())
        val angle=phase*2f*PI.toFloat()
        val w=width.toFloat();val h=height.toFloat();if(w<=0 || h<=0)return
        val r=max(w,h)*.70f
        val x=w*(.24f+.19f*sin(angle));val y=h*(.24f+.12f*cos(angle))
        p.shader=RadialGradient(x,y,r,colors,null,Shader.TileMode.CLAMP)
        p.alpha=if(nativeBlur)(115-30*material).toInt()else 210
        c.drawRect(0f,0f,w,h,p)
        p.shader=RadialGradient(w*(.82f-.14f*cos(angle)),h*(.72f+.08f*sin(angle)),r*.92f,violet,null,Shader.TileMode.CLAMP)
        c.drawRect(0f,0f,w,h,p);p.shader=null
    }
    override fun onDetachedFromWindow(){pauseMotion();super.onDetachedFromWindow()}
}

private class PositionPreview(context:Context,private val interactive:Boolean=true,private val changed:(VolumeSettings)->Unit):View(context){
    private var settings=VolumeSettings()
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val phone=RectF()
    private val capsule=RectF()
    private val clip=Path()
    private val speaker=SpeakerGlyph()
    private val liquid=LiquidFill()
    private val materialLens=LiquidMaterial(resources.displayMetrics.density)
    private val edgeGlow=EdgeGlow(resources.displayMetrics.density)
    private var side=.0f
    private var vertical=.24f
    private var expansion=1f
    private var level=.55f
    private var stretch=0f
    private var demoReveal=1f
    private var positionAnimator:ValueAnimator?=null
    private var demoAnimator:ValueAnimator?=null
    private var wallpaper:BitmapShader?=null
    private var previewBitmap:Bitmap?=null
    private var blurredWallpaper:BitmapShader?=null
    private var previewBlurRadius=-1
    private val previewBlur=MixerBackdropBlur()
    private fun clearPreview(){wallpaper=null;previewBitmap=null;blurredWallpaper=null;previewBlurRadius=-1}
    private fun previewShader(bitmap:Bitmap):BitmapShader=BitmapShader(bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply{
        setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        setLocalMatrix(Matrix().apply{setScale(phone.width()/bitmap.width,phone.height()/bitmap.height);postTranslate(phone.left,phone.top)})
    }
    private fun updatePreviewWallpaper(){
        if(wallpaper==null){
            // Small synthetic texture makes refraction visible without sampling real screen content.
            val bw=if(settings.horizontalBar)160 else 80;val bh=if(settings.horizontalBar)80 else 160
            val bitmap=Bitmap.createBitmap(bw,bh,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(bitmap);val brush=Paint(Paint.ANTI_ALIAS_FLAG)
            brush.shader=LinearGradient(0f,0f,bw.toFloat(),bh.toFloat(),intArrayOf(0xff25395b.toInt(),0xff746580.toInt(),0xff284f5c.toInt()),null,Shader.TileMode.CLAMP)
            canvas.drawRect(0f,0f,bw.toFloat(),bh.toFloat(),brush);brush.shader=null
            brush.color=0xff769aca.toInt();canvas.drawCircle(bw*.25f,bh*.25f,bw*.33f,brush)
            brush.color=0xffb184b8.toInt();canvas.drawCircle(bw*.75f,bh*.73f,bw*.35f,brush)
            brush.color=0x65e5f3ff;brush.strokeWidth=2f
            for(i in -4..10){val x=i*bw*.19f;canvas.drawLine(x,0f,x+bw*.65f,bh.toFloat(),brush)}
            previewBitmap=bitmap;wallpaper=previewShader(bitmap)
        }
        val radius=settings.blurRadiusDp
        if(previewBlurRadius!=radius){
            previewBlurRadius=radius
            val raw=previewBitmap
            blurredWallpaper=if(raw==null || radius==0)wallpaper else runCatching{
                val scale=raw.width.toFloat()/phone.width().coerceAtLeast(1f)
                previewShader(previewBlur.apply(raw,radius*resources.displayMetrics.density*scale))
            }.getOrNull() ?: wallpaper
        }
    }
    private var previousTime=0L
    init{liquid.reset(level);contentDescription="Volume position preview. Drag to reposition."}
    fun applySettings(next:VolumeSettings,animate:Boolean){
        val changedPosition=next.right!=settings.right || next.height!=settings.height || next.thinFirst!=settings.thinFirst || next.keepFull!=settings.keepFull || next.portraitLandscape!=settings.portraitLandscape || next.compactSize!=settings.compactSize || next.horizontalBar!=settings.horizontalBar || next.landscapePositionX!=settings.landscapePositionX || next.landscapeY!=settings.landscapeY
        if(next.horizontalBar!=settings.horizontalBar)clearPreview()
        settings=next;materialLens.configure(settings);edgeGlow.configure(settings)
        val targetSide=if(next.horizontalBar)next.landscapePositionX else if(next.right)1f else 0f
        val targetY=if(next.horizontalBar)next.landscapeY else next.height
        val targetExpansion=if(next.thinFirst && !next.keepFull)0f else 1f
        if(!animate){
            positionAnimator?.cancel();stopDemo();side=targetSide;vertical=targetY;expansion=targetExpansion;invalidate();return
        }
        if(changedPosition){
            stopDemo();positionAnimator?.cancel()
            val x=side;val y=vertical;val e=expansion
            positionAnimator=ValueAnimator.ofFloat(0f,1f).apply{
                duration=400;interpolator=PathInterpolator(.2f,.75f,.25f,1f)
                addUpdateListener{val t=it.animatedValue as Float;side=x+(targetSide-x)*t;vertical=y+(targetY-y)*t;expansion=e+(targetExpansion-e)*t;invalidate()};start()
            }
        }
        invalidate()
    }
    fun stopDemo(){demoAnimator?.cancel();demoAnimator=null;stretch=0f;demoReveal=1f;level=.55f;expansion=if(settings.thinFirst && !settings.keepFull)0f else 1f;liquid.reset(level);invalidate()}
    fun playDemo(){
        positionAnimator?.cancel();stopDemo();previousTime=0L
        demoAnimator=ValueAnimator.ofFloat(0f,1f).apply{
            duration=2800L;interpolator=android.view.animation.LinearInterpolator()
            addUpdateListener{
                val t=it.animatedValue as Float
                fun smooth(x:Float):Float{val z=x.coerceIn(0f,1f);return z*z*(3f-2f*z)}
                demoReveal=if(settings.horizontalBar)when{t<.10f->smooth(t/.10f);t<.83f->1f;t<.96f->1f-smooth((t-.83f)/.13f);else->smooth((t-.96f)/.04f)}else 1f
                expansion=if(settings.keepFull)1f else when{t<.14f->smooth(t/.14f);t<.48f->1f;t<.64f->1f-smooth((t-.48f)/.16f);t<.86f->0f;else->smooth((t-.86f)/.14f)*(if(settings.thinFirst)0f else 1f)}
                level=when{t<.18f->.55f;t<.38f->.55f+.40f*smooth((t-.18f)/.20f);t<.56f->.95f;t<.78f->.95f-.64f*smooth((t-.56f)/.22f);else->.31f+.24f*smooth((t-.78f)/.22f)}
                stretch=.7f*sin(t*4f*PI.toFloat())*sin(t*PI.toFloat())
                val now=System.nanoTime();val dt=if(previousTime==0L)1f/60f else ((now-previousTime)/1e9f).coerceIn(.004f,.06f)
                previousTime=now;liquid.advance(level,dt);invalidate()
            }
            start()
        }
    }
    private fun lerpDemo(a:Float,b:Float,t:Float)=a+(b-a)*t
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){super.onSizeChanged(w,h,oldw,oldh);clearPreview()}
    override fun onDraw(c:Canvas){
        val h=if(settings.horizontalBar)minOf(height*.84f,width*.90f/2.05f)else height*.94f
        val w=if(settings.horizontalBar)h*2.05f else h*.50f
        phone.set(width/2f-w/2f,height/2f-h/2f,width/2f+w/2f,height/2f+h/2f)
        val radius=minOf(w,h)*.13f
        if(w<=0f || h<=0f)return
        updatePreviewWallpaper()
        p.shader=wallpaper;p.alpha=255;c.drawRoundRect(phone,radius,radius,p);p.shader=null
        p.style=Paint.Style.STROKE;p.strokeWidth=resources.displayMetrics.density;p.color=0x45ffffff;c.drawRoundRect(phone,radius,radius,p);p.style=Paint.Style.FILL
        val barW=if(settings.horizontalBar)w*.235f*(if(settings.compactSize)156f/170f else 1f)*lerpDemo((124f+20f*level)/170f,1f,expansion)*(1f+.065f*abs(stretch))*lerpDemo(.42f,1f,demoReveal) else w*(if(settings.compactSize).025f+.118f*expansion else .027f+.132f*expansion)*(1f-.10f*abs(stretch))
        val barH=if(settings.horizontalBar)h*.17f*(if(settings.compactSize)52f/58f else 1f)*lerpDemo((8f-2.6f*abs(stretch))/58f,1f,expansion)*lerpDemo(.46f,1f,demoReveal) else h*((if(settings.compactSize).23f else .25f)+.04f*abs(stretch))
        val left=phone.left+w*.035f;val right=phone.right-barW-w*.035f
        val restX=left+(right-left)*side
        val x=if(settings.horizontalBar)lerpDemo(if(side>.75f)phone.right else if(side<.25f)phone.left-barW else restX,restX,demoReveal)else restX
        val top=if(settings.horizontalBar){val fullH=h*.17f;val fullTop=phone.top+(h-fullH)*vertical;val thinCenter=if(vertical<.25f)fullTop+fullH*.094f else if(vertical>.75f)fullTop+fullH*.906f else fullTop+fullH*.5f;lerpDemo(thinCenter,fullTop+fullH*.5f,expansion)-barH/2f}else phone.top+h*.065f+(h*.83f-barH)*vertical
        capsule.set(x,top,x+barW,top+barH)
        if(settings.horizontalBar && settings.portraitLandscape){
            val unit=minOf(w/740f,h/360f)
            val slotW=230f*unit;val slotH=100f*unit
            val sx=phone.left+(w-slotW)*side;val sy=phone.top+(h-slotH)*vertical
            ClassicLandscapeGeometry.shape(capsule,unit,slotH,level,expansion,demoReveal,stretch,0f,vertical,settings.compactSize)
            capsule.offset(sx,sy)
        }
        if(settings.horizontalBar){
            if(demoReveal<=.005f)return
            val phoneClip=c.save();clip.reset();clip.addRoundRect(phone,radius,radius,Path.Direction.CW);c.clipPath(clip)
            val rad=capsule.height()/2f
            edgeGlow.halo(c,capsule,rad,true,demoReveal,expansion,level,abs(stretch).coerceIn(0f,1f))
            val optical=settings.sliderTheme==2 && materialLens.draw(c,p,capsule,rad,wallpaper,255,0x301c2331,volumeOptics=true,heavy=settings.glassStrength==1,softSource=blurredWallpaper,hud=true)
            if(!optical)GlassMaterial.hudSurface(c,p,capsule,rad,if(settings.sliderTheme!=2 || settings.liquidBlur || settings.safeGlass)blurredWallpaper else wallpaper,settings,255)
            clip.reset();clip.addRoundRect(capsule,rad,rad,Path.Direction.CW)
            val save=c.save();c.clipPath(clip);p.color=GlassMaterial.hudFill(settings,255,optical);c.drawPath(liquid.makeHorizontal(capsule,level,settings.motion),p);if(expansion>.35f)liquid.horizontalParticles(c,capsule,level,settings.motion,expansion)
            val iconColor=if(level*capsule.width()>capsule.height()*.54f)VolumePalette.filledIcon(settings,255)else VolumePalette.icon(settings,Color.WHITE)
            if(expansion>.35f){val q=((expansion-.35f)/.65f).coerceIn(0f,1f);val alpha=(255*q*q*(3f-2f*q)).toInt();speaker.draw(c,if(settings.portraitLandscape)capsule.left+capsule.width()*.19f else capsule.left+capsule.height()*.54f,capsule.centerY(),capsule.height()/58f*.84f,level,(iconColor and 0x00ffffff) or (alpha shl 24))}
            c.restoreToCount(save)
            GlassMaterial.hudEdge(c,p,capsule,rad,255,resources.displayMetrics.density,settings,expansion)
            edgeGlow.rim(c,capsule,rad,true,demoReveal,expansion,level,abs(stretch).coerceIn(0f,1f))
            c.restoreToCount(phoneClip);return
        }
        edgeGlow.halo(c,capsule,barW/2,false,1f,expansion,level,abs(stretch).coerceIn(0f,1f))
        val optical=settings.sliderTheme==2 && materialLens.draw(c,p,capsule,barW/2,wallpaper,255,0x301c2331,volumeOptics=true,heavy=settings.glassStrength==1,softSource=blurredWallpaper,hud=true)
        if(!optical)GlassMaterial.hudSurface(c,p,capsule,barW/2,if(settings.sliderTheme!=2 || settings.liquidBlur || settings.safeGlass)blurredWallpaper else wallpaper,settings,255)
        clip.reset();clip.addRoundRect(capsule,barW/2,barW/2,Path.Direction.CW)
        val save=c.save();c.clipPath(clip);p.color=GlassMaterial.hudFill(settings,255,optical);c.drawPath(liquid.make(capsule,level,settings.motion),p)
        liquid.particles(c,capsule,level,settings.motion,1f);c.restoreToCount(save)
        GlassMaterial.hudEdge(c,p,capsule,barW/2,255,resources.displayMetrics.density,settings,expansion)
        edgeGlow.rim(c,capsule,barW/2,false,1f,expansion,level,abs(stretch).coerceIn(0f,1f))
        if(expansion>.35f){
            val color=VolumePalette.filledIcon(settings,255)
            speaker.draw(c,capsule.centerX(),capsule.bottom-barH*.19f,barW/(if(settings.horizontalBar)40f else 58f)*(if(settings.horizontalBar).68f else .90f),level,color)
        }
    }
    override fun onTouchEvent(e:MotionEvent):Boolean{
        if(!interactive)return false
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE->{
                parent.requestDisallowInterceptTouchEvent(true)
                val h=phone.height()
                if(h>0){
                    if(settings.horizontalBar){
                        val unit=minOf(phone.width()/740f,h/360f)
                        val bw=if(settings.portraitLandscape)230f*unit else phone.width()*.235f
                        val bh=if(settings.portraitLandscape)100f*unit else h*.17f
                        val margin=if(settings.portraitLandscape)0f else phone.width()*.035f
                        val x=((e.x-phone.left-margin-bw/2f)/(phone.width()-2*margin-bw).coerceAtLeast(1f)).coerceIn(0f,1f)
                        val y=((e.y-phone.top-bh/2f)/(h-bh).coerceAtLeast(1f)).coerceIn(0f,1f)
                        changed(settings.copy(landscapeX=x,landscapeY=y))
                    }else changed(settings.copy(right=e.x>phone.centerX(),height=((e.y-phone.top-h*.065f-h*.125f)/(h*.58f)).coerceIn(0f,1f)))
                }
                return true
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{parent.requestDisallowInterceptTouchEvent(false);performClick();return true}
        }
        return true
    }
    override fun performClick():Boolean{super.performClick();return true}
    override fun onDetachedFromWindow(){positionAnimator?.cancel();demoAnimator?.cancel();super.onDetachedFromWindow()}
}

/** Drawable samples the in-app scene, not other apps' private screen contents. */
private class SettingsGlassDrawable(private val owner:View,private val radiusDp:Float,
    private val theme:()->Int,private val source:()->Shader?):android.graphics.drawable.Drawable(){
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val r=RectF()
    private val density=owner.resources.displayMetrics.density
    private val lens=LiquidMaterial(density)
    override fun draw(canvas:Canvas){
        r.set(bounds)
        val rad=(radiusDp*density).coerceAtMost(min(r.width(),r.height())*.5f)
        val mode=theme()
        if(mode!=2 || !lens.draw(canvas,p,r,rad,source(),245,0x65151b26)){
            p.style=Paint.Style.FILL;p.shader=null
            p.color=Color.argb(if(mode==0)30 else 20,190,205,225)
            canvas.drawRoundRect(r,rad,rad,p)
        }
        p.style=Paint.Style.STROKE;p.strokeWidth=.75f*density;p.color=0x284f637f;canvas.drawRoundRect(r,rad,rad,p);p.style=Paint.Style.FILL
    }
    override fun setAlpha(alpha:Int){}
    override fun setColorFilter(filter:ColorFilter?){}
    @Deprecated("Deprecated in Android") override fun getOpacity()=PixelFormat.TRANSLUCENT
}
