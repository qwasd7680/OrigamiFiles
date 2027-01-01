package com.origami.files.data

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

/** Exercise the real HTTP client, including conditional PUT, URI encoding and MOVE headers. */
class RemoteTransfersTest {
    private val temp = Files.createTempDirectory("origami-paste").toFile()
    private val remote = temp.resolve("dav").apply { mkdir() }
    private val local = temp.resolve("device").apply { mkdir() }
    private val workers = java.util.concurrent.Executors.newFixedThreadPool(4)
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val config = SmbConnectionConfig(
        name = "Test", host = "127.0.0.1", port = server.address.port, shareName = "",
        protocol = RemoteProtocol.WEBDAV, anonymous = true, useHttps = false,
    )
    private val endpoint = RemoteEndpoint(config, WebDavRepository())
    private val requests = CopyOnWriteArrayList<String>()
    @Volatile private var truncate = false
    @Volatile private var failMove = false
    @Volatile private var ignoreMove = false

    @Before fun start() {
        server.executor = workers
        server.createContext("/") { exchange ->
            exchange.use { it.serve() }
        }
        server.start()
    }

    @After fun stop() {
        server.stop(0)
        workers.shutdownNow()
        temp.deleteRecursively()
    }

    private fun testPath(uri: URI): File {
        val file = remote.resolve(uri.path.trim('/')).canonicalFile
        require(file.toPath().startsWith(remote.canonicalFile.toPath()))
        return file
    }

    private fun HttpExchange.serve() {
        val file = testPath(requestURI)
        val body = requestBody.use { it.readBytes() }
        requests.add(requestMethod)
        fun reply(status: Int, bytes: ByteArray = byteArrayOf()) {
            sendResponseHeaders(status, if (bytes.isEmpty()) -1L else bytes.size.toLong())
            if (bytes.isNotEmpty()) responseBody.use { it.write(bytes) }
        }
        if (requests.size > 100) return reply(500)
        when (requestMethod) {
            "PROPFIND" -> {
                val children = file.listFiles() ?: return reply(404)
                val xml = children.joinToString("") {
                    val href = URI(null, null, "/" + it.relativeTo(remote).invariantSeparatorsPath, null).toASCIIString()
                    val kind = if (it.isDirectory) "<d:collection/>" else ""
                    """<d:response><d:href>$href</d:href><d:prop>
                       <d:resourcetype>$kind</d:resourcetype><d:getcontentlength>${it.length()}</d:getcontentlength>
                       </d:prop></d:response>"""
                }
                reply(207, """<d:multistatus xmlns:d="DAV:">$xml</d:multistatus>""".toByteArray())
            }
            "GET" -> reply(200, file.readBytes())
            "PUT" -> {
                if (requestHeaders.getFirst("If-None-Match") != "*" || file.exists()) return reply(412)
                file.writeBytes(if (truncate) body.copyOf(body.size / 2) else body)
                reply(201)
            }
            "MKCOL" -> reply(if (file.mkdir()) 201 else 409)
            "MOVE" -> {
                val dest = testPath(URI(requestHeaders.getFirst("Destination")))
                if (failMove) return reply(207)
                if (ignoreMove) return reply(204)
                if (requestHeaders.getFirst("Overwrite") != "F" || dest.exists()) return reply(412)
                reply(if (file.renameTo(dest)) 201 else 409)
            }
            "DELETE" -> reply(if (file.deleteRecursively()) 204 else 403)
            else -> reply(405)
        }
    }

    private fun File.item() = FileItem(absolutePath, name, isDirectory, if (isDirectory) 0 else length(), lastModified())

    private fun transfer(from: RemoteEndpoint?, to: RemoteEndpoint?, progress: (Long) -> Unit = {}) =
        RemoteTransfers(from, to, {}, {}, progress)

    @Test fun roundTripPreservesDistinctDirectoryAndFileNamesWithLeadingSpaces() = runBlocking {
        val source = local.resolve("source").apply { mkdir() }
        for (name in listOf("Music", " Music")) {
            val dir = source.resolve(name).apply { mkdir() }
            dir.resolve(" track.txt").writeText(name)
        }
        transfer(null, endpoint).paste(listOf(source.item()), "", false)
        assertEquals(setOf("Music", " Music"), endpoint.children("source").map { it.name }.toSet())
        val output = temp.resolve("output").apply { mkdir() }
        transfer(endpoint, null).paste(endpoint.children(""), output.path, false)
        assertEquals("Music", output.resolve("source/Music/ track.txt").readText())
        assertEquals(" Music", output.resolve("source/ Music/ track.txt").readText())
    }

    @Test fun uploadQueuesMultipleItemsAndPreservesHiddenAndEmptyChildren() = runBlocking {
        val dir = local.resolve("备份 #1").apply { mkdir() }
        val bytes = ByteArray(600_001) { it.toByte() }
        dir.resolve(".hidden").writeBytes(bytes)
        dir.resolve("empty").mkdir()
        val file = local.resolve("x.txt").apply { writeText("new") }
        remote.resolve(file.name).writeText("old")
        val completed = CompletableDeferred<Set<String>>()
        val manager = TransferManager(this, { _, _ -> }, { completed.complete(it) }, {
            completed.completeExceptionally(IllegalStateException("File transfer failed"))
        })
        val clipboard = ClipboardState(mode = ClipboardMode.COPY, items = listOf(dir.item(), file.item()))
        manager.pasteRemote(clipboard, null, endpoint, "")
        assertEquals(setOf(endpoint.uri("")), withTimeout(10_000) { completed.await() })
        val task = manager.tasks.value.single()
        assertEquals(TransferType.UPLOAD, task.type)
        assertEquals(TransferStatus.COMPLETED, task.status)
        assertEquals(bytes.size + 3L, task.bytesProcessed)
        assertEquals(bytes.size + 3L, task.totalBytes)
        assertArrayEquals(bytes, remote.resolve("备份 #1/.hidden").readBytes())
        assertTrue(remote.resolve("备份 #1/empty").isDirectory)
        assertEquals("old", remote.resolve("x.txt").readText())
        assertEquals("new", remote.resolve("x (1).txt").readText())
        assertTrue(file.exists())
    }

    @Test fun sameConnectionCutMovesWholeDirectoryWithoutTransferringBytes() = runBlocking {
        remote.resolve("src").mkdir()
        remote.resolve("src/a").writeText("contents")
        remote.resolve("dst").mkdir()
        val src = endpoint.children("").first { it.name == "src" }
        transfer(endpoint, endpoint).paste(listOf(src), "", true)
        assertFalse(requests.contains("MOVE"))
        transfer(endpoint, endpoint).paste(listOf(src), "dst", true)
        assertFalse(remote.resolve("src").exists())
        assertEquals("contents", remote.resolve("dst/src/a").readText())
        assertEquals(listOf("MOVE"), requests.filterNot { it == "PROPFIND" })
    }

    @Test fun copyInPlaceAndCutToLocalKeepExistingFiles() = runBlocking {
        val name = "a+b #1.dat"
        remote.resolve(name).writeText("payload")
        local.resolve(name).writeText("existing")
        val src = endpoint.children("").single()
        transfer(endpoint, endpoint).paste(listOf(src), "", false)
        assertEquals("payload", remote.resolve("a+b #1 (1).dat").readText())
        transfer(endpoint, null).paste(listOf(src), local.path, true)
        assertFalse(remote.resolve(name).exists())
        assertEquals("existing", local.resolve(name).readText())
        assertEquals("payload", local.resolve("a+b #1 (1).dat").readText())
    }

    @Test fun pastingFromWebDavOffersTheFinalLocalTargetWithoutATopBanner() = runBlocking {
        remote.resolve("item.txt").writeText("fresh")
        local.resolve("item.txt").writeText("old")
        val events = CopyOnWriteArrayList<BannerTone>()
        suspend fun paste(): SavedDownload? {
            val completed = CompletableDeferred<Unit>()
            val manager = TransferManager(this, { _, tone -> events.add(tone) }, { completed.complete(Unit) })
            val clipboard = ClipboardState(mode = ClipboardMode.COPY, items = endpoint.children(""))
            manager.pasteRemote(clipboard, endpoint, null, local.path)
            withTimeout(10_000) { completed.await() }
            return manager.tasks.value.single().savedDownload
        }
        assertEquals(SavedDownload(local.resolve("item (1).txt").path, false), paste())
        assertEquals("fresh", local.resolve("item (1).txt").readText())
        assertEquals("old", local.resolve("item.txt").readText())
        remote.resolve("empty").mkdir()
        assertEquals(SavedDownload(local.path, true, 2), paste())
        assertTrue(local.resolve("empty").isDirectory)
        assertTrue(events.isEmpty())
    }

    @Test fun cutAcrossConnectionsPublishesBeforeRemovingOriginals() = runBlocking {
        remote.resolve("src").mkdir()
        remote.resolve("src/zero").createNewFile()
        remote.resolve("src/data").writeText("abcdef")
        remote.resolve("dst").mkdir()
        val other = RemoteEndpoint(config.copy(id = "second", shareName = "dst"), endpoint.repo)
        val src = endpoint.children("").first { it.name == "src" }
        transfer(endpoint, other).paste(listOf(src), "", true)
        assertTrue(remote.resolve("dst/src/zero").isFile)
        assertEquals("abcdef", remote.resolve("dst/src/data").readText())
        assertFalse(remote.resolve("src").exists())
        assertTrue(requests.indexOf("DELETE") > requests.indexOf("MOVE"))
    }

    @Test fun rejectDescendantsBeforeWritingEvenThroughAnotherConnection() = runBlocking {
        remote.resolve("folder/nested").mkdirs()
        val src = endpoint.children("").single()
        val alias = RemoteEndpoint(config.copy(id = "alias", shareName = "folder"), endpoint.repo)
        for (move in listOf(true, false)) {
            assertTrue(runCatching { transfer(endpoint, alias).paste(listOf(src), "nested", move) }.isFailure)
            assertTrue(runCatching { transfer(endpoint, endpoint).paste(listOf(src), "folder", move) }.isFailure)
        }
        assertTrue(requests.all { it == "PROPFIND" })
    }

    @Test fun incompleteWriteOrRejectedPublicationNeverDeletesCutSource() = runBlocking {
        val file = local.resolve("important").apply { writeText("keep me") }
        for (partial in listOf(true, false)) {
            truncate = partial
            failMove = !partial
            assertTrue(runCatching { transfer(null, endpoint).paste(listOf(file.item()), "", true) }.isFailure)
            assertEquals("keep me", file.readText())
            assertTrue(remote.listFiles()!!.isEmpty())
        }
    }

    @Test fun cutKeepsSourceIfServerAcknowledgesMoveWithoutPublishing() = runBlocking {
        val file = local.resolve("important").apply { writeText("keep me") }
        ignoreMove = true
        assertTrue(runCatching { transfer(null, endpoint).paste(listOf(file.item()), "", true) }.isFailure)
        assertEquals("keep me", file.readText())
        assertTrue(remote.listFiles()!!.isEmpty())
    }

    @Test fun changedSourceIsNotRemovedOrPublished() = runBlocking {
        val file = local.resolve("changing").apply { writeText("original") }
        val result = runCatching {
            transfer(null, endpoint) { file.appendText(" updated") }.paste(listOf(file.item()), "", true)
        }
        assertTrue(result.isFailure)
        assertEquals("original updated", file.readText())
        assertTrue(remote.listFiles()!!.isEmpty())
    }

    @Test fun documentStreamCanBeReopenedWithoutDoubleCountingBytes() = runBlocking {
        val data = ByteArray(8192) { it.toByte() }
        val item = FileItem("content://picker/001", "photo.jpg", false, data.size.toLong(), 0)
        val replay = object : RemoteFileRepository by endpoint.repo {
            override suspend fun upload(
                config: SmbConnectionConfig,
                remotePath: String,
                size: Long,
                write: (java.io.OutputStream) -> Unit,
            ): Result<Unit> {
                write(java.io.ByteArrayOutputStream())
                return endpoint.repo.upload(config, remotePath, size, write)
            }
        }
        var processed = 0L
        var opened = 0
        val runner = RemoteTransfers(null, RemoteEndpoint(config, replay), {}, {}, { processed += it }) {
            opened++
            data.inputStream()
        }
        runner.paste(listOf(item), "", false)
        assertEquals(2, opened)
        assertEquals(data.size.toLong(), processed)
        assertArrayEquals(data, remote.resolve(item.name).readBytes())
    }

    @Test fun cancellationDuringUploadRemovesStagingAndKeepsOriginal() = runBlocking {
        val file = local.resolve("data").apply { writeBytes(ByteArray(512_000)) }
        val result = runCatching {
            transfer(null, endpoint) { throw CancellationException() }.paste(listOf(file.item()), "", true)
        }
        assertTrue(result.exceptionOrNull() is CancellationException)
        assertTrue(file.exists())
        assertTrue(remote.listFiles()!!.isEmpty())
    }
}
