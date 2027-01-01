package com.origami.files.ui.screens.preview

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.FtpSftpRepository
import com.origami.files.data.PreferencesRepository
import com.origami.files.data.RemoteFiles
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.RootRepository
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbRepository
import com.origami.files.data.StorageRepository
import com.origami.files.data.WebDavRepository
import com.origami.files.data.font.FontDocument
import com.origami.files.data.font.FontPreview
import com.origami.files.ui.screens.BrowserState
import com.origami.files.ui.screens.PreviewController
import com.origami.files.ui.screens.PreviewRequest
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FontPreviewTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val font by lazy {
        listOf("DroidSansMono.ttf", "Roboto-Regular.ttf", "NotoSerif-Regular.ttf")
            .map { File("/system/fonts", it) }.first { it.canRead() }
    }
    private fun fileItem(file: File) = FileItem(file.path, file.name, false, file.length(), file.lastModified())

    private fun waitFor(text: String) = compose.waitUntil(10_000L) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    // Original test faces consist of thin and thick rectangles with different cmap coverage.
    private fun fixture(extension: String): File {
        val file = File.createTempFile("字形🌙", ".$extension", context.cacheDir)
        InstrumentationRegistry.getInstrumentation().context.assets.open("fonts/test.$extension").use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        return file
    }

    @Test fun webFontsUseTheirActualTypefacesAndRemoveDecodedData() = runBlocking {
        val cache = File(context.cacheDir, "font-test").apply { mkdirs() }
        for (format in listOf("woff", "woff2")) {
            val file = fixture(format)
            try {
                FontDocument.use(fileItem(file), cache) { document ->
                    val preview = document.read(0)
                    assertEquals("Test Thin", preview.info.fullName)
                    assertTrue(preview.info.supports("AX"))
                    assertFalse(preview.info.supports("B"))
                    assertEquals(400, preview.typeface.weight)
                }
                assertTrue(cache.listFiles()!!.isEmpty())
                assertTrue(file.exists())
            } finally {
                file.delete()
            }
        }
        cache.delete()
        Unit
    }

    @Test fun switchingCollectionUpdatesCoverageAndPreservesTheSample() {
        val file = fixture("ttc")
        try {
            val item = fileItem(file)
            compose.setContent {
                OrigamiTheme(ThemeSettings()) {
                    FontPreviewScreen(item, { item }, {}, {}, { _, _ -> })
                }
            }
            waitFor("Test Thin")
            compose.onNode(hasSetTextAction()).performTextReplacement("AB")
            compose.onNodeWithText(context.getString(R.string.font_preview_fallback)).assertExists()
            compose.onNodeWithText(context.getString(R.string.font_preview_face_number, 1, 2)).performClick()
            compose.onNodeWithText("Test Thick").performClick()
            waitFor(context.getString(R.string.font_preview_characters, 3))
            compose.onNodeWithText("AB").assertExists()
            compose.onNodeWithText(context.getString(R.string.font_preview_fallback)).assertDoesNotExist()
            compose.onNodeWithText("700").assertExists()
        } finally {
            file.delete()
        }
    }

    @Test fun editsResizesSearchesAndCopiesWithoutChangingTheSource() {
        val item = fileItem(font)
        val info = runBlocking { FontDocument.use(item, context.cacheDir) { it.read(0).info } }
        assertTrue(info.supports("A"))
        assertFalse(info.supports("中"))
        val gridLabel = context.getString(R.string.font_preview_characters, info.characters.size)
        var copied = ""
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                FontPreviewScreen(item, { item }, {}, {}, { _, text -> copied = text })
            }
        }
        waitFor(gridLabel)
        // Measure with the same viewport on both frames, before text input opens the IME.
        val slider = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        val position = slider.fetchSemanticsNode().boundsInRoot.top
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(96f) }
        compose.onNodeWithText(context.getString(R.string.font_preview_sp, 96)).assertExists()
        assertEquals(position, slider.fetchSemanticsNode().boundsInRoot.top, 1f)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(26f) }
        compose.onNodeWithText(context.getString(R.string.font_preview_sp, 26)).assertExists()
        compose.onNode(hasSetTextAction()).performTextReplacement("Origami 中")
        compose.onNodeWithText(context.getString(R.string.font_preview_fallback)).assertExists()
        compose.onNodeWithText(gridLabel).performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("U＋0041")
        compose.onNodeWithText("A").performClick()
        compose.runOnIdle { assertEquals("A", copied) }
        compose.onNodeWithText(context.getString(R.string.font_preview_try)).performClick()
        compose.onNodeWithText("Origami 中").assertExists()
        compose.onNodeWithContentDescription(context.getString(R.string.font_preview_reset)).performClick()
        compose.onNodeWithText(context.getString(R.string.font_preview_sp, 34)).assertExists()
        compose.onNodeWithText(context.getString(R.string.font_preview_fallback)).assertDoesNotExist()
    }

    @Test fun truncatedFontDoesNotSilentlyShowTheDefaultTypefaceAndRetryWorks() {
        val file = File.createTempFile("corrupt", ".ttf", context.cacheDir)
        try {
            file.writeText("not a TTF")
            val item = fileItem(file)
            compose.setContent {
                OrigamiTheme(ThemeSettings()) {
                    FontPreviewScreen(item, { item }, {}, {}, { _, _ -> })
                }
            }
            waitFor(context.getString(R.string.font_preview_failed))
            compose.onNode(hasSetTextAction()).assertDoesNotExist()
            font.copyTo(file, overwrite = true)
            compose.onNodeWithText(context.getString(R.string.common_retry)).performClick()
            waitFor(context.getString(R.string.font_preview_try))
            compose.onNode(hasSetTextAction()).assertIsDisplayed()
        } finally {
            file.delete()
        }
    }

    @Test fun localArchiveAndWebDavUseTheSameTypefaceLoader() = runBlocking {
        val storage = StorageRepository(context)
        val remote = RemoteFiles(SmbRepository(), FtpSftpRepository(context), WebDavRepository())
        val controller = PreviewController(
            this, storage, PreferencesRepository(context), RootRepository(), remote,
            MutableStateFlow(BrowserState()), { _, _ -> }, {}, {}, { _, _, _ -> }, { _, _ -> },
        )
        val archive = File.createTempFile("fonts", ".zip", context.cacheDir)
        val bytes = font.readBytes()
        val entry = "folder/Book.TTF"
        val cached = mutableSetOf<File>()
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val config = SmbConnectionConfig(
            name = "test", host = "127.0.0.1", port = server.localPort, shareName = "fonts",
            protocol = RemoteProtocol.WEBDAV, anonymous = true, useHttps = false,
        )
        remote.register(listOf(config))
        val worker = thread(isDaemon = true) {
            server.accept().use { socket ->
                val reader = socket.getInputStream().bufferedReader()
                while (!reader.readLine().isNullOrEmpty()) {
                    // Consume the request headers.
                }
                socket.getOutputStream().apply {
                    write("HTTP/1.1 200 OK\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    write(bytes)
                }
            }
        }
        try {
            ZipOutputStream(archive.outputStream()).use { out ->
                out.putNextEntry(ZipEntry(entry))
                out.write(bytes)
                out.closeEntry()
            }
            suspend fun read(item: FileItem): FontPreview {
                controller.openFileItem(item)
                val request = controller.activePreview.value as PreviewRequest.Font
                val local = request.load()
                if (local.path != font.path) cached.add(File(local.path))
                assertTrue(File(local.path).readBytes().contentEquals(bytes))
                return FontDocument.use(local, context.cacheDir) { it.read(0) }
            }
            val original = fileItem(font)
            val expected = read(original).info.fullName
            val zipped = original.copy(
                name = "Book.TTF", path = "zip://$entry", isVirtualZipEntry = true,
                zipContainerPath = archive.path, zipEntryPath = entry,
            )
            val network = original.copy(
                name = "Book.TTF", path = "webdav://test/Book.TTF", isRemoteSmb = true,
                remoteProtocol = config.protocol, smbConnectionId = config.id, smbRelativePath = "Book.TTF",
            )
            assertEquals(expected, read(zipped).info.fullName)
            assertEquals(expected, read(network).info.fullName)
            server.close() // The second open must work entirely from the staged file.
            assertEquals(expected, read(network).info.fullName)
        } finally {
            controller.closePreview()
            server.close()
            worker.join(2000)
            remote.close(config.id)
            archive.delete()
            cached.forEach { it.delete() }
        }
    }
}
