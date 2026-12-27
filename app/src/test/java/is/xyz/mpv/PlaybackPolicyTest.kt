package `is`.xyz.mpv

import org.junit.Assert.*
import org.junit.Test

class PlaybackPolicyTest {
    @Test fun preservesFilmRatesAndAvoidsIncompatibleClocks() {
        assertEquals(23.976f, PlaybackPolicy.rate(23.976, 1.0, true), 0.0001f)
        assertTrue(PlaybackPolicy.aligned(23.976f,120f))
        assertTrue(PlaybackPolicy.aligned(29.97f,60f))
        assertEquals("audio", PlaybackPolicy.sync("auto", 60f, 60f, "audio"))
        assertEquals("display-resample", PlaybackPolicy.sync("auto", 60f, 120f, "audio"))
        assertFalse(PlaybackPolicy.aligned(24f,60f))
        assertFalse(PlaybackPolicy.aligned(25f,120f))
        assertFalse(PlaybackPolicy.aligned(60f,30f))
        assertEquals("audio", PlaybackPolicy.sync("auto", 25f, 60f, "audio"))
        assertEquals("display-resample", PlaybackPolicy.sync("auto", 30f, 60f, "audio"))
        assertEquals("display-vdrop", PlaybackPolicy.sync("auto", 30f, 60f, "display-vdrop"))
        assertEquals("audio", PlaybackPolicy.sync("audio", 30f, 60f, "audio"))
    }
    @Test fun fixedPanelNeverRequestsAThrottledAppRate() {
        assertFalse(PlaybackPolicy.matchable(30f, listOf(60f)))
        assertFalse(PlaybackPolicy.matchable(30f, listOf(60f, 60f)))
        assertFalse(PlaybackPolicy.matchable(25f, listOf(60f, 120f)))
        assertTrue(PlaybackPolicy.matchable(23.976f, listOf(60f, 120f)))
        assertTrue(PlaybackPolicy.matchable(25f, listOf(50f, 60f)))
        assertEquals("audio", PlaybackPolicy.sync("auto", 0f, 60f, "audio"))
        assertEquals("display-resample", PlaybackPolicy.sync("display-resample", 0f, 60f, "audio"))
    }

    @Test fun speedAndWindowChangesReleaseTheHint() {
        assertEquals(60f, PlaybackPolicy.rate(30.0,2.0,true))
        assertEquals(0f, PlaybackPolicy.rate(30.0,1.0,false))
        for (v in listOf(Double.NaN, -1.0, 0.0, null, Double.POSITIVE_INFINITY)) {
            assertEquals(0f, PlaybackPolicy.rate(v,1.0,true))
        }
    }
    @Test fun scrubHasBoundedPreviewsAndOneAccurateRelease() {
        val tracker = SeekPreview()
        val previews = (0..999).count { tracker.move(it/100.0,it.toLong()) }
        assertEquals(9, previews)
        assertEquals(9.99, tracker.finish()!!, 1e-6)
        assertNull(tracker.finish())
        assertTrue(tracker.move(2.0,1001))
        tracker.clear()
        assertNull(tracker.finish())
    }
    @Test fun resetDoesNotCarryOldDropsToNewWindow() {
        val guard = PerformanceGuard()
        for (n in listOf(100L,100L,100L,101L,0L,1L,2L,3L)) assertFalse(guard.sample(n,false))
        assertTrue(guard.sample(4,false))
    }
    @Test fun missingGpuBreaksTheOverBudgetStreak() {
        val guard = PerformanceGuard()
        repeat(3) { guard.sample(0L,false) }
        repeat(2) { assertFalse(guard.sample(0L,false,25000000L,30.0)) }
        repeat(5) { assertFalse(guard.sample(0L,false,null,30.0)) }
        assertFalse(guard.sample(0L,false,25000000L,30.0))
    }
    @Test fun gpuDoesNotRequireDropCounters() {
        val guard = PerformanceGuard()
        repeat(5) { assertFalse(guard.sample(null,false,50000000L,60.0)) }
        assertTrue(guard.sample(null,false,50000000L,60.0))
        assertEquals("gpu_time_budget",guard.reason)
        assertFalse(guard.sample(0L,true,50000000L,60.0))
    }
    @Test fun neverCountsTheSameGpuReplyTwice() {
        val requests = RendererRequests()
        requests.complete(requests.request()!!,"fresh")
        assertEquals("fresh",requests.consumeTiming())
        assertNull(requests.consumeTiming())
        assertEquals("fresh",requests.latest())
        requests.reset()
        assertNull(requests.consumeTiming())
    }
    @Test fun workloadIsScopedAndOnlyMeasuredWinsAreOffered() {
        val media = SourceVideo(1280,720,24.0,false,"h264")
        fun key(s: SourceVideo) = DecoderPolicy.key(s,QualityMode.ULTRA,"a")
        assertNotEquals(key(media),key(media.copy(fps=60.0)))
        assertNotEquals(key(media),key(media.copy(codec="hevc")))
        assertNotEquals(key(media),key(media.copy(codec="av1")))
        assertNull(key(media.copy(hdr=true)))
        fun trial(path:String,drops:Long,stalled:Long=0L) = DecoderPolicy.Trial(path,DropCounts(drops,0,30),stalled)
        val direct = trial("mediacodec",4)
        assertNull(DecoderPolicy.recommend(listOf(direct,trial("no",3))))
        assertNull(DecoderPolicy.recommend(listOf(direct,trial("no",0,10))))
        assertEquals("mediacodec-copy",DecoderPolicy.recommend(listOf(direct,trial("mediacodec-copy",0))))
    }
    @Test fun noDowngradeAfterSustainedStutter() {
        val q = QualityConfiguration(QualityMode.ULTRA,aiMax=setOf(ResolutionBucket.HD))
        val video = SourceVideo(1280,720,60.0,false,"hevc")
        val guard = PerformanceGuard()
        repeat(5){guard.sample(it*10L,false)}
        assertTrue(guard.sample(60L,false))
        assertEquals(QualityMode.AI_MAX,q.candidates(video).first())
        assertEquals(QualityOptions.forMode(QualityMode.ULTRA),QualityOptions.forMode(QualityMode.AI_MAX))
    }
    @Test fun dropResetsAreNotNegativeAndMissingCountersStayUnknown() {
        assertEquals(DropCounts(null,3,null),DropCounts(0,4,null).delta(DropCounts(5,1,0)))
    }
}
