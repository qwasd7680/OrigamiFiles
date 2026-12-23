package com.origami.files.ui.screens

import com.origami.files.R
import com.origami.files.i18n.AppStrings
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
import com.origami.files.ui.components.AppDestination
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class BrowserScrollPosition(
    val index: Int = 0,
    val offset: Int = 0,
)

/**
 * Remembers list and grid scroll offsets per browsed directory so navigating back up from a
 * subfolder (or via breadcrumb / exiting a ZIP) restores the parent folder's scroll position,
 * while drilling forward into a subfolder always starts cleanly at the top.
 */
internal class BrowserScrollMemory {
    private val listPositions = LinkedHashMap<String, BrowserScrollPosition>(32, 0.75f, true)
    private val gridPositions = LinkedHashMap<String, BrowserScrollPosition>(32, 0.75f, true)

    fun save(locationKey: String, isGrid: Boolean, index: Int, offset: Int) {
        if (locationKey.isEmpty()) return
        val map = if (isGrid) gridPositions else listPositions
        map[locationKey] = BrowserScrollPosition(index.coerceAtLeast(0), offset.coerceAtLeast(0))
        if (map.size > MAX_ENTRIES) {
            val eldest = map.keys.firstOrNull()
            if (eldest != null) map.remove(eldest)
        }
    }

    fun get(locationKey: String, isGrid: Boolean): BrowserScrollPosition {
        if (locationKey.isEmpty()) return BrowserScrollPosition()
        val map = if (isGrid) gridPositions else listPositions
        return map[locationKey] ?: BrowserScrollPosition()
    }

    fun onNavigate(fromKey: String, toKey: String, isNavigatingBack: Boolean = false) {
        if (fromKey.isEmpty() || toKey.isEmpty() || fromKey == toKey) return
        val returningToAncestor = isNavigatingBack || isAncestorLocation(fromKey, toKey)
        if (returningToAncestor) {
            // Leaving child -> clear child's saved position so re-entering starts at top,
            // while keeping the ancestor's saved scroll position intact for immediate restoration.
            clear(fromKey)
        } else {
            // Drilling forward or switching source -> keep parent's saved position,
            // and reset target so the newly opened folder starts at top.
            clear(toKey)
        }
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
            // Exiting a ZIP archive back to local or remote folder
            if (fromKey.startsWith("zip:") && !toKey.startsWith("zip:")) return true
            if (fromKey.startsWith("zip:") && toKey.startsWith("zip:")) {
                val fromZip = fromKey.substringBefore("::")
                val toZip = toKey.substringBefore("::")
                if (fromZip != toZip) return false
                val fromPrefix = fromKey.substringAfter("::", "")
                val toPrefix = toKey.substringAfter("::", "")
                return toPrefix.isEmpty() || fromPrefix.startsWith("$toPrefix/")
            }
            if (fromKey.startsWith("remote:") && toKey.startsWith("remote:")) {
                val fromConn = fromKey.substringBefore("::")
                val toConn = toKey.substringBefore("::")
                if (fromConn != toConn) return false
                val fromPath = fromKey.substringAfter("::", "")
                val toPath = toKey.substringAfter("::", "")
                return toPath.isEmpty() || fromPath.startsWith("$toPath/")
            }
            if (fromKey.startsWith("local:") && toKey.startsWith("local:")) {
                val fromPath = fromKey.removePrefix("local:").trimEnd('/')
                val toPath = toKey.removePrefix("local:").trimEnd('/')
                if (toPath.isEmpty()) return fromPath.isNotEmpty()
                return fromPath.startsWith("$toPath/")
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
    val locationKey: String
        get() = when {
            activeZipPath != null -> "zip:$activeZipPath::${zipInnerPrefix.trim('/')}"
            activeSmbConfig != null -> "remote:${activeSmbConfig.id}::${SmbPathUtils.normalize(smbPath)}"
            currentPath.isNotEmpty() -> "local:${StorageScanPruner.normalizePath(currentPath)}"
            else -> ""
        }
    fun toLocation(): BrowserLocation = BrowserLocation(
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
    val displayTitle: String
        get() = when {
            activeSmbConfig != null && smbPath.isEmpty() -> activeSmbConfig.displayLabel
            activeSmbConfig != null -> SmbPathUtils.normalize(smbPath).substringAfterLast('/')
            activeZipPath != null && zipInnerPrefix.isEmpty() -> File(activeZipPath).name
            activeZipPath != null -> zipInnerPrefix.trimEnd('/').substringAfterLast('/')
            currentPath == "/" -> AppStrings.get(R.string.common_root_dir)
            currentPath.trimEnd('/').matches(Regex("/storage/emulated/\\d+")) -> AppStrings.get(R.string.common_internal_storage)
            currentPath.isNotEmpty() -> File(currentPath).name.ifBlank { AppStrings.get(R.string.common_internal_storage) }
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

    private fun shouldUseRoot(path: String, rootEnabled: Boolean): Boolean {
        if (!rootEnabled) return false
        val primaryRoot = storageRepository.primaryRootPath()
        return path == "/" ||
            !path.startsWith(primaryRoot) ||
            path.contains("/Android/data") ||
            path.contains("/Android/obb") ||
            !File(path).canRead()
    }

    private data class Listing(val items: List<FileItem>, val root: Boolean = false)

    private suspend fun list(state: BrowserState, prefs: AppPreferences): Listing {
        val field = prefs.sortField
        val ascending = prefs.sortAscending
        val numeric = prefs.smartNumericSort
        val hidden = prefs.showHiddenFiles
        state.activeSmbConfig?.let { config ->
            return Listing(remoteFiles[config.protocol].listDirectory(
                config, state.smbPath, hidden, field, ascending, numeric,
            ).getOrThrow())
        }
        state.activeZipPath?.let { path ->
            return Listing(storageRepository.listZipArchive(
                path, state.zipInnerPrefix, field, ascending, numeric,
            ).getOrThrow())
        }
        val path = state.currentPath.ifBlank { storageRepository.primaryRootPath() }
        if (shouldUseRoot(path, prefs.rootModeEnabled)) {
            return Listing(rootRepository.listDirectory(path, hidden, field, ascending, numeric).getOrThrow(), true)
        }
        val local = storageRepository.listDirectory(path, hidden, field, ascending, numeric)
        if (prefs.rootModeEnabled && local.getOrNull().isNullOrEmpty()) {
            val privileged = rootRepository.listDirectory(path, hidden, field, ascending, numeric)
            if (privileged.isSuccess && (local.isFailure || privileged.getOrThrow().isNotEmpty())) {
                return Listing(privileged.getOrThrow(), true)
            }
        }
        return Listing(local.getOrThrow())
    }

    fun refresh() {
        browserLoadJob?.cancel()
        browserLoadJob = scope.launch {
            val location = _browser.value
            _browser.update { it.copy(isLoading = true, error = null) }
            try {
                val prefs = preferencesRepository.currentSettings()
                val listing = withContext(Dispatchers.IO) { list(location, prefs) }
                val numeric = prefs.smartNumericSort && prefs.sortField != SortField.SIZE &&
                    withContext(Dispatchers.Default) { FileSorter.hasNumericNamedGroup(listing.items) }
                ensureActive()
                location.activeSmbConfig?.id?.let(onRemoteSuccess)
                _browser.update { current ->
                    val selected = if (current.selectedPaths.isEmpty()) emptySet() else
                        listing.items.mapNotNullTo(mutableSetOf()) { it.path.takeIf(current.selectedPaths::contains) }
                    current.copy(
                        items = listing.items, loadedLocationKey = location.locationKey,
                        selectedPaths = selected, isLoading = false,
                        isRootBrowsing = listing.root, isNumericSortActive = numeric, error = null,
                    )
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                ensureActive()
                location.activeSmbConfig?.id?.let { connId ->
                    if (SmbRepository.isConnectOrUnreachableError(e) || SmbRepository.isStaleTransportError(e)) {
                        onRemoteError(connId)
                    }
                }
                _browser.update { it.copy(
                    isLoading = false, items = emptyList(), selectedPaths = emptySet(),
                    isRootBrowsing = false, isNumericSortActive = false, error = e.message ?: AppStrings.get(R.string.browser_err_read_dir),
                ) }
            }
        }
    }

    fun setBrowserSearchActive(active: Boolean) {
        _browser.update { it.copy(searchActive = active, searchQuery = if (active) it.searchQuery else "") }
    }

    fun setBrowserSearchQuery(query: String) {
        _browser.update { it.copy(searchQuery = query) }
    }

    fun toggleSelection(path: String) {
        _browser.update { state ->
            val next = if (path in state.selectedPaths) state.selectedPaths - path else state.selectedPaths + path
            state.copy(selectedPaths = next)
        }
    }

    fun selectAll() {
        _browser.update { state -> state.copy(selectedPaths = state.items.matchingNames(state.searchQuery).map { it.path }.toSet()) }
    }

    fun clearSelection() {
        _browser.update { it.copy(selectedPaths = emptySet()) }
    }
}
