package com.origami.files.ui.screens

import com.origami.files.R
import com.origami.files.data.BannerTone
import com.origami.files.data.FileItem
import com.origami.files.data.FileSorter
import com.origami.files.data.PreferencesRepository
import com.origami.files.data.StorageRepository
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
    private val storageRepository: StorageRepository,
    private val preferencesRepository: PreferencesRepository,
    private val showBanner: (String, BannerTone) -> Unit,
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
    private var snapshot: List<FileItem>? = null
    private val deletedDuringLoad = mutableSetOf<String>()

    fun select(category: FileCategory?) {
        _selectedCategory.value = category
        reload()
    }

    fun reload() {
        // A new scan can legitimately find a replacement at a previously deleted path.
        deletedDuringLoad.clear()
        snapshot = null
        loadCategoryFiles()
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
            val (filtered, visible) = withContext(Dispatchers.Default) {
                val kept = StorageScanPruner.pruneNormalizedItems(before, deleted)
                kept to kept.matchingNames(query)
            }
            if (load !== categoryLoadJob || before !== snapshot) continue
            snapshot = filtered
            _categoryFiles.value = visible
            return
        }
    }

    fun setCategorySearchQuery(query: String) {
        if (query == _categorySearchQuery.value) return
        _categorySearchQuery.value = query
        loadCategoryFiles(debounce = query.isNotBlank())
    }

    private fun loadCategoryFiles(debounce: Boolean = false) {
        categoryLoadJob?.cancel()
        val category = _selectedCategory.value
        val query = _categorySearchQuery.value
        categoryLoadJob = scope.launch {
            _categoryLoading.value = true
            try {
                if (debounce) delay(250)
                var sorted = snapshot ?: run {
                    val raw = storageRepository.loadFilesByCategory(category)
                    val prefs = preferencesRepository.currentSettings()
                    withContext(Dispatchers.Default) {
                        FileSorter.sort(
                            items = raw,
                            field = prefs.sortField,
                            ascending = prefs.sortAscending,
                            smartNumericSort = prefs.smartNumericSort,
                        ).items
                    }.also { snapshot = it }
                }
                var visible = withContext(Dispatchers.Default) { sorted.matchingNames(query) }
                // Keep the batch pending until a load actually publishes it. Searches can supersede one another.
                while (deletedDuringLoad.isNotEmpty()) {
                    val batch = deletedDuringLoad.toSet()
                    sorted = withContext(Dispatchers.Default) { StorageScanPruner.pruneNormalizedItems(sorted, batch) }
                    visible = withContext(Dispatchers.Default) { sorted.matchingNames(query) }
                    snapshot = sorted
                    deletedDuringLoad.removeAll(batch)
                }
                _categoryFiles.value = visible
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
