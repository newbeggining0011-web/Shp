package com.example.data.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import com.example.core.util.MoneyUtils
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

enum class ImportedKhatabookEntryType {
    UDHAAR,
    PAYMENT
}

data class ParsedKhatabookEntry(
    val id: String,
    val selected: Boolean = true,
    val dateMillis: Long,
    val dateDisplay: String,
    val description: String,
    val type: ImportedKhatabookEntryType,
    val amountPaise: Long,
    val rawSource: String = ""
)

data class KhatabookImportResult(
    val sourceLabel: String,
    val rawExtractedText: String,
    val entries: List<ParsedKhatabookEntry>,
    val warnings: List<String> = emptyList()
)

/**
 * Parses physical khatabook pages from Camera/Gallery Images (ML Kit on-device OCR),
 * PDF documents (PdfRenderer + ML Kit OCR), Excel (.xlsx) / CSV spreadsheets, or pasted text.
 */
class KhatabookImportParser(
    private val context: Context,
    private val spreadsheetHelper: SpreadsheetImportHelper
) {
    private val displayDateFmt = SimpleDateFormat("dd MMM yyyy", Locale.US)

    suspend fun parseUri(uri: Uri, forcedKind: String? = null): KhatabookImportResult {
        val fileName = queryDisplayName(uri)
        val mime = context.contentResolver.getType(uri).orEmpty().lowercase()

        val isPdf = forcedKind == "PDF" ||
            mime.contains("pdf") ||
            fileName.endsWith(".pdf", ignoreCase = true)
        val isSpreadsheet = forcedKind == "EXCEL" ||
            mime.contains("spreadsheet") ||
            mime.contains("excel") ||
            mime.contains("csv") ||
            mime.contains("comma-separated") ||
            fileName.endsWith(".xlsx", ignoreCase = true) ||
            fileName.endsWith(".csv", ignoreCase = true)

        return when {
            isPdf -> parsePdfUri(uri, fileName.ifBlank { "PDF Document" })
            isSpreadsheet -> parseSpreadsheetUri(uri, fileName.ifBlank { "Spreadsheet" })
            else -> parseImageUri(uri, fileName.ifBlank { "Khatabook Photo" })
        }
    }

    private suspend fun parseImageUri(uri: Uri, label: String): KhatabookImportResult {
        val bitmap = decodeScaledBitmap(uri, maxDim = 2200)
            ?: throw IllegalStateException("Unable to decode selected image")
        return try {
            val visionText = recognizeBitmap(bitmap)
            val reconstructed = reconstructSpatialLines(visionText)
            val entries = parseLinesFromText(reconstructed)
            KhatabookImportResult(
                sourceLabel = label,
                rawExtractedText = reconstructed,
                entries = entries,
                warnings = if (entries.isEmpty()) listOf("Could not auto-detect amounts. Review raw text or add a row manually.") else emptyList()
            )
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun parsePdfUri(uri: Uri, label: String): KhatabookImportResult {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IllegalStateException("Unable to open selected PDF")
        val allLines = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                val pageCount = renderer.pageCount
                val maxPages = pageCount.coerceAtMost(12)
                if (pageCount > maxPages) {
                    warnings.add("PDF has $pageCount pages; imported first $maxPages pages.")
                }
                for (i in 0 until maxPages) {
                    renderer.openPage(i).use { page ->
                        val scale = (1800f / max(1, page.width)).coerceIn(1.5f, 3.0f)
                        val w = (page.width * scale).roundToInt().coerceAtLeast(100)
                        val h = (page.height * scale).roundToInt().coerceAtLeast(100)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        try {
                            Canvas(bmp).drawColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val visionText = recognizeBitmap(bmp)
                            val pageText = reconstructSpatialLines(visionText)
                            if (pageText.isNotBlank()) allLines.add(pageText)
                        } finally {
                            bmp.recycle()
                        }
                    }
                }
            }
        }
        val combined = allLines.joinToString("\n")
        val entries = parseLinesFromText(combined)
        if (entries.isEmpty()) {
            warnings.add("No clear amounts found in PDF. Review raw text or enter rows below.")
        }
        return KhatabookImportResult(
            sourceLabel = label,
            rawExtractedText = combined,
            entries = entries,
            warnings = warnings
        )
    }

    private fun parseSpreadsheetUri(uri: Uri, label: String): KhatabookImportResult {
        val preview = spreadsheetHelper.parseUri(uri, label)
        val allRows = listOf(preview.headers) + preview.rows
        val headerIdx = findLikelyHeaderRowIndex(allRows)
        val rawText = allRows.joinToString("\n") { it.joinToString(" | ") }

        if (headerIdx >= 0) {
            val headers = allRows[headerIdx].map { it.trim().lowercase() }
            val dataRows = allRows.drop(headerIdx + 1)
            val entries = parseTableRows(headers, dataRows)
            return KhatabookImportResult(
                sourceLabel = label,
                rawExtractedText = rawText,
                entries = entries,
                warnings = preview.warnings + if (entries.isEmpty()) listOf("No non-zero Udhaar/Payment rows matched columns.") else emptyList()
            )
        }

        // Headerless CSV/XLSX -> run smart line parser on joined rows
        val fallbackText = allRows.joinToString("\n") { it.filter(String::isNotBlank).joinToString("  ") }
        val entries = parseLinesFromText(fallbackText)
        return KhatabookImportResult(
            sourceLabel = label,
            rawExtractedText = rawText,
            entries = entries,
            warnings = preview.warnings
        )
    }

    internal fun parseTableRows(headers: List<String>, rows: List<List<String>>): List<ParsedKhatabookEntry> {
        val dateCol = headers.indexOfFirst { it.contains("date") || it.contains("dt") || it.contains("tarikh") }
        val descCol = headers.indexOfFirst {
            it.contains("desc") || it.contains("item") || it.contains("particular") ||
                it.contains("detail") || it.contains("note") || it.contains("remark") || it.contains("name")
        }
        val typeCol = headers.indexOfFirst { it.contains("type") || it.contains("mode") }
        val debitCol = headers.indexOfFirst {
            it.contains("debit") || it.contains("udhaar") || it.contains("udhar") ||
                it == "dr" || it.contains("given") || it.contains("due")
        }
        val creditCol = headers.indexOfFirst {
            it.contains("credit") || it.contains("payment") || it.contains("paid") ||
                it.contains("jama") || it.contains("received") || it == "cr"
        }
        val amountCol = headers.indexOfFirst {
            it.contains("amount") || it.contains("amt") || it.contains("rs") || it.contains("rupee")
        }

        val now = System.currentTimeMillis()
        val parsed = mutableListOf<ParsedKhatabookEntry>()
        var idx = 0

        for (row in rows) {
            if (row.all { it.isBlank() }) continue
            val firstLower = row.firstOrNull()?.trim()?.lowercase().orEmpty()
            if (firstLower.startsWith("total") || firstLower.startsWith("closing") || firstLower.startsWith("opening balance")) {
                continue
            }

            val dateMillis = dateCol.takeIf { it >= 0 }
                ?.let { parseFlexibleDate(row.getOrNull(it).orEmpty()) } ?: now
            val dateDisp = synchronized(displayDateFmt) { displayDateFmt.format(dateMillis) }
            val rawDesc = descCol.takeIf { it >= 0 }?.let { row.getOrNull(it)?.trim() }.orEmpty()
            val rowJoin = row.filter { it.isNotBlank() }.joinToString(" ")

            val debitVal = debitCol.takeIf { it >= 0 }?.let { parseCleanAmountPaise(row.getOrNull(it).orEmpty()) } ?: 0L
            val creditVal = creditCol.takeIf { it >= 0 }?.let { parseCleanAmountPaise(row.getOrNull(it).orEmpty()) } ?: 0L

            if (debitVal > 0L || creditVal > 0L) {
                if (debitVal > 0L) {
                    idx++
                    parsed.add(
                        ParsedKhatabookEntry(
                            id = "row_$idx",
                            dateMillis = dateMillis,
                            dateDisplay = dateDisp,
                            description = rawDesc.ifBlank { "Khatabook Udhaar #$idx" },
                            type = ImportedKhatabookEntryType.UDHAAR,
                            amountPaise = debitVal,
                            rawSource = rowJoin
                        )
                    )
                }
                if (creditVal > 0L) {
                    idx++
                    parsed.add(
                        ParsedKhatabookEntry(
                            id = "row_$idx",
                            dateMillis = dateMillis,
                            dateDisplay = dateDisp,
                            description = rawDesc.ifBlank { "Khatabook Payment #$idx" },
                            type = ImportedKhatabookEntryType.PAYMENT,
                            amountPaise = creditVal,
                            rawSource = rowJoin
                        )
                    )
                }
            } else {
                val singleAmt = amountCol.takeIf { it >= 0 }?.let { parseCleanAmountPaise(row.getOrNull(it).orEmpty()) }
                    ?: row.asReversed().firstNotNullOfOrNull { cell -> parseCleanAmountPaise(cell) }
                    ?: 0L
                if (singleAmt > 0L) {
                    idx++
                    val typeHint = ((typeCol.takeIf { it >= 0 }?.let { row.getOrNull(it) }.orEmpty()) + " " + rawDesc).lowercase()
                    val isPayment = looksLikePayment(typeHint)
                    parsed.add(
                        ParsedKhatabookEntry(
                            id = "row_$idx",
                            dateMillis = dateMillis,
                            dateDisplay = dateDisp,
                            description = rawDesc.ifBlank { if (isPayment) "Khatabook Payment #$idx" else "Khatabook Udhaar #$idx" },
                            type = if (isPayment) ImportedKhatabookEntryType.PAYMENT else ImportedKhatabookEntryType.UDHAAR,
                            amountPaise = singleAmt,
                            rawSource = rowJoin
                        )
                    )
                }
            }
        }
        return parsed
    }

    /**
     * Parses free-form OCR text or pasted physical ledger lines into structured Udhaar/Payment entries.
     */
    fun parseLinesFromText(rawText: String, nowUtc: Long = System.currentTimeMillis()): List<ParsedKhatabookEntry> {
        val result = mutableListOf<ParsedKhatabookEntry>()
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }
        var idx = 0

        for (line in lines) {
            val lower = line.lowercase()
            // Skip obvious table headers or grand totals
            if ((lower.contains("debit") && lower.contains("credit")) ||
                (lower.contains("date") && lower.contains("description")) ||
                lower.startsWith("total") ||
                lower.startsWith("closing") ||
                lower.startsWith("generated")
            ) {
                continue
            }

            // Detect and extract date prefix/token
            val dateMatch = DATE_REGEX.find(line)
            val parsedDate = dateMatch?.let { parseFlexibleDate(it.value) } ?: nowUtc
            val dateDisp = synchronized(displayDateFmt) { displayDateFmt.format(parsedDate) }

            val lineWithoutDate = if (dateMatch != null) {
                line.removeRange(dateMatch.range).trim()
            } else line

            // Find all currency / numeric candidates (ignore >=10 digit phone numbers)
            val amountMatches = AMOUNT_REGEX.findAll(lineWithoutDate)
                .filter { match ->
                    val digitsOnly = match.value.filter(Char::isDigit)
                    digitsOnly.length in 1..8
                }
                .toList()

            if (amountMatches.isEmpty()) continue

            // If a line contains explicit "-200" or "(cr)" or payment keywords -> PAYMENT
            val hasTwoColumns = amountMatches.size >= 2 && (line.contains("|") || line.contains("\t") || lineWithoutDate.contains("  "))
            if (hasTwoColumns) {
                // Likely [Debit, Credit] or [Debit, Credit, Balance]
                val firstPaise = parseCleanAmountPaise(amountMatches[0].value) ?: 0L
                val secondPaise = parseCleanAmountPaise(amountMatches[1].value) ?: 0L
                val desc = cleanDescription(lineWithoutDate.substring(0, amountMatches.first().range.first))
                if (firstPaise > 0L && secondPaise == 0L) {
                    idx++
                    result.add(
                        ParsedKhatabookEntry(
                            id = "ocr_$idx",
                            dateMillis = parsedDate,
                            dateDisplay = dateDisp,
                            description = desc.ifBlank { "Physical Khata Entry #$idx" },
                            type = ImportedKhatabookEntryType.UDHAAR,
                            amountPaise = firstPaise,
                            rawSource = line
                        )
                    )
                    continue
                } else if (secondPaise > 0L && firstPaise == 0L) {
                    idx++
                    result.add(
                        ParsedKhatabookEntry(
                            id = "ocr_$idx",
                            dateMillis = parsedDate,
                            dateDisplay = dateDisp,
                            description = desc.ifBlank { "Physical Khata Payment #$idx" },
                            type = ImportedKhatabookEntryType.PAYMENT,
                            amountPaise = secondPaise,
                            rawSource = line
                        )
                    )
                    continue
                }
            }

            val chosenMatch = amountMatches.last()
            val rawAmtToken = chosenMatch.value
            val isNegativePrefix = rawAmtToken.trimStart().startsWith("-")
            val amountPaise = parseCleanAmountPaise(rawAmtToken.replace("-", "")) ?: 0L
            if (amountPaise <= 0L) continue

            val beforeAmt = lineWithoutDate.substring(0, chosenMatch.range.first)
            val afterAmt = lineWithoutDate.substring(chosenMatch.range.last + 1)
            val combinedContext = "$beforeAmt $afterAmt".lowercase()
            val isPayment = isNegativePrefix || looksLikePayment(combinedContext)

            val cleanedDesc = cleanDescription("$beforeAmt $afterAmt")
                .ifBlank { if (isPayment) "Physical Khata Payment #${idx + 1}" else "Physical Khata Udhaar #${idx + 1}" }

            idx++
            result.add(
                ParsedKhatabookEntry(
                    id = "ocr_$idx",
                    dateMillis = parsedDate,
                    dateDisplay = dateDisp,
                    description = cleanedDesc,
                    type = if (isPayment) ImportedKhatabookEntryType.PAYMENT else ImportedKhatabookEntryType.UDHAAR,
                    amountPaise = amountPaise,
                    rawSource = line
                )
            )
        }
        return result
    }

    private fun reconstructSpatialLines(visionText: Text): String {
        val allLines = visionText.textBlocks.flatMap { it.lines }
        if (allLines.isEmpty()) return visionText.text
        val withBoxes = allLines.filter { it.boundingBox != null }
        if (withBoxes.isEmpty()) return visionText.text

        val sortedByY = withBoxes.sortedBy { it.boundingBox!!.centerY() }
        val rows = mutableListOf<MutableList<Text.Line>>()

        for (line in sortedByY) {
            val box = line.boundingBox!!
            val cy = box.centerY()
            val h = box.height().coerceAtLeast(12)
            val matchingRow = rows.lastOrNull()?.let { prevRow ->
                val prevCy = prevRow.map { it.boundingBox!!.centerY() }.average()
                val prevH = prevRow.map { it.boundingBox!!.height() }.average()
                val tol = max(max(h, prevH.roundToInt()) * 0.65, 18.0)
                if (abs(cy - prevCy) <= tol) prevRow else null
            }
            if (matchingRow != null) {
                matchingRow.add(line)
            } else {
                rows.add(mutableListOf(line))
            }
        }

        return rows.joinToString("\n") { row ->
            row.sortedBy { it.boundingBox!!.left }.joinToString("  ") { it.text.trim() }
        }
    }

    private suspend fun recognizeBitmap(bitmap: Bitmap): Text {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val input = InputImage.fromBitmap(bitmap, 0)
        return suspendCancellableCoroutine { cont ->
            recognizer.process(input)
                .addOnSuccessListener { result ->
                    recognizer.close()
                    if (cont.isActive) cont.resume(result)
                }
                .addOnFailureListener { err ->
                    recognizer.close()
                    if (cont.isActive) cont.resumeWithException(err)
                }
        }
    }

    private fun decodeScaledBitmap(uri: Uri, maxDim: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val origW = boundsOpts.outWidth
        val origH = boundsOpts.outHeight
        if (origW <= 0 || origH <= 0) return null

        var sampleSize = 1
        while (origW / sampleSize > maxDim || origH / sampleSize > maxDim) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val rawBitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
            runCatching { ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }.getOrNull()
        } ?: ExifInterface.ORIENTATION_NORMAL

        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return rawBitmap
        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
        if (rotated !== rawBitmap) rawBitmap.recycle()
        return rotated
    }

    private fun findLikelyHeaderRowIndex(rows: List<List<String>>): Int {
        val limit = rows.size.coerceAtMost(10)
        for (i in 0 until limit) {
            val joined = rows[i].joinToString(" ").lowercase()
            val hits = listOf("date", "desc", "item", "particular", "debit", "credit", "udhaar", "payment", "amount", "balance")
                .count { joined.contains(it) }
            if (hits >= 2) return i
        }
        return -1
    }

    private fun parseCleanAmountPaise(raw: String): Long? {
        val cleaned = raw
            .replace("₹", "")
            .replace(Regex("(?i)rs\\.?"), "")
            .replace("/-", "")
            .replace("(", "")
            .replace(")", "")
            .replace(",", "")
            .trim()
        return MoneyUtils.parseRupeesToPaise(cleaned, allowNegative = false)
    }

    private fun looksLikePayment(contextLower: String): Boolean {
        val payWords = listOf("jama", "paid", "payment", "received", "recvd", "credit", " cr", "upi", "gpay", "phonepe", "paytm", "neft", "bank")
        val debitWords = listOf("udhaar", "udhar", "debit", " dr", "baki", "given", "bill")
        val hasPay = payWords.any { contextLower.contains(it) }
        val hasDebit = debitWords.any { contextLower.contains(it) }
        return hasPay && !hasDebit
    }

    private fun cleanDescription(raw: String): String {
        return raw
            .replace(Regex("(?i)\\b(rs\\.?|inr|dr|cr|/-)\\b"), " ")
            .replace("₹", " ")
            .replace("|", " ")
            .replace(Regex("\\s+"), " ")
            .trim(' ', '-', ':', '|', ',', '.')
    }

    private fun parseFlexibleDate(text: String): Long? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val patterns = listOf(
            "dd/MM/yyyy", "d/M/yyyy", "dd-MM-yyyy", "d-M-yyyy",
            "dd/MM/yy", "d/M/yy", "dd-MM-yy", "d-M-yy",
            "yyyy-MM-dd", "dd MMM yyyy", "d MMM yyyy", "dd MMM yy"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
                val date = sdf.parse(trimmed) ?: continue
                val cal = Calendar.getInstance().apply { time = date }
                if (cal.get(Calendar.YEAR) < 100) {
                    cal.add(Calendar.YEAR, 2000)
                }
                return cal.timeInMillis
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun queryDisplayName(uri: Uri): String {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment.orEmpty()
    }

    companion object {
        private val DATE_REGEX = Regex(
            """\b(\d{1,2}[/-]\d{1,2}([/-]\d{2,4})?|\d{4}-\d{1,2}-\d{1,2}|\d{1,2}\s+(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*(\s+\d{2,4})?)\b""",
            RegexOption.IGNORE_CASE
        )
        private val AMOUNT_REGEX = Regex(
            """-?(?:₹|rs\.?\s*)?\d{1,3}(?:,\d{2,3})*(?:\.\d{1,2})?(?:\s*/-)?|-?(?:₹|rs\.?\s*)?\d+(?:\.\d{1,2})?(?:\s*/-)?""",
            RegexOption.IGNORE_CASE
        )
    }
}
