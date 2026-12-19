package com.meterpulse.app.domain.ocr

import com.meterpulse.app.domain.model.MeterType
import java.math.BigDecimal
import java.time.LocalDate

enum class ExtractedContractField {
    CONTRACT_NUMBER,
    METER_NUMBER,
    VALID_FROM,
    VALID_UNTIL,
    WORK_PRICE,
    WORK_PRICE_HT,
    WORK_PRICE_NT,
    FEED_IN_TARIFF,
    WATER_PRICE,
    WASTEWATER_PRICE,
    GAS_Z_FACTOR,
    GAS_CALORIFIC_VALUE_HS,
    BASE_PRICE,
    MONTHLY_PREPAYMENT,
    PREPAYMENT_MONTHS_PER_YEAR,
}

/**
 * Structured, optional field suggestions extracted deterministically from on-device OCR text
 * of a utility contract letter, price-adjustment notice, or annual bill.
 *
 * All values are prefill suggestions only and must always be reviewed by the user before saving.
 */
data class ContractDocumentScanResult(
    val contractNumber: String? = null,
    val meterNumber: String? = null,
    val validFrom: LocalDate? = null,
    val validUntil: LocalDate? = null,
    val workPriceCtPerKwh: BigDecimal? = null,
    val workPriceHtCtPerKwh: BigDecimal? = null,
    val workPriceNtCtPerKwh: BigDecimal? = null,
    val feedInTariffCtPerKwh: BigDecimal? = null,
    val waterPriceEurPerM3: BigDecimal? = null,
    val wastewaterPriceEurPerM3: BigDecimal? = null,
    val gasZFactor: BigDecimal? = null,
    val gasCalorificValueHs: BigDecimal? = null,
    val basePriceEurPerMonth: BigDecimal? = null,
    val basePriceWasConvertedFromAnnual: Boolean = false,
    val monthlyPrepaymentEur: BigDecimal? = null,
    val prepaymentMonthsPerYear: Int? = null,
) {
    /**
     * Returns which fields are relevant for the given [MeterType] tariff period form.
     */
    fun detectedTariffFieldsFor(meterType: MeterType): List<ExtractedContractField> = buildList {
        if (validFrom != null) add(ExtractedContractField.VALID_FROM)
        if (validUntil != null) add(ExtractedContractField.VALID_UNTIL)
        when (meterType) {
            MeterType.ELECTRICITY_SINGLE,
            MeterType.HEAT_KWH,
            -> {
                if (workPriceCtPerKwh != null) add(ExtractedContractField.WORK_PRICE)
            }

            MeterType.ELECTRICITY_DUAL_HT_NT -> {
                if (workPriceHtCtPerKwh != null) add(ExtractedContractField.WORK_PRICE_HT)
                if (workPriceNtCtPerKwh != null) add(ExtractedContractField.WORK_PRICE_NT)
            }

            MeterType.ELECTRICITY_BIDIRECTIONAL_PV -> {
                if (workPriceCtPerKwh != null) add(ExtractedContractField.WORK_PRICE)
                if (feedInTariffCtPerKwh != null) add(ExtractedContractField.FEED_IN_TARIFF)
            }

            MeterType.PV_FEED_IN_ONLY -> {
                if (feedInTariffCtPerKwh != null) add(ExtractedContractField.FEED_IN_TARIFF)
            }

            MeterType.BALCONY_SOLAR -> {
                if (workPriceCtPerKwh != null) add(ExtractedContractField.WORK_PRICE)
            }

            MeterType.GAS -> {
                if (workPriceCtPerKwh != null) add(ExtractedContractField.WORK_PRICE)
                if (gasZFactor != null) add(ExtractedContractField.GAS_Z_FACTOR)
                if (gasCalorificValueHs != null) add(ExtractedContractField.GAS_CALORIFIC_VALUE_HS)
            }

            MeterType.WATER_COLD,
            MeterType.WATER_HOT,
            MeterType.WATER_GARDEN,
            -> {
                if (waterPriceEurPerM3 != null) add(ExtractedContractField.WATER_PRICE)
                if (meterType != MeterType.WATER_GARDEN && wastewaterPriceEurPerM3 != null) {
                    add(ExtractedContractField.WASTEWATER_PRICE)
                }
            }
        }
        if (basePriceEurPerMonth != null) add(ExtractedContractField.BASE_PRICE)
        if (monthlyPrepaymentEur != null) add(ExtractedContractField.MONTHLY_PREPAYMENT)
    }

    /**
     * Returns which fields are relevant for the Contract creation/edit form.
     */
    fun detectedContractFields(): List<ExtractedContractField> = buildList {
        if (contractNumber != null) add(ExtractedContractField.CONTRACT_NUMBER)
        if (validFrom != null) add(ExtractedContractField.VALID_FROM)
        if (prepaymentMonthsPerYear != null) add(ExtractedContractField.PREPAYMENT_MONTHS_PER_YEAR)
    }

    fun hasAnyTariffPrefill(meterType: MeterType): Boolean =
        detectedTariffFieldsFor(meterType).isNotEmpty()
}

/**
 * Pure-Kotlin outcome returned by an on-device document text extractor (PDF or photo).
 */
sealed interface DocumentExtractionOutcome {
    data class Success(
        val rawText: String,
        val pageCount: Int,
    ) : DocumentExtractionOutcome

    data object PasswordProtected : DocumentExtractionOutcome
    data object TooLarge : DocumentExtractionOutcome
    data object EmptyText : DocumentExtractionOutcome
    data class Error(val message: String? = null) : DocumentExtractionOutcome
}

/**
 * Ephemeral on-device scanner contract (implemented in `data/ocr` using native `PdfRenderer`
 * and bundled ML Kit Text Recognition; zero network calls, zero persistent file storage).
 */
interface ContractDocumentScanner {
    suspend fun extractTextFromDocumentUri(uriString: String): DocumentExtractionOutcome
    suspend fun extractTextFromEphemeralCameraFile(filePath: String): DocumentExtractionOutcome
    fun clearEphemeralCameraCache()
}
