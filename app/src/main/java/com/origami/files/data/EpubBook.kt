package com.origami.files.data

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import org.jsoup.select.NodeVisitor
import java.io.DataInputStream
import java.io.File
import java.net.URLDecoder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

internal data class EpubChapter(val path: String, val label: String?, val image: Boolean)

internal sealed interface EpubContent {
    class Styled(val path: String, val html: String, val fixed: Boolean) : EpubContent
    class Plain(val blocks: List<EpubBlock>) : EpubContent
}

internal data class EpubResource(val mime: String, val bytes: ByteArray)

private val headingTags = setOf("h1", "h2", "h3", "h4", "h5", "h6")

internal sealed interface EpubBlock {
    data class Text(val value: String, val headings: List<IntRange> = emptyList()) : EpubBlock
    data class Image(val path: String, val alt: String) : EpubBlock
}

// The spine determines reading order. Only parse the current chapter and fetch images on demand.
internal class EpubBook private constructor(
    private val file: File,
    val title: String,
    val chapters: List<EpubChapter>,
    private val resources: Map<String, String>,
) {
    companion object {
        fun open(file: File): EpubBook = ZipFile(file).use { zip ->
            val container = zip.document("META-INF/container.xml")
            val opf = container.tags("rootfile").firstNotNullOf { resolve("", it.attr("full-path")) }
            val pkg = zip.document(opf)
            val title = pkg.tags("title").firstOrNull()?.text().orEmpty().take(256)
            val manifest = pkg.tags("item").associateBy { it.attr("id") }
            val nav = manifest.values.find { "nav" in it.attr("properties").split(' ') }
                ?: manifest.values.find { it.attr("media-type") == "application/x-dtbncx+xml" }
            val labels = resolve(opf, nav?.attr("href").orEmpty())?.let { path ->
                runCatching { zip.labels(path) }.getOrNull()
            }.orEmpty()
            val spine = pkg.tags("itemref").filter { it.attr("linear") != "no" }
            val chapters = spine.mapNotNull { ref ->
                val item = manifest[ref.attr("idref")] ?: return@mapNotNull null
                val path = resolve(opf, item.attr("href")) ?: return@mapNotNull null
                if (zip.getEntry(path) == null) return@mapNotNull null
                val type = item.attr("media-type")
                EpubChapter(path, labels[path], type.startsWith("image/") && type != "image/svg+xml")
            }
            require(chapters.isNotEmpty())
            val resources = buildMap {
                for (item in manifest.values) {
                    val path = resolve(opf, item.attr("href")) ?: continue
                    resourceMime(path, item.attr("media-type"))?.let { put(path, it) }
                }
            }
            EpubBook(file, title, chapters, resources)
        }
    }

    fun readChapter(index: Int, useStyles: Boolean): EpubContent {
        val chapter = chapters[index]
        if (chapter.image) return EpubContent.Plain(listOf(EpubBlock.Image(chapter.path, chapter.label.orEmpty())))
        return ZipFile(file).use { zip ->
            val doc = zip.document(chapter.path, html = true)
            if (useStyles && doc.needsBookLayout()) {
                return@use doc.readerHtml(chapter.path)
            }
            doc.select("script, style, iframe, object, [hidden], rt, rp").remove()
            val blocks = mutableListOf<EpubBlock>()
            val text = StringBuilder()
            val headings = mutableListOf<IntRange>()
            var headingStart = -1
            fun lineBreak() {
                if (text.isNotEmpty() && text.last() != '\n') text.append('\n')
            }
            fun flush() {
                val value = text.toString().trimEnd()
                if (value.isNotBlank()) blocks.add(EpubBlock.Text(value, headings.toList()))
                text.clear()
                headings.clear()
                headingStart = -1
            }
            doc.body().traverse(object : NodeVisitor {
                override fun head(node: Node, depth: Int) {
                    when (node) {
                        is TextNode -> {
                            val content = node.text()
                            if (text.lastOrNull()?.isWhitespace() != false) text.append(content.trimStart(' '))
                            else text.append(content)
                        }
                        is Element -> when (node.normalName()) {
                            "img", "image" -> {
                                val src = node.attr("src").ifEmpty { node.attr("href") }.ifEmpty { node.attr("xlink:href") }
                                val path = resolve(chapter.path, src)
                                if (path != null && zip.getEntry(path) != null) {
                                    flush()
                                    blocks.add(EpubBlock.Image(path, node.attr("alt")))
                                } else text.append(node.attr("alt"))
                            }
                            "br" -> lineBreak()
                            in headingTags -> {
                                lineBreak()
                                headingStart = text.length
                            }
                            else -> if (node.isBlock) lineBreak()
                        }
                    }
                }
                override fun tail(node: Node, depth: Int) {
                    if (node !is Element) return
                    if (headingStart >= 0 && node.normalName() in headingTags) {
                        if (text.length > headingStart) headings.add(headingStart until text.length)
                        headingStart = -1
                    }
                    if (node.isBlock) lineBreak()
                }
            })
            flush()
            EpubContent.Plain(blocks)
        }
    }

    fun image(path: String): ByteArray = ZipFile(file).use { it.bytes(path, 16 * 1024 * 1024) }

    // WebView has already resolved relative references and decoded the URL path once.
    fun resource(path: String): EpubResource? {
        if ('\\' in path || '\u0000' in path || path.split('/').any { it.isEmpty() || it == "." || it == ".." }) return null
        val mime = resources[path] ?: resourceMime(path, "") ?: return null
        val limit = if (mime == "text/css") 2 * 1024 * 1024 else 16 * 1024 * 1024
        return ZipFile(file).use { zip ->
            val entry = zip.getEntry(path) ?: return@use null
            if (entry.size !in 1..limit.toLong()) return@use null
            EpubResource(mime, zip.bytes(entry, limit))
        }
    }
}

private fun Document.tags(name: String) = getAllElements().filter {
    it.normalName().substringAfterLast(':') == name
}

private fun ZipFile.labels(path: String): Map<String, String> = buildMap {
    val doc = document(path)
    for (link in doc.tags("a") + doc.tags("content")) {
        val target = resolve(path, link.attr("href").ifEmpty { link.attr("src") }) ?: continue
        val label = if (link.hasAttr("src")) link.parent()?.selectFirst("navLabel")?.text() else link.text()
        if (!label.isNullOrBlank()) putIfAbsent(target, label.take(256))
    }
}

// Resolve only within the ZIP. Preserve literal '+' in URI paths and reject external references.
private fun resolve(base: String, href: String): String? {
    val raw = href.substringBefore('#').substringBefore('?')
    if (raw.isBlank() || raw.startsWith('/') || ':' in raw.substringBefore('/')) return null
    val decoded = try {
        URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
    } catch (_: IllegalArgumentException) {
        return null
    }
    val parts = mutableListOf<String>()
    for (part in (base.substringBeforeLast('/', "") + "/" + decoded).split('/')) {
        when (part) {
            "", "." -> Unit
            ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.lastIndex)
            else -> parts.add(part)
        }
    }
    return parts.joinToString("/").ifEmpty { null }
}

private fun ZipFile.document(path: String, html: Boolean = false): Document {
    val parser = if (html) Parser.htmlParser() else Parser.xmlParser()
    return Jsoup.parse(bytes(path, 4 * 1024 * 1024).inputStream(), null, "", parser.setMaxDepth(128))
}

private fun ZipFile.bytes(path: String, limit: Int): ByteArray = bytes(requireNotNull(getEntry(path)), limit)

private fun ZipFile.bytes(entry: ZipEntry, limit: Int): ByteArray {
    require(entry.size in 1..limit.toLong())
    val result = ByteArray(entry.size.toInt())
    DataInputStream(getInputStream(entry)).use { it.readFully(result) }
    return result
}
