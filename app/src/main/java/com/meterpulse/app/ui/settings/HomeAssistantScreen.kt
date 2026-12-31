package com.meterpulse.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meterpulse.app.R
import com.meterpulse.app.domain.homeassistant.HaSensorCandidate
import com.meterpulse.app.domain.homeassistant.HaSensorStateValue
import com.meterpulse.app.domain.homeassistant.HaSyncErrorCode
import com.meterpulse.app.domain.homeassistant.HaUrlTransportKind
import com.meterpulse.app.domain.homeassistant.HomeAssistantSyncPlanner
import com.meterpulse.app.domain.homeassistant.HomeAssistantSyncStatus
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.common.toLocalizedMessage
import com.meterpulse.app.ui.components.MeterPulseCard
import com.meterpulse.app.ui.components.mediumIcon
import com.meterpulse.app.ui.theme.MeterPulseSwitchDefaults
import com.meterpulse.app.ui.theme.MeterPulseThemeTokens
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeAssistantScreen(
    onBack: () -> Unit,
    viewModel: HomeAssistantViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showTokenPlaintext by remember { mutableStateOf(false) }
    val tokenFieldState = rememberTextFieldState(initialText = uiState.tokenInput)

    LaunchedEffect(tokenFieldState.text) {
        val currentText = tokenFieldState.text.toString()
        if (currentText != uiState.tokenInput) {
            viewModel.onTokenChanged(currentText)
        }
    }

    LaunchedEffect(uiState.tokenInput) {
        if (uiState.tokenInput.isEmpty() && tokenFieldState.text.isNotEmpty()) {
            tokenFieldState.setTextAndPlaceCursorAtEnd("")
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            val message = when (event) {
                HomeAssistantEvent.CredentialsSaved ->
                    resources.getString(R.string.ha_toast_credentials_saved)

                HomeAssistantEvent.TokenSaveFailed ->
                    resources.getString(R.string.ha_toast_token_save_failed)

                HomeAssistantEvent.TokenCleared ->
                    resources.getString(R.string.ha_toast_token_cleared)

                is HomeAssistantEvent.SensorsLoaded ->
                    resources.getString(R.string.ha_toast_sensors_loaded, event.count)

                is HomeAssistantEvent.SensorsLoadFailed ->
                    event.errorCode.toLocalizedMessage(resources, event.detail)

                is HomeAssistantEvent.SyncCompleted ->
                    resources.getString(
                        R.string.ha_toast_sync_completed,
                        event.importedCount,
                        event.skippedCount,
                    )

                is HomeAssistantEvent.SyncFailed ->
                    event.errorCode.toLocalizedMessage(resources, event.detail)
            }
            snackbarHostState.showSnackbar(message)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.ha_screen_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.ha_back_cd),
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (uiState.isBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            // Card 1: Opt-in toggle & local-only privacy guarantees
            MeterPulseCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.ha_enable_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.ha_enable_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = uiState.config.enabled,
                        onCheckedChange = viewModel::setEnabled,
                        colors = MeterPulseSwitchDefaults.colors(),
                    )
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.ha_security_summary),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Card 2: Local URL & Encrypted Access Token
            MeterPulseCard {
                Text(
                    text = stringResource(R.string.ha_connection_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                OutlinedTextField(
                    value = uiState.urlInput,
                    onValueChange = viewModel::onUrlChanged,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.ha_url_label)) },
                    placeholder = { Text(stringResource(R.string.ha_url_placeholder)) },
                    isError = uiState.urlError != null,
                    supportingText = uiState.urlError?.let { err ->
                        { Text(stringResource(err.labelRes())) }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )

                when (uiState.urlTransportKind) {
                    HaUrlTransportKind.LOCAL_MDNS_HTTP -> {
                        HaInfoBanner(
                            icon = Icons.Rounded.Info,
                            text = stringResource(R.string.ha_http_local_notice),
                            isWarning = false,
                        )
                    }

                    HaUrlTransportKind.LOCAL_IP_HTTP -> {
                        HaInfoBanner(
                            icon = Icons.Rounded.Warning,
                            text = stringResource(R.string.ha_http_raw_ip_notice),
                            isWarning = true,
                        )
                    }

                    else -> Unit
                }

                OutlinedSecureTextField(
                    state = tokenFieldState,
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(
                            text = if (uiState.hasStoredToken) {
                                stringResource(R.string.ha_token_replace_label)
                            } else {
                                stringResource(R.string.ha_token_label)
                            },
                        )
                    },
                    placeholder = { Text(stringResource(R.string.ha_token_placeholder)) },
                    textObfuscationMode = if (showTokenPlaintext) {
                        TextObfuscationMode.Visible
                    } else {
                        TextObfuscationMode.Hidden
                    },
                    trailingIcon = {
                        IconButton(
                            onClick = { showTokenPlaintext = !showTokenPlaintext },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = if (showTokenPlaintext) {
                                    Icons.Rounded.VisibilityOff
                                } else {
                                    Icons.Rounded.Visibility
                                },
                                contentDescription = stringResource(
                                    if (showTokenPlaintext) R.string.ha_token_hide_cd else R.string.ha_token_show_cd,
                                ),
                            )
                        }
                    },
                    isError = uiState.tokenError != null,
                    supportingText = {
                        val err = uiState.tokenError
                        if (err != null) {
                            Text(stringResource(err.labelRes()))
                        } else if (uiState.hasStoredToken) {
                            Text(stringResource(R.string.ha_token_stored_hint))
                        } else {
                            Text(stringResource(R.string.ha_token_empty_hint))
                        }
                    },
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = viewModel::saveConnectionSettings,
                        enabled = !uiState.isBusy &&
                            uiState.urlInput.isNotBlank() &&
                            uiState.urlError == null &&
                            (uiState.hasStoredToken || uiState.tokenInput.isNotBlank()),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(stringResource(R.string.ha_save_connection))
                    }

                    FilledTonalButton(
                        onClick = viewModel::testConnection,
                        enabled = !uiState.isBusy &&
                            uiState.urlInput.isNotBlank() &&
                            uiState.urlError == null &&
                            (uiState.hasStoredToken || uiState.tokenInput.isNotBlank()),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.ha_test_connection),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (uiState.hasStoredToken) {
                    TextButton(
                        onClick = viewModel::clearStoredToken,
                        enabled = !uiState.isBusy,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.ha_clear_token))
                    }
                }

                uiState.connectionBanner?.let { banner ->
                    when (banner) {
                        is HaConnectionBanner.Connected -> {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                    Text(
                                        text = if (!banner.apiMessage.isNullOrBlank()) {
                                            stringResource(R.string.ha_connection_ok_detail, banner.apiMessage)
                                        } else {
                                            stringResource(R.string.ha_connection_ok)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                        }

                        is HaConnectionBanner.Failed -> {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                    Text(
                                        text = banner.errorCode.toLocalizedMessage(resources, banner.detail),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Card 3: Sensor Mapping per active meter register (incl. HEAT_KWH, 1.8.0/2.8.0, Gas, Water)
            MeterPulseCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.ha_mapping_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.ha_mapping_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                OutlinedButton(
                    onClick = viewModel::loadCompatibleSensors,
                    enabled = !uiState.isBusy &&
                        uiState.urlInput.isNotBlank() &&
                        uiState.urlError == null &&
                        (uiState.hasStoredToken || uiState.tokenInput.isNotBlank()),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (uiState.hasLoadedSensors) {
                            stringResource(R.string.ha_sensors_reload_count, uiState.discoveredSensors.size)
                        } else {
                            stringResource(R.string.ha_sensors_load_action)
                        },
                    )
                }

                if (uiState.activeMeters.isEmpty()) {
                    Text(
                        text = stringResource(R.string.ha_mapping_no_meters),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val registerEntries = uiState.activeMeters.flatMap { meterWithRegs ->
                        meterWithRegs.registers.map { register -> meterWithRegs.meter.name to register }
                    }
                    registerEntries.forEachIndexed { index, (meterName, register) ->
                        if (index > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        val mappedEntity = uiState.config.sensorMappings[register.id]
                        RegisterMappingRow(
                            meterName = meterName,
                            register = register,
                            mappedEntityId = mappedEntity,
                            onClick = { viewModel.openMappingPicker(register.id) },
                        )
                    }
                }
            }

            // Card 4: Manual Sync Trigger, Status & Optional Wi-Fi Background Sync
            MeterPulseCard {
                Text(
                    text = stringResource(R.string.ha_sync_section_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                Button(
                    onClick = viewModel::syncNow,
                    enabled = !uiState.isBusy &&
                        uiState.config.enabled &&
                        uiState.hasStoredToken &&
                        uiState.config.baseUrl.isNotBlank() &&
                        uiState.mappedCount > 0,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.ha_sync_now_action))
                }

                Text(
                    text = stringResource(R.string.ha_defensive_sync_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // Last sync status block
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val lastEpoch = uiState.config.lastSyncEpochMillis
                        if (lastEpoch == null) {
                            Text(
                                text = stringResource(R.string.ha_last_sync_never),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            val formattedTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                                .withZone(ZoneId.systemDefault())
                                .format(Instant.ofEpochMilli(lastEpoch))
                            Text(
                                text = stringResource(R.string.ha_last_sync_timestamp, formattedTime),
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            when (uiState.config.lastSyncStatus) {
                                HomeAssistantSyncStatus.ERROR -> {
                                    val errorText = if (uiState.config.lastSyncErrorCode != HaSyncErrorCode.NONE) {
                                        uiState.config.lastSyncErrorCode.toLocalizedMessage(
                                            resources,
                                            uiState.config.lastSyncErrorDetail,
                                        )
                                    } else {
                                        stringResource(R.string.ha_err_unknown)
                                    }
                                    Text(
                                        text = errorText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }

                                else -> {
                                    Text(
                                        text = stringResource(
                                            R.string.ha_last_sync_counts,
                                            uiState.config.lastSyncImportedCount,
                                            uiState.config.lastSyncSkippedCount,
                                        ),
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        if (uiState.lastRunSkips.isNotEmpty()) {
                            uiState.lastRunSkips.take(4).forEach { skip ->
                                Text(
                                    text = "• ${skip.entityId}: ${stringResource(skip.reason.labelRes())}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.ha_bg_sync_title),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(
                                R.string.ha_bg_sync_subtitle,
                                uiState.config.syncIntervalHours,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = uiState.config.backgroundSyncEnabled,
                        enabled = uiState.config.enabled && uiState.hasStoredToken && uiState.mappedCount > 0,
                        onCheckedChange = viewModel::setBackgroundSyncEnabled,
                        colors = MeterPulseSwitchDefaults.colors(),
                    )
                }
            }
        }
    }

    // Sensor mapping picker dialog
    val pickerRegisterId = uiState.mappingPickerRegisterId
    if (pickerRegisterId != null) {
        val targetEntry = uiState.activeMeters
            .flatMap { m -> m.registers.map { r -> m.meter.name to r } }
            .firstOrNull { (_, r) -> r.id == pickerRegisterId }

        if (targetEntry != null) {
            val (meterName, register) = targetEntry
            val compatible = remember(register, uiState.discoveredSensors) {
                HomeAssistantSyncPlanner.compatibleSensorsFor(register, uiState.discoveredSensors)
            }
            SensorMappingPickerDialog(
                meterName = meterName,
                register = register,
                currentEntityId = uiState.config.sensorMappings[register.id].orEmpty(),
                compatibleSensors = compatible,
                onSelectEntityId = { entityId -> viewModel.setSensorMapping(register.id, entityId) },
                onDismiss = viewModel::dismissMappingPicker,
            )
        }
    }
}

@Composable
private fun HaInfoBanner(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    isWarning: Boolean,
) {
    val container = if (isWarning) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val content = if (isWarning) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = container,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = content,
            )
        }
    }
}

@Composable
private fun RegisterMappingRow(
    meterName: String,
    register: MeterRegister,
    mappedEntityId: String?,
    onClick: () -> Unit,
) {
    val mediumPair = MeterPulseThemeTokens.semanticColors.forMedium(register.role.medium)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = mediumPair.container,
            modifier = Modifier.size(38.dp),
        ) {
            Icon(
                imageVector = mediumIcon(register.role.medium),
                contentDescription = stringResource(register.role.medium.labelRes()),
                tint = mediumPair.accent,
                modifier = Modifier.padding(8.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            val obisSuffix = register.obisCode?.let { " · $it" }.orEmpty()
            Text(
                text = "$meterName — ${stringResource(register.role.labelRes())}$obisSuffix",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = mappedEntityId ?: stringResource(R.string.ha_mapping_unassigned, register.unit.symbol),
                style = MaterialTheme.typography.bodySmall,
                color = if (mappedEntityId != null) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.Rounded.Sensors,
            contentDescription = stringResource(R.string.ha_mapping_pick_cd),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SensorMappingPickerDialog(
    meterName: String,
    register: MeterRegister,
    currentEntityId: String,
    compatibleSensors: List<HaSensorCandidate>,
    onSelectEntityId: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var manualEntityId by remember(currentEntityId) { mutableStateOf(currentEntityId) }
    val manualError = manualEntityId.trim().let { trimmed ->
        trimmed.isNotEmpty() && !trimmed.startsWith("sensor.")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "$meterName (${register.unit.symbol})",
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = manualEntityId,
                    onValueChange = { manualEntityId = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.ha_mapping_manual_label)) },
                    placeholder = { Text(stringResource(R.string.ha_mapping_manual_placeholder)) },
                    isError = manualError,
                    supportingText = if (manualError) {
                        { Text(stringResource(R.string.ha_mapping_manual_error)) }
                    } else {
                        null
                    },
                )

                if (compatibleSensors.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.ha_mapping_discovered_label, register.unit.symbol),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    compatibleSensors.forEach { sensor ->
                        val statePreview = when (val st = sensor.stateValue) {
                            is HaSensorStateValue.Valid ->
                                "${GermanNumberFormat.formatReading(st.value)} ${sensor.unit.symbol}"
                            HaSensorStateValue.Unavailable -> stringResource(R.string.ha_skip_unavailable)
                            HaSensorStateValue.Unknown -> stringResource(R.string.ha_skip_unknown)
                            is HaSensorStateValue.InvalidNumeric -> stringResource(R.string.ha_skip_invalid_numeric)
                            is HaSensorStateValue.Negative -> stringResource(R.string.ha_skip_negative)
                        }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable { onSelectEntityId(sensor.entityId) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (sensor.entityId == currentEntityId) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = sensor.friendlyName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${sensor.entityId} · $statePreview",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = stringResource(R.string.ha_mapping_no_discovered, register.unit.symbol),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (currentEntityId.isNotBlank()) {
                    TextButton(
                        onClick = { onSelectEntityId(null) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(stringResource(R.string.ha_mapping_clear))
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSelectEntityId(manualEntityId.trim().takeIf { it.isNotEmpty() }) },
                enabled = !manualError,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(stringResource(R.string.common_save))
            }
        },
    )
}
