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
    private val _detailExif = MutableStateFlow<ExifMetadata?>(null)
    val detailExif: StateFlow<ExifMetadata?> = _detailExif.asStateFlow()
    private val _detailMediaMeta = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val detailMediaMeta: StateFlow<List<Pair<String, String>>> = _detailMediaMeta.asStateFlow()
    private var metadataJob: Job? = null

    fun showDetails(item: FileItem) {
        dismissDetails()
        _detailItem.value = item
        _detailExif.value = null
        _detailMediaMeta.value = emptyList()
        if (item.isDirectory || item.isVirtualZipEntry || item.isRemoteSmb || item.isRootProtected) return
        metadataJob = scope.launch {
            when (item.category) {
                FileCategory.IMAGE -> _detailExif.value = storageRepository.readExif(item.path)
                FileCategory.VIDEO, FileCategory.AUDIO -> {
                    _detailMediaMeta.value = storageRepository.readMediaMetadata(item.path)
                }
                else -> Unit
            }
        }
    }

    fun dismissDetails() {
        metadataJob?.cancel()
        _detailItem.value = null
    }
}
