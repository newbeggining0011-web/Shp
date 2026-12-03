package com.example.data.export

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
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
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.example.R
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.math.BigDecimal
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max

data class TableExportSpec(
    val title: String,
    val subtitleLines: List<String>,
    val headers: List<String>,
    val rows: List<List<String>>,
    val summaryLines: List<String> = emptyList(),
    val numericColumnIndices: Set<Int> = emptySet(),
    val shopBannerLabel: String = "Shop Manager"
)

/**
 * 100% offline PDF (non-overlapping StaticLayout multi-line engine), CSV,
 * branded image-embedded read-only XLSX generator, customer auto-sync sheet store,
 * Android Print workflow, and direct WhatsApp sharing helper.
 */
class ExportManager(private val context: Context) {

    private fun exportsDir(): File = File(context.cacheDir, "exports").apply { mkdirs() }
    private fun customerSheetsDir(): File = File(context.filesDir, "customer_sheets").apply { mkdirs() }

    fun getCustomerSheetFile(customerId: String): File =
        File(customerSheetsDir(), "${safeFileToken(customerId)}.xlsx")

    fun getCustomerSheetLastUpdated(customerId: String): Long? =
        getCustomerSheetFile(customerId).takeIf { it.exists() && it.length() > 0L }?.lastModified()

    fun writeCustomerProtectedExcel(customerId: String, spec: TableExportSpec): File {
        val bytes = generateXlsxBytes(spec, readOnlyProtect = true, embedBrandingImage = true)
        val target = getCustomerSheetFile(customerId)
        val tmp = File(customerSheetsDir(), "${safeFileToken(customerId)}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
        return target
    }

    fun cleanupTempExports(maxAgeMs: Long = 3_600_000L) {
        val cutoff = System.currentTimeMillis() - maxAgeMs
        exportsDir().listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) {
                file.delete()
            }
        }
    }

    /**
     * Generates a clean, non-overlapping A4 PDF using proportional column widths,
     * dynamic StaticLayout text wrapping, cell borders, brand emblem, and page footers.
     */
    fun generatePdfBytes(spec: TableExportSpec): ByteArray {
        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        var currentPage: PdfDocument.Page? = null

        renderPdfPages(
            spec = spec,
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            onStartPage = { pageNum ->
                val p = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                currentPage = p
                p.canvas
            },
            onFinishPage = {
                currentPage?.let { doc.finishPage(it) }
                currentPage = null
            }
        )

        val tempFile = File(exportsDir(), "tmp_${System.currentTimeMillis()}.pdf")
        return try {
            FileOutputStream(tempFile).use { doc.writeTo(it) }
            tempFile.readBytes()
        } finally {
            doc.close()
            tempFile.delete()
        }
    }

    /**
     * Renders a non-overlapping, multi-page A4 ledger statement onto provided Canvases and returns
     * the total number of pages rendered. Exposed internally for deterministic JVM layout verification.
     */
    internal fun renderPdfPages(
        spec: TableExportSpec,
        pageWidth: Int = 595,
        pageHeight: Int = 842,
        onStartPage: (pageNum: Int) -> Canvas,
        onFinishPage: (pageNum: Int) -> Unit
    ): Int {
        val margin = 28f
        val contentWidth = pageWidth - margin * 2
        val footerAreaHeight = 32f

        val emerald = Color.parseColor("#0F4C3A")
        val emeraldLight = Color.parseColor("#ECFDF5")
        val stripeFill = Color.parseColor("#F8FAFC")
        val borderColor = Color.parseColor("#CBD5E1")
        val debitRed = Color.parseColor("#B91C1C")
        val creditGreen = Color.parseColor("#047857")

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = emerald
            textSize = 14.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            textSize = 9.2f
        }
        val headerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = emerald }
        val headerCardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F0FDF4") }
        val headerCardStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = emerald
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        val headerTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 8.8f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val rowTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111827")
            textSize = 8.4f
        }
        val debitTextPaint = TextPaint(rowTextPaint).apply {
            color = debitRed
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val creditTextPaint = TextPaint(rowTextPaint).apply {
            color = creditGreen
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val numericTextPaint = TextPaint(rowTextPaint).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val altRowPaint = Paint().apply { color = stripeFill }
        val whitePaint = Paint().apply { color = Color.WHITE }
        val gridPaint = Paint().apply {
            color = borderColor
            strokeWidth = 0.65f
            style = Paint.Style.STROKE
        }
        val headerSepPaint = Paint().apply {
            color = Color.argb(70, 255, 255, 255)
            strokeWidth = 0.6f
        }
        val summaryBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = emeraldLight }
        val summaryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = emerald
            textSize = 9.8f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 8f
        }

        val colCount = spec.headers.size.coerceAtLeast(1)
        val colWidths = computeProportionalWidths(spec.headers, spec.numericColumnIndices, contentWidth)
        val colStarts = FloatArray(colCount)
        var accX = margin
        for (i in 0 until colCount) {
            colStarts[i] = accX
            accX += colWidths[i]
        }

        val logoBitmap = loadRoundedLogoBitmap(72)

        val debitColIndices = spec.headers.mapIndexedNotNull { idx, h ->
            if (h.contains("debit", ignoreCase = true) || h.contains("udhaar", ignoreCase = true)) idx else null
        }.toSet()
        val creditColIndices = spec.headers.mapIndexedNotNull { idx, h ->
            if (h.contains("credit", ignoreCase = true) || h.contains("paid", ignoreCase = true)) idx else null
        }.toSet()

        fun buildStaticLayout(
            text: String,
            paint: TextPaint,
            widthPx: Int,
            align: Layout.Alignment
        ): StaticLayout {
            val safeText = text.ifEmpty { "-" }
            return StaticLayout.Builder
                .obtain(safeText, 0, safeText.length, paint, widthPx.coerceAtLeast(12))
                .setAlignment(align)
                .setLineSpacing(0f, 1.15f)
                .setIncludePad(false)
                .build()
        }

        fun drawFooter(c: Canvas, pageNum: Int) {
            val footY = pageHeight - 16f
            c.drawLine(margin, footY - 12f, margin + contentWidth, footY - 12f, gridPaint)
            c.drawText("Shop Manager · Verified Ledger Statement", margin, footY, footerPaint)
            val pageStr = "Page $pageNum"
            c.drawText(pageStr, margin + contentWidth - footerPaint.measureText(pageStr), footY, footerPaint)
        }

        fun drawTableHeader(c: Canvas, startY: Float): Float {
            val cellPadX = 4f
            val layouts = spec.headers.mapIndexed { idx, header ->
                val align = if (idx in spec.numericColumnIndices) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
                buildStaticLayout(header, headerTextPaint, (colWidths[idx] - cellPadX * 2).toInt(), align)
            }
            val barHeight = ((layouts.maxOfOrNull { it.height } ?: 12) + 14f).coerceAtLeast(24f)
            c.drawRect(margin, startY, margin + contentWidth, startY + barHeight, headerBgPaint)
            for (idx in 0 until colCount) {
                if (idx > 0) {
                    c.drawLine(colStarts[idx], startY + 3f, colStarts[idx], startY + barHeight - 3f, headerSepPaint)
                }
                val layout = layouts[idx]
                c.save()
                c.translate(colStarts[idx] + cellPadX, startY + (barHeight - layout.height) / 2f)
                layout.draw(c)
                c.restore()
            }
            return startY + barHeight
        }

        fun drawFirstPageHeader(c: Canvas): Float {
            val cardTop = margin
            val innerPad = 12f
            val logoSize = if (logoBitmap != null) 34f else 0f
            val textLeft = margin + innerPad + (if (logoBitmap != null) logoSize + 10f else 0f)
            val textWidth = (margin + contentWidth - innerPad - textLeft).toInt().coerceAtLeast(120)

            val titleLayout = buildStaticLayout(spec.title, titlePaint, textWidth, Layout.Alignment.ALIGN_NORMAL)
            val subLayouts = spec.subtitleLines.filter { it.isNotBlank() }.map { line ->
                buildStaticLayout(line, subtitlePaint, (contentWidth - innerPad * 2).toInt(), Layout.Alignment.ALIGN_NORMAL)
            }

            val topBlockHeight = max(logoSize, titleLayout.height.toFloat())
            val subTotalHeight = subLayouts.sumOf { it.height + 4 }
            val cardHeight = innerPad + topBlockHeight + (if (subLayouts.isNotEmpty()) 8f + subTotalHeight else 0f) + innerPad
            val rect = RectF(margin, cardTop, margin + contentWidth, cardTop + cardHeight)

            c.drawRoundRect(rect, 8f, 8f, headerCardBgPaint)
            c.drawRoundRect(rect, 8f, 8f, headerCardStrokePaint)
            c.drawRect(margin, cardTop + 4f, margin + 4f, cardTop + cardHeight - 4f, headerBgPaint)

            if (logoBitmap != null) {
                val dst = RectF(margin + innerPad, cardTop + innerPad, margin + innerPad + logoSize, cardTop + innerPad + logoSize)
                c.drawBitmap(logoBitmap, null, dst, null)
            }

            c.save()
            c.translate(textLeft, cardTop + innerPad + (topBlockHeight - titleLayout.height) / 2f)
            titleLayout.draw(c)
            c.restore()

            var subY = cardTop + innerPad + topBlockHeight + 8f
            for (sl in subLayouts) {
                c.save()
                c.translate(margin + innerPad, subY)
                sl.draw(c)
                c.restore()
                subY += sl.height + 4f
            }

            return drawTableHeader(c, cardTop + cardHeight + 10f)
        }

        fun drawContinuationHeader(c: Canvas, pageNum: Int): Float {
            val contLayout = buildStaticLayout(
                "${spec.title} (Continued · Page $pageNum)",
                subtitlePaint,
                contentWidth.toInt(),
                Layout.Alignment.ALIGN_NORMAL
            )
            c.save()
            c.translate(margin, margin)
            contLayout.draw(c)
            c.restore()
            return drawTableHeader(c, margin + contLayout.height + 8f)
        }

        var pageNum = 1
        var canvas = onStartPage(pageNum)
        var curY = drawFirstPageHeader(canvas)

        val cellPadX = 4.5f
        val cellPadY = 6f

        spec.rows.forEachIndexed { rowIndex, row ->
            val cellLayouts = (0 until colCount).map { idx ->
                val raw = row.getOrNull(idx).orEmpty()
                val isNumeric = idx in spec.numericColumnIndices
                val align = if (isNumeric) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
                val numVal = if (isNumeric) {
                    raw.replace("₹", "").replace(",", "").trim().toBigDecimalOrNull()
                } else null
                val paint = when {
                    idx in debitColIndices && numVal != null && numVal > BigDecimal.ZERO -> debitTextPaint
                    idx in creditColIndices && numVal != null && numVal > BigDecimal.ZERO -> creditTextPaint
                    isNumeric -> numericTextPaint
                    else -> rowTextPaint
                }
                buildStaticLayout(raw, paint, (colWidths[idx] - cellPadX * 2).toInt(), align)
            }

            val rowHeight = ((cellLayouts.maxOfOrNull { it.height } ?: 10) + cellPadY * 2).coerceAtLeast(21f)

            if (curY + rowHeight > pageHeight - footerAreaHeight) {
                drawFooter(canvas, pageNum)
                onFinishPage(pageNum)
                pageNum++
                canvas = onStartPage(pageNum)
                curY = drawContinuationHeader(canvas, pageNum)
            }

            val bgPaint = if (rowIndex % 2 == 1) altRowPaint else whitePaint
            canvas.drawRect(margin, curY, margin + contentWidth, curY + rowHeight, bgPaint)
            canvas.drawRect(margin, curY, margin + contentWidth, curY + rowHeight, gridPaint)

            for (idx in 0 until colCount) {
                if (idx > 0) {
                    canvas.drawLine(colStarts[idx], curY, colStarts[idx], curY + rowHeight, gridPaint)
                }
                val layout = cellLayouts[idx]
                canvas.save()
                canvas.translate(colStarts[idx] + cellPadX, curY + (rowHeight - layout.height) / 2f)
                layout.draw(canvas)
                canvas.restore()
            }

            curY += rowHeight
        }

        if (spec.summaryLines.isNotEmpty()) {
            val sumLayouts = spec.summaryLines.filter { it.isNotBlank() }.map { line ->
                buildStaticLayout(line, summaryPaint, (contentWidth - 24f).toInt(), Layout.Alignment.ALIGN_NORMAL)
            }
            val boxHeight = sumLayouts.sumOf { it.height + 5 } + 18f
            if (curY + 12f + boxHeight > pageHeight - footerAreaHeight) {
                drawFooter(canvas, pageNum)
                onFinishPage(pageNum)
                pageNum++
                canvas = onStartPage(pageNum)
                curY = margin
            } else {
                curY += 12f
            }

            val boxRect = RectF(margin, curY, margin + contentWidth, curY + boxHeight)
            canvas.drawRoundRect(boxRect, 6f, 6f, summaryBgPaint)
            canvas.drawRoundRect(boxRect, 6f, 6f, headerCardStrokePaint)
            var sy = curY + 10f
            for (sl in sumLayouts) {
                canvas.save()
                canvas.translate(margin + 12f, sy)
                sl.draw(canvas)
                canvas.restore()
                sy += sl.height + 5f
            }
        }

        drawFooter(canvas, pageNum)
        onFinishPage(pageNum)
        logoBitmap?.recycle()
        return pageNum
    }

    internal fun computeProportionalWidths(
        headers: List<String>,
        numericColumns: Set<Int>,
        totalWidth: Float
    ): FloatArray {
        val count = headers.size.coerceAtLeast(1)
        val weights = FloatArray(count) { idx ->
            val h = headers.getOrNull(idx)?.lowercase().orEmpty()
            when {
                h.contains("description") || h.contains("particular") -> 2.15f
                h.contains("product") || h.contains("customer") -> 1.65f
                h.contains("type") || h.contains("method") || h.contains("invoice") -> 1.20f
                h.contains("time") || h == "unit" || h == "qty" || h == "stock" -> 0.85f
                h.contains("date") -> 1.05f
                idx in numericColumns -> 1.15f
                else -> 1.0f
            }
        }
        val sum = weights.sum().coerceAtLeast(1f)
        val widths = FloatArray(count) { idx ->
            (totalWidth * (weights[idx] / sum)).coerceAtLeast(36f)
        }
        val actualSum = widths.sum()
        if (actualSum > 0f) {
            val scale = totalWidth / actualSum
            for (i in widths.indices) widths[i] *= scale
        }
        return widths
    }

    private fun loadRoundedLogoBitmap(sizePx: Int): Bitmap? {
        return runCatching {
            val src = BitmapFactory.decodeResource(context.resources, R.drawable.shop_manager_icon) ?: return null
            val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
            canvas.drawRoundRect(rect, sizePx * 0.22f, sizePx * 0.22f, paint)
            paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
            canvas.drawBitmap(src, null, rect, paint)
            src.recycle()
            out
        }.getOrNull()
    }

    private fun createExcelBannerPng(titleText: String): ByteArray {
        val width = 440
        val height = 84
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F4C3A") }
        val rect = RectF(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(rect, 12f, 12f, bgPaint)

        // Subtle gold bottom accent bar
        val goldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F59E0B") }
        canvas.drawRect(14f, height - 6f, width - 14f, height - 2f, goldPaint)

        val logo = loadRoundedLogoBitmap(56)
        if (logo != null) {
            canvas.drawBitmap(logo, 14f, 14f, null)
            logo.recycle()
        } else {
            val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#10B981") }
            canvas.drawCircle(42f, 42f, 24f, badgePaint)
        }

        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 20f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D1FAE5")
            textSize = 12f
        }
        canvas.drawText(titleText.take(28), 84f, 38f, headingPaint)
        canvas.drawText("Verified Digital Khata · Read-Only Statement", 84f, 60f, subPaint)

        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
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
     * Generates an attractive OOXML .xlsx spreadsheet offline with:
     * - Embedded shop brand banner PNG (xl/media/image1.png + drawing1.xml)
     * - Styled headers, zebra rows, thin grid borders, INR currency formatting, color-coded Debit/Credit
     * - Frozen table header row & auto-fitted column widths
     * - Read-only worksheet protection (<sheetProtection>) so customers cannot tamper with ledger cells
     */
    fun generateXlsxBytes(
        spec: TableExportSpec,
        readOnlyProtect: Boolean = true,
        embedBrandingImage: Boolean = true
    ): ByteArray {
        val tempFile = File(exportsDir(), "tmp_${System.currentTimeMillis()}.xlsx")
        val bannerPng = if (embedBrandingImage) createExcelBannerPng(spec.shopBannerLabel) else null
        try {
            ZipOutputStream(FileOutputStream(tempFile)).use { zos ->
                writeZipEntry(
                    zos,
                    "[Content_Types].xml",
                    if (bannerPng != null) CONTENT_TYPES_WITH_DRAWING_XML else CONTENT_TYPES_XML
                )
                writeZipEntry(zos, "_rels/.rels", ROOT_RELS_XML)
                writeZipEntry(zos, "xl/workbook.xml", WORKBOOK_XML)
                writeZipEntry(zos, "xl/_rels/workbook.xml.rels", WORKBOOK_RELS_XML)
                writeZipEntry(zos, "xl/styles.xml", STYLES_XML)
                if (bannerPng != null) {
                    writeZipEntry(zos, "xl/worksheets/_rels/sheet1.xml.rels", SHEET_RELS_XML)
                    writeZipEntry(zos, "xl/drawings/_rels/drawing1.xml.rels", DRAWING_RELS_XML)
                    writeZipEntry(zos, "xl/drawings/drawing1.xml", DRAWING_XML)
                    zos.putNextEntry(ZipEntry("xl/media/image1.png"))
                    zos.write(bannerPng)
                    zos.closeEntry()
                }
                writeZipEntry(
                    zos,
                    "xl/worksheets/sheet1.xml",
                    buildSheetXml(spec, readOnlyProtect = readOnlyProtect, hasBannerImage = bannerPng != null)
                )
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

    private fun buildSheetXml(
        spec: TableExportSpec,
        readOnlyProtect: Boolean,
        hasBannerImage: Boolean
    ): String {
        val colCount = spec.headers.size.coerceAtLeast(1)
        val debitColIndices = spec.headers.mapIndexedNotNull { idx, h ->
            if (h.contains("debit", ignoreCase = true) || h.contains("udhaar", ignoreCase = true)) idx else null
        }.toSet()
        val creditColIndices = spec.headers.mapIndexedNotNull { idx, h ->
            if (h.contains("credit", ignoreCase = true) || h.contains("paid", ignoreCase = true)) idx else null
        }.toSet()

        val sb = StringBuilder()
        sb.append(
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" """ +
                """xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">"""
        )

        val bannerSpacerRows = if (hasBannerImage) 4 else 0
        val headerRowIdxForecast = bannerSpacerRows + 1 + spec.subtitleLines.size + 1 + 1

        sb.append(
            """<sheetViews><sheetView workbookViewId="0">""" +
                """<pane ySplit="$headerRowIdxForecast" topLeftCell="A${headerRowIdxForecast + 1}" activePane="bottomLeft" state="frozen"/>""" +
                """</sheetView></sheetViews>"""
        )
        sb.append("""<sheetFormatPr defaultRowHeight="20"/>""")

        // Auto-sized column widths
        sb.append("<cols>")
        for (c in 0 until colCount) {
            val headerLen = spec.headers.getOrNull(c)?.length ?: 10
            val maxDataLen = spec.rows.maxOfOrNull { it.getOrNull(c)?.length ?: 0 } ?: 10
            val w = (max(headerLen, maxDataLen) + 5).coerceIn(13, 38)
            sb.append("""<col min="${c + 1}" max="${c + 1}" width="$w" customWidth="1"/>""")
        }
        sb.append("</cols>")

        sb.append("<sheetData>")
        var rowNum = 1

        if (hasBannerImage) {
            // Reserve 4 crisp mint-tinted banner rows at top for embedded PNG header graphic
            for (r in 1..4) {
                sb.append("""<row r="$rowNum" ht="22" customHeight="1">""")
                for (c in 0 until colCount) {
                    sb.append("""<c r="${colLetter(c)}$rowNum" s="2" t="inlineStr"><is><t></t></is></c>""")
                }
                sb.append("</row>")
                rowNum++
            }
        }

        // Title Row
        sb.append("""<row r="$rowNum" ht="26" customHeight="1">""")
        sb.append("""<c r="A$rowNum" s="1" t="inlineStr"><is><t>${xmlEscape(spec.title)}</t></is></c>""")
        for (c in 1 until colCount) {
            sb.append("""<c r="${colLetter(c)}$rowNum" s="1" t="inlineStr"><is><t></t></is></c>""")
        }
        sb.append("</row>")
        rowNum++

        // Subtitle Metadata Rows
        spec.subtitleLines.forEach { line ->
            sb.append("""<row r="$rowNum" ht="19" customHeight="1">""")
            sb.append("""<c r="A$rowNum" s="2" t="inlineStr"><is><t>${xmlEscape(line)}</t></is></c>""")
            for (c in 1 until colCount) {
                sb.append("""<c r="${colLetter(c)}$rowNum" s="2" t="inlineStr"><is><t></t></is></c>""")
            }
            sb.append("</row>")
            rowNum++
        }

        // Spacer row
        sb.append("""<row r="$rowNum" ht="10" customHeight="1"/>""")
        rowNum++

        // Table Header Row (style 3 = Emerald bg, bold white)
        val headerRowNum = rowNum++
        sb.append("""<row r="$headerRowNum" ht="24" customHeight="1">""")
        spec.headers.forEachIndexed { colIdx, h ->
            sb.append("""<c r="${colLetter(colIdx)}$headerRowNum" s="3" t="inlineStr"><is><t>${xmlEscape(h)}</t></is></c>""")
        }
        sb.append("</row>")

        val firstDataRow = rowNum
        spec.rows.forEachIndexed { idx, row ->
            val isOdd = idx % 2 == 1
            val textStyle = if (isOdd) 5 else 4
            sb.append("""<row r="$rowNum" ht="21" customHeight="1">""")
            for (colIdx in 0 until colCount) {
                val value = row.getOrNull(colIdx).orEmpty()
                val ref = "${colLetter(colIdx)}$rowNum"
                val numVal = if (colIdx in spec.numericColumnIndices) {
                    value.replace("₹", "").replace(",", "").trim().toBigDecimalOrNull()
                } else null
                if (numVal != null) {
                    val numStyle = when {
                        colIdx in debitColIndices && numVal > BigDecimal.ZERO -> 9
                        colIdx in creditColIndices && numVal > BigDecimal.ZERO -> 10
                        isOdd -> 7
                        else -> 6
                    }
                    sb.append("""<c r="$ref" s="$numStyle" t="n"><v>${numVal.toPlainString()}</v></c>""")
                } else {
                    sb.append("""<c r="$ref" s="$textStyle" t="inlineStr"><is><t>${xmlEscape(value)}</t></is></c>""")
                }
            }
            sb.append("</row>")
            rowNum++
        }
        val lastDataRow = (rowNum - 1).coerceAtLeast(firstDataRow)

        if (spec.numericColumnIndices.isNotEmpty() && spec.rows.isNotEmpty()) {
            sb.append("""<row r="$rowNum" ht="23" customHeight="1">""")
            for (colIdx in 0 until colCount) {
                val col = colLetter(colIdx)
                when {
                    colIdx == 0 -> sb.append("""<c r="${col}$rowNum" s="8" t="inlineStr"><is><t>Total</t></is></c>""")
                    colIdx in spec.numericColumnIndices -> {
                        val cachedSum = spec.rows.sumOf { row ->
                            row.getOrNull(colIdx)
                                ?.replace("₹", "")
                                ?.replace(",", "")
                                ?.trim()
                                ?.toBigDecimalOrNull()
                                ?: BigDecimal.ZERO
                        }
                        sb.append(
                            """<c r="$col$rowNum" s="8"><f>SUM($col$firstDataRow:$col$lastDataRow)</f><v>${cachedSum.toPlainString()}</v></c>"""
                        )
                    }
                    else -> sb.append("""<c r="$col$rowNum" s="8" t="inlineStr"><is><t></t></is></c>""")
                }
            }
            sb.append("</row>")
            rowNum++
        }

        if (spec.summaryLines.isNotEmpty()) {
            sb.append("""<row r="$rowNum" ht="8" customHeight="1"/>""")
            rowNum++
            spec.summaryLines.forEach { summary ->
                sb.append("""<row r="$rowNum" ht="22" customHeight="1">""")
                sb.append("""<c r="A$rowNum" s="8" t="inlineStr"><is><t>${xmlEscape(summary)}</t></is></c>""")
                for (c in 1 until colCount) {
                    sb.append("""<c r="${colLetter(c)}$rowNum" s="8" t="inlineStr"><is><t></t></is></c>""")
                }
                sb.append("</row>")
                rowNum++
            }
        }

        sb.append("</sheetData>")

        if (readOnlyProtect) {
            sb.append(
                """<sheetProtection sheet="1" objects="1" scenarios="1" formatCells="1" """ +
                    """formatColumns="1" formatRows="1" insertRows="1" deleteRows="1" password="CE0A"/>"""
            )
        }
        if (hasBannerImage) {
            sb.append("""<drawing r:id="rId1"/>""")
        }
        sb.append("</worksheet>")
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
        val file = File(exportsDir(), safeFileToken(fileName, preserveExt = true))
        file.writeBytes(bytes)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /**
     * Shares a freshly updated, read-only protected customer Excel (.xlsx) directly to the
     * customer's WhatsApp chat when WhatsApp is installed, with clean chooser fallback.
     */
    fun buildWhatsAppExcelIntent(
        customerName: String,
        customerPhone: String,
        shopName: String,
        balanceText: String,
        xlsxFile: File
    ): Intent {
        cleanupTempExports()
        val displayName = "${safeFileToken(customerName)}_Khata_Statement.xlsx"
        val shareCopy = File(exportsDir(), displayName)
        xlsxFile.copyTo(shareCopy, overwrite = true)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", shareCopy)

        val message = buildString {
            append("Namaste $customerName,\n")
            append("Here is your updated Khata Excel statement from $shopName.\n")
            append("Outstanding Balance: $balanceText\n")
            append("(Read-only statement synced from $shopName)")
        }

        val waPkg = findInstalledWhatsAppPackage()
        val normalizedPhone = normalizeWhatsAppPhone(customerPhone)
        val baseIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "$shopName - Khata Statement ($customerName)")
            putExtra(Intent.EXTRA_TEXT, message)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (waPkg != null) {
                setPackage(waPkg)
                if (normalizedPhone.length >= 10) {
                    putExtra("jid", "$normalizedPhone@s.whatsapp.net")
                }
            }
        }
        return if (waPkg != null && baseIntent.resolveActivity(context.packageManager) != null) {
            baseIntent
        } else {
            val generic = Intent(baseIntent).apply { setPackage(null); removeExtra("jid") }
            Intent.createChooser(generic, "Send $customerName statement via WhatsApp")
        }
    }

    /**
     * Opens the customer's WhatsApp number directly with a pre-filled statement / live Google Sheet link message.
     */
    fun buildWhatsAppMessageIntent(
        customerPhone: String,
        message: String
    ): Intent {
        val normalizedPhone = normalizeWhatsAppPhone(customerPhone)
        if (normalizedPhone.length >= 10) {
            val uri = Uri.parse("https://wa.me/$normalizedPhone?text=${Uri.encode(message)}")
            val waIntent = Intent(Intent.ACTION_VIEW, uri)
            val waPkg = findInstalledWhatsAppPackage()
            if (waPkg != null) {
                val targeted = Intent(waIntent).setPackage(waPkg)
                if (targeted.resolveActivity(context.packageManager) != null) return targeted
            }
            if (waIntent.resolveActivity(context.packageManager) != null) return waIntent
        }
        return Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, message)
            },
            "Share via WhatsApp"
        )
    }

    fun normalizeWhatsAppPhone(rawPhone: String): String {
        val digits = rawPhone.filter(Char::isDigit)
        return when {
            digits.length == 10 -> "91$digits"
            digits.length == 11 && digits.startsWith("0") -> "91${digits.drop(1)}"
            else -> digits
        }
    }

    private fun findInstalledWhatsAppPackage(): String? {
        val pm = context.packageManager
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            val installed = runCatching {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0)
            }.isSuccess
            if (installed) return pkg
        }
        return null
    }

    private fun safeFileToken(raw: String, preserveExt: Boolean = false): String {
        val cleaned = raw.trim().replace(Regex("[^A-Za-z0-9._-]"), "_")
        val nonEmpty = cleaned.ifBlank { "file" }
        return if (preserveExt) nonEmpty else nonEmpty.replace('.', '_')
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
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-officedocument.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>"""
        private const val CONTENT_TYPES_WITH_DRAWING_XML =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-officedocument.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Default Extension="png" ContentType="image/png"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/><Override PartName="/xl/drawings/drawing1.xml" ContentType="application/vnd.openxmlformats-officedocument.drawing+xml"/></Types>"""
        private const val ROOT_RELS_XML =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>"""
        private const val WORKBOOK_XML =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Statement" sheetId="1" r:id="rId1"/></sheets></workbook>"""
        private const val WORKBOOK_RELS_XML =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>"""
        private const val SHEET_RELS_XML =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing" Target="../drawings/drawing1.xml"/></Relationships>"""
        private const val DRAWING_RELS_XML =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/image1.png"/></Relationships>"""
        private const val DRAWING_XML =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><xdr:wsDr xmlns:xdr="http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><xdr:oneCellAnchor><xdr:from><xdr:col>0</xdr:col><xdr:colOff>95250</xdr:colOff><xdr:row>0</xdr:row><xdr:rowOff>47625</xdr:rowOff></xdr:from><xdr:ext cx="4191000" cy="800100"/><xdr:pic><xdr:nvPicPr><xdr:cNvPr id="1" name="ShopBanner" descr="Shop Manager Verified Header"/><xdr:cNvPicPr><a:picLocks noChangeAspect="1"/></xdr:cNvPicPr></xdr:nvPicPr><xdr:blipFill><a:blip xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" r:embed="rId1"/><a:stretch><a:fillRect/></a:stretch></xdr:blipFill><xdr:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="4191000" cy="800100"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></xdr:spPr></xdr:pic><xdr:clientData fLocksWithSheet="1" fPrintsWithSheet="1"/></xdr:oneCellAnchor></xdr:wsDr>"""

        /**
         * Rich stylesheet indices:
         * 0: Plain default
         * 1: Banner Title (Emerald bold 14pt + mint fill)
         * 2: Subtitle Metadata (Slate 10pt + soft mint fill)
         * 3: Table Header (White bold 11pt + Emerald fill + borders)
         * 4: Zebra Even Text (Wrapped, bordered)
         * 5: Zebra Odd Text (Soft gray-blue fill, wrapped, bordered)
         * 6: Currency Even (Right-aligned ₹#,##0.00, bordered)
         * 7: Currency Odd (Right-aligned ₹#,##0.00, soft fill, bordered)
         * 8: Summary / Totals (Emerald bold, #D1FAE5 fill, top/bottom border, ₹#,##0.00)
         * 9: Debit Highlight (Red bold, ₹#,##0.00, bordered)
         * 10: Credit Highlight (Green bold, ₹#,##0.00, bordered)
         */
        private const val STYLES_XML =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""" +
                """<numFmts count="1"><numFmt numFmtId="164" formatCode="&quot;₹&quot;#,##0.00"/></numFmts>""" +
                """<fonts count="6">""" +
                """<font><sz val="11"/><color rgb="FF111827"/><name val="Calibri"/></font>""" +
                """<font><b/><sz val="14"/><color rgb="FF0F4C3A"/><name val="Calibri"/></font>""" +
                """<font><sz val="10"/><color rgb="FF334155"/><name val="Calibri"/></font>""" +
                """<font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>""" +
                """<font><b/><sz val="11"/><color rgb="FFB91C1C"/><name val="Calibri"/></font>""" +
                """<font><b/><sz val="11"/><color rgb="FF047857"/><name val="Calibri"/></font>""" +
                """</fonts>""" +
                """<fills count="6">""" +
                """<fill><patternFill patternType="none"/></fill>""" +
                """<fill><patternFill patternType="gray125"/></fill>""" +
                """<fill><patternFill patternType="solid"><fgColor rgb="FFF0FDF4"/></patternFill></fill>""" +
                """<fill><patternFill patternType="solid"><fgColor rgb="FF0F4C3A"/></patternFill></fill>""" +
                """<fill><patternFill patternType="solid"><fgColor rgb="FFF8FAFC"/></patternFill></fill>""" +
                """<fill><patternFill patternType="solid"><fgColor rgb="FFD1FAE5"/></patternFill></fill>""" +
                """</fills>""" +
                """<borders count="3">""" +
                """<border><left/><right/><top/><bottom/><diagonal/></border>""" +
                """<border><left style="thin"><color rgb="FFCBD5E1"/></left><right style="thin"><color rgb="FFCBD5E1"/></right><top style="thin"><color rgb="FFCBD5E1"/></top><bottom style="thin"><color rgb="FFCBD5E1"/></bottom></border>""" +
                """<border><left style="thin"><color rgb="FF0F4C3A"/></left><right style="thin"><color rgb="FF0F4C3A"/></right><top style="medium"><color rgb="FF0F4C3A"/></top><bottom style="medium"><color rgb="FF0F4C3A"/></bottom></border>""" +
                """</borders>""" +
                """<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""" +
                """<cellXfs count="11">""" +
                """<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>""" +
                """<xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment vertical="center"/></xf>""" +
                """<xf numFmtId="0" fontId="2" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment vertical="center"/></xf>""" +
                """<xf numFmtId="0" fontId="3" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment vertical="center"/></xf>""" +
                """<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyAlignment="1"><alignment vertical="center" wrapText="1"/></xf>""" +
                """<xf numFmtId="0" fontId="0" fillId="4" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment vertical="center" wrapText="1"/></xf>""" +
                """<xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>""" +
                """<xf numFmtId="164" fontId="0" fillId="4" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>""" +
                """<xf numFmtId="164" fontId="1" fillId="5" borderId="2" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment vertical="center"/></xf>""" +
                """<xf numFmtId="164" fontId="4" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>""" +
                """<xf numFmtId="164" fontId="5" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>""" +
                """</cellXfs></styleSheet>"""
    }
}
