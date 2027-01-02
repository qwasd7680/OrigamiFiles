package com.origami.files.ui.screens

import com.origami.files.R
import com.origami.files.data.AppPreferences
import com.origami.files.data.BannerTone
import com.origami.files.data.CategorySummary
import com.origami.files.data.FileItem
import com.origami.files.data.FileSorter
import com.origami.files.data.StorageScanPruner
import com.origami.files.data.matchingNames
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.theme.FileCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class CategoryController(
    private val scope: CoroutineScope,
    private val loadFiles: suspend () -> List<FileItem>,
    private val currentSettings: suspend () -> AppPreferences,
    private val showBanner: (String, BannerTone) -> Unit,
    private val onCatalogLoaded: (List<CategorySummary>) -> Unit = {},
) {
    private val _selectedCategory = MutableStateFlow<FileCategory?>(null)
    val selectedCategory: StateFlow<FileCategory?> = _selectedCategory.asStateFlow()
    private val _categorySearchQuery = MutableStateFlow("")
    val categorySearchQuery: StateFlow<String> = _categorySearchQuery.asStateFlow()
    private val _categoryFiles = MutableStateFlow<List<FileItem>>(emptyList())
    val categoryFiles: StateFlow<List<FileItem>> = _categoryFiles.asStateFlow()
    private val _categoryLoading = MutableStateFlow(false)
    val categoryLoading: StateFlow<Boolean> = _categoryLoading.asStateFlow()
    private var categoryLoadJob: Job? = null
    private var snapshot: Snapshot? = null
    private val deletedDuringLoad = mutableSetOf<String>()
    private var sortPending = false

    // Build the groups off the UI thread. They share FileItem instances and preserve the sorted order.
    private class Snapshot(val all: List<FileItem>, query: String) {
        private val matches = all.matchingNames(query)
        private val groups = matches.groupBy { it.category }

        operator fun get(category: FileCategory?) = if (category == null) matches else groups[category].orEmpty()
    }

    /** External entry points start a new search. In-page chips keep the current query. */
    fun open(category: FileCategory?, query: String = "") {
        setCategorySearchQuery(query)
        select(category)
    }

    fun select(category: FileCategory?) {
        _selectedCategory.value = category
        snapshot?.let { _categoryFiles.value = it[category] }
        ensureLoaded()
    }

    fun ensureLoaded() {
        if (snapshot == null && !_categoryLoading.value) loadCategoryFiles()
    }

    fun invalidate() {
        categoryLoadJob?.cancel()
        categoryLoadJob = null
        deletedDuringLoad.clear()
        snapshot = null
        _categoryLoading.value = false
        _categoryFiles.value = emptyList()
    }

    fun reload() {
        invalidate()
        loadCategoryFiles()
    }

    fun resort() {
        sortPending = true
        if (snapshot != null && !_categoryLoading.value) loadCategoryFiles()
    }

    suspend fun prune(deleted: Set<String>) {
        // Don't block deletion on a debounced search or cancel a new category scan.
        while (true) {
            if (_categoryLoading.value) {
                deletedDuringLoad.addAll(deleted)
                return
            }
            val load = categoryLoadJob
            val before = snapshot ?: return
            val query = _categorySearchQuery.value
            val filtered = withContext(Dispatchers.Default) {
                val kept = StorageScanPruner.pruneNormalizedItems(before.all, deleted)
                if (kept === before.all) before else Snapshot(kept, query)
            }
            if (load !== categoryLoadJob || before !== snapshot) continue
            snapshot = filtered
            _categoryFiles.value = filtered[_selectedCategory.value]
            return
        }
    }

    fun setCategorySearchQuery(query: String) {
        if (query == _categorySearchQuery.value) return
        _categorySearchQuery.value = query
        if (!_categoryLoading.value) loadCategoryFiles(debounce = query.isNotBlank())
    }

    private fun loadCategoryFiles(debounce: Boolean = false) {
        _categoryLoading.value = true
        categoryLoadJob = scope.launch {
            try {
                // Selection and search changes share the in-flight scan, even on the first visit.
                val fresh = snapshot == null
                var sorted = snapshot?.all ?: loadFiles().also { sortPending = true }
                while (true) {
                    val query = _categorySearchQuery.value
                    if (debounce && query.isNotBlank()) {
                        delay(250)
                        if (query != _categorySearchQuery.value) continue
                    }
                    val prefs = if (sortPending) {
                        sortPending = false
                        currentSettings()
                    } else null
                    val deleted = deletedDuringLoad.toSet()
                    deletedDuringLoad.clear()
                    var summaries: List<CategorySummary>? = null
                    val next = withContext(Dispatchers.Default) {
                        val kept = StorageScanPruner.pruneNormalizedItems(sorted, deleted)
                        val items = if (prefs == null) kept else FileSorter.sort(
                            items = kept,
                            field = prefs.sortField,
                            ascending = prefs.sortAscending,
                            smartNumericSort = prefs.smartNumericSort,
                        ).items
                        // Count the full scan, not just the visible search results.
                        if (fresh) {
                            val counts = IntArray(FileCategory.entries.size)
                            val sizes = LongArray(counts.size)
                            for (file in items) {
                                counts[file.category.ordinal]++
                                sizes[file.category.ordinal] += file.sizeBytes
                            }
                            summaries = FileCategory.browseCategories.map { cat ->
                                CategorySummary(cat, counts[cat.ordinal], sizes[cat.ordinal])
                            }
                        }
                        Snapshot(items, query)
                    }
                    sorted = next.all
                    if (sortPending || deletedDuringLoad.isNotEmpty() || query != _categorySearchQuery.value) continue
                    snapshot = next
                    summaries?.let(onCatalogLoaded)
                    _categoryFiles.value = next[_selectedCategory.value]
                    break
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                deletedDuringLoad.clear()
                snapshot = null
                _categoryFiles.value = emptyList()
                showBanner(AppStrings.get(R.string.banner_cat_read_fail), BannerTone.ERROR)
            } finally {
                if (coroutineContext[Job]?.isActive == true) _categoryLoading.value = false
            }
        }
    }
}
