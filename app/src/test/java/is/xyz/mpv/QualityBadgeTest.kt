package `is`.xyz.mpv

import org.junit.Assert.*
import org.junit.Test

class QualityBadgeTest {
    private fun state(requested: QualityMode? = QualityMode.AI_MAX, attempted: QualityMode? = QualityMode.AI_MAX,
        effective: QualityMode = QualityMode.ULTRA, shader: String = "awaiting_render_confirmation",
        reason: String? = null, comparing: Boolean = false) =
        QualityBadgeState(requested, attempted, effective, shader, reason, comparing)

    @Test fun onlyAConfirmedPassSaysTheModelIsRunning() {
        assertEquals("AI Max 작동 중 · 길게 눌러 비교",
            QualityBadge.text(state(effective = QualityMode.AI_MAX, shader = "loaded_and_rendered")))
        assertEquals("AI Max 확인 중…", QualityBadge.text(state()))
        assertEquals("Neural 확인 중…", QualityBadge.text(state(QualityMode.NEURAL, QualityMode.NEURAL, shader = "model_loading")))
        assertTrue(QualityBadge.comparable(state(shader = "loaded_and_rendered")))
        assertFalse(QualityBadge.comparable(state()))
        assertFalse(QualityBadge.comparable(state(attempted = QualityMode.ULTRA, shader = "loaded_and_rendered")))
    }

    @Test fun ultraFallbackIsNeverReportedAsAiSuccess() {
        val text = QualityBadge.text(state(attempted = QualityMode.ULTRA, shader = "not_requested", reason = "performance_frame_drops"))
        assertEquals("Ultra · AI 대체됨 (끊김 감지)", text)
        assertFalse(text!!.contains("작동 중"))
        assertEquals("Ultra · AI 대체됨 (HDR 영상)",
            QualityBadge.text(state(attempted = QualityMode.ULTRA, shader = "not_requested", reason = "model_validated_for_sdr_only")))
        assertEquals("Ultra · 확대 불필요 (AI Max 대기)", QualityBadge.text(state(shader = "bypassed_no_upscale")))
    }

    @Test fun compareTextOnlyWhileAConfirmedModelIsSwitchedOff() {
        assertEquals("비교 중: AI 끔 (Ultra) · 손을 떼면 AI Max",
            QualityBadge.text(state(effective = QualityMode.AI_MAX, shader = "loaded_and_rendered", comparing = true)))
        assertEquals("AI Max 확인 중…", QualityBadge.text(state(comparing = true)))
    }

    @Test fun plainTiersStayHiddenUnlessSomethingFellBack() {
        assertNull(QualityBadge.text(state(QualityMode.SHARP, QualityMode.SHARP, QualityMode.SHARP, "not_requested")))
        assertNull(QualityBadge.text(state(requested = null, attempted = null)))
        assertEquals("Balanced · 대체됨 (gpu-next 없음)", QualityBadge.text(
            state(QualityMode.ULTRA, QualityMode.BALANCED, QualityMode.BALANCED, "not_requested", "gpu_next_unavailable")))
    }

    @Test fun artCnnIsNamedOnTheBadge() {
        assertEquals("AI Max · ArtCNN 부드럽게 작동 중 · 길게 눌러 비교", QualityBadge.text(
            QualityBadgeState(QualityMode.AI_MAX, QualityMode.AI_MAX, QualityMode.AI_MAX, "loaded_and_rendered", null, false, "ArtCNN 부드럽게")))
        assertEquals("Ultra · AI 대체됨 (끊김 감지)", QualityBadge.text(
            QualityBadgeState(QualityMode.AI_MAX, QualityMode.ULTRA, QualityMode.ULTRA, "not_requested", "performance_frame_drops", false, null)))
    }

    @Test fun strictStutterReasonsAreNamed() {
        assertEquals("Ultra · AI 대체됨 (GPU 부담)", QualityBadge.text(state(attempted = QualityMode.ULTRA, shader = "not_requested", reason = "gpu_time_budget")))
        assertEquals("Ultra · AI 대체됨 (앞서 끊김 · 앱 재시작 시 다시 시도)", QualityBadge.text(
            state(attempted = QualityMode.ULTRA, shader = "not_requested", reason = "recent_performance_fallback")))
    }

    @Test fun clockRetryIsScopedAndExpires() {
        val memory = PerformanceMemory(500)
        val key = "hevc-720p60-Ultra-120Hz"
        assertFalse(memory.limited(key, 1000))
        memory.remember(key, 1000)
        assertTrue(memory.limited(key, 1499))
        assertFalse(memory.limited("hevc-720p24-Ultra-120Hz", 1100))
        assertFalse(memory.limited(key, 1500))
    }
}
