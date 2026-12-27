package `is`.xyz.mpv

import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.preference.PreferenceManager
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView

/** Owned by one mpv instance. The system chooses a seamless mode at the existing resolution. */
internal class FramePacing(private val view: SurfaceView) :
    SurfaceHolder.Callback, DisplayManager.DisplayListener {
    private val displays = view.context.getSystemService(DisplayManager::class.java)
    private val prefs = PreferenceManager.getDefaultSharedPreferences(view.context)
    private val main = Handler(Looper.getMainLooper())
    private val original = MPVLib.getPropertyString("video-sync") ?: PlaybackPolicy.AUDIO
    private var active = false
    private var closed = false
    private var speed = 1.0
    private var paused = false
    private var sourceFps: Double? = null
    private var workload: String? = null
    private var fallbackKey: String? = null
    private var mismatches = 0
    private var unstable = false
    private var requested = 0f
    private var inPip = false
    private var lastOverride = view.display?.mode?.refreshRate ?: 0f
    var hz = view.display?.refreshRate ?: lastOverride; private set
    var sync = original; private set
    var trial: String? = null
        set(value) { field = value; update() }
    private var match = prefs.getBoolean(PlaybackPolicy.MATCH, true)
    private var choice = prefs.getString(PlaybackPolicy.SYNC, PlaybackPolicy.AUTO)!!
    private val delayedPause = Runnable { if (!closed && paused) hint(0f) }

    init { view.holder.addCallback(this) }

    fun source(fps: Double?, profile: String? = null) {
        workload = profile
        fallbackKey = null
        mismatches = 0
        unstable = false
        sourceFps = fps
        speed = if (fps == null) 1.0 else MPVLib.getPropertyDouble("speed") ?: 1.0
        update()
    }
    private fun key() = workload?.let { "$it:$speed:$hz:${view.width}x${view.height}" }

    fun observe(estimated: Double?, repeatedDrops: Boolean) {
        if (trial != null || paused || unstable || inPip) return
        val nominal = sourceFps ?: return
        mismatches = if (estimated != null && estimated > 0 && kotlin.math.abs(estimated / nominal - 1) > 0.025)
            mismatches + 1 else 0
        if (mismatches >= 3) {
            unstable = true
            update()
        } else if (repeatedDrops && choice == PlaybackPolicy.AUTO && sync == PlaybackPolicy.DISPLAY &&
            original == PlaybackPolicy.AUDIO) {
            fallbackKey = key() ?: return
            PerformanceMemory.clocks.remember(fallbackKey!!, android.os.SystemClock.elapsedRealtime())
            update()
        }
    }
    fun settings() {
        match = prefs.getBoolean(PlaybackPolicy.MATCH, true)
        choice = prefs.getString(PlaybackPolicy.SYNC, PlaybackPolicy.AUTO)!!
        update()
    }
    fun playSpeed(value: Double) { speed = value; update() }
    fun pause(value: Boolean) {
        paused = value
        main.removeCallbacks(delayedPause)
        if (paused) main.postDelayed(delayedPause, 750L) else update()
    }
    fun pip(value: Boolean) { inPip = value; update() }
    fun start() {
        if (closed || active) return
        active = true
        displays.registerDisplayListener(this, main)
        settings()
    }
    fun stop() {
        if (active) displays.unregisterDisplayListener(this)
        active = false
        main.removeCallbacks(delayedPause)
        hint(0f)
    }
    fun close() {
        stop()
        closed = true
        view.holder.removeCallback(this)
    }
    private fun hint(rate: Float) {
        if (Build.VERSION.SDK_INT < 30 || requested == rate || !view.holder.surface.isValid) return
        val surface = view.holder.surface
        val compatibility = if (rate > 0f) Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE else Surface.FRAME_RATE_COMPATIBILITY_DEFAULT
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                surface.setFrameRate(rate, compatibility, Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS)
            } else surface.setFrameRate(rate, compatibility)
            requested = rate
        } catch (_: IllegalStateException) { requested = 0f }
          catch (_: IllegalArgumentException) { requested = 0f }
    }
    fun update() {
        if (!active || closed || OwlSession.ending) return
        val display = view.display ?: return
        val actual = display.refreshRate
        if (actual.isFinite() && actual > 0f) hz = actual
        if (hz > 0 && lastOverride != hz) {
            MPVLib.setPropertyDouble("display-fps-override", hz.toDouble())
            lastOverride = hz
        }
        val rate = PlaybackPolicy.rate(sourceFps, speed, !inPip && !unstable)
        val mode = display.mode
        val supported = display.supportedModes.filter {
            it.physicalWidth == mode.physicalWidth && it.physicalHeight == mode.physicalHeight
        }.map { it.refreshRate }
        val canMatch = match && PlaybackPolicy.matchable(rate, supported)
        hint(if (!paused && canMatch) rate else 0f)
        val limited = key()?.let { it == fallbackKey ||
            PerformanceMemory.clocks.limited(it, android.os.SystemClock.elapsedRealtime()) } == true
        val desired = PlaybackPolicy.sync(trial ?: choice, if (limited || !canMatch) 0f else rate, hz, original)
        if (sync != desired) {
            MPVLib.setPropertyString("video-sync", desired)
            sync = MPVLib.getPropertyString("video-sync") ?: original
        }
    }
    override fun onDisplayChanged(id: Int) { if (view.display?.displayId == id) update() }
    override fun onDisplayAdded(id: Int) {}
    override fun onDisplayRemoved(id: Int) {}
    override fun surfaceCreated(holder: SurfaceHolder) { requested = 0f; update() }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) = update()
    override fun surfaceDestroyed(holder: SurfaceHolder) { hint(0f); requested = 0f }
}
