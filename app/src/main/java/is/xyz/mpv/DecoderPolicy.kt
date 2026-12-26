package `is`.xyz.mpv

/** Profiles are opt-in, and valid only for a matching decoder workload. */
internal object DecoderPolicy {
    val paths = listOf("mediacodec", "mediacodec-copy", "no")
    fun key(media: SourceVideo, mode: QualityMode, model: String): String? {
        val fps = media.fps ?: return null
        val bucket = media.bucket ?: return null
        if (media.codec.isBlank() || fps !in 1.0..240.0 || media.hdr != false) return null
        return "decoder062_${media.codec}_${bucket}_${Math.round(fps * 10)}_${mode}_$model"
    }

    data class Trial(val path: String, val drops: DropCounts, val stalled: Long) {
        val score get() = if (stalled != 0L || drops.output == null || drops.decoder == null ||
            path !in paths) null else drops.output + drops.decoder
    }
    fun recommend(results: List<Trial>): String? {
        val valid = results.filter { it.score != null }.distinctBy { it.path }
        if (valid.size < 2) return null
        val first = valid.minBy { it.score!! }
        // Keep native auto on ties and tiny differences. Delayed presents are estimates,
        // not extra dropped frames. Don't count them twice.
        return first.path.takeIf { valid.first().score!! - first.score!! >= 2L }
    }
}
