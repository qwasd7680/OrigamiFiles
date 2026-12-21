package com.origami.files.ui.screens

import androidx.compose.runtime.Immutable
import com.origami.files.data.AppPreferences
import com.origami.files.data.BannerTone
import com.origami.files.data.FileItem
import com.origami.files.data.FileSorter
import com.origami.files.data.MediaFolderKind
import com.origami.files.data.MediaLibraryFolder
import com.origami.files.data.PlaybackHistoryEntry
import com.origami.files.data.PlaybackHistoryStore
import com.origami.files.data.PlayerMediaRules
import com.origami.files.data.RemoteFiles
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbPathUtils
import com.origami.files.data.SortField
import com.origami.files.data.StorageRepository
import com.origami.files.ui.theme.FileCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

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
data class PlayerBrowseState(
    val selectedSourceKey: String = SOURCE_ALL,
    val activeFolder: MediaLibraryFolder? = null,
    val subPath: String = "",
    val visibleItems: List<FileItem> = emptyList(),
    val rawSiblings: List<FileItem> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val searchQuery: String = "",
) {
    val canNavigateUp: Boolean get() = activeFolder != null && subPath.isNotEmpty()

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
    val isLoading: Boolean = false,
    val error: String? = null,
    val defaultKind: MediaFolderKind = MediaFolderKind.BOTH,
)

@Immutable
data class PlayerLibraryUiState(
    val history: List<PlayerHistoryItem> = emptyList(),
    val allVideos: List<FileItem> = emptyList(),
    val allMusic: List<FileItem> = emptyList(),
    val isLoadingHome: Boolean = false,
    val videoBrowse: PlayerBrowseState = PlayerBrowseState(),
    val musicBrowse: PlayerBrowseState = PlayerBrowseState(),
    val folderPicker: FolderPickerState = FolderPickerState(),
)

internal class PlayerLibraryController(
    private val scope: CoroutineScope,
    private val storageRepository: StorageRepository,
    private val remoteFiles: RemoteFiles,
    private val playbackHistoryStore: PlaybackHistoryStore,
    private val preferences: StateFlow<AppPreferences>,
    private val showBanner: (String, BannerTone) -> Unit,
) {
    private val _state = MutableStateFlow(PlayerLibraryUiState())
    val state: StateFlow<PlayerLibraryUiState> = _state.asStateFlow()

    private var refreshJob: Job? = null
    private var videoBrowseJob: Job? = null
    private var musicBrowseJob: Job? = null
    private var pickerJob: Job? = null

    private var localVideosCache: List<FileItem> = emptyList()
    private var localMusicCache: List<FileItem> = emptyList()
    private var remoteVideosCache: List<FileItem> = emptyList()
    private var remoteMusicCache: List<FileItem> = emptyList()
    // Preserves full sibling lists (including .ass/.srt/.lrc/cover.jpg) per folder key
    private val folderSiblingsCache = mutableMapOf<String, List<FileItem>>()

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
                .collect { (playerMode, _, _) ->
                    if (playerMode) {
                        refreshAll()
                    }
                }
        }
    }

    private suspend fun reloadHistory(retentionDays: Int, connections: List<SmbConnectionConfig>) {
        val cfgMap = connections.associateBy { it.id }
        val items = withContext(Dispatchers.IO) {
            playbackHistoryStore.listEntries(retentionDays)
                .mapNotNull { entry ->
                    val item = PlayerMediaRules.toFileItemOrNull(entry, cfgMap) ?: return@mapNotNull null
                    if (!item.isRemoteSmb && !File(item.path).exists()) return@mapNotNull null
                    PlayerHistoryItem(entry = entry, item = item)
                }
        }
        _state.update { it.copy(history = items) }
    }

    fun refreshAll() {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            val prefs = preferences.value
            _state.update { it.copy(isLoadingHome = true) }
            try {
                reloadHistory(prefs.playbackHistoryRetentionDays, prefs.smbConnections)
                val (localVids, localAuds) = withContext(Dispatchers.IO) {
                    val v = storageRepository.loadFilesByCategory(FileCategory.VIDEO)
                    val rawA = storageRepository.loadFilesByCategory(FileCategory.AUDIO)
                    val a = if (prefs.playerFilterShortAudio) {
                        rawA.filterNot(PlayerMediaRules::isLikelyJunkLocalAudio)
                    } else rawA
                    FileSorter.sort(v, SortField.DATE, ascending = false, smartNumericSort = true).items to
                        FileSorter.sort(a, SortField.NAME, ascending = true, smartNumericSort = true).items
                }
                localVideosCache = localVids
                localMusicCache = localAuds

                val (remoteVids, remoteAuds) = scanConfiguredFoldersShallow(prefs)
                remoteVideosCache = remoteVids
                remoteMusicCache = remoteAuds

                val combinedVideos = (remoteVids + localVids).distinctBy { it.path }
                val combinedMusic = (remoteAuds + localAuds).distinctBy { it.path }

                _state.update {
                    it.copy(
                        allVideos = combinedVideos,
                        allMusic = combinedMusic,
                        isLoadingHome = false,
                    )
                }
                refreshVideoTab()
                refreshMusicTab()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                _state.update { it.copy(isLoadingHome = false) }
            }
        }
    }

    private suspend fun scanConfiguredFoldersShallow(
        prefs: AppPreferences,
    ): Pair<List<FileItem>, List<FileItem>> = withContext(Dispatchers.IO) {
        val folders = prefs.mediaLibraryFolders
        if (folders.isEmpty()) return@withContext emptyList<FileItem>() to emptyList()
        val cfgMap = prefs.smbConnections.associateBy { it.id }

        val collected = coroutineScope {
            folders.take(12).map { folder ->
                async {
                    val entries = listFolderRaw(folder, subPath = "", cfgMap = cfgMap, prefs = prefs).getOrDefault(emptyList())
                    folderSiblingsCache[folder.path] = entries
                    folder to entries
                }
            }.awaitAll()
        }

        val videos = mutableListOf<FileItem>()
        val audios = mutableListOf<FileItem>()
        for ((folder, entries) in collected) {
            if (folder.matchesVideo()) {
                videos += entries.filter { !it.isDirectory && it.category == FileCategory.VIDEO }
            }
            if (folder.matchesMusic()) {
                val filtered = entries.filter { !it.isDirectory && it.category == FileCategory.AUDIO }
                audios += if (!folder.isRemote && prefs.playerFilterShortAudio) {
                    filtered.filterNot(PlayerMediaRules::isLikelyJunkLocalAudio)
                } else filtered
            }
        }
        videos to audios
    }

    private suspend fun listFolderRaw(
        folder: MediaLibraryFolder,
        subPath: String,
        cfgMap: Map<String, SmbConnectionConfig>,
        prefs: AppPreferences,
    ): Result<List<FileItem>> {
        return if (folder.isRemote) {
            val connId = folder.connectionId ?: return Result.failure(IllegalStateException("Missing connection"))
            val cfg = cfgMap[connId] ?: return Result.failure(IllegalStateException("Server not found"))
            val base = SmbPathUtils.normalize(folder.remotePath.orEmpty())
            val fullRel = if (subPath.isBlank()) base else SmbPathUtils.childPath(base, subPath)
            remoteFiles[cfg.protocol].listDirectory(
                config = cfg,
                remotePath = fullRel,
                showHidden = false,
                sortField = SortField.NAME,
                sortAscending = true,
                smartNumericSort = prefs.smartNumericSort,
            )
        } else {
            val target = if (subPath.isBlank()) File(folder.path) else File(folder.path, subPath)
            withContext(Dispatchers.IO) {
                runCatching {
                    storageRepository.listDirectory(
                        path = target.absolutePath,
                        showHidden = false,
                        sortField = SortField.NAME,
                        sortAscending = true,
                        smartNumericSort = prefs.smartNumericSort,
                    ).getOrThrow()
                }
            }
        }
    }

    fun selectVideoSource(sourceKey: String, folder: MediaLibraryFolder? = null) {
        _state.update {
            it.copy(
                videoBrowse = it.videoBrowse.copy(
                    selectedSourceKey = sourceKey,
                    activeFolder = folder,
                    subPath = "",
                    error = null,
                ),
            )
        }
        refreshVideoTab()
    }

    fun openVideoSubfolder(dirItem: FileItem) {
        val current = _state.value.videoBrowse
        val folder = current.activeFolder ?: return
        val nextSub = if (current.subPath.isBlank()) dirItem.name else "${current.subPath}/${dirItem.name}"
        _state.update { it.copy(videoBrowse = it.videoBrowse.copy(subPath = nextSub, error = null)) }
        refreshVideoTab()
    }

    fun navigateUpVideoFolder(): Boolean {
        val current = _state.value.videoBrowse
        if (!current.canNavigateUp) return false
        val parent = current.subPath.substringBeforeLast('/', "")
        _state.update { it.copy(videoBrowse = it.videoBrowse.copy(subPath = parent, error = null)) }
        refreshVideoTab()
        return true
    }

    fun setVideoSearchQuery(query: String) {
        _state.update { it.copy(videoBrowse = it.videoBrowse.copy(searchQuery = query)) }
    }

    fun selectMusicSource(sourceKey: String, folder: MediaLibraryFolder? = null) {
        _state.update {
            it.copy(
                musicBrowse = it.musicBrowse.copy(
                    selectedSourceKey = sourceKey,
                    activeFolder = folder,
                    subPath = "",
                    error = null,
                ),
            )
        }
        refreshMusicTab()
    }

    fun openMusicSubfolder(dirItem: FileItem) {
        val current = _state.value.musicBrowse
        val folder = current.activeFolder ?: return
        val nextSub = if (current.subPath.isBlank()) dirItem.name else "${current.subPath}/${dirItem.name}"
        _state.update { it.copy(musicBrowse = it.musicBrowse.copy(subPath = nextSub, error = null)) }
        refreshMusicTab()
    }

    fun navigateUpMusicFolder(): Boolean {
        val current = _state.value.musicBrowse
        if (!current.canNavigateUp) return false
        val parent = current.subPath.substringBeforeLast('/', "")
        _state.update { it.copy(musicBrowse = it.musicBrowse.copy(subPath = parent, error = null)) }
        refreshMusicTab()
        return true
    }

    fun setMusicSearchQuery(query: String) {
        _state.update { it.copy(musicBrowse = it.musicBrowse.copy(searchQuery = query)) }
    }

    fun siblingsForItem(item: FileItem): List<FileItem> {
        val videoRaw = _state.value.videoBrowse.rawSiblings
        if (videoRaw.any { it.path == item.path }) return videoRaw
        val musicRaw = _state.value.musicBrowse.rawSiblings
        if (musicRaw.any { it.path == item.path }) return musicRaw
        for ((_, list) in folderSiblingsCache) {
            if (list.any { it.path == item.path }) return list
        }
        return if (item.category == FileCategory.VIDEO) _state.value.allVideos else _state.value.allMusic
    }

    private fun refreshVideoTab() {
        videoBrowseJob?.cancel()
        val browse = _state.value.videoBrowse
        val folder = browse.activeFolder
        if (folder == null) {
            val list = when (browse.selectedSourceKey) {
                PlayerBrowseState.SOURCE_LOCAL -> localVideosCache
                else -> _state.value.allVideos
            }
            _state.update {
                it.copy(
                    videoBrowse = it.videoBrowse.copy(
                        visibleItems = list,
                        rawSiblings = list,
                        isLoading = false,
                        error = null,
                    ),
                )
            }
            return
        }
        videoBrowseJob = scope.launch {
            _state.update { it.copy(videoBrowse = it.videoBrowse.copy(isLoading = true, error = null)) }
            val prefs = preferences.value
            val cfgMap = prefs.smbConnections.associateBy { it.id }
            listFolderRaw(folder, browse.subPath, cfgMap, prefs)
                .onSuccess { raw ->
                    val filtered = raw.filter { it.isDirectory || it.category == FileCategory.VIDEO }
                    _state.update {
                        it.copy(
                            videoBrowse = it.videoBrowse.copy(
                                visibleItems = filtered,
                                rawSiblings = raw,
                                isLoading = false,
                                error = null,
                            ),
                        )
                    }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            videoBrowse = it.videoBrowse.copy(
                                visibleItems = emptyList(),
                                rawSiblings = emptyList(),
                                isLoading = false,
                                error = err.message ?: "Load failed",
                            ),
                        )
                    }
                }
        }
    }

    private fun refreshMusicTab() {
        musicBrowseJob?.cancel()
        val browse = _state.value.musicBrowse
        val folder = browse.activeFolder
        if (folder == null) {
            val list = when (browse.selectedSourceKey) {
                PlayerBrowseState.SOURCE_LOCAL -> localMusicCache
                else -> _state.value.allMusic
            }
            _state.update {
                it.copy(
                    musicBrowse = it.musicBrowse.copy(
                        visibleItems = list,
                        rawSiblings = list,
                        isLoading = false,
                        error = null,
                    ),
                )
            }
            return
        }
        musicBrowseJob = scope.launch {
            _state.update { it.copy(musicBrowse = it.musicBrowse.copy(isLoading = true, error = null)) }
            val prefs = preferences.value
            val cfgMap = prefs.smbConnections.associateBy { it.id }
            listFolderRaw(folder, browse.subPath, cfgMap, prefs)
                .onSuccess { raw ->
                    val filtered = raw.filter { item ->
                        item.isDirectory || (
                            item.category == FileCategory.AUDIO &&
                                (folder.isRemote || !prefs.playerFilterShortAudio || !PlayerMediaRules.isLikelyJunkLocalAudio(item))
                            )
                    }
                    _state.update {
                        it.copy(
                            musicBrowse = it.musicBrowse.copy(
                                visibleItems = filtered,
                                rawSiblings = raw,
                                isLoading = false,
                                error = null,
                            ),
                        )
                    }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            musicBrowse = it.musicBrowse.copy(
                                visibleItems = emptyList(),
                                rawSiblings = emptyList(),
                                isLoading = false,
                                error = err.message ?: "Load failed",
                            ),
                        )
                    }
                }
        }
    }

    // ─── Remote & Local Folder Picker for Adding Media Library Sources ───

    fun openFolderPicker(defaultKind: MediaFolderKind = MediaFolderKind.BOTH) {
        val servers = preferences.value.smbConnections
        val initialServer = servers.firstOrNull()
        val rootPath = storageRepository.primaryRootPath()
        _state.update {
            it.copy(
                folderPicker = FolderPickerState(
                    isOpen = true,
                    isRemote = initialServer != null,
                    selectedServer = initialServer,
                    currentLocalPath = rootPath,
                    currentRemotePath = "",
                    folders = emptyList(),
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
            result.onSuccess { dirs ->
                _state.update {
                    it.copy(folderPicker = it.folderPicker.copy(folders = dirs, isLoading = false, error = null))
                }
            }.onFailure { err ->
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
}
