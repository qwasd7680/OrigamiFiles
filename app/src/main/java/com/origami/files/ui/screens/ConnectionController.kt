package com.origami.files.ui.screens

import android.os.Environment
import com.origami.files.R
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
import com.origami.files.i18n.AppStrings
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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

    fun openAddSmbSheet() {
        _editingSmbSheet.value = true to null
    }

    fun openEditSmbSheet(config: SmbConnectionConfig) {
        _editingSmbSheet.value = true to config
    }

    fun closeSmbSheet() {
        _editingSmbSheet.value = false to null
    }

    private suspend fun changeConnections(
        transform: (List<SmbConnectionConfig>) -> List<SmbConnectionConfig>,
    ): Boolean = try {
        preferencesRepository.updateConnections(transform)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        showBanner(AppStrings.get(R.string.banner_conn_save_fail), BannerTone.ERROR)
        false
    }

    fun saveSmbConnection(config: SmbConnectionConfig, openAfterSave: Boolean = false) = scope.launch {
        val updated = changeConnections { old ->
            if (old.any { it.id == config.id }) old.map { if (it.id == config.id) config else it }
            else old + config
        }
        if (!updated) return@launch
        showBanner(
            AppStrings.get(R.string.banner_conn_saved, config.protocol.label, config.displayLabel),
            BannerTone.SUCCESS,
        )
        if (openAfterSave) {
            val saved = preferencesRepository.preferencesFlow.first()
            if (config in saved.smbConnections) {
                withContext(Dispatchers.IO) { remoteFiles.register(saved.smbConnections) }
                openSaved(config)
            }
        }
    }

    fun downloadSmbItems(paths: List<String>) {
        if (paths.isEmpty()) return
        val byPath = browser.value.items.associateBy { it.path }
        val targets = paths.mapNotNull(byPath::get).filter { it.isRemoteSmb }
        targets.forEach { downloadSmbFile(it, announce = targets.size == 1) }
        if (targets.size > 1) {
            showBanner(AppStrings.get(R.string.banner_dl_queued_multi, targets.size), BannerTone.INFO)
        }
    }

    fun downloadSmbFile(item: FileItem, announce: Boolean = true) {
        val cfg = remoteFiles.configFor(item, browser.value.activeSmbConfig) ?: return
        val relPath = item.smbRelativePath ?: return
        if (!validLeaf(item.name)) return
        val dlDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Origami Files",
        )
        if (!item.isDirectory) {
            transferManager.downloadRemote(
                title = item.name,
                category = item.category,
                totalBytes = item.sizeBytes,
                destFile = File(dlDir, item.name),
            ) { temp, onBytes, cancelled ->
                remoteFiles[cfg.protocol].downloadToLocal(
                    config = cfg,
                    remotePath = relPath,
                    destFile = temp,
                    onBytes = onBytes,
                    isCancelled = cancelled,
                )
            }
            if (announce) showBanner(AppStrings.get(R.string.banner_dl_queued_file, item.name), BannerTone.INFO)
            return
        }
        transferManager.downloadRemoteFolder(
            title = item.name,
            destDir = File(dlDir, item.name),
        ) { rootDir, onTotalBytes, onBytes, isCancelled ->
            suspend fun checkActive() {
                currentCoroutineContext().ensureActive()
                if (isCancelled()) throw CancellationException(AppStrings.get(R.string.err_download_cancelled))
            }
            val repo = remoteFiles[cfg.protocol]
            val visited = mutableSetOf<String>()
            val queue = ArrayDeque<Triple<String, File, Int>>().apply {
                addLast(Triple(SmbPathUtils.normalize(relPath), rootDir, 0))
            }
            val files = mutableListOf<Triple<String, File, Long>>()
            val dirs = mutableListOf<File>()
            var totalBytes = 0L
            while (queue.isNotEmpty()) {
                checkActive()
                val (curRemote, curLocal, depth) = queue.removeFirst()
                if (depth > 16 || !visited.add(curRemote)) continue
                dirs.add(curLocal)
                repo.listDirectory(
                    config = cfg,
                    remotePath = curRemote,
                    showHidden = true,
                    sortField = SortField.NAME,
                    sortAscending = true,
                    smartNumericSort = false,
                ).getOrThrow().forEach { child ->
                    val childRel = child.smbRelativePath ?: return@forEach
                    if (!validLeaf(child.name)) return@forEach
                    val localChild = File(curLocal, child.name)
                    if (child.isDirectory) {
                        queue.addLast(Triple(SmbPathUtils.normalize(childRel), localChild, depth + 1))
                    } else {
                        val sz = child.sizeBytes.coerceAtLeast(0L)
                        files.add(Triple(childRel, localChild, sz))
                        totalBytes += sz
                    }
                }
            }
            onTotalBytes(totalBytes)
            dirs.forEach { it.mkdirs() }
            files.forEach { (childRemote, target, expectedSize) ->
                checkActive()
                target.parentFile?.mkdirs()
                StagedOutput(target).use { stage ->
                    repo.downloadToLocal(
                        config = cfg,
                        remotePath = childRemote,
                        destFile = stage.file,
                        onBytes = onBytes,
                        isCancelled = isCancelled,
                    ).getOrThrow()
                    currentCoroutineContext().ensureActive()
                    check(expectedSize <= 0L || stage.file.length() == expectedSize) {
                        "${AppStrings.get(R.string.err_file_size_mismatch)}: ${target.name}"
                    }
                    stage.publish()
                }
            }
            files.size
        }
        if (announce) showBanner(AppStrings.get(R.string.banner_dl_queued_folder, item.name), BannerTone.INFO)
    }

    fun deleteSmbConnection(id: String) = scope.launch {
        if (!changeConnections { it.filterNot { c -> c.id == id } }) return@launch
        withContext(Dispatchers.IO) { remoteFiles.close(id) }
        onDeleted(id)
        showBanner(AppStrings.get(R.string.banner_conn_deleted), BannerTone.INFO)
    }

    suspend fun testSmbConnection(config: SmbConnectionConfig): Result<Int> =
        remoteFiles[config.protocol].testConnection(config)
}
