package com.s23hype.iosvolume

import com.drdisagree.glasslayer.xposed.hook.call
import com.drdisagree.glasslayer.xposed.hook.field
import java.lang.reflect.Method

/**
 * Samsung dynamic media streams belong to the OEM volume store, not
 * AudioManager's local stream numbers. Resolve the exact native action
 * and keep the stock UI on firmware without this contract.
 */
internal class RemoteVolume(private val panel:Any){
    data class Row(val min:Int,val max:Int,val level:Int)
    private data class Sender(val store:Any,val ctor:java.lang.reflect.Constructor<*>,val action:Any,
        val stream:Method,val progress:Method,val outside:Method,val build:Method,val send:Method)
    private var cachedSender:Sender?=null
    private var lastResolveAt=-1000L
    private fun sender():Sender? {
        val currentStore=panel.field("storeInteractor")
        cachedSender?.let{if(it.store===currentStore)return it else cachedSender=null}
        val now=android.os.SystemClock.uptimeMillis()
        if(now-lastResolveAt<100L)return null
        lastResolveAt=now
        // StoreInteractor may not be assigned during the first native callback.
        if(panel.field("storeInteractor")==null)return null
        val resolved=runCatching{
            val loader=panel.javaClass.classLoader
            val base="com.samsung.systemui.splugins.volume.VolumePanelAction"
            val action=Class.forName(base,false,loader)
            val actionType=Class.forName(base+"\$ActionType",false,loader)
            val builder=Class.forName(base+"\$Builder",false,loader)
            val type=actionType.enumConstants.first{(it as Enum<*>).name=="ACTION_UPDATE_PROGRESS_BAR"}
            val store=panel.field("storeInteractor") ?: error("No native store")
            val intType=Int::class.javaPrimitiveType!!
            val boolType=Boolean::class.javaPrimitiveType!!
            Sender(store,builder.getConstructor(actionType),type,builder.getMethod("stream",intType),
                builder.getMethod("progress",intType),builder.getMethod("isFromOutside",boolType),
                builder.getMethod("build"),store.javaClass.getMethod("sendAction",action,boolType))
        }.onFailure{android.util.Log.w("iOSVolume","Remote volume action unavailable",it)}.getOrNull()
        cachedSender=resolved
        return resolved
    }
    fun row(state:Any?,stream:Int):Row?{
        if(!VolumeRoute.isRemote(stream))return null
        val rows=state.call("getVolumeRowList") as? Iterable<*> ?: return null
        val row=rows.firstOrNull{(it.call("getStreamType") as? Int)==stream} ?: return null
        if(row.call("isDynamic")!=true || row.call("isSliderEnabled")!=true)return null
        val max=row.call("getLevelMax") as? Int ?: return null
        val min=row.call("getLevelMin") as? Int ?: return null
        val level=row.call("getRealLevel") as? Int ?: return null
        if(max !in 1..10000 || min !in 0..max || level !in min..max || min==max)return null
        return Row(min,max,level)
    }
    fun available()=sender()!=null
    fun set(stream:Int,row:Row,level:Int):Boolean{
        if(!VolumeRoute.isRemote(stream))return false
        val s=sender() ?: return false
        return runCatching{
            val builder=s.ctor.newInstance(s.action)
            s.stream.invoke(builder,stream)
            // Samsung ViewLevelConverter uses 100 progress units per dynamic volume step.
            s.progress.invoke(builder,level.coerceIn(row.min,row.max)*100)
            s.outside.invoke(builder,true)
            s.send.invoke(s.store,s.build.invoke(builder),false)
            true
        }.onFailure{android.util.Log.w("iOSVolume","Remote volume adjustment failed",it)}.getOrDefault(false)
    }
}
