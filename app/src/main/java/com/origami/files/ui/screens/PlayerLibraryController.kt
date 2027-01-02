package com.origami.files.ui.screens

import androidx.compose.runtime.Immutable
import com.origami.files.R
import com.origami.files.data.AppPreferences
import com.origami.files.data.AudioMetadataLoader
import com.origami.files.data.BannerTone
import com.origami.files.data.FileItem
import com.origami.files.data.FileSorter
import com.origami.files.data.MediaFolderKind
import com.origami.files.data.MediaLibraryFolder
import com.origami.files.data.MediaLibraryFolderStore
import com.origami.files.data.MediaLibraryIndexCodec
import com.origami.files.data.MediaLibraryIndexStore
import com.origami.files.data.PlaybackHistoryEntry
import com.origami.files.data.PlaybackHistoryStore
import com.origami.files.data.PlayerMediaRules
import com.origami.files.data.RemoteFiles
import com.origami.files.data.RemoteMediaThumbFetcher
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbPathUtils
import com.origami.files.data.SmbRepository
import com.origami.files.data.SortField
import com.origami.files.data.StorageRepository
import com.origami.files.data.UserPlaylist
import com.origami.files.data.UserPlaylistCodec
import com.origami.files.data.UserPlaylistStore
import com.origami.files.data.VideoCatalog
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.theme.FileCategory
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

@Immutable
data class PlayerHistoryItem(
    val entry: PlaybackHistoryEntry,
    val item: FileItem,
) {
    val progress: Float
        get() = if (entry.durationMs > 0L) {
            (entry.positionMs.toFloat() / entry.durationMs).coerceIn(0f, 1f)
        } else {
            0f
        }
    val remainingMs: Long get() = (entry.durationMs - entry.positionMs).coerceAtLeast(0L)
}

@Immutable
data class PlayerScanProgress(
    val isScanning: Boolean = false,
    val folderLabel: String? = null,
    val scannedDirs: Int = 0,
    val discoveredMedia: Int = 0,
    val isReadingTags: Boolean = false,
    val taggedCount: Int = 0,
    val tagTotalCount: Int = 0,
)

@Immutable
data class PlayerBrowseState(
    val selectedSourceKey: String = SOURCE_ALL,
    val visibleItems: List<FileItem> = emptyList(),
    val searchQuery: String = "",
) {
    companion object {
        const val SOURCE_ALL = "__all__"
        const val SOURCE_LOCAL = "__local__"
    }
}

@Immutable
data class FolderPickerState(
    val isOpen: Boolean = false,
    val isRemote: Boolean = true,
    val selectedServer: SmbConnectionConfig? = null,
    val currentLocalPath: String = "",
    val currentRemotePath: String = "",
    val folders: List<FileItem> = emptyList(),
    val quickLocalFolders: List<FileItem> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val defaultKind: MediaFolderKind = MediaFolderKind.BOTH,
) {
    fun canNavigateUp(root: String): Boolean = if (isRemote) {
        currentRemotePath.isNotEmpty()
    } else {
        currentLocalPath.trimEnd('/') != root.trimEnd('/') && File(currentLocalPath).parent != null
    }
}

@Immutable
data class PlayerLibraryUiState(
    val history: List<PlayerHistoryItem> = emptyList(),
    val allVideos: List<FileItem> = emptyList(),
    val videoSidecars: List<FileItem> = emptyList(),
    val allMusic: List<FileItem> = emptyList(),
    val folderCounts: Map<String, Pair<Int, Int>> = emptyMap(),
    val offlineServerIds: Set<String> = emptySet(),
    val scanProgress: PlayerScanProgress = PlayerScanProgress(),
    val videoBrowse: PlayerBrowseState = PlayerBrowseState(),
    val musicBrowse: PlayerBrowseState = PlayerBrowseState(),
    val playlists: List<UserPlaylist> = emptyList(),
    val folderPicker: FolderPickerState = FolderPickerState(),
)

/** Whitelist-based media library controller. All access to [indexByFolder] is guarded by [indexLock]. */
internal class PlayerLibraryController(
    private val scope: CoroutineScope,
    private val storageRepository: StorageRepository,
    private val remoteFiles: RemoteFiles,
    private val playbackHistoryStore: PlaybackHistoryStore,
    private val indexStore: MediaLibraryIndexStore,
    private val playlistStore: UserPlaylistStore,
    private val preferences: StateFlow<AppPreferences>,
    private val showBanner: (String, BannerTone) -> Unit,
) {
    companion object {
        private const val MAX_SCAN_DEPTH = 8
        private const val MAX_SCAN_DIRS_PER_FOLDER = 400
        private const val MAX_SCAN_FILES_PER_FOLDER = 10_000
        private const val REMOTE_CONCURRENCY = 4
        private val SPECIAL_SOURCES = setOf(PlayerBrowseState.SOURCE_ALL, PlayerBrowseState.SOURCE_LOCAL)
    }

    private val _state = MutableStateFlow(PlayerLibraryUiState())
    val state: StateFlow<PlayerLibraryUiState> = _state.asStateFlow()
    val videoCatalog = state
        .map { it.allVideos to it.videoSidecars }
        .distinctUntilChanged()
        .conflate()
        .map { (v, s) -> withContext(Dispatchers.Default) { VideoCatalog(v, s) } }
        .stateIn(scope, SharingStarted.Eagerly, VideoCatalog.EMPTY)

    private var scanJob: Job? = null
    private var rebuildJob: Job? = null
    private var tagBackfillJob: Job? = null
    private var connectivityJob: Job? = null
    private var networkDebounceJob: Job? = null
    private var pickerJob: Job? = null
    private val queuedFolders = ConcurrentHashMap<String, MediaLibraryFolder>()
    private val tagAttemptedPaths = ConcurrentHashMap.newKeySet<String>()
    private val offlineServers = ConcurrentHashMap.newKeySet<String>()
    private val indexLock = Any()
    private val indexByFolder = linkedMapOf<String, List<FileItem>>()
    @Volatile private var indexLoadedFromDisk = false
    @Volatile private var playlistsLoadedFromDisk = false

    private sealed interface FolderScanOutcome {
        data class Success(val items: List<FileItem>) : FolderScanOutcome
        data class ServerOffline(
            val connectionId: String,
            val serverLabel: String,
            val errorMessage: String?,
        ) : FolderScanOutcome
        data object Skipped : FolderScanOutcome
    }

    init {
        scope.launch {
            val prefsFlow = preferences
                .map { Triple(it.playbackHistoryRetentionDays, it.smbConnections, it.playerModeEnabled) }
                .distinctUntilChanged()
            combine(playbackHistoryStore.entryCount, prefsFlow) { _, t -> t }
                .collect { (retention, conns, enabled) ->
                    if (enabled) reloadHistory(retention, conns)
                }
        }
        scope.launch {
            preferences
                .map { Triple(it.playerModeEnabled, it.mediaLibraryFolders, it.playerFilterShortAudio) }
                .distinctUntilChanged()
                .collect { (enabled, folders, _) ->
                    if (enabled) {
                        ensureDiskIndexLoaded()
                        reconcileFoldersAndRefresh(folders)
                    }
                }
        }
    }

    private fun folderKey(f: MediaLibraryFolder) = MediaLibraryFolderStore.normalizeKey(f.path)
    private fun snapshotIndex() = synchronized(indexLock) { LinkedHashMap(indexByFolder) }
    private fun getFolderIndex(key: String) = synchronized(indexLock) { indexByFolder[key].orEmpty() }
    private fun hasFolderIndex(key: String) = synchronized(indexLock) { key in indexByFolder }
    private fun setFolderIndex(key: String, items: List<FileItem>) = synchronized(indexLock) {
        indexByFolder[key] = items
    }

    private fun persistIndex() {
        val snap = snapshotIndex()
        scope.launch(Dispatchers.IO) { indexStore.save(snap) }
    }

    private fun isServerOffline(id: String?) = id != null && id in offlineServers

    private fun updateScan(block: (PlayerScanProgress) -> PlayerScanProgress) =
        _state.update { it.copy(scanProgress = block(it.scanProgress)) }

    private fun updatePicker(block: (FolderPickerState) -> FolderPickerState) =
        _state.update { it.copy(folderPicker = block(it.folderPicker)) }

    private fun snapshotOnlineItems(predicate: (FileItem) -> Boolean): List<FileItem> {
        val offline = offlineServers.toSet()
        return synchronized(indexLock) {
            indexByFolder.values
                .asSequence()
                .flatten()
                .filter { !it.isDirectory && (!it.isRemoteSmb || it.smbConnectionId !in offline) && predicate(it) }
                .distinctBy { it.path }
                .toList()
        }
    }

    private suspend fun ensureDiskIndexLoaded() {
        if (!playlistsLoadedFromDisk) {
            val loaded = withContext(Dispatchers.IO) { playlistStore.load() }
            _state.update { it.copy(playlists = loaded) }
            playlistsLoadedFromDisk = true
        }
        if (indexLoadedFromDisk) return
        val loaded = withContext(Dispatchers.IO) { indexStore.load() }
        synchronized(indexLock) {
            if (!indexLoadedFromDisk) {
                indexByFolder.clear()
                indexByFolder.putAll(loaded)
                indexLoadedFromDisk = true
            }
        }
    }

    private fun reconcileFoldersAndRefresh(folders: List<MediaLibraryFolder>) {
        val activeKeys = folders.map(::folderKey).toSet()
        val removed = synchronized(indexLock) {
            indexByFolder.keys.filterNot { it in activeKeys }.mapNotNull(indexByFolder::remove)
        }
        if (removed.isNotEmpty()) {
            // A restored source has no cached durations. Read its tags again
            // before the short-audio filter decides which tracks to display.
            for (items in removed) for (item in items) tagAttemptedPaths.remove(item.path)
            persistIndex()
        }
        offlineServers.retainAll(preferences.value.smbConnections.mapTo(mutableSetOf()) { it.id })
        _state.update { cur ->
            val v = cur.videoBrowse.selectedSourceKey
            val m = cur.musicBrowse.selectedSourceKey
            val nextVideoBrowse = if (v !in SPECIAL_SOURCES && v !in activeKeys) {
                cur.videoBrowse.copy(selectedSourceKey = PlayerBrowseState.SOURCE_ALL)
            } else {
                cur.videoBrowse
            }
            val nextMusicBrowse = if (m !in SPECIAL_SOURCES && m !in activeKeys) {
                cur.musicBrowse.copy(selectedSourceKey = PlayerBrowseState.SOURCE_ALL)
            } else {
                cur.musicBrowse
            }
            cur.copy(
                offlineServerIds = offlineServers.toSet(),
                videoBrowse = nextVideoBrowse,
                musicBrowse = nextMusicBrowse,
            )
        }
        rebuildUiFromIndex()
        if (folders.any { it.isRemote }) {
            verifyRemoteConnections(
                autoRescanRecovered = false,
                autoScanUnindexedOnline = true,
                announceOffline = false,
            )
        } else {
            val unindexed = folders.filterNot { hasFolderIndex(folderKey(it)) }
            if (unindexed.isNotEmpty()) {
                scanFolders(unindexed, showCompletionBanner = true)
            } else {
                scheduleTagBackfillIfNeeded(folders)
            }
        }
    }

    private suspend fun probeRemoteServers(
        ids: List<String>,
        cfgMap: Map<String, SmbConnectionConfig>,
        resetStale: Boolean,
        timeoutMs: Int = 2_500,
    ) = withContext(Dispatchers.IO) {
        coroutineScope {
            ids.distinct().map { id ->
                async {
                    val cfg = cfgMap[id] ?: return@async id to false
                    val repo = remoteFiles[cfg.protocol]
                    val wasOffline = id in offlineServers
                    if (resetStale) {
                        repo.clearUnreachable(id)
                        if (wasOffline) remoteFiles.close(id)
                    }
                    val ok = repo.isServerReachable(cfg, timeoutMs)
                    if (ok) {
                        if (wasOffline && !resetStale) remoteFiles.close(id)
                        repo.clearUnreachable(id)
                        if (resetStale || wasOffline) RemoteMediaThumbFetcher.clearNegativeCache(id)
                    } else {
                        repo.markUnreachable(id)
                    }
                    id to ok
                }
            }.awaitAll()
        }
    }

    fun onNetworkChanged() {
        networkDebounceJob?.cancel()
        networkDebounceJob = scope.launch {
            delay(900L)
            verifyRemoteConnections(
                autoRescanRecovered = true,
                autoScanUnindexedOnline = false,
                announceOffline = true,
                forceResetSessions = true,
            )
        }
    }

    fun verifyRemoteConnections(
        autoRescanRecovered: Boolean = true,
        autoScanUnindexedOnline: Boolean = false,
        announceOffline: Boolean = true,
        forceResetSessions: Boolean = false,
    ) {
        if (!preferences.value.playerModeEnabled) return
        if (!forceResetSessions && scanJob?.isActive == true) {
            if (autoScanUnindexedOnline) {
                preferences.value.mediaLibraryFolders.forEach { folder ->
                    if (!hasFolderIndex(folderKey(folder))) queuedFolders[folderKey(folder)] = folder
                }
            }
            return
        }
        val folders = preferences.value.mediaLibraryFolders
        val remoteIds = folders.mapNotNull { if (it.isRemote) it.connectionId else null }.distinct()
        if (remoteIds.isEmpty()) return
        if (forceResetSessions) {
            scanJob?.cancel()
            scanJob = null
            tagBackfillJob?.cancel()
            tagBackfillJob = null
            updateScan { PlayerScanProgress() }
        }
        connectivityJob?.cancel()
        connectivityJob = scope.launch {
            ensureDiskIndexLoaded()
            if (forceResetSessions) withContext(Dispatchers.IO) { remoteFiles.resetAllForNetworkChange() }
            val prefs = preferences.value
            val cfgMap = prefs.smbConnections.associateBy { it.id }
            val newlyOffline = mutableListOf<String>()
            val recovered = mutableSetOf<String>()
            var changed = false
            for ((id, ok) in probeRemoteServers(remoteIds, cfgMap, resetStale = false)) {
                if (!ok && offlineServers.add(id)) {
                    changed = true
                    cfgMap[id]?.displayLabel?.let(newlyOffline::add)
                } else if (ok && offlineServers.remove(id)) {
                    changed = true
                    recovered.add(id)
                }
            }
            if (newlyOffline.isNotEmpty()) {
                tagBackfillJob?.cancel()
                tagBackfillJob = null
                if (scanJob?.isActive != true) updateScan { PlayerScanProgress() }
            }
            if (changed) {
                reloadHistory(prefs.playbackHistoryRetentionDays, prefs.smbConnections)
                rebuildUiFromIndex()
                if (announceOffline && newlyOffline.isNotEmpty()) {
                    showBanner(
                        AppStrings.get(R.string.player_remote_offline_hidden, newlyOffline.joinToString("、")),
                        BannerTone.WARNING,
                    )
                }
            }
            val toScan = buildList {
                if (autoRescanRecovered && recovered.isNotEmpty()) {
                    addAll(folders.filter { it.isRemote && it.connectionId in recovered })
                }
                if (autoScanUnindexedOnline) {
                    addAll(
                        folders.filter {
                            (!it.isRemote || !isServerOffline(it.connectionId)) && !hasFolderIndex(folderKey(it))
                        },
                    )
                }
            }.distinctBy(::folderKey)
            if (toScan.isNotEmpty()) {
                scanFolders(toScan, showCompletionBanner = true)
            } else if (autoScanUnindexedOnline) {
                scheduleTagBackfillIfNeeded(folders)
            }
        }
    }

    fun reportRemoteError(connectionId: String) {
        if (!preferences.value.playerModeEnabled || connectionId in offlineServers) return
        val cfg = preferences.value.smbConnections.firstOrNull { it.id == connectionId } ?: return
        if (preferences.value.mediaLibraryFolders.none { it.isRemote && it.connectionId == connectionId }) return
        scope.launch {
            val reachable = probeRemoteServers(
                ids = listOf(connectionId),
                cfgMap = mapOf(connectionId to cfg),
                resetStale = false,
                timeoutMs = 2_000,
            ).first().second
            if (!reachable) markServerOffline(connectionId, cfg.displayLabel, announce = true)
        }
    }

    fun reportRemoteSuccess(connectionId: String) {
        if (!offlineServers.remove(connectionId)) return
        RemoteMediaThumbFetcher.clearNegativeCache(connectionId)
        val recovered = preferences.value.mediaLibraryFolders.filter { it.isRemote && it.connectionId == connectionId }
        rebuildUiFromIndex()
        if (recovered.isNotEmpty() && preferences.value.playerModeEnabled && scanJob?.isActive != true) {
            scanFolders(recovered, showCompletionBanner = true)
        }
    }

    private fun markServerOffline(connectionId: String, serverLabel: String?, announce: Boolean) {
        val added = offlineServers.add(connectionId)
        val cfg = preferences.value.smbConnections.firstOrNull { it.id == connectionId }
        scope.launch(Dispatchers.IO) {
            if (cfg != null) {
                remoteFiles[cfg.protocol].markUnreachable(connectionId)
            } else {
                remoteFiles.close(connectionId)
            }
        }
        if (added) {
            scope.launch {
                reloadHistory(preferences.value.playbackHistoryRetentionDays, preferences.value.smbConnections)
            }
            rebuildUiFromIndex()
            if (announce && !serverLabel.isNullOrBlank()) {
                showBanner(AppStrings.get(R.string.player_remote_offline_hidden, serverLabel), BannerTone.WARNING)
            }
        }
    }

    private fun scheduleTagBackfillIfNeeded(folders: List<MediaLibraryFolder>) {
        if (scanJob?.isActive == true || tagBackfillJob?.isActive == true) return
        val eligible = folders.filter { it.matchesMusic() && (!it.isRemote || !isServerOffline(it.connectionId)) }
        val needsTags = eligible.any { f ->
            getFolderIndex(folderKey(f)).any {
                it.category == FileCategory.AUDIO &&
                    it.mediaTitle == null &&
                    it.mediaArtist == null &&
                    it.mediaAlbum == null &&
                    it.durationMs == null &&
                    it.path !in tagAttemptedPaths
            }
        }
        if (!needsTags) return
        tagBackfillJob = scope.launch {
            try {
                var dirty = false
                for (f in eligible) {
                    ensureActive()
                    if (f.isRemote && isServerOffline(f.connectionId)) continue
                    val key = folderKey(f)
                    val existing = getFolderIndex(key).ifEmpty { continue }
                    val enriched = enrichAudioMetadata(existing, f, reportProgress = true)
                    if (enriched != null && enriched != existing) {
                        setFolderIndex(key, enriched)
                        dirty = true
                        rebuildUiFromIndex()
                    }
                }
                if (dirty) persistIndex()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort background tag enrichment.
            } finally {
                updateScan { PlayerScanProgress() }
            }
        }
    }

    private suspend fun reloadHistory(retentionDays: Int, connections: List<SmbConnectionConfig>) {
        val cfgMap = connections.associateBy { it.id }
        val offline = offlineServers.toSet()
        val items = withContext(Dispatchers.IO) {
            playbackHistoryStore
                .listEntries(retentionDays)
                .asSequence()
                .filter { it.isVideo }
                .mapNotNull { entry ->
                    val item = PlayerMediaRules.toFileItemOrNull(entry, cfgMap) ?: return@mapNotNull null
                    val unavailableRemote = item.isRemoteSmb && item.smbConnectionId in offline
                    val missingLocal = !item.isRemoteSmb && !File(item.path).exists()
                    if (unavailableRemote || missingLocal) return@mapNotNull null
                    PlayerHistoryItem(entry = entry, item = item)
                }
                .toList()
        }
        _state.update { it.copy(history = items) }
    }

    fun scanAllFolders() {
        tagAttemptedPaths.clear()
        val folders = preferences.value.mediaLibraryFolders
        if (folders.isEmpty()) {
            scope.launch {
                reloadHistory(preferences.value.playbackHistoryRetentionDays, preferences.value.smbConnections)
            }
            rebuildUiFromIndex()
        } else {
            scanFolders(folders, showCompletionBanner = true)
        }
    }

    fun scanSingleFolder(folder: MediaLibraryFolder) {
        getFolderIndex(folderKey(folder)).forEach { tagAttemptedPaths.remove(it.path) }
        scanFolders(listOf(folder), showCompletionBanner = true)
    }

    fun cancelScan() {
        queuedFolders.clear()
        connectivityJob?.cancel()
        connectivityJob = null
        scanJob?.cancel()
        scanJob = null
        tagBackfillJob?.cancel()
        tagBackfillJob = null
        updateScan { PlayerScanProgress() }
    }

    private fun scanFolders(targets: List<MediaLibraryFolder>, showCompletionBanner: Boolean) {
        if (targets.isEmpty()) return
        if (scanJob?.isActive == true) {
            targets.forEach { queuedFolders[folderKey(it)] = it }
            return
        }
        connectivityJob?.cancel()
        tagBackfillJob?.cancel()
        scanJob = scope.launch {
            ensureDiskIndexLoaded()
            val prefs = preferences.value
            val cfgMap = prefs.smbConnections.associateBy { it.id }
            val dirs = AtomicInteger(0)
            val media = AtomicInteger(0)
            val reachable = mutableMapOf<String, Boolean>()
            val offlineLabels = linkedSetOf<String>()
            var anyOk = false
            updateScan { PlayerScanProgress(isScanning = true, folderLabel = targets.first().label) }
            try {
                val rIds = targets.mapNotNull { if (it.isRemote) it.connectionId else null }.distinct()
                if (rIds.isNotEmpty()) {
                    probeRemoteServers(rIds, cfgMap, resetStale = true).forEach { (id, ok) ->
                        reachable[id] = ok
                        if (ok) {
                            offlineServers.remove(id)
                        } else {
                            offlineServers.add(id)
                            cfgMap[id]?.displayLabel?.let(offlineLabels::add)
                        }
                    }
                    rebuildUiFromIndex()
                }
                reloadHistory(prefs.playbackHistoryRetentionDays, prefs.smbConnections)
                for (folder in targets) {
                    ensureActive()
                    val isFolderOffline = folder.isRemote && (
                        folder.connectionId == null ||
                            reachable[folder.connectionId] == false ||
                            folder.connectionId in offlineServers
                        )
                    if (isFolderOffline) continue
                    updateScan {
                        it.copy(
                            isScanning = true,
                            folderLabel = folder.label,
                            isReadingTags = false,
                            taggedCount = 0,
                            tagTotalCount = 0,
                        )
                    }
                    val onProg: (Int, Int) -> Unit = { a, b ->
                        val td = dirs.addAndGet(a)
                        val tm = media.addAndGet(b)
                        updateScan {
                            it.copy(
                                isScanning = true,
                                isReadingTags = false,
                                scannedDirs = td,
                                discoveredMedia = tm,
                            )
                        }
                    }
                    val outcome = withContext(Dispatchers.IO) {
                        if (!folder.isRemote) {
                            val dir = File(folder.path)
                            if (!dir.exists() || !dir.isDirectory) {
                                FolderScanOutcome.Success(emptyList())
                            } else {
                                scanTree(
                                    rootKey = dir.absolutePath,
                                    isRemote = false,
                                    cfg = null,
                                    smartSort = prefs.smartNumericSort,
                                    onProgress = onProg,
                                )
                            }
                        } else {
                            val cfg = folder.connectionId?.let(cfgMap::get)
                                ?: return@withContext FolderScanOutcome.Skipped
                            scanTree(
                                rootKey = SmbPathUtils.normalize(folder.remotePath.orEmpty()),
                                isRemote = true,
                                cfg = cfg,
                                smartSort = prefs.smartNumericSort,
                                onProgress = onProg,
                            )
                        }
                    }
                    val key = folderKey(folder)
                    when (outcome) {
                        is FolderScanOutcome.Success -> {
                            anyOk = true
                            val merged = carryForwardCachedTags(getFolderIndex(key), outcome.items)
                            setFolderIndex(key, merged)
                            rebuildUiFromIndex()
                            if (folder.matchesMusic()) {
                                val enriched = enrichAudioMetadata(merged, folder, reportProgress = true)
                                if (enriched != null) {
                                    setFolderIndex(key, enriched)
                                    rebuildUiFromIndex()
                                } else if (folder.isRemote && folder.connectionId != null) {
                                    reachable[folder.connectionId] = false
                                    cfgMap[folder.connectionId]?.displayLabel?.let(offlineLabels::add)
                                }
                            }
                        }
                        is FolderScanOutcome.ServerOffline -> {
                            reachable[outcome.connectionId] = false
                            offlineLabels.add(outcome.serverLabel)
                            markServerOffline(outcome.connectionId, outcome.serverLabel, announce = false)
                        }
                        FolderScanOutcome.Skipped -> Unit
                    }
                }
                persistIndex()
                reloadHistory(prefs.playbackHistoryRetentionDays, prefs.smbConnections)
                val published = rebuildUiFromIndex()
                if (showCompletionBanner) published.join()
                if (showCompletionBanner && !published.isCancelled) {
                    val cur = _state.value
                    val (msg, tone) = when {
                        offlineLabels.isNotEmpty() && !anyOk -> AppStrings.get(
                            R.string.player_remote_offline_hidden,
                            offlineLabels.joinToString("、"),
                        ) to BannerTone.WARNING
                        offlineLabels.isNotEmpty() -> AppStrings.get(
                            R.string.player_scan_done_partial_offline,
                            cur.allVideos.size,
                            cur.allMusic.size,
                            offlineLabels.joinToString("、"),
                        ) to BannerTone.WARNING
                        else -> AppStrings.get(
                            R.string.player_scan_done,
                            cur.allVideos.size,
                            cur.allMusic.size,
                        ) to BannerTone.SUCCESS
                    }
                    showBanner(msg, tone)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (err: Throwable) {
                showBanner(err.message ?: AppStrings.get(R.string.player_load_failed), BannerTone.ERROR)
            } finally {
                if (scanJob == coroutineContext[Job]) {
                    scanJob = null
                    updateScan { PlayerScanProgress() }
                    val pending = queuedFolders.values.filter { it in preferences.value.mediaLibraryFolders }
                    queuedFolders.clear()
                    if (pending.isNotEmpty()) scanFolders(pending, showCompletionBanner = true)
                }
            }
        }
    }

    private suspend fun scanTree(
        rootKey: String,
        isRemote: Boolean,
        cfg: SmbConnectionConfig?,
        smartSort: Boolean,
        onProgress: (Int, Int) -> Unit,
    ): FolderScanOutcome {
        val results = mutableListOf<FileItem>()
        val visited = mutableSetOf<String>()
        val sem = Semaphore(if (isRemote) REMOTE_CONCURRENCY else 1)
        var frontier = listOf(rootKey)
        var depth = 0
        var totalDirs = 0
        while (
            frontier.isNotEmpty() &&
            depth <= MAX_SCAN_DEPTH &&
            totalDirs < MAX_SCAN_DIRS_PER_FOLDER &&
            results.size < MAX_SCAN_FILES_PER_FOLDER
        ) {
            val batch = frontier.filter { path ->
                val visitKey = if (isRemote) path else runCatching { File(path).canonicalPath }.getOrDefault(path)
                visited.add(visitKey)
            }.take(MAX_SCAN_DIRS_PER_FOLDER - totalDirs)
            if (batch.isEmpty()) break
            val listed = coroutineScope {
                batch.map { dir ->
                    async {
                        sem.withPermit {
                            ensureActive()
                            if (isRemote && cfg != null) {
                                remoteFiles[cfg.protocol].listDirectory(
                                    config = cfg,
                                    remotePath = dir,
                                    showHidden = false,
                                    sortField = SortField.NAME,
                                    sortAscending = true,
                                    smartNumericSort = smartSort,
                                )
                            } else {
                                storageRepository.listDirectory(
                                    path = dir,
                                    showHidden = false,
                                    sortField = SortField.NAME,
                                    sortAscending = true,
                                    smartNumericSort = smartSort,
                                )
                            }
                        }
                    }
                }.awaitAll()
            }
            val next = mutableListOf<String>()
            for (res in listed) {
                val err = res.exceptionOrNull()
                if (err != null) {
                    val serverDown = isRemote && cfg != null && (
                        depth == 0 ||
                            SmbRepository.isConnectOrUnreachableError(err) ||
                            SmbRepository.isStaleTransportError(err)
                        )
                    if (serverDown) {
                        return FolderScanOutcome.ServerOffline(cfg.id, cfg.displayLabel, err.message)
                    }
                    totalDirs++
                    onProgress(1, 0)
                    continue
                }
                totalDirs++
                var media = 0
                for (entry in res.getOrNull().orEmpty()) {
                    if (entry.isDirectory) {
                        if (depth < MAX_SCAN_DEPTH && !MediaLibraryIndexCodec.shouldSkipDirectoryName(entry.name)) {
                            if (isRemote) {
                                entry.smbRelativePath?.let { next.add(SmbPathUtils.normalize(it)) }
                            } else {
                                next.add(entry.path)
                            }
                        }
                    } else if (MediaLibraryIndexCodec.isIndexableFile(entry) && results.size < MAX_SCAN_FILES_PER_FOLDER) {
                        results.add(entry)
                        if (entry.category == FileCategory.VIDEO || entry.category == FileCategory.AUDIO) media++
                    }
                }
                onProgress(1, media)
            }
            frontier = next
            depth++
        }
        return FolderScanOutcome.Success(results)
    }

    private fun carryForwardCachedTags(previous: List<FileItem>, fresh: List<FileItem>): List<FileItem> {
        if (previous.isEmpty()) return fresh
        val prevMap = previous.associateBy { it.path }
        return fresh.map { item ->
            val old = prevMap[item.path]
            val hasCachedTags = old != null &&
                old.sizeBytes == item.sizeBytes &&
                old.lastModifiedMs == item.lastModifiedMs &&
                (old.mediaTitle != null ||
                    old.mediaArtist != null ||
                    old.mediaAlbum != null ||
                    old.trackNumber != null ||
                    old.discNumber != null ||
                    old.durationMs != null)
            if (hasCachedTags) {
                item.copy(
                    mediaTitle = old.mediaTitle,
                    mediaArtist = old.mediaArtist,
                    mediaAlbum = old.mediaAlbum,
                    trackNumber = old.trackNumber,
                    discNumber = old.discNumber,
                    year = old.year,
                    copyright = old.copyright,
                    durationMs = item.durationMs ?: old.durationMs,
                )
            } else {
                item
            }
        }
    }

    private suspend fun enrichAudioMetadata(
        items: List<FileItem>,
        folder: MediaLibraryFolder,
        reportProgress: Boolean,
    ): List<FileItem>? {
        val pending = items.indices.filter { idx ->
            items[idx].let { item ->
                val missingInfo = (item.mediaTitle == null && item.mediaArtist == null && item.mediaAlbum == null) ||
                    item.durationMs == null
                !item.isDirectory &&
                    item.category == FileCategory.AUDIO &&
                    missingInfo &&
                    item.path !in tagAttemptedPaths
            }
        }
        if (pending.isEmpty()) return items
        val updated = items.toMutableList()
        val done = AtomicInteger(0)
        val aborted = AtomicBoolean(false)
        val total = pending.size
        val isRemote = items[pending.first()].isRemoteSmb
        val sem = Semaphore(if (isRemote) 3 else 8)
        if (reportProgress) {
            updateScan {
                it.copy(
                    isScanning = true,
                    folderLabel = folder.label,
                    isReadingTags = true,
                    taggedCount = 0,
                    tagTotalCount = total,
                )
            }
        }
        withContext(Dispatchers.IO) {
            coroutineScope {
                pending.map { idx ->
                    async {
                        sem.withPermit {
                            ensureActive()
                            if (aborted.get()) return@withPermit
                            val t = items[idx]
                            val tags = try {
                                AudioMetadataLoader.loadBasicTags(t, remoteFiles, isRemote)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                if (aborted.compareAndSet(false, true) && folder.connectionId != null) {
                                    val label = preferences.value.smbConnections
                                        .firstOrNull { it.id == folder.connectionId }
                                        ?.displayLabel
                                    markServerOffline(folder.connectionId, label, announce = false)
                                }
                                return@withPermit
                            }
                            tagAttemptedPaths.add(t.path)
                            val hasAnyTag = tags.title != null ||
                                tags.artist != null ||
                                tags.album != null ||
                                tags.trackNumber != null ||
                                tags.discNumber != null ||
                                tags.year != null ||
                                tags.copyright != null ||
                                tags.durationMs != null
                            if (hasAnyTag) {
                                synchronized(updated) {
                                    updated[idx] = t.copy(
                                        mediaTitle = tags.title ?: t.mediaTitle,
                                        mediaArtist = tags.artist ?: t.mediaArtist,
                                        mediaAlbum = tags.album ?: t.mediaAlbum,
                                        trackNumber = tags.trackNumber ?: t.trackNumber,
                                        discNumber = tags.discNumber ?: t.discNumber,
                                        year = tags.year ?: t.year,
                                        copyright = tags.copyright ?: t.copyright,
                                        durationMs = t.durationMs ?: tags.durationMs,
                                    )
                                }
                            }
                            val fin = done.incrementAndGet()
                            if (reportProgress && !aborted.get() && (fin == total || fin % 4 == 0)) {
                                updateScan {
                                    it.copy(
                                        isScanning = true,
                                        folderLabel = folder.label,
                                        isReadingTags = true,
                                        taggedCount = fin,
                                        tagTotalCount = total,
                                    )
                                }
                            }
                        }
                    }
                }.awaitAll()
            }
        }
        return if (aborted.get()) null else updated
    }

    private fun rebuildUiFromIndex(): Job {
        val prefs = preferences.value
        val snap = snapshotIndex()
        val offline = offlineServers.toSet()
        rebuildJob?.cancel()
        val job = scope.launch(Dispatchers.Default) {
            val allV = mutableListOf<FileItem>()
            val allM = mutableListOf<FileItem>()
            val locV = mutableListOf<FileItem>()
            val locM = mutableListOf<FileItem>()
            val sidecars = mutableListOf<FileItem>()
            val vByF = mutableMapOf<String, List<FileItem>>()
            val mByF = mutableMapOf<String, List<FileItem>>()
            val counts = mutableMapOf<String, Pair<Int, Int>>()
            val offKeys = mutableSetOf<String>()
            for (f in prefs.mediaLibraryFolders) {
                val key = folderKey(f)
                if (f.isRemote && f.connectionId in offline) {
                    offKeys += key
                    vByF[key] = emptyList()
                    mByF[key] = emptyList()
                    counts[key] = 0 to 0
                    continue
                }
                val raw = snap[key].orEmpty()
                val vids = if (f.matchesVideo()) {
                    raw.filterTo(sidecars) {
                        !it.isDirectory && it.category != FileCategory.VIDEO && it.category != FileCategory.AUDIO
                    }
                    FileSorter.sort(
                        items = raw.filter { !it.isDirectory && it.category == FileCategory.VIDEO },
                        field = SortField.NAME,
                        ascending = true,
                        smartNumericSort = prefs.smartNumericSort,
                    ).items
                } else {
                    emptyList()
                }
                val auds = if (f.matchesMusic()) {
                    val audioItems = raw.filter {
                        !it.isDirectory &&
                            it.category == FileCategory.AUDIO &&
                            (f.isRemote || !prefs.playerFilterShortAudio || !PlayerMediaRules.isLikelyJunkLocalAudio(it))
                    }
                    FileSorter.sort(
                        items = audioItems,
                        field = SortField.NAME,
                        ascending = true,
                        smartNumericSort = prefs.smartNumericSort,
                    ).items
                } else {
                    emptyList()
                }
                vByF[key] = vids
                mByF[key] = auds
                counts[key] = vids.size to auds.size
                allV += vids
                allM += auds
                if (!f.isRemote) {
                    locV += vids
                    locM += auds
                }
            }
            val dv = allV.distinctBy { it.path }
            val dm = allM.distinctBy { it.path }
            val dlv = locV.distinctBy { it.path }
            val dlm = locM.distinctBy { it.path }
            ensureActive()
            _state.update { cur ->
                val vs = if (cur.videoBrowse.selectedSourceKey in offKeys) {
                    PlayerBrowseState.SOURCE_ALL
                } else {
                    cur.videoBrowse.selectedSourceKey
                }
                val ms = if (cur.musicBrowse.selectedSourceKey in offKeys) {
                    PlayerBrowseState.SOURCE_ALL
                } else {
                    cur.musicBrowse.selectedSourceKey
                }
                cur.copy(
                    allVideos = dv,
                    videoSidecars = sidecars.distinctBy { it.path },
                    allMusic = dm,
                    folderCounts = counts,
                    offlineServerIds = offline,
                    videoBrowse = cur.videoBrowse.copy(
                        selectedSourceKey = vs,
                        visibleItems = selectItems(vs, dv, dlv, vByF),
                    ),
                    musicBrowse = cur.musicBrowse.copy(
                        selectedSourceKey = ms,
                        visibleItems = selectItems(ms, dm, dlm, mByF),
                    ),
                )
            }
        }
        rebuildJob = job
        return job
    }

    private fun selectItems(
        k: String,
        all: List<FileItem>,
        loc: List<FileItem>,
        byF: Map<String, List<FileItem>>,
    ) = when (k) {
        PlayerBrowseState.SOURCE_ALL -> all
        PlayerBrowseState.SOURCE_LOCAL -> loc
        else -> byF[k].orEmpty()
    }

    fun selectVideoSource(sourceKey: String) {
        if (sourceKey == _state.value.videoBrowse.selectedSourceKey) return
        if (sourceKey == PlayerBrowseState.SOURCE_ALL) {
            _state.update {
                it.copy(videoBrowse = it.videoBrowse.copy(selectedSourceKey = sourceKey, visibleItems = it.allVideos))
            }
            return
        }
        _state.update { it.copy(videoBrowse = it.videoBrowse.copy(selectedSourceKey = sourceKey)) }
        rebuildUiFromIndex()
    }

    fun setVideoSearchQuery(query: String) =
        _state.update { it.copy(videoBrowse = it.videoBrowse.copy(searchQuery = query)) }

    fun selectMusicSource(sourceKey: String) {
        _state.update { it.copy(musicBrowse = it.musicBrowse.copy(selectedSourceKey = sourceKey)) }
        rebuildUiFromIndex()
    }

    fun setMusicSearchQuery(query: String) =
        _state.update { it.copy(musicBrowse = it.musicBrowse.copy(searchQuery = query)) }

    private fun persistPlaylists(updated: List<UserPlaylist>) {
        _state.update { it.copy(playlists = updated) }
        val snapshot = updated.toList()
        scope.launch(Dispatchers.IO) { playlistStore.save(snapshot) }
    }

    fun createPlaylist(name: String, initialTrackPaths: List<String> = emptyList()): UserPlaylist? {
        val clean = name.trim().ifEmpty { return null }
        val now = System.currentTimeMillis()
        val created = UserPlaylist(
            id = UserPlaylistCodec.newId(),
            name = clean,
            trackPaths = initialTrackPaths.map(String::trim).filter(String::isNotEmpty).distinct(),
            createdAtMs = now,
            updatedAtMs = now,
        )
        persistPlaylists(_state.value.playlists + created)
        showBanner(AppStrings.get(R.string.player_playlist_created, clean), BannerTone.SUCCESS)
        return created
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        val clean = newName.trim().ifEmpty { return }
        val updated = UserPlaylistCodec.rename(_state.value.playlists, playlistId, clean)
        if (updated != _state.value.playlists) persistPlaylists(updated)
    }

    fun deletePlaylist(playlistId: String) {
        val target = _state.value.playlists.firstOrNull { it.id == playlistId } ?: return
        persistPlaylists(_state.value.playlists.filterNot { it.id == playlistId })
        showBanner(AppStrings.get(R.string.player_playlist_deleted, target.name), BannerTone.INFO)
    }

    fun addTrackToPlaylist(playlistId: String, trackPath: String) =
        addTracksToPlaylist(playlistId, listOf(trackPath))

    fun addTracksToPlaylist(playlistId: String, trackPaths: List<String>) {
        val target = _state.value.playlists.firstOrNull { it.id == playlistId } ?: return
        val updated = UserPlaylistCodec.addTracks(_state.value.playlists, playlistId, trackPaths)
        val newSize = updated.firstOrNull { it.id == playlistId }?.trackPaths?.size ?: 0
        val added = (newSize - target.trackPaths.size).coerceAtLeast(0)
        persistPlaylists(updated)
        val msg = if (added > 0) {
            AppStrings.get(R.string.player_playlist_added, added, target.name)
        } else {
            AppStrings.get(R.string.player_playlist_already_exists, target.name)
        }
        showBanner(msg, if (added > 0) BannerTone.SUCCESS else BannerTone.INFO)
    }

    fun removeTrackFromPlaylist(playlistId: String, trackPath: String) {
        val updated = UserPlaylistCodec.removeTrack(_state.value.playlists, playlistId, trackPath)
        if (updated != _state.value.playlists) persistPlaylists(updated)
    }

    fun allIndexedSidecars(): List<FileItem> =
        snapshotOnlineItems { it.category != FileCategory.VIDEO && it.category != FileCategory.AUDIO }

    fun sameDirectorySiblingsFor(item: FileItem): List<FileItem> {
        val parentKey = item.parentDirKey()
        return snapshotOnlineItems { it.parentDirKey() == parentKey }.ifEmpty { listOf(item) }
    }

    private fun FileItem.parentDirKey() = if (isRemoteSmb) {
        "${smbConnectionId.orEmpty()}|${remoteProtocol?.name.orEmpty()}|" +
            smbRelativePath?.let(SmbPathUtils::parentPath).orEmpty()
    } else {
        File(path).parent.orEmpty()
    }

    // Retain only the source id. A reopened picker always uses current settings.
    private var lastPickerServer: String? = null

    fun openFolderPicker(defaultKind: MediaFolderKind = MediaFolderKind.BOTH) {
        val srv = preferences.value.smbConnections.firstOrNull {
            it.id == lastPickerServer && !isServerOffline(it.id)
        }
        val root = storageRepository.primaryRootPath()
        updatePicker {
            FolderPickerState(
                isOpen = true,
                isRemote = srv != null,
                selectedServer = srv,
                currentLocalPath = root,
                currentRemotePath = "",
                folders = emptyList(),
                quickLocalFolders = buildQuickLocalFolders(root),
                isLoading = false,
                error = null,
                defaultKind = defaultKind,
            )
        }
        loadPickerFolders()
    }

    fun closeFolderPicker() {
        pickerJob?.cancel()
        updatePicker { it.copy(isOpen = false) }
    }

    fun switchPickerMode(remote: Boolean) {
        val root = storageRepository.primaryRootPath()
        val first = preferences.value.smbConnections.firstOrNull()
        updatePicker {
            it.copy(
                isRemote = remote,
                selectedServer = if (remote) (it.selectedServer ?: first) else it.selectedServer,
                currentLocalPath = it.currentLocalPath.ifBlank { root },
                currentRemotePath = if (remote) "" else it.currentRemotePath,
                folders = emptyList(),
                quickLocalFolders = buildQuickLocalFolders(root),
                error = null,
            )
        }
        loadPickerFolders()
    }

    fun selectPickerServer(server: SmbConnectionConfig) {
        updatePicker {
            it.copy(
                isRemote = true,
                selectedServer = server,
                currentRemotePath = "",
                folders = emptyList(),
                error = null,
            )
        }
        loadPickerFolders()
    }

    fun enterPickerFolder(dirItem: FileItem) {
        updatePicker {
            if (it.isRemote) {
                val nextPath = dirItem.smbRelativePath
                    ?: SmbPathUtils.childPath(it.currentRemotePath, dirItem.name)
                it.copy(currentRemotePath = nextPath, error = null)
            } else {
                it.copy(currentLocalPath = dirItem.path, error = null)
            }
        }
        loadPickerFolders()
    }

    fun backFromFolderPicker() {
        if (_state.value.folderPicker.canNavigateUp(storageRepository.primaryRootPath())) {
            navigateUpPickerFolder()
        } else {
            closeFolderPicker()
        }
    }

    fun navigateUpPickerFolder() {
        val cur = _state.value.folderPicker
        if (cur.isRemote) {
            if (cur.currentRemotePath.isEmpty()) return
            updatePicker {
                it.copy(currentRemotePath = SmbPathUtils.parentPath(it.currentRemotePath), error = null)
            }
        } else {
            val root = storageRepository.primaryRootPath().trimEnd('/')
            val norm = cur.currentLocalPath.trimEnd('/')
            if (norm == root || norm.isEmpty()) return
            updatePicker { it.copy(currentLocalPath = File(norm).parent ?: root, error = null) }
        }
        loadPickerFolders()
    }

    fun loadPickerFolders() {
        pickerJob?.cancel()
        val cur = _state.value.folderPicker
        if (!cur.isOpen) return
        if (cur.isRemote && cur.selectedServer == null) {
            updatePicker { it.copy(folders = emptyList(), isLoading = false, error = null) }
            return
        }
        pickerJob = scope.launch {
            updatePicker { it.copy(isLoading = true, error = null) }
            val result = withContext(Dispatchers.IO) {
                val cfg = cur.selectedServer
                val listing = if (cur.isRemote && cfg != null) {
                    remoteFiles[cfg.protocol].listDirectory(
                        config = cfg,
                        remotePath = cur.currentRemotePath,
                        showHidden = false,
                        sortField = SortField.NAME,
                        sortAscending = true,
                        smartNumericSort = true,
                    )
                } else {
                    storageRepository.listDirectory(
                        path = cur.currentLocalPath,
                        showHidden = false,
                        sortField = SortField.NAME,
                        sortAscending = true,
                        smartNumericSort = true,
                    )
                }
                listing.map { list -> list.filter { it.isDirectory } }
            }
            ensureActive()
            result.onSuccess { dirs ->
                lastPickerServer = cur.selectedServer?.id?.takeIf { cur.isRemote }
                if (cur.isRemote) cur.selectedServer?.id?.let(::reportRemoteSuccess)
                updatePicker { it.copy(folders = dirs, isLoading = false, error = null) }
            }.onFailure { err ->
                val serverDown = cur.isRemote && (
                    SmbRepository.isConnectOrUnreachableError(err) ||
                        SmbRepository.isStaleTransportError(err)
                    )
                if (serverDown) cur.selectedServer?.id?.let(::reportRemoteError)
                updatePicker {
                    it.copy(
                        folders = emptyList(),
                        isLoading = false,
                        error = err.message ?: "Load failed",
                    )
                }
            }
        }
    }

    fun buildCurrentPickerFolder(kind: MediaFolderKind): MediaLibraryFolder? {
        val cur = _state.value.folderPicker
        if (cur.isLoading || cur.error != null || !cur.isOpen) return null
        return if (cur.isRemote) {
            val cfg = cur.selectedServer ?: return null
            val rel = SmbPathUtils.normalize(cur.currentRemotePath)
            MediaLibraryFolder(
                path = SmbPathUtils.displayUri(cfg.protocol, cfg.id, rel),
                label = rel.substringAfterLast('/').ifBlank { cfg.displayLabel },
                kind = kind,
                connectionId = cfg.id,
                remotePath = rel,
                protocol = cfg.protocol,
            )
        } else {
            val clean = cur.currentLocalPath.trimEnd('/').ifEmpty { return null }
            MediaLibraryFolder(
                path = clean,
                label = File(clean).name.ifBlank { clean },
                kind = kind,
            )
        }
    }

    private fun buildQuickLocalFolders(root: String): List<FileItem> =
        listOf("Music", "Movies", "Download", "DCIM", "Audiobooks", "Podcasts").mapNotNull { name ->
            File(root, name).takeIf { it.exists() && it.isDirectory }?.let { dir ->
                FileItem(
                    path = dir.absolutePath,
                    name = name,
                    isDirectory = true,
                    sizeBytes = 0L,
                    lastModifiedMs = dir.lastModified(),
                    category = FileCategory.FOLDER,
                )
            }
        }
}
