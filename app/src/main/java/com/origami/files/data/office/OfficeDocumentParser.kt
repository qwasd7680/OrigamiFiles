package com.origami.files.data.office

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.io.File
import java.io.FileInputStream
import java.util.Locale

object OfficeDocumentParser {

    fun parse(file: File, extension: String = file.extension): Result<ParsedDocument> = runCatching {
        require(file.exists() && file.isFile) { AppStrings.get(R.string.err_office_file_missing) }
        val ext = extension.lowercase(Locale.US).removePrefix(".")
        val header = ByteArray(8)
        val readCount = FileInputStream(file).use { it.read(header) }
        val isZip = readCount >= 4 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() && header[3] == 0x04.toByte()
        val isOle = readCount >= 8 && LegacyOleParser.isOle2(header)

        when (ext) {
            "xlsx", "xlsm" -> {
                if (isOle) LegacyOleParser.parseXls(file)
                else XlsxParser.parse(file)
            }
            "xls" -> {
                if (isZip) XlsxParser.parse(file)
                else LegacyOleParser.parseXls(file)
            }
            "csv" -> CsvParser.parse(file, isTsv = false)
            "tsv" -> CsvParser.parse(file, isTsv = true)
            "ods" -> OdfParser.parseOds(file)
            "docx" -> {
                if (isOle) LegacyOleParser.parseDoc(file)
                else DocxParser.parse(file)
            }
            "doc" -> {
                if (isZip) DocxParser.parse(file)
                else LegacyOleParser.parseDoc(file)
            }
            "odt" -> OdfParser.parseOdt(file)
            "rtf" -> RtfParser.parse(file)
            "pptx" -> {
                if (isOle) LegacyOleParser.parsePpt(file)
                else PptxParser.parse(file)
            }
            "ppt" -> {
                if (isZip) PptxParser.parse(file)
                else LegacyOleParser.parsePpt(file)
            }
            "odp" -> OdfParser.parseOdp(file)
            else -> throw IllegalStateException(AppStrings.get(R.string.err_office_unsupported, ext))
        }
    }
}
