package `is`.xyz.mpv

/**
 * Multi-select state for the storage browser and its search results. Keys are file paths of video
 * entries only; storage roots and folders are never selectable here, so a permanent delete from this
 * screen can only ever touch the video files the user ticked.
 */
internal class BrowserSelection {
    private val keys = linkedSetOf<String>()

    val size: Int get() = keys.size
    val active: Boolean get() = keys.isNotEmpty()
    operator fun contains(key: String?): Boolean = key != null && key in keys

    /** [key] is null for entries that cannot be selected. Returns true when the selection changed. */
    fun toggle(key: String?): Boolean {
        if (key == null) return false
        if (!keys.remove(key)) keys.add(key)
        return true
    }

    /** Selects every selectable key in the visible list (null entries are skipped). */
    fun selectAll(visible: List<String?>) { visible.filterNotNullTo(keys) }

    /** Keeps only keys still present after the list changed (refresh, deletion, new search). */
    fun retain(visible: List<String?>) { keys.retainAll(visible.filterNotNull().toSet()) }

    fun clear() = keys.clear()
    fun snapshot(): Set<String> = keys.toSet()
}
