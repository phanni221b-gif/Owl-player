package `is`.xyz.mpv

import org.junit.Assert.*
import org.junit.Test

class MoveDestinationRulesTest {
    private val root = "/storage/emulated/0"

    @Test fun allowsAnOtherFolder() {
        assertNull(MoveDestinationRules.blockedReason("$root/Movies", listOf("$root/Download"), emptyList()))
    }

    @Test fun sameLocationIsDisabledOnlyWhenEverythingIsAlreadyThere() {
        assertEquals("지금 있는 위치", MoveDestinationRules.blockedReason("$root/Movies/", listOf("$root/Movies"), emptyList()))
        assertNull(MoveDestinationRules.blockedReason("$root/Movies", listOf("$root/Movies", "$root/Download"), emptyList()))
    }

    @Test fun aFolderCannotMoveIntoItselfOrBelow() {
        val source = listOf("$root/Movies/Anime")
        assertNotNull(MoveDestinationRules.blockedReason("$root/Movies/Anime", listOf("$root/Movies"), source))
        assertNotNull(MoveDestinationRules.blockedReason("$root/Movies/Anime/S1", listOf("$root/Movies"), source))
        assertNull(MoveDestinationRules.blockedReason("$root/Movies/Anime2", listOf("$root/Movies"), source))
    }

    @Test fun breadcrumbStartsWithTheStorageLabel() {
        assertEquals(listOf("내부 저장소"), MoveDestinationRules.breadcrumb("내부 저장소", root, root))
        assertEquals(listOf("내부 저장소", "Movies", "Anime"), MoveDestinationRules.breadcrumb("내부 저장소", "$root/", "$root/Movies/Anime"))
        assertEquals(listOf("SSD"), MoveDestinationRules.breadcrumb("SSD", "/storage/AAAA-BBBB", "/storage/emulated/0"))
    }
}
