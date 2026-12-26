package `is`.xyz.mpv

import android.os.SystemClock
import android.preference.PreferenceManager
import android.view.Gravity
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Explicit, foreground-only comparison. Each run seeks to the same PTS, with a settling period. */
internal class PlaybackComparison(
    private val owner: MPVActivity,
    private val controller: QualityPlaybackController,
    private val decoders: Boolean,
    private val done: () -> Unit
) {
    private var job: Job? = null
    private var dialog: AlertDialog? = null
    private var finished = false
    private var restored = false
    private var initial = 0.0
    private var initialPause = true
    private var initialDecoder = ""
    private val monitor get() = controller.monitor
    private val pacing get() = controller.pacing
    private val prefs = PreferenceManager.getDefaultSharedPreferences(owner)
    private val key = controller.mediaKey
    private val trials = mutableListOf<DecoderPolicy.Trial>()
    private val report = mutableListOf<String>()

    fun start() {
        val position = MPVLib.getPropertyDouble("time-pos/full")
        val duration = MPVLib.getPropertyDouble("duration")
        if (position == null || !position.isFinite() || duration == null || !duration.isFinite() || duration < 15 ||
            MPVLib.getPropertyBoolean("seekable") != true || MPVLib.getPropertyDouble("speed") != 1.0 ||
            controller.isComparing || (decoders && key == null)) {
            Toast.makeText(owner, "1배속의 탐색 가능한 15초 이상 영상에서 실행하세요. 디코더 비교는 SDR 전용입니다.", Toast.LENGTH_LONG).show()
            finished = true; done(); return
        }
        initial = position
        initialPause = MPVLib.getPropertyBoolean("pause") ?: true
        initialDecoder = MPVLib.getPropertyString("hwdec") ?: "mediacodec,mediacodec-copy"
        val anchor = position.coerceIn(0.0, duration - 14.0)
        val options = if (decoders) DecoderPolicy.paths else listOf(PlaybackPolicy.AUDIO, PlaybackPolicy.DISPLAY)
        dialog = AlertDialog.Builder(owner).setMessage("재생 비교 준비 중")
            .setNegativeButton("중지하고 복원") { _, _ -> cancel() }
            .setOnCancelListener { cancel() }.show().also {
                it.window?.setGravity(Gravity.BOTTOM)
                it.window?.setDimAmount(0f)
            }
        controller.trialRunning = true
        job = owner.lifecycleScope.launch {
            for ((i, option) in options.withIndex()) {
                if (finished || OwlSession.ending) return@launch
                val label = if (decoders) PlaybackPolicy.decoderLabel(option)
                    else if (option == PlaybackPolicy.AUDIO) "오디오" else "화면"
                dialog?.setMessage("$label · ${i+1}/${options.size} · 같은 장면 준비 중")
                MPVLib.setPropertyBoolean("pause", true)
                if (decoders) MPVLib.setPropertyString("hwdec", option) else pacing.trial = option
                val previous = monitor.restarts
                MPVLib.command(arrayOf("seek", anchor.toString(), "absolute+exact"))
                MPVLib.setPropertyBoolean("pause", false)
                val ready = withTimeoutOrNull(4500L) {
                    while (monitor.restarts == previous) delay(60)
                    true
                }
                if (ready == null) { report += "$label · 탐색 시간 초과"; continue }
                delay(1100)
                val path = MPVLib.getPropertyString("hwdec-current") ?: "no"
                val quality = controller.qualityDescription
                if (decoders && path != option) { report += "$label · 지원되지 않음"; continue }
                if (!decoders && option == PlaybackPolicy.DISPLAY &&
                    MPVLib.getPropertyBoolean("display-sync-active") != true) {
                    report += "화면 동기화 비활성"; continue
                }
                val before = PlaybackMonitor.counts()
                val cache = monitor.cacheTime
                val since = SystemClock.elapsedRealtime()
                val restarts = monitor.restarts
                for (second in 0 until 10) {
                    dialog?.setMessage("$label · ${i+1}/${options.size} · ${10-second}초 남음\n화질 설정 유지")
                    delay((since + (second + 1)*1000 - SystemClock.elapsedRealtime()).coerceAtLeast(1))
                }
                if (controller.qualityDescription != quality || monitor.restarts != restarts ||
                    (decoders && controller.mediaKey != key) || monitor.caching ||
                    MPVLib.getPropertyDouble("speed") != 1.0 ||
                    path != (MPVLib.getPropertyString("hwdec-current") ?: "no") || monitor.paused) {
                    report += "$label · 재생 조건 변경으로 제외"; continue
                }
                val diff = PlaybackMonitor.counts().delta(before)
                val stalled = monitor.cacheTime - cache
                report += "$label · ${diff.summary()} · 버퍼링 ${stalled}ms"
                if (decoders) trials += DecoderPolicy.Trial(path, diff, stalled)
            }
            if (finished) return@launch
            restore(false)
            dialog?.dismiss()
            val builder = AlertDialog.Builder(owner).setTitle("같은 장면 비교 결과")
                .setMessage(report.joinToString("\n") + "\n\n측정 전 위치와 설정으로 복원했습니다.")
                .setPositiveButton("닫기", null)
            val best = DecoderPolicy.recommend(trials)
            if (best != null && key != null && prefs.getString(ApvSettingsActivity.KEY_DECODER_MODE, "auto") == "auto") {
                builder.setNeutralButton("같은 형식에서 ${PlaybackPolicy.decoderLabel(best)} 우선") { _, _ ->
                    prefs.edit().putString(key, best).apply()
                }
            }
            dialog = builder.setOnDismissListener { finish() }.show()
        }
    }
    private fun restore(changedSource: Boolean) {
        if (restored || OwlSession.ending) return
        restored = true
        controller.trialRunning = false
        pacing.trial = null
        if (decoders) MPVLib.setPropertyString("hwdec", initialDecoder)
        if (!changedSource) {
            MPVLib.setPropertyBoolean("pause", true)
            MPVLib.command(arrayOf("seek", initial.toString(), "absolute+exact"))
            MPVLib.setPropertyBoolean("pause", initialPause)
        }
    }
    private fun finish() {
        if (finished) return
        finished = true
        done()
    }
    fun cancel(changedSource: Boolean = false) {
        if (finished) return
        job?.cancel()
        restore(changedSource)
        if (changedSource) finished = true
        dialog?.dismiss()
        if (!changedSource) finish()
    }
}
