package com.meterpulse.app.ui.contracts

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meterpulse.app.R
import com.meterpulse.app.data.ocr.MlKitContractDocumentScanner
import com.meterpulse.app.domain.billing.BillCheckCostBreakdown
import com.meterpulse.app.domain.billing.BillCheckDimensionVerdict
import com.meterpulse.app.domain.billing.BillCheckFinding
import com.meterpulse.app.domain.billing.BillCheckFindingSeverity
import com.meterpulse.app.domain.billing.BillCheckPeriodPresetKind
import com.meterpulse.app.domain.billing.BillCheckResult
import com.meterpulse.app.domain.billing.BillCheckVerdict
import com.meterpulse.app.domain.billing.BillMetricComparison
import com.meterpulse.app.domain.math.CostCalculationStatus
import com.meterpulse.app.domain.math.UsageSummaryLanguage
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.ocr.ExtractedBillField
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.common.activeLocale
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.components.DateSelectorField
import com.meterpulse.app.ui.components.MediumSemanticBadge
import com.meterpulse.app.ui.components.MeterPulseCard
import com.meterpulse.app.ui.theme.MeterPulseThemeTokens
import com.meterpulse.app.ui.theme.withTabularNumerals
import java.math.BigDecimal
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BillCheckScreen(
    onBack: () -> Unit,
    viewModel: BillCheckViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val focusManager = LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val consumptionFocusRequester = remember { FocusRequester() }
    val htFocusRequester = remember { FocusRequester() }
    val ntFocusRequester = remember { FocusRequester() }
    val grossCostFocusRequester = remember { FocusRequester() }
    val prepaymentsFocusRequester = remember { FocusRequester() }

    var showScanSourceDialog by remember { mutableStateOf(false) }
    var pendingCameraPath by remember { mutableStateOf<String?>(null) }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.scanDocumentUriForBill(uri.toString())
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { captured ->
        val filePath = pendingCameraPath
        pendingCameraPath = null
        if (captured && filePath != null) {
            viewModel.scanCameraFileForBill(filePath)
        } else {
            viewModel.clearEphemeralCameraScanCache()
        }
    }

    fun launchDocumentPicker() {
        openDocumentLauncher.launch(arrayOf("application/pdf", "image/*"))
    }

    fun launchCameraScan() {
        viewModel.clearEphemeralCameraScanCache()
        val tempFile = MlKitContractDocumentScanner.prepareEphemeralCameraFile(context)
        val tempUri = runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                tempFile,
            )
        }.getOrNull()
        if (tempUri == null) {
            viewModel.clearEphemeralCameraScanCache()
            return
        }
        pendingCameraPath = tempFile.absolutePath
        runCatching {
            takePictureLauncher.launch(tempUri)
        }.onFailure {
            pendingCameraPath = null
            viewModel.clearEphemeralCameraScanCache()
        }
    }

    fun copyCheckReport() {
        val language = if (resources.activeLocale().language.equals("de", ignoreCase = true)) {
            UsageSummaryLanguage.DE
        } else {
            UsageSummaryLanguage.EN
        }
        val report = viewModel.buildCheckReportText(language) ?: return
        val label = resources.getString(R.string.bill_check_copy_report_label)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, report))
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                resources.getString(R.string.bill_check_copy_report_snackbar),
            )
        }
    }

    if (showScanSourceDialog) {
        DocumentScanSourceDialog(
            onDismiss = { showScanSourceDialog = false },
            onPickFile = {
                showScanSourceDialog = false
                launchDocumentPicker()
            },
            onTakePhoto = {
                showScanSourceDialog = false
                launchCameraScan()
            },
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.bill_check_screen_title),
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        uiState.contract?.let { contract ->
                            val subtitle = if (uiState.isExpiredContract) {
                                "${contract.providerName} · ${contract.tariffName} · ${stringResource(R.string.contracts_ended_chip)}"
                            } else {
                                "${contract.providerName} · ${contract.tariffName}"
                            }
                            Text(
                                text = subtitle,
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
                            contentDescription = stringResource(R.string.bill_check_back_cd),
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
        if (!uiState.isLoading && (uiState.contract == null || meterType == null || uiState.isExcludedBalconySolar)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp),
            ) {
                MeterPulseCard {
                    Text(
                        text = stringResource(R.string.bill_check_unavailable_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.bill_check_unavailable_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            return@Scaffold
        }

        if (meterType == null) {
            return@Scaffold
        }

        val draft = uiState.draft

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Period & On-Device Bill Scan Card
            MeterPulseCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MediumSemanticBadge(
                        medium = meterType.primaryMedium,
                        labelOverride = uiState.meterName ?: stringResource(meterType.labelRes()),
                    )
                    if (uiState.isExpiredContract) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = stringResource(R.string.contracts_ended_chip),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                BillDocumentScanSection(
                    isScanning = draft.isScanningDocument,
                    banner = draft.scanBanner,
                    onRequestScan = { showScanSourceDialog = true },
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))

                Text(
                    text = stringResource(R.string.bill_check_period_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                if (uiState.presets.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        uiState.presets.forEach { preset ->
                            val selected = draft.startDate == preset.range.startInclusive &&
                                draft.endDate == preset.range.endInclusive
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.applyPreset(preset) },
                                label = { Text(stringResource(preset.kind.labelRes())) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DateSelectorField(
                        label = stringResource(R.string.bill_check_period_from),
                        date = draft.startDate,
                        onDateSelected = viewModel::updateStartDate,
                        modifier = Modifier.weight(1f),
                        initialPickerDate = draft.startDate,
                    )
                    DateSelectorField(
                        label = stringResource(R.string.bill_check_period_to),
                        date = draft.endDate,
                        onDateSelected = viewModel::updateEndDate,
                        modifier = Modifier.weight(1f),
                        initialPickerDate = draft.endDate ?: draft.startDate,
                        errorText = if (uiState.hasInvalidDateRange) {
                            stringResource(R.string.bill_check_err_invalid_date_range)
                        } else {
                            null
                        },
                    )
                }
            }

            // 2. Billed Values Input Card
            MeterPulseCard {
                Text(
                    text = stringResource(R.string.bill_check_inputs_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.bill_check_inputs_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // Gas kWh | m³ toggle
                if (meterType == MeterType.GAS) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = draft.consumptionUnit == MeasurementUnit.KWH,
                            onClick = { viewModel.selectConsumptionUnit(MeasurementUnit.KWH) },
                            label = { Text(stringResource(R.string.bill_check_gas_unit_kwh)) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        )
                        FilterChip(
                            selected = draft.consumptionUnit == MeasurementUnit.CUBIC_METER,
                            onClick = { viewModel.selectConsumptionUnit(MeasurementUnit.CUBIC_METER) },
                            label = { Text(stringResource(R.string.bill_check_gas_unit_m3)) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        )
                    }
                }

                // Consumption input(s)
                if (meterType == MeterType.ELECTRICITY_DUAL_HT_NT) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = draft.useHtNtSplit,
                            onClick = { viewModel.selectHtNtMode(true) },
                            label = { Text(stringResource(R.string.bill_check_ht_nt_split_chip)) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        )
                        FilterChip(
                            selected = !draft.useHtNtSplit,
                            onClick = { viewModel.selectHtNtMode(false) },
                            label = { Text(stringResource(R.string.bill_check_ht_nt_total_chip)) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        )
                    }

                    if (draft.useHtNtSplit) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            BillDecimalField(
                                label = stringResource(R.string.bill_check_field_ht_kwh),
                                value = draft.consumptionHtText,
                                isError = uiState.fieldErrors.consumptionHtInvalid,
                                onValueChange = viewModel::updateConsumptionHtText,
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(htFocusRequester),
                                imeAction = ImeAction.Next,
                                onImeAction = { ntFocusRequester.requestFocus() },
                            )
                            BillDecimalField(
                                label = stringResource(R.string.bill_check_field_nt_kwh),
                                value = draft.consumptionNtText,
                                isError = uiState.fieldErrors.consumptionNtInvalid,
                                onValueChange = viewModel::updateConsumptionNtText,
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(ntFocusRequester),
                                imeAction = ImeAction.Next,
                                onImeAction = { grossCostFocusRequester.requestFocus() },
                            )
                        }
                    } else {
                        BillDecimalField(
                            label = stringResource(R.string.bill_check_field_consumption, MeasurementUnit.KWH.symbol),
                            value = draft.consumptionTotalText,
                            isError = uiState.fieldErrors.consumptionTotalInvalid,
                            onValueChange = viewModel::updateConsumptionTotalText,
                            modifier = Modifier.focusRequester(consumptionFocusRequester),
                            imeAction = ImeAction.Next,
                            onImeAction = { grossCostFocusRequester.requestFocus() },
                        )
                    }
                } else {
                    val unitSymbol = draft.consumptionUnit.symbol
                    val gasHint = if (meterType == MeterType.GAS && !uiState.hasGasConversionFactors && draft.consumptionUnit == MeasurementUnit.KWH) {
                        stringResource(R.string.bill_check_gas_missing_factors_hint)
                    } else {
                        null
                    }
                    BillDecimalField(
                        label = stringResource(R.string.bill_check_field_consumption, unitSymbol),
                        value = draft.consumptionTotalText,
                        isError = uiState.fieldErrors.consumptionTotalInvalid,
                        supportingText = gasHint,
                        onValueChange = viewModel::updateConsumptionTotalText,
                        modifier = Modifier.focusRequester(consumptionFocusRequester),
                        imeAction = ImeAction.Next,
                        onImeAction = { grossCostFocusRequester.requestFocus() },
                    )
                }

                // Gross delivery cost
                val costLabel = if (meterType == MeterType.PV_FEED_IN_ONLY) {
                    stringResource(R.string.bill_check_field_feed_in_payout)
                } else {
                    stringResource(R.string.bill_check_field_gross_cost)
                }
                val costHint = if (meterType == MeterType.PV_FEED_IN_ONLY) {
                    null
                } else {
                    stringResource(R.string.bill_check_field_gross_cost_hint)
                }
                BillDecimalField(
                    label = costLabel,
                    value = draft.grossCostText,
                    isError = uiState.fieldErrors.grossCostInvalid,
                    supportingText = costHint,
                    onValueChange = viewModel::updateGrossCostText,
                    modifier = Modifier.focusRequester(grossCostFocusRequester),
                    imeAction = ImeAction.Next,
                    onImeAction = { prepaymentsFocusRequester.requestFocus() },
                )

                // Paid prepayments
                BillDecimalField(
                    label = stringResource(R.string.bill_check_field_prepayments),
                    value = draft.prepaymentsText,
                    isError = uiState.fieldErrors.prepaymentsInvalid,
                    supportingText = stringResource(R.string.bill_check_field_prepayments_hint),
                    modifier = Modifier.focusRequester(prepaymentsFocusRequester),
                    imeAction = ImeAction.Done,
                    onImeAction = { focusManager.clearFocus() },
                    onValueChange = viewModel::updatePrepaymentsText,
                )

                if (uiState.fieldErrors.hasAny) {
                    Text(
                        text = stringResource(R.string.bill_check_err_invalid_number),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            // 3. Live Evaluation Section
            val result = uiState.result
            if (result != null) {
                BillVerdictBanner(result = result)

                BillComparisonTableCard(result = result)

                BillExpectedBreakdownCard(
                    result = result,
                    expanded = draft.breakdownExpanded,
                    onToggleExpanded = viewModel::toggleBreakdownExpanded,
                )

                if (result.findings.isNotEmpty()) {
                    BillFindingsCard(findings = result.findings)
                }

                FilledTonalButton(
                    onClick = ::copyCheckReport,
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
                        text = stringResource(R.string.bill_check_copy_report_action),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            } else if (!uiState.hasInvalidDateRange && !uiState.fieldErrors.hasAny && !uiState.hasAnyBilledValue) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = stringResource(R.string.bill_check_empty_prompt),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Local-only / informational disclaimer
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.bill_check_disclaimer),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun BillDocumentScanSection(
    isScanning: Boolean,
    banner: BillScanBanner?,
    onRequestScan: () -> Unit,
) {
    val semantic = MeterPulseThemeTokens.semanticColors

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = onRequestScan,
            enabled = !isScanning,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            if (isScanning) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
                Text(
                    text = stringResource(R.string.doc_scan_scanning),
                    modifier = Modifier.padding(start = 10.dp),
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.DocumentScanner,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.bill_check_scan_button),
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }

        if (banner != null) {
            val isSuccess = banner is BillScanBanner.Prefilled
            val isError = banner is BillScanBanner.PasswordProtected ||
                banner is BillScanBanner.TooLarge ||
                banner is BillScanBanner.Unreadable

            val containerColor = when {
                isSuccess -> semantic.balanceCreditContainer
                isError -> semantic.balanceDeficitContainer
                else -> MaterialTheme.colorScheme.surfaceContainer
            }
            val iconTint = when {
                isSuccess -> semantic.balanceCredit
                isError -> semantic.balanceDeficit
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val icon = when {
                isSuccess -> Icons.Rounded.CheckCircle
                isError -> Icons.Rounded.WarningAmber
                else -> Icons.Rounded.Info
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = containerColor,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(18.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        when (banner) {
                            is BillScanBanner.Prefilled -> {
                                val count = banner.detectedFields.size
                                Text(
                                    text = if (count == 1) {
                                        stringResource(R.string.bill_check_scan_detected_one)
                                    } else {
                                        stringResource(R.string.bill_check_scan_detected_many, count)
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = banner.detectedFields.map { stringResource(it.labelRes()) }.joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            BillScanBanner.NoMatch -> Text(
                                text = stringResource(R.string.bill_check_scan_no_match),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )

                            BillScanBanner.PasswordProtected -> Text(
                                text = stringResource(R.string.doc_scan_err_password_protected),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )

                            BillScanBanner.TooLarge -> Text(
                                text = stringResource(R.string.doc_scan_err_too_large),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )

                            BillScanBanner.Unreadable -> Text(
                                text = stringResource(R.string.doc_scan_err_unreadable),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BillDecimalField(
    label: String,
    value: String,
    isError: Boolean,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    imeAction: ImeAction = ImeAction.Next,
    onImeAction: () -> Unit = {},
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        isError = isError,
        supportingText = supportingText?.let { hint ->
            {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        },
        trailingIcon = if (value.isNotEmpty()) {
            {
                IconButton(
                    onClick = { onValueChange("") },
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .focusProperties { canFocus = false },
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
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Decimal,
            imeAction = imeAction,
        ),
        keyboardActions = KeyboardActions(
            onNext = { onImeAction() },
            onDone = { onImeAction() },
        ),
        textStyle = MaterialTheme.typography.bodyLarge.withTabularNumerals(),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun BillVerdictBanner(result: BillCheckResult) {
    val semantic = MeterPulseThemeTokens.semanticColors
    val (container, accent, icon, titleRes, subtitleRes) = when (result.verdict) {
        BillCheckVerdict.MATCH -> VerdictVisual(
            container = semantic.balanceCreditContainer,
            accent = semantic.balanceCredit,
            icon = Icons.Rounded.CheckCircle,
            titleRes = R.string.bill_check_verdict_match_title,
            subtitleRes = R.string.bill_check_verdict_match_subtitle,
        )

        BillCheckVerdict.MINOR_DEVIATION -> VerdictVisual(
            container = semantic.balanceOnTrackContainer,
            accent = semantic.balanceOnTrack,
            icon = Icons.Rounded.WarningAmber,
            titleRes = R.string.bill_check_verdict_minor_title,
            subtitleRes = R.string.bill_check_verdict_minor_subtitle,
        )

        BillCheckVerdict.CHECK_REQUIRED -> VerdictVisual(
            container = semantic.balanceDeficitContainer,
            accent = semantic.balanceDeficit,
            icon = Icons.Rounded.WarningAmber,
            titleRes = R.string.bill_check_verdict_check_title,
            subtitleRes = R.string.bill_check_verdict_check_subtitle,
        )

        BillCheckVerdict.INSUFFICIENT_DATA -> VerdictVisual(
            container = MaterialTheme.colorScheme.surfaceContainer,
            accent = MaterialTheme.colorScheme.onSurfaceVariant,
            icon = Icons.Rounded.Info,
            titleRes = R.string.bill_check_verdict_insufficient_title,
            subtitleRes = R.string.bill_check_verdict_insufficient_subtitle,
        )
    }

    val titleText = stringResource(titleRes)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = container,
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = titleText,
                tint = accent,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(24.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                )
                Text(
                    text = stringResource(subtitleRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val coverageText = if (result.isInterpolated) {
                    stringResource(
                        R.string.bill_check_coverage_interpolated_line,
                        result.coveredDays,
                        result.totalDays,
                    )
                } else {
                    stringResource(
                        R.string.bill_check_coverage_line,
                        result.coveredDays,
                        result.totalDays,
                    )
                }
                Text(
                    text = coverageText,
                    style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private data class VerdictVisual(
    val container: Color,
    val accent: Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val titleRes: Int,
    val subtitleRes: Int,
)

@Composable
private fun BillComparisonTableCard(result: BillCheckResult) {
    MeterPulseCard {
        Text(
            text = stringResource(R.string.bill_check_table_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )

        // Table Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.bill_check_col_metric),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1.1f),
            )
            Text(
                text = stringResource(R.string.bill_check_col_expected),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(0.95f),
            )
            Text(
                text = stringResource(R.string.bill_check_col_billed),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(0.95f),
            )
            Text(
                text = stringResource(R.string.bill_check_col_diff),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(0.95f),
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Consumption row
        val consUnit = result.consumptionUnit
        val maxConsDigits = if (consUnit == MeasurementUnit.CUBIC_METER) 2 else 0
        ComparisonRow(
            label = stringResource(R.string.bill_check_row_consumption, consUnit.symbol),
            expectedText = result.consumption.expected?.let {
                GermanNumberFormat.formatReading(it, maxFractionDigits = maxConsDigits)
            } ?: "–",
            billedText = result.consumption.billed?.let {
                GermanNumberFormat.formatReading(it, maxFractionDigits = maxConsDigits)
            } ?: "–",
            deltaText = result.consumption.delta?.let { formatSignedPlain(it, maxConsDigits) } ?: "–",
            deltaPercentText = result.consumption.deltaPercent?.let { GermanNumberFormat.formatSignedPercent(it) },
            verdict = result.consumption.verdict,
        )

        if (result.meterType == MeterType.ELECTRICITY_DUAL_HT_NT) {
            result.htConsumption?.takeIf { it.expected != null || it.billed != null }?.let { ht ->
                ComparisonRow(
                    label = stringResource(R.string.bill_check_row_ht),
                    expectedText = ht.expected?.let { GermanNumberFormat.formatReading(it, maxFractionDigits = 0) } ?: "–",
                    billedText = ht.billed?.let { GermanNumberFormat.formatReading(it, maxFractionDigits = 0) } ?: "–",
                    deltaText = ht.delta?.let { formatSignedPlain(it, 0) } ?: "–",
                    deltaPercentText = ht.deltaPercent?.let { GermanNumberFormat.formatSignedPercent(it) },
                    verdict = ht.verdict,
                    isSubRow = true,
                )
            }
            result.ntConsumption?.takeIf { it.expected != null || it.billed != null }?.let { nt ->
                ComparisonRow(
                    label = stringResource(R.string.bill_check_row_nt),
                    expectedText = nt.expected?.let { GermanNumberFormat.formatReading(it, maxFractionDigits = 0) } ?: "–",
                    billedText = nt.billed?.let { GermanNumberFormat.formatReading(it, maxFractionDigits = 0) } ?: "–",
                    deltaText = nt.delta?.let { formatSignedPlain(it, 0) } ?: "–",
                    deltaPercentText = nt.deltaPercent?.let { GermanNumberFormat.formatSignedPercent(it) },
                    verdict = nt.verdict,
                    isSubRow = true,
                )
            }
        }

        if (result.meterType == MeterType.GAS && result.expectedGasRawM3 != null && result.expectedGasThermalKwh != null) {
            Text(
                text = stringResource(
                    R.string.bill_check_gas_ref_line,
                    GermanNumberFormat.formatReading(result.expectedGasRawM3, MeasurementUnit.CUBIC_METER, maxFractionDigits = 2),
                    GermanNumberFormat.formatReading(result.expectedGasThermalKwh, MeasurementUnit.KWH, maxFractionDigits = 0),
                ),
                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        // Gross cost row
        val costRowLabel = if (result.meterType == MeterType.PV_FEED_IN_ONLY) {
            stringResource(R.string.bill_check_row_feed_in_payout)
        } else {
            stringResource(R.string.bill_check_row_gross_cost)
        }
        ComparisonRow(
            label = costRowLabel,
            expectedText = result.grossCost.expected?.let { GermanNumberFormat.formatCurrency(it) } ?: "–",
            billedText = result.grossCost.billed?.let { GermanNumberFormat.formatCurrency(it) } ?: "–",
            deltaText = result.grossCost.delta?.let { GermanNumberFormat.formatCurrency(it, signed = true) } ?: "–",
            deltaPercentText = result.grossCost.deltaPercent?.let { GermanNumberFormat.formatSignedPercent(it) },
            verdict = result.grossCost.verdict,
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        // Prepayments row
        ComparisonRow(
            label = stringResource(R.string.bill_check_row_prepayments),
            expectedText = result.prepayments.expected?.let { GermanNumberFormat.formatCurrency(it) } ?: "–",
            billedText = result.prepayments.billed?.let { GermanNumberFormat.formatCurrency(it) } ?: "–",
            deltaText = result.prepayments.delta?.let { GermanNumberFormat.formatCurrency(it, signed = true) } ?: "–",
            deltaPercentText = result.prepayments.deltaPercent?.let { GermanNumberFormat.formatSignedPercent(it) },
            verdict = result.prepayments.verdict,
        )

        // Balance (Saldo) row if either side is computable
        if (result.balance.expected != null || result.balance.billed != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            ComparisonRow(
                label = stringResource(R.string.bill_check_row_balance),
                expectedText = result.balance.expected?.let { GermanNumberFormat.formatCurrency(it, signed = true) } ?: "–",
                billedText = result.balance.billed?.let { GermanNumberFormat.formatCurrency(it, signed = true) } ?: "–",
                deltaText = result.balance.delta?.let { GermanNumberFormat.formatCurrency(it, signed = true) } ?: "–",
                deltaPercentText = null,
                verdict = null,
                boldLabel = true,
            )
            Text(
                text = stringResource(R.string.bill_check_balance_sign_legend),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ComparisonRow(
    label: String,
    expectedText: String,
    billedText: String,
    deltaText: String,
    deltaPercentText: String?,
    verdict: BillCheckDimensionVerdict?,
    isSubRow: Boolean = false,
    boldLabel: Boolean = false,
) {
    val semantic = MeterPulseThemeTokens.semanticColors
    val deltaColor = when (verdict) {
        BillCheckDimensionVerdict.MATCH -> semantic.balanceCredit
        BillCheckDimensionVerdict.MINOR_DEVIATION -> semantic.balanceOnTrack
        BillCheckDimensionVerdict.CHECK_REQUIRED -> semantic.balanceDeficit
        null -> MaterialTheme.colorScheme.onSurface
    }
    val valueStyle = MaterialTheme.typography.bodySmall.withTabularNumerals()
    val labelStyle = if (isSubRow) {
        MaterialTheme.typography.bodySmall
    } else if (boldLabel) {
        MaterialTheme.typography.labelLarge
    } else {
        MaterialTheme.typography.bodyMedium
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            style = labelStyle,
            color = if (isSubRow) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.1f),
        )
        Text(
            text = expectedText,
            style = valueStyle,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.95f),
        )
        Text(
            text = billedText,
            style = valueStyle,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.95f),
        )
        Column(
            modifier = Modifier.weight(0.95f),
            horizontalAlignment = Alignment.End,
        ) {
            Text(
                text = deltaText,
                style = valueStyle,
                fontWeight = if (verdict != null && verdict != BillCheckDimensionVerdict.MATCH) FontWeight.SemiBold else FontWeight.Normal,
                color = deltaColor,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (deltaPercentText != null) {
                Text(
                    text = deltaPercentText,
                    style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                    color = deltaColor.copy(alpha = 0.85f),
                    textAlign = TextAlign.End,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun BillExpectedBreakdownCard(
    result: BillCheckResult,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
) {
    val breakdown = result.breakdown
    MeterPulseCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clickable(onClick = onToggleExpanded),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.bill_check_breakdown_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(
                        R.string.bill_check_breakdown_subtitle,
                        GermanNumberFormat.formatDate(result.range.startInclusive),
                        GermanNumberFormat.formatDate(result.range.endInclusive),
                        result.totalDays,
                    ),
                    style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = stringResource(
                    if (expanded) R.string.bill_check_breakdown_collapse_cd else R.string.bill_check_breakdown_expand_cd,
                ),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (expanded) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            BillBreakdownBody(result = result, breakdown = breakdown)
        }
    }
}

@Composable
private fun BillBreakdownBody(
    result: BillCheckResult,
    breakdown: BillCheckCostBreakdown,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (result.meterType == MeterType.GAS && breakdown.gasRawM3 != null && breakdown.gasThermalKwh != null) {
            val zStr = breakdown.gasZFactor?.let { GermanNumberFormat.formatInputDecimal(it) } ?: "–"
            val hsStr = breakdown.gasCalorificValueHs?.let { GermanNumberFormat.formatInputDecimal(it) } ?: "–"
            Text(
                text = stringResource(
                    R.string.bill_check_breakdown_gas_formula,
                    GermanNumberFormat.formatReading(breakdown.gasRawM3, MeasurementUnit.CUBIC_METER, maxFractionDigits = 2),
                    zStr,
                    hsStr,
                    GermanNumberFormat.formatReading(breakdown.gasThermalKwh, MeasurementUnit.KWH, maxFractionDigits = 0),
                ),
                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        when {
            result.meterType == MeterType.ELECTRICITY_DUAL_HT_NT -> {
                breakdown.htCostEur?.let {
                    BreakdownLine(stringResource(R.string.bill_check_breakdown_ht_cost), GermanNumberFormat.formatCurrency(it))
                }
                breakdown.ntCostEur?.let {
                    BreakdownLine(stringResource(R.string.bill_check_breakdown_nt_cost), GermanNumberFormat.formatCurrency(it))
                }
            }

            result.meterType.isWater -> {
                breakdown.freshWaterCostEur?.let {
                    BreakdownLine(stringResource(R.string.bill_check_breakdown_fresh_water), GermanNumberFormat.formatCurrency(it))
                }
                breakdown.wastewaterCostEur?.takeIf { it > BigDecimal.ZERO }?.let {
                    BreakdownLine(stringResource(R.string.bill_check_breakdown_wastewater), GermanNumberFormat.formatCurrency(it))
                }
            }

            result.meterType == MeterType.PV_FEED_IN_ONLY -> {
                breakdown.feedInCreditEur?.let {
                    BreakdownLine(stringResource(R.string.bill_check_breakdown_feed_in_credit), GermanNumberFormat.formatCurrency(it))
                }
            }

            else -> {
                breakdown.energyCostEur?.let {
                    BreakdownLine(stringResource(R.string.bill_check_breakdown_energy_cost), GermanNumberFormat.formatCurrency(it))
                }
            }
        }

        breakdown.baseCostEur?.let {
            BreakdownLine(stringResource(R.string.bill_check_breakdown_base_cost), GermanNumberFormat.formatCurrency(it))
        }

        breakdown.bonusCreditEur?.takeIf { it > BigDecimal.ZERO }?.let { bonus ->
            BreakdownLine(
                stringResource(R.string.bill_check_breakdown_bonus),
                GermanNumberFormat.formatCurrency(bonus.negate(), signed = true),
            )
        }

        val totalDisplay = if (result.meterType == MeterType.PV_FEED_IN_ONLY) {
            result.grossCost.expected
        } else {
            breakdown.grossSupplyCostEur
        }
        if (totalDisplay != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            BreakdownLine(
                label = stringResource(R.string.bill_check_breakdown_total_expected),
                value = GermanNumberFormat.formatCurrency(totalDisplay),
                bold = true,
            )
        }

        if (result.meterType == MeterType.ELECTRICITY_BIDIRECTIONAL_PV &&
            breakdown.feedInCreditEur != null &&
            breakdown.feedInCreditEur > BigDecimal.ZERO
        ) {
            Text(
                text = stringResource(
                    R.string.bill_check_breakdown_pv_feed_in_note,
                    GermanNumberFormat.formatCurrency(breakdown.feedInCreditEur),
                ),
                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        BreakdownLine(
            label = stringResource(R.string.bill_check_breakdown_coverage_label),
            value = stringResource(R.string.bill_check_breakdown_days_ratio, result.coveredDays, result.totalDays),
        )
        BreakdownLine(
            label = stringResource(R.string.bill_check_breakdown_tariff_days_label),
            value = stringResource(R.string.bill_check_breakdown_days_ratio, breakdown.coveredTariffDays, result.totalDays),
        )
    }
}

@Composable
private fun BreakdownLine(
    label: String,
    value: String,
    bold: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = if (bold) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall,
            color = if (bold) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = (if (bold) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall).withTabularNumerals(),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun BillFindingsCard(findings: List<BillCheckFinding>) {
    val semantic = MeterPulseThemeTokens.semanticColors
    MeterPulseCard {
        Text(
            text = stringResource(R.string.bill_check_findings_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        findings.forEach { finding ->
            val (container, iconTint, icon) = when (finding.severity) {
                BillCheckFindingSeverity.CRITICAL -> Triple(
                    semantic.balanceDeficitContainer,
                    semantic.balanceDeficit,
                    Icons.Rounded.WarningAmber,
                )

                BillCheckFindingSeverity.WARNING -> Triple(
                    semantic.balanceOnTrackContainer,
                    semantic.balanceOnTrack,
                    Icons.Rounded.WarningAmber,
                )

                BillCheckFindingSeverity.INFO -> Triple(
                    MaterialTheme.colorScheme.surfaceContainer,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    Icons.Rounded.Info,
                )
            }
            val (title, body) = localizedFindingText(finding)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = container,
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = iconTint,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(18.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = body,
                            style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun localizedFindingText(finding: BillCheckFinding): Pair<String, String> = when (finding) {
    is BillCheckFinding.ConsumptionDeviation -> {
        val deltaStr = GermanNumberFormat.formatDelta(finding.delta, finding.unit, signed = true)
        val pctSuffix = finding.deltaPercent?.let { " (${GermanNumberFormat.formatSignedPercent(it)})" }.orEmpty()
        stringResource(R.string.bill_check_finding_consumption_title) to
            stringResource(R.string.bill_check_finding_consumption_body, "$deltaStr$pctSuffix")
    }

    is BillCheckFinding.HtNtRegisterDeviation -> {
        val bodyRes = if (finding.totalMatchedDespiteSplit) {
            R.string.bill_check_finding_htnt_swapped_body
        } else {
            R.string.bill_check_finding_htnt_split_body
        }
        stringResource(R.string.bill_check_finding_htnt_title) to stringResource(bodyRes)
    }

    is BillCheckFinding.TariffOrPriceDeviation -> {
        val deltaStr = GermanNumberFormat.formatCurrency(finding.costDeltaEur, signed = true)
        val bodyRes = if (finding.consumptionMatched) {
            R.string.bill_check_finding_tariff_usage_matched_body
        } else {
            R.string.bill_check_finding_tariff_general_body
        }
        stringResource(R.string.bill_check_finding_tariff_title) to stringResource(bodyRes, deltaStr)
    }

    is BillCheckFinding.PrepaymentDeviation -> {
        val deltaStr = GermanNumberFormat.formatCurrency(finding.deltaEur, signed = true)
        stringResource(R.string.bill_check_finding_prepayment_title) to
            stringResource(R.string.bill_check_finding_prepayment_body, deltaStr)
    }

    is BillCheckFinding.NoReadingsInPeriod ->
        stringResource(R.string.bill_check_finding_no_readings_title) to
            stringResource(R.string.bill_check_finding_no_readings_body, finding.totalDays)

    is BillCheckFinding.PartialReadingCoverage ->
        stringResource(R.string.bill_check_finding_partial_coverage_title) to
            stringResource(R.string.bill_check_finding_partial_coverage_body, finding.coveredDays, finding.totalDays)

    is BillCheckFinding.BoundaryInterpolated ->
        stringResource(R.string.bill_check_finding_interpolated_title) to
            stringResource(R.string.bill_check_finding_interpolated_body)

    is BillCheckFinding.IncompleteTariffCoverage -> {
        val body = when (finding.costStatus) {
            CostCalculationStatus.MISSING_GAS_CONVERSION_FACTORS ->
                stringResource(R.string.bill_check_finding_tariff_missing_gas_body)

            CostCalculationStatus.OVERLAPPING_TARIFF_PERIODS ->
                stringResource(R.string.bill_check_finding_tariff_overlap_body)

            CostCalculationStatus.PARTIAL_TARIFF_COVERAGE ->
                stringResource(
                    R.string.bill_check_finding_tariff_partial_body,
                    finding.uncoveredTariffDays,
                    finding.totalDays,
                )

            else -> stringResource(R.string.bill_check_finding_tariff_incomplete_body)
        }
        stringResource(R.string.bill_check_finding_tariff_coverage_title) to body
    }
}

private fun formatSignedPlain(value: BigDecimal, maxFractionDigits: Int): String {
    val prefix = when {
        value > BigDecimal.ZERO -> "+"
        value < BigDecimal.ZERO -> "−"
        else -> "±"
    }
    return "$prefix${GermanNumberFormat.formatReading(value.abs(), maxFractionDigits = maxFractionDigits)}"
}

private fun BillCheckPeriodPresetKind.labelRes(): Int = when (this) {
    BillCheckPeriodPresetKind.LAST_COMPLETED_CYCLE -> R.string.bill_check_preset_last_cycle
    BillCheckPeriodPresetKind.CURRENT_CYCLE -> R.string.bill_check_preset_current_cycle
    BillCheckPeriodPresetKind.CONTRACT_DURATION -> R.string.bill_check_preset_contract_duration
}

private fun ExtractedBillField.labelRes(): Int = when (this) {
    ExtractedBillField.PERIOD -> R.string.bill_check_scan_field_period
    ExtractedBillField.CONSUMPTION_KWH -> R.string.bill_check_scan_field_consumption_kwh
    ExtractedBillField.CONSUMPTION_M3 -> R.string.bill_check_scan_field_consumption_m3
    ExtractedBillField.CONSUMPTION_HT -> R.string.bill_check_scan_field_consumption_ht
    ExtractedBillField.CONSUMPTION_NT -> R.string.bill_check_scan_field_consumption_nt
    ExtractedBillField.GROSS_COST -> R.string.bill_check_scan_field_gross_cost
    ExtractedBillField.PREPAYMENTS -> R.string.bill_check_scan_field_prepayments
}
