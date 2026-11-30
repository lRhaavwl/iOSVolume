package com.s23hype.iosvolume

import android.graphics.Bitmap
import kotlin.math.roundToInt

/** Three separable box convolutions approximate a continuous Gaussian.
 * Called only on the capture worker. Scratch arrays are reused; each published
 * bitmap is immutable to the worker after publication. No files are written. */
internal class MixerBackdropBlur {
    private var a=IntArray(0)
    private var b=IntArray(0)
    fun apply(source:Bitmap, radius:Float):Bitmap {
        val w=source.width;val h=source.height
        require(w>1 && h>1 && w.toLong()*h<=4_000_000L)
        val n=w*h
        if(a.size<n){a=IntArray(n);b=IntArray(n)}
        val copy=if(source.config==Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888,false)
            ?: error("Cannot read backdrop") else source
        try {copy.getPixels(a,0,w,0,0,w,h)}
        finally {if(copy!==source)copy.recycle()}
        val r=radius.roundToInt().coerceIn(1,48)
        repeat(3){pass(a,b,w,h,r,true);pass(b,a,w,h,r,false)}
        return Bitmap.createBitmap(a,0,w,w,h,Bitmap.Config.ARGB_8888)
    }
    private fun pass(src:IntArray,dst:IntArray,w:Int,h:Int,r:Int,horizontal:Boolean){
        val length=if(horizontal)w else h
        val lines=if(horizontal)h else w
        val stride=if(horizontal)1 else w
        val divisor=2*r+1
        for(line in 0 until lines){
            val start=if(horizontal)line*w else line
            var aa=0;var rr=0;var gg=0;var bb=0
            for(k in -r..r){
                val p=src[start+k.coerceIn(0,length-1)*stride]
                aa+=p ushr 24;rr+=(p ushr 16) and 255;gg+=(p ushr 8) and 255;bb+=p and 255
            }
            for(x in 0 until length){
                dst[start+x*stride]=((aa/divisor) shl 24) or ((rr/divisor) shl 16) or ((gg/divisor) shl 8) or (bb/divisor)
                val old=src[start+(x-r).coerceIn(0,length-1)*stride]
                val add=src[start+(x+r+1).coerceIn(0,length-1)*stride]
                aa+=(add ushr 24)-(old ushr 24)
                rr+=((add ushr 16) and 255)-((old ushr 16) and 255)
                gg+=((add ushr 8) and 255)-((old ushr 8) and 255)
                bb+=(add and 255)-(old and 255)
            }
        }
    }
}
