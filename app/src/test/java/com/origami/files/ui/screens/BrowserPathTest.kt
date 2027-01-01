package com.origami.files.ui.screens

import com.origami.files.data.RemoteProtocol
import com.origami.files.data.SmbConnectionConfig
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserPathTest {
    private val root = "/storage/emulated/0"
    private val local = BrowserState(currentPath = "$root/Documents/Work")

    @Test fun absoluteRelativeAndFileUrisPreserveNames() {
        assertEquals("$root/Pictures", local.resolveTypedPath("/sdcard//Pictures/", root))
        assertEquals("$root/Documents/Next", local.resolveTypedPath("../Next/.", root))
        assertEquals("$root/Documents/Work/中文 01.txt", local.resolveTypedPath("中文 01.txt", root))
        assertEquals("$root/Downloads", local.resolveTypedPath("~/Downloads", root))
        assertEquals("$root/Music/A+B C.mp3", local.resolveTypedPath("file://$root/Music/A+B%20C.mp3", root))
        assertEquals(root, BrowserState().editablePath(root))
    }

    @Test fun invalidUrisAndControlCharactersAreRejected() {
        for (input in listOf(" ", "a\u0000b", "file://foreign/a", "file:///x%00", "https://server/x", "file:bad")) {
            assertNull(input, local.resolveTypedPath(input, root))
        }
    }

    @Test fun remotePathsAreRelativeToTheActiveServerOnly() {
        val server = SmbConnectionConfig(id = "test", name = "Test", host = "files", shareName = "Share")
        for (protocol in RemoteProtocol.entries) {
            val state = BrowserState(activeSmbConfig = server.copy(protocol = protocol), smbPath = "A/B")
            assertEquals("/A/B", state.editablePath(root))
            assertEquals("A/C", state.resolveTypedPath("../C", root))
            assertEquals("Work/2026", state.resolveTypedPath("/Work\\2026", root))
            assertEquals("", state.resolveTypedPath("/", root))
            assertEquals("Dir", state.resolveTypedPath("${protocol.uriScheme}://test/Dir", root))
            assertNull(state.resolveTypedPath("${protocol.uriScheme}://other/Dir", root))
            assertNull(state.resolveTypedPath("../../../other", root))
        }
    }

    @Test fun archiveRootIsIndependentOfTheLocalFilesystem() {
        val state = BrowserState(activeZipPath = "/data/pack.zip", zipInnerPrefix = "docs/guides/")
        assertEquals("/docs/guides", state.editablePath(root))
        assertEquals("docs/file.md", state.resolveTypedPath("../file.md", root))
        assertEquals("index.md", state.resolveTypedPath("/data/pack.zip!/index.md", root))
        assertEquals("", state.resolveTypedPath("../..", root))
        assertNull(state.resolveTypedPath("/data/different.zip!/index.md", root))
        assertNull(state.resolveTypedPath("/../escape", root))
    }

    @Test fun browsingAnArchiveKeepsOnlyTheOpenContainerOutOfCacheCleanup() {
        val preview = File("cache/remote_preview/item/report.docx")
        val container = File("cache/remote_preview/item/nested.rar")
        assertFalse(BrowserState(activeZipPath = "/data/pack.zip").usesArchiveFile(preview))
        val nested = BrowserState(activeZipPath = container.path)
        assertFalse(nested.usesArchiveFile(preview))
        assertTrue(nested.usesArchiveFile(container))
    }
}
