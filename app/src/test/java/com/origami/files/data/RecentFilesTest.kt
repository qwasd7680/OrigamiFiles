package com.origami.files.data

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentFilesTest {
    @Test fun boundedSelectionMatchesStableSortIncludingTies() {
        val files = (0..500).map { FileItem("/$it", "$it", false, 0, it % 13L) }
        for (limit in listOf(0, 1, 10, 501, 600)) {
            val recent = RecentFiles(limit)
            files.forEach { item -> recent.offer(item.lastModifiedMs) { item } }
            assertEquals(files.sortedByDescending { it.lastModifiedMs }.take(limit), recent.newestFirst())
        }
    }

    @Test fun skipsAllocatingFilesOutsideTheLimit() {
        val recent = RecentFiles(1)
        recent.offer(10) { FileItem("/new", "new", false, 0, 10) }
        recent.offer(9) { error("old file should be skipped") }
        recent.offer(10) { error("later tie should be skipped") }
        assertEquals("new", recent.newestFirst().single().name)
    }
}
