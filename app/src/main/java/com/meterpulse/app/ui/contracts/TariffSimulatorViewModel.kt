package com.meterpulse.app.ui.contracts

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.meterpulse.app.domain.math.AlternativeTariffInput
import com.meterpulse.app.domain.math.AnnualConsumptionBaseline
import com.meterpulse.app.domain.math.BillingCycleResolver
import com.meterpulse.app.domain.math.ConsumptionInterpolator
import com.meterpulse.app.domain.math.ConsumptionTimeline
import com.meterpulse.app.domain.math.ContractDateKind
import com.meterpulse.app.domain.math.GasConversionCalculator
import com.meterpulse.app.domain.math.RegisterReadingSegment
import com.meterpulse.app.domain.math.TariffSimulationResult
import com.meterpulse.app.domain.math.TariffSwitchSimulator
import com.meterpulse.app.domain.math.UsageConsumptionBasis
import com.meterpulse.app.domain.math.UsageProfileSummaryFormatter
import com.meterpulse.app.domain.math.UsageProfileSummaryInput
import com.meterpulse.app.domain.math.UsageSummaryLanguage
import com.meterpulse.app.domain.math.roundReading
import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.TariffPeriod
import com.meterpulse.app.domain.repository.ContractRepository
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.repository.SimulatorPreferencesRepository
import com.meterpulse.app.domain.time.TimeProvider
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.navigation.MeterPulseDestination
import dagger.hilt.android.lifecycle.HiltViewModel
import java.math.BigDecimal
import java.math.RoundingMode
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SimulatorDraftState(
    val initialized: Boolean = false,
    val consumptionTexts: Map<RegisterRole, String> = emptyMap(),
    val isConsumptionOverridden: Boolean = false,
    val basePriceText: String = "",
    val workPriceText: String = "",
    val workPriceHtText: String = "",
    val workPriceNtText: String = "",
    val feedInTariffText: String = "",
    val waterPriceText: String = "",
    val wastewaterPriceText: String = "",
    val excludeWastewater: Boolean = false,
    val switchingBonusText: String = "",
)

data class TariffSimulatorUiState(
    val isLoading: Boolean = true,
    val contract: Contract? = null,
    val meterName: String? = null,
    val meterType: MeterType? = null,
    val activePeriod: TariffPeriod? = null,
    val baseline: AnnualConsumptionBaseline? = null,
    val draft: SimulatorDraftState = SimulatorDraftState(),
    val postalCode: String = "",
    val result: TariffSimulationResult? = null,
)

@HiltViewModel
class TariffSimulatorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    meterRepository: MeterRepository,
    readingRepository: ReadingRepository,
    contractRepository: ContractRepository,
    private val simulatorPreferencesRepository: SimulatorPreferencesRepository,
    private val timeProvider: TimeProvider,
) : ViewModel() {

    private val contractId: Long = savedStateHandle.get<Long>("contractId")
        ?: savedStateHandle.toRoute<MeterPulseDestination.TariffSimulator>().contractId
    private val draftState = MutableStateFlow(SimulatorDraftState())
    private val localPostalCodeOverride = MutableStateFlow<String?>(null)
    private var latestBaseline: AnnualConsumptionBaseline? = null

    private val effectivePostalCodeFlow = combine(
        simulatorPreferencesRepository.observePostalCode(),
        localPostalCodeOverride,
    ) { stored, localOverride ->
        localOverride ?: stored
    }

    val uiState: StateFlow<TariffSimulatorUiState> = combine(
        meterRepository.observeAllMetersWithRegisters(),
        readingRepository.observeAllReadings(),
        contractRepository.observeAllContractsWithPeriods(),
        draftState,
        effectivePostalCodeFlow,
    ) { allMeters, allReadings, allContracts, draft, postalCode ->
        val cwp = allContracts.firstOrNull { it.contract.id == contractId }
        if (cwp == null) {
            return@combine TariffSimulatorUiState(isLoading = false, postalCode = postalCode)
        }
        val supplyMeters = allMeters.filter { it.meter.supplyPointId == cwp.contract.supplyPointId }
        val primaryMeter = supplyMeters.firstOrNull { it.meter.isActive } ?: supplyMeters.firstOrNull()
        val meterType = primaryMeter?.meter?.meterType
            ?: return@combine TariffSimulatorUiState(isLoading = false, postalCode = postalCode)

        val today = timeProvider.today()
        val activePeriod = cwp.tariffPeriods
            .sortedByDescending { it.validFrom }
            .firstOrNull { it.covers(today) }
            ?: cwp.tariffPeriods.maxByOrNull { it.validFrom }

        val timelinesByRole = buildTimelinesByRole(supplyMeters, allReadings)
        val baseline = TariffSwitchSimulator.deriveAnnualConsumptionBaseline(
            meterType = meterType,
            timelinesByRole = timelinesByRole,
            asOfDate = today,
        )
        latestBaseline = baseline

        val effectiveDraft = if (!draft.initialized && activePeriod != null) {
            val initialDraft = buildInitialDraft(activePeriod, baseline)
            draftState.value = initialDraft
            initialDraft
        } else {
            draft
        }

        val simulationResult = if (activePeriod != null) {
            runSimulation(
                meterType = meterType,
                activePeriod = activePeriod,
                contract = cwp.contract,
                baseline = baseline,
                draft = effectiveDraft,
            )
        } else {
            null
        }

        TariffSimulatorUiState(
            isLoading = false,
            contract = cwp.contract,
            meterName = primaryMeter.meter.name,
            meterType = meterType,
            activePeriod = activePeriod,
            baseline = baseline,
            draft = effectiveDraft,
            postalCode = postalCode,
            result = simulationResult,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TariffSimulatorUiState(),
    )

    fun updateConsumptionText(role: RegisterRole, rawValue: String) {
        draftState.update { current ->
            val updatedMap = current.consumptionTexts.toMutableMap().apply {
                this[role] = rawValue
            }
            current.copy(
                consumptionTexts = updatedMap,
                isConsumptionOverridden = true,
            )
        }
    }

    fun resetConsumptionToBaseline() {
        val baseline = latestBaseline ?: return
        draftState.update { current ->
            val resetMap = baseline.annualConsumptionByRole.mapValues { (_, amount) ->
                formatConsumptionInput(amount)
            }
            current.copy(
                consumptionTexts = resetMap,
                isConsumptionOverridden = false,
            )
        }
    }

    fun updateBasePrice(value: String) {
        draftState.update { it.copy(basePriceText = value) }
    }

    fun updateWorkPrice(value: String) {
        draftState.update { it.copy(workPriceText = value) }
    }

    fun updateWorkPriceHt(value: String) {
        draftState.update { it.copy(workPriceHtText = value) }
    }

    fun updateWorkPriceNt(value: String) {
        draftState.update { it.copy(workPriceNtText = value) }
    }

    fun updateFeedInTariff(value: String) {
        draftState.update { it.copy(feedInTariffText = value) }
    }

    fun updateWaterPrice(value: String) {
        draftState.update { it.copy(waterPriceText = value) }
    }

    fun updateWastewaterPrice(value: String) {
        draftState.update { it.copy(wastewaterPriceText = value) }
    }

    fun updateExcludeWastewater(exclude: Boolean) {
        draftState.update { it.copy(excludeWastewater = exclude) }
    }

    fun updateSwitchingBonus(value: String) {
        draftState.update { it.copy(switchingBonusText = value) }
    }

    fun updatePostalCode(rawValue: String) {
        val sanitized = UsageProfileSummaryFormatter.sanitizePostalCode(rawValue)
        localPostalCodeOverride.value = sanitized
        viewModelScope.launch {
            simulatorPreferencesRepository.setPostalCode(sanitized)
        }
    }

    fun buildUsageSummaryText(language: UsageSummaryLanguage): String? {
        val state = uiState.value
        val contract = state.contract ?: return null
        val meterType = state.meterType ?: return null
        val activePeriod = state.activePeriod ?: return null
        val baseline = state.baseline ?: return null

        val consumptionByRole = meterType.defaultRegisterRoles.associateWith { role ->
            val raw = state.draft.consumptionTexts[role].orEmpty()
            val parsed = if (raw.isNotBlank()) {
                GermanNumberFormat.parseDecimal(raw)?.takeIf { it >= BigDecimal.ZERO }
            } else {
                null
            }
            parsed ?: baseline.annualConsumptionByRole[role] ?: BigDecimal.ZERO
        }

        val basis = when {
            !baseline.hasHistoricalData || state.draft.isConsumptionOverridden -> UsageConsumptionBasis.Manual
            baseline.isExtrapolated -> UsageConsumptionBasis.Extrapolated(baseline.coveredDays)
            else -> UsageConsumptionBasis.Real12Months
        }

        val gasThermalKwh = if (meterType == MeterType.GAS) {
            val volume = consumptionByRole[RegisterRole.GAS_VOLUME] ?: BigDecimal.ZERO
            val z = activePeriod.gasZFactor
            val hs = activePeriod.gasCalorificValueHs
            if (z != null && hs != null && z > BigDecimal.ZERO && hs > BigDecimal.ZERO && volume > BigDecimal.ZERO) {
                GasConversionCalculator.convertM3ToKwhExact(
                    volumeM3 = volume,
                    zFactor = z,
                    calorificValueHs = hs,
                ).roundReading()
            } else {
                null
            }
        } else {
            null
        }

        val endDate = activePeriod.validUntil ?: BillingCycleResolver.resolveBillingCycle(
            anchorMonth = contract.billingCycleStartMonth,
            anchorDay = contract.billingCycleStartDay,
            asOfDate = timeProvider.today(),
        ).endInclusive
        val endDateKind = if (activePeriod.validUntil != null) {
            ContractDateKind.CONTRACT_END
        } else {
            ContractDateKind.NEXT_CYCLE_END
        }

        return UsageProfileSummaryFormatter.format(
            UsageProfileSummaryInput(
                meterType = meterType,
                annualConsumptionByRole = consumptionByRole,
                consumptionBasis = basis,
                gasThermalKwh = gasThermalKwh,
                basePriceEurPerMonth = activePeriod.basePriceEurPerMonth,
                workPriceCtPerKwh = activePeriod.workPriceCtPerKwh,
                workPriceHtCtPerKwh = activePeriod.workPriceHtCtPerKwh,
                workPriceNtCtPerKwh = activePeriod.workPriceNtCtPerKwh,
                feedInTariffCtPerKwh = activePeriod.feedInTariffCtPerKwh,
                waterPriceEurPerM3 = activePeriod.waterPriceEurPerM3,
                wastewaterPriceEurPerM3 = activePeriod.wastewaterPriceEurPerM3,
                excludeWastewater = activePeriod.excludeWastewater,
                monthlyPrepaymentEur = activePeriod.monthlyPrepaymentEur.takeIf { it > BigDecimal.ZERO },
                prepaymentMonthsPerYear = contract.prepaymentMonthsPerYear,
                relevantEndDate = endDate,
                relevantEndDateKind = endDateKind,
                postalCode = state.postalCode.ifBlank { null },
                language = language,
            ),
        )
    }

    private fun buildInitialDraft(
        activePeriod: TariffPeriod,
        baseline: AnnualConsumptionBaseline,
    ): SimulatorDraftState {
        val consumptionTexts = baseline.annualConsumptionByRole.mapValues { (_, amount) ->
            if (baseline.hasHistoricalData) formatConsumptionInput(amount) else ""
        }
        return SimulatorDraftState(
            initialized = true,
            consumptionTexts = consumptionTexts,
            isConsumptionOverridden = false,
            basePriceText = formatPlainInput(activePeriod.basePriceEurPerMonth),
            workPriceText = activePeriod.workPriceCtPerKwh?.let(::formatPlainInput).orEmpty(),
            workPriceHtText = activePeriod.workPriceHtCtPerKwh?.let(::formatPlainInput).orEmpty(),
            workPriceNtText = activePeriod.workPriceNtCtPerKwh?.let(::formatPlainInput).orEmpty(),
            feedInTariffText = activePeriod.feedInTariffCtPerKwh?.let(::formatPlainInput).orEmpty(),
            waterPriceText = activePeriod.waterPriceEurPerM3?.let(::formatPlainInput).orEmpty(),
            wastewaterPriceText = activePeriod.wastewaterPriceEurPerM3?.let(::formatPlainInput).orEmpty(),
            excludeWastewater = activePeriod.excludeWastewater,
            switchingBonusText = "",
        )
    }

    private fun runSimulation(
        meterType: MeterType,
        activePeriod: TariffPeriod,
        contract: Contract,
        baseline: AnnualConsumptionBaseline,
        draft: SimulatorDraftState,
    ): TariffSimulationResult? {
        val consumptionByRole = mutableMapOf<RegisterRole, BigDecimal>()
        for (role in meterType.defaultRegisterRoles) {
            val raw = draft.consumptionTexts[role].orEmpty()
            val parsed = if (raw.isBlank()) {
                BigDecimal.ZERO
            } else {
                GermanNumberFormat.parseDecimal(raw) ?: return null
            }
            if (parsed < BigDecimal.ZERO) return null
            consumptionByRole[role] = parsed
        }

        val basePrice = parseOptionalZero(draft.basePriceText) ?: return null
        val bonus = parseOptionalZero(draft.switchingBonusText) ?: return null

        val altInput = AlternativeTariffInput(
            basePriceEurPerMonth = basePrice,
            workPriceCtPerKwh = parseOptionalNullable(draft.workPriceText),
            workPriceHtCtPerKwh = parseOptionalNullable(draft.workPriceHtText),
            workPriceNtCtPerKwh = parseOptionalNullable(draft.workPriceNtText),
            feedInTariffCtPerKwh = parseOptionalZero(draft.feedInTariffText),
            gasZFactor = activePeriod.gasZFactor,
            gasCalorificValueHs = activePeriod.gasCalorificValueHs,
            waterPriceEurPerM3 = parseOptionalNullable(draft.waterPriceText),
            wastewaterPriceEurPerM3 = parseOptionalZero(draft.wastewaterPriceText),
            excludeWastewater = draft.excludeWastewater,
            switchingBonusEur = bonus,
        )

        return TariffSwitchSimulator.simulate(
            meterType = meterType,
            annualConsumptionByRole = consumptionByRole,
            currentPeriod = activePeriod,
            alternative = altInput,
            prepaymentMonthsPerYear = contract.prepaymentMonthsPerYear,
        )
    }

    private fun parseOptionalZero(raw: String): BigDecimal? =
        if (raw.isBlank()) BigDecimal.ZERO else GermanNumberFormat.parseDecimal(raw)

    private fun parseOptionalNullable(raw: String): BigDecimal? =
        if (raw.isBlank()) null else GermanNumberFormat.parseDecimal(raw)

    private fun formatPlainInput(value: BigDecimal): String =
        GermanNumberFormat.formatInputDecimal(value)

    companion object {
        internal fun formatConsumptionInput(value: BigDecimal): String =
            GermanNumberFormat.formatInputDecimal(value.setScale(1, RoundingMode.HALF_UP))
    }

    private fun buildTimelinesByRole(
        supplyPointMeters: List<MeterWithRegisters>,
        allReadings: List<Reading>,
    ): Map<RegisterRole, ConsumptionTimeline> {
        val readingsByRegister = allReadings.groupBy { it.registerId }
        val segmentsByRole = mutableMapOf<RegisterRole, MutableList<RegisterReadingSegment>>()
        for (mwr in supplyPointMeters) {
            for (reg in mwr.registers) {
                val seg = RegisterReadingSegment(
                    registerId = reg.id,
                    role = reg.role,
                    unit = reg.unit,
                    rolloverDigits = reg.effectiveRolloverDigits(mwr.meter.rolloverDigits),
                    readings = readingsByRegister[reg.id].orEmpty(),
                )
                segmentsByRole.getOrPut(reg.role) { mutableListOf() }.add(seg)
            }
        }
        return segmentsByRole.mapValues { (role, segments) ->
            ConsumptionInterpolator.buildTimeline(segments, role.unit)
        }
    }
}
