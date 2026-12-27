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
import kotlinx.coroutines.flow.update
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

    fun select(category: FileCategory?) {
        _selectedCategory.value = category
        reload()
    }

    fun reload() {
        snapshot = null
        loadCategoryFiles()
    }

    suspend fun prune(deleted: Set<String>) {
        categoryLoadJob?.cancel()
        _categoryLoading.value = false
        val before = snapshot.also { snapshot = null }
        val prevJob = categoryLoadJob
        val filtered = withContext(Dispatchers.Default) {
            _categoryFiles.update { StorageScanPruner.pruneNormalizedItems(it, deleted) }
            before?.let { StorageScanPruner.pruneNormalizedItems(it, deleted) }
        }
        if (categoryLoadJob === prevJob) snapshot = filtered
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
                val sorted = snapshot ?: run {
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
                _categoryFiles.value = withContext(Dispatchers.Default) { sorted.matchingNames(query) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _categoryFiles.value = emptyList()
                showBanner(AppStrings.get(R.string.banner_cat_read_fail), BannerTone.ERROR)
            } finally {
                if (coroutineContext[Job]?.isActive == true) _categoryLoading.value = false
            }
        }
    }
}
