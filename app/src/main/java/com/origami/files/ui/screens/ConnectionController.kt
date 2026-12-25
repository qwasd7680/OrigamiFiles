package com.origami.files.ui.screens

import kotlinx.coroutines.flow.first
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import com.origami.files.data.BannerTone
import com.origami.files.data.FileItem
import com.origami.files.data.PreferencesRepository
import com.origami.files.data.RemoteFiles
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbPathUtils
import com.origami.files.data.SortField
import com.origami.files.data.StagedOutput
import com.origami.files.data.TransferManager
import com.origami.files.data.validLeaf
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class ConnectionController(
    private val scope: CoroutineScope,
    private val preferencesRepository: PreferencesRepository,
    private val remoteFiles: RemoteFiles,
    private val browser: StateFlow<BrowserState>,
    private val transferManager: TransferManager,
    private val showBanner: (String, BannerTone) -> Unit,
    private val openSaved: (SmbConnectionConfig) -> Unit,
    private val onDeleted: (String) -> Unit,
) {
    private val _editingSmbSheet = MutableStateFlow<Pair<Boolean, SmbConnectionConfig?>>(false to null)
    val editingSmbSheet: StateFlow<Pair<Boolean, SmbConnectionConfig?>> = _editingSmbSheet.asStateFlow()

    fun openAddSmbSheet() { _editingSmbSheet.value = true to null }
    fun openEditSmbSheet(config: SmbConnectionConfig) { _editingSmbSheet.value = true to config }
    fun closeSmbSheet() { _editingSmbSheet.value = false to null }

    private suspend fun changeConnections(transform: (List<SmbConnectionConfig>) -> List<SmbConnectionConfig>): Boolean =
        try {
            preferencesRepository.updateConnections(transform)
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            showBanner(AppStrings.get(R.string.banner_conn_save_fail), BannerTone.ERROR)
            false
        }

    fun saveSmbConnection(config: SmbConnectionConfig, openAfterSave: Boolean = false) {
        scope.launch {
            if (!changeConnections { old ->
                if (old.any { it.id == config.id }) old.map { if (it.id == config.id) config else it }
                else old + config
            }) return@launch
            showBanner(AppStrings.get(R.string.banner_conn_saved, config.protocol.label, config.displayLabel), BannerTone.SUCCESS)
            if (openAfterSave) {
                val saved = preferencesRepository.preferencesFlow.first()
                if (config in saved.smbConnections) {
                    withContext(Dispatchers.IO) { remoteFiles.register(saved.smbConnections) }
                    openSaved(config)
                }
            }
        }
    }

    fun downloadSmbItems(paths: List<String>) {
        if (paths.isEmpty()) return
        val itemsByPath = browser.value.items.associateBy { it.path }
        val targets = paths.mapNotNull { itemsByPath[it] }.filter { it.isRemoteSmb }
        for (item in targets) {
            downloadSmbFile(item, announce = targets.size == 1)
        }
        if (targets.size > 1) {
            showBanner(AppStrings.get(R.string.banner_dl_queued_multi, targets.size), BannerTone.INFO)
        }
    }

    fun downloadSmbFile(item: FileItem, announce: Boolean = true) {
        val smbCfg = remoteFiles.configFor(item, browser.value.activeSmbConfig)
            ?: return
        val relPath = item.smbRelativePath ?: return
        if (!validLeaf(item.name)) return

        val dlDir = File(
            android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS),
            "Origami Files",
        )

        if (item.isDirectory) {
            val destRoot = File(dlDir, item.name)
            transferManager.downloadRemoteFolder(
                title = item.name,
                destDir = destRoot,
            ) { rootDir, onTotalBytes, onBytes, isCancelled ->
                val repo = remoteFiles[smbCfg.protocol]
                val visited = mutableSetOf<String>()
                val queue = ArrayDeque<Triple<String, File, Int>>() // (remoteRel, localDir, depth)
                val filesToDownload = mutableListOf<Triple<String, File, Long>>() // (remoteRel, localFile, size)
                val emptyDirs = mutableListOf<File>()
                var discoveredBytes = 0L

                queue.addLast(Triple(SmbPathUtils.normalize(relPath), rootDir, 0))
                while (queue.isNotEmpty()) {
                    currentCoroutineContext().ensureActive()
                    if (isCancelled()) throw kotlinx.coroutines.CancellationException(AppStrings.get(R.string.err_download_cancelled))
                    val (curRemote, curLocal, depth) = queue.removeFirst()
                    if (depth > 16) continue
                    if (!visited.add(curRemote)) continue
                    emptyDirs.add(curLocal)
                    val children = repo.listDirectory(
                        config = smbCfg,
                        remotePath = curRemote,
                        showHidden = true,
                        sortField = SortField.NAME,
                        sortAscending = true,
                        smartNumericSort = false,
                    ).getOrThrow()
                    for (child in children) {
                        val childRel = child.smbRelativePath ?: continue
                        if (!validLeaf(child.name)) continue
                        val localChild = File(curLocal, child.name)
                        if (child.isDirectory) {
                            queue.addLast(Triple(SmbPathUtils.normalize(childRel), localChild, depth + 1))
                        } else {
                            filesToDownload.add(Triple(childRel, localChild, child.sizeBytes.coerceAtLeast(0L)))
                            discoveredBytes += child.sizeBytes.coerceAtLeast(0L)
                        }
                    }
                }

                onTotalBytes(discoveredBytes)
                for (dir in emptyDirs) {
                    dir.mkdirs()
                }
                var downloaded = 0
                for ((childRemote, localTarget, expectedSize) in filesToDownload) {
                    currentCoroutineContext().ensureActive()
                    if (isCancelled()) throw kotlinx.coroutines.CancellationException(AppStrings.get(R.string.err_download_cancelled))
                    localTarget.parentFile?.mkdirs()
                    StagedOutput(localTarget).use { stage ->
                        repo.downloadToLocal(
                            config = smbCfg,
                            remotePath = childRemote,
                            destFile = stage.file,
                            onBytes = onBytes,
                            isCancelled = isCancelled,
                        ).getOrThrow()
                        currentCoroutineContext().ensureActive()
                        check(expectedSize <= 0L || stage.file.length() == expectedSize) { "${AppStrings.get(R.string.err_file_size_mismatch)}: ${localTarget.name}" }
                        stage.publish()
                    }
                    downloaded++
                }
                downloaded
            }
            if (announce) showBanner(AppStrings.get(R.string.banner_dl_queued_folder, item.name), BannerTone.INFO)
            return
        }

        val target = File(dlDir, item.name)
        transferManager.downloadRemote(
            title = item.name,
            category = item.category,
            totalBytes = item.sizeBytes,
            destFile = target,
        ) { temp, onBytes, isCancelled ->
            remoteFiles[smbCfg.protocol].downloadToLocal(smbCfg, relPath, temp, onBytes = onBytes, isCancelled = isCancelled)
        }
        if (announce) showBanner(AppStrings.get(R.string.banner_dl_queued_file, item.name), BannerTone.INFO)
    }

    fun deleteSmbConnection(id: String) {
        scope.launch {
            if (!changeConnections { old -> old.filterNot { it.id == id } }) return@launch
            withContext(Dispatchers.IO) { remoteFiles.close(id) }
            onDeleted(id)
            showBanner(AppStrings.get(R.string.banner_conn_deleted), BannerTone.INFO)
        }
    }

    suspend fun testSmbConnection(config: SmbConnectionConfig): Result<Int> =
        remoteFiles[config.protocol].testConnection(config)
}
