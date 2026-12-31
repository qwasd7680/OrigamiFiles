package com.origami.files.ui.screens

import com.origami.files.R
import com.origami.files.data.AppPreferences
import com.origami.files.data.BrowserLocation
import com.origami.files.data.FileItem
import com.origami.files.data.FileSorter
import com.origami.files.data.PreferencesRepository
import com.origami.files.data.RemoteFiles
import com.origami.files.data.RootRepository
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbPathUtils
import com.origami.files.data.SmbRepository
import com.origami.files.data.SortField
import com.origami.files.data.StorageRepository
import com.origami.files.data.StorageScanPruner
import com.origami.files.data.matchingNames
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.components.AppDestination
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class BrowserScrollPosition(val index: Int = 0, val offset: Int = 0)

internal class BrowserScrollMemory {
    private val listPositions = LinkedHashMap<String, BrowserScrollPosition>(32, 0.75f, true)
    private val gridPositions = LinkedHashMap<String, BrowserScrollPosition>(32, 0.75f, true)

    fun save(locationKey: String, isGrid: Boolean, index: Int, offset: Int) {
        if (locationKey.isEmpty()) return
        val map = if (isGrid) gridPositions else listPositions
        map[locationKey] = BrowserScrollPosition(
            index = index.coerceAtLeast(0),
            offset = offset.coerceAtLeast(0),
        )
        if (map.size > MAX_ENTRIES) map.keys.firstOrNull()?.let(map::remove)
    }

    fun get(locationKey: String, isGrid: Boolean): BrowserScrollPosition =
        if (locationKey.isEmpty()) BrowserScrollPosition()
        else (if (isGrid) gridPositions else listPositions)[locationKey] ?: BrowserScrollPosition()

    fun onNavigate(fromKey: String, toKey: String, isNavigatingBack: Boolean = false) {
        if (fromKey.isEmpty() || toKey.isEmpty() || fromKey == toKey) return
        clear(if (isNavigatingBack || isAncestorLocation(fromKey, toKey)) fromKey else toKey)
    }

    fun clear(locationKey: String) {
        if (locationKey.isEmpty()) return
        listPositions.remove(locationKey)
        gridPositions.remove(locationKey)
    }

    companion object {
        private const val MAX_ENTRIES = 128

        fun isAncestorLocation(fromKey: String, toKey: String): Boolean {
            if (fromKey == toKey) return false
            if (fromKey.startsWith("zip:") && !toKey.startsWith("zip:")) return true
            for (prefix in listOf("zip:", "remote:")) {
                if (fromKey.startsWith(prefix) && toKey.startsWith(prefix)) {
                    if (fromKey.substringBefore("::") != toKey.substringBefore("::")) return false
                    val fp = fromKey.substringAfter("::", "")
                    val tp = toKey.substringAfter("::", "")
                    return tp.isEmpty() || fp.startsWith("$tp/")
                }
            }
            if (fromKey.startsWith("local:") && toKey.startsWith("local:")) {
                val fp = fromKey.removePrefix("local:").trimEnd('/')
                val tp = toKey.removePrefix("local:").trimEnd('/')
                return if (tp.isEmpty()) fp.isNotEmpty() else fp.startsWith("$tp/")
            }
            return false
        }
    }
}

data class BrowserState(
    val currentPath: String = "",
    val activeZipPath: String? = null,
    val zipInnerPrefix: String = "",
    val activeSmbConfig: SmbConnectionConfig? = null,
    val smbPath: String = "",
    val isRootBrowsing: Boolean = false,
    val isNumericSortActive: Boolean = false,
    val items: List<FileItem> = emptyList(),
    val loadedLocationKey: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
    val searchQuery: String = "",
    val searchActive: Boolean = false,
    val selectedPaths: Set<String> = emptySet(),
    val openedFromHome: Boolean = false,
    val entryRootPath: String? = null,
    val zipReturnDestination: AppDestination? = null,
    val zipReturnSmbConfig: SmbConnectionConfig? = null,
    val zipReturnSmbPath: String = "",
) {
    val inSelectionMode: Boolean get() = selectedPaths.isNotEmpty()
    val inZipMode: Boolean get() = activeZipPath != null
    val inSmbMode: Boolean get() = activeSmbConfig != null
    val hasZipReturnOrigin: Boolean get() = zipReturnDestination != null || zipReturnSmbConfig != null
    val locationKey: String get() = when {
        activeZipPath != null -> "zip:$activeZipPath::${zipInnerPrefix.trim('/')}"
        activeSmbConfig != null -> "remote:${activeSmbConfig.id}::${SmbPathUtils.normalize(smbPath)}"
        currentPath.isNotEmpty() -> "local:${StorageScanPruner.normalizePath(currentPath)}"
        else -> ""
    }

    fun toLocation() = BrowserLocation(
        currentPath = currentPath,
        inSelectionMode = inSelectionMode,
        searchActive = searchActive,
        inSmbMode = inSmbMode,
        smbPath = smbPath,
        activeZipPath = activeZipPath,
        zipInnerPrefix = zipInnerPrefix,
        hasZipReturnOrigin = hasZipReturnOrigin,
        openedFromHome = openedFromHome,
        entryRootPath = entryRootPath,
    )

    val displayTitle: String get() = when {
        activeSmbConfig != null && smbPath.isEmpty() -> activeSmbConfig.displayLabel
        activeSmbConfig != null -> SmbPathUtils.normalize(smbPath).substringAfterLast('/')
        activeZipPath != null && zipInnerPrefix.isEmpty() -> File(activeZipPath).name
        activeZipPath != null -> zipInnerPrefix.trimEnd('/').substringAfterLast('/')
        currentPath == "/" -> AppStrings.get(R.string.common_root_dir)
        currentPath.trimEnd('/').matches(Regex("/storage/emulated/\\d+")) -> {
            AppStrings.get(R.string.common_internal_storage)
        }
        currentPath.isNotEmpty() -> File(currentPath).name.ifBlank {
            AppStrings.get(R.string.common_internal_storage)
        }
        else -> AppStrings.get(R.string.nav_files)
    }
}

internal class BrowserController(
    private val scope: CoroutineScope,
    private val storageRepository: StorageRepository,
    private val preferencesRepository: PreferencesRepository,
    private val rootRepository: RootRepository,
    private val remoteFiles: RemoteFiles,
    private val _browser: MutableStateFlow<BrowserState>,
    private val onRemoteSuccess: (String) -> Unit = {},
    private val onRemoteError: (String) -> Unit = {},
) {
    private var browserLoadJob: Job? = null

    private data class Listing(val items: List<FileItem>, val root: Boolean = false)

    private fun shouldUseRoot(path: String, rootEnabled: Boolean) = rootEnabled && (
        path == "/" ||
            !path.startsWith(storageRepository.primaryRootPath()) ||
            path.contains("/Android/data") ||
            path.contains("/Android/obb") ||
            !File(path).canRead()
        )

    private suspend fun list(state: BrowserState, p: AppPreferences): Listing {
        state.activeSmbConfig?.let { cfg ->
            val items = remoteFiles[cfg.protocol].listDirectory(
                config = cfg,
                remotePath = state.smbPath,
                showHidden = p.showHiddenFiles,
                sortField = p.sortField,
                sortAscending = p.sortAscending,
                smartNumericSort = p.smartNumericSort,
            ).getOrThrow()
            return Listing(items)
        }
        state.activeZipPath?.let { path ->
            val items = storageRepository.listZipArchive(
                zipPath = path,
                innerPrefix = state.zipInnerPrefix,
                sortField = p.sortField,
                sortAscending = p.sortAscending,
                smartNumericSort = p.smartNumericSort,
            ).getOrThrow()
            return Listing(items)
        }
        val path = state.currentPath.ifBlank { storageRepository.primaryRootPath() }
        if (shouldUseRoot(path, p.rootModeEnabled)) {
            val items = rootRepository.listDirectory(
                path = path,
                showHidden = p.showHiddenFiles,
                sortField = p.sortField,
                sortAscending = p.sortAscending,
                smartNumericSort = p.smartNumericSort,
            ).getOrThrow()
            return Listing(items, root = true)
        }
        val local = storageRepository.listDirectory(
            path = path,
            showHidden = p.showHiddenFiles,
            sortField = p.sortField,
            sortAscending = p.sortAscending,
            smartNumericSort = p.smartNumericSort,
        )
        if (p.rootModeEnabled && local.getOrNull().isNullOrEmpty()) {
            val privileged = rootRepository.listDirectory(
                path = path,
                showHidden = p.showHiddenFiles,
                sortField = p.sortField,
                sortAscending = p.sortAscending,
                smartNumericSort = p.smartNumericSort,
            )
            if (privileged.isSuccess && (local.isFailure || privileged.getOrThrow().isNotEmpty())) {
                return Listing(privileged.getOrThrow(), root = true)
            }
        }
        return Listing(local.getOrThrow())
    }

    suspend fun resolvePath(state: BrowserState, input: String): BrowserPathTarget? = withContext(Dispatchers.IO) {
        val path = state.resolveTypedPath(input, storageRepository.primaryRootPath()) ?: return@withContext null
        val prefs = preferencesRepository.currentSettings()
        val local = !state.inSmbMode && !state.inZipMode
        if (local) {
            val file = File(path)
            if (!prefs.rootModeEnabled && !storageRepository.isBrowsablePath(file)) return@withContext null
            if (file.isDirectory && file.canRead()) return@withContext BrowserPathTarget(path)
            if (!prefs.rootModeEnabled && (!file.isFile || !file.canRead())) return@withContext null
            if (path == "/") return@withContext BrowserPathTarget(path)
        } else if (path.isEmpty()) {
            return@withContext BrowserPathTarget(path)
        }

        // Resolve one entry through the same backend as the current browser. This
        // preserves remote connection IDs, ZIP entry names and privileged file flags.
        val parent = path.substringBeforeLast('/', "")
        val location = when {
            state.inSmbMode -> state.copy(smbPath = parent)
            state.inZipMode -> state.copy(zipInnerPrefix = parent)
            else -> state.copy(currentPath = parent.ifEmpty { "/" })
        }
        val entries = list(location, prefs.copy(showHiddenFiles = true)).items
        val entry = entries.firstOrNull { it.name == path.substringAfterLast('/') } ?: return@withContext null
        if (entry.isDirectory) return@withContext BrowserPathTarget(path)
        val visible = if (prefs.showHiddenFiles) entries else entries.filter { !it.isHidden || it == entry }
        BrowserPathTarget(path, entry, visible)
    }

    fun refresh() {
        browserLoadJob?.cancel()
        browserLoadJob = scope.launch {
            val location = _browser.value
            _browser.update { it.copy(isLoading = true, error = null) }
            try {
                val p = preferencesRepository.currentSettings()
                val listing = withContext(Dispatchers.IO) { list(location, p) }
                val numeric = p.smartNumericSort && p.sortField != SortField.SIZE &&
                    withContext(Dispatchers.Default) { FileSorter.hasNumericNamedGroup(listing.items) }
                ensureActive()
                location.activeSmbConfig?.id?.let(onRemoteSuccess)
                _browser.update { cur ->
                    val sel = if (cur.selectedPaths.isEmpty()) {
                        emptySet()
                    } else {
                        listing.items.mapNotNullTo(mutableSetOf()) { it.path.takeIf(cur.selectedPaths::contains) }
                    }
                    cur.copy(
                        items = listing.items,
                        loadedLocationKey = location.locationKey,
                        selectedPaths = sel,
                        isLoading = false,
                        isRootBrowsing = listing.root,
                        isNumericSortActive = numeric,
                        error = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                location.activeSmbConfig?.id?.let { id ->
                    if (SmbRepository.isConnectOrUnreachableError(e) || SmbRepository.isStaleTransportError(e)) {
                        onRemoteError(id)
                    }
                }
                _browser.update {
                    it.copy(
                        isLoading = false,
                        items = emptyList(),
                        selectedPaths = emptySet(),
                        isRootBrowsing = false,
                        isNumericSortActive = false,
                        error = e.message ?: AppStrings.get(R.string.browser_err_read_dir),
                    )
                }
            }
        }
    }

    fun setBrowserSearchActive(active: Boolean) = _browser.update {
        it.copy(searchActive = active, searchQuery = if (active) it.searchQuery else "")
    }

    fun setBrowserSearchQuery(query: String) = _browser.update {
        it.copy(searchQuery = query)
    }

    fun toggleSelection(path: String) = _browser.update { s ->
        s.copy(
            selectedPaths = if (path in s.selectedPaths) s.selectedPaths - path
            else s.selectedPaths + path,
        )
    }

    fun selectAll() = _browser.update { s ->
        s.copy(selectedPaths = s.items.matchingNames(s.searchQuery).map { it.path }.toSet())
    }

    fun clearSelection() = _browser.update {
        it.copy(selectedPaths = emptySet())
    }
}
