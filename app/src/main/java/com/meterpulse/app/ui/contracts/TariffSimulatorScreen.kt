package com.meterpulse.app.ui.contracts

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meterpulse.app.R
import com.meterpulse.app.domain.math.TariffSimulationResult
import com.meterpulse.app.domain.math.UsageSummaryLanguage
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.TariffPeriod
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.common.activeLocale
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.components.MediumSemanticBadge
import com.meterpulse.app.ui.components.MeterPulseCard
import com.meterpulse.app.ui.theme.MeterPulseSwitchDefaults
import com.meterpulse.app.ui.theme.MeterPulseThemeTokens
import com.meterpulse.app.ui.theme.withTabularNumerals
import java.math.BigDecimal
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TariffSimulatorScreen(
    onBack: () -> Unit,
    viewModel: TariffSimulatorViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun copyUsageSummary() {
        val language = if (resources.activeLocale().language.equals("de", ignoreCase = true)) {
            UsageSummaryLanguage.DE
        } else {
            UsageSummaryLanguage.EN
        }
        val summary = viewModel.buildUsageSummaryText(language) ?: return
        val label = resources.getString(R.string.simulator_copy_summary_label)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, summary))
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                resources.getString(R.string.simulator_copy_summary_snackbar),
            )
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.simulator_screen_title),
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        uiState.contract?.let { contract ->
                            Text(
                                text = "${contract.providerName} · ${contract.tariffName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.simulator_back_cd),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
    ) { innerPadding ->
        val meterType = uiState.meterType
        val activePeriod = uiState.activePeriod
        val baseline = uiState.baseline

        if (!uiState.isLoading && (meterType == null || activePeriod == null || baseline == null)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp),
            ) {
                MeterPulseCard {
                    Text(
                        text = stringResource(R.string.simulator_unavailable_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.simulator_unavailable_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            return@Scaffold
        }

        if (meterType == null || activePeriod == null || baseline == null) {
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Live Comparison Result Card (at top so edits immediately show savings/extra cost)
            SimulationResultCard(
                result = uiState.result,
                prepaymentMonthsPerYear = uiState.contract?.prepaymentMonthsPerYear ?: 12,
            )

            // 2. Consumption Basis Card (real 12m, extrapolated, or manual fallback when < 2 readings)
            MeterPulseCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        MediumSemanticBadge(
                            medium = meterType.primaryMedium,
                            labelOverride = uiState.meterName ?: stringResource(meterType.labelRes()),
                        )
                        Text(
                            text = stringResource(R.string.simulator_consumption_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (uiState.draft.isConsumptionOverridden && baseline.hasHistoricalData) {
                        TextButton(
                            onClick = viewModel::resetConsumptionToBaseline,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.simulator_reset_consumption),
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        }
                    }
                }

                val basisNote = when {
                    !baseline.hasHistoricalData -> stringResource(R.string.simulator_basis_no_history)
                    uiState.draft.isConsumptionOverridden -> stringResource(R.string.simulator_basis_manual_override)
                    baseline.isExtrapolated -> stringResource(R.string.simulator_basis_extrapolated, baseline.coveredDays)
                    else -> stringResource(R.string.simulator_basis_real_12m)
                }
                Text(
                    text = basisNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                val roles = meterType.defaultRegisterRoles
                roles.forEach { role ->
                    val roleLabel = if (roles.size > 1) {
                        "${stringResource(role.labelRes())} (${role.unit.symbol}/a)"
                    } else {
                        stringResource(R.string.simulator_annual_consumption_label, role.unit.symbol)
                    }
                    val actualHint = if (baseline.hasHistoricalData) {
                        baseline.annualConsumptionByRole[role]?.let {
                            stringResource(
                                R.string.simulator_current_ref,
                                GermanNumberFormat.formatReading(it, role.unit, maxFractionDigits = 1),
                            )
                        }
                    } else {
                        null
                    }
                    SimulatorDecimalField(
                        label = roleLabel,
                        value = uiState.draft.consumptionTexts[role].orEmpty(),
                        supportingText = actualHint,
                        onValueChange = { viewModel.updateConsumptionText(role, it) },
                    )
                }

                if (meterType == MeterType.GAS && uiState.result?.gasThermalKwh != null) {
                    val zText = activePeriod.gasZFactor?.let { GermanNumberFormat.formatInputDecimal(it) } ?: "–"
                    val hsText = activePeriod.gasCalorificValueHs?.let { GermanNumberFormat.formatInputDecimal(it) } ?: "–"
                    Text(
                        text = stringResource(
                            R.string.simulator_gas_conversion_note,
                            GermanNumberFormat.formatReading(uiState.result!!.gasThermalKwh!!, maxFractionDigits = 0),
                            zText,
                            hsText,
                        ),
                        style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                )

                // Optional 5-digit postal code (local DataStore only) + 1-tap privacy-safe usage summary copy
                OutlinedTextField(
                    value = uiState.postalCode,
                    onValueChange = viewModel::updatePostalCode,
                    label = { Text(stringResource(R.string.simulator_postal_code_label)) },
                    supportingText = {
                        Text(
                            text = stringResource(R.string.simulator_postal_code_hint),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                    trailingIcon = if (uiState.postalCode.isNotEmpty()) {
                        {
                            IconButton(
                                onClick = { viewModel.updatePostalCode("") },
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.common_close),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = MaterialTheme.typography.bodyLarge.withTabularNumerals(),
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedButton(
                    onClick = ::copyUsageSummary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.simulator_copy_summary_action),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }

            // 3. Alternative Tariff Input Card (tailored to meter medium)
            AlternativeTariffInputsCard(
                meterType = meterType,
                activePeriod = activePeriod,
                draft = uiState.draft,
                viewModel = viewModel,
            )

            // Read-only disclaimer
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.simulator_readonly_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

internal enum class SimulatorSavingsTone {
    SAVINGS,
    NEUTRAL,
    EXTRA_COST,
}

internal fun classifySimulatorSavingsTone(savingsEur: BigDecimal): SimulatorSavingsTone = when {
    savingsEur > BigDecimal.ZERO -> SimulatorSavingsTone.SAVINGS
    savingsEur < BigDecimal.ZERO -> SimulatorSavingsTone.EXTRA_COST
    else -> SimulatorSavingsTone.NEUTRAL
}

@Composable
private fun SimulationResultCard(
    result: TariffSimulationResult?,
    prepaymentMonthsPerYear: Int,
) {
    val semantic = MeterPulseThemeTokens.semanticColors

    MeterPulseCard {
        Text(
            text = stringResource(R.string.simulator_result_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )

        if (result == null) {
            Text(
                text = stringResource(R.string.simulator_result_incomplete),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@MeterPulseCard
        }

        val year1Tone = classifySimulatorSavingsTone(result.year1SavingsEur)
        val bannerAccent = when (year1Tone) {
            SimulatorSavingsTone.SAVINGS -> semantic.balanceCredit
            SimulatorSavingsTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
            SimulatorSavingsTone.EXTRA_COST -> semantic.balanceDeficit
        }
        val bannerContainer = when (year1Tone) {
            SimulatorSavingsTone.SAVINGS -> semantic.balanceCreditContainer
            SimulatorSavingsTone.NEUTRAL -> MaterialTheme.colorScheme.surfaceContainer
            SimulatorSavingsTone.EXTRA_COST -> semantic.balanceDeficitContainer
        }
        val bannerIcon = when (year1Tone) {
            SimulatorSavingsTone.SAVINGS -> Icons.AutoMirrored.Rounded.TrendingDown
            SimulatorSavingsTone.NEUTRAL -> Icons.AutoMirrored.Rounded.TrendingFlat
            SimulatorSavingsTone.EXTRA_COST -> Icons.AutoMirrored.Rounded.TrendingUp
        }

        val primaryLabel = when {
            year1Tone == SimulatorSavingsTone.NEUTRAL -> stringResource(R.string.simulator_no_difference_label)
            result.hasSwitchingBonus && year1Tone == SimulatorSavingsTone.SAVINGS ->
                stringResource(R.string.simulator_savings_year1_label)
            result.hasSwitchingBonus && year1Tone == SimulatorSavingsTone.EXTRA_COST ->
                stringResource(R.string.simulator_extra_year1_label)
            year1Tone == SimulatorSavingsTone.SAVINGS -> stringResource(R.string.simulator_savings_annual_label)
            else -> stringResource(R.string.simulator_extra_annual_label)
        }
        val primaryAmount = GermanNumberFormat.formatCurrency(result.year1SavingsEur.abs())
        val primaryPct = result.year1SavingsPercent?.let { pct ->
            val sign = if (pct > BigDecimal.ZERO) "−" else if (pct < BigDecimal.ZERO) "+" else ""
            " ($sign${GermanNumberFormat.formatInputDecimal(pct.abs())} %)"
        }.orEmpty()

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = bannerContainer,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = bannerIcon,
                    contentDescription = null,
                    tint = bannerAccent,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = primaryLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = bannerAccent,
                    )
                    Text(
                        text = "$primaryAmount / ${stringResource(R.string.simulator_per_year_short)}$primaryPct",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                        ).withTabularNumerals(),
                        color = bannerAccent,
                    )
                }
            }
        }

        // Side-by-side comparison: Current contract (ongoing) vs Alternative tariff (Year 1)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ComparisonColumnTile(
                title = stringResource(R.string.simulator_col_current),
                annualEur = result.currentAnnualNetCostEur,
                monthlyEur = result.currentEffectiveMonthlyEur,
                monthsPerYear = prepaymentMonthsPerYear,
                modifier = Modifier.weight(1f),
            )
            ComparisonColumnTile(
                title = if (result.hasSwitchingBonus) {
                    stringResource(R.string.simulator_col_alternative_year1)
                } else {
                    stringResource(R.string.simulator_col_alternative)
                },
                annualEur = result.alternativeYear1AnnualNetCostEur,
                monthlyEur = result.alternativeYear1MonthlyEur,
                monthsPerYear = prepaymentMonthsPerYear,
                modifier = Modifier.weight(1f),
            )
        }

        // Fair Year 2+ ongoing comparison whenever a one-time switching bonus is configured
        if (result.hasSwitchingBonus) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val year2Tone = classifySimulatorSavingsTone(result.year2PlusSavingsEur)
            val year2Color = when (year2Tone) {
                SimulatorSavingsTone.SAVINGS -> semantic.balanceCredit
                SimulatorSavingsTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
                SimulatorSavingsTone.EXTRA_COST -> semantic.balanceDeficit
            }
            val year2DeltaLabel = when (year2Tone) {
                SimulatorSavingsTone.SAVINGS -> stringResource(
                    R.string.simulator_year2_savings_compact,
                    GermanNumberFormat.formatCurrency(result.year2PlusSavingsEur.abs()),
                )
                SimulatorSavingsTone.NEUTRAL -> GermanNumberFormat.formatCurrency(BigDecimal.ZERO)
                SimulatorSavingsTone.EXTRA_COST -> stringResource(
                    R.string.simulator_year2_extra_compact,
                    GermanNumberFormat.formatCurrency(result.year2PlusSavingsEur.abs()),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = stringResource(R.string.simulator_year2_heading),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(
                            R.string.simulator_year2_cost_line,
                            GermanNumberFormat.formatCurrency(result.alternativeYear2PlusAnnualNetCostEur),
                            GermanNumberFormat.formatCurrency(result.alternativeYear2PlusMonthlyEur),
                        ),
                        style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = year2DeltaLabel,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                    ).withTabularNumerals(),
                    color = year2Color,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun ComparisonColumnTile(
    title: String,
    annualEur: BigDecimal,
    monthlyEur: BigDecimal,
    monthsPerYear: Int,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = GermanNumberFormat.formatCurrency(annualEur),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                ).withTabularNumerals(),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = stringResource(
                    R.string.simulator_monthly_equiv,
                    GermanNumberFormat.formatCurrency(monthlyEur),
                    monthsPerYear,
                ),
                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AlternativeTariffInputsCard(
    meterType: MeterType,
    activePeriod: TariffPeriod,
    draft: SimulatorDraftState,
    viewModel: TariffSimulatorViewModel,
) {
    MeterPulseCard {
        Text(
            text = stringResource(R.string.simulator_alternative_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )

        SimulatorDecimalField(
            label = stringResource(R.string.simulator_base_price_label),
            value = draft.basePriceText,
            supportingText = stringResource(
                R.string.simulator_current_ref,
                GermanNumberFormat.formatCurrency(activePeriod.basePriceEurPerMonth),
            ),
            onValueChange = viewModel::updateBasePrice,
        )

        when (meterType) {
            MeterType.ELECTRICITY_SINGLE,
            MeterType.HEAT_KWH,
            MeterType.GAS -> {
                SimulatorDecimalField(
                    label = stringResource(R.string.simulator_work_price_ct_label),
                    value = draft.workPriceText,
                    supportingText = activePeriod.workPriceCtPerKwh?.let {
                        stringResource(R.string.simulator_current_ref, GermanNumberFormat.formatCtPerKwh(it))
                    },
                    onValueChange = viewModel::updateWorkPrice,
                )
            }

            MeterType.ELECTRICITY_DUAL_HT_NT -> {
                SimulatorDecimalField(
                    label = stringResource(R.string.simulator_work_price_ht_label),
                    value = draft.workPriceHtText,
                    supportingText = activePeriod.workPriceHtCtPerKwh?.let {
                        stringResource(R.string.simulator_current_ref, GermanNumberFormat.formatCtPerKwh(it))
                    },
                    onValueChange = viewModel::updateWorkPriceHt,
                )
                SimulatorDecimalField(
                    label = stringResource(R.string.simulator_work_price_nt_label),
                    value = draft.workPriceNtText,
                    supportingText = activePeriod.workPriceNtCtPerKwh?.let {
                        stringResource(R.string.simulator_current_ref, GermanNumberFormat.formatCtPerKwh(it))
                    },
                    onValueChange = viewModel::updateWorkPriceNt,
                )
            }

            MeterType.ELECTRICITY_BIDIRECTIONAL_PV -> {
                SimulatorDecimalField(
                    label = stringResource(R.string.simulator_work_price_ct_label),
                    value = draft.workPriceText,
                    supportingText = activePeriod.workPriceCtPerKwh?.let {
                        stringResource(R.string.simulator_current_ref, GermanNumberFormat.formatCtPerKwh(it))
                    },
                    onValueChange = viewModel::updateWorkPrice,
                )
                SimulatorDecimalField(
                    label = stringResource(R.string.simulator_feed_in_ct_label),
                    value = draft.feedInTariffText,
                    supportingText = activePeriod.feedInTariffCtPerKwh?.let {
                        stringResource(R.string.simulator_current_ref, GermanNumberFormat.formatCtPerKwh(it))
                    },
                    onValueChange = viewModel::updateFeedInTariff,
                )
            }

            MeterType.PV_FEED_IN_ONLY -> {
                SimulatorDecimalField(
                    label = stringResource(R.string.simulator_feed_in_ct_label),
                    value = draft.feedInTariffText,
                    supportingText = activePeriod.feedInTariffCtPerKwh?.let {
                        stringResource(R.string.simulator_current_ref, GermanNumberFormat.formatCtPerKwh(it))
                    },
                    onValueChange = viewModel::updateFeedInTariff,
                )
            }

            MeterType.BALCONY_SOLAR -> Unit

            MeterType.WATER_COLD,
            MeterType.WATER_HOT,
            MeterType.WATER_GARDEN -> {
                SimulatorDecimalField(
                    label = stringResource(R.string.simulator_water_price_label),
                    value = draft.waterPriceText,
                    supportingText = activePeriod.waterPriceEurPerM3?.let {
                        stringResource(R.string.simulator_current_ref, GermanNumberFormat.formatEurPerM3(it))
                    },
                    onValueChange = viewModel::updateWaterPrice,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.simulator_exclude_wastewater_label),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = draft.excludeWastewater,
                        onCheckedChange = viewModel::updateExcludeWastewater,
                        colors = MeterPulseSwitchDefaults.colors(),
                    )
                }
                if (!draft.excludeWastewater) {
                    SimulatorDecimalField(
                        label = stringResource(R.string.simulator_wastewater_price_label),
                        value = draft.wastewaterPriceText,
                        supportingText = activePeriod.wastewaterPriceEurPerM3?.let {
                            stringResource(R.string.simulator_current_ref, GermanNumberFormat.formatEurPerM3(it))
                        },
                        onValueChange = viewModel::updateWastewaterPrice,
                    )
                }
            }
        }

        SimulatorDecimalField(
            label = stringResource(R.string.simulator_bonus_label),
            value = draft.switchingBonusText,
            supportingText = stringResource(R.string.simulator_bonus_hint),
            onValueChange = viewModel::updateSwitchingBonus,
        )
    }
}

@Composable
private fun SimulatorDecimalField(
    label: String,
    value: String,
    supportingText: String?,
    onValueChange: (String) -> Unit,
) {
    val isInvalid = value.isNotBlank() && GermanNumberFormat.parseDecimal(value) == null

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        isError = isInvalid,
        supportingText = {
            if (isInvalid) {
                Text(stringResource(R.string.simulator_invalid_number))
            } else if (supportingText != null) {
                Text(supportingText, style = MaterialTheme.typography.labelSmall.withTabularNumerals())
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        textStyle = MaterialTheme.typography.bodyLarge.withTabularNumerals(),
        modifier = Modifier.fillMaxWidth(),
    )
}
