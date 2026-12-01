package com.s23hype.iosvolume

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri

internal data class VolumeSettings(val right: Boolean = false, val height: Float = .24f, val cyan: Boolean = false, val motion: Int = 1, val thinFirst: Boolean = false, val appVolume:Boolean=false, val appPackages:Set<String> = emptySet(), val theme:Int=2, val volumeTheme:Int=-1, val mixerTheme:Int=1, val glassStrength:Int=0, val showMixerTabs:Boolean=true, val showSystemVolume:Boolean=true, val showSoundModes:Boolean=true, val mediaDuringCalls:Boolean=false, val horizontalBar:Boolean=false, val landscapeX:Float=-1f, val landscapeY:Float=0f, val matchMixer:Boolean=true, val refractionPercent:Int=100, val blurRadiusDp:Int=10, val liquidBlur:Boolean=false, val glowStyle:Int=0, val glowIntensity:Int=65, val fillColor:Int=0xfffafaf8.toInt(), val iconColor:Int=0, val glassTint:Int=0, val customGlow:Int=0, val safeGlass:Boolean=false, val reflectionPercent:Int=100, val rimPercent:Int=100, val depthPercent:Int=100, val tintPercent:Int=100, val lockscreenBar:Boolean=true) {
    val sliderTheme:Int get()=if(volumeTheme in 0..2)volumeTheme else theme
    val resolvedMixerTheme:Int get()=if(matchMixer)sliderTheme else mixerTheme
    val landscapePositionX:Float get()=if(landscapeX in 0f..1f)landscapeX else if(right)1f else 0f
    companion object {
        val URI: Uri = Uri.parse("content://com.s23hype.iosvolume.settings/position")
        fun local(c: Context): VolumeSettings {
            val p = c.getSharedPreferences("appearance", Context.MODE_PRIVATE)
            return VolumeSettings(p.getBoolean("right",false),p.getFloat("height",.24f).coerceIn(0f,1f),p.getBoolean("cyan",false),p.getInt("motion",1).coerceIn(0,2),p.getBoolean("thinFirst",false),p.getBoolean("appVolume",false),p.getStringSet("appPackages",emptySet())?.toSet() ?: emptySet(),p.getInt("theme",2).coerceIn(0,2),p.getInt("volumeTheme",-1).coerceIn(-1,2),p.getInt("mixerTheme",1).coerceIn(0,2),p.getInt("glassStrength",0).coerceIn(0,1),p.getBoolean("showMixerTabs",true),p.getBoolean("showSystemVolume",true),p.getBoolean("showSoundModes",true),p.getBoolean("mediaDuringCalls",false),p.getBoolean("horizontalBar",false),p.getFloat("landscapeX",-1f).coerceIn(-1f,1f),p.getFloat("landscapeY",0f).coerceIn(0f,1f),p.getBoolean("matchMixer",true),p.getInt("refractionPercent",100).coerceIn(0,200),p.getInt("blurRadiusDp",10).coerceIn(0,40),p.getBoolean("liquidBlur",false),p.getInt("glowStyle",0).coerceIn(0,2),p.getInt("glowIntensity",65).coerceIn(0,100),p.getInt("fillColor",0xfffafaf8.toInt()),p.getInt("iconColor",0),p.getInt("glassTint",0),p.getInt("customGlow",0),p.getBoolean("safeGlass",false),p.getInt("reflectionPercent",100).coerceIn(0,200),p.getInt("rimPercent",100).coerceIn(0,200),p.getInt("depthPercent",100).coerceIn(0,200),p.getInt("tintPercent",100).coerceIn(0,200),p.getBoolean("lockscreenBar",true))
        }
        fun read(c: Context, fallback:VolumeSettings=VolumeSettings()): VolumeSettings = try {
            c.contentResolver.query(URI,null,null,null,null)?.use {
                if (it.moveToFirst()) VolumeSettings(it.getInt(0)!=0,it.getFloat(1).coerceIn(0f,1f),it.getInt(2)!=0,if(it.columnCount>3)it.getInt(3).coerceIn(0,2) else 1,if(it.columnCount>4)it.getInt(4)!=0 else false,if(it.columnCount>5)it.getInt(5)!=0 else false,if(it.columnCount>6)it.getString(6).orEmpty().split(",").filter{p->p.isNotBlank()}.toSet() else emptySet(),if(it.columnCount>7)it.getInt(7).coerceIn(0,2) else 2,if(it.columnCount>8)it.getInt(8).coerceIn(-1,2) else -1,if(it.columnCount>9)it.getInt(9).coerceIn(0,2) else 1,if(it.columnCount>10)it.getInt(10).coerceIn(0,1) else 0,if(it.columnCount>11)it.getInt(11)!=0 else true,if(it.columnCount>12)it.getInt(12)!=0 else true,if(it.columnCount>13)it.getInt(13)!=0 else true,if(it.columnCount>14)it.getInt(14)!=0 else false,if(it.columnCount>15)it.getInt(15)!=0 else false,if(it.columnCount>16)it.getFloat(16).coerceIn(-1f,1f) else -1f,if(it.columnCount>17)it.getFloat(17).coerceIn(0f,1f) else 0f,if(it.columnCount>18)it.getInt(18)!=0 else true,if(it.columnCount>19)it.getInt(19).coerceIn(0,200) else 100,if(it.columnCount>20)it.getInt(20).coerceIn(0,40) else 10,if(it.columnCount>21)it.getInt(21)!=0 else false,if(it.columnCount>22)it.getInt(22).coerceIn(0,2) else 0,if(it.columnCount>23)it.getInt(23).coerceIn(0,100) else 65,if(it.columnCount>24)it.getInt(24) else 0xfffafaf8.toInt(),if(it.columnCount>25)it.getInt(25) else 0,if(it.columnCount>26)it.getInt(26) else 0,if(it.columnCount>27)it.getInt(27) else 0,if(it.columnCount>28)it.getInt(28)!=0 else false,if(it.columnCount>29)it.getInt(29).coerceIn(0,200) else 100,if(it.columnCount>30)it.getInt(30).coerceIn(0,200) else 100,if(it.columnCount>31)it.getInt(31).coerceIn(0,200) else 100,if(it.columnCount>32)it.getInt(32).coerceIn(0,200) else 100,if(it.columnCount>33)it.getInt(33)!=0 else true) else fallback
            } ?: fallback
        } catch (e: Exception) { android.util.Log.w("iOSVolume","Settings unavailable",e); fallback }
        fun save(c: Context, s: VolumeSettings) {
            c.getSharedPreferences("appearance",Context.MODE_PRIVATE).edit().putBoolean("right",s.right).putFloat("height",s.height).putBoolean("cyan",s.cyan).putInt("motion",s.motion).putBoolean("thinFirst",s.thinFirst).putBoolean("appVolume",s.appVolume).putStringSet("appPackages",s.appPackages).putInt("theme",s.theme).putInt("volumeTheme",s.volumeTheme).putInt("mixerTheme",s.mixerTheme).putInt("glassStrength",s.glassStrength).putBoolean("showMixerTabs",s.showMixerTabs).putBoolean("showSystemVolume",s.showSystemVolume).putBoolean("showSoundModes",s.showSoundModes).putBoolean("mediaDuringCalls",s.mediaDuringCalls).putBoolean("horizontalBar",s.horizontalBar).putFloat("landscapeX",s.landscapeX).putFloat("landscapeY",s.landscapeY).putBoolean("matchMixer",s.matchMixer).putInt("refractionPercent",s.refractionPercent).putInt("blurRadiusDp",s.blurRadiusDp).putBoolean("liquidBlur",s.liquidBlur).putInt("glowStyle",s.glowStyle).putInt("glowIntensity",s.glowIntensity).putInt("fillColor",s.fillColor).putInt("iconColor",s.iconColor).putInt("glassTint",s.glassTint).putInt("customGlow",s.customGlow).putBoolean("safeGlass",s.safeGlass).putInt("reflectionPercent",s.reflectionPercent).putInt("rimPercent",s.rimPercent).putInt("depthPercent",s.depthPercent).putInt("tintPercent",s.tintPercent).putBoolean("lockscreenBar",s.lockscreenBar).apply()
            c.contentResolver.notifyChange(URI,null)
        }
    }
}
// Only non-sensitive appearance values are readable. External writes are never accepted.
class SettingsProvider : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        require(uri == VolumeSettings.URI)
        val s = VolumeSettings.local(requireNotNull(context))
        val uid=android.os.Binder.getCallingUid()
        val trusted=uid==android.os.Process.myUid() || requireNotNull(context).packageManager.getPackagesForUid(uid)?.contains("com.android.systemui")==true
        return MatrixCursor(arrayOf("right","height","cyan","motion","thinFirst","appVolume","appPackages","theme","volumeTheme","mixerTheme","glassStrength","showMixerTabs","showSystemVolume","showSoundModes","mediaDuringCalls","horizontalBar","landscapeX","landscapeY","matchMixer","refractionPercent","blurRadiusDp","liquidBlur","glowStyle","glowIntensity","fillColor","iconColor","glassTint","customGlow","safeGlass","reflectionPercent","rimPercent","depthPercent","tintPercent","lockscreenBar")).apply {
            addRow(arrayOf(if(s.right) 1 else 0,s.height,if(s.cyan) 1 else 0,s.motion,if(s.thinFirst)1 else 0,if(s.appVolume && trusted)1 else 0,if(trusted)s.appPackages.joinToString(",") else "",s.theme,s.volumeTheme,s.mixerTheme,s.glassStrength,if(s.showMixerTabs)1 else 0,if(s.showSystemVolume)1 else 0,if(s.showSoundModes)1 else 0,if(s.mediaDuringCalls)1 else 0,if(s.horizontalBar)1 else 0,s.landscapeX,s.landscapeY,if(s.matchMixer)1 else 0,s.refractionPercent,s.blurRadiusDp,if(s.liquidBlur)1 else 0,s.glowStyle,s.glowIntensity,s.fillColor,s.iconColor,s.glassTint,s.customGlow,if(s.safeGlass)1 else 0,s.reflectionPercent,s.rimPercent,s.depthPercent,s.tintPercent,if(s.lockscreenBar)1 else 0))
        }
    }
    override fun getType(uri: Uri): String? = if(uri==VolumeSettings.URI) "vnd.android.cursor.item/vnd.s23hype.iosvolume.position" else null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw SecurityException("Read only")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw SecurityException("Read only")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw SecurityException("Read only")
}
