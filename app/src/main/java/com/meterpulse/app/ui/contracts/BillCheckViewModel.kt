package com.meterpulse.app.ui.contracts

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.meterpulse.app.domain.billing.BillCheckInput
import com.meterpulse.app.domain.billing.BillCheckPeriodPreset
import com.meterpulse.app.domain.billing.BillCheckResult
import com.meterpulse.app.domain.billing.BillCheckSummaryFormatter
import com.meterpulse.app.domain.billing.EvaluateUtilityBillUseCase
import com.meterpulse.app.domain.math.DateRange
import com.meterpulse.app.domain.math.UsageSummaryLanguage
import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.ocr.ContractDocumentScanner
import com.meterpulse.app.domain.ocr.DocumentExtractionOutcome
import com.meterpulse.app.domain.ocr.ExtractedBillField
import com.meterpulse.app.domain.ocr.UtilityBillParser
import com.meterpulse.app.domain.ocr.UtilityBillScanResult
import com.meterpulse.app.domain.repository.ContractRepository
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.time.TimeProvider
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.navigation.MeterPulseDestination
import dagger.hilt.android.lifecycle.HiltViewModel
import java.math.BigDecimal
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface BillScanBanner {
    data class Prefilled(
        val detectedFields: List<ExtractedBillField>,
    ) : BillScanBanner

    data object NoMatch : BillScanBanner
    data object PasswordProtected : BillScanBanner
    data object TooLarge : BillScanBanner
    data object Unreadable : BillScanBanner
}

data class BillCheckDraftState(
    val initialized: Boolean = false,
    val startDate: LocalDate? = null,
    val endDate: LocalDate? = null,
    val consumptionUnit: MeasurementUnit = MeasurementUnit.KWH,
    val useHtNtSplit: Boolean = true,
    val consumptionTotalText: String = "",
    val consumptionHtText: String = "",
    val consumptionNtText: String = "",
    val grossCostText: String = "",
    val prepaymentsText: String = "",
    val isScanningDocument: Boolean = false,
    val scanBanner: BillScanBanner? = null,
    val breakdownExpanded: Boolean = false,
)

data class BillCheckFieldErrors(
    val consumptionTotalInvalid: Boolean = false,
    val consumptionHtInvalid: Boolean = false,
    val consumptionNtInvalid: Boolean = false,
    val grossCostInvalid: Boolean = false,
    val prepaymentsInvalid: Boolean = false,
) {
    val hasAny: Boolean
        get() = consumptionTotalInvalid ||
            consumptionHtInvalid ||
            consumptionNtInvalid ||
            grossCostInvalid ||
            prepaymentsInvalid
}

data class BillCheckUiState(
    val isLoading: Boolean = true,
    val contract: Contract? = null,
    val isExpiredContract: Boolean = false,
    val meterName: String? = null,
    val meterType: MeterType? = null,
    val isExcludedBalconySolar: Boolean = false,
    val hasGasConversionFactors: Boolean = false,
    val presets: List<BillCheckPeriodPreset> = emptyList(),
    val draft: BillCheckDraftState = BillCheckDraftState(),
    val hasInvalidDateRange: Boolean = false,
    val fieldErrors: BillCheckFieldErrors = BillCheckFieldErrors(),
    val hasAnyBilledValue: Boolean = false,
    val result: BillCheckResult? = null,
)

@HiltViewModel
class BillCheckViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    meterRepository: MeterRepository,
    readingRepository: ReadingRepository,
    contractRepository: ContractRepository,
    private val documentScanner: ContractDocumentScanner,
    private val timeProvider: TimeProvider,
) : ViewModel() {

    private val contractId: Long = savedStateHandle.get<Long>("contractId")
        ?: savedStateHandle.toRoute<MeterPulseDestination.BillChecker>().contractId

    private val draftState = MutableStateFlow(BillCheckDraftState())
    private var latestContract: ContractWithPeriods? = null
    private var latestMeterType: MeterType? = null

    val uiState: StateFlow<BillCheckUiState> = combine(
        meterRepository.observeAllMetersWithRegisters(),
        readingRepository.observeAllReadings(),
        contractRepository.observeAllContractsWithPeriods(),
        draftState,
    ) { allMeters, allReadings, allContracts, draft ->
        val cwp = allContracts.firstOrNull { it.contract.id == contractId }
        if (cwp == null) {
            latestContract = null
            latestMeterType = null
            return@combine BillCheckUiState(isLoading = false)
        }

        val supplyMeters = allMeters.filter { it.meter.supplyPointId == cwp.contract.supplyPointId }
        val primaryMeter = supplyMeters.firstOrNull { it.meter.isActive }
            ?: supplyMeters.maxByOrNull { it.meter.createdAtEpochMillis }
            ?: return@combine BillCheckUiState(isLoading = false)
        val meterType = primaryMeter.meter.meterType

        latestContract = cwp
        latestMeterType = meterType

        if (meterType.isBalconySolar) {
            return@combine BillCheckUiState(
                isLoading = false,
                contract = cwp.contract,
                meterName = primaryMeter.meter.name,
                meterType = meterType,
                isExcludedBalconySolar = true,
            )
        }

        val today = timeProvider.today()
        val isExpired = cwp.isExpired(today)
        val periodSelection = EvaluateUtilityBillUseCase.resolveDefaultPeriod(
            contractWithPeriods = cwp,
            meterType = meterType,
            supplyPointMeters = supplyMeters,
            allReadings = allReadings,
            asOfDate = today,
        )

        val effectiveDraft = if (!draft.initialized) {
            val defaultUnit = EvaluateUtilityBillUseCase.resolveDefaultConsumptionUnit(
                meterType = meterType,
                contractWithPeriods = cwp,
                range = periodSelection.defaultRange,
            )
            val initDraft = draft.copy(
                initialized = true,
                startDate = periodSelection.defaultRange.startInclusive,
                endDate = periodSelection.defaultRange.endInclusive,
                consumptionUnit = defaultUnit,
                useHtNtSplit = meterType == MeterType.ELECTRICITY_DUAL_HT_NT,
            )
            draftState.value = initDraft
            initDraft
        } else {
            draft
        }

        val start = effectiveDraft.startDate
        val end = effectiveDraft.endDate
        val invalidDateRange = start != null && end != null && end.isBefore(start)
        val validRange = if (start != null && end != null && !invalidDateRange) {
            DateRange(start, end)
        } else {
            null
        }

        val hasGasFactors = meterType == MeterType.GAS &&
            EvaluateUtilityBillUseCase.hasGasConversionFactors(cwp, validRange)

        // Parse billed fields (non-negative decimals)
        val isHtNtSplitActive = meterType == MeterType.ELECTRICITY_DUAL_HT_NT && effectiveDraft.useHtNtSplit
        val parsedTotalCons = if (!isHtNtSplitActive) parseOptionalNonNegative(effectiveDraft.consumptionTotalText) else ParsedField.Empty
        val parsedHtCons = if (isHtNtSplitActive) parseOptionalNonNegative(effectiveDraft.consumptionHtText) else ParsedField.Empty
        val parsedNtCons = if (isHtNtSplitActive) parseOptionalNonNegative(effectiveDraft.consumptionNtText) else ParsedField.Empty
        val parsedGrossCost = parseOptionalNonNegative(effectiveDraft.grossCostText)
        val parsedPrepayments = parseOptionalNonNegative(effectiveDraft.prepaymentsText)

        val fieldErrors = BillCheckFieldErrors(
            consumptionTotalInvalid = parsedTotalCons is ParsedField.Invalid,
            consumptionHtInvalid = parsedHtCons is ParsedField.Invalid,
            consumptionNtInvalid = parsedNtCons is ParsedField.Invalid,
            grossCostInvalid = parsedGrossCost is ParsedField.Invalid,
            prepaymentsInvalid = parsedPrepayments is ParsedField.Invalid,
        )

        val billedTotal = (parsedTotalCons as? ParsedField.Valid)?.value
        val billedHt = (parsedHtCons as? ParsedField.Valid)?.value
        val billedNt = (parsedNtCons as? ParsedField.Valid)?.value
        val billedCost = (parsedGrossCost as? ParsedField.Valid)?.value
        val billedPrepay = (parsedPrepayments as? ParsedField.Valid)?.value

        val hasAnyBilled = billedTotal != null ||
            billedHt != null ||
            billedNt != null ||
            billedCost != null ||
            billedPrepay != null

        val result = if (validRange != null && !fieldErrors.hasAny && hasAnyBilled) {
            EvaluateUtilityBillUseCase.evaluate(
                input = BillCheckInput(
                    contractId = cwp.contract.id,
                    supplyPointId = cwp.contract.supplyPointId,
                    range = validRange,
                    billedConsumptionTotal = billedTotal,
                    billedConsumptionUnit = effectiveDraft.consumptionUnit,
                    billedConsumptionHtKwh = billedHt,
                    billedConsumptionNtKwh = billedNt,
                    billedGrossCostEur = billedCost,
                    billedPrepaymentsEur = billedPrepay,
                ),
                meterType = meterType,
                targetContract = cwp,
                supplyPointMeters = supplyMeters,
                allReadings = allReadings,
            )
        } else {
            null
        }

        BillCheckUiState(
            isLoading = false,
            contract = cwp.contract,
            isExpiredContract = isExpired,
            meterName = primaryMeter.meter.name,
            meterType = meterType,
            isExcludedBalconySolar = false,
            hasGasConversionFactors = hasGasFactors,
            presets = periodSelection.presets,
            draft = effectiveDraft,
            hasInvalidDateRange = invalidDateRange,
            fieldErrors = fieldErrors,
            hasAnyBilledValue = hasAnyBilled,
            result = result,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BillCheckUiState(),
    )

    fun updateStartDate(date: LocalDate) {
        draftState.update { it.copy(startDate = date) }
    }

    fun updateEndDate(date: LocalDate) {
        draftState.update { it.copy(endDate = date) }
    }

    fun applyPreset(preset: BillCheckPeriodPreset) {
        draftState.update {
            it.copy(
                startDate = preset.range.startInclusive,
                endDate = preset.range.endInclusive,
            )
        }
    }

    fun selectConsumptionUnit(unit: MeasurementUnit) {
        draftState.update { it.copy(consumptionUnit = unit) }
    }

    fun selectHtNtMode(splitMode: Boolean) {
        draftState.update { it.copy(useHtNtSplit = splitMode) }
    }

    fun updateConsumptionTotalText(value: String) {
        draftState.update { it.copy(consumptionTotalText = value) }
    }

    fun updateConsumptionHtText(value: String) {
        draftState.update { it.copy(consumptionHtText = value) }
    }

    fun updateConsumptionNtText(value: String) {
        draftState.update { it.copy(consumptionNtText = value) }
    }

    fun updateGrossCostText(value: String) {
        draftState.update { it.copy(grossCostText = value) }
    }

    fun updatePrepaymentsText(value: String) {
        draftState.update { it.copy(prepaymentsText = value) }
    }

    fun toggleBreakdownExpanded() {
        draftState.update { it.copy(breakdownExpanded = !it.breakdownExpanded) }
    }

    fun clearEphemeralCameraScanCache() {
        documentScanner.clearEphemeralCameraCache()
    }

    fun scanDocumentUriForBill(uriString: String) {
        runBillScan { documentScanner.extractTextFromDocumentUri(uriString) }
    }

    fun scanCameraFileForBill(filePath: String) {
        runBillScan { documentScanner.extractTextFromEphemeralCameraFile(filePath) }
    }

    fun buildCheckReportText(language: UsageSummaryLanguage): String? {
        val result = uiState.value.result ?: return null
        return BillCheckSummaryFormatter.format(result, language)
    }

    private fun runBillScan(extract: suspend () -> DocumentExtractionOutcome) {
        if (draftState.value.isScanningDocument) return
        draftState.update { it.copy(isScanningDocument = true, scanBanner = null) }

        viewModelScope.launch {
            val outcome = runCatching { extract() }
                .getOrElse { DocumentExtractionOutcome.Error(it.message) }

            when (outcome) {
                is DocumentExtractionOutcome.Success -> {
                    val parsed = UtilityBillParser.parse(outcome.rawText)
                    applyParsedBillScan(parsed)
                }

                DocumentExtractionOutcome.PasswordProtected ->
                    draftState.update { it.copy(isScanningDocument = false, scanBanner = BillScanBanner.PasswordProtected) }

                DocumentExtractionOutcome.TooLarge ->
                    draftState.update { it.copy(isScanningDocument = false, scanBanner = BillScanBanner.TooLarge) }

                DocumentExtractionOutcome.EmptyText ->
                    draftState.update { it.copy(isScanningDocument = false, scanBanner = BillScanBanner.NoMatch) }

                is DocumentExtractionOutcome.Error ->
                    draftState.update { it.copy(isScanningDocument = false, scanBanner = BillScanBanner.Unreadable) }
            }
        }
    }

    private fun applyParsedBillScan(parsed: UtilityBillScanResult) {
        val meterType = latestMeterType ?: run {
            draftState.update { it.copy(isScanningDocument = false, scanBanner = BillScanBanner.NoMatch) }
            return
        }
        val cwp = latestContract
        val candidateRange = if (parsed.periodStart != null && parsed.periodEnd != null && !parsed.periodEnd.isBefore(parsed.periodStart)) {
            DateRange(parsed.periodStart, parsed.periodEnd)
        } else {
            val curr = draftState.value
            if (curr.startDate != null && curr.endDate != null && !curr.endDate.isBefore(curr.startDate)) {
                DateRange(curr.startDate, curr.endDate)
            } else {
                null
            }
        }
        val gasSupportsThermal = meterType == MeterType.GAS &&
            cwp != null &&
            EvaluateUtilityBillUseCase.hasGasConversionFactors(cwp, candidateRange)

        val detectedFields = parsed.detectedFieldsFor(
            meterType = meterType,
            gasSupportsThermalKwh = gasSupportsThermal,
        )
        if (detectedFields.isEmpty()) {
            draftState.update { it.copy(isScanningDocument = false, scanBanner = BillScanBanner.NoMatch) }
            return
        }

        val fmt: (BigDecimal) -> String = GermanNumberFormat::formatInputDecimal

        // Only overwrite fields that were actually detected; untouched fields stay intact.
        draftState.update { current ->
            var next = current.copy(
                startDate = if (parsed.hasPeriod) parsed.periodStart else current.startDate,
                endDate = if (parsed.hasPeriod) parsed.periodEnd else current.endDate,
                grossCostText = parsed.grossCostEur?.let(fmt) ?: current.grossCostText,
                prepaymentsText = parsed.prepaymentsEur?.let(fmt) ?: current.prepaymentsText,
                isScanningDocument = false,
                scanBanner = BillScanBanner.Prefilled(detectedFields),
            )

            next = when (meterType) {
                MeterType.ELECTRICITY_SINGLE,
                MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
                MeterType.PV_FEED_IN_ONLY,
                MeterType.HEAT_KWH,
                -> next.copy(
                    consumptionTotalText = parsed.consumptionKwh?.let(fmt) ?: next.consumptionTotalText,
                )

                MeterType.ELECTRICITY_DUAL_HT_NT -> when {
                    parsed.consumptionHtKwh != null || parsed.consumptionNtKwh != null -> next.copy(
                        useHtNtSplit = true,
                        consumptionHtText = parsed.consumptionHtKwh?.let(fmt) ?: next.consumptionHtText,
                        consumptionNtText = parsed.consumptionNtKwh?.let(fmt) ?: next.consumptionNtText,
                    )

                    parsed.consumptionKwh != null -> next.copy(
                        useHtNtSplit = false,
                        consumptionTotalText = fmt(parsed.consumptionKwh),
                    )

                    else -> next
                }

                MeterType.GAS -> when {
                    gasSupportsThermal && parsed.consumptionKwh != null -> next.copy(
                        consumptionUnit = MeasurementUnit.KWH,
                        consumptionTotalText = fmt(parsed.consumptionKwh),
                    )

                    parsed.consumptionM3 != null -> next.copy(
                        consumptionUnit = MeasurementUnit.CUBIC_METER,
                        consumptionTotalText = fmt(parsed.consumptionM3),
                    )

                    parsed.consumptionKwh != null -> next.copy(
                        consumptionUnit = MeasurementUnit.KWH,
                        consumptionTotalText = fmt(parsed.consumptionKwh),
                    )

                    else -> next
                }

                MeterType.WATER_COLD,
                MeterType.WATER_HOT,
                MeterType.WATER_GARDEN,
                -> next.copy(
                    consumptionUnit = MeasurementUnit.CUBIC_METER,
                    consumptionTotalText = parsed.consumptionM3?.let(fmt) ?: next.consumptionTotalText,
                )

                MeterType.BALCONY_SOLAR -> next
            }

            next
        }
    }

    private sealed interface ParsedField {
        data object Empty : ParsedField
        data class Valid(val value: BigDecimal) : ParsedField
        data object Invalid : ParsedField
    }

    private fun parseOptionalNonNegative(raw: String): ParsedField {
        if (raw.isBlank()) return ParsedField.Empty
        val parsed = GermanNumberFormat.parseDecimal(raw) ?: return ParsedField.Invalid
        return if (parsed < BigDecimal.ZERO) ParsedField.Invalid else ParsedField.Valid(parsed)
    }
}
