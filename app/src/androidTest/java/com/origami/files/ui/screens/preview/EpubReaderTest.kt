package com.origami.files.ui.screens.preview

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.IntSize
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.EpubBlock
import com.origami.files.data.EpubHistory
import com.origami.files.data.EpubPosition
import com.origami.files.data.FileItem
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubReaderTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun pagesCoverAllLinesAndRetainLocationAfterReflow() {
        val text = ("一二三四五六七八九十\n" + "word ".repeat(12)).repeat(40)
        val blocks = listOf(EpubBlock.Text(text, listOf(0..9)))
        val pages = paginate(blocks, IntSize(300, 420), 24f, 0)
        assertTrue(pages.size > 2)
        val rendered = pages.filterIsInstance<EpubPage.Text>().joinToString("") { page ->
            val layout = page.layout
            assertTrue(layout.getLineBottom(page.endLine - 1) - layout.getLineTop(page.firstLine) <= 420)
            layout.text.substring(layout.getLineStart(page.firstLine), layout.getLineStart(page.endLine))
        }
        assertEquals(text, rendered)
        val anchor = EpubPosition(0, pages[2].offset)
        val wider = paginate(blocks, IntSize(520, 320), 24f, 0)
        val page = wider.pageIndex(anchor)
        assertTrue(wider[page].offset <= anchor.offset && wider[page + 1].offset > anchor.offset)
        assertEquals(EpubPosition(1), pages.turn(EpubPosition(0, pages.last().offset), true, 1))
        assertEquals(pages.lastIndex, pages.pageIndex(pages.turn(EpubPosition(1), false, 1)!!))
    }

    @Test fun loadErrorFollowsLanguageChangesWithoutRetryingTheBook() {
        fun resources(locale: Locale) =
            context.createConfigurationContext(Configuration().apply { setLocale(locale) }).resources
        val english = resources(Locale.ENGLISH)
        val chinese = resources(Locale.SIMPLIFIED_CHINESE)
        val current = mutableStateOf(english)
        val item = FileItem("/missing.epub", "missing.epub", false, 0, 0)
        var attempts = 0
        var external: FileItem? = null
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                CompositionLocalProvider(LocalResources provides current.value) {
                    EpubPreviewScreen(
                        item,
                        load = {
                            attempts++
                            error("Unavailable")
                        },
                        onClose = {},
                        onOpenBook = {},
                        onOpenExternal = { external = it },
                    )
                }
            }
        }
        compose.onNodeWithText(english.getString(R.string.epub_load_error)).assertIsDisplayed()
        compose.runOnIdle { current.value = chinese }
        compose.onNodeWithText(chinese.getString(R.string.epub_load_error)).assertIsDisplayed()
        compose.onNodeWithText(chinese.getString(R.string.office_open_external_btn)).performClick()
        compose.runOnIdle {
            assertEquals(1, attempts)
            assertEquals(item, external)
        }
    }

    @Test fun archiveErrorsKeepTheirDetailButInvalidBooksShowTheReaderError() {
        val file = File.createTempFile("broken", ".epub", context.cacheDir)
        val entry = FileItem("books.zip!/a.epub", "a.epub", false, 0, 0, isVirtualZipEntry = true)
        val selected = mutableStateOf(entry)
        try {
            compose.setContent {
                OrigamiTheme(ThemeSettings()) {
                    val item = selected.value
                    EpubPreviewScreen(
                        item,
                        load = {
                            if (item == entry) error("Entry too large")
                            item.copy(path = file.path)
                        },
                        onClose = {}, onOpenBook = {}, onOpenExternal = {},
                    )
                }
            }
            compose.onNodeWithText("Entry too large").assertIsDisplayed()
            compose.runOnIdle { selected.value = entry.copy(path = "books.zip!/b.epub", name = "b.epub") }
            val message = context.getString(R.string.epub_error)
            compose.waitUntil(5_000) { compose.onAllNodesWithText(message).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(message).assertIsDisplayed()
        } finally {
            file.delete()
        }
    }

    @Test fun timedTurnPausesAtEndAndReopensAtSavedChapter() {
        val file = File.createTempFile("reader", ".epub", context.cacheDir)
        val item = FileItem(file.path, file.name, false, 0, 0)
        val history = EpubHistory(context.getSharedPreferences("epub_history", Context.MODE_PRIVATE))
        val visible = mutableStateOf(true)
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                fun add(name: String, data: String) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(data.toByteArray())
                    zip.closeEntry()
                }
                add("META-INF/container.xml", """<container><rootfile full-path="book.opf"/></container>""")
                add("book.opf", """
                    <package><manifest><item id="a" href="a.xhtml"/><item id="b" href="b.xhtml"/></manifest>
                    <spine><itemref idref="a"/><itemref idref="b"/></spine></package>
                """)
                add("a.xhtml", "<p>Start here</p>")
                add("b.xhtml", "<p>End here</p>")
            }
            compose.setContent {
                OrigamiTheme(ThemeSettings()) {
                    if (visible.value) EpubPreviewScreen(item, { item }, { visible.value = false }, {}, {})
                }
            }
            fun button(id: Int) = compose.onNodeWithContentDescription(context.getString(id))
            fun await(text: String) = compose.waitUntil(12_000) {
                compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
            }
            await("Start here")
            compose.onNodeWithText(context.getString(R.string.epub_seconds, 15)).performClick()
            compose.onNodeWithText(context.getString(R.string.epub_seconds, 5)).performClick()
            button(R.string.epub_start).performClick()
            button(R.string.epub_pause).assertIsDisplayed()
            button(R.string.epub_pause).performClick()
            compose.mainClock.advanceTimeBy(6_000)
            compose.onNodeWithText("Start here").assertIsDisplayed()
            button(R.string.epub_start).performClick()
            button(R.string.epub_contents).performClick()
            compose.mainClock.advanceTimeBy(6_000)
            assertEquals(EpubPosition(), history.get(item)?.position)
            compose.onNodeWithText(context.getString(R.string.common_close)).performClick()
            compose.mainClock.advanceTimeBy(5_100)
            await("End here")
            button(R.string.epub_start).assertIsNotEnabled()
            assertEquals(EpubPosition(1), history.get(item)?.position)
            button(R.string.common_back).performClick()
            compose.waitForIdle()
            compose.runOnIdle { visible.value = true }
            await("End here")
            button(R.string.epub_history).performClick()
            compose.onNodeWithText(context.getString(R.string.epub_history)).assertIsDisplayed()
            compose.onNodeWithText(context.getString(R.string.common_close)).performClick()
            button(R.string.office_prev_page).performClick()
            await("Start here")
        } finally {
            compose.runOnIdle { visible.value = false }
            history.remove(item)
            file.delete()
        }
    }
}
