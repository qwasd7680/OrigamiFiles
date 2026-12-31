package com.origami.files.ui.screens.preview

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import coil3.compose.SubcomposeAsyncImage
import com.origami.files.R
import com.origami.files.data.EpubBook
import com.origami.files.data.EpubContent
import com.origami.files.data.EpubHistory
import com.origami.files.data.EpubPosition
import com.origami.files.data.EpubRecord
import com.origami.files.data.FileItem
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

private enum class ReaderMenu { CONTENTS, HISTORY, INTERVAL }

private data class ReaderError(@StringRes val fallback: Int, val detail: String? = null)

@Composable
internal fun EpubPreviewScreen(
    item: FileItem,
    load: suspend () -> FileItem,
    onClose: () -> Unit,
    onOpenBook: (FileItem) -> Unit,
    onOpenExternal: (FileItem) -> Unit,
) = key(item.path) {
    val context = LocalContext.current
    val history = remember { EpubHistory(context.getSharedPreferences("epub_history", Context.MODE_PRIVATE)) }
    var book by remember { mutableStateOf<EpubBook?>(null) }
    var source by remember { mutableStateOf(item) }
    var error by remember { mutableStateOf<ReaderError?>(null) }
    var position by remember { mutableStateOf(EpubPosition()) }
    var menu by remember { mutableStateOf<ReaderMenu?>(null) }
    var useStyles by remember { mutableStateOf(true) }
    val dismiss = { menu = null }

    LaunchedEffect(Unit) {
        var loaded = false
        try {
            val file = load()
            if (item.isRemoteSmb) {
                source = item.copy(sizeBytes = file.sizeBytes, lastModifiedMs = file.lastModifiedMs)
            }
            loaded = true
            val (opened, saved) = withContext(Dispatchers.IO) {
                EpubBook.open(File(file.path)) to history.get(item)
            }
            if (saved != null && saved.position.chapter in opened.chapters.indices) {
                position = saved.position
                useStyles = saved.useStyles
            }
            book = opened
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = if (loaded) {
                ReaderError(R.string.epub_error)
            } else {
                val detail = if (item.isVirtualZipEntry) e.message?.takeIf { it.isNotBlank() } else null
                ReaderError(R.string.epub_load_error, detail)
            }
        }
    }
    val errorMessage = error?.let { it.detail ?: stringResource(it.fallback) }
    val opened = book
    val title = opened?.title?.ifBlank { null } ?: item.name
    val chapter = opened?.chapters?.get(position.chapter)
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = currentSurfaceColor(SurfaceLevel.PAGE),
        contentColor = AppTheme.colorScheme.onSurface,
    ) {
        Column(
            Modifier.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                GlassCircleButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                    onClick = onClose,
                    useLiveBlur = false,
                )
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = AppText.HEADLINE.style(fontFamily = AppTheme.fontFamily))
                    if (chapter != null) {
                        Text(chapter.label ?: stringResource(R.string.epub_chapter, position.chapter + 1),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, color = AppTheme.colorScheme.onSurfaceVariant,
                            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily))
                    }
                }
                IconToggleButton(
                    checked = useStyles,
                    enabled = opened != null,
                    onCheckedChange = { useStyles = it },
                ) {
                    Icon(Icons.Rounded.Style, stringResource(
                        if (useStyles) R.string.epub_plain_mode else R.string.epub_book_mode,
                    ))
                }
                IconButton(onClick = { menu = ReaderMenu.HISTORY }) {
                    Icon(Icons.Rounded.History, stringResource(R.string.epub_history))
                }
                IconButton(enabled = opened != null, onClick = { menu = ReaderMenu.CONTENTS }) {
                    Icon(Icons.AutoMirrored.Rounded.List, stringResource(R.string.epub_contents))
                }
            }
            when {
                errorMessage != null -> Column(
                    Modifier.weight(1f).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                ) {
                    Text(errorMessage)
                    Button(onClick = { onOpenExternal(source) }) { Text(stringResource(R.string.office_open_external_btn)) }
                }
                opened == null -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { LoadingIndicator() }
                else -> ReaderPages(
                    opened, position, menu, useStyles, onMenu = { menu = it }, onMove = { position = it },
                    onRead = { anchor, page, count ->
                        history.save(EpubRecord(source, title, anchor, opened.chapters.size, page, count, useStyles = useStyles))
                    },
                )
            }
        }
    }
    if (menu == ReaderMenu.HISTORY) {
        ReadingHistoryDialog(history, dismiss) { entry ->
            dismiss()
            if (entry.item.path != item.path || opened == null) onOpenBook(entry.item)
        }
    }
    if (menu == ReaderMenu.CONTENTS && opened != null) {
        ReaderDialog(R.string.epub_contents, dismiss) {
            LazyColumn(state = rememberLazyListState(position.chapter)) {
                items(opened.chapters.size) { index ->
                    val label = opened.chapters[index].label ?: stringResource(R.string.epub_chapter, index + 1)
                    Text(label, color = if (index == position.chapter) AppTheme.colorScheme.primary else AppTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth().clickable {
                            position = EpubPosition(index)
                            dismiss()
                        }.padding(vertical = 14.dp))
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.ReaderPages(
    book: EpubBook,
    position: EpubPosition,
    menu: ReaderMenu?,
    useStyles: Boolean,
    onMenu: (ReaderMenu?) -> Unit,
    onMove: (EpubPosition) -> Unit,
    onRead: (EpubPosition, Int, Int) -> Unit,
) {
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val context = LocalContext.current
    val font = with(LocalDensity.current) { 18.sp.toPx() }
    val zoom = (LocalDensity.current.fontScale * 100).roundToInt()
    val color = AppTheme.colorScheme.onSurface.toArgb()
    var failed by remember(position.chapter, useStyles) { mutableStateOf(false) }
    val styled = useStyles && !failed
    var content by remember(position.chapter, styled) { mutableStateOf<EpubContent?>(null) }
    var script by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(position.chapter, styled) {
        try {
            val chapter = withContext(Dispatchers.IO) { book.readChapter(position.chapter, styled) }
            if (chapter is EpubContent.Styled && script == null) {
                script = withContext(Dispatchers.IO) {
                    context.assets.open("epub-pagination.js").bufferedReader().use { it.readText() }
                }
            }
            content = chapter
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (styled) failed = true else content = EpubContent.Plain(emptyList())
        }
    }
    val plain = content as? EpubContent.Plain
    var layout by remember(content, viewport, zoom, if (plain != null) color else null) {
        mutableStateOf<List<EpubPage>?>(null)
    }
    LaunchedEffect(plain, viewport, font, color) {
        if (plain == null || viewport.width <= 0 || viewport.height <= 0) return@LaunchedEffect
        layout = try {
            withContext(Dispatchers.Default) { paginate(plain.blocks, viewport, font, color) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
    val pages = layout.orEmpty()
    val index = pages.pageIndex(position)
    val page = pages.getOrNull(index)
    val previous = layout?.turn(position, false, book.chapters.lastIndex)
    val next = layout?.turn(position, true, book.chapters.lastIndex)
    var automatic by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(15) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val running = automatic && menu == null && lifecycle == Lifecycle.State.RESUMED
    LaunchedEffect(page, position, layout) {
        if (layout != null && (page == null || next == null)) automatic = false
        if (page != null) {
            val anchor = if (position.offset == Int.MAX_VALUE) position.copy(offset = page.offset) else position
            onRead(anchor, index + 1, pages.size)
        }
    }
    LaunchedEffect(running, seconds, page, next) {
        if (running && page != null && next != null) {
            delay(seconds * 1000L)
            onMove(next)
        }
    }
    if (running) {
        val view = LocalView.current
        DisposableEffect(view) {
            val previousFlag = view.keepScreenOn
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = previousFlag }
        }
    }
    Box(
        Modifier.weight(1f).fillMaxWidth().padding(horizontal = 6.dp, vertical = 16.dp)
            .onSizeChanged { viewport = it },
        contentAlignment = Alignment.Center,
    ) {
        (content as? EpubContent.Styled)?.let { chapter ->
            key(chapter, viewport, zoom) {
                EpubWebView(
                    book, chapter, checkNotNull(script), if (page == null) null else index, zoom,
                    onReady = { layout = it },
                    onFailure = { failed = true },
                )
            }
        }
        when (page) {
            null -> if (layout == null) LoadingIndicator() else Text(stringResource(R.string.epub_chapter_error))
            is EpubPage.Text -> TextPage(page)
            is EpubPage.Image -> key(page) { ImagePage(book, page) }
            is EpubPage.Styled -> Unit
        }
        Box(
            Modifier.matchParentSize().pointerInput(previous, next) {
                var distance = 0f
                detectHorizontalDragGestures(
                    onDragStart = { distance = 0f },
                    onHorizontalDrag = { change, dx -> change.consume(); distance += dx },
                    onDragEnd = {
                        if (distance < -40.dp.toPx()) next?.let(onMove)
                        if (distance > 40.dp.toPx()) previous?.let(onMove)
                    },
                )
            },
        )
    }
    GlassSurface(shape = AppShapes.Full, preset = GlassPreset.PILL, useLiveBlur = false) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(enabled = previous != null, onClick = { previous?.let(onMove) }) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.office_prev_page))
            }
            Text(
                stringResource(R.string.epub_progress, position.chapter + 1, book.chapters.size,
                    if (page != null) index + 1 else 0, pages.size),
                modifier = Modifier.weight(1f), style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                color = AppTheme.colorScheme.onSurfaceVariant,
            )
            IconButton(enabled = next != null, onClick = { next?.let(onMove) }) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.office_next_page))
            }
            FilledIconButton(enabled = automatic || (page != null && next != null), onClick = { automatic = !automatic }) {
                if (automatic) Icon(Icons.Rounded.Pause, stringResource(R.string.epub_pause))
                else Icon(Icons.Rounded.PlayArrow, stringResource(R.string.epub_start))
            }
            TextButton(onClick = { onMenu(ReaderMenu.INTERVAL) }) { Text(stringResource(R.string.epub_seconds, seconds)) }
        }
    }
    if (menu == ReaderMenu.INTERVAL) {
        ReaderDialog(R.string.epub_interval, { onMenu(null) }) {
            LazyColumn {
                items(listOf(5, 10, 15, 20, 30, 45, 60)) { interval ->
                    Row(
                        Modifier.fillMaxWidth().clickable { seconds = interval; onMenu(null) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = seconds == interval, onClick = null)
                        Text(stringResource(R.string.epub_seconds, interval), Modifier.padding(start = 12.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun TextPage(page: EpubPage.Text) {
    val layout = page.layout
    val content = remember(page) {
        AnnotatedString(layout.text.substring(layout.getLineStart(page.firstLine), layout.getLineStart(page.endLine)))
    }
    Canvas(Modifier.fillMaxSize().semantics { text = content }) {
        val top = layout.getLineTop(page.firstLine)
        val bottom = layout.getLineBottom(page.endLine - 1)
        val canvas = drawContext.canvas.nativeCanvas
        canvas.save()
        canvas.clipRect(0, 0, layout.width, bottom - top)
        canvas.translate(0f, -top.toFloat())
        layout.draw(canvas)
        canvas.restore()
    }
}

@Composable
private fun ImagePage(book: EpubBook, page: EpubPage.Image) {
    val bytes by produceState<ByteArray?>(null, page) {
        value = withContext(Dispatchers.IO) { runCatching { book.image(page.block.path) }.getOrDefault(byteArrayOf()) }
    }
    if (bytes == null) {
        LoadingIndicator()
    } else {
        SubcomposeAsyncImage(
            model = bytes,
            contentDescription = page.block.alt,
            modifier = Modifier.fillMaxSize(),
            loading = { Box(contentAlignment = Alignment.Center) { LoadingIndicator() } },
            error = { Text(page.block.alt.ifBlank { stringResource(R.string.epub_chapter_error) }) },
        )
    }
}

@Composable
private fun ReaderDialog(title: Int, dismiss: () -> Unit, content: @Composable () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(title)) },
        text = content,
        confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.common_close)) } },
    )
}

@Composable
private fun ReadingHistoryDialog(history: EpubHistory, dismiss: () -> Unit, open: (EpubRecord) -> Unit) {
    var entries by remember { mutableStateOf(history.recent()) }
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    ReaderDialog(R.string.epub_history, dismiss) {
        if (entries.isEmpty()) Text(stringResource(R.string.epub_empty_history))
        else LazyColumn {
            items(entries, key = { it.item.path }) { record ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { open(record) }.padding(vertical = 12.dp)) {
                        Text(record.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = AppText.SUBHEADLINE.style(emphasized = true))
                        Text(stringResource(R.string.epub_progress, record.position.chapter + 1, record.chapterCount,
                            record.page, record.pageCount), color = AppTheme.colorScheme.primary)
                        Text(dateFormat.format(Date(record.updatedAt)), style = AppText.CAPTION1.style())
                    }
                    IconButton(onClick = {
                        history.remove(record.item)
                        entries = entries - record
                    }) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.common_delete)) }
                }
            }
        }
    }
}
