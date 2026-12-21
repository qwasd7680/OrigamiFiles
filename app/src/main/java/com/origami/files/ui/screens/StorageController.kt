package com.origami.files.ui.screens

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import com.origami.files.data.BannerTone
import com.origami.files.data.CategorySummary
import com.origami.files.data.FileItem
import com.origami.files.data.StorageInsightKind
import com.origami.files.data.StorageRepository
import com.origami.files.data.StorageScanPruner
import com.origami.files.data.StorageScanResult
import com.origami.files.data.StorageVolumeInfo
import java.io.File
import java.util.Collections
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

internal class StorageController(
    private val scope: CoroutineScope,
    private val storageRepository: StorageRepository,
    private val showBanner: (String, BannerTone) -> Unit,
    private val pruneDeletedFromState: (List<String>) -> Unit,
) {
    private val _volumes = MutableStateFlow<List<StorageVolumeInfo>>(emptyList())
    val volumes: StateFlow<List<StorageVolumeInfo>> = _volumes.asStateFlow()

    private val _categorySummaries = MutableStateFlow<List<CategorySummary>>(emptyList())
    val categorySummaries: StateFlow<List<CategorySummary>> = _categorySummaries.asStateFlow()

    private val _recentFiles = MutableStateFlow<List<FileItem>>(emptyList())
    val recentFiles: StateFlow<List<FileItem>> = _recentFiles.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val deletedPathsDuringScan = Collections.synchronizedSet(HashSet<String>())

    private val _scanResult = MutableStateFlow<StorageScanResult?>(null)
    val scanResult: StateFlow<StorageScanResult?> = _scanResult.asStateFlow()

    private val _activeInsightKind = MutableStateFlow<StorageInsightKind?>(null)
    val activeInsightKind: StateFlow<StorageInsightKind?> = _activeInsightKind.asStateFlow()

    private var refreshJob: Job? = null
    fun openStorageInsight(kind: StorageInsightKind) {
        _activeInsightKind.value = kind
        val cached = _scanResult.value
        if (cached == null && !_isScanning.value) {
            triggerStorageScan()
        } else if (cached != null && !_isScanning.value) {
            scope.launch {
                val missing = withContext(Dispatchers.IO) {
                    (cached.largeFiles + cached.cleanableFiles)
                        .asSequence()
                        .map { it.path }
                        .distinct()
                        .filter { !File(it).exists() }
                        .toList()
                }
                if (missing.isNotEmpty()) {
                    pruneDeletedFromState(missing)
                    _volumes.value = withContext(Dispatchers.IO) { storageRepository.getStorageVolumes() }
                }
            }
        }
    }

    fun closeStorageInsight() { _activeInsightKind.value = null }

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            launch {
                _volumes.value = withContext(Dispatchers.IO) { storageRepository.getStorageVolumes() }
            }
            launch {
                _categorySummaries.value = storageRepository.loadCategorySummaries()
            }
            launch {
                _recentFiles.value = storageRepository.loadRecentFiles(10)
            }
        }
    }

    fun triggerStorageScan() {
        if (_isScanning.value) return
        scope.launch {
            deletedPathsDuringScan.clear()
            _isScanning.value = true
            val started = System.nanoTime()
            val rawResult = storageRepository.runQuickScan()
            val elapsed = (System.nanoTime() - started) / 1_000_000L
            if (elapsed < 900L) delay(900L - elapsed)
            val deletedSnapshot = synchronized(deletedPathsDuringScan) { deletedPathsDuringScan.toList() }
            val result = if (deletedSnapshot.isNotEmpty()) {
                StorageScanPruner.prune(rawResult, deletedSnapshot)
            } else {
                rawResult
            }
            _scanResult.value = result
            _isScanning.value = false
            showBanner(
                AppStrings.get(R.string.banner_scan_done, result.largeFilesCount, result.tempFilesCount),
                BannerTone.SUCCESS,
            )
        }
    }


    fun prune(deleted: List<String>) {
        if (_isScanning.value) deletedPathsDuringScan.addAll(deleted)
        _scanResult.update { current -> current?.let { StorageScanPruner.prune(it, deleted) } }
        _recentFiles.update { current -> StorageScanPruner.pruneItems(current, deleted) }
    }

    fun rename(path: String, newName: String) {
        _scanResult.update { current -> current?.let { StorageScanPruner.renameInScan(it, path, newName) } }
    }
}
