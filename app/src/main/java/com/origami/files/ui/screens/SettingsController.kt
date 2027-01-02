package com.origami.files.ui.screens

import com.origami.files.R
import com.origami.files.data.AppPreferences
import com.origami.files.data.BannerTone
import com.origami.files.data.MediaFolderKind
import com.origami.files.data.MediaLibraryFolder
import com.origami.files.data.MediaLibraryFolderStore
import com.origami.files.data.PinnedFolder
import com.origami.files.data.PinnedFolderStore
import com.origami.files.data.PlaybackHistoryStore
import com.origami.files.data.PreferencesRepository
import com.origami.files.data.SortField
import com.origami.files.data.VideoScrapeConfig
import com.origami.files.data.install.InstallMethod
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.theme.DashboardCardId
import com.origami.files.ui.theme.PlayerHomeCardId
import com.origami.files.ui.theme.ThemeSettings
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class SettingsController(
    private val scope: CoroutineScope,
    private val preferencesRepository: PreferencesRepository,
    private val preferences: StateFlow<AppPreferences>,
    private val playbackHistoryStore: PlaybackHistoryStore,
    private val refreshBrowser: () -> Unit,
    private val onSortChanged: () -> Unit,
    private val onFolderRemoved: (undo: () -> Unit) -> Unit,
    private val showBanner: (String, BannerTone) -> Unit,
) {
    private val preferenceEdits = Mutex()

    private fun editPrefs(block: suspend (AppPreferences) -> Unit) = scope.launch {
        preferenceEdits.withLock { block(preferencesRepository.currentSettings()) }
    }

    val playbackHistoryCount: StateFlow<Int> = playbackHistoryStore.entryCount
    private val _showAppearanceScreen = MutableStateFlow(false)
    val showAppearanceScreen: StateFlow<Boolean> = _showAppearanceScreen.asStateFlow()
    private val _showAboutScreen = MutableStateFlow(false)
    val showAboutScreen: StateFlow<Boolean> = _showAboutScreen.asStateFlow()
    private val _showLyricTimingScreen = MutableStateFlow(false)
    val showLyricTimingScreen: StateFlow<Boolean> = _showLyricTimingScreen.asStateFlow()

    private fun openSubPage(appearance: Boolean = false, about: Boolean = false, lyric: Boolean = false) {
        _showAppearanceScreen.value = appearance
        _showAboutScreen.value = about
        _showLyricTimingScreen.value = lyric
    }

    fun openAppearanceScreen() = openSubPage(appearance = true)
    fun closeAppearanceScreen() {
        _showAppearanceScreen.value = false
    }

    fun openAboutScreen() = openSubPage(about = true)
    fun closeAboutScreen() {
        _showAboutScreen.value = false
    }

    fun openLyricTimingScreen() = openSubPage(lyric = true)
    fun closeLyricTimingScreen() {
        _showLyricTimingScreen.value = false
    }

    private fun <T> List<T>.moved(item: T, delta: Int): List<T>? {
        val idx = indexOf(item)
        val target = (idx + delta).coerceIn(0, lastIndex)
        if (idx < 0 || idx == target) return null
        return toMutableList().apply {
            removeAt(idx)
            add(target, item)
        }
    }

    fun moveDashboardCard(id: DashboardCardId, delta: Int) = editPrefs { s ->
        s.dashboardOrder.moved(id, delta)?.let { preferencesRepository.setDashboardOrder(it) }
    }

    fun toggleCardVisibility(id: DashboardCardId) = scope.launch {
        preferencesRepository.toggleCardVisibility(id)
    }

    fun movePlayerHomeCard(id: PlayerHomeCardId, delta: Int) = editPrefs { s ->
        s.playerHomeCardOrder.moved(id, delta)?.let { preferencesRepository.setPlayerHomeCardOrder(it) }
    }

    fun togglePlayerHomeCardVisibility(id: PlayerHomeCardId) = scope.launch {
        preferencesRepository.togglePlayerHomeCardVisibility(id)
    }

    fun updateTheme(transform: (ThemeSettings) -> ThemeSettings) = scope.launch {
        preferencesRepository.updateTheme(transform)
    }

    fun setShowHiddenFiles(show: Boolean) = scope.launch {
        preferencesRepository.setShowHiddenFiles(show)
        refreshBrowser()
    }

    fun setInstallMethod(method: InstallMethod) = scope.launch {
        preferencesRepository.setInstallMethod(method)
    }

    fun setFtpQuickToggle(enabled: Boolean) = scope.launch {
        preferencesRepository.setFtpQuickToggle(enabled)
        showBanner(
            AppStrings.get(if (enabled) R.string.banner_lan_on else R.string.banner_lan_off),
            BannerTone.INFO,
        )
    }

    fun toggleGridView() = editPrefs {
        preferencesRepository.setGridViewEnabled(!it.gridViewEnabled)
    }

    fun setSort(field: SortField, ascending: Boolean) = scope.launch {
        preferencesRepository.setSort(field, ascending)
        onSortChanged()
    }

    fun setSmartNumericSort(enabled: Boolean) = scope.launch {
        preferencesRepository.setSmartNumericSort(enabled)
        onSortChanged()
    }

    fun setPlaybackHistoryEnabled(enabled: Boolean) = scope.launch {
        preferencesRepository.setPlaybackHistoryEnabled(enabled)
    }

    fun setPlaybackHistoryRetentionDays(days: Int) = scope.launch {
        preferencesRepository.setPlaybackHistoryRetentionDays(days)
        launch(Dispatchers.IO) { playbackHistoryStore.pruneExpired(days) }
    }

    fun clearPlaybackHistory() = scope.launch(Dispatchers.IO) {
        playbackHistoryStore.clearAll()
        showBanner(AppStrings.get(R.string.banner_history_cleared), BannerTone.SUCCESS)
    }

    fun addPinnedFolder(folder: PinnedFolder) = editPrefs { s ->
        val next = PinnedFolderStore.add(s.pinnedFolders, folder)
        if (next != s.pinnedFolders) {
            preferencesRepository.setPinnedFolders(next)
            showBanner(AppStrings.get(R.string.banner_pinned, folder.label), BannerTone.SUCCESS)
        } else {
            showBanner(AppStrings.get(R.string.banner_already_pinned, folder.label), BannerTone.INFO)
        }
    }

    fun togglePinnedFolder(folder: PinnedFolder) = editPrefs { s ->
        val wasPinned = PinnedFolderStore.isPinned(s.pinnedFolders, folder.path)
        preferencesRepository.setPinnedFolders(PinnedFolderStore.toggle(s.pinnedFolders, folder))
        showBanner(
            AppStrings.get(if (wasPinned) R.string.banner_unpinned else R.string.banner_pinned, folder.label),
            BannerTone.INFO,
        )
    }

    fun removePinnedFolder(path: String) = editPrefs {
        preferencesRepository.setPinnedFolders(PinnedFolderStore.remove(it.pinnedFolders, path))
    }

    fun movePinnedFolder(index: Int, delta: Int) = editPrefs { s ->
        val next = PinnedFolderStore.move(s.pinnedFolders, index, delta)
        if (next != s.pinnedFolders) preferencesRepository.setPinnedFolders(next)
    }

    fun setPlayerModeEnabled(enabled: Boolean) = scope.launch {
        preferencesRepository.setPlayerModeEnabled(enabled)
    }

    fun setPlayerFilterShortAudio(enabled: Boolean) = scope.launch {
        preferencesRepository.setPlayerFilterShortAudio(enabled)
    }

    fun setLyricTranslation(language: String) = scope.launch {
        preferencesRepository.setLyricTranslation(language)
    }

    fun setOnlineLyricsEnabled(enabled: Boolean) = scope.launch {
        preferencesRepository.setOnlineLyricsEnabled(enabled)
    }

    fun setStrictRubyRomanization(enabled: Boolean) = scope.launch {
        preferencesRepository.setStrictRubyRomanization(enabled)
    }

    fun setAutoLyricTiming(enabled: Boolean) = scope.launch {
        preferencesRepository.setAutoLyricTiming(enabled)
    }

    fun setAutoCheckUpdates(enabled: Boolean) = scope.launch {
        preferencesRepository.setAutoCheckUpdates(enabled)
    }

    fun setVideoScrapeExcluded(groupKey: String, excluded: Boolean) = scope.launch {
        try {
            preferencesRepository.setVideoScrapeExcluded(groupKey, excluded)
        } catch (_: IOException) {
            showBanner(AppStrings.get(R.string.video_scrape_preference_error), BannerTone.ERROR)
        }
    }

    fun updateVideoScrapeConfig(config: VideoScrapeConfig) = scope.launch {
        preferencesRepository.setVideoScrapeConfig(config)
    }

    fun addMediaLibraryFolder(folder: MediaLibraryFolder) = editPrefs {
        preferencesRepository.setMediaLibraryFolders(
            MediaLibraryFolderStore.addOrUpdate(it.mediaLibraryFolders, folder),
        )
        showBanner(AppStrings.get(R.string.player_folder_added, folder.label), BannerTone.SUCCESS)
    }

    fun removeMediaLibraryFolder(path: String) = editPrefs { prefs ->
        val key = MediaLibraryFolderStore.normalizeKey(path)
        val folders = prefs.mediaLibraryFolders
        val index = folders.indexOfFirst { MediaLibraryFolderStore.normalizeKey(it.path) == key }
        if (index < 0) return@editPrefs
        val removed = folders[index]
        preferencesRepository.setMediaLibraryFolders(MediaLibraryFolderStore.remove(folders, path))
        onFolderRemoved {
            editPrefs restore@{ current ->
                val remaining = current.mediaLibraryFolders
                if (remaining.any { MediaLibraryFolderStore.normalizeKey(it.path) == key }) return@restore
                if (removed.isRemote && current.smbConnections.none { it.id == removed.connectionId }) {
                    showBanner(AppStrings.get(R.string.err_remote_config_missing), BannerTone.WARNING)
                    return@restore
                }
                preferencesRepository.setMediaLibraryFolders(
                    remaining.toMutableList().apply { add(index.coerceAtMost(size), removed) },
                )
                showBanner(AppStrings.get(R.string.player_folder_added, removed.label), BannerTone.SUCCESS)
            }
        }
    }

    fun updateMediaLibraryFolderKind(path: String, kind: MediaFolderKind) = editPrefs {
        preferencesRepository.setMediaLibraryFolders(
            MediaLibraryFolderStore.updateKind(it.mediaLibraryFolders, path, kind),
        )
    }
}
