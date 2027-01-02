package com.origami.files.ui.components

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.ui.theme.NavBarStyle
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class BottomNavigationTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun verify(style: NavBarStyle, player: Boolean) {
        var current by mutableStateOf(AppDestination.HOME)
        val changes = mutableListOf<AppDestination>()
        compose.setContent {
            OrigamiTheme(ThemeSettings(navBarStyle = style)) {
                Box(Modifier.fillMaxSize()) {
                    OrigamiBottomNav(
                        current = current, playerMode = player, modifier = Modifier.align(Alignment.BottomCenter),
                        onSelect = { current = it; changes += it },
                    )
                }
            }
        }
        fun tab(dest: AppDestination) = compose.onNodeWithText(context.getString(dest.displayLabelRes(player)))
        val files = tab(AppDestination.FILES)
        val home = tab(AppDestination.HOME)
        for (dest in AppDestination.entries) tab(dest).assertHasClickAction()
        home.assertIsSelected()
        files.performTouchInput { swipe(center, center - Offset(0f, height * 3f), 360) }
        compose.runOnIdle { assertEquals(emptyList<AppDestination>(), changes) }
        // Inject hardware events so Android actually switches out of touch mode.
        fun press(code: Int) {
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(code)
            compose.waitForIdle()
        }
        press(KeyEvent.KEYCODE_TAB)
        home.assertIsFocused()
        press(KeyEvent.KEYCODE_TAB)
        files.assertIsFocused()
        press(KeyEvent.KEYCODE_ENTER)
        files.assertIsSelected()
        press(KeyEvent.KEYCODE_TAB)
        val categories = tab(AppDestination.CATEGORIES)
        categories.assertIsFocused()
        press(KeyEvent.KEYCODE_SPACE)
        categories.assertIsSelected()
        tab(AppDestination.SETTINGS).performClick()
        compose.runOnIdle {
            assertEquals(listOf(AppDestination.FILES, AppDestination.CATEGORIES, AppDestination.SETTINGS), changes)
        }
    }

    @Test fun floatingTabsHaveFocusAndRejectVerticalDrags() = verify(NavBarStyle.FLOATING, player = false)
    @Test fun dockedPlayerTabsHaveFocusAndRejectVerticalDrags() = verify(NavBarStyle.DOCKED, player = true)
}
