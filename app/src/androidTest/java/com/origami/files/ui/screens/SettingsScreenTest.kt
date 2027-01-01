package com.origami.files.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.AppCacheCleaner
import com.origami.files.data.AppPreferences
import com.origami.files.data.AppUpdateState
import com.origami.files.data.PlaybackHistoryRetention
import com.origami.files.data.PreviewCache
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsScreenTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val cache = TemporaryFolder(context.cacheDir)
    private var prefs by mutableStateOf(AppPreferences())
    private var page by mutableStateOf(SettingsSubPage.NONE)
    private var opened = ""
    private var cleared = false

    private fun start() {
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                val scope = rememberCoroutineScope()
                val cleanup = remember {
                    val previews = PreviewCache(File(cache.root, "remote_preview"))
                    CacheCleanupController(scope, AppCacheCleaner(cache.root, previews)) { _, _ -> }
                }
                key(page) {
                    SettingsScreen(
                        preferences = prefs,
                        cacheCleanup = cleanup,
                        hasAllFilesAccess = true,
                        updateState = AppUpdateState.Idle,
                        playbackHistoryCount = 4,
                        onOpenAppearance = { opened = "appearance" },
                        onTogglePlayerMode = { prefs = prefs.copy(playerModeEnabled = it) },
                        onManageMediaFolders = { opened = "folders" },
                        onToggleShowHidden = { prefs = prefs.copy(showHiddenFiles = it) },
                        onToggleGridView = {},
                        onToggleSmartNumericSort = {},
                        onTogglePlaybackHistory = {},
                        onSelectPlaybackHistoryRetention = { prefs = prefs.copy(playbackHistoryRetentionDays = it) },
                        onClearPlaybackHistory = { cleared = true },
                        onToggleRootMode = {},
                        onSelectInstallMethod = { prefs = prefs.copy(installMethod = it) },
                        onAddSmb = { opened = "remote" },
                        onRequestStoragePermission = {},
                        onOpenTransfers = { opened = "transfers" },
                        onOpenAbout = { opened = "about" },
                        onOpenVideoScrapeSettings = { opened = "scraping" },
                        bottomPadding = PaddingValues(0.dp),
                        page = page,
                        onNavigate = { page = it },
                    )
                }
            }
        }
    }

    private fun label(id: Int) = context.getString(id)
    private fun tap(id: Int) {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(label(id)))
        compose.onNodeWithText(label(id)).assertIsDisplayed().performClick()
    }

    @Test fun fileOptionsAreGroupedAndModeChangesKeepTheRightActions() {
        start()
        compose.onNodeWithText(label(R.string.settings_show_hidden_title)).assertDoesNotExist()
        tap(R.string.settings_files_access)
        tap(R.string.settings_show_hidden_title)
        compose.onNodeWithText(label(R.string.settings_show_hidden_title)).assertIsOn()
        compose.onNodeWithContentDescription(label(R.string.common_back)).performClick()
        tap(R.string.settings_transfers_title)
        compose.runOnIdle { assertEquals("transfers", opened) }
        val player = hasText(label(R.string.settings_player_mode_title)) or
            hasText(label(R.string.settings_mode_player_short))
        compose.onNode(player).performClick().assertIsSelected()
        compose.onNodeWithText(label(R.string.settings_transfers_title)).assertDoesNotExist()
        tap(R.string.settings_library_access)
        compose.onNodeWithText(label(R.string.settings_root_title)).assertDoesNotExist()
        tap(R.string.settings_media_folders_title)
        compose.runOnIdle { assertEquals("folders", opened) }
    }

    @Test fun installerPickerOffersBothProvidersWithoutRequestingPermissionOnOpen() {
        start()
        tap(R.string.settings_files_access)
        tap(R.string.installer_method)
        compose.onNodeWithText(label(R.string.installer_shizuku)).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.installer_dhizuku)).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.installer_root)).assertIsDisplayed()
        compose.onNode(hasText(label(R.string.installer_system)) and hasAnyAncestor(isDialog())).performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    @Test fun playbackSettingsKeepHistoryConfirmationAndVideoActions() {
        start()
        tap(R.string.settings_playback_lyrics)
        tap(R.string.settings_retention_title)
        compose.onNodeWithText(label(PlaybackHistoryRetention.DAYS_7.labelRes)).performClick()
        compose.runOnIdle { assertEquals(7, prefs.playbackHistoryRetentionDays) }
        tap(R.string.video_scrape_settings_title)
        compose.runOnIdle { assertEquals("scraping", opened) }
        tap(R.string.settings_clear_history_title)
        compose.onNode(isDialog()).assertExists()
        compose.runOnIdle { assertTrue(!cleared) }
        compose.onNode(hasText(label(R.string.common_clear)) and hasAnyAncestor(isDialog()))
            .performClick()
        compose.runOnIdle { assertTrue(cleared) }
    }

    @Test fun cacheCleanupHonorsCancellationAndSelectionInBothSettingsLocations() {
        fun entry(path: String) = File(cache.root, path).apply {
            parentFile!!.mkdirs()
            writeText("test")
        }
        val token = "e".repeat(32)
        val preview = entry("remote_preview/$token/entry.txt")
        val icon = entry("video_artwork/$token.img")
        val lyrics = entry("online_lyrics/$token.json")
        val pending = entry("updates/app.apk.part")
        fun awaitText(id: Int) {
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText(label(id)).fetchSemanticsNodes().isNotEmpty()
            }
        }
        fun clear(bytes: Int) = compose.onNodeWithText(context.getString(R.string.cache_confirm, "$bytes B"))
        start()
        tap(R.string.cache_cleanup)
        awaitText(R.string.cache_previews)
        compose.onNodeWithText(label(R.string.cache_lyrics)).assertIsOff()
        compose.onNodeWithText(label(R.string.common_cancel)).performClick()
        assertTrue(preview.exists() && icon.exists() && lyrics.exists())
        tap(R.string.settings_files_access)
        tap(R.string.cache_cleanup)
        awaitText(R.string.cache_images)
        compose.onNodeWithText(label(R.string.cache_images)).assertIsOn().performClick()
        clear(4).performClick()
        compose.waitUntil(10_000) { !preview.exists() }
        assertTrue(icon.exists() && lyrics.exists() && pending.exists())
        compose.waitUntil(10_000) { compose.onAllNodesWithText("8 B").fetchSemanticsNodes().isNotEmpty() }
        tap(R.string.cache_cleanup)
        awaitText(R.string.cache_lyrics)
        compose.onNodeWithText(label(R.string.cache_images)).performClick()
        clear(0).assertIsNotEnabled()
        compose.onNodeWithText(label(R.string.cache_lyrics)).performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.cache_images)).performClick()
        clear(8).performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("0 B").fetchSemanticsNodes().isNotEmpty() }
        tap(R.string.cache_cleanup)
        awaitText(R.string.cache_empty)
        compose.onNodeWithText(label(R.string.common_close)).performClick()
        assertTrue(!icon.exists() && !lyrics.exists() && pending.exists())
    }

    @Test fun appearanceServerAndAboutStayOneTapAway() {
        start()
        tap(R.string.settings_appearance_title)
        compose.runOnIdle { assertEquals("appearance", opened) }
        tap(R.string.remote_title_add)
        compose.runOnIdle { assertEquals("remote", opened) }
        tap(R.string.settings_about_updates)
        compose.runOnIdle { assertEquals("about", opened) }
    }
}
