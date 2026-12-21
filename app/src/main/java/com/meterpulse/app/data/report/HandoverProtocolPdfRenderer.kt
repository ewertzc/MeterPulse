package com.meterpulse.app.data.report

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.graphics.withSave
import com.meterpulse.app.R
import com.meterpulse.app.data.ocr.ReadingPhotoStorage
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.UtilityMedium
import com.meterpulse.app.domain.report.HandoverMeterEntry
import com.meterpulse.app.domain.report.HandoverMeterPhoto
import com.meterpulse.app.domain.report.HandoverProtocolData
import com.meterpulse.app.domain.report.HandoverReason
import com.meterpulse.app.domain.report.HandoverRegisterReading
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.common.shortLabelRes
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.OutputStream
import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 100% offline native Android [PdfDocument] renderer producing print-friendly white A4 meter
 * handover protocols (`595 x 842 pt`) for move-in, move-out, meter replacement, and general
 * handovers.
 *
 * Guardrails:
 * - Two-pass pagination (`dryRun = true` counts exact total pages, `dryRun = false` renders exact
 *   `Page X / Y` footers).
 * - Atomic meter cards and an atomic Notes + Signatures block that never splits across pages.
 * - Optional proof photo thumbnails enforce canonical path confinement inside
 *   `filesDir/reading_photos/`, `ImageDecoder` downsampling + automatic EXIF orientation handling
 *   (`ALLOCATOR_SOFTWARE` for `PdfDocument`), proportional `fitCenter` drawing, and guaranteed
 *   `bitmap.recycle()`.
 * - Guaranteed `PdfDocument.close()` in `try / finally`.
 */
@Singleton
class HandoverProtocolPdfRenderer @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val readingPhotoStorage: ReadingPhotoStorage,
) {

    private data class ValidatedMeterPhoto(
        val photo: HandoverMeterPhoto,
        val file: File,
    )

    fun renderToStream(protocol: HandoverProtocolData, outputStream: OutputStream) {
        val locale = resolveActiveLocale()
        val formatter = LocalePdfFormatter(locale)
        val paints = HandoverPdfPaints()

        // Validate candidate proof photos once up front (bounds-only check, 0 pixel allocation)
        // so Pass 1 and Pass 2 agree identically on card heights and pagination.
        val validatedPhotosByMeter: Map<Long, List<ValidatedMeterPhoto>> = if (protocol.includePhotos) {
            protocol.meters.associate { meter ->
                meter.meterId to resolveValidMeterPhotos(meter.distinctPhotos)
            }
        } else {
            emptyMap()
        }

        // Pass 1: dry-run layout to compute exact total page count.
        val totalPages = renderPass(
            protocol = protocol,
            validatedPhotosByMeter = validatedPhotosByMeter,
            formatter = formatter,
            paints = paints,
            document = null,
            totalPages = 1,
        )

        // Pass 2: draw pages into PdfDocument with guaranteed close().
        val document = PdfDocument()
        try {
            renderPass(
                protocol = protocol,
                validatedPhotosByMeter = validatedPhotosByMeter,
                formatter = formatter,
                paints = paints,
                document = document,
                totalPages = totalPages,
            )
            document.writeTo(outputStream)
            outputStream.flush()
        } finally {
            document.close()
        }
    }

    private fun renderPass(
        protocol: HandoverProtocolData,
        validatedPhotosByMeter: Map<Long, List<ValidatedMeterPhoto>>,
        formatter: LocalePdfFormatter,
        paints: HandoverPdfPaints,
        document: PdfDocument?,
        totalPages: Int,
    ): Int {
        val writer = PageWriter(
            document = document,
            totalPages = totalPages,
            paints = paints,
            footerLeft = context.getString(R.string.handover_pdf_footer_brand),
            footerTemplate = { pageNum, total ->
                context.getString(R.string.pdf_footer_page_of, pageNum, total)
            },
        )

        writer.startFirstPage()

        // 1. Document header (title, occasion badge, handover & creation dates)
        drawDocumentHeader(writer, protocol, formatter, paints)

        // 2. Property & Parties block (filled values or subtle handwritten lines)
        drawPropertyAndPartiesBlock(writer, protocol, paints)

        // 3. Meters block (each meter card kept atomic)
        drawMetersSection(writer, protocol, validatedPhotosByMeter, formatter, paints)

        // 4. Atomic Notes + Signatures block (never split across two pages)
        drawAtomicNotesAndSignaturesBlock(writer, protocol, paints)

        writer.finishCurrentPage()
        return writer.pageNumber
    }

    private fun drawDocumentHeader(
        writer: PageWriter,
        protocol: HandoverProtocolData,
        formatter: LocalePdfFormatter,
        paints: HandoverPdfPaints,
    ) {
        val topY = writer.cursorY
        writer.draw { canvas ->
            canvas.drawRect(MARGIN_LEFT, topY, MARGIN_RIGHT, topY + 3f, paints.accentBar)
        }
        writer.cursorY += 18f

        val title = context.getString(R.string.handover_pdf_title)
        val handoverDateLine = context.getString(
            R.string.handover_pdf_handover_date,
            formatter.formatDate(protocol.handoverDate),
        )
        val createdLine = context.getString(
            R.string.handover_pdf_generated_on,
            formatter.formatDate(protocol.generatedOn),
        )

        writer.drawText(title, MARGIN_LEFT, writer.cursorY, paints.docTitle, CONTENT_WIDTH * 0.60f)
        writer.drawTextRight(handoverDateLine, MARGIN_RIGHT, writer.cursorY - 1f, paints.headerDateRight, CONTENT_WIDTH * 0.38f)
        writer.cursorY += 16f

        // Reason badge on left, creation date on right
        val reasonLabel = context.getString(protocol.reason.labelRes())
        val (badgeFill, badgeTextColor) = reasonBadgeColors(protocol.reason)
        val badgeTextWidth = paints.badgeText.measureText(reasonLabel)
        val badgeWidth = (badgeTextWidth + 16f).coerceAtMost(CONTENT_WIDTH * 0.55f)
        val badgeHeight = 16f
        val badgeTop = writer.cursorY - 11.5f

        writer.draw { canvas ->
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = badgeFill
                style = Paint.Style.FILL
            }
            val textPaint = Paint(paints.badgeText).apply {
                color = badgeTextColor
            }
            val rect = RectF(MARGIN_LEFT, badgeTop, MARGIN_LEFT + badgeWidth, badgeTop + badgeHeight)
            canvas.drawRoundRect(rect, 4f, 4f, fillPaint)
            canvas.drawText(
                ellipsizeText(reasonLabel, textPaint, badgeWidth - 12f),
                MARGIN_LEFT + 8f,
                badgeTop + 11.2f,
                textPaint,
            )
        }
        writer.drawTextRight(createdLine, MARGIN_RIGHT, writer.cursorY, paints.captionRight, CONTENT_WIDTH * 0.40f)

        writer.cursorY += 12f
        writer.drawDivider()
        writer.cursorY += 12f
    }

    private fun drawPropertyAndPartiesBlock(
        writer: PageWriter,
        protocol: HandoverProtocolData,
        paints: HandoverPdfPaints,
    ) {
        val innerWidth = CONTENT_WIDTH - 24f
        val addressLines = protocol.propertyAddress?.let {
            wrapLines(it, paints.fieldValue, innerWidth, maxLines = 2)
        }.orEmpty()
        val addressContentHeight = if (addressLines.isNotEmpty()) {
            addressLines.size * 12.5f
        } else {
            14f
        }
        val partyRowHeight = 28f
        val boxHeight = 10f + 10f + addressContentHeight + 7f + partyRowHeight + 8f
        val totalHeight = 16f + boxHeight + 10f

        writer.ensureSpace(totalHeight)

        writer.drawText(
            text = context.getString(R.string.handover_pdf_section_property),
            x = MARGIN_LEFT,
            y = writer.cursorY + 10f,
            paint = paints.sectionHeading,
            maxWidth = CONTENT_WIDTH,
        )
        writer.cursorY += 16f

        val boxTop = writer.cursorY
        writer.draw { canvas ->
            val rect = RectF(MARGIN_LEFT, boxTop, MARGIN_RIGHT, boxTop + boxHeight)
            canvas.drawRoundRect(rect, 6f, 6f, paints.boxFill)
            canvas.drawRoundRect(rect, 6f, 6f, paints.boxBorder)
        }

        val leftX = MARGIN_LEFT + 12f
        var y = boxTop + 12f

        // Row 1: Property / Address (full width)
        writer.drawText(
            text = context.getString(R.string.handover_pdf_field_address),
            x = leftX,
            y = y,
            paint = paints.fieldLabel,
            maxWidth = innerWidth,
        )
        y += 12f
        if (addressLines.isNotEmpty()) {
            addressLines.forEach { line ->
                writer.drawText(line, leftX, y, paints.fieldValue, innerWidth)
                y += 12.5f
            }
        } else {
            val lineY = y + 2f
            writer.draw { canvas ->
                canvas.drawLine(leftX, lineY, leftX + innerWidth, lineY, paints.writingLine)
            }
            y += 14f
        }

        y += 6f

        // Row 2: Handed over by | Received by (2 equal columns)
        val colGap = 18f
        val colWidth = (innerWidth - colGap) / 2f
        val rightColX = leftX + colWidth + colGap

        drawPartyField(
            writer = writer,
            label = context.getString(R.string.handover_pdf_field_from),
            value = protocol.handoverFromName,
            x = leftX,
            topY = y,
            width = colWidth,
            paints = paints,
        )
        drawPartyField(
            writer = writer,
            label = context.getString(R.string.handover_pdf_field_to),
            value = protocol.handoverToName,
            x = rightColX,
            topY = y,
            width = colWidth,
            paints = paints,
        )

        writer.cursorY = boxTop + boxHeight + 10f
    }

    private fun drawPartyField(
        writer: PageWriter,
        label: String,
        value: String?,
        x: Float,
        topY: Float,
        width: Float,
        paints: HandoverPdfPaints,
    ) {
        writer.drawText(label, x, topY, paints.fieldLabel, width)
        val valueY = topY + 14f
        if (!value.isNullOrBlank()) {
            writer.drawText(value, x, valueY, paints.fieldValue, width)
        } else {
            val lineY = valueY + 3f
            writer.draw { canvas ->
                canvas.drawLine(x, lineY, x + width, lineY, paints.writingLine)
            }
        }
    }

    private fun drawMetersSection(
        writer: PageWriter,
        protocol: HandoverProtocolData,
        validatedPhotosByMeter: Map<Long, List<ValidatedMeterPhoto>>,
        formatter: LocalePdfFormatter,
        paints: HandoverPdfPaints,
    ) {
        writer.ensureSpace(44f)
        val headingY = writer.cursorY + 10f
        writer.drawText(
            text = context.getString(R.string.handover_pdf_section_meters),
            x = MARGIN_LEFT,
            y = headingY,
            paint = paints.sectionHeading,
            maxWidth = CONTENT_WIDTH * 0.70f,
        )
        writer.drawTextRight(
            text = context.getString(R.string.handover_pdf_meters_count, protocol.meters.size),
            rightX = MARGIN_RIGHT,
            y = headingY,
            paint = paints.captionRight,
            maxWidth = CONTENT_WIDTH * 0.28f,
        )
        writer.cursorY += 18f

        if (protocol.meters.isEmpty()) {
            writer.drawText(
                text = context.getString(R.string.handover_pdf_no_meters),
                x = MARGIN_LEFT,
                y = writer.cursorY + 12f,
                paint = paints.bodyMuted,
                maxWidth = CONTENT_WIDTH,
            )
            writer.cursorY += 26f
            return
        }

        protocol.meters.forEach { meter ->
            val photos = validatedPhotosByMeter[meter.meterId].orEmpty()
            drawMeterCard(
                writer = writer,
                meter = meter,
                photos = photos,
                formatter = formatter,
                paints = paints,
            )
        }
    }

    private fun drawMeterCard(
        writer: PageWriter,
        meter: HandoverMeterEntry,
        photos: List<ValidatedMeterPhoto>,
        formatter: LocalePdfFormatter,
        paints: HandoverPdfPaints,
    ) {
        val sublineParts = buildList {
            meter.location?.let { add(context.getString(R.string.handover_pdf_location, it)) }
            if (!meter.isActive) {
                val archivedText = meter.removedOn?.let {
                    context.getString(R.string.handover_pdf_archived_removed, formatter.formatDate(it))
                } ?: context.getString(R.string.handover_pdf_archived)
                add(archivedText)
            }
        }
        val hasSubline = sublineParts.isNotEmpty()
        val hasFallbackNote = meter.registers.any { it.isFallbackAfterHandoverDate }

        val headerHeight = if (hasSubline) 34f else 24f
        val tableHeaderHeight = 15f
        val rowHeight = 19f
        val rowsHeight = max(1, meter.registers.size) * rowHeight
        val fallbackNoteHeight = if (hasFallbackNote) 13f else 0f
        val photoRows = if (photos.isEmpty()) 0 else ceil(photos.size / THUMBS_PER_ROW.toDouble()).toInt()
        val photosSectionHeight = if (photoRows > 0) {
            15f + (photoRows * (THUMB_BOX_HEIGHT + THUMB_CAPTION_HEIGHT + THUMB_ROW_GAP))
        } else {
            0f
        }
        val cardHeight = headerHeight + tableHeaderHeight + rowsHeight + fallbackNoteHeight + photosSectionHeight + 6f

        writer.ensureSpace(cardHeight + 8f)

        val cardTop = writer.cursorY
        val cardBottom = cardTop + cardHeight
        val stripeColor = mediumAccentColor(meter.primaryMedium)

        // Card container + header band + left utility accent stripe
        writer.draw { canvas ->
            val cardRect = RectF(MARGIN_LEFT, cardTop, MARGIN_RIGHT, cardBottom)
            canvas.drawRoundRect(cardRect, 6f, 6f, paints.cardFill)

            val headerRect = RectF(MARGIN_LEFT, cardTop, MARGIN_RIGHT, cardTop + headerHeight)
            canvas.withSave {
                val clipPath = Path().apply {
                    addRoundRect(cardRect, 6f, 6f, Path.Direction.CW)
                }
                clipPath(clipPath)
                drawRect(headerRect, paints.tableHeaderFill)
                val stripePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = stripeColor
                    style = Paint.Style.FILL
                }
                drawRect(MARGIN_LEFT, cardTop, MARGIN_LEFT + 3.5f, cardBottom, stripePaint)
            }

            canvas.drawLine(
                MARGIN_LEFT + 3.5f,
                cardTop + headerHeight,
                MARGIN_RIGHT,
                cardTop + headerHeight,
                paints.divider,
            )
            canvas.drawRoundRect(cardRect, 6f, 6f, paints.boxBorder)
        }

        val innerLeft = MARGIN_LEFT + 12f
        val innerRight = MARGIN_RIGHT - 12f
        val innerWidth = innerRight - innerLeft

        // Header text: Medium · Meter Name on left, Meter Number on right
        val mediumLabel = context.getString(meter.primaryMedium.labelRes())
        val titleText = "$mediumLabel · ${meter.meterName}"
        val meterNoText = if (meter.meterNumber.isNotEmpty()) {
            context.getString(R.string.handover_pdf_meter_number, meter.meterNumber)
        } else {
            ""
        }
        val headerTitleY = cardTop + 16f
        writer.drawText(titleText, innerLeft, headerTitleY, paints.cardTitle, innerWidth * 0.62f)
        if (meterNoText.isNotEmpty()) {
            writer.drawTextRight(meterNoText, innerRight, headerTitleY, paints.meterNumberRight, innerWidth * 0.36f)
        }
        if (hasSubline) {
            writer.drawText(
                text = sublineParts.joinToString("  ·  "),
                x = innerLeft,
                y = cardTop + 29f,
                paint = paints.caption,
                maxWidth = innerWidth,
            )
        }

        // Register table column headers
        var rowY = cardTop + headerHeight + 12f
        val readingColRightX = innerRight - 84f
        val registerColWidth = readingColRightX - innerLeft - 110f

        writer.drawText(
            text = context.getString(R.string.handover_pdf_col_register),
            x = innerLeft,
            y = rowY,
            paint = paints.tableHeader,
            maxWidth = registerColWidth,
        )
        writer.drawTextRight(
            text = context.getString(R.string.handover_pdf_col_reading),
            rightX = readingColRightX,
            y = rowY,
            paint = paints.tableHeaderRight,
            maxWidth = 104f,
        )
        writer.drawTextRight(
            text = context.getString(R.string.handover_pdf_col_date),
            rightX = innerRight,
            y = rowY,
            paint = paints.tableHeaderRight,
            maxWidth = 78f,
        )

        rowY += 5f
        writer.draw { canvas ->
            canvas.drawLine(innerLeft, rowY, innerRight, rowY, paints.dividerLight)
        }

        // Register rows
        meter.registers.forEachIndexed { index, reg ->
            val baselineY = rowY + 14f
            if (index > 0) {
                writer.draw { canvas ->
                    canvas.drawLine(innerLeft, rowY, innerRight, rowY, paints.dividerLight)
                }
            }
            val roleText = formatRegisterLabel(reg)
            writer.drawText(roleText, innerLeft, baselineY, paints.tableCell, registerColWidth)

            if (reg.hasReading) {
                val formattedValue = formatter.formatReading(reg.value!!, reg.unit)
                writer.drawTextRight(
                    text = formattedValue,
                    rightX = readingColRightX,
                    y = baselineY,
                    paint = paints.readingValueRight,
                    maxWidth = 108f,
                )
                val dateText = formatter.formatDate(reg.readingDate!!) +
                    if (reg.isFallbackAfterHandoverDate) " *" else ""
                writer.drawTextRight(
                    text = dateText,
                    rightX = innerRight,
                    y = baselineY,
                    paint = paints.tableCellRight,
                    maxWidth = 78f,
                )
            } else {
                // Clean handwritten blank slot with unit on the right
                val unitText = reg.unit.symbol
                val unitWidth = paints.tableCellMutedRight.measureText(unitText)
                writer.drawTextRight(
                    text = unitText,
                    rightX = readingColRightX,
                    y = baselineY,
                    paint = paints.tableCellMutedRight,
                    maxWidth = 28f,
                )
                val blankLineRight = readingColRightX - unitWidth - 4f
                val blankLineLeft = (blankLineRight - 72f).coerceAtLeast(innerLeft + registerColWidth + 6f)
                writer.draw { canvas ->
                    canvas.drawLine(blankLineLeft, baselineY + 1.5f, blankLineRight, baselineY + 1.5f, paints.writingLine)
                }
                writer.drawTextRight(
                    text = "____.__.____",
                    rightX = innerRight,
                    y = baselineY,
                    paint = paints.tableCellMutedRight,
                    maxWidth = 78f,
                )
            }
            rowY += rowHeight
        }

        if (hasFallbackNote) {
            writer.drawText(
                text = context.getString(R.string.handover_pdf_fallback_note),
                x = innerLeft,
                y = rowY + 10f,
                paint = paints.footnote,
                maxWidth = innerWidth,
            )
            rowY += fallbackNoteHeight
        }

        if (photos.isNotEmpty()) {
            rowY += 3f
            writer.draw { canvas ->
                canvas.drawLine(innerLeft, rowY, innerRight, rowY, paints.dividerLight)
            }
            rowY += 11f
            writer.drawText(
                text = context.getString(R.string.handover_pdf_proof_photos),
                x = innerLeft,
                y = rowY,
                paint = paints.fieldLabel,
                maxWidth = innerWidth,
            )
            rowY += 6f

            photos.chunked(THUMBS_PER_ROW).forEach { photoRow ->
                photoRow.forEachIndexed { colIndex, validated ->
                    val boxLeft = innerLeft + colIndex * (THUMB_BOX_WIDTH + THUMB_COL_GAP)
                    val boxTop = rowY
                    drawPhotoThumbnailBox(
                        writer = writer,
                        validated = validated,
                        boxRect = RectF(
                            boxLeft,
                            boxTop,
                            boxLeft + THUMB_BOX_WIDTH,
                            boxTop + THUMB_BOX_HEIGHT,
                        ),
                        paints = paints,
                    )
                    val caption = formatPhotoCaption(validated.photo)
                    writer.drawText(
                        text = caption,
                        x = boxLeft,
                        y = boxTop + THUMB_BOX_HEIGHT + 9.5f,
                        paint = paints.thumbCaption,
                        maxWidth = THUMB_BOX_WIDTH,
                    )
                }
                rowY += THUMB_BOX_HEIGHT + THUMB_CAPTION_HEIGHT + THUMB_ROW_GAP
            }
        }

        writer.cursorY = cardBottom + 8f
    }

    private fun drawAtomicNotesAndSignaturesBlock(
        writer: PageWriter,
        protocol: HandoverProtocolData,
        paints: HandoverPdfPaints,
    ) {
        val notesInnerWidth = CONTENT_WIDTH - 24f
        val notesLines = protocol.notes?.let {
            wrapLines(it, paints.bodySmall, notesInnerWidth, maxLines = 6)
        }.orEmpty()
        val notesBoxHeight = if (notesLines.isNotEmpty()) {
            14f + (notesLines.size * 12f)
        } else {
            42f
        }
        val notesTotalHeight = 15f + notesBoxHeight + 12f

        val hasAnyPartyName = !protocol.handoverFromName.isNullOrBlank() ||
            !protocol.handoverToName.isNullOrBlank()
        val signaturesHeight = 15f + 13f + 36f + 12f + (if (hasAnyPartyName) 11f else 0f) + 10f

        // Keep Notes + Signatures strictly atomic so signatures are never stranded or split.
        val atomicTotalHeight = notesTotalHeight + signaturesHeight + 4f
        writer.ensureSpace(atomicTotalHeight)

        // Notes section
        writer.drawText(
            text = context.getString(R.string.handover_pdf_section_notes),
            x = MARGIN_LEFT,
            y = writer.cursorY + 10f,
            paint = paints.sectionHeading,
            maxWidth = CONTENT_WIDTH,
        )
        writer.cursorY += 15f

        val notesBoxTop = writer.cursorY
        writer.draw { canvas ->
            val rect = RectF(MARGIN_LEFT, notesBoxTop, MARGIN_RIGHT, notesBoxTop + notesBoxHeight)
            canvas.drawRoundRect(rect, 6f, 6f, paints.boxFill)
            canvas.drawRoundRect(rect, 6f, 6f, paints.boxBorder)
        }

        if (notesLines.isNotEmpty()) {
            var lineY = notesBoxTop + 14f
            notesLines.forEach { line ->
                writer.drawText(line, MARGIN_LEFT + 12f, lineY, paints.bodySmall, notesInnerWidth)
                lineY += 12f
            }
        } else {
            val line1Y = notesBoxTop + 18f
            val line2Y = notesBoxTop + 34f
            writer.draw { canvas ->
                canvas.drawLine(MARGIN_LEFT + 12f, line1Y, MARGIN_RIGHT - 12f, line1Y, paints.writingLine)
                canvas.drawLine(MARGIN_LEFT + 12f, line2Y, MARGIN_RIGHT - 12f, line2Y, paints.writingLine)
            }
        }

        writer.cursorY = notesBoxTop + notesBoxHeight + 12f

        // Confirmation & Signatures section
        writer.drawText(
            text = context.getString(R.string.handover_pdf_section_signatures),
            x = MARGIN_LEFT,
            y = writer.cursorY + 10f,
            paint = paints.sectionHeading,
            maxWidth = CONTENT_WIDTH,
        )
        writer.cursorY += 16f

        writer.drawText(
            text = context.getString(R.string.handover_pdf_confirmation_line),
            x = MARGIN_LEFT,
            y = writer.cursorY + 4f,
            paint = paints.bodyMuted,
            maxWidth = CONTENT_WIDTH,
        )
        writer.cursorY += 12f

        val sigGap = 28f
        val sigColWidth = (CONTENT_WIDTH - sigGap) / 2f
        val leftSigX = MARGIN_LEFT
        val rightSigX = MARGIN_LEFT + sigColWidth + sigGap
        val baselineY = writer.cursorY + 34f

        drawSignatureColumn(
            writer = writer,
            x = leftSigX,
            baselineY = baselineY,
            width = sigColWidth,
            roleLabel = context.getString(R.string.handover_pdf_field_from),
            partyName = protocol.handoverFromName,
            paints = paints,
        )
        drawSignatureColumn(
            writer = writer,
            x = rightSigX,
            baselineY = baselineY,
            width = sigColWidth,
            roleLabel = context.getString(R.string.handover_pdf_field_to),
            partyName = protocol.handoverToName,
            paints = paints,
        )

        writer.cursorY = baselineY + 13f + (if (hasAnyPartyName) 11f else 0f) + 10f
    }

    private fun drawSignatureColumn(
        writer: PageWriter,
        x: Float,
        baselineY: Float,
        width: Float,
        roleLabel: String,
        partyName: String?,
        paints: HandoverPdfPaints,
    ) {
        writer.draw { canvas ->
            canvas.drawLine(x, baselineY, x + width, baselineY, paints.signatureLine)
        }
        var labelY = baselineY + 12f
        writer.drawText(roleLabel, x, labelY, paints.signatureRole, width)
        if (!partyName.isNullOrBlank()) {
            labelY += 11f
            writer.drawText(partyName, x, labelY, paints.bodySmall, width)
        }
        labelY += 11f
        writer.drawText(
            text = context.getString(R.string.handover_pdf_signature_caption),
            x = x,
            y = labelY,
            paint = paints.caption,
            maxWidth = width,
        )
    }

    private fun drawPhotoThumbnailBox(
        writer: PageWriter,
        validated: ValidatedMeterPhoto,
        boxRect: RectF,
        paints: HandoverPdfPaints,
    ) {
        // In Pass 1 (dry run), writer.draw does nothing so zero bitmaps are allocated.
        writer.draw { canvas ->
            canvas.drawRoundRect(boxRect, 4f, 4f, paints.boxFill)

            val bitmap = decodeOrientedThumbnailBitmap(validated.file)
            if (bitmap != null) {
                try {
                    val pad = 2f
                    val innerLeft = boxRect.left + pad
                    val innerTop = boxRect.top + pad
                    val innerW = (boxRect.width() - pad * 2f).coerceAtLeast(1f)
                    val innerH = (boxRect.height() - pad * 2f).coerceAtLeast(1f)

                    // Proportional fitCenter scaling so portrait and landscape photos never stretch.
                    val scale = min(innerW / bitmap.width.toFloat(), innerH / bitmap.height.toFloat())
                    val drawW = bitmap.width * scale
                    val drawH = bitmap.height * scale
                    val drawLeft = innerLeft + (innerW - drawW) / 2f
                    val drawTop = innerTop + (innerH - drawH) / 2f
                    val dest = RectF(drawLeft, drawTop, drawLeft + drawW, drawTop + drawH)
                    canvas.drawBitmap(bitmap, null, dest, paints.bitmap)
                } finally {
                    if (!bitmap.isRecycled) {
                        bitmap.recycle()
                    }
                }
            }

            canvas.drawRoundRect(boxRect, 4f, 4f, paints.boxBorder)
        }
    }

    private fun resolveValidMeterPhotos(photos: List<HandoverMeterPhoto>): List<ValidatedMeterPhoto> {
        if (photos.isEmpty()) return emptyList()
        return photos.mapNotNull { photo ->
            val file = readingPhotoStorage.resolveCommittedPhotoFile(photo.photoPath) ?: return@mapNotNull null
            val hasValidBounds = runCatching {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.canonicalPath, opts)
                opts.outWidth > 0 && opts.outHeight > 0
            }.getOrDefault(false)
            if (hasValidBounds) ValidatedMeterPhoto(photo = photo, file = file) else null
        }
    }

    private fun decodeOrientedThumbnailBitmap(file: File): Bitmap? {
        // Primary path (API 29+): ImageDecoder applies EXIF orientation natively and decodes
        // directly to a bounded software Bitmap suitable for PdfDocument's software Canvas.
        val decodedViaImageDecoder = runCatching {
            val source = ImageDecoder.createSource(file)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = false
                val srcW = info.size.width
                val srcH = info.size.height
                val largest = max(srcW, srcH)
                if (largest > THUMB_DECODE_MAX_EDGE_PX && largest > 0) {
                    val scale = THUMB_DECODE_MAX_EDGE_PX.toFloat() / largest.toFloat()
                    val targetW = (srcW * scale).roundToInt().coerceAtLeast(1)
                    val targetH = (srcH * scale).roundToInt().coerceAtLeast(1)
                    decoder.setTargetSize(targetW, targetH)
                }
            }
        }.getOrNull()
        if (decodedViaImageDecoder != null) return decodedViaImageDecoder

        // Defensive fallback for non-standard files via bounded BitmapFactory inSampleSize.
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.canonicalPath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            val sampleSize = computeInSampleSize(
                width = bounds.outWidth,
                height = bounds.outHeight,
                maxEdgePx = THUMB_DECODE_MAX_EDGE_PX,
            )
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(file.canonicalPath, decodeOpts)
        }.getOrNull()
    }

    private fun computeInSampleSize(width: Int, height: Int, maxEdgePx: Int): Int {
        var sample = 1
        var largest = max(width, height)
        while (largest / 2 >= maxEdgePx) {
            sample *= 2
            largest /= 2
        }
        return sample
    }

    private fun formatRegisterLabel(reg: HandoverRegisterReading): String {
        val base = context.getString(reg.role.labelRes())
        return if (!reg.obisCode.isNullOrBlank()) "$base · ${reg.obisCode}" else base
    }

    private fun formatPhotoCaption(photo: HandoverMeterPhoto): String {
        return photo.registerRoles.mapIndexed { idx, role ->
            val shortLabel = context.getString(role.shortLabelRes())
            val obis = photo.obisCodes.getOrNull(idx)
            if (!obis.isNullOrBlank()) "$shortLabel ($obis)" else shortLabel
        }.distinct().joinToString(" / ")
    }

    private fun reasonBadgeColors(reason: HandoverReason): Pair<Int, Int> = when (reason) {
        HandoverReason.MOVE_IN -> Color.rgb(0xEC, 0xFD, 0xF5) to Color.rgb(0x04, 0x78, 0x57)
        HandoverReason.MOVE_OUT -> Color.rgb(0xFE, 0xF3, 0xC7) to Color.rgb(0xB4, 0x53, 0x09)
        HandoverReason.METER_REPLACEMENT -> Color.rgb(0xEF, 0xF6, 0xFF) to Color.rgb(0x1D, 0x4E, 0xD8)
        HandoverReason.GENERAL -> Color.rgb(0xF1, 0xF5, 0xF9) to Color.rgb(0x33, 0x41, 0x55)
    }

    private fun mediumAccentColor(medium: UtilityMedium): Int = when (medium) {
        UtilityMedium.ELECTRICITY -> Color.rgb(0xD9, 0x77, 0x06)
        UtilityMedium.PV_FEED_IN -> Color.rgb(0x05, 0x96, 0x69)
        UtilityMedium.GAS -> Color.rgb(0xEA, 0x58, 0x0C)
        UtilityMedium.HEAT -> Color.rgb(0xDC, 0x26, 0x26)
        UtilityMedium.WATER -> Color.rgb(0x02, 0x84, 0xC7)
    }

    private fun resolveActiveLocale(): Locale {
        val locales = context.resources.configuration.locales
        return if (!locales.isEmpty) {
            locales[0] ?: Locale.getDefault()
        } else {
            Locale.getDefault()
        }
    }

    private class LocalePdfFormatter(locale: Locale) {
        private val symbols = DecimalFormatSymbols(locale)
        private val dateFormatter = DateTimeFormatter.ofPattern(
            if (locale.language.equals("de", ignoreCase = true)) "dd.MM.yyyy" else "yyyy-MM-dd",
            locale,
        )

        fun formatDate(date: LocalDate): String = date.format(dateFormatter)

        fun formatReading(value: BigDecimal, unit: MeasurementUnit): String {
            val maxFrac = if (unit == MeasurementUnit.CUBIC_METER) 3 else 2
            val pattern = buildString {
                append("#,##0")
                if (maxFrac > 0) {
                    append('.')
                    repeat(maxFrac) { append('#') }
                }
            }
            val formatted = DecimalFormat(pattern, symbols).format(value)
            return "$formatted ${unit.symbol}"
        }
    }

    private class PageWriter(
        private val document: PdfDocument?,
        private val totalPages: Int,
        private val paints: HandoverPdfPaints,
        private val footerLeft: String,
        private val footerTemplate: (Int, Int) -> String,
    ) {
        var pageNumber: Int = 0
            private set
        var cursorY: Float = MARGIN_TOP
        private var currentPage: PdfDocument.Page? = null

        fun startFirstPage() {
            startNextPage()
        }

        fun ensureSpace(requiredHeight: Float) {
            if (cursorY + requiredHeight > CONTENT_BOTTOM && cursorY > MARGIN_TOP + 1f) {
                startNextPage()
            }
        }

        fun startNextPage() {
            if (currentPage != null || pageNumber > 0) {
                finishCurrentPage()
            }
            pageNumber++
            cursorY = MARGIN_TOP
            if (document != null) {
                val info = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
                currentPage = document.startPage(info)
                currentPage?.canvas?.drawColor(Color.WHITE)
            }
        }

        fun finishCurrentPage() {
            val page = currentPage ?: return
            val canvas = page.canvas
            val footerLineY = PAGE_HEIGHT - MARGIN_BOTTOM + 6f
            canvas.drawLine(MARGIN_LEFT, footerLineY, MARGIN_RIGHT, footerLineY, paints.divider)
            val footerTextY = footerLineY + 13f
            canvas.drawText(
                ellipsizeText(footerLeft, paints.caption, CONTENT_WIDTH * 0.68f),
                MARGIN_LEFT,
                footerTextY,
                paints.caption,
            )
            val pageLabel = footerTemplate(pageNumber, totalPages.coerceAtLeast(pageNumber))
            canvas.drawText(
                ellipsizeText(pageLabel, paints.captionRight, CONTENT_WIDTH * 0.28f),
                MARGIN_RIGHT,
                footerTextY,
                paints.captionRight,
            )
            document?.finishPage(page)
            currentPage = null
        }

        inline fun draw(block: (Canvas) -> Unit) {
            currentPage?.canvas?.let(block)
        }

        fun drawText(text: String, x: Float, y: Float, paint: Paint, maxWidth: Float) {
            val canvas = currentPage?.canvas ?: return
            canvas.drawText(ellipsizeText(text, paint, maxWidth), x, y, paint)
        }

        fun drawTextRight(text: String, rightX: Float, y: Float, paint: Paint, maxWidth: Float) {
            val canvas = currentPage?.canvas ?: return
            canvas.drawText(ellipsizeText(text, paint, maxWidth), rightX, y, paint)
        }

        fun drawDivider() {
            val canvas = currentPage?.canvas ?: return
            canvas.drawLine(MARGIN_LEFT, cursorY, MARGIN_RIGHT, cursorY, paints.divider)
        }
    }

    private class HandoverPdfPaints {
        val accentBar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0x0F, 0x17, 0x2A)
            style = Paint.Style.FILL
        }
        val docTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_PRIMARY
            textSize = 16f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val headerDateRight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_PRIMARY
            textSize = 9.5f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_PRIMARY
            textSize = 8.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val sectionHeading = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_PRIMARY
            textSize = 11f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val cardTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_PRIMARY
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val meterNumberRight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_SECONDARY
            textSize = 8.5f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val fieldLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_SECONDARY
            textSize = 7.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val fieldValue = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_PRIMARY
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val bodySmall = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_PRIMARY
            textSize = 8.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val bodyMuted = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_SECONDARY
            textSize = 8.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val caption = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_SECONDARY
            textSize = 7.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val captionRight = Paint(caption).apply {
            textAlign = Paint.Align.RIGHT
        }
        val thumbCaption = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_SECONDARY
            textSize = 7.2f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val footnote = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_SECONDARY
            textSize = 7.3f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
        }
        val tableHeader = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_SECONDARY
            textSize = 7.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val tableHeaderRight = Paint(tableHeader).apply {
            textAlign = Paint.Align.RIGHT
        }
        val tableCell = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_PRIMARY
            textSize = 8.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val tableCellRight = Paint(tableCell).apply {
            textAlign = Paint.Align.RIGHT
        }
        val tableCellMutedRight = Paint(tableCellRight).apply {
            color = COLOR_TEXT_SECONDARY
        }
        val readingValueRight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_PRIMARY
            textSize = 9.2f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val signatureRole = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_PRIMARY
            textSize = 8.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val divider = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0xDC, 0xE1, 0xE8)
            strokeWidth = 0.7f
        }
        val dividerLight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0xE8, 0xEC, 0xF2)
            strokeWidth = 0.6f
        }
        val writingLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0xB8, 0xC4, 0xD4)
            strokeWidth = 0.7f
        }
        val signatureLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0x64, 0x74, 0x8B)
            strokeWidth = 0.85f
        }
        val cardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val boxFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0xF8, 0xFA, 0xFC)
            style = Paint.Style.FILL
        }
        val boxBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0xDC, 0xE1, 0xE8)
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val tableHeaderFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0xF1, 0xF5, 0xF9)
            style = Paint.Style.FILL
        }
        val bitmap = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    }

    companion object {
        private const val PAGE_WIDTH = 595
        private const val PAGE_HEIGHT = 842
        private const val MARGIN_LEFT = 40f
        private const val MARGIN_RIGHT = 555f
        private const val MARGIN_TOP = 34f
        private const val MARGIN_BOTTOM = 40f
        private const val CONTENT_WIDTH = MARGIN_RIGHT - MARGIN_LEFT
        private const val CONTENT_BOTTOM = PAGE_HEIGHT - MARGIN_BOTTOM

        private const val THUMBS_PER_ROW = 4
        private const val THUMB_BOX_WIDTH = 104f
        private const val THUMB_BOX_HEIGHT = 64f
        private const val THUMB_COL_GAP = 10f
        private const val THUMB_CAPTION_HEIGHT = 11f
        private const val THUMB_ROW_GAP = 4f
        private const val THUMB_DECODE_MAX_EDGE_PX = 360

        private val COLOR_TEXT_PRIMARY = Color.rgb(0x11, 0x18, 0x27)
        private val COLOR_TEXT_SECONDARY = Color.rgb(0x4B, 0x55, 0x63)

        internal fun ellipsizeText(text: String, paint: Paint, maxWidthPx: Float): String {
            if (text.isEmpty() || maxWidthPx <= 0f) return ""
            val count = paint.breakText(text, true, maxWidthPx, null)
            if (count >= text.length) return text
            val ellipsis = "…"
            val ellipsisWidth = paint.measureText(ellipsis)
            val available = (maxWidthPx - ellipsisWidth).coerceAtLeast(0f)
            val trimmedCount = paint.breakText(text, true, available, null)
            return if (trimmedCount > 0) {
                text.substring(0, trimmedCount).trimEnd() + ellipsis
            } else {
                ellipsis
            }
        }

        internal fun wrapLines(
            text: String,
            paint: Paint,
            maxWidthPx: Float,
            maxLines: Int,
        ): List<String> {
            if (text.isBlank() || maxWidthPx <= 0f || maxLines <= 0) return emptyList()
            val result = mutableListOf<String>()
            val paragraphs = text.split('\n')
            for (paragraph in paragraphs) {
                if (result.size >= maxLines) break
                val trimmedParagraph = paragraph.trim()
                if (trimmedParagraph.isEmpty()) continue
                var remaining = trimmedParagraph
                while (remaining.isNotEmpty() && result.size < maxLines) {
                    val isLastAllowed = result.size == maxLines - 1
                    val fitCount = paint.breakText(remaining, true, maxWidthPx, null)
                    if (fitCount >= remaining.length) {
                        result.add(remaining)
                        remaining = ""
                    } else if (isLastAllowed) {
                        result.add(ellipsizeText(remaining, paint, maxWidthPx))
                        remaining = ""
                    } else {
                        val breakAtSpace = remaining.lastIndexOf(' ', startIndex = (fitCount - 1).coerceAtLeast(0))
                        val splitAt = if (breakAtSpace > 0) breakAtSpace else fitCount.coerceAtLeast(1)
                        result.add(remaining.substring(0, splitAt).trimEnd())
                        remaining = remaining.substring(splitAt).trimStart()
                    }
                }
            }
            return result
        }
    }
}
