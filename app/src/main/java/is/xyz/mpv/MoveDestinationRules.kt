package `is`.xyz.mpv

/**
 * Decides whether the directory shown in the move destination picker can receive the selection.
 * Pure path logic (canonical paths expected), so it is unit tested without a device.
 */
internal object MoveDestinationRules {
    /**
     * @param current directory the user is looking at
     * @param currentParents directories the selection already sits in (moving there changes nothing)
     * @param sourceDirs folders being moved; a folder cannot be moved into itself or below itself
     * @return null when "move here" is allowed, otherwise the reason shown on the disabled button
     */
    fun blockedReason(current: String, currentParents: Collection<String>, sourceDirs: Collection<String>): String? {
        val here = normalize(current)
        if (sourceDirs.any { inside(normalize(it), here) }) return "이동하는 폴더 안으로는 옮길 수 없음"
        val parents = currentParents.map(::normalize).toSet()
        if (parents.isNotEmpty() && parents.all { it == here }) return "지금 있는 위치"
        return null
    }

    /** Breadcrumb labels for [path] below [rootPath]: the storage label, then each directory name. */
    fun breadcrumb(rootLabel: String, rootPath: String, path: String): List<String> {
        val root = normalize(rootPath)
        val here = normalize(path)
        if (!inside(root, here)) return listOf(rootLabel)
        val rest = here.removePrefix(root).trim('/')
        return listOf(rootLabel) + if (rest.isEmpty()) emptyList() else rest.split('/')
    }

    private fun inside(root: String, candidate: String) = candidate == root || candidate.startsWith("$root/")

    private fun normalize(path: String) = path.replace('\\', '/').trimEnd('/').ifEmpty { "/" }
}
