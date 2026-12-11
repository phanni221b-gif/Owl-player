package `is`.xyz.mpv

/**
 * Remembers, until the app process ends, which source resolutions already stuttered with a CNN, so the
 * next video of the same size starts on Ultra instead of stuttering again for a few seconds.
 */
internal object PerformanceMemory {
    val reasons = setOf("performance_frame_drops", "gpu_time_budget")
    private val buckets = mutableSetOf<ResolutionBucket>()
    @Synchronized fun remember(bucket: ResolutionBucket) { buckets.add(bucket) }
    @Synchronized fun limited(bucket: ResolutionBucket) = bucket in buckets
    @Synchronized fun clear() = buckets.clear()
}
