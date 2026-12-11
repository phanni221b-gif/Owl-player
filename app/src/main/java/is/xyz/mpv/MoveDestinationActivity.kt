package `is`.xyz.mpv

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Folder picker for "move": browses storage like the library (storage list, then folders only),
 * shows the path as tappable breadcrumbs and has an always-visible "이 폴더로 이동" button.
 * Returns RESULT_OK with the chosen directory in the "path" extra, the same contract the old
 * FilePickerActivity used, so the callers' move logic is unchanged.
 */
class MoveDestinationActivity : AppCompatActivity(R.layout.activity_move_destination) {
    private val adapter = MoveDestinationAdapter(::onEntry)
    private lateinit var recycler: RecyclerView
    private lateinit var emptyText: TextView
    private lateinit var moveHere: Button
    private lateinit var crumbs: LinearLayout
    private var roots: List<StorageRoot> = emptyList()
    private var root: StorageRoot? = null
    private var currentPath: String? = null
    private var listJob: Job? = null
    private var currentParents: List<String> = emptyList()
    private var sourceDirs: List<String> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OwlSession.attach(this) { listJob?.cancel() }
        SystemBarInsets.apply(findViewById(R.id.moveRoot))

        currentParents = intent.getStringArrayListExtra(EXTRA_CURRENT_PARENTS).orEmpty()
        sourceDirs = intent.getStringArrayListExtra(EXTRA_SOURCE_DIRS).orEmpty()
        val count = intent.getIntExtra(EXTRA_COUNT, 0)
        findViewById<TextView>(R.id.moveSubtitle).text =
            if (count > 0) "${count}개 항목을 옮길 폴더로 들어간 뒤 아래 버튼을 누르세요" else "옮길 폴더로 들어간 뒤 아래 버튼을 누르세요"

        recycler = findViewById(R.id.moveRecycler)
        emptyText = findViewById(R.id.moveEmpty)
        moveHere = findViewById(R.id.moveHere)
        crumbs = findViewById(R.id.movePathCrumbs)
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        findViewById<View>(R.id.moveClose).setOnClickListener { cancel() }
        findViewById<View>(R.id.moveCancel).setOnClickListener { cancel() }
        findViewById<View>(R.id.moveUp).setOnClickListener { goUp() }
        findViewById<View>(R.id.moveNewFolder).setOnClickListener { createFolder() }
        moveHere.setOnClickListener { choose() }
        onBackPressedDispatcher.addCallback(this) { if (!goUp()) cancel() }

        val requested = savedInstanceState?.getString(STATE_PATH)
            ?: lastDestination(this)?.takeIf { File(it).isDirectory }
            ?: intent.getStringExtra(EXTRA_START_PATH)
        lifecycleScope.launch {
            roots = withContext(Dispatchers.IO) {
                // Compare canonical paths: callers may pass /sdcard-style or symlinked paths.
                currentParents = currentParents.map(::canonical)
                sourceDirs = sourceDirs.map(::canonical)
                StorageBrowser.roots(applicationContext)
            }
            updateMoveButton()
            val canonicalStart = requested?.let { withContext(Dispatchers.IO) { canonical(it) } }
            val start = canonicalStart?.let { path -> StorageBrowser.rootForPath(roots, path)?.let { it to path } }
            if (start != null && File(start.second).isDirectory) open(start.first, start.second)
            else if (roots.size == 1) open(roots[0], roots[0].path)
            else showRoots()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PATH, currentPath)
    }

    private fun onEntry(entry: BrowserEntry) {
        when (entry.kind) {
            BrowserEntryKind.STORAGE -> roots.firstOrNull { it.path == entry.path }?.let { open(it, it.path) }
            BrowserEntryKind.DIRECTORY -> root?.let { open(it, entry.path) }
            BrowserEntryKind.VIDEO -> Unit
        }
    }

    private fun showRoots() {
        listJob?.cancel()
        root = null
        currentPath = null
        adapter.show(StorageBrowser.rootEntries(roots))
        emptyText.visibility = if (roots.isEmpty()) View.VISIBLE else View.GONE
        emptyText.text = "사용할 수 있는 저장소가 없습니다."
        renderCrumbs()
        updateMoveButton()
    }

    private fun open(storage: StorageRoot, path: String) {
        listJob?.cancel()
        root = storage
        currentPath = path
        renderCrumbs()
        updateMoveButton()
        adapter.show(emptyList())
        emptyText.visibility = View.GONE
        listJob = lifecycleScope.launch {
            // Folders to enter, plus the videos already here (with thumbnails) for context.
            val entries = StorageBrowser.listDirectory(storage, path)
            if (currentPath != path) return@launch
            adapter.show(entries)
            recycler.scrollToPosition(0)
            emptyText.text = "비어 있는 폴더입니다.\n이 폴더로 옮기거나 새 폴더를 만들 수 있습니다."
            emptyText.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    /** One level up; returns false at the storage list (or the only storage), where Back cancels. */
    private fun goUp(): Boolean {
        val storage = root ?: return false
        val path = currentPath ?: return false
        if (path.trimEnd('/') == storage.path.trimEnd('/')) {
            if (roots.size <= 1) return false
            showRoots()
            return true
        }
        val parent = File(path).parent ?: storage.path
        open(storage, parent)
        return true
    }

    private fun renderCrumbs() {
        crumbs.removeAllViews()
        val storage = root
        val path = currentPath
        if (storage == null || path == null) {
            crumbs.addView(crumb("저장소 선택", null, last = true))
            findViewById<View>(R.id.moveUp).visibility = View.INVISIBLE
            return
        }
        findViewById<View>(R.id.moveUp).visibility = View.VISIBLE
        val labels = MoveDestinationRules.breadcrumb(storage.label, storage.path, path)
        var target = storage.path
        labels.forEachIndexed { index, label ->
            if (index > 0) target = File(target, label).path
            if (index > 0) crumbs.addView(separator())
            crumbs.addView(crumb(label, target, last = index == labels.lastIndex))
        }
        val scroll = findViewById<HorizontalScrollView>(R.id.movePathScroll)
        scroll.post { scroll.fullScroll(View.FOCUS_RIGHT) }
    }

    private fun crumb(label: String, target: String?, last: Boolean) = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(6), 0, dp(6), 0)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setTextColor(if (last) ContextCompat.getColor(context, R.color.owl_orange)
            else currentTextColor)
        if (last) setTypeface(typeface, android.graphics.Typeface.BOLD)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT)
        val storage = root
        if (!last && target != null && storage != null) {
            isClickable = true
            setOnClickListener { open(storage, target) }
        }
    }

    private fun separator() = TextView(this).apply {
        text = "›"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
    }

    private fun updateMoveButton() {
        val path = currentPath
        val reason = if (path == null) "저장소를 먼저 선택하세요"
            else MoveDestinationRules.blockedReason(path, currentParents, sourceDirs)
        moveHere.isEnabled = reason == null
        moveHere.alpha = if (reason == null) 1f else 0.45f
        moveHere.text = reason ?: "이 폴더로 이동"
    }

    private fun createFolder() {
        val storage = root
        val path = currentPath
        if (storage == null || path == null) {
            Toast.makeText(this, "저장소를 먼저 선택하세요.", Toast.LENGTH_SHORT).show()
            return
        }
        val input = EditText(this).apply {
            hint = "폴더 이름"
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("새 폴더")
            .setView(input)
            .setNegativeButton("취소", null)
            .setPositiveButton("만들기") { _, _ ->
                val name = OwlFileSafety.cleanName(input.text.toString())
                if (name == null) {
                    Toast.makeText(this, "사용할 수 없는 이름입니다.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                lifecycleScope.launch {
                    val created = withContext(Dispatchers.IO) {
                        val dir = File(path, name)
                        if (dir.exists()) null else dir.takeIf { runCatching { it.mkdir() }.getOrDefault(false) }
                    }
                    if (created == null) {
                        Toast.makeText(this@MoveDestinationActivity, "폴더를 만들지 못했습니다. 같은 이름이 있거나 쓸 수 없는 위치입니다.", Toast.LENGTH_LONG).show()
                    } else {
                        open(storage, created.absolutePath)
                    }
                }
            }
            .show()
    }

    private fun choose() {
        val path = currentPath ?: return
        if (MoveDestinationRules.blockedReason(path, currentParents, sourceDirs) != null) return
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_LAST, path).apply()
        setResult(Activity.RESULT_OK, Intent().putExtra("path", path))
        finish()
    }

    private fun cancel() {
        setResult(Activity.RESULT_CANCELED)
        finish()
    }

    private fun canonical(path: String): String = runCatching { File(path).canonicalPath }.getOrDefault(path)

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_COUNT = "owl_move_count"
        const val EXTRA_START_PATH = "owl_move_start"
        /** Directories the selection already sits in. */
        const val EXTRA_CURRENT_PARENTS = "owl_move_current_parents"
        /** Folders being moved (cannot be moved into themselves). */
        const val EXTRA_SOURCE_DIRS = "owl_move_source_dirs"
        private const val STATE_PATH = "owl_move_path"
        private const val PREFS = "owl_ui"
        private const val KEY_LAST = "move_last_destination"

        private fun lastDestination(context: Context): String? =
            context.getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_LAST, null)

        fun intent(context: Context, count: Int, startPath: String?, currentParents: List<String>, sourceDirs: List<String> = emptyList()) =
            Intent(context, MoveDestinationActivity::class.java).apply {
                putExtra(EXTRA_COUNT, count)
                if (!startPath.isNullOrBlank()) putExtra(EXTRA_START_PATH, startPath)
                putStringArrayListExtra(EXTRA_CURRENT_PARENTS, ArrayList(currentParents))
                putStringArrayListExtra(EXTRA_SOURCE_DIRS, ArrayList(sourceDirs))
            }
    }
}
