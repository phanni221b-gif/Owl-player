package `is`.xyz.mpv

/**
 * Detects frame loss while a Neural/AI Max model is confirmed running, so the controller can drop to
 * Ultra instead of leaving playback stuttering.
 *
 * Fed once per second with mpv's cumulative frame-drop-count + vo-delayed-frame-count, and optionally the
 * GPU render time of one frame. Strict on purpose (0.6.1-diagnostic.20, owner's choice): short 1-frame
 * hitches count. It downgrades when, after [graceSamples] seconds following a (re)start, seek or compare:
 *  - [hitchSeconds] seconds within the last [windowSeconds] lost at least one frame, or
 *  - one second lost [burstFrames] frames or more, or
 *  - [slowSamples] consecutive GPU samples used more than [gpuBudget] of the source frame interval.
 * Paused time and counter resets restart the grace.
 */
internal class PerformanceGuard(
    private val windowSeconds: Int = 10,
    private val hitchSeconds: Int = 2,
    private val burstFrames: Long = 3,
    private val graceSamples: Int = 2,
    private val gpuBudget: Double = 0.6,
    private val slowSamples: Int = 3
) {
    private var last: Long? = null
    private var grace = graceSamples
    private val recent = ArrayDeque<Long>()
    private var slow = 0

    /** Frames lost in the current window, for diagnostics. */
    val lostInWindow: Long get() = recent.sum()
    /** Why the last [sample] returned true. */
    var reason: String = "performance_frame_drops"; private set

    fun reset() {
        last = null
        grace = graceSamples
        recent.clear()
        slow = 0
    }

    /**
     * [lostTotal] is null when mpv has no value yet. [gpuNs] is one frame's summed render-pass time, or
     * null/0 when the driver gives no timer data; [fps] is the source frame rate. Returns true to downgrade.
     */
    fun sample(lostTotal: Long?, paused: Boolean, gpuNs: Long? = null, fps: Double? = null): Boolean {
        if (lostTotal == null || paused) { reset(); return false }
        val previous = last
        last = lostTotal
        if (previous == null || lostTotal < previous) return false
        if (grace > 0) { grace--; return false }
        val lost = lostTotal - previous
        recent.addLast(lost)
        while (recent.size > windowSeconds) recent.removeFirst()
        if (lost >= burstFrames || recent.count { it > 0 } >= hitchSeconds) {
            reason = "performance_frame_drops"; return true
        }
        val interval = fps?.takeIf { it > 0 && it.isFinite() }?.let { 1e9 / it }
        if (gpuNs != null && gpuNs > 0 && interval != null) {
            slow = if (gpuNs > interval * gpuBudget) slow + 1 else 0
            if (slow >= slowSamples) { reason = "gpu_time_budget"; return true }
        }
        return false
    }
}
