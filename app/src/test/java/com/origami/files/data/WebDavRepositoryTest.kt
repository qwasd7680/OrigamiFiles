package com.origami.files.data

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.net.InetSocketAddress
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Base64
import java.util.Date
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

class WebDavRepositoryTest {

    /** A fresh loopback certificate trusted only by this fixture's client. */
    private class LocalTls {
        private val serverContext = SSLContext.getInstance("TLS")
        val repository: WebDavRepository

        init {
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val name = X500Name("CN=localhost")
            val now = System.currentTimeMillis()
            val cert = JcaX509CertificateConverter().getCertificate(
                JcaX509v3CertificateBuilder(
                    name, BigInteger.ONE, Date(now - 60_000L), Date(now + 3_600_000L), name, pair.public,
                ).addExtension(
                    Extension.subjectAlternativeName, false,
                    GeneralNames(GeneralName(GeneralName.iPAddress, "127.0.0.1")),
                ).build(JcaContentSignerBuilder("SHA256withRSA").build(pair.private)),
            )
            val keys = KeyStore.getInstance("PKCS12").apply {
                load(null, null)
                setKeyEntry("localhost", pair.private, charArrayOf(), arrayOf(cert))
            }
            val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            kmf.init(keys, charArrayOf())
            serverContext.init(kmf.keyManagers, null, null)

            val trust = KeyStore.getInstance("PKCS12").apply {
                load(null, null)
                setCertificateEntry("localhost", cert)
            }
            val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            tmf.init(trust)
            val clientContext = SSLContext.getInstance("TLS").apply { init(null, tmf.trustManagers, null) }
            val client = OkHttpClient.Builder()
                .sslSocketFactory(clientContext.socketFactory, tmf.trustManagers.single() as X509TrustManager)
                .build()
            repository = WebDavRepository(client)
        }

        fun newServer(): HttpsServer = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            httpsConfigurator = HttpsConfigurator(serverContext)
        }
    }

    @Test fun webDavDefaultsToHttpsAndKeepsExplicitPortsAndSchemes() {
        val config = SmbConnectionConfig(
            name = "DAV", host = "dav.example.com", shareName = "dav", protocol = RemoteProtocol.WEBDAV,
        )
        assertTrue(config.useHttps)
        assertEquals(443, config.port)
        assertEquals("https://dav.example.com/dav/", WebDavRepository.buildUrl(config, "", true).toString())
        assertEquals("WebDAV · https://dav.example.com:5006/dav", config.copy(port = 5006).endpointSubtitle)
        val http = SmbConnectionConfig(
            name = "DAV", host = config.host, shareName = "dav", protocol = RemoteProtocol.WEBDAV,
            useHttps = false, anonymous = true,
        )
        assertEquals(80, http.port)
        assertEquals("http://dav.example.com/dav/", WebDavRepository.buildUrl(http, "", true).toString())
    }

    @Test fun authenticationRequiresTheConfiguredHttpsOrigin() {
        val cfg = SmbConnectionConfig(
            name = "DAV", host = "dav.example.com", shareName = "", protocol = RemoteProtocol.WEBDAV,
            username = "alice", password = "password", port = 5006,
        )
        val origin = "https://dav.example.com:5006/dav".toHttpUrl()
        assertTrue(WebDavRepository.canAuthenticate(origin, cfg))
        assertFalse(WebDavRepository.canAuthenticate(origin, cfg.copy(anonymous = true)))
        assertFalse(WebDavRepository.canAuthenticate(origin, cfg.copy(useHttps = false)))
        assertFalse(WebDavRepository.canAuthenticate(origin.newBuilder().port(443).build(), cfg))
        assertFalse(WebDavRepository.canAuthenticate(origin.newBuilder().host("other.example.com").build(), cfg))
        val cleartext = origin.newBuilder().scheme("http").build()
        assertFalse(WebDavRepository.canAuthenticate(cleartext, cfg))
        assertFalse(WebDavRepository.canAuthenticate(cleartext, cfg.copy(useHttps = false)))
    }

    @Test fun httpRejectsSavedAccountsBeforeAnyRequestAndNeverAnswersAuthChallenges() = runTest {
        val requests = AtomicInteger()
        val authHeaders = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                requests.incrementAndGet()
                if (ex.requestHeaders.getFirst("Authorization") != null) authHeaders.incrementAndGet()
                ex.responseHeaders.add("WWW-Authenticate", """Basic realm="DAV"""")
                ex.responseHeaders.add("WWW-Authenticate", """Digest realm="DAV", nonce="abc", qop="auth"""")
                ex.sendResponseHeaders(401, -1)
                ex.close()
            }
            start()
        }
        val cfg = SmbConnectionConfig(
            name = "DAV", host = "127.0.0.1", port = server.address.port, shareName = "dav",
            username = "alice", password = "password", protocol = RemoteProtocol.WEBDAV, useHttps = false,
        )
        val repo = WebDavRepository()
        try {
            repo.registerConfigs(listOf(cfg))
            assertTrue(repo.testConnection(cfg).isFailure)
            assertTrue(repo.testConnection(cfg.copy(username = "")).isFailure)
            assertTrue(repo.testConnection(cfg.copy(password = "")).isFailure)
            assertTrue(repo.testConnection(cfg.copy(username = "", password = "")).isFailure)
            assertTrue(repo.listDirectory(cfg, "", false, SortField.NAME, true).isFailure)
            assertTrue(repo.readFileBytesInMemory(cfg.id, "file.txt").isFailure)
            assertTrue(repo.writeTextRemote(cfg.id, "file.txt", "content").isFailure)
            assertEquals(0, requests.get())

            // Old anonymous records may still contain unused credentials. Ignore them even after a 401.
            repo.registerConfigs(listOf(cfg.copy(anonymous = true)))
            assertTrue(repo.readFileBytesInMemory(cfg.id, "file.txt").isFailure)
            assertEquals(1, requests.get())
            assertEquals(0, authHeaders.get())
        } finally {
            repo.closeConnection(cfg.id)
            server.stop(0)
        }
    }

    @Test fun encodedSpacesRemainPartOfTheResourceName() {
        val xml = """
            <multistatus xmlns="DAV:">
              <response><href>/dav/Music/</href></response>
              <response><href>/dav/%20Music/</href></response>
              <response><href>/dav/Music%20/</href></response>
            </multistatus>
        """.trimIndent()
        val entries = WebDavRepository.parsePropfindXml(xml.toByteArray(), setOf("/dav/"))
        assertEquals(listOf("Music", " Music", "Music "), entries.map { it.name })
    }

    @Test
    fun buildsEncodedUrlsForFilesDirectoriesAndSpecialCharacters() {
        val httpCfg = SmbConnectionConfig(
            id = "dav-http",
            name = "DAV",
            host = "192.168.1.10",
            port = 5244,
            shareName = "/dav/我的 视频/",
            protocol = RemoteProtocol.WEBDAV,
            useHttps = false,
        )
        assertEquals(
            "http://192.168.1.10:5244/dav/%E6%88%91%E7%9A%84%20%E8%A7%86%E9%A2%91/",
            WebDavRepository.buildUrl(httpCfg, "", isDirectory = true).toString(),
        )
        assertEquals(
            "http://192.168.1.10:5244/dav/%E6%88%91%E7%9A%84%20%E8%A7%86%E9%A2%91/a+b%20%231%25.mp4",
            WebDavRepository.buildUrl(httpCfg, "a+b #1%.mp4", isDirectory = false).toString(),
        )

        val httpsCfg = SmbConnectionConfig(
            id = "dav-https",
            name = "Cloud",
            host = "dav.example.com",
            port = 443,
            shareName = "",
            protocol = RemoteProtocol.WEBDAV,
            useHttps = true,
        )
        assertEquals(
            "https://dav.example.com/",
            WebDavRepository.buildUrl(httpsCfg, "", isDirectory = true).toString(),
        )
        assertEquals(
            "https://dav.example.com/Movies/EP01.mkv",
            WebDavRepository.buildUrl(httpsCfg, "Movies/EP01.mkv", isDirectory = false).toString(),
        )

        val ipv6Cfg = httpsCfg.copy(host = "[::1]", port = 8080, useHttps = false, shareName = "dav")
        assertEquals(
            "http://[::1]:8080/dav/file.txt",
            WebDavRepository.buildUrl(ipv6Cfg, "file.txt").toString(),
        )
    }

    @Test
    fun percentDecodesUtf8WithoutCorruptingPlusSign() {
        assertEquals("a+b 电影#1.mp4", WebDavRepository.percentDecodePath("a+b%20%E7%94%B5%E5%BD%B1%231.mp4"))
        assertEquals("100%ZZ", WebDavRepository.percentDecodePath("100%ZZ"))
        assertEquals("plain.txt", WebDavRepository.percentDecodePath("plain.txt"))
    }

    @Test
    fun parsesMultistatusXmlWithNamespacesAndMixedPropstats() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <D:multistatus xmlns:D="DAV:">
              <D:response>
                <D:href>/dav/Photos/</D:href>
                <D:propstat>
                  <D:prop>
                    <D:resourcetype><D:collection/></D:resourcetype>
                  </D:prop>
                  <D:status>HTTP/1.1 200 OK</D:status>
                </D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/Photos/2026%20Trip/</D:href>
                <D:propstat>
                  <D:prop>
                    <D:resourcetype><D:collection/></D:resourcetype>
                    <D:getlastmodified>Mon, 15 Jun 2026 08:30:00 GMT</D:getlastmodified>
                    <D:displayname>Friendly Folder</D:displayname>
                  </D:prop>
                  <D:status>HTTP/1.1 200 OK</D:status>
                </D:propstat>
                <D:propstat>
                  <D:prop><D:getcontentlength/></D:prop>
                  <D:status>HTTP/1.1 404 Not Found</D:status>
                </D:propstat>
              </D:response>
              <D:response>
                <D:href>https://nas.local:5006/dav/Photos/%E6%B5%B7%E8%BE%B9+01.jpg</D:href>
                <D:propstat>
                  <D:prop>
                    <D:resourcetype/>
                    <D:getcontentlength>4096</D:getcontentlength>
                    <D:getlastmodified>2026-06-16T12:00:00Z</D:getlastmodified>
                    <D:displayname>ignored-label</D:displayname>
                  </D:prop>
                  <D:status>HTTP/1.1 200 OK</D:status>
                </D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/Photos/readme.txt</D:href>
                <D:propstat>
                  <D:prop>
                    <D:getcontentlength>128</D:getcontentlength>
                  </D:prop>
                  <D:status>HTTP/1.1 200 OK</D:status>
                </D:propstat>
              </D:response>
            </D:multistatus>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val entries = WebDavRepository.parsePropfindXml(xml, setOf("/dav/Photos/"))
        assertEquals(3, entries.size)

        val folder = entries[0]
        assertEquals("2026 Trip", folder.name)
        assertTrue(folder.isDirectory)
        assertEquals(0L, folder.sizeBytes)
        assertTrue(folder.lastModifiedMs > 0L)

        val img = entries[1]
        assertEquals("海边+01.jpg", img.name)
        assertFalse(img.isDirectory)
        assertEquals(4096L, img.sizeBytes)
        assertTrue(img.lastModifiedMs > 0L)

        val txt = entries[2]
        assertEquals("readme.txt", txt.name)
        assertFalse(txt.isDirectory)
        assertEquals(128L, txt.sizeBytes)
    }

    @Test
    fun parsesContentRangeHeaders() {
        assertEquals(123456L, WebDavRepository.parseContentRangeTotal("bytes 0-1023/123456"))
        assertEquals(1023L, WebDavRepository.parseContentRangeEnd("bytes 0-1023/123456"))
        assertEquals(500L, WebDavRepository.parseContentRangeTotal("bytes */500"))
        assertEquals(-1L, WebDavRepository.parseContentRangeTotal("bytes 0-99/*"))
        assertEquals(-1L, WebDavRepository.parseContentRangeTotal(null))
    }

    @Test
    fun computesRfcDigestAuthorizationHeader() {
        val challenge = """Digest realm="WebDAV", nonce="dcd98b7102dd2f0e8b11d0f600bfb0c093", qop="auth", opaque="5ccc069c403ebaf9f0171e9517f40e41""""
        val header = WebDavRepository.buildDigestAuthorization(
            username = "alice",
            password = "secret",
            method = "PROPFIND",
            uriPath = "/dav/",
            challengeHeader = challenge,
            ncValue = 1,
            cnonceOverride = "0a4f113b",
        )
        assertNotNull(header)
        assertTrue(header!!.startsWith("Digest "))
        assertTrue(header.contains("""username="alice""""))
        assertTrue(header.contains("""realm="WebDAV""""))
        assertTrue(header.contains("""qop=auth, nc=00000001, cnonce="0a4f113b""""))
        assertTrue(header.contains("""opaque="5ccc069c403ebaf9f0171e9517f40e41""""))

        fun md5(s: String): String = MessageDigest.getInstance("MD5")
            .digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }

        val ha1 = md5("alice:WebDAV:secret")
        val ha2 = md5("PROPFIND:/dav/")
        val expected = md5("$ha1:dcd98b7102dd2f0e8b11d0f600bfb0c093:00000001:0a4f113b:auth:$ha2")
        assertTrue(header.contains("""response="$expected""""))
    }

    @Test
    fun performsEndToEndWebDavOperationsAndProtectsRedirectCredentials() = runTest {
        val tls = LocalTls()
        val expectedAuth = "Basic " + Base64.getEncoder().encodeToString("alice:pass123".toByteArray(Charsets.UTF_8))
        val cdnAuthHeader = AtomicReference<String?>(null)
        val cdnServer = tls.newServer().apply {
            createContext("/blob") { ex ->
                cdnAuthHeader.set(ex.requestHeaders.getFirst("Authorization"))
                val payload = "cdn-payload".toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.use { it.write(payload) }
            }
            start()
        }
        val cleartextRequests = AtomicInteger()
        val cleartextServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                cleartextRequests.incrementAndGet()
                ex.sendResponseHeaders(200, -1)
                ex.close()
            }
            start()
        }

        val lastMethod = AtomicReference<String>("")
        val lastDestination = AtomicReference<String?>("")
        val lastOverwrite = AtomicReference<String?>("")
        val storedFiles = LinkedHashMap<String, ByteArray>().apply {
            put("/dav/hello.txt", "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".toByteArray(Charsets.UTF_8))
            put("/dav/big.bin", ByteArray(400_000) { idx -> (idx % 251).toByte() })
        }

        val server = tls.newServer().apply {
            createContext("/") { ex ->
                val auth = ex.requestHeaders.getFirst("Authorization")
                if (auth != expectedAuth) {
                    ex.responseHeaders.add("WWW-Authenticate", """Basic realm="TestDAV"""")
                    ex.sendResponseHeaders(401, -1)
                    ex.close()
                    return@createContext
                }
                val method = ex.requestMethod
                val path = WebDavRepository.percentDecodePath(ex.requestURI.rawPath)
                lastMethod.set(method)

                when (method) {
                    "PROPFIND" -> {
                        val xml = """
                            <?xml version="1.0" encoding="utf-8"?>
                            <d:multistatus xmlns:d="DAV:">
                              <d:response>
                                <d:href>/dav/</d:href>
                                <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
                              </d:response>
                              <d:response>
                                <d:href>/dav/sub/</d:href>
                                <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
                              </d:response>
                              <d:response>
                                <d:href>/dav/hello.txt</d:href>
                                <d:propstat><d:prop><d:getcontentlength>${storedFiles["/dav/hello.txt"]?.size ?: 0}</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
                              </d:response>
                              <d:response>
                                <d:href>/dav/.hidden</d:href>
                                <d:propstat><d:prop><d:getcontentlength>3</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
                              </d:response>
                            </d:multistatus>
                        """.trimIndent().toByteArray(Charsets.UTF_8)
                        ex.responseHeaders.add("Content-Type", "application/xml; charset=utf-8")
                        ex.sendResponseHeaders(207, xml.size.toLong())
                        ex.responseBody.use { it.write(xml) }
                    }
                    "HEAD" -> {
                        val bytes = storedFiles[path]
                        if (bytes == null) {
                            ex.sendResponseHeaders(404, -1)
                        } else {
                            ex.responseHeaders.add("Content-Length", bytes.size.toString())
                            ex.sendResponseHeaders(200, -1)
                        }
                        ex.close()
                    }
                    "GET" -> {
                        if (path == "/dav/redirect.bin" || path == "/dav/downgrade.bin") {
                            val cdnUrl = if (path == "/dav/downgrade.bin") {
                                "http://127.0.0.1:${cleartextServer.address.port}/blob"
                            } else {
                                "https://127.0.0.1:${cdnServer.address.port}/blob"
                            }
                            ex.responseHeaders.add("Location", cdnUrl)
                            ex.sendResponseHeaders(302, -1)
                            ex.close()
                            return@createContext
                        }
                        val bytes = storedFiles[path]
                        if (bytes == null) {
                            ex.sendResponseHeaders(404, -1)
                            ex.close()
                            return@createContext
                        }
                        serveWithRange(ex, bytes)
                    }
                    "PUT" -> {
                        if (ex.requestHeaders.getFirst("If-None-Match") == "*" && storedFiles.containsKey(path)) {
                            ex.sendResponseHeaders(412, -1)
                            ex.close()
                            return@createContext
                        }
                        val uploaded = ex.requestBody.readBytes()
                        storedFiles[path] = uploaded
                        ex.sendResponseHeaders(201, -1)
                        ex.close()
                    }
                    "MKCOL" -> {
                        ex.sendResponseHeaders(201, -1)
                        ex.close()
                    }
                    "MOVE" -> {
                        lastDestination.set(ex.requestHeaders.getFirst("Destination"))
                        lastOverwrite.set(ex.requestHeaders.getFirst("Overwrite"))
                        ex.sendResponseHeaders(201, -1)
                        ex.close()
                    }
                    "DELETE" -> {
                        storedFiles.remove(path)
                        ex.sendResponseHeaders(204, -1)
                        ex.close()
                    }
                    else -> {
                        ex.sendResponseHeaders(405, -1)
                        ex.close()
                    }
                }
            }
            start()
        }

        val repo = tls.repository
        val cfg = SmbConnectionConfig(
            id = "test-dav",
            name = "LocalDAV",
            host = "127.0.0.1",
            port = server.address.port,
            shareName = "dav",
            username = "alice",
            password = "pass123",
            protocol = RemoteProtocol.WEBDAV,
            useHttps = true,
        )
        repo.registerConfigs(listOf(cfg))

        try {
            assertEquals(3, repo.testConnection(cfg).getOrThrow())

            val visible = repo.listDirectory(cfg, "", showHidden = false, SortField.NAME, true).getOrThrow()
            assertEquals(listOf("sub", "hello.txt"), visible.map { it.name })
            assertEquals(RemoteProtocol.WEBDAV, visible[0].remoteProtocol)
            assertEquals("webdav://test-dav/hello.txt", visible[1].path)

            assertTrue(repo.createTextFile(cfg, "", "hello.txt").isFailure)
            val partial = repo.readTextInMemory(cfg.id, "hello.txt", 5).getOrThrow()
            assertTrue(partial.text.startsWith("01234"))
            assertFalse(partial.editable)
            val content = repo.readFileBytesInMemory(cfg.id, "hello.txt").getOrThrow()
            assertEquals("0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ", content.decodeToString())

            // Range streaming test
            repo.openBlockingStreamAt(cfg.id, "hello.txt", 10L).use { stream ->
                assertEquals(36L, stream.totalLength)
                val buf = ByteArray(10)
                val n = stream.read(buf, 0, buf.size)
                assertEquals(10, n)
                assertEquals("ABCDEFGHIJ", buf.decodeToString())
            }

            // Random access probe (HEAD + seeks)
            repo.openRandomAccessProbe(cfg.id, "hello.txt").use { probe ->
                assertEquals(36L, probe.totalLength)
                val b1 = ByteArray(4)
                assertEquals(4, probe.readAt(32L, b1, 0, 4))
                assertEquals("WXYZ", b1.decodeToString())
                val b2 = ByteArray(4)
                assertEquals(4, probe.readAt(0L, b2, 0, 4))
                assertEquals("0123", b2.decodeToString())
            }

            // Early header exit in thumbnail reader
            val headerResult = repo.readImageThumbnailOrFull(
                connectionId = cfg.id,
                remotePath = "big.bin",
                maxHeaderBytes = 1024,
                maxFullBytes = 500_000,
                tryDecodeHeader = { header -> if (header.size == 1024) "HEADER_OK" else null },
                decodeFull = { "FULL_OK" },
            ).getOrThrow()
            assertEquals("HEADER_OK", headerResult)

            // Download test
            val tempFile = File.createTempFile("webdav-test-", ".bin")
            try {
                var reported = 0L
                repo.downloadToLocal(cfg, "hello.txt", tempFile, onBytes = { reported += it }).getOrThrow()
                assertEquals(36L, reported)
                assertArrayEquals(storedFiles["/dav/hello.txt"], tempFile.readBytes())
            } finally {
                tempFile.delete()
            }

            // Cross-origin redirect must NOT leak Authorization header
            val redirected = repo.readFileBytesInMemory(cfg.id, "redirect.bin").getOrThrow()
            assertEquals("cdn-payload", redirected.decodeToString())
            assertNull(cdnAuthHeader.get())
            val downgrade = repo.readFileBytesInMemory(cfg.id, "downgrade.bin")
            assertEquals(302, (downgrade.exceptionOrNull() as? WebDavHttpException)?.code)
            assertEquals(0, cleartextRequests.get())

            // Write / Create / Rename / Delete
            repo.createFolder(cfg, "", "newdir").getOrThrow()
            assertEquals("MKCOL", lastMethod.get())

            repo.createTextFile(cfg, "", "note.txt").getOrThrow()
            assertEquals("PUT", lastMethod.get())
            assertEquals(0, storedFiles["/dav/note.txt"]?.size)

            repo.createTextFile(cfg, "", " spaced.txt ").getOrThrow()
            assertEquals("PUT", lastMethod.get())
            assertEquals(0, storedFiles["/dav/ spaced.txt "]?.size)

            repo.writeTextRemote(cfg.id, "note.txt", "你好 WebDAV").getOrThrow()
            assertEquals("你好 WebDAV", storedFiles["/dav/note.txt"]?.decodeToString())

            repo.rename(cfg, "note.txt", "renamed.txt", isDirectory = false).getOrThrow()
            assertEquals("MOVE", lastMethod.get())
            assertEquals("https://127.0.0.1:${server.address.port}/dav/renamed.txt", lastDestination.get())
            assertEquals("F", lastOverwrite.get())

            repo.delete(cfg, "note.txt", isDirectory = false).getOrThrow()
            assertEquals("DELETE", lastMethod.get())
            assertNull(storedFiles["/dav/note.txt"])
        } finally {
            repo.closeConnection(cfg.id)
            server.stop(0)
            cdnServer.stop(0)
            cleartextServer.stop(0)
        }
    }

    @Test
    fun handlesDigestAuthEndToEnd() = runTest {
        val tls = LocalTls()
        val realm = "DigestDAV"
        val nonce = "abc123nonce"
        val challengeCount = AtomicInteger(0)
        val earlyBasic = AtomicInteger(0)

        fun md5(s: String): String = MessageDigest.getInstance("MD5")
            .digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }

        val server = tls.newServer().apply {
            createContext("/") { ex ->
                val auth = ex.requestHeaders.getFirst("Authorization")
                if (auth?.startsWith("Basic ") == true) earlyBasic.incrementAndGet()
                if (ex.requestURI.path.endsWith("/redirect")) {
                    ex.responseHeaders.add("Location", "/dav/secret.txt")
                    ex.sendResponseHeaders(302, -1)
                    ex.close()
                    return@createContext
                }
                if (auth == null || !auth.startsWith("Digest ")) {
                    challengeCount.incrementAndGet()
                    ex.responseHeaders.add(
                        "WWW-Authenticate",
                        """Digest realm="$realm", nonce="$nonce", qop="auth", algorithm=MD5""",
                    )
                    ex.sendResponseHeaders(401, -1)
                    ex.close()
                    return@createContext
                }
                val params = WebDavRepository.parseAuthParams(auth.substring(7))
                val ha1 = md5("bob:DigestDAV:s3cr3t")
                val ha2 = md5("${ex.requestMethod}:${params["uri"]}")
                val expected = md5("$ha1:$nonce:${params["nc"]}:${params["cnonce"]}:auth:$ha2")
                if (params["response"] != expected) {
                    ex.sendResponseHeaders(403, -1)
                    ex.close()
                    return@createContext
                }
                val body = "digest-ok".toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            start()
        }

        val repo = tls.repository
        val cfg = SmbConnectionConfig(
            id = "digest-dav",
            name = "Digest",
            host = "127.0.0.1",
            port = server.address.port,
            shareName = "dav",
            username = "bob",
            password = "s3cr3t",
            protocol = RemoteProtocol.WEBDAV,
        )
        repo.registerConfigs(listOf(cfg))

        try {
            val first = repo.readFileBytesInMemory(cfg.id, "redirect").getOrThrow()
            assertEquals(0, earlyBasic.get())
            assertEquals("digest-ok", first.decodeToString())
            assertEquals(1, challengeCount.get())

            // Second request should reuse cached Digest state directly without another 401
            val second = repo.readFileBytesInMemory(cfg.id, "secret.txt").getOrThrow()
            assertEquals("digest-ok", second.decodeToString())
            assertEquals(1, challengeCount.get())
        } finally {
            repo.closeConnection(cfg.id)
            server.stop(0)
        }
    }

    private fun serveWithRange(ex: HttpExchange, bytes: ByteArray) {
        val range = ex.requestHeaders.getFirst("Range")
        if (range != null && range.startsWith("bytes=")) {
            val spec = range.removePrefix("bytes=").trim()
            val startStr = spec.substringBefore('-')
            val endStr = spec.substringAfter('-', "")
            val start = startStr.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val end = if (endStr.isEmpty()) bytes.lastIndex else minOf(bytes.lastIndex, endStr.toInt())
            if (start >= bytes.size || end < start) {
                ex.responseHeaders.add("Content-Range", "bytes */${bytes.size}")
                ex.sendResponseHeaders(416, -1)
                ex.close()
                return
            }
            val slice = bytes.copyOfRange(start, end + 1)
            ex.responseHeaders.add("Accept-Ranges", "bytes")
            ex.responseHeaders.add("Content-Range", "bytes $start-$end/${bytes.size}")
            ex.sendResponseHeaders(206, slice.size.toLong())
            ex.responseBody.use { it.write(slice) }
        } else {
            ex.responseHeaders.add("Accept-Ranges", "bytes")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
    }

    @Test fun encodedDelimitersRemainPartOfTheResourceName() {
        val xml = """<multistatus xmlns="DAV:"><response><href>/dav/C%23/What%3F%20%231.txt</href>
            <propstat><prop><getcontentlength>10</getcontentlength></prop></propstat>
            </response></multistatus>"""
        val items = WebDavRepository.parsePropfindXml(xml.toByteArray(), setOf("/dav/C%23/"))
        assertEquals("What? #1.txt", items.single().name)
    }


    @Test fun manualDownloadCancellationDoesNotReturnSuccess() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                exchange.sendResponseHeaders(200, 8)
                exchange.responseBody.use { it.write("original".toByteArray()) }
            }
            start()
        }
        val target = java.io.File.createTempFile("download", ".tmp")
        val repo = WebDavRepository()
        val config = SmbConnectionConfig(id = "cancel", name = "cancel", host = "127.0.0.1",
            port = server.address.port, shareName = "", protocol = RemoteProtocol.WEBDAV, anonymous = true, useHttps = false)
        try {
            val failure = runCatching { repo.downloadToLocal(config, "file", target, {}, { true }) }.exceptionOrNull()
            assertTrue(failure is kotlinx.coroutines.CancellationException)
        } finally {
            repo.closeConnection(config.id)
            server.stop(0)
            target.delete()
        }
    }

}
