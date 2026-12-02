package com.s23hype.iosvolume

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.*
import kotlin.math.*

internal class WelcomeFlow(private val activity:Activity){
    companion object{
        private const val CHANNEL="https://t.me/s23_hype"
        private const val BETA_NOTICE_VERSION=1
        fun openChannel(activity:Activity){
            runCatching{activity.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(CHANNEL)))}
                .onFailure{Toast.makeText(activity,CHANNEL,Toast.LENGTH_LONG).show()}
        }
    }
    private val prefs=activity.getSharedPreferences("onboarding",Context.MODE_PRIVATE)
    private var dialog:Dialog?=null
    private fun dp(v:Int)=(v*activity.resources.displayMetrics.density+.5f).toInt()
    fun dismiss(){dialog?.dismiss();dialog=null}
    fun show(review:Boolean){
        if(activity.isFinishing || activity.isDestroyed)return
        if(review)privacy(true)
        else if(prefs.getInt("public_beta_notice",0)<BETA_NOTICE_VERSION)beta(false)
        else continueOnboarding()
    }
    private fun continueOnboarding(){
        if(prefs.getInt("privacy_version",0)<1)privacy(false)
        else if(!prefs.getBoolean("invite_seen",false))invite()
        else dismiss()
    }
    fun reviewBeta(){beta(true)}
    private fun beta(review:Boolean){
        page(0,"Public Beta","iOSVolume · 0.9.15\n${UiText.tr(activity,"Made by s23_hype")}",!review){box->
            val tag=label("EARLY ACCESS",11f,0xffb8eaff.toInt(),true).apply{
                letterSpacing=.12f
                background=GradientDrawable().apply{cornerRadius=dp(14).toFloat();setColor(0x222db6de);setStroke(dp(1),0x5588dfff)}
                setPadding(dp(14),dp(7),dp(14),dp(7))
            }
            box.addView(tag,LinearLayout.LayoutParams(-2,-2).apply{gravity=Gravity.CENTER_HORIZONTAL;bottomMargin=dp(14)})
            box.addView(button("Language",false){UiText.choose(activity)},LinearLayout.LayoutParams(-1,dp(44)).apply{bottomMargin=dp(8)})
            val info=label("This is an experimental SystemUI module. Some animations, glass effects and volume controls may behave differently across Samsung devices and One UI versions.\n\nEnable only System UI in LSPosed and restart once. If the module causes instability, disable it and restart your device.\n\nReport issues with your device model, One UI version and a screen recording (avoid sharing private content).",13f,0xffd0d7e3.toInt()).apply{gravity=Gravity.START;setLineSpacing(dp(3).toFloat(),1f)}
            box.addView(info,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(12)})
            if(review){
                box.addView(button("Close",true){dismiss()},LinearLayout.LayoutParams(-1,dp(51)))
            }else{
                val consent=CheckBox(activity).apply{
                    text=UiText.tr(activity,"I understand this is a public beta.");textSize=13f;setTextColor(Color.WHITE)
                    buttonTintList=ColorStateList.valueOf(0xff91d8eb.toInt())
                }
                box.addView(consent,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(8)})
                val enter=button("Confirm & continue",true){
                    if(consent.isChecked){
                        prefs.edit().putInt("public_beta_notice",BETA_NOTICE_VERSION).apply()
                        continueOnboarding()
                    }
                }.apply{isEnabled=false;alpha=.45f}
                consent.setOnCheckedChangeListener{_,checked->enter.isEnabled=checked;enter.alpha=if(checked)1f else .45f}
                box.addView(enter,LinearLayout.LayoutParams(-1,dp(51)))
                box.addView(button("Exit",false){dismiss();activity.finish()},LinearLayout.LayoutParams(-1,dp(45)).apply{topMargin=dp(8)})
            }
        }
    }
    private fun label(t:String,size:Float,color:Int=Color.WHITE,medium:Boolean=false)=TextView(activity).apply{
        text=UiText.tr(activity,t);textSize=size;setTextColor(color);gravity=Gravity.CENTER
        typeface=Typeface.create(if(medium)"sans-serif-medium" else "sans-serif",Typeface.NORMAL)
    }
    private fun button(title:String,primary:Boolean,click:()->Unit)=Button(activity).apply{
        text=UiText.tr(activity,title);isAllCaps=false;textSize=14f;setTextColor(Color.WHITE)
        minHeight=0;minimumHeight=0
        val bg=GradientDrawable().apply{setColor(if(primary)0xff21436a.toInt() else 0x192b354a);cornerRadius=dp(18).toFloat();setStroke(dp(1),0x35b9d8fa)}
        background=RippleDrawable(ColorStateList.valueOf(0x30ffffff),bg,null)
        setOnClickListener{performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);click()}
    }
    private fun page(kind:Int,title:String,description:String,required:Boolean,build:(LinearLayout)->Unit){
        dismiss()
        if(activity.isFinishing || activity.isDestroyed)return
        val d=Dialog(activity)
        val shell=LinearLayout(activity).apply{
            orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_HORIZONTAL
            setPadding(dp(18),dp(16),dp(18),dp(18))
            background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(0xff172334.toInt(),0xff090d16.toInt(),0xff101321.toInt())).apply{
                cornerRadius=dp(30).toFloat();setStroke(dp(1),0x66afc8e8)
            }
        }
        shell.addView(DepthEmblem(activity,kind),LinearLayout.LayoutParams(-1,dp(125)))
        shell.addView(label(title,25f,Color.WHITE,true))
        shell.addView(label(description,14f,0xffc5cedd.toInt()),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(9);bottomMargin=dp(16)})
        build(shell)
        val scroll=ScrollView(activity).apply{isVerticalScrollBarEnabled=false;addView(shell,FrameLayout.LayoutParams(-1,-2))}
        d.setContentView(scroll);d.setCancelable(!required);d.setCanceledOnTouchOutside(!required)
        d.show()
        d.window?.let{RefreshTarget.apply(it,scroll)}
        d.window?.apply{
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT));addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);setDimAmount(.64f)
            setLayout((activity.resources.displayMetrics.widthPixels-dp(34)).coerceAtMost(dp(420)),WindowManager.LayoutParams.WRAP_CONTENT)
        }
        dialog=d
        shell.alpha=0f;shell.scaleX=.91f;shell.scaleY=.91f;shell.translationY=dp(12).toFloat()
        shell.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(430L)
            .setInterpolator(PathInterpolator(.20f,.75f,.25f,1f)).start()
    }
    private fun privacy(review:Boolean){
        page(1,"Privacy & data","Your device. Your controls.",!review){box->
            val info=label("• Appearance settings and selected app identifiers are stored on your device.\n\n• SystemUI samples the visible screen in memory for live blur and glass. The module does not save or upload captured frames.\n\n• Audio stream, output device and app playback information are used for volume controls. The module does not record microphone audio.\n\n• No analytics, account or remote data submission is added. Telegram is optional and opens externally. This acknowledgement controls the settings app, not LSPosed activation.",13f,0xffd0d7e3.toInt()).apply{gravity=Gravity.START;setLineSpacing(dp(2).toFloat(),1f)}
            box.addView(info,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(15)})
            box.addView(button(if(review)"Close" else "I understand and agree",true){
                if(review)dismiss()else{prefs.edit().putInt("privacy_version",1).apply();invite()}
            },LinearLayout.LayoutParams(-1,dp(51)))
            if(!review)box.addView(button("Decline and exit",false){dismiss();activity.finish()},LinearLayout.LayoutParams(-1,dp(45)).apply{topMargin=dp(8)})
        }
    }
    private fun invite(){
        page(2,"Join s23_hype","Module updates, new releases and community support.",true){box->
            box.addView(label("t.me/s23_hype",14f,0xff91c7ff.toInt(),true),LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(16)})
            box.addView(button("Open Telegram channel",true){
                prefs.edit().putBoolean("invite_seen",true).apply();dismiss();openChannel(activity)
            },LinearLayout.LayoutParams(-1,dp(51)))
            box.addView(button("Not now · continue",false){
                prefs.edit().putBoolean("invite_seen",true).apply();dismiss()
            },LinearLayout.LayoutParams(-1,dp(47)).apply{topMargin=dp(8)})
        }
    }
}

/** Layered perspective emblem with animated depth, refraction and specular highlights. */
internal class DepthEmblem(context:Context,private val kind:Int):View(context){
    private val d=resources.displayMetrics.density
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val path=Path()
    private val rect=RectF()
    private val lens=LiquidMaterial(1f)
    private var phase=0f
    private val emblemTheme=VolumeSettings.local(context).theme
    private var animator:ValueAnimator?=null
    override fun onAttachedToWindow(){
        super.onAttachedToWindow()
        animator=ValueAnimator.ofFloat(0f,1f).apply{
            duration=6800L;repeatCount=ValueAnimator.INFINITE;interpolator=LinearInterpolator()
            addUpdateListener{phase=it.animatedValue as Float;postInvalidateOnAnimation()};start()
        }
    }
    override fun onDetachedFromWindow(){animator?.cancel();animator=null;super.onDetachedFromWindow()}
    override fun onDraw(c:Canvas){
        val size=min(width.toFloat(),height.toFloat())*.73f
        if(size<1f)return
        val a=phase*2f*PI.toFloat()
        val saved=c.save();c.translate(width/2f,height/2f+sin(a)*3f*d);c.scale(size/100f,size/100f)
        p.shader=RadialGradient(0f,7f,75f,intArrayOf(0x704278bf,0x004278bf),null,Shader.TileMode.CLAMP)
        p.alpha=255;c.drawCircle(0f,7f,75f,p);p.shader=null
        c.rotate(-8f+sin(a)*7f);c.skew(.08f*cos(a),0f);c.scale(.93f+.07f*cos(a),1f)
        val source=LinearGradient(-55f,-45f,55f,55f,intArrayOf(0xff2e4a77.toInt(),0xff111b2b.toInt(),0xff4b3b69.toInt(),0xff102733.toInt()),null,Shader.TileMode.CLAMP)
        for(i in 8 downTo 1){
            val offset=i*1.1f;rect.set(-44f+offset,-44f+offset,44f+offset,44f+offset)
            p.color=Color.argb(230,12+i*2,20+i*3,34+i*4);c.drawRoundRect(rect,23f,23f,p)
        }
        rect.set(-44f,-44f,44f,44f)
        val theme=emblemTheme
        if(theme!=2 || !lens.draw(c,p,rect,23f,source,255,0x20132137))
            GlassMaterial.surface(c,p,rect,23f,source,theme,255,1f)
        GlassMaterial.edge(c,p,rect,23f,theme,255,1f)
        p.color=0xffe6f4ff.toInt()
        when(kind){
            0->for(i in 0..2){
                val x=-22f+i*22f;val h=40f+12f*sin(a+i*.8f)
                rect.set(x-6f,-h/2,x+6f,h/2)
                p.color=0xff8aa7cd.toInt();c.drawRoundRect(rect,6f,6f,p)
                rect.top=rect.bottom-h*(.48f+.18f*sin(a+i))
                p.color=Color.WHITE;c.drawRoundRect(rect,6f,6f,p)
            }
            1->{
                path.reset();path.moveTo(0f,-27f);path.lineTo(23f,-17f);path.lineTo(20f,7f)
                path.quadTo(16f,22f,0f,30f);path.quadTo(-16f,22f,-20f,7f);path.lineTo(-23f,-17f);path.close()
                c.drawPath(path,p);p.color=0xff20364f.toInt();p.style=Paint.Style.STROKE;p.strokeWidth=4.5f;p.strokeCap=Paint.Cap.ROUND
                c.drawLine(-10f,0f,-2f,9f,p);c.drawLine(-2f,9f,12f,-9f,p);p.style=Paint.Style.FILL
            }
            else->{
                path.reset();path.moveTo(-26f,-3f);path.lineTo(27f,-25f);path.lineTo(16f,27f);path.lineTo(0f,12f);path.lineTo(-10f,20f);path.lineTo(-11f,3f);path.close();c.drawPath(path,p)
                p.color=0xff8db5df.toInt();path.reset();path.moveTo(-11f,3f);path.lineTo(15f,-13f);path.lineTo(0f,12f);path.lineTo(-10f,20f);path.close();c.drawPath(path,p)
            }
        }
        c.restoreToCount(saved)
    }
}
