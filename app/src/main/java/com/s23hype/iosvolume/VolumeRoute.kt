package com.s23hype.iosvolume

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager

internal enum class AudioGlyph { SPEAKER, HEADPHONES, PHONE, BLUETOOTH, BELL, ALARM, NOTIFICATION, SYSTEM, REMOTE }

internal object VolumeRoute {
    const val SCO = 6
    fun isRemote(stream:Int)=stream>=100
    fun mixerPrimary(stream:Int)=stream==AudioManager.STREAM_MUSIC || isCall(stream)
    fun supported(stream:Int)=mixerPrimary(stream) || stream==AudioManager.STREAM_RING || stream==AudioManager.STREAM_ALARM || stream==AudioManager.STREAM_NOTIFICATION || stream==AudioManager.STREAM_SYSTEM
    fun defaultIcon(stream:Int)=when(stream){
        AudioManager.STREAM_RING->AudioGlyph.BELL
        AudioManager.STREAM_ALARM->AudioGlyph.ALARM
        AudioManager.STREAM_NOTIFICATION->AudioGlyph.NOTIFICATION
        AudioManager.STREAM_SYSTEM->AudioGlyph.SYSTEM
        SCO->AudioGlyph.BLUETOOTH
        else->if(isRemote(stream))AudioGlyph.REMOTE else if(isCall(stream))AudioGlyph.PHONE else AudioGlyph.SPEAKER
    }
    fun isCall(stream:Int)=stream==AudioManager.STREAM_VOICE_CALL || stream==SCO
    private val media=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val voice=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val streamDevices by lazy {
        runCatching { AudioManager::class.java.getMethod("getDevicesForStream",Int::class.javaPrimitiveType) }.getOrNull()
    }
    fun icon(audio:AudioManager,stream:Int):AudioGlyph {
        val call=isCall(stream)
        val fallback=defaultIcon(stream)
        if(!mixerPrimary(stream))return fallback
        val devices=runCatching {
            if(call) listOfNotNull(audio.communicationDevice).ifEmpty{audio.getAudioDevicesForAttributes(voice)}
            else audio.getAudioDevicesForAttributes(media)
        }.getOrDefault(emptyList())
        for(device in devices) {
            when(device.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLE_HEADSET,AudioDeviceInfo.TYPE_BLE_SPEAKER,
                AudioDeviceInfo.TYPE_BLE_BROADCAST,AudioDeviceInfo.TYPE_HEARING_AID -> return AudioGlyph.BLUETOOTH
                AudioDeviceInfo.TYPE_WIRED_HEADSET,AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_USB_HEADSET -> return AudioGlyph.HEADPHONES
            }
        }
        // Some vendor versions expose routed devices through the legacy stream mask.
        // Never use all connected devices, since connection does not imply routing.
        val mask=runCatching { streamDevices?.invoke(audio,stream) as? Int ?: 0 }.getOrDefault(0)
        if(stream==SCO || mask and 0x3f0 != 0)return AudioGlyph.BLUETOOTH
        if(mask and 0x0400000c != 0)return AudioGlyph.HEADPHONES
        // Speakerphone is still a call-volume control, so keep the handset symbol.
        return fallback
    }
}
