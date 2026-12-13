package com.meterpulse.app.data.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.meterpulse.app.R
import com.meterpulse.app.data.reminder.ReminderIntents
import com.meterpulse.app.data.reminder.ReminderLaunchAction
import com.meterpulse.app.domain.math.PrepaymentTrafficLight
import com.meterpulse.app.domain.model.ThemeMode
import com.meterpulse.app.domain.widget.BuildWidgetSnapshotUseCase
import com.meterpulse.app.domain.widget.WidgetMeterRow
import com.meterpulse.app.domain.widget.WidgetSnapshot
import com.meterpulse.app.ui.common.GermanNumberFormat
import dagger.hilt.android.EntryPointAccessors
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class MeterPulseGlanceWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(COMPACT_SIZE, WIDE_SIZE),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val loaded = loadSnapshotOnce(context)
        provideContent {
            MeterPulseWidgetContent(
                snapshot = loaded.snapshot,
                palette = WidgetPalette(loaded.themeMode),
            )
        }
    }

    private suspend fun loadSnapshotOnce(context: Context): LoadedWidgetData =
        withContext(Dispatchers.IO) {
            runCatching {
                val entryPoint = EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    MeterPulseWidgetEntryPoint::class.java,
                )
                val today = entryPoint.timeProvider().today()
                val meters = entryPoint.meterRepository().observeAllMetersWithRegisters().first()
                val readings = entryPoint.readingRepository().observeAllReadings().first()
                val contracts = entryPoint.contractRepository().observeAllContractsWithPeriods().first()
                val themePrefs = entryPoint.themePreferencesRepository().observeThemePreferences().first()

                LoadedWidgetData(
                    snapshot = BuildWidgetSnapshotUseCase.build(
                        allMeters = meters,
                        allReadings = readings,
                        allContracts = contracts,
                        asOfDate = today,
                    ),
                    themeMode = themePrefs.themeMode,
                )
            }.getOrElse {
                LoadedWidgetData(
                    snapshot = WidgetSnapshot.empty(LocalDate.now()),
                    themeMode = ThemeMode.SYSTEM,
                )
            }
        }

    private data class LoadedWidgetData(
        val snapshot: WidgetSnapshot,
        val themeMode: ThemeMode,
    )

    companion object {
        val COMPACT_SIZE = DpSize(110.dp, 110.dp)
        val WIDE_SIZE = DpSize(245.dp, 110.dp)
    }
}

class MeterPulseGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MeterPulseGlanceWidget()
}

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        runCatching {
            MeterPulseGlanceWidget().updateAll(context)
        }
    }
}

@Composable
private fun MeterPulseWidgetContent(
    snapshot: WidgetSnapshot,
    palette: WidgetPalette,
) {
    val context = LocalContext.current
    val size = LocalSize.current
    val isWide = size.width >= MeterPulseGlanceWidget.WIDE_SIZE.width

    val overviewIntent = ReminderIntents.createLaunchIntent(
        context = context,
        action = ReminderLaunchAction.OPEN_OVERVIEW,
    )

    // Outer subtle 1dp frame so AMOLED Dark (#000000) and Daylight (#FFFFFF) cards stay crisp on any wallpaper.
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(palette.surfaceBorder)
            .cornerRadius(21.dp)
            .padding(1.dp),
    ) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(palette.surface)
                .cornerRadius(20.dp)
                .clickable(actionStartActivity(overviewIntent))
                .padding(12.dp),
        ) {
            if (!snapshot.hasMeters) {
                EmptyWidgetLayout(palette = palette)
            } else if (isWide) {
                WideWidgetLayout(snapshot = snapshot, palette = palette)
            } else {
                CompactWidgetLayout(snapshot = snapshot, palette = palette)
            }
        }
    }
}

@Composable
private fun EmptyWidgetLayout(palette: WidgetPalette) {
    val context = LocalContext.current
    val createMeterIntent = ReminderIntents.createLaunchIntent(
        context = context,
        action = ReminderLaunchAction.OPEN_CREATE_METER,
    )

    Column(
        modifier = GlanceModifier.fillMaxSize(),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Text(
                text = context.getString(R.string.app_name),
                style = TextStyle(
                    color = palette.onSurfaceVariant,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
            )
            RefreshIconButton(palette = palette)
        }

        Spacer(modifier = GlanceModifier.height(6.dp))

        Text(
            text = context.getString(R.string.widget_empty_title),
            style = TextStyle(
                color = palette.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
        Spacer(modifier = GlanceModifier.height(2.dp))
        Text(
            text = context.getString(R.string.widget_empty_subtitle),
            style = TextStyle(
                color = palette.onSurfaceVariant,
                fontSize = 11.sp,
            ),
            maxLines = 2,
        )

        Spacer(modifier = GlanceModifier.defaultWeight())

        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .height(34.dp)
                .background(palette.ctaContainer)
                .cornerRadius(14.dp)
                .clickable(actionStartActivity(createMeterIntent))
                .padding(horizontal = 10.dp),
            horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Image(
                provider = ImageProvider(R.drawable.ic_widget_add),
                contentDescription = null,
                colorFilter = ColorFilter.tint(palette.ctaContent),
                modifier = GlanceModifier.size(16.dp),
            )
            Spacer(modifier = GlanceModifier.width(6.dp))
            Text(
                text = context.getString(R.string.widget_empty_cta),
                style = TextStyle(
                    color = palette.ctaContent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CompactWidgetLayout(
    snapshot: WidgetSnapshot,
    palette: WidgetPalette,
) {
    val context = LocalContext.current
    Column(modifier = GlanceModifier.fillMaxSize()) {
        // Header: Status pill + Refresh button
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            StatusPill(status = snapshot.status, palette = palette)
            Spacer(modifier = GlanceModifier.defaultWeight())
            RefreshIconButton(palette = palette)
        }

        Spacer(modifier = GlanceModifier.height(6.dp))

        BalanceSummaryBlock(snapshot = snapshot, palette = palette, compact = true)

        Spacer(modifier = GlanceModifier.defaultWeight())

        ScanButton(palette = palette)
    }
}

@Composable
private fun WideWidgetLayout(
    snapshot: WidgetSnapshot,
    palette: WidgetPalette,
) {
    val context = LocalContext.current
    Row(modifier = GlanceModifier.fillMaxSize()) {
        // Left column: overall traffic light, projected balance, cost vs prepayments, scan CTA
        Column(
            modifier = GlanceModifier
                .defaultWeight()
                .fillMaxHeight(),
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.Vertical.CenterVertically,
            ) {
                StatusPill(status = snapshot.status, palette = palette)
                Spacer(modifier = GlanceModifier.defaultWeight())
            }

            Spacer(modifier = GlanceModifier.height(6.dp))

            BalanceSummaryBlock(snapshot = snapshot, palette = palette, compact = false)

            Spacer(modifier = GlanceModifier.defaultWeight())

            ScanButton(palette = palette)
        }

        Spacer(modifier = GlanceModifier.width(10.dp))

        // Right column: Refresh header + up to 3 active meter status rows
        Column(
            modifier = GlanceModifier
                .defaultWeight()
                .fillMaxHeight(),
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.Vertical.CenterVertically,
            ) {
                Text(
                    text = context.getString(R.string.app_name),
                    style = TextStyle(
                        color = palette.onSurfaceVariant,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
                RefreshIconButton(palette = palette)
            }

            Spacer(modifier = GlanceModifier.height(4.dp))

            snapshot.meterRows.forEachIndexed { index, row ->
                if (index > 0) {
                    Spacer(modifier = GlanceModifier.height(4.dp))
                }
                MeterStatusRowItem(row = row, palette = palette)
            }

            if (snapshot.remainingMeterCount > 0) {
                Spacer(modifier = GlanceModifier.height(2.dp))
                Text(
                    text = context.getString(R.string.widget_more_meters, snapshot.remainingMeterCount),
                    style = TextStyle(
                        color = palette.onSurfaceVariant,
                        fontSize = 10.sp,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun StatusPill(
    status: PrepaymentTrafficLight,
    palette: WidgetPalette,
) {
    val context = LocalContext.current
    val labelRes = when (status) {
        PrepaymentTrafficLight.CREDIT -> R.string.widget_status_credit
        PrepaymentTrafficLight.ON_TRACK -> R.string.widget_status_on_track
        PrepaymentTrafficLight.DEFICIT -> R.string.widget_status_deficit
        PrepaymentTrafficLight.INSUFFICIENT_DATA,
        PrepaymentTrafficLight.NO_CONTRACT_DATA,
        PrepaymentTrafficLight.INCOMPLETE_TARIFF_DATA,
        -> R.string.widget_status_no_contract
    }
    Box(
        modifier = GlanceModifier
            .background(palette.statusContainer(status))
            .cornerRadius(10.dp)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = context.getString(labelRes),
            style = TextStyle(
                color = palette.statusAccent(status),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun BalanceSummaryBlock(
    snapshot: WidgetSnapshot,
    palette: WidgetPalette,
    compact: Boolean,
) {
    val context = LocalContext.current
    val balance = snapshot.projectedBalanceEur

    if (snapshot.hasProjectedContracts && balance != null) {
        Text(
            text = GermanNumberFormat.formatCurrency(balance, signed = true),
            style = TextStyle(
                color = palette.statusAccent(snapshot.status),
                fontSize = if (compact) 20.sp else 21.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )

        val cost = snapshot.projectedNetCostEur
        val prepayment = snapshot.projectedPrepaymentTotalEur
        val secondaryLine = when {
            cost != null && prepayment != null && prepayment > BigDecimal.ZERO ->
                context.getString(
                    R.string.widget_cost_vs_prepayment,
                    formatWholeEuro(cost),
                    formatWholeEuro(prepayment),
                )
            cost != null ->
                context.getString(R.string.widget_cost_only, formatWholeEuro(cost))
            else -> null
        }
        if (secondaryLine != null) {
            Spacer(modifier = GlanceModifier.height(2.dp))
            Text(
                text = secondaryLine,
                style = TextStyle(
                    color = palette.onSurfaceVariant,
                    fontSize = 11.sp,
                ),
                maxLines = 1,
            )
        }
    } else {
        val firstReadingRow = snapshot.meterRows.firstOrNull { it.latestReadingValue != null }
        val headline = if (firstReadingRow?.latestReadingValue != null) {
            GermanNumberFormat.formatReading(
                value = firstReadingRow.latestReadingValue,
                unit = firstReadingRow.unit,
                maxFractionDigits = 1,
            )
        } else {
            context.getString(R.string.widget_no_readings_yet)
        }
        Text(
            text = headline,
            style = TextStyle(
                color = palette.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
        Spacer(modifier = GlanceModifier.height(2.dp))
        Text(
            text = context.getString(R.string.widget_add_contract_hint),
            style = TextStyle(
                color = palette.onSurfaceVariant,
                fontSize = 10.sp,
            ),
            maxLines = 1,
        )
    }

    val latestDate = snapshot.latestReadingDate
    if (latestDate != null) {
        Spacer(modifier = GlanceModifier.height(2.dp))
        Text(
            text = context.getString(
                R.string.widget_latest_reading_date,
                GermanNumberFormat.formatDate(latestDate),
            ),
            style = TextStyle(
                color = palette.onSurfaceVariant,
                fontSize = 10.sp,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun MeterStatusRowItem(
    row: WidgetMeterRow,
    palette: WidgetPalette,
) {
    val valueText = when {
        row.projectedBalanceEur != null -> formatWholeEuro(row.projectedBalanceEur, signed = true)
        row.latestReadingValue != null -> GermanNumberFormat.formatReading(
            value = row.latestReadingValue,
            unit = row.unit,
            maxFractionDigits = 1,
        )
        else -> "—"
    }
    val valueColor = if (row.projectedBalanceEur != null && row.trafficLight != null) {
        palette.statusAccent(row.trafficLight)
    } else {
        palette.onSurface
    }

    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .background(palette.rowSurface)
            .cornerRadius(10.dp)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Box(
            modifier = GlanceModifier
                .size(7.dp)
                .background(palette.mediumAccent(row.medium))
                .cornerRadius(4.dp),
        ) {}
        Spacer(modifier = GlanceModifier.width(6.dp))
        Text(
            text = row.meterName,
            style = TextStyle(
                color = palette.onSurface,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
            modifier = GlanceModifier.defaultWeight(),
        )
        Spacer(modifier = GlanceModifier.width(4.dp))
        Text(
            text = valueText,
            style = TextStyle(
                color = valueColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun ScanButton(palette: WidgetPalette) {
    val context = LocalContext.current
    val scanIntent = ReminderIntents.createLaunchIntent(
        context = context,
        action = ReminderLaunchAction.OPEN_SCANNER,
    )
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .height(34.dp)
            .background(palette.ctaContainer)
            .cornerRadius(14.dp)
            .clickable(actionStartActivity(scanIntent))
            .padding(horizontal = 10.dp),
        horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Image(
            provider = ImageProvider(R.drawable.ic_widget_scan),
            contentDescription = context.getString(R.string.widget_action_scan_cd),
            colorFilter = ColorFilter.tint(palette.ctaContent),
            modifier = GlanceModifier.size(16.dp),
        )
        Spacer(modifier = GlanceModifier.width(6.dp))
        Text(
            text = context.getString(R.string.widget_action_scan),
            style = TextStyle(
                color = palette.ctaContent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun RefreshIconButton(palette: WidgetPalette) {
    val context = LocalContext.current
    Box(
        modifier = GlanceModifier
            .size(28.dp)
            .cornerRadius(14.dp)
            .clickable(actionRunCallback<RefreshWidgetAction>()),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(R.drawable.ic_widget_refresh),
            contentDescription = context.getString(R.string.widget_action_refresh_cd),
            colorFilter = ColorFilter.tint(palette.onSurfaceVariant),
            modifier = GlanceModifier.size(16.dp),
        )
    }
}

private fun formatWholeEuro(
    value: BigDecimal,
    signed: Boolean = false,
): String {
    val rounded = value.setScale(0, RoundingMode.HALF_UP)
    val formatter = DecimalFormat("#,##0", DecimalFormatSymbols(Locale.GERMANY))
    val absFormatted = formatter.format(rounded.abs())
    val prefix = when {
        rounded < BigDecimal.ZERO -> "−"
        signed && rounded > BigDecimal.ZERO -> "+"
        else -> ""
    }
    return "$prefix$absFormatted €"
}
