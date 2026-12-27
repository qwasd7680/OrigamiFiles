package com.origami.files.ui.screens.preview

import android.content.Context
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.core.view.descendants
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.EpubHistory
import com.origami.files.data.FileItem
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubStyleTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var root: ViewGroup

    private fun createBook(file: File, markup: String?) {
        ZipOutputStream(file.outputStream()).use { zip ->
            fun add(path: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
            }
            add("META-INF/container.xml", """<container><rootfile full-path="OPS/book.opf"/></container>""".toByteArray())
            add("OPS/book.opf", """
                <package><manifest><item id="a" href="Text/a+b%20c.xhtml"/></manifest>
                <spine><itemref idref="a"/></spine></package>
            """.toByteArray())
            if (markup != null) {
                add("OPS/Text/a+b c.xhtml", markup.toByteArray())
                return@use
            }
            add("OPS/Text/a+b c.xhtml", """
                <html><head><link rel="stylesheet" href="../Styles/main.css"/>
                <style>.heading { font-size: 24px; }</style></head>
                <body onload="window.ran=true"><script>window.ran=true</script>
                <section class="layout"><h1 class="heading" style="font-weight: 700">Heading</h1>
                <img src="../Images/icon%20one.svg" /></section>
                <ruby>漢<rt>かん</rt></ruby><table><tr><td>Table</td></tr></table>
                <p>${"A long line of chapter text. ".repeat(500)}</p></body></html>
            """.toByteArray())
            add("OPS/Styles/main.css", """
                @import "./more/colors.css";
                .layout { display:grid; grid-template-columns: 1fr 40px; }
                @font-face { font-family: LocalBook; src:url(../Fonts/book.ttf); }
                p { font-family: LocalBook, serif; }
            """.toByteArray())
            add("OPS/Styles/more/colors.css", """
                :root { --ink: rgb(28, 69, 123); }
                @media screen { .layout > .heading:first-child { color: var(--ink); } }
            """.toByteArray())
            add("OPS/Images/icon one.svg", """
                <svg xmlns="http://www.w3.org/2000/svg" width="37" height="20"><rect width="37" height="20"/></svg>
            """.trim().toByteArray())
            val font = File("/system/fonts/Roboto-Regular.ttf")
            if (font.isFile) add("OPS/Fonts/book.ttf", font.readBytes())
        }
    }

    private fun webView() = root.descendants.filterIsInstance<WebView>().firstOrNull()

    private fun evaluate(expression: String): String {
        val result = AtomicReference<String>()
        compose.runOnIdle {
            checkNotNull(webView()).evaluateJavascript(expression) { result.set(it) }
        }
        compose.waitUntil(5_000) { result.get() != null }
        return result.get()
    }

    private fun geometry() = JSONObject(evaluate("""
        ({x: scrollX, width: document.documentElement.getBoundingClientRect().width,
          total: document.documentElement.scrollWidth, visible: visualViewport.width})
    """.trimIndent()))

    private val visible = mutableStateOf(true)
    private val history = EpubHistory(context.getSharedPreferences("epub_history", Context.MODE_PRIVATE))
    private fun button(id: Int) = compose.onNodeWithContentDescription(context.getString(id))
    private fun awaitPage() = compose.waitUntil(15_000) {
        compose.runOnUiThread { webView()?.alpha == 1f }
    }

    private fun withReader(markup: String? = null, test: (FileItem) -> Unit) {
        val file = File.createTempFile("style", ".epub", context.cacheDir)
        val item = FileItem(file.path, file.name, false, 0, 0)
        try {
            createBook(file, markup)
            compose.setContent {
                root = LocalView.current.rootView as ViewGroup
                OrigamiTheme(ThemeSettings()) {
                    if (visible.value) EpubPreviewScreen(item, { item }, { visible.value = false }, {}, {})
                }
            }
            awaitPage()
            test(item)
        } finally {
            compose.runOnIdle { visible.value = false }
            history.remove(item)
            file.delete()
        }
    }

    @Test fun appliesBookStylesAndRestoresTheRenderedPage() {
        withReader { item ->
            val values = JSONObject(evaluate("""
                ({display: getComputedStyle(document.querySelector('.layout')).display,
                  color: getComputedStyle(document.querySelector('h1')).color,
                  size: getComputedStyle(document.querySelector('h1')).fontSize,
                  image: document.querySelector('img').naturalWidth, ruby: document.querySelector('rt').textContent,
                  executed: !!window.ran, font: Array.from(document.fonts).some(f => f.status === 'loaded')})
            """.trimIndent()))
            assertEquals("grid", values.getString("display"))
            assertEquals("rgb(28, 69, 123)", values.getString("color"))
            assertEquals("24px", values.getString("size"))
            assertEquals(37, values.getInt("image"))
            assertEquals("かん", values.getString("ruby"))
            assertEquals(false, values.getBoolean("executed"))
            if (File("/system/fonts/Roboto-Regular.ttf").isFile) assertTrue(values.getBoolean("font"))
            assertTrue(values.toString(), history.get(item)!!.pageCount > 2)
            button(R.string.office_next_page).performClick()
            compose.waitForIdle()
            val second = geometry()
            assertEquals(second.getDouble("width"), second.getDouble("x"), 1.0)
            assertEquals(second.getDouble("width"), second.getDouble("visible"), 1.0)
            val saved = history.get(item)!!
            assertEquals(2, saved.page)
            assertTrue(saved.position.offset > 0)
            button(R.string.common_back).performClick()
            compose.waitForIdle()
            compose.runOnIdle { visible.value = true }
            awaitPage()
            assertEquals(second.getDouble("x"), geometry().getDouble("x"), 1.0)
            button(R.string.epub_plain_mode).performClick()
            compose.waitUntil(5_000) { history.get(item)?.useStyles == false }
            button(R.string.common_back).performClick()
            compose.waitForIdle()
            compose.runOnIdle { visible.value = true }
            compose.waitUntil(5_000) {
                compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(
                    context.getString(R.string.epub_book_mode),
                )).fetchSemanticsNodes().isNotEmpty()
            }
            button(R.string.epub_book_mode).performClick()
            awaitPage()
            assertEquals(second.getDouble("x"), geometry().getDouble("x"), 1.0)
            button(R.string.epub_start).performClick()
            compose.mainClock.advanceTimeBy(15_100)
            compose.waitForIdle()
            assertEquals(3, history.get(item)?.page)
            repeat(saved.pageCount - 3) { button(R.string.office_next_page).performClick() }
            val last = geometry()
            assertEquals(last.getDouble("total") - last.getDouble("width"), last.getDouble("x"), 1.0)
        }
    }

    @Test fun legacyPageBreaksStartANewColumn() {
        withReader("""
            <style><![CDATA[p + p { page-break-before: always; }]]></style>
            <p>Page one</p><p>Page two</p>
        """) { item ->
            assertEquals(2, history.get(item)?.pageCount)
            button(R.string.office_next_page).performClick()
            assertEquals(0.0, evaluate("document.querySelector('p+p').getBoundingClientRect().left").toDouble(), 1.0)
        }
    }

    @Test fun fitsFixedLayoutPagesWithAbsolutePositioning() {
        withReader("""
            <meta name="viewport" content="width=1200, height=1800"/>
            <div style="position:absolute; left:1100px; top:1700px; width:100px; height:100px">End</div>
        """) { item ->
            val bounds = JSONArray(evaluate("""
                (() => {
                    const rect = document.querySelector("div").getBoundingClientRect();
                    return [rect.right, rect.bottom, visualViewport.width, visualViewport.height, rect.width];
                })()
            """))
            assertEquals(1, history.get(item)?.pageCount)
            assertTrue(bounds.toString(), bounds.getDouble(0) <= bounds.getDouble(2) + 1)
            assertTrue(bounds.toString(), bounds.getDouble(1) <= bounds.getDouble(3) + 1)
            assertTrue(bounds.toString(), bounds.getDouble(4) > 0)
        }
    }

    @Test fun verticalWritingAdvancesAlongTheVerticalAxis() {
        withReader("""<html style="writing-mode:vertical-rl"><body><p>${"縦書きの本文".repeat(600)}</p></body></html>""") { item ->
            assertTrue(history.get(item)!!.pageCount > 1)
            button(R.string.office_next_page).performClick()
            assertEquals(0.0, evaluate("scrollY - visualViewport.height").toDouble(), 1.0)
        }
    }
}
