package com.origami.files.ui.screens

import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.data.EpubBook
import com.origami.files.data.EpubHistory
import com.origami.files.data.EpubPosition
import com.origami.files.data.EpubRecord
import com.origami.files.data.FtpSftpRepository
import com.origami.files.data.PreferencesRepository
import com.origami.files.data.RemoteFiles
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.RootRepository
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbRepository
import com.origami.files.data.SortField
import com.origami.files.data.StorageRepository
import com.origami.files.data.WebDavRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

class RemoteEpubTest {
    private fun book(title: String): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            fun entry(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
            entry("META-INF/container.xml", """<container><rootfile full-path="book.opf"/></container>""")
            entry("book.opf", """
                <package><metadata><title>$title</title></metadata>
                <manifest><item id="a" href="a.xhtml"/></manifest><spine><itemref idref="a"/></spine></package>
            """)
            entry("a.xhtml", "<p>chapter</p>")
        }
        return bytes.toByteArray()
    }

    @Test fun reopeningFromHistoryUsesTheCurrentRemoteVersion() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val storage = StorageRepository(context)
        val history = EpubHistory(context.getSharedPreferences("test_remote_epub", 0))
        val dav = WebDavRepository()
        val remote = RemoteFiles(SmbRepository(), FtpSftpRepository(context), dav)
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val config = SmbConnectionConfig(
            name = "test", host = "127.0.0.1", port = server.localPort, shareName = "books",
            protocol = RemoteProtocol.WEBDAV, anonymous = true, useHttps = false,
        )
        remote.register(listOf(config))
        val current = AtomicReference(book("First"))
        val modified = AtomicReference("Mon, 15 Jun 2026 08:30:00 GMT")
        val downloads = AtomicInteger()
        val worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: SocketException) { break }
                socket.use {
                    val input = it.getInputStream().bufferedReader(Charsets.US_ASCII)
                    val method = input.readLine()?.substringBefore(' ') ?: return@use
                    var length = 0
                    while (true) {
                        val line = input.readLine()?.takeIf(String::isNotEmpty) ?: break
                        if (line.startsWith("Content-Length:", true)) length = line.substringAfter(':').trim().toInt()
                    }
                    repeat(length) { input.read() }
                    val bytes = current.get()
                    val body = if (method == "PROPFIND") """
                        <multistatus xmlns="DAV:"><response><href>/books/test.epub</href><prop>
                        <getcontentlength>${bytes.size}</getcontentlength>
                        <getlastmodified>${modified.get()}</getlastmodified>
                        </prop></response></multistatus>
                    """.toByteArray() else bytes.also { downloads.incrementAndGet() }
                    val status = if (method == "PROPFIND") "207 Multi-Status" else "200 OK"
                    it.getOutputStream().apply {
                        write("HTTP/1.1 $status\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(body)
                    }
                }
            }
        }
        val controller = PreviewController(
            this, storage, PreferencesRepository(context), RootRepository(), remote,
            MutableStateFlow(BrowserState()), { _, _ -> }, {}, {}, { _, _, _ -> }, { _, _ -> },
        )
        val cached = mutableSetOf<File>()
        try {
            val original = dav.listDirectory(config, "", true, SortField.NAME, true).getOrThrow().single()
            history.save(EpubRecord(original, "First", EpubPosition(), 1, 1, 1))
            suspend fun reopen(): File {
                controller.openBookFromHistory(history.get(original)!!.item)
                val staged = (controller.activePreview.value as PreviewRequest.Epub).load()
                return File(staged.path).also { cached.add(it) }
            }
            assertEquals("First", EpubBook.open(reopen()).title)
            assertEquals("First", EpubBook.open(reopen()).title)
            assertEquals(1, downloads.get())
            current.set(book("A different edition with a longer title"))
            assertEquals("A different edition with a longer title", EpubBook.open(reopen()).title)
            cached.forEach { it.delete() }
            assertEquals("A different edition with a longer title", EpubBook.open(reopen()).title)
            modified.set("Mon, 15 Jun 2026 08:31:00 GMT")
            reopen()
            assertEquals(4, downloads.get())
            modified.set("")
            reopen()
            reopen()
            assertEquals(6, downloads.get())
        } finally {
            server.close()
            worker.join(2000)
            remote.close(config.id)
            cached.forEach { it.delete() }
            context.getSharedPreferences("test_remote_epub", 0).edit().clear().apply()
        }
    }
}
