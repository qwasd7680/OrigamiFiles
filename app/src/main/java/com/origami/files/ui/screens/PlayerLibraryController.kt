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
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
            (entry.positionMs.toFloat() / entry.durationMs.toFloat()).coerceIn(0f, 1f)
        } else 0f

    val remainingMs: Long
        get() = (entry.durationMs - entry.positionMs).coerceAtLeast(0L)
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
)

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

/**
 * Whitelist-based media library controller for Origami Player mode:
 * - Only loads local & remote media from user-added [MediaLibraryFolder] entries.
 * - Recursively scans added folders (local & SMB/FTP/SFTP/WebDAV) and persists the scanned index
 *   to disk via [MediaLibraryIndexStore] so all songs and videos display directly without nested
 *   folder drilling.
 */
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
    }

    private val _state = MutableStateFlow(PlayerLibraryUiState())
    val state: StateFlow<PlayerLibraryUiState> = _state.asStateFlow()

    val videoCatalog = state.map { it.allVideos to it.videoSidecars }
        .distinctUntilChanged()
        .conflate()
        .map { (videos, sidecars) ->
            withContext(Dispatchers.Default) { VideoCatalog(videos, sidecars) }
        }
        .stateIn(scope, SharingStarted.Eagerly, VideoCatalog.EMPTY)

    private var scanJob: Job? = null
    private val queuedFolders = linkedMapOf<String, MediaLibraryFolder>()
    private var rebuildJob: Job? = null
    private var tagBackfillJob: Job? = null
    private var connectivityJob: Job? = null
    private var networkDebounceJob: Job? = null
    private var pickerJob: Job? = null
    private var indexLoadedFromDisk = false
    private var playlistsLoadedFromDisk = false
    private val tagAttemptedPaths = ConcurrentHashMap.newKeySet<String>()
    private val offlineServers = ConcurrentHashMap.newKeySet<String>()

    private fun isServerOffline(connectionId: String?): Boolean =
        connectionId != null && offlineServers.contains(connectionId)

    private sealed interface FolderScanOutcome {
        data class Success(val items: List<FileItem>) : FolderScanOutcome
        data class ServerOffline(val connectionId: String, val serverLabel: String, val errorMessage: String?) : FolderScanOutcome
        data object Skipped : FolderScanOutcome
    }

    // Normalized folderKey -> all recursively discovered indexable items (media + sidecars)
    private val indexByFolder = linkedMapOf<String, List<FileItem>>()

    init {
        scope.launch {
            combine(
                playbackHistoryStore.entryCount,
                preferences.map { Triple(it.playbackHistoryRetentionDays, it.smbConnections, it.playerModeEnabled) }.distinctUntilChanged(),
            ) { _, (retention, connections, playerMode) ->
                Triple(retention, connections, playerMode)
            }.collect { (retention, connections, playerMode) ->
                if (playerMode) {
                    reloadHistory(retention, connections)
                }
            }
        }

        scope.launch {
            preferences
                .map { Triple(it.playerModeEnabled, it.mediaLibraryFolders, it.playerFilterShortAudio) }
                .distinctUntilChanged()
                .collect { (playerMode, folders, _) ->
                    if (!playerMode) return@collect
                    ensureDiskIndexLoaded()
                    reconcileFoldersAndRefresh(folders)
                }
        }
    }

    private suspend fun ensureDiskIndexLoaded() {
        if (!playlistsLoadedFromDisk) {
            val loadedPlaylists = withContext(Dispatchers.IO) { playlistStore.load() }
            _state.update { it.copy(playlists = loadedPlaylists) }
            playlistsLoadedFromDisk = true
        }
        if (indexLoadedFromDisk) return
        val loaded = withContext(Dispatchers.IO) { indexStore.load() }
        indexByFolder.clear()
        indexByFolder.putAll(loaded)
        indexLoadedFromDisk = true
    }

    private fun reconcileFoldersAndRefresh(folders: List<MediaLibraryFolder>) {
        val activeKeys = folders.map { MediaLibraryFolderStore.normalizeKey(it.path) }.toSet()
        val removedKeys = indexByFolder.keys.filterNot { it in activeKeys }
        if (removedKeys.isNotEmpty()) {
            removedKeys.forEach { indexByFolder.remove(it) }
            val snapshot = LinkedHashMap(indexByFolder)
            scope.launch(Dispatchers.IO) { indexStore.save(snapshot) }
        }

        // Prune offline flags for deleted connections
        val configuredServerIds = preferences.value.smbConnections.mapTo(mutableSetOf()) { it.id }
        offlineServers.retainAll(configuredServerIds)

        // Reset selected source chip if its folder was removed
        _state.update { cur ->
            val vKey = cur.videoBrowse.selectedSourceKey
            val mKey = cur.musicBrowse.selectedSourceKey
            val validSpecial = setOf(PlayerBrowseState.SOURCE_ALL, PlayerBrowseState.SOURCE_LOCAL)
            cur.copy(
                offlineServerIds = offlineServers.toSet(),
                videoBrowse = if (vKey !in validSpecial && vKey !in activeKeys) {
                    cur.videoBrowse.copy(selectedSourceKey = PlayerBrowseState.SOURCE_ALL)
                } else cur.videoBrowse,
                musicBrowse = if (mKey !in validSpecial && mKey !in activeKeys) {
                    cur.musicBrowse.copy(selectedSourceKey = PlayerBrowseState.SOURCE_ALL)
                } else cur.musicBrowse,
            )
        }

        rebuildUiFromIndex()

        // Verify remote server reachability first so disconnected SMB media is pruned immediately
        // and unreachable folders never trigger stuck auto-scans or 1/1 tag backfills.
        val hasRemoteFolders = folders.any { it.isRemote }
        if (hasRemoteFolders) {
            verifyRemoteConnections(
                autoRescanRecovered = false,
                autoScanUnindexedOnline = true,
                announceOffline = false,
            )
        } else {
            val unindexed = folders.filter { MediaLibraryFolderStore.normalizeKey(it.path) !in indexByFolder }
            if (unindexed.isNotEmpty()) {
                scanFolders(unindexed, showCompletionBanner = true)
            } else {
                scheduleTagBackfillIfNeeded(folders)
            }
        }
    }

    fun onNetworkChanged() {
        networkDebounceJob?.cancel()
        networkDebounceJob = scope.launch {
            kotlinx.coroutines.delay(900L)
            verifyRemoteConnections(
                autoRescanRecovered = true,
                autoScanUnindexedOnline = false,
                announceOffline = true,
                forceResetSessions = true,
            )
        }
    }

    /**
     * Checks TCP reachability of all remote servers referenced by whitelisted media folders.
     * - Unreachable servers are marked offline immediately and their media is removed from lists.
     * - Previously offline servers that become reachable again are cleanly re-scanned once.
     */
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
                    val key = MediaLibraryFolderStore.normalizeKey(folder.path)
                    if (key !in indexByFolder) queuedFolders[key] = folder
                }
            }
            return
        }
        val folders = preferences.value.mediaLibraryFolders
        val remoteFolders = folders.filter { it.isRemote && it.connectionId != null }
        if (remoteFolders.isEmpty()) return

        if (forceResetSessions) {
            scanJob?.cancel()
            scanJob = null
            tagBackfillJob?.cancel()
            tagBackfillJob = null
            _state.update { it.copy(scanProgress = PlayerScanProgress()) }
        }
        connectivityJob?.cancel()
        connectivityJob = scope.launch {
            ensureDiskIndexLoaded()
            if (forceResetSessions) {
                withContext(Dispatchers.IO) { remoteFiles.resetAllForNetworkChange() }
            }
            val prefs = preferences.value
            val cfgMap = prefs.smbConnections.associateBy { it.id }
            val distinctConnIds = remoteFolders.mapNotNull { it.connectionId }.distinct()

            val probeResults = withContext(Dispatchers.IO) {
                coroutineScope {
                    distinctConnIds.map { connId ->
                        async {
                            val cfg = cfgMap[connId] ?: return@async connId to false
                            val repo = remoteFiles[cfg.protocol]
                            val reachable = repo.isServerReachable(cfg, timeoutMs = 2_500)
                            connId to reachable
                        }
                    }.awaitAll()
                }
            }

            val newlyOfflineNames = mutableListOf<String>()
            val recoveredIds = mutableSetOf<String>()
            var stateChanged = false

            for ((connId, reachable) in probeResults) {
                val cfg = cfgMap[connId]
                if (!reachable) {
                    if (offlineServers.add(connId)) {
                        stateChanged = true
                        cfg?.let { newlyOfflineNames.add(it.displayLabel) }
                    }
                    if (cfg != null) {
                        withContext(Dispatchers.IO) { remoteFiles[cfg.protocol].markUnreachable(connId) }
                    }
                } else {
                    if (offlineServers.remove(connId)) {
                        stateChanged = true
                        recoveredIds.add(connId)
                        if (cfg != null) {
                            withContext(Dispatchers.IO) {
                                remoteFiles.close(connId)
                                remoteFiles[cfg.protocol].clearUnreachable(connId)
                            }
                        }
                        RemoteMediaThumbFetcher.clearNegativeCache(connId)
                    } else if (cfg != null) {
                        remoteFiles[cfg.protocol].clearUnreachable(connId)
                    }
                }
            }

            if (newlyOfflineNames.isNotEmpty()) {
                // Cancel any background tag backfill so it never lingers on a dead server
                tagBackfillJob?.cancel()
                tagBackfillJob = null
                if (scanJob?.isActive != true) {
                    _state.update { it.copy(scanProgress = PlayerScanProgress()) }
                }
            }

            if (stateChanged) {
                reloadHistory(prefs.playbackHistoryRetentionDays, prefs.smbConnections)
                rebuildUiFromIndex()
                if (announceOffline && newlyOfflineNames.isNotEmpty()) {
                    showBanner(
                        AppStrings.get(R.string.player_remote_offline_hidden, newlyOfflineNames.joinToString("、")),
                        BannerTone.WARNING,
                    )
                }
            }

            // Decide cleanly whether any folders need a single fresh scan (never trigger 1/1 backfill first)
            val foldersToScan = buildList {
                if (autoRescanRecovered && recoveredIds.isNotEmpty()) {
                    addAll(folders.filter { it.isRemote && it.connectionId in recoveredIds })
                }
                if (autoScanUnindexedOnline) {
                    addAll(
                        folders.filter { folder ->
                            val key = MediaLibraryFolderStore.normalizeKey(folder.path)
                            val online = !folder.isRemote || !isServerOffline(folder.connectionId)
                            online && key !in indexByFolder
                        },
                    )
                }
            }.distinctBy { MediaLibraryFolderStore.normalizeKey(it.path) }

            if (foldersToScan.isNotEmpty()) {
                scanFolders(foldersToScan, showCompletionBanner = true)
            } else if (autoScanUnindexedOnline) {
                scheduleTagBackfillIfNeeded(folders)
            }
        }
    }

    /**
     * Called when playback, browsing, or thumbnail loading detects a transport error on [connectionId].
     * Confirms reachability via a fast TCP probe before hiding that server's media from lists.
     */
    fun reportRemoteError(connectionId: String) {
        if (!preferences.value.playerModeEnabled) return
        val cfg = preferences.value.smbConnections.firstOrNull { it.id == connectionId } ?: return
        val usedByLibrary = preferences.value.mediaLibraryFolders.any { it.isRemote && it.connectionId == connectionId }
        if (!usedByLibrary) return
        if (connectionId in offlineServers) return
        scope.launch {
            val reachable = withContext(Dispatchers.IO) {
                remoteFiles[cfg.protocol].isServerReachable(cfg, timeoutMs = 2_000)
            }
            if (!reachable) {
                markServerOffline(connectionId, cfg.displayLabel, announce = true)
            }
        }
    }

    fun reportRemoteSuccess(connectionId: String) {
        if (connectionId !in offlineServers) return
        offlineServers.remove(connectionId)
        RemoteMediaThumbFetcher.clearNegativeCache(connectionId)
        val recoveredFolders = preferences.value.mediaLibraryFolders.filter { it.isRemote && it.connectionId == connectionId }
        rebuildUiFromIndex()
        if (recoveredFolders.isNotEmpty() && preferences.value.playerModeEnabled && scanJob?.isActive != true) {
            scanFolders(recoveredFolders, showCompletionBanner = true)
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
                showBanner(
                    AppStrings.get(R.string.player_remote_offline_hidden, serverLabel),
                    BannerTone.WARNING,
                )
            }
        }
    }

    private fun scheduleTagBackfillIfNeeded(folders: List<MediaLibraryFolder>) {
        if (scanJob?.isActive == true || tagBackfillJob?.isActive == true) return
        val eligibleFolders = folders.filter { folder ->
            folder.matchesMusic() && (!folder.isRemote || !isServerOffline(folder.connectionId))
        }
        val hasUntaggedAudio = eligibleFolders.any { folder ->
            val key = MediaLibraryFolderStore.normalizeKey(folder.path)
            indexByFolder[key].orEmpty().any { item ->
                // Only backfill truly untagged legacy cache entries (never loop forever on singles without trackNumber)
                item.category == FileCategory.AUDIO &&
                    item.mediaTitle == null && item.mediaArtist == null && item.mediaAlbum == null &&
                    item.durationMs == null &&
                    item.path !in tagAttemptedPaths
            }
        }
        if (!hasUntaggedAudio) return
        tagBackfillJob = scope.launch {
            try {
                var anyUpdated = false
                for (folder in eligibleFolders) {
                    ensureActive()
                    if (folder.isRemote && isServerOffline(folder.connectionId)) continue
                    val key = MediaLibraryFolderStore.normalizeKey(folder.path)
                    val existing = indexByFolder[key].orEmpty()
                    if (existing.isEmpty()) continue
                    val enriched = enrichAudioMetadata(existing, folder, reportProgress = true)
                    if (enriched != null && enriched != existing) {
                        indexByFolder[key] = enriched
                        anyUpdated = true
                        rebuildUiFromIndex()
                    }
                }
                if (anyUpdated) {
                    val snapshot = LinkedHashMap(indexByFolder)
                    withContext(Dispatchers.IO) { indexStore.save(snapshot) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Keep existing index intact on transient failure
            } finally {
                _state.update { it.copy(scanProgress = PlayerScanProgress()) }
            }
        }
    }

    private suspend fun reloadHistory(retentionDays: Int, connections: List<SmbConnectionConfig>) {
        val cfgMap = connections.associateBy { it.id }
        val offlineSnapshot = offlineServers.toSet()
        val items = withContext(Dispatchers.IO) {
            playbackHistoryStore.listEntries(retentionDays)
                .asSequence()
                .filter { it.isVideo } // Songs do not carry playback history in Origami Player mode
                .mapNotNull { entry ->
                    val item = PlayerMediaRules.toFileItemOrNull(entry, cfgMap) ?: return@mapNotNull null
                    if (item.isRemoteSmb && item.smbConnectionId in offlineSnapshot) return@mapNotNull null
                    if (!item.isRemoteSmb && !File(item.path).exists()) return@mapNotNull null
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
            return
        }
        scanFolders(folders, showCompletionBanner = true)
    }

    fun scanSingleFolder(folder: MediaLibraryFolder) {
        val key = MediaLibraryFolderStore.normalizeKey(folder.path)
        indexByFolder[key]?.forEach { tagAttemptedPaths.remove(it.path) }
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
        _state.update { it.copy(scanProgress = PlayerScanProgress()) }
    }

    private fun scanFolders(targets: List<MediaLibraryFolder>, showCompletionBanner: Boolean) {
        if (targets.isEmpty()) return
        if (scanJob?.isActive == true) {
            targets.forEach { queuedFolders[MediaLibraryFolderStore.normalizeKey(it.path)] = it }
            return
        }
        connectivityJob?.cancel()
        tagBackfillJob?.cancel()
        scanJob = scope.launch {
            ensureDiskIndexLoaded()
            val prefs = preferences.value
            val cfgMap = prefs.smbConnections.associateBy { it.id }
            val dirCounter = AtomicInteger(0)
            val mediaCounter = AtomicInteger(0)
            val serverReachableCache = mutableMapOf<String, Boolean>()
            val offlineLabelsInScan = linkedSetOf<String>()
            var anyScannedOk = false

            _state.update {
                it.copy(
                    scanProgress = PlayerScanProgress(
                        isScanning = true,
                        folderLabel = targets.first().label,
                        scannedDirs = 0,
                        discoveredMedia = 0,
                        isReadingTags = false,
                        taggedCount = 0,
                        tagTotalCount = 0,
                    ),
                )
            }

            try {
                // Pre-check each target remote server once in parallel (<= 2.5s TCP check):
                // - Clears stale sockets for previously offline servers so reconnect succeeds in 1 pass
                // - Fails fast for dead servers instead of hanging 16s+ per folder/file
                val remoteIds = targets.mapNotNull { if (it.isRemote) it.connectionId else null }.distinct()
                if (remoteIds.isNotEmpty()) {
                    val checks = withContext(Dispatchers.IO) {
                        coroutineScope {
                            remoteIds.map { connId ->
                                async {
                                    val cfg = cfgMap[connId] ?: return@async connId to false
                                    val repo = remoteFiles[cfg.protocol]
                                    val wasOffline = connId in offlineServers
                                    repo.clearUnreachable(connId)
                                    if (wasOffline) {
                                        remoteFiles.close(connId)
                                    }
                                    val ok = repo.isServerReachable(cfg, timeoutMs = 2_500)
                                    if (ok) {
                                        if (wasOffline) {
                                            RemoteMediaThumbFetcher.clearNegativeCache(connId)
                                        }
                                    } else {
                                        repo.markUnreachable(connId)
                                    }
                                    connId to ok
                                }
                            }.awaitAll()
                        }
                    }
                    for ((connId, ok) in checks) {
                        serverReachableCache[connId] = ok
                        if (ok) {
                            offlineServers.remove(connId)
                        } else {
                            offlineServers.add(connId)
                            cfgMap[connId]?.displayLabel?.let { offlineLabelsInScan.add(it) }
                        }
                    }
                    rebuildUiFromIndex()
                }

                reloadHistory(prefs.playbackHistoryRetentionDays, prefs.smbConnections)

                for (folder in targets) {
                    ensureActive()
                    if (folder.isRemote) {
                        val connId = folder.connectionId
                        if (connId == null || serverReachableCache[connId] == false || connId in offlineServers) {
                            continue
                        }
                    }
                    // Always reset isReadingTags between folders so Folder 2 never stays frozen on Folder 1's 1/1 tag status
                    _state.update {
                        it.copy(
                            scanProgress = it.scanProgress.copy(
                                isScanning = true,
                                folderLabel = folder.label,
                                isReadingTags = false,
                                taggedCount = 0,
                                tagTotalCount = 0,
                            ),
                        )
                    }
                    val outcome = scanFolderRecursive(
                        folder = folder,
                        cfgMap = cfgMap,
                        smartNumericSort = prefs.smartNumericSort,
                        onProgress = { dInc, mInc ->
                            val totalDirs = dirCounter.addAndGet(dInc)
                            val totalMedia = mediaCounter.addAndGet(mInc)
                            _state.update {
                                it.copy(
                                    scanProgress = it.scanProgress.copy(
                                        isScanning = true,
                                        isReadingTags = false,
                                        scannedDirs = totalDirs,
                                        discoveredMedia = totalMedia,
                                    ),
                                )
                            }
                        },
                    )
                    val key = MediaLibraryFolderStore.normalizeKey(folder.path)
                    when (outcome) {
                        is FolderScanOutcome.Success -> {
                            anyScannedOk = true
                            val merged = carryForwardCachedTags(previous = indexByFolder[key].orEmpty(), fresh = outcome.items)
                            indexByFolder[key] = merged
                            rebuildUiFromIndex()
                            if (folder.matchesMusic()) {
                                val enriched = enrichAudioMetadata(merged, folder, reportProgress = true)
                                if (enriched != null) {
                                    indexByFolder[key] = enriched
                                    rebuildUiFromIndex()
                                } else if (folder.isRemote && folder.connectionId != null) {
                                    serverReachableCache[folder.connectionId] = false
                                    cfgMap[folder.connectionId]?.displayLabel?.let { offlineLabelsInScan.add(it) }
                                }
                            }
                        }
                        is FolderScanOutcome.ServerOffline -> {
                            serverReachableCache[outcome.connectionId] = false
                            offlineLabelsInScan.add(outcome.serverLabel)
                            markServerOffline(outcome.connectionId, outcome.serverLabel, announce = false)
                        }
                        FolderScanOutcome.Skipped -> Unit
                    }
                }

                val snapshot = LinkedHashMap(indexByFolder)
                withContext(Dispatchers.IO) { indexStore.save(snapshot) }
                reloadHistory(prefs.playbackHistoryRetentionDays, prefs.smbConnections)
                rebuildUiFromIndex()

                if (showCompletionBanner) {
                    val cur = _state.value
                    when {
                        offlineLabelsInScan.isNotEmpty() && !anyScannedOk -> {
                            showBanner(
                                AppStrings.get(R.string.player_remote_offline_hidden, offlineLabelsInScan.joinToString("、")),
                                BannerTone.WARNING,
                            )
                        }
                        offlineLabelsInScan.isNotEmpty() -> {
                            showBanner(
                                AppStrings.get(
                                    R.string.player_scan_done_partial_offline,
                                    cur.allVideos.size,
                                    cur.allMusic.size,
                                    offlineLabelsInScan.joinToString("、"),
                                ),
                                BannerTone.WARNING,
                            )
                        }
                        else -> {
                            showBanner(
                                AppStrings.get(R.string.player_scan_done, cur.allVideos.size, cur.allMusic.size),
                                BannerTone.SUCCESS,
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (err: Throwable) {
                showBanner(
                    err.message ?: AppStrings.get(R.string.player_load_failed),
                    BannerTone.ERROR,
                )
            } finally {
                if (scanJob == coroutineContext[Job]) {
                    scanJob = null
                    _state.update { it.copy(scanProgress = PlayerScanProgress()) }
                    val pending = queuedFolders.values.filter { it in preferences.value.mediaLibraryFolders }
                    queuedFolders.clear()
                    if (pending.isNotEmpty()) scanFolders(pending, showCompletionBanner = true)
                }
            }
        }
    }

    private suspend fun scanFolderRecursive(
        folder: MediaLibraryFolder,
        cfgMap: Map<String, SmbConnectionConfig>,
        smartNumericSort: Boolean,
        onProgress: (dirsDelta: Int, mediaDelta: Int) -> Unit,
    ): FolderScanOutcome = withContext(Dispatchers.IO) {
        if (folder.isRemote) {
            val connId = folder.connectionId ?: return@withContext FolderScanOutcome.Skipped
            val cfg = cfgMap[connId] ?: return@withContext FolderScanOutcome.Skipped
            val rootRel = SmbPathUtils.normalize(folder.remotePath.orEmpty())
            scanRemoteRecursive(cfg, rootRel, smartNumericSort, onProgress)
        } else {
            val rootDir = File(folder.path)
            if (!rootDir.exists() || !rootDir.isDirectory) return@withContext FolderScanOutcome.Success(emptyList())
            FolderScanOutcome.Success(scanLocalRecursive(rootDir, smartNumericSort, onProgress))
        }
    }

    private suspend fun scanRemoteRecursive(
        cfg: SmbConnectionConfig,
        rootRel: String,
        smartNumericSort: Boolean,
        onProgress: (Int, Int) -> Unit,
    ): FolderScanOutcome {
        val repo = remoteFiles[cfg.protocol]
        val results = mutableListOf<FileItem>()
        val visited = mutableSetOf<String>()
        var currentFrontier = listOf(rootRel)
        var depth = 0
        var totalDirs = 0
        val semaphore = Semaphore(REMOTE_CONCURRENCY)

        while (currentFrontier.isNotEmpty() && depth <= MAX_SCAN_DEPTH && totalDirs < MAX_SCAN_DIRS_PER_FOLDER && results.size < MAX_SCAN_FILES_PER_FOLDER) {
            val nextFrontier = mutableListOf<String>()
            val batch = currentFrontier
                .filter { visited.add(it) }
                .take(MAX_SCAN_DIRS_PER_FOLDER - totalDirs)
            if (batch.isEmpty()) break

            val listed = coroutineScope {
                batch.map { rel ->
                    async {
                        semaphore.withPermit {
                            ensureActive()
                            rel to repo.listDirectory(
                                config = cfg,
                                remotePath = rel,
                                showHidden = false,
                                sortField = SortField.NAME,
                                sortAscending = true,
                                smartNumericSort = smartNumericSort,
                            )
                        }
                    }
                }.awaitAll()
            }

            for ((rel, result) in listed) {
                val err = result.exceptionOrNull()
                if (err != null) {
                    val isConnectionDrop = SmbRepository.isConnectOrUnreachableError(err) ||
                        SmbRepository.isStaleTransportError(err)
                    // Abort immediately on root failure or any server/transport disconnect instead of
                    // returning emptyList() or looping over remaining folders on a dead socket.
                    if (depth == 0 || isConnectionDrop) {
                        return FolderScanOutcome.ServerOffline(
                            connectionId = cfg.id,
                            serverLabel = cfg.displayLabel,
                            errorMessage = err.message,
                        )
                    }
                    // Subfolder-level permission / missing path error: skip only this subfolder
                    totalDirs++
                    onProgress(1, 0)
                    continue
                }
                val entries = result.getOrNull().orEmpty()
                totalDirs++
                var mediaInDir = 0
                for (entry in entries) {
                    if (entry.isDirectory) {
                        if (depth < MAX_SCAN_DEPTH && !MediaLibraryIndexCodec.shouldSkipDirectoryName(entry.name)) {
                            entry.smbRelativePath?.let { nextFrontier.add(SmbPathUtils.normalize(it)) }
                        }
                    } else if (MediaLibraryIndexCodec.isIndexableFile(entry)) {
                        if (results.size < MAX_SCAN_FILES_PER_FOLDER) {
                            results.add(entry)
                            if (entry.category == FileCategory.VIDEO || entry.category == FileCategory.AUDIO) {
                                mediaInDir++
                            }
                        }
                    }
                }
                onProgress(1, mediaInDir)
            }
            currentFrontier = nextFrontier
            depth++
        }
        return FolderScanOutcome.Success(results)
    }

    private suspend fun scanLocalRecursive(
        rootDir: File,
        smartNumericSort: Boolean,
        onProgress: (Int, Int) -> Unit,
    ): List<FileItem> {
        val results = mutableListOf<FileItem>()
        val queue = ArrayDeque<Pair<File, Int>>()
        val visited = mutableSetOf<String>()
        queue.add(rootDir to 0)
        var totalDirs = 0

        while (queue.isNotEmpty() && totalDirs < MAX_SCAN_DIRS_PER_FOLDER && results.size < MAX_SCAN_FILES_PER_FOLDER) {
            coroutineScope { ensureActive() }
            val (dir, depth) = queue.removeFirst()
            val canonical = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            if (!visited.add(canonical)) continue
            totalDirs++

            val entries = storageRepository.listDirectory(
                path = dir.absolutePath,
                showHidden = false,
                sortField = SortField.NAME,
                sortAscending = true,
                smartNumericSort = smartNumericSort,
            ).getOrNull()

            if (entries == null) {
                onProgress(1, 0)
                continue
            }
            var mediaInDir = 0
            for (entry in entries) {
                if (entry.isDirectory) {
                    if (depth < MAX_SCAN_DEPTH && !MediaLibraryIndexCodec.shouldSkipDirectoryName(entry.name)) {
                        queue.add(File(entry.path) to (depth + 1))
                    }
                } else if (MediaLibraryIndexCodec.isIndexableFile(entry)) {
                    if (results.size < MAX_SCAN_FILES_PER_FOLDER) {
                        results.add(entry)
                        if (entry.category == FileCategory.VIDEO || entry.category == FileCategory.AUDIO) {
                            mediaInDir++
                        }
                    }
                }
            }
            onProgress(1, mediaInDir)
        }
        return results
    }

    private fun carryForwardCachedTags(
        previous: List<FileItem>,
        fresh: List<FileItem>,
    ): List<FileItem> {
        if (previous.isEmpty()) return fresh
        val prevMap = previous.associateBy { it.path }
        return fresh.map { item ->
            val old = prevMap[item.path]
            if (old != null && old.sizeBytes == item.sizeBytes && old.lastModifiedMs == item.lastModifiedMs &&
                (old.mediaTitle != null || old.mediaArtist != null || old.mediaAlbum != null || old.trackNumber != null || old.discNumber != null)
            ) {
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
        val pendingIndices = items.indices.filter { idx ->
            val it = items[idx]
            !it.isDirectory && it.category == FileCategory.AUDIO &&
                ((it.mediaTitle == null && it.mediaArtist == null && it.mediaAlbum == null) ||
                    it.durationMs == null) &&
                it.path !in tagAttemptedPaths
        }
        if (pendingIndices.isEmpty()) return items

        val updated = items.toMutableList()
        val doneCounter = AtomicInteger(0)
        val total = pendingIndices.size
        val folderLabel = folder.label
        val connId = folder.connectionId
        val abortedByDisconnect = java.util.concurrent.atomic.AtomicBoolean(false)
        if (reportProgress) {
            _state.update {
                it.copy(
                    scanProgress = it.scanProgress.copy(
                        isScanning = true,
                        folderLabel = folderLabel,
                        isReadingTags = true,
                        taggedCount = 0,
                        tagTotalCount = total,
                    ),
                )
            }
        }

        val isRemoteBatch = items[pendingIndices.first()].isRemoteSmb
        val semaphore = Semaphore(if (isRemoteBatch) 3 else 8)

        withContext(Dispatchers.IO) {
            coroutineScope {
                pendingIndices.map { idx ->
                    async {
                        semaphore.withPermit {
                            ensureActive()
                            if (abortedByDisconnect.get()) return@withPermit
                            val track = items[idx]
                            val tags = try {
                                AudioMetadataLoader.loadBasicTags(
                                    item = track,
                                    remoteFiles = remoteFiles,
                                    throwOnTransportError = isRemoteBatch,
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                // Server disconnected mid-tag-read: abort immediately without poisoning tagAttemptedPaths
                                if (abortedByDisconnect.compareAndSet(false, true) && connId != null) {
                                    val label = preferences.value.smbConnections.firstOrNull { it.id == connId }?.displayLabel
                                    markServerOffline(connId, label, announce = false)
                                }
                                return@withPermit
                            }
                            tagAttemptedPaths.add(track.path)
                            if (tags.title != null || tags.artist != null || tags.album != null ||
                                tags.trackNumber != null || tags.discNumber != null || tags.year != null ||
                                tags.copyright != null || tags.durationMs != null
                            ) {
                                synchronized(updated) {
                                    updated[idx] = track.copy(
                                        mediaTitle = tags.title ?: track.mediaTitle,
                                        mediaArtist = tags.artist ?: track.mediaArtist,
                                        mediaAlbum = tags.album ?: track.mediaAlbum,
                                        trackNumber = tags.trackNumber ?: track.trackNumber,
                                        discNumber = tags.discNumber ?: track.discNumber,
                                        year = tags.year ?: track.year,
                                        copyright = tags.copyright ?: track.copyright,
                                        durationMs = track.durationMs ?: tags.durationMs,
                                    )
                                }
                            }
                            val finished = doneCounter.incrementAndGet()
                            if (reportProgress && !abortedByDisconnect.get() && (finished == total || finished % 4 == 0)) {
                                _state.update {
                                    it.copy(
                                        scanProgress = it.scanProgress.copy(
                                            isScanning = true,
                                            folderLabel = folderLabel,
                                            isReadingTags = true,
                                            taggedCount = finished,
                                            tagTotalCount = total,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }.awaitAll()
            }
        }
        return if (abortedByDisconnect.get()) null else updated
    }

    private fun rebuildUiFromIndex() {
        val prefs = preferences.value
        val folders = prefs.mediaLibraryFolders
        val filterShort = prefs.playerFilterShortAudio
        val smartNumeric = prefs.smartNumericSort
        val offlineSnapshot = offlineServers.toSet()

        val snapshot = LinkedHashMap(indexByFolder)
        rebuildJob?.cancel()
        rebuildJob = scope.launch(Dispatchers.Default) {
            val allVideos = mutableListOf<FileItem>()
            val allMusic = mutableListOf<FileItem>()
            val localVideos = mutableListOf<FileItem>()
            val localMusic = mutableListOf<FileItem>()
            val videoSidecars = mutableListOf<FileItem>()
            val videosByFolder = mutableMapOf<String, List<FileItem>>()
            val musicByFolder = mutableMapOf<String, List<FileItem>>()
            val counts = mutableMapOf<String, Pair<Int, Int>>()
            val offlineFolderKeys = mutableSetOf<String>()

            for (folder in folders) {
                val key = MediaLibraryFolderStore.normalizeKey(folder.path)
                if (folder.isRemote && folder.connectionId in offlineSnapshot) {
                    // Hide all videos and songs from disconnected SMB/remote servers immediately
                    offlineFolderKeys.add(key)
                    videosByFolder[key] = emptyList()
                    musicByFolder[key] = emptyList()
                    counts[key] = 0 to 0
                    continue
                }
                val raw = snapshot[key].orEmpty()

                val vids = if (folder.matchesVideo()) {
                    raw.filterTo(videoSidecars) { !it.isDirectory && it.category != FileCategory.VIDEO && it.category != FileCategory.AUDIO }
                    FileSorter.sort(
                        raw.filter { !it.isDirectory && it.category == FileCategory.VIDEO },
                        SortField.NAME,
                        ascending = true,
                        smartNumericSort = smartNumeric,
                    ).items
                } else emptyList()

                val auds = if (folder.matchesMusic()) {
                    val baseAuds = raw.filter { item ->
                        !item.isDirectory && item.category == FileCategory.AUDIO &&
                            (folder.isRemote || !filterShort || !PlayerMediaRules.isLikelyJunkLocalAudio(item))
                    }
                    FileSorter.sort(
                        baseAuds,
                        SortField.NAME,
                        ascending = true,
                        smartNumericSort = smartNumeric,
                    ).items
                } else emptyList()

                videosByFolder[key] = vids
                musicByFolder[key] = auds
                counts[key] = vids.size to auds.size
                allVideos += vids
                allMusic += auds
                if (!folder.isRemote) {
                    localVideos += vids
                    localMusic += auds
                }
            }

            val dedupVideos = allVideos.distinctBy { it.path }
            val dedupMusic = allMusic.distinctBy { it.path }
            val dedupLocalVideos = localVideos.distinctBy { it.path }
            val dedupLocalMusic = localMusic.distinctBy { it.path }

            ensureActive()
            _state.update { cur ->
                ensureActive()
                val vSource = if (cur.videoBrowse.selectedSourceKey in offlineFolderKeys) {
                    PlayerBrowseState.SOURCE_ALL
                } else {
                    cur.videoBrowse.selectedSourceKey
                }
                val mSource = if (cur.musicBrowse.selectedSourceKey in offlineFolderKeys) {
                    PlayerBrowseState.SOURCE_ALL
                } else {
                    cur.musicBrowse.selectedSourceKey
                }
                val visibleVideos = when (vSource) {
                    PlayerBrowseState.SOURCE_ALL -> dedupVideos
                    PlayerBrowseState.SOURCE_LOCAL -> dedupLocalVideos
                    else -> videosByFolder[vSource].orEmpty()
                }
                val visibleMusic = when (mSource) {
                    PlayerBrowseState.SOURCE_ALL -> dedupMusic
                    PlayerBrowseState.SOURCE_LOCAL -> dedupLocalMusic
                    else -> musicByFolder[mSource].orEmpty()
                }
                cur.copy(
                    allVideos = dedupVideos,
                    videoSidecars = videoSidecars.distinctBy { it.path },
                    allMusic = dedupMusic,
                    folderCounts = counts,
                    offlineServerIds = offlineSnapshot,
                    videoBrowse = cur.videoBrowse.copy(selectedSourceKey = vSource, visibleItems = visibleVideos),
                    musicBrowse = cur.musicBrowse.copy(selectedSourceKey = mSource, visibleItems = visibleMusic),
                )
            }
        }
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

    fun setVideoSearchQuery(query: String) {
        _state.update { it.copy(videoBrowse = it.videoBrowse.copy(searchQuery = query)) }
    }

    fun selectMusicSource(sourceKey: String) {
        _state.update { it.copy(musicBrowse = it.musicBrowse.copy(selectedSourceKey = sourceKey)) }
        rebuildUiFromIndex()
    }

    fun setMusicSearchQuery(query: String) {
        _state.update { it.copy(musicBrowse = it.musicBrowse.copy(searchQuery = query)) }
    }

    // ─── User-Created Playlists CRUD ───

    private fun persistPlaylists(updated: List<UserPlaylist>) {
        _state.update { it.copy(playlists = updated) }
        val snapshot = updated.toList()
        scope.launch(Dispatchers.IO) { playlistStore.save(snapshot) }
    }

    fun createPlaylist(name: String, initialTrackPaths: List<String> = emptyList()): UserPlaylist? {
        val clean = name.trim()
        if (clean.isEmpty()) return null
        val now = System.currentTimeMillis()
        val created = UserPlaylist(
            id = UserPlaylistCodec.newId(),
            name = clean,
            trackPaths = initialTrackPaths.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            createdAtMs = now,
            updatedAtMs = now,
        )
        persistPlaylists(_state.value.playlists + created)
        showBanner(AppStrings.get(R.string.player_playlist_created, clean), BannerTone.SUCCESS)
        return created
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        val updated = UserPlaylistCodec.rename(_state.value.playlists, playlistId, clean)
        if (updated != _state.value.playlists) {
            persistPlaylists(updated)
        }
    }

    fun deletePlaylist(playlistId: String) {
        val target = _state.value.playlists.firstOrNull { it.id == playlistId } ?: return
        val updated = _state.value.playlists.filterNot { it.id == playlistId }
        persistPlaylists(updated)
        showBanner(AppStrings.get(R.string.player_playlist_deleted, target.name), BannerTone.INFO)
    }

    fun addTrackToPlaylist(playlistId: String, trackPath: String) {
        addTracksToPlaylist(playlistId, listOf(trackPath))
    }

    fun addTracksToPlaylist(playlistId: String, trackPaths: List<String>) {
        val target = _state.value.playlists.firstOrNull { it.id == playlistId } ?: return
        val updated = UserPlaylistCodec.addTracks(_state.value.playlists, playlistId, trackPaths)
        val after = updated.firstOrNull { it.id == playlistId } ?: return
        val addedCount = (after.trackPaths.size - target.trackPaths.size).coerceAtLeast(0)
        persistPlaylists(updated)
        if (addedCount > 0) {
            showBanner(AppStrings.get(R.string.player_playlist_added, addedCount, target.name), BannerTone.SUCCESS)
        } else {
            showBanner(AppStrings.get(R.string.player_playlist_already_exists, target.name), BannerTone.INFO)
        }
    }

    fun removeTrackFromPlaylist(playlistId: String, trackPath: String) {
        val updated = UserPlaylistCodec.removeTrack(_state.value.playlists, playlistId, trackPath)
        if (updated != _state.value.playlists) {
            persistPlaylists(updated)
        }
    }

    /** Returns all indexed sidecar files (lyrics, covers, subtitles) across configured online folders. */
    fun allIndexedSidecars(): List<FileItem> {
        val offlineSnapshot = offlineServers.toSet()
        return indexByFolder.values.asSequence()
            .flatten()
            .filter {
                !it.isDirectory &&
                    (!it.isRemoteSmb || it.smbConnectionId !in offlineSnapshot) &&
                    it.category != FileCategory.VIDEO && it.category != FileCategory.AUDIO
            }
            .distinctBy { it.path }
            .toList()
    }

    /** Returns all indexed files sharing the exact same parent directory as [item] (for episode lists & subtitles). */
    fun sameDirectorySiblingsFor(item: FileItem): List<FileItem> {
        val targetParent = item.parentDirKey()
        val offlineSnapshot = offlineServers.toSet()
        val matched = indexByFolder.values.asSequence()
            .flatten()
            .filter {
                !it.isDirectory &&
                    (!it.isRemoteSmb || it.smbConnectionId !in offlineSnapshot) &&
                    it.parentDirKey() == targetParent
            }
            .distinctBy { it.path }
            .toList()
        return matched.ifEmpty { listOf(item) }
    }

    private fun FileItem.parentDirKey(): String = if (isRemoteSmb) {
        "${smbConnectionId.orEmpty()}|${remoteProtocol?.name.orEmpty()}|${smbRelativePath?.let(SmbPathUtils::parentPath).orEmpty()}"
    } else {
        File(path).parent.orEmpty()
    }

    // ─── Remote & Local Folder Picker for Adding Whitelist Media Library Sources ───

    fun openFolderPicker(defaultKind: MediaFolderKind = MediaFolderKind.BOTH) {
        val servers = preferences.value.smbConnections
        val initialServer = servers.firstOrNull()
        val rootPath = storageRepository.primaryRootPath()
        val quickLocal = buildQuickLocalFolders(rootPath)
        _state.update {
            it.copy(
                folderPicker = FolderPickerState(
                    isOpen = true,
                    isRemote = initialServer != null,
                    selectedServer = initialServer,
                    currentLocalPath = rootPath,
                    currentRemotePath = "",
                    folders = emptyList(),
                    quickLocalFolders = quickLocal,
                    isLoading = false,
                    error = null,
                    defaultKind = defaultKind,
                ),
            )
        }
        loadPickerFolders()
    }

    fun closeFolderPicker() {
        pickerJob?.cancel()
        _state.update { it.copy(folderPicker = it.folderPicker.copy(isOpen = false)) }
    }

    fun switchPickerMode(remote: Boolean) {
        val servers = preferences.value.smbConnections
        val rootPath = storageRepository.primaryRootPath()
        _state.update {
            val cur = it.folderPicker
            it.copy(
                folderPicker = cur.copy(
                    isRemote = remote,
                    selectedServer = if (remote) (cur.selectedServer ?: servers.firstOrNull()) else cur.selectedServer,
                    currentLocalPath = cur.currentLocalPath.ifBlank { rootPath },
                    currentRemotePath = if (remote) "" else cur.currentRemotePath,
                    folders = emptyList(),
                    quickLocalFolders = buildQuickLocalFolders(rootPath),
                    error = null,
                ),
            )
        }
        loadPickerFolders()
    }

    fun selectPickerServer(server: SmbConnectionConfig) {
        _state.update {
            it.copy(
                folderPicker = it.folderPicker.copy(
                    isRemote = true,
                    selectedServer = server,
                    currentRemotePath = "",
                    folders = emptyList(),
                    error = null,
                ),
            )
        }
        loadPickerFolders()
    }

    fun enterPickerFolder(dirItem: FileItem) {
        val cur = _state.value.folderPicker
        if (cur.isRemote) {
            val nextRel = dirItem.smbRelativePath ?: SmbPathUtils.childPath(cur.currentRemotePath, dirItem.name)
            _state.update { it.copy(folderPicker = cur.copy(currentRemotePath = nextRel, error = null)) }
        } else {
            _state.update { it.copy(folderPicker = cur.copy(currentLocalPath = dirItem.path, error = null)) }
        }
        loadPickerFolders()
    }

    fun navigateUpPickerFolder() {
        val cur = _state.value.folderPicker
        if (cur.isRemote) {
            if (cur.currentRemotePath.isEmpty()) return
            val parent = SmbPathUtils.parentPath(cur.currentRemotePath)
            _state.update { it.copy(folderPicker = cur.copy(currentRemotePath = parent, error = null)) }
        } else {
            val root = storageRepository.primaryRootPath().trimEnd('/')
            val currentNorm = cur.currentLocalPath.trimEnd('/')
            if (currentNorm == root || currentNorm.isEmpty()) return
            val parent = File(currentNorm).parent ?: root
            _state.update { it.copy(folderPicker = cur.copy(currentLocalPath = parent, error = null)) }
        }
        loadPickerFolders()
    }

    fun loadPickerFolders() {
        pickerJob?.cancel()
        val cur = _state.value.folderPicker
        if (!cur.isOpen) return
        if (cur.isRemote && cur.selectedServer == null) {
            _state.update { it.copy(folderPicker = it.folderPicker.copy(folders = emptyList(), isLoading = false, error = null)) }
            return
        }
        pickerJob = scope.launch {
            _state.update { it.copy(folderPicker = it.folderPicker.copy(isLoading = true, error = null)) }
            val result = if (cur.isRemote) {
                val cfg = cur.selectedServer!!
                remoteFiles[cfg.protocol].listDirectory(
                    config = cfg,
                    remotePath = cur.currentRemotePath,
                    showHidden = false,
                    sortField = SortField.NAME,
                    sortAscending = true,
                    smartNumericSort = true,
                ).map { list -> list.filter { it.isDirectory } }
            } else {
                withContext(Dispatchers.IO) {
                    storageRepository.listDirectory(
                        path = cur.currentLocalPath,
                        showHidden = false,
                        sortField = SortField.NAME,
                        sortAscending = true,
                        smartNumericSort = true,
                    ).map { list -> list.filter { it.isDirectory } }
                }
            }
            ensureActive()
            result.onSuccess { dirs ->
                if (cur.isRemote) {
                    cur.selectedServer?.id?.let { reportRemoteSuccess(it) }
                }
                _state.update {
                    it.copy(folderPicker = it.folderPicker.copy(folders = dirs, isLoading = false, error = null))
                }
            }.onFailure { err ->
                if (cur.isRemote && (SmbRepository.isConnectOrUnreachableError(err) || SmbRepository.isStaleTransportError(err))) {
                    cur.selectedServer?.id?.let { reportRemoteError(it) }
                }
                _state.update {
                    it.copy(folderPicker = it.folderPicker.copy(folders = emptyList(), isLoading = false, error = err.message ?: "Load failed"))
                }
            }
        }
    }

    fun buildCurrentPickerFolder(kind: MediaFolderKind): MediaLibraryFolder? {
        val cur = _state.value.folderPicker
        return if (cur.isRemote) {
            val cfg = cur.selectedServer ?: return null
            val rel = SmbPathUtils.normalize(cur.currentRemotePath)
            val label = rel.substringAfterLast('/').ifBlank { cfg.displayLabel }
            MediaLibraryFolder(
                path = SmbPathUtils.displayUri(cfg.protocol, cfg.id, rel),
                label = label,
                kind = kind,
                connectionId = cfg.id,
                remotePath = rel,
                protocol = cfg.protocol,
            )
        } else {
            val clean = cur.currentLocalPath.trimEnd('/')
            if (clean.isEmpty()) return null
            val label = File(clean).name.ifBlank { clean }
            MediaLibraryFolder(
                path = clean,
                label = label,
                kind = kind,
            )
        }
    }

    private fun buildQuickLocalFolders(rootPath: String): List<FileItem> {
        val candidates = listOf("Music", "Movies", "Download", "DCIM", "Audiobooks", "Podcasts")
        return candidates.mapNotNull { name ->
            val dir = File(rootPath, name)
            if (dir.exists() && dir.isDirectory) {
                FileItem(
                    path = dir.absolutePath,
                    name = name,
                    isDirectory = true,
                    sizeBytes = 0L,
                    lastModifiedMs = dir.lastModified(),
                    category = FileCategory.FOLDER,
                )
            } else null
        }
    }
}
