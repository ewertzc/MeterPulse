package com.meterpulse.app.data.report

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.meterpulse.app.R
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.UtilityMedium
import com.meterpulse.app.domain.report.AnnualReportData
import com.meterpulse.app.domain.report.AnnualReportMeterSection
import com.meterpulse.app.domain.report.AnnualReportReadingRow
import com.meterpulse.app.domain.report.ReportPeriodSpec
import com.meterpulse.app.ui.common.labelRes
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.OutputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 100% offline native Android [PdfDocument] renderer producing clean, print-ready A4 annual
 * reports (`595 x 842 pt`).
 *
 * Guardrails:
 * - Two-pass layout (`dryRun = true` counts exact pages, `dryRun = false` draws exact `Page X / Y`).
 * - Active [Paint.breakText] ellipsizing on every dynamic label so text never overflows columns or
 *   margins.
 * - Right-aligned ([Paint.Align.RIGHT]) numeric, consumption, and currency columns throughout.
 * - Active app locale respected for all headings, dates, decimal separators, and currency strings.
 * - Guaranteed `PdfDocument.close()` in `try / finally`.
 */
@Singleton
class AnnualReportPdfRenderer @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {

    fun renderToStream(report: AnnualReportData, outputStream: OutputStream) {
        val locale = resolveActiveLocale()
        val formatter = LocalePdfFormatter(locale)
        val paints = PdfPaints()

        // Pass 1: exact dry-run layout to determine total page count for `Page X / Y` footers.
        val totalPages = renderPass(
            report = report,
            formatter = formatter,
            paints = paints,
            document = null,
            totalPages = 1,
        )

        // Pass 2: actual drawing into PdfDocument with guaranteed cleanup.
        val document = PdfDocument()
        try {
            renderPass(
                report = report,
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
        report: AnnualReportData,
        formatter: LocalePdfFormatter,
        paints: PdfPaints,
        document: PdfDocument?,
        totalPages: Int,
    ): Int {
        val writer = PageWriter(
            document = document,
            totalPages = totalPages,
            paints = paints,
            footerTemplate = { pageNum, total ->
                context.getString(R.string.pdf_footer_page_of, pageNum, total)
            },
            footerLeft = context.getString(R.string.pdf_footer_brand),
        )

        writer.startFirstPage()

        // 1. Report Header Banner
        drawDocumentHeader(writer, report, formatter, paints)

        // 2. Overall Summary (when any cost or multiple meters are present)
        if (report.totalNetCostEur != null || report.meterSections.size > 1) {
            drawOverallSummary(writer, report, formatter, paints)
        }

        // 3. Meter Sections
        if (report.meterSections.isEmpty()) {
            writer.ensureSpace(44f)
            writer.drawText(
                text = context.getString(R.string.pdf_no_active_meters),
                x = MARGIN_LEFT,
                y = writer.cursorY + 14f,
                paint = paints.bodyMuted,
                maxWidth = CONTENT_WIDTH,
            )
            writer.cursorY += 28f
        } else {
            report.meterSections.forEach { section ->
                drawMeterSection(
                    writer = writer,
                    section = section,
                    formatter = formatter,
                    paints = paints,
                )
            }
        }

        writer.finishCurrentPage()
        return writer.pageNumber
    }

    private fun drawDocumentHeader(
        writer: PageWriter,
        report: AnnualReportData,
        formatter: LocalePdfFormatter,
        paints: PdfPaints,
    ) {
        val topY = writer.cursorY
        // Crisp dark accent bar at top
        writer.draw { canvas ->
            canvas.drawRect(MARGIN_LEFT, topY, MARGIN_RIGHT, topY + 3f, paints.accentBar)
        }
        writer.cursorY += 18f

        val title = context.getString(R.string.pdf_report_title)
        val periodTitle = when (val spec = report.periodSpec) {
            is ReportPeriodSpec.CalendarYear ->
                context.getString(
                    R.string.pdf_period_calendar_year,
                    spec.year,
                    formatter.formatDate(report.overallRange.startInclusive),
                    formatter.formatDate(report.overallRange.endInclusive),
                )
            ReportPeriodSpec.CurrentBillingCycle ->
                if (report.hasDistinctMeterPeriods) {
                    context.getString(R.string.pdf_period_billing_cycle_varies)
                } else {
                    context.getString(
                        R.string.pdf_period_billing_cycle,
                        formatter.formatDate(report.overallRange.startInclusive),
                        formatter.formatDate(report.overallRange.endInclusive),
                    )
                }
        }
        val generatedLine = context.getString(
            R.string.pdf_generated_on,
            formatter.formatDate(report.generatedOn),
        )

        writer.drawText(title, MARGIN_LEFT, writer.cursorY, paints.docTitle, CONTENT_WIDTH * 0.68f)
        writer.drawTextRight(generatedLine, MARGIN_RIGHT, writer.cursorY, paints.captionRight, CONTENT_WIDTH * 0.30f)
        writer.cursorY += 16f

        writer.drawText(periodTitle, MARGIN_LEFT, writer.cursorY, paints.bodyMuted, CONTENT_WIDTH)
        writer.cursorY += 14f
        writer.drawDivider()
        writer.cursorY += 10f
    }

    private fun drawOverallSummary(
        writer: PageWriter,
        report: AnnualReportData,
        formatter: LocalePdfFormatter,
        paints: PdfPaints,
    ) {
        val sharesHeight = if (report.mediumShares.isNotEmpty()) 26f else 0f
        val solarSavingsHeight = if (report.totalSolarSavingsEur != null) 20f else 0f
        val blockHeight = 76f + sharesHeight + solarSavingsHeight
        writer.ensureSpace(blockHeight)

        writer.drawText(
            text = context.getString(R.string.pdf_summary_title),
            x = MARGIN_LEFT,
            y = writer.cursorY + 11f,
            paint = paints.sectionHeading,
            maxWidth = CONTENT_WIDTH,
        )
        writer.cursorY += 20f

        val boxGap = 10f
        val boxWidth = (CONTENT_WIDTH - (boxGap * 2f)) / 3f
        val boxHeight = 44f
        val boxTop = writer.cursorY

        val costStr = report.totalNetCostEur?.let(formatter::formatCurrency) ?: "–"
        val prepayStr = report.totalPrepaymentsEur?.let(formatter::formatCurrency) ?: "–"
        val balanceStr = report.totalBalanceEur?.let { formatter.formatCurrency(it, signed = true) } ?: "–"
        val balanceColor = when {
            report.totalBalanceEur == null -> COLOR_TEXT_PRIMARY
            report.totalBalanceEur >= BigDecimal.ZERO -> COLOR_CREDIT
            else -> COLOR_DEFICIT
        }

        drawKpiBox(
            writer = writer,
            left = MARGIN_LEFT,
            top = boxTop,
            width = boxWidth,
            height = boxHeight,
            label = context.getString(R.string.pdf_summary_total_cost),
            value = costStr,
            valueColor = COLOR_TEXT_PRIMARY,
            paints = paints,
        )
        drawKpiBox(
            writer = writer,
            left = MARGIN_LEFT + boxWidth + boxGap,
            top = boxTop,
            width = boxWidth,
            height = boxHeight,
            label = context.getString(R.string.pdf_summary_total_prepayments),
            value = prepayStr,
            valueColor = COLOR_TEXT_PRIMARY,
            paints = paints,
        )
        drawKpiBox(
            writer = writer,
            left = MARGIN_LEFT + ((boxWidth + boxGap) * 2f),
            top = boxTop,
            width = boxWidth,
            height = boxHeight,
            label = context.getString(R.string.pdf_summary_balance),
            value = balanceStr,
            valueColor = balanceColor,
            paints = paints,
        )
        writer.cursorY += boxHeight + 10f

        if (report.mediumShares.isNotEmpty()) {
            val sharesSummary = report.mediumShares.joinToString("   ·   ") { share ->
                val mediumName = context.getString(share.medium.labelRes())
                "$mediumName ${share.sharePercent}% (${formatter.formatCurrency(share.netCostEur)})"
            }
            val label = "${context.getString(R.string.pdf_summary_cost_mix)}: $sharesSummary"
            writer.drawText(label, MARGIN_LEFT, writer.cursorY + 10f, paints.bodySmall, CONTENT_WIDTH)
            writer.cursorY += 20f
        }

        if (report.totalSolarSavingsEur != null) {
            val savingsNote = context.getString(
                R.string.pdf_summary_balcony_solar_savings,
                formatter.formatCurrency(report.totalSolarSavingsEur),
            )
            writer.drawText(savingsNote, MARGIN_LEFT, writer.cursorY + 10f, paints.bodySmall, CONTENT_WIDTH)
            writer.cursorY += 18f
        }

        writer.cursorY += 6f
    }

    private fun drawKpiBox(
        writer: PageWriter,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        label: String,
        value: String,
        valueColor: Int,
        paints: PdfPaints,
    ) {
        writer.draw { canvas ->
            val rect = RectF(left, top, left + width, top + height)
            canvas.drawRoundRect(rect, 5f, 5f, paints.boxFill)
            canvas.drawRoundRect(rect, 5f, 5f, paints.boxBorder)
        }
        writer.drawText(label, left + 8f, top + 14f, paints.caption, width - 16f)
        val coloredValuePaint = Paint(paints.kpiValueRight).apply { color = valueColor }
        writer.drawTextRight(value, left + width - 8f, top + 34f, coloredValuePaint, width - 16f)
    }

    private fun drawMeterSection(
        writer: PageWriter,
        section: AnnualReportMeterSection,
        formatter: LocalePdfFormatter,
        paints: PdfPaints,
    ) {
        // Keep meter header + contract info + metrics grid together so a section never starts orphaned.
        val registerExtraHeight = section.registerSummaries.size * 14f
        val minHeaderAndMetricsHeight = 148f + registerExtraHeight
        writer.ensureSpace(minHeaderAndMetricsHeight)

        // Colored medium accent pill + Meter name + explicit per-meter period range
        val headerTop = writer.cursorY
        val accentColor = mediumPrintColor(section.medium)
        writer.draw { canvas ->
            val stripePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
            canvas.drawRoundRect(
                RectF(MARGIN_LEFT, headerTop, MARGIN_LEFT + 4f, headerTop + 28f),
                2f,
                2f,
                stripePaint,
            )
        }

        val mediumLabel = context.getString(section.meterType.labelRes())
        val meterHeader = "${section.meterName}  ($mediumLabel)"
        val periodText = "${formatter.formatDate(section.effectivePeriodRange.startInclusive)} – ${
            formatter.formatDate(section.effectivePeriodRange.endInclusive)
        }"

        writer.drawText(meterHeader, MARGIN_LEFT + 10f, headerTop + 12f, paints.sectionHeading, CONTENT_WIDTH * 0.66f)
        writer.drawTextRight(periodText, MARGIN_RIGHT, headerTop + 12f, paints.captionRight, CONTENT_WIDTH * 0.31f)

        val metaLine = buildList {
            add(context.getString(R.string.pdf_meter_number_part, section.meterNumber))
            if (!section.providerName.isNullOrBlank()) {
                val contractPart = if (!section.tariffName.isNullOrBlank()) {
                    "${section.providerName} · ${section.tariffName}"
                } else {
                    section.providerName
                }
                add(contractPart)
            }
            if (!section.contractNumber.isNullOrBlank()) {
                add(context.getString(R.string.pdf_contract_number_part, section.contractNumber))
            }
        }.joinToString("  |  ")

        writer.drawText(metaLine, MARGIN_LEFT + 10f, headerTop + 26f, paints.bodyMuted, CONTENT_WIDTH - 10f)
        writer.cursorY = headerTop + 36f

        // Two-column metrics block: Left = Consumption & Registers, Right = Costs
        val colGap = 16f
        val colWidth = (CONTENT_WIDTH - colGap) * 0.5f
        val leftX = MARGIN_LEFT
        val rightX = MARGIN_LEFT + colWidth + colGap
        val blockStartY = writer.cursorY

        // Left column: Consumption KPIs
        var leftY = blockStartY
        val totalConsumptionStr = if (section.gasThermalKwh != null) {
            "${formatter.formatReading(section.totalConsumptionRaw, section.nativeUnit)} (${
                formatter.formatReading(section.gasThermalKwh, MeasurementUnit.KWH, maxFractionDigits = 0)
            })"
        } else {
            formatter.formatReading(section.totalConsumptionRaw, section.nativeUnit)
        }
        leftY = drawKeyValueRow(
            writer = writer,
            left = leftX,
            width = colWidth,
            y = leftY,
            label = context.getString(
                if (section.meterType.isBalconySolar) R.string.pdf_metric_generation else R.string.pdf_metric_consumption,
            ),
            value = totalConsumptionStr,
            paints = paints,
            boldValue = true,
        )

        val avgDayStr = section.averagePerDay?.let {
            "${formatter.formatReading(it, section.nativeUnit, maxFractionDigits = 2)}${
                context.getString(R.string.unit_per_day)
            }"
        } ?: "–"
        leftY = drawKeyValueRow(
            writer = writer,
            left = leftX,
            width = colWidth,
            y = leftY,
            label = context.getString(R.string.pdf_metric_avg_day),
            value = avgDayStr,
            paints = paints,
        )

        val avgMonthStr = section.averagePerMonth?.let {
            formatter.formatReading(it, section.nativeUnit, maxFractionDigits = 1)
        } ?: "–"
        leftY = drawKeyValueRow(
            writer = writer,
            left = leftX,
            width = colWidth,
            y = leftY,
            label = context.getString(R.string.pdf_metric_avg_month),
            value = avgMonthStr,
            paints = paints,
        )

        section.registerSummaries.forEach { reg ->
            val regLabel = if (section.registerSummaries.size > 1) {
                context.getString(reg.role.labelRes())
            } else {
                context.getString(R.string.pdf_metric_start_end)
            }
            val startVal = reg.startReadingValue?.let { formatter.formatReading(it, maxFractionDigits = 1) } ?: "–"
            val endVal = reg.endReadingValue?.let { formatter.formatReading(it, maxFractionDigits = 1) } ?: "–"
            leftY = drawKeyValueRow(
                writer = writer,
                left = leftX,
                width = colWidth,
                y = leftY,
                label = regLabel,
                value = "$startVal → $endVal ${reg.unit.symbol}",
                paints = paints,
            )
        }

        // Right column: Cost breakdown (or Balcony Solar Savings — cleanly separated from household costs)
        var rightY = blockStartY
        if (section.meterType.isBalconySolar) {
            val savingsValueStr = section.solarSavingsEur?.let { savings ->
                val formatted = formatter.formatCurrency(savings)
                if (section.solarSavingsEstimated) "~$formatted" else "+$formatted"
            } ?: "–"
            rightY = drawKeyValueRow(
                writer = writer,
                left = rightX,
                width = colWidth,
                y = rightY,
                label = context.getString(R.string.pdf_solar_savings_label),
                value = savingsValueStr,
                paints = paints,
                boldValue = true,
            )
            val rateStr = section.solarSavingsRateCtPerKwh?.let { rate ->
                "${formatter.formatReading(rate, maxFractionDigits = 2)} ct/kWh"
            } ?: "–"
            rightY = drawKeyValueRow(
                writer = writer,
                left = rightX,
                width = colWidth,
                y = rightY,
                label = context.getString(R.string.pdf_solar_rate_label),
                value = rateStr,
                paints = paints,
            )
            val basisStr = when {
                section.solarSavingsEur == null -> context.getString(R.string.pdf_solar_basis_none)
                section.solarSavingsEstimated -> context.getString(R.string.pdf_solar_basis_auto)
                else -> context.getString(R.string.pdf_solar_basis_custom)
            }
            rightY = drawKeyValueRow(
                writer = writer,
                left = rightX,
                width = colWidth,
                y = rightY,
                label = context.getString(R.string.pdf_solar_basis_label),
                value = basisStr,
                paints = paints,
            )
        } else {
            rightY = drawKeyValueRow(
                writer = writer,
                left = rightX,
                width = colWidth,
                y = rightY,
                label = context.getString(R.string.pdf_cost_base),
                value = section.baseCostEur?.let(formatter::formatCurrency) ?: "–",
                paints = paints,
            )
            rightY = drawKeyValueRow(
                writer = writer,
                left = rightX,
                width = colWidth,
                y = rightY,
                label = context.getString(R.string.pdf_cost_energy),
                value = section.energyCostEur?.let(formatter::formatCurrency) ?: "–",
                paints = paints,
            )
            if (section.feedInCreditEur != null && section.feedInCreditEur > BigDecimal.ZERO) {
                rightY = drawKeyValueRow(
                    writer = writer,
                    left = rightX,
                    width = colWidth,
                    y = rightY,
                    label = context.getString(R.string.pdf_cost_feed_in_credit),
                    value = formatter.formatCurrency(section.feedInCreditEur.negate(), signed = true),
                    paints = paints,
                )
            }
            if (section.bonusCreditEur != null && section.bonusCreditEur > BigDecimal.ZERO) {
                rightY = drawKeyValueRow(
                    writer = writer,
                    left = rightX,
                    width = colWidth,
                    y = rightY,
                    label = context.getString(R.string.pdf_cost_bonus),
                    value = formatter.formatCurrency(section.bonusCreditEur.negate(), signed = true),
                    paints = paints,
                )
            }
            rightY = drawKeyValueRow(
                writer = writer,
                left = rightX,
                width = colWidth,
                y = rightY,
                label = context.getString(R.string.pdf_cost_net),
                value = section.netCostEur?.let(formatter::formatCurrency) ?: "–",
                paints = paints,
                boldValue = true,
            )
            if (section.prepaymentsEur != null && section.prepaymentsEur > BigDecimal.ZERO) {
                val balanceSuffix = section.balanceEur?.let {
                    " (${formatter.formatCurrency(it, signed = true)})"
                }.orEmpty()
                rightY = drawKeyValueRow(
                    writer = writer,
                    left = rightX,
                    width = colWidth,
                    y = rightY,
                    label = context.getString(R.string.pdf_cost_prepayments),
                    value = "${formatter.formatCurrency(section.prepaymentsEur)}$balanceSuffix",
                    paints = paints,
                )
            }
        }

        writer.cursorY = maxOf(leftY, rightY) + 8f

        // Compact Readings Table
        drawReadingsTable(
            writer = writer,
            rows = section.readingRows,
            multiRegister = section.registerSummaries.size > 1,
            formatter = formatter,
            paints = paints,
        )

        writer.cursorY += 14f
    }

    private fun drawKeyValueRow(
        writer: PageWriter,
        left: Float,
        width: Float,
        y: Float,
        label: String,
        value: String,
        paints: PdfPaints,
        boldValue: Boolean = false,
    ): Float {
        val labelWidth = width * 0.46f
        val valueWidth = width * 0.52f
        writer.drawText(label, left, y + 10f, paints.bodyMuted, labelWidth)
        writer.drawTextRight(
            text = value,
            rightX = left + width,
            y = y + 10f,
            paint = if (boldValue) paints.bodyBoldRight else paints.bodyRight,
            maxWidth = valueWidth,
        )
        return y + 14f
    }

    private fun drawReadingsTable(
        writer: PageWriter,
        rows: List<AnnualReportReadingRow>,
        multiRegister: Boolean,
        formatter: LocalePdfFormatter,
        paints: PdfPaints,
    ) {
        if (rows.isEmpty()) {
            writer.ensureSpace(22f)
            writer.drawText(
                text = context.getString(R.string.pdf_readings_empty),
                x = MARGIN_LEFT,
                y = writer.cursorY + 10f,
                paint = paints.bodyMuted,
                maxWidth = CONTENT_WIDTH,
            )
            writer.cursorY += 18f
            return
        }

        // Column X boundaries (total CONTENT_WIDTH = 515 pt)
        val colDateX = MARGIN_LEFT + 4f
        val colDateW = 74f
        val colRegX = colDateX + colDateW + 6f
        val colRegW = 132f
        val colReadingRight = colRegX + colRegW + 106f
        val colReadingW = 100f
        val colDeltaRight = colReadingRight + 110f
        val colDeltaW = 102f
        val colReportedRight = MARGIN_RIGHT - 4f
        val colReportedW = 74f

        fun drawTableHeader() {
            val top = writer.cursorY
            writer.draw { canvas ->
                canvas.drawRect(MARGIN_LEFT, top, MARGIN_RIGHT, top + 18f, paints.tableHeaderFill)
            }
            val textY = top + 12.5f
            writer.drawText(context.getString(R.string.pdf_col_date), colDateX, textY, paints.tableHeader, colDateW)
            writer.drawText(context.getString(R.string.pdf_col_register), colRegX, textY, paints.tableHeader, colRegW)
            writer.drawTextRight(context.getString(R.string.pdf_col_reading), colReadingRight, textY, paints.tableHeaderRight, colReadingW)
            writer.drawTextRight(context.getString(R.string.pdf_col_delta), colDeltaRight, textY, paints.tableHeaderRight, colDeltaW)
            writer.drawTextRight(context.getString(R.string.pdf_col_reported), colReportedRight, textY, paints.tableHeaderRight, colReportedW)
            writer.cursorY = top + 19f
        }

        // Ensure header + at least the first row fit before starting the table.
        writer.ensureSpace(36f)
        drawTableHeader()

        val yesLabel = context.getString(R.string.pdf_reported_yes)
        val noLabel = context.getString(R.string.pdf_reported_no)

        rows.forEachIndexed { index, row ->
            if (writer.needsNewPage(16f)) {
                writer.startNextPage()
                drawTableHeader()
            }
            val rowTop = writer.cursorY
            if (index % 2 == 1) {
                writer.draw { canvas ->
                    canvas.drawRect(MARGIN_LEFT, rowTop, MARGIN_RIGHT, rowTop + 15f, paints.tableZebraFill)
                }
            }
            val textY = rowTop + 11f
            val regText = if (multiRegister) {
                val base = context.getString(row.registerRole.labelRes())
                if (row.obisCode != null) "$base (${row.obisCode})" else base
            } else {
                row.obisCode ?: context.getString(row.registerRole.labelRes())
            }
            val readingText = formatter.formatReading(row.value, row.unit)
            val deltaText = row.deltaFromPrevious?.let {
                "+${formatter.formatReading(it, row.unit, maxFractionDigits = 2)}"
            } ?: "–"
            val reportedText = if (row.reportedToProvider) yesLabel else noLabel

            writer.drawText(formatter.formatDate(row.date), colDateX, textY, paints.tableCell, colDateW)
            writer.drawText(regText, colRegX, textY, paints.tableCell, colRegW)
            writer.drawTextRight(readingText, colReadingRight, textY, paints.tableCellRight, colReadingW)
            writer.drawTextRight(deltaText, colDeltaRight, textY, paints.tableCellRight, colDeltaW)
            writer.drawTextRight(reportedText, colReportedRight, textY, paints.tableCellRight, colReportedW)
            writer.cursorY = rowTop + 15f
        }
        writer.drawDivider()
    }

    private fun resolveActiveLocale(): Locale {
        val locales = context.resources.configuration.locales
        return if (!locales.isEmpty) locales[0] else Locale.getDefault()
    }

    private fun mediumPrintColor(medium: UtilityMedium): Int = when (medium) {
        UtilityMedium.ELECTRICITY -> Color.rgb(0xD9, 0x77, 0x06)
        UtilityMedium.PV_FEED_IN -> Color.rgb(0x05, 0x96, 0x69)
        UtilityMedium.GAS -> Color.rgb(0xEA, 0x58, 0x0C)
        UtilityMedium.HEAT -> Color.rgb(0xBE, 0x12, 0x3C)
        UtilityMedium.WATER -> Color.rgb(0x02, 0x84, 0xC7)
    }

    private class LocalePdfFormatter(private val locale: Locale) {
        private val symbols = DecimalFormatSymbols(locale)
        private val dateFormatter = if (locale.language.equals("de", ignoreCase = true)) {
            DateTimeFormatter.ofPattern("dd.MM.yyyy", locale)
        } else {
            DateTimeFormatter.ofPattern("yyyy-MM-dd", locale)
        }

        fun formatDate(date: LocalDate): String = date.format(dateFormatter)

        fun formatReading(
            value: BigDecimal,
            unit: MeasurementUnit? = null,
            maxFractionDigits: Int = 3,
        ): String {
            val fmt = DecimalFormat("#,##0", symbols).apply {
                minimumFractionDigits = 0
                maximumFractionDigits = maxFractionDigits
                roundingMode = RoundingMode.HALF_UP
            }
            val str = fmt.format(value)
            return if (unit != null) "$str ${unit.symbol}" else str
        }

        fun formatCurrency(value: BigDecimal, signed: Boolean = false): String {
            val fmt = DecimalFormat("#,##0.00", symbols).apply {
                roundingMode = RoundingMode.HALF_UP
            }
            val rounded = value.setScale(2, RoundingMode.HALF_UP)
            val absFormatted = fmt.format(rounded.abs())
            val sign = when {
                rounded < BigDecimal.ZERO -> "−"
                signed && rounded > BigDecimal.ZERO -> "+"
                else -> ""
            }
            return "$sign$absFormatted €"
        }
    }

    private class PageWriter(
        private val document: PdfDocument?,
        private val totalPages: Int,
        private val paints: PdfPaints,
        private val footerTemplate: (pageNum: Int, totalPages: Int) -> String,
        private val footerLeft: String,
    ) {
        var pageNumber: Int = 0
            private set
        var cursorY: Float = MARGIN_TOP
        private var currentPage: PdfDocument.Page? = null

        fun startFirstPage() {
            startNextPage()
        }

        fun needsNewPage(requiredHeight: Float): Boolean =
            cursorY + requiredHeight > CONTENT_BOTTOM

        fun ensureSpace(requiredHeight: Float) {
            if (needsNewPage(requiredHeight) && cursorY > MARGIN_TOP + 1f) {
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
                ellipsizeText(footerLeft, paints.caption, CONTENT_WIDTH * 0.65f),
                MARGIN_LEFT,
                footerTextY,
                paints.caption,
            )
            val pageLabel = footerTemplate(pageNumber, totalPages.coerceAtLeast(pageNumber))
            canvas.drawText(
                ellipsizeText(pageLabel, paints.captionRight, CONTENT_WIDTH * 0.30f),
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
            val safe = ellipsizeText(text, paint, maxWidth)
            canvas.drawText(safe, x, y, paint)
        }

        fun drawTextRight(text: String, rightX: Float, y: Float, paint: Paint, maxWidth: Float) {
            val canvas = currentPage?.canvas ?: return
            val safe = ellipsizeText(text, paint, maxWidth)
            canvas.drawText(safe, rightX, y, paint)
        }

        fun drawDivider() {
            val canvas = currentPage?.canvas ?: return
            canvas.drawLine(MARGIN_LEFT, cursorY, MARGIN_RIGHT, cursorY, paints.divider)
        }
    }

    private class PdfPaints {
        val accentBar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0x0F, 0x17, 0x2A)
            style = Paint.Style.FILL
        }
        val docTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_PRIMARY
            textSize = 16f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val sectionHeading = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_PRIMARY
            textSize = 11.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyMuted = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_SECONDARY
            textSize = 9f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val bodySmall = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_PRIMARY
            textSize = 8.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val bodyRight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_PRIMARY
            textSize = 9f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val bodyBoldRight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_PRIMARY
            textSize = 9.5f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val caption = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_SECONDARY
            textSize = 8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val captionRight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_SECONDARY
            textSize = 8f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val kpiValueRight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_PRIMARY
            textSize = 12f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val tableHeader = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_PRIMARY
            textSize = 8.2f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val tableHeaderRight = Paint(tableHeader).apply {
            textAlign = Paint.Align.RIGHT
        }
        val tableCell = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_PRIMARY
            textSize = 8.2f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val tableCellRight = Paint(tableCell).apply {
            textAlign = Paint.Align.RIGHT
        }
        val divider = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0xDC, 0xE1, 0xE8)
            strokeWidth = 0.7f
        }
        val boxFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0xF7, 0xF8, 0xFA)
            style = Paint.Style.FILL
        }
        val boxBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0xDC, 0xE1, 0xE8)
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val tableHeaderFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0xEE, 0xF1, 0xF5)
            style = Paint.Style.FILL
        }
        val tableZebraFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0xFA, 0xFB, 0xFC)
            style = Paint.Style.FILL
        }
    }

    companion object {
        private const val PAGE_WIDTH = 595
        private const val PAGE_HEIGHT = 842
        private const val MARGIN_LEFT = 40f
        private const val MARGIN_RIGHT = 555f
        private const val MARGIN_TOP = 38f
        private const val MARGIN_BOTTOM = 44f
        private const val CONTENT_WIDTH = MARGIN_RIGHT - MARGIN_LEFT
        private const val CONTENT_BOTTOM = PAGE_HEIGHT - MARGIN_BOTTOM

        private val COLOR_TEXT_PRIMARY = Color.rgb(0x11, 0x18, 0x27)
        private val COLOR_TEXT_SECONDARY = Color.rgb(0x4B, 0x55, 0x63)
        private val COLOR_CREDIT = Color.rgb(0x05, 0x96, 0x69)
        private val COLOR_DEFICIT = Color.rgb(0xDC, 0x26, 0x26)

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
    }
}
