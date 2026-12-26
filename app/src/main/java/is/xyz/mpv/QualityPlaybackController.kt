package `is`.xyz.mpv

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.preference.PreferenceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** One metadata decision per source, bounded render confirmation, and event-driven failure downgrade. */
internal class QualityPlaybackController(context: Context, val pacing: FramePacing,
    private val playlistSizes: List<Pair<Int, Int>>, private val selectRenderer: (String) -> Unit) : MPVLib.EventObserver, MPVLib.LogObserver {
    private val app = context.applicationContext
    private val prefs = PreferenceManager.getDefaultSharedPreferences(app)
    private var configuration = QualityPreferences.read(app)
    private var managedQuality = configuration.needsGpuNext
    private var preferredGpuNext = configuration.needsGpuNext || prefs.getBoolean("gpu_next", false)
    private var rendererTransitionUntil = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var metadataJob: Job? = null
    private var confirmation: Job? = null
    val monitor = PlaybackMonitor(app, pacing)
    private var sampling: Job? = null
    private var warmup: Job? = null
    private var speed = 1.0
    private var playingScreen = false
    private var gpuNext = false
    private var currentDecoder: String? = null
    val isComparing get() = comparing
    private var activated = false
    private var prefetch = false
    private var appliedOptions: Map<String, String>? = null
    var trialRunning = false
    var manualDecoder = false
    private var usingProfile = false
    var onSourceChanged: (() -> Unit)? = null
    val mediaKey get() = source?.let { DecoderPolicy.key(it, attempted ?: effective, configuration.aiMaxModel) }
    val qualityDescription get() = buildString {
        append("요청 ").append(fallback?.candidates?.firstOrNull()?.label ?: configuration.base.label)
        if (usingProfile && !manualDecoder) append(" · 디코더 최적값 사용")
        append(" · 적용 ").append(if (comparing) "Ultra (비교)" else effective.label)
        lastFallbackCode?.let { append(" · ").append(QualityBadge.reasonLabel(it)) }
        if (shaderStatus == "bypassed_no_upscale") append(" · 확대 불필요")
        if (shaderStatus == "awaiting_render_confirmation") append(" · 렌더 확인 중")
    }
    fun start() {
        playingScreen = true; pacing.start(); startSampling()
        if (activated) prepareNext(generation)
    }
    fun stop() {
        playingScreen = false; sampling?.cancel(); warmup?.cancel()
        monitor.reset(); pacing.stop()
        if (!closed && !OwlSession.ending) setPrefetch(false)
    }
    @Volatile private var generation = 0L
    @Volatile private var attemptNumber = 0L
    @Volatile private var closed = false
    private var decided = false
    private var deciding = false
    private var source: SourceVideo? = null
    private var fallback: QualityFallback? = null
    private var attempted: QualityMode? = null
    private var effective = configuration.base
    private var shaderStatus = "not_requested"
    private var renderer: RenderPassSummary? = null
    private val recordRenderer = OwlDiagnostics.rendererRecorder()
    private val recordSource = OwlDiagnostics.rendererSourceRecorder()
    private val sourceTrace = RendererSourceTrace()
    private var geometry = "unavailable"
    private var comparing = false
    private var activeShaderPath: String? = null
    private var lastFallbackCode: String? = null
    /** Main-thread callback with the on-screen badge text (null hides it). */
    var onBadge: ((String?) -> Unit)? = null
    @Volatile private var logContext = RendererAttemptContext(0,0,null,RendererAttemptPhase.IDLE)
    private var pendingFailure: Pair<RendererAttemptContext,RendererFailure>? = null
    private val failureFlush = Runnable {
        val item = pendingFailure; pendingFailure = null
        if (item != null) downgrade(item.first.source,item.first.attempt,item.second.fixedCode())
    }
    private fun phase(value: RendererAttemptPhase) { logContext = RendererAttemptContext(generation,attemptNumber,attempted,value) }
    private val geometryCheck = Runnable {
        val mode = attempted
        if (!closed && decided && mode?.neural == true && pendingFailure == null) {
            val required = upscaleRequired()
            when {
                shaderStatus in setOf("bypassed_no_upscale", "awaiting_output_geometry") && required == true ->
                    scope.launch { applyCandidate(generation) }
                shaderStatus in setOf("awaiting_render_confirmation", "loaded_and_rendered") && required == false ->
                    deferModel(false)
                else -> report()
            }
        }
    }
    init {
        MPVLib.addObserver(this); MPVLib.addLogObserver(this); RendererInspection.attach()
        MPVLib.observeProperty("osd-dimensions", MPVLib.MpvFormat.MPV_FORMAT_NONE)
        MPVLib.observeProperty("video-zoom", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
    }
    override fun event(eventId: Int) {
        if (!closed && eventId == MPVLib.MpvEvent.MPV_EVENT_QUEUE_OVERFLOW) {
            recordSource(logContext, "mpv_event_queue_overflow")
        }
        handler.post {
            if (closed || OwlSession.ending) return@post
            when (eventId) {
                MPVLib.MpvEvent.MPV_EVENT_START_FILE -> {
                    generation++; attemptNumber++; metadataJob?.cancel(); confirmation?.cancel(); handler.removeCallbacks(geometryCheck)
                    pendingFailure = null; handler.removeCallbacks(failureFlush); phase(RendererAttemptPhase.IDLE)
                    RendererInspection.reset()
                    decided = false; deciding = false; source = null; fallback = null; attempted = null
                    val previous = configuration
                    configuration = QualityPreferences.read(app)
                    managedQuality = managedQuality || configuration.needsGpuNext || configuration != previous
                    if (configuration != previous || !managedQuality) appliedOptions = null
                    sampling?.cancel(); warmup?.cancel()
                    activated = false; currentDecoder = null
                    if (usingProfile && !manualDecoder) MPVLib.setPropertyString("hwdec", "mediacodec,mediacodec-copy")
                    usingProfile = false
                    onSourceChanged?.invoke()
                    monitor.begin(); pacing.source(null)
                    setPrefetch(false)
                    effective = configuration.base; shaderStatus = "not_requested"; renderer = null; geometry = "unavailable"
                    comparing = false; activeShaderPath = null; lastFallbackCode = null
                    if (managedQuality) MPVLib.setOptionString("glsl-shaders", "")
                    val wantGpuNext = configuration.needsGpuNext || prefs.getBoolean("gpu_next", false)
                    if (wantGpuNext != preferredGpuNext) {
                        appliedOptions = null
                        selectRenderer(if (wantGpuNext) "gpu-next,gpu" else "gpu")
                        preferredGpuNext = wantGpuNext
                        rendererTransitionUntil = android.os.SystemClock.elapsedRealtime() + 1_000
                    }
                    report()
                }
                MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED,
                MPVLib.MpvEvent.MPV_EVENT_VIDEO_RECONFIG -> {
                    if (decided) geometryChanged() else decideWhenReady()
                }
                MPVLib.MpvEvent.MPV_EVENT_SEEK -> monitor.seek()
                MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
                    monitor.restart()
                    if (!activated) {
                        activated = true
                        currentDecoder = MPVLib.getPropertyString("hwdec-current")
                        startSampling()
                    }
                }
                MPVLib.MpvEvent.MPV_EVENT_END_FILE -> {
                    generation++; attemptNumber++; metadataJob?.cancel(); confirmation?.cancel(); attempted = null
                    sampling?.cancel(); warmup?.cancel()
                    onSourceChanged?.invoke()
                    activated = false; source = null; decided = false
                    pacing.source(null); monitor.begin()
                    comparing = false; activeShaderPath = null; onBadge?.invoke(null)
                    pendingFailure = null; handler.removeCallbacks(failureFlush); phase(RendererAttemptPhase.IDLE)
                }
            }
        }
    }
    private fun decideWhenReady() {
        if (decided || deciding) return
        deciding = true
        val token = generation
        metadataJob = scope.launch {
            try {
                repeat(20) {
                    if (closed || token != generation) return@launch
                    if (android.os.SystemClock.elapsedRealtime() < rendererTransitionUntil &&
                        MPVLib.getPropertyString("current-vo") != "gpu-next" && preferredGpuNext) { delay(100); return@repeat }
                    val width = MPVLib.getPropertyInt("video-params/w") ?: 0
                    val height = MPVLib.getPropertyInt("video-params/h") ?: 0
                    if (width > 0 && height > 0 && (!configuration.needsGpuNext || MPVLib.getPropertyString("current-vo") != null)) {
                        val gamma = MPVLib.getPropertyString("video-params/gamma")
                        val fps = MPVLib.getPropertyDouble("container-fps")?.takeIf { it > 0 && it.isFinite() }
                        val codec = MPVLib.getPropertyString("video-format").orEmpty()
                            .replace(Regex("[^A-Za-z0-9 ._+()-]"), "?").take(64)
                        val hdr = SourceTransfer.hdr(gamma, MPVLib.getPropertyString("video-dec-params/gamma"),
                            MPVLib.getPropertyString("video-params/primaries"), codec)
                        source = SourceVideo(width, height, fps, hdr, codec)
                        speed = MPVLib.getPropertyDouble("speed") ?: 1.0
                        gpuNext = MPVLib.getPropertyString("current-vo") == "gpu-next"
                        fallback = QualityFallback(configuration.candidates(source!!))
                        pacing.source(fps, "$codec:${width}x$height:$fps:$hdr:${fallback?.current}:${configuration.aiMaxModel}")
                        decided = true
                        applyCandidate(token)
                        if (!closed && token == generation) {
                            if (!manualDecoder && prefs.getString(ApvSettingsActivity.KEY_DECODER_MODE, "auto") == "auto") {
                                val key = mediaKey
                                val path = key?.let { prefs.getString(it, null) }
                                if (path != null && path in DecoderPolicy.paths && MPVLib.getPropertyString("hwdec-current") != path) {
                                    usingProfile = true
                                    MPVLib.setPropertyString("hwdec", path)
                                }
                            }
                            startSampling()
                            prepareNext(token)
                        }
                        return@launch
                    }
                    delay(100)
                }
                shaderStatus = "source_metadata_unavailable"; report()
            } finally { if (token == generation) deciding = false }
        }
    }
    private suspend fun applyCandidate(token: Long) {
        val chain = fallback ?: return
        while (!closed && token == generation) {
            val mode = chain.current ?: run { shaderStatus = "quality_options_failed_playback_retained"; report(); return }
            val rejected = QualityPolicy().rejection(mode, source!!, MPVLib.getPropertyString("current-vo") == "gpu-next")
            if (rejected != null) { chain.fail(rejected); lastFallbackCode = rejected; continue }
            attempted = mode; attemptNumber++; RendererInspection.reset(); comparing = false; activeShaderPath = null
            val attempt = attemptNumber
            pendingFailure = null; handler.removeCallbacks(failureFlush); phase(RendererAttemptPhase.OPTIONS)
            confirmation?.cancel()
            if (!managedQuality && mode == configuration.base) {
                effective = mode; shaderStatus = "not_requested"; report(); return
            }
            if (shaderStatus != "not_requested") MPVLib.setOptionString("glsl-shaders", "")
            val options = QualityPlaybackOptions.options(mode, prefs, mode == configuration.base)
            var failedOption: String? = null
            for ((name, value) in options) {
                // Don't resubmit identical live filters on every file or geometry change.
                if (appliedOptions?.get(name) == value) continue
                if (MPVLib.setOptionString(name, value) < 0) { failedOption = name; break }
            }
            appliedOptions = if (failedOption == null) options else null
            if (failedOption != null) { chain.fail("option_rejected_" + failedOption); lastFallbackCode = "option_rejected"; shaderStatus = "option_failed"; report(); continue }
            effective = if (mode.neural) QualityMode.ULTRA else mode
            if (!mode.neural) { shaderStatus = "not_requested"; phase(RendererAttemptPhase.BASELINE); report(); return }
            val required = upscaleRequired()
            if (required != true) {
                deferModel(required)
                return
            }
            shaderStatus = "model_loading"; phase(RendererAttemptPhase.MODEL_INSTALL); report()
            val model = NeuralModel.forMode(mode, configuration.aiMaxModel)
            val file = try { NeuralAssets.install(app, model) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { chain.fail("model_integrity_or_install_failed"); lastFallbackCode = "model_integrity_or_install_failed"; shaderStatus = "load_failed"; report(); continue }
            scope.coroutineContext.ensureActive()
            if (closed || token != generation || attempt != attemptNumber) return
            val stillRequired = upscaleRequired()
            if (stillRequired != true) {
                deferModel(stillRequired)
                return
            }
            phase(RendererAttemptPhase.SHADER_SUBMITTED)
            recordSource(logContext, "submit geometry=" + geometry)
            if (MPVLib.setOptionString("glsl-shaders", file.absolutePath) < 0) {
                chain.fail("shader_option_rejected"); lastFallbackCode = "shader_option_rejected"; shaderStatus = "load_failed"; report(); continue
            }
            activeShaderPath = file.absolutePath
            shaderStatus = "awaiting_render_confirmation"; phase(RendererAttemptPhase.RENDER_CONFIRM); report()
            startConfirmation(token, attempt, mode)
            return
        }
    }
    private fun upscaleRequired(): Boolean? {
        geometry = "unavailable"
        val video = source ?: return null
        val width = MPVLib.getPropertyInt("osd-dimensions/w") ?: return null
        val height = MPVLib.getPropertyInt("osd-dimensions/h") ?: return null
        fun margin(name: String) = MPVLib.getPropertyInt("osd-dimensions/" + name) ?: 0
        val outputWidth = width - margin("ml") - margin("mr")
        val outputHeight = height - margin("mt") - margin("mb")
        val required = NeuralGeometry.upscaleRequired(video.width, video.height, outputWidth, outputHeight)
        geometry = "${video.width}x${video.height}->${outputWidth}x${outputHeight}, upscale-required=${required ?: "unknown"}"
        return required
    }
    private fun deferModel(required: Boolean?) {
        confirmation?.cancel()
        attemptNumber++
        phase(RendererAttemptPhase.BASELINE)
        RendererInspection.reset()
        renderer = null
        comparing = false; activeShaderPath = null
        MPVLib.setOptionString("glsl-shaders", "")
        effective = QualityMode.ULTRA
        shaderStatus = if (required == false) "bypassed_no_upscale" else "awaiting_output_geometry"
        recordSource(logContext, "geometry_decision=" + shaderStatus + ", geometry=" + geometry)
        report()
    }
    private fun startConfirmation(token: Long, attempt: Long, mode: QualityMode) {
        confirmation?.cancel()
        confirmation = scope.launch {
            repeat(16) {
                delay(350)
                if (closed || token != generation || attempt != attemptNumber) return@launch
                if (pendingFailure != null) return@repeat
                val required = upscaleRequired()
                if (required == false) { deferModel(false); return@launch }
                RendererInspection.request()
                val sample = RendererInspection.latest()
                renderer = RenderPassSummary.parse(sample)
                val matched = renderer?.let { NeuralModel.forMode(mode, configuration.aiMaxModel).matches(it) } == true
                if (required == true && matched) {
                    effective = mode
                    shaderStatus = "loaded_and_rendered"
                    phase(RendererAttemptPhase.CONFIRMED)
                    recordSource(logContext, "confirmed_pass " + sample + ", geometry=" + geometry)
                    report()
                    monitor.reset()
                    return@launch
                }
            }
            val reason = pendingFailure?.second?.fixedCode() ?: "shader_render_confirmation_failed"
            downgrade(token, attempt, reason)
        }
    }
    private fun setPrefetch(value: Boolean) {
        if (value == prefetch || closed || OwlSession.ending) return
        MPVLib.setPropertyString("prefetch-playlist", if (value) "yes" else "no")
        prefetch = value
    }

    // Only the app's own local playlist can supply hints. Never open a new user URL speculatively.
    private fun prepareNext(token: Long) {
        warmup?.cancel()
        if (playlistSizes.isEmpty() || !playingScreen || prefetch) return
        warmup = scope.launch {
            delay(2200)
            if (closed || generation != token || monitor.deferPrefetch || !activated || trialRunning) return@launch
            val index = MPVLib.getPropertyInt("playlist-pos") ?: return@launch
            val (w, h) = playlistSizes.getOrNull(index + 1) ?: return@launch
            setPrefetch(true)
            val next = SourceVideo(w, h, null, null, "")
            val mode = configuration.candidates(next).firstOrNull() ?: return@launch
            if (mode.neural) {
                // Verify/install off the UI thread. No shader is submitted until actual HDR,
                // frame dimensions and the destination rectangle have been checked.
                try { NeuralAssets.install(app, NeuralModel.forMode(mode, configuration.aiMaxModel)) }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { /* Normal load validates and reports any real failure. */ }
            }
        }
    }

    private fun startSampling() {
        if (closed || !playingScreen || !activated || sampling?.isActive == true) return
        val media = source ?: return
        val token = generation
        val diagnostics = OwlDiagnostics.enabled(app)
        sampling = scope.launch {
            while (playingScreen && !closed && token == generation && !OwlSession.ending) {
                if (prefetch && (monitor.deferPrefetch || trialRunning)) setPrefetch(false)
                monitor.tick(media, if (comparing) "Ultra" else effective.label, comparing || trialRunning,
                    gpuNext, currentDecoder, diagnostics, speed)
                delay(1000)
            }
        }
    }
    private fun geometryChanged() {
        if (configuration.neural.isEmpty() && configuration.aiMax.isEmpty()) return
        handler.removeCallbacks(geometryCheck)
        handler.postDelayed(geometryCheck, 450) // fold/rotation/zoom events, never video-frame callbacks
    }
    private fun downgrade(token: Long, attempt: Long, reason: String) {
        if (closed || token != generation || attempt != attemptNumber) return
        recordSource(logContext, "fallback=" + reason + ", geometry=" + geometry)
        pendingFailure = null
        handler.removeCallbacks(failureFlush)
        attemptNumber++
        confirmation?.cancel(); confirmation = null
        fallback?.fail(reason)
        lastFallbackCode = reason; comparing = false; activeShaderPath = null
        shaderStatus = "load_failed"; report()
        scope.launch { applyCandidate(token) }
    }
    override fun logMessage(prefix: String, level: Int, text: String) {
        if (closed) return
        val context = logContext
        if (context.phase == RendererAttemptPhase.IDLE || !RendererFailure.accepts(prefix, level)) return
        val failure = RendererFailure.classify(prefix,level,text)
        val sourceLines = sourceTrace.accept(context,text,failure)
        sourceLines.forEach { recordSource(context,it) }
        if (failure == null) return
        recordRenderer(context,failure)
        handler.post {
            if (closed || context.source != generation || context.attempt != attemptNumber) return@post
            val activeShader = context.phase in setOf(RendererAttemptPhase.SHADER_SUBMITTED,
                RendererAttemptPhase.RENDER_CONFIRM, RendererAttemptPhase.CONFIRMED)
            val activeUltra = context.mode == QualityMode.ULTRA && context.phase == RendererAttemptPhase.BASELINE
            if (!activeShader && !activeUltra) return@post
            val previous = pendingFailure
            if (previous == null || failure.detailScore > previous.second.detailScore) pendingFailure = context to failure
            // Generic driver/pass messages can precede the actual compiler report. An unconfirmed
            // attempt already has a bounded render deadline, so keep collecting until that deadline.
            val waitingForRender = shaderStatus == "awaiting_render_confirmation"
            if (!waitingForRender || failure.detailScore >= 30) {
                if (previous == null || (waitingForRender && previous.second.detailScore < 30)) {
                    handler.postDelayed(failureFlush, 750)
                }
            }
        }
    }
    private fun badgeState() = QualityBadgeState(fallback?.candidates?.firstOrNull(), attempted, effective,
        shaderStatus, lastFallbackCode, comparing,
        attempted?.let { NeuralModel.forMode(it, configuration.aiMaxModel).badgeName }?.takeIf { attempted == QualityMode.AI_MAX })

    /**
     * A/B compare: while [on], the confirmed CNN shader is removed so the picture is exactly the Ultra
     * pipeline the model runs on top of. Returns false (and changes nothing) unless a model is confirmed.
     */
    fun setComparing(on: Boolean): Boolean {
        if (closed) return false
        if (on == comparing) return true
        if (on && !QualityBadge.comparable(badgeState())) return false
        if (trialRunning) return false
        val path = activeShaderPath ?: return false
        comparing = on
        MPVLib.setOptionString("glsl-shaders", if (on) "" else path)
        // Re-enabling recompiles the hook; never count that hitch, or the compare itself, as model frame loss.
        monitor.reset()
        recordSource(logContext, "ab_compare=" + (if (on) "model_off" else "model_on") + ", geometry=" + geometry)
        report()
        return true
    }

    private fun report() {
        onBadge?.invoke(QualityBadge.text(badgeState()))
        val metadata = source
        val neural = attempted?.neural == true
        val backend = if (!neural) "none" else if (shaderStatus == "loaded_and_rendered") "GPU" else "GPU requested/unconfirmed"
        OwlDiagnostics.qualitySummary(
            "source=" + (metadata?.let { it.width.toString() + "x" + it.height } ?: "n/a") +
            ", source-fps=" + (metadata?.fps ?: "n/a") + ", HDR=" + (metadata?.hdr ?: "unknown") +
            ", codec=" + (metadata?.codec?.ifEmpty { "n/a" } ?: "n/a") +
            ", bucket=" + (metadata?.bucket?.name ?: "unknown") +
            ", base=" + configuration.base.label + ", requested=" + (fallback?.candidates?.firstOrNull()?.label ?: configuration.base.label) +
            ", effective=" + effective.label + ", Neural/AI backend=" + backend +
            ", model=" + (if (neural) NeuralModel.forMode(attempted!!, configuration.aiMaxModel).label else "none") +
            ", shader=" + shaderStatus + ", ab-compare=" + comparing + ", bypass=" + (shaderStatus == "bypassed_no_upscale") + ", fallback=" + (fallback?.reasons?.isNotEmpty() == true) +
            ", reasons=" + fallback?.reasons.orEmpty().joinToString("; ") +
            ", output-geometry=" + geometry + ", renderer-pass-avg-ns=" + (renderer?.averageNs ?: "n/a")
        )
    }
    fun close() {
        if (closed) return
        closed = true; generation++; attemptNumber++; phase(RendererAttemptPhase.IDLE)
        pacing.close(); monitor.onInfo = null; onSourceChanged = null
        MPVLib.removeObserver(this); MPVLib.removeLogObserver(this); RendererInspection.detach()
        handler.removeCallbacksAndMessages(null); scope.cancel()
    }
    override fun eventProperty(property: String) {
        if (property == "osd-dimensions") geometryChanged()
        if (property == "hwdec-current") handler.post {
            if (!closed && !OwlSession.ending) currentDecoder = MPVLib.getPropertyString("hwdec-current")
        }
    }
    override fun eventProperty(property: String, value: Long) {}
    override fun eventProperty(property: String, value: Boolean) {
        if (property != "pause" && property != "paused-for-cache") return
        handler.post {
            if (closed) return@post
            if (property == "pause") {
                monitor.paused = value; monitor.reset(); pacing.pause(value)
            } else monitor.cache(value)
        }
    }
    override fun eventProperty(property: String, value: String) {
        if (property == "speed") handler.post {
            if (closed) return@post
            speed = value.toDoubleOrNull() ?: 1.0
            pacing.playSpeed(speed); monitor.reset()
        }
    }
    override fun eventProperty(property: String, value: Double) { if (property == "video-zoom") geometryChanged() }
}
