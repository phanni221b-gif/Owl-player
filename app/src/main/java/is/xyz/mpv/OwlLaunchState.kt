package `is`.xyz.mpv

/**
 * Short-lived in-process launch options used when Owl opens a video from its own folder browser.
 * MPVActivity can also be launched externally, so this state is intentionally optional and reset
 * after the first player initialization.
 */
object OwlLaunchState {
    internal fun localHints(videos: List<MediaVideo>): List<Pair<Int, Int>> {
        if (videos.size < 2 || videos.any { it.path?.startsWith("/") != true }) return emptyList()
        return videos.map { it.width to it.height }
    }
    @Volatile var playlistSizes: List<Pair<Int, Int>> = emptyList()
    fun consumeSizes() = playlistSizes.also { playlistSizes = emptyList() }
    @Volatile var playlistStartIndex: Int = -1
    @Volatile var resumePositionMs: Long = -1L

    fun consumePlaylistStartIndex(): Int = playlistStartIndex.also { playlistStartIndex = -1 }
    fun consumeResumePositionMs(): Long = resumePositionMs.also { resumePositionMs = -1L }

    fun clear() {
        playlistSizes = emptyList()
        playlistStartIndex = -1
        resumePositionMs = -1L
    }
}
