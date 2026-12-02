package com.s23hype.iosvolume

import android.graphics.*
import com.drdisagree.glasslayer.xposed.glass.LiquidGlassShader
import com.drdisagree.glasslayer.xposed.glass.LiquidGlassStyle

/** Three distinct materials over a continuously updated backdrop.
 * Geometry and motion stay entirely in the existing renderers. */
internal object GlassMaterial {
    fun surface(c:Canvas,p:Paint,r:RectF,rad:Float,blur:Shader?,theme:Int,opacity:Int,expansion:Float){
        val a=opacity.coerceIn(0,255)
        p.style=Paint.Style.FILL;p.shader=null
        if(blur!=null){
            p.color=Color.WHITE;p.shader=blur;p.alpha=a
            c.drawRoundRect(r,rad,rad,p);p.shader=null
        }else{
            p.color=Color.argb((a*.62f).toInt(),43,48,59)
            c.drawRoundRect(r,rad,rad,p)
        }
        if(theme==0){
            p.color=Color.argb((a*(.17f+.07f*expansion)).toInt(),225,230,240)
            c.drawRoundRect(r,rad,rad,p)
            p.color=Color.argb((a*.18f).toInt(),24,29,39)
        }else p.color=Color.argb((a*.14f).toInt(),20,24,32)
        c.drawRoundRect(r,rad,rad,p)
    }
    fun edge(c:Canvas,p:Paint,r:RectF,rad:Float,theme:Int,opacity:Int,density:Float){
        if(theme==1 || opacity<=0)return
        p.shader=null;p.style=Paint.Style.STROKE;p.strokeWidth=.65f*density
        p.color=Color.argb((opacity.coerceIn(0,255)*(if(theme==2).50f else .30f)).toInt(),240,244,250)
        c.drawRoundRect(r,rad,rad,p);p.style=Paint.Style.FILL
    }
    fun hudEdge(c:Canvas,p:Paint,r:RectF,rad:Float,opacity:Int,density:Float,settings:VolumeSettings,expansion:Float){
        if(!settings.darkRim){edge(c,p,r,rad,settings.sliderTheme,(opacity*expansion).toInt(),density);return}
        if(opacity<=0 || r.isEmpty)return
        p.shader=null;p.style=Paint.Style.STROKE;p.strokeWidth=.55f*density
        p.color=Color.argb((opacity.coerceIn(0,255)*.18f).toInt(),0,0,0)
        c.drawRoundRect(r,rad,rad,p);p.style=Paint.Style.FILL
    }
    fun hudSurface(c:Canvas,p:Paint,r:RectF,rad:Float,source:Shader?,settings:VolumeSettings,opacity:Int){
        surface(c,p,r,rad,source,settings.sliderTheme,opacity,1f)
        if(settings.sliderTheme==2){
            p.shader=null;p.style=Paint.Style.FILL
            val tint=VolumePalette.tint(settings,0x301c2331)
            p.color=VolumePalette.alpha(tint,Color.alpha(tint)*opacity.coerceIn(0,255)/255)
            c.drawRoundRect(r,rad,rad,p)
        }
    }
    fun hudFill(settings:VolumeSettings,opacity:Int,optical:Boolean):Int=
        VolumePalette.alpha(settings.fillColor,(opacity.coerceIn(0,255)*(if(optical && settings.bodyRefraction).86f else 1f)).toInt())
    fun track(c:Canvas,p:Paint,r:RectF,rad:Float,theme:Int,opacity:Int,density:Float){
        p.shader=null;p.style=Paint.Style.FILL
        p.color=Color.argb((opacity.coerceIn(0,255)*(if(theme==0).18f else if(theme==2).12f else .09f)).toInt(),245,248,255)
        c.drawRoundRect(r,rad,rad,p)
        edge(c,p,r,rad,theme,opacity,density)
    }
}

/** Each renderer owns a lens so mutable shader uniforms never leak across surfaces. */
internal class LiquidMaterial(private val density:Float){
    private val fast by lazy { VolumeOptics(density) }
    private val lens by lazy { runCatching{LiquidGlassShader.create()}.onFailure{android.util.Log.w("iOSVolume","Liquid Glass shader compilation failed",it)}.getOrNull() }
    private val radii=FloatArray(4)
    private val style=LiquidGlassStyle(refraction=1.10f,reflection=.35f,rim=.35f,shadow=1.15f)
    private val volumeStyle=LiquidGlassStyle(refraction=.83f,reflection=.70f,rim=.56f,shadow=.92f)
    private val heavyStyle=LiquidGlassStyle(refraction=1.32f,reflection=1.04f,rim=.78f,shadow=1.20f)
    private var failed=false
    private var refraction=1f
    private var blurGlass=false
    private var palette=VolumeSettings()
    private var tunedSoft=volumeStyle
    private var tunedHeavy=heavyStyle
    fun configure(settings:VolumeSettings){
        palette=settings
        val next=settings.refractionPercent.coerceIn(0,200)/100f
        refraction=next
        fun tune(base:LiquidGlassStyle)=base.copy(refraction=base.refraction*next,reflection=base.reflection*settings.reflectionPercent.coerceIn(0,200)/100f,rim=base.rim*settings.rimPercent.coerceIn(0,200)/100f,shadow=base.shadow*settings.depthPercent.coerceIn(0,200)/100f)
        tunedSoft=tune(volumeStyle);tunedHeavy=tune(heavyStyle)
        blurGlass=settings.liquidBlur && settings.blurRadiusDp>0
    }
    fun draw(c:Canvas,p:Paint,r:RectF,rad:Float,source:Shader?,opacity:Int,tint:Int=0x3028282a,volumeOptics:Boolean=false,heavy:Boolean=false,softSource:Shader?=null,hud:Boolean=false):Boolean{
        if(source==null || (volumeOptics && palette.safeGlass))return false
        val actualTint=if(volumeOptics)VolumePalette.tint(palette,tint)else tint
        // Refraction is still applied to the softened source; the glass rim stays sharp.
        val opticalSource=if(volumeOptics && blurGlass)softSource ?: source else source
        if(volumeOptics && fast.draw(c,p,r,rad,opticalSource,opacity,actualTint,heavy,refraction,palette.reflectionPercent/100f,palette.rimPercent/100f,palette.depthPercent/100f,hud,hud && palette.bodyRefraction,hud && palette.darkRim))return true
        val shader=lens ?: return false
        if(failed || source==null || !c.isHardwareAccelerated || r.width()<1f || r.height()<1f)return false
        return try{
            radii.fill(rad)
            LiquidGlassShader.update(shader,r.left,r.top,r.width(),r.height(),radii,actualTint,if(volumeOptics){if(hud && palette.darkRim){val selected=if(heavy)tunedHeavy else tunedSoft;selected.copy(rim=selected.rim*.25f,reflection=selected.reflection*.65f)}else if(heavy)tunedHeavy else tunedSoft}else style,density,optical=if(volumeOptics)1f else 0f)
            shader.setInputShader("image",opticalSource)
            shader.setInputShader("softImage",opticalSource)
            shader.setFloatUniform("bodySoftness",0f)
            p.style=Paint.Style.FILL;p.color=Color.WHITE;p.shader=shader;p.alpha=opacity.coerceIn(0,255)
            c.drawRoundRect(r,rad,rad,p);true
        }catch(e:Throwable){failed=true;android.util.Log.w("iOSVolume","Liquid material fallback",e);false}
        finally{p.shader=null}
    }
}
