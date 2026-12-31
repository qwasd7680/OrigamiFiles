package com.origami.files.ui.screens

import androidx.compose.runtime.Immutable
import com.origami.files.R
import com.origami.files.data.AppPreferences
import com.origami.files.data.BannerTone
import com.origami.files.data.ScrapedVideoMetadata
import com.origami.files.data.VideoCatalog
import com.origami.files.data.VideoLibraryGroup
import com.origami.files.data.VideoMediaType
import com.origami.files.data.VideoMetadataCacheStore
import com.origami.files.data.VideoMetadataScraper
import com.origami.files.data.VideoScrapeCandidate
import com.origami.files.data.VideoScrapeConfig
import com.origami.files.data.VideoScrapeOutcome
import com.origami.files.data.scrapeOutcomes
import com.origami.files.data.selectScrapeTargets
import com.origami.files.i18n.AppStrings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Immutable
data class VideoMetadataSearchState(
    val query: String = "",
    val mediaTypeFilter: VideoMediaType? = null,
    val isLoading: Boolean = false,
    val searchedOnce: Boolean = false,
    val isApplying: Boolean = false,
    val candidates: List<VideoScrapeCandidate> = emptyList(),
)

@Immutable
data class VideoMetadataUiState(
    val metadataByKey: Map<String, ScrapedVideoMetadata> = emptyMap(),
    val excludedKeys: Set<String> = emptySet(),
    val isScraping: Boolean = false,
    val scrapedDone: Int = 0,
    val scrapedTotal: Int = 0,
    val currentTitle: String? = null,
    val manualMatchTarget: VideoLibraryGroup? = null,
    val searchState: VideoMetadataSearchState = VideoMetadataSearchState(),
    val showSettingsSheet: Boolean = false,
)

internal class VideoMetadataController(
    private val clearArtwork: () -> Unit,
    private val scope: CoroutineScope,
    private val scraper: VideoMetadataScraper,
    private val cacheStore: VideoMetadataCacheStore,
    private val playerState: StateFlow<PlayerLibraryUiState>,
    private val catalog: StateFlow<VideoCatalog>,
    private val preferences: StateFlow<AppPreferences>,
    private val showBanner: (String, BannerTone) -> Unit,
) {
    private val _state = MutableStateFlow(VideoMetadataUiState())
    val state: StateFlow<VideoMetadataUiState> = _state.asStateFlow()

    private var cacheLoaded = false
    private var batchScrapeJob: Job? = null
    private var searchJob: Job? = null
    private var applyJob: Job? = null
    private val cacheMutex = Mutex()
    private var autoPending = false
    private var automaticBatch = false
    private var lastConfig: VideoScrapeConfig? = null

    init {
        scope.launch {
            val settingsFlow = preferences
                .map { Triple(it.playerModeEnabled, it.videoScrapeConfig, it.excludedVideoKeys) }
                .distinctUntilChanged()
            combine(catalog, settingsFlow) { idx, settings -> idx to settings }
                .collect { (index, settings) ->
                    val (playerMode, config, excludedKeys) = settings
                    if (_state.value.manualMatchTarget?.key in excludedKeys) closeManualMatch()
                    if (!playerMode) {
                        cancelScrape()
                        return@collect
                    }
                    ensureCacheLoaded()
                    if (lastConfig != null && lastConfig != config) {
                        if (automaticBatch) cancelScrape()
                        withContext(Dispatchers.IO) { cacheStore.clearMisses() }
                    }
                    lastConfig = config
                    autoPending = config.enabled && index.groups.isNotEmpty()
                    drainAutoRequests()
                }
        }
    }

    private suspend fun ensureCacheLoaded() = cacheMutex.withLock {
        val excluded = preferences.value.excludedVideoKeys
        val current = _state.value
        if (cacheLoaded && current.excludedKeys == excluded) return@withLock
        // Keep the user's previous match on disk so opting back in is reversible.
        val visible = withContext(Dispatchers.IO) {
            val cached = if (cacheLoaded && excluded.containsAll(current.excludedKeys)) {
                current.metadataByKey
            } else {
                cacheStore.loadAll()
            }
            if (excluded.isEmpty()) cached else cached - excluded
        }
        _state.update { it.copy(metadataByKey = visible, excludedKeys = excluded) }
        cacheLoaded = true
    }

    // Coalesce scans while busy; always read latest index when the current job finishes.
    private fun drainAutoRequests() {
        if (!autoPending || batchScrapeJob != null) return
        autoPending = false
        val prefs = preferences.value
        if (prefs.playerModeEnabled && prefs.videoScrapeConfig.enabled) {
            startBatch(prefs.videoScrapeConfig, automatic = true)
        }
    }

    fun scrapeAll(
        forceRefresh: Boolean = false,
        config: VideoScrapeConfig = preferences.value.videoScrapeConfig,
    ) = startBatch(config, forceRefresh = forceRefresh)

    fun scrapeSingleGroup(group: VideoLibraryGroup) {
        if (group.key in preferences.value.excludedVideoKeys) return
        startBatch(preferences.value.videoScrapeConfig, forceRefresh = true, single = group)
    }

    fun openSettingsSheet() = _state.update { it.copy(showSettingsSheet = true) }

    fun closeSettingsSheet() = _state.update { it.copy(showSettingsSheet = false) }

    suspend fun testTmdbConfig(config: VideoScrapeConfig): Result<Unit> =
        scraper.providers.testTmdbConnection(config)

    fun cancelScrape() {
        autoPending = false
        batchScrapeJob?.cancel()
        batchScrapeJob = null
        automaticBatch = false
        resetProgress()
    }

    private fun resetProgress() = _state.update {
        it.copy(
            isScraping = false,
            scrapedDone = 0,
            scrapedTotal = 0,
            currentTitle = null,
        )
    }

    private fun startBatch(
        config: VideoScrapeConfig,
        automatic: Boolean = false,
        forceRefresh: Boolean = false,
        single: VideoLibraryGroup? = null,
    ) {
        val previous = batchScrapeJob
        previous?.cancel()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                previous?.join()
                ensureCacheLoaded()
                val index = catalog.first { it.videos == playerState.value.allVideos }
                val existing = _state.value.metadataByKey
                if (single != null && existing[single.key]?.isManualMatch == true) {
                    openManualMatch(single)
                    return@launch
                }
                val targets = withContext(Dispatchers.IO) {
                    if (forceRefresh && single == null) cacheStore.clearMisses()
                    selectScrapeTargets(
                        groups = single?.let(::listOf) ?: index.groups,
                        existing = existing,
                        forceRefresh = forceRefresh,
                        excludedKeys = preferences.value.excludedVideoKeys,
                        recentlyMissed = { automatic && cacheStore.isRecentlyMissed(it) },
                    )
                }
                if (targets.isEmpty()) {
                    if (!automatic) {
                        showBanner(AppStrings.get(R.string.video_scrape_no_videos), BannerTone.INFO)
                    }
                    return@launch
                }
                runBatch(targets, index, config, automatic)
            } finally {
                if (batchScrapeJob === coroutineContext[Job]) {
                    batchScrapeJob = null
                    automaticBatch = false
                    resetProgress()
                    drainAutoRequests()
                }
            }
        }
        automaticBatch = automatic
        batchScrapeJob = job
        job.start()
    }

    private suspend fun runBatch(
        targets: List<VideoLibraryGroup>,
        index: VideoCatalog,
        config: VideoScrapeConfig,
        automatic: Boolean,
    ) {
        val total = targets.size
        _state.update {
            it.copy(
                isScraping = true,
                scrapedDone = 0,
                scrapedTotal = total,
                currentTitle = targets.first().displayName,
            )
        }
        var done = 0
        var matched = 0
        var lastFlush = System.nanoTime()
        val buffer = ArrayList<VideoScrapeOutcome>(16)
        scrapeOutcomes(targets) { group ->
            // A user may opt out after this batch has already been queued.
            if (group.key in preferences.value.excludedVideoKeys) null else scraper.scrapeGroup(group, index, config)
        }.collect { result ->
            buffer += result
            done++
            if (done == total || buffer.size >= 16 || System.nanoTime() - lastFlush >= 250_000_000L) {
                matched += commitResults(buffer)
                buffer.clear()
                _state.update { it.copy(scrapedDone = done, currentTitle = result.group.displayName) }
                lastFlush = System.nanoTime()
            }
        }
        if (!automatic) {
            showBanner(
                AppStrings.get(R.string.video_scrape_done, matched, total),
                if (matched > 0) BannerTone.SUCCESS else BannerTone.INFO,
            )
        }
    }

    private suspend fun commitResults(buffer: List<VideoScrapeOutcome>): Int = cacheMutex.withLock {
        val existing = _state.value.metadataByKey
        val excluded = preferences.value.excludedVideoKeys
        val eligible = buffer.filter {
            !it.retryable && it.group.key !in excluded && existing[it.group.key]?.isManualMatch != true
        }
        if (eligible.isEmpty()) return@withLock 0
        val matches = eligible.mapNotNull { it.metadata }.associateBy { it.targetKey }
        val misses = eligible.filter { it.metadata == null }.map { it.group.key }
        withContext(NonCancellable) {
            val updated = withContext(Dispatchers.IO) {
                cacheStore.saveBatch(matches.values, misses)
                if (matches.isEmpty()) existing else existing + matches
            }
            if (updated !== existing) {
                _state.update { it.copy(metadataByKey = updated) }
            }
        }
        matches.size
    }

    fun openManualMatch(group: VideoLibraryGroup) {
        if (group.key in preferences.value.excludedVideoKeys) return
        val initialQuery = _state.value.metadataByKey[group.key]?.title?.takeIf { it.isNotBlank() }
            ?: group.query.cleanTitle.ifBlank { group.displayName }
        _state.update {
            it.copy(
                manualMatchTarget = group,
                searchState = VideoMetadataSearchState(query = initialQuery),
            )
        }
        if (initialQuery.isNotBlank()) searchCandidates(initialQuery, null)
    }

    fun closeManualMatch() {
        searchJob?.cancel()
        applyJob?.cancel()
        _state.update {
            it.copy(
                manualMatchTarget = null,
                searchState = VideoMetadataSearchState(),
            )
        }
    }

    fun updateSearchQuery(query: String) = _state.update {
        it.copy(searchState = it.searchState.copy(query = query))
    }

    fun updateSearchMediaTypeFilter(filter: VideoMediaType?) {
        val q = _state.value.searchState.query
        _state.update { it.copy(searchState = it.searchState.copy(mediaTypeFilter = filter)) }
        if (q.isNotBlank()) searchCandidates(q, filter)
    }

    fun searchCandidates(
        query: String,
        mediaTypeFilter: VideoMediaType? = _state.value.searchState.mediaTypeFilter,
    ) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        val target = _state.value.manualMatchTarget ?: return
        if (target.key in preferences.value.excludedVideoKeys) return
        val config = preferences.value.videoScrapeConfig
        searchJob?.cancel()
        searchJob = scope.launch {
            _state.update {
                it.copy(
                    searchState = it.searchState.copy(
                        query = query,
                        mediaTypeFilter = mediaTypeFilter,
                        isLoading = true,
                    ),
                )
            }
            val results = runCatching {
                scraper.providers.searchCandidates(
                    query = clean,
                    year = target.query.year,
                    mediaTypeFilter = mediaTypeFilter,
                    isAnimeHint = target.query.isAnimeHint,
                    config = config,
                )
            }.getOrDefault(emptyList())
            ensureActive()
            _state.update {
                it.copy(
                    searchState = it.searchState.copy(
                        isLoading = false,
                        searchedOnce = true,
                        candidates = results,
                    ),
                )
            }
        }
    }

    fun applyCandidate(candidate: VideoScrapeCandidate) {
        val target = _state.value.manualMatchTarget ?: return
        if (target.key in preferences.value.excludedVideoKeys) return
        val config = preferences.value.videoScrapeConfig
        applyJob?.cancel()
        applyJob = scope.launch {
            _state.update { it.copy(searchState = it.searchState.copy(isApplying = true)) }
            ensureCacheLoaded()
            val (sidecarPoster, sidecarBackdrop) = withContext(Dispatchers.Default) {
                catalog.value.sidecarIndex.findSidecarArtwork(target)
            }
            val detailed = runCatching {
                scraper.providers.fetchFullDetails(
                    targetKey = target.key,
                    candidate = candidate,
                    neededSeasons = target.seasons,
                    config = config,
                    isManualMatch = true,
                )
            }.getOrNull()
            ensureActive()
            if (detailed != null) {
                val merged = detailed.copy(
                    posterRef = detailed.posterRef ?: sidecarPoster,
                    backdropRef = detailed.backdropRef ?: sidecarBackdrop,
                )
                cacheMutex.withLock {
                    if (target.key in preferences.value.excludedVideoKeys) return@launch
                    withContext(NonCancellable) {
                        withContext(Dispatchers.IO) { cacheStore.save(merged) }
                        _state.update { it.copy(metadataByKey = it.metadataByKey + (target.key to merged)) }
                    }
                }
                ensureActive()
                searchJob?.cancel()
                _state.update {
                    it.copy(
                        manualMatchTarget = null,
                        searchState = VideoMetadataSearchState(),
                    )
                }
                showBanner(AppStrings.get(R.string.video_scrape_matched, merged.title), BannerTone.SUCCESS)
            } else {
                _state.update { it.copy(searchState = it.searchState.copy(isApplying = false)) }
                showBanner(AppStrings.get(R.string.video_scrape_apply_failed), BannerTone.ERROR)
            }
        }
    }

    fun clearMetadataFor(groupKey: String) = scope.launch {
        cacheMutex.withLock {
            withContext(Dispatchers.IO) { cacheStore.remove(groupKey) }
            _state.update { it.copy(metadataByKey = it.metadataByKey - groupKey) }
        }
        showBanner(AppStrings.get(R.string.video_scrape_cleared_single), BannerTone.INFO)
    }

    fun clearAllCache() {
        cancelScrape()
        applyJob?.cancel()
        scope.launch {
            cacheMutex.withLock {
                withContext(Dispatchers.IO) {
                    cacheStore.clearAll()
                    clearArtwork()
                }
                _state.update { it.copy(metadataByKey = emptyMap()) }
            }
            showBanner(AppStrings.get(R.string.video_scrape_cache_cleared), BannerTone.SUCCESS)
        }
    }
}
