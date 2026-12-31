package com.origami.files.data.font

import android.graphics.Typeface
import com.origami.files.data.FileItem
import com.origami.files.i18n.AppStrings
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal class FontPreview(val typeface: Typeface, val info: FontInfo)

internal class FontDocument private constructor(
    private val source: File,
    private val locale: Locale,
    private val offsets: List<Long>,
    val names: List<String?>,
) {
    suspend fun read(index: Int): FontPreview = withContext(Dispatchers.IO) {
        RandomAccessFile(source, "r").use { file ->
            val info = FontInspector.read(file, locale, offsets[index])
            file.seek(0L)
            val face = requireNotNull(Typeface.Builder(file.fd).setTtcIndex(index).build())
            FontPreview(face, info)
        }
    }

    companion object {
        suspend fun <T> use(item: FileItem, cacheDir: File, block: suspend (FontDocument) -> T): T =
            withContext(Dispatchers.IO) {
                val locale = AppStrings.activeLocale()
                val job = currentCoroutineContext()
                WebFontDecoder.use(File(item.path), cacheDir) { source ->
                    val document = RandomAccessFile(source, "r").use { file ->
                        val offsets = FontInspector.faceOffsets(file)
                        // Do not construct a Typeface or a full character map for every CJK face.
                        val names = if (offsets.size == 1) listOf(null) else offsets.map { offset ->
                            job.ensureActive()
                            val info = FontInspector.read(file, locale, offset, nameOnly = true)
                            info.fullName ?: listOfNotNull(info.family, info.style).joinToString(" ").ifBlank { null }
                        }
                        FontDocument(source, locale, offsets, names)
                    }
                    block(document)
                }
            }
    }
}
