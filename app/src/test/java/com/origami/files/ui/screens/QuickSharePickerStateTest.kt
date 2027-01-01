package com.origami.files.ui.screens

import com.origami.files.data.FileItem
import com.origami.files.data.matchingNames
import com.origami.files.data.nearby.MAX_SHARE_FILES
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class QuickSharePickerStateTest {
    @get:Rule val temp = TemporaryFolder()

    private fun item(file: File) = FileItem(file.path, file.name, false, 19, 0)

    @Test fun startsInTheBrowserDirectoryAndBackStaysInsideTheChosenVolume() {
        val root = temp.newFolder("phone")
        val sd = temp.newFolder("card")
        val nested = temp.newFolder("card", "Camera", "Summer")
        val picker = QuickSharePickerState(listOf(root, sd), nested)
        assertEquals(nested, picker.directory)
        assertEquals(sd, picker.root)
        picker.query = "IMG"
        assertTrue(picker.back())
        assertNull(picker.query)
        assertEquals(nested, picker.directory)
        assertTrue(picker.back())
        assertEquals(nested.parentFile, picker.directory)
        assertTrue(picker.back())
        assertEquals(sd, picker.directory)
        assertFalse(picker.back())
        picker.navigate(root)
        assertEquals(root, picker.root)
        assertFalse(picker.back())
    }

    @Test fun outsideAndUnnormalizedLocationsCannotEscapeTheVisibleRoots() {
        val root = temp.newFolder("files")
        val sibling = temp.newFolder("files2")
        val picker = QuickSharePickerState(listOf(root), sibling)
        assertEquals(root, picker.directory)
        assertTrue(root.isShareDirectoryUnder(root))
        assertFalse(sibling.isShareDirectoryUnder(root))
        for (other in listOf(sibling, temp.root, File(root, "../files2"), File("relative"))) {
            picker.navigate(other)
            picker.toggle(listOf(item(File(other, "outside.txt"))))
            assertEquals(root, picker.directory)
            assertTrue(picker.selected.isEmpty())
        }
        assertFalse(temp.newFile().isShareDirectoryUnder(root))
    }

    @Test fun permissionAndVolumeChangesRetainOnlyAccessibleSelections() {
        val sandbox = temp.newFolder("app")
        val card = temp.newFolder("card")
        val own = item(File(sandbox, "own.txt"))
        val picker = QuickSharePickerState(listOf(sandbox), null)
        picker.toggle(listOf(own))
        picker.updateRoots(listOf(temp.root))
        assertEquals(temp.root, picker.directory)
        assertEquals(listOf(own), picker.selected.values.toList())
        picker.navigate(card)
        picker.toggle(listOf(item(File(card, "other.txt"))))
        picker.updateRoots(listOf(sandbox))
        assertEquals(sandbox, picker.directory)
        assertEquals(listOf(own), picker.selected.values.toList())
    }

    @Test fun filteredSelectAllOnlyAffectsVisibleFilesAndKeepsDuplicateNamesInOtherFolders() {
        val picker = QuickSharePickerState(listOf(temp.root), null)
        val first = item(File(temp.root, "Invoice.pdf"))
        val dir = temp.newFolder("Documents")
        val second = item(File(dir, "Invoice.pdf"))
        val third = item(File(dir, "Report.pdf"))
        val other = item(File(dir, "note.txt"))
        picker.toggle(listOf(first))
        picker.navigate(dir)
        picker.toggle(listOf(other))
        picker.query = "PDF"
        val visible = listOf(second, third, other).matchingNames(picker.query!!)
        picker.toggle(visible)
        assertEquals(listOf(first, other, second, third), picker.selected.values.toList())
        assertEquals(76L, picker.selected.values.sumOf { it.sizeBytes })
        picker.toggle(visible)
        assertEquals(listOf(first, other), picker.selected.values.toList())
        picker.reviewing = true
        assertTrue(picker.back())
        assertFalse(picker.reviewing)
        assertEquals("PDF", picker.query)
        picker.reviewing = true
        picker.toggle(picker.selected.values.toList())
        assertFalse(picker.reviewing)
        assertTrue(picker.selected.isEmpty())
    }

    @Test fun limitIsAtomicAndUnsupportedItemsStayUnselected() {
        val picker = QuickSharePickerState(listOf(temp.root), null)
        val files = List(MAX_SHARE_FILES + 1) { item(File(temp.root, "file-$it.txt")) }
        val first = files.first()
        for (invalid in listOf(first.copy(isDirectory = true), first.copy(isVirtualZipEntry = true),
            first.copy(isRemoteSmb = true), first.copy(isRootProtected = true), first.copy(isSymbolicLink = true))) {
            picker.toggle(listOf(invalid))
            assertTrue(picker.selected.isEmpty())
        }
        picker.toggle(files)
        assertTrue(picker.limitReached)
        assertTrue(picker.selected.isEmpty())
        picker.toggle(files.take(MAX_SHARE_FILES))
        assertFalse(picker.limitReached)
        picker.toggle(listOf(files.last()))
        assertTrue(picker.limitReached)
        assertEquals(MAX_SHARE_FILES, picker.selected.size)
        assertFalse(files.last().path in picker.selected)
        picker.toggle(listOf(first))
        picker.toggle(listOf(files.last()))
        assertFalse(picker.limitReached)
        assertTrue(files.last().path in picker.selected)
    }
}
