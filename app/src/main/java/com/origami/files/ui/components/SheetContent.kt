package com.origami.files.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

/** The sheet owns the system insets. Keep the last row's breathing room inside the scroll range. */
@Composable
internal fun SheetLazyColumn(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(bottom = AppSpace.space24),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    background: Color = currentSurfaceColor(SurfaceLevel.PAGE),
    content: LazyListScope.() -> Unit,
) {
    val state = rememberLazyListState()
    LazyColumn(
        modifier = modifier.sheetScrollEdges(state, background),
        state = state,
        contentPadding = contentPadding,
        verticalArrangement = verticalArrangement,
        content = content,
    )
}

@Composable
internal fun Modifier.sheetVerticalScroll(state: ScrollState = rememberScrollState()): Modifier =
    sheetScrollEdges(state, currentSurfaceColor(SurfaceLevel.PAGE)).verticalScroll(state)

private fun Modifier.sheetScrollEdges(state: ScrollableState, background: Color) = drawWithCache {
    val fade = minOf(AppSpace.space24.toPx(), size.height / 4f)
    val clear = background.copy(alpha = 0f)
    val top = Brush.verticalGradient(listOf(background, clear), endY = fade / 2)
    val bottom = Brush.verticalGradient(listOf(clear, background), startY = size.height - fade)
    onDrawWithContent {
        drawContent()
        if (state.canScrollBackward) {
            drawRect(top, size = Size(size.width, fade / 2))
        }
        if (state.canScrollForward) {
            drawRect(bottom, topLeft = Offset(0f, size.height - fade), size = Size(size.width, fade))
        }
    }
}
