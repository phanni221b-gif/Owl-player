package `is`.xyz.mpv

import org.junit.Assert.*
import org.junit.Test

class PerformanceGuardTest {
    /** Feeds per-second lost-frame deltas after a baseline sample; returns the second that triggered. */
    private fun run(guard: PerformanceGuard, deltas: List<Long>, start: Long = 0): Int? {
        var total = start
        assertFalse(guard.sample(total, false))
        deltas.forEachIndexed { i, d -> total += d; if (guard.sample(total, false)) return i }
        return null
    }

    @Test fun smoothPlaybackNeverDowngrades() {
        assertNull(run(PerformanceGuard(), List(120) { 0L }))
        // One isolated dropped frame every 11 s stays below "2 hitches in 10 s".
        assertNull(run(PerformanceGuard(), List(120) { if (it % 11 == 5) 1L else 0L }))
    }

    @Test fun twoShortHitchesWithinTenSecondsDowngrade() {
        // 2 grace seconds, then single-frame hitches at index 3 and 9 -> triggers on index 9.
        assertEquals(9, run(PerformanceGuard(), listOf(0L, 0L, 0L, 1L, 0L, 0L, 0L, 0L, 0L, 1L, 0L)))
        assertEquals("performance_frame_drops", PerformanceGuard().reason)
    }

    @Test fun oneBurstDowngradesImmediately() {
        assertEquals(2, run(PerformanceGuard(), listOf(0L, 0L, 3L, 0L)))
    }

    @Test fun graceIgnoresTheSeekOrRestartHitch() {
        assertNull(run(PerformanceGuard(), listOf(30L, 5L, 0L, 0L, 0L, 0L)))
    }

    @Test fun sustainedGpuOverBudgetDowngradesEvenWithoutDrops() {
        val guard = PerformanceGuard()
        assertFalse(guard.sample(0, false))
        repeat(2) { assertFalse(guard.sample(0, false, 30_000_000, 30.0)) } // grace
        assertFalse(guard.sample(0, false, 25_000_000, 30.0)) // 75% of 33.3 ms
        assertFalse(guard.sample(0, false, 25_000_000, 30.0))
        assertTrue(guard.sample(0, false, 25_000_000, 30.0))
        assertEquals("gpu_time_budget", guard.reason)
    }

    @Test fun gpuUnderBudgetOrWithoutTimerDataIsIgnored() {
        val guard = PerformanceGuard()
        assertFalse(guard.sample(0, false))
        repeat(30) { assertFalse(guard.sample(0, false, 10_000_000, 30.0)) }
        repeat(30) { assertFalse(guard.sample(0, false, 0, 30.0)) }
        repeat(30) { assertFalse(guard.sample(0, false, 90_000_000, null)) }
    }

    @Test fun pauseAndCounterResetRestartTheGrace() {
        val guard = PerformanceGuard()
        assertFalse(guard.sample(0, false))
        repeat(2) { assertFalse(guard.sample(0, false)) } // grace consumed
        assertFalse(guard.sample(1, false)) // first hitch
        assertFalse(guard.sample(1, true)) // paused: window cleared
        assertFalse(guard.sample(1, false)) // new baseline
        assertFalse(guard.sample(2, false)); assertFalse(guard.sample(3, false)) // new grace
        guard.reset()
        assertFalse(guard.sample(5, false)) // baseline only
        assertFalse(guard.sample(null, false))
    }
}
