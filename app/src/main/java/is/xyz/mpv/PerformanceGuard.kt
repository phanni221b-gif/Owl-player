package `is`.xyz.mpv

/** A warning is telemetry only. It never changes the selected quality or decoder. */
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
    private var started = false
    val lostInWindow: Long get() = recent.sum()
    var reason = "performance_frame_drops"; private set

    fun reset() {
        last = null
        grace = graceSamples
        recent.clear()
        slow = 0
        started = false
    }

    /** A missing counter invalidates its delta, never an independent GPU observation. */
    fun sample(lostTotal: Long?, paused: Boolean, gpuNs: Long? = null, fps: Double? = null): Boolean {
        if (paused) { reset(); return false }
        val previous = last
        if (previous != null && lostTotal != null && lostTotal < previous) reset()
        last = lostTotal
        if (!started) { started = true; return false }
        if (grace > 0) { grace--; return false }
        val lost = if (lostTotal != null && previous != null) lostTotal - previous else 0L
        recent.addLast(lost)
        while (recent.size > windowSeconds) recent.removeFirst()
        slow = if (gpuNs != null && gpuNs > 0 && fps != null && fps.isFinite() && fps > 0 &&
            gpuNs > 1e9 / fps * gpuBudget) slow + 1 else 0
        if (lost >= burstFrames || recent.count { it > 0 } >= hitchSeconds) {
            reason = "performance_frame_drops"; return true
        }
        if (slow >= slowSamples) { reason = "gpu_time_budget"; return true }
        return false
    }
}
