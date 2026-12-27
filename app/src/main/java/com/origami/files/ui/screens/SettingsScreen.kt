package com.origami.files.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.origami.files.BuildConfig
import com.origami.files.R
import com.origami.files.data.AppPreferences
import com.origami.files.data.AppUpdateState
import com.origami.files.data.PlaybackHistoryRetention
import com.origami.files.i18n.AppLanguage
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    preferences: AppPreferences, hasAllFilesAccess: Boolean, updateState: AppUpdateState, playbackHistoryCount: Int,
    currentLanguage: AppLanguage = AppLanguage.SYSTEM, onSelectLanguage: (AppLanguage) -> Unit = {},
    onOpenAppearance: () -> Unit, onTogglePlayerMode: (Boolean) -> Unit = {}, onToggleFilterShortAudio: (Boolean) -> Unit = {},
    onToggleOnlineLyrics: (Boolean) -> Unit = {}, onToggleStrictRubyRomanization: (Boolean) -> Unit = {},
    onOpenLyricTiming: () -> Unit = {}, onOpenVideoScrapeSettings: () -> Unit = {}, onManageMediaFolders: () -> Unit = {},
    onToggleShowHidden: (Boolean) -> Unit, onToggleGridView: () -> Unit, onToggleSmartNumericSort: (Boolean) -> Unit,
    onTogglePlaybackHistory: (Boolean) -> Unit, onSelectPlaybackHistoryRetention: (Int) -> Unit, onClearPlaybackHistory: () -> Unit,
    onToggleRootMode: (Boolean) -> Unit, onAddSmb: () -> Unit, onRequestStoragePermission: () -> Unit,
    onOpenTransfers: () -> Unit, onOpenAbout: () -> Unit, onCheckUpdate: () -> Unit,
    onToggleAutoCheckUpdates: (Boolean) -> Unit = {}, bottomPadding: PaddingValues,
    listState: LazyListState = rememberLazyListState(), modifier: Modifier = Modifier,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    var showRetentionSheet by remember { mutableStateOf(false) }
    var showLanguageSheet by remember { mutableStateOf(false) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    val retention = PlaybackHistoryRetention.fromDays(preferences.playbackHistoryRetentionDays)

    LazyColumn(
        state = listState, modifier = modifier.fillMaxSize().background(currentSurfaceColor(SurfaceLevel.PAGE)),
        contentPadding = PaddingValues(top = AppSpace.space8, bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance),
    ) {
        item(key = "title") {
            Text(stringResource(R.string.nav_settings), style = AppText.LARGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, modifier = Modifier.statusBarsPadding().padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space12))
        }
        item(key = "mode") {
            ListSectionHeader(stringResource(R.string.settings_section_mode), topPadding = AppSpace.space8)
            GroupedListSection {
                PrismSwitchRow(stringResource(R.string.settings_player_mode_title), preferences.playerModeEnabled, onTogglePlayerMode, subtitle = stringResource(if (preferences.playerModeEnabled) R.string.settings_player_mode_sub_on else R.string.settings_player_mode_sub_off), leadingIcon = Icons.Rounded.PlayCircle)
                if (preferences.playerModeEnabled) {
                    ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(stringResource(R.string.settings_media_folders_title), subtitle = stringResource(R.string.settings_media_folders_sub, preferences.mediaLibraryFolders.size), value = stringResource(R.string.player_manage_short), leadingIcon = Icons.Rounded.FolderOpen, leadingPlateColor = AppAccents.blue, showChevron = true, onClick = onManageMediaFolders)
                    ListRowDivider(hasLeadingIcon = true)
                    PrismSwitchRow(stringResource(R.string.settings_filter_short_audio_title), preferences.playerFilterShortAudio, onToggleFilterShortAudio, subtitle = stringResource(R.string.settings_filter_short_audio_sub), leadingIcon = Icons.Rounded.FilterList)
                }
            }
        }
        item(key = "personalization") {
            ListSectionHeader(stringResource(R.string.settings_section_personalization))
            GroupedListSection {
                PrismListRow(
                    stringResource(R.string.settings_appearance_title),
                    subtitle = stringResource(R.string.settings_appearance_subtitle, stringResource(preferences.themeSettings.themeMode.labelRes), stringResource(preferences.themeSettings.colorStyle.labelRes), stringResource(preferences.themeSettings.liquidGlass.labelRes)),
                    leadingIcon = Icons.Rounded.ColorLens, leadingPlateColor = scheme.primary, showChevron = true, onClick = onOpenAppearance,
                )
                ListRowDivider()
                PrismListRow(stringResource(R.string.language_title), subtitle = stringResource(R.string.language_subtitle), value = currentLanguage.nativeName ?: stringResource(R.string.language_follow_system), leadingIcon = Icons.Rounded.Language, leadingPlateColor = AppAccents.indigo, showChevron = true, onClick = { showLanguageSheet = true })
            }
        }
        item(key = "browsing") {
            ListSectionHeader(stringResource(R.string.settings_section_browsing))
            GroupedListSection {
                if (!preferences.playerModeEnabled) {
                    PrismSwitchRow(stringResource(R.string.settings_show_hidden_title), preferences.showHiddenFiles, onToggleShowHidden, subtitle = stringResource(R.string.settings_show_hidden_sub), leadingIcon = Icons.Rounded.VisibilityOff)
                    ListRowDivider(hasLeadingIcon = true)
                    PrismSwitchRow(stringResource(R.string.settings_grid_view_title), preferences.gridViewEnabled, { onToggleGridView() }, subtitle = stringResource(R.string.settings_grid_view_sub), leadingIcon = Icons.Rounded.GridView)
                    ListRowDivider(hasLeadingIcon = true)
                }
                PrismSwitchRow(stringResource(R.string.settings_smart_sort_title), preferences.smartNumericSort, onToggleSmartNumericSort, subtitle = stringResource(R.string.settings_smart_sort_sub), leadingIcon = Icons.Rounded.FormatListNumbered)
                if (!preferences.playerModeEnabled) {
                    ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(stringResource(R.string.settings_transfers_title), subtitle = stringResource(R.string.settings_transfers_sub), leadingIcon = Icons.Rounded.SwapVert, leadingPlateColor = AppAccents.orange, showChevron = true, onClick = onOpenTransfers)
                }
            }
        }
        item(key = "playback") {
            val cfg = preferences.videoScrapeConfig
            val sources = listOfNotNull("TMDB".takeIf { cfg.hasTmdbKey }, "Bangumi".takeIf { cfg.bangumiEnabled }, "TVMaze".takeIf { cfg.tvmazeEnabled }, "NFO".takeIf { cfg.localNfoEnabled })
            ListSectionHeader(stringResource(R.string.settings_section_playback))
            GroupedListSection {
                PrismSwitchRow(stringResource(R.string.settings_history_title), preferences.playbackHistoryEnabled, onTogglePlaybackHistory, subtitle = stringResource(R.string.settings_history_sub), leadingIcon = Icons.Rounded.History)
                ListRowDivider(); PrismSwitchRow(stringResource(R.string.settings_online_lyrics_title), preferences.onlineLyricsEnabled, onToggleOnlineLyrics, subtitle = stringResource(R.string.settings_online_lyrics_sub), leadingIcon = Icons.Rounded.Lyrics)
                ListRowDivider(); PrismSwitchRow(stringResource(R.string.settings_strict_ruby_title), preferences.strictRubyRomanization, onToggleStrictRubyRomanization, subtitle = stringResource(R.string.settings_strict_ruby_sub), leadingIcon = Icons.Rounded.Translate)
                ListRowDivider(); PrismListRow(stringResource(R.string.timing_title), subtitle = stringResource(if (preferences.autoLyricTiming) R.string.timing_settings_sub_on else R.string.timing_settings_sub_off), value = stringResource(if (preferences.autoLyricTiming) R.string.timing_state_on else R.string.timing_state_off), leadingIcon = Icons.Rounded.GraphicEq, leadingPlateColor = AppAccents.teal, showChevron = true, onClick = onOpenLyricTiming)
                ListRowDivider(); PrismListRow(stringResource(R.string.video_scrape_settings_title), subtitle = if (!cfg.enabled) stringResource(R.string.video_scrape_settings_sub_off) else stringResource(R.string.video_scrape_settings_sub_on, sources.joinToString(" / ").ifBlank { "-" }), value = if (cfg.enabled) stringResource(if (cfg.hasTmdbKey) R.string.video_scrape_settings_val_tmdb else R.string.video_scrape_settings_val_free) else null, leadingIcon = Icons.Rounded.AutoAwesome, leadingPlateColor = AppAccents.blue, showChevron = true, onClick = onOpenVideoScrapeSettings)
                ListRowDivider(); PrismListRow(stringResource(R.string.settings_retention_title), subtitle = stringResource(if (preferences.playbackHistoryEnabled) R.string.settings_retention_sub_on else R.string.settings_retention_sub_off), value = stringResource(retention.labelRes), leadingIcon = Icons.Rounded.Schedule, leadingPlateColor = AppAccents.teal, showChevron = true, onClick = { showRetentionSheet = true })
                ListRowDivider(); PrismListRow(stringResource(R.string.settings_clear_history_title), subtitle = if (playbackHistoryCount > 0) stringResource(R.string.settings_clear_history_sub_count, playbackHistoryCount) else stringResource(R.string.settings_clear_history_sub_empty), value = if (playbackHistoryCount > 0) stringResource(R.string.common_clear) else null, leadingIcon = Icons.Rounded.DeleteSweep, leadingPlateColor = if (playbackHistoryCount > 0) AppTheme.status.warning else AppAccents.gray, onClick = { if (playbackHistoryCount > 0) showClearHistoryDialog = true })
            }
        }
        item(key = "storage") {
            ListSectionHeader(stringResource(R.string.settings_section_storage))
            GroupedListSection {
                PrismListRow(stringResource(R.string.settings_all_files_title), subtitle = stringResource(if (hasAllFilesAccess) R.string.settings_all_files_sub_on else R.string.settings_all_files_sub_off), value = stringResource(if (hasAllFilesAccess) R.string.settings_all_files_val_on else R.string.settings_all_files_val_off), leadingIcon = Icons.Rounded.Security, leadingPlateColor = if (hasAllFilesAccess) AppTheme.status.success else AppTheme.status.warning, showChevron = !hasAllFilesAccess, onClick = onRequestStoragePermission)
                if (!preferences.playerModeEnabled) { ListRowDivider(hasLeadingIcon = true); PrismSwitchRow(stringResource(R.string.settings_root_title), preferences.rootModeEnabled, onToggleRootMode, subtitle = stringResource(if (preferences.rootModeEnabled) R.string.settings_root_sub_on else R.string.settings_root_sub_off), leadingIcon = Icons.Rounded.AdminPanelSettings) }
                ListRowDivider(); PrismListRow(stringResource(R.string.settings_remote_title), subtitle = stringResource(R.string.settings_remote_sub, preferences.smbConnections.size), value = stringResource(R.string.common_add), leadingIcon = Icons.Rounded.Dns, leadingPlateColor = AppAccents.blue, showChevron = true, onClick = onAddSmb)
            }
        }
        item(key = "about") {
            val (upSub, upVal, upTint) = when (updateState) {
                AppUpdateState.Idle -> Triple(stringResource(R.string.settings_update_idle), stringResource(R.string.settings_update_val_check), scheme.primary)
                AppUpdateState.Checking -> Triple(stringResource(R.string.settings_update_checking), stringResource(R.string.settings_update_val_checking), scheme.primary)
                is AppUpdateState.UpToDate -> Triple(stringResource(R.string.settings_update_uptodate, updateState.latestTag ?: "v${updateState.currentVersion}"), stringResource(R.string.settings_update_val_latest), scheme.primary)
                is AppUpdateState.NoReleaseYet -> Triple(stringResource(R.string.settings_update_none), stringResource(R.string.settings_update_val_none), scheme.primary)
                is AppUpdateState.UpdateAvailable -> Triple(stringResource(R.string.settings_update_avail, updateState.release.tagName), updateState.release.tagName, AppTheme.status.success)
                is AppUpdateState.Downloading -> Triple(stringResource(R.string.settings_update_downloading, (updateState.progress * 100).toInt()), "${(updateState.progress * 100).toInt()}%", scheme.primary)
                is AppUpdateState.ReadyToInstall -> Triple(stringResource(R.string.settings_update_ready, updateState.release.tagName), stringResource(R.string.settings_update_val_install), AppTheme.status.success)
                is AppUpdateState.Error -> Triple(updateState.message, stringResource(R.string.common_retry), AppTheme.status.warning)
            }
            ListSectionHeader(stringResource(R.string.settings_section_about))
            GroupedListSection {
                PrismListRow(if (preferences.playerModeEnabled) stringResource(R.string.player_app_name) else "Origami Files", subtitle = stringResource(if (preferences.playerModeEnabled) R.string.player_about_tagline else R.string.settings_about_tagline), value = "v${BuildConfig.VERSION_NAME}", leadingIcon = Icons.Rounded.Info, leadingPlateColor = AppAccents.gray, showChevron = true, onClick = onOpenAbout)
                ListRowDivider()
                PrismListRow(stringResource(R.string.settings_update_title), subtitle = upSub, value = upVal, leadingIcon = Icons.Rounded.SystemUpdate, leadingPlateColor = upTint, showChevron = true, onClick = { if (updateState is AppUpdateState.UpdateAvailable || updateState is AppUpdateState.Downloading || updateState is AppUpdateState.ReadyToInstall) onOpenAbout() else onCheckUpdate() })
                ListRowDivider()
                PrismSwitchRow(stringResource(R.string.settings_auto_update_title), preferences.autoCheckUpdates, onToggleAutoCheckUpdates, subtitle = stringResource(R.string.settings_auto_update_sub), leadingIcon = Icons.Rounded.Schedule)
            }
            Spacer(Modifier.height(AppSpace.space16))
        }
    }

    if (showLanguageSheet) OptionPickerSheet(stringResource(R.string.language_title), AppLanguage.entries, currentLanguage, { it.nativeName ?: stringResource(R.string.language_follow_system) }, { if (it == AppLanguage.SYSTEM) stringResource(R.string.language_follow_system_desc) else null }, { showLanguageSheet = false; onSelectLanguage(it) }, { showLanguageSheet = false })
    if (showRetentionSheet) OptionPickerSheet(stringResource(R.string.settings_retention_title), PlaybackHistoryRetention.entries, retention, { stringResource(it.labelRes) }, { if (it == PlaybackHistoryRetention.FOREVER) stringResource(R.string.settings_retention_desc_forever) else stringResource(R.string.settings_retention_desc_days, it.days) }, { onSelectPlaybackHistoryRetention(it.days); showRetentionSheet = false }, { showRetentionSheet = false })
    if (showClearHistoryDialog) ConfirmDeleteDialog(stringResource(R.string.settings_clear_history_title), stringResource(R.string.settings_clear_history_dialog, playbackHistoryCount), stringResource(R.string.common_clear), { showClearHistoryDialog = false; onClearPlaybackHistory() }, { showClearHistoryDialog = false })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> OptionPickerSheet(
    title: String, items: List<T>, selected: T,
    label: @Composable (T) -> String, subtitle: @Composable (T) -> String?, onSelect: (T) -> Unit, onDismiss: () -> Unit,
) = OrigamiBottomSheet(onDismissRequest = onDismiss) {
    Column(Modifier.fillMaxWidth().padding(bottom = AppSpace.space24)) {
        Text(title, style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = AppTheme.colorScheme.onSurface, modifier = Modifier.padding(horizontal = AppTheme.spacing.listInsets.margin, vertical = AppSpace.space12))
        GroupedListSection {
            items.forEachIndexed { idx, item ->
                if (idx > 0) ListRowDivider(hasLeadingIcon = false)
                PrismListRow(label(item), subtitle = subtitle(item), trailing = if (item == selected) ({ Icon(Icons.Rounded.Check, stringResource(R.string.common_selected), tint = AppTheme.colorScheme.primary) }) else null, onClick = { onSelect(item) })
            }
        }
    }
}
