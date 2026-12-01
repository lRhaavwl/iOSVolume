package com.s23hype.iosvolume

import android.view.View
import android.view.Window

/** A refresh preference, never a global display override. The compositor
 * may select a lower mode because of power, thermal or other window policy. */
internal object RefreshTarget {
    private val setRate by lazy {
        runCatching{View::class.java.getMethod("setRequestedFrameRate",Float::class.javaPrimitiveType)}.getOrNull()
    }
    fun request(view:View,hz:Float){
        if(hz>0f)runCatching{setRate?.invoke(view,hz)}
    }
    fun apply(window:Window,view:View){
        val hz=runCatching{
            val display=view.display ?: window.decorView.display ?: return
            val mode=display.mode
            display.supportedModes.filter{it.physicalWidth==mode.physicalWidth && it.physicalHeight==mode.physicalHeight && it.refreshRate<=121f}
                .maxOfOrNull{it.refreshRate} ?: display.refreshRate
        }.getOrDefault(0f)
        if(hz>0f)runCatching{
            window.attributes=window.attributes.apply{preferredDisplayModeId=0;preferredRefreshRate=hz}
            request(view,hz)
        }
    }
}
