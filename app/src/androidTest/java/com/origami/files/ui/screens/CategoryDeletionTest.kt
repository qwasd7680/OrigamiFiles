package com.origami.files.ui.screens

import android.app.Application
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.data.StorageRepository
import com.origami.files.ui.components.AppDestination
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test

class CategoryDeletionTest {
    private fun withCategory(block: suspend (MainViewModel, List<File>) -> Unit) = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val storage = StorageRepository(app)
        assumeFalse("This test uses the app sandbox as its category root", storage.hasAllFilesAccess())
        val root = File(storage.primaryRootPath())
        val prefix = "category-${System.nanoTime()}-"
        val files = List(4) { File(root, "$prefix$it.txt") }
        val store = ViewModelStore()
        try {
            files.take(3).forEach { it.writeText("test") }
            withContext(Dispatchers.Main) {
                val factory = ViewModelProvider.AndroidViewModelFactory(app)
                val vm = ViewModelProvider(store, factory)[MainViewModel::class.java]
                val categories = vm.categories
                withTimeout(15_000) {
                    vm.browser.first { state -> state.items.any { it.path == files[0].path } }
                    vm.openCategory(null)
                    categories.setCategorySearchQuery(prefix)
                    categories.categoryLoading.first { !it }
                    assertEquals(3, categories.categoryFiles.value.size)
                    block(vm, files)
                }
            }
        } finally {
            withContext(Dispatchers.Main) { store.clear() }
            File(files[0], "child.txt").delete()
            files.forEach { it.delete() }
        }
    }

    @Test fun deletionPrunesFilteredAndCachedResultsWithoutRescanning() = withCategory { vm, files ->
        val categories = vm.categories
        val paths = files.map { it.path }
        fun matches() = categories.categoryFiles.value.map { it.path }.filter { it in paths }
        // Only a full rescan would discover this new file.
        withContext(Dispatchers.IO) { files.last().writeText("added later") }
        vm.deletePaths(paths.take(2))
        vm.isDeleting.first { !it }
        vm.browser.first { state -> state.items.any { it.path == files.last().path } }
        assertNull(withTimeoutOrNull(900) { categories.categoryLoading.first { it } })
        assertEquals(listOf(files[2].path), matches())
        assertFalse(files[0].exists())
        assertFalse(files[1].exists())
        categories.setCategorySearchQuery("")
        categories.categoryLoading.first { !it }
        assertEquals(listOf(files[2].path), matches())
        categories.reload()
        categories.categoryLoading.first { !it }
        assertEquals(paths.drop(2).toSet(), matches().toSet())
    }

    @Test fun changesAtSelectedPathsAreSkippedAndBrowserSelectionSurvives() = withCategory { vm, files ->
        val child = File(files[0], "child.txt")
        withContext(Dispatchers.IO) {
            check(files[0].delete() && files[0].mkdir())
            child.writeText("keep")
            files[1].writeText("replacement")
        }
        vm.deletePaths(files.take(3).map { it.path })
        vm.navigateTo(AppDestination.FILES)
        vm.directory.toggleSelection(files[1].path)
        vm.isDeleting.first { !it }
        assertTrue(child.isFile)
        assertTrue(files[1].isFile)
        assertFalse(files[2].exists())
        assertTrue(files[1].path in vm.browser.value.selectedPaths)
        assertEquals(files.take(2).map { it.path }.toSet(), vm.categories.categoryFiles.value.map { it.path }.toSet())
    }

    @Test fun continuedTypingDoesNotBlockDeletionOrRestoreTheDeletedFile() = withCategory { vm, files ->
        val categories = vm.categories
        vm.deletePaths(listOf(files[0].path))
        repeat(12) {
            categories.setCategorySearchQuery("query$it")
            delay(100)
        }
        assertFalse(vm.isDeleting.value)
        categories.setCategorySearchQuery("")
        categories.categoryLoading.first { !it }
        assertFalse(categories.categoryFiles.value.any { it.path == files[0].path })
    }

    @Test fun missingFileLeavesCacheAndFullScanAllowsReusedPaths() = withCategory { vm, files ->
        val categories = vm.categories
        withContext(Dispatchers.IO) { check(files[0].delete()) }
        vm.deletePaths(listOf(files[0].path))
        vm.isDeleting.first { !it }
        assertFalse(categories.categoryFiles.value.any { it.path == files[0].path })
        vm.deletePaths(listOf(files[1].path))
        categories.setCategorySearchQuery(files[1].name)
        vm.isDeleting.first { !it }
        withContext(Dispatchers.IO) { files[1].writeText("recreated") }
        categories.reload()
        categories.categoryLoading.first { !it }
        assertEquals(files[1].path, categories.categoryFiles.value.single().path)
    }
}
