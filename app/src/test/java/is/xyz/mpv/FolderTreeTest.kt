package `is`.xyz.mpv

import org.junit.Assert.*
import org.junit.Test

class FolderTreeTest {
    private val internal = "/storage/emulated/0"
    private val ssd = "/storage/1234-ABCD"

    private fun folder(path: String, vararg files: String, label: String = "내부 저장소") = MediaFolder(
        key = path,
        name = path.substringAfterLast('/'),
        videos = files.map { MediaVideo(it, "$path/$it", "file://$path/$it", 0, 0, 0) }.toMutableList(),
        storageLabel = label
    )

    private fun names(items: List<MediaFolder>) = items.map { it.name }.toSet()

    @Test fun topLevelShowsChildrenOfEachStorageRoot() {
        val folders = listOf(
            folder("$internal/Movies/Anime", "a.mp4"),
            folder("$internal/Movies/Drama", "d.mp4"),
            folder("$internal/Download", "x.mp4"),
            folder("$ssd/TV", "t.mkv", label = "SSD")
        )
        val top = FolderTree.level(folders, listOf(internal, ssd), null)
        assertEquals(setOf("Movies", "Download", "TV"), names(top))
        val movies = top.single { it.name == "Movies" }
        assertTrue(FolderTree.isBranch(movies))
        assertEquals("$internal/Movies", movies.branchPath)
        assertEquals(2, movies.subfolderCount)
        assertEquals(2, movies.videos.size)
        // Leaf folders stay the real MediaLibrary folder, so open/delete/rename keep their meaning.
        assertSame(folders[2], top.single { it.name == "Download" })
        assertSame(folders[3], top.single { it.name == "TV" })
    }

    @Test fun enteringABranchShowsItsOwnVideosAndSubfolders() {
        val own = folder("$internal/Movies", "m.mp4")
        val folders = listOf(own, folder("$internal/Movies/Anime", "a.mp4"), folder("$internal/Movies/Anime/S1", "e1.mp4"))
        val top = FolderTree.level(folders, listOf(internal), null).single()
        assertEquals("$internal/Movies", top.branchPath)
        assertEquals(3, top.videos.size)
        assertEquals(1, top.subfolderCount)

        val inside = FolderTree.level(folders, listOf(internal), "$internal/Movies")
        assertEquals(2, inside.size)
        assertSame(own, inside[0])
        val anime = inside[1]
        assertEquals("$internal/Movies/Anime", anime.branchPath)
        assertEquals(2, anime.videos.size)
    }

    @Test fun collapsesChainsWithoutVideos() {
        val deep = folder("$internal/Android/media/com.app/Video", "v.mp4")
        val folders = listOf(deep, folder("$internal/Shows/2024/A", "a.mp4"), folder("$internal/Shows/2024/B", "b.mp4"))
        val top = FolderTree.level(folders, listOf(internal), null)
        // A single folder at the end of a chain is shown directly.
        assertTrue(top.contains(deep))
        val shows = top.single { FolderTree.isBranch(it) }
        assertEquals("$internal/Shows/2024", shows.branchPath)
        assertEquals("Shows / 2024", shows.name)
    }

    @Test fun nestedRootsUseTheLongestRootAndUnknownVolumesAreGuessed() {
        val folders = listOf(folder("/storage/9999-0000/Films/A", "a.mp4"), folder("/storage/9999-0000/Films/B", "b.mp4"))
        val top = FolderTree.level(folders, listOf(internal), null)
        assertEquals("/storage/9999-0000/Films", top.single().branchPath)
    }

    @Test fun contentOnlyFoldersStayAtTopLevel() {
        val content = MediaFolder("primary:Videos", "Videos")
        val top = FolderTree.level(listOf(content, folder("$internal/Movies", "m.mp4")), listOf(internal), null)
        assertTrue(top.contains(content))
        assertEquals(2, top.size)
    }

    @Test fun rootFolderVideosAreADirectEntryNotABranch() {
        val root = folder(internal, "r.mp4")
        val top = FolderTree.level(listOf(root, folder("$internal/Movies", "m.mp4")), listOf(internal), null)
        assertTrue(top.contains(root))
        assertTrue(top.none(FolderTree::isBranch))
    }

    @Test fun existsTracksWhetherALevelStillLeadsToVideos() {
        val folders = listOf(folder("$internal/Movies/Anime", "a.mp4"))
        assertTrue(FolderTree.exists(folders, "$internal/Movies"))
        assertFalse(FolderTree.exists(folders, "$internal/Movie"))
        assertFalse(FolderTree.exists(folders, "$internal/Download"))
        assertEquals("Movies", FolderTree.displayName("$internal/Movies/"))
    }
}
