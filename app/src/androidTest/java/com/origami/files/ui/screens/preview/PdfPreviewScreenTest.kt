package com.origami.files.ui.screens.preview

import android.graphics.Color
import android.graphics.pdf.PdfDocument
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File

class PdfPreviewScreenTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = File.createTempFile("comic", ".pdf", context.cacheDir)

    @After fun cleanUp() {
        file.delete()
    }

    private fun open(count: Int = 4, onOpenExternal: ((FileItem) -> Unit)? = null) {
        val pdf = PdfDocument()
        try {
            repeat(count) { index ->
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(400, 600, index + 1).create())
                page.canvas.drawColor(Color.rgb(index * 50, 100, 200))
                pdf.finishPage(page)
            }
            file.outputStream().use { pdf.writeTo(it) }
        } finally {
            pdf.close()
        }
        val item = FileItem(file.path, file.name, false, file.length(), file.lastModified())
        compose.setContent {
            OrigamiTheme(ThemeSettings()) { PdfPreviewScreen(item, onClose = {}, onOpenExternal = onOpenExternal) }
        }
        page(1)
    }

    private fun button(id: Int) = compose.onNodeWithContentDescription(context.getString(id))

    private fun page(number: Int) = context.getString(R.string.pdf_page_cd, number).let { label ->
        compose.waitUntil(10_000) {
            compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(label).assertIsDisplayed()
    }

    @Test fun swipesRespectBoundsAndStayInSyncWithArrowsAndSlider() {
        open()
        button(R.string.office_prev_page).assertIsNotEnabled()
        page(1).performTouchInput { swipeRight() }
        compose.onNodeWithText("1 / 4").assertIsDisplayed()
        page(1).performTouchInput { swipeLeft() }
        compose.onNodeWithText("2 / 4").assertIsDisplayed()
        page(2).performTouchInput { swipeRight() }
        button(R.string.office_prev_page).assertIsNotEnabled()
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(3f) }
        page(4).performTouchInput { swipeLeft() }
        button(R.string.office_next_page).assertIsNotEnabled()
        button(R.string.office_prev_page).performClick()
        compose.onNodeWithText("3 / 4").assertIsDisplayed()
        page(3)
    }

    @Test fun mangaModeReversesSwipesWithoutChangingPage() {
        open()
        button(R.string.office_next_page).performClick()
        button(R.string.common_more).performClick()
        compose.onNodeWithText(context.getString(R.string.pdf_next_left)).assertIsSelected()
        compose.onNodeWithText(context.getString(R.string.pdf_next_right)).performClick()
        compose.onNodeWithText("2 / 4").assertIsDisplayed()
        page(2).performTouchInput { swipeRight() }
        compose.onNodeWithText("3 / 4").assertIsDisplayed()
        page(3).performTouchInput { swipeLeft() }
        compose.onNodeWithText("2 / 4").assertIsDisplayed()
    }

    @Test fun zoomLocksPagingAndTapTogglesControls() {
        open()
        page(1).performTouchInput { doubleClick() }
        page(1).performTouchInput { swipeLeft() }
        compose.onNodeWithText("1 / 4").assertIsDisplayed()
        page(1).performTouchInput { doubleClick() }
        page(1).performTouchInput { swipeLeft() }
        compose.onNodeWithText("2 / 4").assertIsDisplayed()
        page(2).performTouchInput { click() }
        compose.mainClock.advanceTimeBy(500)
        button(R.string.common_more).assertDoesNotExist()
        page(2).performTouchInput { swipeLeft() }
        page(3).performTouchInput { click() }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("3 / 4").assertIsDisplayed()
    }

    @Test fun onePageHasNoTurnControls() {
        open(1)
        page(1).performTouchInput { swipeLeft() }
        compose.onNodeWithText("1 / 1").assertIsDisplayed()
        button(R.string.office_next_page).assertDoesNotExist()
        button(R.string.common_more).assertDoesNotExist()
    }

    @Test fun moreMenuCombinesDirectionAndExternalOpen() {
        val opened = mutableListOf<String>()
        open { opened.add(it.path) }
        button(R.string.office_open_external_cd).assertDoesNotExist()
        button(R.string.common_more).performClick()
        compose.onNodeWithText(context.getString(R.string.pdf_reading_direction)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.pdf_next_right)).performClick()
        button(R.string.common_more).performClick()
        compose.onNodeWithText(context.getString(R.string.pdf_next_right)).assertIsSelected()
        compose.onNodeWithText(context.getString(R.string.office_open_external_btn)).performClick()
        compose.onNodeWithText(context.getString(R.string.pdf_reading_direction)).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(file.path), opened) }
    }

    @Test fun singlePageMoreMenuOnlyOffersExternalOpen() {
        open(1) {}
        button(R.string.common_more).performClick()
        compose.onNodeWithText(context.getString(R.string.pdf_reading_direction)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.office_open_external_btn)).assertIsDisplayed()
    }

    @Test fun pinchAndPanDoNotTurnThePage() {
        open()
        page(1).performTouchInput {
            down(0, center - Offset(width * 0.1f, 0f))
            down(1, center + Offset(width * 0.1f, 0f))
            repeat(10) { step ->
                val spread = Offset(width * (0.12f + step * 0.02f), 0f)
                updatePointerTo(0, center - spread)
                updatePointerTo(1, center + spread)
                move()
            }
            up(0)
            up(1)
        }
        page(1).performTouchInput { swipeLeft() }
        compose.onNodeWithText("1 / 4").assertIsDisplayed()
        page(1).performTouchInput { doubleClick() }
        page(1).performTouchInput { swipeLeft() }
        compose.onNodeWithText("2 / 4").assertIsDisplayed()
    }
}
