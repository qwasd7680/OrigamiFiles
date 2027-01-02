package com.origami.files.ui.screens

import com.origami.files.data.AppPreferences
import com.origami.files.data.FileItem
import com.origami.files.ui.theme.FileCategory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryControllerTest {
    private fun file(name: String) = FileItem("/test/$name", name, false, 100, 0)
    private val files = listOf("lake.jpg", "town.jpg", "lake.pdf", "lake.mp4").map(::file)

    @Test fun switchesDuringScanAndAfterSearchShareOneRead() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var reads = 0
        var prefs = AppPreferences()
        val controller = CategoryController(this, {
            reads++
            started.complete(Unit)
            release.await()
            files
        }, { prefs }, { message, _ -> error(message) })
        controller.select(FileCategory.PDF)
        started.await()
        controller.select(FileCategory.VIDEO)
        controller.setCategorySearchQuery("lake")
        controller.select(FileCategory.IMAGE)
        release.complete(Unit)
        controller.categoryLoading.first { !it }
        assertEquals(listOf(files[0]), controller.categoryFiles.value)
        controller.select(FileCategory.PDF)
        assertFalse(controller.categoryLoading.value)
        assertEquals(listOf(files[2]), controller.categoryFiles.value)
        controller.select(null)
        assertEquals(3, controller.categoryFiles.value.size)
        controller.select(FileCategory.AUDIO)
        assertTrue(controller.categoryFiles.value.isEmpty())
        controller.setCategorySearchQuery("")
        controller.categoryLoading.first { !it }
        prefs = prefs.copy(sortAscending = false)
        controller.resort()
        controller.categoryLoading.first { !it }
        controller.select(FileCategory.IMAGE)
        assertEquals(listOf(files[1], files[0]), controller.categoryFiles.value)
        controller.ensureLoaded()
        assertEquals(1, reads)
    }

    @Test fun homeStartsUnfilteredAndPublishesCountsFromTheWholeCatalog() = runTest {
        var catalog = files
        var counts = emptyMap<FileCategory, Int>()
        val controller = CategoryController(this, { catalog }, { AppPreferences() }, { msg, _ -> error(msg) }) {
            counts = it.associate { summary -> summary.category to summary.count }
        }
        controller.open(null, "town")
        controller.categoryLoading.first { !it }
        assertEquals(listOf(files[1]), controller.categoryFiles.value)
        assertEquals(2, counts[FileCategory.IMAGE])
        controller.select(FileCategory.PDF)
        assertTrue(controller.categoryFiles.value.isEmpty())
        controller.open(FileCategory.PDF)
        controller.categoryLoading.first { !it }
        assertEquals("", controller.categorySearchQuery.value)
        assertEquals(listOf(files[2]), controller.categoryFiles.value)
        catalog = files + file("new.pdf")
        controller.reload()
        controller.categoryLoading.first { !it }
        assertEquals(2, counts[FileCategory.PDF])
        assertEquals(2, controller.categoryFiles.value.size)
    }

    @Test fun deletionUpdatesEveryGroupUntilAnExplicitRefreshOrInvalidation() = runTest {
        var reads = 0
        val controller = CategoryController(this, { reads++; files }, { AppPreferences() }, { msg, _ -> error(msg) })
        controller.select(FileCategory.IMAGE)
        controller.categoryLoading.first { !it }
        controller.prune(setOf(files[0].path, files[2].path))
        assertEquals(listOf(files[1]), controller.categoryFiles.value)
        controller.select(FileCategory.PDF)
        assertTrue(controller.categoryFiles.value.isEmpty())
        controller.select(null)
        assertEquals(2, controller.categoryFiles.value.size)
        assertEquals(1, reads)
        controller.reload()
        controller.categoryLoading.first { !it }
        assertEquals(4, controller.categoryFiles.value.size)
        assertEquals(2, reads)
        controller.invalidate()
        assertTrue(controller.categoryFiles.value.isEmpty())
        controller.ensureLoaded()
        controller.categoryLoading.first { !it }
        assertEquals(3, reads)
    }
}
