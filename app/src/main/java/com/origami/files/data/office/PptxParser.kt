package com.origami.files.data.office

import com.origami.files.R
import com.origami.files.data.office.OfficeXmlUtils.MAX_RECURSION_DEPTH
import com.origami.files.data.office.OfficeXmlUtils.attr
import com.origami.files.data.office.OfficeXmlUtils.childElements
import com.origami.files.data.office.OfficeXmlUtils.descendantElements
import com.origami.files.data.office.OfficeXmlUtils.firstChildElement
import com.origami.files.data.office.OfficeXmlUtils.localNameCompat
import com.origami.files.data.office.OfficeXmlUtils.relAttr
import com.origami.files.i18n.AppStrings
import org.w3c.dom.Element
import java.io.File
import java.util.zip.ZipFile

internal object PptxParser {
    private const val DEFAULT_WIDTH_EMU = 12_192_000f
    private const val DEFAULT_HEIGHT_EMU = 6_858_000f
    private val SLIDE_XML_REGEX = Regex("ppt/slides/slide\\d+\\.xml", RegexOption.IGNORE_CASE)
    private val DIGITS_REGEX = Regex("\\d+")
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

    fun parse(file: File): ParsedDocument.Presentation = ZipFile(file).use { zip ->
        val presRoot = OfficeXmlUtils.parseXmlEntry(zip, "ppt/presentation.xml")?.documentElement
            ?: throw IllegalStateException(AppStrings.get(R.string.err_pptx_invalid))
        val presRels = OfficeXmlUtils.parseRels(zip, "ppt/_rels/presentation.xml.rels")
        val theme = OfficeXmlUtils.parseThemeColorMap(zip, "ppt/theme/theme1.xml", DEFAULT_THEME)
        val sldSz = presRoot.firstChildElement("sldSz")
        val slideW = sldSz?.attr("cx")?.toFloatOrNull()?.takeIf { it > 0f } ?: DEFAULT_WIDTH_EMU
        val slideH = sldSz?.attr("cy")?.toFloatOrNull()?.takeIf { it > 0f } ?: DEFAULT_HEIGHT_EMU
        val mediaBytes = mutableMapOf<String, ByteArray>()
        val budget = IntArray(1)
        val loadMedia: (String, String) -> String? = { dir, target ->
            OfficeXmlUtils.loadZipImage(
                zip = zip,
                baseDir = dir,
                target = target,
                mediaBytes = mediaBytes,
                budgetUsed = budget,
            )
        }
        val slideIds = presRoot.firstChildElement("sldIdLst")?.childElements("sldId").orEmpty()
        val slidePaths = if (slideIds.isNotEmpty()) {
            slideIds.mapNotNull { el ->
                val relId = el.relAttr("id") ?: return@mapNotNull null
                presRels[relId]?.first?.let { OfficeXmlUtils.resolveRelativePath("ppt", it) }
            }
        } else {
            zip.entries().asSequence()
                .map { OfficeXmlUtils.normalizeZipPath(it.name) }
                .filter(SLIDE_XML_REGEX::matches)
                .sortedBy { DIGITS_REGEX.find(it)?.value?.toIntOrNull() ?: 0 }
                .toList()
        }
        val slides = slidePaths.mapIndexedNotNull { idx, path ->
            val doc = OfficeXmlUtils.parseXmlEntry(zip, path) ?: return@mapIndexedNotNull null
            val dir = path.substringBeforeLast('/', "")
            val rels = OfficeXmlUtils.parseRels(zip, "$dir/_rels/${path.substringAfterLast('/')}.rels")
            val cSld = doc.documentElement.firstChildElement("cSld")
            val bgEl = cSld?.firstChildElement("bg")?.firstChildElement("bgPr")
            val bgImgKey = bgEl?.firstChildElement("blipFill")
                ?.firstChildElement("blip")
                ?.relAttr("embed")
                ?.let { rels[it]?.first }
                ?.let { loadMedia(dir, it) }
            val elements = mutableListOf<SlideElement>()
            cSld?.firstChildElement("spTree")?.let {
                parseShapeTree(
                    container = it,
                    ox = 0f,
                    oy = 0f,
                    sx = 1f,
                    sy = 1f,
                    sw = slideW,
                    sh = slideH,
                    theme = theme,
                    slideDir = dir,
                    rels = rels,
                    loadMedia = loadMedia,
                    out = elements,
                    depth = 0,
                )
            }
            SlideData(
                index = idx,
                backgroundArgb = resolveFillColor(bgEl, theme),
                backgroundImageKey = bgImgKey,
                elements = elements,
                notes = readSpeakerNotes(zip, dir, rels),
            )
        }
        if (slides.isEmpty()) throw IllegalStateException(AppStrings.get(R.string.err_pptx_empty))
        val sub = buildString {
            append(AppStrings.get(R.string.office_sub_pptx, slides.size))
            if (mediaBytes.isNotEmpty()) {
                append(AppStrings.get(R.string.office_sub_images_suffix, mediaBytes.size))
            }
        }
        ParsedDocument.Presentation(
            slides = slides,
            aspectRatio = (slideW / slideH).coerceIn(0.6f, 2.4f),
            imageBytes = mediaBytes,
            subtitle = sub,
        )
    }

    private fun resolveColorNode(colorParent: Element?, theme: Map<String, Int>): Int? {
        val node = colorParent?.let {
            it.firstChildElement("srgbClr")
                ?: it.firstChildElement("schemeClr")
                ?: it.firstChildElement("sysClr")
        } ?: return null
        var argb = when (node.localNameCompat()) {
            "srgbClr" -> OfficeXmlUtils.parseHexColorArgb(node.attr("val"))
            "schemeClr" -> theme[node.attr("val")]
            "sysClr" -> OfficeXmlUtils.parseHexColorArgb(node.attr("lastClr"))
            else -> null
        } ?: return null
        node.firstChildElement("lumMod")?.attr("val")?.toDoubleOrNull()?.let {
            if (it / 100000.0 < 1.0) argb = OfficeXmlUtils.applyTint(argb, -(1.0 - it / 100000.0))
        }
        node.firstChildElement("lumOff")?.attr("val")?.toDoubleOrNull()?.let {
            if (it / 100000.0 > 0.0) argb = OfficeXmlUtils.applyTint(argb, it / 100000.0)
        }
        node.firstChildElement("tint")?.attr("val")?.toDoubleOrNull()?.let {
            argb = OfficeXmlUtils.applyTint(argb, it / 100000.0)
        }
        node.firstChildElement("shade")?.attr("val")?.toDoubleOrNull()?.let {
            argb = OfficeXmlUtils.applyTint(argb, -(1.0 - it / 100000.0))
        }
        node.firstChildElement("alpha")?.attr("val")?.toDoubleOrNull()?.let {
            val alpha = ((it / 100000.0) * 255.0).toInt().coerceIn(0, 255)
            argb = (alpha shl 24) or (argb and 0x00FFFFFF)
        }
        return argb
    }

    private fun resolveFillColor(spPr: Element?, theme: Map<String, Int>): Int? =
        if (spPr == null || spPr.firstChildElement("noFill") != null) {
            null
        } else {
            resolveColorNode(spPr.firstChildElement("solidFill"), theme)
                ?: spPr.firstChildElement("gradFill")
                    ?.firstChildElement("gsLst")
                    ?.firstChildElement("gs")
                    ?.let { resolveColorNode(it, theme) }
        }

    private fun readSpeakerNotes(
        zip: ZipFile,
        slideDir: String,
        rels: Map<String, Pair<String, String>>,
    ): String? {
        val target = rels.values.firstOrNull { (_, type) -> type.contains("notesSlide", true) }?.first
            ?: return null
        val doc = OfficeXmlUtils.parseXmlEntry(zip, OfficeXmlUtils.resolveRelativePath(slideDir, target))
            ?: return null
        return doc.documentElement.descendantElements("p").mapNotNull { p ->
            p.descendantElements("t")
                .joinToString("") { it.textContent ?: "" }
                .trim()
                .takeIf { it.isNotEmpty() && !it.all(Char::isDigit) }
        }.joinToString("\n").takeIf(String::isNotBlank)
    }

    private fun parseShapeTree(
        container: Element,
        ox: Float,
        oy: Float,
        sx: Float,
        sy: Float,
        sw: Float,
        sh: Float,
        theme: Map<String, Int>,
        slideDir: String,
        rels: Map<String, Pair<String, String>>,
        loadMedia: (String, String) -> String?,
        out: MutableList<SlideElement>,
        depth: Int,
    ) {
        if (depth > MAX_RECURSION_DEPTH) return
        for (child in container.childElements()) {
            when (child.localNameCompat()) {
                "sp" -> parseShape(
                    sp = child,
                    ox = ox,
                    oy = oy,
                    sx = sx,
                    sy = sy,
                    sw = sw,
                    sh = sh,
                    theme = theme,
                )?.let(out::add)
                "pic" -> parsePicture(
                    pic = child,
                    ox = ox,
                    oy = oy,
                    sx = sx,
                    sy = sy,
                    sw = sw,
                    sh = sh,
                    dir = slideDir,
                    rels = rels,
                    loadMedia = loadMedia,
                )?.let(out::add)
                "graphicFrame" -> parseTableFrame(
                    frame = child,
                    ox = ox,
                    oy = oy,
                    sx = sx,
                    sy = sy,
                    sw = sw,
                    sh = sh,
                    theme = theme,
                )?.let(out::add)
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
                    val nsx = if (extX > 0f && chExtX > 0f) sx * (extX / chExtX) else sx
                    val nsy = if (extY > 0f && chExtY > 0f) sy * (extY / chExtY) else sy
                    parseShapeTree(
                        container = child,
                        ox = ox + offX * sx - chOffX * nsx,
                        oy = oy + offY * sy - chOffY * nsy,
                        sx = nsx,
                        sy = nsy,
                        sw = sw,
                        sh = sh,
                        theme = theme,
                        slideDir = slideDir,
                        rels = rels,
                        loadMedia = loadMedia,
                        out = out,
                        depth = depth + 1,
                    )
                }
            }
        }
    }

    private fun readRect(
        xfrm: Element?,
        ox: Float,
        oy: Float,
        sx: Float,
        sy: Float,
        sw: Float,
        sh: Float,
    ): FloatArray? {
        val off = xfrm?.firstChildElement("off") ?: return null
        val ext = xfrm.firstChildElement("ext") ?: return null
        val w = ((ext.attr("cx")?.toFloatOrNull() ?: 0f) * sx) / sw
        val h = ((ext.attr("cy")?.toFloatOrNull() ?: 0f) * sy) / sh
        if (w <= 0.002f || h <= 0.002f) return null
        val x = (ox + (off.attr("x")?.toFloatOrNull() ?: 0f) * sx) / sw
        val y = (oy + (off.attr("y")?.toFloatOrNull() ?: 0f) * sy) / sh
        return floatArrayOf(
            x.coerceIn(-0.1f, 1f),
            y.coerceIn(-0.1f, 1f),
            w.coerceIn(0.005f, 1.1f),
            h.coerceIn(0.005f, 1.1f),
        )
    }

    private fun parseShape(
        sp: Element,
        ox: Float,
        oy: Float,
        sx: Float,
        sy: Float,
        sw: Float,
        sh: Float,
        theme: Map<String, Int>,
    ): SlideElement? {
        val spPr = sp.firstChildElement("spPr")
        val r = readRect(
            xfrm = spPr?.firstChildElement("xfrm"),
            ox = ox,
            oy = oy,
            sx = sx,
            sy = sy,
            sw = sw,
            sh = sh,
        ) ?: return null
        val fill = resolveFillColor(spPr, theme)
        val stroke = resolveFillColor(spPr?.firstChildElement("ln"), theme)
        val prst = spPr?.firstChildElement("prstGeom")?.attr("prst").orEmpty()
        val corner = if (prst == "roundRect") 0.14f else 0f
        val txBody = sp.firstChildElement("txBody")
        val ps = txBody?.childElements("p")?.mapNotNull { parseDrawingParagraph(it, theme) }.orEmpty()
        return when {
            ps.isNotEmpty() -> SlideElement.TextBox(
                x = r[0],
                y = r[1],
                w = r[2],
                h = r[3],
                paragraphs = ps,
                fillArgb = fill,
                strokeArgb = stroke,
                cornerRadiusFraction = corner,
                verticalAlignCenter = txBody?.firstChildElement("bodyPr")?.attr("anchor") == "ctr",
            )
            fill != null || stroke != null -> SlideElement.Shape(
                x = r[0],
                y = r[1],
                w = r[2],
                h = r[3],
                fillArgb = fill,
                strokeArgb = stroke,
                isEllipse = prst == "ellipse" || prst == "oval",
                cornerRadiusFraction = corner,
            )
            else -> null
        }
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
        val runs = p.childElements().mapNotNull { ch ->
            when (ch.localNameCompat()) {
                "r" -> ch.firstChildElement("t")?.textContent?.takeIf(String::isNotEmpty)?.let { text ->
                    val rPr = ch.firstChildElement("rPr")
                    DocRun(
                        text = text,
                        bold = rPr?.attr("b") == "1" || rPr?.attr("b") == "true",
                        italic = rPr?.attr("i") == "1" || rPr?.attr("i") == "true",
                        underline = rPr?.attr("u") != null && rPr.attr("u") != "none",
                        colorArgb = resolveColorNode(rPr?.firstChildElement("solidFill"), theme),
                        fontSizeSp = rPr?.attr("sz")?.toFloatOrNull()?.div(100f),
                    )
                }
                "br" -> DocRun(text = "\n")
                else -> null
            }
        }
        return if (runs.isEmpty() || runs.all { it.text.isBlank() }) {
            null
        } else {
            DocBlock.Paragraph(runs = runs, alignment = align, listMarker = bullet)
        }
    }

    private fun parsePicture(
        pic: Element,
        ox: Float,
        oy: Float,
        sx: Float,
        sy: Float,
        sw: Float,
        sh: Float,
        dir: String,
        rels: Map<String, Pair<String, String>>,
        loadMedia: (String, String) -> String?,
    ): SlideElement.Picture? {
        val r = readRect(
            xfrm = pic.firstChildElement("spPr")?.firstChildElement("xfrm"),
            ox = ox,
            oy = oy,
            sx = sx,
            sy = sy,
            sw = sw,
            sh = sh,
        ) ?: return null
        val rid = pic.firstChildElement("blipFill")?.firstChildElement("blip")?.relAttr("embed") ?: return null
        val key = loadMedia(dir, rels[rid]?.first ?: return null) ?: return null
        return SlideElement.Picture(x = r[0], y = r[1], w = r[2], h = r[3], mediaKey = key)
    }

    private fun parseTableFrame(
        frame: Element,
        ox: Float,
        oy: Float,
        sx: Float,
        sy: Float,
        sw: Float,
        sh: Float,
        theme: Map<String, Int>,
    ): SlideElement.Table? {
        val r = readRect(
            xfrm = frame.firstChildElement("xfrm"),
            ox = ox,
            oy = oy,
            sx = sx,
            sy = sy,
            sw = sw,
            sh = sh,
        ) ?: return null
        val tbl = frame.descendantElements("tbl").firstOrNull() ?: return null
        val rows = tbl.childElements("tr").mapIndexedNotNull { rIdx, tr ->
            tr.childElements("tc").map { tc ->
                val blocks = tc.firstChildElement("txBody")?.childElements("p")
                    ?.mapNotNull { parseDrawingParagraph(it, theme) }.orEmpty()
                DocTableCell(
                    blocks = blocks,
                    backgroundArgb = resolveFillColor(tc.firstChildElement("tcPr"), theme),
                )
            }.takeIf { it.isNotEmpty() }?.let { DocTableRow(cells = it, isHeader = rIdx == 0) }
        }
        return if (rows.isEmpty()) null else SlideElement.Table(x = r[0], y = r[1], w = r[2], h = r[3], rows = rows)
    }
}
