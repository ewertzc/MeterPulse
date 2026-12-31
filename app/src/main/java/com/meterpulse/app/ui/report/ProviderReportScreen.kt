package com.meterpulse.app.ui.report

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meterpulse.app.R
import com.meterpulse.app.domain.usecase.ProviderReportMeterItem
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.components.MediumSemanticBadge
import com.meterpulse.app.ui.components.MeterPulseCard
import com.meterpulse.app.ui.theme.MeterPulseSwitchDefaults
import com.meterpulse.app.ui.theme.MeterPulseThemeTokens
import com.meterpulse.app.ui.theme.withTabularNumerals
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderReportScreen(
    onBack: () -> Unit,
    onRecordNewReading: (meterId: Long) -> Unit,
    onOpenHandoverProtocol: () -> Unit = {},
    viewModel: ProviderReportViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snapshot = uiState.snapshot
    val context = LocalContext.current
    val resources = LocalResources.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun copyToClipboard(label: String, value: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, value))
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                resources.getString(R.string.report_copied_snackbar, label, value),
            )
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.report_screen_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.report_back_cd),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        if (!uiState.isLoading && snapshot.items.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp),
            ) {
                MeterPulseCard {
                    Text(
                        text = stringResource(R.string.report_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.report_empty_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "report_progress_header") {
                val progress = if (snapshot.totalCount > 0) {
                    (snapshot.reportedCount.toFloat() / snapshot.totalCount.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                val allDone = snapshot.totalCount > 0 && snapshot.reportedCount == snapshot.totalCount
                val semantic = MeterPulseThemeTokens.semanticColors

                MeterPulseCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.report_progress_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.report_progress_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (allDone) {
                                semantic.balanceCreditContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (allDone) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = semantic.balanceCredit,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                                Text(
                                    text = stringResource(
                                        R.string.report_progress_count,
                                        snapshot.reportedCount,
                                        snapshot.totalCount,
                                    ),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                    ).withTabularNumerals(),
                                    color = if (allDone) {
                                        semantic.balanceCredit
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            }
                        }
                    }

                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(999.dp)),
                        color = if (allDone) semantic.balanceCredit else MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainer,
                    )

                    OutlinedButton(
                        onClick = onOpenHandoverProtocol,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Assignment,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = stringResource(R.string.provider_report_handover_action),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            items(
                items = snapshot.items,
                key = { it.meterId },
            ) { item ->
                ProviderReportMeterCard(
                    item = item,
                    onCopyValue = ::copyToClipboard,
                    onToggleReported = { reported -> viewModel.toggleMeterReported(item, reported) },
                    onRecordNewReading = { onRecordNewReading(item.meterId) },
                )
            }
        }
    }
}

@Composable
private fun ProviderReportMeterCard(
    item: ProviderReportMeterItem,
    onCopyValue: (label: String, value: String) -> Unit,
    onToggleReported: (Boolean) -> Unit,
    onRecordNewReading: () -> Unit,
) {
    val semantic = MeterPulseThemeTokens.semanticColors
    val meterNumberLabel = stringResource(R.string.report_field_meter_number)
    val contractNumberLabel = stringResource(R.string.report_field_contract_number)
    val readingLabel = stringResource(R.string.report_field_reading)

    MeterPulseCard {
        // Header: Medium badge + meter name + provider/tariff
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MediumSemanticBadge(
                medium = item.medium,
                labelOverride = stringResource(item.meterType.labelRes()),
            )
            if (item.isReported) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = semantic.balanceCreditContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = semantic.balanceCredit,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = stringResource(R.string.meter_detail_badge_reported),
                            style = MaterialTheme.typography.labelSmall,
                            color = semantic.balanceCredit,
                        )
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = item.meterName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val contractTitle = listOfNotNull(item.providerName, item.tariffName).joinToString(" · ")
            if (contractTitle.isNotBlank()) {
                Text(
                    text = contractTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Copyable identifiers: Meter number + optional contract/customer number
        CopyableFieldRow(
            label = meterNumberLabel,
            displayValue = item.meterNumber,
            onCopy = { onCopyValue(meterNumberLabel, item.meterNumber) },
        )
        item.contractNumber?.let { contractNo ->
            CopyableFieldRow(
                label = contractNumberLabel,
                displayValue = contractNo,
                onCopy = { onCopyValue(contractNumberLabel, contractNo) },
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Register readings (each register cleanly copyable for HT/NT & PV)
        val showRole = item.registerEntries.size > 1
        item.registerEntries.forEach { regEntry ->
            val roleText = stringResource(regEntry.register.role.labelRes())
            val fullRoleLabel = if (showRole) {
                if (regEntry.register.obisCode != null) {
                    "$roleText (${regEntry.register.obisCode})"
                } else {
                    roleText
                }
            } else {
                readingLabel
            }
            val latest = regEntry.latestReading
            if (latest != null) {
                val formattedWithUnit = GermanNumberFormat.formatReading(latest.value, regEntry.register.unit)
                val formattedDate = GermanNumberFormat.formatDate(latest.readingDate)
                val copyValue = GermanNumberFormat.formatInputDecimal(latest.value)
                CopyableFieldRow(
                    label = "$fullRoleLabel · $formattedDate",
                    displayValue = formattedWithUnit,
                    emphasizeValue = true,
                    onCopy = { onCopyValue(fullRoleLabel, copyValue) },
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = fullRoleLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.overview_no_reading_yet),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Stale or missing reading callout + 1-tap quick-entry button
        if (item.isStaleOrMissing) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = semantic.balanceOnTrackContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = null,
                        tint = semantic.balanceOnTrack,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (item.daysSinceLatestReading == null) {
                            stringResource(R.string.report_stale_missing_hint)
                        } else {
                            stringResource(R.string.report_stale_days_hint, item.daysSinceLatestReading)
                        },
                        style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            FilledTonalButton(
                onClick = onRecordNewReading,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.report_record_new_reading_action),
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // 1-Tap "Reported to provider" toggle (updates all registers' latest readings in Room)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.report_toggle_reported_label),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (item.canToggleReported) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                if (!item.canToggleReported) {
                    Text(
                        text = stringResource(R.string.report_toggle_disabled_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Switch(
                checked = item.isReported,
                enabled = item.canToggleReported,
                onCheckedChange = onToggleReported,
                colors = MeterPulseSwitchDefaults.colors(),
            )
        }
    }
}

@Composable
private fun CopyableFieldRow(
    label: String,
    displayValue: String,
    onCopy: () -> Unit,
    emphasizeValue: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = displayValue,
                style = if (emphasizeValue) {
                    MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                    ).withTabularNumerals()
                } else {
                    MaterialTheme.typography.bodyMedium.withTabularNumerals()
                },
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(
            onClick = onCopy,
            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = stringResource(R.string.report_copy_cd, label),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
