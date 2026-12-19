package com.meterpulse.app.data.qr

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.meterpulse.app.R
import com.meterpulse.app.domain.qr.MeterQrLabelItem
import com.meterpulse.app.domain.qr.MeterQrLabelSpec
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.common.labelRes
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.OutputStream
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 100 % offline native Android [PdfDocument] renderer for print-ready A4 QR meter sticker sheets
 * (`595 × 842 pt`, 2×4 grid = 8 stickers/page).
 *
 * Print-safety guarantees:
 * - Always draws crisp high-contrast black ink on pure white paper regardless of app theme
 *   (Modern Daylight or AMOLED Dark).
 * - Renders QR codes as razor-sharp vector squares (`Canvas.drawRect`) with a strict 4-module
 *   white quiet zone and Error Correction Level Q for basement lighting and mild wear.
 * - Actively ellipsizes every dynamic label via [Paint.breakText] so long names/locations never
 *   overflow sticker cells.
 * - Guaranteed `PdfDocument.close()` in `try / finally`.
 */
@Singleton
class MeterQrLabelPdfRenderer @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {

    fun renderToStream(
        labels: List<MeterQrLabelItem>,
        asOfDate: LocalDate,
        outputStream: OutputStream,
    ) {
        require(labels.isNotEmpty()) { "At least one meter label is required to render QR PDF." }

        val document = PdfDocument()
        val paints = StickerPaints()
        val totalPages = MeterQrLabelSpec.pageCountFor(labels.size)
        val pages = labels.chunked(MeterQrLabelSpec.LABELS_PER_PAGE)

        try {
            pages.forEachIndexed { pageIndex, pageLabels ->
                val pageInfo = PdfDocument.PageInfo.Builder(
                    MeterQrLabelSpec.PAGE_WIDTH_PT,
                    MeterQrLabelSpec.PAGE_HEIGHT_PT,
                    pageIndex + 1,
                ).create()
                val page = document.startPage(pageInfo)
                try {
                    drawPage(
                        canvas = page.canvas,
                        labels = pageLabels,
                        pageNumber = pageIndex + 1,
                        totalPages = totalPages,
                        asOfDate = asOfDate,
                        paints = paints,
                    )
                } finally {
                    document.finishPage(page)
                }
            }
            document.writeTo(outputStream)
            outputStream.flush()
        } finally {
            document.close()
        }
    }

    private fun drawPage(
        canvas: Canvas,
        labels: List<MeterQrLabelItem>,
        pageNumber: Int,
        totalPages: Int,
        asOfDate: LocalDate,
        paints: StickerPaints,
    ) {
        // Explicit pure white paper background regardless of app theme.
        canvas.drawColor(Color.WHITE)

        // Compact print-safe page header.
        val headerTitle = context.getString(R.string.qr_pdf_sheet_title)
        val headerHint = context.getString(
            R.string.qr_pdf_sheet_subtitle,
            GermanNumberFormat.formatDate(asOfDate),
        )
        canvas.drawText(
            ellipsize(headerTitle, paints.pageTitle, CONTENT_WIDTH_PT),
            MARGIN_X_PT,
            HEADER_TITLE_Y_PT,
            paints.pageTitle,
        )
        canvas.drawText(
            ellipsize(headerHint, paints.pageSubtitle, CONTENT_WIDTH_PT),
            MARGIN_X_PT,
            HEADER_SUBTITLE_Y_PT,
            paints.pageSubtitle,
        )

        // 2×4 sticker grid.
        val cellWidth = (CONTENT_WIDTH_PT - GAP_X_PT) / MeterQrLabelSpec.COLUMNS.toFloat()
        val cellHeight = (GRID_HEIGHT_PT - (GAP_Y_PT * (MeterQrLabelSpec.ROWS - 1))) /
            MeterQrLabelSpec.ROWS.toFloat()

        labels.forEachIndexed { index, item ->
            val col = index % MeterQrLabelSpec.COLUMNS
            val row = index / MeterQrLabelSpec.COLUMNS
            val left = MARGIN_X_PT + col * (cellWidth + GAP_X_PT)
            val top = GRID_TOP_PT + row * (cellHeight + GAP_Y_PT)
            val cellRect = RectF(left, top, left + cellWidth, top + cellHeight)
            drawStickerCell(canvas = canvas, rect = cellRect, item = item, paints = paints)
        }

        // Subtle footer.
        val footerLeft = context.getString(R.string.pdf_footer_brand)
        val footerRight = context.getString(R.string.pdf_footer_page_of, pageNumber, totalPages)
        canvas.drawText(footerLeft, MARGIN_X_PT, FOOTER_Y_PT, paints.footerLeft)
        canvas.drawText(footerRight, PAGE_RIGHT_PT, FOOTER_Y_PT, paints.footerRight)
    }

    private fun drawStickerCell(
        canvas: Canvas,
        rect: RectF,
        item: MeterQrLabelItem,
        paints: StickerPaints,
    ) {
        // Pure white sticker card + dashed cut guide + crisp corner crop ticks.
        canvas.drawRect(rect, paints.whiteFill)
        canvas.drawRect(rect, paints.cutBorder)
        drawCornerCutMarks(canvas, rect, paints.cornerTick)

        val pad = 12f
        val innerHeight = rect.height() - pad * 2f
        val qrOuterSize = minOf(innerHeight, rect.width() * 0.44f)
        val qrLeft = rect.left + pad
        val qrTop = rect.top + (rect.height() - qrOuterSize) / 2f

        // Crisp vector QR code with guaranteed 4-module white quiet zone.
        val matrix = MeterQrCodeEngine.encodeMatrix(item.qrPayload)
        drawVectorQr(
            canvas = canvas,
            matrix = matrix,
            left = qrLeft,
            top = qrTop,
            outerSize = qrOuterSize,
            paints = paints,
        )

        // Human-readable metadata on the right half of the sticker.
        val textLeft = qrLeft + qrOuterSize + 10f
        val textMaxWidth = (rect.right - pad - textLeft).coerceAtLeast(36f)
        var cursorY = rect.top + pad + 11f

        // 1. Medium/Type badge pill (high-contrast B&W printer friendly)
        val typeLabel = context.getString(item.meterType.labelRes())
        val clippedBadge = ellipsize(typeLabel, paints.badgeText, textMaxWidth - 12f)
        val badgeW = (paints.badgeText.measureText(clippedBadge) + 12f).coerceAtMost(textMaxWidth)
        val badgeRect = RectF(textLeft, cursorY - 10f, textLeft + badgeW, cursorY + 4f)
        canvas.drawRoundRect(badgeRect, 3f, 3f, paints.badgeBg)
        canvas.drawRoundRect(badgeRect, 3f, 3f, paints.badgeStroke)
        canvas.drawText(clippedBadge, textLeft + 6f, cursorY, paints.badgeText)
        cursorY += 20f

        // 2. Meter name (bold, up to 2 wrapped lines with ellipsis)
        val nameLines = wrapTwoLines(item.meterName.trim(), paints.meterName, textMaxWidth)
        for (line in nameLines) {
            canvas.drawText(line, textLeft, cursorY, paints.meterName)
            cursorY += 15f
        }
        cursorY += 3f

        // 3. Meter number (if present)
        val meterNo = item.meterNumber.trim()
        if (meterNo.isNotEmpty()) {
            val numberLine = context.getString(R.string.qr_pdf_label_number, meterNo)
            canvas.drawText(
                ellipsize(numberLine, paints.meterNumber, textMaxWidth),
                textLeft,
                cursorY,
                paints.meterNumber,
            )
            cursorY += 14f
        }

        // 4. Location (if present)
        val location = item.location?.trim().orEmpty()
        if (location.isNotEmpty()) {
            val locLine = context.getString(R.string.qr_pdf_label_location, location)
            canvas.drawText(
                ellipsize(locLine, paints.meterLocation, textMaxWidth),
                textLeft,
                cursorY,
                paints.meterLocation,
            )
        }

        // 5. Subtle bottom brand & scan hint
        val scanHint = context.getString(R.string.qr_pdf_label_scan_hint)
        canvas.drawText(
            ellipsize(scanHint, paints.stickerFooter, textMaxWidth),
            textLeft,
            rect.bottom - pad,
            paints.stickerFooter,
        )
    }

    private fun drawVectorQr(
        canvas: Canvas,
        matrix: QrCodeMatrix,
        left: Float,
        top: Float,
        outerSize: Float,
        paints: StickerPaints,
    ) {
        // Explicit white quiet-zone box.
        canvas.drawRect(left, top, left + outerSize, top + outerSize, paints.whiteFill)

        val quiet = MeterQrLabelSpec.QUIET_ZONE_MODULES
        val totalModules = matrix.size + quiet * 2
        val moduleSize = outerSize / totalModules.toFloat()
        val originX = left + quiet * moduleSize
        val originY = top + quiet * moduleSize

        // Slight 0.15 pt overlap avoids sub-pixel hairline gaps between adjacent dark modules on PDF viewers.
        val overlap = 0.15f
        for (y in 0 until matrix.size) {
            val modTop = originY + y * moduleSize
            val modBottom = modTop + moduleSize + overlap
            for (x in 0 until matrix.size) {
                if (matrix.isDark(x, y)) {
                    val modLeft = originX + x * moduleSize
                    canvas.drawRect(modLeft, modTop, modLeft + moduleSize + overlap, modBottom, paints.qrBlack)
                }
            }
        }
    }

    private fun drawCornerCutMarks(canvas: Canvas, rect: RectF, paint: Paint) {
        val tick = 6f
        // Top-left
        canvas.drawLine(rect.left, rect.top, rect.left + tick, rect.top, paint)
        canvas.drawLine(rect.left, rect.top, rect.left, rect.top + tick, paint)
        // Top-right
        canvas.drawLine(rect.right - tick, rect.top, rect.right, rect.top, paint)
        canvas.drawLine(rect.right, rect.top, rect.right, rect.top + tick, paint)
        // Bottom-left
        canvas.drawLine(rect.left, rect.bottom, rect.left + tick, rect.bottom, paint)
        canvas.drawLine(rect.left, rect.bottom - tick, rect.left, rect.bottom, paint)
        // Bottom-right
        canvas.drawLine(rect.right - tick, rect.bottom, rect.right, rect.bottom, paint)
        canvas.drawLine(rect.right, rect.bottom - tick, rect.right, rect.bottom, paint)
    }

    private fun wrapTwoLines(text: String, paint: Paint, maxWidth: Float): List<String> {
        if (text.isEmpty()) return emptyList()
        val firstCount = paint.breakText(text, true, maxWidth, null)
        if (firstCount >= text.length) return listOf(text)

        val rawFirst = text.substring(0, firstCount)
        val lastSpace = rawFirst.lastIndexOf(' ')
        val splitIndex = if (lastSpace >= 3) lastSpace else firstCount
        val line1 = text.substring(0, splitIndex).trim()
        val rest = text.substring(splitIndex).trim()
        return if (rest.isEmpty()) {
            listOf(line1)
        } else {
            listOf(line1, ellipsize(rest, paint, maxWidth))
        }
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (text.isEmpty() || paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        val available = (maxWidth - paint.measureText(ellipsis)).coerceAtLeast(0f)
        val fitCount = paint.breakText(text, true, available, null)
        return if (fitCount <= 0) ellipsis else text.substring(0, fitCount).trimEnd() + ellipsis
    }

    private class StickerPaints {
        val whiteFill = Paint().apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val qrBlack = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL
            isAntiAlias = false
        }
        val cutBorder = Paint().apply {
            color = Color.rgb(160, 166, 174)
            style = Paint.Style.STROKE
            strokeWidth = 0.7f
            pathEffect = DashPathEffect(floatArrayOf(4f, 4f), 0f)
            isAntiAlias = true
        }
        val cornerTick = Paint().apply {
            color = Color.rgb(60, 66, 74)
            style = Paint.Style.STROKE
            strokeWidth = 1.0f
            isAntiAlias = false
        }
        val pageTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 14f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val pageSubtitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(75, 85, 99)
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(243, 244, 246)
            style = Paint.Style.FILL
        }
        val badgeStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(180, 186, 194)
            style = Paint.Style.STROKE
            strokeWidth = 0.6f
        }
        val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(17, 24, 39)
            textSize = 8.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val meterName = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 12.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val meterNumber = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(31, 41, 55)
            textSize = 9.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        val meterLocation = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(75, 85, 99)
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val stickerFooter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(107, 114, 128)
            textSize = 8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val footerLeft = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(107, 114, 128)
            textSize = 8.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val footerRight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(107, 114, 128)
            textSize = 8.5f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
    }

    companion object {
        private const val MARGIN_X_PT = 24f
        private const val PAGE_RIGHT_PT = MeterQrLabelSpec.PAGE_WIDTH_PT - MARGIN_X_PT
        private const val CONTENT_WIDTH_PT = MeterQrLabelSpec.PAGE_WIDTH_PT - MARGIN_X_PT * 2f
        private const val HEADER_TITLE_Y_PT = 36f
        private const val HEADER_SUBTITLE_Y_PT = 50f
        private const val GRID_TOP_PT = 64f
        private const val GRID_BOTTOM_PT = 806f
        private const val GRID_HEIGHT_PT = GRID_BOTTOM_PT - GRID_TOP_PT
        private const val GAP_X_PT = 12f
        private const val GAP_Y_PT = 10f
        private const val FOOTER_Y_PT = 826f
    }
}
