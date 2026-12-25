package com.origami.files.data

import com.origami.files.ui.theme.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class VideoMetadataScraperTest {

    @Test
    fun parsesKodiMovieNfoAndRejectsXxeDoctype() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes" ?>
            <movie>
              <title>沙丘2</title>
              <originaltitle>Dune: Part Two</originaltitle>
              <year>2024</year>
              <runtime>166</runtime>
              <ratings>
                <rating name="themoviedb" max="10" default="true">
                  <value>8.3</value>
                </rating>
              </ratings>
              <plot>保罗·厄崔迪与弗雷曼人结盟。</plot>
              <genre>科幻</genre>
              <genre>冒险</genre>
              <uniqueid type="tmdb" default="true">693134</uniqueid>
              <actor><name>Timothée Chalamet</name></actor>
              <actor><name>Zendaya</name></actor>
              <thumb aspect="poster">https://image.tmdb.org/t/p/w500/poster.jpg</thumb>
              <fanart><thumb>https://image.tmdb.org/t/p/w1280/bg.jpg</thumb></fanart>
            </movie>
        """.trimIndent()

        val parsed = NfoMetadataParser.parse(xml)
        assertNotNull(parsed)
        assertEquals(VideoMediaType.MOVIE, parsed!!.mediaType)
        assertEquals("沙丘2", parsed.title)
        assertEquals("Dune: Part Two", parsed.originalTitle)
        assertEquals(2024, parsed.year)
        assertEquals(166, parsed.runtimeMinutes)
        assertEquals(8.3, parsed.rating!!, 0.01)
        assertEquals(listOf("科幻", "冒险"), parsed.genres)
        assertEquals("693134", parsed.tmdbId)
        assertEquals(listOf("Timothée Chalamet", "Zendaya"), parsed.cast)
        assertEquals("https://image.tmdb.org/t/p/w500/poster.jpg", parsed.posterUrl)
        assertEquals("https://image.tmdb.org/t/p/w1280/bg.jpg", parsed.backdropUrl)

        val xxe = """
            <?xml version="1.0"?>
            <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
            <movie><title>&xxe;</title></movie>
        """.trimIndent()
        assertNull(NfoMetadataParser.parse(xxe))
    }

    @Test
    fun parsesTmdbSearchDetailAndSeasonEpisodes() {
        val searchJson = """
            {
              "results": [
                {
                  "id": 209867,
                  "media_type": "tv",
                  "name": "葬送的芙莉莲",
                  "original_name": "葬送のフリーレン",
                  "first_air_date": "2023-09-29",
                  "vote_average": 8.8,
                  "overview": "勇者一行讨伐魔王之后的故事。",
                  "poster_path": "/frieren_p.jpg",
                  "backdrop_path": "/frieren_b.jpg"
                }
              ]
            }
        """.trimIndent()

        val candidates = VideoScrapeJsonParsers.parseTmdbSearch(
            json = searchJson,
            forcedMediaType = null,
            imageBaseUrl = "https://img.example.com/t/p",
            targetTitle = "葬送的芙莉莲",
            targetYear = 2023,
            targetMediaType = VideoMediaType.TV,
        )
        assertEquals(1, candidates.size)
        val c = candidates.first()
        assertEquals(VideoMetadataProvider.TMDB, c.provider)
        assertEquals("209867", c.providerId)
        assertEquals(VideoMediaType.TV, c.mediaType)
        assertEquals("https://img.example.com/t/p/w500/frieren_p.jpg", c.posterRef)
        assertTrue(c.score >= VideoMatchScorer.AUTO_MATCH_MIN_SCORE)

        val detailJson = """
            {
              "id": 209867,
              "name": "葬送的芙莉莲",
              "original_name": "葬送のフリーレン",
              "first_air_date": "2023-09-29",
              "vote_average": 8.8,
              "vote_count": 1200,
              "number_of_seasons": 1,
              "episode_run_time": [24],
              "genres": [{"id": 16, "name": "动画"}, {"id": 10765, "name": "奇幻"}],
              "overview": "勇者一行讨伐魔王之后。",
              "poster_path": "/frieren_p.jpg",
              "backdrop_path": "/frieren_b.jpg",
              "credits": { "cast": [{"name": "种崎敦美"}, {"name": "市之濑加那"}] }
            }
        """.trimIndent()
        val detail = VideoScrapeJsonParsers.parseTmdbDetail(
            json = detailJson,
            targetKey = "series:l:/anime/frieren",
            mediaType = VideoMediaType.TV,
            imageBaseUrl = VideoScrapeConfig.DEFAULT_TMDB_IMAGE_BASE,
            isManualMatch = false,
            nowMs = 123456L,
        )
        assertNotNull(detail)
        assertEquals(24, detail!!.runtimeMinutes)
        assertEquals(listOf("动画", "奇幻"), detail.genres)
        assertEquals(listOf("种崎敦美", "市之濑加那"), detail.cast)

        val seasonJson = """
            {
              "season_number": 1,
              "episodes": [
                {
                  "season_number": 1,
                  "episode_number": 1,
                  "name": "冒险的终点",
                  "overview": "打倒魔王后凯旋归来。",
                  "still_path": "/ep1.jpg",
                  "air_date": "2023-09-29",
                  "runtime": 28
                }
              ]
            }
        """.trimIndent()
        val eps = VideoScrapeJsonParsers.parseTmdbSeasonEpisodes(seasonJson, VideoScrapeConfig.DEFAULT_TMDB_IMAGE_BASE)
        assertEquals(1, eps.size)
        assertEquals("S1E1", eps.first().key)
        assertEquals("冒险的终点", eps.first().title)
        assertEquals("https://image.tmdb.org/t/p/w500/ep1.jpg", eps.first().stillRef)
    }

    @Test
    fun parsesBangumiSearchDetailAndEpisodes() {
        val searchJson = """
            {
              "data": [
                {
                  "id": 400602,
                  "name": "葬送のフリーレン",
                  "name_cn": "葬送的芙莉莲",
                  "date": "2023-09-29",
                  "platform": "TV",
                  "eps": 28,
                  "summary": "后日谈奇幻冒险。",
                  "rating": { "score": 8.6, "total": 25000 },
                  "images": { "large": "https://lain.bgm.tv/pic/cover/l/abc.jpg" }
                }
              ]
            }
        """.trimIndent()
        val hits = VideoScrapeJsonParsers.parseBangumiSearchV0(
            json = searchJson,
            targetTitle = "葬送のフリーレン",
            targetYear = 2023,
            targetMediaType = VideoMediaType.TV,
            isAnimeHint = true,
        )
        assertEquals(1, hits.size)
        assertEquals(VideoMetadataProvider.BANGUMI, hits.first().provider)
        assertEquals("葬送的芙莉莲", hits.first().title)
        assertTrue(hits.first().score >= VideoMatchScorer.AUTO_MATCH_MIN_SCORE)

        val epJson = """
            {
              "data": [
                { "type": 0, "ep": 1, "sort": 1, "name": "冒険の終わり", "name_cn": "冒险的终点", "airdate": "2023-09-29", "duration_seconds": 1680 }
              ]
            }
        """.trimIndent()
        val eps = VideoScrapeJsonParsers.parseBangumiEpisodes(epJson)
        assertEquals(1, eps.size)
        assertEquals("冒险的终点", eps.first().title)
        assertEquals(28, eps.first().runtimeMinutes)
    }

    @Test
    fun parsesTvMazeSearchAndStripsHtmlFromOverview() {
        val json = """
            [
              {
                "score": 0.9,
                "show": {
                  "id": 169,
                  "name": "Breaking Bad",
                  "premiered": "2008-01-20",
                  "rating": { "average": 9.3 },
                  "summary": "<p><b>Breaking Bad</b> follows Walter White &amp; Jesse Pinkman.</p>",
                  "image": { "original": "https://static.tvmaze.com/uploads/bb.jpg" }
                }
              }
            ]
        """.trimIndent()
        val hits = VideoScrapeJsonParsers.parseTvMazeSearch(json, "Breaking Bad", 2008, VideoMediaType.TV)
        assertEquals(1, hits.size)
        assertEquals("Breaking Bad follows Walter White & Jesse Pinkman.", hits.first().overview)
        assertEquals(2008, hits.first().year)
    }

    @Test
    fun configDetectsApiKeyVsBearerTokenAndNormalizesCustomProxyUrls() {
        val v3 = VideoScrapeConfig(tmdbApiKey = "a1b2c3d4e5f6g7h8i9j0k1l2m3n4o5p6")
        assertTrue(v3.hasTmdbKey)
        assertFalse(v3.isBearerToken)

        val v4 = VideoScrapeConfig(
            tmdbApiKey = "Bearer eyJhbGciOiJIUzI1NiJ9.eyJhdWQiOiIxMjM0NTY3OCJ9.signature_token_here",
            tmdbApiBaseUrl = "tmdb-proxy.example.com/3/",
            tmdbImageBaseUrl = "https://tmdb-img.example.com/t/p/",
        )
        assertTrue(v4.hasTmdbKey)
        assertTrue(v4.isBearerToken)
        assertEquals("https://tmdb-proxy.example.com/3", v4.effectiveApiBaseUrl)
        assertEquals("https://tmdb-img.example.com/t/p", v4.effectiveImageBaseUrl)
    }

    @Test
    fun metadataCodecAndCacheStoreRoundTripCleanly() {
        val tmpDir = Files.createTempDirectory("video_meta_test").toFile()
        try {
            val store = VideoMetadataCacheStore(tmpDir)
            val meta = ScrapedVideoMetadata(
                targetKey = "series:r:SMB:nas1:Anime/Frieren",
                provider = VideoMetadataProvider.TMDB,
                providerId = "209867",
                mediaType = VideoMediaType.TV,
                title = "葬送的芙莉莲",
                originalTitle = "葬送のフリーレン",
                year = 2023,
                rating = 8.9,
                voteCount = 1500,
                genres = listOf("动画", "奇幻"),
                overview = "第一行\n\"带引号\"与\\反斜杠",
                posterRef = "https://image.tmdb.org/t/p/w500/p.jpg",
                backdropRef = "https://image.tmdb.org/t/p/w1280/b.jpg",
                runtimeMinutes = 24,
                cast = listOf("种崎敦美"),
                seasonCount = 1,
                episodes = mapOf(
                    "S1E1" to ScrapedEpisodeInfo(
                        season = 1,
                        episode = 1,
                        title = "冒险的终点",
                        overview = "开篇集",
                        stillRef = "https://image.tmdb.org/t/p/w500/e1.jpg",
                        airDate = "2023-09-29",
                        runtimeMinutes = 28,
                    ),
                ),
                updatedAtMs = 999999L,
                isManualMatch = true,
            )

            store.save(meta)
            val loaded = store.loadAll()
            assertEquals(1, loaded.size)
            val restored = loaded[meta.targetKey]
            assertEquals(meta, restored)

            store.recordMiss("file:/tmp/home_clip.mp4", nowMs = 1000L)
            assertTrue(store.isRecentlyMissed("file:/tmp/home_clip.mp4", nowMs = 2000L))
            store.clearMisses()
            assertFalse(store.isRecentlyMissed("file:/tmp/home_clip.mp4", nowMs = 2000L))

            store.remove(meta.targetKey)
            assertTrue(store.loadAll().isEmpty())
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun sidecarArtworkRefEncodesAndDecodesRemoteSmbItems() {
        val poster = FileItem(
            path = "smb://nas1/Anime/Frieren/poster.jpg",
            name = "poster.jpg",
            isDirectory = false,
            sizeBytes = 42_000L,
            lastModifiedMs = 555_000L,
            category = FileCategory.IMAGE,
            isRemoteSmb = true,
            remoteProtocol = RemoteProtocol.SMB,
            smbConnectionId = "nas1",
            smbRelativePath = "Anime/Frieren/poster.jpg",
        )
        val ref = VideoArtworkRef.fromSidecar(poster)
        val req = VideoArtworkRef.toSmbImageRequestOrNull(ref, maxDimensionPx = 480)
        assertNotNull(req)
        assertEquals("nas1", req!!.connectionId)
        assertEquals("Anime/Frieren/poster.jpg", req.remotePath)
        assertEquals(RemoteProtocol.SMB, req.protocol)
        assertEquals(42_000L, req.sizeBytes)
        assertEquals(555_000L, req.lastModifiedMs)
        assertEquals(480, req.maxDimensionPx)
    }

    @Test fun handlesEmptyBangumiSearchAndOnlyUsesTopLevelPoster() {
        assertTrue(VideoScrapeJsonParsers.parseBangumiSearchLegacy(
            """{"results":0,"list":null}""", "Title", null, null,
        ).isEmpty())
        val nfo = """<movie><title>A</title><actor><thumb>https://example.org/actor</thumb></actor>
            <thumb aspect="poster">https://example.org/poster</thumb></movie>"""
        assertEquals("https://example.org/poster", NfoMetadataParser.parse(nfo)?.posterUrl)
        val episodes = VideoScrapeJsonParsers.parseBangumiEpisodes(
            """{"data":[{"type":1,"ep":0,"sort":3,"name":"Special"}]}""")
        assertEquals(3, episodes.single().episode)
    }

    @Test fun missKeysRoundTripLineBreaks() {
        val dir = Files.createTempDirectory("miss-log").toFile()
        try {
            VideoMetadataCacheStore(dir).recordMiss("a\nb\tc")
            assertTrue(VideoMetadataCacheStore(dir).isRecentlyMissed("a\nb\tc"))
        } finally {
            java.io.File(dir, "_misses.tsv").delete()
            dir.delete()
        }
    }

}
