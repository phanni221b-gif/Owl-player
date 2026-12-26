package `is`.xyz.mpv

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import java.util.Locale

internal data class DropCounts(val output: Long?, val decoder: Long?, val delayed: Long?) {
    fun delta(previous: DropCounts): DropCounts {
        fun diff(now: Long?, old: Long?) = if (now == null || old == null || now < old) null else now - old
        return DropCounts(diff(output, previous.output), diff(decoder, previous.decoder), diff(delayed, previous.delayed))
    }
    fun summary() = "출력 ${output ?: "–"} · 디코더 ${decoder ?: "–"} · 지연 ${delayed ?: "–"}"
}

/** One low-frequency sampler for all renderers. No per-frame JNI calls or synchronous pass queries. */
internal class PlaybackMonitor(context: Context, private val pacing: FramePacing) {
    private val power = context.getSystemService(PowerManager::class.java)
    private val output = PerformanceGuard()
    private val decoder = PerformanceGuard()
    private val delayed = PerformanceGuard()
    private var lastAt = 0L
    private var lastDecoder: String? = null
    private var cacheSince = 0L
    private var cacheMs = 0L
    var restarts = 0L; private set
    private var start = 0L
    private var seek = 0L
    private var startedMs: Long? = null
    private var soughtMs: Long? = null
    private var lastWarning = ""
    private var warningUntil = 0L
    var line = ""; private set
    var details = ""; private set
    var onInfo: ((String) -> Unit)? = null
    private var decoderChange = ""
    var paused = false
    var caching = false; private set
    val hot get() = Build.VERSION.SDK_INT >= 29 && power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE
    val deferPrefetch get() = hot || power.isPowerSaveMode || caching || paused
    val cacheTime get() = cacheMs + if (caching) SystemClock.elapsedRealtime() - cacheSince else 0L

    fun reset() {
        output.reset(); decoder.reset(); delayed.reset()
        lastWarning = ""; warningUntil = 0L; lastAt = 0L
        RendererInspection.reset()
    }
    fun begin() {
        reset()
        line = ""; details = ""; onInfo?.invoke("")
        caching = false; cacheMs = 0; lastDecoder = null; decoderChange = ""
        start = SystemClock.elapsedRealtime(); seek = 0; startedMs = null; soughtMs = null
    }
    fun seek() { seek = SystemClock.elapsedRealtime(); reset() }
    fun restart() {
        restarts++
        val now = SystemClock.elapsedRealtime()
        if (start > 0) { startedMs = now - start; start = 0 }
        if (seek > 0) { soughtMs = now - seek; seek = 0 }
        reset()
    }
    fun cache(on: Boolean) {
        if (on == caching) return
        if (on) cacheSince = SystemClock.elapsedRealtime() else cacheMs = cacheTime
        caching = on; reset()
    }
    fun tick(source: SourceVideo, quality: String, comparing: Boolean, gpuNext: Boolean,
             decoderPath: String?, diagnostics: Boolean, speed: Double) {
        val now = SystemClock.elapsedRealtime()
        if (lastAt > 0 && now - lastAt > 1800) reset()
        lastAt = now
        val path = decoderPath ?: "no"
        val label = PlaybackPolicy.decoderLabel(path)
        if (path != lastDecoder) {
            reset()
            if (lastDecoder != null && !comparing) decoderChange = " · ${PlaybackPolicy.decoderLabel(lastDecoder)} → $label"
            lastDecoder = path
        }
        val drops = counts()
        val gpu = if (gpuNext && !paused && !comparing && !caching) {
            val timing = RendererInspection.consumeTiming()?.let { RenderPassSummary.parse(it)?.averageNs }
            RendererInspection.request()
            timing?.takeIf { it > 0 }
        } else null
        val ignore = paused || comparing || caching || seek != 0L || start != 0L
        val fps = source.fps?.times(speed)
        val outWarn = output.sample(drops.output, ignore, gpu, fps)
        val decWarn = decoder.sample(drops.decoder, ignore)
        val lateWarn = delayed.sample(drops.delayed, ignore)
        if (!ignore) {
            pacing.observe(MPVLib.getPropertyDouble("estimated-vf-fps"),
                outWarn && output.reason == "performance_frame_drops" && !decWarn)
        }
        val thermal = hot
        val warning = when {
            caching -> "버퍼링"
            decWarn -> "디코딩 지연"
            outWarn && output.reason == "gpu_time_budget" -> "GPU 부담"
            outWarn -> "출력 드롭"
            lateWarn -> "화면 표시 지연"
            thermal -> "발열"
            else -> ""
        }
        if (warning.isNotEmpty()) { lastWarning = warning; warningUntil = now + 3500L }
        val status = if (now < warningUntil) " · $lastWarning" else ""
        val rate = source.fps?.let { String.format(Locale.US, "%.2f", it).trimEnd('0').trimEnd('.') } ?: "–"
        line = "$rate fps · ${kotlin.math.round(pacing.hz).toInt()} Hz · $label · $quality · 드롭 ${drops.output ?: "–"}$status"
        val gpuText = gpu?.let { String.format(Locale.US, "%.2f ms", it / 1e6) } ?: "–"
        details = "${source.width}×${source.height} · ${source.codec} · $line$decoderChange\n${drops.summary()}\n" +
            "동기화 ${pacing.sync} · GPU $gpuText · 버퍼링 ${cacheTime}ms\n" +
            "재생 시작 ${startedMs ?: "–"}ms · 최근 탐색 ${soughtMs ?: "–"}ms"
        onInfo?.invoke(line)
        if (diagnostics) {
            val extra = listOf("estimated-vf-fps", "avsync", "total-avsync-change", "demuxer-cache-duration",
                "mistimed-frame-count", "vsync-ratio").joinToString(", ") { "$it=${MPVLib.getPropertyDouble(it) ?: "n/a"}" }
            OwlDiagnostics.playbackSample("t=$now ms, Display=${pacing.hz} Hz, $extra, " +
                "frame-drop-count=${drops.output}, decoder-frame-drop-count=${drops.decoder}, vo-delayed-frame-count=${drops.delayed}, " +
                "current-vo=${MPVLib.getPropertyString("current-vo")}, hwdec-current=$path, paused-for-cache=$caching, " +
                "display-sync-active=${MPVLib.getPropertyBoolean("display-sync-active")}, video-sync=${pacing.sync}, " +
                "thermal=$thermal, cache-ms=$cacheTime, startup-ms=$startedMs, seek-ms=$soughtMs, warning=$warning, " +
                "renderer-pass-summary=${RendererInspection.latest() ?: "n/a"}")
        }
    }
    companion object {
        fun counts() = DropCounts(count("frame-drop-count"), count("decoder-frame-drop-count"), count("vo-delayed-frame-count"))
        private fun count(key: String) = MPVLib.getPropertyInt(key)?.toLong()?.takeIf { it >= 0 }
    }
}
