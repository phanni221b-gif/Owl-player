package `is`.xyz.mpv

import kotlin.math.abs
import kotlin.math.roundToInt

internal object PlaybackPolicy {
    const val MATCH = "owl_match_fps"
    const val STATS = "owl_live_stats"
    const val SYNC = "owl_frame_sync"
    const val AUTO = "auto"
    const val DISPLAY = "display-resample"
    const val AUDIO = "audio"

    // Preserve fractional rates. A hint is advisory and never changes the resolution.
    fun rate(fps: Double?, speed: Double, playing: Boolean): Float {
        if (!playing || fps == null || fps !in 1.0..240.0 || speed !in 0.1..10.0) return 0f
        return (fps * speed).takeIf { it in 1.0..240.0 }?.toFloat() ?: 0f
    }

    fun aligned(rate: Float, hz: Float): Boolean {
        if (rate !in 1f..240f || hz !in 1f..1000f) return false
        val multiple = (hz / rate).roundToInt()
        return multiple >= 1 && abs(hz - rate * multiple) / hz < 0.002f
    }

    // A hint on a fixed panel can cap app rendering without changing the physical mode.
    // Offer automatic clock changes only when the display has a matching alternative.
    fun matchable(rate: Float, supported: List<Float>): Boolean {
        if (rate <= 0f) return false
        val first = supported.firstOrNull() ?: return false
        return supported.any { abs(it - first) > 0.01f } && supported.any { aligned(rate, it) }
    }

    fun sync(choice: String, rate: Float, hz: Float, original: String): String = when (choice) {
        DISPLAY, AUDIO -> choice
        else -> if (original == AUDIO && aligned(rate, hz) && hz / rate > 1.5f) DISPLAY else original
    }

    fun decoderLabel(path: String?) = when (path) {
        "mediacodec" -> "HW+"
        "mediacodec-copy" -> "HW"
        "no" -> "SW"
        else -> "—"
    }
}

/** Scrubbing sends at most one preview per interval. The release is always precise. */
internal class SeekPreview(private val intervalMs: Long = 120) {
    private var last = -intervalMs
    private var target: Double? = null
    fun move(seconds: Double, now: Long): Boolean {
        if (!seconds.isFinite() || seconds < 0) return false
        val changed = target != seconds
        target = seconds
        if (!changed || now - last < intervalMs) return false
        last = now
        return true
    }
    fun finish(): Double? = target.also { clear() }
    fun clear() { target = null; last = -intervalMs }
}
