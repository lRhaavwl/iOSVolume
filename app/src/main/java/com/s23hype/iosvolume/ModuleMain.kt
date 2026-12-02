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
import android.os.SystemClock
import android.database.ContentObserver
import android.view.ViewTreeObserver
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
    private val burst = VolumeBurst()
    private val main = Handler(Looper.getMainLooper())
    private fun ensureSession(dialog: Dialog, expanded:Boolean=false): VolumeSession? {
        val existing = sessions[dialog]
        if (existing != null) return existing
        // The native dialog owns its entire show cycle, including fallback.
        return VolumeSession(dialog, if(expanded)VolumeBurst() else burst, expanded).also { sessions[dialog] = it; it.begin() }
    }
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
                guarded {
                    val dialog = chain.thisObject as Dialog
                    // A reused Samsung dialog may have been closed during the previous handoff.
                    if(sessions[dialog]?.isActive()==false)sessions.remove(dialog)
                    ensureSession(dialog)
                }
                result
            }
            hook(stop).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                val result = chain.proceed()
                guarded { sessions.remove(chain.thisObject as Dialog)?.close(fromStop=true) }
                result
            }
            hook(changed).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                val result = chain.proceed()
                guarded {
                    val dialog = chain.thisObject as Dialog
                    val state = chain.args.firstOrNull()
                    if (dialog.isShowing) (sessions[dialog] ?: ensureSession(dialog))?.sync(state)
                }
                result
            }
            hook(dismiss).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                val session = runCatching {
                    val panelView = chain.thisObject
                    sessions.entries.firstOrNull { it.key.field("panelView") === panelView }?.value
                }.getOrNull()
                if (dismiss.returnType == Void.TYPE && session?.ownsDismissAnimation() == true) {
                    guarded { if(!session.keepMixerOpen())session.animateClose() }
                    null
                } else {
                    guarded{session?.allowNativeExpansionExit()}
                    chain.proceed()
                }
            }
            hook(touch).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                val event = chain.args.firstOrNull() as? android.view.MotionEvent
                val session = sessions[chain.thisObject as Dialog]
                if (event != null && session?.touch(event) == true) true else chain.proceed()
            }
            // The panel observer is distinct from the window observer. On the first
            // tap its active stream can become valid only after the window callback.
            runCatching {
                val panelChanged = panel.getDeclaredMethod("onChanged", Any::class.java)
                hook(panelChanged).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                    val result = chain.proceed()
                    guarded {
                        val dialog = chain.thisObject.field("dialog") as? Dialog
                        val state = chain.args.firstOrNull()
                        if (dialog != null && dialog.isShowing) {
                            (sessions[dialog] ?: ensureSession(dialog))?.panelUpdated(state)
                        }
                    }
                    result
                }
            }.onFailure { Log.w("iOSVolume", "Panel state hook unavailable", it) }
            // This optional hook observes AudioManager's FROM_KEY flag, including
            // repeat callbacks at the volume limits, without intercepting the keys.
            runCatching {
                val controller = Class.forName("com.android.systemui.volume.VolumeDialogControllerImpl", false, param.classLoader)
                val volumeChanged = controller.getDeclaredMethod("onVolumeChangedW", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                hook(volumeChanged).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                    val result = chain.proceed()
                    guarded {
                        val stream = chain.args.getOrNull(0) as? Int
                        val flags = chain.args.getOrNull(1) as? Int ?: 0
                        if (stream != null && (VolumeRoute.supported(stream) || VolumeRoute.isRemote(stream)) && flags and 4096 != 0) {
                            val main = Handler(Looper.getMainLooper())
                            main.post { guarded { sessions.values.toList().forEach { it.keyPulse(stream) } } }
                        }
                    }
                    result
                }
            }.onFailure { Log.w("iOSVolume", "Optional controller key hook unavailable", it) }
            runCatching {
                val setter=android.view.Window::class.java.getDeclaredMethod("setAttributes",WindowManager.LayoutParams::class.java)
                hook(setter).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                    guarded {
                        val attrs=chain.args.firstOrNull() as? WindowManager.LayoutParams
                        if(attrs!=null && Looper.myLooper()==Looper.getMainLooper()) {
                            sessions.values.firstOrNull { it.ownsWindow(chain.thisObject) }?.constrainAttributes(attrs)
                        }
                    }
                    chain.proceed()
                }
            }.onFailure { Log.w("iOSVolume","Window attribute hook unavailable",it) }
            // Samsung opens its full mixer in a different Dialog class. Keep
            // this optional so firmware with a different expanded implementation
            // continues to use the verified standard hooks.
            runCatching {
                val expanded=Class.forName("com.android.systemui.volume.view.expand.VolumePanelExpandWindow",false,param.classLoader)
                val expandedView=Class.forName("com.android.systemui.volume.view.expand.VolumePanelExpandView",false,param.classLoader)
                require(Dialog::class.java.isAssignableFrom(expanded))
                expanded.getDeclaredField("panelView");expandedView.getDeclaredField("activeStream")
                val expandStart=expanded.getDeclaredMethod("onStart")
                val expandStop=expanded.getDeclaredMethod("onStop")
                val expandChange=expanded.getDeclaredMethod("onChanged",Any::class.java)
                val expandTouch=expanded.getDeclaredMethod("dispatchTouchEvent",android.view.MotionEvent::class.java)
                hook(expandStart).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                    val result=chain.proceed()
                    guarded{ensureSession(chain.thisObject as Dialog,true)}
                    result
                }
                hook(expandStop).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                    val result=chain.proceed()
                    guarded{sessions.remove(chain.thisObject as Dialog)?.close(fromStop=true)}
                    result
                }
                hook(expandChange).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                    guarded{sessions[chain.thisObject as Dialog]?.observeExpandedExit(chain.args.firstOrNull())}
                    val result=chain.proceed()
                    guarded{
                        val dialog=chain.thisObject as Dialog
                        if(dialog.isShowing)(sessions[dialog] ?: ensureSession(dialog,true))?.sync(chain.args.firstOrNull())
                    }
                    result
                }
                hook(expandTouch).setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                    val event=chain.args.firstOrNull() as? android.view.MotionEvent
                    val session=sessions[chain.thisObject as Dialog]
                    if(event!=null && session?.touch(event)==true)true else chain.proceed()
                }
                Log.i("iOSVolume","Samsung expanded volume hooks installed")
            }.onFailure{Log.w("iOSVolume","Expanded volume dialog unavailable on this firmware",it)}
            Log.i("iOSVolume", "Samsung volume hooks installed")
        } catch (e: Throwable) { Log.e("iOSVolume", "Unsupported SystemUI; retaining stock panel", e) }
    }
    private inline fun guarded(block: () -> Unit) { try { block() } catch (e: Throwable) { Log.e("iOSVolume", "Volume hook", e) } }
}

private class VolumeBurst {
    private var held = false
    private var downAt = 0L
    private var releasedAt = 0L
    private var last = 0L
    private var compact = false
    private var lastState: Any? = null
    private var repeatStarted=0L
    private var repeatLast=0L
    private var repeatCount=0
    fun begin(now: Long): Int {
        if (now-last > 1500L) reset()
        last = now
        return if (compact) 2 else 1
    }
    fun observe(state: Any?, now: Long): Boolean {
        if (state == null || state === lastState) return false
        val type = state.call("getStateType")?.toString() ?: return false
        val isDown = when(type) {
            "STATE_KEY_DOWN" -> true
            "STATE_KEY_UP" -> false
            "STATE_KEY_EVENT" -> state.call("isKeyDown") as? Boolean ?: return false
            else -> return false
        }
        lastState=state
        last=now
        if (!isDown) {
            if (held) {
                if (now-downAt <= 240L) releasedAt=now else releasedAt=0L
                held=false
            }
            return false
        }
        if (held) {
            if(!compact && now-downAt>=650L) { compact=true; return true }
            return false
        }
        held=true; downAt=now
        if (releasedAt != 0L && now-releasedAt in 1L..350L) compact=true
        releasedAt=0L
        return true
    }
    // Hardware callbacks may arrive without Samsung's KEY_UP/KEY_DOWN state.
    // A sustained burst, not a single callback, can enter compact mode.
    fun repeat(now:Long):Boolean {
        if(now-repeatLast>420L || repeatCount==0) { repeatStarted=now;repeatCount=0 }
        repeatLast=now;last=now;repeatCount++
        if(!compact && (held && now-downAt>=650L || repeatCount>=3 && now-repeatStarted>=550L)) {
            compact=true;return true
        }
        return false
    }
    fun count() = if (compact) 2 else 1
    fun reset() { held=false; downAt=0L; releasedAt=0L; last=0L; compact=false; lastState=null;repeatStarted=0L;repeatLast=0L;repeatCount=0 }
}
private class VolumeSession(private val dialog: Dialog, private val burst: VolumeBurst, private val nativeExpanded:Boolean=false) {
    companion object {
        private val worker by lazy { Handler(HandlerThread("iOSVolumeCapture").apply { start() }.looper) }
        private val mixerBlur by lazy { MixerBackdropBlur() }
        private val settingsWorker by lazy { Handler(HandlerThread("iOSVolumeSettings").apply { start() }.looper) }
        @Volatile private var cachedSettings = VolumeSettings()
        @Volatile private var haveCachedSettings=false
    }
    private val main = Handler(Looper.getMainLooper())
    private val window = dialog.window
    private val audio = dialog.context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var activeAudioStream=AudioManager.STREAM_MUSIC
    private var maxVolume=audio.getStreamMaxVolume(activeAudioStream).coerceAtLeast(1)
    private var minVolume=0
    private var routeIcon=AudioGlyph.SPEAKER
    private var remotePanel:Any?=null
    private var remoteBridge:RemoteVolume?=null
    private var remoteRequested=-1
    private var remoteRequestedAt=0L
    private fun remote():RemoteVolume?{
        val panel=dialog.field("panelView") ?: return null
        if(remotePanel!==panel){remotePanel=panel;remoteBridge=RemoteVolume(panel)}
        return remoteBridge
    }
    private fun remoteRow(stream:Int):RemoteVolume.Row?{
        val bridge=remote() ?: return null
        val panel=dialog.field("panelView")
        // The OEM window and panel observers can publish the dynamic row on different frames.
        return sequenceOf(panel.call("getPanelState"),panel.field("panelState"),dialog.call("getPanelState"),latestState)
            .mapNotNull{bridge.row(it,stream)}.firstOrNull()
    }
    private fun routeSupported(stream:Int):Boolean=VolumeRoute.supported(stream) || (!nativeExpanded && VolumeRoute.isRemote(stream) && remoteRow(stream)!=null && remote()?.available()==true)
    private fun readLevel():Int?=if(VolumeRoute.isRemote(activeAudioStream))remoteRow(activeAudioStream)?.level else runCatching{audio.getStreamVolume(activeAudioStream)}.getOrNull()
    private var routePending=false
    private var routeAt=0L
    private fun refreshRoute(force:Boolean=false) {
        val now=SystemClock.uptimeMillis()
        if(routePending || (!force && now-routeAt<350L))return
        routeAt=now;routePending=true
        val stream=activeAudioStream
        settingsWorker.post {
            val icon=VolumeRoute.icon(audio,stream)
            main.post {
                routePending=false
                if(!closed && stream==activeAudioStream) {
                    routeIcon=icon
                    capsule?.setAudioGlyph(icon,VolumeRoute.isCall(stream))
                    if(VolumeRoute.mixerPrimary(stream))mixer?.setAudioGlyph(icon)
                }
            }
        }
    }
    private fun selectStream(stream:Int):Boolean {
        if(!routeSupported(stream))return false
        val row=if(VolumeRoute.isRemote(stream))remoteRow(stream) ?: return false else null
        if(stream==activeAudioStream){
            if(row!=null){
                if(maxVolume!=row.max || minVolume!=row.min){lastObserved=-1;remoteRequested=-1}
                maxVolume=row.max;minVolume=row.min
            }
            return true
        }
        val max=row?.max ?: runCatching { audio.getStreamMaxVolume(stream) }.getOrDefault(0)
        if(max<=0)return false
        val minimum=row?.min ?: runCatching {audio.getStreamMinVolume(stream)}.getOrDefault(if(VolumeRoute.isCall(stream))1 else 0)
        activeAudioStream=stream;maxVolume=max;minVolume=minimum.coerceIn(0,max)
        lastObserved=-1;routeAt=0L;remoteRequested=-1;remoteRequestedAt=0L
        routeIcon=VolumeRoute.defaultIcon(stream)
        capsule?.cancelGesture()
        if(committed && mixer==null){ownDismissAfterMixer=true;refreshPostMixerDismiss()}
        capsule?.setAudioGlyph(routeIcon,VolumeRoute.isCall(stream))
        if(VolumeRoute.mixerPrimary(stream)){
            mixer?.setPrimaryStream(stream);mixer?.setAudioGlyph(routeIcon)
        }
        refreshRoute(true)
        return true
    }
    private val density = dialog.context.resources.displayMetrics.density
    private val requestedRefresh by lazy {
        runCatching {
            val display=window?.decorView?.display ?: return@runCatching 0f
            val mode=display.mode
            display.supportedModes.filter { it.physicalWidth==mode.physicalWidth && it.physicalHeight==mode.physicalHeight && it.refreshRate in 110f..121f }
                .maxOfOrNull { it.refreshRate } ?: 0f
        }.getOrDefault(0f)
    }
    private val keyguard = dialog.context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    // Only decorate the existing Samsung volume window. Never request dismissal of
    // keyguard, change secure flags or capture lock-screen pixels.
    private fun keyguardShowing():Boolean=runCatching{keyguard.isKeyguardLocked}.getOrDefault(true)
    // Keyguard is authoritative. The Samsung panel field can remain true after unlock.
    private fun locked():Boolean=keyguardShowing()
    private fun captureBlocked():Boolean=locked() || dialog.field("panelView")?.field("isLockscreen")==true
    @Volatile private var installedLocked=false
    // Samsung may publish isLockscreen a frame later than keyguard.
    private fun lockTransition():Boolean=installed && !installedLocked && locked()
    private fun prepareBudget():Long=if(nativeExpanded || (locked() && settings.lockscreenBar) || VolumeRoute.isRemote(panelStream()))700L else 320L
    private var oldAttrs: WindowManager.LayoutParams? = null
    private var oldBackground: android.graphics.drawable.Drawable? = null
    private data class NativeState(val alpha: Float, val visibility: Int)
    private val originals = java.util.IdentityHashMap<View, NativeState>()
    private var oldElevation = 0f
    private var oldTranslationZ = 0f
    private var oldOutline: android.view.ViewOutlineProvider? = null
    private var oldClipToOutline = false
    private var lastCaptureStart = 0L
    private var captureScale=.65f
    private var capturePixels=0L
    private var actualCaptureScale=0f
    private val frameTiming=WindowTiming("Volume HUD")
    private var captureCost=8f
    private var statSince=0L
    private var statFrames=0
    private fun captureInterval():Long = if(settings.batteryGlass) 33L else if(requestedRefresh>=110f) 8L else 16L
    private fun recordBackdrop() {
        val now=SystemClock.uptimeMillis()
        val cost=(now-lastCaptureStart).coerceAtLeast(1L).toFloat()
        captureCost=captureCost*.85f+cost*.15f
        // Budget against the display period, not a 40 FPS target.
        val budget=if(settings.batteryGlass)33f else if(requestedRefresh>=110f)9f else 16f
        if(captureCost>budget*1.5f)captureScale=(captureScale-.045f).coerceAtLeast(.35f)
        else if(captureCost<budget*.85f)captureScale=(captureScale+.012f).coerceAtMost(.90f)
        if(statSince==0L)statSince=now
        statFrames++
        if(now-statSince>=1500L) {
            Log.i("iOSVolume", "Backdrop FPS=${statFrames*1000f/(now-statSince)}; capture ms=$captureCost; scale=$actualCaptureScale; pixels=$capturePixels; display Hz=${decor?.display?.refreshRate}")
            statFrames=0;statSince=now
        }
    }
    private var lastPinnedAt = 0L
    private var lastKeyActivity=0L
    private var lastCaptureX=Int.MIN_VALUE
    private var lastCaptureY=Int.MIN_VALUE
    private var savedNativeTransform: FloatArray? = null
    private var hasBackdrop = false
    private var closing = false
    private var nativeExit=false
    private val nativeExitTimeout=Runnable{if(nativeExit && !closed && dialog.isShowing)runCatching{dialog.dismiss()}}
    private fun beginNativeExit(){
        if(closed || !installed || !committed || nativeExit)return
        nativeExit=true;closing=true;ownDismissAfterMixer=false
        // The OEM owns this transition: do not pin alpha, scale or geometry.
        serial++;pending=false
        main.removeCallbacks(tick);main.removeCallbacks(captureTimeout);main.removeCallbacks(sampleVolume)
        main.removeCallbacks(postMixerDismiss);main.removeCallbacks(mixerTimeout);main.removeCallbacks(finishDismiss)
        capsule?.cancelGesture()
        main.postDelayed(nativeExitTimeout,900L)
    }
    fun allowNativeExpansionExit(){if(nativeExpansionRequested())beginNativeExit()}
    fun observeExpandedExit(state:Any?){
        if(!nativeExpanded || state.call("isAnimating")==true)return
        when(state.call("getStateType")?.toString()){
            "STATE_DISMISS_VOLUME_PANEL","STATE_DISMISS","STATE_DISMISS_VOLUME_PANEL_COMPLETED",
            "STATE_SETTINGS_BUTTON_CLICKED","STATE_OPEN_THEME_CHANGED","STATE_DUAL_PLAY_MODE_CHANGED",
            "STATE_STATUS_MESSAGE_CLICKED","STATE_STATUS_LE_BROADCASTING_MESSAGE_CLICKED",
            "STATE_FOLDER_STATE_CHANGED","STATE_ORIENTATION_CHANGED","STATE_COVER_STATE_CHANGED"->beginNativeExit()
        }
    }
    private var oldForeground: android.graphics.drawable.Drawable? = null
    private var oldBlurRadius: Int? = null
    private var startedAt = 0L
    private var oldPadding: IntArray? = null
    private var lastObserved = -1
    private var pressCount = 1
    private var lastDirection = 0
    private var firstNativeDown=0L
    private var nativeDown=false
    private var nativeRelease=false
    private var lastNativeEvent=0L
    private var lastNativeState:Any?=null
    private var firstControllerAt=0L
    private var controllerAt=0L
    private var subsequentKey=false
    private fun markSubsequentKey() {
        subsequentKey=true
        pressCount=2
        if(mixer==null && capsule?.touchInProgress()!=true){
            capsule?.shrinkToEdge()
            capsule?.pulseAtLimit()
        }
    }
    private fun keepHudForKey() {
        lastKeyActivity=SystemClock.uptimeMillis()
        if(mixer==null)capsule?.hardwarePress()
        if(mixer==null && committed) { ownDismissAfterMixer=true;refreshPostMixerDismiss() }
        else if(mixer!=null && !mixerClosing)touchMixerTimeout()
    }
    private fun observeKey(state:Any?) {
        if(state==null || state===lastNativeState)return
        val type=state.call("getStateType")?.toString() ?: return
        val down=when(type) {
            "STATE_KEY_DOWN" -> true
            "STATE_KEY_UP" -> false
            "STATE_KEY_EVENT" -> state.call("isKeyDown") as? Boolean ?: return
            else -> return
        }
        lastNativeState=state
        if(down && closing)reviveForKey()
        val now=SystemClock.uptimeMillis()
        val previousEvent=lastNativeEvent
        lastNativeEvent=now
        if(!down) {
            nativeDown=false
            nativeRelease=true
            return
        }
        if(nativeDown) {
            // Held key repeats count as continued adjustment, not a new initial press.
            if(now-firstNativeDown>=350L && now-previousEvent>=45L)markSubsequentKey()
            keepHudForKey();return
        }
        nativeDown=true
        // Some Samsung builds deliver the first DOWN before onStart. The first
        // visible HUD already represents that press; a later DOWN after its UP
        // is the second press even if the opening DOWN was not delivered.
        if(firstNativeDown!=0L || nativeRelease || (committed && now-startedAt>=180L))markSubsequentKey()
        if(firstNativeDown==0L)firstNativeDown=now
        nativeRelease=false
        keepHudForKey()
    }
    fun keyPulse(stream:Int) {
        if(closed || stockOnly || nativeExit || stream!=panelStream() || !dialog.isShowing)return
        if(lockTransition()){dialog.dismiss();return}
        if(closing)reviveForKey()
        val now=SystemClock.uptimeMillis()
        // FROM_KEY is a fallback for firmware missing Samsung DOWN/UP.
        // Never count the same native key plus controller callback twice.
        if(now-controllerAt>=55L) {
            controllerAt=now
            if(firstControllerAt==0L) {
                firstControllerAt=now
                if(firstNativeDown==0L && lastNativeEvent==0L && committed && now-startedAt>=180L)markSubsequentKey()
            } else if(now-firstControllerAt>=100L && (lastNativeEvent==0L || now-lastNativeEvent>150L)) {
                markSubsequentKey()
            }
        }
        keepHudForKey()
        if(installed)updateVolume()
    }
    // Resolve the preference once per HUD from physical display geometry, not app orientation.
    private fun landscapeSettings(source:VolumeSettings):VolumeSettings {
        val bounds=screenBounds()
        val landscape=bounds.width()>bounds.height()
        return source.copy(horizontalBar=source.horizontalBar && landscape)
    }
    private var sessionPreferences=cachedSettings
    private var settings = landscapeSettings(sessionPreferences)
    private var settingsLoaded=haveCachedSettings
    private var stockOnly=false
    private var unsupportedSince=0L
    private var misplacedSince=0L
    private var lastPlacementRepair=0L
    private var lockSide:Boolean?=null
    private var lockRepairAt=0L
    private var lockOffsetX:Int?=null
    private var lockOffsetY:Int?=null
    private fun settleStock(){
        if(!stockOnly)Log.i("iOSVolume","Keeping stock panel: locked=${locked()}, stream=${panelStream()}, enabled=${settings.lockscreenBar}, elapsed=${SystemClock.uptimeMillis()-startedAt}ms")
        stockOnly=true;main.removeCallbacks(prepare);stopWatchingFirstDraw()
    }
    private var latestState: Any? = null
    private var firstDrawRoot: View? = null
    private val firstDraw = ViewTreeObserver.OnPreDrawListener {
        if(closed || installed || stockOnly) true else {
            // Gate the native frame while the stream and custom window are being prepared.
            // Unsupported panels immediately keep their normal Samsung rendering.
            val supported=mediaOnly()
            val stream=panelStream()
            val waiting=SystemClock.uptimeMillis()-startedAt<prepareBudget()
            val waitingForLockState=((locked() && settings.lockscreenBar) || (nativeExpanded && !locked())) && !hasUnsupportedPanelState()
            if(waiting && (supported || stream<0 || waitingForLockState || (!hasUnsupportedPanelState() && !locked()))) {
                main.removeCallbacks(prepare);main.post(prepare)
                firstDrawRoot?.postInvalidateOnAnimation()
                // A locked OEM window may need a real traversal before publishing
                // its final position. Do not indefinitely block its native draw.
                locked()
            } else {settleStock();true}
        }
    }
    private var observerRegistered = false
    private var settingsSerial = 0
    private val settingsObserver = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) { loadSettings() }
    }
    private fun loadSettings() {
        if (closed) return
        val id = ++settingsSerial
        settingsWorker.post {
            val next = VolumeSettings.read(dialog.context,cachedSettings)
            cachedSettings = next
            haveCachedSettings=true
            main.post {
                if (closed || nativeExit || id != settingsSerial) return@post
                // Retain the raw selection independently of resolved portrait geometry.
                sessionPreferences=next
                // Geometry style is fixed for one transient HUD; the next key uses the new style.
                val sessionStyle=if(installed)next.copy(horizontalBar=settings.horizontalBar,portraitLandscape=settings.portraitLandscape)else landscapeSettings(sessionPreferences)
                val applied=if(mixer!=null) sessionStyle.copy(right=settings.right,height=settings.height,landscapeX=settings.landscapeX,landscapeY=settings.landscapeY) else sessionStyle
                val moved = applied.right != settings.right || applied.height != settings.height || applied.landscapePositionX!=settings.landscapePositionX || applied.landscapeY!=settings.landscapeY
                val materialChanged=applied.sliderTheme!=settings.sliderTheme || applied.resolvedMixerTheme!=settings.resolvedMixerTheme || applied.liquidBlur!=settings.liquidBlur || applied.blurRadiusDp!=settings.blurRadiusDp || applied.refractionPercent!=settings.refractionPercent || applied.safeGlass!=settings.safeGlass || applied.bodyRefraction!=settings.bodyRefraction
                settings = applied;settingsLoaded=true
                if (installed && installedLocked && !settings.lockscreenBar){dialog.dismiss();return@post}
                if (installed) {
                    capsule?.setStyle(settings)
                    if(mixer!=null && !mixerClosing)touchMixerTimeout() else if(ownDismissAfterMixer)refreshPostMixerDismiss()
                    if(installedLocked){lockSide=null;decor?.let{syncLockSide(it)}}
                    if(stableSurface && moved)layoutCapsule()
                    mixer?.setMotion(settings.motion)
                    mixer?.setAppSettings(settings)
                    if (moved && mixer==null && !installedLocked) reposition() else if(materialChanged)resetCapture()
                } else if(!stockOnly) { main.removeCallbacks(prepare); main.post(prepare) }
            }
        }
    }
    private fun reposition() {
        val w = window ?: return
        serial++; pending = false; hasBackdrop = false; misses = 0
        main.removeCallbacks(tick);main.removeCallbacks(captureTimeout)
        // An old crop must never be reused after a position change.
        lastGlassFrame=null;lastBlurFrame=null;lastGlassCrop.setEmpty()
        capsule?.clearBackdrop()
        try {
            w.attributes = WindowManager.LayoutParams().apply {
                copyFrom(w.attributes)
                applyPlacement(this)
            }
            if (committed) main.postDelayed(tick, 90L)
        } catch (e: Throwable) { Log.e("iOSVolume", "Position update failed", e); close() }
    }
    private val prepare = Runnable { preparePanel() }
    private val sampleVolume = object : Runnable {
        override fun run() {
            if (closed || closing || !installed) return
            // A rotation invalidates both the capture crop and the morph origin.
            // End only this transient HUD; the next key opens in the new orientation.
            if(installedBounds!=screenBounds() || lockTransition()){dialog.dismiss();return}
            updateVolume()
            refreshRoute()
            mixer?.refreshLevels()
            if(mixer!=null && !mixerAllowed()) { dialog.dismiss(); return }
            main.postDelayed(this, if(mixer!=null)96L else 64L)
        }
    }
    private val hideStock = ViewTreeObserver.OnPreDrawListener {
        if (installed && !closed) {
            try {
                if(!installedLocked || entranceStarted || committed)suppressNative()
                if(!nativeExit){
                    pinWindow()
                    // Native animations/attribute changes may move an already committed
                    // HUD. Never draw the custom renderer at the wrong screen location.
                    if(committed && !installedLocked && !restoringCapsule && !closing){
                        val root=decor
                        val target=planned()
                        if(root!=null){
                            val xy=IntArray(2);root.getLocationOnScreen(xy)
                            val correct=visibleWindow(root,target) &&
                                kotlin.math.abs(xy[0]-target.left)<=px(12f) &&
                                kotlin.math.abs(xy[1]-target.top)<=px(12f)
                            if(!correct){
                                val now=SystemClock.uptimeMillis()
                                if(misplacedSince==0L)misplacedSince=now
                                if(now-misplacedSince>450L){
                                    main.post{if(!closed)dialog.dismiss()}
                                }else if(now-lastPlacementRepair>=64L){
                                    lastPlacementRepair=now
                                    root.clearAnimation()
                                    window?.let{w->w.attributes=WindowManager.LayoutParams().apply{copyFrom(w.attributes);applyPlacement(this)}}
                                    root.requestLayout()
                                }
                                root.postInvalidateOnAnimation()
                                return@OnPreDrawListener false
                            }
                            misplacedSince=0L
                        }
                    }
                }
            }catch (e: Throwable) { Log.e("iOSVolume", "Window stabilization failed", e); main.post { close() } }
        }
        true
    }
    private var entranceStarted=false
    private var layoutWaitStarted=0L
    private fun visibleWindow(root:View,target:Rect):Boolean{
        if(kotlin.math.abs(root.width-target.width())>px(8f) || kotlin.math.abs(root.height-target.height())>px(12f))return false
        val xy=IntArray(2);root.getLocationOnScreen(xy)
        val actual=Rect(xy[0],xy[1],xy[0]+root.width,xy[1]+root.height)
        if(!actual.intersect(screenBounds()))return false
        return actual.width()>=root.width*.90f && actual.height()>=root.height*.90f
    }
    private val initialPosition=ViewTreeObserver.OnPreDrawListener {
        if(closed || committed) true else {
            val root=decor
            if(root==null)true else {
                pinWindow()
                val xy=IntArray(2);root.getLocationOnScreen(xy)
                val target=planned()
                if(layoutWaitStarted==0L)layoutWaitStarted=SystemClock.uptimeMillis()
                val exact=kotlin.math.abs(xy[0]-target.left)<=px(8f) && kotlin.math.abs(xy[1]-target.top)<=px(8f)
                // Do not accept a displaced OEM window solely because time elapsed.
                val ready=if(installedLocked)lockWindowReady(root) else visibleWindow(root,target) && (exact || (entranceStarted && kotlin.math.abs(xy[0]-target.left)<=px(12f) && kotlin.math.abs(xy[1]-target.top)<=px(12f)))
                if(!ready)root.postInvalidateOnAnimation()
                else if(!entranceStarted){
                    if(installedLocked){
                        syncLockSide(root)
                        // Start the handoff only after the actual OEM window is usable.
                        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                        root.clipToOutline=false
                        suppressNative()
                    }
                    entranceStarted=true
                    capsule?.open(settings.thinFirst || subsequentKey)
                }
                ready || installedLocked
            }
        }
    }
    // One fixed surface for both renderers, with the unused transparent area
    // excluded from touch routing. Fall back to the old bounded window if the
    // hidden insets interface is absent on a particular Samsung build.
    private var stableSurface=false
    private var insetsListener:Any?=null
    private var insetsRemove:java.lang.reflect.Method?=null
    private var insetsObserver:ViewTreeObserver?=null
    private var lastGlassFrame:android.graphics.Bitmap?=null
    private var lastBlurFrame:android.graphics.Bitmap?=null
    private var lastGlassCrop=Rect()
    private var lastGlassX=1f
    private var lastGlassY=1f
    private fun enableStableSurface(root:FrameLayout):Boolean {
        return runCatching {
            val observer=root.viewTreeObserver
            val iface=Class.forName("android.view.ViewTreeObserver\$OnComputeInternalInsetsListener")
            val info=Class.forName("android.view.ViewTreeObserver\$InternalInsetsInfo")
            val region=info.getDeclaredField("touchableRegion").apply{isAccessible=true}
            val set=info.getDeclaredMethod("setTouchableInsets",Int::class.javaPrimitiveType).apply{isAccessible=true}
            val add=ViewTreeObserver::class.java.getDeclaredMethod("addOnComputeInternalInsetsListener",iface).apply{isAccessible=true}
            val remove=ViewTreeObserver::class.java.getDeclaredMethod("removeOnComputeInternalInsetsListener",iface).apply{isAccessible=true}
            val listener=java.lang.reflect.Proxy.newProxyInstance(iface.classLoader ?: root.javaClass.classLoader,arrayOf(iface)){ proxy,method,args ->
                when(method.name){
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy===args?.getOrNull(0)
                    "toString" -> "iOSVolume touch region"
                    "onComputeInternalInsets" -> {
                        if(!closed && installed && stableSurface){
                            try {
                                val data=requireNotNull(args?.getOrNull(0))
                                set.invoke(data,3)
                                val touch=region.get(data) as android.graphics.Region
                                if(mixer!=null)touch.set(0,0,root.width,root.height)
                                else {
                                    val v=capsule
                                    if(v!=null)touch.set(v.left,v.top,v.right,v.bottom) else touch.setEmpty()
                                }
                            }catch(e:Throwable){
                                Log.w("iOSVolume","Touchable region failed; closing custom surface",e)
                                main.post{if(!closed)dialog.dismiss()}
                            }
                        }
                        null
                    }
                    else -> null
                }
            }
            add.invoke(observer,listener)
            insetsObserver=observer;insetsRemove=remove;insetsListener=listener
            true
        }.onFailure{Log.w("iOSVolume","Stable surface unavailable, using bounded panel",it)}.getOrDefault(false)
    }
    private fun detachTouchRegion(){
        val listener=insetsListener
        if(listener!=null)runCatching{insetsRemove?.invoke(insetsObserver,listener)}
        insetsListener=null;insetsRemove=null;insetsObserver=null;stableSurface=false
    }
    private fun layoutCapsule(){
        val v=capsule ?: return
        val slot=planned(true);val outer=planned()
        val left=slot.left-outer.left;val top=slot.top-outer.top
        val lp=v.layoutParams as? FrameLayout.LayoutParams
        if(lp==null || lp.width!=slot.width() || lp.height!=slot.height() || lp.leftMargin!=left || lp.topMargin!=top){
            v.layoutParams=FrameLayout.LayoutParams(slot.width(),slot.height(),Gravity.TOP or Gravity.LEFT).apply{
                leftMargin=left;topMargin=top
            }
        }
    }
    private var decor: FrameLayout? = null
    private var capsule: CapsuleView? = null
    private var mixer: GlassMixerView? = null
    private var mixerClosing = false
    private var restoringCapsule=false
    private var restoreGate:ViewTreeObserver.OnPreDrawListener?=null
    private var ignoreOpeningTouch = false
    private var mixerDeadline = 0L
    private var mixerGraceUntil = 0L
    private var mixerOriginalFlags: Int? = null
    private val mixerTimeout=Runnable { closeMixer() }
    private var ownDismissAfterMixer=false
    private val finishDismiss=Runnable {
        if(!closed && mixer==null && dialog.isShowing) runCatching { dialog.dismiss() }
    }
    private val postMixerDismiss=Runnable { advanceHudTimeout() }
    private fun advanceHudTimeout() {
        if(closed || closing || mixer!=null || !dialog.isShowing)return
        val v=capsule ?: return
        if(v.touchInProgress()) {refreshPostMixerDismiss();return}
        // A single press by itself dismisses the full capsule without entering edge mode.
        ownDismissAfterMixer=false
        animateClose()
    }
    private fun refreshPostMixerDismiss() {
        if(ownDismissAfterMixer && mixer==null && !closed && !closing) {
            main.removeCallbacks(postMixerDismiss)
            if(capsule?.touchInProgress()==true)return
            val delay=when(settings.hudDuration){1->3000L;2->5000L;else->if(capsule?.isCompact()==true)1500L else 1800L}
            main.postDelayed(postMixerDismiss,delay)
        }
    }
    @Suppress("DEPRECATION")
    private fun screenBounds():Rect{
        val wm=dialog.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics=wm.currentWindowMetrics.bounds
        val display=window?.decorView?.display ?: wm.defaultDisplay
        val size=android.graphics.Point()
        display.getRealSize(size)
        return if(size.x>0 && size.y>0)Rect(0,0,size.x,size.y)else Rect(metrics)
    }
    private fun safeBounds():Rect{
        val bounds=screenBounds()
        val wm=dialog.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val insets=runCatching{
            wm.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
                android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
        }.getOrDefault(android.graphics.Insets.NONE)
        val safe=Rect(bounds.left+insets.left,bounds.top+insets.top,bounds.right-insets.right,bounds.bottom-insets.bottom)
        return if(safe.width()>=px(245f) && safe.height()>=px(250f))safe else bounds
    }
    private var installedBounds:Rect?=null
    private fun applyPlacement(a:WindowManager.LayoutParams){
        if(installedLocked){
            // Keyguard policy owns gravity, offsets, insets and flags.
            val size=planned(true);a.width=size.width();a.height=size.height()
            lockOffsetX?.let{a.x=it};lockOffsetY?.let{a.y=it}
            return
        }
        val bounds=screenBounds();val target=planned()
        a.gravity=Gravity.TOP or Gravity.LEFT
        a.horizontalMargin=0f;a.verticalMargin=0f
        a.x=target.left-bounds.left;a.y=target.top-bounds.top
        a.width=target.width();a.height=target.height()
        // Keep the HUD above the IME without stealing keyboard focus or resizing
        // the underlying app. Explicit safeBounds already handles system bars.
        a.flags=a.flags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        a.softInputMode=(a.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST.inv()) or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        a.setFitInsetsTypes(0)
        a.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }
    private fun placementMatches(a:WindowManager.LayoutParams,target:Rect,bounds:Rect):Boolean{
        val flags=WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        return a.gravity==(Gravity.TOP or Gravity.LEFT) && a.horizontalMargin==0f && a.verticalMargin==0f && a.x==target.left-bounds.left &&
            a.y==target.top-bounds.top && a.width==target.width() && a.height==target.height() &&
            a.flags and flags==flags && a.fitInsetsTypes==0 &&
            a.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST==WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING &&
            a.layoutInDisplayCutoutMode==WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }
    private fun lockWindowReady(root:View):Boolean{
        if(root.width<px(if(settings.horizontalBar)180f else 65f) || root.height<px(if(settings.horizontalBar)72f else 190f))return false
        val xy=IntArray(2);root.getLocationOnScreen(xy)
        val actual=Rect(xy[0],xy[1],xy[0]+root.width,xy[1]+root.height)
        val screen=screenBounds()
        if(!actual.intersect(screen))return false
        // Native lock windows may extend into system insets. Require the actual
        // capsule area to be visible rather than requiring 90% of a potentially
        // larger OEM decor window to be on-screen.
        val minimumWidth=px(if(settings.horizontalBar)180f else 76f)
        val minimumHeight=px(if(settings.horizontalBar)72f else 205f)
        return actual.width()>=minimumWidth && actual.height()>=minimumHeight
    }
    private fun syncLockSide(root:View){
        if(!installedLocked || settings.horizontalBar || root.width<=0)return
        val xy=IntArray(2);root.getLocationOnScreen(xy)
        val bounds=screenBounds()
        val right=xy[0]+root.width/2>bounds.centerX()
        val v=capsule ?: return
        if(lockSide!=right){lockSide=right;v.setStyle(settings.copy(right=right))}
    }
    private fun repairLockPosition(root:View,w:android.view.Window){
        if(root.width<=0 || root.height<=0 || lockWindowReady(root))return
        val now=SystemClock.uptimeMillis()
        if(now-lockRepairAt<80L)return
        val xy=IntArray(2);root.getLocationOnScreen(xy)
        val screen=screenBounds()
        if(root.width>screen.width() || root.height>screen.height())return
        val dx=xy[0].coerceIn(screen.left,screen.right-root.width)-xy[0]
        val dy=xy[1].coerceIn(screen.top,screen.bottom-root.height)-xy[1]
        if(dx==0 && dy==0)return
        val attrs=w.attributes
        val gravity=Gravity.getAbsoluteGravity(attrs.gravity,root.layoutDirection)
        val horizontal=gravity and Gravity.HORIZONTAL_GRAVITY_MASK
        val vertical=gravity and Gravity.VERTICAL_GRAVITY_MASK
        lockOffsetX=attrs.x+if(horizontal==Gravity.RIGHT)-dx else dx
        lockOffsetY=attrs.y+if(vertical==Gravity.BOTTOM)-dy else dy
        lockRepairAt=now
        // Only correct a clipped native volume window. Never change its type,
        // security flags, focus policy, insets, or keyguard visibility policy.
        w.attributes=WindowManager.LayoutParams().apply{copyFrom(attrs);applyPlacement(this)}
        root.requestLayout()
    }
    private fun supportedWindow():Boolean{
        val bounds=screenBounds()
        return bounds.width()>=px(245f) && bounds.height()>=px(250f)
    }
    private fun mixerAllowed() = VolumeRoute.supported(activeAudioStream) && !installedLocked && !locked() && supportedWindow()
    fun ownsDismissAnimation():Boolean=installed && committed && !closed && !nativeExit && !nativeExpansionRequested()
    private fun nativeExpansionRequested():Boolean=!nativeExpanded && (dialog.field("panelView")?.field("panelState") ?: latestState).call("isExpanded")==true
    fun keepMixerOpen(): Boolean = !closed && !closing &&
        (if(mixer!=null) mixerAllowed() && SystemClock.uptimeMillis()<mixerDeadline else ownDismissAfterMixer && mediaOnly())
    private fun touchMixerTimeout() {
        val duration=when(settings.hudDuration){1->12000L;2->20000L;else->8000L}
        mixerDeadline=SystemClock.uptimeMillis()+duration
        main.removeCallbacks(mixerTimeout); main.postDelayed(mixerTimeout,duration)
    }
    private fun resetCapture() {
        serial++; pending=false; hasBackdrop=false; misses=0
        main.removeCallbacks(captureTimeout);main.removeCallbacks(tick)
        if(committed && !closed && !closing && !locked() && !installedLocked) main.postDelayed(tick,8L)
    }
    private fun openMixer(fromTouch:Boolean = true) {
        if(!committed || closed || closing || mixer!=null || !mixerAllowed()) return
        val root=decor ?: return
        val old=capsule ?: return
        try {
            val primary=if(VolumeRoute.mixerPrimary(activeAudioStream))activeAudioStream else AudioManager.STREAM_MUSIC
            val view=GlassMixerView(dialog.context,audio,if(settings.horizontalBar)settings.landscapePositionX>.5f else settings.right,settings.cyan,
                { touchMixerTimeout() },{ closeMixer() },settings.motion,primary,settings)
            val source=old.currentShape()
            val oldXY=IntArray(2);old.getLocationOnScreen(oldXY)
            mixer=view; mixerClosing=false; ignoreOpeningTouch=fromTouch
            view.onRenderFailure={if(!closed && mixer===view){if(nativeExpanded)dialog.dismiss() else restoreCapsule(true)}}
            val target=planned()
            if(source.isEmpty) source.set(old.restingShape(volume(),planned(true).width()))
            val actual=IntArray(2);root.getLocationOnScreen(actual)
            source.offset((oldXY[0]-(if(stableSurface)actual[0]else target.left)).toFloat(),(oldXY[1]-(if(stableSurface)actual[1]else target.top)).toFloat())
            view.setOrigin(source,old.displayedLevel())
            view.setAudioGlyph(if(primary==activeAudioStream)routeIcon else AudioGlyph.SPEAKER)
            // A capsule-sized capture cannot cover the expanded mixer. Let the
            // first mixer capture replace it; during the morph only reuse pixels
            // that actually exist in the previous crop.
            // A small capsule crop would stretch its edge pixels across the mixer.
            // Wait for the first correctly sized mixer sample instead.
            if(lastGlassCrop.contains(target))lastGlassFrame?.let{view.setBackdrop(it,lastGlassCrop,lastGlassX,lastGlassY,lastBlurFrame)}
            mixerOriginalFlags=window?.attributes?.flags
            touchMixerTimeout()
            main.removeCallbacks(postMixerDismiss); main.removeCallbacks(finishDismiss); ownDismissAfterMixer=false
            root.addView(view,FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT,Gravity.TOP or Gravity.LEFT))
            old.cancelGesture(); old.visibility=View.INVISIBLE
            RefreshTarget.request(view,requestedRefresh)
            if(stableSurface){
                // No WindowManager resize: the two renderers share screen coordinates.
                root.requestLayout();root.postInvalidateOnAnimation()
                resetCapture()
                view.postOnAnimation{if(!closed && !nativeExit && mixer===view && !mixerClosing)view.open()}
                return
            }
            val startAt=SystemClock.uptimeMillis()
            val gate=object:ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw():Boolean {
                    if(closed || nativeExit || mixer!==view || mixerClosing) {
                        root.viewTreeObserver.removeOnPreDrawListener(this);return true
                    }
                    val xy=IntArray(2);root.getLocationOnScreen(xy)
                    val exact=kotlin.math.abs(xy[0]-target.left)<=px(5f) && kotlin.math.abs(xy[1]-target.top)<=px(5f)
                    val ready=visibleWindow(root,target) && view.width==root.width && view.height==root.height &&
                        (exact || SystemClock.uptimeMillis()-startAt>=120L)
                    if(!ready && SystemClock.uptimeMillis()-startAt<450L) {
                        pinWindow();root.postInvalidateOnAnimation();return false
                    }
                    root.viewTreeObserver.removeOnPreDrawListener(this)
                    if(!ready) { main.post { if(mixer===view && !closed && !nativeExit){if(nativeExpanded)dialog.dismiss() else restoreCapsule(true)} };return false }
                    // Anchor the first visible frame to actual screen coordinates.
                    val corrected=android.graphics.RectF(source)
                    corrected.offset((target.left-xy[0]).toFloat(),(target.top-xy[1]).toFloat())
                    view.setOrigin(corrected,old.displayedLevel())
                    view.postOnAnimation { if(!closed && !nativeExit && mixer===view && !mixerClosing)view.open() }
                    return true
                }
            }
            root.viewTreeObserver.addOnPreDrawListener(gate)
            lastPinnedAt=0L; pinWindow()
            root.postInvalidateOnAnimation()
            resetCapture()
            Log.i("iOSVolume","Glass mixer opened")
        } catch(e:Throwable) {
            Log.e("iOSVolume","Mixer initialization failed",e)
            if(nativeExpanded)dialog.dismiss() else if(mixer!=null) restoreCapsule(false)
        }
    }
    private fun closeMixer() {
        val view=mixer ?: return
        if(mixerClosing || closed) return
        mixerClosing=true
        // Maintain the native timeout suppression during the short exit animation.
        mixerDeadline=SystemClock.uptimeMillis()+1500L
        main.removeCallbacks(mixerTimeout)
        val target=planned(true);val current=planned()
        capsule?.let { old ->
            val rect=old.restingShape(volume(),target.width())
            if(stableSurface)rect.offset(old.left.toFloat(),old.top.toFloat())
            else rect.offset((target.left-current.left).toFloat(),(target.top-current.top).toFloat())
            view.setOrigin(rect,volume())
        }
        view.closeAnimated { if(!closed && !nativeExit && mixer===view){if(nativeExpanded)dialog.dismiss() else restoreCapsule(true)} }
    }
    private fun restoreCapsule(scheduleDismiss:Boolean, compact:Boolean = false) {
        val view=mixer ?: return
        val old=capsule ?: return
        val root=decor ?: return
        if(restoringCapsule || closed)return
        if(stableSurface){
            serial++;pending=false;main.removeCallbacks(tick);main.removeCallbacks(mixerTimeout)
            if(compact){old.open(true);old.setVolume(volume())}else old.resumeFromMixer(volume())
            if(lastGlassCrop.contains(planned(true)))lastGlassFrame?.let{old.setBackdrop(lastBlurFrame,lastGlassCrop,lastGlassX,lastGlassY,it)} else old.clearBackdrop()
            old.visibility=View.VISIBLE
            view.dispose();root.removeView(view)
            mixer=null;mixerClosing=false;ignoreOpeningTouch=false;mixerDeadline=0L;mixerOriginalFlags=null
            mixerGraceUntil=SystemClock.uptimeMillis()+2000L
            root.requestLayout();root.postInvalidateOnAnimation()
            resetCapture()
            if(scheduleDismiss){ownDismissAfterMixer=true;refreshPostMixerDismiss()}
            return
        }
        restoringCapsule=true;mixerClosing=true;ignoreOpeningTouch=false
        mixerDeadline=SystemClock.uptimeMillis()+2000L
        main.removeCallbacks(mixerTimeout)
        // Keep the mixer attached until the exact capsule window is laid out.
        serial++;pending=false;main.removeCallbacks(tick)
        try {
            val w=window
            val original=mixerOriginalFlags
            if(w!=null && original!=null){
                val mask=WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                w.attributes=WindowManager.LayoutParams().apply{copyFrom(w.attributes);flags=(flags and mask.inv()) or (original and mask)}
            }
            val started=SystemClock.uptimeMillis()
            val gate=object:ViewTreeObserver.OnPreDrawListener{
                override fun onPreDraw():Boolean{
                    if(closed || mixer!==view){
                        root.viewTreeObserver.removeOnPreDrawListener(this);restoreGate=null;return true
                    }
                    val rect=planned(true);val xy=IntArray(2);root.getLocationOnScreen(xy)
                    val exact=kotlin.math.abs(xy[0]-rect.left)<=px(3f) && kotlin.math.abs(xy[1]-rect.top)<=px(3f)
                    val ready=visibleWindow(root,rect) && exact
                    if(!ready){
                        if(SystemClock.uptimeMillis()-started>=600L){
                            root.viewTreeObserver.removeOnPreDrawListener(this);restoreGate=null
                            main.post{if(!closed && restoringCapsule)dialog.dismiss()}
                            return false
                        }
                        pinWindow();root.postInvalidateOnAnimation();return false
                    }
                    root.viewTreeObserver.removeOnPreDrawListener(this);restoreGate=null
                    // Both renderers swap in the same pre-draw: no blank or center-positioned frame.
                    view.dispose();root.removeView(view)
                    mixer=null;restoringCapsule=false;mixerClosing=false;mixerDeadline=0L;mixerOriginalFlags=null
                    mixerGraceUntil=SystemClock.uptimeMillis()+2000L
                    if(compact){old.open(true);old.setVolume(volume())}else old.resumeFromMixer(volume())
                    if(lastGlassCrop.contains(planned(true)))lastGlassFrame?.let{old.setBackdrop(lastBlurFrame,lastGlassCrop,lastGlassX,lastGlassY,it)} else old.clearBackdrop()
                    old.visibility=View.VISIBLE
                    resetCapture()
                    if(scheduleDismiss){ownDismissAfterMixer=true;refreshPostMixerDismiss()}
                    return true
                }
            }
            restoreGate=gate
            root.viewTreeObserver.addOnPreDrawListener(gate)
            lastPinnedAt=0L;pinWindow();root.postInvalidateOnAnimation()
            main.postDelayed({if(!closed && restoringCapsule && mixer===view)dialog.dismiss()},850L)
        }catch(e:Throwable){Log.e("iOSVolume","Mixer restore failed",e);dialog.dismiss()}
    }
    @Volatile private var closed = false
    private var pending = false
    @Volatile private var serial = 0
    private var timeoutSerial=0
    private val captureTimeout=Runnable {
        if(!closed && pending && timeoutSerial==serial){pending=false;serial++;if(!locked() && !installedLocked)retry()}
    }
    private var misses = 0
    private var installed = false
    private var committed = false
    private var committedAt=0L
    private val readinessTimeout = Runnable {
        if(!closed && !committed){
            val xy=IntArray(2);decor?.getLocationOnScreen(xy)
            Log.w("iOSVolume","Window handoff failed: display=${screenBounds()}, planned=${planned()}, actual=${xy[0]},${xy[1]}, root=${decor?.width}x${decor?.height}, stream=${panelStream()}; restoring Samsung panel")
            // Preserve the actual OEM window when the lock-screen handoff fails.
            close()
        }
    }
    private val tick = Runnable { capture() }
    private fun px(v: Float) = (density * v + .5f).toInt()
    private fun rememberState(state: Any?) {
        if (state == null) return
        val type=state.call("getStateType")?.toString()
        if (type !in listOf("STATE_KEY_DOWN","STATE_KEY_UP","STATE_KEY_EVENT") &&
            (state.call("getActiveStream") as? Int ?: -1) >= 0) latestState=state
    }
    private fun panelStream():Int {
        val panel=dialog.field("panelView") ?: return -1
        val nativeState=panel.field("panelState") ?: if(nativeExpanded)dialog.call("getPanelState") else null
        val stateStream=(nativeState.call("getActiveStream") as? Int)?.takeIf{it>=0}
        val viewStream=(panel.field("activeStream") as? Int)?.takeIf{it>=0}
        val observed=(latestState.call("getActiveStream") as? Int)?.takeIf{it>=0}
        if(locked() && stateStream==null)return viewStream ?: observed ?: -1
        return stateStream ?: viewStream ?: observed ?: -1
    }
    private fun hasUnsupportedPanelState():Boolean{
        val panel=dialog.field("panelView") ?: return false
        val state=panel.field("panelState") ?: (if(nativeExpanded)dialog.call("getPanelState") else null) ?: latestState
        return (!nativeExpanded && state.call("isExpanded")==true) || state.call("isDualAudio")==true || panel.field("isDualViewEnabled")==true
    }
    private fun mediaOnly(): Boolean {
        val panel=dialog.field("panelView") ?: return false
        val isLocked=locked()
        if(!routeSupported(panelStream()) || (isLocked && (!settings.lockscreenBar || nativeExpanded)))return false
        // The lock-screen active stream may be valid before panelState arrives.
        if(!nativeExpanded && !isLocked && panel.field("panelState")==null && latestState==null && (panel.field("activeStream") as? Int)!=panelStream())return false
        if(hasUnsupportedPanelState())return false
        return supportedWindow()
    }
    fun begin() {
        startedAt = SystemClock.uptimeMillis()
        pressCount = 1
        burst.reset()
        runCatching {
            dialog.context.contentResolver.registerContentObserver(VolumeSettings.URI, false, settingsObserver)
            observerRegistered = true
        }
        loadSettings()
        // Start using cached preferences; no provider IPC or capture is required
        // before the first frame. Watch the initial native layout independently.
        firstDrawRoot = window?.decorView
        runCatching { firstDrawRoot?.viewTreeObserver?.addOnPreDrawListener(firstDraw) }
        main.post(prepare)
    }
    private fun stopWatchingFirstDraw() {
        runCatching { firstDrawRoot?.viewTreeObserver?.removeOnPreDrawListener(firstDraw) }
        firstDrawRoot = null
    }
    fun panelUpdated(state: Any?) {
        if (closed || stockOnly) return
        if(lockTransition()){dialog.dismiss();return}
        rememberState(state)
        observeKey(state)
        if(closing)return
        if (!installed) { main.removeCallbacks(prepare); main.post(prepare) }
        else if (mediaOnly()) updateVolume()
    }
    private fun preparePanel() {
        if (closed || installed || stockOnly) return
        // A delayed callback must not take over a native dialog that already drew.
        if(SystemClock.uptimeMillis()-startedAt>=prepareBudget()){settleStock();return}
        if(!settingsLoaded && SystemClock.uptimeMillis()-startedAt<100L){main.removeCallbacks(prepare);main.postDelayed(prepare,12L);return}
        try {
            val root = window?.decorView as? FrameLayout
            if (dialog.isShowing && mediaOnly() && root != null && root.isAttachedToWindow) {
                Log.i("iOSVolume", "${if(nativeExpanded)"Expanded dialog" else "First press"}: installing capsule after ${SystemClock.uptimeMillis()-startedAt}ms")
                stopWatchingFirstDraw()
                install(root)
                return
            }
            if (SystemClock.uptimeMillis() - startedAt < prepareBudget()) main.postDelayed(prepare, 16L)
            else {
                val panel=dialog.field("panelView")
                val state=panel?.field("panelState") ?: latestState
                Log.w("iOSVolume","Stock fallback: stream=${panelStream()}, display=${screenBounds()}, safe=${safeBounds()}, expanded=${state.call("isExpanded")}, dual=${state.call("isDualAudio")}, locked=${keyguard.isKeyguardLocked}")
                settleStock()
            }
        } catch (e: Throwable) { Log.e("iOSVolume", "Prepare failed", e); close() }
    }
    fun isActive(): Boolean = !closed
    fun sync(state: Any? = null) {
        if (closed || stockOnly) return
        if(lockTransition()){dialog.dismiss();return}
        rememberState(state)
        observeKey(state)
        if(closing)return
        if (!installed) { main.removeCallbacks(prepare); main.post(prepare); return }
        if (mixer!=null) { updateVolume(); return }
        if (!mediaOnly()) {
            // During initial layout a transient stale state must not kill the first press.
            // Key events may carry a transient stream. Recheck the real panel
            // instead of immediately restoring and reopening mid-animation.
            return
        }
        updateVolume()
    }
    private fun updateVolume() {
        try {
            val stream=panelStream()
            if(!selectStream(stream)){
                // Dynamic media rows can temporarily disappear during route changes.
                // Keep the last confirmed level briefly; never send local AudioManager
                // commands to a remote stream or dismiss on a single stale callback.
                val now=SystemClock.uptimeMillis()
                if(unsupportedSince==0L)unsupportedSince=now
                if(committed && mixer==null && stream>=0 && now-unsupportedSince>=700L){dialog.dismiss()}
                return
            }
            unsupportedSince=0L
            val current = readLevel() ?: return
            if(VolumeRoute.isRemote(activeAudioStream) && remoteRequested>=0){
                if(current==remoteRequested || SystemClock.uptimeMillis()-remoteRequestedAt>=450L){
                    remoteRequested=-1;capsule?.syncActualVolume(current.toFloat()/maxVolume)
                }else return
            }
            if (current != lastObserved) {
                val previous = lastObserved
                lastObserved = current
                if (previous >= 0) {
                    lastDirection = current.compareTo(previous)
                    val now=SystemClock.uptimeMillis()
                    lastKeyActivity=now
                    if(committed && mixer==null && !VolumeRoute.isRemote(activeAudioStream) &&
                        now-committedAt>=180L && capsule?.touchInProgress()!=true) {
                        // A few OEM variants send the first key callback only.
                        // A later confirmed step still advances the HUD to its thin state.
                        markSubsequentKey()
                    }
                    if(committed && mixer==null && mediaOnly()) { ownDismissAfterMixer=true;refreshPostMixerDismiss() }
                }
                if(mixer==null) { capsule?.setVolume(current.toFloat() / maxVolume); refreshPostMixerDismiss() }
                else if(!mixerClosing) touchMixerTimeout()

            }
        } catch (e: Throwable) { Log.e("iOSVolume", "Volume update", e) }
    }
    private fun volume() = (readLevel() ?: lastObserved.coerceIn(minVolume,maxVolume)).toFloat() / maxVolume
    private fun adjust(value: Float) {
        if(closed || closing || panelStream()!=activeAudioStream || lockTransition())return
        val level = (value.coerceIn(0f, 1f) * maxVolume + .5f).toInt().coerceIn(minVolume,maxVolume)
        if(VolumeRoute.isRemote(activeAudioStream)){
            val row=remoteRow(activeAudioStream) ?: run{
                if(lastObserved>=0 && maxVolume>0)capsule?.syncActualVolume(lastObserved.toFloat()/maxVolume)
                return
            }
            val now=SystemClock.uptimeMillis()
            if(remoteRequested==level && now-remoteRequestedAt<450L){capsule?.syncActualVolume(level.toFloat()/row.max);return}
            if(row.level==level && remoteRequested<0){capsule?.syncActualVolume(row.level.toFloat()/row.max);return}
            // Use the OEM store, never pass dynamic stream IDs to AudioManager.
            remoteRequested=level;remoteRequestedAt=now
            if(remote()?.set(activeAudioStream,row,level)!=true){remoteRequested=-1;capsule?.syncActualVolume(row.level.toFloat()/row.max)}
            else capsule?.syncActualVolume(level.toFloat()/row.max)
            return
        }
        if (lastObserved != level) {
            try {
                // Leave ringer/DND policy enforcement to AudioManager; never request another stock UI.
                val before=lastObserved
                audio.setStreamVolume(activeAudioStream, level, 0)
                lastObserved=audio.getStreamVolume(activeAudioStream)
                if(before>=0 && before!=lastObserved)capsule?.volumeStepHaptic()
                capsule?.syncActualVolume(lastObserved.toFloat()/maxVolume)
            }catch(e:Exception){
                Log.w("iOSVolume","Volume adjustment denied by system policy",e)
                lastObserved=runCatching{audio.getStreamVolume(activeAudioStream)}.getOrDefault(lastObserved.coerceIn(minVolume,maxVolume))
                capsule?.syncActualVolume(lastObserved.toFloat()/maxVolume)
            }
        }else capsule?.syncActualVolume(lastObserved.toFloat()/maxVolume)
    }
    private fun planned(forceCapsule:Boolean=false): Rect {
        val bounds = safeBounds()
        if(settings.horizontalBar){
            val sw=px(if(settings.portraitLandscape)230f else 204f).coerceAtMost(bounds.width());val sh=px(if(settings.portraitLandscape)100f else 80f).coerceAtMost(bounds.height())
            val mw=px(300f).coerceAtMost(bounds.width());val mh=px(430f).coerceAtMost(bounds.height())
            val x=settings.landscapePositionX;val y=settings.landscapeY
            val slotLeft=bounds.left+((bounds.width()-sw)*x).toInt()
            val slotTop=bounds.top+((bounds.height()-sh)*y).toInt()
            val small=forceCapsule || (!stableSurface && (mixer==null || restoringCapsule))
            val w=if(small)sw else mw;val h=if(small)sh else mh
            // Outer mixer bounds contain the selected capsule slot even at the edges.
            val left=if(small)slotLeft else (slotLeft+(sw-mw)/2).coerceIn(bounds.left,bounds.right-mw)
            val top=if(small)slotTop else (slotTop+(sh-mh)/2).coerceIn(bounds.top,bounds.bottom-mh)
            return Rect(left,top,left+w,top+h)
        }
        val minY = px(36f).coerceAtMost((bounds.height()-px(230f)).coerceAtLeast(0))
        val maxY = (bounds.height()-px(230f)-px(24f)).coerceAtLeast(minY)
        val top = bounds.top + (minY+(maxY-minY)*settings.height).toInt()
        val left = if (settings.right) bounds.right-px(100f) else bounds.left
        if(forceCapsule || (!stableSurface && (mixer==null || restoringCapsule))) return Rect(left, top, left+px(100f), top+px(230f))
        val landscape=bounds.width()>bounds.height()
        val mw=if(landscape)px(340f).coerceAtMost(bounds.width())else (bounds.width()*.76f).toInt().coerceAtLeast(px(245f)).coerceAtMost(bounds.width())
        val mh=if(landscape)(bounds.height()-px(12f)).coerceIn(px(230f).coerceAtMost(bounds.height()),px(350f).coerceAtMost(bounds.height()))else (bounds.height()*.38f).toInt().coerceIn(px(280f).coerceAtMost(bounds.height()),px(350f).coerceAtMost(bounds.height()))
        val mx=if(settings.right) bounds.right-mw else bounds.left
        val my=(top-px(24f)).coerceIn(maxOf(bounds.top,top+px(230f)-mh),minOf(top,(bounds.bottom-mh).coerceAtLeast(bounds.top)))
        return Rect(mx,my,mx+mw,my+mh)
    }
    private fun capture() {
        if (closed || closing || restoringCapsule || pending || !committed) return
        if(installedLocked)return
        if(captureBlocked()){if(!locked())main.postDelayed(tick,150L);return}
        // One capture at a time, paced by elapsed time instead of waiting 100 ms
        // after every callback. Spring geometry is always display-vsync driven.
        val now = SystemClock.uptimeMillis()
        val interval = captureInterval()
        val wait = interval-(now-lastCaptureStart)
        if (wait>0L) { main.postDelayed(tick,wait); return }
        lastCaptureStart=now
        try {
            if (!dialog.isShowing) { close(); return }
            if (!(if(mixer!=null) mixerAllowed() else mediaOnly() || SystemClock.uptimeMillis()<mixerGraceUntil)) { main.postDelayed(tick,100L); return }
            if (!ScreenCaptureBridge.isAvailable) { retry(); return }
            val root = window?.decorView as? FrameLayout ?: run { close(); return }
            val surface = root.call("getViewRootImpl").call("getSurfaceControl") as? SurfaceControl
            if (surface == null || !surface.isValid) { retry(); return }
            val bounds = screenBounds()
            val loc = IntArray(2); root.getLocationOnScreen(loc)
            val expected=planned()
            if(!visibleWindow(root,expected)){pinWindow();main.postDelayed(tick,48L);return}
            val captureX=loc[0];val captureY=loc[1]
            // Only capture the small capsule region, not the entire dialog.
            val r = if(mixer!=null) {
                val target=planned()
                if(root.width<target.width()-px(8f) || root.height<target.height()-px(8f)) { main.postDelayed(tick,24L); return }
                // At rest only the actual visible glass panel needs pixels.
                mixer?.captureRectOnScreen() ?: Rect(loc[0],loc[1],loc[0]+root.width,loc[1]+root.height)
            } else {
                val v=capsule ?: return
                val xy=IntArray(2);v.getLocationOnScreen(xy)
                Rect(xy[0],xy[1],xy[0]+v.width,xy[1]+v.height)
            }
            val appearance=settings
            val blurDp=appearance.blurRadiusDp.coerceIn(0,40)
            val forMixer=mixer!=null
            val morphing=mixer?.isMorphing()==true
            val optical=if(forMixer)appearance.resolvedMixerTheme==2 || (appearance.sliderTheme==2 && morphing) else appearance.sliderTheme==2
            val normalBlur=if(forMixer)appearance.resolvedMixerTheme!=2 || (appearance.sliderTheme!=2 && morphing) else appearance.sliderTheme!=2
            val needsBlur=normalBlur || (optical && (appearance.liquidBlur || appearance.safeGlass))
            // Capture enough neighboring pixels for the blur and stronger lens distortion.
            val baseMargin=if(morphing)32f else 18f
            val opticalMargin=if(optical)(if(appearance.bodyRefraction && !forMixer)30f else 18f)*appearance.refractionPercent/100f else 0f
            val margin=px(maxOf(baseMargin,if(needsBlur)blurDp*2f else 0f,opticalMargin))
            r.inset(-margin, -margin); if (!r.intersect(bounds)) { retry(); return }
            val display = root.display?.displayId ?: 0
            pending = true; val id = ++serial
            val wanted=if(optical)captureScale.coerceAtLeast(.35f)else .30f
            val pixelLimit=if(optical){if(forMixer)360_000.0 else 125_000.0}else 160_000.0
            val scale=wanted.coerceAtMost(kotlin.math.sqrt(pixelLimit/(r.width().toDouble()*r.height())).toFloat()).coerceIn(.20f,1f)
            actualCaptureScale=scale;capturePixels=(r.width()*scale).toLong()*(r.height()*scale).toLong()
            timeoutSerial=id;main.removeCallbacks(captureTimeout)
            main.postDelayed(captureTimeout,if(forMixer)700L else 350L)
            worker.post {
                if(closed || id!=serial || captureBlocked() || installedLocked){main.post{if(!closed && id==serial){pending=false;main.removeCallbacks(captureTimeout);if(!installedLocked && !locked() && !closing)main.postDelayed(tick,150L)}};return@post}
                val started = ScreenCaptureBridge.capture(display, r, scale, arrayOf(surface), true) { captured ->
                    worker.post process@{
                    // Drop a frame returned across a lock transition before processing it.
                    if(closed || id!=serial || captureBlocked() || installedLocked){main.post{if(!closed && id==serial){pending=false;main.removeCallbacks(captureTimeout);if(!installedLocked && !locked() && !closing)main.postDelayed(tick,150L)}};return@process}
                    // Keep the unblurred and blurred samples paired. Both use the same
                    // crop, scale and timestamp; never pass a blurred frame to the capsule.
                    val bitmap=if(captured!=null)runCatching {
                        val full=kotlin.math.abs(captured.width-bounds.width()*scale)<=5 &&
                            kotlin.math.abs(captured.height-bounds.height()*scale)<=5
                        val cropped=kotlin.math.abs(captured.width-r.width()*scale)<=5 &&
                            kotlin.math.abs(captured.height-r.height()*scale)<=5
                        if(full && !cropped){
                            val fx=captured.width.toFloat()/bounds.width();val fy=captured.height.toFloat()/bounds.height()
                            val l=((r.left-bounds.left)*fx).toInt().coerceIn(0,captured.width-1)
                            val t=((r.top-bounds.top)*fy).toInt().coerceIn(0,captured.height-1)
                            val w=(r.width()*fx).toInt().coerceIn(1,captured.width-l)
                            val h=(r.height()*fy).toInt().coerceIn(1,captured.height-t)
                            android.graphics.Bitmap.createBitmap(captured,l,t,w,h)
                        } else captured
                    }.getOrNull() else null
                    val blurred=if(needsBlur && bitmap!=null && blurDp==0)bitmap else if(needsBlur && bitmap!=null)runCatching{
                        // Keep the smaller blur texture at native size; the GPU maps
                        // it independently. Avoid allocating a second full-sized bitmap.
                        val ratio=(.26f/scale).coerceAtMost(1f)
                        val small=if(ratio<.99f)android.graphics.Bitmap.createScaledBitmap(bitmap,(bitmap.width*ratio).toInt().coerceAtLeast(2),(bitmap.height*ratio).toInt().coerceAtLeast(2),true)else bitmap
                        try{mixerBlur.apply(small,px(blurDp.toFloat())*scale*ratio)}finally{if(small!==bitmap)small.recycle()}
                    }.onFailure{Log.w("iOSVolume","Mixer blur unavailable",it)}.getOrNull() else null
                    main.post {
                        if (closed || id != serial || !pending) return@post
                        pending = false;main.removeCallbacks(captureTimeout)
                        if(captureBlocked() || installedLocked){if(!installedLocked && !locked() && !closed && !closing)main.postDelayed(tick,150L);return@post}
                        if (bitmap == null || bitmap.width < 2 || bitmap.height < 2) { retry(); return@post }
                        try {
                            if (!dialog.isShowing) { close(); return@post }
                            if (!(if(mixer!=null) mixerAllowed() else mediaOnly() || SystemClock.uptimeMillis()<mixerGraceUntil)) { main.postDelayed(tick,100L); return@post }
                            if (!committed || !installed || closing) return@post
                            // Some Samsung captureDisplay variants return the entire display even when a crop was requested.
                            // Validate the returned size before mapping pixels to the capsule.
                            val cropped = kotlin.math.abs(bitmap.width - r.width()*scale) <= 5 &&
                                kotlin.math.abs(bitmap.height - r.height()*scale) <= 5
                            val full = kotlin.math.abs(bitmap.width - bounds.width()*scale) <= 5 &&
                                kotlin.math.abs(bitmap.height - bounds.height()*scale) <= 5
                            if (!cropped && !full) { Log.w("iOSVolume", "Unexpected capture dimensions: ${bitmap.width}x${bitmap.height}"); retry(); return@post }
                            val actual=IntArray(2);root.getLocationOnScreen(actual)
                            if(kotlin.math.abs(actual[0]-captureX)>px(8f) || kotlin.math.abs(actual[1]-captureY)>px(8f)) { main.postDelayed(tick,48L);return@post }
                            val source = if (cropped) r else bounds
                            val sx=bitmap.width.toFloat()/source.width(); val sy=bitmap.height.toFloat()/source.height()
                            lastGlassFrame=bitmap;lastBlurFrame=blurred;lastGlassCrop=Rect(source);lastGlassX=sx;lastGlassY=sy
                            val mv=mixer
                            // A failed blur pass must not silently freeze the sharp optical frame.
                            if(mv!=null) mv.setBackdrop(bitmap,source,sx,sy,blurred)
                            else capsule?.setBackdrop(blurred,source,sx,sy,bitmap)
                            hasBackdrop = true
                            misses = 0
                            recordBackdrop()
                            val period = captureInterval()
                            main.postDelayed(tick,(period-(SystemClock.uptimeMillis()-lastCaptureStart)).coerceAtLeast(1L))
                        } catch (e: Exception) { Log.w("iOSVolume", "Backdrop rejected; keeping capsule visible", e); retry() }
                    }
                    }
                }
                if (!started) main.post { if (!closed && pending && serial == id) { pending = false;main.removeCallbacks(captureTimeout);retry() } }
            }
        } catch (e: Exception) { Log.w("iOSVolume", "Capture failed; retaining last valid material", e); pending=false;serial++;main.removeCallbacks(captureTimeout);retry() }
    }
    private fun retry() {
        if(closed || closing || locked() || installedLocked)return
        if (++misses >= 3 && !hasBackdrop) {
            Log.w("iOSVolume", "Capture unavailable; retaining visible translucent capsule")
            main.postDelayed(tick, 400L)
        } else main.postDelayed(tick, if (hasBackdrop) 60L else 45L)
    }
    private fun install(root: FrameLayout) {
        val w = window ?: error("No volume window")
        check(selectStream(panelStream()))
        if(!VolumeRoute.isRemote(activeAudioStream))minVolume=runCatching{audio.getStreamMinVolume(activeAudioStream)}.getOrDefault(if(VolumeRoute.isCall(activeAudioStream))1 else 0).coerceIn(0,maxVolume)
        val initialVolume = volume()
        lastObserved = readLevel() ?: error("Volume state unavailable")
        // Use this session's validated preferences, not another window's cache.
        settings=landscapeSettings(sessionPreferences)
        Log.i("iOSVolume","HUD layout: display=${screenBounds()}, selectedHorizontal=${sessionPreferences.horizontalBar}, classic=${sessionPreferences.portraitLandscape}, resolvedHorizontal=${settings.horizontalBar}, keepFull=${settings.keepFull}")
        val v = CapsuleView(dialog.context, initialVolume, ::adjust, { if(closing && dialog.isShowing)dialog.dismiss() else close() }, ::confirmFrame)
        v.setStyle(settings)
        v.setAudioGlyph(routeIcon,VolumeRoute.isCall(activeAudioStream))
        refreshRoute(true)
        if(!locked())v.onLongPress = { if(!VolumeRoute.isRemote(activeAudioStream))openMixer() }
        v.onExpandedByTouch = {
            pressCount = 1; burst.reset();subsequentKey=false
            firstNativeDown=SystemClock.uptimeMillis();nativeDown=false;nativeRelease=false
            firstControllerAt=SystemClock.uptimeMillis()
            ownDismissAfterMixer=true
            main.removeCallbacks(postMixerDismiss);main.removeCallbacks(finishDismiss)
        }
        v.onAdjustmentFinished = {
            if(!closed && mixer==null && !closing){
                pressCount=2
                if(remoteRequested<0)v.syncActualVolume(volume())
                ownDismissAfterMixer=true;refreshPostMixerDismiss()
            }
        }
        oldAttrs = WindowManager.LayoutParams().apply { copyFrom(w.attributes) }
        oldBackground = root.background
        oldElevation = root.elevation
        oldTranslationZ = root.translationZ
        oldOutline = root.outlineProvider
        oldClipToOutline = root.clipToOutline
        oldForeground = root.foreground
        oldBlurRadius = (w.call("getBackgroundBlurRadius") as? Int) ?: (w.field("mBackgroundBlurRadius") as? Int)
        oldPadding = intArrayOf(root.paddingLeft, root.paddingTop, root.paddingRight, root.paddingBottom)
        savedNativeTransform = floatArrayOf(root.translationX,root.translationY,root.scaleX,root.scaleY,root.alpha)
        decor = root
        installed = true
        installedBounds=screenBounds()
        installedLocked=locked()
        root.setPadding(0,0,0,0)
        root.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.TOP or Gravity.LEFT))
        capsule = v
        RefreshTarget.request(v,requestedRefresh)
        stableSurface=!installedLocked && enableStableSurface(root)
        if(stableSurface)layoutCapsule()
        root.viewTreeObserver.addOnPreDrawListener(initialPosition)
        // Hide stock content before the first custom frame, not after its animation begins.
        // All original properties are saved above for the bounded readiness fallback.
        if(!installedLocked){
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            root.clipToOutline=false
            suppressNative()
        }
        root.viewTreeObserver.addOnPreDrawListener(hideStock)
        w.attributes = WindowManager.LayoutParams().apply {
            copyFrom(w.attributes)
            applyPlacement(this)
            if(!installedLocked){
                dimAmount = 0f
                flags = flags and (WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_BLUR_BEHIND).inv()
                setBlurBehindRadius(0)
                windowAnimations = 0
                if(requestedRefresh>0f){ preferredDisplayModeId=0; preferredRefreshRate=requestedRefresh }
            }
        }
        // Cancel only this dialog's decor property animation; do not touch global SystemUI animations.
        root.animate().cancel()
        root.translationX=0f; root.translationY=0f; root.scaleX=1f; root.scaleY=1f
        root.alpha=1f
        if (!installedLocked && oldBlurRadius != null) w.setBackgroundBlurRadius(0)
        main.postDelayed(readinessTimeout, if(installedLocked)1000L else 850L)
        // The pre-draw gate starts the entrance only after the actual window reaches its chosen edge.
        root.postInvalidateOnAnimation()
        main.post(sampleVolume)
    }
    private fun confirmFrame() {
        if (closed || committed) return
        val root = decor ?: return
        val v = capsule ?: return
        if(lockTransition()){dialog.dismiss();return}
        val visible = Rect()
        if (!dialog.isShowing || !mediaOnly() || !v.isShown || !v.getGlobalVisibleRect(visible)
            || (if(settings.horizontalBar)visible.width()<px(180f) || visible.height()<px(72f) else visible.width()<px(65f) || visible.height()<px(190f))
            || root.alpha < .12f || (if(settings.horizontalBar)root.width<px(180f) || root.height<px(72f) else root.width<px(76f) || root.height<px(205f))) return
        // If Samsung moved or resized the dialog again, abort instead of hiding its UI.
        val screen = IntArray(2); root.getLocationOnScreen(screen)
        // Samsung's native entrance translation can be large. Validate the
        // actual drawn view and window size, not its transient screen coordinates.
        val target=planned()
        if(installedLocked){if(!lockWindowReady(root))return}
        else if(!visibleWindow(root,target) || kotlin.math.abs(screen[0]-target.left)>px(12f) || kotlin.math.abs(screen[1]-target.top)>px(12f))return
        try {
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window?.setBackgroundBlurRadius(0)
            root.background = null
            root.foreground = null
            root.elevation = 0f
            root.translationZ = 0f
            root.outlineProvider = null
            root.clipToOutline = false
            root.setPadding(0, 0, 0, 0)
            committed = true;committedAt=SystemClock.uptimeMillis()
            window?.let{frameTiming.attach(it,settingsWorker)}
            runCatching { root.viewTreeObserver.removeOnPreDrawListener(initialPosition) }
            v.markHandedOff()
            suppressNative()
            pinWindow()
            main.removeCallbacks(readinessTimeout)
            // Never sample the native panel during the initial handoff.
            if(!captureBlocked() && !installedLocked)main.postDelayed(tick, 8L)
            else if(!installedLocked)main.postDelayed(tick,150L)
            ownDismissAfterMixer=true;refreshPostMixerDismiss()
            if(nativeExpanded){
                // Post after the first validated frame; the expanded renderer
                // uses the same tested layout/morph/capture path as long press.
                root.postOnAnimation{if(!closed && committed && !closing){openMixer(false);if(mixer==null)dialog.dismiss()}}
            }
            Log.i("iOSVolume", if(installedLocked) "Visible lock-screen capsule; no capture" else "Visible capsule confirmed; starting glass capture")
            // Single press opens the normal capsule; double tap enters edge mode.
            // Mixer opens only on an explicit hold on the capsule.
        } catch (e: Throwable) { Log.e("iOSVolume", "Handoff failed", e); close() }
    }
    fun ownsWindow(candidate:Any?):Boolean = installed && !closed && !nativeExit && window===candidate
    fun constrainAttributes(a:WindowManager.LayoutParams) {
        if(!installed || closed || nativeExit)return
        applyPlacement(a)
        if(installedLocked)return
        a.flags=a.flags and (WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_BLUR_BEHIND).inv()
        if(stableSurface || (mixer!=null && !restoringCapsule))a.flags=a.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        a.dimAmount=0f;a.setBlurBehindRadius(0);a.windowAnimations=0
        if(requestedRefresh>0f){a.preferredDisplayModeId=0;a.preferredRefreshRate=requestedRefresh}
    }
    private fun pinWindow() {
        if(nativeExit || closed)return
        val w=window ?: return
        val root=decor ?: return
        if(installedLocked){
            val a=w.attributes;val size=planned(true)
            if(a.width!=size.width() || a.height!=size.height())w.attributes=WindowManager.LayoutParams().apply{copyFrom(a);applyPlacement(this)}
            if(!committed)repairLockPosition(root,w)
            // Samsung can animate the decor after onStart. The custom capsule
            // owns the decor transform only during its verified handoff.
            if(entranceStarted || committed){
                root.translationX=0f;root.translationY=0f;root.scaleX=1f;root.scaleY=1f;root.alpha=1f
                syncLockSide(root)
            }
            return
        }
        if(stableSurface)layoutCapsule()
        // Samsung can rewrite window flags/position on state changes and during dismiss.
        // Keep the custom window in the chosen location and keep native blur disabled.
        root.translationX=0f; root.translationY=0f; root.scaleX=1f; root.scaleY=1f
        root.alpha=1f
        val now=SystemClock.uptimeMillis()
        lastPinnedAt=now
        val bounds=screenBounds()
        val target=planned()
        val a=w.attributes
        val clear=WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        val mixerFlags=WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        if(!placementMatches(a,target,bounds) || a.flags and clear != 0 || ((stableSurface || (mixer!=null && !restoringCapsule)) && (a.flags and mixerFlags)!=mixerFlags) || a.windowAnimations!=0 || a.dimAmount!=0f || a.blurBehindRadius!=0 || (requestedRefresh>0f && (a.preferredDisplayModeId!=0 || a.preferredRefreshRate!=requestedRefresh))) {
            w.attributes=WindowManager.LayoutParams().apply {
                copyFrom(a); applyPlacement(this)
                flags=flags and clear.inv(); if(stableSurface || (mixer!=null && !restoringCapsule)) flags=flags or mixerFlags; dimAmount=0f; setBlurBehindRadius(0); windowAnimations=0
                if(requestedRefresh>0f){preferredDisplayModeId=0;preferredRefreshRate=requestedRefresh}
            }
        }
        val radius=(w.call("getBackgroundBlurRadius") as? Int) ?: (w.field("mBackgroundBlurRadius") as? Int)
        if(radius!=null && radius!=0) w.setBackgroundBlurRadius(0)
    }
    private fun suppressNative() {
        val root = decor ?: return
        val v = capsule ?: return
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            if (child === v || child === mixer) continue
            if (!originals.containsKey(child)) originals[child] = NativeState(child.alpha, child.visibility)
            if (child.alpha != 0f) child.alpha = 0f
            if (child.visibility == View.VISIBLE) child.visibility = View.INVISIBLE
        }
        if (root.background != null) root.background = null
        if (root.foreground != null) root.foreground = null
        if (root.elevation != 0f) root.elevation = 0f
        if (root.translationZ != 0f) root.translationZ = 0f
        if (root.outlineProvider != null) root.outlineProvider = null
    }
    fun touch(event: android.view.MotionEvent): Boolean {
        val v = capsule ?: return false
        if (!committed || closed) return false
        if(nativeExit)return true
        if(lockTransition()){dialog.dismiss();return true}
        if(mixer==null && !mediaOnly())return false
        if(nativeExpanded && mixer==null)return true
        return try {
            val mv=mixer
            if(mv!=null) {
                if(event.actionMasked==android.view.MotionEvent.ACTION_OUTSIDE) { closeMixer(); true }
                else if(ignoreOpeningTouch && event.actionMasked!=android.view.MotionEvent.ACTION_DOWN) {
                    if(event.actionMasked==android.view.MotionEvent.ACTION_UP || event.actionMasked==android.view.MotionEvent.ACTION_CANCEL) ignoreOpeningTouch=false
                    true
                } else {
                    ignoreOpeningTouch=false
                    if(!mixerClosing) mv.handle(event)
                    true
                }
            } else {
                if(event.actionMasked==android.view.MotionEvent.ACTION_OUTSIDE){animateClose();return true}
                val local=android.view.MotionEvent.obtain(event)
                local.offsetLocation(-v.left.toFloat(),-v.top.toFloat())
                val handled=try{v.handle(local)}finally{local.recycle()}
                if(handled && mixer==null && !closed && !closing) {
                    ownDismissAfterMixer=true
                    refreshPostMixerDismiss()
                }
                handled
            }
        } catch (e: Throwable) { Log.e("iOSVolume","Touch failed",e); close(); false }
    }
    private fun reviveForKey(){
        if(!closing || !committed || closed || nativeExit)return
        closing=false
        main.removeCallbacks(finishDismiss)
        capsule?.reopen()
        ownDismissAfterMixer=true
        resetCapture()
        main.removeCallbacks(sampleVolume);main.post(sampleVolume)
        refreshPostMixerDismiss()
    }
    fun animateClose() {
        if (closing || closed) return
        if(!committed){return} // readiness fallback owns this short handoff
        if(mixer!=null){if(!mixerClosing)closeMixer();return}
        closing=true
        ownDismissAfterMixer=false
        main.removeCallbacks(postMixerDismiss);main.removeCallbacks(tick)
        capsule?.collapse()
        // The native dismiss animator must not change the root during our exit.
        main.removeCallbacks(finishDismiss);main.postDelayed(finishDismiss,if(settings.horizontalBar && !settings.portraitLandscape && capsule?.isCompact()!=true)400L else 650L)
    }
    fun close(fromStop:Boolean=false) {
        if (closed) return
        val dismissCustom=!fromStop && committed && dialog.isShowing
        // Never expose the restored native children in an active custom session.
        closed = true; pending = false; serial++; frameTiming.detach();main.removeCallbacks(captureTimeout);main.removeCallbacks(tick); main.removeCallbacks(readinessTimeout); main.removeCallbacks(prepare); main.removeCallbacks(sampleVolume)
        main.removeCallbacks(mixerTimeout); main.removeCallbacks(postMixerDismiss); main.removeCallbacks(finishDismiss);main.removeCallbacks(nativeExitTimeout)
        ownDismissAfterMixer=false
        if(dismissCustom)runCatching{dialog.dismiss()}.onFailure{Log.w("iOSVolume","Custom dismissal failed",it)}
        mixer?.dispose(); mixer?.let { decor?.removeView(it) }; mixer=null
        stopWatchingFirstDraw()
        if (observerRegistered) runCatching { dialog.context.contentResolver.unregisterContentObserver(settingsObserver) }
        observerRegistered = false; settingsSerial++
        runCatching { decor?.viewTreeObserver?.removeOnPreDrawListener(initialPosition) }
        runCatching { decor?.viewTreeObserver?.removeOnPreDrawListener(hideStock) }
        restoreGate?.let{gate->runCatching{decor?.viewTreeObserver?.removeOnPreDrawListener(gate)}}
        restoreGate=null;restoringCapsule=false
        detachTouchRegion();lastGlassFrame=null;lastBlurFrame=null
        capsule?.dispose(); capsule?.let { decor?.removeView(it) }; capsule = null
        originals.forEach { (v, state) -> v.alpha = state.alpha; v.visibility = state.visibility }; originals.clear()
        if (installed) {
            runCatching { if (installed) { window?.setBackgroundDrawable(oldBackground); decor?.background = oldBackground; decor?.foreground = oldForeground; decor?.elevation = oldElevation; decor?.translationZ = oldTranslationZ; decor?.outlineProvider = oldOutline; decor?.clipToOutline = oldClipToOutline; oldBlurRadius?.let { window?.setBackgroundBlurRadius(it) }; oldPadding?.let { decor?.setPadding(it[0],it[1],it[2],it[3]) } } }
            runCatching {
                oldBlurRadius?.let { window?.setBackgroundBlurRadius(it) }
                oldPadding?.let { decor?.setPadding(it[0],it[1],it[2],it[3]) }
                savedNativeTransform?.let { a -> decor?.let { r -> r.translationX=a[0]; r.translationY=a[1]; r.scaleX=a[2]; r.scaleY=a[3]; r.alpha=a[4] } }
                oldAttrs?.let { window?.attributes = it }
            }
            decor?.requestLayout(); decor?.invalidate()
        }
        installedBounds=null
        installed = false; committed = false; decor = null
    }
}
