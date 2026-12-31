package com.meterpulse.app.ui.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meterpulse.app.BuildConfig
import com.meterpulse.app.R
import com.meterpulse.app.domain.reminder.ReminderConfig
import com.meterpulse.app.domain.reminder.ReminderDaySpec
import com.meterpulse.app.ui.components.MeterPulseCard
import com.meterpulse.app.ui.theme.MeterPulseSwitchDefaults
import com.meterpulse.app.ui.theme.withTabularNumerals
import java.util.Locale

private enum class PendingNotificationAction {
    ENABLE_READING_REMINDER,
    ENABLE_CONTRACT_REMINDER,
    ENABLE_BACKUP_REMINDER,
    SEND_DEBUG_TEST,
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RemindersSettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val snackbarHostState = remember { SnackbarHostState() }

    var pendingNotificationAction by remember { mutableStateOf<PendingNotificationAction?>(null) }
    var showNotificationDeniedBanner by rememberSaveable { mutableStateOf(false) }
    var showReminderDayDialog by rememberSaveable { mutableStateOf(false) }
    var showReminderTimeDialog by rememberSaveable { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val action = pendingNotificationAction
        pendingNotificationAction = null
        if (granted) {
            showNotificationDeniedBanner = false
            when (action) {
                PendingNotificationAction.ENABLE_READING_REMINDER ->
                    viewModel.setReadingReminderEnabled(true)
                PendingNotificationAction.ENABLE_CONTRACT_REMINDER ->
                    viewModel.setContractReminderEnabled(true)
                PendingNotificationAction.ENABLE_BACKUP_REMINDER ->
                    viewModel.setBackupReminderEnabled(true)
                PendingNotificationAction.SEND_DEBUG_TEST ->
                    viewModel.sendDebugTestReadingReminder()
                null -> Unit
            }
        } else {
            showNotificationDeniedBanner = true
        }
    }

    fun ensureNotificationPermissionThen(
        action: PendingNotificationAction,
        onAllowed: () -> Unit,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingNotificationAction = action
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            showNotificationDeniedBanner = true
            return
        }
        showNotificationDeniedBanner = false
        onAllowed()
    }

    fun openSystemNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        runCatching { context.startActivity(intent) }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                SettingsEvent.ReminderTestSent ->
                    snackbarHostState.showSnackbar(resources.getString(R.string.reminder_debug_test_sent))

                SettingsEvent.ReminderTestPermissionMissing -> {
                    showNotificationDeniedBanner = true
                    snackbarHostState.showSnackbar(resources.getString(R.string.reminder_debug_test_permission_missing))
                }

                else -> Unit
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.reminder_section_title),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back_cd),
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
        val config = uiState.reminderConfig
        val backupReminderEnabled = uiState.autoBackupConfig.reminderEnabled
        val daySummary = when (val spec = config.readingDaySpec) {
            ReminderDaySpec.LastDayOfMonth -> stringResource(R.string.reminder_reading_day_last)
            is ReminderDaySpec.FixedDay -> stringResource(R.string.reminder_reading_day_fixed, spec.day)
        }
        val timeSummary = String.format(Locale.US, "%02d:%02d", config.readingHour, config.readingMinute)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MeterPulseCard {
                Text(
                    text = stringResource(R.string.reminder_section_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (showNotificationDeniedBanner) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = stringResource(R.string.reminder_permission_denied_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                            Text(
                                text = stringResource(R.string.reminder_permission_denied_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            TextButton(
                                onClick = ::openSystemNotificationSettings,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.reminder_open_system_settings),
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                }

                // 1. Monthly Reading Reminder
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp),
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
                            text = stringResource(R.string.reminder_reading_title),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.reminder_reading_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = config.readingReminderEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                ensureNotificationPermissionThen(PendingNotificationAction.ENABLE_READING_REMINDER) {
                                    viewModel.setReadingReminderEnabled(true)
                                }
                            } else {
                                viewModel.setReadingReminderEnabled(false)
                            }
                        },
                        colors = MeterPulseSwitchDefaults.colors(),
                    )
                }

                AnimatedVisibility(visible = config.readingReminderEnabled) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ReminderPickerChip(
                                icon = Icons.Rounded.CalendarToday,
                                label = stringResource(R.string.reminder_reading_day_label),
                                value = daySummary,
                                onClick = { showReminderDayDialog = true },
                                modifier = Modifier.weight(1.35f),
                            )
                            ReminderPickerChip(
                                icon = Icons.Rounded.Schedule,
                                label = stringResource(R.string.reminder_reading_time_label),
                                value = timeSummary,
                                onClick = { showReminderTimeDialog = true },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 52.dp),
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
                                    text = stringResource(R.string.reminder_smart_skip_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = stringResource(R.string.reminder_smart_skip_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = config.smartSkipEnabled,
                                onCheckedChange = viewModel::setSmartSkipEnabled,
                                enabled = config.readingReminderEnabled,
                                colors = MeterPulseSwitchDefaults.colors(),
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // 2. Contract & Billing-Cycle Reminders
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp),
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
                            text = stringResource(R.string.reminder_contract_title),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.reminder_contract_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = config.contractReminderEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                ensureNotificationPermissionThen(PendingNotificationAction.ENABLE_CONTRACT_REMINDER) {
                                    viewModel.setContractReminderEnabled(true)
                                }
                            } else {
                                viewModel.setContractReminderEnabled(false)
                            }
                        },
                        colors = MeterPulseSwitchDefaults.colors(),
                    )
                }

                AnimatedVisibility(visible = config.contractReminderEnabled) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.reminder_contract_lead_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ReminderConfig.ALLOWED_CONTRACT_LEAD_DAYS.forEach { leadDays ->
                                val selected = config.contractLeadDays == leadDays
                                FilterChip(
                                    selected = selected,
                                    onClick = { viewModel.updateContractLeadDays(leadDays) },
                                    label = {
                                        Text(
                                            text = stringResource(R.string.reminder_contract_lead_days, leadDays),
                                            style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                                        )
                                    },
                                    leadingIcon = if (selected) {
                                        {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // 3. Backup Reminder (> 30 days or auto-backup failure)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp),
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
                            text = stringResource(R.string.reminder_backup_title),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.reminder_backup_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = backupReminderEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                ensureNotificationPermissionThen(PendingNotificationAction.ENABLE_BACKUP_REMINDER) {
                                    viewModel.setBackupReminderEnabled(true)
                                }
                            } else {
                                viewModel.setBackupReminderEnabled(false)
                            }
                        },
                        colors = MeterPulseSwitchDefaults.colors(),
                    )
                }

                if (BuildConfig.DEBUG) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    FilledTonalButton(
                        onClick = {
                            ensureNotificationPermissionThen(PendingNotificationAction.SEND_DEBUG_TEST) {
                                viewModel.sendDebugTestReadingReminder()
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.reminder_debug_test_action),
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        }
    }

    if (showReminderDayDialog) {
        ReminderDayPickerDialog(
            currentDaySpec = uiState.reminderConfig.readingDaySpec,
            onSelectDaySpec = { selectedSpec ->
                showReminderDayDialog = false
                viewModel.updateReadingSchedule(
                    daySpec = selectedSpec,
                    hour = uiState.reminderConfig.readingHour,
                    minute = uiState.reminderConfig.readingMinute,
                )
            },
            onDismiss = { showReminderDayDialog = false },
        )
    }

    if (showReminderTimeDialog) {
        ReminderTimePickerDialog(
            initialHour = uiState.reminderConfig.readingHour,
            initialMinute = uiState.reminderConfig.readingMinute,
            onConfirmTime = { hour, minute ->
                showReminderTimeDialog = false
                viewModel.updateReadingSchedule(
                    daySpec = uiState.reminderConfig.readingDaySpec,
                    hour = hour,
                    minute = minute,
                )
            },
            onDismiss = { showReminderTimeDialog = false },
        )
    }
}

@Composable
private fun ReminderPickerChip(
    icon: ImageVector,
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedCard(
        modifier = modifier
            .defaultMinSize(minHeight = 52.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium.withTabularNumerals(),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReminderDayPickerDialog(
    currentDaySpec: ReminderDaySpec,
    onSelectDaySpec: (ReminderDaySpec) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reminder_reading_day_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilterChip(
                    selected = currentDaySpec == ReminderDaySpec.LastDayOfMonth,
                    onClick = { onSelectDaySpec(ReminderDaySpec.LastDayOfMonth) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.reminder_reading_day_last)) },
                    leadingIcon = if (currentDaySpec == ReminderDaySpec.LastDayOfMonth) {
                        {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    } else {
                        null
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    (ReminderDaySpec.MIN_FIXED_DAY..ReminderDaySpec.MAX_FIXED_DAY).forEach { day ->
                        val isSelected = currentDaySpec == ReminderDaySpec.FixedDay(day)
                        FilterChip(
                            selected = isSelected,
                            onClick = { onSelectDaySpec(ReminderDaySpec.FixedDay(day)) },
                            modifier = Modifier.defaultMinSize(minWidth = 52.dp),
                            label = {
                                Text(
                                    text = day.toString(),
                                    style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                                )
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_close))
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderTimePickerDialog(
    initialHour: Int,
    initialMinute: Int,
    onConfirmTime: (hour: Int, minute: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val timePickerState = rememberTimePickerState(
        initialHour = initialHour,
        initialMinute = initialMinute,
        is24Hour = true,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reminder_reading_time_dialog_title)) },
        text = { TimePicker(state = timePickerState) },
        confirmButton = {
            TextButton(
                onClick = { onConfirmTime(timePickerState.hour, timePickerState.minute) },
            ) {
                Text(stringResource(R.string.common_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}
