package com.origami.files.ui.screens.preview

import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import androidx.compose.ui.unit.IntSize
import com.origami.files.data.EpubBlock
import com.origami.files.data.EpubPosition

internal sealed class EpubPage(val offset: Int) {
    class Styled(offset: Int) : EpubPage(offset)

    class Text(
        offset: Int,
        val layout: StaticLayout,
        val firstLine: Int,
        val endLine: Int,
    ) : EpubPage(offset)

    class Image(offset: Int, val block: EpubBlock.Image) : EpubPage(offset)
}

// Use the same layout for measuring and drawing. Each image occupies one character in
// the chapter's coordinate space, so a saved location survives a change in screen size.
internal fun paginate(
    blocks: List<EpubBlock>,
    viewport: IntSize,
    fontPx: Float,
    textColor: Int,
): List<EpubPage> = buildList {
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = fontPx
        color = textColor
    }
    var offset = 0
    for (block in blocks) {
        when (block) {
            is EpubBlock.Image -> add(EpubPage.Image(offset++, block))
            is EpubBlock.Text -> {
                val text = if (block.headings.isEmpty()) block.value else SpannableString(block.value).apply {
                    for (range in block.headings) {
                        val end = minOf(range.last + 1, length)
                        if (range.first >= end) continue
                        setSpan(StyleSpan(Typeface.BOLD), range.first, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(RelativeSizeSpan(1.25f), range.first, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
                val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, viewport.width)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(0f, 1.55f)
                    .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                    .build()
                var first = 0
                while (first < layout.lineCount) {
                    var end = first + 1
                    while (end < layout.lineCount &&
                        layout.getLineBottom(end) - layout.getLineTop(first) <= viewport.height
                    ) end++
                    add(EpubPage.Text(offset + layout.getLineStart(first), layout, first, end))
                    first = end
                }
                offset += text.length
            }
        }
    }
}

internal fun List<EpubPage>.pageIndex(position: EpubPosition): Int {
    val index = binarySearchBy(position.offset) { it.offset }
    return if (index >= 0) index else (-index - 2).coerceAtLeast(0)
}

internal fun List<EpubPage>.turn(position: EpubPosition, forward: Boolean, lastChapter: Int): EpubPosition? {
    val next = pageIndex(position) + if (forward) 1 else -1
    return when {
        next in indices -> position.copy(offset = this[next].offset)
        forward && position.chapter < lastChapter -> EpubPosition(position.chapter + 1)
        !forward && position.chapter > 0 -> EpubPosition(position.chapter - 1, Int.MAX_VALUE)
        else -> null
    }
}
