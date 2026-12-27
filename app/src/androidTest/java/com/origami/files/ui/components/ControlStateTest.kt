package com.origami.files.ui.components

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.ui.screens.SmbConnectionSheet
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import kotlin.math.roundToInt

class ControlStateTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private var saved: SmbConnectionConfig? = null

    @Test fun rejectedEditsRevertEvenIfTheParentValueIsUnchanged() {
        var port by mutableStateOf("12345")
        compose.setContent {
            val state = rememberSyncedTextFieldState(port) { port = it.filter(Char::isDigit).take(5) }
            BasicTextField(state = state, modifier = Modifier.testTag("port"))
        }
        val editor = compose.onNodeWithTag("port")
        editor.performTextReplacement("123456")
        editor.assertTextEquals("12345")
        editor.performTextReplacement("4a45")
        editor.assertTextEquals("445")
        compose.runOnIdle { port = "8080" }
        editor.assertTextEquals("8080")
    }

    private fun showConnection(port: Int) {
        val initial = SmbConnectionConfig(name = "NAS", host = "server", shareName = "files", port = port)
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                SmbConnectionSheet(
                    initial = initial,
                    onTest = { error("Unexpected connection attempt") },
                    onSave = { config, _ -> saved = config },
                    onDismiss = {},
                )
            }
        }
    }

    private fun field(text: String) = compose.onNode(hasSetTextAction() and hasText(text))

    private fun saveConnection() {
        val save = context.getString(R.string.remote_btn_save_only)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(save))
        compose.onNodeWithText(save).performClick()
    }

    @Test fun portEditorShowsTheValueThatWillBeSaved() {
        showConnection(12345)
        field("server").performTextReplacement("smb://server:12345/music")
        field("server").assertTextEquals("server")
        field("music").assertTextEquals("music")
        field("12345").performTextReplacement("123456")
        field("12345").assertTextEquals("12345")
        field("12345").performTextReplacement("8x080")
        field("8080").assertTextEquals("8080")

        saveConnection()
        compose.runOnIdle {
            assertEquals(8080, saved?.port)
            assertEquals("server", saved?.host)
            assertEquals("music", saved?.shareName)
        }
    }

    @Test fun invalidPortDoesNotSilentlySaveTheDefaultPort() {
        showConnection(445)
        field("445").performTextReplacement("65536")
        saveConnection()
        compose.runOnIdle { assertNull(saved) }
        compose.onNodeWithText(context.getString(R.string.remote_err_port_range)).assertExists()
        field("65536").performTextReplacement("65535")
        saveConnection()
        compose.runOnIdle { assertEquals(65535, saved?.port) }
    }

    @Test fun blankPortUsesTheProtocolDefault() {
        showConnection(12345)
        field("12345").performTextReplacement("")
        saveConnection()
        compose.runOnIdle { assertEquals(445, saved?.port) }
    }

    @Test fun pageSliderFollowsTheRoundedPageEvenWhenItDoesNotChange() {
        var page by mutableIntStateOf(0)
        compose.setContent {
            OrigamiSlider(
                value = page.toFloat(),
                onValueChange = { page = it.roundToInt() },
                valueRange = 0f..1f,
                modifier = Modifier.testTag("pages"),
            )
        }
        val slider = compose.onNodeWithTag("pages")
        fun assertPage(expected: Int) {
            compose.waitForIdle()
            assertEquals(expected, page)
            val range = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
            assertEquals(expected.toFloat(), range.current, 0.001f)
        }
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(0.4f) }
        assertPage(0)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(0.6f) }
        assertPage(1)
        slider.performTouchInput { click(Offset(width * 0.8f, centerY)) }
        assertPage(1)
        slider.performTouchInput { click(Offset(width * 0.2f, centerY)) }
        assertPage(0)
    }

    @Test fun continuousSliderKeepsFractionalProgress() {
        var progress by mutableStateOf(0f)
        compose.setContent {
            OrigamiSlider(progress, { progress = it }, Modifier.testTag("audio"))
        }
        val slider = compose.onNodeWithTag("audio")
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(0.4f) }
        compose.waitForIdle()
        assertEquals(0.4f, progress, 0.001f)
        val range = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(progress, range.current, 0.001f)
    }
}
