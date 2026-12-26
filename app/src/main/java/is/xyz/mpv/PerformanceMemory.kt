package `is`.xyz.mpv

/** A failed automatic clock choice expires. It never restricts a shader or quality level. */
internal class PerformanceMemory(private val cooldownMs: Long = 120_000L) {
    private val failures = mutableMapOf<String, Long>()
    @Synchronized fun remember(key: String, now: Long) {
        failures.entries.removeAll { it.value <= now }
        failures[key] = now + cooldownMs
    }
    @Synchronized fun limited(key: String, now: Long) = (failures[key] ?: 0L) > now

    companion object { val clocks = PerformanceMemory() }
}
