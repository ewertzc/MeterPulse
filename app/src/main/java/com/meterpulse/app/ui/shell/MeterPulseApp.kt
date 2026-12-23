package com.meterpulse.app.ui.shell

import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.meterpulse.app.R
import com.meterpulse.app.data.reminder.ReminderLaunchAction
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.qr.MeterQrLabelSpec
import com.meterpulse.app.domain.qr.QrMeterRouteDecision
import com.meterpulse.app.ui.analytics.AnalyticsScreen
import com.meterpulse.app.ui.analytics.AnalyticsViewModel
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.components.mediumIcon
import com.meterpulse.app.ui.contracts.BillCheckScreen
import com.meterpulse.app.ui.contracts.ContractsDialogs
import com.meterpulse.app.ui.contracts.ContractsEvent
import com.meterpulse.app.ui.contracts.ContractsScreen
import com.meterpulse.app.ui.contracts.ContractsViewModel
import com.meterpulse.app.ui.contracts.TariffSimulatorScreen
import com.meterpulse.app.ui.dashboard.DashboardEvent
import com.meterpulse.app.ui.dashboard.DashboardViewModel
import com.meterpulse.app.ui.dashboard.MeterFormSheet
import com.meterpulse.app.ui.dashboard.MeterRoundScreen
import com.meterpulse.app.ui.dashboard.OverviewScreen
import com.meterpulse.app.ui.dashboard.QuickReadingBottomSheet
import com.meterpulse.app.ui.meter.MeterDetailScreen
import com.meterpulse.app.ui.navigation.MeterPulseDestination
import com.meterpulse.app.ui.navigation.MeterPulseTopLevelTabs
import com.meterpulse.app.ui.ocr.OcrScannerScreen
import com.meterpulse.app.ui.qr.QrLabelExportEvent
import com.meterpulse.app.ui.qr.QrLabelExportViewModel
import com.meterpulse.app.ui.qr.QrScannerScreen
import com.meterpulse.app.ui.report.AnnualReportExportEvent
import com.meterpulse.app.ui.report.AnnualReportExportSheet
import com.meterpulse.app.ui.report.AnnualReportExportViewModel
import com.meterpulse.app.ui.report.HandoverProtocolExportEvent
import com.meterpulse.app.ui.report.HandoverProtocolExportSheet
import com.meterpulse.app.ui.report.HandoverProtocolExportViewModel
import com.meterpulse.app.ui.report.ProviderReportScreen
import com.meterpulse.app.ui.settings.BackupSettingsScreen
import com.meterpulse.app.ui.settings.CsvImportScreen
import com.meterpulse.app.ui.settings.HomeAssistantScreen
import com.meterpulse.app.ui.settings.RemindersSettingsScreen
import com.meterpulse.app.ui.settings.SettingsScreen
import com.meterpulse.app.ui.theme.MeterPulseThemeTokens
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MeterPulseApp(
    viewModel: MeterPulseShellViewModel = hiltViewModel(),
    dashboardViewModel: DashboardViewModel = hiltViewModel(),
    analyticsViewModel: AnalyticsViewModel = hiltViewModel(),
    contractsViewModel: ContractsViewModel = hiltViewModel(),
    annualReportViewModel: AnnualReportExportViewModel = hiltViewModel(),
    handoverProtocolViewModel: HandoverProtocolExportViewModel = hiltViewModel(),
    qrLabelExportViewModel: QrLabelExportViewModel = hiltViewModel(),
    pendingReminderAction: ReminderLaunchAction? = null,
    onConsumeReminderAction: () -> Unit = {},
    pendingQrMeterId: Long? = null,
    onConsumeQrMeterId: () -> Unit = {},
) {
    val shellState by viewModel.uiState.collectAsStateWithLifecycle()
    val dashboardState by dashboardViewModel.uiState.collectAsStateWithLifecycle()
    val analyticsState by analyticsViewModel.uiState.collectAsStateWithLifecycle()
    val contractsState by contractsViewModel.uiState.collectAsStateWithLifecycle()
    val annualReportState by annualReportViewModel.uiState.collectAsStateWithLifecycle()
    val handoverProtocolState by handoverProtocolViewModel.uiState.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val resources = LocalResources.current
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    var fabMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var showScanMeterPicker by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(dashboardViewModel) {
        dashboardViewModel.events.collect { event ->
            when (event) {
                is DashboardEvent.ShowSnackbar -> snackbarHostState.showSnackbar(event.message)
            }
        }
    }

    LaunchedEffect(contractsViewModel) {
        contractsViewModel.events.collect { event ->
            when (event) {
                is ContractsEvent.ShowSnackbar -> snackbarHostState.showSnackbar(event.message)
            }
        }
    }

    val pdfExportSafLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
        onResult = annualReportViewModel::onSafDestinationSelected,
    )

    val handoverPdfSafLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
        onResult = handoverProtocolViewModel::onSafDestinationSelected,
    )

    LaunchedEffect(annualReportViewModel) {
        annualReportViewModel.events.collect { event ->
            when (event) {
                is AnnualReportExportEvent.LaunchSafCreatePdf ->
                    pdfExportSafLauncher.launch(event.suggestedFileName)

                is AnnualReportExportEvent.LaunchSharePdf -> {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/pdf"
                        putExtra(Intent.EXTRA_STREAM, event.uri)
                        putExtra(Intent.EXTRA_SUBJECT, event.fileName.removeSuffix(".pdf"))
                        clipData = ClipData.newRawUri("", event.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val chooser = Intent.createChooser(
                        shareIntent,
                        resources.getString(R.string.pdf_share_chooser_title),
                    ).apply {
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { context.startActivity(chooser) }.onFailure { err ->
                        snackbarHostState.showSnackbar(
                            resources.getString(R.string.pdf_export_failed, err.message ?: "Share"),
                        )
                    }
                }

                is AnnualReportExportEvent.SavedSuccessfully ->
                    snackbarHostState.showSnackbar(
                        resources.getString(R.string.pdf_export_saved_snackbar, event.fileName),
                    )

                is AnnualReportExportEvent.ExportFailed ->
                    snackbarHostState.showSnackbar(
                        resources.getString(R.string.pdf_export_failed, event.reason ?: "I/O"),
                    )
            }
        }
    }

    LaunchedEffect(handoverProtocolViewModel) {
        handoverProtocolViewModel.events.collect { event ->
            when (event) {
                is HandoverProtocolExportEvent.LaunchSafCreatePdf ->
                    handoverPdfSafLauncher.launch(event.suggestedFileName)

                is HandoverProtocolExportEvent.LaunchSharePdf -> {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/pdf"
                        putExtra(Intent.EXTRA_STREAM, event.uri)
                        putExtra(Intent.EXTRA_SUBJECT, event.fileName.removeSuffix(".pdf"))
                        clipData = ClipData.newRawUri("", event.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val chooser = Intent.createChooser(
                        shareIntent,
                        resources.getString(R.string.handover_share_chooser_title),
                    ).apply {
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { context.startActivity(chooser) }.onFailure { err ->
                        snackbarHostState.showSnackbar(
                            resources.getString(R.string.pdf_export_failed, err.message ?: "Share"),
                        )
                    }
                }

                is HandoverProtocolExportEvent.SavedSuccessfully ->
                    snackbarHostState.showSnackbar(
                        resources.getString(R.string.pdf_export_saved_snackbar, event.fileName),
                    )

                is HandoverProtocolExportEvent.ExportFailed ->
                    snackbarHostState.showSnackbar(
                        resources.getString(R.string.pdf_export_failed, event.reason ?: "I/O"),
                    )
            }
        }
    }

    LaunchedEffect(qrLabelExportViewModel) {
        qrLabelExportViewModel.events.collect { event ->
            when (event) {
                is QrLabelExportEvent.LaunchSharePdf -> {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/pdf"
                        putExtra(Intent.EXTRA_STREAM, event.uri)
                        putExtra(Intent.EXTRA_SUBJECT, event.fileName.removeSuffix(".pdf"))
                        clipData = ClipData.newRawUri("", event.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val chooser = Intent.createChooser(
                        shareIntent,
                        resources.getString(R.string.qr_pdf_share_chooser_title),
                    ).apply {
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { context.startActivity(chooser) }.onFailure { err ->
                        snackbarHostState.showSnackbar(
                            resources.getString(R.string.pdf_export_failed, err.message ?: "Share"),
                        )
                    }
                }
                QrLabelExportEvent.NoActiveMeters ->
                    snackbarHostState.showSnackbar(resources.getString(R.string.qr_labels_empty_snackbar))
                is QrLabelExportEvent.ExportFailed ->
                    snackbarHostState.showSnackbar(
                        resources.getString(R.string.pdf_export_failed, event.reason ?: "I/O"),
                    )
            }
        }
    }

    val isOnOverview = currentDestination?.hasRoute<MeterPulseDestination.Overview>() ?: true
    val isOnAnalytics = currentDestination?.hasRoute<MeterPulseDestination.Analytics>() == true
    val isOnContracts = currentDestination?.hasRoute<MeterPulseDestination.Contracts>() == true
    val isOnOcrScanner = currentDestination?.hasRoute<MeterPulseDestination.OcrScanner>() == true
    val isOnQrScanner = currentDestination?.hasRoute<MeterPulseDestination.QrScanner>() == true
    val isTopLevel = currentDestination == null ||
        MeterPulseTopLevelTabs.any { tab -> currentDestination.hasRoute(tab.destination::class) }
    val currentTitleRes = MeterPulseTopLevelTabs
        .firstOrNull { tab -> currentDestination?.hasRoute(tab.destination::class) == true }
        ?.labelRes ?: R.string.tab_overview
    val privacyBadgeText = stringResource(R.string.privacy_badge)

    val activeMeters = dashboardState.snapshot.activeMeters.map { it.meterWithRegisters }
    val hasMeters = activeMeters.isNotEmpty()

    LaunchedEffect(isOnOverview, hasMeters) {
        if (!isOnOverview || !hasMeters) {
            fabMenuExpanded = false
        }
    }

    BackHandler(enabled = isOnOverview && fabMenuExpanded) {
        fabMenuExpanded = false
    }

    fun navigateToTopLevel(destination: MeterPulseDestination) {
        fabMenuExpanded = false
        navController.navigate(destination) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    // One-shot deep-link handling from local reminders and homescreen widget (waits for meters on cold start).
    LaunchedEffect(pendingReminderAction, dashboardState.isLoading) {
        when (pendingReminderAction) {
            ReminderLaunchAction.OPEN_OVERVIEW -> {
                navigateToTopLevel(MeterPulseDestination.Overview)
                onConsumeReminderAction()
            }
            ReminderLaunchAction.OPEN_QUICK_READING -> {
                if (!dashboardState.isLoading) {
                    navigateToTopLevel(MeterPulseDestination.Overview)
                    dashboardViewModel.openQuickReadingSheet()
                    onConsumeReminderAction()
                }
            }
            ReminderLaunchAction.OPEN_SCANNER -> {
                if (!dashboardState.isLoading) {
                    navigateToTopLevel(MeterPulseDestination.Overview)
                    val meters = dashboardState.snapshot.activeMeters.map { it.meterWithRegisters }
                    val hasCamera = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
                    when {
                        meters.isEmpty() -> dashboardViewModel.openCreateMeterSheet()
                        !hasCamera -> dashboardViewModel.openQuickReadingSheet()
                        meters.size == 1 -> {
                            fabMenuExpanded = false
                            showScanMeterPicker = false
                            navController.navigate(
                                MeterPulseDestination.OcrScanner(
                                    meterId = meters.first().meter.id,
                                    initialRegisterId = null,
                                ),
                            )
                        }
                        else -> {
                            fabMenuExpanded = false
                            showScanMeterPicker = true
                        }
                    }
                    onConsumeReminderAction()
                }
            }
            ReminderLaunchAction.OPEN_CREATE_METER -> {
                if (!dashboardState.isLoading) {
                    navigateToTopLevel(MeterPulseDestination.Overview)
                    dashboardViewModel.openCreateMeterSheet()
                    onConsumeReminderAction()
                }
            }
            ReminderLaunchAction.OPEN_METER_ROUND -> {
                // Wait for the first loaded DB state on cold start before checking < 2 active meters
                if (!dashboardState.isLoading) {
                    navigateToTopLevel(MeterPulseDestination.Overview)
                    if (dashboardViewModel.startMeterRound()) {
                        navController.navigate(MeterPulseDestination.MeterRound) {
                            launchSingleTop = true
                        }
                    }
                    onConsumeReminderAction()
                }
            }
            ReminderLaunchAction.OPEN_CONTRACTS -> {
                navigateToTopLevel(MeterPulseDestination.Contracts)
                onConsumeReminderAction()
            }
            ReminderLaunchAction.OPEN_SETTINGS -> {
                navigateToTopLevel(MeterPulseDestination.Settings)
                onConsumeReminderAction()
            }
            null -> Unit
        }
    }

    // One-shot cold- & warm-start deep-link handling for `meterpulse://meter/{id}` QR stickers.
    LaunchedEffect(pendingQrMeterId, dashboardState.isLoading) {
        val targetMeterId = pendingQrMeterId ?: return@LaunchedEffect
        if (dashboardState.isLoading) return@LaunchedEffect

        val activeIds = dashboardState.snapshot.activeMeters
            .map { it.meterWithRegisters.meter.id }
            .toSet()
        navigateToTopLevel(MeterPulseDestination.Overview)
        when (MeterQrLabelSpec.resolveRoute(targetMeterId, activeIds)) {
            is QrMeterRouteDecision.OpenScanner -> {
                fabMenuExpanded = false
                showScanMeterPicker = false
                navController.navigate(
                    MeterPulseDestination.OcrScanner(
                        meterId = targetMeterId,
                        initialRegisterId = null,
                    ),
                ) {
                    launchSingleTop = true
                }
            }
            QrMeterRouteDecision.NotFoundOrArchived -> {
                snackbarHostState.showSnackbar(resources.getString(R.string.qr_meter_not_found))
            }
        }
        onConsumeQrMeterId()
    }

    fun launchOcrScanner(meterId: Long) {
        fabMenuExpanded = false
        showScanMeterPicker = false
        navController.navigate(
            MeterPulseDestination.OcrScanner(
                meterId = meterId,
                initialRegisterId = null,
            ),
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (isTopLevel) {
                TopAppBar(
                    title = {
                        Text(
                            text = if (isOnOverview) {
                                stringResource(R.string.app_name)
                            } else {
                                stringResource(currentTitleRes)
                            },
                            style = MaterialTheme.typography.titleLarge,
                        )
                    },
                    actions = {
                        if (isOnOverview && hasMeters) {
                            IconButton(
                                onClick = {
                                    fabMenuExpanded = false
                                    navController.navigate(MeterPulseDestination.QrScanner) {
                                        launchSingleTop = true
                                    }
                                },
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.QrCodeScanner,
                                    contentDescription = stringResource(R.string.qr_scan_action_cd),
                                )
                            }
                        }
                        if (isOnAnalytics) {
                            IconButton(
                                onClick = {
                                    annualReportViewModel.openSheet(
                                        preselectedMeterId = analyticsState.snapshot.selectedMeterId,
                                    )
                                },
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PictureAsPdf,
                                    contentDescription = stringResource(R.string.pdf_analytics_action_cd),
                                )
                            }
                        }
                        if (isOnContracts && contractsState.groups.isNotEmpty()) {
                            FilledTonalButton(
                                onClick = { contractsViewModel.openCreateContract() },
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .defaultMinSize(minHeight = 48.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = stringResource(R.string.action_create_contract_cd),
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.action_contract_short),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                )
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            val isDark = MaterialTheme.colorScheme.background.luminance() < 0.25f
            val extendedFabContainer = if (isDark) {
                MaterialTheme.colorScheme.surfaceContainerHighest
            } else {
                MaterialTheme.colorScheme.primary
            }
            val extendedFabContent = if (isDark) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onPrimary
            }
            val extendedFabBorderModifier = if (isDark) {
                Modifier.border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = FloatingActionButtonDefaults.extendedFabShape,
                )
            } else {
                Modifier
            }

            when {
                isOnOverview && !hasMeters -> {
                    ExtendedFloatingActionButton(
                        onClick = dashboardViewModel::openCreateMeterSheet,
                        containerColor = extendedFabContainer,
                        contentColor = extendedFabContent,
                        modifier = extendedFabBorderModifier,
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = stringResource(R.string.action_create_first_meter_cd),
                            )
                        },
                        text = {
                            Text(text = stringResource(R.string.action_create_meter))
                        },
                    )
                }

                isOnOverview && hasMeters -> {
                    OverviewFabMenu(
                        expanded = fabMenuExpanded,
                        onExpandedChange = { fabMenuExpanded = it },
                        onScanPhotoClick = {
                            fabMenuExpanded = false
                            if (activeMeters.size == 1) {
                                launchOcrScanner(activeMeters.first().meter.id)
                            } else {
                                showScanMeterPicker = true
                            }
                        },
                        onManualReadingClick = {
                            fabMenuExpanded = false
                            dashboardViewModel.openQuickReadingSheet()
                        },
                        onNewMeterClick = {
                            fabMenuExpanded = false
                            dashboardViewModel.openCreateMeterSheet()
                        },
                    )
                }
            }
        },
        bottomBar = {
            if (isTopLevel) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                ) {
                    MeterPulseTopLevelTabs.forEach { tab ->
                        val selected = currentDestination?.hasRoute(tab.destination::class) == true
                        val tabLabel = stringResource(tab.labelRes)
                        NavigationBarItem(
                            selected = selected,
                            onClick = { navigateToTopLevel(tab.destination) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tabLabel,
                                )
                            },
                            label = { Text(text = tabLabel) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
            NavHost(
                navController = navController,
                startDestination = MeterPulseDestination.Overview,
                modifier = if (isTopLevel) {
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                } else {
                    Modifier.fillMaxSize()
                },
            ) {
                composable<MeterPulseDestination.Overview> {
                    OverviewScreen(
                        uiState = dashboardState,
                        privacyBadge = privacyBadgeText,
                        onToggleAmpelExpanded = dashboardViewModel::toggleAmpelExpanded,
                        onToggleArchivedExpanded = dashboardViewModel::toggleArchivedExpanded,
                        onCreateMeterClick = dashboardViewModel::openCreateMeterSheet,
                        onScanMeterClick = { meterId ->
                            launchOcrScanner(meterId)
                        },
                        onOpenMeterDetailClick = { meterId ->
                            fabMenuExpanded = false
                            navController.navigate(MeterPulseDestination.MeterDetail(meterId))
                        },
                        onOpenCostAnalytics = {
                            fabMenuExpanded = false
                            analyticsViewModel.openTotalCosts()
                            navigateToTopLevel(MeterPulseDestination.Analytics)
                        },
                        onRequestDeleteArchivedMeter = dashboardViewModel::requestDeleteArchivedMeter,
                        onDismissDeleteArchivedMeter = dashboardViewModel::dismissDeleteArchivedMeter,
                        onConfirmDeleteArchivedMeter = dashboardViewModel::confirmDeleteArchivedMeter,
                        onNavigateToContracts = { navigateToTopLevel(MeterPulseDestination.Contracts) },
                        onStartMeterRound = {
                            fabMenuExpanded = false
                            if (dashboardViewModel.startMeterRound()) {
                                navController.navigate(MeterPulseDestination.MeterRound) {
                                    launchSingleTop = true
                                }
                            }
                        },
                    )
                }

                composable<MeterPulseDestination.MeterRound> {
                    MeterRoundScreen(
                        roundState = dashboardState.meterRound,
                        activeMeters = activeMeters,
                        onDateChange = dashboardViewModel::updateMeterRoundDate,
                        onValueChange = dashboardViewModel::updateMeterRoundValue,
                        onRolloverToggle = dashboardViewModel::toggleMeterRoundRollover,
                        onNoteChange = dashboardViewModel::updateMeterRoundNote,
                        onRemovePhoto = dashboardViewModel::removeMeterRoundPhoto,
                        onOpenOcrScanner = { meterId, initialRegisterId ->
                            navController.navigate(
                                MeterPulseDestination.OcrScanner(
                                    meterId = meterId,
                                    initialRegisterId = initialRegisterId,
                                    forMeterRound = true,
                                ),
                            )
                        },
                        onSaveAndNext = { dashboardViewModel.saveCurrentMeterInRound() },
                        onSkipCurrent = dashboardViewModel::skipCurrentMeterInRound,
                        onDismissOutlierDialog = dashboardViewModel::dismissMeterRoundOutlierDialog,
                        onConfirmSaveDespiteOutlier = dashboardViewModel::confirmMeterRoundSaveDespiteOutlier,
                        onFinishAndClose = {
                            dashboardViewModel.closeMeterRound()
                            navController.popBackStack()
                        },
                    )
                }

                composable<MeterPulseDestination.MeterDetail> {
                    MeterDetailScreen(
                        onBack = { navController.popBackStack() },
                        onQuickReadClick = { meterId ->
                            dashboardViewModel.openQuickReadingSheet(preselectedMeterId = meterId)
                        },
                        onReplacedWithNewMeter = { newMeterId ->
                            navController.navigate(MeterPulseDestination.MeterDetail(newMeterId)) {
                                popUpTo<MeterPulseDestination.Overview>()
                            }
                        },
                        onOpenAnalytics = { supplyPointId ->
                            analyticsViewModel.openForSupplyPoint(supplyPointId)
                            navController.popBackStack()
                            navigateToTopLevel(MeterPulseDestination.Analytics)
                        },
                        onExportQrLabel = qrLabelExportViewModel::exportSingleMeterLabel,
                    )
                }

                composable<MeterPulseDestination.Analytics> {
                    AnalyticsScreen(
                        uiState = analyticsState,
                        onSelectScope = analyticsViewModel::selectScope,
                        onSelectGranularity = analyticsViewModel::selectGranularity,
                        onSelectMetric = analyticsViewModel::selectMetric,
                        onToggleOverlay = analyticsViewModel::toggleOverlay,
                        onCreateMeterClick = dashboardViewModel::openCreateMeterSheet,
                        onQuickReadClick = { meterId ->
                            dashboardViewModel.openQuickReadingSheet(preselectedMeterId = meterId)
                        },
                        onNavigateToContracts = { navigateToTopLevel(MeterPulseDestination.Contracts) },
                    )
                }

                composable<MeterPulseDestination.Contracts> {
                    ContractsScreen(
                        uiState = contractsState,
                        onCreateContract = contractsViewModel::openCreateContract,
                        onEditContract = contractsViewModel::openEditContract,
                        onDeleteContract = contractsViewModel::requestDeleteContract,
                        onAddTariffPeriod = contractsViewModel::openCreateTariffPeriod,
                        onEditTariffPeriod = contractsViewModel::openEditTariffPeriod,
                        onDeleteTariffPeriod = contractsViewModel::requestDeletePeriod,
                        onTogglePastContractsExpanded = contractsViewModel::togglePastContractsExpanded,
                        onToggleArchivedExpanded = contractsViewModel::toggleArchivedExpanded,
                        onNavigateToOverview = { navigateToTopLevel(MeterPulseDestination.Overview) },
                        onOpenProviderReport = {
                            navController.navigate(MeterPulseDestination.ProviderReport)
                        },
                        onCompareTariff = { contractId ->
                            navController.navigate(MeterPulseDestination.TariffSimulator(contractId))
                        },
                        onCheckBill = { contractId ->
                            navController.navigate(MeterPulseDestination.BillChecker(contractId))
                        },
                    )
                }

                composable<MeterPulseDestination.TariffSimulator> {
                    TariffSimulatorScreen(
                        onBack = { navController.popBackStack() },
                    )
                }

                composable<MeterPulseDestination.BillChecker> {
                    BillCheckScreen(
                        onBack = { navController.popBackStack() },
                    )
                }

                composable<MeterPulseDestination.ProviderReport> {
                    ProviderReportScreen(
                        onBack = { navController.popBackStack() },
                        onRecordNewReading = { meterId ->
                            dashboardViewModel.openQuickReadingSheet(preselectedMeterId = meterId)
                        },
                        onOpenHandoverProtocol = {
                            handoverProtocolViewModel.openSheet()
                        },
                    )
                }

                composable<MeterPulseDestination.Settings> {
                    SettingsScreen(
                        themePreferences = shellState.themePreferences,
                        privacyBadge = privacyBadgeText,
                        onThemeModeSelected = viewModel::setThemeMode,
                        onDynamicColorToggled = viewModel::setDynamicColor,
                        onOpenCsvImport = {
                            navController.navigate(MeterPulseDestination.CsvImport)
                        },
                        onOpenAnnualReport = {
                            annualReportViewModel.openSheet()
                        },
                        onOpenHandoverProtocol = {
                            handoverProtocolViewModel.openSheet()
                        },
                        onPrintAllQrLabels = {
                            qrLabelExportViewModel.exportAllActiveMeterLabels(activeMeters)
                        },
                        onOpenReminders = {
                            navController.navigate(MeterPulseDestination.SettingsReminders)
                        },
                        onOpenBackup = {
                            navController.navigate(MeterPulseDestination.SettingsBackup)
                        },
                        onOpenHomeAssistant = {
                            navController.navigate(MeterPulseDestination.HomeAssistant)
                        },
                        onShowSnackbar = { message ->
                            coroutineScope.launch {
                                snackbarHostState.showSnackbar(message)
                            }
                        },
                    )
                }

                composable<MeterPulseDestination.SettingsReminders> {
                    RemindersSettingsScreen(
                        onBack = { navController.popBackStack() },
                    )
                }

                composable<MeterPulseDestination.SettingsBackup> {
                    BackupSettingsScreen(
                        onBack = { navController.popBackStack() },
                    )
                }

                composable<MeterPulseDestination.HomeAssistant> {
                    HomeAssistantScreen(
                        onBack = { navController.popBackStack() },
                    )
                }

                composable<MeterPulseDestination.CsvImport> {
                    CsvImportScreen(
                        onBack = { navController.popBackStack() },
                        onImportCompleted = { message ->
                            navController.popBackStack()
                            coroutineScope.launch {
                                snackbarHostState.showSnackbar(message)
                            }
                        },
                    )
                }

                composable<MeterPulseDestination.QrScanner> {
                    QrScannerScreen(
                        onClose = { navController.popBackStack() },
                        onMeterQrScanned = { scannedMeterId ->
                            val activeIds = dashboardState.snapshot.activeMeters
                                .map { it.meterWithRegisters.meter.id }
                                .toSet()
                            when (MeterQrLabelSpec.resolveRoute(scannedMeterId, activeIds)) {
                                is QrMeterRouteDecision.OpenScanner -> {
                                    navController.navigate(
                                        MeterPulseDestination.OcrScanner(
                                            meterId = scannedMeterId,
                                            initialRegisterId = null,
                                        ),
                                    ) {
                                        popUpTo<MeterPulseDestination.QrScanner> { inclusive = true }
                                        launchSingleTop = true
                                    }
                                }
                                QrMeterRouteDecision.NotFoundOrArchived -> {
                                    navController.popBackStack()
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar(
                                            resources.getString(R.string.qr_meter_not_found),
                                        )
                                    }
                                }
                            }
                        },
                    )
                }

                composable<MeterPulseDestination.OcrScanner> { backStackEntry ->
                    val route = backStackEntry.toRoute<MeterPulseDestination.OcrScanner>()
                    OcrScannerScreen(
                        onCancel = { navController.popBackStack() },
                        onApplyResult = { result ->
                            // Single-shot direct delivery to Activity-scoped DashboardViewModel:
                            // avoids SavedStateHandle.StateFlow replay when navigating back after
                            // finishing a MeterRound.
                            dashboardViewModel.applyOcrScanResult(
                                result.copy(forMeterRound = route.forMeterRound),
                            )
                            navController.popBackStack()
                        },
                    )
                }
            }

            // Dismiss scrim behind the expanded Overview FloatingActionButtonMenu
            AnimatedVisibility(
                visible = isOnOverview && fabMenuExpanded,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.36f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { fabMenuExpanded = false },
                        ),
                )
            }
        }
    }

    if (showScanMeterPicker && activeMeters.isNotEmpty()) {
        ScanMeterPickerDialog(
            activeMeters = activeMeters,
            onSelectMeter = { meterId -> launchOcrScanner(meterId) },
            onDismiss = { showScanMeterPicker = false },
        )
    }

    // Quick-Reading ModalBottomSheet (2-Tap flow from Overview, Analytics, or MeterDetail;
    // temporarily hidden while the full-screen OCR scanner is on top, preserving all draft state).
    if (!isOnOcrScanner && !isOnQrScanner) {
        dashboardState.quickReadingSheet?.let { sheetState ->
            QuickReadingBottomSheet(
                sheetState = sheetState,
                activeMeters = activeMeters,
                onDismiss = dashboardViewModel::dismissQuickReadingSheet,
                onSelectMeter = dashboardViewModel::selectQuickReadingMeter,
                onDateChange = dashboardViewModel::updateQuickReadingDate,
                onValueChange = dashboardViewModel::updateQuickReadingValue,
                onRolloverToggle = dashboardViewModel::toggleQuickReadingRollover,
                onNoteChange = dashboardViewModel::updateQuickReadingNote,
                onReportedToggle = dashboardViewModel::updateQuickReadingReported,
                onOpenOcrScanner = { meterId, initialRegisterId ->
                    navController.navigate(
                        MeterPulseDestination.OcrScanner(
                            meterId = meterId,
                            initialRegisterId = initialRegisterId,
                        ),
                    )
                },
                onRemovePhoto = dashboardViewModel::removeQuickReadingPhoto,
                onSave = { dashboardViewModel.saveQuickReading() },
                onDismissOutlierDialog = dashboardViewModel::dismissQuickReadingOutlierDialog,
                onConfirmSaveDespiteOutlier = dashboardViewModel::confirmQuickReadingSaveDespiteOutlier,
            )
        }
    }

    // Create Meter ModalBottomSheet
    dashboardState.meterFormSheet?.let { formState ->
        MeterFormSheet(
            formState = formState,
            onDismiss = dashboardViewModel::dismissMeterFormSheet,
            onNameChange = dashboardViewModel::updateMeterFormName,
            onTypeChange = dashboardViewModel::updateMeterFormType,
            onNumberChange = dashboardViewModel::updateMeterFormNumber,
            onLocationChange = dashboardViewModel::updateMeterFormLocation,
            onRolloverDigitsChange = dashboardViewModel::updateMeterFormRolloverDigits,
            onInstalledOnChange = dashboardViewModel::updateMeterFormInstalledOn,
            onInitialReadingChange = dashboardViewModel::updateMeterFormInitialReading,
            onSave = dashboardViewModel::saveMeterForm,
        )
    }

    // Annual PDF Report Export Sheet (accessible from Analytics TopAppBar and Settings)
    if (annualReportState.isVisible) {
        AnnualReportExportSheet(
            state = annualReportState,
            onSelectPeriod = annualReportViewModel::selectPeriod,
            onToggleComparisonYear = annualReportViewModel::toggleComparisonYear,
            onToggleAllComparisonYears = annualReportViewModel::toggleAllComparisonYears,
            onToggleComparePreviousCycle = annualReportViewModel::setComparePreviousCycle,
            onSelectScope = annualReportViewModel::selectScope,
            onSaveViaSaf = annualReportViewModel::requestSavePdfViaSaf,
            onSharePdf = annualReportViewModel::requestSharePdf,
            onDismiss = annualReportViewModel::dismissSheet,
        )
    }

    // Handover Protocol PDF Export Sheet (accessible from Settings and Provider Report)
    if (handoverProtocolState.isVisible) {
        HandoverProtocolExportSheet(
            state = handoverProtocolState,
            onSelectReason = handoverProtocolViewModel::selectReason,
            onSelectDate = handoverProtocolViewModel::selectHandoverDate,
            onAddressChange = handoverProtocolViewModel::updatePropertyAddress,
            onFromNameChange = handoverProtocolViewModel::updateHandoverFromName,
            onToNameChange = handoverProtocolViewModel::updateHandoverToName,
            onNotesChange = handoverProtocolViewModel::updateNotes,
            onToggleShowArchived = handoverProtocolViewModel::setShowArchivedMeters,
            onToggleMeter = handoverProtocolViewModel::toggleMeterSelection,
            onToggleIncludePhotos = handoverProtocolViewModel::setIncludePhotos,
            onSaveViaSaf = handoverProtocolViewModel::requestSavePdfViaSaf,
            onSharePdf = handoverProtocolViewModel::requestSharePdf,
            onDismiss = handoverProtocolViewModel::dismissSheet,
        )
    }

    // Contracts & Tariff Period Dialogs/Sheets
    ContractsDialogs(
        uiState = contractsState,
        onDismissContractForm = contractsViewModel::dismissContractForm,
        onUpdateContractForm = contractsViewModel::updateContractForm,
        onSaveContract = contractsViewModel::saveContract,
        onDismissTariffForm = contractsViewModel::dismissTariffPeriodForm,
        onUpdateTariffForm = contractsViewModel::updateTariffPeriodForm,
        onSaveTariffPeriod = contractsViewModel::saveTariffPeriod,
        onDismissDeleteContract = contractsViewModel::dismissDeleteContract,
        onConfirmDeleteContract = contractsViewModel::confirmDeleteContract,
        onDismissDeletePeriod = contractsViewModel::dismissDeletePeriod,
        onConfirmDeletePeriod = contractsViewModel::confirmDeletePeriod,
        onScanDocumentUri = contractsViewModel::scanDocumentUriForPrefill,
        onScanCameraFile = contractsViewModel::scanCameraFileForPrefill,
        onClearCameraScanCache = contractsViewModel::clearEphemeralCameraScanCache,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OverviewFabMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onScanPhotoClick: () -> Unit,
    onManualReadingClick: () -> Unit,
    onNewMeterClick: () -> Unit,
) {
    val openCd = stringResource(R.string.fab_menu_open_cd)
    val closeCd = stringResource(R.string.fab_menu_close_cd)
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.25f

    val fabContainerColor = if (isDark) {
        ToggleFloatingActionButtonDefaults.containerColor(
            initialColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            finalColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
    } else {
        ToggleFloatingActionButtonDefaults.containerColor(
            initialColor = MaterialTheme.colorScheme.primary,
            finalColor = MaterialTheme.colorScheme.primary,
        )
    }
    val fabIconColor = if (isDark) {
        ToggleFloatingActionButtonDefaults.iconColor(
            initialColor = MaterialTheme.colorScheme.onSurface,
            finalColor = MaterialTheme.colorScheme.onSurface,
        )
    } else {
        ToggleFloatingActionButtonDefaults.iconColor(
            initialColor = MaterialTheme.colorScheme.onPrimary,
            finalColor = MaterialTheme.colorScheme.onPrimary,
        )
    }
    val menuItemContainerColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        MaterialTheme.colorScheme.primary
    }
    val menuItemContentColor = if (isDark) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onPrimary
    }
    val fabCornerRadius by animateDpAsState(
        targetValue = if (expanded) 28.dp else 16.dp,
        label = "fabBorderCorner",
    )

    FloatingActionButtonMenu(
        expanded = expanded,
        button = {
            ToggleFloatingActionButton(
                checked = expanded,
                onCheckedChange = onExpandedChange,
                containerColor = fabContainerColor,
                modifier = if (isDark) {
                    Modifier.border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(fabCornerRadius),
                    )
                } else {
                    Modifier
                },
            ) {
                val iconVector by remember {
                    derivedStateOf {
                        if (checkedProgress > 0.5f) Icons.Rounded.Close else Icons.Rounded.Add
                    }
                }
                Icon(
                    imageVector = iconVector,
                    contentDescription = if (expanded) closeCd else openCd,
                    modifier = Modifier.animateIcon(
                        checkedProgress = { checkedProgress },
                        color = fabIconColor,
                    ),
                )
            }
        },
    ) {
        FloatingActionButtonMenuItem(
            onClick = onScanPhotoClick,
            text = { Text(stringResource(R.string.fab_action_scan_photo)) },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.PhotoCamera,
                    contentDescription = null,
                )
            },
            containerColor = menuItemContainerColor,
            contentColor = menuItemContentColor,
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .then(
                    if (isDark) {
                        Modifier.border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(999.dp),
                        )
                    } else {
                        Modifier
                    },
                ),
        )
        FloatingActionButtonMenuItem(
            onClick = onManualReadingClick,
            text = { Text(stringResource(R.string.fab_action_manual_reading)) },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.EditNote,
                    contentDescription = null,
                )
            },
            containerColor = menuItemContainerColor,
            contentColor = menuItemContentColor,
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .then(
                    if (isDark) {
                        Modifier.border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(999.dp),
                        )
                    } else {
                        Modifier
                    },
                ),
        )
        FloatingActionButtonMenuItem(
            onClick = onNewMeterClick,
            text = { Text(stringResource(R.string.fab_action_new_meter)) },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                )
            },
            containerColor = menuItemContainerColor,
            contentColor = menuItemContentColor,
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .then(
                    if (isDark) {
                        Modifier.border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(999.dp),
                        )
                    } else {
                        Modifier
                    },
                ),
        )
    }
}

@Composable
private fun ScanMeterPickerDialog(
    activeMeters: List<MeterWithRegisters>,
    onSelectMeter: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val semantic = MeterPulseThemeTokens.semanticColors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.scan_picker_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                activeMeters.forEach { mwr ->
                    val meter = mwr.meter
                    val mediumPair = semantic.forMedium(meter.meterType.primaryMedium)
                    Surface(
                        onClick = { onSelectMeter(meter.id) },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = mediumPair.container,
                            ) {
                                Icon(
                                    imageVector = mediumIcon(meter.meterType.primaryMedium),
                                    contentDescription = null,
                                    tint = mediumPair.accent,
                                    modifier = Modifier
                                        .padding(8.dp)
                                        .size(18.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = meter.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = meter.location?.takeIf { it.isNotBlank() }
                                        ?: stringResource(meter.meterType.labelRes()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.PhotoCamera,
                                contentDescription = stringResource(R.string.overview_scan_meter_cd, meter.name),
                                tint = mediumPair.accent,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}
