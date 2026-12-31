package com.origami.files.ui.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.origami.files.ui.screens.preview.ApkProcessingDialog
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import org.junit.Rule
import org.junit.Test

class ApkProgressDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test fun processingUsesAModalWindowAndKeepsTheOperationLabel() {
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                ApkProcessingDialog("Build package")
            }
        }
        compose.onNode(isDialog()).assertExists()
        compose.onNodeWithText("Build package").assertIsDisplayed()
    }
}
