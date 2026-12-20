package com.origami.files.ui.screens

import com.origami.files.data.AppPreferences
import com.origami.files.data.BannerTone
import com.origami.files.data.PlaybackHistoryStore
import com.origami.files.data.PreferencesRepository
import com.origami.files.data.SortField
import com.origami.files.ui.theme.DashboardCardId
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
    val playbackHistoryCount: StateFlow<Int> = playbackHistoryStore.entryCount
    private val _showAppearanceScreen = MutableStateFlow(false)
    val showAppearanceScreen: StateFlow<Boolean> = _showAppearanceScreen.asStateFlow()

    private val _showAboutScreen = MutableStateFlow(false)
    val showAboutScreen: StateFlow<Boolean> = _showAboutScreen.asStateFlow()

    fun openAppearanceScreen() {
        _showAboutScreen.value = false
        _showAppearanceScreen.value = true
    }

    fun closeAppearanceScreen() { _showAppearanceScreen.value = false }

    fun openAboutScreen() {
        _showAppearanceScreen.value = false
        _showAboutScreen.value = true
    }

    fun closeAboutScreen() { _showAboutScreen.value = false }
    fun moveDashboardCard(id: DashboardCardId, delta: Int) {
        scope.launch {
            val current = preferences.value.dashboardOrder.toMutableList()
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
                if (enabled) "局域网共享已模拟开启（端口 2121）" else "局域网共享已关闭",
                BannerTone.INFO,
            )
        }
    }

    fun toggleGridView() {
        scope.launch {
            preferencesRepository.setGridViewEnabled(!preferences.value.gridViewEnabled)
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

    fun toggleFavorite(path: String) {
        scope.launch { preferencesRepository.toggleFavorite(path) }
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
            showBanner("已清除本地播放历史记录", BannerTone.SUCCESS)
        }
    }
}
