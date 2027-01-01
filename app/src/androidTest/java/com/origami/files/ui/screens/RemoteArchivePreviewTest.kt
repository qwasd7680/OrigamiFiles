package com.origami.files.ui.screens

import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.BrowserBackAction
import com.origami.files.data.BrowserNavigationPolicy
import com.origami.files.data.FileItem
import com.origami.files.data.FtpSftpRepository
import com.origami.files.data.PreferencesRepository
import com.origami.files.data.RemoteEndpoint
import com.origami.files.data.RemoteFileRepository
import com.origami.files.data.RemoteFiles
import com.origami.files.data.RemoteProtocolCommon
import com.origami.files.data.RemoteRandomAccessHandle
import com.origami.files.data.RootRepository
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbRepository
import com.origami.files.data.SortField
import com.origami.files.data.StorageRepository
import com.origami.files.data.WebDavRepository
import com.origami.files.data.archive.RemoteArchive
import com.origami.files.ui.components.AppDestination
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class RemoteArchivePreviewTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val storage = StorageRepository(context)
    private val prefs = PreferencesRepository(context)
    private val config = SmbConnectionConfig(name = "QA", host = "127.0.0.1", shareName = "Library")
    private val origin = BrowserState(currentPath = "/local", activeSmbConfig = config, smbPath = "docs/sub")
    private val state = MutableStateFlow(origin)
    private val remote = RemoteFiles(SmbRepository(), FtpSftpRepository(context), WebDavRepository())

    private fun zip(text: String): ByteArray = ByteArrayOutputStream().apply {
        ZipOutputStream(this).use {
            it.putNextEntry(ZipEntry("資料/说明.txt"))
            it.write(text.toByteArray())
            it.closeEntry()
        }
    }.toByteArray()

    private var bytes = zip("first")
    private var modified = 1L
    private var opens = 0
    private var closes = 0
    private var listings = 0
    private var volumes = emptyMap<String, ByteArray>()
    private fun file(name: String = "Sample.ZIP") = RemoteProtocolCommon.toRemoteFileItem(
        config, "docs/sub/$name", name, false, (volumes[name] ?: bytes).size.toLong(), modified,
    )

    private val server = object : RemoteFileRepository by WebDavRepository() {
        override fun openRandomAccessProbe(
            connectionId: String,
            remotePath: String,
            knownLength: Long,
        ): RemoteRandomAccessHandle {
            val name = remotePath.substringAfterLast('/')
            check(connectionId == config.id && remotePath == file(name).smbRelativePath)
            opens++
            val payload = if (volumes.isEmpty()) bytes else volumes.getValue(name)
            return object : RemoteRandomAccessHandle {
                override val totalLength = payload.size.toLong()
                override fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int {
                    val n = minOf(length, 19, payload.size - offset.toInt())
                    if (n <= 0) return 0
                    payload.copyInto(buffer, destOffset, offset.toInt(), offset.toInt() + n)
                    return n
                }
                override fun close() { closes++ }
            }
        }

        override suspend fun downloadToLocal(
            config: SmbConnectionConfig,
            remotePath: String,
            destFile: File,
            onBytes: (Long) -> Unit,
            isCancelled: () -> Boolean,
        ): Result<File> {
            check(remotePath == "docs/sub/stream.gz") { "A seekable SMB archive must not be downloaded" }
            destFile.writeBytes(bytes)
            return Result.success(destFile)
        }

        override suspend fun listDirectory(
            config: SmbConnectionConfig,
            remotePath: String,
            showHidden: Boolean,
            sortField: SortField,
            sortAscending: Boolean,
            smartNumericSort: Boolean,
        ): Result<List<FileItem>> {
            check(remotePath == origin.smbPath)
            listings++
            return Result.success(if (volumes.isEmpty()) listOf(file()) else volumes.keys.map { file(it) })
        }
    }

    private fun CoroutineScope.controller() = PreviewController(
        this, storage, prefs, RootRepository(), remote, state,
        showBanner = { text, _ -> error(text) },
        closeInsight = {}, openDirectory = { error("Local path") },
        openZipArchive = { path, prefix, source ->
            state.value = state.value.enterArchive(path, prefix, AppDestination.FILES, source)
        },
        openSmbConnection = { _, _ -> error("Not an SMB directory") },
        showDetails = { error("An archive should not open the detail sheet") },
    )

    @Test fun tappingRemoteArchivesNavigatesImmediatelyAndKeepsTheServerOrigin() = runBlocking {
        remote.register(listOf(config))
        val previews = controller()
        for (name in listOf("a.zip", "a.7z", "a.RAR", "a.tar.gz", "a.zip.001", "a.part02.rar", "a.r00", "a.rar.001")) {
            state.value = origin
            val item = file(name)
            previews.openFileItem(item)
            val opened = state.value
            assertEquals(item.path, opened.activeZipPath)
            assertEquals(item, opened.remoteArchive?.item)
            assertFalse(opened.inSmbMode)
            assertTrue(opened.isLoading)
            assertFalse(opened.canExtractActiveArchive)
            assertNull(previews.activePreview.value)
            val child = opened.enterArchive(item.path, "folder/", AppDestination.FILES)
            assertSame(opened.remoteArchive, child.remoteArchive)
            val back = child.enterArchive(item.path, "", AppDestination.FILES)
            assertEquals(config, back.zipReturnSmbConfig)
            assertEquals(origin.smbPath, back.zipReturnSmbPath)
            assertEquals(BrowserBackAction.ExitZipToOrigin, BrowserNavigationPolicy.resolveBackAction(
                back.toLocation(), "/local", false,
            ))
        }
        val local = BrowserState().enterArchive("/local/sample.zip", "", AppDestination.FILES)
        assertTrue(local.canExtractActiveArchive)
    }

    @Test fun folderNavigationAndEntryPreviewReuseTheIndexAndKeepEntriesReadOnly() = runBlocking {
        val archive = RemoteArchive(file()) { RemoteEndpoint(config, server) }
        val path = archive.item.path
        state.value = origin.enterArchive(path, "", AppDestination.FILES, archive)
        val folder = storage.listZipArchive(path, remote = archive).getOrThrow().single()
        val previews = controller()
        previews.openFileItem(folder)
        assertEquals("資料/", state.value.zipInnerPrefix)
        val entry = storage.listZipArchive(path, state.value.zipInnerPrefix, remote = archive).getOrThrow().single()
        assertEquals(1, opens)
        assertEquals("说明.txt", entry.name)
        assertFalse(entry.canExtractHere)
        previews.openFileItem(entry)
        val text = withTimeout(8_000) { previews.activePreview.filterIsInstance<PreviewRequest.TextCode>().first() }
        assertEquals(path, text.item.zipContainerPath)
        val cached = File(text.item.path)
        try {
            assertEquals("first", cached.readText())
            assertEquals(cached, storage.extractZipEntryToTemp(path, requireNotNull(entry.zipEntryPath), archive).getOrThrow())
            assertEquals(2, opens)
            assertEquals(opens, closes)
            val other = RemoteArchive(file()) { RemoteEndpoint(config.copy(shareName = "Other"), server) }
            assertTrue(storage.listZipArchive(path, remote = other).isFailure)
            assertTrue(storage.listZipArchive(path).isFailure)
            assertEquals(2, opens)
        } finally {
            cached.delete()
        }
    }

    @Test fun cacheCleanupKeepsTheStagedServerArchiveButCanReclaimOldPreviews() = runBlocking {
        bytes = ByteArrayOutputStream().apply {
            java.util.zip.GZIPOutputStream(this).use { it.write("sample".toByteArray()) }
        }.toByteArray()
        val source = RemoteArchive(file("stream.gz")) { RemoteEndpoint(config, server) }
        val browsing = origin.enterArchive(source.item.path, "", AppDestination.FILES, source)
        val local = source.input(storage.previewCache).file
        try {
            assertTrue(local.isFile && browsing.usesArchiveFile(local))
            assertFalse(browsing.usesArchiveFile(File(local.parentFile, "old.txt")))
            assertFalse(origin.usesArchiveFile(local))
        } finally {
            local.delete()
        }
    }

    @Test fun rarPreviewReusesTheServerListingAndRefreshRecoversFromAMissingPart() = runBlocking {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val names = listOf("small5.part02.rar", "small5.part01.rar")
        volumes = names.associateWith { name -> assets.open(name).use { it.readBytes() } }
        val first = file(names.last())
        val stale = RemoteArchive(first, listOf(first)) { RemoteEndpoint(config, server) }
        assertTrue(storage.listZipArchive(first.path, remote = stale).isFailure)
        assertEquals(0, listings)
        val corrected = stale.refreshed()
        val list = storage.listZipArchive(first.path, remote = corrected).getOrThrow()
        assertEquals(2, list.size)
        val item = list.single { it.name == "last.txt" }
        val cached = storage.extractZipEntryToTemp(first.path, item.zipEntryPath!!, corrected).getOrThrow()
        try {
            assertEquals("Last file after the split.", cached.readText().trim())
            assertFalse(item.canExtractHere)
            assertEquals(1, listings)
            assertTrue(opens >= 4)
            assertEquals(opens, closes)
        } finally {
            cached.delete()
        }
    }

    @Test fun retryAfterTruncationRefreshesSizeAndDoesNotMarkTheShareOffline() = runBlocking {
        bytes = bytes.copyOf(33)
        val source = RemoteArchive(file()) { RemoteEndpoint(config, server) }
        state.value = origin.enterArchive(source.item.path, "", AppDestination.FILES, source)
        val directory = BrowserController(this, storage, prefs, RootRepository(), remote, state,
            onRemoteError = { error("Malformed ZIP does not imply an offline share") })
        directory.refresh()
        val failed = withTimeout(8_000) { state.first { !it.isLoading } }
        assertEquals(context.getString(R.string.archive_unreadable), failed.error)
        assertEquals(1, closes)
        bytes = zip("repaired")
        modified++
        directory.refresh(reloadArchive = true)
        val retried = withTimeout(8_000) { state.first { !it.isLoading && it.error == null } }
        assertEquals(bytes.size.toLong(), retried.remoteArchive?.item?.sizeBytes)
        assertEquals("資料", retried.items.single().name)
        assertEquals(opens, closes)
    }
}
