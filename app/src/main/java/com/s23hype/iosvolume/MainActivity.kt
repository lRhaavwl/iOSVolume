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
    private lateinit var body: LinearLayout
    private lateinit var atmosphere: SettingsAtmosphere
    private val panels=mutableListOf<LinearLayout>()
    private val glassViews=mutableListOf<View>()
    private var blurListener:java.util.function.Consumer<Boolean>?=null
    private var blurSupported=false
    private var settings=VolumeSettings()
    private var updating=false
    private var themeBlend=0f
    private var themeAnimator:ValueAnimator?=null
    private var entrancePlayed=false
    private var welcome:WelcomeFlow?=null
    private fun dp(v:Int)=(v*resources.displayMetrics.density+.5f).toInt()
    private fun update(next:VolumeSettings,animate:Boolean=true){
        if(next==settings)return
        val changedTheme=next.theme!=settings.theme
        settings=next
        VolumeSettings.save(this,settings)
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
        listOf(themeChoice,sliderChoice,backgroundChoice,strengthChoice,side,landscapeSide,startup,barStyle,motion,glowChoice).forEach{it.material=theme.toFloat()}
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
        landscapeXLabel.text="Horizontal position · ${(x*100).toInt()}%"
        themeChoice.select(settings.theme,animate)
        sliderChoice.select(settings.sliderTheme,animate)
        backgroundChoice.select(settings.resolvedMixerTheme,animate)
        matchMixer.isChecked=settings.matchMixer
        backgroundChoice.alpha=if(settings.matchMixer).65f else 1f
        strengthChoice.select(settings.glassStrength,animate)
        refractionSlider.progress=settings.refractionPercent
        blurRadiusSlider.progress=settings.blurRadiusDp
        refractionLabel.text="Refraction · ${settings.refractionPercent}%"
        blurRadiusLabel.text="Blur radius · ${settings.blurRadiusDp} dp"
        liquidBlur.isChecked=settings.liquidBlur
        glowChoice.select(settings.glowStyle,animate)
        glowSlider.progress=settings.glowIntensity
        glowSlider.isEnabled=settings.glowStyle!=0
        glowSlider.alpha=if(settings.glowStyle!=0)1f else .45f
        glowLabel.text="Glow intensity · ${settings.glowIntensity}%"
        startup.select(if(settings.thinFirst)0 else 1,animate)
        barStyle.select(if(settings.horizontalBar)1 else 0,animate)
        motion.select(settings.motion,animate)
        val y=if(special)settings.landscapeY else settings.height
        if(height.progress!=(y*100).toInt())height.progress=(y*100).toInt()
        cyan.isChecked=settings.cyan
        safeGlass.isChecked=settings.safeGlass
        fillButton.text="Bar fill · ${colorLabel(settings.fillColor)}"
        iconButton.text="Icons · ${if(settings.cyan)"Cyan" else colorLabel(settings.iconColor)}"
        tintButton.text="Glass tint · ${colorLabel(settings.glassTint)}"
        glowButton.text="Glow color · ${colorLabel(settings.customGlow)}"
        appsEnabled.isChecked=settings.appVolume
        showTabs.isChecked=settings.showMixerTabs
        showSystem.isChecked=settings.showSystemVolume
        showModes.isChecked=settings.showSoundModes
        mediaDuringCalls.isChecked=settings.mediaDuringCalls
        chooseApps.isEnabled=settings.appVolume
        chooseApps.alpha=if(settings.appVolume)1f else .45f
        chooseApps.text="Choose apps · ${settings.appPackages.size}"
        preview.applySettings(settings,animate)
        updating=false
    }
    private fun colorLabel(color:Int):String=if(color==0)"Auto" else String.format(java.util.Locale.US,"#%06X",color and 0xffffff)
    private fun chooseColor(title:String,current:Int,defaultColor:Int,change:(Int)->Unit){
        val layout=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(18),dp(10),dp(18),dp(6))}
        val sample=View(this).apply{setBackgroundColor(if(current==0)0xfffafaf8.toInt()else current)}
        layout.addView(sample,LinearLayout.LayoutParams(-1,dp(36)))
        val field=EditText(this).apply{isSingleLine=true;hint="#RRGGBB";setText(if(current==0)"" else colorLabel(current));inputType=android.text.InputType.TYPE_CLASS_TEXT}
        layout.addView(field,LinearLayout.LayoutParams(-1,dp(52)))
        val presets=intArrayOf(0xfffafaf8.toInt(),0xff00b9d7.toInt(),0xff347bff.toInt(),0xffa66aff.toInt(),0xffed75bd.toInt(),0xff32c875.toInt(),0xffff9a35.toInt(),0xfff54852.toInt(),0xff111111.toInt())
        for(row in presets.toList().chunked(3)){
            val line=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
            for(color in row){
                val chip=Button(this).apply{isAllCaps=false;text=colorLabel(color);textSize=10f;setTextColor(if(android.graphics.Color.luminance(color)>.45f)Color.BLACK else Color.WHITE)
                    background=GradientDrawable().apply{setColor(color);cornerRadius=dp(12).toFloat()}
                    setOnClickListener{field.setText(colorLabel(color))}
                }
                line.addView(chip,LinearLayout.LayoutParams(0,dp(43),1f).apply{setMargins(dp(2),dp(3),dp(2),dp(3))})
            }
            layout.addView(line)
        }
        layout.addView(Button(this).apply{text="System accent";isAllCaps=false;setOnClickListener{
            field.setText(colorLabel(getColor(android.R.color.system_accent1_500)))
        }})
        field.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){val raw=s.toString().trim().removePrefix("#");if(raw.length==6)runCatching{sample.setBackgroundColor(Color.parseColor("#"+raw))}}
            override fun afterTextChanged(s:android.text.Editable?){}
        })
        val dialog=android.app.AlertDialog.Builder(this).setTitle(title).setView(layout).setNegativeButton("Cancel",null)
            .setNeutralButton("Reset"){_,_->change(defaultColor)}.setPositiveButton("Apply",null).create()
        dialog.setOnShowListener{dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val raw=field.text.toString().trim().removePrefix("#")
            val color=if(raw.length==6)runCatching{Color.parseColor("#"+raw)}.getOrNull()else null
            if(color==null)field.error="Enter six hex digits, e.g. #00B9D7" else {change(color);dialog.dismiss()}
        }}
        dialog.show()
    }
    private fun pickApps(){
        val intent=android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        val apps=packageManager.queryIntentActivities(intent,0).distinctBy{it.activityInfo.packageName}
            .filter{it.activityInfo.packageName!=packageName}.sortedBy{it.loadLabel(packageManager).toString().lowercase()}
        val selected=settings.appPackages.toMutableSet()
        android.app.AlertDialog.Builder(this).setTitle("Individual app volume")
            .setMultiChoiceItems(apps.map{it.loadLabel(packageManager).toString()}.toTypedArray(),BooleanArray(apps.size){apps[it].activityInfo.packageName in selected}){_,i,checked->
                val pkg=apps[i].activityInfo.packageName
                if(checked)selected.add(pkg)else selected.remove(pkg)
            }.setNegativeButton("Cancel",null).setPositiveButton("Save"){_,_->update(settings.copy(appPackages=selected.toSet()))}.show()
    }
    private fun text(label:String,size:Float,color:Int=Color.WHITE,medium:Boolean=false)=TextView(this).apply{
        text=label;textSize=size;setTextColor(color)
        typeface=Typeface.create(if(medium)"sans-serif-medium" else "sans-serif",Typeface.NORMAL)
    }
    private fun section(title:String):LinearLayout{
        val group=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(15),dp(16),dp(15))
        }
        panels.add(group);glassViews.add(group)
        group.background=materialFor(group,26f)
        group.elevation=dp(3).toFloat()
        body.addView(group,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(15)})
        group.addView(text(title,17f,Color.WHITE,true),LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(12)})
        return group
    }
    private fun action(label:String,onClick:()->Unit)=Button(this).apply{
        text=label;isAllCaps=false;textSize=14f;setTextColor(Color.WHITE)
        minHeight=0;minimumHeight=0;setPadding(dp(14),0,dp(14),0)
        val bg=materialFor(this,15f)
        glassViews.add(this)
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
        val scroll=ScrollView(this).apply{isFillViewport=true;isVerticalScrollBarEnabled=false;clipToPadding=false}
        body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(20),dp(20),dp(24))}
        scroll.addView(body,FrameLayout.LayoutParams(-1,-2));root.addView(scroll,FrameLayout.LayoutParams(-1,-1))
        root.setOnApplyWindowInsetsListener{_,insets->
            val bars=insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            body.setPadding(dp(20)+bars.left,dp(20)+bars.top,dp(20)+bars.right,dp(24)+bars.bottom)
            insets
        }
        val header=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setPadding(dp(8),dp(8),dp(8),dp(12))}
        header.addView(DepthEmblem(this,0),LinearLayout.LayoutParams(-1,dp(156)))
        header.addView(text("iOSVolume",34f,Color.WHITE,true).apply{gravity=Gravity.CENTER;letterSpacing=-.035f})
        header.addView(text("by s23_hype",13f,0xffa4acbd.toInt()).apply{gravity=Gravity.CENTER})
        body.addView(header)
        val appearance=section("App theme")
        themeChoice=GlassChoice(this,listOf("Frosted Glass","Live Blur","Liquid Glass")){update(settings.copy(theme=it))}
        appearance.addView(themeChoice,LinearLayout.LayoutParams(-1,dp(48)))
        val volumeAppearance=section("Volume appearance")
        volumeAppearance.addView(text("Standalone volume bar",13f,0xffc7d1df.toInt()))
        sliderChoice=GlassChoice(this,listOf("Frosted","Live Blur","Liquid Glass")){update(settings.copy(volumeTheme=it))}
        volumeAppearance.addView(sliderChoice,LinearLayout.LayoutParams(-1,dp(48)).apply{topMargin=dp(8)})
        volumeAppearance.addView(text("System & Apps mixer (all sliders)",13f,0xffc7d1df.toInt()),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(14)})
        matchMixer=Switch(this).apply{text="Match volume bar material";setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(matchMixer=checked))}}
        volumeAppearance.addView(matchMixer,LinearLayout.LayoutParams(-1,dp(48)))
        backgroundChoice=GlassChoice(this,listOf("Frosted","Live Blur","Liquid Glass")){update(settings.copy(mixerTheme=it,matchMixer=false))}
        volumeAppearance.addView(backgroundChoice,LinearLayout.LayoutParams(-1,dp(48)).apply{topMargin=dp(8)})
        volumeAppearance.addView(text("Liquid Glass intensity",13f,0xffc7d1df.toInt()),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(14)})
        strengthChoice=GlassChoice(this,listOf("Soft","Heavy")){update(settings.copy(glassStrength=it))}
        volumeAppearance.addView(strengthChoice,LinearLayout.LayoutParams(-1,dp(46)).apply{topMargin=dp(8)})
        val optics=section("Glass & blur customization")
        refractionLabel=text("Refraction",13f,0xffc7d1df.toInt())
        optics.addView(refractionLabel)
        fun tuningSlider(maximum:Int,description:String,change:(Int)->Unit)=SeekBar(this).apply{
            max=maximum;contentDescription=description
            progressTintList=ColorStateList.valueOf(0xffd8e6ff.toInt());thumbTintList=ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onProgressChanged(bar:SeekBar?,progress:Int,fromUser:Boolean){if(fromUser && !updating)change(progress)}
                override fun onStartTrackingTouch(bar:SeekBar?){}
                override fun onStopTrackingTouch(bar:SeekBar?){}
            })
        }
        refractionSlider=tuningSlider(200,"Liquid Glass refraction"){update(settings.copy(refractionPercent=it),false)}
        optics.addView(refractionSlider,LinearLayout.LayoutParams(-1,dp(44)))
        liquidBlur=Switch(this).apply{
            text="Blur behind Liquid Glass";setTextColor(Color.WHITE)
            setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(liquidBlur=checked))}
        }
        optics.addView(liquidBlur,LinearLayout.LayoutParams(-1,dp(48)))
        blurRadiusLabel=text("Blur radius",13f,0xffc7d1df.toInt())
        optics.addView(blurRadiusLabel)
        blurRadiusSlider=tuningSlider(40,"Volume blur radius"){update(settings.copy(blurRadiusDp=it),false)}
        optics.addView(blurRadiusSlider,LinearLayout.LayoutParams(-1,dp(44)))
        optics.addView(text("Blur radius applies to Live Blur, Frosted and optional Liquid Glass blur. Higher blur can affect performance. Refraction follows your Soft / Heavy preset.",12f,0xffaab7ca.toInt()))
        optics.addView(action("Reset glass & blur"){update(settings.copy(refractionPercent=100,blurRadiusDp=10,liquidBlur=false))},LinearLayout.LayoutParams(-1,dp(44)).apply{topMargin=dp(8)})
        val colors=section("Colors")
        fillButton=action("Bar fill"){chooseColor("Bar fill",settings.fillColor,VolumePalette.defaultFill){update(settings.copy(fillColor=it))}}
        iconButton=action("Icons"){chooseColor("Icon color",settings.iconColor,0){update(settings.copy(iconColor=it,cyan=false))}}
        tintButton=action("Glass tint"){chooseColor("Liquid Glass tint",settings.glassTint,0){update(settings.copy(glassTint=it))}}
        glowButton=action("Glow color"){chooseColor("Edge glow color",settings.customGlow,0){update(settings.copy(customGlow=it,glowStyle=if(settings.glowStyle==0 && it!=0)1 else settings.glowStyle))}}
        listOf(fillButton,iconButton,tintButton,glowButton).forEach{colors.addView(it,LinearLayout.LayoutParams(-1,dp(46)).apply{bottomMargin=dp(5)})}
        colors.addView(action("Reset colors"){update(settings.copy(fillColor=VolumePalette.defaultFill,iconColor=0,glassTint=0,customGlow=0,cyan=false))},LinearLayout.LayoutParams(-1,dp(44)))
        safeGlass=Switch(this).apply{text="Glass compatibility mode";setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(safeGlass=checked))}}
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
        preview=PositionPreview(this){next->update(next,false)}
        position.addView(preview,LinearLayout.LayoutParams(-1,dp(238)))
        val demo=action("Play animation"){preview.playDemo()}
        position.addView(demo,LinearLayout.LayoutParams(-1,dp(44)).apply{topMargin=dp(8)})
        side=GlassChoice(this,listOf("Left","Right")){update(settings.copy(right=it==1))}
        position.addView(side,LinearLayout.LayoutParams(-1,dp(44)).apply{topMargin=dp(12)})
        landscapeSide=GlassChoice(this,listOf("Left","Center","Right")){update(settings.copy(landscapeX=it/2f))}
        position.addView(landscapeSide,LinearLayout.LayoutParams(-1,dp(44)).apply{topMargin=dp(12)})
        landscapeXLabel=text("Horizontal position",13f,0xffc7d1df.toInt())
        position.addView(landscapeXLabel,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(10)})
        landscapeX=SeekBar(this).apply{
            max=100;contentDescription="Landscape horizontal position"
            progressTintList=ColorStateList.valueOf(0xffd8e6ff.toInt());thumbTintList=ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onProgressChanged(bar:SeekBar?,progress:Int,fromUser:Boolean){if(fromUser&&!updating)update(settings.copy(landscapeX=progress/100f),false)}
                override fun onStartTrackingTouch(bar:SeekBar?){}
                override fun onStopTrackingTouch(bar:SeekBar?){}
            })
        }
        position.addView(landscapeX,LinearLayout.LayoutParams(-1,dp(40)))
        position.addView(text("Vertical position",13f,0xffc7d1df.toInt()),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(12)})
        height=SeekBar(this).apply{
            max=100;contentDescription="Vertical position"
            progressTintList=ColorStateList.valueOf(0xffd8e6ff.toInt())
            thumbTintList=ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onProgressChanged(bar:SeekBar?,progress:Int,fromUser:Boolean){if(fromUser&&!updating)update(if(settings.horizontalBar)settings.copy(landscapeY=progress/100f)else settings.copy(height=progress/100f),false)}
                override fun onStartTrackingTouch(bar:SeekBar?){}
                override fun onStopTrackingTouch(bar:SeekBar?){}
            })
        }
        position.addView(height,LinearLayout.LayoutParams(-1,dp(40)))
        val behavior=section("Volume behavior")
        behavior.addView(text("Landscape volume style",13f,0xffc7d1df.toInt()))
        barStyle=GlassChoice(this,listOf("Default capsule","Stacked glass")){update(settings.copy(horizontalBar=it==1))}
        behavior.addView(barStyle,LinearLayout.LayoutParams(-1,dp(46)).apply{topMargin=dp(8)})
        behavior.addView(text("Stacked glass is landscape only. Both styles support the thin edge rail. Swipe right to raise volume in stacked glass.",12f,0xffaab7ca.toInt()),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8);bottomMargin=dp(8)})
        startup=GlassChoice(this,listOf("Thin first","Full first")){update(settings.copy(thinFirst=it==0))}
        behavior.addView(startup,LinearLayout.LayoutParams(-1,dp(45)))
        cyan=Switch(this).apply{
            text="Cyan icons (all volume controls)";setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(cyan=checked))}
        }
        behavior.addView(cyan,LinearLayout.LayoutParams(-1,dp(48)).apply{topMargin=dp(5)})
        mediaDuringCalls=Switch(this).apply{
            text="Media volume during calls";setTextColor(Color.WHITE)
            setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(mediaDuringCalls=checked))}
        }
        behavior.addView(mediaDuringCalls,LinearLayout.LayoutParams(-1,dp(52)))
        behavior.addView(text("Adds a separate Media slider to the expanded mixer when call volume is active.",12f,0xffaab7ca.toInt()))
        val animations=section("Animation style")
        motion=GlassChoice(this,listOf("Classic","Wave","Particles")){update(settings.copy(motion=it));preview.playDemo()}
        animations.addView(motion,LinearLayout.LayoutParams(-1,dp(48)))
        val visibility=section("Mixer controls")
        showTabs=Switch(this).apply{text="System / Apps tabs";setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(showMixerTabs=checked))}}
        showSystem=Switch(this).apply{text="Horizontal System volume";setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(showSystemVolume=checked))}}
        showModes=Switch(this).apply{text="Sound / Vibrate / Silent";setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(showSoundModes=checked))}}
        listOf(showTabs,showSystem,showModes).forEach{visibility.addView(it,LinearLayout.LayoutParams(-1,dp(49)))}
        visibility.addView(text("System volume stays horizontal below the capsules. Hidden controls reduce the panel size.",12f,0xffaab7ca.toInt()))
        val apps=section("Individual app volume")
        appsEnabled=Switch(this).apply{
            text="Enable app volume";setTextColor(Color.WHITE);setOnCheckedChangeListener{_,checked->if(!updating)update(settings.copy(appVolume=checked))}
        }
        apps.addView(appsEnabled,LinearLayout.LayoutParams(-1,dp(48)))
        chooseApps=action("Choose apps"){pickApps()}
        apps.addView(chooseApps,LinearLayout.LayoutParams(-1,dp(44)))
        val about=section("About")
        about.addView(text("0.9.3 · Public Beta",14f,0xffb8eaff.toInt()),LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(10)})
        about.addView(action("Public Beta information"){welcome?.dismiss();welcome=WelcomeFlow(this);welcome?.reviewBeta()},LinearLayout.LayoutParams(-1,dp(46)).apply{bottomMargin=dp(8)})
        about.addView(action("Telegram · @s23_hype"){WelcomeFlow.openChannel(this)},LinearLayout.LayoutParams(-1,dp(46)))
        about.addView(action("Privacy information"){welcome?.dismiss();welcome=WelcomeFlow(this);welcome?.show(true)},LinearLayout.LayoutParams(-1,dp(46)).apply{topMargin=dp(8)})
        about.addView(action("Open source licenses"){showLicenses()},LinearLayout.LayoutParams(-1,dp(46)).apply{topMargin=dp(8)})
        body.addView(text("Made by s23_hype",11f,0xffaab7ca.toInt()).apply{gravity=Gravity.CENTER},LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(20)})
        for(choice in listOf(themeChoice,sliderChoice,backgroundChoice,strengthChoice,side,landscapeSide,startup,barStyle,motion,glowChoice)){
            choice.source={atmosphere.sourceFor(choice)};glassViews.add(choice)
        }
        val visibleGlass=Rect()
        atmosphere.onFrame={if(settings.theme==2)glassViews.forEach{if(it.isShown && it.getGlobalVisibleRect(visibleGlass))it.postInvalidateOnAnimation()}}
        scroll.setOnScrollChangeListener{_,_,_,_,_->if(settings.theme==2)glassViews.forEach{it.invalidate()}}
        setContentView(root);root.requestApplyInsets()
        render(false);applyTheme()
        blurListener=java.util.function.Consumer<Boolean>{enabled->runOnUiThread{
            if(!isDestroyed){blurSupported=enabled;applyTheme();runCatching{window.setBackgroundBlurRadius(if(enabled)dp(blurRadius())else 0)}}
        }}
        runCatching{windowManager.addCrossWindowBlurEnabledListener(mainExecutor,blurListener!!)}
        runCatching{window.setBackgroundBlurRadius(if(blurSupported)dp(blurRadius())else 0)}
        root.post{
            if(!isDestroyed){welcome=WelcomeFlow(this);welcome?.show(false)}
            if(!entrancePlayed && !isDestroyed){
                entrancePlayed=true
                (listOf<View>(header)+panels).forEachIndexed{i,v->
                    v.alpha=0f;v.translationY=dp(16).toFloat();v.scaleX=.965f;v.scaleY=.965f;v.rotationX=4f;v.cameraDistance=dp(1800).toFloat()
                    v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).rotationX(0f).setStartDelay(i*45L).setDuration(460L).setInterpolator(PathInterpolator(.2f,.75f,.25f,1f)).start()
                }
            }
        }
    }
    private fun showLicenses(){
        val credits=runCatching{assets.open("licenses/credits.txt").bufferedReader().use{it.readText()}}.getOrDefault("See the source repository for licenses.")
        android.app.AlertDialog.Builder(this).setTitle("Open source licenses").setMessage(credits).setPositiveButton("Close",null)
            .setNeutralButton("GPLv3"){_,_->licenseText("GPLv3","licenses/gpl-3.0.txt")}
            .setNegativeButton("Apache 2.0"){_,_->licenseText("Apache 2.0","licenses/android_liquid_glass_apache.txt")}.show()
    }
    private fun licenseText(title:String,path:String){
        val content=runCatching{assets.open(path).bufferedReader().use{it.readText()}}.getOrDefault("See the source repository.")
        android.app.AlertDialog.Builder(this).setTitle(title).setMessage(content).setPositiveButton("Close",null).show()
    }
    override fun onResume(){super.onResume();if(::atmosphere.isInitialized)atmosphere.resumeMotion()}
    override fun onPause(){if(::atmosphere.isInitialized)atmosphere.pauseMotion();if(::preview.isInitialized)preview.stopDemo();super.onPause()}
    override fun onDestroy(){
        welcome?.dismiss();welcome=null
        themeAnimator?.cancel();if(::atmosphere.isInitialized)atmosphere.pauseMotion()
        blurListener?.let{runCatching{windowManager.removeCrossWindowBlurEnabledListener(it)}}
        super.onDestroy()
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
                text=label;textSize=13f;gravity=Gravity.CENTER;setTextColor(Color.WHITE)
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
        p.color=0x25101825;c.drawRoundRect(0f,0f,width.toFloat(),height.toFloat(),radius,radius,p)
        val w=(width-paddingLeft-paddingRight).toFloat()/childCount.coerceAtLeast(1)
        val x=paddingLeft+w*position
        selectedRect.set(x,paddingTop.toFloat(),x+w,height-paddingBottom.toFloat())
        if(material.toInt()!=2 || !lens.draw(c,p,selectedRect,13*d,source?.invoke(),255,0x353c536d)){
            p.color=Color.argb(if(material.toInt()==0)74 else 46,225,240,255)
            c.drawRoundRect(selectedRect,13*d,13*d,p)
        }
        GlassMaterial.edge(c,p,selectedRect,13*d,material.toInt(),255,d)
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
            intArrayOf(0xff03060a.toInt(),0xff19283e.toInt(),0xff241a32.toInt(),0xff071217.toInt()),floatArrayOf(0f,.36f,.68f,1f),Shader.TileMode.CLAMP)
    }
    private var animator:ValueAnimator?=null
    private val colors=intArrayOf(0x50355999,0x00355999)
    private val violet=intArrayOf(0x403b2859,0x003b2859)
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

private class PositionPreview(context:Context,private val changed:(VolumeSettings)->Unit):View(context){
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
        val changedPosition=next.right!=settings.right || next.height!=settings.height || next.thinFirst!=settings.thinFirst || next.horizontalBar!=settings.horizontalBar || next.landscapePositionX!=settings.landscapePositionX || next.landscapeY!=settings.landscapeY
        if(next.horizontalBar!=settings.horizontalBar)clearPreview()
        settings=next;materialLens.configure(settings);edgeGlow.configure(settings)
        val targetSide=if(next.horizontalBar)next.landscapePositionX else if(next.right)1f else 0f
        val targetY=if(next.horizontalBar)next.landscapeY else next.height
        val targetExpansion=if(next.thinFirst)0f else 1f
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
    fun stopDemo(){demoAnimator?.cancel();demoAnimator=null;stretch=0f;demoReveal=1f;level=.55f;expansion=if(settings.thinFirst)0f else 1f;liquid.reset(level);invalidate()}
    fun playDemo(){
        positionAnimator?.cancel();stopDemo();previousTime=0L
        demoAnimator=ValueAnimator.ofFloat(0f,1f).apply{
            duration=2800L;interpolator=android.view.animation.LinearInterpolator()
            addUpdateListener{
                val t=it.animatedValue as Float
                fun smooth(x:Float):Float{val z=x.coerceIn(0f,1f);return z*z*(3f-2f*z)}
                demoReveal=if(settings.horizontalBar)when{t<.10f->smooth(t/.10f);t<.83f->1f;t<.96f->1f-smooth((t-.83f)/.13f);else->smooth((t-.96f)/.04f)}else 1f
                expansion=when{t<.14f->smooth(t/.14f);t<.48f->1f;t<.64f->1f-smooth((t-.48f)/.16f);t<.86f->0f;else->smooth((t-.86f)/.14f)*(if(settings.thinFirst)0f else 1f)}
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
        val barW=if(settings.horizontalBar)w*.235f*lerpDemo((124f+20f*level)/170f,1f,expansion)*(1f+.065f*abs(stretch))*lerpDemo(.42f,1f,demoReveal) else w*(.027f+.132f*expansion)*(1f-.10f*abs(stretch))
        val barH=if(settings.horizontalBar)h*.17f*lerpDemo((8f-2.6f*abs(stretch))/58f,1f,expansion)*lerpDemo(.46f,1f,demoReveal) else h*(.25f+.04f*abs(stretch))
        val left=phone.left+w*.035f;val right=phone.right-barW-w*.035f
        val restX=left+(right-left)*side
        val x=if(settings.horizontalBar)lerpDemo(if(side>.75f)phone.right else if(side<.25f)phone.left-barW else restX,restX,demoReveal)else restX
        val top=if(settings.horizontalBar){val fullH=h*.17f;val fullTop=phone.top+(h-fullH)*vertical;val thinCenter=if(vertical<.25f)fullTop+fullH*.094f else if(vertical>.75f)fullTop+fullH*.906f else fullTop+fullH*.5f;lerpDemo(thinCenter,fullTop+fullH*.5f,expansion)-barH/2f}else phone.top+h*.065f+(h*.83f-barH)*vertical
        capsule.set(x,top,x+barW,top+barH)
        if(settings.horizontalBar){
            if(demoReveal<=.005f)return
            val phoneClip=c.save();clip.reset();clip.addRoundRect(phone,radius,radius,Path.Direction.CW);c.clipPath(clip)
            val rad=barH/2f
            edgeGlow.halo(c,capsule,rad,true,demoReveal,expansion,level,abs(stretch).coerceIn(0f,1f))
            if(settings.sliderTheme!=2 || expansion<.20f || !materialLens.draw(c,p,capsule,rad,wallpaper,255,volumeOptics=true,heavy=settings.glassStrength==1,softSource=blurredWallpaper)) GlassMaterial.surface(c,p,capsule,rad,if(settings.sliderTheme!=2 || settings.liquidBlur || settings.safeGlass)blurredWallpaper else wallpaper,settings.sliderTheme,255,expansion)
            GlassMaterial.edge(c,p,capsule,rad,settings.sliderTheme,(255*expansion).toInt(),resources.displayMetrics.density)
            clip.reset();clip.addRoundRect(capsule,rad,rad,Path.Direction.CW)
            val save=c.save();c.clipPath(clip);p.color=settings.fillColor;c.drawPath(liquid.makeHorizontal(capsule,level,settings.motion),p);if(expansion>.35f)liquid.horizontalParticles(c,capsule,level,settings.motion,expansion)
            val iconColor=if(level*barW>barH*.54f)VolumePalette.filledIcon(settings,255)else VolumePalette.icon(settings,Color.WHITE)
            if(expansion>.35f){val q=((expansion-.35f)/.65f).coerceIn(0f,1f);val alpha=(255*q*q*(3f-2f*q)).toInt();speaker.draw(c,capsule.left+barH*.54f,capsule.centerY(),barH/58f*.84f,level,(iconColor and 0x00ffffff) or (alpha shl 24))}
            c.restoreToCount(save)
            edgeGlow.rim(c,capsule,rad,true,demoReveal,expansion,level,abs(stretch).coerceIn(0f,1f))
            c.restoreToCount(phoneClip);return
        }
        edgeGlow.halo(c,capsule,barW/2,false,1f,expansion,level,abs(stretch).coerceIn(0f,1f))
        if(settings.sliderTheme!=2 || !materialLens.draw(c,p,capsule,barW/2,wallpaper,255,volumeOptics=true,heavy=settings.glassStrength==1,softSource=blurredWallpaper))
            GlassMaterial.surface(c,p,capsule,barW/2,if(settings.sliderTheme!=2 || settings.liquidBlur || settings.safeGlass)blurredWallpaper else wallpaper,settings.sliderTheme,255,expansion)
        GlassMaterial.edge(c,p,capsule,barW/2,settings.sliderTheme,255,resources.displayMetrics.density)
        clip.reset();clip.addRoundRect(capsule,barW/2,barW/2,Path.Direction.CW)
        val save=c.save();c.clipPath(clip);p.color=settings.fillColor;c.drawPath(liquid.make(capsule,level,settings.motion),p)
        liquid.particles(c,capsule,level,settings.motion,1f);c.restoreToCount(save)
        edgeGlow.rim(c,capsule,barW/2,false,1f,expansion,level,abs(stretch).coerceIn(0f,1f))
        if(expansion>.35f){
            val color=VolumePalette.filledIcon(settings,255)
            speaker.draw(c,capsule.centerX(),capsule.bottom-barH*.19f,barW/(if(settings.horizontalBar)40f else 58f)*(if(settings.horizontalBar).68f else .90f),level,color)
        }
    }
    override fun onTouchEvent(e:MotionEvent):Boolean{
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE->{
                parent.requestDisallowInterceptTouchEvent(true)
                val h=phone.height()
                if(h>0){
                    if(settings.horizontalBar){
                        val bw=phone.width()*.235f;val bh=h*.17f;val margin=phone.width()*.035f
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
        if(mode!=2 || !lens.draw(canvas,p,r,rad,source(),230,0x40182035)){
            p.style=Paint.Style.FILL;p.shader=null
            p.color=Color.argb(if(mode==0)44 else 16,225,235,250)
            canvas.drawRoundRect(r,rad,rad,p)
        }
        GlassMaterial.edge(canvas,p,r,rad,mode,255,density)
    }
    override fun setAlpha(alpha:Int){}
    override fun setColorFilter(filter:ColorFilter?){}
    @Deprecated("Deprecated in Android") override fun getOpacity()=PixelFormat.TRANSLUCENT
}
