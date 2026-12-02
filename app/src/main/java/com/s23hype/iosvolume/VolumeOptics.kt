package com.s23hype.iosvolume

import android.graphics.*
import kotlin.math.min

/** Volume-only optical path. One sample across the clear body, with the
 * chromatic edge samples restricted to Heavy mode. No joined-shape evaluation. */
internal class VolumeOptics(private val density:Float){
    private val shader=runCatching{RuntimeShader(SOURCE)}.onFailure{
        android.util.Log.w("iOSVolume","Fast optics unavailable",it)
    }.getOrNull()
    private val previous=RectF()
    private var previousRadius=-1f
    private var previousHeavy=false
    private var previousHud=false
    private var previousBody=false
    private var previousDarkRim=false
    private var previousTint=0
    private var previousRefraction=-1f
    private var previousReflection=-1f
    private var previousRim=-1f
    private var previousDepth=-1f
    private var previousSource:Shader?=null
    private var failed=false
    fun draw(c:Canvas,p:Paint,r:RectF,rad:Float,source:Shader,opacity:Int,tint:Int,heavy:Boolean,refraction:Float=1f,reflection:Float=1f,rim:Float=1f,depth:Float=1f,hud:Boolean=false,fullBody:Boolean=false,darkRim:Boolean=false):Boolean{
        val lens=shader ?: return false
        if(failed || !c.isHardwareAccelerated || r.width()<1f || r.height()<1f)return false
        return try{
            // Geometry uniforms only change when the shape changes; backdrop
            // binding only changes when a capture is actually published.
            if(previous!=r || previousRadius!=rad || previousHeavy!=heavy || previousHud!=hud || previousBody!=fullBody || previousDarkRim!=darkRim || previousTint!=tint || previousRefraction!=refraction || previousReflection!=reflection || previousRim!=rim || previousDepth!=depth){
                val radius=rad.coerceIn(0f,min(r.width(),r.height())*.5f)
                val edge=(min(r.width(),r.height())*.27f).coerceAtMost(29f*density).coerceAtLeast(1f)
                lens.setFloatUniform("center",r.centerX(),r.centerY())
                lens.setFloatUniform("halfSize",r.width()*.5f,r.height()*.5f)
                lens.setFloatUniform("radius",radius)
                lens.setFloatUniform("edge",edge)
                lens.setFloatUniform("bendStrength",edge*(if(heavy)1.32f else .83f)*refraction.coerceIn(0f,2f))
                // Body refraction stays in the same physical range as the capsule
                // shrinks. Limit the rim width relative to the narrow dimension.
                lens.setFloatUniform("bodyStrength",if(fullBody) (if(heavy)8f else 5f)*density*refraction.coerceIn(0f,2f) else 0f)
                lens.setFloatUniform("hud",if(hud)1f else 0f)
                lens.setFloatUniform("darkRim",if(darkRim)1f else 0f)
                lens.setFloatUniform("strength",if(heavy)1f else 0f)
                lens.setFloatUniform("rimWidth",if(hud) min((if(darkRim)1.0f else 2.8f)*density,min(r.width(),r.height())*.10f).coerceAtLeast(.35f) else (2.8f*density).coerceAtLeast(1f))
                lens.setFloatUniform("reflectionGain",reflection.coerceIn(0f,2f))
                lens.setFloatUniform("rimGain",rim.coerceIn(0f,2f))
                lens.setFloatUniform("depthGain",depth.coerceIn(0f,2f))
                lens.setFloatUniform("tint",Color.red(tint)/255f,Color.green(tint)/255f,Color.blue(tint)/255f,Color.alpha(tint)/255f)
                previous.set(r);previousRadius=rad;previousHeavy=heavy;previousHud=hud;previousBody=fullBody;previousDarkRim=darkRim;previousTint=tint;previousRefraction=refraction;previousReflection=reflection;previousRim=rim;previousDepth=depth
            }
            if(previousSource!==source){lens.setInputShader("image",source);previousSource=source}
            p.style=Paint.Style.FILL;p.color=Color.WHITE;p.shader=lens;p.alpha=opacity.coerceIn(0,255)
            c.drawRoundRect(r,rad,rad,p)
            true
        }catch(e:Throwable){failed=true;android.util.Log.w("iOSVolume","Fast optics fallback",e);false}
        finally{p.shader=null}
    }
    companion object{
        private const val SOURCE="""
            uniform shader image;
            uniform float2 center;
            uniform float2 halfSize;
            uniform float radius;
            uniform float edge;
            uniform float bendStrength;
            uniform float bodyStrength;
            uniform float hud;
            uniform float darkRim;
            uniform float strength;
            uniform float rimWidth;
            uniform float reflectionGain;
            uniform float rimGain;
            uniform float depthGain;
            uniform float4 tint;
            half4 main(float2 pos){
                float2 p=pos-center;
                float2 q=abs(p)-(halfSize-float2(radius));
                float2 o=max(q,float2(0.0));
                float len=length(o);
                float distance=len+min(max(q.x,q.y),0.0)-radius;
                float band=clamp(1.0+distance/edge,0.0,1.0);
                float bend=band*band*(3.0-2.0*band);
                float2 normal=float2(0.0);
                if(band>0.0){
                    if(len>0.001)normal=o/len*sign(p);
                    else normal=q.x>q.y?float2(sign(p.x),0.0):float2(0.0,sign(p.y));
                }
                float2 uv=clamp(p/max(halfSize,float2(1.0)),float2(-1.0),float2(1.0));
                float2 body=uv*(0.78+0.22*dot(uv,uv));
                // One body sample, continuous from the center to the edges.
                float2 bodyLimit=max(halfSize*0.85,float2(1.0));
                float2 bodyOffset=clamp(body*bodyStrength,-bodyLimit,bodyLimit);
                float2 coord=pos-normal*bendStrength*bend-bodyOffset;
                half4 col=image.eval(coord);
                if(strength>0.5 && bend>0.12){
                    float2 split=normal*min(bendStrength*0.035,1.5)*bend;
                    col.r=mix(col.r,image.eval(coord-split).r,half(bend*0.48));
                    col.b=mix(col.b,image.eval(coord+split).b,half(bend*0.48));
                }
                half lum=dot(col.rgb,half3(0.2126,0.7152,0.0722));
                col.rgb=clamp(mix(half3(lum),col.rgb,half(mix(1.15,1.04,hud))),0.0,1.0);
                col.rgb=mix(col.rgb,half3(tint.rgb),half(tint.a));
                if(band>0.0){
                    float light=clamp(dot(normal,float2(-0.707,-0.707)),0.0,1.0);
                    float shade=clamp(dot(normal,float2(0.507,0.862)),0.0,1.0);
                    float rim=smoothstep(-rimWidth,0.0,distance);
                    float bevel=smoothstep(0.04,0.58,band)*(1.0-smoothstep(0.74,1.0,band));
                    float grazing=abs(dot(normal,float2(-0.707,-0.707)));
                    grazing=grazing*grazing*grazing;
                    float reflection=mix(0.72,1.04,strength)*reflectionGain;
                    float lit=mix(0.54,0.78,strength)*rimGain*rim*(0.20+0.58*light)
                        +reflection*(bend*0.12*light+bevel*(0.025+0.13*grazing));
                    float dark=mix(0.92,1.20,strength)*depthGain*(bend*0.06+bevel*0.10)*shade;
                    // Thin rails contain a much greater proportion of rim pixels.
                    // Balance the light instead of brightening the whole material.
                    float compactLight=mix(0.42,1.0,smoothstep(3.0*rimWidth,15.0*rimWidth,min(halfSize.x,halfSize.y)));
                    lit*=mix(1.0,compactLight,hud)*mix(1.0,0.26,darkRim);
                    col.rgb+=half3(lit-dark*col.a);
                    col.a=clamp(max(col.a,half(lit+dark)),0.0,1.0);
                }
                col.rgb=clamp(col.rgb,0.0,col.a);
                return col;
            }
        """
    }
}
