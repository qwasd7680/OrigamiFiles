package com.origami.files.data

import com.origami.files.ui.screens.PlayerLibraryUiState
import com.origami.files.ui.screens.VideoMetadataController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class VideoScrapeBatchTest {
    @get:Rule val temp = TemporaryFolder()

    private fun video(path: String) = FileItem(path, path.substringAfterLast('/'), false, 100L, 42L)
    private val first = video("/Movies/Alpha.mkv")
    private val second = video("/Movies/Beta.mkv")
    private val config = VideoScrapeConfig(tmdbApiKey = "test", bangumiEnabled = false, tvmazeEnabled = false)
    private fun match(key: String) = ScrapedVideoMetadata(
        key, VideoMetadataProvider.TMDB, "42", VideoMediaType.MOVIE, "Manual", isManualMatch = true,
    )

    @Test fun manualMatchesAreExcludedEvenWhenAllItemsAreMatched() {
        val groups = VideoLibraryGrouper.group(listOf(first, second))
        val manual = groups.associate { it.key to match(it.key) }
        for (force in listOf(false, true)) {
            assertTrue(selectScrapeTargets(groups, manual, force).isEmpty())
            assertEquals(groups.drop(1), selectScrapeTargets(groups, manual - groups.last().key, force))
        }
        assertTrue(selectScrapeTargets(groups, emptyMap(), false) { true }.isEmpty())
        assertEquals(groups, selectScrapeTargets(groups, emptyMap(), true) { true })
    }

    @Test fun artworkAndBothNfoLookupsOnlyIndexFilesOnce() = runBlocking {
        val folder = temp.newFolder()
        val episode = video(folder.resolve("Story S01E01.mkv").invariantSeparatorsPath)
        fun sidecar(name: String, text: String) = folder.resolve(name).let {
            it.writeText(text)
            video(it.invariantSeparatorsPath)
        }
        val files = listOf(
            sidecar("poster.jpg", "poster"),
            sidecar("tvshow.nfo", "<tvshow><title>Story</title></tvshow>"),
            sidecar("Story S01E01.nfo", "<episodedetails><title>Start</title><episode>1</episode></episodedetails>"),
        )
        val reads = AtomicInteger()
        val counted = object : AbstractList<FileItem>() {
            override val size get() = files.size
            override fun get(index: Int) = files[index].also { reads.incrementAndGet() }
        }
        val catalog = VideoCatalog(listOf(episode), counted)
        reads.set(0) // Exclude the initial series grouping pass.
        val group = catalog.groups.single()
        val scraper = scraper { error("Local NFO should suffice") }
        val metadata = requireNotNull(scraper.scrapeGroup(group, catalog, config))
        assertEquals("Story", metadata.title)
        assertEquals("Start", metadata.episodes.values.single().title)
        assertEquals(VideoArtworkRef.fromSidecar(files.first()), metadata.posterRef)
        scraper.scrapeGroup(group, catalog, config)
        assertEquals(files.size, reads.get())
    }

    @Test fun bothSeasonsAndScopedSourcesKeepTheParentKey() {
        val episodes = listOf(video("/TV/Story/Season 01/E01.mkv"), video("/TV/Story/Season 02/E01.mkv"))
        val poster = video("/TV/Story/poster.jpg")
        val nfo = video("/TV/Story/Season 02/E01.nfo")
        val index = VideoCatalog(episodes, listOf(poster, nfo, video("/TV/Other/poster.jpg")))
        val group = index.groups.single()
        episodes.forEach { assertSame(group, index.byPath[it.path]) }
        val subset = index.groupsFor(episodes.drop(1)).single()
        assertEquals(group.key, subset.key)
        assertEquals(listOf(2), subset.seasons)
        assertEquals(setOf(poster, nfo), index.sidecarsFor(group).toSet())
    }

    @Test fun batchedMissesSurviveReloadExpireAndClearOnMatch() {
        val dir = temp.newFolder()
        val store = VideoMetadataCacheStore(dir)
        val keys = List(1000) { "file:/Movies/$it.mkv" }
        store.saveBatch(emptyList(), keys, 1000L)
        val reloaded = VideoMetadataCacheStore(dir)
        assertTrue(keys.all { reloaded.isRecentlyMissed(it, 1001L) })
        assertFalse(reloaded.isRecentlyMissed(keys.first(), 1001L + 86_400_000))
        reloaded.saveBatch(listOf(match(keys.first())), emptyList(), 2000L)
        assertFalse(VideoMetadataCacheStore(dir).isRecentlyMissed(keys.first(), 2001L))
        reloaded.clearAll()
        assertFalse(reloaded.isRecentlyMissed(keys.last(), 2001L))
    }

    @Test fun artworkEvictionTracksOverwritesAndPreservesRecentImages() {
        val dir = temp.newFolder()
        val cache = ArtworkDiskCache(dir, 100)
        val old = dir.resolve("old.img")
        val recent = dir.resolve("recent.img")
        cache.put(old, ByteArray(40))
        cache.put(recent, ByteArray(40))
        cache.put(recent, ByteArray(45) { 7 })
        assertTrue(old.exists())
        assertEquals(45L, recent.length())
        old.setLastModified(1000L)
        cache.put(dir.resolve("new.img"), ByteArray(30))
        assertFalse(old.exists())
        assertTrue(recent.exists())
        assertEquals(75L, dir.listFiles()!!.sumOf { it.length() })
        cache.clear()
        assertTrue(dir.listFiles()!!.isEmpty())
    }

    @Test fun workersAreBoundedAndFailuresAreNotMisses() = runBlocking {
        val targets = VideoLibraryGrouper.group(List(60) { video("/Movies/Title$it.mkv") })
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val outcomes = scrapeOutcomes(targets) { group ->
            val concurrent = active.incrementAndGet()
            peak.updateAndGet { maxOf(it, concurrent) }
            try {
                delay(2)
                if (group === targets.first()) throw IOException()
                null
            } finally {
                active.decrementAndGet()
            }
        }.toList()
        assertTrue(peak.get() in 1..3)
        assertEquals(60, outcomes.map { it.group.key }.distinct().size)
        assertEquals(1, outcomes.count { it.retryable })
    }

    // Intercept every request before transport. No external network or API credentials.
    private fun scraper(respond: (String) -> String): VideoMetadataScraper {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = respond(request.url.queryParameter("query").orEmpty())
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(body.toResponseBody()).build()
        }.build()
        return VideoMetadataScraper({ null }, VideoMetadataProviders(client))
    }

    @Test fun timeoutsAndMalformedResponsesAreRetryableButEmptySearchIsAMiss() = runBlocking {
        val scraper = scraper { query ->
            when (query) {
                "Alpha" -> throw SocketTimeoutException()
                "Beta" -> "not json"
                else -> """{"results":[]}"""
            }
        }
        val groups = VideoLibraryGrouper.group(listOf(first, second, video("/Movies/Gamma.mkv")))
        val results = scrapeOutcomes(groups) { scraper.scrapeGroup(it, VideoCatalog.EMPTY, config) }.toList()
        assertEquals(listOf("Gamma"), results.filterNot { it.retryable }.map { it.group.displayName })
        assertTrue(scraper.providers.testTmdbConnection(config.copy(tmdbApiBaseUrl = "bad host")).isFailure)
    }

    @Test fun binaryRemoteNfoFallsThroughToOnlineScraping() = runBlocking {
        val remoteVideo = FileItem(
            path = "smb://nas/Movies/Alpha.2024.mkv",
            name = "Alpha.2024.mkv",
            isDirectory = false,
            sizeBytes = 100L,
            lastModifiedMs = 42L,
            isRemoteSmb = true,
            remoteProtocol = RemoteProtocol.SMB,
            smbConnectionId = "nas",
            smbRelativePath = "Movies/Alpha.2024.mkv",
        )
        val binaryNfo = remoteVideo.copy(
            path = "smb://nas/Movies/Alpha.2024.nfo",
            name = "Alpha.2024.nfo",
            smbRelativePath = "Movies/Alpha.2024.nfo",
        )
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = if (request.url.encodedPath.contains("/search/")) {
                """{"results":[{"id":77,"media_type":"movie","title":"Alpha","release_date":"2024-01-01","vote_average":8.1}]}"""
            } else {
                """{"id":77,"title":"Alpha","release_date":"2024-01-01","vote_average":8.1,"overview":"Matched online"}"""
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(body.toResponseBody()).build()
        }.build()
        val scraper = VideoMetadataScraper(
            readRemote = { throw IllegalArgumentException("binary nfo") },
            providers = VideoMetadataProviders(client),
        )
        val catalog = VideoCatalog(listOf(remoteVideo), listOf(binaryNfo))
        val scraped = scraper.scrapeGroup(catalog.groups.single(), catalog, config)
        assertNotNull(scraped)
        assertEquals(VideoMetadataProvider.TMDB, scraped!!.provider)
        assertEquals("Alpha", scraped.title)
    }

    @Test fun refreshUsesTheDraftBeforeDataStoreEmitsItAndPreservesManualMatches() = runBlocking {
        val parent = CoroutineScope(coroutineContext + Job())
        val cache = VideoMetadataCacheStore(temp.newFolder())
        val videos = listOf(first, second)
        val manual = match("file:${first.path}")
        cache.save(manual)
        val complete = CompletableDeferred<Unit>()
        val queries = java.util.concurrent.ConcurrentLinkedQueue<String>()
        try {
            val old = config.copy(enabled = false, tmdbApiKey = "")
            val controller = VideoMetadataController(
                clearArtwork = {}, scope = parent, cacheStore = cache,
                scraper = scraper { query -> queries.add(query); """{"results":[]}""" },
                playerState = MutableStateFlow(PlayerLibraryUiState(allVideos = videos)),
                catalog = MutableStateFlow(VideoCatalog(videos, emptyList())),
                preferences = MutableStateFlow(AppPreferences(playerModeEnabled = true, videoScrapeConfig = old)),
                showBanner = { _, _ -> complete.complete(Unit) },
            )
            controller.scrapeAll(forceRefresh = true, config = config)
            withTimeout(5000) { complete.await() }
            assertEquals(listOf("Beta"), queries.toList())
            assertEquals(manual, cache.loadAll()[manual.targetKey])
            assertEquals(manual, controller.state.value.metadataByKey[manual.targetKey])
        } finally {
            parent.cancel()
        }
    }

    @Test fun additionalScanDuringActiveBatchIsProcessedAfterCompletion() = runBlocking {
        val parent = CoroutineScope(coroutineContext + Job())
        val gate = CountDownLatch(1)
        val started = CountDownLatch(1)
        val cache = VideoMetadataCacheStore(temp.newFolder())
        val player = MutableStateFlow(PlayerLibraryUiState(allVideos = listOf(first)))
        val catalog = MutableStateFlow(VideoCatalog(listOf(first), emptyList()))
        val requests = AtomicInteger()
        try {
            val controller = VideoMetadataController(
                clearArtwork = {}, scope = parent, cacheStore = cache,
                scraper = scraper {
                    requests.incrementAndGet()
                    started.countDown()
                    gate.await(5, TimeUnit.SECONDS)
                    """{"results":[]}"""
                },
                playerState = player, catalog = catalog,
                preferences = MutableStateFlow(AppPreferences(playerModeEnabled = true, videoScrapeConfig = config)),
                showBanner = { _, _ -> },
            )
            withTimeout(8000) {
                while (started.count != 0L) delay(10)
                val both = listOf(first, second)
                player.value = player.value.copy(allVideos = both)
                catalog.value = VideoCatalog(both, emptyList())
                delay(30)
                gate.countDown()
                while (!cache.isRecentlyMissed("file:${second.path}")) delay(10)
                controller.state.first { !it.isScraping }
                assertEquals(2, requests.get())
            }
        } finally {
            gate.countDown()
            parent.cancel()
        }
    }

    @Test fun excludedGroupsStayOutOfForcedAndAutomaticScrapes() {
        val groups = VideoLibraryGrouper.group(listOf(first, video("/Backup/Alpha.mkv")))
        val ignored = setOf("file:${first.path}")
        for (force in listOf(false, true)) {
            val eligible = selectScrapeTargets(groups, emptyMap(), force, excludedKeys = ignored)
            assertEquals(listOf("file:/Backup/Alpha.mkv"), eligible.map { it.key })
        }
    }

    @Test fun excludingAndRestoringAGroupPreservesItsManualMatch() = runBlocking {
        val parent = CoroutineScope(coroutineContext + Job())
        val cache = VideoMetadataCacheStore(temp.newFolder())
        val manual = match("file:${first.path}")
        cache.save(manual)
        val videos = listOf(first)
        val index = VideoCatalog(videos, emptyList())
        val group = index.groups.single()
        val prefs = MutableStateFlow(AppPreferences(playerModeEnabled = true, videoScrapeConfig = config))
        val forced = CompletableDeferred<Unit>()
        val requests = AtomicInteger()
        try {
            val controller = VideoMetadataController(
                clearArtwork = {}, scope = parent, cacheStore = cache,
                scraper = scraper {
                    requests.incrementAndGet()
                    """{"results":[]}"""
                },
                playerState = MutableStateFlow(PlayerLibraryUiState(allVideos = videos)),
                catalog = MutableStateFlow(index), preferences = prefs,
                showBanner = { _, _ -> forced.complete(Unit) },
            )
            withTimeout(5000) {
                controller.state.first { it.metadataByKey[group.key] == manual }
                prefs.value = prefs.value.copy(excludedVideoKeys = setOf(group.key))
                controller.state.first { group.key in it.excludedKeys && group.key !in it.metadataByKey }
                controller.openManualMatch(group)
                controller.scrapeSingleGroup(group)
                assertNull(controller.state.value.manualMatchTarget)
                controller.scrapeAll(forceRefresh = true)
                forced.await()
                assertEquals(0, requests.get())
                assertEquals(manual, cache.loadAll()[group.key])
                prefs.value = prefs.value.copy(excludedVideoKeys = emptySet())
                controller.state.first { it.metadataByKey[group.key] == manual && it.excludedKeys.isEmpty() }
                assertEquals(0, requests.get())
            }
        } finally {
            parent.cancel()
        }
    }

    @Test fun lateScrapeCannotRepopulateAnExcludedGroup() = runBlocking {
        val parent = CoroutineScope(coroutineContext + Job())
        val gate = CountDownLatch(1)
        val started = CompletableDeferred<Unit>()
        val cache = VideoMetadataCacheStore(temp.newFolder())
        val videos = listOf(first)
        val key = "file:${first.path}"
        val prefs = MutableStateFlow(AppPreferences(playerModeEnabled = true, videoScrapeConfig = config))
        val requests = AtomicInteger()
        try {
            val controller = VideoMetadataController(
                clearArtwork = {}, scope = parent, cacheStore = cache,
                scraper = scraper {
                    requests.incrementAndGet()
                    started.complete(Unit)
                    gate.await(6, TimeUnit.SECONDS)
                    """{"results":[]}"""
                },
                playerState = MutableStateFlow(PlayerLibraryUiState(allVideos = videos)),
                catalog = MutableStateFlow(VideoCatalog(videos, emptyList())), preferences = prefs,
                showBanner = { _, _ -> },
            )
            withTimeout(8000) {
                started.await()
                prefs.value = prefs.value.copy(excludedVideoKeys = setOf(key))
                controller.state.first { key in it.excludedKeys }
                gate.countDown()
                controller.state.first { !it.isScraping }
                assertFalse(cache.isRecentlyMissed(key))
                assertTrue(cache.loadAll().isEmpty())
                assertEquals(1, requests.get())
            }
        } finally {
            gate.countDown()
            parent.cancel()
        }
    }
}
