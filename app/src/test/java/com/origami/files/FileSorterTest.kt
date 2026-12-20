package com.origami.files

import com.origami.files.data.FileItem
import com.origami.files.data.FileSorter
import com.origami.files.data.SortField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileSorterTest {
    private fun file(name: String, isDir: Boolean = false, modified: Long = 0L, size: Long = 0L) =
        FileItem(
            path = "/test/$name",
            name = name,
            isDirectory = isDir,
            sizeBytes = size,
            lastModifiedMs = modified,
        )

    @Test
    fun sortsPureNumericImagesInSequenceOrder() {
        val input = listOf("1.jpg", "10.jpg", "2.jpg", "20.jpg", "3.jpg", "11.jpg", "100.jpg").map { file(it) }
        val result = FileSorter.sort(input, SortField.NAME, ascending = true)
        assertTrue(result.usedNumericSequence)
        assertEquals(
            listOf("1.jpg", "2.jpg", "3.jpg", "10.jpg", "11.jpg", "20.jpg", "100.jpg"),
            result.items.map { it.name },
        )

        val desc = FileSorter.sort(input, SortField.NAME, ascending = false)
        assertEquals(
            listOf("100.jpg", "20.jpg", "11.jpg", "10.jpg", "3.jpg", "2.jpg", "1.jpg"),
            desc.items.map { it.name },
        )
    }

    @Test
    fun handlesZeroPaddingAndPrefixedChineseNumericNames() {
        val padded = listOf("10.jpg", "01.jpg", "2.jpg", "1.jpg", "003.jpg").map { file(it) }
        assertEquals(
            listOf("1.jpg", "01.jpg", "2.jpg", "003.jpg", "10.jpg"),
            FileSorter.sort(padded, SortField.NAME, ascending = true).items.map { it.name },
        )

        val prefixed = listOf("page_10.png", "page_2.png", "page_1.png").map { file(it) }
        assertEquals(
            listOf("page_1.png", "page_2.png", "page_10.png"),
            FileSorter.sort(prefixed, SortField.NAME, ascending = true).items.map { it.name },
        )

        val chinese = listOf("第10话.jpg", "第2话.jpg", "第1话.jpg").map { file(it) }
        assertEquals(
            listOf("第1话.jpg", "第2话.jpg", "第10话.jpg"),
            FileSorter.sort(chinese, SortField.NAME, ascending = true).items.map { it.name },
        )
    }

    @Test
    fun handlesArbitraryLengthHugeNumbersWithoutOverflow() {
        val huge = listOf(
            file("9999999999999999999999999.jpg"),
            file("10000000000000000000000000.jpg"),
            file("2.jpg"),
        )
        assertEquals(
            listOf("2.jpg", "9999999999999999999999999.jpg", "10000000000000000000000000.jpg"),
            FileSorter.sort(huge, SortField.NAME, ascending = true).items.map { it.name },
        )
    }

    @Test
    fun detectsNumericGroupAndKeepsFoldersFirst() {
        val ordinary = listOf(file("alpha.jpg"), file("beta.jpg"), file("gamma.jpg"))
        assertFalse(FileSorter.hasNumericNamedGroup(ordinary))

        val mixedWithNumericImages = listOf(
            file("10.jpg", modified = 100L),
            file("2.jpg", modified = 999L),
            file("1.jpg", modified = 500L),
            file("folder_2", isDir = true),
            file("folder_10", isDir = true),
        )
        assertTrue(FileSorter.hasNumericNamedGroup(mixedWithNumericImages))

        // Even when sort field is DATE, smart numeric sort orders the numbered images by sequence!
        val sortedBySmart = FileSorter.sort(mixedWithNumericImages, SortField.DATE, ascending = true, smartNumericSort = true)
        assertTrue(sortedBySmart.usedNumericSequence)
        assertEquals(
            listOf("folder_2", "folder_10", "1.jpg", "2.jpg", "10.jpg"),
            sortedBySmart.items.map { it.name },
        )
    }
}
