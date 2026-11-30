package com.s23hype.iosvolume

import android.app.Dialog
import android.app.KeyguardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.media.AudioManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.SurfaceControl
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import com.drdisagree.glasslayer.xposed.glass.ScreenCaptureBridge
import com.drdisagree.glasslayer.xposed.hook.call
import com.drdisagree.glasslayer.xposed.hook.field
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedInterface.ExceptionMode
import java.util.WeakHashMap

class ModuleMain : XposedModule() {
    private var process: String? = null
    private val sessions = WeakHashMap<Dialog, VolumeSession>()
    override fun onModuleLoaded(param: ModuleLoadedParam) { process = param.processName }
    override fun onPackageReady(param: PackageReadyParam) {
        if (!param.isFirstPackage || param.packageName != "com.android.systemui" || process != "com.android.systemui") return
        try {
            val window = Class.forName("com.android.systemui.volume.view.standard.VolumePanelWindow", false, param.classLoader)
            val panel = Class.forName("com.android.systemui.volume.view.standard.VolumePanelView", false, param.classLoader)
            require(Dialog::class.java.isAssignableFrom(window))
            window.getDeclaredField("panelView"); panel.getDeclaredField("activeStream")
            val start = window.getDeclaredMethod("onStart")
            val stop = window.getDeclaredMethod("onStop")
            val changed = window.getDeclaredMethod("onChanged", Any::class.java)
            val dismiss = panel.getDeclaredMethod("startDismissAnimation")
            val touch = window.getDeclaredMethod("dispatchTouchEvent", android.view.MotionEvent::class.java)
            hook(start).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                val result = chain.proceed()
                guarded { val dialog = chain.thisObject as Dialog; sessions.remove(dialog)?.close(); VolumeSession(dialog).also { sessions[dialog] = it; it.begin() } }
                result
            }
            hook(stop).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                guarded { sessions.remove(chain.thisObject as Dialog)?.close() }; chain.proceed()
            }
            hook(changed).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                val result = chain.proceed(); guarded { sessions[chain.thisObject as Dialog]?.sync() }; result
            }
            hook(dismiss).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                guarded { (chain.thisObject.field("dialog") as? Dialog)?.let { sessions[it]?.animateClose() } }; chain.proceed()
            }
            hook(touch).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                val event = chain.args.firstOrNull() as? android.view.MotionEvent
                val session = sessions[chain.thisObject as Dialog]
                if (event != null && session?.touch(event) == true) true else chain.proceed()
            }
            Log.i("iOSVolume", "Samsung volume hooks installed")
        } catch (e: Throwable) { Log.e("iOSVolume", "Unsupported SystemUI; retaining stock panel", e) }
    }
    private inline fun guarded(block: () -> Unit) { try { block() } catch (e: Throwable) { Log.e("iOSVolume", "Volume hook", e) } }
}

private class VolumeSession(private val dialog: Dialog) {
    companion object {
        private val worker by lazy { Handler(HandlerThread("iOSVolumeCapture").apply { start() }.looper) }
    }
    private val main = Handler(Looper.getMainLooper())
    private val window = dialog.window
    private val audio = dialog.context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val density = dialog.context.resources.displayMetrics.density
    private val keyguard = dialog.context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    private var oldAttrs: WindowManager.LayoutParams? = null
    private var oldBackground: android.graphics.drawable.Drawable? = null
    private val originals = mutableListOf<Pair<View, Float>>()
    private var decor: FrameLayout? = null
    private var capsule: CapsuleView? = null
    private var closed = false
    private var pending = false
    private var serial = 0
    private var misses = 0
    private var installed = false
    private var committed = false
    private val readinessTimeout = Runnable { if (!closed && !committed) { Log.w("iOSVolume", "No visible glass frame; restoring Samsung panel"); close() } }
    private val tick = Runnable { capture() }
    private fun px(v: Float) = (density * v + .5f).toInt()
    private fun mediaOnly(): Boolean {
        val panel = dialog.field("panelView") ?: return false
        val active = panel.field("activeStream") as? Int ?: return false
        val state = panel.field("panelState")
        if (state == null || active != AudioManager.STREAM_MUSIC || keyguard.isKeyguardLocked) return false
        if (state.call("isExpanded") == true || state.call("isDualAudio") == true || panel.field("isDualViewEnabled") == true || panel.field("isLockscreen") == true) return false
        return dialog.context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
    }
    fun begin() { main.post {
        if (closed) return@post
        if (mediaOnly()) {
            Log.d("iOSVolume", "Starting media panel capture")
            capture()
        } else Log.d("iOSVolume", "Stock panel: unsupported state")
    } }
    fun sync() {
        if (closed) return
        if (!mediaOnly()) { if (installed || pending) close(); return }
        capsule?.setVolume(volume())
        if (!installed && !pending && misses == 0) main.post(tick)
    }
    private fun volume() = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    private fun adjust(value: Float) {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val level = (value.coerceIn(0f, 1f) * max + .5f).toInt()
        if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) != level) audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0)
    }
    private fun planned(): Rect {
        val bounds = (dialog.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).currentWindowMetrics.bounds
        val top = bounds.top + (bounds.height() * .20f).toInt()
        return Rect(bounds.left, top, bounds.left + px(100f), top + px(230f))
    }
    private fun capture() {
        if (closed || pending) return
        try {
            if (!dialog.isShowing || !mediaOnly() || !ScreenCaptureBridge.isAvailable) { close(); return }
            val root = window?.decorView as? FrameLayout ?: run { close(); return }
            val surface = root.call("getViewRootImpl").call("getSurfaceControl") as? SurfaceControl
            if (surface == null || !surface.isValid) { retry(); return }
            val r = planned()
            val bounds = (dialog.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).currentWindowMetrics.bounds
            val loc = IntArray(2)
            if (installed) { root.getLocationOnScreen(loc); r.set(loc[0], loc[1], loc[0] + root.width, loc[1] + root.height) }
            r.inset(-px(22f), -px(22f)); if (!r.intersect(bounds)) { close(); return }
            val display = root.display?.displayId ?: 0
            pending = true; val id = ++serial; val scale = .75f
            main.postDelayed({ if (!closed && pending && id == serial) { pending = false; serial++; retry() } }, 350L)
            worker.post {
                val started = ScreenCaptureBridge.capture(display, r, scale, arrayOf(surface), true) { bitmap ->
                    main.post {
                        if (closed || id != serial || !pending) return@post
                        pending = false
                        if (bitmap == null || bitmap.width < 2 || bitmap.height < 2) { retry(); return@post }
                        try {
                            if (!mediaOnly() || !dialog.isShowing) { close(); return@post }
                            if (!installed) install(root)
                            capsule?.setBackdrop(bitmap, r, scale)
                            misses = 0
                            main.postDelayed(tick, 33L)
                        } catch (e: Throwable) { Log.e("iOSVolume", "Rendering setup failed", e); close() }
                    }
                }
                if (!started) main.post { if (!closed && pending && serial == id) { pending = false; retry() } }
            }
        } catch (e: Throwable) { Log.e("iOSVolume", "Capture failed", e); close() }
    }
    private fun retry() {
        if (++misses >= 3) { Log.w("iOSVolume", "Capture unavailable; keeping stock panel"); close() }
        else main.postDelayed(tick, 50L)
    }
    private fun install(root: FrameLayout) {
        val w = window ?: error("No volume window")
        val v = CapsuleView(dialog.context, volume(), ::adjust, ::close, ::confirmFrame)
        oldAttrs = WindowManager.LayoutParams().apply { copyFrom(w.attributes) }
        oldBackground = root.background
        decor = root
        installed = true
        root.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        capsule = v
        // Do not hide any native children until a visible glass frame is confirmed.
        w.attributes = WindowManager.LayoutParams().apply {
            copyFrom(w.attributes)
            gravity = Gravity.TOP or Gravity.LEFT
            x = 0; y = planned().top; width = px(100f); height = px(230f)
            dimAmount = 0f; flags = flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv()
        }
        main.postDelayed(readinessTimeout, 400L)
        v.open()
    }
    private fun confirmFrame() {
        if (closed || committed) return
        val root = decor ?: return
        val v = capsule ?: return
        val visible = Rect()
        if (!dialog.isShowing || !mediaOnly() || !v.isShown || !v.getGlobalVisibleRect(visible)
            || visible.width() < px(76f) || visible.height() < px(205f)
            || root.alpha < .95f || root.width < px(76f) || root.height < px(205f)) return
        // If Samsung moved or resized the dialog again, abort instead of hiding its UI.
        val screen = IntArray(2); root.getLocationOnScreen(screen)
        val target = planned()
        if (kotlin.math.abs(screen[0] - target.left) > px(24f) ||
            kotlin.math.abs(screen[1] - target.top) > px(48f)) return
        try {
            for (i in 0 until root.childCount) {
                val child = root.getChildAt(i)
                if (child === v) continue
                originals.add(child to child.alpha)
                child.alpha = 0f
            }
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            committed = true
            main.removeCallbacks(readinessTimeout)
            Log.i("iOSVolume", "Visible glass frame confirmed; native panel handed off")
        } catch (e: Throwable) { Log.e("iOSVolume", "Handoff failed", e); close() }
    }
    fun touch(event: android.view.MotionEvent): Boolean {
        val v = capsule ?: return false
        if (!committed || closed) return false
        return try { v.handle(event) } catch (e: Throwable) { close(); false }
    }
    fun animateClose() { if (committed) capsule?.collapse() else close() }
    fun close() {
        if (closed) return
        closed = true; pending = false; serial++; main.removeCallbacks(tick); main.removeCallbacks(readinessTimeout)
        capsule?.dispose(); capsule?.let { decor?.removeView(it) }; capsule = null
        originals.forEach { (v, alpha) -> v.alpha = alpha }; originals.clear()
        if (installed) {
            runCatching { if (committed) window?.setBackgroundDrawable(oldBackground) }
            runCatching { oldAttrs?.let { window?.attributes = it } }
            decor?.requestLayout(); decor?.invalidate()
        }
        installed = false; committed = false; decor = null
    }
}
