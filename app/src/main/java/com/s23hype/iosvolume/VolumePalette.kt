package com.s23hype.iosvolume

import android.graphics.Color

internal object VolumePalette{
    val defaultFill=0xfffafaf8.toInt()
    val cyan=0xff00b9d7.toInt()
    fun alpha(color:Int,a:Int)= (color and 0x00ffffff) or (a.coerceIn(0,255) shl 24)
    fun icon(settings:VolumeSettings, fallback:Int):Int{
        val chosen=if(settings.cyan)cyan else settings.iconColor
        return if(chosen==0)fallback else alpha(chosen,Color.alpha(fallback))
    }
    fun filledIcon(settings:VolumeSettings,a:Int):Int{
        val color=settings.fillColor
        val lum=.2126f*Color.red(color)+.7152f*Color.green(color)+.0722f*Color.blue(color)
        return icon(settings,alpha(if(lum>145f)0xff48484d.toInt()else Color.WHITE,a))
    }
    fun tint(settings:VolumeSettings, fallback:Int):Int=alpha(if(settings.glassTint==0)fallback else settings.glassTint,(Color.alpha(fallback)*settings.tintPercent.coerceIn(0,200)/100f).toInt())
}
