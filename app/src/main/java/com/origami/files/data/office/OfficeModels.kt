package com.origami.files.data.office

enum class DocAlign { LEFT, CENTER, RIGHT, JUSTIFY }
enum class DocVerticalAlign { TOP, CENTER, BOTTOM }

data class DocPageLayout(
    val widthPt: Float = 595.3f,
    val heightPt: Float = 841.9f,
    val marginTopPt: Float = 56f,
    val marginRightPt: Float = 56f,
    val marginBottomPt: Float = 56f,
    val marginLeftPt: Float = 56f,
)

data class DocRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strikethrough: Boolean = false,
    val colorArgb: Int? = null,
    val highlightArgb: Int? = null,
    val fontSizeSp: Float? = null,
    val fontFamily: String? = null,
    val isSuperscript: Boolean = false,
    val isSubscript: Boolean = false,
    val latinPunctuation: Boolean = false,
    val spacingPt: Float = 0f,
    val widthScale: Float = 1f,
    val kernFromPt: Float? = null,
    val baselineShiftPt: Float = 0f,
    val eastAsianLanguage: String? = null,
    val snapToGrid: Boolean = true,
)

data class DocTableCell(
    val blocks: List<DocBlock>,
    val backgroundArgb: Int? = null,
    val colSpan: Int = 1,
    val rowSpan: Int = 1,
    val widthPt: Float? = null,
    val borderColorArgb: Int? = null,
    val verticalAlign: DocVerticalAlign = DocVerticalAlign.TOP,
    val isVerticalMergeContinuation: Boolean = false,
)

data class DocTableRow(
    val cells: List<DocTableCell>,
    val isHeader: Boolean = false,
)

sealed interface DocBlock {
    data class Heading(
        val level: Int,
        val runs: List<DocRun>,
        val alignment: DocAlign = DocAlign.LEFT,
        val spaceBeforePt: Float? = null,
        val spaceAfterPt: Float? = null,
        val lineHeightRatio: Float? = null,
    ) : DocBlock

    data class Paragraph(
        val runs: List<DocRun>,
        val alignment: DocAlign = DocAlign.LEFT,
        val listMarker: String? = null,
        val indentLevel: Int = 0,
        val spaceBeforePt: Float? = null,
        val spaceAfterPt: Float? = null,
        val lineHeightRatio: Float? = null,
        val firstLineIndentPt: Float? = null,
        val leftIndentPt: Float? = null,
        val backgroundArgb: Int? = null,
        val borderLeftColorArgb: Int? = null,
        val borderBottomColorArgb: Int? = null,
    ) : DocBlock

    data class Table(
        val rows: List<DocTableRow>,
        val columnWidthsPt: List<Float> = emptyList(),
        val borderColorArgb: Int? = null,
    ) : DocBlock

    data class Image(
        val mediaKey: String,
        val altText: String? = null,
        val widthPt: Float? = null,
        val heightPt: Float? = null,
        val alignment: DocAlign = DocAlign.CENTER,
        val anchor: WordAnchor? = null,
        val effects: WordImageEffects = WordImageEffects(),
    ) : DocBlock

    data object PageBreak : DocBlock
    data object ColumnBreak : DocBlock
    data object Divider : DocBlock
}

data class SheetCell(
    val text: String,
    val isNumeric: Boolean = false,
    val bold: Boolean = false,
    val backgroundArgb: Int? = null,
    val textColorArgb: Int? = null,
    val formula: String? = null,
)

data class MergedCellRange(
    val startRow: Int,
    val startCol: Int,
    val endRow: Int,
    val endCol: Int,
)

data class SheetData(
    val name: String,
    val rows: List<List<SheetCell>>,
    val columnCount: Int,
    val mergedCells: List<MergedCellRange> = emptyList(),
    val colWidthsDp: List<Float> = emptyList(),
    val truncated: Boolean = false,
)

sealed interface SlideElement {
    val x: Float
    val y: Float
    val w: Float
    val h: Float

    data class TextBox(
        override val x: Float,
        override val y: Float,
        override val w: Float,
        override val h: Float,
        val paragraphs: List<DocBlock.Paragraph>,
        val fillArgb: Int? = null,
        val strokeArgb: Int? = null,
        val cornerRadiusFraction: Float = 0f,
        val verticalAlignCenter: Boolean = false,
    ) : SlideElement

    data class Picture(
        override val x: Float,
        override val y: Float,
        override val w: Float,
        override val h: Float,
        val mediaKey: String,
    ) : SlideElement

    data class Table(
        override val x: Float,
        override val y: Float,
        override val w: Float,
        override val h: Float,
        val rows: List<DocTableRow>,
    ) : SlideElement

    data class Shape(
        override val x: Float,
        override val y: Float,
        override val w: Float,
        override val h: Float,
        val fillArgb: Int? = null,
        val strokeArgb: Int? = null,
        val isEllipse: Boolean = false,
        val cornerRadiusFraction: Float = 0f,
    ) : SlideElement
}

data class SlideData(
    val index: Int,
    val backgroundArgb: Int? = null,
    val backgroundImageKey: String? = null,
    val elements: List<SlideElement>,
    val notes: String? = null,
)

sealed interface ParsedDocument {
    val subtitle: String
    val isLegacyFallback: Boolean

    data class Word(
        val blocks: List<DocBlock>,
        val imageBytes: Map<String, ByteArray> = emptyMap(),
        override val subtitle: String,
        override val isLegacyFallback: Boolean = false,
        val pageLayout: DocPageLayout = DocPageLayout(),
        val headerBlocks: List<DocBlock> = emptyList(),
        val footerBlocks: List<DocBlock> = emptyList(),
        val sections: List<WordSection> = emptyList(),
    ) : ParsedDocument

    data class Spreadsheet(
        val sheets: List<SheetData>,
        override val subtitle: String,
        override val isLegacyFallback: Boolean = false,
    ) : ParsedDocument

    data class Presentation(
        val slides: List<SlideData>,
        val aspectRatio: Float = 16f / 9f,
        val imageBytes: Map<String, ByteArray> = emptyMap(),
        override val subtitle: String,
        override val isLegacyFallback: Boolean = false,
    ) : ParsedDocument
}

object OfficeFormats {
    val wordExtensions = setOf("docx", "doc", "odt", "rtf")
    val spreadsheetExtensions = setOf("xlsx", "xlsm", "xls", "csv", "tsv", "ods")
    val presentationExtensions = setOf("pptx", "ppt", "odp")
    val previewableExtensions = wordExtensions + spreadsheetExtensions + presentationExtensions
    val legacyBinaryExtensions = setOf("doc", "xls", "ppt")

    fun isPreviewable(ext: String): Boolean = ext.lowercase().removePrefix(".") in previewableExtensions

    fun isLegacyBinary(ext: String): Boolean = ext.lowercase().removePrefix(".") in legacyBinaryExtensions

    fun formatBadge(ext: String): String = ext.lowercase().removePrefix(".").uppercase().ifEmpty { "DOC" }
}
