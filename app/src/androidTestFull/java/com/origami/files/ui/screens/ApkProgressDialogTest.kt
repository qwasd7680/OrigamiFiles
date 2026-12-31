package com.origami.files.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.ui.screens.preview.ApkProcessingDialog
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import org.junit.Rule
import org.junit.Test

class ApkProgressDialogTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun processingUsesAModalWindowAndKeepsTheOperationLabel() {
        var running by mutableStateOf(true)
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                if (running) ApkProcessingDialog("Build package")
            }
        }
        compose.onNode(isDialog()).assertExists()
        compose.onNodeWithText("Build package").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.apk_toolkit_processing)).assertIsDisplayed()
        compose.runOnIdle { running = false }
        compose.onNode(isDialog()).assertDoesNotExist()
    }
}
