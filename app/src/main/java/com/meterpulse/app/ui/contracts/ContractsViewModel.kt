package com.meterpulse.app.ui.contracts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meterpulse.app.domain.math.BalconySolarSavingsCalculator
import com.meterpulse.app.domain.math.ConsumptionInterpolator
import com.meterpulse.app.domain.math.ConsumptionTimeline
import com.meterpulse.app.domain.math.PrepaymentProjectionEngine
import com.meterpulse.app.domain.math.PrepaymentRecommendation
import com.meterpulse.app.domain.math.RegisterReadingSegment
import com.meterpulse.app.domain.math.TariffCostCalculator
import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.TariffPeriod
import com.meterpulse.app.domain.ocr.ContractDocumentParser
import com.meterpulse.app.domain.ocr.ContractDocumentScanResult
import com.meterpulse.app.domain.ocr.ContractDocumentScanner
import com.meterpulse.app.domain.ocr.DocumentExtractionOutcome
import com.meterpulse.app.domain.ocr.ExtractedContractField
import com.meterpulse.app.domain.repository.ContractRepository
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.time.TimeProvider
import com.meterpulse.app.domain.usecase.ActiveContractMixInput
import com.meterpulse.app.domain.usecase.BuildContractsInsightsUseCase
import com.meterpulse.app.domain.usecase.ContractCardInsights
import com.meterpulse.app.domain.usecase.ContractsPrepaymentHeroSummary
import com.meterpulse.app.ui.common.GermanNumberFormat
import dagger.hilt.android.lifecycle.HiltViewModel
import java.math.BigDecimal
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SupplyPointContractGroup(
    val supplyPointId: Long,
    val primaryMeter: MeterWithRegisters,
    val contracts: List<ContractWithPeriods>,
    val hasOverlapIssue: Boolean,
    val prepaymentRecommendation: PrepaymentRecommendation? = null,
    val recommendationContractId: Long? = null,
    val autoFallbackElectricityRateCtPerKwh: BigDecimal? = null,
    val cardInsightsByContractId: Map<Long, ContractCardInsights> = emptyMap(),
) {
    fun prepaymentRecommendationFor(contractId: Long): PrepaymentRecommendation? =
        if (contractId == recommendationContractId) prepaymentRecommendation else null

    fun insightsFor(contractId: Long): ContractCardInsights =
        cardInsightsByContractId[contractId] ?: ContractCardInsights()
}

data class PastContractItem(
    val supplyPointId: Long,
    val primaryMeter: MeterWithRegisters,
    val contractWithPeriods: ContractWithPeriods,
    val prepaymentRecommendation: PrepaymentRecommendation? = null,
    val cardInsights: ContractCardInsights = ContractCardInsights(),
)

sealed interface DocumentScanBanner {
    data class Prefilled(
        val detectedFields: List<ExtractedContractField>,
        val annualBaseConverted: Boolean = false,
        val carriedOverTariffRates: Boolean = false,
    ) : DocumentScanBanner

    data object NoMatch : DocumentScanBanner
    data object PasswordProtected : DocumentScanBanner
    data object TooLarge : DocumentScanBanner
    data object Unreadable : DocumentScanBanner
}

enum class DocumentScanTarget {
    CONTRACT_FORM,
    TARIFF_PERIOD_FORM,
}

private data class PendingTariffScanHandoff(
    val supplyPointId: Long,
    val scanResult: ContractDocumentScanResult,
)

data class ContractFormState(
    val editingContractId: Long? = null,
    val supplyPointId: Long,
    val providerName: String = "",
    val tariffName: String = "",
    val contractNumber: String = "",
    val billingCycleStartDayText: String = "1",
    val billingCycleStartMonthText: String = "1",
    val prepaymentMonthsPerYear: Int = 12,
    val isActive: Boolean = true,
    val notes: String = "",
    val isScanningDocument: Boolean = false,
    val scanBanner: DocumentScanBanner? = null,
    val errorMessage: String? = null,
    val isSaving: Boolean = false,
) {
    val isEditMode: Boolean
        get() = editingContractId != null
}

data class TariffPeriodFormState(
    val contractId: Long,
    val supplyPointId: Long,
    val meterType: MeterType,
    val editingPeriodId: Long? = null,
    val validFrom: LocalDate,
    val validUntil: LocalDate? = null,
    val basePriceEurPerMonthText: String = "",
    val monthlyPrepaymentEurText: String = "",
    val annualBonusEurText: String = "",
    val workPriceCtPerKwhText: String = "",
    val workPriceHtCtPerKwhText: String = "",
    val workPriceNtCtPerKwhText: String = "",
    val feedInTariffCtPerKwhText: String = "",
    val gasZFactorText: String = "",
    val gasCalorificValueHsText: String = "",
    val waterPriceEurPerM3Text: String = "",
    val wastewaterPriceEurPerM3Text: String = "",
    val excludeWastewater: Boolean = false,
    val isScanningDocument: Boolean = false,
    val scanBanner: DocumentScanBanner? = null,
    val errorMessage: String? = null,
    val isSaving: Boolean = false,
) {
    val isEditMode: Boolean
        get() = editingPeriodId != null
}

data class ContractsUiState(
    val isLoading: Boolean = true,
    val prepaymentHero: ContractsPrepaymentHeroSummary? = null,
    val groups: List<SupplyPointContractGroup> = emptyList(),
    val pastContracts: List<PastContractItem> = emptyList(),
    val pastContractsExpanded: Boolean = false,
    val archivedGroups: List<SupplyPointContractGroup> = emptyList(),
    val archivedExpanded: Boolean = false,
    val contractForm: ContractFormState? = null,
    val tariffPeriodForm: TariffPeriodFormState? = null,
    val pendingDeleteContract: Contract? = null,
    val pendingDeletePeriod: TariffPeriod? = null,
)

sealed interface ContractsEvent {
    data class ShowSnackbar(val message: String) : ContractsEvent
}

private data class ContractsOverlayState(
    val pastContractsExpanded: Boolean = false,
    val archivedExpanded: Boolean = false,
    val contractForm: ContractFormState? = null,
    val tariffPeriodForm: TariffPeriodFormState? = null,
    val pendingDeleteContract: Contract? = null,
    val pendingDeletePeriod: TariffPeriod? = null,
)

@HiltViewModel
class ContractsViewModel @Inject constructor(
    private val meterRepository: MeterRepository,
    private val readingRepository: ReadingRepository,
    private val contractRepository: ContractRepository,
    private val documentScanner: ContractDocumentScanner,
    private val timeProvider: TimeProvider,
) : ViewModel() {

    private val overlayState = MutableStateFlow(ContractsOverlayState())
    private val latestMeters = MutableStateFlow<List<MeterWithRegisters>>(emptyList())
    private val latestContracts = MutableStateFlow<List<ContractWithPeriods>>(emptyList())
    private var pendingTariffScanHandoff: PendingTariffScanHandoff? = null

    private val _events = MutableSharedFlow<ContractsEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<ContractsEvent> = _events.asSharedFlow()

    val uiState: StateFlow<ContractsUiState> = combine(
        meterRepository.observeAllMetersWithRegisters(),
        readingRepository.observeAllReadings(),
        contractRepository.observeAllContractsWithPeriods(),
        overlayState,
    ) { allMeters, allReadings, allContracts, overlay ->
        latestMeters.value = allMeters
        latestContracts.value = allContracts

        val metersBySupplyPoint = allMeters.groupBy { it.meter.supplyPointId }
        val contractsBySupplyPoint = allContracts.groupBy { it.contract.supplyPointId }
        val readingsByRegisterId = allReadings.groupBy { it.registerId }
        val today = timeProvider.today()

        val activeGroups = mutableListOf<SupplyPointContractGroup>()
        val activePastContracts = mutableListOf<PastContractItem>()
        val archivedGroupsWithContracts = mutableListOf<SupplyPointContractGroup>()
        val heroMixInputs = mutableListOf<ActiveContractMixInput>()
        val autoElectricityRateCt = BalconySolarSavingsCalculator
            .resolveAutoElectricityRateContext(
                allMeters = allMeters,
                allContracts = allContracts,
                asOfDate = today,
            )
            .effectiveRateAtAsOfDateCtPerKwh

        metersBySupplyPoint.forEach { (supplyPointId, spMeters) ->
            val activeMeter = spMeters.firstOrNull { it.meter.isActive }
            val primaryMeter = activeMeter
                ?: spMeters.maxByOrNull { it.meter.createdAtEpochMillis }
                ?: return@forEach

            val allSpContracts = contractsBySupplyPoint[supplyPointId]
                .orEmpty()
                .sortedWith(
                    compareByDescending<ContractWithPeriods> { cwp ->
                        cwp.tariffPeriods.any { it.covers(today) }
                    }
                        .thenByDescending { it.contract.isActive }
                        .thenByDescending { it.contract.createdAtEpochMillis },
                )

            // Hide archived supply points that have no historical contracts at all.
            if (activeMeter == null && allSpContracts.isEmpty()) {
                return@forEach
            }

            val (_, overlaps) = TariffCostCalculator.resolveAndValidatePeriods(allSpContracts)

            if (activeMeter != null) {
                val meterType = activeMeter.meter.meterType
                val isBalconySolar = meterType.isBalconySolar
                val (expiredContracts, currentContracts) = allSpContracts.partition { it.isExpired(today) }
                val runningContract = if (isBalconySolar) {
                    null
                } else {
                    currentContracts
                        .firstOrNull { cwp -> cwp.contract.isActive && cwp.tariffPeriods.any { it.covers(today) } }
                }
                val runningContractId = runningContract?.contract?.id
                val projection = if (!isBalconySolar && runningContractId != null) {
                    val timelinesByRole = buildTimelinesByRole(spMeters, readingsByRegisterId)
                    PrepaymentProjectionEngine.projectBillingCycle(
                        meterType = meterType,
                        timelinesByRole = timelinesByRole,
                        contracts = allSpContracts,
                        asOfDate = today,
                    )
                } else {
                    null
                }
                val recommendation = projection?.prepaymentRecommendation

                if (!isBalconySolar) {
                    val heroContract = runningContract
                        ?: currentContracts.firstOrNull { it.contract.isActive }
                    if (heroContract != null) {
                        heroMixInputs.add(
                            ActiveContractMixInput(
                                medium = meterType.primaryMedium,
                                meterType = meterType,
                                contractWithPeriods = heroContract,
                            ),
                        )
                    }
                }

                val insightsByContractId = currentContracts.associate { cwp ->
                    cwp.contract.id to BuildContractsInsightsUseCase.buildCardInsights(
                        contractWithPeriods = cwp,
                        meterType = meterType,
                        isExpiredOrArchived = false,
                        projection = if (cwp.contract.id == runningContractId) projection else null,
                        asOfDate = today,
                    )
                }

                activeGroups.add(
                    SupplyPointContractGroup(
                        supplyPointId = supplyPointId,
                        primaryMeter = primaryMeter,
                        contracts = currentContracts,
                        hasOverlapIssue = overlaps.isNotEmpty(),
                        prepaymentRecommendation = recommendation,
                        recommendationContractId = if (recommendation != null) runningContractId else null,
                        autoFallbackElectricityRateCtPerKwh = if (isBalconySolar) autoElectricityRateCt else null,
                        cardInsightsByContractId = insightsByContractId,
                    ),
                )
                expiredContracts.forEach { expired ->
                    activePastContracts.add(
                        PastContractItem(
                            supplyPointId = supplyPointId,
                            primaryMeter = primaryMeter,
                            contractWithPeriods = expired,
                            prepaymentRecommendation = null,
                            cardInsights = BuildContractsInsightsUseCase.buildCardInsights(
                                contractWithPeriods = expired,
                                meterType = meterType,
                                isExpiredOrArchived = true,
                                projection = null,
                                asOfDate = today,
                            ),
                        ),
                    )
                }
            } else {
                val archivedInsightsByContractId = allSpContracts.associate { cwp ->
                    cwp.contract.id to BuildContractsInsightsUseCase.buildCardInsights(
                        contractWithPeriods = cwp,
                        meterType = primaryMeter.meter.meterType,
                        isExpiredOrArchived = true,
                        projection = null,
                        asOfDate = today,
                    )
                }
                archivedGroupsWithContracts.add(
                    SupplyPointContractGroup(
                        supplyPointId = supplyPointId,
                        primaryMeter = primaryMeter,
                        contracts = allSpContracts,
                        hasOverlapIssue = overlaps.isNotEmpty(),
                        prepaymentRecommendation = null,
                        recommendationContractId = null,
                        cardInsightsByContractId = archivedInsightsByContractId,
                    ),
                )
            }
        }

        val prepaymentHero = BuildContractsInsightsUseCase.buildHeroSummary(
            activeUtilityContracts = heroMixInputs,
            asOfDate = today,
        )

        val groupComparator = compareBy<SupplyPointContractGroup>(
            { it.primaryMeter.meter.meterType.primaryMedium.ordinal },
            { it.primaryMeter.meter.name.lowercase() },
            { it.supplyPointId },
        )
        val pastContractComparator = compareByDescending<PastContractItem> { item ->
            item.contractWithPeriods.tariffPeriods.mapNotNull { it.validUntil }.maxOrNull() ?: LocalDate.MIN
        }.thenBy { it.primaryMeter.meter.meterType.primaryMedium.ordinal }
            .thenBy { it.primaryMeter.meter.name.lowercase() }
            .thenByDescending { it.contractWithPeriods.contract.createdAtEpochMillis }

        ContractsUiState(
            isLoading = false,
            prepaymentHero = prepaymentHero,
            groups = activeGroups.sortedWith(groupComparator),
            pastContracts = activePastContracts.sortedWith(pastContractComparator),
            pastContractsExpanded = overlay.pastContractsExpanded,
            archivedGroups = archivedGroupsWithContracts.sortedWith(groupComparator),
            archivedExpanded = overlay.archivedExpanded,
            contractForm = overlay.contractForm,
            tariffPeriodForm = overlay.tariffPeriodForm,
            pendingDeleteContract = overlay.pendingDeleteContract,
            pendingDeletePeriod = overlay.pendingDeletePeriod,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ContractsUiState(),
    )

    fun togglePastContractsExpanded() {
        overlayState.update { it.copy(pastContractsExpanded = !it.pastContractsExpanded) }
    }

    fun toggleArchivedExpanded() {
        overlayState.update { it.copy(archivedExpanded = !it.archivedExpanded) }
    }

    fun openCreateContract(preselectedSupplyPointId: Long? = null) {
        val targetSpId = preselectedSupplyPointId
            ?: latestMeters.value.firstOrNull { it.meter.isActive && !it.meter.meterType.isBalconySolar }?.meter?.supplyPointId
            ?: latestMeters.value.firstOrNull { it.meter.isActive }?.meter?.supplyPointId
            ?: return
        pendingTariffScanHandoff = null

        // Frictionless 1-step savings-rate sheet for Balcony Solar (no provider/tariff form needed).
        val targetMeterType = resolveMeterTypeForSupplyPoint(targetSpId)
        if (targetMeterType?.isBalconySolar == true) {
            val existingContractId = latestContracts.value
                .firstOrNull { it.contract.supplyPointId == targetSpId && it.contract.isActive }
                ?.contract
                ?.id
                ?: 0L
            val suggestedStart = resolveSuggestedPeriodStart(targetSpId)
            overlayState.update {
                it.copy(
                    tariffPeriodForm = buildNewTariffPeriodForm(
                        contractId = existingContractId,
                        supplyPointId = targetSpId,
                        meterType = MeterType.BALCONY_SOLAR,
                        validFrom = suggestedStart,
                    ),
                )
            }
            return
        }

        overlayState.update {
            it.copy(
                contractForm = ContractFormState(
                    supplyPointId = targetSpId,
                ),
            )
        }
    }

    fun openEditContract(contract: Contract) {
        pendingTariffScanHandoff = null
        overlayState.update {
            it.copy(
                contractForm = ContractFormState(
                    editingContractId = contract.id,
                    supplyPointId = contract.supplyPointId,
                    providerName = contract.providerName,
                    tariffName = contract.tariffName,
                    contractNumber = contract.contractNumber.orEmpty(),
                    billingCycleStartDayText = contract.billingCycleStartDay.toString(),
                    billingCycleStartMonthText = contract.billingCycleStartMonth.toString(),
                    prepaymentMonthsPerYear = contract.prepaymentMonthsPerYear,
                    isActive = contract.isActive,
                    notes = contract.notes.orEmpty(),
                ),
            )
        }
    }

    fun dismissContractForm() {
        pendingTariffScanHandoff = null
        overlayState.update { it.copy(contractForm = null) }
    }

    fun updateContractForm(transform: (ContractFormState) -> ContractFormState) {
        overlayState.update { overlay ->
            val form = overlay.contractForm ?: return@update overlay
            val updated = transform(form).copy(errorMessage = null)
            if (updated.supplyPointId != form.supplyPointId) {
                pendingTariffScanHandoff = null
            }
            overlay.copy(contractForm = updated)
        }
    }

    fun saveContract() {
        val form = overlayState.value.contractForm ?: return
        if (form.isSaving) return

        val provider = form.providerName.trim()
        val tariff = form.tariffName.trim()
        if (provider.isEmpty() || tariff.isEmpty()) {
            overlayState.update {
                it.copy(contractForm = form.copy(errorMessage = "Bitte Anbieter und Tarifname ausfüllen."))
            }
            return
        }

        val day = GermanNumberFormat.parsePositiveInt(form.billingCycleStartDayText)
        val month = GermanNumberFormat.parsePositiveInt(form.billingCycleStartMonthText)
        if (day == null || day !in 1..31 || month == null || month !in 1..12) {
            overlayState.update {
                it.copy(contractForm = form.copy(errorMessage = "Ungültiger Abrechnungsstichtag (Tag 1–31, Monat 1–12)."))
            }
            return
        }

        overlayState.update { it.copy(contractForm = form.copy(isSaving = true, errorMessage = null)) }

        val existing = form.editingContractId?.let { id ->
            latestContracts.value.firstOrNull { it.contract.id == id }?.contract
        }
        val contract = Contract(
            id = existing?.id ?: 0L,
            supplyPointId = form.supplyPointId,
            providerName = provider,
            tariffName = tariff,
            contractNumber = form.contractNumber.trim().ifBlank { null },
            billingCycleStartMonth = month,
            billingCycleStartDay = day,
            prepaymentMonthsPerYear = form.prepaymentMonthsPerYear,
            isActive = form.isActive,
            notes = form.notes.trim().ifBlank { null },
            createdAtEpochMillis = existing?.createdAtEpochMillis ?: timeProvider.nowEpochMillis(),
        )

        val wasCreate = !form.isEditMode
        val meterType = resolveMeterTypeForSupplyPoint(form.supplyPointId)

        viewModelScope.launch {
            runCatching {
                contractRepository.upsertContract(contract)
            }.onSuccess { savedContractId ->
                overlayState.update { overlay ->
                    // Consume and immediately clear any ephemeral tariff handoff bound to this supply point
                    val handoff = pendingTariffScanHandoff?.takeIf { it.supplyPointId == form.supplyPointId }
                    pendingTariffScanHandoff = null

                    if (wasCreate && meterType != null) {
                        // Immediately invite user to enter the first tariff period after creating a contract
                        val suggestedStart = resolveSuggestedPeriodStart(form.supplyPointId)
                        val basePeriodForm = buildNewTariffPeriodForm(
                            contractId = savedContractId,
                            supplyPointId = form.supplyPointId,
                            meterType = meterType,
                            validFrom = suggestedStart,
                        )
                        val prefilledPeriodForm = if (handoff != null) {
                            applyTariffScanPrefill(basePeriodForm, handoff.scanResult)
                        } else {
                            basePeriodForm
                        }
                        overlay.copy(
                            contractForm = null,
                            tariffPeriodForm = prefilledPeriodForm,
                        )
                    } else {
                        overlay.copy(contractForm = null)
                    }
                }
                _events.emit(
                    ContractsEvent.ShowSnackbar(
                        if (wasCreate) "Vertrag angelegt — jetzt erste Tarifperiode ergänzen." else "Vertrag aktualisiert.",
                    ),
                )
            }.onFailure { error ->
                overlayState.update { o ->
                    o.copy(
                        contractForm = o.contractForm?.copy(
                            isSaving = false,
                            errorMessage = error.message ?: "Vertrag konnte nicht gespeichert werden.",
                        ),
                    )
                }
            }
        }
    }

    fun openCreateTariffPeriod(contract: Contract, meterType: MeterType) {
        val suggestedStart = resolveSuggestedPeriodStart(contract.supplyPointId)
        overlayState.update {
            it.copy(
                tariffPeriodForm = buildNewTariffPeriodForm(
                    contractId = contract.id,
                    supplyPointId = contract.supplyPointId,
                    meterType = meterType,
                    validFrom = suggestedStart,
                ),
            )
        }
    }

    fun openEditTariffPeriod(contract: Contract, period: TariffPeriod, meterType: MeterType) {
        overlayState.update {
            it.copy(
                tariffPeriodForm = TariffPeriodFormState(
                    contractId = contract.id,
                    supplyPointId = contract.supplyPointId,
                    meterType = meterType,
                    editingPeriodId = period.id,
                    validFrom = period.validFrom,
                    validUntil = period.validUntil,
                    basePriceEurPerMonthText = GermanNumberFormat.formatInputDecimal(period.basePriceEurPerMonth),
                    monthlyPrepaymentEurText = GermanNumberFormat.formatInputDecimal(period.monthlyPrepaymentEur),
                    annualBonusEurText = if (period.annualBonusEur.compareTo(BigDecimal.ZERO) == 0) {
                        ""
                    } else {
                        GermanNumberFormat.formatInputDecimal(period.annualBonusEur)
                    },
                    workPriceCtPerKwhText = period.workPriceCtPerKwh?.let { GermanNumberFormat.formatInputDecimal(it) }.orEmpty(),
                    workPriceHtCtPerKwhText = period.workPriceHtCtPerKwh?.let { GermanNumberFormat.formatInputDecimal(it) }.orEmpty(),
                    workPriceNtCtPerKwhText = period.workPriceNtCtPerKwh?.let { GermanNumberFormat.formatInputDecimal(it) }.orEmpty(),
                    feedInTariffCtPerKwhText = period.feedInTariffCtPerKwh?.let { GermanNumberFormat.formatInputDecimal(it) }.orEmpty(),
                    gasZFactorText = period.gasZFactor?.let { GermanNumberFormat.formatInputDecimal(it) }.orEmpty(),
                    gasCalorificValueHsText = period.gasCalorificValueHs?.let { GermanNumberFormat.formatInputDecimal(it) }.orEmpty(),
                    waterPriceEurPerM3Text = period.waterPriceEurPerM3?.let { GermanNumberFormat.formatInputDecimal(it) }.orEmpty(),
                    wastewaterPriceEurPerM3Text = period.wastewaterPriceEurPerM3?.let { GermanNumberFormat.formatInputDecimal(it) }.orEmpty(),
                    excludeWastewater = period.excludeWastewater,
                ),
            )
        }
    }

    fun dismissTariffPeriodForm() {
        pendingTariffScanHandoff = null
        overlayState.update { it.copy(tariffPeriodForm = null) }
    }

    fun clearEphemeralCameraScanCache() {
        documentScanner.clearEphemeralCameraCache()
    }

    fun scanDocumentUriForPrefill(target: DocumentScanTarget, uriString: String) {
        runDocumentPrefill(target) {
            documentScanner.extractTextFromDocumentUri(uriString)
        }
    }

    fun scanCameraFileForPrefill(target: DocumentScanTarget, filePath: String) {
        runDocumentPrefill(target) {
            documentScanner.extractTextFromEphemeralCameraFile(filePath)
        }
    }

    private fun runDocumentPrefill(
        target: DocumentScanTarget,
        extract: suspend () -> DocumentExtractionOutcome,
    ) {
        when (target) {
            DocumentScanTarget.CONTRACT_FORM -> {
                if (overlayState.value.contractForm?.isScanningDocument == true) return
                overlayState.update { o ->
                    o.copy(contractForm = o.contractForm?.copy(isScanningDocument = true, scanBanner = null))
                }
            }
            DocumentScanTarget.TARIFF_PERIOD_FORM -> {
                if (overlayState.value.tariffPeriodForm?.isScanningDocument == true) return
                overlayState.update { o ->
                    o.copy(tariffPeriodForm = o.tariffPeriodForm?.copy(isScanningDocument = true, scanBanner = null))
                }
            }
        }

        viewModelScope.launch {
            val outcome = runCatching { extract() }
                .getOrElse { DocumentExtractionOutcome.Error(it.message) }

            when (outcome) {
                is DocumentExtractionOutcome.Success -> {
                    val parsed = ContractDocumentParser.parse(outcome.rawText)
                    applyParsedScanToForm(target, parsed)
                }
                DocumentExtractionOutcome.PasswordProtected ->
                    setDocumentScanBanner(target, DocumentScanBanner.PasswordProtected)
                DocumentExtractionOutcome.TooLarge ->
                    setDocumentScanBanner(target, DocumentScanBanner.TooLarge)
                DocumentExtractionOutcome.EmptyText ->
                    setDocumentScanBanner(target, DocumentScanBanner.NoMatch)
                is DocumentExtractionOutcome.Error ->
                    setDocumentScanBanner(target, DocumentScanBanner.Unreadable)
            }
        }
    }

    private fun setDocumentScanBanner(target: DocumentScanTarget, banner: DocumentScanBanner) {
        overlayState.update { o ->
            when (target) {
                DocumentScanTarget.CONTRACT_FORM -> o.copy(
                    contractForm = o.contractForm?.copy(
                        isScanningDocument = false,
                        scanBanner = banner,
                    ),
                )
                DocumentScanTarget.TARIFF_PERIOD_FORM -> o.copy(
                    tariffPeriodForm = o.tariffPeriodForm?.copy(
                        isScanningDocument = false,
                        scanBanner = banner,
                    ),
                )
            }
        }
    }

    private fun applyParsedScanToForm(
        target: DocumentScanTarget,
        parsed: ContractDocumentScanResult,
    ) {
        when (target) {
            DocumentScanTarget.CONTRACT_FORM -> {
                overlayState.update { o ->
                    val form = o.contractForm ?: return@update o
                    val meterType = resolveMeterTypeForSupplyPoint(form.supplyPointId)
                    val detectedContractFields = parsed.detectedContractFields()
                    val hasTariffForNextStep = !form.isEditMode &&
                        meterType != null &&
                        parsed.hasAnyTariffPrefill(meterType)

                    pendingTariffScanHandoff = if (hasTariffForNextStep) {
                        PendingTariffScanHandoff(
                            supplyPointId = form.supplyPointId,
                            scanResult = parsed,
                        )
                    } else {
                        null
                    }

                    val banner = if (detectedContractFields.isEmpty() && !hasTariffForNextStep) {
                        DocumentScanBanner.NoMatch
                    } else {
                        DocumentScanBanner.Prefilled(
                            detectedFields = detectedContractFields,
                            carriedOverTariffRates = hasTariffForNextStep,
                        )
                    }

                    // Only update fields that were actually detected; never overwrite/clear existing values.
                    o.copy(
                        contractForm = form.copy(
                            contractNumber = parsed.contractNumber ?: form.contractNumber,
                            billingCycleStartDayText = parsed.validFrom?.dayOfMonth?.toString()
                                ?: form.billingCycleStartDayText,
                            billingCycleStartMonthText = parsed.validFrom?.monthValue?.toString()
                                ?: form.billingCycleStartMonthText,
                            prepaymentMonthsPerYear = parsed.prepaymentMonthsPerYear
                                ?: form.prepaymentMonthsPerYear,
                            isScanningDocument = false,
                            scanBanner = banner,
                        ),
                    )
                }
            }

            DocumentScanTarget.TARIFF_PERIOD_FORM -> {
                overlayState.update { o ->
                    val form = o.tariffPeriodForm ?: return@update o
                    o.copy(tariffPeriodForm = applyTariffScanPrefill(form, parsed))
                }
            }
        }
    }

    private fun applyTariffScanPrefill(
        form: TariffPeriodFormState,
        parsed: ContractDocumentScanResult,
    ): TariffPeriodFormState {
        val detectedFields = parsed.detectedTariffFieldsFor(form.meterType)
        if (detectedFields.isEmpty()) {
            return form.copy(
                isScanningDocument = false,
                scanBanner = DocumentScanBanner.NoMatch,
            )
        }

        val fmt: (BigDecimal) -> String = GermanNumberFormat::formatInputDecimal
        var updated = form.copy(
            validFrom = parsed.validFrom ?: form.validFrom,
            validUntil = parsed.validUntil ?: form.validUntil,
            basePriceEurPerMonthText = parsed.basePriceEurPerMonth?.let(fmt) ?: form.basePriceEurPerMonthText,
            monthlyPrepaymentEurText = parsed.monthlyPrepaymentEur?.let(fmt) ?: form.monthlyPrepaymentEurText,
            isScanningDocument = false,
            scanBanner = DocumentScanBanner.Prefilled(
                detectedFields = detectedFields,
                annualBaseConverted = parsed.basePriceEurPerMonth != null && parsed.basePriceWasConvertedFromAnnual,
            ),
        )

        updated = when (form.meterType) {
            MeterType.ELECTRICITY_SINGLE,
            MeterType.HEAT_KWH,
            -> updated.copy(
                workPriceCtPerKwhText = parsed.workPriceCtPerKwh?.let(fmt) ?: updated.workPriceCtPerKwhText,
            )

            MeterType.ELECTRICITY_DUAL_HT_NT -> updated.copy(
                workPriceHtCtPerKwhText = parsed.workPriceHtCtPerKwh?.let(fmt) ?: updated.workPriceHtCtPerKwhText,
                workPriceNtCtPerKwhText = parsed.workPriceNtCtPerKwh?.let(fmt) ?: updated.workPriceNtCtPerKwhText,
            )

            MeterType.ELECTRICITY_BIDIRECTIONAL_PV -> updated.copy(
                workPriceCtPerKwhText = parsed.workPriceCtPerKwh?.let(fmt) ?: updated.workPriceCtPerKwhText,
                feedInTariffCtPerKwhText = parsed.feedInTariffCtPerKwh?.let(fmt) ?: updated.feedInTariffCtPerKwhText,
            )

            MeterType.PV_FEED_IN_ONLY -> updated.copy(
                feedInTariffCtPerKwhText = parsed.feedInTariffCtPerKwh?.let(fmt) ?: updated.feedInTariffCtPerKwhText,
            )

            MeterType.BALCONY_SOLAR -> updated.copy(
                workPriceCtPerKwhText = parsed.workPriceCtPerKwh?.let(fmt) ?: updated.workPriceCtPerKwhText,
            )

            MeterType.GAS -> updated.copy(
                workPriceCtPerKwhText = parsed.workPriceCtPerKwh?.let(fmt) ?: updated.workPriceCtPerKwhText,
                gasZFactorText = parsed.gasZFactor?.let(fmt) ?: updated.gasZFactorText,
                gasCalorificValueHsText = parsed.gasCalorificValueHs?.let(fmt) ?: updated.gasCalorificValueHsText,
            )

            MeterType.WATER_COLD,
            MeterType.WATER_HOT,
            MeterType.WATER_GARDEN,
            -> updated.copy(
                waterPriceEurPerM3Text = parsed.waterPriceEurPerM3?.let(fmt) ?: updated.waterPriceEurPerM3Text,
                wastewaterPriceEurPerM3Text = if (form.meterType == MeterType.WATER_GARDEN || form.excludeWastewater) {
                    updated.wastewaterPriceEurPerM3Text
                } else {
                    parsed.wastewaterPriceEurPerM3?.let(fmt) ?: updated.wastewaterPriceEurPerM3Text
                },
            )
        }

        return updated
    }

    fun updateTariffPeriodForm(transform: (TariffPeriodFormState) -> TariffPeriodFormState) {
        overlayState.update { overlay ->
            val form = overlay.tariffPeriodForm ?: return@update overlay
            overlay.copy(tariffPeriodForm = transform(form).copy(errorMessage = null))
        }
    }

    fun saveTariffPeriod() {
        val form = overlayState.value.tariffPeriodForm ?: return
        if (form.isSaving) return

        if (form.validUntil != null && form.validUntil.isBefore(form.validFrom)) {
            setTariffFormError("Das Enddatum darf nicht vor dem Startdatum liegen.")
            return
        }

        val isBalconySolar = form.meterType.isBalconySolar
        val basePrice = if (isBalconySolar) {
            BigDecimal.ZERO
        } else {
            parseOptionalNonNegative(form.basePriceEurPerMonthText, defaultIfBlank = BigDecimal.ZERO)
                ?: return setTariffFormError("Ungültiger Grundpreis (€/Monat).")
        }
        val prepayment = if (isBalconySolar) {
            BigDecimal.ZERO
        } else {
            parseOptionalNonNegative(form.monthlyPrepaymentEurText, defaultIfBlank = BigDecimal.ZERO)
                ?: return setTariffFormError("Ungültiger monatlicher Abschlag (€/Monat).")
        }
        val bonus = if (isBalconySolar) {
            BigDecimal.ZERO
        } else {
            parseOptionalNonNegative(form.annualBonusEurText, defaultIfBlank = BigDecimal.ZERO)
                ?: return setTariffFormError("Ungültiger Jahresbonus (€).")
        }

        var workPriceCt: BigDecimal? = null
        var workPriceHtCt: BigDecimal? = null
        var workPriceNtCt: BigDecimal? = null
        var feedInCt: BigDecimal? = null
        var gasZ: BigDecimal? = null
        var gasHs: BigDecimal? = null
        var waterPrice: BigDecimal? = null
        var wastewaterPrice: BigDecimal? = null
        var excludeWastewater = form.excludeWastewater

        when (form.meterType) {
            MeterType.ELECTRICITY_SINGLE -> {
                workPriceCt = parseRequiredNonNegative(form.workPriceCtPerKwhText)
                    ?: return setTariffFormError("Bitte einen gültigen Arbeitspreis (ct/kWh) eingeben.")
            }

            MeterType.ELECTRICITY_DUAL_HT_NT -> {
                workPriceHtCt = parseRequiredNonNegative(form.workPriceHtCtPerKwhText)
                    ?: return setTariffFormError("Bitte einen gültigen HT-Arbeitspreis (ct/kWh) eingeben.")
                workPriceNtCt = parseRequiredNonNegative(form.workPriceNtCtPerKwhText)
                    ?: return setTariffFormError("Bitte einen gültigen NT-Arbeitspreis (ct/kWh) eingeben.")
            }

            MeterType.ELECTRICITY_BIDIRECTIONAL_PV -> {
                workPriceCt = parseRequiredNonNegative(form.workPriceCtPerKwhText)
                    ?: return setTariffFormError("Bitte einen gültigen Bezugs-Arbeitspreis (ct/kWh) eingeben.")
                if (form.feedInTariffCtPerKwhText.isNotBlank()) {
                    feedInCt = parseRequiredNonNegative(form.feedInTariffCtPerKwhText)
                        ?: return setTariffFormError("Ungültige Einspeisevergütung (ct/kWh).")
                }
            }

            MeterType.PV_FEED_IN_ONLY -> {
                feedInCt = parseRequiredNonNegative(form.feedInTariffCtPerKwhText)
                    ?: return setTariffFormError("Bitte eine gültige Einspeisevergütung (ct/kWh) eingeben.")
            }

            MeterType.BALCONY_SOLAR -> {
                workPriceCt = parseRequiredNonNegative(form.workPriceCtPerKwhText)
                    ?: return setTariffFormError("Bitte einen gültigen Spar-Strompreis (ct/kWh) eingeben.")
            }

            MeterType.GAS -> {
                workPriceCt = parseRequiredNonNegative(form.workPriceCtPerKwhText)
                    ?: return setTariffFormError("Bitte einen gültigen Gas-Arbeitspreis (ct/kWh) eingeben.")
                gasZ = parseRequiredPositive(form.gasZFactorText)
                    ?: return setTariffFormError("Bitte eine gültige Zustandszahl z > 0 eingeben (z. B. 0,95).")
                gasHs = parseRequiredPositive(form.gasCalorificValueHsText)
                    ?: return setTariffFormError("Bitte einen gültigen Brennwert H_s > 0 eingeben (z. B. 11,2).")
            }

            MeterType.HEAT_KWH -> {
                workPriceCt = parseRequiredNonNegative(form.workPriceCtPerKwhText)
                    ?: return setTariffFormError("Bitte einen gültigen Arbeitspreis (ct/kWh) eingeben.")
            }

            MeterType.WATER_COLD,
            MeterType.WATER_HOT,
            MeterType.WATER_GARDEN,
            -> {
                waterPrice = parseRequiredNonNegative(form.waterPriceEurPerM3Text)
                    ?: return setTariffFormError("Bitte einen gültigen Frischwasserpreis (€/m³) eingeben.")
                if (form.meterType == MeterType.WATER_GARDEN) {
                    excludeWastewater = form.excludeWastewater
                }
                if (!excludeWastewater && form.wastewaterPriceEurPerM3Text.isNotBlank()) {
                    wastewaterPrice = parseRequiredNonNegative(form.wastewaterPriceEurPerM3Text)
                        ?: return setTariffFormError("Ungültiger Abwasserpreis (€/m³).")
                }
            }
        }

        val candidate = TariffPeriod(
            id = form.editingPeriodId ?: 0L,
            contractId = form.contractId,
            validFrom = form.validFrom,
            validUntil = form.validUntil,
            basePriceEurPerMonth = basePrice,
            monthlyPrepaymentEur = prepayment,
            annualBonusEur = bonus,
            workPriceCtPerKwh = workPriceCt,
            workPriceHtCtPerKwh = workPriceHtCt,
            workPriceNtCtPerKwh = workPriceNtCt,
            feedInTariffCtPerKwh = feedInCt,
            gasZFactor = gasZ,
            gasCalorificValueHs = gasHs,
            waterPriceEurPerM3 = waterPrice,
            wastewaterPriceEurPerM3 = wastewaterPrice,
            excludeWastewater = excludeWastewater,
        )

        // Validate against overlapping tariff periods across ALL contracts of this supply point
        val simulatedContracts = buildSimulatedContractsForValidation(
            supplyPointId = form.supplyPointId,
            candidate = candidate,
        )
        val (_, overlaps) = TariffCostCalculator.resolveAndValidatePeriods(simulatedContracts)
        if (overlaps.isNotEmpty()) {
            val firstOverlap = overlaps.first()
            setTariffFormError(
                "Zeitraum überschneidet sich ab ${GermanNumberFormat.formatDate(firstOverlap.overlapStart)} mit einer bestehenden Tarifperiode. Bitte vorherige Periode zuerst beenden.",
            )
            return
        }

        overlayState.update { o -> o.copy(tariffPeriodForm = form.copy(isSaving = true, errorMessage = null)) }

        viewModelScope.launch {
            runCatching {
                val resolvedContractId = if (isBalconySolar && form.contractId == 0L) {
                    val existing = latestContracts.value
                        .firstOrNull { it.contract.supplyPointId == form.supplyPointId && it.contract.isActive }
                        ?.contract
                    existing?.id ?: contractRepository.upsertContract(
                        Contract(
                            supplyPointId = form.supplyPointId,
                            providerName = "Balcony Solar",
                            tariffName = "Savings Rate",
                            billingCycleStartMonth = 1,
                            billingCycleStartDay = 1,
                            prepaymentMonthsPerYear = 12,
                            isActive = true,
                            createdAtEpochMillis = timeProvider.nowEpochMillis(),
                        ),
                    )
                } else {
                    form.contractId
                }
                contractRepository.upsertTariffPeriod(candidate.copy(contractId = resolvedContractId))
            }.onSuccess {
                overlayState.update { it.copy(tariffPeriodForm = null) }
                _events.emit(
                    ContractsEvent.ShowSnackbar(
                        when {
                            isBalconySolar && form.isEditMode -> "Spar-Satz aktualisiert."
                            isBalconySolar -> "Spar-Satz gespeichert."
                            form.isEditMode -> "Tarifperiode aktualisiert."
                            else -> "Tarifperiode gespeichert."
                        },
                    ),
                )
            }.onFailure { error ->
                overlayState.update { o ->
                    o.copy(
                        tariffPeriodForm = o.tariffPeriodForm?.copy(
                            isSaving = false,
                            errorMessage = error.message ?: "Tarifperiode konnte nicht gespeichert werden.",
                        ),
                    )
                }
            }
        }
    }

    fun requestDeleteContract(contract: Contract) {
        overlayState.update { it.copy(pendingDeleteContract = contract) }
    }

    fun dismissDeleteContract() {
        overlayState.update { it.copy(pendingDeleteContract = null) }
    }

    fun confirmDeleteContract() {
        val target = overlayState.value.pendingDeleteContract ?: return
        overlayState.update { it.copy(pendingDeleteContract = null) }
        viewModelScope.launch {
            runCatching {
                contractRepository.deleteContract(target.id)
            }.onSuccess {
                _events.emit(ContractsEvent.ShowSnackbar("Vertrag gelöscht."))
            }.onFailure { error ->
                _events.emit(ContractsEvent.ShowSnackbar(error.message ?: "Löschen fehlgeschlagen."))
            }
        }
    }

    fun requestDeletePeriod(period: TariffPeriod) {
        overlayState.update { it.copy(pendingDeletePeriod = period) }
    }

    fun dismissDeletePeriod() {
        overlayState.update { it.copy(pendingDeletePeriod = null) }
    }

    fun confirmDeletePeriod() {
        val target = overlayState.value.pendingDeletePeriod ?: return
        overlayState.update { it.copy(pendingDeletePeriod = null) }
        val parentContract = latestContracts.value.firstOrNull { it.contract.id == target.contractId }
        val isLastBalconySolarPeriod = parentContract != null &&
            resolveMeterTypeForSupplyPoint(parentContract.contract.supplyPointId)?.isBalconySolar == true &&
            parentContract.tariffPeriods.count { it.id != target.id } == 0
        viewModelScope.launch {
            runCatching {
                contractRepository.deleteTariffPeriod(target.id)
                if (isLastBalconySolarPeriod) {
                    contractRepository.deleteContract(parentContract.contract.id)
                }
            }.onSuccess {
                _events.emit(ContractsEvent.ShowSnackbar("Tarifperiode gelöscht."))
            }.onFailure { error ->
                _events.emit(ContractsEvent.ShowSnackbar(error.message ?: "Löschen fehlgeschlagen."))
            }
        }
    }

    private fun buildNewTariffPeriodForm(
        contractId: Long,
        supplyPointId: Long,
        meterType: MeterType,
        validFrom: LocalDate,
    ): TariffPeriodFormState = TariffPeriodFormState(
        contractId = contractId,
        supplyPointId = supplyPointId,
        meterType = meterType,
        validFrom = validFrom,
        excludeWastewater = meterType.excludeWastewaterByDefault,
    )

    private fun resolveMeterTypeForSupplyPoint(supplyPointId: Long): MeterType? {
        val spMeters = latestMeters.value.filter { it.meter.supplyPointId == supplyPointId }
        return (spMeters.firstOrNull { it.meter.isActive } ?: spMeters.firstOrNull())?.meter?.meterType
    }

    private fun resolveSuggestedPeriodStart(supplyPointId: Long): LocalDate {
        val existingPeriods = latestContracts.value
            .filter { it.contract.supplyPointId == supplyPointId }
            .flatMap { it.tariffPeriods }
        val latestEnd = existingPeriods.mapNotNull { it.validUntil }.maxOrNull()
        return if (latestEnd != null) {
            latestEnd.plusDays(1)
        } else {
            LocalDate.of(timeProvider.today().year, 1, 1)
        }
    }

    private fun buildSimulatedContractsForValidation(
        supplyPointId: Long,
        candidate: TariffPeriod,
    ): List<ContractWithPeriods> {
        val spContracts = latestContracts.value.filter { it.contract.supplyPointId == supplyPointId }
        val hasTargetContract = spContracts.any { it.contract.id == candidate.contractId }
        val updated = spContracts.map { cwp ->
            if (cwp.contract.id == candidate.contractId) {
                val filtered = cwp.tariffPeriods.filter { existing ->
                    candidate.id == 0L || existing.id != candidate.id
                }
                cwp.copy(tariffPeriods = filtered + candidate)
            } else {
                cwp
            }
        }
        return if (hasTargetContract) {
            updated
        } else {
            updated + ContractWithPeriods(
                contract = Contract(
                    id = candidate.contractId,
                    supplyPointId = supplyPointId,
                    providerName = "",
                    tariffName = "",
                    createdAtEpochMillis = 0L,
                ),
                tariffPeriods = listOf(candidate),
            )
        }
    }

    private fun setTariffFormError(message: String) {
        overlayState.update { overlay ->
            val form = overlay.tariffPeriodForm ?: return@update overlay
            overlay.copy(tariffPeriodForm = form.copy(errorMessage = message))
        }
    }

    private fun parseOptionalNonNegative(raw: String, defaultIfBlank: BigDecimal): BigDecimal? {
        if (raw.isBlank()) return defaultIfBlank
        val parsed = GermanNumberFormat.parseDecimal(raw) ?: return null
        return if (parsed < BigDecimal.ZERO) null else parsed
    }

    private fun parseRequiredNonNegative(raw: String): BigDecimal? {
        if (raw.isBlank()) return null
        val parsed = GermanNumberFormat.parseDecimal(raw) ?: return null
        return if (parsed < BigDecimal.ZERO) null else parsed
    }

    private fun parseRequiredPositive(raw: String): BigDecimal? {
        if (raw.isBlank()) return null
        val parsed = GermanNumberFormat.parseDecimal(raw) ?: return null
        return if (parsed <= BigDecimal.ZERO) null else parsed
    }

    private fun buildTimelinesByRole(
        supplyPointMeters: List<MeterWithRegisters>,
        readingsByRegisterId: Map<Long, List<Reading>>,
    ): Map<RegisterRole, ConsumptionTimeline> {
        val segmentsByRole = mutableMapOf<RegisterRole, MutableList<RegisterReadingSegment>>()
        for (mwr in supplyPointMeters) {
            for (reg in mwr.registers) {
                val seg = RegisterReadingSegment(
                    registerId = reg.id,
                    role = reg.role,
                    unit = reg.unit,
                    rolloverDigits = reg.effectiveRolloverDigits(mwr.meter.rolloverDigits),
                    readings = readingsByRegisterId[reg.id].orEmpty(),
                )
                segmentsByRole.getOrPut(reg.role) { mutableListOf() }.add(seg)
            }
        }
        return segmentsByRole.mapValues { (role, segments) ->
            ConsumptionInterpolator.buildTimeline(segments, role.unit)
        }
    }
}
