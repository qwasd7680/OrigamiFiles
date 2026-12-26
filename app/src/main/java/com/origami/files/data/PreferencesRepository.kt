package com.origami.files.data

import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.origami.files.ui.theme.AppFontFamily
import com.origami.files.ui.theme.ColorStyle
import com.origami.files.ui.theme.DashboardCardId
import com.origami.files.ui.theme.DefaultDashboardCardOrder
import com.origami.files.ui.theme.DefaultPlayerHomeCardOrder
import com.origami.files.ui.theme.LiquidGlassMode
import com.origami.files.ui.theme.ListIconStyle
import com.origami.files.ui.theme.NavBarStyle
import com.origami.files.ui.theme.PlayerHomeCardId
import com.origami.files.ui.theme.TabAnimation
import com.origami.files.ui.theme.ThemeMode
import com.origami.files.ui.theme.ThemeSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "origami_prefs")

data class AppPreferences(
    val themeSettings: ThemeSettings = ThemeSettings(),
    val showHiddenFiles: Boolean = false,
    val gridViewEnabled: Boolean = false,
    val sortField: SortField = SortField.NAME,
    val sortAscending: Boolean = true,
    val smartNumericSort: Boolean = true,
    val dashboardOrder: List<DashboardCardId> = DefaultDashboardCardOrder,
    val hiddenCards: Set<DashboardCardId> = emptySet(),
    val ftpQuickToggle: Boolean = false,
    val rootModeEnabled: Boolean = false,
    val playbackHistoryEnabled: Boolean = true,
    val playbackHistoryRetentionDays: Int = PlaybackHistoryRetention.DAYS_30.days,
    val pinnedFolders: List<PinnedFolder> = emptyList(),
    val playerModeEnabled: Boolean = false,
    val playerFilterShortAudio: Boolean = true,
    val onlineLyricsEnabled: Boolean = true,
    val strictRubyRomanization: Boolean = true,
    val autoLyricTiming: Boolean = false,
    val autoCheckUpdates: Boolean = true,
    val lyricTranslation: String = "auto",
    val videoScrapeConfig: VideoScrapeConfig = VideoScrapeConfig(),
    val mediaLibraryFolders: List<MediaLibraryFolder> = emptyList(),
    val playerHomeCardOrder: List<PlayerHomeCardId> = DefaultPlayerHomeCardOrder,
    val playerHiddenCards: Set<PlayerHomeCardId> = emptySet(),
    val connectionStorageError: Boolean = false,
    val smbConnections: List<SmbConnectionConfig> = emptyList(),
)

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val PURE_BLACK = booleanPreferencesKey("pure_black")
        val SEED_COLOR = longPreferencesKey("seed_color_argb")
        val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        val COLOR_STYLE = stringPreferencesKey("color_style")
        val NAV_BAR_STYLE = stringPreferencesKey("nav_bar_style")
        val TAB_ANIMATION = stringPreferencesKey("tab_animation")
        val LIQUID_GLASS = stringPreferencesKey("liquid_glass")
        val LIST_ICON_STYLE = stringPreferencesKey("list_icon_style")
        val FILLED_PREFIX_ICONS = booleanPreferencesKey("filled_prefix_icons")
        val FONT_FAMILY = stringPreferencesKey("font_family")
        val TEXT_SCALE = floatPreferencesKey("text_scale")

        val SHOW_HIDDEN = booleanPreferencesKey("show_hidden")
        val GRID_VIEW = booleanPreferencesKey("grid_view")
        val SORT_FIELD = stringPreferencesKey("sort_field")
        val SORT_ASC = booleanPreferencesKey("sort_asc")
        val SMART_NUMERIC_SORT = booleanPreferencesKey("smart_numeric_sort")
        val DASHBOARD_ORDER = stringPreferencesKey("dashboard_order")
        val HIDDEN_CARDS = stringSetPreferencesKey("hidden_cards")
        val FTP_TOGGLE = booleanPreferencesKey("ftp_toggle")
        val ROOT_MODE = booleanPreferencesKey("root_mode_enabled")
        val PLAYBACK_HISTORY_ENABLED = booleanPreferencesKey("playback_history_enabled")
        val PLAYBACK_HISTORY_RETENTION_DAYS = intPreferencesKey("playback_history_retention_days")
        val PINNED_FOLDERS = stringPreferencesKey("pinned_folders_tsv")
        val PLAYER_MODE = booleanPreferencesKey("player_mode_enabled")
        val PLAYER_FILTER_SHORT_AUDIO = booleanPreferencesKey("player_filter_short_audio")
        val LYRIC_TRANSLATION = stringPreferencesKey("lyric_translation")
        val ONLINE_LYRICS_ENABLED = booleanPreferencesKey("online_lyrics_enabled")
        val STRICT_RUBY_ROMANIZATION = booleanPreferencesKey("strict_ruby_romanization")
        val AUTO_LYRIC_TIMING = booleanPreferencesKey("auto_lyric_timing")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val VIDEO_SCRAPE_ENABLED = booleanPreferencesKey("video_scrape_enabled")
        val TMDB_API_KEY = stringPreferencesKey("tmdb_api_key")
        val TMDB_API_BASE_URL = stringPreferencesKey("tmdb_api_base_url")
        val TMDB_IMAGE_BASE_URL = stringPreferencesKey("tmdb_image_base_url")
        val VIDEO_SCRAPE_BANGUMI = booleanPreferencesKey("video_scrape_bangumi")
        val VIDEO_SCRAPE_TVMAZE = booleanPreferencesKey("video_scrape_tvmaze")
        val VIDEO_SCRAPE_LOCAL_NFO = booleanPreferencesKey("video_scrape_local_nfo")
        val VIDEO_SCRAPE_LANGUAGE = stringPreferencesKey("video_scrape_language")
        val MEDIA_LIBRARY_FOLDERS = stringPreferencesKey("media_library_folders_tsv")
        val PLAYER_HOME_ORDER = stringPreferencesKey("player_home_order")
        val PLAYER_HIDDEN_CARDS = stringSetPreferencesKey("player_hidden_cards")
        val SMB_CONNECTIONS = stringPreferencesKey("smb_connections_json")
    }

    private val settings = context.dataStore.data.map { prefs ->
        val useDynamic = prefs[Keys.USE_DYNAMIC_COLOR] ?: true
        val seedColor = if (useDynamic) null else prefs[Keys.SEED_COLOR]
        val theme = ThemeSettings(
            themeMode = prefs[Keys.THEME_MODE].toEnumOrDefault(ThemeMode.SYSTEM),
            pureBlack = prefs[Keys.PURE_BLACK] ?: false,
            seedColorArgb = seedColor,
            colorStyle = prefs[Keys.COLOR_STYLE].toEnumOrDefault(ColorStyle.VIVID),
            navBarStyle = prefs[Keys.NAV_BAR_STYLE].toEnumOrDefault(NavBarStyle.FLOATING),
            tabAnimation = prefs[Keys.TAB_ANIMATION].toEnumOrDefault(TabAnimation.SLIDE),
            liquidGlass = prefs[Keys.LIQUID_GLASS].toEnumOrDefault(LiquidGlassMode.STANDARD),
            listIconStyle = prefs.resolveListIconStyle(),
            fontFamily = prefs[Keys.FONT_FAMILY].toEnumOrDefault(AppFontFamily.SYSTEM),
            textScale = (prefs[Keys.TEXT_SCALE] ?: 1.0f).coerceIn(0.8f, 1.4f),
        )
        val rawOrder = prefs[Keys.DASHBOARD_ORDER]
            ?.split(",")
            ?.mapNotNull { name -> DashboardCardId.entries.firstOrNull { it.name == name } }
            ?.takeIf { it.isNotEmpty() }
            ?: DefaultDashboardCardOrder
        val missing = DefaultDashboardCardOrder.filterNot { it in rawOrder }
        val hiddenCards = prefs[Keys.HIDDEN_CARDS]
            ?.mapNotNull { name -> DashboardCardId.entries.firstOrNull { it.name == name } }
            ?.toSet()
            ?: emptySet()
        val rawPlayerOrder = prefs[Keys.PLAYER_HOME_ORDER]
            ?.split(",")
            ?.mapNotNull { name -> PlayerHomeCardId.entries.firstOrNull { it.name == name } }
            ?.takeIf { it.isNotEmpty() }
            ?: DefaultPlayerHomeCardOrder
        val missingPlayer = DefaultPlayerHomeCardOrder.filterNot { it in rawPlayerOrder }
        val playerHiddenCards = prefs[Keys.PLAYER_HIDDEN_CARDS]
            ?.mapNotNull { name -> PlayerHomeCardId.entries.firstOrNull { it.name == name } }
            ?.toSet()
            ?: emptySet()

        AppPreferences(
            themeSettings = theme,
            showHiddenFiles = prefs[Keys.SHOW_HIDDEN] ?: false,
            gridViewEnabled = prefs[Keys.GRID_VIEW] ?: false,
            sortField = prefs[Keys.SORT_FIELD].toEnumOrDefault(SortField.NAME),
            sortAscending = prefs[Keys.SORT_ASC] ?: true,
            smartNumericSort = prefs[Keys.SMART_NUMERIC_SORT] ?: true,
            dashboardOrder = rawOrder + missing,
            hiddenCards = hiddenCards,
            ftpQuickToggle = prefs[Keys.FTP_TOGGLE] ?: false,
            rootModeEnabled = prefs[Keys.ROOT_MODE] ?: false,
            playbackHistoryEnabled = prefs[Keys.PLAYBACK_HISTORY_ENABLED] ?: true,
            playbackHistoryRetentionDays = prefs[Keys.PLAYBACK_HISTORY_RETENTION_DAYS] ?: PlaybackHistoryRetention.DAYS_30.days,
            pinnedFolders = PinnedFolderStore.decode(prefs[Keys.PINNED_FOLDERS]),
            playerModeEnabled = prefs[Keys.PLAYER_MODE] ?: false,
            playerFilterShortAudio = prefs[Keys.PLAYER_FILTER_SHORT_AUDIO] ?: true,
            lyricTranslation = prefs[Keys.LYRIC_TRANSLATION] ?: "auto",
            onlineLyricsEnabled = prefs[Keys.ONLINE_LYRICS_ENABLED] ?: true,
            strictRubyRomanization = prefs[Keys.STRICT_RUBY_ROMANIZATION] ?: true,
            autoLyricTiming = prefs[Keys.AUTO_LYRIC_TIMING]
                ?: context.getSharedPreferences("lyric_timing", Context.MODE_PRIVATE).getBoolean("auto", false),
            autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
            videoScrapeConfig = VideoScrapeConfig(
                enabled = prefs[Keys.VIDEO_SCRAPE_ENABLED] ?: true,
                tmdbApiKey = prefs[Keys.TMDB_API_KEY].orEmpty(),
                tmdbApiBaseUrl = prefs[Keys.TMDB_API_BASE_URL].orEmpty(),
                tmdbImageBaseUrl = prefs[Keys.TMDB_IMAGE_BASE_URL].orEmpty(),
                bangumiEnabled = prefs[Keys.VIDEO_SCRAPE_BANGUMI] ?: true,
                tvmazeEnabled = prefs[Keys.VIDEO_SCRAPE_TVMAZE] ?: true,
                localNfoEnabled = prefs[Keys.VIDEO_SCRAPE_LOCAL_NFO] ?: true,
                language = prefs[Keys.VIDEO_SCRAPE_LANGUAGE] ?: "auto",
            ),
            mediaLibraryFolders = MediaLibraryFolderStore.decode(prefs[Keys.MEDIA_LIBRARY_FOLDERS]),
            playerHomeCardOrder = rawPlayerOrder + missingPlayer,
            playerHiddenCards = playerHiddenCards,
        )
    }

    suspend fun currentSettings(): AppPreferences = settings.first()

    suspend fun updateTheme(transform: (ThemeSettings) -> ThemeSettings) {
        context.dataStore.edit { prefs ->
            val currentDynamic = prefs[Keys.USE_DYNAMIC_COLOR] ?: true
            val current = ThemeSettings(
                themeMode = prefs[Keys.THEME_MODE].toEnumOrDefault(ThemeMode.SYSTEM),
                pureBlack = prefs[Keys.PURE_BLACK] ?: false,
                seedColorArgb = if (currentDynamic) null else prefs[Keys.SEED_COLOR],
                colorStyle = prefs[Keys.COLOR_STYLE].toEnumOrDefault(ColorStyle.VIVID),
                navBarStyle = prefs[Keys.NAV_BAR_STYLE].toEnumOrDefault(NavBarStyle.FLOATING),
                tabAnimation = prefs[Keys.TAB_ANIMATION].toEnumOrDefault(TabAnimation.SLIDE),
                liquidGlass = prefs[Keys.LIQUID_GLASS].toEnumOrDefault(LiquidGlassMode.STANDARD),
                listIconStyle = prefs.resolveListIconStyle(),
                fontFamily = prefs[Keys.FONT_FAMILY].toEnumOrDefault(AppFontFamily.SYSTEM),
                textScale = prefs[Keys.TEXT_SCALE] ?: 1.0f,
            )
            val next = transform(current)
            prefs[Keys.THEME_MODE] = next.themeMode.name
            prefs[Keys.PURE_BLACK] = next.pureBlack
            if (next.seedColorArgb == null) {
                prefs[Keys.USE_DYNAMIC_COLOR] = true
            } else {
                prefs[Keys.USE_DYNAMIC_COLOR] = false
                prefs[Keys.SEED_COLOR] = next.seedColorArgb
            }
            prefs[Keys.COLOR_STYLE] = next.colorStyle.name
            prefs[Keys.NAV_BAR_STYLE] = next.navBarStyle.name
            prefs[Keys.TAB_ANIMATION] = next.tabAnimation.name
            prefs[Keys.LIQUID_GLASS] = next.liquidGlass.name
            prefs[Keys.LIST_ICON_STYLE] = next.listIconStyle.name
            prefs[Keys.FILLED_PREFIX_ICONS] = next.listIconStyle != ListIconStyle.LINEAR
            prefs[Keys.FONT_FAMILY] = next.fontFamily.name
            prefs[Keys.TEXT_SCALE] = next.textScale.coerceIn(0.8f, 1.4f)
        }
    }

    suspend fun setShowHiddenFiles(show: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_HIDDEN] = show }
    }

    suspend fun setGridViewEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.GRID_VIEW] = enabled }
    }

    suspend fun setSort(field: SortField, ascending: Boolean) {
        context.dataStore.edit {
            it[Keys.SORT_FIELD] = field.name
            it[Keys.SORT_ASC] = ascending
        }
    }

    suspend fun setSmartNumericSort(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SMART_NUMERIC_SORT] = enabled }
    }

    suspend fun setDashboardOrder(order: List<DashboardCardId>) {
        context.dataStore.edit { it[Keys.DASHBOARD_ORDER] = order.joinToString(",") { c -> c.name } }
    }

    suspend fun toggleCardVisibility(id: DashboardCardId) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.HIDDEN_CARDS]?.toMutableSet() ?: mutableSetOf()
            if (id.name in current) current.remove(id.name) else current.add(id.name)
            prefs[Keys.HIDDEN_CARDS] = current
        }
    }

    suspend fun setFtpQuickToggle(enabled: Boolean) {
        context.dataStore.edit { it[Keys.FTP_TOGGLE] = enabled }
    }

    suspend fun setRootModeEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ROOT_MODE] = enabled }
    }

    suspend fun setPlaybackHistoryEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PLAYBACK_HISTORY_ENABLED] = enabled }
    }

    suspend fun setPlaybackHistoryRetentionDays(days: Int) {
        context.dataStore.edit { it[Keys.PLAYBACK_HISTORY_RETENTION_DAYS] = days }
    }

    suspend fun setPinnedFolders(folders: List<PinnedFolder>) {
        context.dataStore.edit { it[Keys.PINNED_FOLDERS] = PinnedFolderStore.encode(folders) }
    }

    suspend fun setPlayerModeEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PLAYER_MODE] = enabled }
    }

    suspend fun setPlayerFilterShortAudio(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PLAYER_FILTER_SHORT_AUDIO] = enabled }
    }

    suspend fun setLyricTranslation(language: String) {
        context.dataStore.edit { it[Keys.LYRIC_TRANSLATION] = language }
    }

    suspend fun setOnlineLyricsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ONLINE_LYRICS_ENABLED] = enabled }
    }

    suspend fun setStrictRubyRomanization(enabled: Boolean) {
        context.dataStore.edit { it[Keys.STRICT_RUBY_ROMANIZATION] = enabled }
    }

    suspend fun setAutoLyricTiming(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_LYRIC_TIMING] = enabled }
        context.getSharedPreferences("lyric_timing", Context.MODE_PRIVATE)
            .edit().putBoolean("auto", enabled).apply()
    }

    suspend fun setAutoCheckUpdates(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_CHECK_UPDATES] = enabled }
    }

    suspend fun setVideoScrapeConfig(config: VideoScrapeConfig) {
        context.dataStore.edit {
            it[Keys.VIDEO_SCRAPE_ENABLED] = config.enabled
            it[Keys.TMDB_API_KEY] = config.tmdbApiKey.trim()
            it[Keys.TMDB_API_BASE_URL] = config.tmdbApiBaseUrl.trim()
            it[Keys.TMDB_IMAGE_BASE_URL] = config.tmdbImageBaseUrl.trim()
            it[Keys.VIDEO_SCRAPE_BANGUMI] = config.bangumiEnabled
            it[Keys.VIDEO_SCRAPE_TVMAZE] = config.tvmazeEnabled
            it[Keys.VIDEO_SCRAPE_LOCAL_NFO] = config.localNfoEnabled
            it[Keys.VIDEO_SCRAPE_LANGUAGE] = config.language.trim().ifBlank { "auto" }
        }
    }

    suspend fun setMediaLibraryFolders(folders: List<MediaLibraryFolder>) {
        context.dataStore.edit { it[Keys.MEDIA_LIBRARY_FOLDERS] = MediaLibraryFolderStore.encode(folders) }
    }

    suspend fun setPlayerHomeCardOrder(order: List<PlayerHomeCardId>) {
        context.dataStore.edit { it[Keys.PLAYER_HOME_ORDER] = order.joinToString(",") { c -> c.name } }
    }

    suspend fun togglePlayerHomeCardVisibility(id: PlayerHomeCardId) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.PLAYER_HIDDEN_CARDS]?.toMutableSet() ?: mutableSetOf()
            if (id.name in current) current.remove(id.name) else current.add(id.name)
            prefs[Keys.PLAYER_HIDDEN_CARDS] = current
        }
    }

    private val vault = ConnectionVault(context.noBackupFilesDir)
    private val migrationMutex = Mutex()
    private var migrated = false

    private suspend fun migrateConnectionsLocked() {
        if (migrated) return
        context.dataStore.edit { prefs ->
            prefs[Keys.SMB_CONNECTIONS]?.let {
                vault.migrate(it)
                prefs.remove(Keys.SMB_CONNECTIONS)
            }
        }
        migrated = true
    }

    private val reloadVault = MutableStateFlow(0)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val connections = reloadVault.flatMapLatest {
        vault.connections()
            .onStart { migrationMutex.withLock { migrateConnectionsLocked() } }
            .map { Result.success(it) }
            .catch { emit(Result.failure(it)) }
    }

    fun retryConnections() = reloadVault.update { it + 1 }

    suspend fun resetConnections() = migrationMutex.withLock {
        vault.reset()
        context.dataStore.edit { it.remove(Keys.SMB_CONNECTIONS) }
        migrated = true
        retryConnections()
    }

    val preferencesFlow: Flow<AppPreferences> = settings.combine(connections) { app, result ->
        app.copy(smbConnections = result.getOrNull().orEmpty(), connectionStorageError = result.isFailure)
    }

    suspend fun updateConnections(transform: (List<SmbConnectionConfig>) -> List<SmbConnectionConfig>) {
        migrationMutex.withLock {
            migrateConnectionsLocked()
            vault.update(transform)
        }
    }

    private fun Preferences.resolveListIconStyle(): ListIconStyle {
        val raw = this[Keys.LIST_ICON_STYLE]
        if (raw != null) {
            return ListIconStyle.entries.firstOrNull { it.name == raw } ?: ListIconStyle.SOLID
        }
        return if (this[Keys.FILLED_PREFIX_ICONS] == false) ListIconStyle.LINEAR else ListIconStyle.SOLID
    }

    private inline fun <reified T : Enum<T>> String?.toEnumOrDefault(default: T): T {
        if (this == null) return default
        return enumValues<T>().firstOrNull { it.name == this } ?: default
    }
}
