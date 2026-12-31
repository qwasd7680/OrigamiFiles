package com.origami.files.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.PreferencesRepository
import com.origami.files.data.VideoCatalog
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class VideoScrapeChoiceTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun optingOutOnlyAppearsInsideDetailsAndCanBeReversed() {
        val item = FileItem("/Movies/Example.mkv", "Example.mkv", false, 1200, 0)
        val index = VideoCatalog(listOf(item), emptyList())
        val key = index.groups.single().key
        var excluded by mutableStateOf(emptySet<String>())
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                PlayerVideoScreen(
                    browse = PlayerBrowseState(visibleItems = index.videos),
                    scanProgress = PlayerScanProgress(),
                    mediaFolders = emptyList(),
                    catalog = index,
                    initialOpenGroupKey = key,
                    metadataState = VideoMetadataUiState(excludedKeys = excluded),
                    onSetScrapeExcluded = { id, skip ->
                        excluded = if (skip) excluded + id else excluded - id
                    },
                    onSelectSource = {},
                    onSearchQueryChange = {},
                    onScanAll = {},
                    onCancelScan = {},
                    onOpenFolderPicker = {},
                    onPlayVideo = {},
                    bottomPadding = PaddingValues(0.dp),
                )
            }
        }
        fun more() = compose.onNodeWithContentDescription(context.getString(R.string.common_more)).performClick()
        fun opt(id: Int) = compose.onNodeWithText(context.getString(id))
        opt(R.string.video_scrape_exclude).assertDoesNotExist()
        opt(R.string.video_scrape_rematch).assertIsDisplayed()
        more()
        opt(R.string.video_scrape_exclude).performClick()
        compose.runOnIdle { assertEquals(setOf(key), excluded) }
        opt(R.string.video_scrape_rematch).assertDoesNotExist()
        more()
        opt(R.string.video_scrape_resume).performClick()
        compose.runOnIdle { assertTrue(excluded.isEmpty()) }
        opt(R.string.video_scrape_rematch).assertIsDisplayed()
    }

    @Test fun exclusionsSurviveRepositoryRecreation() = runBlocking {
        val key = "series:r:SMB:${UUID.randomUUID()}:Show"
        val repo = PreferencesRepository(context)
        try {
            repo.setVideoScrapeExcluded(key, true)
            assertTrue(key in PreferencesRepository(context).currentSettings().excludedVideoKeys)
        } finally {
            repo.setVideoScrapeExcluded(key, false)
        }
        assertFalse(key in PreferencesRepository(context).currentSettings().excludedVideoKeys)
    }
}
