package com.s23hype.iosvolume

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager

internal enum class AudioGlyph { SPEAKER, HEADPHONES, PHONE, BLUETOOTH }

internal object VolumeRoute {
    // Bluetooth SCO is a legacy Samsung/Android stream identifier.
    const val SCO = 6
    fun supported(stream:Int)=stream==AudioManager.STREAM_MUSIC || isCall(stream)
    fun isCall(stream:Int)=stream==AudioManager.STREAM_VOICE_CALL || stream==SCO
    private val media=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    fun icon(audio:AudioManager,stream:Int):AudioGlyph {
        val call=isCall(stream)
        val fallback=if(call) AudioGlyph.PHONE else AudioGlyph.SPEAKER
        val devices=runCatching {
            if(call) listOfNotNull(audio.communicationDevice)
            else audio.getAudioDevicesForAttributes(media)
        }.getOrDefault(emptyList())
        for(device in devices) {
            when(device.type) {
                AudioDeviceInfo.TYPE_WIRED_HEADSET,AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_USB_HEADSET,AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> return AudioGlyph.HEADPHONES
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> {
                    // Android groups many classic Bluetooth sinks under A2DP.
                    val name=device.productName.toString().lowercase(java.util.Locale.ROOT)
                    return if(listOf("speaker","soundbar"," car","stereo").any{name.contains(it)}) AudioGlyph.BLUETOOTH else AudioGlyph.HEADPHONES
                }
                AudioDeviceInfo.TYPE_BLE_SPEAKER -> return AudioGlyph.BLUETOOTH
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> if(call)return AudioGlyph.SPEAKER
            }
        }
        return if(stream==SCO && devices.isEmpty())AudioGlyph.HEADPHONES else fallback
    }
}
