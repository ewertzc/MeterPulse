package com.meterpulse.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.math.BigDecimal
import java.time.LocalDate

@Entity(
    tableName = "tariff_periods",
    foreignKeys = [
        ForeignKey(
            entity = ContractEntity::class,
            parentColumns = ["id"],
            childColumns = ["contract_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["contract_id"]),
        Index(value = ["contract_id", "valid_from", "valid_until"]),
    ],
)
data class TariffPeriodEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "contract_id")
    val contractId: Long,
    @ColumnInfo(name = "valid_from")
    val validFrom: LocalDate,
    @ColumnInfo(name = "valid_until")
    val validUntil: LocalDate? = null,
    @ColumnInfo(name = "base_price_eur_per_month")
    val basePriceEurPerMonth: BigDecimal = BigDecimal.ZERO,
    @ColumnInfo(name = "monthly_prepayment_eur")
    val monthlyPrepaymentEur: BigDecimal = BigDecimal.ZERO,
    @ColumnInfo(name = "annual_bonus_eur")
    val annualBonusEur: BigDecimal = BigDecimal.ZERO,
    @ColumnInfo(name = "work_price_ct_per_kwh")
    val workPriceCtPerKwh: BigDecimal? = null,
    @ColumnInfo(name = "work_price_ht_ct_per_kwh")
    val workPriceHtCtPerKwh: BigDecimal? = null,
    @ColumnInfo(name = "work_price_nt_ct_per_kwh")
    val workPriceNtCtPerKwh: BigDecimal? = null,
    @ColumnInfo(name = "feed_in_tariff_ct_per_kwh")
    val feedInTariffCtPerKwh: BigDecimal? = null,
    @ColumnInfo(name = "gas_z_factor")
    val gasZFactor: BigDecimal? = null,
    @ColumnInfo(name = "gas_calorific_value_hs")
    val gasCalorificValueHs: BigDecimal? = null,
    @ColumnInfo(name = "water_price_eur_per_m3")
    val waterPriceEurPerM3: BigDecimal? = null,
    @ColumnInfo(name = "wastewater_price_eur_per_m3")
    val wastewaterPriceEurPerM3: BigDecimal? = null,
    @ColumnInfo(name = "exclude_wastewater")
    val excludeWastewater: Boolean = false,
)
