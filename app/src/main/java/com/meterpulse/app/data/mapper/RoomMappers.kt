package com.meterpulse.app.data.mapper

import com.meterpulse.app.data.local.entity.ContractEntity
import com.meterpulse.app.data.local.entity.MeterEntity
import com.meterpulse.app.data.local.entity.MeterRegisterEntity
import com.meterpulse.app.data.local.entity.MeterReplacementRegisterEntity
import com.meterpulse.app.data.local.entity.ReadingEntity
import com.meterpulse.app.data.local.entity.SupplyPointEntity
import com.meterpulse.app.data.local.entity.TariffPeriodEntity
import com.meterpulse.app.data.local.relation.ContractWithPeriodsRelation
import com.meterpulse.app.data.local.relation.MeterReplacementWithRegistersRelation
import com.meterpulse.app.data.local.relation.MeterWithRegistersRelation
import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterReplacement
import com.meterpulse.app.domain.model.MeterReplacementRegisterLink
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.SupplyPoint
import com.meterpulse.app.domain.model.TariffPeriod

fun SupplyPointEntity.toDomain(): SupplyPoint = SupplyPoint(
    id = id,
    name = name,
    primaryMedium = primaryMedium,
    createdAtEpochMillis = createdAtEpochMillis,
)

fun MeterEntity.toDomain(): Meter = Meter(
    id = id,
    supplyPointId = supplyPointId,
    name = name,
    meterType = meterType,
    meterNumber = meterNumber,
    location = location,
    rolloverDigits = rolloverDigits,
    installedOn = installedOn,
    removedOn = removedOn,
    isActive = isActive,
    createdAtEpochMillis = createdAtEpochMillis,
)

fun Meter.toEntity(): MeterEntity = MeterEntity(
    id = id,
    supplyPointId = supplyPointId,
    name = name,
    meterType = meterType,
    meterNumber = meterNumber,
    location = location,
    rolloverDigits = rolloverDigits,
    installedOn = installedOn,
    removedOn = removedOn,
    isActive = isActive,
    createdAtEpochMillis = createdAtEpochMillis,
)

fun MeterRegisterEntity.toDomain(): MeterRegister = MeterRegister(
    id = id,
    meterId = meterId,
    role = role,
    obisCode = obisCode,
    medium = medium,
    unit = unit,
    rolloverDigits = rolloverDigits,
    sortOrder = sortOrder,
)

fun MeterWithRegistersRelation.toDomain(): MeterWithRegisters = MeterWithRegisters(
    meter = meter.toDomain(),
    registers = registers.sortedBy { it.sortOrder }.map { it.toDomain() },
)

fun ReadingEntity.toDomain(): Reading = Reading(
    id = id,
    registerId = registerId,
    readingDate = readingDate,
    recordedAtEpochMillis = recordedAtEpochMillis,
    value = value,
    kind = readingKind,
    isRollover = isRollover,
    note = note,
    reportedToProvider = reportedToProvider,
    photoPath = photoPath,
)

fun Reading.toEntity(): ReadingEntity = ReadingEntity(
    id = id,
    registerId = registerId,
    readingDate = readingDate,
    recordedAtEpochMillis = recordedAtEpochMillis,
    value = value,
    readingKind = kind,
    isRollover = isRollover,
    note = note,
    reportedToProvider = reportedToProvider,
    photoPath = photoPath,
)

fun MeterReplacementRegisterEntity.toDomain(): MeterReplacementRegisterLink =
    MeterReplacementRegisterLink(
        id = id,
        replacementId = replacementId,
        oldRegisterId = oldRegisterId,
        oldClosingReadingId = oldClosingReadingId,
        oldClosingValue = oldClosingValue,
        newRegisterId = newRegisterId,
        newOpeningReadingId = newOpeningReadingId,
        newOpeningValue = newOpeningValue,
    )

fun MeterReplacementWithRegistersRelation.toDomain(): MeterReplacement = MeterReplacement(
    id = replacement.id,
    supplyPointId = replacement.supplyPointId,
    oldMeterId = replacement.oldMeterId,
    newMeterId = replacement.newMeterId,
    removedOn = replacement.removedOn,
    installedOn = replacement.installedOn,
    note = replacement.note,
    registerLinks = registerLinks.map { it.toDomain() },
)

fun ContractEntity.toDomain(): Contract = Contract(
    id = id,
    supplyPointId = supplyPointId,
    providerName = providerName,
    tariffName = tariffName,
    contractNumber = contractNumber,
    billingCycleStartMonth = billingCycleStartMonth,
    billingCycleStartDay = billingCycleStartDay,
    prepaymentMonthsPerYear = prepaymentMonthsPerYear,
    isActive = isActive,
    notes = notes,
    createdAtEpochMillis = createdAtEpochMillis,
)

fun Contract.toEntity(): ContractEntity = ContractEntity(
    id = id,
    supplyPointId = supplyPointId,
    providerName = providerName,
    tariffName = tariffName,
    contractNumber = contractNumber,
    billingCycleStartMonth = billingCycleStartMonth,
    billingCycleStartDay = billingCycleStartDay,
    prepaymentMonthsPerYear = prepaymentMonthsPerYear,
    isActive = isActive,
    notes = notes,
    createdAtEpochMillis = createdAtEpochMillis,
)

fun TariffPeriodEntity.toDomain(): TariffPeriod = TariffPeriod(
    id = id,
    contractId = contractId,
    validFrom = validFrom,
    validUntil = validUntil,
    basePriceEurPerMonth = basePriceEurPerMonth,
    monthlyPrepaymentEur = monthlyPrepaymentEur,
    annualBonusEur = annualBonusEur,
    workPriceCtPerKwh = workPriceCtPerKwh,
    workPriceHtCtPerKwh = workPriceHtCtPerKwh,
    workPriceNtCtPerKwh = workPriceNtCtPerKwh,
    feedInTariffCtPerKwh = feedInTariffCtPerKwh,
    gasZFactor = gasZFactor,
    gasCalorificValueHs = gasCalorificValueHs,
    waterPriceEurPerM3 = waterPriceEurPerM3,
    wastewaterPriceEurPerM3 = wastewaterPriceEurPerM3,
    excludeWastewater = excludeWastewater,
)

fun TariffPeriod.toEntity(): TariffPeriodEntity = TariffPeriodEntity(
    id = id,
    contractId = contractId,
    validFrom = validFrom,
    validUntil = validUntil,
    basePriceEurPerMonth = basePriceEurPerMonth,
    monthlyPrepaymentEur = monthlyPrepaymentEur,
    annualBonusEur = annualBonusEur,
    workPriceCtPerKwh = workPriceCtPerKwh,
    workPriceHtCtPerKwh = workPriceHtCtPerKwh,
    workPriceNtCtPerKwh = workPriceNtCtPerKwh,
    feedInTariffCtPerKwh = feedInTariffCtPerKwh,
    gasZFactor = gasZFactor,
    gasCalorificValueHs = gasCalorificValueHs,
    waterPriceEurPerM3 = waterPriceEurPerM3,
    wastewaterPriceEurPerM3 = wastewaterPriceEurPerM3,
    excludeWastewater = excludeWastewater,
)

fun ContractWithPeriodsRelation.toDomain(): ContractWithPeriods = ContractWithPeriods(
    contract = contract.toDomain(),
    tariffPeriods = tariffPeriods.sortedBy { it.validFrom }.map { it.toDomain() },
)
