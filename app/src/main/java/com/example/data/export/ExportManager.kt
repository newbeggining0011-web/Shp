package com.example.data.export

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class TableExportSpec(
    val title: String,
    val subtitleLines: List<String>,
    val headers: List<String>,
    val rows: List<List<String>>,
    val summaryLines: List<String> = emptyList(),
    val numericColumnIndices: Set<Int> = emptySet()
)

/**
 * 100% offline PDF, CSV, XLSX export and Android Print workflow.
 * Temporary files are created in app-private cache/exports and cleaned up safely.
 */
class ExportManager(private val context: Context) {

    private fun exportsDir(): File = File(context.cacheDir, "exports").apply { mkdirs() }

    fun cleanupTempExports(maxAgeMs: Long = 3_600_000L) {
        val cutoff = System.currentTimeMillis() - maxAgeMs
        exportsDir().listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) {
                file.delete()
            }
        }
    }

    fun generatePdfBytes(spec: TableExportSpec): ByteArray {
        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 32f
        val contentWidth = pageWidth - margin * 2

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F4C3A")
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#374151")
            textSize = 10f
        }
        val headerBgPaint = Paint().apply { color = Color.parseColor("#0F4C3A") }
        val headerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val rowTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111827")
            textSize = 9f
        }
        val altRowPaint = Paint().apply { color = Color.parseColor("#F3F4F6") }
        val dividerPaint = Paint().apply {
            color = Color.parseColor("#D1D5DB")
            strokeWidth = 0.7f
        }
        val summaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111827")
            textSize = 10.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        val colCount = spec.headers.size.coerceAtLeast(1)
        val colWidth = contentWidth / colCount

        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = page.canvas
        var y = margin + 16f

        fun drawHeaderBlock(c: Canvas): Float {
            var curY = margin + 16f
            c.drawText(spec.title, margin, curY, titlePaint)
            curY += 16f
            for (line in spec.subtitleLines) {
                c.drawText(line, margin, curY, subtitlePaint)
                curY += 13f
            }
            curY += 8f
            // Table header bar
            c.drawRect(margin, curY, margin + contentWidth, curY + 20f, headerBgPaint)
            spec.headers.forEachIndexed { idx, h ->
                val x = margin + idx * colWidth + 4f
                c.drawText(truncateText(h, colWidth - 8f, headerTextPaint), x, curY + 13.5f, headerTextPaint)
            }
            return curY + 24f
        }

        y = drawHeaderBlock(canvas)

        spec.rows.forEachIndexed { rowIndex, row ->
            if (y > pageHeight - 80f) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                canvas = page.canvas
                y = drawHeaderBlock(canvas)
            }
            if (rowIndex % 2 == 1) {
                canvas.drawRect(margin, y - 11f, margin + contentWidth, y + 6f, altRowPaint)
            }
            row.forEachIndexed { idx, cell ->
                if (idx < colCount) {
                    val x = margin + idx * colWidth + 4f
                    canvas.drawText(truncateText(cell, colWidth - 8f, rowTextPaint), x, y, rowTextPaint)
                }
            }
            canvas.drawLine(margin, y + 6f, margin + contentWidth, y + 6f, dividerPaint)
            y += 17f
        }

        if (spec.summaryLines.isNotEmpty()) {
            if (y + spec.summaryLines.size * 16f > pageHeight - 40f) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                canvas = page.canvas
                y = margin + 20f
            }
            y += 12f
            for (line in spec.summaryLines) {
                canvas.drawText(line, margin, y, summaryPaint)
                y += 15f
            }
        }

        doc.finishPage(page)
        val tempFile = File(exportsDir(), "tmp_${System.currentTimeMillis()}.pdf")
        return try {
            FileOutputStream(tempFile).use { doc.writeTo(it) }
            tempFile.readBytes()
        } finally {
            doc.close()
            tempFile.delete()
        }
    }

    private fun truncateText(text: String, maxWidth: Float, paint: Paint): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
    }

    fun generateCsvBytes(spec: TableExportSpec): ByteArray {
        val sb = StringBuilder()
        sb.appendLine(csvRow(listOf(spec.title)))
        spec.subtitleLines.forEach { sb.appendLine(csvRow(listOf(it))) }
        sb.appendLine()
        sb.appendLine(csvRow(spec.headers))
        spec.rows.forEach { sb.appendLine(csvRow(it)) }
        if (spec.summaryLines.isNotEmpty()) {
            sb.appendLine()
            spec.summaryLines.forEach { sb.appendLine(csvRow(listOf(it))) }
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    private fun csvRow(cells: List<String>): String =
        cells.joinToString(",") { cell ->
            val trimmed = cell.trimStart()
            val safe = if (
                trimmed.isNotEmpty() &&
                trimmed.first() in charArrayOf('=', '+', '-', '@', '\t', '\r') &&
                trimmed.toBigDecimalOrNull() == null
            ) {
                "'$cell"
            } else {
                cell
            }
            val escaped = safe.replace("\"", "\"\"")
            "\"$escaped\""
        }

    /**
     * Generates a genuine OOXML .xlsx spreadsheet offline using ZipOutputStream,
     * preserving both numeric cached values and SUM formulas where numeric columns exist.
     */
    fun generateXlsxBytes(spec: TableExportSpec): ByteArray {
        val tempFile = File(exportsDir(), "tmp_${System.currentTimeMillis()}.xlsx")
        try {
            ZipOutputStream(FileOutputStream(tempFile)).use { zos ->
                writeZipEntry(zos, "[Content_Types].xml", CONTENT_TYPES_XML)
                writeZipEntry(zos, "_rels/.rels", ROOT_RELS_XML)
                writeZipEntry(zos, "xl/workbook.xml", WORKBOOK_XML)
                writeZipEntry(zos, "xl/_rels/workbook.xml.rels", WORKBOOK_RELS_XML)
                writeZipEntry(zos, "xl/styles.xml", STYLES_XML)
                writeZipEntry(zos, "xl/worksheets/sheet1.xml", buildSheetXml(spec))
            }
            return tempFile.readBytes()
        } finally {
            tempFile.delete()
        }
    }

    private fun writeZipEntry(zos: ZipOutputStream, name: String, content: String) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }

    private fun buildSheetXml(spec: TableExportSpec): String {
        val sb = StringBuilder()
        sb.append(
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>"""
        )
        var rowNum = 1
        // Title row
        sb.append(xmlInlineRow(rowNum++, listOf(spec.title), styleIndex = 1))
        spec.subtitleLines.forEach { line ->
            sb.append(xmlInlineRow(rowNum++, listOf(line), styleIndex = 0))
        }
        rowNum++ // blank spacer
        val headerRowNum = rowNum++
        sb.append(xmlInlineRow(headerRowNum, spec.headers, styleIndex = 1))

        val firstDataRow = rowNum
        spec.rows.forEach { row ->
            sb.append("""<row r="$rowNum">""")
            row.forEachIndexed { colIdx, value ->
                val ref = "${colLetter(colIdx)}$rowNum"
                val numVal = if (colIdx in spec.numericColumnIndices) {
                    value.replace("₹", "").replace(",", "").trim().toBigDecimalOrNull()
                } else null
                if (numVal != null) {
                    sb.append("""<c r="$ref" t="n"><v>${numVal.toPlainString()}</v></c>""")
                } else {
                    sb.append("""<c r="$ref" t="inlineStr"><is><t>${xmlEscape(value)}</t></is></c>""")
                }
            }
            sb.append("</row>")
            rowNum++
        }
        val lastDataRow = (rowNum - 1).coerceAtLeast(firstDataRow)

        if (spec.numericColumnIndices.isNotEmpty() && spec.rows.isNotEmpty()) {
            sb.append("""<row r="$rowNum">""")
            sb.append("""<c r="A$rowNum" s="1" t="inlineStr"><is><t>Total</t></is></c>""")
            for (colIdx in spec.numericColumnIndices) {
                val col = colLetter(colIdx)
                val cachedSum = spec.rows.sumOf { row ->
                    row.getOrNull(colIdx)
                        ?.replace("₹", "")
                        ?.replace(",", "")
                        ?.trim()
                        ?.toBigDecimalOrNull()
                        ?: java.math.BigDecimal.ZERO
                }
                sb.append(
                    """<c r="$col$rowNum" s="1"><f>SUM($col$firstDataRow:$col$lastDataRow)</f><v>${cachedSum.toPlainString()}</v></c>"""
                )
            }
            sb.append("</row>")
            rowNum++
        }

        spec.summaryLines.forEach { summary ->
            sb.append(xmlInlineRow(rowNum++, listOf(summary), styleIndex = 1))
        }

        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun xmlInlineRow(rowNum: Int, cells: List<String>, styleIndex: Int): String {
        val sb = StringBuilder()
        sb.append("""<row r="$rowNum">""")
        cells.forEachIndexed { idx, value ->
            val ref = "${colLetter(idx)}$rowNum"
            sb.append("""<c r="$ref" s="$styleIndex" t="inlineStr"><is><t>${xmlEscape(value)}</t></is></c>""")
        }
        sb.append("</row>")
        return sb.toString()
    }

    private fun colLetter(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.append(('A'.code + (n % 26)).toChar())
            n = n / 26 - 1
        }
        return sb.reverse().toString()
    }

    private fun xmlEscape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    fun writeToSafUri(uri: Uri, bytes: ByteArray) {
        context.contentResolver.openOutputStream(uri)?.use { out: OutputStream ->
            out.write(bytes)
            out.flush()
        } ?: throw IllegalStateException("Unable to open destination file")
    }

    fun shareTempFile(fileName: String, mimeType: String, bytes: ByteArray): Intent {
        cleanupTempExports()
        val file = File(exportsDir(), fileName)
        file.writeBytes(bytes)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun printPdf(jobName: String, pdfBytes: ByteArray) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
            ?: throw IllegalStateException("Print service unavailable")
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback,
                extras: android.os.Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder(jobName)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .build()
                callback.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback
            ) {
                try {
                    FileOutputStream(destination.fileDescriptor).use { out ->
                        out.write(pdfBytes)
                    }
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback.onWriteFailed(e.message)
                }
            }
        }
        printManager.print(jobName, adapter, PrintAttributes.Builder().build())
    }

    companion object {
        private const val CONTENT_TYPES_XML =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>"""
        private const val ROOT_RELS_XML =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>"""
        private const val WORKBOOK_XML =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Statement" sheetId="1" r:id="rId1"/></sheets></workbook>"""
        private const val WORKBOOK_RELS_XML =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>"""
        private const val STYLES_XML =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts><fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills><borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="2"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0"/></cellXfs></styleSheet>"""
    }
}
