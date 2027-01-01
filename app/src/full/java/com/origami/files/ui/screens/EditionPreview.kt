package com.origami.files.ui.screens

import android.app.Application
import android.os.Environment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.apk.ApkKeystoreManager
import com.origami.files.ui.screens.preview.ApkToolkitScreen
import com.origami.files.ui.theme.FileCategory
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class ToolkitPreview(
    val item: FileItem,
    val prepare: suspend () -> Result<Pair<FileItem, File>>,
) : PreviewRequest

internal fun MainViewModel.createApkAction() = ApkExtraAction(R.string.apk_toolkit_btn) { item ->
    previews.openPreparedApk(item) { load ->
        ToolkitPreview(item) {
            withContext(Dispatchers.IO) {
                runCatching { load() to outputDirectory(item) }
            }
        }
    }
}

private fun MainViewModel.outputDirectory(item: FileItem): File {
    if (!item.isRemoteSmb && !item.isRootProtected && !item.isVirtualZipEntry) {
        File(item.path).parentFile
            ?.takeIf { !storageRepository.previewCache.contains(it) && it.isDirectory && it.canWrite() }
            ?.let { return it }
    }
    val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    return File(downloads, "OrigamiFiles").apply { mkdirs() }
}

@Composable
internal fun EditionPreview(preview: PreviewRequest, viewModel: MainViewModel) {
    if (preview !is ToolkitPreview) return
    val manager = remember(viewModel) { ApkKeystoreManager(viewModel.getApplication<Application>().filesDir) }
    ApkToolkitScreen(
        item = preview.item,
        keystoreManager = manager,
        prepareLocalApk = preview.prepare,
        onInstallOutput = viewModel::installFromTools,
        onAnalyzeOutput = { file ->
            viewModel.previews.openApkAnalysis(
                FileItem(file.absolutePath, file.name, false, file.length(), file.lastModified(), FileCategory.APK),
            )
        },
        onLocateOutput = { file ->
            viewModel.previews.closePreview()
            file.parent?.let { viewModel.openDirectory(it) }
        },
        onOutputCreated = viewModel::onFileCreated,
        onClose = viewModel.previews::closePreview,
    )
}

internal fun editionLibraries(): Array<OssComp> = arrayOf(
    OssComp(
        name = "HatchZip",
        version = "b65cdd0",
        license = "MIT",
        category = OssCat.NETWORK,
        descRes = R.string.archive_oss_hatchzip,
        url = "https://github.com/xevrion/hatchzip",
        accent = Color(0xFFAC8E68),
    ),
    OssComp(
        name = "Android apksig",
        version = "9.4.1",
        license = "Apache-2.0",
        category = OssCat.NETWORK,
        descRes = R.string.about_oss_apksig,
        url = "https://android.googlesource.com/platform/tools/apksig",
        accent = Color(0xFF34C759),
    ),
    OssComp(
        name = "ARSCLib",
        version = "1.4.0",
        license = "Apache-2.0",
        category = OssCat.NETWORK,
        descRes = R.string.about_oss_arsclib,
        url = "https://github.com/REAndroid/ARSCLib",
        accent = Color(0xFFFF9500),
    ),
)
