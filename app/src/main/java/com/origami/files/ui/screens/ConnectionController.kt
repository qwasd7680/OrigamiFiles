package com.origami.files.ui.screens

import com.origami.files.data.BannerTone
import com.origami.files.data.FileItem
import com.origami.files.data.PreferencesRepository
import com.origami.files.data.RemoteFiles
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.TransferManager
import com.origami.files.data.validLeaf
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
            showBanner("无法安全保存连接，原配置未更改", BannerTone.ERROR)
            false
        }

    fun saveSmbConnection(config: SmbConnectionConfig, openAfterSave: Boolean = false) {
        scope.launch {
            if (!changeConnections { old ->
                if (old.any { it.id == config.id }) old.map { if (it.id == config.id) config else it }
                else old + config
            }) return@launch
            showBanner("已保存 ${config.protocol.label} 连接：${config.displayLabel}", BannerTone.SUCCESS)
            if (openAfterSave) {
                openSaved(config)
            }
        }
    }

    fun downloadSmbFile(item: FileItem) {
        val smbCfg = browser.value.activeSmbConfig
            ?: item.smbConnectionId?.let { id -> remoteFiles.config(id) }
            ?: return
        val relPath = item.smbRelativePath ?: return
        if (item.isDirectory) {
            showBanner("暂不支持直接下载整个远程文件夹", BannerTone.WARNING)
            return
        }
        val dlDir = File(
            android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS),
            "Origami Files",
        )
        if (!validLeaf(item.name)) return
        val target = File(dlDir, item.name)
        transferManager.downloadRemote(
            title = item.name,
            category = item.category,
            totalBytes = item.sizeBytes,
            destFile = target,
        ) { temp, onBytes, isCancelled ->
            remoteFiles[smbCfg.protocol].downloadToLocal(smbCfg, relPath, temp, onBytes = onBytes, isCancelled = isCancelled)
        }
        showBanner("已加入下载队列：${item.name}", BannerTone.INFO)
    }

    fun deleteSmbConnection(id: String) {
        scope.launch {
            if (!changeConnections { old -> old.filterNot { it.id == id } }) return@launch
            withContext(Dispatchers.IO) { remoteFiles.close(id) }
            onDeleted(id)
            showBanner("已删除远程连接", BannerTone.INFO)
        }
    }

    suspend fun testSmbConnection(config: SmbConnectionConfig): Result<Int> =
        remoteFiles[config.protocol].testConnection(config)
}
