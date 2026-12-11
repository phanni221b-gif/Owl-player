package `is`.xyz.mpv

/**
 * Builds one level of the library's folder tree from the flat folder groups that MediaLibrary
 * produces (one MediaFolder per directory that directly contains videos).
 *
 * A level shows:
 *  - the folder at the current path itself, when it has its own videos ("direct" entry), first;
 *  - one entry per child directory that leads to videos. A child that is itself a video folder
 *    with nothing below it is returned unchanged, so open/select/delete/rename keep their
 *    existing meaning. A child with video folders below it becomes a branch entry
 *    (branchPath set) whose videos are all videos below it, for counts and unseen badges.
 *
 * Chains of directories without videos and with a single child are collapsed, so a branch never
 * opens onto a screen with only one entry. Pure string logic: no file system access.
 */
internal object FolderTree {
    const val BRANCH_KEY_PREFIX = "owl-tree:"

    fun isBranch(folder: MediaFolder): Boolean = folder.branchPath != null

    /**
     * Entries for [currentPath], or for the top level when it is null. At the top level each
     * folder is placed under the longest of [roots] that contains it; folders outside every
     * root and content-only folders (keys that are not paths) are shown as they are.
     */
    fun level(folders: List<MediaFolder>, roots: List<String>, currentPath: String?): List<MediaFolder> {
        if (currentPath != null) return children(folders.filter { pathOf(it)?.let { p -> contains(currentPath, p) } == true }, normalize(currentPath))

        val loose = mutableListOf<MediaFolder>()
        val byRoot = linkedMapOf<String, MutableList<MediaFolder>>()
        val normalizedRoots = roots.map(::normalize).distinct().sortedByDescending { it.length }
        folders.forEach { folder ->
            val path = pathOf(folder)
            val root = path?.let { p -> normalizedRoots.firstOrNull { contains(it, p) } ?: guessVolumeRoot(p) }
            if (root == null) loose += folder else byRoot.getOrPut(root) { mutableListOf() } += folder
        }
        return byRoot.flatMap { (root, members) -> children(members, root) } + loose
    }

    /** True when [path] still leads to at least one video folder. */
    fun exists(folders: List<MediaFolder>, path: String): Boolean =
        folders.any { folder -> pathOf(folder)?.let { contains(path, it) } == true }

    /** Name of a directory path for headers ("/storage/emulated/0/Movies" -> "Movies"). */
    fun displayName(path: String): String = normalize(path).substringAfterLast('/').ifEmpty { "/" }

    private fun children(members: List<MediaFolder>, base: String): List<MediaFolder> {
        val direct = members.filter { pathOf(it) == base }
        val groups = linkedMapOf<String, MutableList<MediaFolder>>()
        members.forEach { folder ->
            val path = pathOf(folder) ?: return@forEach
            if (path == base) return@forEach
            val segment = path.substring(base.length + 1).substringBefore('/')
            groups.getOrPut(join(base, segment)) { mutableListOf() } += folder
        }
        return direct + groups.map { (childPath, group) -> entry(group, base, childPath) }
    }

    private fun entry(group: List<MediaFolder>, base: String, start: String): MediaFolder {
        var path = start
        // Collapse directories without videos that have exactly one child leading to videos.
        while (group.none { pathOf(it) == path }) {
            val next = group.mapNotNull { pathOf(it) }
                .map { it.substring(path.length + 1).substringBefore('/') }
                .distinct().singleOrNull() ?: break
            path = join(path, next)
        }
        val single = group.singleOrNull()
        if (single != null && pathOf(single) == path) return single

        val directChildren = group.mapNotNull { pathOf(it) }.filter { it != path }
            .map { it.substring(path.length + 1).substringBefore('/') }.distinct().size
        val name = path.substring(base.length + 1).replace("/", " / ")
        return MediaFolder(
            key = BRANCH_KEY_PREFIX + path,
            name = name,
            videos = group.flatMap { it.videos }.toMutableList(),
            storageLabel = group.firstOrNull()?.storageLabel.orEmpty(),
            branchPath = path,
            subfolderCount = directChildren
        )
    }

    internal fun pathOf(folder: MediaFolder): String? =
        folder.key.takeIf { it.startsWith("/") }?.let(::normalize)

    private fun guessVolumeRoot(path: String): String? {
        val parts = path.trim('/').split('/')
        return when {
            parts.size >= 3 && parts[0] == "storage" && parts[1] == "emulated" -> "/storage/emulated/${parts[2]}"
            parts.size >= 2 && parts[0] == "storage" -> "/storage/${parts[1]}"
            parts.size >= 3 && parts[0] == "mnt" && parts[1] == "media_rw" -> "/mnt/media_rw/${parts[2]}"
            else -> null
        }
    }

    private fun contains(root: String, candidate: String): Boolean {
        val r = normalize(root)
        val c = normalize(candidate)
        return c == r || c.startsWith(if (r == "/") "/" else "$r/")
    }

    private fun join(base: String, segment: String) = if (base == "/") "/$segment" else "$base/$segment"

    private fun normalize(path: String): String = path.replace('\\', '/').trimEnd('/').ifEmpty { "/" }
}
