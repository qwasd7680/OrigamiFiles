package com.origami.files.ui.screens

import com.origami.files.R
import com.origami.files.data.*
import com.origami.files.i18n.AppStrings
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal class StorageController(
    private val scope: CoroutineScope,
    private val storageRepository: StorageRepository,
    private val showBanner: (String, BannerTone) -> Unit,
    private val pruneDeletedFromState: suspend (List<String>) -> Unit,
) {
    private val _volumes = MutableStateFlow<List<StorageVolumeInfo>>(emptyList())
    val volumes: StateFlow<List<StorageVolumeInfo>> = _volumes.asStateFlow()
    private val _categorySummaries = MutableStateFlow<List<CategorySummary>>(emptyList())
    val categorySummaries: StateFlow<List<CategorySummary>> = _categorySummaries.asStateFlow()
    private val _recentFiles = MutableStateFlow<List<FileItem>>(emptyList())
    val recentFiles: StateFlow<List<FileItem>> = _recentFiles.asStateFlow()
    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()
    private val _scanResult = MutableStateFlow<StorageScanResult?>(null)
    val scanResult: StateFlow<StorageScanResult?> = _scanResult.asStateFlow()
    private val _activeInsightKind = MutableStateFlow<StorageInsightKind?>(null)
    val activeInsightKind: StateFlow<StorageInsightKind?> = _activeInsightKind.asStateFlow()
    private val deletedDuringScan = mutableSetOf<String>()
    private var refreshJob: Job? = null
    private var scanJob: Job? = null

    fun openStorageInsight(kind: StorageInsightKind) {
        _activeInsightKind.value = kind
        val cached = _scanResult.value
        if (cached == null && !_isScanning.value) { triggerStorageScan(); return }
        if (cached != null && !_isScanning.value) scope.launch {
            val missing = withContext(Dispatchers.IO) {
                (cached.largeFiles + cached.cleanableFiles).asSequence().map { it.path }.distinct().filter { !File(it).exists() }.toList()
            }
            if (missing.isNotEmpty()) {
                pruneDeletedFromState(missing)
                _volumes.value = withContext(Dispatchers.IO) { storageRepository.getStorageVolumes() }
            }
        }
    }

    fun closeStorageInsight() { _activeInsightKind.value = null }

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            launch { _volumes.value = withContext(Dispatchers.IO) { storageRepository.getStorageVolumes() } }
            launch { _categorySummaries.value = storageRepository.loadCategorySummaries() }
            launch { _recentFiles.value = storageRepository.loadRecentFiles(10) }
        }
    }

    fun toggleStorageScan() {
        if (_isScanning.value) { scanJob?.cancel(); scanJob = null; _isScanning.value = false } else triggerStorageScan()
    }

    fun triggerStorageScan() {
        if (_isScanning.value) return
        scanJob = scope.launch {
            deletedDuringScan.clear()
            _isScanning.value = true
            try {
                val started = System.nanoTime()
                var result = storageRepository.runQuickScan()
                val elapsed = (System.nanoTime() - started) / 1_000_000L
                if (elapsed < 900L) delay(900L - elapsed)
                while (deletedDuringScan.isNotEmpty()) {
                    val batch = deletedDuringScan.toSet().also { deletedDuringScan.clear() }
                    result = withContext(Dispatchers.Default) { StorageScanPruner.pruneNormalized(result, batch) }
                }
                _scanResult.value = result
                showBanner(AppStrings.get(R.string.banner_scan_done, result.largeFilesCount, result.tempFilesCount), BannerTone.SUCCESS)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showBanner(e.message ?: AppStrings.get(R.string.player_load_failed), BannerTone.ERROR)
            } finally {
                if (scanJob == coroutineContext[Job]) _isScanning.value = false
            }
        }
    }

    suspend fun prune(deleted: Set<String>) {
        if (_isScanning.value) deletedDuringScan.addAll(deleted)
        withContext(Dispatchers.Default) {
            _scanResult.update { it?.let { s -> StorageScanPruner.pruneNormalized(s, deleted) } }
            _recentFiles.update { StorageScanPruner.pruneNormalizedItems(it, deleted) }
        }
    }

    fun rename(item: FileItem, newName: String) {
        if (_scanResult.value == null && !_isScanning.value) return
        val root = StorageScanPruner.normalizePath(storageRepository.primaryRootPath())
        if (!StorageScanPruner.normalizePath(item.path).startsWith("$root/")) return
        _scanResult.update { it?.let { s -> StorageScanPruner.renameInScan(s, item.path, newName, item, storageRepository::guessMimeType) } }
        if (_isScanning.value) { scanJob?.cancel(); _isScanning.value = false; triggerStorageScan() }
    }
}
