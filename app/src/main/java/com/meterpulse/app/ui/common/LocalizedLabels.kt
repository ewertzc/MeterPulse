package com.meterpulse.app.ui.common

import android.content.res.Resources
import androidx.annotation.StringRes
import com.meterpulse.app.R
import java.util.Locale
import com.meterpulse.app.domain.analytics.AnalyticsGranularity
import com.meterpulse.app.domain.analytics.AnalyticsMetric
import com.meterpulse.app.domain.homeassistant.HaSkippedReason
import com.meterpulse.app.domain.homeassistant.HaSyncErrorCode
import com.meterpulse.app.domain.homeassistant.HaTokenValidationError
import com.meterpulse.app.domain.homeassistant.HaUrlValidationError
import com.meterpulse.app.domain.math.PrepaymentTrafficLight
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.ThemeMode
import com.meterpulse.app.domain.model.UtilityMedium
import com.meterpulse.app.domain.report.HandoverReason

@StringRes
fun AnalyticsGranularity.labelRes(): Int = when (this) {
    AnalyticsGranularity.MONTHLY -> R.string.analytics_granularity_monthly
    AnalyticsGranularity.QUARTERLY -> R.string.analytics_granularity_quarterly
    AnalyticsGranularity.YEARLY -> R.string.analytics_granularity_yearly
}

@StringRes
fun AnalyticsMetric.labelRes(): Int = when (this) {
    AnalyticsMetric.CONSUMPTION -> R.string.analytics_metric_consumption
    AnalyticsMetric.COST -> R.string.analytics_metric_cost
}

@StringRes
fun PrepaymentTrafficLight.labelRes(): Int = when (this) {
    PrepaymentTrafficLight.CREDIT -> R.string.ampel_status_credit
    PrepaymentTrafficLight.ON_TRACK -> R.string.ampel_status_on_track
    PrepaymentTrafficLight.DEFICIT -> R.string.ampel_status_deficit
    PrepaymentTrafficLight.INSUFFICIENT_DATA -> R.string.ampel_status_insufficient_data
    PrepaymentTrafficLight.NO_CONTRACT_DATA -> R.string.ampel_status_no_contract
    PrepaymentTrafficLight.INCOMPLETE_TARIFF_DATA -> R.string.ampel_status_incomplete_tariff
}

@StringRes
fun UtilityMedium.labelRes(): Int = when (this) {
    UtilityMedium.ELECTRICITY -> R.string.medium_electricity
    UtilityMedium.PV_FEED_IN -> R.string.medium_pv_feed_in
    UtilityMedium.GAS -> R.string.medium_gas
    UtilityMedium.HEAT -> R.string.medium_heat
    UtilityMedium.WATER -> R.string.medium_water
}

@StringRes
fun MeterType.labelRes(): Int = when (this) {
    MeterType.ELECTRICITY_SINGLE -> R.string.meter_type_electricity_single
    MeterType.ELECTRICITY_DUAL_HT_NT -> R.string.meter_type_electricity_dual
    MeterType.ELECTRICITY_BIDIRECTIONAL_PV -> R.string.meter_type_electricity_pv
    MeterType.PV_FEED_IN_ONLY -> R.string.meter_type_pv_only
    MeterType.BALCONY_SOLAR -> R.string.meter_type_balcony_solar
    MeterType.GAS -> R.string.meter_type_gas
    MeterType.HEAT_KWH -> R.string.meter_type_heat
    MeterType.WATER_COLD -> R.string.meter_type_water_cold
    MeterType.WATER_HOT -> R.string.meter_type_water_hot
    MeterType.WATER_GARDEN -> R.string.meter_type_water_garden
}

@StringRes
fun RegisterRole.labelRes(): Int = when (this) {
    RegisterRole.SINGLE_TARIFF -> R.string.register_role_single_tariff
    RegisterRole.HIGH_TARIFF_HT -> R.string.register_role_ht
    RegisterRole.LOW_TARIFF_NT -> R.string.register_role_nt
    RegisterRole.GRID_IMPORT -> R.string.register_role_grid_import
    RegisterRole.PV_FEED_IN -> R.string.register_role_pv_feed_in
    RegisterRole.SOLAR_GENERATION -> R.string.register_role_solar_generation
    RegisterRole.GAS_VOLUME -> R.string.register_role_gas_volume
    RegisterRole.HEAT_ENERGY -> R.string.register_role_heat_energy
    RegisterRole.WATER_VOLUME -> R.string.register_role_water_volume
}

@StringRes
fun RegisterRole.shortLabelRes(): Int = when (this) {
    RegisterRole.SINGLE_TARIFF -> R.string.register_role_short_import
    RegisterRole.HIGH_TARIFF_HT -> R.string.register_role_short_ht
    RegisterRole.LOW_TARIFF_NT -> R.string.register_role_short_nt
    RegisterRole.GRID_IMPORT -> R.string.register_role_short_import
    RegisterRole.PV_FEED_IN -> R.string.register_role_short_feed_in
    RegisterRole.SOLAR_GENERATION -> R.string.register_role_short_solar
    RegisterRole.GAS_VOLUME -> R.string.register_role_short_gas
    RegisterRole.HEAT_ENERGY -> R.string.register_role_short_heat
    RegisterRole.WATER_VOLUME -> R.string.register_role_short_water
}

@StringRes
fun HandoverReason.labelRes(): Int = when (this) {
    HandoverReason.MOVE_IN -> R.string.handover_reason_move_in
    HandoverReason.MOVE_OUT -> R.string.handover_reason_move_out
    HandoverReason.METER_REPLACEMENT -> R.string.handover_reason_meter_replacement
    HandoverReason.GENERAL -> R.string.handover_reason_general
}

@StringRes
fun ThemeMode.labelRes(): Int = when (this) {
    ThemeMode.SYSTEM -> R.string.theme_mode_system
    ThemeMode.DAYLIGHT -> R.string.theme_mode_daylight
    ThemeMode.AMOLED_DARK -> R.string.theme_mode_amoled_dark
}

@StringRes
fun HaUrlValidationError.labelRes(): Int = when (this) {
    HaUrlValidationError.EMPTY -> R.string.ha_url_err_empty
    HaUrlValidationError.TOO_LONG -> R.string.ha_url_err_too_long
    HaUrlValidationError.UNSUPPORTED_SCHEME -> R.string.ha_url_err_scheme
    HaUrlValidationError.INVALID_SYNTAX -> R.string.ha_url_err_syntax
    HaUrlValidationError.CREDENTIALS_NOT_ALLOWED -> R.string.ha_url_err_credentials
    HaUrlValidationError.QUERY_OR_FRAGMENT_NOT_ALLOWED -> R.string.ha_url_err_query
    HaUrlValidationError.MISSING_HOST -> R.string.ha_url_err_host
    HaUrlValidationError.INVALID_PORT -> R.string.ha_url_err_port
    HaUrlValidationError.PUBLIC_HTTP_NOT_ALLOWED -> R.string.ha_url_err_public_http
}

@StringRes
fun HaTokenValidationError.labelRes(): Int = when (this) {
    HaTokenValidationError.EMPTY -> R.string.ha_token_err_empty
    HaTokenValidationError.TOO_SHORT -> R.string.ha_token_err_too_short
    HaTokenValidationError.TOO_LONG -> R.string.ha_token_err_too_long
    HaTokenValidationError.CONTAINS_WHITESPACE_OR_CONTROL -> R.string.ha_token_err_invalid_chars
}

fun HaSyncErrorCode.toLocalizedMessage(resources: Resources, detail: String? = null): String {
    val base = when (this) {
        HaSyncErrorCode.NONE -> ""
        HaSyncErrorCode.NOT_ENABLED -> resources.getString(R.string.ha_err_not_enabled)
        HaSyncErrorCode.INVALID_URL -> resources.getString(R.string.ha_err_invalid_url)
        HaSyncErrorCode.TOKEN_MISSING -> resources.getString(R.string.ha_err_token_missing)
        HaSyncErrorCode.TOKEN_CORRUPTED -> resources.getString(R.string.ha_err_token_corrupted)
        HaSyncErrorCode.UNAUTHORIZED -> resources.getString(R.string.ha_err_unauthorized)
        HaSyncErrorCode.FORBIDDEN -> resources.getString(R.string.ha_err_forbidden)
        HaSyncErrorCode.NOT_FOUND -> resources.getString(R.string.ha_err_not_found)
        HaSyncErrorCode.HTTP_ERROR -> resources.getString(R.string.ha_err_http, detail ?: "")
        HaSyncErrorCode.TIMEOUT -> resources.getString(R.string.ha_err_timeout)
        HaSyncErrorCode.UNREACHABLE -> resources.getString(R.string.ha_err_unreachable)
        HaSyncErrorCode.CLEARTEXT_BLOCKED -> resources.getString(R.string.ha_err_cleartext_blocked)
        HaSyncErrorCode.TLS_ERROR -> resources.getString(R.string.ha_err_tls)
        HaSyncErrorCode.RESPONSE_TOO_LARGE -> resources.getString(R.string.ha_err_too_large)
        HaSyncErrorCode.INVALID_PAYLOAD -> resources.getString(R.string.ha_err_invalid_payload)
        HaSyncErrorCode.NO_MAPPINGS -> resources.getString(R.string.ha_err_no_mappings)
        HaSyncErrorCode.UNKNOWN -> resources.getString(R.string.ha_err_unknown)
    }
    return base
}

@StringRes
fun HaSkippedReason.labelRes(): Int = when (this) {
    HaSkippedReason.SENSOR_NOT_FOUND -> R.string.ha_skip_not_found
    HaSkippedReason.UNAVAILABLE -> R.string.ha_skip_unavailable
    HaSkippedReason.UNKNOWN -> R.string.ha_skip_unknown
    HaSkippedReason.INVALID_NUMERIC -> R.string.ha_skip_invalid_numeric
    HaSkippedReason.NEGATIVE_VALUE -> R.string.ha_skip_negative
    HaSkippedReason.UNIT_MISMATCH -> R.string.ha_skip_unit_mismatch
    HaSkippedReason.DUPLICATE_OR_EXISTING_DATE -> R.string.ha_skip_existing_date
    HaSkippedReason.FUTURE_DATE -> R.string.ha_skip_future_date
    HaSkippedReason.BACKWARDS_READING -> R.string.ha_skip_backwards
    HaSkippedReason.EXCEEDS_ROLLOVER -> R.string.ha_skip_rollover
    HaSkippedReason.IMPLAUSIBLE_JUMP -> R.string.ha_skip_jump
    HaSkippedReason.EXCEEDS_NEXT_READING -> R.string.ha_skip_exceeds_next
    HaSkippedReason.PLAUSIBILITY_BLOCKED -> R.string.ha_skip_plausibility
}

fun Resources.activeLocale(): Locale {
    val locales = configuration.locales
    return if (!locales.isEmpty) {
        locales[0] ?: Locale.getDefault()
    } else {
        Locale.getDefault()
    }
}
