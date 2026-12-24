package com.origami.files.data

import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

class LrcShareClientTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun catalogNegativePreFilterNormalizesWhitespaceAndSkipsAbsentTracks() {
        val catalog = LrcShareProtocol.normalizeCatalogText(
            "崂山道士\n马思唯\ndefinition\u00A0of\u00A0a\u00A0rap\u00A0flow\nright now (otaku mobb remix)\nyoungqueenz",
        )
        assertEquals("崂山道士", LrcShareProtocol.findMatchingTitleInCatalog(catalog, "崂山道士"))
        assertEquals("Definition of a Rap Flow", LrcShareProtocol.findMatchingTitleInCatalog(catalog, "Definition of a Rap Flow"))
        assertEquals("Right now", LrcShareProtocol.findMatchingTitleInCatalog(catalog, "Right now (Live)"))
        assertNull(LrcShareProtocol.findMatchingTitleInCatalog(catalog, "晴天"))

        assertEquals("马思唯", LrcShareProtocol.catalogContainsArtist(catalog, "Higher Brothers / 马思唯"))
        assertNull(LrcShareProtocol.catalogContainsArtist(catalog, "周杰伦"))

        assertTrue(LrcShareProtocol.manualQueryMatchesCatalog(catalog, "马思唯 崂山"))
        assertFalse(LrcShareProtocol.manualQueryMatchesCatalog(catalog, "周杰伦 晴天"))
    }

    @Test
    fun parsesMultiVersionLyricBundleAndStripsOutOfBoundsAttributionLines() {
        val lyricJson = """
            {
              "code": 200,
              "data": {
                "lyric_versions": [
                  {
                    "id": "lv_lrc",
                    "format": "lrc",
                    "langs": ["zh"],
                    "is_primary": true,
                    "lrc": "[ti:崂山道士]\n[length:4:04]\n[00:04.74]要学神仙 驾鹤飞天\n[419:19.999]本歌词来自于:X2ISPANDA@lrcshare.com"
                  },
                  {
                    "id": "lv_ttml",
                    "format": "ttml",
                    "langs": ["zh"],
                    "is_primary": false,
                    "ttml_text": "<?xml version='1.0' encoding='utf-8'?><tt xmlns=\"http://www.w3.org/ns/ttml\"><body><div><p begin=\"0:04.598\" end=\"0:08.303\"><span begin=\"0:04.598\" end=\"0:04.847\">要</span><span begin=\"0:04.847\" end=\"0:05.458\">学</span></p><p begin=\"06:59:19.999\" end=\"06:59:20.999\">本歌词来自于:LunaBeat@lrcshare.com</p></div></body></tt>"
                  }
                ]
              }
            }
        """.trimIndent()

        val bundle = LrcShareProtocol.parseLyricResponse(lyricJson)
        assertNotNull(bundle)
        assertEquals(244, bundle!!.durationSec)
        assertTrue(bundle.wordLyrics!!.contains("<span"))
        assertTrue(bundle.syncedLyrics!!.contains("[00:04.74]"))

        // TTML sentinel attribution line (06:59:19.999) must be stripped
        val ttmlParsed = LrcShareProtocol.stripOutOfBoundsAttributionLines(LyricsParser.parse(bundle.wordLyrics))
        assertEquals(1, ttmlParsed.lines.size)
        assertEquals("要学", ttmlParsed.lines.first().text)

        // LRC sentinel attribution line ([419:19.999]) must be stripped
        val lrcParsed = LrcShareProtocol.stripOutOfBoundsAttributionLines(LyricsParser.parse(bundle.syncedLyrics))
        assertEquals(1, lrcParsed.lines.size)
        assertEquals("要学神仙 驾鹤飞天", lrcParsed.lines.first().text)
    }

    @Test
    fun clientFollowsCatalogFirstAndAutoRefreshesOnHttp419() {
        val catalogCalls = AtomicInteger(0)
        val searchCalls = AtomicInteger(0)
        val lyricCalls = AtomicInteger(0)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/catalog") { ex ->
            val n = catalogCalls.incrementAndGet()
            assertEquals("ls_test_key_1234", ex.requestHeaders.getFirst("X-API-Key"))
            val token = if (n == 1) "tok_expired" else "tok_fresh"
            val body = """{"code":200,"data":{"text":"崂山道士\n马思唯","session_token":"$token"}}""".toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/v1/search") { ex ->
            searchCalls.incrementAndGet()
            val session = ex.requestHeaders.getFirst("X-LrcShare-Session")
            if (session == "tok_expired") {
                val body = """{"code":419,"message":"session expired"}""".toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(419, body.size.toLong())
                ex.responseBody.use { it.write(body) }
                return@createContext
            }
            assertEquals("tok_fresh", session)
            val body = """{"code":200,"data":{"items":[{"id":"s_masiwei_002","title":"崂山道士","artists":[{"id":"a1","name":"马思唯"}],"album":{"id":"al1","name":"P.E.I Vol.2"}}]}}"""
                .toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/v1/lyric/") { ex ->
            lyricCalls.incrementAndGet()
            assertEquals("tok_fresh", ex.requestHeaders.getFirst("X-LrcShare-Session"))
            val body = """{"code":200,"data":{"lyric_versions":[{"id":"lv1","format":"lrc","langs":["zh"],"is_primary":true,"lrc":"[length:4:04]\n[00:04.74]要学神仙 驾鹤飞天\n[419:19.999]署名"}]}}"""
                .toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val client = LrcShareClient(
                httpClient = OkHttpClient(),
                cacheDir = tempFolder.newFolder("ls_cache"),
                apiKey = "ls_test_key_1234",
                baseUrl = baseUrl,
            )

            // 1. Absent track in auto-match: fetches /v1/catalog once, sends ZERO /v1/search requests!
            val miss = client.search(
                query = "晴天 周杰伦",
                targetTitle = "晴天",
                targetArtist = "周杰伦",
                targetAlbum = null,
                targetDurationSec = 269,
                isManualSearch = false,
            )
            assertTrue(miss.isEmpty())
            assertEquals(1, catalogCalls.get())
            assertEquals(0, searchCalls.get())

            // 2. Present track: hits 419 -> refreshes /v1/catalog -> retries /v1/search -> fetches /v1/lyric
            val hits = client.search(
                query = "崂山道士 马思唯",
                targetTitle = "崂山道士",
                targetArtist = "马思唯",
                targetAlbum = "P.E.I Vol.2",
                targetDurationSec = 244,
                isManualSearch = false,
            )
            assertEquals(1, hits.size)
            assertEquals(OnlineLyricProvider.LRCSHARE, hits.first().provider)
            assertEquals("崂山道士", hits.first().title)
            assertEquals(244, hits.first().durationSec)
            assertEquals(2, catalogCalls.get()) // initial + 419 refresh
            assertEquals(2, searchCalls.get())  // expired + retry
            assertEquals(1, lyricCalls.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun clientHandlesHtml403WafErrorGracefully() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/catalog") { ex ->
            val html = "<html><body>403 Forbidden</body></html>".toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(403, html.size.toLong())
            ex.responseBody.use { it.write(html) }
        }
        server.start()
        try {
            val client = LrcShareClient(
                httpClient = OkHttpClient(),
                cacheDir = tempFolder.newFolder("ls_403"),
                apiKey = "ls_bad_key",
                baseUrl = "http://127.0.0.1:${server.address.port}",
            )
            val hits = client.search("崂山道士", "崂山道士", "马思唯", null, null, isManualSearch = true)
            assertTrue(hits.isEmpty())
        } finally {
            server.stop(0)
        }
    }
}
