package `is`.xyz.mpv

/**
 * What the player shows on screen about upscaling. Built only from the controller's own state, so the
 * badge can never say "AI Max 작동 중" unless the matching CNN pass was confirmed (shader=loaded_and_rendered).
 */
internal data class QualityBadgeState(
    val requested: QualityMode?,
    val attempted: QualityMode?,
    val effective: QualityMode,
    val shaderStatus: String,
    val lastFallbackReason: String?,
    val comparing: Boolean = false,
    /** Non-default AI Max model (e.g. "ArtCNN 부드럽게"); null for FSRCNNX. */
    val modelName: String? = null
)

internal object QualityBadge {
    const val COMPARE_HINT = "길게 눌러 비교"

    /** True only while a Neural/AI Max model is confirmed running, so turning it off is a true A/B against Ultra. */
    fun comparable(state: QualityBadgeState) =
        state.attempted?.neural == true && state.shaderStatus == "loaded_and_rendered"

    /** Null hides the badge: no AI tier was requested for this source and nothing fell back. */
    fun text(state: QualityBadgeState): String? {
        val requested = state.requested ?: return null
        val attempted = state.attempted
        val name = attempted?.let { if (it == QualityMode.AI_MAX && state.modelName != null) it.label + " · " + state.modelName else it.label }
        if (state.comparing && attempted != null && comparable(state)) return "비교 중: AI 끔 (Ultra) · 손을 떼면 " + name
        if (!requested.neural && state.lastFallbackReason == null) return null
        if (attempted?.neural == true) {
            when (state.shaderStatus) {
                "loaded_and_rendered" -> return name + " 작동 중 · " + COMPARE_HINT
                "model_loading", "awaiting_render_confirmation" -> return name + " 확인 중…"
                "bypassed_no_upscale" -> return "Ultra · 확대 불필요 (" + name + " 대기)"
                "awaiting_output_geometry" -> return "Ultra · 화면 크기 확인 중"
            }
        }
        val reason = state.lastFallbackReason?.let { " (" + reasonLabel(it) + ")" }.orEmpty()
        if (state.shaderStatus == "source_metadata_unavailable") return state.effective.label + " · 영상 정보 없음"
        return state.effective.label + (if (requested.neural) " · AI 대체됨" else " · 대체됨") + reason
    }

    fun reasonLabel(code: String): String = when {
        code == "performance_frame_drops" -> "끊김 감지"
        code == "gpu_time_budget" -> "GPU 부담"
        code == "recent_performance_fallback" -> "앞서 끊김 · 앱 재시작 시 다시 시도"
        code == "model_validated_for_sdr_only" -> "HDR 영상"
        code == "source_transfer_unavailable" -> "색 정보 불명"
        code == "source_dimensions_unavailable" -> "해상도 불명"
        code == "gpu_next_unavailable" -> "gpu-next 없음"
        code == "shader_render_confirmation_failed" -> "렌더 확인 실패"
        code == "model_integrity_or_install_failed" -> "모델 파일 오류"
        code == "thermal_policy" -> "발열"
        code == "battery_saver_policy" -> "절전 모드"
        code == "fps_policy" -> "고프레임"
        code.startsWith("option_rejected") || code == "shader_option_rejected" -> "옵션 거부"
        else -> "셰이더 오류"
    }
}
