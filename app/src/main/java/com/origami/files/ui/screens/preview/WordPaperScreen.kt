package com.origami.files.ui.screens.preview

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import com.origami.files.R
import com.origami.files.data.catchingUnlessCancelled
import com.origami.files.data.office.PaperInk
import com.origami.files.data.office.ParsedDocument
import com.origami.files.data.office.WordPaginator
import com.origami.files.data.office.WordSheet
import com.origami.files.ui.theme.AppSpace
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private class TypesetBook(val pages: List<WordSheet>, val faces: WordTypefaces)

/** The file is laid out once in points. Zoom, rotation and paper color never change pagination. */
@Composable
internal fun WordDocumentContent(doc: ParsedDocument.Word, file: File, darkPaper: Boolean) {
    val context = LocalContext.current.applicationContext
    val result by produceState<Result<TypesetBook>?>(null, doc, file) {
        value = withContext(Dispatchers.Default) {
            catchingUnlessCancelled {
                val faces = WordTypefaces.prepare(context, file, doc)
                TypesetBook(WordPaginator(faces) { ensureActive() }.layout(doc), faces)
            }
        }
    }
    val book = result?.getOrNull()
    val background = if (darkPaper) Color(0xFF101114) else Color(0xFFECEEF2)
    Box(Modifier.fillMaxSize().background(background), contentAlignment = Alignment.Center) {
        when {
            result == null -> LoadingIndicator()
            book == null || book.pages.isEmpty() -> Text(
                result?.exceptionOrNull()?.message ?: stringResource(R.string.office_err_parse),
                color = if (darkPaper) Color.White else Color.Black,
                modifier = Modifier.padding(AppSpace.space20),
            )
            else -> {
                val sheets = book.pages
                val pager = rememberPagerState { sheets.size }
                var zoomed by remember(pager.currentPage) { mutableStateOf(false) }
                var controls by remember { mutableStateOf(true) }
                Column(Modifier.fillMaxSize()) {
                    HorizontalPager(
                        state = pager,
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(AppSpace.space8),
                        userScrollEnabled = !zoomed,
                        pageSpacing = AppSpace.space12,
                    ) { index ->
                        WordPaper(
                            sheet = sheets[index], number = index + 1, images = doc.imageBytes,
                            faces = book.faces,
                            dark = darkPaper, active = pager.currentPage == index,
                            onZoom = { zoomed = it }, onTap = { controls = !controls },
                        )
                    }
                    if (controls) OfficePageControls(pager)
                }
            }
        }
    }
}

@Composable
private fun WordPaper(
    sheet: WordSheet,
    number: Int,
    images: Map<String, ByteArray>,
    faces: WordTypefaces,
    dark: Boolean,
    active: Boolean,
    onZoom: (Boolean) -> Unit,
    onTap: () -> Unit,
) {
    val paper = sheet.paper
    val pictures by produceState<Map<String, Bitmap>>(emptyMap(), sheet, images) {
        value = withContext(Dispatchers.Default) {
            val decoded = mutableMapOf<String, Bitmap>()
            val keys = sheet.ink.filterIsInstance<PaperInk.Picture>().map { it.image.mediaKey }.distinct()
            val budget = minOf(Runtime.getRuntime().maxMemory() / 32, 5_000_000L) / keys.size.coerceAtLeast(1)
            for (key in keys) {
                ensureActive()
                val bytes = images[key] ?: continue
                decodePageImage(bytes, budget)?.let { decoded[key] = it }
            }
            decoded
        }
    }
    val painter = remember(faces) { WordPainter(faces) }
    val description = stringResource(R.string.pdf_page_cd, number)
    val readable = remember(sheet) {
        AnnotatedString(buildString {
            var previous: PaperInk.Text? = null
            for (piece in sheet.ink) if (piece is PaperInk.Text) {
                val last = previous
                if (last != null) {
                    val delta = abs(piece.y + piece.size - last.y - last.size)
                    if (piece.x < last.x || delta > maxOf(piece.size, last.size) * .6f) append('\n')
                    else if (piece.x > last.x + last.width + piece.size * .6f) append('\t')
                }
                append(piece.run.text)
                previous = piece
            }
        })
    }
    DocumentPageViewport(
        pageWidth = paper.widthPt, pageHeight = paper.heightPt, active = active,
        controlsVisible = false, onToggleControls = onTap, onZoomChanged = onZoom,
    ) { zoom, offset ->
        Canvas(
            Modifier.fillMaxSize().semantics {
                contentDescription = description
                text = readable
            },
        ) {
            val scale = minOf(size.width / paper.widthPt, size.height / paper.heightPt) * zoom
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                native.save()
                native.translate(
                    (size.width - paper.widthPt * scale) / 2 + offset.x,
                    (size.height - paper.heightPt * scale) / 2 + offset.y,
                )
                native.scale(scale, scale)
                painter.draw(native, sheet, pictures, dark)
                native.restore()
            }
        }
    }
}

private fun decodePageImage(bytes: ByteArray, budget: Long): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || budget <= 0) return null
    var sample = 1
    while (bounds.outWidth.toLong() / sample * (bounds.outHeight / sample) > budget ||
        bounds.outWidth / sample > 4096 || bounds.outHeight / sample > 4096
    ) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

internal class WordPainter(private val faces: WordTypefaces = WordTypefaces.system) {
    private val glyphs = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG)
    private val shape = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()

    private fun color(value: Int, dark: Boolean, fill: Boolean = false): Int {
        if (!dark) return value
        val r = value ushr 16 and 255
        val g = value ushr 8 and 255
        val b = value and 255
        val luma = (r * 299 + g * 587 + b * 114) / 1000
        return when {
            fill && luma > 180 -> 0xFF303036.toInt()
            !fill && luma < 75 -> 0xFFECECEF.toInt()
            else -> value
        }
    }

    fun draw(canvas: AndroidCanvas, page: WordSheet, images: Map<String, Bitmap>, dark: Boolean) {
        canvas.save()
        canvas.clipRect(0f, 0f, page.paper.widthPt, page.paper.heightPt)
        canvas.drawColor(if (dark) 0xFF1C1C20.toInt() else 0xFFFFFFFF.toInt())
        for (item in page.ink) when (item) {
            is PaperInk.Text -> {
                val run = item.run
                if (run.text.isEmpty() || item.width <= 0f) continue
                val size = item.size
                glyphs.typeface = faces.typeface(run)
                glyphs.fontFeatureSettings = run.features()
                glyphs.textLocale = run.wordLocale()
                glyphs.textSize = size
                glyphs.isUnderlineText = run.underline
                glyphs.isStrikeThruText = run.strikethrough
                glyphs.color = color(run.colorArgb ?: 0xFF000000.toInt(), dark)
                glyphs.textScaleX = run.widthScale
                glyphs.letterSpacing = run.spacingPt / (size * run.widthScale)
                val actual = glyphs.measureText(run.text)
                val fullWidth = item.width + item.trimStart + item.trimEnd
                var origin = item.x - item.trimStart
                val mark = run.text.singleOrNull()
                if (mark != null && mark in "“”‘’" && actual < fullWidth * .8f && fullWidth >= size * run.widthScale * .9f) {
                    // Preserve a narrow font's quote and align it toward the enclosed text.
                    if (mark in "“‘") origin += fullWidth - actual
                } else if (actual > 0) {
                    glyphs.textScaleX *= (fullWidth / actual).coerceIn(.65f, 1.5f)
                }
                run.highlightArgb?.let {
                    shape.style = Paint.Style.FILL
                    shape.color = color(it, dark, true)
                    canvas.drawRect(item.x, item.y, item.x + item.width, item.y + size, shape)
                }
                val baseline = item.y + (size - glyphs.ascent() - glyphs.descent()) / 2
                canvas.drawText(run.text, origin, baseline, glyphs)
            }
            is PaperInk.Picture -> {
                val bitmap = images[item.image.mediaKey] ?: continue
                rect.set(item.x, item.y, item.x + item.width, item.y + item.height)
                shape.style = Paint.Style.FILL
                shape.color = android.graphics.Color.WHITE
                canvas.drawBitmap(bitmap, null, rect, shape)
            }
            is PaperInk.Box -> {
                shape.color = color(item.color, dark, item.fill)
                shape.style = if (item.fill) Paint.Style.FILL else Paint.Style.STROKE
                shape.strokeWidth = .6f
                canvas.drawRect(item.x, item.y, item.x + item.width, item.y + item.height, shape)
            }
        }
        canvas.restore()
    }
}
