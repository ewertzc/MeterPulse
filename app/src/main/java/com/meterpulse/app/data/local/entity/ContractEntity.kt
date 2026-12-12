package com.meterpulse.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "contracts",
    foreignKeys = [
        ForeignKey(
            entity = SupplyPointEntity::class,
            parentColumns = ["id"],
            childColumns = ["supply_point_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["supply_point_id"]),
        Index(value = ["is_active"]),
    ],
)
data class ContractEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "supply_point_id")
    val supplyPointId: Long,
    @ColumnInfo(name = "provider_name")
    val providerName: String,
    @ColumnInfo(name = "tariff_name")
    val tariffName: String,
    @ColumnInfo(name = "contract_number")
    val contractNumber: String? = null,
    @ColumnInfo(name = "billing_cycle_start_month")
    val billingCycleStartMonth: Int = 1,
    @ColumnInfo(name = "billing_cycle_start_day")
    val billingCycleStartDay: Int = 1,
    @ColumnInfo(name = "prepayment_months_per_year")
    val prepaymentMonthsPerYear: Int = 12,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "created_at_epoch_millis")
    val createdAtEpochMillis: Long,
)
