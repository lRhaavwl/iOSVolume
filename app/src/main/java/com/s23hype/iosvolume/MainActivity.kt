package com.s23hype.iosvolume
import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.widget.TextView
import android.view.Gravity
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = TextView(this).apply {
            setBackgroundColor(Color.BLACK); setTextColor(Color.WHITE); textSize = 17f; gravity = Gravity.CENTER
            text = "iOSVolume\n\nEnable in LSPosed (System UI only).\nRestart System UI once.\nPress a volume key to test.\n\nExperimental · media volume only\n\nMade by s23_hype\nGlass engine: GlassLayer / drdisagree"
        }
        setContentView(text)
    }
}