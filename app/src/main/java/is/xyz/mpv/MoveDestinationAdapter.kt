package `is`.xyz.mpv

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale

/**
 * Rows of the move destination picker: storages and folders (tap to enter), then a header and
 * the videos already in the current folder with thumbnails. Videos are shown for context only.
 */
internal class MoveDestinationAdapter(
    private val onOpen: (BrowserEntry) -> Unit
) : ListAdapter<MoveDestinationAdapter.Row, RecyclerView.ViewHolder>(object : DiffUtil.ItemCallback<Row>() {
    override fun areItemsTheSame(a: Row, b: Row) = a.key == b.key
    override fun areContentsTheSame(a: Row, b: Row) = a == b
}) {
    sealed class Row(val key: String) {
        data class Entry(val entry: BrowserEntry) : Row("e:" + entry.kind + entry.path)
        data class Header(val text: String) : Row("h:$text")
    }

    /** Folders first, then "이 폴더의 영상 N개" and the videos. */
    fun show(entries: List<BrowserEntry>) {
        val folders = entries.filter { it.kind != BrowserEntryKind.VIDEO }
        val videos = entries.filter { it.kind == BrowserEntryKind.VIDEO && it.video != null }
        submitList(buildList {
            folders.forEach { add(Row.Entry(it)) }
            if (videos.isNotEmpty()) {
                add(Row.Header("이 폴더의 영상 ${videos.size}개"))
                videos.forEach { add(Row.Entry(it)) }
            }
        })
    }

    override fun getItemViewType(position: Int): Int = when (val row = getItem(position)) {
        is Row.Header -> TYPE_HEADER
        is Row.Entry -> if (row.entry.kind == BrowserEntryKind.VIDEO) TYPE_VIDEO else TYPE_FOLDER
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_HEADER -> HeaderHolder(inflater.inflate(R.layout.item_move_header, parent, false))
            TYPE_VIDEO -> VideoHolder(inflater.inflate(R.layout.item_video, parent, false))
            else -> FolderHolder(inflater.inflate(R.layout.item_storage_browser, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = getItem(position)) {
            is Row.Header -> (holder as HeaderHolder).bind(row.text)
            is Row.Entry -> when (holder) {
                is VideoHolder -> holder.bind(row.entry)
                is FolderHolder -> holder.bind(row.entry)
            }
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        (holder as? VideoHolder)?.cancel()
        super.onViewRecycled(holder)
    }

    private class HeaderHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val text: TextView = view as TextView
        fun bind(value: String) { text.text = value }
    }

    private inner class FolderHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val icon: ImageView = view.findViewById(R.id.browserEntryIcon)
        private val title: TextView = view.findViewById(R.id.browserEntryTitle)
        private val subtitle: TextView = view.findViewById(R.id.browserEntrySubtitle)

        fun bind(entry: BrowserEntry) {
            title.text = entry.name
            subtitle.text = entry.subtitle
            icon.setImageResource(R.drawable.nnf_ic_folder_black_48dp)
            icon.contentDescription = entry.name
            itemView.setOnClickListener { onOpen(entry) }
        }
    }

    private class VideoHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val thumbnail: ImageView = view.findViewById(R.id.videoThumbnail)
        private val title: TextView = view.findViewById(R.id.videoTitle)
        private val meta: TextView = view.findViewById(R.id.videoMeta)

        init {
            view.findViewById<View>(R.id.videoProgress).visibility = View.GONE
            view.findViewById<View>(R.id.videoResume).visibility = View.GONE
            // Context only: existing videos cannot be opened or selected from the move screen.
            view.isClickable = false
            view.isFocusable = false
            view.foreground = null
        }

        fun cancel() = VideoThumbnailLoader.cancel(thumbnail)

        fun bind(entry: BrowserEntry) {
            val video = entry.video ?: return
            title.text = video.title
            meta.text = listOf(formatSize(video.sizeBytes)).filter { it.isNotBlank() }.joinToString("  ·  ")
            VideoThumbnailLoader.load(thumbnail, video)
        }
    }

    companion object {
        private const val TYPE_FOLDER = 0
        private const val TYPE_HEADER = 1
        private const val TYPE_VIDEO = 2

        private fun formatSize(bytes: Long): String {
            if (bytes <= 0L) return ""
            val mb = bytes / (1024.0 * 1024.0)
            return if (mb >= 1024.0) String.format(Locale.US, "%.1f GB", mb / 1024.0)
            else String.format(Locale.US, "%.0f MB", mb)
        }
    }
}
