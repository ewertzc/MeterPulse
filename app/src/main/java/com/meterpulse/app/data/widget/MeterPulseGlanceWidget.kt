package com.meterpulse.app.data.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.glance.layout.ContentScale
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
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import com.meterpulse.app.R
import com.meterpulse.app.data.reminder.ReminderIntents
import com.meterpulse.app.data.reminder.ReminderLaunchAction
import com.meterpulse.app.domain.math.GaugeArcSegment
import com.meterpulse.app.domain.math.PrepaymentTrafficLight
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.ThemeMode
import com.meterpulse.app.domain.widget.BuildWidgetSnapshotUseCase
import com.meterpulse.app.domain.widget.WidgetGraphicSpecs
import com.meterpulse.app.domain.widget.WidgetLegendLayout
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

class MeterPulseGlanceWidget : GlanceAppWidget() {

    /**
     * `SizeMode.Exact` renders strictly the single active launcher cell size per Binder IPC
     * transaction, guaranteeing total Bitmap payload stays < 250 KB (well under Android's ~1 MB
     * RemoteViews Binder limit) with zero risk of `TransactionTooLargeException`.
     */
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appContext = context.applicationContext
        val initial = loadSnapshotAndGraphics(appContext)
        val dataFlow = observeSnapshotAndGraphics(appContext)
        provideContent {
            val loaded by dataFlow.collectAsState(initial = initial)
            val isExtraWide = LocalSize.current.width >= EXTRA_WIDE_MIN_WIDTH
            key(loaded.themeMode, loaded.isDark, isExtraWide) {
                MeterPulseWidgetContent(
                    snapshot = loaded.snapshot,
                    palette = WidgetPalette(loaded.themeMode),
                    ringBitmap = loaded.ringBitmap,
                    sparklinesByMeterId = if (isExtraWide) {
                        loaded.extraWideSparklinesByMeterId
                    } else {
                        loaded.sparklinesByMeterId
                    },
                )
            }
        }
    }

    private fun observeSnapshotAndGraphics(context: Context): Flow<LoadedWidgetData> {
        val entryPoint = EntryPointAccessors.fromApplication(
            context.applicationContext,
            MeterPulseWidgetEntryPoint::class.java,
        )
        return combine(
            entryPoint.meterRepository().observeAllMetersWithRegisters(),
            entryPoint.readingRepository().observeAllReadings(),
            entryPoint.contractRepository().observeAllContractsWithPeriods(),
            entryPoint.themePreferencesRepository().observeThemePreferences(),
            refreshTrigger,
        ) { meters, readings, contracts, themePrefs, trigger ->
            val today = entryPoint.timeProvider().today()
            val isDark = WidgetChartBitmapRenderer.isDarkTheme(context, themePrefs.themeMode)
            WidgetRenderInput(
                today = today,
                meters = meters,
                readings = readings,
                contracts = contracts,
                themeMode = themePrefs.themeMode,
                isDark = isDark,
                refreshToken = trigger,
            )
        }
            .distinctUntilChanged()
            .map { input -> buildLoadedWidgetData(context, input) }
            .catch {
                emit(
                    LoadedWidgetData(
                        snapshot = WidgetSnapshot.empty(LocalDate.now()),
                        themeMode = ThemeMode.SYSTEM,
                        isDark = WidgetChartBitmapRenderer.isDarkTheme(context, ThemeMode.SYSTEM),
                        ringBitmap = null,
                        sparklinesByMeterId = emptyMap(),
                        extraWideSparklinesByMeterId = emptyMap(),
                    ),
                )
            }
            .flowOn(Dispatchers.IO)
    }

    private suspend fun loadSnapshotAndGraphics(context: Context): LoadedWidgetData =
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
                val isDark = WidgetChartBitmapRenderer.isDarkTheme(context, themePrefs.themeMode)

                buildLoadedWidgetData(
                    context = context,
                    input = WidgetRenderInput(
                        today = today,
                        meters = meters,
                        readings = readings,
                        contracts = contracts,
                        themeMode = themePrefs.themeMode,
                        isDark = isDark,
                        refreshToken = refreshTrigger.value,
                    ),
                )
            }.getOrElse {
                LoadedWidgetData(
                    snapshot = WidgetSnapshot.empty(LocalDate.now()),
                    themeMode = ThemeMode.SYSTEM,
                    isDark = WidgetChartBitmapRenderer.isDarkTheme(context, ThemeMode.SYSTEM),
                    ringBitmap = null,
                    sparklinesByMeterId = emptyMap(),
                    extraWideSparklinesByMeterId = emptyMap(),
                )
            }
        }

    private fun buildLoadedWidgetData(
        context: Context,
        input: WidgetRenderInput,
    ): LoadedWidgetData {
        val snapshot = BuildWidgetSnapshotUseCase.build(
            allMeters = input.meters,
            allReadings = input.readings,
            allContracts = input.contracts,
            asOfDate = input.today,
            maxMeterRows = WidgetGraphicSpecs.MAX_SPARKLINES_PER_WIDGET,
        )

        val ringBitmap = if (snapshot.hasMeters) {
            buildBudgetRingBitmap(context, snapshot, input.isDark)
        } else {
            null
        }
        val sparklines = if (snapshot.hasMeters) {
            snapshot.meterRows
                .take(WidgetGraphicSpecs.MAX_SPARKLINES_PER_WIDGET)
                .mapNotNull { row ->
                    WidgetChartBitmapRenderer.renderSparklineBitmap(
                        points = row.sparklinePoints,
                        medium = row.medium,
                        isDark = input.isDark,
                        widthPx = WidgetGraphicSpecs.SPARKLINE_WIDTH_PX,
                        heightPx = WidgetGraphicSpecs.SPARKLINE_HEIGHT_PX,
                    )?.let { bmp -> row.meterId to bmp }
                }
                .toMap()
        } else {
            emptyMap()
        }
        val extraWideSparklines = if (snapshot.hasMeters) {
            snapshot.meterRows
                .take(WidgetGraphicSpecs.MAX_SPARKLINES_PER_WIDGET)
                .mapNotNull { row ->
                    WidgetChartBitmapRenderer.renderSparklineBitmap(
                        points = row.sparklinePoints,
                        medium = row.medium,
                        isDark = input.isDark,
                        widthPx = WidgetGraphicSpecs.EXTRA_WIDE_SPARKLINE_WIDTH_PX,
                        heightPx = WidgetGraphicSpecs.EXTRA_WIDE_SPARKLINE_HEIGHT_PX,
                    )?.let { bmp -> row.meterId to bmp }
                }
                .toMap()
        } else {
            emptyMap()
        }

        return LoadedWidgetData(
            snapshot = snapshot,
            themeMode = input.themeMode,
            isDark = input.isDark,
            ringBitmap = ringBitmap,
            sparklinesByMeterId = sparklines,
            extraWideSparklinesByMeterId = extraWideSparklines,
        )
    }

    private fun buildBudgetRingBitmap(
        context: Context,
        snapshot: WidgetSnapshot,
        isDark: Boolean,
    ): Bitmap {
        val gauge = snapshot.gaugeModel
        val balance = snapshot.projectedBalanceEur
        val netCost = snapshot.projectedNetCostEur

        val headline: String
        val sublabel: String?
        val ringStatus: PrepaymentTrafficLight
        val emphasizeDeficitSublabel: Boolean

        when {
            snapshot.hasProjectedContracts && snapshot.hasAnyPrepaymentConfigured && balance != null -> {
                headline = GermanNumberFormat.formatCurrency(balance, signed = true)
                val pct = gauge?.utilizationPercent
                sublabel = when {
                    pct == null -> null
                    gauge.isDeficit && pct <= 100 -> ">100 %"
                    else -> "$pct %"
                }
                ringStatus = snapshot.status
                emphasizeDeficitSublabel = gauge?.isDeficit == true
            }

            snapshot.hasProjectedContracts && !snapshot.hasAnyPrepaymentConfigured && netCost != null -> {
                // Cost-mix fallback mode (contract configured with 0 € prepayment)
                headline = formatWholeEuro(netCost, signed = false)
                sublabel = context.getString(R.string.widget_ring_mix_label)
                ringStatus = PrepaymentTrafficLight.NO_CONTRACT_DATA
                emphasizeDeficitSublabel = false
            }

            else -> {
                val firstReading = snapshot.meterRows.firstOrNull { it.latestReadingValue != null }
                headline = if (firstReading?.latestReadingValue != null) {
                    GermanNumberFormat.formatReading(
                        value = firstReading.latestReadingValue,
                        unit = firstReading.unit,
                        maxFractionDigits = 0,
                    )
                } else {
                    "—"
                }
                sublabel = null
                ringStatus = PrepaymentTrafficLight.NO_CONTRACT_DATA
                emphasizeDeficitSublabel = false
            }
        }

        return WidgetChartBitmapRenderer.renderBudgetRingBitmap(
            gaugeModel = gauge,
            status = ringStatus,
            headlineText = headline,
            sublabelText = sublabel,
            isDark = isDark,
            emphasizeSublabelAsDeficit = emphasizeDeficitSublabel,
        )
    }

    private data class WidgetRenderInput(
        val today: LocalDate,
        val meters: List<com.meterpulse.app.domain.model.MeterWithRegisters>,
        val readings: List<com.meterpulse.app.domain.model.Reading>,
        val contracts: List<com.meterpulse.app.domain.model.ContractWithPeriods>,
        val themeMode: ThemeMode,
        val isDark: Boolean,
        val refreshToken: Long,
    )

    private data class LoadedWidgetData(
        val snapshot: WidgetSnapshot,
        val themeMode: ThemeMode,
        val isDark: Boolean,
        val ringBitmap: Bitmap?,
        val sparklinesByMeterId: Map<Long, Bitmap>,
        val extraWideSparklinesByMeterId: Map<Long, Bitmap>,
    )

    companion object {
        internal val WIDE_MIN_WIDTH = 225.dp
        internal val EXTRA_WIDE_MIN_WIDTH = 440.dp
        internal val EXTRA_WIDE_SPACIOUS_WIDTH = 500.dp
        internal val TALL_MIN_HEIGHT = 165.dp

        private val refreshTrigger = MutableStateFlow(0L)

        internal fun bumpRefreshTrigger() {
            refreshTrigger.update { it + 1L }
        }
    }
}

class MeterPulseGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MeterPulseGlanceWidget()

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        MeterPulseGlanceWidget.bumpRefreshTrigger()
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }
}

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        runCatching {
            MeterPulseGlanceWidget.bumpRefreshTrigger()
            MeterPulseGlanceWidget().updateAll(context)
        }
    }
}

@Composable
private fun MeterPulseWidgetContent(
    snapshot: WidgetSnapshot,
    palette: WidgetPalette,
    ringBitmap: Bitmap?,
    sparklinesByMeterId: Map<Long, Bitmap>,
) {
    val context = LocalContext.current
    val size = LocalSize.current
    val isWide = size.width >= MeterPulseGlanceWidget.WIDE_MIN_WIDTH
    val isExtraWide = size.width >= MeterPulseGlanceWidget.EXTRA_WIDE_MIN_WIDTH
    val isExtraWideSpacious = size.width >= MeterPulseGlanceWidget.EXTRA_WIDE_SPACIOUS_WIDTH
    val isTall = size.height >= MeterPulseGlanceWidget.TALL_MIN_HEIGHT

    val overviewIntent = ReminderIntents.createLaunchIntent(
        context = context,
        action = ReminderLaunchAction.OPEN_OVERVIEW,
    )

    // Outer subtle 1dp frame so Graphite Dark (#121418) and Polished Light (#FFFFFF) cards stay crisp on any wallpaper.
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
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            if (!snapshot.hasMeters) {
                EmptyWidgetLayout(palette = palette)
            } else if (isWide) {
                WideWidgetLayout(
                    snapshot = snapshot,
                    palette = palette,
                    isTall = isTall,
                    isExtraWide = isExtraWide,
                    isExtraWideSpacious = isExtraWideSpacious,
                    ringBitmap = ringBitmap,
                    sparklinesByMeterId = sparklinesByMeterId,
                )
            } else {
                CompactWidgetLayout(
                    snapshot = snapshot,
                    palette = palette,
                    isTall = isTall,
                    ringBitmap = ringBitmap,
                )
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
                .height(36.dp)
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
    isTall: Boolean,
    ringBitmap: Bitmap?,
) {
    val context = LocalContext.current
    Column(
        modifier = GlanceModifier.fillMaxSize(),
        horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
    ) {
        // Header: Status pill + comfortable Refresh tap target
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            StatusPill(snapshot = snapshot, palette = palette)
            Spacer(modifier = GlanceModifier.defaultWeight())
            RefreshIconButton(palette = palette)
        }

        // Center: Prominent budget ring filling the middle cleanly
        Column(
            modifier = GlanceModifier
                .fillMaxWidth()
                .defaultWeight(),
            horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            if (ringBitmap != null) {
                Image(
                    provider = ImageProvider(ringBitmap),
                    contentDescription = context.getString(R.string.widget_ring_cd),
                    contentScale = ContentScale.Fit,
                    modifier = GlanceModifier
                        .width(if (isTall) 124.dp else 108.dp)
                        .height(if (isTall) 105.dp else 92.dp),
                )
            }

            val budgetLine = buildBudgetCaption(context, snapshot)
            if (isTall && budgetLine != null) {
                Spacer(modifier = GlanceModifier.height(2.dp))
                Text(
                    text = budgetLine,
                    style = TextStyle(
                        color = palette.onSurfaceVariant,
                        fontSize = 11.sp,
                    ),
                    maxLines = 1,
                )
            } else if (!snapshot.hasProjectedContracts) {
                Text(
                    text = context.getString(R.string.widget_add_contract_hint),
                    style = TextStyle(
                        color = palette.onSurfaceVariant,
                        fontSize = 10.sp,
                    ),
                    maxLines = 1,
                )
            }

            if (isTall && snapshot.latestReadingDate != null) {
                Spacer(modifier = GlanceModifier.height(2.dp))
                Text(
                    text = context.getString(
                        R.string.widget_latest_reading_date,
                        GermanNumberFormat.formatDate(snapshot.latestReadingDate),
                    ),
                    style = TextStyle(
                        color = palette.onSurfaceVariant,
                        fontSize = 10.sp,
                    ),
                    maxLines = 1,
                )
            }
        }

        Spacer(modifier = GlanceModifier.height(4.dp))

        ScanButton(palette = palette, fullWidth = true)
    }
}

@Composable
private fun WideWidgetLayout(
    snapshot: WidgetSnapshot,
    palette: WidgetPalette,
    isTall: Boolean,
    isExtraWide: Boolean,
    isExtraWideSpacious: Boolean,
    ringBitmap: Bitmap?,
    sparklinesByMeterId: Map<Long, Bitmap>,
) {
    val context = LocalContext.current
    val maxRows = if (isTall) 4 else 3
    val visibleRows = snapshot.meterRows.take(maxRows)
    val extraMeters = (snapshot.activeMeterCount - visibleRows.size).coerceAtLeast(0)
    val leftColumnWidth = when {
        isExtraWide -> 148.dp
        isTall -> 126.dp
        else -> 116.dp
    }

    Column(modifier = GlanceModifier.fillMaxSize()) {
        // Main 2-column content area
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .defaultWeight(),
        ) {
            // Left column: Status pill + segmented Budget Ring + compact cost/prepayment caption
            Column(
                modifier = GlanceModifier
                    .width(leftColumnWidth)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
            ) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Vertical.CenterVertically,
                ) {
                    StatusPill(snapshot = snapshot, palette = palette)
                    Spacer(modifier = GlanceModifier.defaultWeight())
                }

                Column(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .defaultWeight(),
                    horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
                    verticalAlignment = Alignment.Vertical.CenterVertically,
                ) {
                    val segments = snapshot.gaugeModel?.segments.orEmpty()
                    val legendRows = if (isTall && segments.size >= 2) {
                        WidgetLegendLayout.chunkLegendRows(segments)
                    } else {
                        emptyList()
                    }
                    val hasTwoLegendRows = legendRows.size >= 2

                    if (ringBitmap != null) {
                        val ringWidth = when {
                            isExtraWide && isTall && !hasTwoLegendRows -> 134.dp
                            isExtraWide && isTall && hasTwoLegendRows -> 124.dp
                            isExtraWide -> 118.dp
                            !isTall -> 110.dp
                            hasTwoLegendRows -> 110.dp
                            else -> 122.dp
                        }
                        val ringHeight = when {
                            isExtraWide && isTall && !hasTwoLegendRows -> 114.dp
                            isExtraWide && isTall && hasTwoLegendRows -> 105.dp
                            isExtraWide -> 100.dp
                            !isTall -> 94.dp
                            hasTwoLegendRows -> 94.dp
                            else -> 104.dp
                        }
                        Image(
                            provider = ImageProvider(ringBitmap),
                            contentDescription = context.getString(R.string.widget_ring_cd),
                            contentScale = ContentScale.Fit,
                            modifier = GlanceModifier
                                .width(ringWidth)
                                .height(ringHeight),
                        )
                    }

                    val budgetLine = buildBudgetCaption(context, snapshot)
                    if (budgetLine != null) {
                        Text(
                            text = budgetLine,
                            style = TextStyle(
                                color = palette.onSurfaceVariant,
                                fontSize = 10.sp,
                            ),
                            maxLines = 1,
                        )
                    } else if (!snapshot.hasProjectedContracts) {
                        Text(
                            text = context.getString(R.string.widget_add_contract_hint),
                            style = TextStyle(
                                color = palette.onSurfaceVariant,
                                fontSize = 10.sp,
                            ),
                            maxLines = 1,
                        )
                    }

                    // On 4×3 height, fill space below ring with compact medium share dots.
                    // 1–2 segments stay on one row; 3–4 segments wrap cleanly into 2 centered rows (2 per row).
                    if (legendRows.isNotEmpty()) {
                        Spacer(modifier = GlanceModifier.height(if (hasTwoLegendRows) 4.dp else 6.dp))
                        if (legendRows.size == 1) {
                            WidgetMediumLegendRow(
                                rowSegments = legendRows.first(),
                                palette = palette,
                            )
                        } else {
                            Column(
                                modifier = GlanceModifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
                            ) {
                                legendRows.forEachIndexed { rowIdx, rowSegments ->
                                    if (rowIdx > 0) Spacer(modifier = GlanceModifier.height(2.dp))
                                    WidgetMediumLegendRow(
                                        rowSegments = rowSegments,
                                        palette = palette,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = GlanceModifier.width(if (isExtraWide) 14.dp else 10.dp))

            // Right column: Brand + Refresh header + Meter rows with inline sparklines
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

                visibleRows.forEachIndexed { index, row ->
                    if (index > 0) {
                        Spacer(modifier = GlanceModifier.height(if (isTall) 6.dp else 4.dp))
                    }
                    MeterStatusRowItem(
                        row = row,
                        palette = palette,
                        sparklineBitmap = sparklinesByMeterId[row.meterId],
                        isTall = isTall,
                        isExtraWide = isExtraWide,
                        isExtraWideSpacious = isExtraWideSpacious,
                    )
                }

                if (extraMeters > 0) {
                    Spacer(modifier = GlanceModifier.height(3.dp))
                    Text(
                        text = context.getString(R.string.widget_more_meters, extraMeters),
                        style = TextStyle(
                            color = palette.onSurfaceVariant,
                            fontSize = 10.sp,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(modifier = GlanceModifier.height(6.dp))

        // Balanced full-width footer: Date on the left, compact Scan CTA on the right
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            val footerLeftText = when {
                snapshot.latestReadingDate != null -> context.getString(
                    R.string.widget_latest_reading_date,
                    GermanNumberFormat.formatDate(snapshot.latestReadingDate),
                )
                !snapshot.hasProjectedContracts -> context.getString(R.string.widget_add_contract_hint)
                else -> context.getString(R.string.widget_no_readings_yet)
            }
            Text(
                text = footerLeftText,
                style = TextStyle(
                    color = palette.onSurfaceVariant,
                    fontSize = 11.sp,
                ),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
            )
            Spacer(modifier = GlanceModifier.width(8.dp))
            ScanButton(palette = palette, fullWidth = false)
        }
    }
}

@Composable
private fun WidgetMediumLegendRow(
    rowSegments: List<GaugeArcSegment>,
    palette: WidgetPalette,
) {
    Row(
        horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        rowSegments.forEachIndexed { idx, seg ->
            if (idx > 0) Spacer(modifier = GlanceModifier.width(8.dp))
            Box(
                modifier = GlanceModifier
                    .size(6.dp)
                    .background(palette.mediumAccent(seg.medium))
                    .cornerRadius(3.dp),
            ) {}
            Spacer(modifier = GlanceModifier.width(3.dp))
            Text(
                text = "${seg.sharePercent}%",
                style = TextStyle(
                    color = palette.onSurfaceVariant,
                    fontSize = 10.sp,
                ),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun StatusPill(
    snapshot: WidgetSnapshot,
    palette: WidgetPalette,
) {
    val context = LocalContext.current
    val isMixMode = snapshot.hasProjectedContracts && !snapshot.hasAnyPrepaymentConfigured
    val effectiveStatus = if (isMixMode) PrepaymentTrafficLight.NO_CONTRACT_DATA else snapshot.status

    val labelRes = when {
        isMixMode -> R.string.widget_status_mix
        snapshot.status == PrepaymentTrafficLight.CREDIT -> R.string.widget_status_credit
        snapshot.status == PrepaymentTrafficLight.ON_TRACK -> R.string.widget_status_on_track
        snapshot.status == PrepaymentTrafficLight.DEFICIT -> R.string.widget_status_deficit
        else -> R.string.widget_status_no_contract
    }
    Box(
        modifier = GlanceModifier
            .background(palette.statusContainer(effectiveStatus))
            .cornerRadius(10.dp)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = context.getString(labelRes),
            style = TextStyle(
                color = palette.statusAccent(effectiveStatus),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun MeterStatusRowItem(
    row: WidgetMeterRow,
    palette: WidgetPalette,
    sparklineBitmap: Bitmap?,
    isTall: Boolean,
    isExtraWide: Boolean,
    isExtraWideSpacious: Boolean,
) {
    val context = LocalContext.current
    val rightShowsBalanceOrSavings =
        (row.isBalconySolar && row.solarSavingsEur != null) || row.projectedBalanceEur != null
    val valueText = when {
        row.isBalconySolar && row.solarSavingsEur != null -> {
            val formatted = formatWholeEuro(row.solarSavingsEur, signed = !row.isSavingsEstimated)
            if (row.isSavingsEstimated) "~$formatted" else formatted
        }
        row.projectedBalanceEur != null -> formatWholeEuro(row.projectedBalanceEur, signed = true)
        row.latestReadingValue != null -> GermanNumberFormat.formatReading(
            value = row.latestReadingValue,
            unit = row.unit,
            maxFractionDigits = 0,
        )
        else -> "—"
    }
    val valueColor = when {
        row.isBalconySolar && row.solarSavingsEur != null -> palette.creditText
        row.projectedBalanceEur != null && row.trafficLight != null -> palette.statusAccent(row.trafficLight)
        else -> palette.onSurface
    }
    val middleReadingText = if (isExtraWide && rightShowsBalanceOrSavings && row.latestReadingValue != null) {
        GermanNumberFormat.formatReading(
            value = row.latestReadingValue,
            unit = row.unit,
            maxFractionDigits = if (row.unit == MeasurementUnit.CUBIC_METER) 1 else 0,
        )
    } else {
        null
    }

    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .background(palette.rowSurface)
            .cornerRadius(10.dp)
            .padding(
                horizontal = if (isExtraWide) 10.dp else 8.dp,
                vertical = if (isTall) 7.dp else 5.dp,
            ),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Box(
            modifier = GlanceModifier
                .size(7.dp)
                .background(palette.mediumAccent(row.medium))
                .cornerRadius(4.dp),
        ) {}
        Spacer(modifier = GlanceModifier.width(if (isExtraWide) 8.dp else 6.dp))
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
        if (middleReadingText != null) {
            Spacer(modifier = GlanceModifier.width(if (isExtraWideSpacious) 10.dp else 6.dp))
            Text(
                text = middleReadingText,
                style = TextStyle(
                    color = palette.onSurfaceVariant,
                    fontSize = 11.sp,
                    textAlign = TextAlign.End,
                ),
                maxLines = 1,
                modifier = if (isExtraWideSpacious) GlanceModifier.width(78.dp) else GlanceModifier,
            )
        }
        if (sparklineBitmap != null) {
            Spacer(modifier = GlanceModifier.width(if (isExtraWide) 10.dp else 4.dp))
            val sparkWidth = when {
                isExtraWideSpacious -> 104.dp
                isExtraWide -> 92.dp
                else -> 44.dp
            }
            val sparkHeight = when {
                isExtraWideSpacious -> 20.dp
                isExtraWide -> 18.dp
                else -> 15.dp
            }
            Image(
                provider = ImageProvider(sparklineBitmap),
                contentDescription = context.getString(R.string.widget_sparkline_cd, row.meterName),
                contentScale = ContentScale.Fit,
                modifier = GlanceModifier
                    .width(sparkWidth)
                    .height(sparkHeight),
            )
        }
        Spacer(modifier = GlanceModifier.width(if (isExtraWide) 10.dp else 5.dp))
        Text(
            text = valueText,
            style = TextStyle(
                color = valueColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.End,
            ),
            maxLines = 1,
            modifier = if (isExtraWideSpacious) GlanceModifier.width(52.dp) else GlanceModifier,
        )
    }
}

@Composable
private fun ScanButton(
    palette: WidgetPalette,
    fullWidth: Boolean,
) {
    val context = LocalContext.current
    val scanIntent = ReminderIntents.createLaunchIntent(
        context = context,
        action = ReminderLaunchAction.OPEN_SCANNER,
    )
    val baseModifier = if (fullWidth) {
        GlanceModifier.fillMaxWidth()
    } else {
        GlanceModifier
    }
    Row(
        modifier = baseModifier
            .height(36.dp)
            .background(palette.ctaContainer)
            .cornerRadius(14.dp)
            .clickable(actionStartActivity(scanIntent))
            .padding(horizontal = 14.dp),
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
            .size(34.dp)
            .cornerRadius(17.dp)
            .clickable(actionRunCallback<RefreshWidgetAction>()),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(R.drawable.ic_widget_refresh),
            contentDescription = context.getString(R.string.widget_action_refresh_cd),
            colorFilter = ColorFilter.tint(palette.onSurfaceVariant),
            modifier = GlanceModifier.size(17.dp),
        )
    }
}

private fun buildBudgetCaption(
    context: Context,
    snapshot: WidgetSnapshot,
): String? {
    if (!snapshot.hasProjectedContracts) return null
    val cost = snapshot.projectedNetCostEur ?: return null
    val prepayment = snapshot.projectedPrepaymentTotalEur
    return if (snapshot.hasAnyPrepaymentConfigured && prepayment != null && prepayment > BigDecimal.ZERO) {
        context.getString(
            R.string.widget_cost_vs_prepayment,
            formatWholeEuro(cost),
            formatWholeEuro(prepayment),
        )
    } else {
        context.getString(R.string.widget_cost_only, formatWholeEuro(cost))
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
