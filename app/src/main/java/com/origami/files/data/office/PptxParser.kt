package com.origami.files.data.office

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import com.origami.files.data.office.OfficeXmlUtils.MAX_IMAGE_BYTES
import com.origami.files.data.office.OfficeXmlUtils.MAX_TOTAL_IMAGE_BYTES
import com.origami.files.data.office.OfficeXmlUtils.attr
import com.origami.files.data.office.OfficeXmlUtils.childElements
import com.origami.files.data.office.OfficeXmlUtils.descendantElements
import com.origami.files.data.office.OfficeXmlUtils.firstChildElement
import com.origami.files.data.office.OfficeXmlUtils.localNameCompat
import com.origami.files.data.office.OfficeXmlUtils.relAttr
import org.w3c.dom.Element
import java.io.File
import java.util.zip.ZipFile

internal object PptxParser {

    private const val DEFAULT_WIDTH_EMU = 12_192_000f // 13.333 in (16:9)
    private const val DEFAULT_HEIGHT_EMU = 6_858_000f // 7.5 in

    private val DEFAULT_THEME = mapOf(
        "dk1" to 0xFF000000.toInt(),
        "lt1" to 0xFFFFFFFF.toInt(),
        "dk2" to 0xFF1F497D.toInt(),
        "lt2" to 0xFFEEECE1.toInt(),
        "tx1" to 0xFF000000.toInt(),
        "bg1" to 0xFFFFFFFF.toInt(),
        "tx2" to 0xFF1F497D.toInt(),
        "bg2" to 0xFFEEECE1.toInt(),
        "accent1" to 0xFF4472C4.toInt(),
        "accent2" to 0xFFED7D31.toInt(),
        "accent3" to 0xFFA5A5A5.toInt(),
        "accent4" to 0xFFFFC000.toInt(),
        "accent5" to 0xFF5B9BD5.toInt(),
        "accent6" to 0xFF70AD47.toInt(),
        "hlink" to 0xFF0563C1.toInt(),
    )

    fun parse(file: File): ParsedDocument.Presentation {
        ZipFile(file).use { zip ->
            val presDoc = OfficeXmlUtils.parseXmlEntry(zip, "ppt/presentation.xml")
                ?: throw IllegalStateException(AppStrings.get(R.string.err_pptx_invalid))
            val presRoot = presDoc.documentElement
            val presRels = OfficeXmlUtils.parseRels(zip, "ppt/_rels/presentation.xml.rels")
            val theme = parseTheme(zip)

            val sldSz = presRoot.firstChildElement("sldSz")
            val slideW = sldSz?.attr("cx")?.toFloatOrNull()?.takeIf { it > 0f } ?: DEFAULT_WIDTH_EMU
            val slideH = sldSz?.attr("cy")?.toFloatOrNull()?.takeIf { it > 0f } ?: DEFAULT_HEIGHT_EMU
            val aspectRatio = (slideW / slideH).coerceIn(0.6f, 2.4f)

            val mediaBytes = mutableMapOf<String, ByteArray>()
            var imageBudgetUsed = 0

            fun loadMedia(baseDir: String, target: String): String? {
                val resolved = OfficeXmlUtils.resolveRelativePath(baseDir, target)
                if (resolved in mediaBytes) return resolved
                if (imageBudgetUsed >= MAX_TOTAL_IMAGE_BYTES) return null
                val bytes = runCatching { OfficeXmlUtils.findEntryBytes(zip, resolved, MAX_IMAGE_BYTES) }.getOrNull() ?: return null
                if (imageBudgetUsed + bytes.size > MAX_TOTAL_IMAGE_BYTES) return null
                mediaBytes[resolved] = bytes
                imageBudgetUsed += bytes.size
                return resolved
            }

            val slideIds = presRoot.firstChildElement("sldIdLst")?.childElements("sldId").orEmpty()
            val slidePaths = if (slideIds.isNotEmpty()) {
                slideIds.mapNotNull { el ->
                    val rid = el.relAttr("id") ?: return@mapNotNull null
                    val target = presRels[rid]?.first ?: return@mapNotNull null
                    OfficeXmlUtils.resolveRelativePath("ppt", target)
                }
            } else {
                zip.entries().asSequence()
                    .map { OfficeXmlUtils.normalizeZipPath(it.name) }
                    .filter { it.matches(Regex("ppt/slides/slide\\d+\\.xml", RegexOption.IGNORE_CASE)) }
                    .sortedBy { Regex("\\d+").find(it)?.value?.toIntOrNull() ?: 0 }
                    .toList()
            }

            val slides = slidePaths.mapIndexedNotNull { idx, slidePath ->
                val slideDoc = OfficeXmlUtils.parseXmlEntry(zip, slidePath) ?: return@mapIndexedNotNull null
                val slideDir = slidePath.substringBeforeLast('/', "")
                val slideFileName = slidePath.substringAfterLast('/')
                val slideRels = OfficeXmlUtils.parseRels(zip, "$slideDir/_rels/$slideFileName.rels")
                val notes = readSpeakerNotes(zip, slideDir, slideRels)

                val cSld = slideDoc.documentElement.firstChildElement("cSld")
                val bgEl = cSld?.firstChildElement("bg")?.firstChildElement("bgPr")
                val bgColor = resolveFillColor(bgEl, theme)
                val bgImgRid = bgEl?.firstChildElement("blipFill")?.firstChildElement("blip")?.relAttr("embed")
                val bgImgKey = bgImgRid?.let { slideRels[it]?.first }?.let { loadMedia(slideDir, it) }

                val spTree = cSld?.firstChildElement("spTree")
                val elements = mutableListOf<SlideElement>()
                if (spTree != null) {
                    parseShapeTree(
                        container = spTree,
                        offsetX = 0f,
                        offsetY = 0f,
                        scaleX = 1f,
                        scaleY = 1f,
                        slideW = slideW,
                        slideH = slideH,
                        theme = theme,
                        slideDir = slideDir,
                        rels = slideRels,
                        loadMedia = ::loadMedia,
                        out = elements,
                    )
                }

                SlideData(
                    index = idx,
                    backgroundArgb = bgColor,
                    backgroundImageKey = bgImgKey,
                    elements = elements,
                    notes = notes,
                )
            }

            if (slides.isEmpty()) {
                throw IllegalStateException(AppStrings.get(R.string.err_pptx_empty))
            }

            return ParsedDocument.Presentation(
                slides = slides,
                aspectRatio = aspectRatio,
                imageBytes = mediaBytes,
                subtitle = buildString {
                    append(AppStrings.get(R.string.office_sub_pptx, slides.size))
                    if (mediaBytes.isNotEmpty()) append(AppStrings.get(R.string.office_sub_images_suffix, mediaBytes.size))
                },
            )
        }
    }

    private fun parseTheme(zip: ZipFile): Map<String, Int> {
        val doc = OfficeXmlUtils.parseXmlEntry(zip, "ppt/theme/theme1.xml") ?: return DEFAULT_THEME
        val clrScheme = doc.documentElement.descendantElements("clrScheme").firstOrNull() ?: return DEFAULT_THEME
        val result = DEFAULT_THEME.toMutableMap()
        for (el in clrScheme.childElements()) {
            val name = el.localNameCompat()
            val srgb = el.firstChildElement("srgbClr")?.attr("val")
            val sys = el.firstChildElement("sysClr")?.attr("lastClr")
            val color = OfficeXmlUtils.parseHexColorArgb(srgb ?: sys) ?: continue
            result[name] = color
        }
        result["dk1"]?.let { result["tx1"] = it }
        result["lt1"]?.let { result["bg1"] = it }
        result["dk2"]?.let { result["tx2"] = it }
        result["lt2"]?.let { result["bg2"] = it }
        return result
    }

    private fun resolveColorNode(colorParent: Element?, theme: Map<String, Int>): Int? {
        if (colorParent == null) return null
        val srgb = colorParent.firstChildElement("srgbClr")
        val scheme = colorParent.firstChildElement("schemeClr")
        val sys = colorParent.firstChildElement("sysClr")
        val node = srgb ?: scheme ?: sys ?: return null
        val base = when (node.localNameCompat()) {
            "srgbClr" -> OfficeXmlUtils.parseHexColorArgb(node.attr("val"))
            "schemeClr" -> theme[node.attr("val")]
            "sysClr" -> OfficeXmlUtils.parseHexColorArgb(node.attr("lastClr"))
            else -> null
        } ?: return null

        var argb = base
        node.firstChildElement("lumMod")?.attr("val")?.toDoubleOrNull()?.let { mod ->
            val factor = mod / 100000.0
            if (factor < 1.0) argb = OfficeXmlUtils.applyTint(argb, -(1.0 - factor))
        }
        node.firstChildElement("lumOff")?.attr("val")?.toDoubleOrNull()?.let { off ->
            val factor = off / 100000.0
            if (factor > 0.0) argb = OfficeXmlUtils.applyTint(argb, factor)
        }
        node.firstChildElement("tint")?.attr("val")?.toDoubleOrNull()?.let { tint ->
            argb = OfficeXmlUtils.applyTint(argb, tint / 100000.0)
        }
        node.firstChildElement("shade")?.attr("val")?.toDoubleOrNull()?.let { shade ->
            argb = OfficeXmlUtils.applyTint(argb, -(1.0 - shade / 100000.0))
        }
        node.firstChildElement("alpha")?.attr("val")?.toDoubleOrNull()?.let { alpha ->
            val a = ((alpha / 100000.0) * 255.0).toInt().coerceIn(0, 255)
            argb = (a shl 24) or (argb and 0x00FFFFFF)
        }
        return argb
    }

    private fun resolveFillColor(spPr: Element?, theme: Map<String, Int>): Int? {
        if (spPr == null) return null
        if (spPr.firstChildElement("noFill") != null) return null
        return resolveColorNode(spPr.firstChildElement("solidFill"), theme)
            ?: spPr.firstChildElement("gradFill")?.firstChildElement("gsLst")?.firstChildElement("gs")
                ?.let { resolveColorNode(it, theme) }
    }

    private fun readSpeakerNotes(
        zip: ZipFile,
        slideDir: String,
        rels: Map<String, Pair<String, String>>,
    ): String? {
        val notesTarget = rels.values.firstOrNull { (_, type) ->
            type.contains("notesSlide", ignoreCase = true)
        }?.first ?: return null
        val notesPath = OfficeXmlUtils.resolveRelativePath(slideDir, notesTarget)
        val notesDoc = OfficeXmlUtils.parseXmlEntry(zip, notesPath) ?: return null
        val lines = notesDoc.documentElement.descendantElements("p").mapNotNull { p ->
            val text = p.descendantElements("t").joinToString("") { it.textContent ?: "" }.trim()
            if (text.isEmpty() || text.all { it.isDigit() }) null else text
        }
        return lines.joinToString("\n").takeIf { it.isNotBlank() }
    }

    private fun parseShapeTree(
        container: Element,
        offsetX: Float,
        offsetY: Float,
        scaleX: Float,
        scaleY: Float,
        slideW: Float,
        slideH: Float,
        theme: Map<String, Int>,
        slideDir: String,
        rels: Map<String, Pair<String, String>>,
        loadMedia: (String, String) -> String?,
        out: MutableList<SlideElement>,
    ) {
        for (child in container.childElements()) {
            when (child.localNameCompat()) {
                "sp" -> parseShape(child, offsetX, offsetY, scaleX, scaleY, slideW, slideH, theme)?.let(out::add)
                "pic" -> parsePicture(child, offsetX, offsetY, scaleX, scaleY, slideW, slideH, slideDir, rels, loadMedia)?.let(out::add)
                "graphicFrame" -> parseTableFrame(child, offsetX, offsetY, scaleX, scaleY, slideW, slideH, theme)?.let(out::add)
                "grpSp" -> {
                    val xfrm = child.firstChildElement("grpSpPr")?.firstChildElement("xfrm")
                    val offX = xfrm?.firstChildElement("off")?.attr("x")?.toFloatOrNull() ?: 0f
                    val offY = xfrm?.firstChildElement("off")?.attr("y")?.toFloatOrNull() ?: 0f
                    val extX = xfrm?.firstChildElement("ext")?.attr("cx")?.toFloatOrNull() ?: 0f
                    val extY = xfrm?.firstChildElement("ext")?.attr("cy")?.toFloatOrNull() ?: 0f
                    val chOffX = xfrm?.firstChildElement("chOff")?.attr("x")?.toFloatOrNull() ?: offX
                    val chOffY = xfrm?.firstChildElement("chOff")?.attr("y")?.toFloatOrNull() ?: offY
                    val chExtX = xfrm?.firstChildElement("chExt")?.attr("cx")?.toFloatOrNull()?.takeIf { it > 0f } ?: extX
                    val chExtY = xfrm?.firstChildElement("chExt")?.attr("cy")?.toFloatOrNull()?.takeIf { it > 0f } ?: extY

                    val nextScaleX = if (extX > 0f && chExtX > 0f) scaleX * (extX / chExtX) else scaleX
                    val nextScaleY = if (extY > 0f && chExtY > 0f) scaleY * (extY / chExtY) else scaleY
                    val nextOffX = offsetX + offX * scaleX - chOffX * nextScaleX
                    val nextOffY = offsetY + offY * scaleY - chOffY * nextScaleY
                    parseShapeTree(child, nextOffX, nextOffY, nextScaleX, nextScaleY, slideW, slideH, theme, slideDir, rels, loadMedia, out)
                }
            }
        }
    }

    private fun readRect(
        xfrm: Element?,
        offsetX: Float,
        offsetY: Float,
        scaleX: Float,
        scaleY: Float,
        slideW: Float,
        slideH: Float,
    ): FloatArray? {
        if (xfrm == null) return null
        val off = xfrm.firstChildElement("off") ?: return null
        val ext = xfrm.firstChildElement("ext") ?: return null
        val x = (offsetX + (off.attr("x")?.toFloatOrNull() ?: 0f) * scaleX) / slideW
        val y = (offsetY + (off.attr("y")?.toFloatOrNull() ?: 0f) * scaleY) / slideH
        val w = ((ext.attr("cx")?.toFloatOrNull() ?: 0f) * scaleX) / slideW
        val h = ((ext.attr("cy")?.toFloatOrNull() ?: 0f) * scaleY) / slideH
        if (w <= 0.002f || h <= 0.002f) return null
        return floatArrayOf(
            x.coerceIn(-0.1f, 1f),
            y.coerceIn(-0.1f, 1f),
            w.coerceIn(0.005f, 1.1f),
            h.coerceIn(0.005f, 1.1f),
        )
    }

    private fun parseShape(
        sp: Element,
        offsetX: Float,
        offsetY: Float,
        scaleX: Float,
        scaleY: Float,
        slideW: Float,
        slideH: Float,
        theme: Map<String, Int>,
    ): SlideElement? {
        val spPr = sp.firstChildElement("spPr")
        val rect = readRect(spPr?.firstChildElement("xfrm"), offsetX, offsetY, scaleX, scaleY, slideW, slideH)
            ?: return null
        val fill = resolveFillColor(spPr, theme)
        val stroke = resolveFillColor(spPr?.firstChildElement("ln"), theme)
        val prst = spPr?.firstChildElement("prstGeom")?.attr("prst").orEmpty()
        val isEllipse = prst == "ellipse" || prst == "oval"
        val corner = if (prst == "roundRect") 0.14f else 0f

        val txBody = sp.firstChildElement("txBody")
        val verticalCenter = txBody?.firstChildElement("bodyPr")?.attr("anchor") == "ctr"
        val paragraphs = txBody?.childElements("p")?.mapNotNull { p ->
            parseDrawingParagraph(p, theme)
        }.orEmpty()

        return if (paragraphs.isNotEmpty()) {
            SlideElement.TextBox(
                x = rect[0], y = rect[1], w = rect[2], h = rect[3],
                paragraphs = paragraphs,
                fillArgb = fill,
                strokeArgb = stroke,
                cornerRadiusFraction = corner,
                verticalAlignCenter = verticalCenter,
            )
        } else if (fill != null || stroke != null) {
            SlideElement.Shape(
                x = rect[0], y = rect[1], w = rect[2], h = rect[3],
                fillArgb = fill,
                strokeArgb = stroke,
                isEllipse = isEllipse,
                cornerRadiusFraction = corner,
            )
        } else null
    }

    private fun parseDrawingParagraph(p: Element, theme: Map<String, Int>): DocBlock.Paragraph? {
        val pPr = p.firstChildElement("pPr")
        val align = when (pPr?.attr("algn")) {
            "ctr" -> DocAlign.CENTER
            "r" -> DocAlign.RIGHT
            "just" -> DocAlign.JUSTIFY
            else -> DocAlign.LEFT
        }
        val bullet = when {
            pPr?.firstChildElement("buNone") != null -> null
            pPr?.firstChildElement("buChar") != null -> pPr.firstChildElement("buChar")?.attr("char") ?: "•"
            pPr?.firstChildElement("buAutoNum") != null -> "•"
            else -> null
        }
        val runs = mutableListOf<DocRun>()
        for (child in p.childElements()) {
            when (child.localNameCompat()) {
                "r" -> {
                    val text = child.firstChildElement("t")?.textContent ?: ""
                    if (text.isEmpty()) continue
                    val rPr = child.firstChildElement("rPr")
                    val bold = rPr?.attr("b") == "1" || rPr?.attr("b") == "true"
                    val italic = rPr?.attr("i") == "1" || rPr?.attr("i") == "true"
                    val underline = rPr?.attr("u") != null && rPr.attr("u") != "none"
                    val color = resolveColorNode(rPr?.firstChildElement("solidFill"), theme)
                    val szPt = rPr?.attr("sz")?.toFloatOrNull()?.div(100f)
                    runs.add(DocRun(text = text, bold = bold, italic = italic, underline = underline, colorArgb = color, fontSizeSp = szPt))
                }
                "br" -> runs.add(DocRun("\n"))
            }
        }
        if (runs.isEmpty() || runs.all { it.text.isBlank() }) return null
        return DocBlock.Paragraph(runs = runs, alignment = align, listMarker = bullet)
    }

    private fun parsePicture(
        pic: Element,
        offsetX: Float,
        offsetY: Float,
        scaleX: Float,
        scaleY: Float,
        slideW: Float,
        slideH: Float,
        slideDir: String,
        rels: Map<String, Pair<String, String>>,
        loadMedia: (String, String) -> String?,
    ): SlideElement.Picture? {
        val spPr = pic.firstChildElement("spPr")
        val rect = readRect(spPr?.firstChildElement("xfrm"), offsetX, offsetY, scaleX, scaleY, slideW, slideH)
            ?: return null
        val rid = pic.firstChildElement("blipFill")?.firstChildElement("blip")?.relAttr("embed") ?: return null
        val target = rels[rid]?.first ?: return null
        val key = loadMedia(slideDir, target) ?: return null
        return SlideElement.Picture(rect[0], rect[1], rect[2], rect[3], key)
    }

    private fun parseTableFrame(
        frame: Element,
        offsetX: Float,
        offsetY: Float,
        scaleX: Float,
        scaleY: Float,
        slideW: Float,
        slideH: Float,
        theme: Map<String, Int>,
    ): SlideElement.Table? {
        val rect = readRect(frame.firstChildElement("xfrm"), offsetX, offsetY, scaleX, scaleY, slideW, slideH)
            ?: return null
        val tbl = frame.descendantElements("tbl").firstOrNull() ?: return null
        val rows = tbl.childElements("tr").mapIndexedNotNull { rIdx, tr ->
            val cells = tr.childElements("tc").map { tc ->
                val bg = resolveFillColor(tc.firstChildElement("tcPr"), theme)
                val paragraphs = tc.firstChildElement("txBody")?.childElements("p")?.mapNotNull { p ->
                    parseDrawingParagraph(p, theme)
                }.orEmpty()
                DocTableCell(blocks = paragraphs, backgroundArgb = bg)
            }
            if (cells.isEmpty()) null else DocTableRow(cells = cells, isHeader = rIdx == 0)
        }
        return if (rows.isEmpty()) null else SlideElement.Table(rect[0], rect[1], rect[2], rect[3], rows)
    }
}
