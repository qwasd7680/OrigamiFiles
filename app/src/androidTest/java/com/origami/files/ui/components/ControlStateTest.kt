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
import androidx.compose.ui.test.isDisplayed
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
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.ui.screens.SmbConnectionSheet
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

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

    private fun showConnection(port: Int) =
        showConnection(SmbConnectionConfig(name = "NAS", host = "server", shareName = "files", port = port))

    private fun showConnection(initial: SmbConnectionConfig?) {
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

    private fun clickRow(label: Int) {
        val text = context.getString(label)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))
        compose.onNodeWithText(text).performClick()
    }

    private fun saveConnection() {
        val label = context.getString(R.string.remote_btn_save_only)
        val form = compose.onNode(hasScrollToIndexAction())
        val save = compose.onNodeWithText(label)
        // The system keyboard can change the viewport after the first scroll.
        // Wait for a visible action and avoid injecting a tap at stale coordinates.
        compose.waitUntil(timeoutMillis = 5_000) {
            form.performScrollToNode(hasText(label))
            save.isDisplayed()
        }
        save.performSemanticsAction(SemanticsActions.OnClick)
    }

    @Test fun changingConnectionInputsClearsBothTestResults() {
        val profile = SmbConnectionConfig(name = "NAS", host = "server", shareName = "files", protocol = RemoteProtocol.WEBDAV)
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                SmbConnectionSheet(
                    initial = profile,
                    onTest = { config ->
                        if (config.shareName == "files") Result.success(2)
                        else Result.failure(IllegalStateException("Missing path"))
                    },
                    onSave = { _, _ -> }, onDismiss = {},
                )
            }
        }
        val success = compose.onNodeWithText(context.getString(R.string.remote_test_ok, 2))
        val failure = compose.onNodeWithText(context.getString(R.string.remote_test_fail))
        clickRow(R.string.remote_btn_test)
        success.assertExists()
        field("files").performTextReplacement("missing")
        success.assertDoesNotExist()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(context.getString(R.string.remote_btn_test)))
        compose.onNodeWithText(context.getString(R.string.remote_btn_test)).performSemanticsAction(SemanticsActions.OnClick)
        failure.assertExists()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("443"))
        field("443").performTextReplacement("444")
        failure.assertDoesNotExist()
        compose.onNodeWithText("Missing path").assertDoesNotExist()
    }

    @Test fun newWebDavProfileUsesHttpsForBareHostnames() {
        showConnection(initial = null)
        compose.onNodeWithText(RemoteProtocol.WEBDAV.label).performClick()
        field("443").assertExists()
        // The server section lists the optional alias first, then the host.
        compose.onAllNodes(hasSetTextAction())[1].performTextReplacement("nas.example")
        saveConnection()
        compose.runOnIdle {
            assertEquals("nas.example", saved?.host)
            assertEquals(RemoteProtocol.WEBDAV, saved?.protocol)
            assertEquals(true, saved?.useHttps)
            assertEquals(443, saved?.port)
        }
    }

    @Test fun legacyHttpAccountRequiresAnExplicitChangeBeforeTestingOrSaving() {
        val legacy = SmbConnectionConfig.decodeList(
            """[{"protocol":"WEBDAV","host":"nas.example","username":"alice","shareName":"dav"}]""",
        ).single()
        assertEquals(false, legacy.useHttps)
        assertEquals(80, legacy.port)
        showConnection(legacy)
        clickRow(R.string.remote_btn_test)
        saveConnection()
        compose.runOnIdle { assertNull(saved) }
        compose.onNodeWithText(context.getString(R.string.err_webdav_https_required)).assertExists()

        clickRow(R.string.remote_https_title)
        saveConnection()
        compose.runOnIdle {
            assertEquals(legacy.copy(useHttps = true, port = 443), saved)
        }
    }

    @Test fun anonymousHttpPreservesCustomPortAndRemovesCredentials() {
        val profile = SmbConnectionConfig(
            name = "NAS", host = "nas.example", shareName = "dav", protocol = RemoteProtocol.WEBDAV,
            port = 8080, username = "alice", password = "test",
        )
        showConnection(profile)
        clickRow(R.string.remote_https_title)
        clickRow(R.string.remote_anon_title)
        saveConnection()
        compose.runOnIdle {
            assertEquals(profile.copy(useHttps = false, anonymous = true, username = "", password = ""), saved)
        }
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
        field("65536").assertTextEquals("65536")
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
