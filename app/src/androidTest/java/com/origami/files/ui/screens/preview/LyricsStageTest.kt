package com.origami.files.ui.screens.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.origami.files.data.LyricsParser
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LyricsStageTest {
    @get:Rule val compose = createComposeRule()

    private val lyrics = LyricsParser.parse("""
        <tt xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div>
          <p begin="0s" end="3s"><span begin="0s" end="0.3s">Fly</span> <span begin="0.3s" end="2.5s">high</span> <span begin="2.5s" end="3s">now</span><span ttm:role="x-translation" xml:lang="zh-Hans">高飞</span><span ttm:role="x-translation" xml:lang="ja">飛んで</span></p>
          <p begin="3s">Next line</p>
        </div></body></tt>
    """.trimIndent())

    @Test fun heldWordBloomsWithoutReflowingNeighbors() {
        val position = mutableLongStateOf(300L)
        compose.setContent {
            KaraokeLyricLineText(
                line = lyrics.lines.first(), positionMs = position, activeColor = Color.White,
                inactiveColor = Color.Gray, glowColor = Color.Cyan,
                style = TextStyle(fontSize = 26.sp, lineHeight = 40.sp), textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().background(Color.Black),
            )
        }
        val node = compose.onNodeWithText("Fly high now")
        val beforeLayouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(beforeLayouts) }
        val beforeLayout = beforeLayouts.single()
        val before = node.captureToImage().toPixelMap()
        compose.runOnIdle { position.longValue = 1700L }
        val afterLayouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(afterLayouts) }
        val afterLayout = afterLayouts.single()
        val during = node.captureToImage().toPixelMap()
        assertEquals(before.width, during.width)
        assertEquals(before.height, during.height)
        // Neighboring glyphs never reflow when a held word scales & blooms
        assertEquals(beforeLayout.getBoundingBox(0), afterLayout.getBoundingBox(0))
        assertEquals(beforeLayout.getBoundingBox(9), afterLayout.getBoundingBox(9))
        var changed = 0
        for (y in 0 until before.height) for (x in 0 until before.width) {
            if (before[x, y] != during[x, y]) changed++
        }
        assertTrue(changed > 50)
    }

    private val colors = ImmersivePlayerColors(
        Color.Black, Color.Black, Color.Black, Color.Cyan, Color.Cyan, Color.Cyan,
        Color.Black, Color.DarkGray, Color.DarkGray, Color.Gray, Color.White, Color.LightGray,
    )

    @Test fun consecutiveAutomaticScrollsKeepTheActiveLineAtTheSameHeight() {
        val song = LyricsParser.parse((0..30).joinToString("\n") { "[00:$it.00]Verse $it" })
        var index by mutableStateOf(10)
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                LyricsStageContent(
                    bitmap = null, title = "Test", subtitle = "", lyrics = song,
                    activeLyricIndex = index, positionMs = remember { mutableLongStateOf(0L) },
                    colors = colors, hasOnlineLyricOverride = false, translationChoice = "auto",
                    onTranslationChange = {}, onBackToCover = {}, onSeekTo = {},
                    onSearchOnlineLyrics = {}, onRestoreLocalLyrics = {},
                )
            }
        }
        val anchor = compose.onNodeWithText("Verse 10").fetchSemanticsNode().boundsInRoot.top
        for (next in 11..13) {
            compose.runOnIdle { index = next }
            val top = compose.onNodeWithText("Verse $next").fetchSemanticsNode().boundsInRoot.top
            assertEquals(anchor, top, 3f)
        }
    }
}
