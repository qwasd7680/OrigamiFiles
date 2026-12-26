package com.origami.files.ui.screens

import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import com.origami.files.data.AppPreferences
import com.origami.files.data.BannerTone
import com.origami.files.data.PinnedFolder
import com.origami.files.data.PinnedFolderStore
import com.origami.files.data.PlaybackHistoryStore
import com.origami.files.data.PreferencesRepository
import com.origami.files.data.SortField
import com.origami.files.ui.theme.DashboardCardId
import com.origami.files.ui.theme.PlayerHomeCardId
import com.origami.files.ui.theme.ThemeSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class SettingsController(
    private val scope: CoroutineScope,
    private val preferencesRepository: PreferencesRepository,
    private val preferences: StateFlow<AppPreferences>,
    private val playbackHistoryStore: PlaybackHistoryStore,
    private val refreshBrowser: () -> Unit,
    private val onSortChanged: () -> Unit,
    private val showBanner: (String, BannerTone) -> Unit,
) {
    private val preferenceEdits = Mutex()

    private fun changePreferences(block: suspend (AppPreferences) -> Unit) {
        scope.launch {
            preferenceEdits.withLock { block(preferencesRepository.currentSettings()) }
        }
    }

    val playbackHistoryCount: StateFlow<Int> = playbackHistoryStore.entryCount
    private val _showAppearanceScreen = MutableStateFlow(false)
    val showAppearanceScreen: StateFlow<Boolean> = _showAppearanceScreen.asStateFlow()

    private val _showAboutScreen = MutableStateFlow(false)
    val showAboutScreen: StateFlow<Boolean> = _showAboutScreen.asStateFlow()

    private val _showLyricTimingScreen = MutableStateFlow(false)
    val showLyricTimingScreen: StateFlow<Boolean> = _showLyricTimingScreen.asStateFlow()

    fun openAppearanceScreen() {
        _showAboutScreen.value = false
        _showLyricTimingScreen.value = false
        _showAppearanceScreen.value = true
    }

    fun closeAppearanceScreen() { _showAppearanceScreen.value = false }

    fun openAboutScreen() {
        _showAppearanceScreen.value = false
        _showLyricTimingScreen.value = false
        _showAboutScreen.value = true
    }

    fun closeAboutScreen() { _showAboutScreen.value = false }

    fun openLyricTimingScreen() {
        _showAppearanceScreen.value = false
        _showAboutScreen.value = false
        _showLyricTimingScreen.value = true
    }

    fun closeLyricTimingScreen() { _showLyricTimingScreen.value = false }
    fun moveDashboardCard(id: DashboardCardId, delta: Int) {
        changePreferences { snapshot ->
            val current = snapshot.dashboardOrder.toMutableList()
            val idx = current.indexOf(id)
            val target = (idx + delta).coerceIn(0, current.lastIndex)
            if (idx >= 0 && idx != target) {
                current.removeAt(idx)
                current.add(target, id)
                preferencesRepository.setDashboardOrder(current)
            }
        }
    }

    fun toggleCardVisibility(id: DashboardCardId) {
        scope.launch { preferencesRepository.toggleCardVisibility(id) }
    }

    fun movePlayerHomeCard(id: PlayerHomeCardId, delta: Int) {
        changePreferences { snapshot ->
            val current = snapshot.playerHomeCardOrder.toMutableList()
            val idx = current.indexOf(id)
            val target = (idx + delta).coerceIn(0, current.lastIndex)
            if (idx >= 0 && idx != target) {
                current.removeAt(idx)
                current.add(target, id)
                preferencesRepository.setPlayerHomeCardOrder(current)
            }
        }
    }

    fun togglePlayerHomeCardVisibility(id: PlayerHomeCardId) {
        scope.launch { preferencesRepository.togglePlayerHomeCardVisibility(id) }
    }

    fun updateTheme(transform: (ThemeSettings) -> ThemeSettings) {
        scope.launch { preferencesRepository.updateTheme(transform) }
    }

    fun setShowHiddenFiles(show: Boolean) {
        scope.launch {
            preferencesRepository.setShowHiddenFiles(show)
            refreshBrowser()
        }
    }

    fun setFtpQuickToggle(enabled: Boolean) {
        scope.launch {
            preferencesRepository.setFtpQuickToggle(enabled)
            showBanner(
                AppStrings.get(if (enabled) R.string.banner_lan_on else R.string.banner_lan_off),
                BannerTone.INFO,
            )
        }
    }

    fun toggleGridView() {
        changePreferences { snapshot ->
            preferencesRepository.setGridViewEnabled(!snapshot.gridViewEnabled)
        }
    }

    fun setSort(field: SortField, ascending: Boolean) {
        scope.launch {
            preferencesRepository.setSort(field, ascending)
            onSortChanged()
        }
    }

    fun setSmartNumericSort(enabled: Boolean) {
        scope.launch {
            preferencesRepository.setSmartNumericSort(enabled)
            onSortChanged()
        }
    }

    fun setPlaybackHistoryEnabled(enabled: Boolean) {
        scope.launch { preferencesRepository.setPlaybackHistoryEnabled(enabled) }
    }

    fun setPlaybackHistoryRetentionDays(days: Int) {
        scope.launch {
            preferencesRepository.setPlaybackHistoryRetentionDays(days)
            launch(Dispatchers.IO) {
                playbackHistoryStore.pruneExpired(days)
            }
        }
    }

    fun clearPlaybackHistory() {
        scope.launch(Dispatchers.IO) {
            playbackHistoryStore.clearAll()
            showBanner(AppStrings.get(R.string.banner_history_cleared), BannerTone.SUCCESS)
        }
    }

    fun addPinnedFolder(folder: PinnedFolder) {
        changePreferences { snapshot ->
            val next = PinnedFolderStore.add(snapshot.pinnedFolders, folder)
            if (next != snapshot.pinnedFolders) {
                preferencesRepository.setPinnedFolders(next)
                showBanner(AppStrings.get(R.string.banner_pinned, folder.label), BannerTone.SUCCESS)
            } else {
                showBanner(AppStrings.get(R.string.banner_already_pinned, folder.label), BannerTone.INFO)
            }
        }
    }

    fun togglePinnedFolder(folder: PinnedFolder) {
        changePreferences { snapshot ->
            val wasPinned = PinnedFolderStore.isPinned(snapshot.pinnedFolders, folder.path)
            val next = PinnedFolderStore.toggle(snapshot.pinnedFolders, folder)
            preferencesRepository.setPinnedFolders(next)
            showBanner(
                AppStrings.get(if (wasPinned) R.string.banner_unpinned else R.string.banner_pinned, folder.label),
                BannerTone.INFO,
            )
        }
    }

    fun removePinnedFolder(path: String) {
        changePreferences { snapshot ->
            val next = PinnedFolderStore.remove(snapshot.pinnedFolders, path)
            preferencesRepository.setPinnedFolders(next)
        }
    }

    fun movePinnedFolder(index: Int, delta: Int) {
        changePreferences { snapshot ->
            val next = PinnedFolderStore.move(snapshot.pinnedFolders, index, delta)
            if (next != snapshot.pinnedFolders) {
                preferencesRepository.setPinnedFolders(next)
            }
        }
    }

    fun setPlayerModeEnabled(enabled: Boolean) {
        scope.launch {
            preferencesRepository.setPlayerModeEnabled(enabled)
        }
    }

    fun setPlayerFilterShortAudio(enabled: Boolean) {
        scope.launch {
            preferencesRepository.setPlayerFilterShortAudio(enabled)
        }
    }

    fun setLyricTranslation(language: String) {
        scope.launch { preferencesRepository.setLyricTranslation(language) }
    }

    fun setOnlineLyricsEnabled(enabled: Boolean) {
        scope.launch {
            preferencesRepository.setOnlineLyricsEnabled(enabled)
        }
    }

    fun setStrictRubyRomanization(enabled: Boolean) {
        scope.launch {
            preferencesRepository.setStrictRubyRomanization(enabled)
        }
    }

    fun setAutoLyricTiming(enabled: Boolean) {
        scope.launch {
            preferencesRepository.setAutoLyricTiming(enabled)
        }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        scope.launch {
            preferencesRepository.setAutoCheckUpdates(enabled)
        }
    }

    fun updateVideoScrapeConfig(config: com.origami.files.data.VideoScrapeConfig) {
        scope.launch {
            preferencesRepository.setVideoScrapeConfig(config)
        }
    }

    fun addMediaLibraryFolder(folder: com.origami.files.data.MediaLibraryFolder) {
        changePreferences { snapshot ->
            val next = com.origami.files.data.MediaLibraryFolderStore.addOrUpdate(
                snapshot.mediaLibraryFolders,
                folder,
            )
            preferencesRepository.setMediaLibraryFolders(next)
            showBanner(AppStrings.get(R.string.player_folder_added, folder.label), BannerTone.SUCCESS)
        }
    }

    fun removeMediaLibraryFolder(path: String) {
        changePreferences { snapshot ->
            val next = com.origami.files.data.MediaLibraryFolderStore.remove(
                snapshot.mediaLibraryFolders,
                path,
            )
            preferencesRepository.setMediaLibraryFolders(next)
        }
    }

    fun updateMediaLibraryFolderKind(path: String, kind: com.origami.files.data.MediaFolderKind) {
        changePreferences { snapshot ->
            val next = com.origami.files.data.MediaLibraryFolderStore.updateKind(
                snapshot.mediaLibraryFolders,
                path,
                kind,
            )
            preferencesRepository.setMediaLibraryFolders(next)
        }
    }
}
