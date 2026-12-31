package com.origami.files.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.OrigamiApplication
import com.origami.files.R
import com.origami.files.data.StorageRepository
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class BrowserPathDialogTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun invalidPathKeepsTheEditorOpenAndImeGoCanRetry() {
        var visible by mutableStateOf(true)
        var opened = ""
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                if (visible) {
                    BrowserPathDialog(
                        initialPath = "/Music",
                        scoped = false,
                        onJump = { path -> (path == "/Books").also { if (it) opened = path } },
                        onDismiss = { visible = false },
                    )
                }
            }
        }
        compose.onNodeWithContentDescription(context.getString(R.string.common_clear)).performClick()
        compose.onNodeWithText(context.getString(R.string.browser_jump_action)).assertIsNotEnabled()
        val editor = compose.onNode(hasSetTextAction())
        editor.performTextReplacement("/missing")
        editor.performImeAction()
        compose.onNodeWithText(context.getString(R.string.browser_jump_error)).assertIsDisplayed()
        editor.performTextReplacement("/Books")
        editor.performImeAction()
        compose.runOnIdle {
            assertEquals("/Books", opened)
            assertFalse(visible)
        }
    }

    @Test fun hardwareEnterAndNumpadEnterSubmitOnceWithoutInsertingNewlines() {
        val attempts = mutableListOf<String>()
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                BrowserPathDialog(
                    initialPath = "/Music",
                    scoped = false,
                    onJump = { path ->
                        attempts.add(path)
                        false
                    },
                    onDismiss = {},
                )
            }
        }
        val editor = compose.onNode(hasSetTextAction())
        editor.performTextReplacement("../Documents")
        editor.performKeyInput { pressKey(Key.Enter) }
        compose.runOnIdle { assertEquals(listOf("../Documents"), attempts) }
        // Deliver the keypad key through Android so the active IME can intercept it.
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_NUMPAD_ENTER)
        compose.runOnIdle { assertEquals(listOf("../Documents", "../Documents"), attempts) }
    }

    @Test fun resolvesRealFoldersFilesAndArchiveEntriesWithoutChangingTheOrigin() = runBlocking {
        val app = context.applicationContext as OrigamiApplication
        val storage = StorageRepository(app)
        val dir = Files.createTempDirectory((app.getExternalFilesDir(null) ?: app.filesDir).toPath(), "jump-").toFile()
        val origin = BrowserState(currentPath = dir.absolutePath)
        val browser = MutableStateFlow(origin)
        val controller = BrowserController(
            this, storage, app.preferencesRepository, app.rootRepository, app.remoteFiles, browser,
        )
        try {
            val folder = File(dir, "Test folder").apply { mkdir() }
            val file = File(folder, "note.txt").apply { writeText("Test") }
            assertEquals(folder.absolutePath, controller.resolvePath(origin, folder.name)?.path)
            assertEquals(file.absolutePath, controller.resolvePath(origin, file.absolutePath)?.file?.path)
            assertNull(controller.resolvePath(origin, "missing"))
            assertFalse(storage.isBrowsablePath(app.cacheDir))

            val archive = File(dir, "sample.zip")
            ZipOutputStream(archive.outputStream()).use {
                it.putNextEntry(ZipEntry("notes/readme.txt"))
                it.write("Test".toByteArray())
                it.closeEntry()
            }
            val zip = origin.copy(activeZipPath = archive.absolutePath)
            assertEquals("notes", controller.resolvePath(zip, "/notes")?.path)
            assertEquals("notes/readme.txt", controller.resolvePath(zip, "notes/readme.txt")?.file?.zipEntryPath)
            assertNull(controller.resolvePath(zip, "/missing"))
            assertEquals(origin, browser.value)
        } finally {
            dir.deleteRecursively()
        }
    }
}
