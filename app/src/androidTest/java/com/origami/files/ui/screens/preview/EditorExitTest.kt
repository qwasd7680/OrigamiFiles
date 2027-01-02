package com.origami.files.ui.screens.preview

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.FtpSftpRepository
import com.origami.files.data.RemoteFiles
import com.origami.files.data.RootRepository
import com.origami.files.data.SmbRepository
import com.origami.files.data.WebDavRepository
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EditorExitTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val compose = createComposeRule()
    @get:Rule val folder = TemporaryFolder(context.cacheDir)
    private val original = "Meeting 10:00"
    private val edited = "Meeting 10:30"
    private var closes = 0
    private var saves = 0
    private var errors = 0

    private fun open() = folder.newFile("notes.txt").apply {
        writeText(original)
        val item = FileItem(path, name, false, length(), lastModified())
        val servers = RemoteFiles(SmbRepository(), FtpSftpRepository(context), WebDavRepository())
        val root = RootRepository()
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                CodeTextPreviewScreen(
                    item, servers, root,
                    onSaved = { saves++ }, onError = { errors++ }, onClose = { closes++ },
                )
            }
        }
        compose.waitUntil(5_000) {
            runCatching { button(R.string.common_edit).assertIsEnabled() }.isSuccess
        }
        button(R.string.common_edit).performClick()
    }

    private fun button(id: Int) = compose.onNodeWithContentDescription(context.getString(id))
    private fun label(id: Int) = compose.onNodeWithText(context.getString(id))
    private fun editor() = compose.onNode(hasSetTextAction())

    @Test fun continueThenSaveAndClose() {
        val file = open()
        editor().performTextReplacement(edited)
        button(R.string.common_back).performClick()
        label(R.string.editor_continue).performClick()
        editor().assertTextEquals(edited)
        assertEquals(original, file.readText())
        button(R.string.common_back).performClick()
        label(R.string.common_save).performClick()
        compose.waitUntil(5_000) { closes == 1 }
        compose.runOnIdle { assertEquals(1, saves) }
        assertEquals(edited, file.readText())
    }

    @Test fun externalChangeKeepsDraftAndDiscardDoesNotOverwrite() {
        val file = open()
        editor().performTextReplacement(edited)
        file.writeText("Changed in another app")
        button(R.string.common_back).performClick()
        label(R.string.common_save).performClick()
        compose.waitUntil(5_000) { errors == 1 }
        compose.runOnIdle { assertEquals(0, closes) }
        editor().assertTextEquals(edited)
        button(R.string.common_back).performClick()
        label(R.string.editor_discard).performClick()
        compose.runOnIdle { assertEquals(1, closes) }
        assertEquals("Changed in another app", file.readText())
    }

    @Test fun revertingToOriginalNeedsNoPrompt() {
        open()
        editor().performTextReplacement(edited)
        editor().performTextReplacement(original)
        button(R.string.common_back).performClick()
        label(R.string.editor_unsaved).assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, closes) }
    }
}
