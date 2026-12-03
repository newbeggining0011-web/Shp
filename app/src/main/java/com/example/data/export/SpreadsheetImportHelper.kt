package com.example.data.export

import android.content.Context
import android.net.Uri
import android.util.Xml
import com.example.core.util.InputValidator
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.ZipInputStream

data class ImportedSpreadsheetPreview(
    val headers: List<String>,
    val rows: List<List<String>>,
    val warnings: List<String>
)

/**
 * Parses CSV or XLSX files safely offline as untrusted input (neutralizing formula prefixes).
 */
class SpreadsheetImportHelper(private val context: Context) {

    fun parseUri(uri: Uri, fileNameHint: String = ""): ImportedSpreadsheetPreview {
        val mime = context.contentResolver.getType(uri).orEmpty()
        val isXlsx = mime.contains("spreadsheetml", ignoreCase = true) ||
            fileNameHint.endsWith(".xlsx", ignoreCase = true)
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            if (isXlsx) parseXlsx(stream) else parseCsv(stream)
        } ?: throw IllegalStateException("Unable to read selected file")
    }

    fun parseCsv(input: InputStream): ImportedSpreadsheetPreview {
        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
        val parsedRows = mutableListOf<List<String>>()
        val warnings = mutableListOf<String>()
        var lineIdx = 0
        reader.forEachLine { line ->
            lineIdx++
            if (line.isNotBlank() && parsedRows.size < 2000) {
                val rawCells = splitCsvLine(line)
                val safeCells = rawCells.map { cell ->
                    val sanitized = InputValidator.sanitizeSpreadsheetCell(cell)
                    if (sanitized != cell.trim()) {
                        warnings.add("Row $lineIdx: neutralized formula prefix")
                    }
                    sanitized
                }
                parsedRows.add(safeCells)
            }
        }
        require(parsedRows.isNotEmpty()) { "Imported file contains no rows" }
        return ImportedSpreadsheetPreview(
            headers = parsedRows.first(),
            rows = parsedRows.drop(1),
            warnings = warnings.distinct().take(10)
        )
    }

    private fun splitCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (ch == '"') {
                if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                    cur.append('"')
                    i++
                } else {
                    inQuotes = !inQuotes
                }
            } else if (ch == ',' && !inQuotes) {
                result.add(cur.toString())
                cur.clear()
            } else {
                cur.append(ch)
            }
            i++
        }
        result.add(cur.toString())
        return result
    }

    private fun parseXlsx(input: InputStream): ImportedSpreadsheetPreview {
        val sharedStrings = mutableListOf<String>()
        var sheetBytes: ByteArray? = null

        ZipInputStream(input).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                when (entry.name) {
                    "xl/sharedStrings.xml" -> sharedStrings.addAll(parseSharedStrings(zis.readBytes()))
                    "xl/worksheets/sheet1.xml" -> sheetBytes = zis.readBytes()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val bytes = sheetBytes ?: throw IllegalArgumentException("No worksheet found in XLSX file")
        val rows = parseSheetXml(bytes, sharedStrings)
        require(rows.isNotEmpty()) { "Imported XLSX contains no rows" }
        return ImportedSpreadsheetPreview(
            headers = rows.first(),
            rows = rows.drop(1),
            warnings = emptyList()
        )
    }

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val list = mutableListOf<String>()
        val parser = Xml.newPullParser()
        parser.setInput(xmlBytes.inputStream(), "UTF-8")
        var inSi = false
        val sb = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> if (parser.name == "si") {
                    inSi = true
                    sb.clear()
                }
                XmlPullParser.TEXT -> if (inSi) sb.append(parser.text)
                XmlPullParser.END_TAG -> if (parser.name == "si") {
                    list.add(InputValidator.sanitizeSpreadsheetCell(sb.toString()))
                    inSi = false
                }
            }
            event = parser.next()
        }
        return list
    }

    private fun parseSheetXml(xmlBytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val parser = Xml.newPullParser()
        parser.setInput(xmlBytes.inputStream(), "UTF-8")
        var currentRow = mutableListOf<String>()
        var cellType = ""
        var cellRef = ""
        var inValue = false
        var inInlineText = false
        val textBuf = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "row" -> currentRow = mutableListOf()
                    "c" -> {
                        cellType = parser.getAttributeValue(null, "t").orEmpty()
                        cellRef = parser.getAttributeValue(null, "r").orEmpty()
                        textBuf.clear()
                    }
                    "v" -> inValue = true
                    "t" -> inInlineText = true
                }
                XmlPullParser.TEXT -> if (inValue || inInlineText) textBuf.append(parser.text)
                XmlPullParser.END_TAG -> when (parser.name) {
                    "v" -> inValue = false
                    "t" -> inInlineText = false
                    "c" -> {
                        val raw = textBuf.toString()
                        val resolved = when (cellType) {
                            "s" -> raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) }.orEmpty()
                            else -> InputValidator.sanitizeSpreadsheetCell(raw)
                        }
                        val targetCol = colIndexFromRef(cellRef)
                        if (targetCol >= 0) {
                            while (currentRow.size < targetCol) {
                                currentRow.add("")
                            }
                            if (targetCol == currentRow.size) {
                                currentRow.add(resolved)
                            } else {
                                currentRow[targetCol] = resolved
                            }
                        } else {
                            currentRow.add(resolved)
                        }
                    }
                    "row" -> if (currentRow.any { it.isNotBlank() }) rows.add(currentRow)
                }
            }
            event = parser.next()
        }
        return rows
    }

    private fun colIndexFromRef(ref: String): Int {
        val letters = ref.takeWhile { it.isLetter() }.uppercase()
        if (letters.isEmpty()) return -1
        var col = 0
        for (ch in letters) {
            col = col * 26 + (ch - 'A' + 1)
        }
        return col - 1
    }
}
