package com.meterpulse.app.ui.contracts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.meterpulse.app.R
import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.TariffPeriod
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.components.DateSelectorField
import com.meterpulse.app.ui.components.MediumSemanticBadge
import com.meterpulse.app.ui.components.MeterPulseCard
import com.meterpulse.app.ui.theme.MeterPulseThemeTokens
import com.meterpulse.app.ui.theme.withTabularNumerals
import java.math.BigDecimal

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ContractsScreen(
    uiState: ContractsUiState,
    onCreateContract: (supplyPointId: Long?) -> Unit,
    onEditContract: (Contract) -> Unit,
    onDeleteContract: (Contract) -> Unit,
    onAddTariffPeriod: (Contract, MeterType) -> Unit,
    onEditTariffPeriod: (Contract, TariffPeriod, MeterType) -> Unit,
    onDeleteTariffPeriod: (TariffPeriod) -> Unit,
    onToggleArchivedExpanded: () -> Unit,
    onNavigateToOverview: () -> Unit,
    onOpenProviderReport: () -> Unit = {},
    onCompareTariff: (contractId: Long) -> Unit = {},
) {
    if (!uiState.isLoading && uiState.groups.isEmpty() && uiState.archivedGroups.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MeterPulseCard {
                Text(
                    text = stringResource(R.string.contracts_empty_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.contracts_empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(
                    onClick = onNavigateToOverview,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text(stringResource(R.string.contracts_empty_cta))
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 8.dp,
            bottom = 96.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (uiState.groups.isNotEmpty()) {
            item(key = "provider_report_entry") {
                MeterPulseCard(onClick = onOpenProviderReport) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Checklist,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.report_entry_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.report_entry_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = stringResource(R.string.report_entry_open_cd),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        items(
            items = uiState.groups,
            key = { it.supplyPointId },
        ) { group ->
            SupplyPointContractsSection(
                group = group,
                onCreateContract = { onCreateContract(group.supplyPointId) },
                onEditContract = onEditContract,
                onDeleteContract = onDeleteContract,
                onAddTariffPeriod = { contract ->
                    onAddTariffPeriod(contract, group.primaryMeter.meter.meterType)
                },
                onEditTariffPeriod = { contract, period ->
                    onEditTariffPeriod(contract, period, group.primaryMeter.meter.meterType)
                },
                onDeleteTariffPeriod = onDeleteTariffPeriod,
                onCompareTariff = onCompareTariff,
            )
        }

        if (uiState.archivedGroups.isNotEmpty()) {
            item(key = "archived_contracts_section") {
                MeterPulseCard(onClick = onToggleArchivedExpanded) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.contracts_archived_header,
                                    uiState.archivedGroups.size,
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.contracts_archived_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = if (uiState.archivedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = stringResource(
                                if (uiState.archivedExpanded) R.string.contracts_archived_collapse_cd else R.string.contracts_archived_expand_cd,
                            ),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (uiState.archivedExpanded) {
                items(
                    items = uiState.archivedGroups,
                    key = { "archived_${it.supplyPointId}" },
                ) { group ->
                    SupplyPointContractsSection(
                        group = group,
                        isArchived = true,
                        onCreateContract = { onCreateContract(group.supplyPointId) },
                        onEditContract = onEditContract,
                        onDeleteContract = onDeleteContract,
                        onAddTariffPeriod = { contract ->
                            onAddTariffPeriod(contract, group.primaryMeter.meter.meterType)
                        },
                        onEditTariffPeriod = { contract, period ->
                            onEditTariffPeriod(contract, period, group.primaryMeter.meter.meterType)
                        },
                        onDeleteTariffPeriod = onDeleteTariffPeriod,
                    )
                }
            }
        }
    }
}

@Composable
private fun SupplyPointContractsSection(
    group: SupplyPointContractGroup,
    isArchived: Boolean = false,
    onCreateContract: () -> Unit,
    onEditContract: (Contract) -> Unit,
    onDeleteContract: (Contract) -> Unit,
    onAddTariffPeriod: (Contract) -> Unit,
    onEditTariffPeriod: (Contract, TariffPeriod) -> Unit,
    onDeleteTariffPeriod: (TariffPeriod) -> Unit,
    onCompareTariff: (contractId: Long) -> Unit = {},
) {
    val meter = group.primaryMeter.meter
    val semantic = MeterPulseThemeTokens.semanticColors

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Supply Point Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MediumSemanticBadge(
                        medium = meter.meterType.primaryMedium,
                        labelOverride = stringResource(meter.meterType.labelRes()),
                    )
                    if (isArchived) {
                        MetaChip(text = stringResource(R.string.meter_detail_archived_badge))
                    }
                }
                Text(
                    text = meter.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (group.hasOverlapIssue) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = semantic.balanceDeficitContainer,
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = stringResource(R.string.plausibility_severity_warning),
                        tint = semantic.balanceDeficit,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.contracts_overlap_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        if (group.contracts.isEmpty()) {
            MeterPulseCard {
                Text(
                    text = stringResource(R.string.contracts_none_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.contracts_none_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(
                    onClick = onCreateContract,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(stringResource(R.string.contracts_create_action))
                }
            }
        } else {
            group.contracts.forEach { cwp ->
                ContractCard(
                    contractWithPeriods = cwp,
                    meterType = meter.meterType,
                    onEditContract = { onEditContract(cwp.contract) },
                    onDeleteContract = { onDeleteContract(cwp.contract) },
                    onAddTariffPeriod = { onAddTariffPeriod(cwp.contract) },
                    onEditTariffPeriod = { period -> onEditTariffPeriod(cwp.contract, period) },
                    onDeleteTariffPeriod = onDeleteTariffPeriod,
                    onCompareTariff = { onCompareTariff(cwp.contract.id) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContractCard(
    contractWithPeriods: ContractWithPeriods,
    meterType: MeterType,
    onEditContract: () -> Unit,
    onDeleteContract: () -> Unit,
    onAddTariffPeriod: () -> Unit,
    onEditTariffPeriod: (TariffPeriod) -> Unit,
    onDeleteTariffPeriod: (TariffPeriod) -> Unit,
    onCompareTariff: () -> Unit = {},
) {
    val contract = contractWithPeriods.contract
    val sortedPeriods = contractWithPeriods.tariffPeriods.sortedByDescending { it.validFrom }

    MeterPulseCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = contract.providerName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = contract.tariffName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onEditContract,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.contracts_edit_cd))
                }
                IconButton(
                    onClick = onDeleteContract,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.contracts_delete_cd),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MetaChip(
                text = stringResource(
                    R.string.contracts_cycle_start_chip,
                    GermanNumberFormat.formatDayMonth(contract.billingCycleStartMonth, contract.billingCycleStartDay),
                ),
            )
            MetaChip(text = stringResource(R.string.contracts_prepayments_year_chip, contract.prepaymentMonthsPerYear))
            if (!contract.isActive) {
                MetaChip(text = stringResource(R.string.contracts_inactive_chip))
            }
            if (!contract.contractNumber.isNullOrBlank()) {
                MetaChip(text = stringResource(R.string.common_nr_prefix, contract.contractNumber))
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        if (sortedPeriods.isEmpty()) {
            Text(
                text = stringResource(R.string.contracts_no_periods),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilledTonalButton(
                onClick = onAddTariffPeriod,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Text(stringResource(R.string.contracts_add_first_period))
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.contracts_periods_header, sortedPeriods.size),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                TextButton(
                    onClick = onAddTariffPeriod,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(stringResource(R.string.contracts_add_period_short))
                }
            }

            sortedPeriods.forEach { period ->
                TariffPeriodRow(
                    period = period,
                    meterType = meterType,
                    onEdit = { onEditTariffPeriod(period) },
                    onDelete = { onDeleteTariffPeriod(period) },
                )
            }

            if (contract.isActive) {
                OutlinedButton(
                    onClick = onCompareTariff,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.CompareArrows,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.contracts_compare_tariff_action),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TariffPeriodRow(
    period: TariffPeriod,
    meterType: MeterType,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val rangeLabel = if (period.validUntil != null) {
                    stringResource(
                        R.string.contracts_period_from_to,
                        GermanNumberFormat.formatDate(period.validFrom),
                        GermanNumberFormat.formatDate(period.validUntil),
                    )
                } else {
                    stringResource(
                        R.string.contracts_period_from_open,
                        GermanNumberFormat.formatDate(period.validFrom),
                    )
                }
                Text(
                    text = rangeLabel,
                    style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = stringResource(R.string.contracts_edit_period_cd),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.contracts_delete_period_cd),
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            val rateTags = mutableListOf<String>()
            when (meterType) {
                MeterType.ELECTRICITY_SINGLE, MeterType.HEAT_KWH -> {
                    period.workPriceCtPerKwh?.let {
                        rateTags.add(stringResource(R.string.contracts_tag_work, GermanNumberFormat.formatCtPerKwh(it)))
                    }
                }
                MeterType.ELECTRICITY_DUAL_HT_NT -> {
                    period.workPriceHtCtPerKwh?.let {
                        rateTags.add(stringResource(R.string.contracts_tag_ht, GermanNumberFormat.formatCtPerKwh(it)))
                    }
                    period.workPriceNtCtPerKwh?.let {
                        rateTags.add(stringResource(R.string.contracts_tag_nt, GermanNumberFormat.formatCtPerKwh(it)))
                    }
                }
                MeterType.ELECTRICITY_BIDIRECTIONAL_PV -> {
                    period.workPriceCtPerKwh?.let {
                        rateTags.add(stringResource(R.string.contracts_tag_import, GermanNumberFormat.formatCtPerKwh(it)))
                    }
                    period.feedInTariffCtPerKwh?.let {
                        rateTags.add(stringResource(R.string.contracts_tag_feed_in, GermanNumberFormat.formatCtPerKwh(it)))
                    }
                }
                MeterType.PV_FEED_IN_ONLY -> {
                    period.feedInTariffCtPerKwh?.let {
                        rateTags.add(stringResource(R.string.contracts_tag_feed_in, GermanNumberFormat.formatCtPerKwh(it)))
                    }
                }
                MeterType.GAS -> {
                    period.workPriceCtPerKwh?.let {
                        rateTags.add(stringResource(R.string.contracts_tag_work, GermanNumberFormat.formatCtPerKwh(it)))
                    }
                    if (period.gasZFactor != null && period.gasCalorificValueHs != null) {
                        rateTags.add(
                            "z=${GermanNumberFormat.formatInputDecimal(period.gasZFactor)} · Hs=${GermanNumberFormat.formatInputDecimal(period.gasCalorificValueHs)}",
                        )
                    }
                }
                MeterType.WATER_COLD,
                MeterType.WATER_HOT,
                MeterType.WATER_GARDEN,
                -> {
                    period.waterPriceEurPerM3?.let {
                        rateTags.add(stringResource(R.string.contracts_tag_water, GermanNumberFormat.formatEurPerM3(it)))
                    }
                    if (period.excludeWastewater || meterType.excludeWastewaterByDefault) {
                        rateTags.add(stringResource(R.string.contracts_tag_no_wastewater))
                    } else {
                        period.wastewaterPriceEurPerM3?.let {
                            rateTags.add(stringResource(R.string.contracts_tag_wastewater, GermanNumberFormat.formatEurPerM3(it)))
                        }
                    }
                }
            }
            rateTags.add(stringResource(R.string.contracts_tag_base, GermanNumberFormat.formatCurrency(period.basePriceEurPerMonth)))
            rateTags.add(stringResource(R.string.contracts_tag_prepayment, GermanNumberFormat.formatCurrency(period.monthlyPrepaymentEur)))
            if (period.annualBonusEur > BigDecimal.ZERO) {
                rateTags.add(stringResource(R.string.contracts_tag_bonus, GermanNumberFormat.formatCurrency(period.annualBonusEur)))
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                rateTags.forEach { tag ->
                    Text(
                        text = tag,
                        style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun MetaChip(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ContractFormSheet(
    form: ContractFormState,
    groups: List<SupplyPointContractGroup>,
    onDismiss: () -> Unit,
    onUpdate: ((ContractFormState) -> ContractFormState) -> Unit,
    onSave: () -> Unit,
) {
    val modalState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = modalState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(
                        if (form.isEditMode) R.string.contract_form_title_edit else R.string.contract_form_title_create,
                    ),
                    style = MaterialTheme.typography.titleLarge,
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_close))
                }
            }

            if (!form.isEditMode && groups.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.contract_form_supply_point), style = MaterialTheme.typography.titleSmall)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        groups.forEach { g ->
                            val selected = g.supplyPointId == form.supplyPointId
                            FilterChip(
                                selected = selected,
                                onClick = { onUpdate { it.copy(supplyPointId = g.supplyPointId) } },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                label = { Text(g.primaryMeter.meter.name) },
                                leadingIcon = if (selected) {
                                    { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = form.providerName,
                onValueChange = { v -> onUpdate { it.copy(providerName = v) } },
                label = { Text(stringResource(R.string.contract_form_provider_label)) },
                placeholder = { Text(stringResource(R.string.contract_form_provider_placeholder)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = form.tariffName,
                onValueChange = { v -> onUpdate { it.copy(tariffName = v) } },
                label = { Text(stringResource(R.string.contract_form_tariff_label)) },
                placeholder = { Text(stringResource(R.string.contract_form_tariff_placeholder)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = form.contractNumber,
                onValueChange = { v -> onUpdate { it.copy(contractNumber = v) } },
                label = { Text(stringResource(R.string.contract_form_number_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Text(stringResource(R.string.contract_form_billing_start_title), style = MaterialTheme.typography.titleSmall)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = form.billingCycleStartDayText,
                    onValueChange = { v -> onUpdate { it.copy(billingCycleStartDayText = v) } },
                    label = { Text(stringResource(R.string.contract_form_day_label)) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.withTabularNumerals(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = form.billingCycleStartMonthText,
                    onValueChange = { v -> onUpdate { it.copy(billingCycleStartMonthText = v) } },
                    label = { Text(stringResource(R.string.contract_form_month_label)) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.withTabularNumerals(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.contract_form_prepayments_title), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(12, 11).forEach { count ->
                        val selected = form.prepaymentMonthsPerYear == count
                        FilterChip(
                            selected = selected,
                            onClick = { onUpdate { it.copy(prepaymentMonthsPerYear = count) } },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            label = { Text(stringResource(R.string.contract_form_prepayments_chip, count)) },
                            leadingIcon = if (selected) {
                                { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else {
                                null
                            },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(R.string.contract_form_active_toggle), style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = form.isActive,
                    onCheckedChange = { checked -> onUpdate { it.copy(isActive = checked) } },
                )
            }

            OutlinedTextField(
                value = form.notes,
                onValueChange = { v -> onUpdate { it.copy(notes = v) } },
                label = { Text(stringResource(R.string.quick_reading_note_label)) },
                maxLines = 3,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            if (form.errorMessage != null) {
                Text(
                    text = form.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Button(
                onClick = onSave,
                enabled = !form.isSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(
                    stringResource(
                        when {
                            form.isSaving -> R.string.common_saving
                            form.isEditMode -> R.string.contract_form_save_edit
                            else -> R.string.contract_form_save_next
                        },
                    ),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TariffPeriodFormSheet(
    form: TariffPeriodFormState,
    onDismiss: () -> Unit,
    onUpdate: ((TariffPeriodFormState) -> TariffPeriodFormState) -> Unit,
    onSave: () -> Unit,
) {
    val modalState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = modalState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(
                            if (form.isEditMode) R.string.tariff_form_title_edit else R.string.tariff_form_title_create,
                        ),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = stringResource(form.meterType.labelRes()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_close))
                }
            }

            DateSelectorField(
                label = stringResource(R.string.tariff_form_valid_from),
                date = form.validFrom,
                onDateSelected = { d -> onUpdate { it.copy(validFrom = d) } },
            )
            DateSelectorField(
                label = stringResource(R.string.tariff_form_valid_until),
                date = form.validUntil,
                placeholder = stringResource(R.string.tariff_form_valid_until_placeholder),
                onDateSelected = { d -> onUpdate { it.copy(validUntil = d) } },
                onClear = { onUpdate { it.copy(validUntil = null) } },
            )

            // Medium-specific tariff rate fields
            when (form.meterType) {
                MeterType.ELECTRICITY_SINGLE -> {
                    DecimalRateField(
                        value = form.workPriceCtPerKwhText,
                        onValueChange = { v -> onUpdate { it.copy(workPriceCtPerKwhText = v) } },
                        label = stringResource(R.string.tariff_form_work_price),
                        placeholder = "31,50",
                        suffix = "ct/kWh",
                    )
                }

                MeterType.ELECTRICITY_DUAL_HT_NT -> {
                    DecimalRateField(
                        value = form.workPriceHtCtPerKwhText,
                        onValueChange = { v -> onUpdate { it.copy(workPriceHtCtPerKwhText = v) } },
                        label = stringResource(R.string.tariff_form_work_ht),
                        placeholder = "34,20",
                        suffix = "ct/kWh",
                    )
                    DecimalRateField(
                        value = form.workPriceNtCtPerKwhText,
                        onValueChange = { v -> onUpdate { it.copy(workPriceNtCtPerKwhText = v) } },
                        label = stringResource(R.string.tariff_form_work_nt),
                        placeholder = "26,80",
                        suffix = "ct/kWh",
                    )
                }

                MeterType.ELECTRICITY_BIDIRECTIONAL_PV -> {
                    DecimalRateField(
                        value = form.workPriceCtPerKwhText,
                        onValueChange = { v -> onUpdate { it.copy(workPriceCtPerKwhText = v) } },
                        label = stringResource(R.string.tariff_form_work_import),
                        placeholder = "31,50",
                        suffix = "ct/kWh",
                    )
                    DecimalRateField(
                        value = form.feedInTariffCtPerKwhText,
                        onValueChange = { v -> onUpdate { it.copy(feedInTariffCtPerKwhText = v) } },
                        label = stringResource(R.string.tariff_form_feed_in_opt),
                        placeholder = "8,03",
                        suffix = "ct/kWh",
                    )
                }

                MeterType.PV_FEED_IN_ONLY -> {
                    DecimalRateField(
                        value = form.feedInTariffCtPerKwhText,
                        onValueChange = { v -> onUpdate { it.copy(feedInTariffCtPerKwhText = v) } },
                        label = stringResource(R.string.tariff_form_feed_in_req),
                        placeholder = "8,03",
                        suffix = "ct/kWh",
                    )
                }

                MeterType.GAS -> {
                    DecimalRateField(
                        value = form.workPriceCtPerKwhText,
                        onValueChange = { v -> onUpdate { it.copy(workPriceCtPerKwhText = v) } },
                        label = stringResource(R.string.tariff_form_gas_work),
                        placeholder = "10,80",
                        suffix = "ct/kWh",
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        DecimalRateField(
                            value = form.gasZFactorText,
                            onValueChange = { v -> onUpdate { it.copy(gasZFactorText = v) } },
                            label = stringResource(R.string.tariff_form_gas_z),
                            placeholder = "0,95",
                            suffix = "",
                            modifier = Modifier.weight(1f),
                        )
                        DecimalRateField(
                            value = form.gasCalorificValueHsText,
                            onValueChange = { v -> onUpdate { it.copy(gasCalorificValueHsText = v) } },
                            label = stringResource(R.string.tariff_form_gas_hs),
                            placeholder = "11,2",
                            suffix = "kWh/m³",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                MeterType.HEAT_KWH -> {
                    DecimalRateField(
                        value = form.workPriceCtPerKwhText,
                        onValueChange = { v -> onUpdate { it.copy(workPriceCtPerKwhText = v) } },
                        label = stringResource(R.string.tariff_heat_work_price_label),
                        placeholder = stringResource(R.string.tariff_heat_work_price_placeholder),
                        suffix = "ct/kWh",
                    )
                }

                MeterType.WATER_COLD,
                MeterType.WATER_HOT,
                MeterType.WATER_GARDEN,
                -> {
                    DecimalRateField(
                        value = form.waterPriceEurPerM3Text,
                        onValueChange = { v -> onUpdate { it.copy(waterPriceEurPerM3Text = v) } },
                        label = stringResource(R.string.tariff_form_water_fresh),
                        placeholder = "2,15",
                        suffix = "€/m³",
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.tariff_form_no_wastewater_title),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (form.meterType == MeterType.WATER_GARDEN) {
                                Text(
                                    text = stringResource(R.string.tariff_form_garden_default),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Switch(
                            checked = form.excludeWastewater,
                            onCheckedChange = { checked -> onUpdate { it.copy(excludeWastewater = checked) } },
                        )
                    }
                    if (!form.excludeWastewater) {
                        DecimalRateField(
                            value = form.wastewaterPriceEurPerM3Text,
                            onValueChange = { v -> onUpdate { it.copy(wastewaterPriceEurPerM3Text = v) } },
                            label = stringResource(R.string.tariff_form_wastewater),
                            placeholder = "2,85",
                            suffix = "€/m³",
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            DecimalRateField(
                value = form.basePriceEurPerMonthText,
                onValueChange = { v -> onUpdate { it.copy(basePriceEurPerMonthText = v) } },
                label = stringResource(R.string.tariff_form_base_price),
                placeholder = "14,90",
                suffix = "€/Mo",
            )
            DecimalRateField(
                value = form.monthlyPrepaymentEurText,
                onValueChange = { v -> onUpdate { it.copy(monthlyPrepaymentEurText = v) } },
                label = stringResource(R.string.tariff_form_prepayment),
                placeholder = "95,00",
                suffix = "€/Mo",
            )
            DecimalRateField(
                value = form.annualBonusEurText,
                onValueChange = { v -> onUpdate { it.copy(annualBonusEurText = v) } },
                label = stringResource(R.string.tariff_form_bonus),
                placeholder = "100,00",
                suffix = "€",
            )

            if (form.errorMessage != null) {
                Text(
                    text = form.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Button(
                onClick = onSave,
                enabled = !form.isSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(
                    stringResource(
                        if (form.isSaving) R.string.common_saving else R.string.tariff_form_save,
                    ),
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
private fun DecimalRateField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    suffix: String,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        suffix = if (suffix.isNotEmpty()) {
            { Text(suffix) }
        } else {
            null
        },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.withTabularNumerals(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Decimal,
            imeAction = ImeAction.Next,
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
fun ContractsDialogs(
    uiState: ContractsUiState,
    onDismissContractForm: () -> Unit,
    onUpdateContractForm: ((ContractFormState) -> ContractFormState) -> Unit,
    onSaveContract: () -> Unit,
    onDismissTariffForm: () -> Unit,
    onUpdateTariffForm: ((TariffPeriodFormState) -> TariffPeriodFormState) -> Unit,
    onSaveTariffPeriod: () -> Unit,
    onDismissDeleteContract: () -> Unit,
    onConfirmDeleteContract: () -> Unit,
    onDismissDeletePeriod: () -> Unit,
    onConfirmDeletePeriod: () -> Unit,
) {
    uiState.contractForm?.let { form ->
        ContractFormSheet(
            form = form,
            groups = uiState.groups,
            onDismiss = onDismissContractForm,
            onUpdate = onUpdateContractForm,
            onSave = onSaveContract,
        )
    }

    uiState.tariffPeriodForm?.let { form ->
        TariffPeriodFormSheet(
            form = form,
            onDismiss = onDismissTariffForm,
            onUpdate = onUpdateTariffForm,
            onSave = onSaveTariffPeriod,
        )
    }

    uiState.pendingDeleteContract?.let { target ->
        AlertDialog(
            onDismissRequest = onDismissDeleteContract,
            title = { Text(stringResource(R.string.contracts_delete_dialog_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.contracts_delete_dialog_body,
                        target.providerName,
                        target.tariffName,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = onConfirmDeleteContract) {
                    Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDeleteContract) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    uiState.pendingDeletePeriod?.let { target ->
        AlertDialog(
            onDismissRequest = onDismissDeletePeriod,
            title = { Text(stringResource(R.string.tariff_delete_dialog_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.tariff_delete_dialog_body,
                        GermanNumberFormat.formatDate(target.validFrom),
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = onConfirmDeletePeriod) {
                    Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDeletePeriod) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}
