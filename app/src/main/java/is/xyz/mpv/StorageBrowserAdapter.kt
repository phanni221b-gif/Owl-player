package `is`.xyz.mpv

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

internal class StorageBrowserAdapter(
    private val onClick: (BrowserEntry) -> Unit,
    private val onSelectionChanged: (Int) -> Unit = {}
) : ListAdapter<BrowserEntry, StorageBrowserAdapter.Holder>(object : DiffUtil.ItemCallback<BrowserEntry>() {
    override fun areItemsTheSame(oldItem: BrowserEntry, newItem: BrowserEntry) =
        oldItem.kind == newItem.kind && oldItem.path == newItem.path

    override fun areContentsTheSame(oldItem: BrowserEntry, newItem: BrowserEntry) = oldItem == newItem
}) {
    private val selection = BrowserSelection()

    fun isSelectionMode() = selection.active
    fun selectedVideos(): List<MediaVideo> =
        currentList.filter { selectionKey(it) in selection }.mapNotNull { it.video }

    fun selectAll() {
        selection.selectAll(currentList.map(::selectionKey))
        notifyItemRangeChanged(0, itemCount, PAYLOAD_SELECTION)
        onSelectionChanged(selection.size)
    }

    fun clearSelection() {
        if (!selection.active) return
        selection.clear()
        notifyItemRangeChanged(0, itemCount, PAYLOAD_SELECTION)
        onSelectionChanged(0)
    }

    override fun submitList(list: List<BrowserEntry>?) {
        super.submitList(list)
        val before = selection.size
        selection.retain(list.orEmpty().map(::selectionKey))
        if (selection.size != before) onSelectionChanged(selection.size)
    }

    private fun toggle(entry: BrowserEntry, position: Int) {
        if (!selection.toggle(selectionKey(entry))) return
        notifyItemChanged(position, PAYLOAD_SELECTION)
        onSelectionChanged(selection.size)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_storage_browser, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(getItem(position))

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isEmpty()) super.onBindViewHolder(holder, position, payloads)
        else holder.itemView.isActivated = selectionKey(getItem(position)) in selection
    }

    inner class Holder(view: View) : RecyclerView.ViewHolder(view) {
        private val icon: ImageView = view.findViewById(R.id.browserEntryIcon)
        private val title: TextView = view.findViewById(R.id.browserEntryTitle)
        private val subtitle: TextView = view.findViewById(R.id.browserEntrySubtitle)

        fun bind(entry: BrowserEntry) {
            title.text = entry.name
            subtitle.text = entry.subtitle
            icon.setImageResource(
                if (entry.kind == BrowserEntryKind.VIDEO) R.drawable.ic_file_open_48dp
                else R.drawable.nnf_ic_folder_black_48dp
            )
            icon.contentDescription = entry.name
            itemView.isActivated = selectionKey(entry) in selection
            itemView.setOnClickListener {
                val position = bindingAdapterPosition.takeIf { it != RecyclerView.NO_POSITION } ?: return@setOnClickListener
                // While selecting, taps toggle videos; folders still open normally.
                if (selection.active && selectionKey(entry) != null) toggle(entry, position) else onClick(entry)
            }
            itemView.setOnLongClickListener {
                val position = bindingAdapterPosition.takeIf { it != RecyclerView.NO_POSITION } ?: return@setOnLongClickListener false
                if (selectionKey(entry) == null) return@setOnLongClickListener false
                toggle(entry, position)
                true
            }
        }
    }

    companion object {
        private const val PAYLOAD_SELECTION = "selection"
        /** Only video files with a real path can be selected (and therefore deleted) here. */
        fun selectionKey(entry: BrowserEntry): String? =
            entry.path.takeIf { entry.kind == BrowserEntryKind.VIDEO && entry.video != null && it.isNotBlank() }
    }
}
