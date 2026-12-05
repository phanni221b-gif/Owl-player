package `is`.xyz.mpv

import org.junit.Assert.*
import org.junit.Test

class BrowserSelectionTest {
    // null = folder or storage entry (not selectable)
    private val visible = listOf(null, "/v/a.mp4", null, "/v/b.mkv", "/v/c.mp4")

    @Test fun onlyVideoEntriesCanBeSelected() {
        val s = BrowserSelection()
        assertFalse(s.toggle(null))
        assertFalse(s.active)
        assertTrue(s.toggle("/v/a.mp4"))
        assertTrue("/v/a.mp4" in s)
        assertTrue(s.toggle("/v/a.mp4"))
        assertFalse(s.active)
    }

    @Test fun selectAllTakesEveryVisibleVideoAndNothingElse() {
        val s = BrowserSelection()
        s.toggle("/v/a.mp4")
        s.selectAll(visible)
        assertEquals(setOf("/v/a.mp4", "/v/b.mkv", "/v/c.mp4"), s.snapshot())
    }

    @Test fun deletedOrRefreshedEntriesLeaveTheSelection() {
        val s = BrowserSelection()
        s.selectAll(visible)
        s.retain(listOf(null, "/v/b.mkv"))
        assertEquals(setOf("/v/b.mkv"), s.snapshot())
        s.retain(emptyList())
        assertFalse(s.active)
    }
}
