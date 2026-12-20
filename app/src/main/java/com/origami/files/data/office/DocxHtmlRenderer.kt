package com.origami.files.data.office

import java.util.Base64
import java.util.Locale

/**
 * Pure-Kotlin HTML/CSS renderer turning a [ParsedDocument.Word] into a self-contained,
 * zero-JS, zero-network paginated document suitable for a sandboxed offline WebView.
 */
object DocxHtmlRenderer {

    fun render(
        doc: ParsedDocument.Word,
        darkMode: Boolean = false,
        fontScale: Float = 1.0f,
    ): String {
        val layout = doc.pageLayout
        val deskBg = if (darkMode) "#121214" else "#ECEEF2"
        val paperBg = if (darkMode) "#1C1C20" else "#FFFFFF"
        val textColor = if (darkMode) "#ECECEF" else "#1F2329"
        val mutedColor = if (darkMode) "#9A9AA6" else "#646A73"
        val borderColor = if (darkMode) "#3A3A44" else "#D0D7DE"
        val headerRowBg = if (darkMode) "#262833" else "#F2F5F9"
        val shadow = if (darkMode) "0 6px 24px rgba(0,0,0,0.45)" else "0 4px 20px rgba(0,0,0,0.10)"

        val scale = fontScale.coerceIn(0.75f, 1.8f)
        val pageWidthPx = (layout.widthPt * 1.15f).toInt().coerceIn(480, 1280)
        val padTop = (layout.marginTopPt * 0.85f).toInt().coerceIn(18, 84)
        val padRight = (layout.marginRightPt * 0.85f).toInt().coerceIn(18, 80)
        val padBottom = (layout.marginBottomPt * 0.85f).toInt().coerceIn(18, 84)
        val padLeft = (layout.marginLeftPt * 0.85f).toInt().coerceIn(18, 80)

        val pages = splitIntoPages(doc.blocks)

        return buildString(16_384) {
            append("<!DOCTYPE html><html lang=\"zh-CN\"><head><meta charset=\"UTF-8\">")
            append("<meta name=\"viewport\" content=\"width=")
            append(pageWidthPx + 24)
            append(", initial-scale=1.0, minimum-scale=0.35, maximum-scale=4.0, user-scalable=yes\">")
            append("<style>")
            append(
                """
                * { box-sizing: border-box; }
                html, body {
                    margin: 0;
                    padding: 0;
                    background: $deskBg;
                    color: $textColor;
                    font-family: "Noto Sans SC", "PingFang SC", "Microsoft YaHei", -apple-system, Roboto, sans-serif;
                    font-size: ${formatNum(11f * scale)}pt;
                    line-height: 1.62;
                    -webkit-text-size-adjust: 100%;
                    word-wrap: break-word;
                    overflow-wrap: break-word;
                }
                .desk {
                    padding: 14px 12px 28px 12px;
                    display: flex;
                    flex-direction: column;
                    align-items: center;
                    gap: 16px;
                }
                .page {
                    width: ${pageWidthPx}px;
                    max-width: ${pageWidthPx}px;
                    min-height: ${(pageWidthPx * 1.15f).toInt()}px;
                    background: $paperBg;
                    box-shadow: $shadow;
                    border-radius: 4px;
                    padding: ${padTop}px ${padRight}px ${padBottom}px ${padLeft}px;
                }
                .hf {
                    color: $mutedColor;
                    font-size: ${formatNum(9f * scale)}pt;
                    padding-bottom: 8px;
                    margin-bottom: 12px;
                    border-bottom: 1px solid $borderColor;
                }
                .hf-footer {
                    border-bottom: none;
                    border-top: 1px solid $borderColor;
                    padding-top: 8px;
                    padding-bottom: 0;
                    margin-top: 16px;
                    margin-bottom: 0;
                }
                h1, h2, h3, h4, h5, h6 {
                    margin: 12pt 0 6pt 0;
                    font-weight: 700;
                    line-height: 1.35;
                    color: $textColor;
                }
                h1 { font-size: ${formatNum(20f * scale)}pt; }
                h2 { font-size: ${formatNum(16f * scale)}pt; }
                h3 { font-size: ${formatNum(13.5f * scale)}pt; }
                h4 { font-size: ${formatNum(12f * scale)}pt; }
                h5, h6 { font-size: ${formatNum(11f * scale)}pt; }
                p {
                    margin: 0 0 6pt 0;
                }
                .list-p {
                    display: flex;
                    align-items: flex-start;
                    gap: 6pt;
                }
                .list-marker {
                    flex: 0 0 auto;
                    color: ${if (darkMode) "#90B4FF" else "#1A56DB"};
                    font-weight: 600;
                    min-width: 14pt;
                }
                .list-body {
                    flex: 1 1 auto;
                    min-width: 0;
                }
                .img-wrap {
                    margin: 8pt 0;
                }
                .img-wrap img {
                    max-width: 100%;
                    height: auto;
                    display: inline-block;
                    border-radius: 2px;
                }
                .img-alt {
                    font-size: ${formatNum(8.5f * scale)}pt;
                    color: $mutedColor;
                    margin-top: 3pt;
                }
                table.doc-tbl {
                    width: 100%;
                    border-collapse: collapse;
                    margin: 10pt 0;
                    table-layout: auto;
                    font-size: ${formatNum(9.5f * scale)}pt;
                }
                table.doc-tbl td, table.doc-tbl th {
                    border: 1px solid $borderColor;
                    padding: 5pt 7pt;
                    vertical-align: top;
                    word-break: break-word;
                }
                table.doc-tbl th {
                    background: $headerRowBg;
                    font-weight: 700;
                }
                table.doc-tbl td p:last-child, table.doc-tbl th p:last-child {
                    margin-bottom: 0;
                }
                hr.divider {
                    border: none;
                    border-top: 1px solid $borderColor;
                    margin: 10pt 0;
                }
                .page-num {
                    text-align: right;
                    font-size: ${formatNum(8.5f * scale)}pt;
                    color: $mutedColor;
                    margin-top: 12pt;
                }
                """.trimIndent(),
            )
            append("</style></head><body><div class=\"desk\">")

            for ((pageIdx, pageBlocks) in pages.withIndex()) {
                append("<section class=\"page\">")
                if (doc.headerBlocks.isNotEmpty() && pageIdx == 0) {
                    append("<div class=\"hf\">")
                    for (b in doc.headerBlocks) renderBlock(b, doc.imageBytes, darkMode, scale, this)
                    append("</div>")
                }
                for (block in pageBlocks) {
                    renderBlock(block, doc.imageBytes, darkMode, scale, this)
                }
                if (doc.footerBlocks.isNotEmpty() && pageIdx == pages.lastIndex) {
                    append("<div class=\"hf hf-footer\">")
                    for (b in doc.footerBlocks) renderBlock(b, doc.imageBytes, darkMode, scale, this)
                    append("</div>")
                }
                if (pages.size > 1) {
                    append("<div class=\"page-num\">${pageIdx + 1} / ${pages.size}</div>")
                }
                append("</section>")
            }

            append("</div></body></html>")
        }
    }

    private fun splitIntoPages(blocks: List<DocBlock>): List<List<DocBlock>> {
        val pages = mutableListOf<List<DocBlock>>()
        var current = mutableListOf<DocBlock>()
        for (b in blocks) {
            if (b is DocBlock.PageBreak) {
                if (current.isNotEmpty()) {
                    pages.add(current)
                    current = mutableListOf()
                }
            } else {
                current.add(b)
            }
        }
        if (current.isNotEmpty() || pages.isEmpty()) pages.add(current)
        return pages
    }

    private fun renderBlock(
        block: DocBlock,
        imageBytes: Map<String, ByteArray>,
        darkMode: Boolean,
        scale: Float,
        out: StringBuilder,
    ) {
        when (block) {
            is DocBlock.Heading -> {
                val tag = "h${block.level.coerceIn(1, 6)}"
                val style = buildString {
                    append("text-align:${block.alignment.toCss()};")
                    block.spaceBeforePt?.let { append("margin-top:${formatNum(it)}pt;") }
                    block.spaceAfterPt?.let { append("margin-bottom:${formatNum(it)}pt;") }
                    block.lineHeightRatio?.let { append("line-height:${formatNum(it)};") }
                }
                out.append("<$tag style=\"$style\">")
                renderRuns(block.runs, darkMode, scale, out)
                out.append("</$tag>")
            }
            is DocBlock.Paragraph -> {
                val style = buildString {
                    append("text-align:${block.alignment.toCss()};")
                    block.spaceBeforePt?.let { append("margin-top:${formatNum(it)}pt;") }
                    block.spaceAfterPt?.let { append("margin-bottom:${formatNum(it)}pt;") }
                    block.lineHeightRatio?.let { append("line-height:${formatNum(it)};") }
                    val leftTotal = (block.leftIndentPt ?: 0f) + (block.indentLevel * 14f)
                    if (leftTotal > 0f) append("margin-left:${formatNum(leftTotal)}pt;")
                    if (block.listMarker == null && block.firstLineIndentPt != null && block.firstLineIndentPt > 0f) {
                        append("text-indent:${formatNum(block.firstLineIndentPt)}pt;")
                    }
                    block.backgroundArgb?.let { bg ->
                        val hex = adaptCssColor(bg, darkMode, isBackground = true)
                        if (hex != null) append("background:$hex;padding:4pt 6pt;border-radius:3px;")
                    }
                    block.borderLeftColorArgb?.let { c ->
                        val hex = adaptCssColor(c, darkMode, isBackground = false)
                        if (hex != null) append("border-left:3px solid $hex;padding-left:8pt;")
                    }
                    block.borderBottomColorArgb?.let { c ->
                        val hex = adaptCssColor(c, darkMode, isBackground = false)
                        if (hex != null) append("border-bottom:1px solid $hex;padding-bottom:3pt;")
                    }
                }
                if (block.listMarker != null) {
                    out.append("<div class=\"list-p\" style=\"$style\"><span class=\"list-marker\">")
                    out.append(escapeHtml(block.listMarker))
                    out.append("</span><div class=\"list-body\">")
                    renderRuns(block.runs, darkMode, scale, out)
                    out.append("</div></div>")
                } else {
                    out.append("<p style=\"$style\">")
                    renderRuns(block.runs, darkMode, scale, out)
                    out.append("</p>")
                }
            }
            is DocBlock.Table -> {
                val tblBorder = block.borderColorArgb?.let { adaptCssColor(it, darkMode, isBackground = false) }
                out.append("<table class=\"doc-tbl\">")
                if (block.columnWidthsPt.isNotEmpty()) {
                    val total = block.columnWidthsPt.sum().coerceAtLeast(1f)
                    out.append("<colgroup>")
                    for (w in block.columnWidthsPt) {
                        val pct = ((w / total) * 100f).coerceIn(3f, 95f)
                        out.append("<col style=\"width:${formatNum(pct)}%\">")
                    }
                    out.append("</colgroup>")
                }
                out.append("<tbody>")
                for (row in block.rows) {
                    out.append("<tr>")
                    for (cell in row.cells) {
                        if (cell.isVerticalMergeContinuation) continue
                        val tag = if (row.isHeader) "th" else "td"
                        out.append("<$tag")
                        if (cell.colSpan > 1) out.append(" colspan=\"${cell.colSpan}\"")
                        if (cell.rowSpan > 1) out.append(" rowspan=\"${cell.rowSpan}\"")
                        val cStyle = buildString {
                            cell.backgroundArgb?.let { bg ->
                                adaptCssColor(bg, darkMode, isBackground = true)?.let { append("background:$it;") }
                            }
                            val bColor = cell.borderColorArgb?.let { adaptCssColor(it, darkMode, isBackground = false) } ?: tblBorder
                            if (bColor != null) append("border-color:$bColor;")
                            append("vertical-align:${cell.verticalAlign.toCss()};")
                        }
                        if (cStyle.isNotEmpty()) out.append(" style=\"$cStyle\"")
                        out.append(">")
                        for (cb in cell.blocks) {
                            renderBlock(cb, imageBytes, darkMode, scale, out)
                        }
                        out.append("</$tag>")
                    }
                    out.append("</tr>")
                }
                out.append("</tbody></table>")
            }
            is DocBlock.Image -> {
                val bytes = imageBytes[block.mediaKey] ?: return
                val mime = detectImageMime(block.mediaKey, bytes)
                val b64 = Base64.getEncoder().encodeToString(bytes)
                val sizeStyle = buildString {
                    if (block.widthPt != null) {
                        append("width:${formatNum((block.widthPt * 1.15f).coerceAtLeast(16f))}px;max-width:100%;height:auto;")
                    } else {
                        append("max-width:100%;height:auto;")
                    }
                }
                out.append("<div class=\"img-wrap\" style=\"text-align:${block.alignment.toCss()};\">")
                out.append("<img src=\"data:$mime;base64,$b64\" alt=\"${escapeHtml(block.altText.orEmpty())}\" style=\"$sizeStyle\">")
                if (!block.altText.isNullOrBlank()) {
                    out.append("<div class=\"img-alt\">${escapeHtml(block.altText)}</div>")
                }
                out.append("</div>")
            }
            DocBlock.Divider -> out.append("<hr class=\"divider\">")
            DocBlock.PageBreak -> Unit
        }
    }

    private fun renderRuns(
        runs: List<DocRun>,
        darkMode: Boolean,
        scale: Float,
        out: StringBuilder,
    ) {
        for (run in runs) {
            val style = buildString {
                if (run.bold) append("font-weight:700;")
                if (run.italic) append("font-style:italic;")
                val dec = buildList {
                    if (run.underline) add("underline")
                    if (run.strikethrough) add("line-through")
                }
                if (dec.isNotEmpty()) append("text-decoration:${dec.joinToString(" ")};")
                run.colorArgb?.let { c ->
                    adaptCssColor(c, darkMode, isBackground = false)?.let { append("color:$it;") }
                }
                run.highlightArgb?.let { bg ->
                    adaptCssColor(bg, darkMode, isBackground = true)?.let { append("background:$it;padding:0 1px;") }
                }
                run.fontSizeSp?.let { sz ->
                    append("font-size:${formatNum((sz * scale).coerceIn(6f, 48f))}pt;")
                }
                run.fontFamily?.takeIf { it.isNotBlank() }?.let { fam ->
                    val safeFam = fam.replace("\"", "").replace("'", "").replace(";", "")
                    if (safeFam.isNotBlank()) {
                        append("font-family:\"${escapeHtml(safeFam)}\",\"Noto Sans SC\",sans-serif;")
                    }
                }
            }
            val escaped = escapeHtml(run.text).replace("\n", "<br>")
            val wrapped = when {
                run.isSuperscript -> "<sup>$escaped</sup>"
                run.isSubscript -> "<sub>$escaped</sub>"
                else -> escaped
            }
            if (style.isNotEmpty()) {
                out.append("<span style=\"$style\">$wrapped</span>")
            } else {
                out.append(wrapped)
            }
        }
    }

    private fun DocAlign.toCss(): String = when (this) {
        DocAlign.LEFT -> "left"
        DocAlign.CENTER -> "center"
        DocAlign.RIGHT -> "right"
        DocAlign.JUSTIFY -> "justify"
    }

    private fun DocVerticalAlign.toCss(): String = when (this) {
        DocVerticalAlign.TOP -> "top"
        DocVerticalAlign.CENTER -> "middle"
        DocVerticalAlign.BOTTOM -> "bottom"
    }

    internal fun escapeHtml(raw: String): String = buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }

    private fun adaptCssColor(argb: Int, darkMode: Boolean, isBackground: Boolean): String? {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        val lum = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
        if (darkMode) {
            if (isBackground && lum > 0.85) return null
            if (!isBackground && lum < 0.12) return "#ECECEF"
        }
        return String.format(Locale.US, "#%02X%02X%02X", r, g, b)
    }

    private fun formatNum(value: Float): String =
        String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')

    internal fun detectImageMime(path: String, bytes: ByteArray): String {
        val ext = path.substringAfterLast('.', "").lowercase(Locale.US)
        return when (ext) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            "svg" -> "image/svg+xml"
            else -> when {
                bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() -> "image/png"
                bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
                bytes.size >= 3 && bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() -> "image/gif"
                else -> "image/png"
            }
        }
    }
}
