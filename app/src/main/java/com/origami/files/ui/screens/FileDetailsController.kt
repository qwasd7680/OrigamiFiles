package com.origami.files.ui.screens

import com.origami.files.data.ExifMetadata
import com.origami.files.data.FileItem
import com.origami.files.data.StorageRepository
import com.origami.files.ui.theme.FileCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class FileDetailsController(
    private val scope: CoroutineScope,
    private val storageRepository: StorageRepository,
) {
    private val _detailItem = MutableStateFlow<FileItem?>(null)
    val detailItem: StateFlow<FileItem?> = _detailItem.asStateFlow()

    private val _detailMd5 = MutableStateFlow<String?>(null)
    val detailMd5: StateFlow<String?> = _detailMd5.asStateFlow()

    private val _detailMd5Loading = MutableStateFlow(false)
    val detailMd5Loading: StateFlow<Boolean> = _detailMd5Loading.asStateFlow()

    private val _detailExif = MutableStateFlow<ExifMetadata?>(null)
    val detailExif: StateFlow<ExifMetadata?> = _detailExif.asStateFlow()

    private val _detailMediaMeta = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val detailMediaMeta: StateFlow<List<Pair<String, String>>> = _detailMediaMeta.asStateFlow()

    private var metadataJob: Job? = null
    private var checksumJob: Job? = null

    fun showDetails(item: FileItem) {
        dismissDetails()
        _detailItem.value = item
        _detailMd5.value = null
        _detailMd5Loading.value = false
        _detailExif.value = null
        _detailMediaMeta.value = emptyList()
        if (!item.isDirectory && !item.isVirtualZipEntry && !item.isRemoteSmb && !item.isRootProtected) {
            metadataJob = scope.launch {
                when (item.category) {
                    FileCategory.IMAGE -> _detailExif.value = storageRepository.readExif(item.path)
                    FileCategory.VIDEO, FileCategory.AUDIO -> _detailMediaMeta.value = storageRepository.readMediaMetadata(item.path)
                    else -> {}
                }
            }
        }
    }

    fun dismissDetails() {
        metadataJob?.cancel()
        checksumJob?.cancel()
        _detailItem.value = null
        _detailMd5Loading.value = false
    }

    fun computeDetailMd5() {
        val item = _detailItem.value ?: return
        if (item.isDirectory || item.isVirtualZipEntry || item.isRemoteSmb || item.isRootProtected || _detailMd5Loading.value) return
        checksumJob = scope.launch {
            _detailMd5Loading.value = true
            storageRepository.computeMd5(item.path)
                .onSuccess { _detailMd5.value = it }
                .onFailure { _detailMd5.value = "计算失败" }
            _detailMd5Loading.value = false
        }
    }
}
